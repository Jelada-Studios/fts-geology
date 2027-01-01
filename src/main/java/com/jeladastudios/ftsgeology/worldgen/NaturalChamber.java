// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.util.SeedHash;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * The water body under a hot spring or a geyser (NATURAL_CHAMBERS): a hollow of its own shape, not a box. Real
 * reservoirs are fractured, lobed bodies of water in the rock; this one is grown from the column over the heat bed,
 * layer by layer, out to the cells nearest a lobed, leaning outline, a few blocks each way.
 *
 * <p>Each layer holds exactly as many cells as the old square layer did ({@code (2 rad + 1)^2}) on average, its own
 * count rising to the middle and falling to the floor and roof, and the top layer of a geyser's (its air) exactly as many.
 * The water and the air a geyser's core measures are therefore what they were, and so is the pressure it builds; only the
 * shape changes. The column over the core is always in, so the pipe laid up from it starts in the water; the three by
 * three under it is always heat bed, which is the heat a core reads.</p>
 *
 * <p>Grown from the middle out, a cell at a time, the hollow is in one piece; it reaches at most {@code rad + 2} from the
 * column. Its walls are left as the rock they are where rock stands, and stopped with rock only where they would open
 * into a cave or water: sides, roof (but for the column) and any overhang; gravel or sand over its roof is stopped too.</p>
 */
public final class NaturalChamber {

    private NaturalChamber() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** How far a lobe reaches out and in, against the outline's mean, for the two-lobed and three-lobed parts. */
    static final double LOBE2 = 0.25, LOBE3 = 0.12;

    /** How far the hollow leans from its floor to its roof, blocks at most. */
    static final double LEAN = 1.2;

    /** How much each cell's own roughness counts against its distance, blocks. */
    static final double ROUGH = 0.6;

    /**
     * The cells of a hollow with {@code layers} layers over a core at x, y, z, as offsets {dx, dy, dz}, dy from 1. A
     * layer's count from {@link #layerCounts}.
     */
    public static List<int[]> cells(long seed, int x, int y, int z, int rad, int layers, boolean lastLayerExact) {
        int area = (2 * rad + 1) * (2 * rad + 1);
        int[] counts = layerCounts(area, layers, lastLayerExact);
        int limit = rad + 2;
        long h = SeedHash.hash(seed, x, z, 0xC4A3BEL);
        double a2 = SeedHash.rand01(SeedHash.mix(h)) * Math.PI * 2;
        double a3 = SeedHash.rand01(SeedHash.mix(h + 1)) * Math.PI * 2;
        double leanAngle = SeedHash.rand01(SeedHash.mix(h + 2)) * Math.PI * 2;
        double lean = LEAN * SeedHash.rand01(SeedHash.mix(h + 3));
        List<int[]> out = new ArrayList<>();
        for (int dy = 1; dy <= layers; dy++) {
            double t = layers == 1 ? 0 : (dy - 1) / (double) (layers - 1);
            double cx = Math.cos(leanAngle) * lean * t, cz = Math.sin(leanAngle) * lean * t;
            final int layer = dy;
            // Grown from the column outwards, nearest the outline first, so the layer is in one piece.
            PriorityQueue<double[]> frontier = new PriorityQueue<>((p, q) -> Double.compare(p[0], q[0]));
            LongOpenHashSet seen = new LongOpenHashSet();
            frontier.add(new double[]{-1, 0, 0});
            seen.add(key(0, 0));
            int taken = 0;
            while (!frontier.isEmpty() && taken < counts[dy - 1]) {
                double[] c = frontier.poll();
                int dx = (int) c[1], dz = (int) c[2];
                out.add(new int[]{dx, layer, dz});
                taken++;
                for (int[] n : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int nx = dx + n[0], nz = dz + n[1];
                    if (Math.abs(nx) > limit || Math.abs(nz) > limit || !seen.add(key(nx, nz))) continue;
                    frontier.add(new double[]{rank(seed, x + nx, y + layer, z + nz, nx - cx, nz - cz, a2, a3), nx, nz});
                }
            }
        }
        return out;
    }

    /** How near the outline a cell is: its distance from the layer's middle over the lobed outline, roughened. */
    static double rank(long seed, int wx, int wy, int wz, double ox, double oz, double a2, double a3) {
        double angle = Math.atan2(oz, ox);
        double outline = 1 + LOBE2 * Math.cos(2 * angle + a2) + LOBE3 * Math.cos(3 * angle + a3);
        double rough = (SeedHash.rand01(SeedHash.hash(seed, wx, wz, 0x5EEDL + wy)) - 0.5) * 2 * ROUGH;
        return Math.sqrt(ox * ox + oz * oz) / outline + rough;
    }

    /**
     * How many cells each layer holds: {@code area} a layer on average, fuller in the middle than at the floor and the
     * roof; with {@code lastLayerExact} the last layer is exactly {@code area} and the rest share the rest.
     */
    static int[] layerCounts(int area, int layers, boolean lastLayerExact) {
        int[] counts = new int[layers];
        int shaped = lastLayerExact ? layers - 1 : layers;
        if (lastLayerExact) counts[layers - 1] = area;
        if (shaped <= 0) return counts;
        double[] weight = new double[shaped];
        double sum = 0;
        for (int i = 0; i < shaped; i++) {
            double t = shaped == 1 ? 0.5 : i / (double) (shaped - 1);
            weight[i] = 0.75 + 0.5 * Math.sin(Math.PI * t);
            sum += weight[i];
        }
        int total = area * shaped, given = 0;
        for (int i = 0; i < shaped; i++) {
            counts[i] = Math.max(9, (int) Math.round(total * weight[i] / sum));
            given += counts[i];
        }
        // What rounding left over goes to (or comes off) the fullest layer.
        int mid = shaped / 2;
        counts[mid] = Math.max(9, counts[mid] + total - given);
        return counts;
    }

    /**
     * Builds the hollow over a core: a rock floor under its footprint, a solid magma bed under that (the three by three
     * under the core always), the core in a rock layer, then the water ({@code waterLayers} layers, air above them),
     * stopped with rock where it would open.
     */
    public static void build(ServerLevel level, BlockPos core, BlockState coreBlock, int rad, int layers, int waterLayers) {
        List<int[]> cells = cells(level.getSeed(), core.getX(), core.getY(), core.getZ(), rad, layers, waterLayers < layers);
        LongOpenHashSet in = new LongOpenHashSet();
        LongOpenHashSet foot = new LongOpenHashSet();
        for (int[] c : cells) {
            in.add(BlockPos.asLong(core.getX() + c[0], core.getY() + c[1], core.getZ() + c[2]));
            if (c[1] == 1) foot.add(key(c[0], c[2]));
        }
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) foot.add(key(dx, dz));

        // The floor, the bed and the core's layer, under the footprint.
        BlockState rock = Blocks.DEEPSLATE.defaultBlockState();
        for (long k : foot) {
            int dx = (int) (k >> 32), dz = (int) k;
            for (int ox = -1; ox <= 1; ox++) {
                for (int oz = -1; oz <= 1; oz++) put(level, core.offset(dx + ox, -2, dz + oz), rock(level, core.offset(dx + ox, -2, dz + oz)));
            }
            put(level, core.offset(dx, -1, dz), Blocks.MAGMA_BLOCK.defaultBlockState());
            put(level, core.offset(dx, 0, dz), rock(level, core.offset(dx, 0, dz)));
        }
        MagmaSealing.sealSlab(level, core.below(), rad + 3);
        level.setBlock(core, coreBlock, FLAGS);

        // The hollow, water up to its line and air over it.
        for (int[] c : cells) {
            BlockPos p = core.offset(c[0], c[1], c[2]);
            put(level, p, c[1] <= waterLayers ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        // Stopped where it would open: sides, roof but the column, and overhangs.
        for (int[] c : cells) {
            BlockPos p = core.offset(c[0], c[1], c[2]);
            for (Direction d : Direction.values()) {
                if (d == Direction.DOWN && c[1] == 1) continue;                 // the core's layer is under it
                if (d == Direction.UP && c[0] == 0 && c[2] == 0 && c[1] == layers) continue;   // the pipe goes up here
                BlockPos q = p.relative(d);
                if (in.contains(q.asLong())) continue;
                BlockState s = level.getBlockState(q);
                // Over it, gravel or sand would fall in: rock as well.
                if (s.isAir() || !s.getFluidState().isEmpty()
                        || d == Direction.UP && s.getBlock() instanceof net.minecraft.world.level.block.FallingBlock) put(level, q, rock(level, q));
            }
        }
    }

    private static BlockState rock(ServerLevel level, BlockPos p) {
        return com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, Blocks.DEEPSLATE.defaultBlockState());
    }

    private static void put(ServerLevel level, BlockPos p, BlockState state) {
        if (EruptionHandler.isPlayerPlaced(level.getBlockState(p))) return;
        level.setBlock(p, state, FLAGS);
    }

    private static long key(int dx, int dz) {
        return ((long) dx << 32) | (dz & 0xFFFFFFFFL);
    }
}
