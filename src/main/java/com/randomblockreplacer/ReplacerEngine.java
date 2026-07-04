package com.randomblockreplacer;

import com.randomblockreplacer.config.ModConfig;
import com.randomblockreplacer.region.BlockRegion;
import com.randomblockreplacer.region.RegionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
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
    private final ServerBossEvent bossBar = new ServerBossEvent(
            Component.literal("Next replacement in ..."),
            BossEvent.BossBarColor.PURPLE,
            BossEvent.BossBarOverlay.PROGRESS
    );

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

    public void addPlayer(ServerPlayer player) {
        bossBar.addPlayer(player);
    }

    public void removePlayer(ServerPlayer player) {
        bossBar.removePlayer(player);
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
            bossBar.setVisible(false);
            return;
        }

        // Drain active replacement batch before doing anything else
        if (activeReplacement != null) {
            bossBar.setVisible(false);
            drainReplacement(server);
            return;
        }

        // Wait for async scan to finish
        if (scanning) {
            bossBar.setVisible(false);
            return;
        }

        tickCounter++;

        // Only show bar if there are regions to act on
        boolean hasWork = config.isAutoRegion() || !regionManager.getAllRegions().isEmpty();
        if (hasWork) {
            int interval = config.getIntervalTicks();
            int remaining = interval - tickCounter;
            int secondsLeft = (remaining + 19) / 20; // ceiling division
            float progress = (float) tickCounter / interval;
            bossBar.setProgress(Math.min(1.0f, progress));
            bossBar.setName(Component.literal("Next replacement in " + secondsLeft + "s"));
            bossBar.setVisible(true);
        } else {
            bossBar.setVisible(false);
        }

        if (tickCounter >= config.getIntervalTicks()) {
            tickCounter = 0;
            if (config.isAutoRegion()) {
                BlockRegion autoReg = buildAutoRegion(server);
                if (autoReg != null) {
                    pendingRegions.add(autoReg);
                }
            } else {
                pendingRegions.addAll(regionManager.getAllRegions());
            }
        }

        // Start next region scan
        if (!pendingRegions.isEmpty()) {
            startAsyncScan(server, pendingRegions.poll());
        }
    }

    private BlockRegion buildAutoRegion(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return null;

        // Pick the player with the highest tickCount (longest in current session)
        ServerPlayer longest = players.getFirst();
        for (ServerPlayer p : players) {
            if (p.tickCount > longest.tickCount) {
                longest = p;
            }
        }

        int r = config.getAutoRegionRadius();
        BlockPos center = longest.blockPosition();
        BlockPos corner1 = center.offset(-r, -r, -r);
        BlockPos corner2 = center.offset(r, r, r);

        return new BlockRegion("auto", longest.level().dimension(), corner1, corner2);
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

        // Scan off the main thread — iterate by chunk to avoid per-block chunk hash lookups
        CompletableFuture.supplyAsync(() -> {
            int minCX = SectionPos.blockToSectionCoord(min.getX());
            int maxCX = SectionPos.blockToSectionCoord(max.getX());
            int minCZ = SectionPos.blockToSectionCoord(min.getZ());
            int maxCZ = SectionPos.blockToSectionCoord(max.getZ());

            Map<Block, List<BlockPos>> blockMap = new HashMap<>();

            for (int cx = minCX; cx <= maxCX; cx++) {
                for (int cz = minCZ; cz <= maxCZ; cz++) {
                    if (!level.hasChunk(cx, cz)) continue;
                    LevelChunk chunk = level.getChunk(cx, cz);

                    // X/Z range within this chunk, clamped to region bounds
                    int startX = Math.max(min.getX(), cx << 4);
                    int endX = Math.min(max.getX(), (cx << 4) | 15);
                    int startZ = Math.max(min.getZ(), cz << 4);
                    int endZ = Math.min(max.getZ(), (cz << 4) | 15);

                    for (int x = startX; x <= endX; x++) {
                        for (int y = min.getY(); y <= max.getY(); y++) {
                            for (int z = startZ; z <= endZ; z++) {
                                BlockState state = chunk.getBlockState(new BlockPos(x, y, z));
                                if (!state.isAir()) {
                                    blockMap.computeIfAbsent(state.getBlock(), k -> new ArrayList<>())
                                            .add(new BlockPos(x, y, z));
                                }
                            }
                        }
                    }
                }
            }

            if (blockMap.isEmpty()) return null;

            // Pick a random block type and grab its positions
            List<Block> typeList = new ArrayList<>(blockMap.keySet());
            Block target = typeList.get(RANDOM.nextInt(typeList.size()));
            Block replacement = config.pickReplacement(RANDOM);
            List<BlockPos> positions = blockMap.get(target);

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
