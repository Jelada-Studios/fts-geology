// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A hot spring's pool as worlds made since {@code WorldgenRevision.SPRING_FORM} have it, as a real one stands: full to
 * the brim, a small pool level with the ground round it, a big one (stage three and four) a block over it on a low mound
 * of its own crust that it has built out round itself; a shelf a block deep round a funnel that deepens to its middle,
 * where the deep water shows blue; the whole of it lined with the spring's own deposit, so no cave under it drains it;
 * a rim of crust at the water line with a tooth here and there, half a block high where the world has half steps; and its colours out along the way its water runs off,
 * bare by the water, then yellow, orange, brown and, where it has cooled, green.
 *
 * <p>Built solid first and water last, from the bottom up: the liner and the rim stand before any water is set beside
 * them, and nothing solid is ever set where water stands without the water being taken up first, so Flowing Fluids has
 * nothing to push out (see BoilScars). Where the ground is natural it is built on, never dug under, outside the pool and
 * its funnel: the mound only adds, and the bank is only trimmed down to the water where it stands a block or two over it
 * within a few blocks of the rim.</p>
 */
public final class SpringForm {

    private SpringForm() {}

    /** No neighbour shape updates: at the edge of the loaded area they load the next chunk on the server thread. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * How far a stage three or four pool's water stands over the ground round it: the mound its crust has built. The one
     * number to change if the mound looks wrong in game: at 0 every pool is flush with the ground.
     */
    public static final int MOUND = 1;

    /** Water blocks in a pool's deepest column, by stage. */
    private static final int[] FUNNEL = {2, 3, 5, 7, 8};

    /** The deepest a funnel goes, whatever its stage. */
    public static final int FUNNEL_CAP = 8;

    /** How far past the rim a pool's apron of crust reaches, by stage. */
    private static final int[] APRON = {0, 0, 4, 8, 12};

    /**
     * How far out from the rim the bank is trimmed down to the water, and how much higher than that a bank may stand to be
     * trimmed; past it the bank is eased back a block a block, so a pool cut into a slope leaves no wall over it.
     */
    static final int BANK = 3, BANK_RISE = 4;

    /** The most warm beds a pool has, all of them in its funnel. */
    static final int MAX_BEDS = 5;

    /** One warm bed per this many cells of pool, up to {@link #MAX_BEDS}. */
    private static final int CELLS_PER_BED = 12;

    /** Half the angle, degrees, the colours run out along the overflow over; elsewhere only the apron and a pale halo. */
    static final double SECTOR = 40.0;

    /** How far from the vent a pool looks past ground it cannot stand on. */
    private static final double VENT_CLEAR = 3.0;

    /** How far above the water line a pool clears its overburden. */
    private static final int OVERBURDEN_CUT = 3;

    /** The most the apron builds up on the ground under it, blocks. */
    private static final int APRON_FILL = 6;

    /** The most a rim is walled down to the ground below it. */
    private static final int RIM_WALL = 6;

    /** The most a rim or an apron is walled or built up where the ground was made up first (SPRING_FOOTING). */
    private static final int FOOT_WALL = 3;

    /** How far out from a pool's edge a bank is made up under it, blocks, and the highest it is made up (SPRING_FOOTING). */
    private static final int SKIRT_REACH = 14, SKIRT_MOST = 10;

    /** How wide each of the terraces round a pool is, blocks (FITTED_SPRINGS). */
    private static final int TREAD = 2;

    /** How far a pool's wobbled edge can reach, as a multiple of its radius. */
    private static final double MAX_WOBBLE = 1.34;

    /** The colour bands of a stage four pool, blocks out from the water: bare to 2, yellow to 6, orange 11, brown 17, green 21. */
    private static final double[] BAND_EDGES = {2.5, 6.5, 11.5, 17.5, 21.5};

    /** How wide the bands are at each stage, against a stage four pool's. */
    private static final double[] BAND_SCALE = {0.4, 0.55, 0.8, 1.0, 1.5};

    // === The ringed pool (RINGED_POOLS) ======================================

    /** The share of big silica pools ringed in colour away from a basin's floor, and on it. */
    static final double RINGED_SHARE = 0.35, RINGED_SHARE_BASIN = 0.80;

    /**
     * A ringed pool's bands, blocks out from the water along its overflow for a stage four pool: a bare lip to 1.2 (not
     * scaled), yellow to 5, orange to 9.5, brown to 15.5, green to 21.5. Shorter round the pool's sides and far side by
     * {@link #RING_BACK}, longer down its fingers.
     */
    private static final double[] RING_EDGES = {1.2, 5.0, 9.5, 15.5, 21.5};

    /** How long a ringed pool's bands are on its far side, against down its overflow. */
    static final double RING_BACK = 0.4;

    /** How far round from the overflow, as the cosine of the angle, green still ends the bands; past it they end in brown. */
    private static final double GREEN_COS = 0.35;

    /** The fewest and most fingers of colour a ringed pool has, and how wide one is at its middle, radians each way. */
    private static final int FINGERS_MIN = 9, FINGERS_MAX = 13;
    private static final double FINGER_HALF = 0.07;

    /** How far a ringed pool's grid reaches past its bands' longest, for the wobble. */
    private static final double RING_SLACK = 1.1;

    /** How long the dry streak runs at most, steps. */
    private static final int STREAK = 40;

    /**
     * How far from its vent, each way, a pool's streak and stream are laid: a stage four pool's never reach it. A giant's
     * ran on into a chunk past the ground its site's chunk holds, loading it, or writing into it whichever way it came.
     */
    public static final int RUN_BOUND = 53;

    /** How far from its vent a pool's build reads or writes at most, each way: the run's end and the column beside it. */
    public static final int WRITE_REACH = RUN_BOUND + 1;

    // === The water rule, shared with the spring's line ======================

    /** How far over its datum (the ground round it) a pool of this stage stands its water: 0 for one or two, the mound for three and four. */
    public static int lift(int stage) {
        return stage >= 3 ? MOUND : 0;
    }

    /** Water blocks in the deepest column of a pool of this stage: 2, 3, 5, 7. */
    public static int funnelDepth(int stage) {
        return Math.min(FUNNEL_CAP, FUNNEL[Mth.clamp(stage, 1, HotSpringShape.GIANT_STAGE) - 1]);
    }

    /** How far past the rim the apron of a pool of this stage reaches: none at one or two, 4 at three, 8 at four. */
    public static int apronReach(int stage) {
        return APRON[Mth.clamp(stage, 1, HotSpringShape.GIANT_STAGE) - 1];
    }

    /**
     * How far from its vent a pool's own water may stand when it is built at this stage (SPRING_SPACING), blocks: the
     * widest wobbled edge of the stage it grows from and a block more, or, built again at the stage it stands at (after a
     * quake, a refill), of that stage. Water further out is a neighbour's, never taken up into this pool or turned to its
     * crust. A pool arrives and grows with its trees cleared and is built again without, which is how the two are told
     * apart ({@link HotSpringShape#build}).
     *
     * @param growing whether the pool is coming up or growing a stage, rather than built again as it was
     */
    static int ownReach(int stage, boolean growing) {
        return (int) Math.ceil(HotSpringShape.radiusFor(growing ? stage - 1 : stage) * MAX_WOBBLE) + 1;
    }

    /**
     * Water blocks in one column of a pool: a block on the shelf, deeper towards the funnel's middle, each step down a
     * ring a block narrower; never deeper than a block in the row along the edge, so the shelf goes all the way round.
     *
     * @param funnel     the pool's deepest
     * @param fromCentre blocks from the funnel's middle
     * @param fromEdge   1 for a cell on the pool's edge, 2 for the next row in, and so on
     */
    public static int columnDepth(int funnel, double fromCentre, int fromEdge) {
        if (fromEdge < 2) return 1;
        return Mth.clamp(funnel - (int) Math.round(fromCentre), 1, FUNNEL_CAP);
    }

    /** Where the untouched ring round a pool of this stage starts, blocks from its vent: past its edge, its apron and its bank. */
    static int ringInner(int stage) {
        int r = HotSpringShape.radiusFor(stage);
        return (int) Math.ceil(r * MAX_WOBBLE) + Math.max(apronReach(stage), BANK) + 2;
    }

    /**
     * How far from its vent the land's own half steps are taken off under a pool of this stage (StepClear), blocks: out
     * past its widest edge, its apron, the bank made up under it and its pale halo, and past the ring its level is read
     * from. The colours down its overflow run on further, and take off what lies under them as they are laid.
     */
    public static int footprint(int stage) {
        int s = Mth.clamp(stage, 1, HotSpringShape.GIANT_STAGE);
        int edge = (int) Math.ceil(HotSpringShape.radiusFor(s) * MAX_WOBBLE);
        return Math.min(WRITE_REACH, Math.max(ringInner(s) + 2, edge + Math.max(SKIRT_REACH, apronReach(s) + 2 + s) + 1));
    }

    /** How far from its vent a pool of this stage reaches with its rim and its apron at the widest, blocks. */
    public static int apronEdge(int stage) {
        return (int) Math.ceil(HotSpringShape.radiusFor(stage) * MAX_WOBBLE) + apronReach(stage) + 2;
    }

    /**
     * The datum the ground round a pool of this stage gives: the median top of the untouched ring outside its edge, apron
     * and bank, so neither a pool's own mound nor its trimmed bank is ever read as the ground it stands on (a re-siting
     * after a quake would otherwise raise the pool a block each time). {@link Integer#MIN_VALUE} where it cannot be read.
     */
    public static int datumAt(ServerLevel level, int x, int z, int stage) {
        int[] ring = ring(level, x, z, stage);
        return ring == null ? Integer.MIN_VALUE : ring[0];
    }

    /**
     * The way a pool here spills: the bearing, radians, of the lowest sixteenth of the untouched ring round it, the ring
     * of the biggest stage whatever the stage, so a pool growing keeps the way it spilled. On level ground, a bearing of
     * the place's own.
     */
    public static double flowBearing(ServerLevel level, int x, int z, int stage) {
        // A giant's own ring, outside its wider apron; every other stage the biggest's, as before.
        int[] ring = ring(level, x, z, Math.max(HotSpringShape.MAX_STAGE, stage));
        if (ring == null || ring[1] < 0) return placeBearing(x, z);
        return -Math.PI + (ring[1] + 0.5) * (Math.PI * 2 / 16);
    }

    private static double placeBearing(int x, int z) {
        long h = com.jeladastudios.ftsgeology.util.SeedHash.hash(0x51A7E0L, x, z, 0x0B1E5L);
        return -Math.PI + com.jeladastudios.ftsgeology.util.SeedHash.rand01(h) * Math.PI * 2;
    }

    /**
     * The ground heights of the untouched ring round a pool of this stage, sorted, or null when too little of it is read:
     * read again after a quake, to tell a ring the fault split from one that moved as a block (round 267).
     */
    public static int[] ringHeights(ServerLevel level, int x, int z, int stage) {
        int inner = ringInner(stage), outer = inner + 2;
        it.unimi.dsi.fastutil.ints.IntArrayList heights = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 < inner * inner || d2 > outer * outer) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g != Integer.MIN_VALUE) heights.add(g);
            }
        }
        if (heights.size() < 8) return null;
        int[] out = heights.toIntArray();
        java.util.Arrays.sort(out);
        return out;
    }

    /** How far apart the middle half of sorted heights stands, in blocks (the interquartile range). */
    public static int spread(int[] sorted) {
        return sorted[(sorted.length * 3) / 4] - sorted[sorted.length / 4];
    }

    /** The smallest step between two sides of a ring that counts as a fault through it, and the smaller side's least share. */
    static final int SPLIT_STEP = 2;
    static final double SPLIT_SHARE = 0.2;

    /**
     * A ring a fault cut in two, from its sorted heights: the median of the side the bigger share stands on, then of the
     * other, or null when the ring is whole (no step of {@link #SPLIT_STEP} between neighbouring heights with at least
     * {@link #SPLIT_SHARE} of the ring on either side). Where the two shares are near even (the fault runs by the vent),
     * the lower side first: water goes to the low side.
     */
    public static int[] splitSides(int[] sorted) {
        int n = sorted.length, at = -1, gap = SPLIT_STEP - 1;
        for (int i = 1; i < n; i++) {
            int g = sorted[i] - sorted[i - 1];
            if (g > gap) {
                gap = g;
                at = i;
            }
        }
        if (at < 0) return null;
        int lowN = at, highN = n - at;
        if (lowN < n * SPLIT_SHARE || highN < n * SPLIT_SHARE) return null;
        int low = sorted[lowN / 2], high = sorted[at + highN / 2];
        // The high side first only when it clearly holds the vent (65% or more of the ring); else the low.
        return highN >= n * 0.65 ? new int[]{high, low} : new int[]{low, high};
    }

    /** The ring's median ground and its lowest sixteenth (-1 on level ground), or null when too little of it is read. */
    private static int[] ring(ServerLevel level, int x, int z, int stage) {
        int inner = ringInner(stage), outer = inner + 2;
        List<Integer> heights = new ArrayList<>();
        long[] sum = new long[16];
        int[] count = new int[16];
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 < inner * inner || d2 > outer * outer) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE) continue;
                heights.add(g);
                int s = Math.floorMod((int) Math.floor((Math.atan2(dz, dx) + Math.PI) / (Math.PI * 2) * 16), 16);
                sum[s] += g;
                count[s]++;
            }
        }
        if (heights.size() < 8) return null;
        heights.sort(null);
        int median = heights.get(heights.size() / 2);
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        int lowest = -1;
        // The first of equals from a place's own sixteenth, so level ground does not always spill one way.
        int start = (int) Math.floorMod(com.jeladastudios.ftsgeology.util.SeedHash.hash(0x5EC7L, x, z, 0x16L), 16L);
        for (int i = 0; i < 16; i++) {
            int s = (start + i) & 15;
            if (count[s] == 0) continue;
            double mean = (double) sum[s] / count[s];
            high = Math.max(high, mean);
            if (mean < low - 0.25) {
                low = mean;
                lowest = s;
            }
        }
        if (high - low < 0.5) lowest = -1;
        return new int[]{median, lowest};
    }

    // === Building ===========================================================

    /** Logs why a pool could not be built here, at debug level. */
    private static List<BlockPos> refuse(int x, int z, int stage, String why, int waterY, int cells) {
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Spring form refused at {},{} stage {}: {} (water {}, {} cells)",
                x, z, stage, why, waterY == Integer.MIN_VALUE ? "none" : waterY, cells);
        return List.of();
    }

    /** Pools built, and water cells found with an open side once built (should stay 0), for the cost readout. */
    private static final java.util.concurrent.atomic.LongAdder BUILT = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder OPEN = new java.util.concurrent.atomic.LongAdder();

    public static String summary() {
        return "spring forms built: " + BUILT.sum() + ", water cells left open: " + OPEN.sum();
    }

    /**
     * Builds the pool of a spring at this stage over its vent. Same arguments and answer as {@link HotSpringShape#build}.
     *
     * @param datumY the ground round the spring, measured once ({@link #datumAt}); {@link Integer#MIN_VALUE} reads it here
     */
    public static List<BlockPos> build(ServerLevel level, int x, int z, int stage, int datumY, boolean clearTrees) {
        // The half steps of the ground it leaves alone come back when it stands.
        try (LiftedSteps steps = LiftedSteps.open(level, true)) {
            return form(level, x, z, stage, datumY, clearTrees);
        }
    }

    private static List<BlockPos> form(ServerLevel level, int x, int z, int stage, int datumY, boolean clearTrees) {
        stage = Mth.clamp(stage, 1, HotSpringShape.GIANT_STAGE);
        int radius = stage >= HotSpringShape.GIANT_STAGE ? GiantPools.radiusAt(level, x, z) : HotSpringShape.radiusFor(stage);
        // First, before a height is read: the land's own half steps go from under all of it, or the pool is cut off along
        // them and its rim left in pieces. Every stage and every rebuild; a player's slab stays, and is built round.
        StepClear.disc(level, x, z, footprint(stage));
        // The vents that stand where the pool, its rim and its apron will: outside them a vent keeps its place.
        SteamVents.clear(level, x, z, apronEdge(stage) + 1);
        int datum = datumY != Integer.MIN_VALUE ? datumY : datumAt(level, x, z, 1);
        if (datum == Integer.MIN_VALUE) return refuse(x, z, stage, "no reading of the ground", datum, 0);
        int w = datum + lift(stage);
        // A basin at or under the waterline drains into the sea the moment anything updates it.
        if (w <= level.getSeaLevel() + 1) return refuse(x, z, stage, "at or under the waterline", w, 0);

        boolean trav = ThermalDeposit.travertine(level, x, z);
        BlockState dep = (trav ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
        boolean ringed = ringed(level, x, z, stage, trav);
        // A travertine pool has no microbial colours at all since RINGED_POOLS: cream and grey crust, its streak too.
        boolean plain = trav && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RINGED_POOLS);
        int apron = apronReach(stage);
        if (clearTrees) HotSpringSites.clearCanopy(level, x, z, radius + apron + 12);

        // SPRING_SPACING: how far from the vent this pool's own water may stand; everywhere before.
        int ownReach = SurfaceFeatures.spaced() ? ownReach(stage, clearTrees) : Integer.MAX_VALUE / 2;
        List<BlockPos> pool = HotSpringShape.fillHoles(poolCells(level, x, z, radius, w, ownReach), w);
        // A post in the water with a player's block on it is a pier's or a wall's: the pool stands round it. A block by
        // itself in the water is one thrown in, and is flushed out as ever.
        pool.removeIf(p -> (p.getX() != x || p.getZ() != z) && kept(level, p) && kept(level, p.above()));
        if (pool.size() < 4) return refuse(x, z, stage, "nowhere to put a pool", w, pool.size());

        // A grid round the pool, out as far as its colours reach.
        double scale = BAND_SCALE[stage - 1];
        int reach = (int) Math.ceil(BAND_EDGES[4] * scale * (ringed ? RING_SLACK : 1.0)) + 2;
        int margin = Math.max(reach, apron + 2);
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : pool) {
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
        }
        Grid g = new Grid(minX - margin, minZ - margin, maxX - minX + 1 + 2 * margin, maxZ - minZ + 1 + 2 * margin);
        for (BlockPos p : pool) g.in[g.at(p.getX(), p.getZ())] = true;
        g.measure();
        // The ground as it stands before anything is written: what the bank, the mound and the paint are laid against.
        int[] nat = new int[g.w * g.h];
        for (int i = 0; i < nat.length; i++) nat[i] = StepClear.bareY(level, g.x0 + i % g.w, g.z0 + i / g.w);

        // The funnel's middle, off the vent by a block either way in a big pool.
        RandomSource dice = SiteDice.of(level);
        int fx = x, fz = z;
        if (stage >= 3) {
            int ox = x + dice.nextInt(3) - 1, oz = z + dice.nextInt(3) - 1;
            if (g.inside(ox, oz) && g.in[g.at(ox, oz)] && g.edge[g.at(ox, oz)] >= 3) {
                fx = ox;
                fz = oz;
            }
        }
        int funnel = funnelDepth(stage);
        int[] depth = new int[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            BlockPos p = pool.get(i);
            double d = Math.sqrt((double) (p.getX() - fx) * (p.getX() - fx) + (double) (p.getZ() - fz) * (p.getZ() - fz));
            depth[i] = columnDepth(funnel, d, g.edge[g.at(p.getX(), p.getZ())]);
        }
        Set<Long> water = new HashSet<>();
        for (int i = 0; i < pool.size(); i++) {
            BlockPos p = pool.get(i);
            for (int y = w - depth[i] + 1; y <= w; y++) water.add(BlockPos.asLong(p.getX(), y, p.getZ()));
        }

        // 1. Water an earlier stage left outside this one, on its own crust, is taken up first.
        clearStray(level, x, z, radius, w, g, ownReach);

        // 2. Over the pool and its bank, the ground is opened to the water line.
        for (BlockPos p : pool) {
            for (int y = w + 1; y <= w + OVERBURDEN_CUT; y++) {
                BlockPos q = new BlockPos(p.getX(), y, p.getZ());
                if (!holdsOther(level, q, water)) clearNatural(level, q);
            }
        }
        for (int i = 0; i < nat.length; i++) {
            if (g.in[i] || nat[i] == Integer.MIN_VALUE) continue;
            double d = g.out[i] / 3.0;
            int allowed = w + Math.max(0, (int) Math.ceil(d - 0.01) - BANK);
            if (allowed > w + BANK_RISE || nat[i] <= allowed || nat[i] > allowed + BANK_RISE) continue;
            int cx = g.x0 + i % g.w, cz = g.z0 + i / g.w;
            if (TerrainProbe.hasFluidAbove(level, cx, cz)) continue;
            boolean keep = false;
            for (int y = allowed + 1; y <= nat[i] && !keep; y++) {
                BlockPos q = new BlockPos(cx, y, cz);
                keep = EruptionHandler.isPlayerPlaced(level.getBlockState(q)) || holdsOther(level, q, water) || kept(level, q);
            }
            if (keep) continue;
            BlockState topState = level.getBlockState(new BlockPos(cx, nat[i], cz));
            StepClear.clear(level, cx, nat[i], cz, 2);
            for (int y = nat[i]; y > allowed; y--) clearNatural(level, new BlockPos(cx, y, cz));
            // The grass or whatever topped the bank goes back on top of it.
            BlockPos top = new BlockPos(cx, allowed, cz);
            if (!topState.hasBlockEntity() && !EruptionHandler.isPlayerPlaced(topState) && !level.getBlockState(top).isAir()) {
                level.setBlock(top, topState, FLAGS);
            }
            nat[i] = allowed;
        }

        // 2b. Where the ground falls away round the pool (SPRING_FOOTING), it is made up first with a grassed bank: under the
        //     apron a block under its crust, past it a block down a block out. The rim and the apron then stand on it.
        boolean footing = HotSpringSites.footing();
        double phase = footing ? dice.nextDouble() * Math.PI * 2 : 0;
        if (footing) skirt(level, g, nat, w, apron, x, z, phase, margin, dep);
        int rimWall = footing ? FOOT_WALL : RIM_WALL, apronFill = footing ? FOOT_WALL : APRON_FILL;

        // 3. Solid before water: the liner round every water cell below the line, the rim at it, then each floor. The beds
        //    an earlier stage left are retired first, or one buried under the new floor would go on steaming.
        for (BlockPos p : pool) {
            for (int y = w - FUNNEL_CAP - 4; y <= w; y++) {
                BlockPos q = new BlockPos(p.getX(), y, p.getZ());
                if (level.getBlockState(q).is(ModBlocks.HOT_SPRING.get())) setSolid(level, q, dep);
            }
        }
        Direction[] sides = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        // The spring's pipe under the vent (SPRING_PIPES) is its own water: never floored over below the floor, as the
        // pipe is bored back up to it once the pool is built (HotSpringSites.joinConduit).
        boolean pipes = HotSpringSites.pipes();
        boolean rills = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_RILLS);
        for (long k : water) {
            BlockPos p = BlockPos.of(k);
            for (Direction d : sides) {
                BlockPos q = p.relative(d);
                if (water.contains(q.asLong())) continue;
                net.minecraft.world.level.material.FluidState f = level.getBlockState(q).getFluidState();
                // The river's still water beside the rim is the pool's own overflow running off (SPRING_RILLS).
                if (rills && f.getType() instanceof com.jeladastudios.ftsgeology.fluid.RiverWaterFluid) continue;
                // Another pool's still water beside it: the two meet, and its water holds this one's.
                if (f.isSource() && f.is(net.minecraft.tags.FluidTags.WATER)) continue;
                setSolid(level, q, dep);
            }
        }
        // The rim walled down to the ground where that falls away below it, so it does not hang.
        for (int i = 0; i < nat.length; i++) {
            if (g.in[i] || !g.rim[i] || nat[i] == Integer.MIN_VALUE) continue;
            int cx = g.x0 + i % g.w, cz = g.z0 + i / g.w;
            for (int y = Math.max(nat[i] + 1, w - rimWall); y < w; y++) {
                BlockPos q = new BlockPos(cx, y, cz);
                if (open(level.getBlockState(q))) setSolid(level, q, dep);
            }
        }
        for (int i = 0; i < pool.size(); i++) {
            BlockPos p = pool.get(i);
            int floorY = w - depth[i];
            int gi = g.at(p.getX(), p.getZ());
            int ground = nat[gi];
            // Floored up where the ground has fallen away under the pool.
            int from = ground == Integer.MIN_VALUE ? floorY : Math.min(floorY, ground + 1);
            boolean pipe = pipes && p.getX() == x && p.getZ() == z;
            for (int y = Math.max(from, floorY - rimWall); y < floorY && !pipe; y++) {
                BlockPos q = new BlockPos(p.getX(), y, p.getZ());
                if (open(level.getBlockState(q))) setSolid(level, q, dep);
            }
            // Bare in the funnel and on the inner shelf, the blue eye; a yellow film on the shelf by the edge.
            boolean outerShelf = depth[i] == 1 && g.edge[gi] <= 2;
            // A ringed pool's shelf: orange along the edge, yellow a block in (RINGED_POOLS).
            BlockState floor = !outerShelf || plain ? dep : ringed && g.edge[gi] == 1
                    ? ModBlocks.MICROBIAL_MAT_ORANGE.get().defaultBlockState()
                    : ModBlocks.MICROBIAL_MAT_YELLOW.get().defaultBlockState();
            setSolid(level, new BlockPos(p.getX(), floorY, p.getZ()), floor);
            // A cave under the funnel is stopped below it, down past the deepest a funnel goes: a floor a block thick over
            // a hollow is what a quake's collapse brings down, and the pool with it into the cave.
            for (int y = floorY - 1; y >= w - FUNNEL_CAP - 2 && !pipe; y--) {
                BlockPos q = new BlockPos(p.getX(), y, p.getZ());
                if (open(level.getBlockState(q))) setSolid(level, q, dep);
            }
        }

        // 4. The mound: an apron of crust out from the rim, built up on the ground and never cut into it, stepping down a
        //    block every four to six blocks.
        if (!footing) phase = dice.nextDouble() * Math.PI * 2;
        if (apron > 0) {
            for (int i = 0; i < nat.length; i++) {
                if (g.in[i] || g.out[i] > apron * 3 || nat[i] == Integer.MIN_VALUE) continue;
                int cx = g.x0 + i % g.w, cz = g.z0 + i / g.w;
                double ang = Math.atan2(cz - z, cx - x);
                int top = apronTop(g.out[i], w, ang, phase);
                if (nat[i] >= top) continue;
                // A mound, not a dam: ground falling away further than this (a cliff, a rift's crack) is left so.
                if (top - nat[i] > apronFill) continue;
                if (TerrainProbe.hasFluidAbove(level, cx, cz)) continue;
                for (int y = nat[i] + 1; y <= top; y++) {
                    BlockPos q = new BlockPos(cx, y, cz);
                    BlockState s = level.getBlockState(q);
                    if (!s.isAir() && !TerrainProbe.isVegetation(s)) continue;
                    setSolid(level, q, dep);
                }
                StepClear.clear(level, cx, top, cz, 2);
            }
        }

        // 5. Teeth on the rim: on one rim block in three, over the water line, so no water stands against them. A half
        //    block high where the land has half steps: whole ones ringed the pool with a battlement, two blocks over the
        //    ground outside it. A mat a neighbour's colours laid there goes back to crust.
        //    Whole where a structure stands: no step is cleared there, and a pool growing later would leave half ones standing.
        BlockState tooth = LiftedSteps.half(dep);
        for (int i = 0; i < nat.length; i++) {
            if (g.in[i] || !g.rim[i]) continue;
            BlockPos over = new BlockPos(g.x0 + i % g.w, w + 1, g.z0 + i / g.w);
            if (HotSpringShape.isMatBlock(level.getBlockState(over))) setSolid(level, over, dep);
            if (dice.nextInt(3) != 0) continue;
            BlockPos q = new BlockPos(g.x0 + i % g.w, w + 1, g.z0 + i / g.w);
            BlockState s = level.getBlockState(q);
            if (!s.isAir() && !TerrainProbe.isVegetation(s)) continue;
            if (!level.getBlockState(q.below()).isSolidRender(level, q.below())) continue;
            setSolid(level, q, LiftedSteps.clears(level, q) ? tooth : dep);
        }

        // 6. The water, from the bottom up, every side of it already held. Where a cell of it stands open now (air over a
        //    mound, a pool drained before), it is stopped with crust first: water set beside an open cell runs into it, and
        //    under Flowing Fluids a source that has run out a little is no longer full.
        for (long k : water) {
            BlockPos p = BlockPos.of(k);
            if (open(level.getBlockState(p))) setSolid(level, p, dep);
        }
        List<Long> order = new ArrayList<>(water);
        order.sort((a, b) -> Integer.compare(BlockPos.getY(a), BlockPos.getY(b)));
        BlockState waterState = Blocks.WATER.defaultBlockState();
        for (long k : order) {
            BlockPos p = BlockPos.of(k);
            BlockState s = level.getBlockState(p);
            if (EruptionHandler.isPlayerPlaced(s) && s.getFluidState().isEmpty()) continue;
            // What a player threw in comes out of the water as an item.
            if (kept(level, p)) {
                if (s.getFluidState().isEmpty()) Block.dropResources(s, level, p);
                com.jeladastudios.ftsgeology.quake.PlayerBuilt.unmark(level, p);
            }
            level.setBlock(p, waterState, FLAGS);
        }

        // 7. The warm beds, in the funnel's floor, deepest first.
        placeBeds(level, pool, depth, fx, fz, w, pipes ? x : Integer.MIN_VALUE, z);

        // 8. The colours, along the overflow; the dry streak down it.
        double bearing = flowBearing(level, x, z, stage);
        if (ringed) paintRinged(level, g, nat, w, stage, x, z, bearing, dep, dice);
        else paint(level, g, nat, w, stage, x, z, bearing, dep, trav, plain, dice);
        int[] trail = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        if (stage >= 3) streak(level, g, w, x, z, bearing, dep, dice, scale, trail, plain);
        // The trees its water now reaches die (DEAD_TREES), in whichever chunk they stand: round the pool, down its streak.
        if (clearTrees) {
            DeadTrees.inBox(level, g.x0, g.z0, g.w, g.h);
            if (trail[0] <= trail[2]) DeadTrees.inBox(level, trail[0], trail[1], trail[2] - trail[0] + 1, trail[3] - trail[1] + 1);
        }

        // Every water cell held on its sides and under it, or one is counted.
        for (long k : water) {
            BlockPos p = BlockPos.of(k);
            if (!level.getBlockState(p).getFluidState().isSource()) continue;
            for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN}) {
                BlockState s = level.getBlockState(p.relative(d));
                if (s.isAir() || TerrainProbe.isVegetation(s) || !s.getFluidState().isEmpty() && !s.getFluidState().isSource()) {
                    OPEN.increment();
                    break;
                }
            }
        }
        BUILT.increment();
        return pool;
    }

    /** The top of a pool's apron at this chamfer distance out ({@code out}, 3 a block) and bearing from its vent. */
    private static int apronTop(int out, int w, double ang, double phase) {
        int step = 4 + (int) Math.floor(1.5 * (1.0 + Math.sin(2 * ang + phase)));
        return w - (Math.max(0, out / 3 - 1)) / step;
    }

    /**
     * Makes up the ground round a pool where it falls away (SPRING_FOOTING): each column out to {@link #SKIRT_REACH} is
     * built up with earth, its old top on top, to a block under the apron's crust over it, or past the apron to a block
     * lower for each block further out, so the slope under a pool is a grassed bank and not a wall of crust; since
     * FITTED_SPRINGS with the pool's own crust, in terraces {@link #TREAD} blocks wide and one high. Ground more
     * than {@link #SKIRT_MOST} under that (a cliff, a crack) and water are left so. {@code nat} follows.
     */
    private static void skirt(ServerLevel level, Grid g, int[] nat, int w, int apron, int x, int z, double phase, int margin, BlockState dep) {
        // FITTED_SPRINGS: the spring's own crust in terraces, a low step every other block, out to where they meet the
        // ground; a bank of earth ended in a wall of it where it gave out.
        boolean terraces = HotSpringSites.fitted();
        int reach = Math.min(terraces ? apron + SKIRT_REACH : SKIRT_REACH, margin);
        for (int i = 0; i < nat.length; i++) {
            if (g.in[i] || nat[i] == Integer.MIN_VALUE) continue;
            int d = (int) Math.ceil(g.out[i] / 3.0 - 0.01);
            if (d > reach) continue;
            int cx = g.x0 + i % g.w, cz = g.z0 + i / g.w;
            double ang = Math.atan2(cz - z, cx - x);
            int support;
            if (d <= 1) support = w - 1;
            else if (d <= apron) support = apronTop(g.out[i], w, ang, phase) - 1;
            else {
                int past = d - Math.max(1, apron);
                support = apronTop(apron * 3, w, ang, phase) - 1 - (terraces ? (past + TREAD - 1) / TREAD : past);
            }
            if (nat[i] >= support || support - nat[i] > SKIRT_MOST) continue;
            if (TerrainProbe.hasFluidAbove(level, cx, cz)) continue;
            BlockPos topPos = new BlockPos(cx, nat[i], cz);
            BlockState old = level.getBlockState(topPos);
            BlockState top = old.is(net.minecraft.tags.BlockTags.DIRT) || old.is(net.minecraft.tags.BlockTags.SAND)
                    || old.is(Blocks.GRAVEL) ? old : Blocks.GRASS_BLOCK.defaultBlockState();
            BlockState earth = com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, topPos, Blocks.DIRT.defaultBlockState());
            if (top.is(net.minecraft.tags.BlockTags.SAND) || top.is(Blocks.GRAVEL)) earth = top;
            if (terraces) top = earth = com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, topPos, dep);
            StepClear.clear(level, cx, nat[i], cz, 2);
            boolean built = false;
            for (int y = nat[i] + 1; y <= support; y++) {
                BlockPos q = new BlockPos(cx, y, cz);
                BlockState s = level.getBlockState(q);
                if (!s.isAir() && !TerrainProbe.isVegetation(s)) break;     // a trunk or anything else: no further
                level.setBlock(q, y == support ? top : earth, FLAGS);
                built = true;
                nat[i] = y;
            }
            // The old top is under the bank now: earth, not grass.
            if (built && old.is(Blocks.GRASS_BLOCK)) level.setBlock(topPos, terraces
                    ? com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, topPos, Blocks.DIRT.defaultBlockState()) : earth, FLAGS);
        }
    }

    /** Puts a solid block here: takes the water up first where water stands, so Flowing Fluids has none to push out. */
    private static void setSolid(ServerLevel level, BlockPos p, BlockState state) {
        BlockState at = level.getBlockState(p);
        if (at.is(Blocks.BEDROCK)) return;
        if (at.hasBlockEntity() && !at.is(ModBlocks.HOT_SPRING.get())) return;
        if (at.getFluidState().isEmpty()) {
            if (EruptionHandler.isPlayerPlaced(at) || !at.isAir() && kept(level, p)) return;
        } else if (!(at.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) {
            // A waterlogged block: a plant comes out, a build stays.
            if (EruptionHandler.isPlayerPlaced(at) && !TerrainProbe.isVegetation(at)) return;
        }
        // Straight over the water where the crust takes its place (FlowingFluidsRivers.crustTakesWater); otherwise the water
        // is taken up first, so Flowing Fluids has none to push aside.
        if (!at.getFluidState().isEmpty() && !com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.crustTakesWater()) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
        }
        level.setBlock(p, state, FLAGS);
    }

    /** The spring's deposit at a place. */
    private static BlockState dep(ServerLevel level, int x, int z) {
        return (ThermalDeposit.travertine(level, x, z) ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
    }

    /**
     * Whether a player put this block there. Told by the record of it and not by its kind: a bath house of logs, stone or
     * sandstone over a pool is built of what the land is made of, and its walls went each time the pool was laid again.
     */
    private static boolean kept(ServerLevel level, BlockPos p) {
        return com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, p);
    }

    /** Takes a natural block out: air, and only what the land laid down. */
    private static void clearNatural(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.isAir() || s.is(Blocks.BEDROCK) || s.hasBlockEntity()) return;
        if (s.getFluidState().isEmpty() && (EruptionHandler.isPlayerPlaced(s) || kept(level, p))) return;
        // Water over the pool (what ran back over it) is taken up, not pushed up out of the way (takeUpFlags).
        level.setBlock(p, Blocks.AIR.defaultBlockState(), s.getFluidState().isEmpty() ? FLAGS
                : com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
    }

    /** Nothing to hold water up: air, water or a plant. */
    private static boolean open(BlockState s) {
        return s.isAir() || !s.getFluidState().isEmpty() || TerrainProbe.isVegetation(s);
    }

    /** A spring's own deposit and what it lays in its water. */
    static boolean isOwnCrust(BlockState s) {
        return HotSpringShape.isCrust(s) || s.is(ModBlocks.TRAVERTINE.get());
    }

    /**
     * Whether a column holds this spring's own water: plain water standing on its crust, its surface within the funnel's
     * reach of the line. A lake beside it stands on sand or soil.
     */
    private static boolean ownWater(ServerLevel level, int x, int z, int w, int ventX, int ventZ, int ownReach) {
        // SPRING_SPACING: only as far from the vent as this pool's own water stood, so a neighbour's pool a block under
        // or over this one's line is never taken for it, flooded through or turned to crust.
        long fx = x - ventX, fz = z - ventZ;
        if (fx * fx + fz * fz > (long) ownReach * ownReach) return false;
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE || g < w - FUNNEL_CAP - 2 || g > w + 1) return false;
        BlockState over = level.getBlockState(new BlockPos(x, g + 1, z));
        if (!over.is(Blocks.WATER)) return false;
        // Its surface where this pool's stood, at this stage's line or the one before's, a block lower.
        int top = g + 1;
        while (top < w + 2 && level.getBlockState(new BlockPos(x, top + 1, z)).is(Blocks.WATER)) top++;
        if (top < w - 1 || top > w) return false;
        return isOwnCrust(level.getBlockState(new BlockPos(x, g, z)));
    }

    /** Whether a block holds up water that is not this pool's: a fluid beside it at its height, or over it. */
    private static boolean holdsOther(ServerLevel level, BlockPos q, Set<Long> water) {
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP}) {
            BlockPos n = q.relative(d);
            if (water.contains(n.asLong())) continue;
            if (!level.getBlockState(n).getFluidState().isEmpty()) return true;
        }
        return false;
    }

    /**
     * Takes up plain water an earlier, other-shaped stage of this pool left round it: on the spring's crust, at its line or
     * a block under, and joined to the new pool through such water, so a neighbour's pool is never drained.
     */
    private static void clearStray(ServerLevel level, int x, int z, int radius, int w, Grid g, int ownReach) {
        int r = (int) Math.ceil(radius * MAX_WOBBLE) + 2;
        Set<Long> seen = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        for (int i = 0; i < g.in.length; i++) {
            if (g.in[i]) queue.add(new int[]{g.x0 + i % g.w, g.z0 + i / g.w});
        }
        List<int[]> stray = new ArrayList<>();
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int cx = c[0] + d.getStepX(), cz = c[1] + d.getStepZ();
                if (Math.abs(cx - x) > r || Math.abs(cz - z) > r) continue;
                if (g.inside(cx, cz) && g.in[g.at(cx, cz)]) continue;
                if (!seen.add(BlockPos.asLong(cx, 0, cz))) continue;
                if (!ownWater(level, cx, cz, w, x, z, ownReach)) continue;
                stray.add(new int[]{cx, cz});
                queue.add(new int[]{cx, cz});
            }
        }
        for (int[] c : stray) {
            int cx = c[0], cz = c[1];
            {
                int floor = StepClear.bareY(level, cx, cz);
                for (int y = w + 2; y > floor; y--) {
                    BlockPos p = new BlockPos(cx, y, cz);
                    // Crust where it stood, not air: taken up to air under Flowing Fluids, the water round it ran back in.
                    if (level.getBlockState(p).is(Blocks.WATER)) setSolid(level, p, dep(level, cx, cz));
                }
                BlockPos bed = new BlockPos(cx, floor, cz);
                if (level.getBlockState(bed).is(ModBlocks.HOT_SPRING.get())) {
                    level.setBlock(bed, (ThermalDeposit.travertine(level, cx, cz) ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState(), FLAGS);
                }
            }
        }
    }

    /** The pool as one connected region at the water line: a flood fill to a wobbled edge. */
    private static List<BlockPos> poolCells(ServerLevel level, int x, int z, int radius, int w, int ownReach) {
        double phaseA = SiteDice.of(level).nextDouble() * Math.PI * 2;
        double phaseB = SiteDice.of(level).nextDouble() * Math.PI * 2;
        boolean pipes = HotSpringSites.pipes();
        List<BlockPos> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{x, z});
        seen.add(BlockPos.asLong(x, 0, z));
        while (!queue.isEmpty() && out.size() < 2048) {
            int[] c = queue.poll();
            int cx = c[0], cz = c[1];
            int dx = cx - x, dz = cz - z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            double ang = Math.atan2(dz, dx);
            double reach = radius * (1.0 + 0.22 * Math.sin(2 * ang + phaseA) + 0.12 * Math.sin(3 * ang + phaseB));
            if (dist > reach) continue;
            int gy = StepClear.bareY(level, cx, cz);
            // Over the spring's own pipe (SPRING_PIPES) a quake that broke the neck leaves no ground for the walk to find,
            // only the pipe's water and air: the fill goes on past the vent rather than ending there with no pool.
            // Nor does the walk stop on the neck when that is gone: it runs down the pipe to the source at its foot.
            boolean noGround = gy == Integer.MIN_VALUE || pipes && dist <= VENT_CLEAR && w - gy > 6;
            if (noGround && !(pipes && dist <= VENT_CLEAR)) continue;
            boolean own = !noGround && ownWater(level, cx, cz, w, x, z, ownReach);
            // The land rises, or a hollow too deep to floor: the pool ends. Its own water is never either.
            boolean unfit = noGround || !own && (gy > w + 2 || w - gy > 6);
            if (unfit && dist > VENT_CLEAR) continue;
            if (!own && dist > 1 && TerrainProbe.hasFluidAbove(level, cx, cz)) continue;   // a lake, a river, the sea
            if (!noGround && EruptionHandler.isPlayerPlaced(level.getBlockState(new BlockPos(cx, gy, cz)))) continue;
            if (!unfit) out.add(new BlockPos(cx, w, cz));
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = cx + d.getStepX(), nz = cz + d.getStepZ();
                if (seen.add(BlockPos.asLong(nx, 0, nz))) queue.add(new int[]{nx, nz});
            }
        }
        return out;
    }

    /** One warm bed per {@link #CELLS_PER_BED} cells of pool, at most {@link #MAX_BEDS}, on the funnel's floor from its middle out. */
    private static void placeBeds(ServerLevel level, List<BlockPos> pool, int[] depth, int fx, int fz, int w,
                                  int pipeX, int pipeZ) {
        int wanted = Mth.clamp(pool.size() / CELLS_PER_BED, 1, MAX_BEDS);
        Integer[] idx = new Integer[pool.size()];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        java.util.Arrays.sort(idx, (a, b) -> {
            if (depth[a] != depth[b]) return Integer.compare(depth[b], depth[a]);
            BlockPos pa = pool.get(a), pb = pool.get(b);
            long da = (long) (pa.getX() - fx) * (pa.getX() - fx) + (long) (pa.getZ() - fz) * (pa.getZ() - fz);
            long db = (long) (pb.getX() - fx) * (pb.getX() - fx) + (long) (pb.getZ() - fz) * (pb.getZ() - fz);
            return Long.compare(da, db);
        });
        BlockState bed = ModBlocks.HOT_SPRING.get().defaultBlockState();
        int placed = 0;
        for (Integer i : idx) {
            if (placed >= wanted) break;
            BlockPos p = pool.get(i);
            BlockPos at = new BlockPos(p.getX(), w - depth[i], p.getZ());
            if (!level.getBlockState(at.above()).getFluidState().isSource()) continue;
            if (EruptionHandler.isPlayerPlaced(level.getBlockState(at))) continue;
            level.setBlock(at, bed, FLAGS);
            BlockPos heat = at.below(2);
            // Over the pipe (pipeX, pipeZ; MIN_VALUE for none) the heat sits off to a corner of it, out of its water.
            if (p.getX() == pipeX && p.getZ() == pipeZ) heat = heat.offset(1, 0, 1);
            if (!EruptionHandler.isPlayerPlaced(level.getBlockState(heat)) && !level.getBlockState(heat).hasBlockEntity()) {
                if (!level.getBlockState(heat).getFluidState().isEmpty()) level.setBlock(heat, Blocks.AIR.defaultBlockState(),
                        com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(level.getBlockState(heat)));
                level.setBlock(heat, Blocks.MAGMA_BLOCK.defaultBlockState(), FLAGS);
                MagmaSealing.seal(level, heat, false);
            }
            placed++;
        }
    }

    /**
     * The colours: along the overflow, out from the water, bare crust, then yellow, orange, brown and green, each where
     * the water running off has cooled that far; to the other sides only the crust and a pale halo thinning out. Nothing
     * more than a block over the water line, so no bank is stained.
     */
    private static void paint(ServerLevel level, Grid g, int[] nat, int w, int stage, int x, int z, double bearing,
                              BlockState dep, boolean trav, boolean plain, RandomSource dice) {
        double scale = BAND_SCALE[stage - 1];
        double phase = dice.nextDouble() * Math.PI * 2;
        double bare = Math.max(BAND_EDGES[0] * scale, 1.2);
        int apron = apronReach(stage);
        double halo = 2 + stage;
        boolean caldera = com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.isCaldera(level, x, z);
        // Since YELLOWSTONE each pool has its own share of colour (Mats); before, every one the same.
        Mats mats = Mats.on(level) ? Mats.of(level.getSeed(), x, z, scale) : null;
        long edgeSalt = level.getSeed() ^ 0x227EDCEL;
        for (int i = 0; i < nat.length; i++) {
            if (g.in[i] || g.rim[i]) continue;
            double d = g.out[i] / 3.0;
            int cx = g.x0 + i % g.w, cz = g.z0 + i / g.w;
            double ang = Math.atan2(cz - z, cx - x);
            double off = Math.abs(Mth.wrapDegrees(Math.toDegrees(ang - bearing)));
            double half = SECTOR + 10.0 * Math.sin(3 * ang + phase);
            // A plain pool (travertine since RINGED_POOLS) has its apron and halo all round, no colours.
            boolean along = off <= half && !plain;
            if (mats != null) {
                // The edges of the colours wander with the ground's own noise, not with a wave round the pool.
                double wander = com.jeladastudios.ftsgeology.worldgen.relief.Simplex.fbm(edgeSalt, cx, cz, 7, 2, 0.5);
                d *= 1 + 0.22 * wander;
                along = !plain && mats.kind() != Mats.NONE
                        && (mats.kind() == Mats.FULL || off <= mats.half() + 14 * wander);
            }
            Block b;
            if (along) {
                int index = mats != null ? mats.index(d) : bandIndex(d, scale);
                b = index < 0 ? null : colour(index);
                if (b == null) continue;
            } else {
                if (d <= Math.max(bare, apron)) {
                    b = dep.getBlock();
                } else {
                    double outBy = (d - Math.max(bare, apron)) / halo;
                    if (outBy > 1.0 || dice.nextDouble() < outBy) continue;
                    b = haloBlock(dice, trav, caldera);
                }
            }
            if (b == ModBlocks.SINTER.get() || b == ModBlocks.TRAVERTINE.get()) b = dep.getBlock();
            int top = StepClear.bareY(level, cx, cz);
            if (top == Integer.MIN_VALUE || top > w + 1 || top < w - 4) continue;
            BlockPos p = new BlockPos(cx, top, cz);
            if (!level.getBlockState(p.above()).getFluidState().isEmpty()) continue;   // under water: another pool's, a lake
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || !s.getFluidState().isEmpty()) continue;
            if (EruptionHandler.isPlayerPlaced(s) || kept(level, p) || SteamVents.keeps(s)) continue;
            if (touchesWater(level, p)) continue;
            // A block over the water line is a stain, not a mat: the film of water the mats live in does not run uphill.
            // Since YELLOWSTONE the rock is stained its mat's colour, as round a ringed pool: the white crust between
            // the colours broke every band into dashes.
            if (top == w + 1) b = mats != null ? ringStain(b) : stain(b, dep);
            StepClear.clear(level, cx, top, cz, 2);
            level.setBlock(p, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, b.defaultBlockState()), FLAGS);
        }
    }

    /**
     * Whether a pool here is ringed in colour (RINGED_POOLS): never a travertine one nor one under stage three; a giant
     * always; otherwise {@link #RINGED_SHARE_BASIN} of those on a geothermal basin's floor and {@link #RINGED_SHARE}
     * elsewhere, by a hash of the world's seed and the vent, so a pool keeps its kind through every stage and rebuild.
     */
    static boolean ringed(ServerLevel level, int x, int z, int stage, boolean trav) {
        if (trav || stage < 3 || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RINGED_POOLS)) return false;
        if (stage >= HotSpringShape.GIANT_STAGE) return true;
        // Since YELLOWSTONE a pool's own profile says (Mats): only those coloured all round are ringed.
        if (Mats.on(level)) return Mats.of(level.getSeed(), x, z, BAND_SCALE[stage - 1]).kind() == Mats.FULL;
        double share = GeothermalBasin.onFloor(level, x, z) ? RINGED_SHARE_BASIN : RINGED_SHARE;
        return ringRoll(level.getSeed(), x, z) < share;
    }

    /** The roll {@link #ringed} sets against the share, 0 to 1, from the seed and the vent alone. */
    static double ringRoll(long seed, int x, int z) {
        return com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                com.jeladastudios.ftsgeology.util.SeedHash.hash(seed ^ 0x219A1E6L, x, z, 0x2194L));
    }

    /**
     * How long a ringed pool's bands are at a bearing out from its vent, against down its overflow: 1 down it, falling
     * smoothly to {@link #RING_BACK} on the far side, the rings' widths wobbling round the pool, and pulled back out
     * towards the full length down a finger.
     *
     * @param off    the angle from the overflow, radians
     * @param wobble the rings' wobble there, about 1
     * @param finger 0 off a finger to 1 down its middle
     */
    static double ringStretch(double off, double wobble, double finger) {
        double toward = (1 + Math.cos(off)) / 2;
        double s = RING_BACK + (1 - RING_BACK) * toward * toward;
        s += (1 - s) * 0.85 * finger;
        return s * wobble;
    }

    /** Where a ringed pool's band ends, blocks out from the water: the lip as it is, the rest of each band scaled. */
    static double ringEdge(int i, double scale, double stretch) {
        return RING_EDGES[0] + (RING_EDGES[i] - RING_EDGES[0]) * scale * stretch;
    }

    /** The band a ringed pool's ground takes at a distance out and a stretch: 0 bare to 4 green, -1 past the last. */
    static int ringIndex(double d, double scale, double stretch) {
        if (d <= RING_EDGES[0]) return 0;
        for (int i = 1; i < RING_EDGES.length; i++) {
            if (d <= ringEdge(i, scale, stretch)) return i;
        }
        return -1;
    }

    /**
     * The colours of a ringed pool (RINGED_POOLS): all the way round it, a bare lip, then yellow, orange and brown,
     * ending in green only down its overflow; long down the overflow and short on the far side ({@link #ringStretch}),
     * the widths wobbling, fingers running out from the edge; past the last band a pale halo thinning out as round any
     * pool. The same footing as {@link #paint}: nothing more than a block over the water line, a block over it a stain,
     * nothing under water or holding it up, and nothing further from the vent than {@link #RUN_BOUND}.
     */
    private static void paintRinged(ServerLevel level, Grid g, int[] nat, int w, int stage, int x, int z, double bearing,
                                    BlockState dep, RandomSource dice) {
        double scale = BAND_SCALE[stage - 1];
        double ph1 = dice.nextDouble() * Math.PI * 2, ph2 = dice.nextDouble() * Math.PI * 2;
        double[] fingers = new double[FINGERS_MIN + dice.nextInt(FINGERS_MAX - FINGERS_MIN + 1)];
        for (int f = 0; f < fingers.length; f++) fingers[f] = dice.nextDouble() * Math.PI * 2;
        double halo = 2 + stage;
        for (int i = 0; i < nat.length; i++) {
            if (g.in[i] || g.rim[i]) continue;
            int cx = g.x0 + i % g.w, cz = g.z0 + i / g.w;
            if (Math.max(Math.abs(cx - x), Math.abs(cz - z)) > RUN_BOUND) continue;
            double d = g.out[i] / 3.0;
            double ang = Math.atan2(cz - z, cx - x);
            double off = Mth.wrapDegrees(Math.toDegrees(ang - bearing)) * Mth.DEG_TO_RAD;
            double finger = 0;
            // Since YELLOWSTONE a finger is never narrower than a block and a half (thinner, it broke into dots), and
            // the rings' widths wander with the ground's noise instead of a fine wave round the pool (a sawtooth).
            boolean late = Mats.on(level);
            double fingerHalf = late ? Math.max(FINGER_HALF, 1.5 / Math.max(d, 1.0)) : FINGER_HALF;
            for (double f : fingers) {
                double from = Math.abs(Mth.wrapDegrees(Math.toDegrees(ang - f))) * Mth.DEG_TO_RAD;
                if (from < fingerHalf) finger = Math.max(finger, 1 - from / fingerHalf);
            }
            double wobble = late
                    ? 1 + 0.18 * Math.sin(5 * ang + ph1) + 0.12 * com.jeladastudios.ftsgeology.worldgen.relief.Simplex.fbm(
                            level.getSeed() ^ 0x227EDCFL, cx, cz, 6, 2, 0.5)
                    : 1 + 0.18 * Math.sin(5 * ang + ph1) + 0.10 * Math.sin(11 * ang + ph2);
            double stretch = ringStretch(off, wobble, finger);
            int band = ringIndex(d, scale, stretch);
            // Green ends the bands only down the overflow and its fingers; round the far side brown is the last.
            boolean greenHere = Math.cos(off) >= GREEN_COS || finger > 0;
            if (band == 4 && !greenHere) band = -1;
            Block b;
            if (band >= 0) {
                b = colour(band);
            } else {
                double last = ringEdge(greenHere ? 4 : 3, scale, stretch);
                double outBy = (d - last) / halo;
                if (outBy > 1.0 || dice.nextDouble() < outBy) continue;
                b = haloBlock(dice, false, false);
            }
            if (b == ModBlocks.SINTER.get()) b = dep.getBlock();
            int top = StepClear.bareY(level, cx, cz);
            // Where the bank rises within the bands its first blocks up are stained too, as on the old rings: round a
            // giant the far side's bands run up the slope it is cut into.
            int highest = w + (band >= 0 ? RING_BANK_RISE : 1);
            if (top == Integer.MIN_VALUE || top > highest || top < w - RING_FALL) continue;
            BlockPos p = new BlockPos(cx, top, cz);
            if (!level.getBlockState(p.above()).getFluidState().isEmpty()) continue;
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || !s.getFluidState().isEmpty()) continue;
            if (EruptionHandler.isPlayerPlaced(s) || kept(level, p) || SteamVents.keeps(s)) continue;
            if (touchesWater(level, p)) continue;
            if (top > w) b = ringStain(b);
            StepClear.clear(level, cx, top, cz, 2);
            level.setBlock(p, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, b.defaultBlockState()), FLAGS);
        }
    }

    /**
     * A pool's own share of colour (since YELLOWSTONE): every pool had the same bands, as wide, over the same sector,
     * which drew a basin as rows of one stamp. Now a fifth have none at all (the water too hot, or the run-off gone into
     * the ground), some under a third only one or two bands, about a third a sector of their own width, and the rest are
     * coloured all round; each band's width its own. Drawn from the seed and the vent alone, so a pool keeps it through
     * every stage and rebuild.
     *
     * @param kind  {@link #NONE}, {@link #FEW}, {@link #SECTOR} or {@link #FULL}
     * @param first the first coloured band, 1 yellow to 4 green ({@link #FEW}; 1 otherwise)
     * @param count how many bands are coloured from {@code first}
     * @param half  half the angle the colours run out over, degrees
     * @param edges where each band ends, blocks out from the water, bare to green, this stage's scale in them
     */
    record Mats(int kind, int first, int count, double half, double[] edges) {
        static final int NONE = 0, FEW = 1, SECTOR = 2, FULL = 3;
        /** The shares of the kinds, in order: none, few, sector; the rest all round. */
        static final double SHARE_NONE = 0.20, SHARE_FEW = 0.30, SHARE_SECTOR = 0.35;

        static boolean on(ServerLevel level) {
            return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.YELLOWSTONE);
        }

        static Mats of(long seed, int x, int z, double scale) {
            long h = com.jeladastudios.ftsgeology.util.SeedHash.hash(seed ^ 0x227A7EL, x, z, 0x2271L);
            double r = roll(h, 0);
            int kind = r < SHARE_NONE ? NONE : r < SHARE_NONE + SHARE_FEW ? FEW
                    : r < SHARE_NONE + SHARE_FEW + SHARE_SECTOR ? SECTOR : FULL;
            int first = kind == FEW ? 1 + (int) (roll(h, 1) * 3) : 1;
            int count = kind == FEW ? 1 + (int) (roll(h, 2) * 2) : 4;
            double half = kind == FULL ? 180 : 25 + 65 * roll(h, 3);
            double[] edges = new double[BAND_EDGES.length];
            edges[0] = BAND_EDGES[0];
            for (int i = 1; i < edges.length; i++) {
                edges[i] = edges[i - 1] + (BAND_EDGES[i] - BAND_EDGES[i - 1]) * (0.6 + 0.8 * roll(h, 4 + i));
            }
            // Never out past the stage's longest bands: the grid round the pool reaches that far and no further.
            double fit = Math.min(1.0, BAND_EDGES[BAND_EDGES.length - 1] / edges[edges.length - 1]);
            for (int i = 0; i < edges.length; i++) edges[i] *= scale * (i == 0 ? 1.0 : fit);
            return new Mats(kind, first, Math.min(count, 5 - first), half, edges);
        }

        /** A roll of the pool's hash, 0 to 1, one for each use. */
        private static double roll(long h, int k) {
            return com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.hash(h, k, 0, 0x2272L));
        }

        /** The colour a distance out from the water takes, 0 bare to 4 green; -1 past the last coloured band. */
        int index(double d) {
            if (kind == NONE) return -1;
            if (d <= Math.max(1.2, edges[0])) return 0;
            for (int i = 1; i < edges.length; i++) {
                if (d <= edges[i]) {
                    if (i < first) return 0;                 // still too hot for this pool's first colour: bare crust
                    return i < first + count ? i : -1;
                }
            }
            return -1;
        }
    }

    /** Which colour a distance out from the water along the overflow takes, or null past the last. */
    static Block band(double d, double scale) {
        int i = bandIndex(d, scale);
        return i < 0 ? null : colour(i);
    }

    /** The colour a distance out from the water along the overflow takes, 0 bare to 4 green, -1 past the last. */
    static int bandIndex(double d, double scale) {
        if (d <= Math.max(1.2, BAND_EDGES[0] * scale)) return 0;
        for (int i = 1; i < BAND_EDGES.length; i++) {
            if (d <= BAND_EDGES[i] * scale) return i;
        }
        return -1;
    }

    /**
     * The dry streak's colour at a step from the lip, 0 bare to 4 green: the bands' own distances, so the streak and the
     * colours beside it agree; for a stage four pool bare to step 2, yellow 3-6, orange 7-11, brown 12-17, green after.
     */
    static int streakIndex(int step, double scale) {
        int i = bandIndex(step, scale);
        return i < 0 ? 4 : i;
    }

    static Block streakBlock(int step, double scale) {
        return colour(streakIndex(step, scale));
    }

    /** Bare, yellow, orange, brown, green: hottest to coolest. */
    private static Block colour(int i) {
        return switch (i) {
            case 0 -> ModBlocks.SINTER.get();
            case 1 -> ModBlocks.MICROBIAL_MAT_YELLOW.get();
            case 2 -> ModBlocks.MICROBIAL_MAT_ORANGE.get();
            case 3 -> ModBlocks.MICROBIAL_MAT_BROWN.get();
            default -> ModBlocks.MICROBIAL_MAT_GREEN.get();
        };
    }

    /** How high over the water a ringed pool's bank is stained, within its bands. */
    private static final int RING_BANK_RISE = 3;

    /** How far under the water line a ringed pool's colours run on down falling ground: its runoff down a slope. */
    private static final int RING_FALL = 8;

    /** A ringed pool's colour over the water line: the rock stained the mat's colour, a terracotta. */
    private static Block ringStain(Block b) {
        if (b == ModBlocks.MICROBIAL_MAT_YELLOW.get()) return Blocks.YELLOW_TERRACOTTA;
        if (b == ModBlocks.MICROBIAL_MAT_ORANGE.get()) return Blocks.ORANGE_TERRACOTTA;
        if (b == ModBlocks.MICROBIAL_MAT_BROWN.get()) return Blocks.BROWN_TERRACOTTA;
        if (b == ModBlocks.MICROBIAL_MAT_GREEN.get()) return Blocks.GREEN_TERRACOTTA;
        return b;
    }

    /** A colour a block over the water line: bleached and crusted, never soil. */
    private static Block stain(Block b, BlockState dep) {
        if (b == ModBlocks.MICROBIAL_MAT_YELLOW.get()) return Blocks.YELLOW_TERRACOTTA;
        if (b == ModBlocks.MICROBIAL_MAT_ORANGE.get() || b == ModBlocks.MICROBIAL_MAT_BROWN.get()
                || b == ModBlocks.MICROBIAL_MAT_GREEN.get()) return ModBlocks.SINTER_CRUST.get();
        return b;
    }

    /** The pale halo round a pool away from its overflow: its own crust broken up, no soil. */
    private static Block haloBlock(RandomSource rng, boolean trav, boolean caldera) {
        int r = rng.nextInt(10);
        if (r < 5) return ModBlocks.SINTER_CRUST.get();
        if (r < 7) return Blocks.GRAVEL;
        return trav ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get();
    }

    /** Whether a block holds up water beside it: then it is the rim and stays the crust. */
    private static boolean touchesWater(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!level.getBlockState(p.relative(d)).getFluidState().isEmpty()) return true;
        }
        return !level.getBlockState(p.above()).getFluidState().isEmpty();
    }

    /**
     * The dry streak a big pool's overflow has laid down its way: from the rim at the overflow's bearing, downhill, forty
     * steps at most, coloured by how far it has run (bare, yellow, orange, brown, then green).
     */
    private static void streak(ServerLevel level, Grid g, int w, int x, int z, double bearing, BlockState dep, RandomSource dice,
                               double scale, int[] trail, boolean plain) {
        int lipX = 0, lipZ = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < g.in.length; i++) {
            if (g.in[i] || !g.rim[i]) continue;
            int cx = g.x0 + i % g.w, cz = g.z0 + i / g.w;
            double off = Math.abs(Mth.wrapDegrees(Math.toDegrees(Math.atan2(cz - z, cx - x) - bearing)));
            if (off < best) {
                best = off;
                lipX = cx;
                lipZ = cz;
            }
        }
        if (best == Double.MAX_VALUE) return;
        int last = StepClear.bareY(level, lipX, lipZ);
        if (last == Integer.MIN_VALUE || last > w + 1) return;
        int hx = (int) Math.round(Math.cos(bearing)), hz = (int) Math.round(Math.sin(bearing));
        if (hx == 0 && hz == 0) hx = 1;
        boolean late = Mats.on(level);
        Mats mats = late ? Mats.of(level.getSeed(), x, z, scale) : null;
        int cx = lipX, cz = lipZ;
        Set<Long> walked = new HashSet<>();
        int width = 2;
        for (int step = 0; step < STREAK; step++) {
            if (!walked.add(BlockPos.asLong(cx, 0, cz))) return;
            if (Math.max(Math.abs(cx - x), Math.abs(cz - z)) > RUN_BOUND) return;
            boolean bare = plain || (late && mats.kind() == Mats.NONE);
            Block b = bare ? dep.getBlock() : streakBlock(step, scale);
            if (b == ModBlocks.SINTER.get()) b = dep.getBlock();
            for (int dx = -width; dx <= width; dx++) {
                for (int dz = -width; dz <= width; dz++) {
                    if (dx * dx + dz * dz > width * width + width) continue;
                    int px = cx + dx, pz = cz + dz;
                    // A gap in the streak: since YELLOWSTONE where the ground's noise is low, in patches; before, one
                    // side cell in three at random, which drew it dotted.
                    if (dx != 0 || dz != 0) {
                        if (late ? com.jeladastudios.ftsgeology.worldgen.relief.Simplex.fbm(level.getSeed() ^ 0x2275EAL,
                                px, pz, 4, 1, 0.5) < -0.35 : dice.nextInt(3) == 0) continue;
                    }
                    if (Math.max(Math.abs(px - x), Math.abs(pz - z)) > RUN_BOUND) continue;
                    if (g.inside(px, pz) && (g.in[g.at(px, pz)] || g.rim[g.at(px, pz)])) continue;
                    int top = StepClear.bareY(level, px, pz);
                    if (top == Integer.MIN_VALUE || Math.abs(top - last) > 1 || top > w + 1) continue;
                    BlockPos p = new BlockPos(px, top, pz);
                    if (!level.getBlockState(p.above()).getFluidState().isEmpty()) continue;
                    BlockState s = level.getBlockState(p);
                    if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || !s.getFluidState().isEmpty()) continue;
                    if (EruptionHandler.isPlayerPlaced(s) || kept(level, p) || SteamVents.keeps(s)) continue;
                    if (touchesWater(level, p)) continue;
                    StepClear.clear(level, px, top, pz, 2);
                    Block put = top == w + 1 ? stain(b, dep) : b;
                    level.setBlock(p, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, put.defaultBlockState()), FLAGS);
                    trail[0] = Math.min(trail[0], px);
                    trail[1] = Math.min(trail[1], pz);
                    trail[2] = Math.max(trail[2], px);
                    trail[3] = Math.max(trail[3], pz);
                }
            }
            int[] next = HotSpringShape.flowStep(level, cx, cz, last, hx, hz);
            if (next == null) return;
            if (last - next[1] > 2) return;
            if (TerrainProbe.hasFluidAbove(level, next[0], next[2])) return;
            hx = Integer.signum(next[0] - cx);
            hz = Integer.signum(next[2] - cz);
            cx = next[0];
            last = next[1];
            cz = next[2];
            if (step == 14) width = 1;
            if (step == 30) width = 0;
        }
    }

    /**
     * The columns round a pool: which are in it, which are its rim (beside it, at a side), how far in from its edge each
     * of its own is (1 on the edge), and how far out from it each other one is, in thirds of a block (a 3-4 chamfer, near
     * enough to a straight line's length).
     */
    static final class Grid {
        final int x0, z0, w, h;
        final boolean[] in, rim;
        final int[] edge, out;

        Grid(int x0, int z0, int w, int h) {
            this.x0 = x0;
            this.z0 = z0;
            this.w = w;
            this.h = h;
            in = new boolean[w * h];
            rim = new boolean[w * h];
            edge = new int[w * h];
            out = new int[w * h];
        }

        boolean inside(int x, int z) {
            return x >= x0 && z >= z0 && x < x0 + w && z < z0 + h;
        }

        int at(int x, int z) {
            return (z - z0) * w + (x - x0);
        }

        void measure() {
            int big = Integer.MAX_VALUE / 4;
            // In from the edge, by sides: a cell with a side outside is 1.
            Deque<Integer> queue = new ArrayDeque<>();
            for (int i = 0; i < in.length; i++) {
                edge[i] = 0;
                if (!in[i]) continue;
                int cx = i % w, cz = i / w;
                boolean onEdge = cx == 0 || cz == 0 || cx == w - 1 || cz == h - 1
                        || !in[i - 1] || !in[i + 1] || !in[i - w] || !in[i + w];
                if (onEdge) {
                    edge[i] = 1;
                    queue.add(i);
                } else {
                    edge[i] = big;
                }
            }
            while (!queue.isEmpty()) {
                int i = queue.poll();
                int cx = i % w, cz = i / w;
                int[] n = {cx > 0 ? i - 1 : -1, cx < w - 1 ? i + 1 : -1, cz > 0 ? i - w : -1, cz < h - 1 ? i + w : -1};
                for (int j : n) {
                    if (j < 0 || !in[j] || edge[j] <= edge[i] + 1) continue;
                    edge[j] = edge[i] + 1;
                    queue.add(j);
                }
            }
            // Out from the pool: a chamfer distance, 3 a side and 4 a corner.
            for (int i = 0; i < out.length; i++) out[i] = in[i] ? 0 : big;
            for (int cz = 0; cz < h; cz++) {
                for (int cx = 0; cx < w; cx++) {
                    int i = cz * w + cx;
                    if (cx > 0) out[i] = Math.min(out[i], out[i - 1] + 3);
                    if (cz > 0) out[i] = Math.min(out[i], out[i - w] + 3);
                    if (cx > 0 && cz > 0) out[i] = Math.min(out[i], out[i - w - 1] + 4);
                    if (cx < w - 1 && cz > 0) out[i] = Math.min(out[i], out[i - w + 1] + 4);
                }
            }
            for (int cz = h - 1; cz >= 0; cz--) {
                for (int cx = w - 1; cx >= 0; cx--) {
                    int i = cz * w + cx;
                    if (cx < w - 1) out[i] = Math.min(out[i], out[i + 1] + 3);
                    if (cz < h - 1) out[i] = Math.min(out[i], out[i + w] + 3);
                    if (cx < w - 1 && cz < h - 1) out[i] = Math.min(out[i], out[i + w + 1] + 4);
                    if (cx > 0 && cz < h - 1) out[i] = Math.min(out[i], out[i + w - 1] + 4);
                }
            }
            for (int i = 0; i < in.length; i++) {
                if (in[i]) continue;
                int cx = i % w, cz = i / w;
                rim[i] = cx > 0 && in[i - 1] || cx < w - 1 && in[i + 1] || cz > 0 && in[i - w] || cz < h - 1 && in[i + w];
            }
        }
    }
}
