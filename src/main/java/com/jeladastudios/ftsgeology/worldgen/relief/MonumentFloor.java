// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/**
 * Where an ocean monument stands in the relief world (CLIMATE_RIFTS): on the sea's floor, and nowhere else.
 *
 * <p>The game builds a monument at one height, its lowest course at y {@value #BASE}, over any deep ocean, and runs its
 * forty-nine legs down to whatever lies under it. Its own deep oceans are twenty or thirty blocks deep there. The relief
 * world's are as deep as an ocean is beside its land, a floor near y -54, and the monument hung a hundred blocks over it on
 * legs like a pier's. Here the floor is asked first: all of it under the monument has to lie within a leg's length of its
 * lowest course, and none so high over it that the building would stand in a pit. That is a shelf's edge, an island's foot
 * or a shallow sea, so the ordinary oceans may have one as well as the deep ones; the building's top is under water in
 * either. Such places are few, and a monument is a journey.</p>
 *
 * <p>Only the broad ground's own functions are read, never a block or a tile: the sea has no valleys, and the answer is the
 * same on every thread and in every order. The large form alone is asked first ({@link ReliefGround#sketchAt}), which
 * needs none of the drainage's tables: a search ({@code /locate}, an explorer's map) looks at thousands of places over the
 * abyss on the server's thread, and each has to be put aside for a few microseconds.</p>
 */
public final class MonumentFloor {

    private MonumentFloor() {}

    /** The monument's lowest course, and how wide it is, in blocks. */
    static final int BASE = 39, WIDE = 58;
    /** The longest its legs may be, and how far the floor may stand up its walls, in blocks. */
    static final int LEGS = 16, BURIED = 7;
    /** Blocks between the columns looked at under it. */
    private static final int STEP = 8;
    /** How far past those limits the floor at its middle and its corners may lie and still be looked at more closely. */
    private static final double NEAR = 12.0;

    /** The ground's height at a column, in blocks. */
    @FunctionalInterface
    interface Ground {
        double at(int x, int z);
    }

    /** Whether the world with these biomes asks this: a relief world made since, and no other dimension beside it. */
    public static boolean on(BiomeSource biomes) {
        return biomes instanceof com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource && Relief.active() && WorldgenRevision.has(WorldgenRevision.CLIMATE_RIFTS);
    }

    /**
     * Whether a monument may start in a chunk, by the floor alone and then by the biome at its middle, which has to be a
     * sea's. The game itself asks after this whether everything round it is water.
     */
    public static boolean fits(int chunkX, int chunkZ, BiomeSource biomes, Climate.Sampler sampler) {
        int x0 = chunkX * 16 - 29, z0 = chunkZ * 16 - 29;
        if (!about(ReliefGround.sketchAt(x0 + WIDE / 2, z0 + WIDE / 2)) || !fits(x0, z0, ReliefGround::coarseAt)) return false;
        return biomes.getNoiseBiome((chunkX * 16 + 9) >> 2, ReliefGround.SEA >> 2, (chunkZ * 16 + 9) >> 2, sampler).is(BiomeTags.IS_OCEAN);
    }

    /** Whether the floor under a monument whose north-west corner lies at {@code x0}, {@code z0} bears it. */
    static boolean fits(int x0, int z0, Ground floor) {
        int far = WIDE - 1, half = WIDE / 2;
        if (!about(floor.at(x0 + half, z0 + half)) || !about(floor.at(x0, z0)) || !about(floor.at(x0 + far, z0 + far))
                || !about(floor.at(x0 + far, z0)) || !about(floor.at(x0, z0 + far))) return false;
        for (int x = 0; ; x = Math.min(x + STEP, far)) {
            for (int z = 0; ; z = Math.min(z + STEP, far)) {
                double y = floor.at(x0 + x, z0 + z);
                if (y < BASE - LEGS || y > BASE + BURIED) return false;
                if (z == far) break;
            }
            if (x == far) break;
        }
        return true;
    }

    private static boolean about(double y) {
        return y >= BASE - LEGS - NEAR && y <= BASE + BURIED + NEAR;
    }
}
