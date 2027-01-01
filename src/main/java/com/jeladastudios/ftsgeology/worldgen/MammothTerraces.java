// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround;
import com.jeladastudios.ftsgeology.worldgen.relief.Simplex;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Yellowstone's Mammoth Hot Springs: a hillside built over with travertine, its terraces lobed and scalloped, pools of
 * every size spilling one into the next, some live with water and colour and most of them dry, white and grey.
 *
 * <p>The first Mammoth was the ordinary terrace stairs ({@link TravertineTerraces}) set on a grid every third chunk:
 * straight-backed rectangular pools in parallel rows down the slope, all facing one way. Here the whole hillside is one
 * surface worked out from the position alone. The ground's own height ({@link ReliefGround#groundAt}, what the chunk was
 * filled to) is raised by a deposit a few blocks thick that bulges over each cell of a jittered grid (the rimstone's
 * lobes), with a ragged edge; that surface is cut into steps one block high, or two where a coarser noise says so. So
 * the step edges run round the lobes in curves, not along the slope's contours in straight lines.</p>
 *
 * <p>A column is a pool where none of its four neighbours stands lower; where one does, it is the rim the water spills
 * over. Every column's step is worked out from the position alone, its neighbours' too (never read off their blocks),
 * so a chunk lays its own columns in any order and the pools along its edges hold with whatever its neighbours laid,
 * before or after. Which pools are live goes by lobe, and by a broad patch of the hillside, the way the real springs
 * move about over the years: a live pool has water and its rims the hot spring's colours; a dry one is travertine.</p>
 */
final class MammothTerraces {

    private MammothTerraces() {}

    /** How far round its spot Mammoth reaches, blocks: the deposit within about nine tenths, its whitened edge out to it. */
    static final int REACH = 80;
    /** The lobes' grid, blocks a cell. */
    private static final int CELL = 8;
    /** The deposit's thickness at its middle, and how much more a lobe's crown adds, blocks. */
    private static final double THICK = 1.4, LOBE = 1.8;
    /** The most a column is built up or cut down to its step, blocks; past that it is left as it was. */
    private static final int MOST_FILL = 6, MOST_CUT = 3;
    /** The share of lobes live with water in a live patch of the hillside. */
    private static final double LIVE = 0.55;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final long SALT = 0x3A33077EL;

    /** Lays Mammoth's share in one chunk; {@code x, z} its spot. Returns whether anything of it falls here. */
    static boolean chunk(ServerLevel level, ChunkPos cp, int x, int z) {
        double off = Math.hypot(cp.getMiddleBlockX() - x, cp.getMiddleBlockZ() - z);
        if (off > REACH + 12) return false;
        long seed = level.getSeed();
        // The steps of this chunk's columns and of the ring round them, all from the position. Worked out on the
        // ground as it is carved, never off the server thread's light tiles (which would give a neighbour another
        // answer for the same column); a stream's channel through the hillside is left out, its water as it was.
        int x0 = cp.getMinBlockX() - 1, z0 = cp.getMinBlockZ() - 1;
        int[] step = new int[18 * 18];
        boolean server = level.getServer() != null && level.getServer().isSameThread();
        if (server) ServerThreadGround.enterExact();
        try {
            for (int i = 0; i < 18; i++) {
                for (int j = 0; j < 18; j++) {
                    int px = x0 + i, pz = z0 + j;
                    double w = Math.hypot(px - x, pz - z) > REACH ? 0 : weight(seed, px, pz, x, z);
                    step[i * 18 + j] = w > 0 ? step(seed, px, pz, w) : Integer.MIN_VALUE;
                }
            }
        } finally {
            if (server) ServerThreadGround.exitExact();
        }
        BlockState rim = ModBlocks.TRAVERTINE_RIM.get().defaultBlockState();
        BlockState old = ModBlocks.TRAVERTINE.get().defaultBlockState();
        BlockState white = Blocks.CALCITE.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean any = false;
        // First every column built to its step, then the tops: a pool's water is laid only once the ground round it
        // in the chunk stands, and only where it does.
        boolean[] built = new boolean[18 * 18];
        for (int i = 1; i <= 16; i++) {
            for (int j = 1; j <= 16; j++) {
                int px = x0 + i, pz = z0 + j;
                double d = Math.hypot(px - x, pz - z) / REACH;
                if (d > 1) continue;
                int g = StepClear.bareY(level, px, pz);
                if (g == Integer.MIN_VALUE) continue;
                clearTrees(level, m, px, g, pz);
                int h = step[i * 18 + j];
                if (h == Integer.MIN_VALUE) {
                    // The whitened fringe past the deposit: old travertine over the soil, thinning out.
                    fringe(level, m, seed, px, g, pz, d, old, white);
                    continue;
                }
                if (h - g > MOST_FILL || g - h > MOST_CUT || TerrainProbe.hasFluidAbove(level, px, pz)
                        || TravertineTerraces.untouchable(level.getBlockState(m.set(px, g, pz)))) {
                    fringe(level, m, seed, px, g, pz, Math.min(d, 0.8), old, white);
                    continue;
                }
                any = true;
                built[i * 18 + j] = true;
                // Down to the step, then built up to it.
                for (int y = g; y > h; y--) put(level, m.set(px, y, pz), Blocks.AIR.defaultBlockState());
                for (int y = Math.min(g, h); y <= h; y++) put(level, m.set(px, y, pz), y == h ? white : old);
            }
        }
        for (int i = 1; i <= 16; i++) {
            for (int j = 1; j <= 16; j++) {
                if (!built[i * 18 + j]) continue;
                int px = x0 + i, pz = z0 + j, h = step[i * 18 + j];
                int lower = lowerSides(step, i, j, h);
                boolean live = live(seed, px, pz);
                if (lower == 0 && live && !holds(level, m, px, h, pz)) lower = 1;
                if (lower == 0) {
                    // A pool: water in a live one over a travertine floor, a floor of fresh white in a dry one.
                    if (live) put(level, m.set(px, h - 1, pz), old);
                    put(level, m.set(px, h, pz), live ? water : (SeedHash.rand01(SeedHash.hash(seed, px, pz, SALT + 3)) < 0.5 ? white : old));
                } else {
                    // A rim: where a live pool spills, the hot water's colours on it; a dry one is grey and white.
                    BlockState top;
                    if (live && liveBeside(seed, step, i, j, h, x0, z0)) {
                        double r = SeedHash.rand01(SeedHash.hash(seed, px, pz, SALT + 4));
                        top = r < 0.45 ? rim
                                : r < 0.7 ? ModBlocks.MICROBIAL_MAT_ORANGE.get().defaultBlockState()
                                : r < 0.85 ? ModBlocks.MICROBIAL_MAT_BROWN.get().defaultBlockState()
                                : Blocks.ORANGE_TERRACOTTA.defaultBlockState();
                    } else {
                        top = SeedHash.rand01(SeedHash.hash(seed, px, pz, SALT + 5)) < 0.35 ? old : white;
                    }
                    put(level, m.set(px, h, pz), top);
                }
            }
        }
        return any;
    }

    /**
     * How much of the deposit stands at a column, 0 off it to 1 well inside: round the spot, its edge ragged with the
     * ground's noise, and thinning towards it.
     */
    static double weight(long seed, int px, int pz, int x, int z) {
        double d = Math.hypot(px - x, pz - z) / REACH;
        double ragged = d + 0.22 * Simplex.fbm(seed ^ SALT, px, pz, 28, 2, 0.5);
        if (ragged >= 0.88) return 0;
        return Math.min(1, (0.88 - ragged) / 0.2);
    }

    /** The column's step: the top block's height, from the ground's own height, the deposit and its lobes. */
    static int step(long seed, int px, int pz, double weight) {
        double raw = ReliefGround.groundAt(px, pz);
        double base = com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity.cut(px, pz, raw);
        // A stream's channel: no step, so the deposit leaves its water alone and its pools rim against it.
        if (base < raw - 0.5) return Integer.MIN_VALUE;
        double dome = lobe(seed, px, pz);
        double s = base + weight * (THICK + LOBE * dome);
        // Steps of one block, two where the coarse noise says the hillside is steeper built.
        int q = Simplex.fbm(seed ^ (SALT + 1), px, pz, 30, 1, 0.5) > 0.25 ? 2 : 1;
        return (int) Math.floor(s / q) * q;
    }

    /** How high the lobe a column is on bulges there, 0 at its edge to 1 at its crown. */
    static double lobe(long seed, int px, int pz) {
        double[] n = nearest(seed, px, pz);
        return Math.max(0, 1 - n[0] / (CELL * 0.75));
    }

    /** The nearest lobe's crown to a column: {distance, the lobe's cell x, its cell z}. */
    private static double[] nearest(long seed, int px, int pz) {
        int cx = Math.floorDiv(px, CELL), cz = Math.floorDiv(pz, CELL);
        double best = Double.MAX_VALUE;
        int bx = cx, bz = cz;
        for (int a = cx - 1; a <= cx + 1; a++) {
            for (int b = cz - 1; b <= cz + 1; b++) {
                long h = SeedHash.hash(seed ^ (SALT + 2), a, b, 0x1EL);
                double fx = a * CELL + CELL * (0.15 + 0.7 * SeedHash.rand01(h));
                double fz = b * CELL + CELL * (0.15 + 0.7 * SeedHash.rand01(h * 31 + 7));
                double dd = Math.hypot(px + 0.5 - fx, pz + 0.5 - fz);
                if (dd < best) {
                    best = dd;
                    bx = a;
                    bz = b;
                }
            }
        }
        return new double[]{best, bx, bz};
    }

    /** Whether the lobe a column is on is live with water: in a live patch of the hillside, a share of its lobes. */
    static boolean live(long seed, int px, int pz) {
        if (Simplex.fbm(seed ^ (SALT + 6), px, pz, 45, 1, 0.5) < -0.1) return false;
        double[] n = nearest(seed, px, pz);
        return SeedHash.rand01(SeedHash.hash(seed ^ (SALT + 7), (int) n[1], (int) n[2], 0x11L)) < LIVE;
    }

    /**
     * Whether the four sides of a pool at {@code h} stand as high as its water, where they can be read: in the chunk
     * (built by now), or in a neighbour already loaded; a side not loaded yet is taken at its step, which is worked out
     * as this chunk's are.
     */
    private static boolean holds(ServerLevel level, BlockPos.MutableBlockPos m, int px, int h, int pz) {
        int[][] side = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] s : side) {
            int sx = px + s[0], sz = pz + s[1];
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, sx, sz)) continue;
            BlockState b = level.getBlockState(m.set(sx, h, sz));
            if (b.getFluidState().isEmpty() && !b.isFaceSturdy(level, m, net.minecraft.core.Direction.UP)) return false;
        }
        return true;
    }

    /** How many of a column's four neighbours stand lower than it (outside the deposit, none). */
    private static int lowerSides(int[] step, int i, int j, int h) {
        int n = 0;
        int[][] side = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] s : side) {
            int a = i + s[0], b = j + s[1];
            // Past the ring worked out (a neighbour's neighbour): not known, taken as lower, so no pool is laid on it.
            int v = a < 0 || a > 17 || b < 0 || b > 17 ? Integer.MIN_VALUE : step[a * 18 + b];
            // Past the deposit's edge counts as lower: the pool's water must not stand against unbuilt ground.
            if (v == Integer.MIN_VALUE || v < h) n++;
        }
        return n;
    }

    /** Whether a rim holds up a live pool beside it, at its own step. */
    private static boolean liveBeside(long seed, int[] step, int i, int j, int h, int x0, int z0) {
        int[][] side = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] s : side) {
            int a = i + s[0], b = j + s[1];
            if (step[a * 18 + b] != h) continue;
            if (lowerSides(step, a, b, h) == 0 && live(seed, x0 + a, z0 + b)) return true;
        }
        return false;
    }

    /** The edge past the deposit: old travertine and calcite over the soil, thinning out to grass. */
    private static void fringe(ServerLevel level, BlockPos.MutableBlockPos m, long seed, int px, int g, int pz, double d,
                               BlockState old, BlockState white) {
        double edge = d + 0.2 * (SeedHash.rand01(SeedHash.hash(seed, px >> 2, pz >> 2, SALT + 8)) - 0.5) * d;
        if (edge > 0.95) return;
        BlockState top = level.getBlockState(m.set(px, g, pz));
        if (!top.is(Blocks.GRASS_BLOCK) && !top.is(Blocks.DIRT) && !top.is(Blocks.PODZOL) && !top.is(Blocks.COARSE_DIRT)) return;
        boolean pale = SeedHash.rand01(SeedHash.hash(seed, px, pz, SALT + 9)) < 0.3;
        put(level, m.set(px, g, pz), pale ? white : old);
        if (level.getBlockState(m.set(px, g - 1, pz)).is(Blocks.DIRT)) put(level, m, old);
    }

    /** No tree stands on the hillside: the hot water killed them long ago. */
    private static void clearTrees(ServerLevel level, BlockPos.MutableBlockPos m, int px, int g, int pz) {
        StepClear.off(level, px, g, pz);
        for (int y = g + 1; y < g + 30; y++) {
            BlockState t = level.getBlockState(m.set(px, y, pz));
            if (t.isAir()) continue;
            if (!TerrainProbe.isTreePart(t) && !TerrainProbe.isVegetation(t)) break;
            int flags = com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(t);
            level.setBlock(m, Blocks.AIR.defaultBlockState(), flags);
            TerrainProbe.dropUnheldAbove(level, m, flags);
        }
    }

    private static void put(ServerLevel level, BlockPos p, BlockState s) {
        BlockState was = level.getBlockState(p);
        if (was == s || TravertineTerraces.untouchable(was)) return;
        level.setBlock(p, s, FLAGS);
    }
}
