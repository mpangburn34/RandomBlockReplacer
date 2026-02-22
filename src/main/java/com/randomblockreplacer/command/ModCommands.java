package com.randomblockreplacer.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.randomblockreplacer.config.ModConfig;
import com.randomblockreplacer.config.WeightedBlock;
import com.randomblockreplacer.region.BlockRegion;
import com.randomblockreplacer.region.RegionManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.block.Block;

import java.util.Collection;
import java.util.List;

/**
 * Registers all commands under /rbr (Random Block Replacer).
 */
public class ModCommands {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
            CommandBuildContext registryAccess,
            RegionManager regionManager,
            ModConfig config) {
        dispatcher.register(
            Commands.literal("rbr")
                .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))

                // /rbr region add <name> <pos1> <pos2>
                .then(Commands.literal("region")
                    .then(Commands.literal("add")
                        .then(Commands.argument("name", StringArgumentType.word())
                            .then(Commands.argument("pos1", BlockPosArgument.blockPos())
                                .then(Commands.argument("pos2", BlockPosArgument.blockPos())
                                    .executes(ctx -> addRegion(ctx, regionManager))
                                )
                            )
                        )
                    )

                    // /rbr region remove <name>
                    .then(Commands.literal("remove")
                        .then(Commands.argument("name", StringArgumentType.word())
                            .suggests((ctx, builder) -> {
                                regionManager.getRegionNames().forEach(builder::suggest);
                                return builder.buildFuture();
                            })
                            .executes(ctx -> removeRegion(ctx, regionManager))
                        )
                    )

                    // /rbr region list
                    .then(Commands.literal("list")
                        .executes(ctx -> listRegions(ctx, regionManager))
                    )
                )

                // /rbr blocks list
                // /rbr blocks weight <blockId> <weight>
                .then(Commands.literal("blocks")
                    .then(Commands.literal("list")
                        .executes(ctx -> listBlocks(ctx, config))
                    )
                    .then(Commands.literal("weight")
                        .then(Commands.argument("block", ResourceArgument.resource(registryAccess, Registries.BLOCK))
                            .then(Commands.argument("weight", IntegerArgumentType.integer(1))
                                .executes(ctx -> setBlockWeight(ctx, config))
                            )
                        )
                    )
                )

                // /rbr reload
                .then(Commands.literal("reload")
                    .executes(ctx -> reloadConfig(ctx, config))
                )

                // /rbr status
                .then(Commands.literal("status")
                    .executes(ctx -> showStatus(ctx, regionManager, config))
                )

                // /rbr disable
                .then(Commands.literal("disable")
                    .executes(ctx -> disable(ctx, config))
                )

                // /rbr enable
                .then(Commands.literal("enable")
                    .executes(ctx -> enable(ctx, config))
                )

                // /rbr autoregion
                .then(Commands.literal("autoregion")
                    .executes(ctx -> toggleAutoRegion(ctx, config))
                )
        );
    }

    private static int disable(CommandContext<CommandSourceStack> ctx, ModConfig config) {
        config.disable();
        ctx.getSource().sendSuccess(() ->
            Component.literal("RandomBlockReplacer disabled."),
            true
        );
        return 1;
    }

    private static int enable(CommandContext<CommandSourceStack> ctx, ModConfig config) {
        config.enable();
        ctx.getSource().sendSuccess(() ->
            Component.literal("RandomBlockReplacer enabled."),
            true
        );
        return 1;
    }

    private static int addRegion(CommandContext<CommandSourceStack> ctx, RegionManager regionManager) {
        String name = StringArgumentType.getString(ctx, "name");
        BlockPos pos1 = BlockPosArgument.getBlockPos(ctx, "pos1");
        BlockPos pos2 = BlockPosArgument.getBlockPos(ctx, "pos2");

        BlockRegion region = new BlockRegion(
            name,
            ctx.getSource().getLevel().dimension(),
            pos1,
            pos2
        );

        regionManager.addRegion(region);

        ctx.getSource().sendSuccess(() ->
            Component.literal("Region ")
                .append(Component.literal(name).withStyle(ChatFormatting.GREEN))
                .append(Component.literal(" created! "))
                .append(Component.literal(String.format("[%d, %d, %d] to [%d, %d, %d] (%d blocks)",
                    pos1.getX(), pos1.getY(), pos1.getZ(),
                    pos2.getX(), pos2.getY(), pos2.getZ(),
                    region.volume()))
                    .withStyle(ChatFormatting.GRAY)),
            true
        );
        return 1;
    }

    private static int removeRegion(CommandContext<CommandSourceStack> ctx, RegionManager regionManager) {
        String name = StringArgumentType.getString(ctx, "name");
        BlockRegion removed = regionManager.removeRegion(name);

        if (removed != null) {
            ctx.getSource().sendSuccess(() ->
                Component.literal("Region ")
                    .append(Component.literal(name).withStyle(ChatFormatting.RED))
                    .append(Component.literal(" removed.")),
                true
            );
            return 1;
        } else {
            ctx.getSource().sendFailure(
                Component.literal("Region '" + name + "' not found.")
            );
            return 0;
        }
    }

    private static int listRegions(CommandContext<CommandSourceStack> ctx, RegionManager regionManager) {
        Collection<BlockRegion> regions = regionManager.getAllRegions();

        if (regions.isEmpty()) {
            ctx.getSource().sendSuccess(() ->
                Component.literal("No regions defined. Use ")
                    .append(Component.literal("/rbr region add <name> <pos1> <pos2>").withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal(" to create one.")),
                false
            );
            return 0;
        }

        ctx.getSource().sendSuccess(() ->
            Component.literal("=== Regions (" + regions.size() + ") ===").withStyle(ChatFormatting.GOLD),
            false
        );

        for (BlockRegion region : regions) {
            BlockPos min = region.min();
            BlockPos max = region.max();
            ctx.getSource().sendSuccess(() ->
                Component.literal("  " + region.name()).withStyle(ChatFormatting.GREEN)
                    .append(Component.literal(String.format(" [%d,%d,%d]->[%d,%d,%d] (%d blocks, %s)",
                        min.getX(), min.getY(), min.getZ(),
                        max.getX(), max.getY(), max.getZ(),
                        region.volume(),
                        region.dimension().identifier()))
                        .withStyle(ChatFormatting.GRAY)),
                false
            );
        }
        return regions.size();
    }

    private static int listBlocks(CommandContext<CommandSourceStack> ctx, ModConfig config) {
        List<WeightedBlock> blocks = config.getReplacementBlocks();
        int totalWeight = blocks.stream().mapToInt(WeightedBlock::weight).sum();

        ctx.getSource().sendSuccess(() ->
            Component.literal(String.format("=== Replacement Blocks (%d blocks, total weight: %d) ===",
                blocks.size(), totalWeight)).withStyle(ChatFormatting.GOLD),
            false
        );
        for (WeightedBlock wb : blocks) {
            String blockId = BuiltInRegistries.BLOCK.getKey(wb.block()).toString();
            float pct = totalWeight > 0 ? wb.weight() * 100f / totalWeight : 0f;
            ctx.getSource().sendSuccess(() ->
                Component.literal("  " + blockId).withStyle(ChatFormatting.GREEN)
                    .append(Component.literal(String.format("  weight: %d  (%.1f%%)", wb.weight(), pct))
                        .withStyle(ChatFormatting.GRAY)),
                false
            );
        }
        return blocks.size();
    }

    private static int setBlockWeight(CommandContext<CommandSourceStack> ctx, ModConfig config)
            throws CommandSyntaxException {
        Holder.Reference<Block> blockRef = ResourceArgument.getResource(ctx, "block", Registries.BLOCK);
        int weight = IntegerArgumentType.getInteger(ctx, "weight");

        Block block = blockRef.value();
        // if (block == Blocks.AIR) {
        //     ctx.getSource().sendFailure(Component.literal("Cannot use air as a replacement block."));
        //     return 0;
        // }

        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
        config.setBlockWeight(block, weight);

        ctx.getSource().sendSuccess(() ->
            Component.literal("Set weight of ")
                .append(Component.literal(blockId).withStyle(ChatFormatting.GREEN))
                .append(Component.literal(" to "))
                .append(Component.literal(String.valueOf(weight)).withStyle(ChatFormatting.AQUA))
                .append(Component.literal(".")),
            true
        );
        return 1;
    }

    private static int reloadConfig(CommandContext<CommandSourceStack> ctx, ModConfig config) {
        config.reload();
        ctx.getSource().sendSuccess(() ->
            Component.literal("Config reloaded! ")
                .withStyle(ChatFormatting.GREEN)
                .append(Component.literal(String.format("interval=%dt, %d blocks, enabled=%s",
                    config.getIntervalTicks(),
                    config.getReplacementBlocks().size(),
                    config.isEnabled()))
                    .withStyle(ChatFormatting.GRAY)),
            true
        );
        return 1;
    }

    private static int toggleAutoRegion(CommandContext<CommandSourceStack> ctx, ModConfig config) {
        boolean newValue = !config.isAutoRegion();
        config.setAutoRegion(newValue);
        ctx.getSource().sendSuccess(() ->
            Component.literal("Auto region " + (newValue ? "enabled" : "disabled") + ".")
                .append(newValue
                    ? Component.literal(" Radius: " + config.getAutoRegionRadius() + " blocks around longest-online player.").withStyle(ChatFormatting.GRAY)
                    : Component.empty()),
            true
        );
        return 1;
    }

    private static int showStatus(CommandContext<CommandSourceStack> ctx,
            RegionManager regionManager,
            ModConfig config) {
        ctx.getSource().sendSuccess(() ->
            Component.literal("=== Random Block Replacer ===").withStyle(ChatFormatting.GOLD),
            false
        );
        ctx.getSource().sendSuccess(() ->
            Component.literal("  Enabled: ").append(
                Component.literal(String.valueOf(config.isEnabled()))
                    .withStyle(config.isEnabled() ? ChatFormatting.GREEN : ChatFormatting.RED)),
            false
        );
        ctx.getSource().sendSuccess(() ->
            Component.literal("  Interval: ")
                .append(Component.literal(config.getIntervalTicks() + " ticks")
                    .withStyle(ChatFormatting.AQUA))
                .append(Component.literal(String.format(" (%.1fs)", config.getIntervalTicks() / 20.0))
                    .withStyle(ChatFormatting.GRAY)),
            false
        );
        ctx.getSource().sendSuccess(() ->
            Component.literal("  Replacement blocks: ")
                .append(Component.literal(String.valueOf(config.getReplacementBlocks().size()))
                    .withStyle(ChatFormatting.AQUA)),
            false
        );
        ctx.getSource().sendSuccess(() ->
            Component.literal("  Active regions: ")
                .append(Component.literal(String.valueOf(regionManager.getAllRegions().size()))
                    .withStyle(ChatFormatting.AQUA)),
            false
        );
        ctx.getSource().sendSuccess(() ->
            Component.literal("  Auto region: ").append(
                Component.literal(String.valueOf(config.isAutoRegion()))
                    .withStyle(config.isAutoRegion() ? ChatFormatting.GREEN : ChatFormatting.RED))
                .append(config.isAutoRegion()
                    ? Component.literal(" (radius: " + config.getAutoRegionRadius() + ")").withStyle(ChatFormatting.GRAY)
                    : Component.empty()),
            false
        );
        return 1;
    }
}
