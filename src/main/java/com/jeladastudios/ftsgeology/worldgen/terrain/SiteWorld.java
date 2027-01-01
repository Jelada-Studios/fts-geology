// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * What the siting of the large volcanoes asks of a world: its seed, its generator and what the generator was set up
 * with, and how tall it is. Taken from a running level ({@link #of}), or put together from the seed and the world type
 * alone for the map on the world creation screen ({@code relief.ReliefPreview}), before there is any level: the same
 * code then finds the same volcanoes in both. Its questions are named as a level's are, so the siting reads as it did.
 *
 * @param level the running level, or null for a world that is not made yet, which is always one of the mod's own
 */
public record SiteWorld(long seed, ChunkGenerator generator, RandomState random, ChunkGeneratorStructureState structures,
                        int bottom, int height, ServerLevel level) implements LevelHeightAccessor {

    public static SiteWorld of(ServerLevel level) {
        var source = level.getChunkSource();
        return new SiteWorld(level.getSeed(), source.getGenerator(), source.randomState(), source.getGeneratorState(),
                level.getMinBuildHeight(), level.getHeight(), level);
    }

    public long getSeed() {
        return seed;
    }

    public int getSeaLevel() {
        return level != null ? level.getSeaLevel() : generator.getSeaLevel();
    }

    /** The generator, its random state and its structures are asked of the world itself. */
    public SiteWorld getChunkSource() {
        return this;
    }

    public ChunkGenerator getGenerator() {
        return generator;
    }

    public RandomState randomState() {
        return random;
    }

    public ChunkGeneratorStructureState getGeneratorState() {
        return structures;
    }

    /** Whether the world is one of the mod's own. */
    public boolean own() {
        return level == null || GeologyWorld.isOwn(level);
    }

    @Override
    public int getMinBuildHeight() {
        return bottom;
    }

    @Override
    public int getHeight() {
        return height;
    }
}
