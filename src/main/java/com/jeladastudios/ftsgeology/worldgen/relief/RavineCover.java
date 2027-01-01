// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * How high the carvers may cut beside water and houses in the relief world (WHOLE_WATERS). A ravine is cut by the game
 * without a look at what stands over it: a river's channel was left whole with a few blocks beside it, a lake's bed
 * alone, and a village's houses with two blocks round each, and the ravine went on past them in the open. It ended there
 * in an upright cut, and the lake stood over it behind a wall one block thick.
 *
 * <p>Each column near water or a house has a ceiling, the highest block a carver may take. Under the bed and its banks it
 * lies well below the bed; from there it climbs away from the water, slowly at first and then steeply, and at the end of
 * the reach nothing is left of it. So a ravine coming up to a river sinks under its own roof, passes below the bed as a
 * cave and rises to the open again on the other side, and the end of its mouth is a slope in the rock and no cut. A
 * ceiling that leaves less than {@link #COVER} blocks of ground over it is lifted, so no thin shell stays over the
 * opening, and how fast it climbs varies from place to place, so the mouth's edge does not repeat the river's line.</p>
 *
 * <p>Only the river network and the boxes of the chunk's own structure references are read, never a block of another
 * chunk: both sides of a chunk's border get the same ceiling.</p>
 */
final class RavineCover {

    /** How far out from the water's edge the ground is kept whole, and how far from it a ravine may be open again, in blocks. */
    static final int SIDE = 4, REACH = 20;
    /** The rock left under a river's or a lake's bed, or the sea's by its shore, in blocks. */
    static final int UNDER = 12;
    /** How far a lake's bed, or the sea's, is taken to lie under the water at the shore, in blocks. */
    private static final int SHORE = 2;
    /** The same as {@link #SIDE}, {@link #REACH} and {@link #UNDER} for the pieces of a village. */
    static final int PIECE_SIDE = 2, PIECE_REACH = StructureGround.REACH, PIECE_UNDER = 7;
    /** How far from a swamp's pool a ravine may be open again, in blocks ({@link SwampPools#apart}). */
    private static final double POOL_REACH = 8;
    /** The least ground left over a ravine that stays covered, in blocks. */
    static final int COVER = 5;
    /** How many blocks of loose sand or gravel the roof may grow downwards by, to end on something that holds. */
    private static final int LOOSE = 6;
    /** How much faster or slower than usual the ceiling climbs, and over how many blocks that varies. */
    private static final double VARIES = 0.3, VARIES_OVER = 7.0;

    private RavineCover() {}

    static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.WHOLE_WATERS);
    }

    /**
     * How far the ceiling has climbed {@code e} blocks past the strip that is kept whole, where {@code end} blocks past it
     * nothing is kept: about one in two at first, steeper further out, any height at the end.
     */
    static double rise(double e, double end) {
        if (e <= 0) return 0;
        if (e >= end) return 1e6;
        double s = e / end;
        return Math.min(1e6, (0.5 * e + 0.05 * e * e) / (1 - s * s * s * s));
    }

    /**
     * The first height the carvers are kept out of in a column whose ceiling is {@code ceiling} and whose ground's top
     * block is {@code top}; {@link Integer#MAX_VALUE} where the roof would be too thin to stand, and the column is left
     * to them.
     */
    static int keptFrom(double ceiling, int top) {
        return ceiling > top - COVER ? Integer.MAX_VALUE : (int) Math.floor(ceiling) + 1;
    }

    /**
     * The first height the carvers are kept out of in each column of a chunk, indexed as the fill's tops are; null where
     * no column has any.
     */
    static int[] of(ChunkAccess chunk, int[] top, StructureGround stands, boolean rivers) {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        boolean lake = rivers && RiverNetwork.lakeShore(minX + 8, minZ + 8, REACH + 12) != Double.MAX_VALUE;
        int[] sea = sea(minX, minZ, top);
        double[] pools = SwampPools.apart(chunk, top);
        int[] from = null;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int k = 0; k < 256; k++) {
            int x = minX + (k >> 4), z = minZ + (k & 15);
            double varies = 1 + VARIES * ValueNoise.noise(x + 443, z - 139, VARIES_OVER);
            double c = rivers ? water(x, z, lake, varies) : Double.MAX_VALUE;
            if (sea != null && top[k] >= ReliefGround.SEA - 1) {
                c = Math.min(c, ReliefGround.SEA - 1 - SHORE - UNDER + rise((offSea(sea, x, z) - SIDE) * varies, REACH - SIDE));
            }
            // A pool's water stands in the top block and its floor of mud under that.
            if (pools != null && pools[k] < POOL_REACH && top[k] >= ReliefGround.SEA) {
                c = Math.min(c, WaterFloor.under(top[k]) + rise(pools[k] * varies, POOL_REACH));
            }
            if (stands != null) {
                double d = stands.fromPiece(x, z);
                if (d < PIECE_REACH) {
                    c = Math.min(c, top[k] - 1 - PIECE_UNDER + rise((d - PIECE_SIDE) * varies, PIECE_REACH - PIECE_SIDE));
                }
            }
            if (c >= 1e5) continue;
            int f = keptFrom(c, top[k]);
            if (f == Integer.MAX_VALUE) continue;
            // The roof ends on something firm: loose sand over a cave falls in at the first block touched.
            for (int n = 0; n < LOOSE && chunk.getBlockState(at.set(x, f, z)).getBlock() instanceof FallingBlock; n++) f--;
            if (from == null) {
                from = new int[256];
                java.util.Arrays.fill(from, Integer.MAX_VALUE);
            }
            from[k] = f;
        }
        return from;
    }

    /** Blocks between the columns the sea is looked for at round a chunk. */
    private static final int SEA_STEP = 4;

    /**
     * The columns of the sea within {@link #REACH} of a chunk that has land, on a grid of {@link #SEA_STEP}, as x and z
     * after one another; null where there are none. The sea's own columns are kept whole by the generator; a ravine cut
     * in the shore beside them left the water behind a wall a block thick as a lake's.
     */
    private static int[] sea(int minX, int minZ, int[] top) {
        int highest = Integer.MIN_VALUE, lowest = Integer.MAX_VALUE;
        for (int t : top) {
            highest = Math.max(highest, t);
            lowest = Math.min(lowest, t);
        }
        // All of it sea, or so high over it that the shore is far off or a cliff the ravine may stand in.
        if (highest < ReliefGround.SEA - 1 || lowest > ReliefGround.SEA + REACH) return null;
        int[] out = new int[2 * 15 * 15];
        int n = 0;
        for (int x = minX - REACH; x <= minX + 16 + REACH; x += SEA_STEP) {
            for (int z = minZ - REACH; z <= minZ + 16 + REACH; z += SEA_STEP) {
                boolean in = x >= minX && x < minX + 16 && z >= minZ && z < minZ + 16;
                if ((in ? top[(x - minX) * 16 + z - minZ] : ReliefChunkGenerator.top(x, z)) >= ReliefGround.SEA - 1) continue;
                out[n++] = x;
                out[n++] = z;
            }
        }
        return n == 0 ? null : java.util.Arrays.copyOf(out, n);
    }

    /** How far a column is from the nearest of the sea's columns {@link #sea} found, a grid's step nearer, in blocks. */
    private static double offSea(int[] sea, int x, int z) {
        long best = Long.MAX_VALUE;
        for (int i = 0; i < sea.length; i += 2) {
            long dx = sea[i] - x, dz = sea[i + 1] - z;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return Math.max(0, Math.sqrt(best) - 0.5 * SEA_STEP);
    }

    /** The ceiling the river and the lake nearest to a column set over it. */
    private static double water(int x, int z, boolean lake, double varies) {
        double c = Double.MAX_VALUE;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() != Double.MAX_VALUE && !a.sunk()) {
            double e = a.lake() ? 0 : a.distance() - a.halfWidth() - SIDE;
            // From the deeper of the two floors: a pool under a fall goes well below the mean bed.
            double bed = Math.min(Math.min(a.bed(), a.water() - 1), a.lake() || e < 0 ? a.floor() : a.bed());
            c = bed - UNDER + rise(e * varies, REACH - SIDE);
        }
        if (lake && !a.lake()) {
            double[] w = RiverNetwork.lakeBeside(x, z, REACH);
            if (w != null) c = Math.min(c, w[1] - SHORE - UNDER + rise((w[0] - SIDE) * varies, REACH - SIDE));
        }
        int left = RiverNetwork.oxbowWater(x, z);
        if (left != Integer.MIN_VALUE) c = Math.min(c, left - SHORE - UNDER);
        return c;
    }
}
