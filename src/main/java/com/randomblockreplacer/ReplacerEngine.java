package com.randomblockreplacer;

import com.randomblockreplacer.config.ModConfig;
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

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Async engine that scans regions off-thread and batches replacements
 * across ticks to avoid lag spikes, similar to Fast Async WorldEdit.
 */
public class ReplacerEngine {
    private static final Logger LOGGER = LoggerFactory.getLogger(RandomBlockReplacer.MOD_ID);
    private static final Random RANDOM = new Random();
    private static final int RELOAD_CHECK_INTERVAL = 100;

    private final ModConfig config;
    private final RegionManager regionManager;

    private final Deque<BlockRegion> pendingRegions = new ArrayDeque<>();
    private int tickCounter = 0;
    private int reloadCheckCounter = 0;

    // Async state
    private boolean scanning = false;
    private PendingReplacement activeReplacement = null;

    private record PendingReplacement(
            ServerLevel level,
            List<BlockPos> positions,
            Block replacement,
            String oldName,
            String newName
    ) {}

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
            activeReplacement = null;
            scanning = false;
            return;
        }

        // Drain active replacement batch before doing anything else
        if (activeReplacement != null) {
            drainReplacement(server);
            return;
        }

        // Wait for async scan to finish
        if (scanning) return;

        tickCounter++;
        if (tickCounter >= config.getIntervalTicks()) {
            tickCounter = 0;
            pendingRegions.addAll(regionManager.getAllRegions());
        }

        // Start next region scan
        if (!pendingRegions.isEmpty()) {
            startAsyncScan(server, pendingRegions.poll());
        }
    }

    private void startAsyncScan(MinecraftServer server, BlockRegion region) {
        ServerLevel level = server.getLevel(region.dimension());
        if (level == null) {
            LOGGER.warn("Skipping region '{}': dimension {} is not loaded",
                    region.name(), region.dimension().identifier());
            return;
        }

        if (config.getReplacementBlocks().isEmpty()) return;

        scanning = true;

        BlockPos min = region.min();
        BlockPos max = region.max();

        // Scan off the main thread — reading loaded chunk block states is safe
        CompletableFuture.supplyAsync(() -> {
            // Pass 1: collect distinct non-air block types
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

            if (blockTypes.isEmpty()) return null;

            // Pick target and replacement
            List<Block> typeList = new ArrayList<>(blockTypes);
            Block target = typeList.get(RANDOM.nextInt(typeList.size()));
            Block replacement = config.pickReplacement(RANDOM);

            // Pass 2: collect positions of target block
            List<BlockPos> positions = new ArrayList<>();
            for (int x = min.getX(); x <= max.getX(); x++) {
                for (int y = min.getY(); y <= max.getY(); y++) {
                    for (int z = min.getZ(); z <= max.getZ(); z++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        if (!level.isLoaded(pos)) continue;
                        if (level.getBlockState(pos).getBlock() == target) {
                            positions.add(pos);
                        }
                    }
                }
            }

            String oldName = BuiltInRegistries.BLOCK.getKey(target).toString();
            String newName = BuiltInRegistries.BLOCK.getKey(replacement).toString();

            return new PendingReplacement(level, positions, replacement, oldName, newName);
        }).thenAccept(result -> {
            // Schedule back onto the main server thread
            server.execute(() -> {
                scanning = false;
                if (result != null && !result.positions().isEmpty()) {
                    activeReplacement = result;
                }
            });
        }).exceptionally(ex -> {
            LOGGER.error("Async region scan failed", ex);
            server.execute(() -> scanning = false);
            return null;
        });
    }

    private void drainReplacement(MinecraftServer server) {
        PendingReplacement rep = activeReplacement;
        if (rep == null) return;

        int blocksPerTick = config.getBlocksPerTick();
        List<BlockPos> positions = rep.positions();
        boolean isAir = rep.newName().equals("minecraft:air");
        BlockState newState = rep.replacement().defaultBlockState();

        int processed = 0;
        while (!positions.isEmpty() && processed < blocksPerTick) {
            BlockPos pos = positions.removeLast();
            if (!rep.level().isLoaded(pos)) continue;

            if (isAir) {
                rep.level().removeBlock(pos, false);
            } else {
                rep.level().setBlock(pos, newState, Block.UPDATE_ALL);
            }
            processed++;
        }

        if (positions.isEmpty()) {
            if (config.isBroadcast()) {
                server.getPlayerList().broadcastSystemMessage(
                    Component.literal("Replaced " + rep.oldName() + " with " + rep.newName()),
                    false
                );
            }
            activeReplacement = null;
        }
    }
}
