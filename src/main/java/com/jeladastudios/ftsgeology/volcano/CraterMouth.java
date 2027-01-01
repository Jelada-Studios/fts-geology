// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.volcano.lava.CraterMiddle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Where in its crater a volcano erupts (round 416): the middle of its lava lake, or of its floor where the crater is
 * dry. The core stands where the volcano was laid out, and everything an eruption throws up came from the column over
 * it; the crater round it has a shape of its own now ({@link CraterShape}), and a lake that has risen reaches further to
 * one side than to the other, so the smoke stood on the lake's shore.
 *
 * <p>Read off the land: the highest block of each column of the crater, once as the volcano wakes and every
 * {@link #EVERY} ticks after while it is awake. A quiet volcano is never looked at. Only chunks in memory are read.</p>
 */
public final class CraterMouth {

    private CraterMouth() {}

    /** Ticks between two looks at an awake volcano's crater. */
    public static final int EVERY = 200;
    /** The widest crater looked over, blocks from its core. */
    private static final int WIDEST = 80;
    /** The fewest columns of lava that are a lake, and of floor that are a floor. */
    private static final int LEAST_LAVA = 3, LEAST_FLOOR = 6;
    /** How far over or under the core's own place the mouth may be, blocks. */
    private static final int HEIGHT = 64;

    /** How far round its core a crater of this radius is looked over: out to where its ragged rim may stand. */
    static int reach(int craterR) {
        return Math.min(WIDEST, (int) Math.ceil(craterR * CraterShape.RIM_MOST) + 2);
    }

    /**
     * The mouth of a volcano's crater: the lake's highest block at its middle, or the open block over the floor's
     * middle; {@code summit} (the block over its core) where there is no crater to be read. {@code was}: the mouth found
     * before, kept while it is still well inside the lake, or null.
     */
    public static BlockPos find(ServerLevel level, BlockPos summit, int craterR, BlockPos was) {
        int r = reach(craterR), n = 2 * r + 1;
        int[] top = new int[n * n];
        boolean[] lava = new boolean[n * n];
        int[] heights = new int[2 * HEIGHT + 1];
        int lavas = 0, low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        LevelChunk chunk = null;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int i = (dx + r) * n + dz + r;
                top[i] = Integer.MIN_VALUE;
                if (dx * dx + dz * dz > r * r) continue;
                int x = summit.getX() + dx, z = summit.getZ() + dz;
                if (chunk == null || chunk.getPos().x != x >> 4 || chunk.getPos().z != z >> 4) {
                    chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                    if (chunk == null) continue;
                }
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
                if (Math.abs(y - summit.getY()) > HEIGHT) continue;
                BlockState s = chunk.getBlockState(m.set(x, y, z));
                top[i] = y;
                if (MoltenLavaBlock.melt(s)) {
                    lava[i] = true;
                    lavas++;
                    heights[y - summit.getY() + HEIGHT]++;
                }
                if (dx * dx + dz * dz <= craterR * craterR) {
                    low = Math.min(low, y);
                    high = Math.max(high, y);
                }
            }
        }
        int keep = was == null || Math.abs(was.getX() - summit.getX()) > r || Math.abs(was.getZ() - summit.getZ()) > r ? -1
                : (was.getX() - summit.getX() + r) * n + was.getZ() - summit.getZ() + r;
        if (lavas >= LEAST_LAVA) {
            // The lake alone, not the flow it spills down the mountain.
            int lowest = summit.getY() - HEIGHT + CraterMiddle.lowest(heights);
            for (int i = 0; i < lava.length; i++) lava[i] &= top[i] >= lowest;
            CraterMiddle.Found f = CraterMiddle.of(lava, n, keep);
            if (f != null && f.size() >= LEAST_LAVA) return at(summit, f.cell(), n, r, top[f.cell()]);
        }
        if (craterR < 3 || low == Integer.MAX_VALUE) return summit;
        // The floor: the lowest ground with room enough to be one. A shaft a player dug is no crater's floor.
        for (int y = low; y < high; y++) {
            boolean[] floor = new boolean[n * n];
            int count = 0;
            for (int i = 0; i < floor.length; i++) {
                int dx = i / n - r, dz = i % n - r;
                floor[i] = top[i] != Integer.MIN_VALUE && top[i] <= y + 1 && dx * dx + dz * dz <= craterR * craterR;
                if (floor[i]) count++;
            }
            if (count < LEAST_FLOOR) continue;
            CraterMiddle.Found f = CraterMiddle.of(floor, n, keep);
            if (f == null || f.size() < LEAST_FLOOR) continue;
            // Lowest at the edge of the circle: the mountain's own flank, not a floor with walls round it.
            for (int i = 0; i < floor.length; i++) {
                if (f.part()[i] > 0 && Math.hypot(i / n - r, i % n - r) > craterR - 1.5) return summit;
            }
            return at(summit, f.cell(), n, r, top[f.cell()] + 1);
        }
        return summit;
    }

    private static BlockPos at(BlockPos summit, int cell, int n, int r, int y) {
        return new BlockPos(summit.getX() + cell / n - r, y, summit.getZ() + cell % n - r);
    }
}
