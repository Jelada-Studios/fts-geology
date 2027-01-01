// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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
 * What a hot spring looks like, as a pure function of place and stage.
 *
 * <p>Where and when a spring appears is decided elsewhere; this only builds the shape, so it can be
 * built again at a larger stage. The water sits one block under the
 * untouched ground in a ring outside the pool, so the pool is recessed into the land and building a
 * larger stage cannot drift downward.</p>
 */
public final class HotSpringShape {

    private HotSpringShape() {}

    /** The last stage. A stage 4 spring has its microbial colour bands. */
    public static final int MAX_STAGE = 4;

    /**
     * A giant pool's stage (GIANT_POOLS): past {@link #MAX_STAGE}, which a spring grows to and the generator rolls; only a
     * giant's line is capped at it, and only in worlds whose pools are {@link SpringForm}'s.
     */
    public static final int GIANT_STAGE = 5;

    /** Pool radius per stage - diameters of 5, 9, 15 and 21 blocks. */
    private static final int[] RADIUS = {2, 4, 7, 10, 15};

    /** How far past the pool the untouched reference ring is read. */
    private static final int REFERENCE_GAP = 2;

    /** How far the pool's wobbled edge can reach, as a multiple of the radius: 1 + 0.22 + 0.12. */
    private static final double MAX_WOBBLE = 1.34;

    /** How far above the water line the pool clears its overburden. */
    private static final int OVERBURDEN_CUT = 3;

    /** One warm bed per this many cells of pool floor. */
    private static final int CELLS_PER_BED = 12;

    /** No neighbour shape updates: at the edge of the loaded area they load the next chunk on the server thread. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Reads the original ground level here, for a spring that does not have one yet. */
    public static int datumFor(ServerLevel level, int x, int z) {
        if (springForm()) return SpringForm.datumAt(level, x, z, 1);
        int line = waterLine(level, x, z, radiusFor(1));
        return line == Integer.MIN_VALUE ? Integer.MIN_VALUE : line + 1;
    }

    /** Whether the world's springs are built as {@link SpringForm} builds them (SPRING_FORM). */
    public static boolean springForm() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_FORM);
    }

    /**
     * The water rule, the one place it is kept: where a spring of this stage stands its water over its datum, the ground
     * round it. Under SPRING_FORM level with it for a small pool and a block over it on its mound for a big one; before,
     * a block under it, in a hollow. Asked by the build, by the spring's checks of its pool, and by the re-siting after a
     * quake, so none of them can disagree with the others and walk the pool up or down.
     */
    public static int waterY(int datumY, int stage) {
        if (datumY == Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return springForm() ? datumY + SpringForm.lift(stage) : datumY - 1;
    }

    /**
     * The datum the ground round a spring of this stage gives now, read outside everything the spring itself has built:
     * what a re-siting after a quake compares with the datum kept. {@link Integer#MIN_VALUE} where it cannot be read.
     */
    public static int datumAt(ServerLevel level, int x, int z, int stage) {
        if (springForm()) return SpringForm.datumAt(level, x, z, stage);
        int line = waterLine(level, x, z, radiusFor(stage));
        return line == Integer.MIN_VALUE ? Integer.MIN_VALUE : line + 1;
    }

    /**
     * The water line the untouched ring around a spring of this stage gives. The ring is outside
     * anything the pool reaches, so it shows what a quake did to the ground, not what the spring did.
     */
    public static int waterLineAt(ServerLevel level, int x, int z, int stage) {
        return waterLine(level, x, z, radiusFor(stage));
    }

    public static int radiusFor(int stage) {
        int s = Math.max(1, Math.min(GIANT_STAGE, stage));
        // A giant pool in worlds made since YELLOWSTONE is Grand Prismatic's size against the others: at fifteen
        // blocks it was only half again a large ordinary pool.
        if (s == GIANT_STAGE && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.YELLOWSTONE)) return GRAND_RADIUS;
        return RADIUS[s - 1];
    }

    /** A giant pool's radius in worlds made since YELLOWSTONE, blocks. */
    static final int GRAND_RADIUS = 20;

    /** How far from its vent a pool looks past ground it cannot stand on. */
    private static final double VENT_CLEAR = 3.0;

    /** Logs why a spring could not be built here, at debug level. */
    private static void refuse(int x, int z, int stage, String why, int datumY, int waterY,
                               int cells) {
        GeysersMod.LOGGER.debug(
                "Spring shape refused at {},{} stage {}: {} (datum {}, water {}, {} cells)",
                x, z, stage, why,
                datumY == Integer.MIN_VALUE ? "none" : datumY,
                waterY == Integer.MIN_VALUE ? "none" : waterY, cells);
    }

    /**
     * @param datumY     the original ground level, measured once when the water first reached
     *                   daylight. {@link Integer#MIN_VALUE} reads it off the surrounding land, which is
     *                   right only the first time: a rebuild would sample the spring's own basin and
     *                   site the pool lower each time.
     * @param clearTrees whether to take the canopy off. True when a spring arrives or grows, false on a
     *                   same-stage rebuild, so repeated repairs do not widen a ring of dead trees.
     */
    public static List<BlockPos> build(ServerLevel level, int x, int z, int stage, int datumY,
                                       boolean clearTrees) {
        if (springForm()) return SpringForm.build(level, x, z, stage, datumY, clearTrees);
        stage = Math.max(1, Math.min(MAX_STAGE, stage));
        int radius = radiusFor(stage);

        int waterY = datumY != Integer.MIN_VALUE ? datumY - 1 : waterLine(level, x, z, radius);
        if (waterY == Integer.MIN_VALUE) {
            refuse(x, z, stage, "no reading of the ground", datumY, waterY, 0);
            return List.of();
        }
        // A basin at or under the waterline drains into the sea the moment anything updates it.
        if (waterY <= level.getSeaLevel() + 1) {
            refuse(x, z, stage, "at or under the waterline", datumY, waterY, 0);
            return List.of();
        }

        if (clearTrees) HotSpringSites.clearCanopy(level, x, z, radius + 12);

        List<BlockPos> pool = fillHoles(poolCells(level, x, z, radius, waterY), waterY);
        if (pool.size() < 4) {
            refuse(x, z, stage, "nowhere to put a pool", datumY, waterY, pool.size());
            return List.of();
        }

        BlockState crust = ModBlocks.SINTER.get().defaultBlockState();
        for (BlockPos cell : pool) {
            int cx = cell.getX(), cz = cell.getZ();
            // Open the cell to the sky: anything natural over the water comes out, so no grass lid is
            // left on the pool. The remembered datum keeps this from ratcheting down.
            for (int y = waterY + 1; y <= waterY + OVERBURDEN_CUT; y++) {
                BlockPos p = new BlockPos(cx, y, cz);
                BlockState s = level.getBlockState(p);
                if (s.isAir()) continue;
                if (EruptionHandler.isPlayerPlaced(s) || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, p)) continue;
                level.setBlock(p, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(s));
            }
            // Floor up to the water line where the ground has fallen away below it.
            int g = StepClear.bareY(level, cx, cz);
            int from = g == Integer.MIN_VALUE ? waterY - 1 : Math.min(waterY - 1, g);
            for (int y = from; y <= waterY - 1; y++) {
                BlockPos p = new BlockPos(cx, y, cz);
                if (EruptionHandler.isPlayerPlaced(level.getBlockState(p))) continue;
                level.setBlock(p, Blocks.CALCITE.defaultBlockState(), FLAGS);
            }
            level.setBlock(cell, Blocks.WATER.defaultBlockState(), FLAGS);
        }

        // Warm beds spread through the floor, not one in the middle, so the whole pool steams.
        placeBeds(level, pool, x, z, waterY);

        rim(level, pool, waterY, crust);

        // Colours by age - see paintThermalRings. Stage 1 gets only its own bare deposit.
        HotSpringSites.paintRings(level, pool, x, z, waterY, stage);

        // And where the pool overflows, the streak it has laid down running away downhill.
        runoff(level, pool, waterY, stage);
        return pool;
    }

    /**
     * The sinter streak running downhill from where a mature pool (stage 3+) spills, as at Mammoth Hot
     * Springs. Carbonate comes out of the water fastest along the overflow, so the streak grows out of
     * the rim.
     */
    private static void runoff(ServerLevel level, List<BlockPos> pool, int waterY, int stage) {
        if (stage < 3 || pool.isEmpty()) return;

        // The spill point is the lowest ground just outside the rim. Pool cells go in a set first,
        // since every rim neighbour is tested against them.
        java.util.Set<Long> cells = new java.util.HashSet<>();
        for (BlockPos c : pool) cells.add(net.minecraft.core.BlockPos.asLong(c.getX(), 0, c.getZ()));

        BlockPos lip = null;
        int lowest = Integer.MAX_VALUE;
        java.util.Set<Long> tested = new java.util.HashSet<>();
        // North, south, east, west: the order decides which of two equally low lips wins.
        net.minecraft.core.Direction[] sides = {net.minecraft.core.Direction.NORTH,
                net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST,
                net.minecraft.core.Direction.WEST};
        for (BlockPos c : pool) {
            for (net.minecraft.core.Direction d : sides) {
                int nx = c.getX() + d.getStepX(), nz = c.getZ() + d.getStepZ();
                long key = net.minecraft.core.BlockPos.asLong(nx, 0, nz);
                if (cells.contains(key) || !tested.add(key)) continue;   // inside, or already looked
                int g = StepClear.bareY(level, nx, nz);
                if (g == Integer.MIN_VALUE || g >= lowest) continue;
                lowest = g;
                lip = new BlockPos(nx, g, nz);
            }
        }
        if (lip == null || lowest > waterY + 1) return;    // rimmed all round: nothing spills

        int x = lip.getX(), z = lip.getZ();
        int last = lowest;
        // The heading it set off on, so it can carry straight on across level ground.
        int hx = Integer.signum(x - pool.get(0).getX());
        int hz = Integer.signum(z - pool.get(0).getZ());
        if (hx == 0 && hz == 0) hx = 1;
        java.util.Set<Long> walked = new java.util.HashSet<>();

        int width = 2;
        // Forty steps: the streak has to outrun the colour bands and halo before it shows at all.
        for (int step = 0; step < 40; step++) {
            if (!walked.add(net.minecraft.core.BlockPos.asLong(x, 0, z))) return;   // never twice
            paintRunoff(level, x, z, last, width, step);

            int[] next = flowStep(level, x, z, last, hx, hz);
            if (next == null) return;                       // the ground rises: the flow stops here
            if (last - next[1] > 2) return;                 // a cliff, not a slope
            if (TerrainProbe.hasFluidAbove(level, next[0], next[2])) return;   // reached water

            hx = Integer.signum(next[0] - x); hz = Integer.signum(next[2] - z);
            x = next[0]; last = next[1]; z = next[2];
            // Narrows as it goes, at steps scaled to the forty-step run.
            if (step == 14) width = 1;
            if (step == 30) width = 0;
        }
    }

    /** How far an overflow is followed for water to run into: the streak's own reach. */
    private static final int RILL_REACH = 40;
    /** The highest a stream falls into the water it reaches, blocks. */
    private static final int RILL_FALL = 6;
    /** The highest a stream's bank is built up from the ground beside it, blocks. */
    private static final int BANK_HIGH = 4;

    /**
     * The way a pool's overflow takes to standing water (SPRING_RILLS): the cells it runs over, each {x, ground, z} as
     * they are before it is laid, in order from the lip, and the water it runs into, {x, surface, z}, beside the last.
     * Every step is to a side, never a corner, so the stream laid along it is one body of water.
     */
    public record Rill(int waterY, List<int[]> cells, int[] into) {}

    /**
     * The overflow of a pool of the given cells and water line as far as standing water: another terrace, a lake, a
     * river, the sea. A terrace with one below it in its chain ({@code below}, that pool's cells) spills from the point of
     * its rim nearest that pool and runs to it by level or falling ground, nearer at every step; any other runs from the
     * lowest point of its rim down the steepest way, as its streak does ({@link #runoff}). Null where it reaches none
     * within the streak's reach, would have to climb, goes over a drop of more than two blocks, or the pool is rimmed all
     * round; the water then soaks into the crust it has laid, as it did before.
     */
    public static Rill overflow(ServerLevel level, long[] packed, int waterY, int stage, long[] below) {
        return overflow(level, packed, waterY, stage, below, Double.NaN, 0, 0);
    }

    /**
     * {@link #overflow}, the lip taken among the lowest points of the rim as near as it can be to a bearing (radians, from
     * cx, cz): a pool's rim of crust stands level all round (SPRING_FORM), and the stream leaves it where its colours run.
     * A bearing of NaN takes the first of equals.
     */
    public static Rill overflow(ServerLevel level, long[] packed, int waterY, int stage, long[] below, double bearing, int cx, int cz) {
        if (stage < 3 || packed.length == 0 || waterY == Integer.MIN_VALUE) return null;
        double bestOff = Double.MAX_VALUE;
        Set<Long> own = new HashSet<>();
        for (long c : packed) own.add(c);
        boolean aimed = below != null && below.length > 0;
        int tx = aimed ? unpackX(below[0]) : 0, tz = aimed ? unpackZ(below[0]) : 0;

        // The lip: the lowest ground beside the rim, the first of equals in the order the streak takes; for a terrace,
        // the point of the rim at the water's level nearest the pool below.
        Direction[] sides = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        int lipX = 0, lipZ = 0, lowest = Integer.MAX_VALUE;
        long nearest = Long.MAX_VALUE;
        boolean found = false;
        Set<Long> tested = new HashSet<>();
        for (long c : packed) {
            for (Direction d : sides) {
                int nx = unpackX(c) + d.getStepX(), nz = unpackZ(c) + d.getStepZ();
                long k = key(nx, nz);
                if (own.contains(k) || !tested.add(k)) continue;
                int g = StepClear.bareY(level, nx, nz);
                if (g == Integer.MIN_VALUE) continue;
                if (aimed) {
                    long d2 = (long) (nx - tx) * (nx - tx) + (long) (nz - tz) * (nz - tz);
                    if (g < waterY || g > waterY + 1 || d2 >= nearest) continue;
                    nearest = d2;
                } else if (Double.isNaN(bearing)) {
                    if (g >= lowest) continue;
                } else {
                    double off = Math.abs(net.minecraft.util.Mth.wrapDegrees(Math.toDegrees(Math.atan2(nz - cz, nx - cx) - bearing)));
                    if (g > lowest || g == lowest && off >= bestOff) continue;
                    bestOff = off;
                }
                lowest = g;
                lipX = nx;
                lipZ = nz;
                found = true;
            }
        }
        // Rimmed all round, or a rim standing in the air over ground fallen away: nothing to lay a stream on.
        if (!found || lowest > waterY + 1 || lowest < waterY) return none(packed, found ? "its lip at " + lowest + " against water at " + waterY : "no lip");

        int x = lipX, z = lipZ, last = lowest;
        int hx = Integer.signum(x - unpackX(packed[0])), hz = Integer.signum(z - unpackZ(packed[0]));
        if (hx == 0 && hz == 0) hx = 1;
        List<int[]> cells = new ArrayList<>();
        Set<Long> walked = new HashSet<>();
        for (int step = 0; step < RILL_REACH; step++) {
            if (!walked.add(key(x, z))) return none(packed, "it came back to " + x + "," + z);
            cells.add(new int[]{x, last, z});
            int[] next = aimed ? stepToward(level, x, z, last, own, tx, tz) : rillStep(level, x, z, last, hx, hz, own);
            if (next == null) return none(packed, "the ground rises at " + x + "," + z);   // it soaks away here
            // SPRING_FORM: no further from the vent than its streak, or a giant's ran past the ground its site holds.
            if (!Double.isNaN(bearing) && Math.max(Math.abs(next[0] - cx), Math.abs(next[2] - cz)) > SpringForm.RUN_BOUND)
                return none(packed, "past its reach at " + next[0] + "," + next[2]);
            if (next[0] != x && next[2] != z) {
                // A step to a corner goes by the lower of the two sides beside it, or the water would touch at an edge only.
                int[] a = side(level, next[0], z), b = side(level, x, next[2]);
                int[] by = a == null || own.contains(key(a[0], a[2])) ? b
                        : b == null || own.contains(key(b[0], b[2])) ? a
                        : a[1] <= b[1] ? a : b;
                if (by == null || own.contains(key(by[0], by[2])) || by[1] > last + 1) return none(packed, "no side to a corner at " + x + "," + z);
                if (TerrainProbe.hasFluidAbove(level, by[0], by[2])) return into(waterY, cells, level, by);
                if (!walked.add(key(by[0], by[2]))) return none(packed, "it came back to " + by[0] + "," + by[2]);
                cells.add(by);
            }
            if (TerrainProbe.hasFluidAbove(level, next[0], next[2])) return into(waterY, cells, level, next);
            // A terrace's rim stands over the slope below it, and the water falls from it, as at Pamukkale; higher than
            // that it is a cliff, and the water is spray before it reaches the ground.
            if (last - next[1] > RILL_FALL) return none(packed, "a drop at " + next[0] + "," + next[2]);
            hx = Integer.signum(next[0] - x); hz = Integer.signum(next[2] - z);
            x = next[0]; last = next[1]; z = next[2];
        }
        return none(packed, "no water within reach");
    }

    /** No stream: says why at the verbose log, so where they are missing can be read. */
    private static Rill none(long[] packed, String why) {
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{}: overflow runs into no water ({})", unpackX(packed[0]), unpackZ(packed[0]), why);
        return null;
    }

    /** A column beside, as {x, ground, z}, or null where it has no ground. */
    private static int[] side(ServerLevel level, int x, int z) {
        int g = StepClear.bareY(level, x, z);
        return g == Integer.MIN_VALUE ? null : new int[]{x, g, z};
    }

    /**
     * The way ends in the water of the column given: its surface is the highest water over its floor. Only standing water
     * ends it: not lava, and not water running off somewhere, which a pool leaking at its edge had spread round it.
     */
    private static Rill into(int waterY, List<int[]> cells, ServerLevel level, int[] col) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(col[0], col[1] + 1, col[2]);
        net.minecraft.world.level.material.FluidState f = level.getBlockState(m).getFluidState();
        if (!f.is(net.minecraft.tags.FluidTags.WATER) || !f.isSource()) return null;
        int top = col[1] + 1;
        while (!level.getBlockState(m.set(col[0], top + 1, col[2])).getFluidState().isEmpty()) top++;
        return new Rill(waterY, cells, new int[]{col[0], top, col[2]});
    }

    /**
     * The next cell on the way to the pool below a terrace: one never higher than here and nearer that pool's middle,
     * the most nearer first, a fall counting a little for it. Null where every way nearer climbs.
     */
    private static int[] stepToward(ServerLevel level, int x, int z, int here, Set<Long> own, int tx, int tz) {
        int[] best = null;
        double bestScore = -Double.MAX_VALUE;
        double now = Math.sqrt((double) (x - tx) * (x - tx) + (double) (z - tz) * (z - tz));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (own.contains(key(x + dx, z + dz))) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE || g > here) continue;
                double then = Math.sqrt((double) (x + dx - tx) * (x + dx - tx) + (double) (z + dz - tz) * (z + dz - tz));
                if (then >= now) continue;
                double score = (now - then) + 0.25 * (here - g);
                if (score > bestScore) { bestScore = score; best = new int[]{x + dx, g, z + dz}; }
            }
        }
        return best;
    }

    /** {@link #flowStep}, never back into the pool the water came out of. */
    private static int[] rillStep(ServerLevel level, int x, int z, int here, int hx, int hz, Set<Long> own) {
        int[] best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (own.contains(key(x + dx, z + dz))) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE || g > here) continue;
                double dist = (dx != 0 && dz != 0) ? Math.sqrt(2.0) : 1.0;
                double score = (here - g) / dist * 4.0 + (dx * hx + dz * hz) * 0.5;
                if (score > bestScore) { bestScore = score; best = new int[]{x + dx, g, z + dz}; }
            }
        }
        return best;
    }

    /**
     * Lays the stream along its way: in every cell the river's still water a block deep, cut down to the level it has
     * come to and never above it, on a bed of the spring's crust; banked at the sides with crust where the ground beside
     * comes out a block or two low; falling down the face of each step it comes down, and over the water it runs into where
     * that stands lower. Nothing is written unless all of it can be: no player's block, nothing over air.
     *
     * @return whether it was laid
     */
    public static boolean layRill(ServerLevel level, Rill r) {
        List<int[]> cells = r.cells();
        int n = cells.size();
        int[] w = new int[n];
        for (int i = 0; i < n; i++) w[i] = i == 0 ? r.waterY() : Math.min(cells.get(i)[1], w[i - 1]);
        int[] t = r.into();
        int lastW = w[n - 1];
        if (t[1] > lastW || lastW - t[1] > RILL_FALL) return unlaid(r, "the water it reaches stands at " + t[1] + ", the stream at " + lastW);

        Set<Long> path = new HashSet<>();
        for (int[] c : cells) path.add(key(c[0], c[2]));
        path.add(key(t[0], t[2]));

        java.util.Map<BlockPos, BlockState> writes = new java.util.LinkedHashMap<>();
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        BlockState falling = water.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 8);
        Direction[] sides = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (int i = 0; i < n; i++) {
            int[] c = cells.get(i);
            int x = c[0], z = c[2], g = c[1], y = w[i];
            int[] to = i + 1 < n ? cells.get(i + 1) : t;
            int way = com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.wayOf(to[0] - x, to[2] - z);
            // Cut down to the water's level: only what the land laid down, never a build.
            for (int yy = y + 1; yy <= g; yy++) {
                BlockState s = level.getBlockState(new BlockPos(x, yy, z));
                if (s.isAir()) continue;
                if (!cuttable(s)) return unlaid(r, "a block it cannot cut at " + x + "," + yy + "," + z);
                writes.put(new BlockPos(x, yy, z), Blocks.AIR.defaultBlockState());
            }
            BlockState at = level.getBlockState(new BlockPos(x, y, z));
            if (!at.isAir() && !cuttable(at) && at.getFluidState().isEmpty()) return unlaid(r, "a block in its way at " + x + "," + y + "," + z);
            writes.put(new BlockPos(x, y, z), water.setValue(com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.FLOW, way));
            BlockPos bed = new BlockPos(x, y - 1, z);
            BlockState under = level.getBlockState(bed);
            if (under.isAir() || !under.getFluidState().isEmpty()) return unlaid(r, "nothing under it at " + x + "," + y + "," + z);
            if (cuttable(under)) writes.put(bed, deposit(level, x, z));
            // Down the face of the step it came down, falling the way it runs.
            if (i > 0 && y < w[i - 1]) {
                int[] from = cells.get(i - 1);
                BlockState fall = falling.setValue(com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.FLOW,
                        com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.wayOf(x - from[0], z - from[2]));
                for (int yy = y + 1; yy <= w[i - 1]; yy++) {
                    BlockPos p = new BlockPos(x, yy, z);
                    BlockState s = level.getBlockState(p);
                    if (!writes.containsKey(p) && !s.isAir() && !TerrainProbe.isVegetation(s)) return unlaid(r, "a block where it falls at " + x + "," + yy + "," + z);
                    writes.put(p, fall);
                }
            }
            // Banks: the side at the water's level must hold it, a block of crust on ground a block low.
            for (Direction d : sides) {
                int sx = x + d.getStepX(), sz = z + d.getStepZ();
                if (path.contains(key(sx, sz))) continue;
                BlockPos side = new BlockPos(sx, y, sz);
                BlockState s = level.getBlockState(side);
                if (!s.getFluidState().isEmpty()) continue;            // water beside: one body
                if (!s.isAir() && !TerrainProbe.isVegetation(s)) continue;
                // A bank down to the ground, as high as the terrace's own rim stands over the slope at most; where the
                // side looks down on water, the pool sunk into the slope below, the stream spills over into it there too.
                int foot = y - 1;
                BlockState fs = level.getBlockState(new BlockPos(sx, foot, sz));
                while (foot > y - RILL_FALL && open(fs) && fs.getFluidState().isEmpty()) {
                    foot--;
                    fs = level.getBlockState(new BlockPos(sx, foot, sz));
                }
                if (fs.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                    BlockState spill = falling.setValue(com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.FLOW,
                            com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.wayOf(sx - x, sz - z));
                    for (int yy = foot + 1; yy <= y; yy++) writes.put(new BlockPos(sx, yy, sz), spill);
                    continue;
                }
                if (open(fs) || y - foot > BANK_HIGH)
                    return unlaid(r, "ground falling away beside it at " + sx + "," + y + "," + sz);
                for (int yy = foot + 1; yy <= y; yy++) writes.put(new BlockPos(sx, yy, sz), deposit(level, sx, sz));
            }
            for (int yy = y + 1; yy <= y + 2; yy++) {
                BlockPos p = new BlockPos(x, yy, z);
                if (!writes.containsKey(p) && TerrainProbe.isVegetation(level.getBlockState(p))) writes.put(p, Blocks.AIR.defaultBlockState());
            }
        }
        // Over the water it runs into, where that stands lower than the stream.
        if (lastW > t[1]) {
            int[] from = cells.get(n - 1);
            BlockState fall = falling.setValue(com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.FLOW,
                    com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.wayOf(t[0] - from[0], t[2] - from[2]));
            for (int yy = t[1] + 1; yy <= lastW; yy++) {
                BlockPos p = new BlockPos(t[0], yy, t[2]);
                BlockState s = level.getBlockState(p);
                if (!s.isAir() && !TerrainProbe.isVegetation(s)) return unlaid(r, "a block over the water it reaches at " + t[0] + "," + yy + "," + t[2]);
                writes.put(p, fall);
            }
        }
        for (java.util.Map.Entry<BlockPos, BlockState> e : writes.entrySet()) level.setBlock(e.getKey(), e.getValue(), FLAGS);
        RILLS.increment();
        return true;
    }

    /** Not laid: says why at the verbose log. */
    private static boolean unlaid(Rill r, String why) {
        int[] lip = r.cells().get(0);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Overflow from {},{} not laid ({})", lip[0], lip[2], why);
        return false;
    }

    /** Laid so far, for the cost readout. */
    private static final java.util.concurrent.atomic.LongAdder RILLS = new java.util.concurrent.atomic.LongAdder();

    public static long rills() {
        return RILLS.sum();
    }

    /** Nothing to hold water up: air, water or a plant. */
    private static boolean open(BlockState s) {
        return s.isAir() || !s.getFluidState().isEmpty() || TerrainProbe.isVegetation(s);
    }

    /** Ground a stream may be cut into: anything the land laid down, nothing anyone built, nothing that holds a block entity. */
    private static boolean cuttable(BlockState s) {
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || SteamVents.keeps(s)) return false;
        return TerrainProbe.isVegetation(s) || !EruptionHandler.isPlayerPlaced(s);
    }

    /**
     * The crust a stream lays on its bed and banks: mostly travertine, some sinter; since SPRING_FORM the one deposit of
     * the ground it runs over ({@link ThermalDeposit}), as its pool's.
     */
    private static BlockState deposit(ServerLevel level, int x, int z) {
        if (springForm()) return (ThermalDeposit.travertine(level, x, z) ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
        return SiteDice.of(level).nextInt(3) == 0
                ? ModBlocks.SINTER.get().defaultBlockState()
                : ModBlocks.TRAVERTINE.get().defaultBlockState();
    }

    /**
     * The next cell the overflow runs to: downhill if there is one, otherwise straight on across level
     * ground. Minecraft slopes are staircases of flats, so a walk that needs a strictly lower neighbour
     * stops one block from the rim.
     *
     * @return {x, groundY, z}, or null if there is nowhere level or lower to go
     */
    static int[] flowStep(ServerLevel level, int x, int z, int here, int hx, int hz) {
        int[] best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE || g > here) continue;      // never uphill
                double dist = (dx != 0 && dz != 0) ? Math.sqrt(2.0) : 1.0;
                // Drop dominates; the old heading only decides between equal options, which is what
                // keeps a run across a flat going straight instead of wandering back on itself.
                double score = (here - g) / dist * 4.0 + (dx * hx + dz * hz) * 0.5;
                if (score > bestScore) { bestScore = score; best = new int[]{x + dx, g, z + dz}; }
            }
        }
        return best;
    }

    /** One rung of the streak, across the flow. */
    private static void paintRunoff(ServerLevel level, int x, int z, int y, int width, int step) {
        for (int dx = -width; dx <= width; dx++) {
            for (int dz = -width; dz <= width; dz++) {
                if (dx * dx + dz * dz > width * width + width) continue;
                // Ragged at the sides, solid down the middle.
                if ((dx != 0 || dz != 0) && SiteDice.of(level).nextInt(3) == 0) continue;

                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE || Math.abs(g - y) > 1) continue;
                if (TerrainProbe.hasFluidAbove(level, x + dx, z + dz)) continue;

                BlockPos at = new BlockPos(x + dx, g, z + dz);
                BlockState s = level.getBlockState(at);
                if (s.is(Blocks.BEDROCK) || !s.getFluidState().isEmpty()) continue;
                if (EruptionHandler.isPlayerPlaced(s)) continue;
                // Leave the colour bands, the bed and the pool's calcite alone; dry crust is fair game.
                if (isMatBlock(s) || s.is(ModBlocks.HOT_SPRING.get()) || s.is(Blocks.CALCITE)) continue;

                StepClear.clear(level, x + dx, g, z + dz, 2);
                // Pale carbonate, brighter than the halo it crosses, so it reads as a streak.
                BlockState put = SiteDice.of(level).nextInt(5) == 0
                        ? Blocks.CALCITE.defaultBlockState()
                        : SiteDice.of(level).nextInt(2) == 0
                            ? ModBlocks.TRAVERTINE.get().defaultBlockState()
                            : ModBlocks.SINTER.get().defaultBlockState();
                level.setBlock(at, put, FLAGS);
            }
        }
    }

    /**
     * Puts a pool's own basin back after a quake moved the floor under it: natural ground that rose into the
     * pool comes out up to six blocks over the water line, and columns that fell away are floored to just
     * under it, eight blocks at most. Only the pool's recorded columns are touched.
     *
     * @return false when nothing is recorded or one of its columns is not loaded
     */
    public static boolean restoreBasin(ServerLevel level, long[] cells, int waterY) {
        if (cells.length == 0 || waterY <= level.getMinBuildHeight() + 8) return false;
        for (long c : cells) {
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(unpackX(c), waterY, unpackZ(c)))) return false;
        }
        for (long c : cells) {
            int x = unpackX(c), z = unpackZ(c);
            for (int y = waterY; y <= waterY + 6; y++) {
                BlockPos p = new BlockPos(x, y, z);
                BlockState s = level.getBlockState(p);
                if (s.isAir() || !s.getFluidState().isEmpty()) continue;
                if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s)) continue;
                level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
            }
            int g = StepClear.bareY(level, x, z);
            if (g == Integer.MIN_VALUE || g >= waterY - 1) continue;
            for (int y = Math.max(g + 1, waterY - 8); y <= waterY - 1; y++) {
                BlockPos p = new BlockPos(x, y, z);
                BlockState s = level.getBlockState(p);
                if (EruptionHandler.isPlayerPlaced(s)) continue;
                // Water left standing here is taken up first: calcite set into it pushed it out over the rim (Flowing Fluids).
                if (!s.getFluidState().isEmpty()) level.setBlock(p, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(s));
                level.setBlock(p, Blocks.CALCITE.defaultBlockState(), FLAGS);
            }
        }
        return true;
    }

    // === Internals ==========================================================

    /**
     * The water line: one below the median ground of a ring outside the pool. The ring starts past the
     * furthest the pool's wobbled edge can reach ({@link #MAX_WOBBLE}), so rebuilding a pool can never
     * lower the ground its own datum is measured from.
     */
    private static int waterLine(ServerLevel level, int x, int z, int radius) {
        List<Integer> heights = new ArrayList<>();
        int inner = (int) Math.ceil(radius * MAX_WOBBLE) + REFERENCE_GAP, outer = inner + 2;
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 < inner * inner || d2 > outer * outer) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g != Integer.MIN_VALUE) heights.add(g);
            }
        }
        if (heights.size() < 8) return Integer.MIN_VALUE;
        heights.sort(null);
        // The median, not the mean: one cliff in the ring must not drag the whole pool with it.
        return heights.get(heights.size() / 2) - 1;
    }

    /** The pool as one connected region at the water line: a flood fill to a wobbled edge. */
    private static List<BlockPos> poolCells(ServerLevel level, int x, int z, int radius, int waterY) {
        double phaseA = SiteDice.of(level).nextDouble() * Math.PI * 2;
        double phaseB = SiteDice.of(level).nextDouble() * Math.PI * 2;

        List<BlockPos> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{x, z});
        seen.add(key(x, z));

        while (!queue.isEmpty() && out.size() < 2048) {
            int[] c = queue.poll();
            int cx = c[0], cz = c[1];
            int dx = cx - x, dz = cz - z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            // A wobbled edge, so a spring is not a disc.
            double ang = Math.atan2(dz, dx);
            double reach = radius * (1.0 + 0.22 * Math.sin(2 * ang + phaseA)
                    + 0.12 * Math.sin(3 * ang + phaseB));
            if (dist > reach) continue;

            int g = StepClear.bareY(level, cx, cz);
            if (g == Integer.MIN_VALUE) continue;
            // A crack the quake opened through the vent itself stands in the way of nothing round it.
            boolean unfit = g > waterY + 2 || waterY - g > 6;   // the land rises, or a hollow too deep to floor: the pool ends
            if (unfit && dist > VENT_CLEAR) continue;
            if (dist > 1 && foreignWater(level, cx, cz, waterY)) continue;
            if (EruptionHandler.isPlayerPlaced(level.getBlockState(new BlockPos(cx, g, cz)))) continue;

            if (!unfit) out.add(new BlockPos(cx, waterY, cz));
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = cx + d.getStepX(), nz = cz + d.getStepZ();
                if (seen.add(key(nx, nz))) queue.add(new int[]{nx, nz});
            }
        }
        return out;
    }

    /**
     * Standing water the pool must not spread into: a lake, a river, the sea. Told from the spring's own
     * water by what it stands on, so a growing spring can flood past its previous stage's pool.
     */
    private static boolean foreignWater(ServerLevel level, int x, int z, int waterY) {
        if (!TerrainProbe.hasFluidAbove(level, x, z)) return false;
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE) return true;
        boolean ourLine = g + 1 == waterY;
        boolean ourFloor = isCrust(level.getBlockState(new BlockPos(x, g, z)));
        return !(ourLine && ourFloor);
    }

    /**
     * Adds the cells the pool encloses to the pool, so no island of dirt or pillar of crust is left
     * standing in the water. Found by flooding inward from the bounding box.
     */
    static List<BlockPos> fillHoles(List<BlockPos> pool, int waterY) {
        if (pool.isEmpty()) return pool;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        Set<Long> inPool = new HashSet<>();
        for (BlockPos p : pool) {
            inPool.add(key(p.getX(), p.getZ()));
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
        }
        minX--; maxX++; minZ--; maxZ++;

        Set<Long> outside = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        for (int x = minX; x <= maxX; x++) {
            queue.add(new int[]{x, minZ}); queue.add(new int[]{x, maxZ});
        }
        for (int z = minZ; z <= maxZ; z++) {
            queue.add(new int[]{minX, z}); queue.add(new int[]{maxX, z});
        }
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            int x = c[0], z = c[1];
            if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
            long k = key(x, z);
            if (inPool.contains(k) || !outside.add(k)) continue;
            queue.add(new int[]{x + 1, z}); queue.add(new int[]{x - 1, z});
            queue.add(new int[]{x, z + 1}); queue.add(new int[]{x, z - 1});
        }

        List<BlockPos> full = new ArrayList<>(pool);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                long k = key(x, z);
                if (!inPool.contains(k) && !outside.contains(k)) {
                    full.add(new BlockPos(x, waterY, z));
                }
            }
        }
        return full;
    }

    /** A course of sinter round the lip, so the pool is held by the spring's own crust. */
    private static void rim(ServerLevel level, List<BlockPos> pool, int waterY, BlockState crust) {
        Set<Long> inside = new HashSet<>();
        for (BlockPos p : pool) inside.add(key(p.getX(), p.getZ()));

        for (BlockPos p : pool) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = p.getX() + d.getStepX(), z = p.getZ() + d.getStepZ();
                if (inside.contains(key(x, z))) continue;

                // The wall: both the water line and the block under it must hold water, or the pool
                // leaks underneath. Vegetation does not hold water.
                for (int dy = -1; dy <= 0; dy++) {
                    BlockPos edge = new BlockPos(x, waterY + dy, z);
                    BlockState s = level.getBlockState(edge);
                    if (EruptionHandler.isPlayerPlaced(s)) continue;
                    // The river's still water beside is the pool's own overflow running off (SPRING_RILLS): a rebuild
                    // walling it over cut the stream off from the pool.
                    boolean holdsWater = !s.isAir() && s.getFluidState().isEmpty()
                            && !TerrainProbe.isVegetation(s)
                            || s.getFluidState().getType() instanceof com.jeladastudios.ftsgeology.fluid.RiverWaterFluid
                            && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_RILLS);
                    if (holdsWater) continue;
                    level.setBlock(edge, crust, FLAGS);
                }

                // And a broken lip above it, for looks rather than containment.
                BlockPos lip = new BlockPos(x, waterY + 1, z);
                BlockState s = level.getBlockState(lip);
                if (EruptionHandler.isPlayerPlaced(s)) continue;
                if (!s.isAir() && !TerrainProbe.isVegetation(s)) continue;
                if (SiteDice.of(level).nextInt(3) != 0) continue;
                level.setBlock(lip, crust, FLAGS);
            }
        }
    }

    /** One warm bed per {@link #CELLS_PER_BED} of pool floor, and always one at the vent. */
    private static void placeBeds(ServerLevel level, List<BlockPos> pool, int x, int z, int waterY) {
        BlockState bed = ModBlocks.HOT_SPRING.get().defaultBlockState();

        BlockPos vent = new BlockPos(x, waterY - 1, z);
        boolean ventInPool = pool.stream().anyMatch(p -> p.getX() == x && p.getZ() == z);
        if (ventInPool) seatBed(level, vent, bed);

        int wanted = Math.max(1, pool.size() / CELLS_PER_BED);
        int placed = ventInPool ? 1 : 0;
        for (int i = 0; i < pool.size() && placed < wanted; i++) {
            // Spread over the list rather than clustered, so the heat is spread over the floor.
            BlockPos cell = pool.get((i * 7 + 3) % pool.size());
            if (cell.getX() == x && cell.getZ() == z) continue;
            seatBed(level, new BlockPos(cell.getX(), waterY - 1, cell.getZ()), bed);
            placed++;
        }
    }

    private static void seatBed(ServerLevel level, BlockPos at, BlockState bed) {
        if (EruptionHandler.isPlayerPlaced(level.getBlockState(at))) return;
        level.setBlock(at, bed, FLAGS);
        level.setBlock(at.below(2), Blocks.MAGMA_BLOCK.defaultBlockState(), FLAGS);
        MagmaSealing.seal(level, at.below(2), false);
    }

    /** What state a spring's pool is in. */
    public enum Health {
        /** Wet and whole. */
        FINE,
        /** Something has been dropped in it, but the outlet is clear. The spring flushes it. */
        FOULED,
        /** Buried past the point where the outlet can clear itself. The water goes elsewhere. */
        BLOCKED
    }

    /**
     * How much of the pool this spring actually built is still water: FINE from 90%, FOULED (flushed
     * and rebuilt) from 50%, otherwise BLOCKED. Measured against the recorded cells rather than a disc,
     * which would count the pool's own rim as dry.
     *
     * @param cells  the pool cells from the last successful {@link #build}, packed by {@link #key}
     * @param waterY the water line those cells sit at
     */
    public static Health health(ServerLevel level, long[] cells, int waterY) {
        if (cells == null || cells.length == 0) return Health.BLOCKED;
        int wet = 0;
        for (long c : cells) {
            BlockPos p = new BlockPos(unpackX(c), waterY, unpackZ(c));
            if (!level.getBlockState(p).getFluidState().isEmpty()) wet++;
        }
        double wetShare = (double) wet / cells.length;
        if (wetShare >= 0.9) return Health.FINE;
        if (wetShare >= 0.5) return Health.FOULED;
        return Health.BLOCKED;
    }

    /** Packs pool cells for storage on the block entity that owns them. */
    public static long[] pack(List<BlockPos> pool) {
        long[] out = new long[pool.size()];
        for (int i = 0; i < out.length; i++) out[i] = key(pool.get(i).getX(), pool.get(i).getZ());
        return out;
    }

    /** Material a spring lays down, including its warm beds, which it may therefore take up again. */
    static boolean isCrust(BlockState s) {
        return s.is(Blocks.CALCITE) || s.is(ModBlocks.SINTER.get())
                || s.is(ModBlocks.HOT_SPRING.get()) || s.is(Blocks.MAGMA_BLOCK) || isMat(s);
    }

    /** Exposed so a spring can tell its own water from a lake that reaches the same column. */
    public static boolean isMatBlock(BlockState s) {
        return isMat(s);
    }

    /** True for a spring's colour bands, warm bed, or calcite pool floor under water. */
    public static boolean isSpringGround(BlockState s, boolean underWater) {
        return isMat(s) || s.is(ModBlocks.HOT_SPRING.get()) || (underWater && s.is(Blocks.CALCITE));
    }

    private static boolean isMat(BlockState s) {
        return s.is(ModBlocks.MICROBIAL_MAT_GREEN.get())
                || s.is(ModBlocks.MICROBIAL_MAT_YELLOW.get())
                || s.is(ModBlocks.MICROBIAL_MAT_ORANGE.get())
                || s.is(ModBlocks.MICROBIAL_MAT_BROWN.get());
    }

    public static long key(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xFFFFFFFFL);
    }

    public static int unpackX(long k) {
        return (int) (k >> 32);
    }

    public static int unpackZ(long k) {
        return (int) k;
    }
}
