package com.randomblockreplacer;

import com.randomblockreplacer.config.ModConfig;
import com.randomblockreplacer.config.WeightedBlock;
import com.randomblockreplacer.region.BlockRegion;
import com.randomblockreplacer.region.RegionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * The core engine that ticks and replaces random blocks in defined regions.
 */
public class ReplacerEngine {
    private static final Logger LOGGER = LoggerFactory.getLogger(RandomBlockReplacer.MOD_ID);
    private static final Random RANDOM = new Random();
    private static final int RELOAD_CHECK_INTERVAL = 100;
    private final ModConfig config;
    private final RegionManager regionManager;
    private final Set<BlockRegion> pendingRegions = new HashSet<>();
    private int tickCounter = 0;
    private int reloadCheckCounter = 0;

    public ReplacerEngine(ModConfig config, RegionManager regionManager) {
        this.config = config;
        this.regionManager = regionManager;
    }

    /**
     * Called every server tick.
     */
    public void tick(MinecraftServer server) {
        reloadCheckCounter++;
        if (reloadCheckCounter >= RELOAD_CHECK_INTERVAL) {
            reloadCheckCounter = 0;
            config.checkForReload();
        }

        if (!config.isEnabled()) {
            pendingRegions.clear();
            return;
        }

        tickCounter++;
        if (tickCounter >= config.getIntervalTicks()) {
            tickCounter = 0;
            pendingRegions.addAll(regionManager.getAllRegions());
        }

        pendingRegions.removeIf(region -> processRegion(server, region));
    }

    private boolean processRegion(MinecraftServer server, BlockRegion region) {
        ServerLevel level = server.getLevel(region.dimension());
        if (level == null) {
            LOGGER.warn("Skipping region '{}': dimension {} is not loaded",
                    region.name(), region.dimension().identifier());
            return true;
        }

        List<WeightedBlock> blocks = config.getReplacementBlocks();
        if (blocks.isEmpty()) return true;

        BlockPos min = region.min();
        BlockPos max = region.max();

        // Collect all distinct non-air block types in the region
        Set<Block> blockTypes = new HashSet<>();
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.isLoaded(pos)) continue;
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir()) {
                        blockTypes.add(state.getBlock());
                    }
                }
            }
        }

        if (blockTypes.isEmpty()) return true;

        // Pick a random block type from those present
        List<Block> typeList = new ArrayList<>(blockTypes);
        Block target = typeList.get(RANDOM.nextInt(typeList.size()));
        Block replacement = config.pickReplacement(RANDOM);

        String oldName = BuiltInRegistries.BLOCK.getKey(target).toString();
        String newName = BuiltInRegistries.BLOCK.getKey(replacement).toString();

        // Replace every occurrence of the target block type
        int count = 0;
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.isLoaded(pos)) continue;
                    if (level.getBlockState(pos).getBlock() != target) continue;

                    if (newName.equals("minecraft:air")) {
                        level.removeBlock(pos, false);
                    } else {
                        level.setBlock(pos, replacement.defaultBlockState(), Block.UPDATE_ALL);
                    }
                    count++;
                }
            }
        }

        if (config.isBroadcast()) {
            server.getPlayerList().broadcastSystemMessage(
                Component.literal("Replaced " + count + "x " + oldName + " with " + newName),
                false
            );
        }
        return true;
    }
}
