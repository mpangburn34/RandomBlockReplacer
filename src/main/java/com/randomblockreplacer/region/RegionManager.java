package com.randomblockreplacer.region;

import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import com.randomblockreplacer.RandomBlockReplacer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages all defined block regions. Persists them to a JSON file in the config directory.
 */
public class RegionManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(RandomBlockReplacer.MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Map<String, BlockRegion> regions = new ConcurrentHashMap<>();
    private final Path regionsFile;

    public RegionManager(Path configDir) {
        this.regionsFile = configDir.resolve("random-block-replacer-regions.json");
        load();
    }

    public void addRegion(BlockRegion region) {
        regions.put(region.name(), region);
        save();
    }

    public BlockRegion removeRegion(String name) {
        BlockRegion removed = regions.remove(name);
        if (removed != null) {
            save();
        }
        return removed;
    }

    public BlockRegion getRegion(String name) {
        return regions.get(name);
    }

    public Collection<BlockRegion> getAllRegions() {
        return Collections.unmodifiableCollection(regions.values());
    }

    public Set<String> getRegionNames() {
        return Collections.unmodifiableSet(regions.keySet());
    }

    private void save() {
        try {
            JsonArray arr = new JsonArray();
            for (BlockRegion region : regions.values()) {
                JsonObject obj = new JsonObject();
                obj.addProperty("name", region.name());
                obj.addProperty("dimension", region.dimension().identifier().toString());
                obj.add("corner1", posToJson(region.corner1()));
                obj.add("corner2", posToJson(region.corner2()));
                arr.add(obj);
            }
            Files.createDirectories(regionsFile.getParent());
            Files.writeString(regionsFile, GSON.toJson(arr));
        } catch (IOException e) {
            LOGGER.error("Failed to save regions", e);
        }
    }

    private void load() {
        if (!Files.exists(regionsFile)) return;
        try {
            String json = Files.readString(regionsFile);
            JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
            for (JsonElement el : arr) {
                JsonObject obj = el.getAsJsonObject();
                String name = obj.get("name").getAsString();
                Identifier dimId = Identifier.parse(obj.get("dimension").getAsString());
                ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, dimId);
                BlockPos c1 = jsonToPos(obj.getAsJsonObject("corner1"));
                BlockPos c2 = jsonToPos(obj.getAsJsonObject("corner2"));
                regions.put(name, new BlockRegion(name, dimension, c1, c2));
            }
            LOGGER.info("Loaded {} regions", regions.size());
        } catch (Exception e) {
            LOGGER.error("Failed to load regions", e);
        }
    }

    private JsonObject posToJson(BlockPos pos) {
        JsonObject obj = new JsonObject();
        obj.addProperty("x", pos.getX());
        obj.addProperty("y", pos.getY());
        obj.addProperty("z", pos.getZ());
        return obj;
    }

    private BlockPos jsonToPos(JsonObject obj) {
        return new BlockPos(obj.get("x").getAsInt(), obj.get("y").getAsInt(), obj.get("z").getAsInt());
    }
}
