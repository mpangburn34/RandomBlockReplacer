package com.randomblockreplacer.config;

import com.google.gson.*;
import com.randomblockreplacer.RandomBlockReplacer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.random.RandomGenerator;

/**
 * Configuration file with hot-reload support.
 * Watches the config file for changes and reloads automatically.
 */
public class ModConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(RandomBlockReplacer.MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final List<WeightedBlock> DEFAULT_BLOCKS = List.of(
            new WeightedBlock(Blocks.STONE, 1),
            new WeightedBlock(Blocks.DIRT, 1),
            new WeightedBlock(Blocks.COBBLESTONE, 1),
            new WeightedBlock(Blocks.OAK_PLANKS, 1),
            new WeightedBlock(Blocks.GLASS, 1)
    );

    /**
     * Immutable snapshot of the replacement block table.
     * Assigned atomically via volatile to avoid race conditions between
     * {@link #pickReplacement} and config reloads.
     */
    private record ReplacementTable(List<WeightedBlock> blocks, int totalWeight) {
        static final ReplacementTable DEFAULT = new ReplacementTable(DEFAULT_BLOCKS,
                DEFAULT_BLOCKS.stream().mapToInt(WeightedBlock::weight).sum());
    }

    private final Path configFile;
    private volatile int intervalTicks = 20;
    private volatile int blocksPerTick = 4096;
    private volatile boolean enabled = true;
    private volatile boolean broadcast = true;
    private volatile boolean autoRegion = false;
    private volatile int autoRegionRadius = 100;
    private volatile ReplacementTable table = ReplacementTable.DEFAULT;
    private long lastModified = 0;

    public ModConfig(Path configDir) {
        this.configFile = configDir.resolve("random-block-replacer.json");
        load();
    }

    public int getIntervalTicks() {
        return intervalTicks;
    }

    public int getBlocksPerTick() {
        return blocksPerTick;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isBroadcast() {
        return broadcast;
    }

    public boolean isAutoRegion() {
        return autoRegion;
    }

    public int getAutoRegionRadius() {
        return autoRegionRadius;
    }

    public void setAutoRegion(boolean autoRegion) {
        this.autoRegion = autoRegion;
        save();
    }

    public List<WeightedBlock> getReplacementBlocks() {
        return table.blocks();
    }

    public void setBlockWeight(Block block, int weight) {
        ReplacementTable current = table;
        List<WeightedBlock> newList = new ArrayList<>();
        boolean found = false;
        for (WeightedBlock wb : current.blocks()) {
            if (wb.block() == block) {
                newList.add(new WeightedBlock(block, weight));
                found = true;
            } else {
                newList.add(wb);
            }
        }
        if (!found) {
            newList.add(new WeightedBlock(block, weight));
        }
        int newWeight = newList.stream().mapToInt(WeightedBlock::weight).sum();
        table = new ReplacementTable(List.copyOf(newList), newWeight);
        save();
    }

    public Block pickReplacement(RandomGenerator random) {
        ReplacementTable snapshot = table;
        if (snapshot.blocks().isEmpty() || snapshot.totalWeight() <= 0) {
            return Blocks.STONE;
        }
        int roll = random.nextInt(snapshot.totalWeight());
        int cumulative = 0;
        for (WeightedBlock wb : snapshot.blocks()) {
            cumulative += wb.weight();
            if (roll < cumulative) return wb.block();
        }
        return snapshot.blocks().getLast().block();
    }

    /**
     * Called periodically to check for file changes.
     */
    public void checkForReload() {
        try {
            if (Files.exists(configFile)) {
                long modified = Files.getLastModifiedTime(configFile).toMillis();
                if (modified > lastModified) {
                    load();
                    ReplacementTable snapshot = table;
                    LOGGER.info("Config hot-reloaded! interval={}t, {} replacement blocks, enabled={}",
                            intervalTicks, snapshot.blocks().size(), enabled);
                }
            }
        } catch (IOException e) {
            LOGGER.error("Failed to check config for reload", e);
        }
    }

    /**
     * Force reload from command.
     */
    public void reload() {
        lastModified = 0;
        load();
    }

    /**
     * Disable the mod.
     */
    public void disable() {
        enabled = false;
        save();
    }

    /**
     * Enable the mod.
     */
    public void enable() {
        enabled = true;
        save();
    }

    private void load() {
        if (!Files.exists(configFile)) {
            createDefault();
        }
        try {
            lastModified = Files.getLastModifiedTime(configFile).toMillis();
            String json = Files.readString(configFile);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();

            if (root.has("interval_ticks")) {
                intervalTicks = Math.max(1, root.get("interval_ticks").getAsInt());
            }
            if (root.has("blocks_per_tick")) {
                blocksPerTick = Math.max(1, root.get("blocks_per_tick").getAsInt());
            }
            if (root.has("enabled")) {
                enabled = root.get("enabled").getAsBoolean();
            }
            if (root.has("broadcast")) {
                broadcast = root.get("broadcast").getAsBoolean();
            }
            if (root.has("auto_region")) {
                autoRegion = root.get("auto_region").getAsBoolean();
            }
            if (root.has("auto_region_radius")) {
                autoRegionRadius = Math.max(1, root.get("auto_region_radius").getAsInt());
            }

            List<WeightedBlock> parsed = new ArrayList<>();
            if (root.has("replacement_blocks")) {
                JsonArray arr = root.getAsJsonArray("replacement_blocks");
                for (JsonElement el : arr) {
                    String blockId;
                    int weight;
                    if (el.isJsonObject()) {
                        JsonObject obj = el.getAsJsonObject();
                        blockId = obj.get("block").getAsString();
                        weight = Math.max(1, obj.has("weight") ? obj.get("weight").getAsInt() : 1);
                    } else {
                        blockId = el.getAsString();
                        weight = 1;
                    }
                    Identifier id = Identifier.parse(blockId);
                    Optional<Block> optBlock = BuiltInRegistries.BLOCK.getOptional(id);
                    // if (optBlock.isPresent() && optBlock.get() != Blocks.AIR) {
                    if (optBlock.isPresent()) {
                        parsed.add(new WeightedBlock(optBlock.get(), weight));
                    } else {
                        LOGGER.warn("Unknown or air block in config: {}", blockId);
                    }
                }
            }

            if (parsed.isEmpty()) {
                parsed.addAll(DEFAULT_BLOCKS);
                LOGGER.warn("No valid replacement blocks in config, using defaults.");
            }

            int totalWeight = parsed.stream().mapToInt(WeightedBlock::weight).sum();
            table = new ReplacementTable(List.copyOf(parsed), totalWeight);

        } catch (Exception e) {
            LOGGER.error("Failed to load config", e);
            intervalTicks = 20;
            blocksPerTick = 4096;
            enabled = true;
            autoRegion = false;
            autoRegionRadius = 100;
            table = ReplacementTable.DEFAULT;
        }
    }

    private void createDefault() {
        JsonObject root = new JsonObject();
        root.addProperty("interval_ticks", 200);
        root.addProperty("blocks_per_tick", 4096);
        root.addProperty("enabled", true);
        root.addProperty("broadcast", true);
        root.addProperty("auto_region", false);
        root.addProperty("auto_region_radius", 100);
        root.addProperty("_comment_interval", "Interval in ticks between block replacements (20 ticks = 1 second)");
        root.addProperty("_comment_blocks_per_tick", "Max blocks to replace per tick during async operations. Lower = less lag, higher = faster replacements");
        root.addProperty("_comment_broadcast", "Set to false to disable chat messages when blocks are replaced");
        root.addProperty("_comment_auto_region", "When true, ignores defined regions and instead targets a cube around the longest-online player");
        root.addProperty("_comment_auto_region_radius", "Half-side-length of the auto region cube in blocks");
        root.addProperty("_comment_blocks", "Each entry needs a 'block' ID and optional 'weight' (default 1). Higher weight = more likely. Edit and save - changes are hot-reloaded!");

        JsonArray blocks = new JsonArray();
        blocks.add(weightedEntry("minecraft:stone", 10));
        blocks.add(weightedEntry("minecraft:dirt", 10));
        blocks.add(weightedEntry("minecraft:cobblestone", 10));
        blocks.add(weightedEntry("minecraft:oak_planks", 8));
        blocks.add(weightedEntry("minecraft:glass", 6));
        blocks.add(weightedEntry("minecraft:bricks", 6));
        blocks.add(weightedEntry("minecraft:sandstone", 6));
        blocks.add(weightedEntry("minecraft:obsidian", 3));
        blocks.add(weightedEntry("minecraft:glowstone", 3));
        blocks.add(weightedEntry("minecraft:iron_block", 2));
        blocks.add(weightedEntry("minecraft:gold_block", 2));
        blocks.add(weightedEntry("minecraft:emerald_block", 1));
        blocks.add(weightedEntry("minecraft:diamond_block", 1));
        blocks.add(weightedEntry("minecraft:tnt", 1));
        blocks.add(weightedEntry("minecraft:sponge", 1));
        root.add("replacement_blocks", blocks);

        try {
            Files.createDirectories(configFile.getParent());
            Files.writeString(configFile, GSON.toJson(root));
            LOGGER.info("Created default config at {}", configFile);
        } catch (IOException e) {
            LOGGER.error("Failed to create default config", e);
        }
    }

    private void save() {
        ReplacementTable snapshot = table;
        JsonObject root = new JsonObject();
        root.addProperty("interval_ticks", intervalTicks);
        root.addProperty("blocks_per_tick", blocksPerTick);
        root.addProperty("enabled", enabled);
        root.addProperty("broadcast", broadcast);
        root.addProperty("auto_region", autoRegion);
        root.addProperty("auto_region_radius", autoRegionRadius);
        root.addProperty("_comment_interval", "Interval in ticks between block replacements (20 ticks = 1 second)");
        root.addProperty("_comment_blocks_per_tick", "Max blocks to replace per tick during async operations. Lower = less lag, higher = faster replacements");
        root.addProperty("_comment_broadcast", "Set to false to disable chat messages when blocks are replaced");
        root.addProperty("_comment_auto_region", "When true, ignores defined regions and instead targets a cube around the longest-online player");
        root.addProperty("_comment_auto_region_radius", "Half-side-length of the auto region cube in blocks");
        root.addProperty("_comment_blocks", "Each entry needs a 'block' ID and optional 'weight' (default 1). Higher weight = more likely. Edit and save - changes are hot-reloaded!");
        JsonArray arr = new JsonArray();
        for (WeightedBlock wb : snapshot.blocks()) {
            arr.add(weightedEntry(BuiltInRegistries.BLOCK.getKey(wb.block()).toString(), wb.weight()));
        }
        root.add("replacement_blocks", arr);
        try {
            Files.writeString(configFile, GSON.toJson(root));
            lastModified = Files.getLastModifiedTime(configFile).toMillis();
        } catch (IOException e) {
            LOGGER.error("Failed to save config", e);
        }
    }

    private static JsonObject weightedEntry(String blockId, int weight) {
        JsonObject obj = new JsonObject();
        obj.addProperty("block", blockId);
        obj.addProperty("weight", weight);
        return obj;
    }
}
