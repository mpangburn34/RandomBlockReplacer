package com.randomblockreplacer.region;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Represents a named rectangular region of blocks in a specific dimension.
 * Min/max corners are pre-computed at construction time.
 */
public record BlockRegion(
        String name,
        ResourceKey<Level> dimension,
        BlockPos corner1,
        BlockPos corner2,
        BlockPos min,
        BlockPos max
) {
    public BlockRegion(String name, ResourceKey<Level> dimension, BlockPos corner1, BlockPos corner2) {
        this(name, dimension, corner1, corner2,
                new BlockPos(
                        Math.min(corner1.getX(), corner2.getX()),
                        Math.min(corner1.getY(), corner2.getY()),
                        Math.min(corner1.getZ(), corner2.getZ())),
                new BlockPos(
                        Math.max(corner1.getX(), corner2.getX()),
                        Math.max(corner1.getY(), corner2.getY()),
                        Math.max(corner1.getZ(), corner2.getZ())));
    }

    public int volume() {
        return (max.getX() - min.getX() + 1)
                * (max.getY() - min.getY() + 1)
                * (max.getZ() - min.getZ() + 1);
    }
}
