// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;

/**
 * Standing water in the relief world's swamps (LOOSE_BORDERS): pools one block deep with a floor of mud and lily pads on
 * them. A pool's water takes the place of the top block of its ground, so it lies level with the turf round it.
 *
 * <p>The water is held by the ground itself. A column takes water only where none of its four neighbours' ground is lower
 * than its own: beside it there is then either ground as high as its water, or another pool's water at its very level,
 * and where the ground steps down a rim one block wide is left dry. That asks for five heights and nothing about the
 * other pools, so each chunk lays its own columns and they fit those of the next without a block of it being read. The
 * heights are the terrain's function's, as the half steps' ({@link SurfaceSlabs}).</p>
 *
 * <p>The heights say nothing about what was cut out of the ground afterwards. So the carvers keep under a pool and the
 * column beside it, by the pools' own noise ({@link #apart}); none lies beside a sinkhole or a sunk river's valley, nor
 * where the swamp ends in the next column; and none lies over a hollow with less than {@link WaterFloor#ROCK} blocks of
 * rock between (WHOLE_WATERS).</p>
 *
 * <p>Laid once the trees stand: none under a trunk or a root nor right beside one, none by a structure, and only on turf,
 * dirt or mud open to the sky.</p>
 */
public final class SwampPools {

    private SwampPools() {}

    /** The pools' size in blocks, that of the raggedness of their edge, and how much of the swamp they take. */
    private static final double SIZE = 26.0, EDGE = 7.0, RAGGED = 0.3, OVER = 0.4;
    /** One column of a pool in this many carries a lily pad where the pads grow thickest. */
    private static final double LILIES = 0.3;

    /** About how many blocks the pools' noise takes to fall by one: how far a column is from a pool, read off the noise. */
    private static final double FALLS = 12.0;

    /** Whether a pool would lie on a column if its ground holds one. */
    static boolean wanted(long seed, int x, int z) {
        return noise(seed, x, z) > OVER;
    }

    static double noise(long seed, int x, int z) {
        return Simplex.noise(seed ^ 0x5B0061L, x, z, SIZE) + RAGGED * Simplex.noise(seed ^ 0x5B0062L, x, z, EDGE);
    }

    /** How far a column is from a pool, in blocks, by the pools' noise at it and at the four beside it: nought beside one. */
    static double away(double own, double a, double b, double c, double d) {
        return Math.max(0.0, (OVER - Math.max(own, Math.max(Math.max(a, b), Math.max(c, d)))) * FALLS);
    }

    /** Which of a chunk's sixteen quarter columns are swamp at the ground, whose tops {@code top} gives. */
    private static boolean[] swamps(ChunkAccess chunk, java.util.function.IntBinaryOperator top) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        boolean[] swamp = null;
        for (int q = 0; q < 16; q++) {
            int x = x0 + (q >> 2) * 4 + 1, z = z0 + (q & 3) * 4 + 1;
            if (!chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(top.applyAsInt(x, z) + 1),
                    QuartPos.fromBlock(z)).is(net.minecraftforge.common.Tags.Biomes.IS_SWAMP)) continue;
            if (swamp == null) swamp = new boolean[16];
            swamp[q] = true;
        }
        return swamp;
    }

    /**
     * How far each column of a chunk's swamps is from where a pool may lie, in blocks and roughly, indexed as the fill's
     * tops are: nought in a pool and beside one. {@link Double#MAX_VALUE} outside the swamps; null where the
     * chunk has none. For the carvers, which come before the pools ({@link RavineCover}).
     */
    static double[] apart(ChunkAccess chunk, int[] top) {
        if (!WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS) || TfcCompat.active()) return null;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        boolean[] swamp = swamps(chunk, (x, z) -> top[(x - x0) * 16 + z - z0]);
        if (swamp == null) return null;
        long seed = Relief.seed();
        double[] n = new double[18 * 18];
        for (int k = 0; k < n.length; k++) n[k] = noise(seed, x0 + k / 18 - 1, z0 + k % 18 - 1);
        double[] out = new double[256];
        for (int c = 0; c < 256; c++) {
            int dx = c >> 4, dz = c & 15, k = (dx + 1) * 18 + dz + 1;
            if (!swamp[(dx >> 2) * 4 + (dz >> 2)]) {
                out[c] = Double.MAX_VALUE;
                continue;
            }
            out[c] = away(n[k], n[k - 1], n[k + 1], n[k - 18], n[k + 18]);
        }
        return out;
    }

    /** Whether the ground holds water a block deep at a column: none of the four beside it lies lower. */
    static boolean held(int own, int north, int east, int south, int west) {
        return north >= own && east >= own && south >= own && west >= own;
    }

    /** Whether a pool lies on a swamp's column of these heights, for the far view: nowhere in worlds made before them. */
    public static boolean lies(long seed, int x, int z, int own, int north, int east, int south, int west) {
        return own >= ReliefGround.SEA && held(own, north, east, south, west) && wanted(seed, x, z)
                && WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS);
    }

    /** Lays the pools of a chunk's swamps. */
    public static void lay(WorldGenLevel level, ChunkPos cp) {
        if (!WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS) || !Relief.active()) return;
        if (TfcCompat.active() || !GeologyWorld.isOwn(level.getLevel())) return;
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ(), sea = level.getSeaLevel();
        boolean[][] swamps = new boolean[9][];
        boolean[] swamp = swamps[4] = swamps(chunk, ReliefChunkGenerator::top);
        if (swamp == null) return;
        boolean whole = WorldgenRevision.has(WorldgenRevision.WHOLE_WATERS);
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                ChunkAccess c = level.getChunk(cp.x + ox, cp.z + oz, ChunkStatus.STRUCTURE_REFERENCES, false);
                if (c != null && SurfaceSlabs.structureIn(c)) return;
                if (whole && c != null && (ox == 0) != (oz == 0)) swamps[(ox + 1) * 3 + oz + 1] = swamps(c, ReliefChunkGenerator::top);
            }
        }
        long seed = Relief.seed();
        int minY = chunk.getMinBuildHeight() + 2;
        int[] g = new int[18 * 18];
        java.util.Arrays.fill(g, Integer.MIN_VALUE);
        boolean[] pool = new boolean[256];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        // First all the columns are chosen, then the water goes in, so that none is judged by another's.
        for (int c = 0; c < 256; c++) {
            int dx = c >> 4, dz = c & 15, x = x0 + dx, z = z0 + dz;
            if (!swamp[(dx >> 2) * 4 + (dz >> 2)] || !wanted(seed, x, z)) continue;
            int t = top(g, x0, z0, dx, dz);
            if (t < minY || t < sea || !held(t, top(g, x0, z0, dx, dz - 1), top(g, x0, z0, dx + 1, dz),
                    top(g, x0, z0, dx, dz + 1), top(g, x0, z0, dx - 1, dz))) continue;
            pool[c] = open(chunk, at, x, t, z) && firm(chunk, at, x0, z0, dx, dz, t)
                    && !com.jeladastudios.ftsgeology.worldgen.RiverWater.holdsWater(x, z, sea)
                    && (!whole || roofed(chunk, at, x, t, z) && sided(swamps, x0, z0, dx, dz));
        }
        for (int c = 0; c < 256; c++) {
            if (!pool[c]) continue;
            int dx = c >> 4, dz = c & 15, x = x0 + dx, z = z0 + dz, t = g[(dx + 1) * 18 + dz + 1];
            // What grew on the turf goes, a tall plant whole.
            for (int y = t + 2; y > t; y--) {
                if (!chunk.getBlockState(at.set(x, y, z)).isAir()) chunk.setBlockState(at, Blocks.AIR.defaultBlockState(), false);
            }
            chunk.setBlockState(at.set(x, t - 1, z), Blocks.MUD.defaultBlockState(), false);
            chunk.setBlockState(at.set(x, t, z), Blocks.WATER.defaultBlockState(), false);
            double pads = LILIES * ReliefGround.clamp(0.5 + 1.2 * Simplex.noise(seed ^ 0x5B0063L, x, z, 14.0), 0.0, 1.0);
            if (Scree.hash(seed, x, z, 0x5B) < pads) chunk.setBlockState(at.set(x, t + 1, z), Blocks.LILY_PAD.defaultBlockState(), false);
        }
    }

    /** Whether a column's ground is taken away after the heights are known: in a sinkhole, or over a river's cave. */
    private static boolean holed(int x, int z) {
        return com.jeladastudios.ftsgeology.worldgen.Dolines.covering(x, z) != null
                || com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x, z).sunk();
    }

    /**
     * Whether the far view leaves out a pool the heights allow, as {@link #sided} and {@link #roofed} do in the chunk: the
     * swamp ends in a column beside it, or it or one of those is over a hole. {@code swamp} says which columns are swamp.
     */
    public static boolean broken(int x, int z, java.util.function.BiPredicate<Integer, Integer> swamp) {
        if (!WorldgenRevision.has(WorldgenRevision.WHOLE_WATERS)) return false;
        if (!swamp.test(x, z) || holed(x, z)) return true;
        for (int k = 0; k < 4; k++) {
            int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
            if (!swamp.test(nx, nz) || holed(nx, nz)) return true;
        }
        return false;
    }

    /**
     * Whether a pool may lie at a column whose top block is at {@code top}, by the pools' noise and the ground's own biome:
     * for a lava lake that may be written by a chunk made before or after this one ({@link WaterFloor#overLavaLake}).
     */
    static boolean may(net.minecraft.world.level.WorldGenLevel level, int x, int z, int top) {
        return top >= ReliefGround.SEA && wanted(Relief.seed(), x, z) && WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS)
                && level.getLevel().getUncachedNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(top + 1), QuartPos.fromBlock(z))
                        .is(net.minecraftforge.common.Tags.Biomes.IS_SWAMP);
    }

    /** Whether a pool's floor lies on whole ground: no cave, shaft or lava within {@link WaterFloor#ROCK} blocks under it. */
    private static boolean roofed(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int t, int z) {
        for (int y = t - 2; y >= t - 1 - WaterFloor.ROCK; y--) {
            BlockState s = chunk.getBlockState(at.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        }
        return true;
    }

    /**
     * Whether the four columns beside a pool's keep their ground: all of them swamp, where the carvers know of the pools,
     * and those past the chunk's edge in no sinkhole and over no sunk river. Those inside it are looked at ({@link #firm}).
     */
    private static boolean sided(boolean[][] swamps, int x0, int z0, int dx, int dz) {
        for (int k = 0; k < 4; k++) {
            int nx = dx + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = dz + (k == 2 ? 1 : k == 3 ? -1 : 0);
            boolean[] s = swamps[((nx >> 4) + 1) * 3 + (nz >> 4) + 1];
            if (s == null || !s[((nx & 15) >> 2) * 4 + ((nz & 15) >> 2)]) return false;
            if ((nx | nz) >= 0 && nx < 16 && nz < 16) continue;
            if (holed(x0 + nx, z0 + nz)) return false;
        }
        return true;
    }

    /** The top block of the ground at a column of the chunk or of the ring round it, worked out once. */
    private static int top(int[] g, int x0, int z0, int dx, int dz) {
        int k = (dx + 1) * 18 + dz + 1;
        if (g[k] == Integer.MIN_VALUE) g[k] = ReliefChunkGenerator.top(x0 + dx, z0 + dz);
        return g[k];
    }

    private static boolean soil(BlockState s) {
        return s.is(BlockTags.DIRT) && !s.is(Blocks.MANGROVE_ROOTS) && !s.is(Blocks.MUDDY_MANGROVE_ROOTS);
    }

    /** Whether the column is turf or mud with nothing but air or a small plant on it, and firm ground under it. */
    private static boolean open(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int t, int z) {
        if (!soil(chunk.getBlockState(at.set(x, t, z)))) return false;
        for (int y = t + 1; y <= t + 2; y++) {
            BlockState s = chunk.getBlockState(at.set(x, y, z));
            if (!s.isAir() && !(s.getBlock() instanceof net.minecraft.world.level.block.BushBlock && s.getFluidState().isEmpty())) return false;
        }
        BlockState under = chunk.getBlockState(at.set(x, t - 1, z));
        return soil(under) || under.isSolidRender(chunk, at);
    }

    /**
     * Whether the neighbours inside the chunk are as the terrain's function has them, whole ground a cave or a crack has not
     * taken, and no trunk or root stands on them.
     */
    private static boolean firm(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x0, int z0, int dx, int dz, int t) {
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                int nx = dx + ox, nz = dz + oz;
                if (ox == 0 && oz == 0 || nx < 0 || nx > 15 || nz < 0 || nz > 15) continue;
                at.set(x0 + nx, t, z0 + nz);
                if ((ox == 0 || oz == 0) && !chunk.getBlockState(at).isSolidRender(chunk, at)) return false;
                BlockState on = chunk.getBlockState(at.setY(t + 1));
                if (on.is(BlockTags.LOGS) || on.is(Blocks.MANGROVE_ROOTS)) return false;
            }
        }
        return true;
    }
}
