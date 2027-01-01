// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Works out what an earthquake does to the ground, in three stages.
 *
 * <ol>
 *   <li>{@link #traceFault} follows the plate boundary out from the epicentre, re-reading the strike
 *       as it goes, and stops where the boundary ends or changes kind. Pure maths over the seed.</li>
 *   <li>{@link #snapshot} copies only the corridor along that trace, on the server thread.</li>
 *   <li>{@link #plan} turns the snapshot into an edit list on a worker thread; {@link Earthquake}
 *       applies it a slice per tick.</li>
 * </ol>
 *
 * <p>The corridor is enumerated on the integer block lattice ({@link #forEachCorridorColumn}).
 * Stepping along and across the fault and rounding misses up to a fifth of the columns on a
 * diagonal fault, and the missed columns stand up as pillars.</p>
 *
 * <p>By boundary: a graben with an axial fissure at a rift, an asymmetric trench and arc at
 * subduction, one lopsided range with a foreland basin at collision, and ground carried along the
 * strike at a transform.</p>
 */
public final class QuakePlanner {

    private QuakePlanner() {}

    /** One block change queued by a quake. */
    /**
     * One block the quake writes. {@code carried} marks what stood on the ground moving with it, which is not the
     * ground being dug away: the settling afterwards reads only real digging as ground gone from under something.
     */
    public record Edit(BlockPos pos, BlockState state, boolean carried) {
        public Edit(BlockPos pos, BlockState state) {
            this(pos, state, false);
        }
    }

    /** A point on the rupture, carrying the local fault direction and how much it slipped. */
    public record TracePoint(int x, int z, double strikeX, double strikeZ, double slip) {}

    /** A fully planned earthquake, ready to be applied on the server thread. */
    public record Plan(BlockPos epicentre, FaultType type, double magnitude,
                       double depthMetres, int ruptureLength, List<Edit> edits, long[] wrecked,
                       List<Isolation.Lift> lifts, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap moves) {
        public Plan(BlockPos epicentre, FaultType type, double magnitude,
                    double depthMetres, int ruptureLength, List<Edit> edits, long[] wrecked) {
            this(epicentre, type, magnitude, depthMetres, ruptureLength, edits, wrecked, List.of(),
                    new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap());
        }
    }

    /** How far apart the fault is re-sampled while tracing; between these the strike is lerped. */
    private static final int TRACE_STEP = 8;

    /** Ceiling on how many columns one quake may copy, so a giant event cannot stall the tick. */
    private static final int MAX_SNAPSHOT_COLUMNS = 400_000;

    /** Deepest stack any column ever captures. Also the deepest anything may be carved. */
    private static final int MAX_CAPTURE_DEPTH = 29;

    // === Stage 1: follow the fault ==========================================

    /**
     * Rupture length from magnitude, using the standard surface-rupture scaling
     * {@code log10(L km) = 0.69 M - 3.22}.
     *
     * <p>Kilometres become blocks through the <b>horizontal</b> depth scale, not the vertical one:
     * the world is squashed vertically but not horizontally.</p>
     */
    public static int ruptureLengthBlocks(double magnitude) {
        double km = Math.pow(10.0, 0.69 * magnitude - 3.22);
        int blocks = (int) Math.round(km * 1000.0 / DepthScale.metresPerBlockHorizontal());
        return Mth.clamp(blocks, 24, GeyserConfig.QUAKE_MAX_RUPTURE.get());
    }

    /**
     * The core slipped band right at the fault. This is the seed the wider landforms are scaled
     * from; it is NOT how far the quake reaches - see {@link #deformationHalfWidth}.
     */
    public static int ruptureHalfWidth(double magnitude) {
        return Mth.clamp((int) Math.round(1 + magnitude * 0.9), 2, 14);
    }

    /**
     * How far either side of the fault this style of quake actually moves ground. Every deformation
     * profile below is scaled from the same numbers this uses, and {@link #snapshot} sizes the
     * corridor from it, so the corridor can never be narrower than the landform being built.
     */
    public static int deformationHalfWidth(FaultType type, double magnitude) {
        int core = ruptureHalfWidth(magnitude);
        return switch (type) {
            case DIVERGENT -> {
                int floor = grabenHalfFloor(magnitude, 1.0);
                yield floor + riftShoulderReach(floor) + 4;
            }
            case TRANSFORM -> strikeSlipHalfWidth(magnitude) + strikeSlipOffset(magnitude, 1.0) + 4;
            case CONVERGENT_SUBDUCTION ->
                    Math.max(arcHalfWidth(core), (int) Math.round(trenchReach(core) * OUTER_RISE_END)) + 4;
            case CONVERGENT_COLLISION -> beltHalfWidth(core) + 4;
            case INTERIOR -> 0;
        };
    }

    /**
     * Walks the boundary out from the epicentre in both directions, following its curve. Stops early
     * where the fault stops being the same kind of fault, or fades out - so a rupture naturally ends
     * at a triple junction instead of ploughing on across a neighbouring plate.
     *
     * <p>The boundary is read as the ground shows it ({@code ShownBoundary}, round 363): the plate model's own
     * direction is the straight one of the bent coordinates the relief world reads its plates on, up to fifty-odd
     * degrees off the line as it lies, and a rupture that followed it walked off the line into the plate. A natural
     * rupture is also turned back towards the line where it has drifted from it ({@link #steer}).</p>
     */
    public static List<TracePoint> traceFault(ServerLevel level, BlockPos epicentre,
                                              FaultType type, double magnitude,
                                              double seedStrikeX, double seedStrikeZ,
                                              boolean forced) {
        int halfLength = Math.max(8, ruptureLengthBlocks(magnitude) / 2);
        List<TracePoint> forward = walk(level, epicentre, type, seedStrikeX, seedStrikeZ, halfLength, 1, forced);
        List<TracePoint> backward = walk(level, epicentre, type, seedStrikeX, seedStrikeZ, halfLength, -1, forced);

        List<TracePoint> all = new ArrayList<>(backward.size() + forward.size());
        // The backward half runs away from the epicentre: reverse it, and drop its first point,
        // which the forward half also has.
        for (int i = backward.size() - 1; i >= 1; i--) all.add(backward.get(i));
        all.addAll(forward);

        // Point each strike at the next point: the corridor is laid out forward from each point.
        for (int i = 0; i < all.size() - 1; i++) {
            TracePoint a = all.get(i), b = all.get(i + 1);
            double dx = b.x() - a.x(), dz = b.z() - a.z();
            double l = Math.sqrt(dx * dx + dz * dz);
            if (l < 1.0e-6) continue;
            all.set(i, new TracePoint(a.x(), a.z(), dx / l, dz / l, a.slip()));
        }
        return all;
    }

    /**
     * One direction of the walk. {@code sign} is +1 along the strike or -1 against it.
     *
     * <p>The strike stored on each point is the direction the segment actually RUNS, sign included,
     * because {@link #forEachCorridorColumn} lays its corridor out forward from the point.</p>
     */
    private static List<TracePoint> walk(ServerLevel level, BlockPos start, FaultType type,
                                         double strikeX, double strikeZ, int halfLength, int sign,
                                         boolean forced) {
        List<TracePoint> pts = new ArrayList<>();
        double x = start.getX(), z = start.getZ();
        double sx = strikeX, sz = strikeZ;
        double len = Math.sqrt(sx * sx + sz * sz);
        if (len < 1.0e-6) { sx = 1; sz = 0; } else { sx /= len; sz /= len; }

        for (int travelled = 0; travelled <= halfLength; travelled += TRACE_STEP) {
            // Slip tapers to nothing at the ends of the rupture, as real slip does.
            double slip = 1.0 - (travelled / (double) (halfLength + 1));
            pts.add(new TracePoint((int) Math.round(x), (int) Math.round(z),
                    sx * sign, sz * sign, Math.max(0.0, slip)));

            // Step forward, then re-read the fault so the next segment follows its curve.
            double px = x, pz = z;
            x += sx * TRACE_STEP * sign;
            z += sz * TRACE_STEP * sign;
            int rx = (int) Math.round(x), rz = (int) Math.round(z);
            // A rift breaks along its valley's axis, the line its young basalt is laid on, not along the plates' line,
            // which the valley's warp carries off it. There the step takes its way from the axis, so only the kind and
            // the stress are read (one plate reading, not the five of the line's direction).
            if (type == FaultType.DIVERGENT) {
                double[] on = onRiftAxis(level.getSeed(), x, z);
                if (on != null) {
                    PlateSample rs = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.plates(level, rx, rz);
                    x = on[0];
                    z = on[1];
                    if (!forced && (rs.faultType() != type || rs.stress() <= 0.02)) break;
                    double nsx = (x - px) * sign, nsz = (z - pz) * sign, nlen = Math.hypot(nsx, nsz);
                    if (nlen > 1.0e-6 && nsx * sx + nsz * sz > 0) {
                        sx = nsx / nlen;
                        sz = nsz / nlen;
                    }
                    continue;
                }
            }
            com.jeladastudios.ftsgeology.tectonics.ShownBoundary.Reading shown =
                    com.jeladastudios.ftsgeology.tectonics.ShownBoundary.at(level, rx, rz);
            PlateSample s = shown.sample();
            // A natural rupture ends where the boundary changes kind. A forced one (the command)
            // keeps going so a style can be shown anywhere.
            if (!forced && (s.faultType() != type || s.stress() <= 0.02)) break;
            if (forced && s.faultType() != type) continue;   // keep the current strike and carry on

            double nsx = shown.strikeX(), nsz = shown.strikeZ();
            // The strike is a line, not an arrow: flip it if it points back the way we came.
            if (nsx * sx + nsz * sz < 0) { nsx = -nsx; nsz = -nsz; }
            // A natural rupture keeps to the line; a forced one only takes its way. The step goes against the strike on
            // the way back ({@code sign}), so the pull towards the line is turned with it.
            if (!forced) {
                double[] t = steer(nsx, nsz, shown.normalX() * sign, shown.normalZ() * sign, shown.distance(), TRACE_STEP);
                nsx = t[0];
                nsz = t[1];
            }
            double nlen = Math.sqrt(nsx * nsx + nsz * nsz);
            if (nlen > 1.0e-6) { sx = nsx / nlen; sz = nsz / nlen; }
        }
        return pts;
    }

    /**
     * The way a rupture's next step goes: along the line ({@code strikeX, strikeZ}), turned towards it ({@code towardX,
     * towardZ}, the way across to the line) by how far off it the trace stands, {@code off} blocks, at most half a step
     * in a step: some twenty-seven degrees, so a trace that has drifted off a bend comes back over a few steps and one on
     * the line goes straight along it. A unit vector. Pure.
     */
    static double[] steer(double strikeX, double strikeZ, double towardX, double towardZ, double off, double step) {
        double pull = Math.max(0.0, Math.min(off, 0.5 * step)) / step;
        double x = strikeX + towardX * pull, z = strikeZ + towardZ * pull;
        double l = Math.hypot(x, z);
        if (l < 1.0e-9) return new double[]{strikeX, strikeZ};
        return new double[]{x / l, z / l};
    }

    /** How far from a rift's axis a point is still moved onto it, blocks. */
    private static final double AXIS_REACH = 64.0;

    /**
     * The point on a rift's axis nearest a place, {x, z}, moved down the axis's distance; null where no rift's axis is
     * within {@link #AXIS_REACH}. The axis is read off the warped ground the valley and its basalt strip are drawn on.
     */
    public static double[] onRiftAxis(long seed, double x, double z) {
        com.jeladastudios.ftsgeology.tectonics.GeologyParams gp = com.jeladastudios.ftsgeology.tectonics.GeologyParams.current();
        double px = x, pz = z;
        for (int i = 0; i < 5; i++) {
            double d = axisOff(seed, gp, px, pz);
            if (d >= AXIS_REACH) return null;
            if (d < 1.0) break;
            double gx = axisOff(seed, gp, px + 2, pz) - axisOff(seed, gp, px - 2, pz);
            double gz = axisOff(seed, gp, px, pz + 2) - axisOff(seed, gp, px, pz - 2);
            double n = Math.hypot(gx, gz);
            if (n < 1e-6) break;
            px -= d * gx / n;
            pz -= d * gz / n;
        }
        return new double[] {px, pz};
    }

    private static double axisOff(long seed, com.jeladastudios.ftsgeology.tectonics.GeologyParams gp, double x, double z) {
        double d = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.riftAxisDistance(seed, gp,
                (int) Math.floor(x), (int) Math.floor(z), AXIS_REACH);
        return d < 0 ? AXIS_REACH : d;
    }

    // === The lattice walk ===================================================

    /** Called once for every integer column of the corridor. */
    @FunctionalInterface
    private interface ColumnVisitor {
        /**
         * @param x       column X
         * @param z       column Z
         * @param across  signed perpendicular offset from the fault line, in blocks
         * @param strikeX local strike direction, X part
         * @param strikeZ local strike direction, Z part
         * @param slip    local slip, 0 at the ends of the rupture and 1 at the epicentre
         */
        void visit(int x, int z, double across, double strikeX, double strikeZ, double slip);
    }

    /** How far past a chunk's edge a clipped walk still looks, so the columns on its border see their neighbours. */
    static final int CLIP_MARGIN = 12;

    /**
     * Visits every integer column of one trace segment's corridor exactly once.
     *
     * <p>Membership is a capsule around the segment, so consecutive segments leave no gaps on a bend.
     * The coordinate handed on is the perpendicular offset from the fault line, never the capsule
     * distance: past a segment's end that distance points at the endpoint and turns the rupture into
     * a bullseye around each trace point.</p>
     *
     * @param bodyOnly first pass: only columns squarely alongside this segment, so each gets its own
     *                 segment's slip. The second pass fills the joints.
     * @param clip     when given, only one chunk and a margin: replaying a parked rupture walked the whole
     *                 corridor's lattice for every chunk it came to, two hundred thousand cells to keep a
     *                 few hundred.
     */
    private static void forEachCorridorColumn(TracePoint tp, TracePoint next, int band,
                                              boolean bodyOnly, ChunkPos clip, ColumnVisitor v) {
        double sx = tp.strikeX(), sz = tp.strikeZ();
        double len = Math.sqrt(sx * sx + sz * sz);
        if (len < 1.0e-6) return;
        sx /= len; sz /= len;
        double nx = -sz, nz = sx;

        double ax = tp.x(), az = tp.z();
        double bx = ax + sx * TRACE_STEP, bz = az + sz * TRACE_STEP;

        int loX = (int) Math.floor(Math.min(ax, bx)) - band - 2;
        int hiX = (int) Math.ceil(Math.max(ax, bx)) + band + 2;
        int loZ = (int) Math.floor(Math.min(az, bz)) - band - 2;
        int hiZ = (int) Math.ceil(Math.max(az, bz)) + band + 2;
        if (clip != null) {
            loX = Math.max(loX, clip.getMinBlockX() - CLIP_MARGIN);
            hiX = Math.min(hiX, clip.getMaxBlockX() + CLIP_MARGIN);
            loZ = Math.max(loZ, clip.getMinBlockZ() - CLIP_MARGIN);
            hiZ = Math.min(hiZ, clip.getMaxBlockZ() + CLIP_MARGIN);
        }

        for (int x = loX; x <= hiX; x++) {
            for (int z = loZ; z <= hiZ; z++) {
                double dx = x - ax, dz = z - az;
                double along = dx * sx + dz * sz;
                if (bodyOnly && (along < 0.0 || along >= TRACE_STEP)) continue;

                // Membership: distance to the segment, ends included.
                double clamped = Mth.clamp(along, 0.0, TRACE_STEP);
                double px = ax + sx * clamped, pz = az + sz * clamped;
                double d2 = (x - px) * (x - px) + (z - pz) * (z - pz);
                if (d2 > (double) band * band) continue;

                // Coordinate: the distance to the segment, on the side of the fault the column is on. Alongside the
                // segment that is the offset from its line; off its ends, the distance to the nearer end, not the
                // offset from a line the column is nowhere near.
                double offset = dx * nx + dz * nz;
                if (Math.abs(offset) > band) continue;
                double across = Math.copySign(Math.sqrt(d2), offset);

                double f = Mth.clamp(along / TRACE_STEP, 0.0, 1.0);
                double slip = tp.slip();
                double lsx = sx, lsz = sz;
                if (next != null) {
                    slip = Mth.lerp(f, tp.slip(), next.slip());
                    lsx = Mth.lerp(f, tp.strikeX(), next.strikeX());
                    lsz = Mth.lerp(f, tp.strikeZ(), next.strikeZ());
                    double l = Math.sqrt(lsx * lsx + lsz * lsz);
                    if (l > 1.0e-6) { lsx /= l; lsz /= l; } else { lsx = sx; lsz = sz; }
                }
                v.visit(x, z, across, lsx, lsz, slip);
            }
        }
    }

    // === Stage 2: snapshot the corridor =====================================

    /** The slice of world the planner may look at, captured on the server thread. */
    public static final class Snapshot {
        /**
         * One column. The stack is sized per column rather than globally: only the strip that will
         * actually be dug deep - a trench floor, a rift fissure - needs twenty blocks of history.
         */
        private record Column(int groundY, boolean submerged, boolean generated, boolean built, boolean playerBuilt,
                              BlockState[] stack, BlockState[] above) {}

        /** The rivers and lakes this rupture dies away at; none when null. */
        public RiverShield shield;

        // fastutil (already shipped with Minecraft) so the millions of lookups a large rupture
        // makes do not each allocate a boxed Long.
        private final Long2ObjectMap<Column> columns = new Long2ObjectOpenHashMap<>();

        /** The seismic isolators standing in the chunks read (Isolation), by block position. */
        final LongOpenHashSet isolators = new LongOpenHashSet();
        /** The chunks whose isolators have been looked for. */
        private final LongOpenHashSet isolatorChunks = new LongOpenHashSet();

        private static long key(int x, int z) {
            return ((long) x & 0xFFFFFFFFL) | (((long) z & 0xFFFFFFFFL) << 32);
        }

        public boolean has(int x, int z) { return columns.containsKey(key(x, z)); }

        /** How many columns were actually captured - logged so a slow snapshot is visible. */
        public int size() { return columns.size(); }

        /** Y of the topmost real ground block, or {@link Integer#MIN_VALUE} outside the corridor. */
        public int groundAt(int x, int z) {
            Column c = columns.get(key(x, z));
            return c == null ? Integer.MIN_VALUE : c.groundY();
        }

        /** Block {@code d} steps below the ground of this column, or null if outside the capture. */
        public BlockState stateAt(int x, int z, int d) {
            Column c = columns.get(key(x, z));
            if (c == null || d < 0 || d >= c.stack().length) return null;
            return c.stack()[d];
        }

        /** True when open water stood over this column before the quake touched it. */
        public boolean submergedAt(int x, int z) {
            Column c = columns.get(key(x, z));
            return c != null && c.submerged();
        }

        /**
         * True when this column stands inside a structure the world generated, such as a village.
         * Blocks cannot tell a village from a build and the structure manager is not available on
         * the worker thread, so the answer is recorded while the snapshot is taken.
         */
        public boolean generatedAt(int x, int z) {
            Column c = columns.get(key(x, z));
            return c != null && c.generated();
        }

        /** True when something built -- a player's, or a structure's -- stands on this column's ground. */
        public boolean builtAt(int x, int z) {
            Column c = columns.get(key(x, z));
            return c != null && c.built();
        }

        /** True when what stands on this column is a player's: placed by one, or worked material outside a structure. */
        public boolean playerBuiltAt(int x, int z) {
            Column c = columns.get(key(x, z));
            return c != null && c.playerBuilt();
        }

        /** What stands on this column's ground and moves with it, from the block over it up; null if it cannot. */
        public BlockState[] aboveAt(int x, int z) {
            Column c = columns.get(key(x, z));
            return c == null ? null : c.above();
        }

        /** How deep this column was captured; a deformation may not carve past it. */
        public int depthAt(int x, int z) {
            Column c = columns.get(key(x, z));
            return c == null ? 0 : c.stack().length;
        }

        /** Large volcanoes over the corridor, looked up by the planner before it starts. */
        private final java.util.List<com.jeladastudios.ftsgeology.volcano.VolcanoField.Site> volcanoes =
                new java.util.ArrayList<>();
        /** Where to look for them: the level and the corridor's bounds, or null once looked. */
        private ServerLevel volcanoLevel;
        private int[] volcanoBox;

        /**
         * Finds the large volcanoes over the corridor. Working a volcano cell out costs a tenth of a second or more, and
         * a long rupture crosses a dozen; the planner does it off the server thread.
         */
        void findVolcanoes() {
            if (volcanoBox == null) return;
            volcanoes.addAll(com.jeladastudios.ftsgeology.volcano.VolcanoField.sitesInBox(volcanoLevel,
                    volcanoBox[0], volcanoBox[1], volcanoBox[2], volcanoBox[3]));
            volcanoBox = null;
            volcanoLevel = null;
        }

        /**
         * How much of the quake a column takes: all of it in open country, a quarter rising to all of it across
         * a large volcano's body, and none in the zone round its crater, so the mountain keeps its shape, its
         * flows and its summit lake through a rupture.
         */
        public double quakeFactorAt(int x, int z) {
            double f = shield == null ? 1.0 : shield.factor(x, z);
            for (com.jeladastudios.ftsgeology.volcano.VolcanoField.Site s : volcanoes) {
                double body = s.edificeReach();
                double d = Math.hypot(x - s.x(), z - s.z());
                if (d >= body) continue;
                double zone = Math.max(40.0, body * 0.15);
                double k = d <= zone ? 0.0 : 0.25 + 0.75 * smootherstep((d - zone) / Math.max(1.0, body - zone));
                f = Math.min(f, k);
            }
            return f;
        }
    }

    /**
     * Copies only the columns the rupture can actually touch. Unloaded columns are simply left out,
     * so a quake never forces chunk loading and never edits terrain nobody has generated.
     */
    public static Snapshot snapshot(ServerLevel level, List<TracePoint> trace, FaultType type,
                                    double magnitude) {
        return snapshot(level, trace, type, magnitude, null);
    }

    /**
     * As above, but optionally clipped to a single chunk. Replaying a parked rupture when one chunk
     * loads only needs that chunk plus a small margin.
     */
    public static Snapshot snapshot(ServerLevel level, List<TracePoint> trace, FaultType type,
                                    double magnitude, ChunkPos clip) {
        SnapshotJob job = new SnapshotJob(level, trace, type, magnitude, clip, null, null);
        job.step(Long.MAX_VALUE / 4);
        return job.snapshot();
    }

    /**
     * A snapshot read a slice at a time. A great rupture's corridor is a hundred thousand columns and more, and read in
     * one go it held the server for seconds; the warning before the ground moves is time enough to read it in steps.
     * Only the chunks loaded when the quake struck are read -- the rest were parked for when they load -- and one of
     * those that has left memory since is handed to {@code gone} to be parked in its turn.
     */
    public static final class SnapshotJob {
        private final ServerLevel level;
        private final List<TracePoint> trace;
        private final FaultType type;
        private final double magnitude;
        private final ChunkPos clip;
        private final it.unimi.dsi.fastutil.longs.LongSet only;
        private final java.util.function.LongConsumer gone;
        private final Snapshot snap = new Snapshot();
        private final int band;
        private final boolean structures = GeyserConfig.QUAKES_BREAK_STRUCTURES.get();
        private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // Per chunk, read once: what players placed there, and the pieces of the structures standing in it.
        private final it.unimi.dsi.fastutil.longs.Long2ObjectMap<it.unimi.dsi.fastutil.longs.LongSet> placed =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        private final it.unimi.dsi.fastutil.longs.Long2ObjectMap<List<net.minecraft.world.level.levelgen.structure.BoundingBox>> boxes =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        private final it.unimi.dsi.fastutil.longs.LongSet missing = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        private int next, steps;
        private boolean done;
        /** Where the time goes: in all, the chunk lookups, the ground, the columns under it, what stands on it. */
        private long nanos, chunkNanos, groundNanos, stackNanos, carryNanos, volcanoNanos;

        public SnapshotJob(ServerLevel level, List<TracePoint> trace, FaultType type, double magnitude, ChunkPos clip,
                           it.unimi.dsi.fastutil.longs.LongSet only, java.util.function.LongConsumer gone) {
            this.level = level;
            this.trace = trace;
            this.type = type;
            this.magnitude = magnitude;
            this.clip = clip;
            this.only = only;
            this.gone = gone;
            this.band = deformationHalfWidth(type, magnitude);
        }

        public Snapshot snapshot() {
            return snap;
        }

        public boolean done() {
            return done;
        }

        /** Reads trace points for about {@code budgetNanos}, one at the least; true once the whole corridor is in. */
        public boolean step(long budgetNanos) {
            if (done) return true;
            long start = System.nanoTime(), deadline = start + budgetNanos;
            steps++;
            do {
                if (next >= trace.size() || snap.size() >= MAX_SNAPSHOT_COLUMNS) {
                    finish();
                    break;
                }
                take(next++);
            } while (System.nanoTime() < deadline);
            nanos += System.nanoTime() - start;
            return done;
        }

        /** One line on how long the reading took and where the time went. */
        public String timing() {
            return String.format(java.util.Locale.ROOT,
                    "%d columns in %d ms over %d ticks (chunks %d, ground %d, columns %d, cover %d, bounds %d ms)",
                    snap.size(), nanos / 1_000_000, steps, chunkNanos / 1_000_000, groundNanos / 1_000_000,
                    stackNanos / 1_000_000, carryNanos / 1_000_000, volcanoNanos / 1_000_000);
        }

        private void take(int i) {
            TracePoint tp = trace.get(i);
            TracePoint after = i + 1 < trace.size() ? trace.get(i + 1) : null;
            forEachCorridorColumn(tp, after, band, false, clip, (cx, cz, across, lsx, lsz, slip) -> {
                // A column is first reached off the end of a stretch still far away, as shoulder: read that shallow, the
                // valley floor it turns out to be could be cut no deeper than the shoulder's few blocks.
                int need = captureDepth(type, magnitude, across);
                Snapshot.Column had = snap.columns.get(Snapshot.key(cx, cz));
                if (had != null && had.stack().length >= need) return;
                long t0 = System.nanoTime();
                long ck = ChunkPos.asLong(cx >> 4, cz >> 4);
                if (only != null && (!only.contains(ck) || missing.contains(ck))) return;
                // Only chunks already in memory, and read straight from them: a height or a block read through the
                // level waited for a neighbour chunk to load whenever a replayed chunk's margin reached into one.
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx >> 4, cz >> 4);
                if (chunk == null) {
                    if (only != null && gone != null && missing.add(ck)) {
                        // It waits for its ground to come back, and moves then: what was read of it here must not move too.
                        gone.accept(ck);
                        int bx = (cx >> 4) << 4, bz = (cz >> 4) << 4;
                        for (int ox = 0; ox < 16; ox++) {
                            for (int oz = 0; oz < 16; oz++) snap.columns.remove(Snapshot.key(bx + ox, bz + oz));
                        }
                    }
                    return;
                }
                if (had != null) {
                    snap.columns.put(Snapshot.key(cx, cz), new Snapshot.Column(had.groundY(), had.submerged(), had.generated(),
                            had.built(), had.playerBuilt(), stackOf(level, chunk, m, cx, had.groundY(), cz, need), had.above()));
                    return;
                }
                // Under a box an addon asked the quakes to leave alone (QuakeShelters) the ground holds still.
                if (QuakeShelters.coversColumn(level, cx, cz, 1)) return;
                // The isolators of the chunk, so the planner can move the buildings on them whole.
                if (snap.isolatorChunks.add(ck)) {
                    for (long ip : Isolation.inChunk(level, cx >> 4, cz >> 4)) {
                        // Only one still standing: a stale entry would hold ground still for nothing.
                        if (chunk.getBlockState(m.set(BlockPos.getX(ip), BlockPos.getY(ip), BlockPos.getZ(ip))).getBlock()
                                instanceof com.jeladastudios.ftsgeology.block.SeismicIsolatorBlock) snap.isolators.add(ip);
                    }
                }
                it.unimi.dsi.fastutil.longs.LongSet mine = placed.computeIfAbsent(ck,
                        k -> PlayerBuilt.inChunk(level, cx >> 4, cz >> 4));
                List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces = structures
                        ? boxes.computeIfAbsent(ck, k -> ShakingDamage.structureBoxes(level, chunk, level.getMinBuildHeight()))
                        : List.of();
                long t1 = System.nanoTime();
                int[] ground = naturalGround(chunk, cx, cz, mine, pieces, m);
                long t2 = System.nanoTime();
                chunkNanos += t1 - t0;
                groundNanos += t2 - t1;
                if (ground == null) return;
                int g = ground[0];
                // Recorded before anything is dug: a rift that opens under the sea builds new crust on
                // its floor, and afterwards there is no way to tell it was ever under water.
                boolean wet = !chunk.getBlockState(m.set(cx, g + 1, cz)).getFluidState().isEmpty();
                BlockState[] stack = stackOf(level, chunk, m, cx, g, cz, need);
                // A rift's step is ground the world made, and moves with the rest whatever the builds setting says.
                boolean generated = ground[3] != 0 || !pieces.isEmpty() && ShakingDamage.inside(pieces, cx, g + 1, cz);
                boolean built = ground[1] != Integer.MIN_VALUE;
                long t3 = System.nanoTime();
                BlockState[] above = built || wet ? null : carried(chunk, cx, g, cz, m);
                long t4 = System.nanoTime();
                stackNanos += t3 - t2;
                carryNanos += t4 - t3;
                snap.columns.put(Snapshot.key(cx, cz), new Snapshot.Column(g, wet, generated,
                        built, ground[2] != 0, stack, above));
            });
        }

        private static BlockState[] stackOf(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk,
                                            BlockPos.MutableBlockPos m, int x, int g, int z, int need) {
            BlockState[] stack = new BlockState[need];
            for (int d = 0; d < need; d++) {
                int y = g - d;
                stack[d] = y < level.getMinBuildHeight()
                        ? Blocks.BEDROCK.defaultBlockState()
                        : chunk.getBlockState(m.set(x, y, z));
            }
            return stack;
        }

        /** The captured ground's bounds, where the planner looks for large volcanoes so it can spare their bodies. */
        private void finish() {
            done = true;
            if (snap.size() == 0) return;
            long t0 = System.nanoTime();
            int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (long k : snap.columns.keySet()) {
                int x = (int) k, z = (int) (k >>> 32);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
            snap.volcanoLevel = level;
            snap.volcanoBox = new int[]{minX, minZ, maxX, maxZ};
            volcanoNanos = System.nanoTime() - t0;
        }
    }

    /** How far down from the top of a column the ground under a building or a forest is looked for. */
    private static final int GROUND_WALK = 128;

    /**
     * The terrain of a column, under whatever stands on it: {ground Y, top of what is built on it, or
     * {@link Integer#MIN_VALUE}, 1 if a player built it, 1 if the ground is a rift's step}. Trees in a village's bounds
     * are trees, not the village. Plants, trees and water are passed over, and so is anything built -- what a player
     * placed, a structure's pieces other than its ground, and worked blocks -- so a quake moves the land, not a roof.
     * The ground used to be the first solid block from the top: a village's roof, or the lantern on a post, and an
     * uplift stacked copies of it, beds and torches in towers. A machine, a cable or a hook no one was seen placing
     * went the same way while only worked materials were known for builds.
     */
    public static int[] naturalGround(net.minecraft.world.level.chunk.LevelChunk chunk, int x, int z,
                               it.unimi.dsi.fastutil.longs.LongSet placed,
                               List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces,
                               BlockPos.MutableBlockPos m) {
        int top = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        int floor = chunk.getMinBuildHeight();
        int builtTop = Integer.MIN_VALUE, player = 0;
        for (int y = top, steps = 0; y > floor && steps < GROUND_WALK; y--, steps++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            boolean mine = !placed.isEmpty() && placed.contains(m.asLong());
            // Trees and plants first, and cheaply: most of a forest's column is its crown. A log post in a structure's
            // bounds is the building's, not a tree.
            boolean inStructure = !pieces.isEmpty() && ShakingDamage.inside(pieces, x, y, z);
            if (!mine && (TerrainProbe.isVegetation(s) || TerrainProbe.isTreePart(s) && !ShakingDamage.stripped(s)
                    && !(inStructure && ShakingDamage.builtLog(chunk, s, x, y, z)))) {
                continue;
            }
            if (!inStructure && !mine && s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock
                    && com.jeladastudios.ftsgeology.worldgen.RiftSteps.isStep(s, chunk.getBlockState(new BlockPos(x, y - 1, z)))) {
                return new int[]{y, builtTop, player, 1};
            }
            boolean byPlayer = mine || (!inStructure && (EruptionHandler.isWorked(s) || EruptionHandler.isFixture(s, chunk, m)
                    || ShakingDamage.plainWall((bx, by, bz) -> ShakingDamage.peek(chunk, bx, by, bz), x, y, z, s)));
            if (byPlayer || (inStructure && !ShakingDamage.ground(s))) {
                if (builtTop == Integer.MIN_VALUE) builtTop = y;
                if (byPlayer) player = 1;
                continue;
            }
            if (!s.getFluidState().isEmpty()) continue;
            return new int[]{y, builtTop, player, 0};
        }
        return null;
    }

    /** How tall a stand of trees and plants a moving column carries along. */
    private static final int CARRY_REACH = 40;
    private static final BlockState[] NOTHING = new BlockState[0];

    /**
     * What stands on a column's ground and moves with it when the ground moves: plants, trees, snow, from the block
     * over the ground up to the last of them, the air between included. Ground that rises lifts its trees with it and
     * ground that drops lowers them, where they used to be buried by the rising ground or left hanging over the
     * dropped floor. Null when anything else stands there -- a block that holds contents, water, rock overhead -- and
     * that column moves the old way.
     */
    static BlockState[] carried(net.minecraft.world.level.chunk.LevelChunk chunk, int x, int g, int z,
                                BlockPos.MutableBlockPos m) {
        int top = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        if (top <= g) return NOTHING;
        if (top - g > CARRY_REACH) return null;
        BlockState[] up = new BlockState[top - g];
        int last = -1;
        for (int y = g + 1; y <= top; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!s.isAir()) {
                if (s.hasBlockEntity() || !(TerrainProbe.isTreePart(s) || TerrainProbe.isVegetation(s))
                        || ShakingDamage.stripped(s)) return null;
                last = y - g - 1;
            }
            up[y - g - 1] = s;
        }
        return last < 0 ? NOTHING : java.util.Arrays.copyOf(up, last + 1);
    }

    /** How many blocks of history a column needs: the full stack only where this style digs deep. */
    private static int captureDepth(FaultType type, double magnitude, double across) {
        int core = ruptureHalfWidth(magnitude);
        int shallow = 4;
        return switch (type) {
            case DIVERGENT -> Math.abs(across) <= grabenHalfFloor(magnitude, 1.0) + 7
                    ? Math.min(MAX_CAPTURE_DEPTH, GeyserConfig.QUAKE_MAX_FISSURE_DEPTH.get() + 3)
                    : shallow;
            // Only the down-going side is excavated, and only inside the trench basin.
            case CONVERGENT_SUBDUCTION -> (across < 0 && -across <= trenchReach(core))
                    ? Math.min(MAX_CAPTURE_DEPTH, maxTrenchDepth(magnitude) + 3)
                    : shallow;
            // Fold valleys are modest; the ridges only ever stack upward.
            case CONVERGENT_COLLISION -> 7;
            // Six blocks of carried height difference plus the mole track.
            case TRANSFORM -> 9;
            case INTERIOR -> shallow;
        };
    }

    // === Stage 3: plan the edits ============================================

    /**
     * Turns a trace and snapshot into an ordered edit list. Pure computation, safe on a worker thread.
     *
     * <p>Segments are visited outward from the epicentre, so the apply loop touches a few chunks at a
     * time and a quake cut short by the edit cap loses its ends rather than gaining holes. Each column
     * is claimed once and deformed as a whole.</p>
     */
    public static Plan plan(Snapshot snap, List<TracePoint> trace, BlockPos epicentre, FaultType type,
                            double magnitude, double depthMetres, RandomGenerator rng,
                            boolean mayBreakBuilds) {
        return plan(snap, trace, epicentre, type, magnitude, depthMetres, rng, mayBreakBuilds, null);
    }

    /** As above, walking only the lattice round one chunk: for a parked rupture replayed there. */
    public static Plan plan(Snapshot snap, List<TracePoint> trace, BlockPos epicentre, FaultType type,
                            double magnitude, double depthMetres, RandomGenerator rng,
                            boolean mayBreakBuilds, ChunkPos clip) {
        int cap = GeyserConfig.QUAKE_MAX_EDITS.get();
        int band = deformationHalfWidth(type, magnitude);
        snap.findVolcanoes();

        // Phase one: decide what every column does. The order edits go out in is decided below.
        List<ColumnPlan> columns = new ArrayList<>();

        // Where along the trace the epicentre sits; the walk radiates from here.
        int mid = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < trace.size(); i++) {
            double dx = trace.get(i).x() - epicentre.getX();
            double dz = trace.get(i).z() - epicentre.getZ();
            double d = dx * dx + dz * dz;
            if (d < best) { best = d; mid = i; }
        }

        int length = 0;
        // Each column is measured from the nearest stretch of the trace, by its real distance to it. Measured from
        // whichever stretch reached it first, a column where the trace wanders took its distance across the fault from
        // a line fifty blocks off: uplift in patches, and strips of ground left standing down the middle of a range.
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<double[]> nearest = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        for (int step = 0; step < trace.size(); step++) {
            // mid, mid-1, mid+1, mid-2, mid+2, ... so both halves are laid out together.
            int offset = (step + 1) / 2;
            int i = (step % 2 == 0) ? mid - offset : mid + offset;
            if (i < 0 || i >= trace.size()) continue;

            TracePoint tp = trace.get(i);
            TracePoint next = i + 1 < trace.size() ? trace.get(i + 1) : null;
            length += TRACE_STEP;
            int order = step;

            forEachCorridorColumn(tp, next, band, false, clip, (x, z, across, lsx, lsz, slip) -> {
                if (!snap.has(x, z)) return;
                long key = Snapshot.key(x, z);
                double[] had = nearest.get(key);
                if (had != null && had[0] <= Math.abs(across)) return;
                nearest.put(key, new double[]{Math.abs(across), across, lsx, lsz, slip, order, x, z});
            });
        }
        // Planned in the order the stretches were laid out, outward from the epicentre.
        List<double[]> measured = new ArrayList<>(nearest.values());
        measured.sort(java.util.Comparator.comparingDouble((double[] m) -> m[5]));
        for (double[] m : measured) {
            ColumnPlan cp = columnPlan(snap, type, (int) m[6], (int) m[7], m[1], m[2], m[3], m[4],
                    magnitude, rng, mayBreakBuilds);
            if (cp != null) columns.add(cp);
        }

        // Every tree moves with the ground its trunk stands on.
        alignTrees(snap, columns);

        // A building on seismic isolators moves whole, by what the ground under them does, after the rest.
        List<Isolation.Lift> lifts = isolate(snap, columns);

        // What stood on ground that moved goes down with it: those columns are wrecked once the ground has moved.
        it.unimi.dsi.fastutil.longs.LongArrayList wrecked = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (ColumnPlan c : columns) {
            if (snap.builtAt(c.x(), c.z())) wrecked.add(BlockPos.asLong(c.x(), c.top(), c.z()));
        }

        // Phase two: turn those into edits, one BLOCK OF MOVEMENT at a time across the whole fault.
        List<Edit> ordered = new ArrayList<>();
        int maxSteps = 0;
        for (ColumnPlan c : columns) maxSteps = Math.max(maxSteps, c.steps());

        if (GeyserConfig.QUAKE_LAYERED.get()) {
            for (int layer = 1; layer <= maxSteps && ordered.size() < cap; layer++) {
                int had = ordered.size();
                interleave(columns, layer, ordered, cap);
                // A rupture cut short stops a whole layer shallower. A part of a layer is a straight step across the valley.
                if (ordered.size() >= cap && layer > 1) {
                    ordered.subList(had, ordered.size()).clear();
                    break;
                }
            }
        } else {
            for (ColumnPlan c : columns) {
                if (ordered.size() >= cap) break;
                for (int layer = 1; layer <= c.steps(); layer++) emitLayer(c, layer, ordered);
            }
        }
        // How far each column's ground goes up or down, for the rivers laid again over it (RiverRepair): {@code x << 32 | z}.
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap moves = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        for (ColumnPlan c : columns) {
            if (c.delta() != 0) moves.put(((long) c.x() << 32) | (c.z() & 0xFFFFFFFFL), c.delta());
        }
        return new Plan(epicentre, type, magnitude, depthMetres, length, List.copyOf(ordered), wrecked.toLongArray(), lifts, moves);
    }

    /**
     * Takes the columns under every building on seismic isolators out of the plan, and says how far each building is
     * to move instead: the mean of what the ground under its isolators was going to do. The building and the ground
     * under its patch then move as one (Isolation.lift); a building whose ground was not going to move stays.
     */
    private static List<Isolation.Lift> isolate(Snapshot snap, List<ColumnPlan> columns) {
        if (snap.isolators.isEmpty() || columns.isEmpty()) return List.of();
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap delta = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        for (ColumnPlan c : columns) delta.put(Snapshot.key(c.x(), c.z()), c.delta());
        LongOpenHashSet carried = new LongOpenHashSet();
        List<Isolation.Lift> lifts = new ArrayList<>();
        for (it.unimi.dsi.fastutil.longs.LongList g : Isolation.groups(snap.isolators.toLongArray())) {
            carried.addAll(Isolation.footprint(g));
            int sum = 0;
            for (int i = 0; i < g.size(); i++) {
                long p = g.getLong(i);
                sum += delta.get(Snapshot.key(BlockPos.getX(p), BlockPos.getZ(p)));
            }
            int d = Math.round((float) sum / g.size());
            if (d != 0) lifts.add(new Isolation.Lift(g.toLongArray(), d));
        }
        columns.removeIf(c -> carried.contains(Snapshot.key(c.x(), c.z())));
        return lifts;
    }

    /**
     * What one column of ground is going to do, held until the edits are emitted. A column whose cover moves with it
     * ({@code above} not null) carries its surface and the {@code low} blocks of low cover over it with its own ground,
     * {@code delta}, and the tree over it with the ground its tree's trunk stands on, {@code treeDelta}.
     */
    private record ColumnPlan(int x, int z, int top, int delta, BlockState cap, BlockState fill, BlockState[] above,
                              int low, int treeDelta) {
        ColumnPlan(int x, int z, int top, int delta, BlockState cap, BlockState fill, BlockState[] above) {
            this(x, z, top, delta, cap, fill, above, lowCover(above), delta);
        }

        /** How many one-block steps of movement this column goes through. */
        int steps() {
            return Math.max(1, above == null ? Math.abs(delta) : Math.max(Math.abs(delta), Math.abs(treeDelta)));
        }

        ColumnPlan withTree(int treeDelta) {
            return new ColumnPlan(x, z, top, delta, cap, fill, above, low, treeDelta);
        }
    }

    /** How much of what stands on a column is low cover and not tree: everything under the first block of a tree. */
    private static int lowCover(BlockState[] above) {
        if (above == null) return 0;
        for (int i = 0; i < above.length; i++) {
            if (TerrainProbe.isTreePart(above[i])) return i;
        }
        return above.length;
    }

    /**
     * What a column whose cover moves with it holds at {@code y} after {@code layer} layers, or null where it is left
     * as it was. Rising ground is filled in under the new surface, and the old surface stays buried; dropping ground
     * loses the rock under its surface, and the surface comes down whole -- a tree's rooted soil with it. On the
     * surface stands its low cover, and over that the tree, moved with the ground its trunk stands on. Where the two
     * meet, the ground wins, then the tree.
     */
    private static BlockState carriedAt(ColumnPlan c, int layer, int y) {
        int g = Integer.signum(c.delta()) * Math.min(layer, Math.abs(c.delta()));
        int t = Integer.signum(c.treeDelta()) * Math.min(layer, Math.abs(c.treeDelta()));
        int top = c.top(), base = top + g, low = c.low();
        BlockState[] above = c.above();
        if (c.delta() > 0) {
            if (y <= top) return null;
            if (y < base) return c.fill();
            if (y == base) return g == c.delta() ? c.cap() : c.fill();
        } else {
            if (y < base) return null;
            if (y == base) return c.cap();
        }
        if (y <= base + low) {
            BlockState s = above[y - base - 1];
            if (!s.isAir()) return s;
        }
        int i = y - (top + 1 + low + t);
        if (i >= 0 && i < above.length - low && !above[low + i].isAir()) return above[low + i];
        return Blocks.AIR.defaultBlockState();
    }

    /** One layer of a column whose cover moves with it: only the blocks that change, so a trunk costs a few. */
    private static void emitCarried(ColumnPlan c, int layer, List<Edit> out) {
        int reach = Math.max(Math.abs(c.delta()), Math.abs(c.treeDelta()));
        if (layer > reach) return;
        int from = c.top() - Math.abs(c.delta()) - 1, to = c.top() + c.above().length + reach + 2;
        for (int y = from; y <= to; y++) {
            BlockState now = carriedAt(c, layer, y);
            if (now == null) continue;
            if (now != carriedAt(c, layer - 1, y)) out.add(new Edit(new BlockPos(c.x(), y, c.z()), now, true));
        }
    }

    /** How far from its trunk a tree's crown is looked for; and from one of the big trees' (BIG_TREES), four columns thick or more. */
    private static final int CROWN_REACH = 6, GREAT_REACH = 11, GREAT_FOOT = 4;

    /**
     * Makes every tree move as one, with the ground its trunk stands on, whatever the ground under its crown does: a
     * crown spread over columns that moved apart came out in pieces, and Dynamic Trees' trees fell apart with it.
     * Trunks side by side are one tree. A column of crown over ground that does not move at all gets a plan of its own.
     */
    private static void alignTrees(Snapshot snap, List<ColumnPlan> columns) {
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap index = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        index.defaultReturnValue(-1);
        for (int i = 0; i < columns.size(); i++) index.put(Snapshot.key(columns.get(i).x(), columns.get(i).z()), i);
        LongOpenHashSet trunks = new LongOpenHashSet(), crownless = new LongOpenHashSet();
        for (var e : snap.columns.long2ObjectEntrySet()) {
            BlockState[] a = e.getValue().above();
            if (a == null || a.length == 0 || !a[0].is(net.minecraft.tags.BlockTags.LOGS)) continue;
            trunks.add(e.getLongKey());
            // A fallen log and a stump (FOREST_FLOOR) move in one piece as a trunk does, but the crown over them is
            // some other tree's.
            if (com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.crownless(a)) crownless.add(e.getLongKey());
        }
        if (trunks.isEmpty()) return;
        LongOpenHashSet great = new LongOpenHashSet();
        // Each tree's move: the mean of its trunk columns'.
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap treeDelta = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        LongOpenHashSet seen = new LongOpenHashSet();
        for (long t0 : trunks) {
            if (!seen.add(t0)) continue;
            it.unimi.dsi.fastutil.longs.LongArrayList tree = new it.unimi.dsi.fastutil.longs.LongArrayList();
            tree.add(t0);
            for (int gi = 0; gi < tree.size(); gi++) {
                long k = tree.getLong(gi);
                int x = (int) k, z = (int) (k >>> 32);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long n = Snapshot.key(x + dx, z + dz);
                        if (trunks.contains(n) && seen.add(n)) tree.add(n);
                    }
                }
            }
            int sum = 0;
            for (long k : tree) {
                int i = index.get(k);
                sum += i < 0 ? 0 : columns.get(i).delta();
            }
            int d = Math.round((float) sum / tree.size());
            for (long k : tree) treeDelta.put(k, d);
            if (tree.size() >= GREAT_FOOT) great.addAll(tree);
        }
        // Each column with tree over it takes the move of the nearest trunk.
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap nearest = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        nearest.defaultReturnValue(Integer.MAX_VALUE);
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap moves = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap owner = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        for (long t0 : trunks) {
            int tx = (int) t0, tz = (int) (t0 >>> 32), d = treeDelta.get(t0);
            int far = crownless.contains(t0) ? 0 : great.contains(t0) ? GREAT_REACH : CROWN_REACH;
            for (int dx = -far; dx <= far; dx++) {
                for (int dz = -far; dz <= far; dz++) {
                    int d2 = dx * dx + dz * dz;
                    if (d2 > far * far) continue;
                    long k = Snapshot.key(tx + dx, tz + dz);
                    if (k != t0 && trunks.contains(k)) continue;
                    Snapshot.Column col = snap.columns.get(k);
                    if (col == null || col.above() == null || lowCover(col.above()) >= col.above().length) continue;
                    if (d2 >= nearest.get(k)) continue;
                    nearest.put(k, d2);
                    moves.put(k, d);
                    owner.put(k, t0);
                }
            }
        }
        // Crown over ground that stays gets a plan of its own, laid out next to its trunk's.
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ColumnPlan>> extra = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        List<ColumnPlan> orphans = new ArrayList<>();
        for (var e : moves.long2IntEntrySet()) {
            long k = e.getLongKey();
            int td = e.getIntValue(), i = index.get(k);
            if (i >= 0) {
                ColumnPlan p = columns.get(i);
                if (p.above() != null && p.treeDelta() != td) columns.set(i, p.withTree(td));
            } else if (td != 0) {
                Snapshot.Column col = snap.columns.get(k);
                if (col.stack().length == 0) continue;
                ColumnPlan p = new ColumnPlan((int) k, (int) (k >>> 32), col.groundY(), 0, col.stack()[0], null, col.above(),
                        lowCover(col.above()), td);
                long t0 = owner.get(k);
                if (index.get(t0) >= 0) extra.computeIfAbsent(t0, x -> new ArrayList<>()).add(p);
                else orphans.add(p);
            }
        }
        if (extra.isEmpty() && orphans.isEmpty()) return;
        List<ColumnPlan> merged = new ArrayList<>(columns.size() + orphans.size() + extra.size() * 8);
        for (ColumnPlan p : columns) {
            merged.add(p);
            List<ColumnPlan> more = extra.get(Snapshot.key(p.x(), p.z()));
            if (more != null) merged.addAll(more);
        }
        merged.addAll(orphans);
        columns.clear();
        columns.addAll(merged);
    }

    /** How many places along the fault are visibly moving at the same time. */
    private static final int ACTIVE_FRONTS = 48;

    /** How many columns one front advances before the turn passes to the next. */
    private static final int FRONT_SLICE = 24;

    /**
     * Emits one layer of movement across the whole rupture at once, in {@link #ACTIVE_FRONTS} fronts
     * taking short turns. The fault moves together along its length, while each tick still rebuilds
     * only a handful of chunk meshes.
     */
    private static void interleave(List<ColumnPlan> columns, int layer, List<Edit> out, int cap) {
        int n = columns.size();
        if (n == 0) return;
        int fronts = Mth.clamp(n / 500, 1, ACTIVE_FRONTS);
        int per = (n + fronts - 1) / fronts;
        for (int offset = 0; offset < per && out.size() < cap; offset += FRONT_SLICE) {
            for (int g = 0; g < fronts && out.size() < cap; g++) {
                int start = g * per + offset;
                int end = Math.min(start + FRONT_SLICE, Math.min((g + 1) * per, n));
                for (int i = start; i < end && out.size() < cap; i++) {
                    emitLayer(columns.get(i), layer, out);
                }
            }
        }
    }

    /** One block of movement for one column. */
    private static void emitLayer(ColumnPlan c, int layer, List<Edit> out) {
        // What stands on the ground moves with it.
        if (c.above() != null) {
            emitCarried(c, layer, out);
            return;
        }
        if (c.delta() > 0) {
            if (layer > c.delta()) return;
            out.add(new Edit(new BlockPos(c.x(), c.top() + layer, c.z()),
                    layer == c.delta() ? c.cap() : c.fill()));
        } else if (c.delta() < 0) {
            int cut = -c.delta();
            if (layer > cut) return;
            out.add(new Edit(new BlockPos(c.x(), c.top() - (layer - 1), c.z()), Blocks.AIR.defaultBlockState()));
            if (layer == 1) {
                // The plant cover standing over the column comes off with the first slice, so
                // nothing is ever left hanging over a subsiding floor.
                out.add(new Edit(new BlockPos(c.x(), c.top() + 1, c.z()), Blocks.AIR.defaultBlockState()));
                out.add(new Edit(new BlockPos(c.x(), c.top() + 2, c.z()), Blocks.AIR.defaultBlockState()));
            }
            if (layer == cut && c.cap() != null) {
                // Strike-slip: the carried ground cover arrives on the new surface.
                out.add(new Edit(new BlockPos(c.x(), c.top() - cut, c.z()), c.cap()));
            }
        } else if (layer == 1 && c.cap() != null) {
            out.add(new Edit(new BlockPos(c.x(), c.top(), c.z()), c.cap()));
        }
    }

    /** Works out what a single column does, without touching the edit list. */
    private static ColumnPlan columnPlan(Snapshot snap, FaultType type, int x, int z, double across,
                                         double sx, double sz, double slip, double magnitude,
                                         RandomGenerator rng, boolean mayBreakBuilds) {
        // A player's build moves, and goes down, only where quakes may break builds.
        if (!mayBreakBuilds && snap.playerBuiltAt(x, z)) return null;
        if (type == FaultType.TRANSFORM) {
            return strikeSlipPlan(snap, x, z, across, sx, sz, slip, magnitude, rng, mayBreakBuilds);
        }
        int delta = switch (type) {
            case DIVERGENT -> riftDelta(across, x * sx + z * sz, slip, magnitude, x, z);
            case CONVERGENT_SUBDUCTION -> subductionDelta(across, slip, magnitude);
            case CONVERGENT_COLLISION -> collisionDelta(across, slip, magnitude);
            default -> 0;
        };
        // A large volcano's body takes a share of the movement and its crater zone none; see quakeFactorAt.
        delta = (int) Math.round(delta * snap.quakeFactorAt(x, z));
        if (delta == 0) return null;
        int top = snap.groundAt(x, z);
        if (delta > 0) {
            BlockState surface = snap.stateAt(x, z, 0);
            if (!liftable(surface, mayBreakBuilds, snap.generatedAt(x, z)) || !copyable(surface)) return null;
            BlockState fill = deeper(snap, x, z, rng);
            // The ore itself stays, under what is laid over it: a copy of it on top would be ore made of nothing.
            return new ColumnPlan(x, z, top, delta, ore(surface) ? fill : surface, fill, snap.aboveAt(x, z));
        }
        int cut = carvableDepth(snap, x, z, -delta, mayBreakBuilds);
        if (cut < 1) return null;
        // Under water a rift floor gets fresh crust, which is sea-floor spreading. On land the
        // fissure stays open.
        BlockState floor = null;
        if (type == FaultType.DIVERGENT && snap.submergedAt(x, z)
                && Math.abs(across) <= FRESH_CRUST_HALF) {
            floor = freshCrust(rng);
        }
        // A rift's fissure swallows what stood on it, which is felled after; the rest of the floor lowers it.
        boolean fissure = type == FaultType.DIVERGENT && Math.abs(across) <= 0.6 + riftOpening(magnitude, slip) / 2.0;
        BlockState[] above = fissure ? null : snap.aboveAt(x, z);
        return new ColumnPlan(x, z, top, -cut, floor != null ? floor : above != null ? snap.stateAt(x, z, 0) : null, null,
                above);
    }

    /** How many blocks down this column may actually be dug before something stops it. */
    private static int carvableDepth(Snapshot snap, int x, int z, int want, boolean mayBreakBuilds) {
        int limit = Math.min(want, snap.depthAt(x, z));
        for (int d = 0; d < limit; d++) {
            if (!carvable(snap.stateAt(x, z, d), mayBreakBuilds, snap.generatedAt(x, z))) return d;
        }
        return limit;
    }

    /** How far either side of the axis a submerged rift lays down brand new crust. */
    private static final int FRESH_CRUST_HALF = 2;

    /** Young ocean floor. No magma block: under water it makes a bubble column that drags swimmers down. */
    private static BlockState freshCrust(RandomGenerator rng) {
        return switch (rng.nextInt(6)) {
            case 0 -> Blocks.BLACKSTONE.defaultBlockState();
            case 1 -> Blocks.SMOOTH_BASALT.defaultBlockState();
            case 2 -> Blocks.TUFF.defaultBlockState();
            default -> Blocks.BASALT.defaultBlockState();
        };
    }

    // === Shape parameters, shared with deformationHalfWidth =================

    /** Half-width of a rift's dropped graben floor. A rift valley is one of the widest landforms here. */
    private static int grabenHalfFloor(double magnitude, double slip) {
        return Mth.clamp((int) Math.round(slip * (6 + magnitude * 5.0)), 3, 46);
    }

    /** How far the flexural shoulder rises beyond the graben floor: a rift is a valley between raised shoulders. */
    private static int riftShoulderReach(int halfFloor) {
        return Math.max(6, (int) Math.round(halfFloor * 0.9));
    }

    /** Shoulder height as a fraction of the graben's own drop. Subordinate on purpose. */
    private static final double RIFT_SHOULDER_FRACTION = 0.35;

    /**
     * How far inland the overriding plate is raised. Scaled off the trench's flexural length and wider
     * than the seaward side, as a real margin is: the Andean plateau against a narrow outer rise.
     */
    private static int arcHalfWidth(int core) {
        return Mth.clamp((int) Math.round(flexuralLength(core) * 7.8), 12, 145);
    }

    /** Where the volcanic arc crest stands, measured inland from the boundary. */
    private static int arcCrest(int core) {
        return Math.max(3, (int) Math.round(flexuralLength(core) * 1.6));
    }

    /** Back-arc plateau height as a fraction of the arc crest. */
    private static final double BACK_ARC_PLATEAU = 0.55;

    /** The natural scale of the down-going plate's bend; everything about the trench follows it. */
    private static double flexuralLength(int core) {
        return Mth.clamp(core * 1.6, 6.0, 18.0);
    }

    /** How far out the trench basin reaches before it has climbed back to the original ground. */
    private static int trenchReach(int core) {
        return (int) Math.round(flexuralLength(core) * 4.8);
    }

    /** Where the outer rise beyond the trench finally dies out, as a multiple of the reach. */
    private static final double OUTER_RISE_END = 1.30;

    /** How steep the trench's inner wall is: full depth is reached this far from the boundary. */
    private static int trenchWall(int core) {
        return Math.max(4, (int) Math.round(flexuralLength(core) * 0.6));
    }

    private static int maxTrenchDepth(double magnitude) {
        return Mth.clamp((int) Math.round(magnitudeAmplitude(magnitude, 25.0)), 1, MAX_CAPTURE_DEPTH - 4);
    }

    /** Share of the collision belt on the underthrust side: a steep range front against a broad plateau. */
    private static final double COLLISION_FRONT_FRACTION = 0.55;

    /** Half-width of a collision fold-and-thrust belt. */
    private static int beltHalfWidth(int core) {
        return Mth.clamp(core * 6, 16, 70);
    }

    private static int strikeSlipHalfWidth(double magnitude) {
        return Mth.clamp(ruptureHalfWidth(magnitude) * 2, 6, 30);
    }

    private static int strikeSlipOffset(double magnitude, double slip) {
        return Mth.clamp((int) Math.round(slip * magnitudeAmplitude(magnitude, 14.0)), 1, CLIP_MARGIN);
    }

    // === The four deformation profiles ======================================
    //
    // Each answers the same question for a single column: how far does this piece of ground move?
    // Positive lifts it, negative digs it out, zero leaves it alone.

    /**
     * Normal faulting where the plates pull apart, as in the rifting episodes of Krafla, Afar and Grindavik. The graben
     * between its two bounding faults drops as a block, tilted down toward the master fault (the side across the
     * strike is positive), with a scarp at either fault a block wide rather than a slope easing into the countryside:
     * the ground has broken. Its floor is split by open cracks running along the rift in short overlapping stretches,
     * and the axis has opened, blocks wide where the two sides have moved apart, into a deep fissure. Raised shoulders
     * beyond, as before. The first graben eased into the land round it and had a single crack on its axis: from above,
     * a rift quake was a shallow dip with a line along it.
     */
    private static int riftDelta(double across, double along, double slip, double magnitude, int x, int z) {
        if (slip <= 0.02) return 0;
        int halfFloor = grabenHalfFloor(magnitude, slip);
        int shoulder = riftShoulderReach(halfFloor);
        // Every line here wanders with the ground under it. Rounded as they were, a slope that changes slowly came out as
        // rows of ruled one-block steps, along the valley and across it.
        double d = Math.abs(across) + Math.min(5.0, halfFloor * 0.12) * wander(x, z, 48, 1);
        if (d > halfFloor + 1 + shoulder) return 0;

        double drop = Mth.clamp(slip * magnitudeAmplitude(magnitude, 9.0) * 1.4, 1.0, 8.0);

        if (d > halfFloor + 1) {
            // The shoulder: a half sine, zero at the valley rim and at its outer edge.
            double u = (d - halfFloor - 1) / (double) shoulder;
            return (int) Math.round(drop * RIFT_SHOULDER_FRACTION * Math.sin(Math.PI * u) + 0.5 * wander(x, z, 20, 2));
        }

        // The floor, tilted: the full drop at the master fault, three fifths of it at the other.
        double side = Mth.clamp(across / halfFloor, -1.0, 1.0);
        double floor = drop * (0.8 + 0.2 * side) + 0.9 * wander(x, z, 22, 3);
        // The scarp: a few blocks of broken wall, not a line ruled a block wide.
        double wall = 2.0 + 1.0 * (wander(x, z, 30, 4) + 1.0);
        if (d > halfFloor - wall) {
            double f = (d - halfFloor + wall) / (wall + 1.0);
            int here = (int) Math.round(floor * (1.0 - f) + 0.8 * wander(x, z, 7, 5));
            return here <= 0 ? 0 : -here;
        }
        int cut = (int) Math.round(floor);

        double open = riftOpening(magnitude, slip);
        if (Math.abs(across) <= 0.6 + open / 2.0) {
            // The axis: as wide as the sides have moved apart, and deep.
            int depth = (int) Math.round(GeyserConfig.QUAKE_MAX_FISSURE_DEPTH.get() * slip * (0.775 + 0.225 * wander(x, z, 11, 6)));
            return -Math.max(cut, depth);
        }
        // Open cracks along the floor, a block wide, every few blocks across it, each in stretches that overlap the next
        // one's, en echelon.
        int spacing = Math.max(4, halfFloor / 3);
        int line = (int) Math.floor(d / spacing);
        if (line >= 1 && d - line * spacing < 1.0 && d < halfFloor - 1) {
            int stretch = 14 + 4 * (line % 3);
            long h = mix((long) Math.floor((along + line * 7.0) / stretch) * 0x9E3779B97F4A7C15L ^ line * 31L ^ (across > 0 ? 1 : 0));
            if ((h >>> 11) / (double) (1L << 53) < 0.6) cut += 2 + (int) ((h >>> 3) % 5);
        }
        return cut <= 0 ? 0 : -cut;
    }

    /** Smooth noise of the place, -1 to 1: the same whichever chunk asks, so ground moved late meets ground moved early. */
    private static double wander(int x, int z, int size, long salt) {
        int gx = Math.floorDiv(x, size), gz = Math.floorDiv(z, size);
        double fx = (x - gx * size) / (double) size, fz = (z - gz * size) / (double) size;
        fx = fx * fx * (3.0 - 2.0 * fx);
        fz = fz * fz * (3.0 - 2.0 * fz);
        double a = corner(gx, gz, salt), b = corner(gx + 1, gz, salt), c = corner(gx, gz + 1, salt), e = corner(gx + 1, gz + 1, salt);
        return Mth.lerp(fz, Mth.lerp(fx, a, b), Mth.lerp(fx, c, e));
    }

    private static double corner(int gx, int gz, long salt) {
        long h = mix(gx * 0x9E3779B97F4A7C15L ^ gz * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L);
        return (h >>> 11) / (double) (1L << 52) - 1.0;
    }

    /** How far the two sides of a rift move apart in a quake, in blocks: the width its axis opens to. */
    private static double riftOpening(double magnitude, double slip) {
        return Mth.clamp(Math.round(slip * magnitudeAmplitude(magnitude, 6.0)), 1, 4);
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        return h ^ h >>> 33;
    }

    /**
     * A subduction margin. The down-going side sinks into a trench, deepest at the boundary and easing
     * back to level along a smootherstep, with a low outer rise beyond. The overriding side climbs to
     * a volcanic arc inland and holds a back-arc plateau behind it.
     */
    private static int subductionDelta(double across, double slip, double magnitude) {
        if (slip <= 0.02) return 0;
        int core = ruptureHalfWidth(magnitude);

        if (across >= 0) {
            int arcHalf = arcHalfWidth(core);
            if (across > arcHalf) return 0;
            int crest = Math.min(arcCrest(core), arcHalf - 1);
            int maxLift = Mth.clamp((int) Math.round(slip * magnitudeAmplitude(magnitude, 22.0) * 0.9), 1, 25);

            double shape;
            if (across < crest) {
                // Boundary to arc: rises from nothing, so the margin is an inflection, not a wall.
                shape = 0.5 * (1.0 - Math.cos(Math.PI * across / crest));
            } else {
                // Arc to foreland: a quick drop off the crest onto a plateau that declines slowly.
                double u = (across - crest) / (double) (arcHalf - crest);
                double taper = 0.5 * (1.0 + Math.cos(Math.PI * u));   // 1 at the crest, 0 at the edge
                double offCrest = Math.exp(-u * 6.0);                 // the drop off the back
                shape = taper * (BACK_ARC_PLATEAU + (1.0 - BACK_ARC_PLATEAU) * offCrest);
            }
            return (int) Math.round(maxLift * shape);
        }

        double d = -across;
        int reach = trenchReach(core);
        int maxDepth = (int) Math.round(slip * maxTrenchDepth(magnitude));
        if (maxDepth < 1) return 0;

        if (d <= reach) {
            // One smootherstep over the whole reach: level at both ends, steepest in the middle.
            double u = Mth.clamp(d / (double) reach, 0.0, 1.0);
            return -(int) Math.round(maxDepth * (1.0 - smootherstep(u)));
        }
        // The outer rise: a low, broad swell where the bent plate has sprung back up.
        double u = (d - reach) / (reach * (OUTER_RISE_END - 1.0));
        if (u > 1.0) return 0;
        return (int) Math.round(maxDepth * 0.14 * Math.sin(Math.PI * u));
    }

    /**
     * Continental collision: one lopsided range. The overriding side carries a broad plateau, the
     * underthrust side a steep front and then a shallow foreland basin. Fold ridges are 8% texture on
     * the flank, never mountains of their own.
     */
    private static int collisionDelta(double across, double slip, double magnitude) {
        if (slip <= 0.02) return 0;
        int core = ruptureHalfWidth(magnitude);
        int beltHalf = beltHalfWidth(core);
        if (Math.abs(across) > beltHalf) return 0;

        int maxLift = Mth.clamp((int) Math.round(slip * magnitudeAmplitude(magnitude, 18.0)), 1, 18);

        // The two flanks are not the same width: the plateau reaches right across the overriding
        // side, while the range front is packed into a little over half that on the other.
        double frontHalf = beltHalf * COLLISION_FRONT_FRACTION;
        double d = Math.abs(across);

        if (across < 0.0 && d > frontHalf) {
            // Past the range front: the foreland basin. A broad, shallow sag under the load of the
            // mountains next to it - never a trench, which is a different boundary entirely.
            double u = (d - frontHalf) / Math.max(1.0, beltHalf - frontHalf);
            return -(int) Math.round(maxLift * 0.12 * Math.sin(Math.PI * u));
        }

        double span = across < 0.0 ? frontHalf : beltHalf;
        // One envelope, one summit. The exponent below 1 flattens the crest into a plateau and
        // steepens the shoulders, which is the shape a collisional highland actually has.
        double envelope = Math.pow(0.5 * (1.0 + Math.cos(Math.PI * d / (span + 1.0))), 0.75);

        // Subsidiary ridges: real, but only ever texture on the flank of the single range.
        double wavelength = beltHalf / 1.5;
        double fold = Math.cos(2.0 * Math.PI * across / wavelength);
        return (int) Math.round(maxLift * envelope * (0.92 + 0.08 * fold));
    }

    /**
     * Strike-slip faulting: the moving side carries the landscape along the strike, so ridges and
     * streams crossing the fault come out offset. Height changes are clamped; the trace gets a
     * shallow mole track.
     */
    private static ColumnPlan strikeSlipPlan(Snapshot snap, int x, int z, double across,
                                             double sx, double sz, double slip, double magnitude,
                                             RandomGenerator rng, boolean mayBreakBuilds) {
        if (slip <= 0.02) return null;
        // Offsets are carried whole, not scaled, so ground a large volcano mostly shields stays where it is.
        if (snap.quakeFactorAt(x, z) < 0.5) return null;
        int top = snap.groundAt(x, z);

        // The mole track, with the odd sag pond where the fault steps.
        if (Math.abs(across) <= 1.2) {
            int trough = Mth.clamp((int) Math.round(slip * magnitude * 0.25), 1, 3);
            if (rng.nextDouble() < 0.06) trough += 2;
            int cut = carvableDepth(snap, x, z, trough, mayBreakBuilds);
            BlockState[] above = snap.aboveAt(x, z);
            return cut < 1 ? null : new ColumnPlan(x, z, top, -cut, above != null ? snap.stateAt(x, z, 0) : null, null, above);
        }
        // Only the near side moves; grinding both would cancel the offset out.
        if (across < 0) return null;

        int half = strikeSlipHalfWidth(magnitude);
        if (across > half) return null;
        double falloff = 1.0 - (across - 1.0) / half;
        int slid = (int) Math.round(strikeSlipOffset(magnitude, slip) * falloff);
        if (slid < 1) return null;

        // The column this ground has arrived FROM, back along the strike.
        int fx = x - (int) Math.round(sx * slid);
        int fz = z - (int) Math.round(sz * slid);
        if (!snap.has(fx, fz)) return null;

        BlockState carried = snap.stateAt(fx, fz, 0);
        if (!liftable(carried, mayBreakBuilds, snap.generatedAt(fx, fz)) || !copyable(carried)) return null;
        if (!liftable(snap.stateAt(x, z, 0), mayBreakBuilds, snap.generatedAt(x, z))) return null;

        int from = snap.groundAt(fx, fz);
        // Clamped and tapered, so a cliff crossing the fault offsets rather than collapses.
        int delta = (int) Math.round(Mth.clamp(from - top, -6, 6) * falloff);

        if (delta > 0) return new ColumnPlan(x, z, top, delta, carried, deeper(snap, fx, fz, rng), snap.aboveAt(x, z));
        if (delta < 0) {
            int cut = carvableDepth(snap, x, z, -delta, mayBreakBuilds);
            return cut < 1 ? null : new ColumnPlan(x, z, top, -cut, carried, null, snap.aboveAt(x, z));
        }
        // Same height: the offset still shows, because the ground cover itself has moved.
        return new ColumnPlan(x, z, top, 0, carried, null, null);
    }

    /**
     * Amplitude on the square of the normalised magnitude, so small quakes stay modest and the rare
     * giants reshape the ground.
     *
     * @param peak the amplitude a magnitude 9 reaches, in blocks
     */
    private static double magnitudeAmplitude(double magnitude, double peak) {
        double t = Mth.clamp(magnitude / 9.0, 0.0, 1.15);
        return t * t * peak;
    }

    /** Classic smoothstep: flat at both ends, so a ramp built from it has no corner. */
    private static double smoothstep(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    /** Smootherstep: zero slope and curvature at both ends, so a long ramp leaves no crease. */
    private static double smootherstep(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    // === Helpers ============================================================

    /** A block a few layers down, used as fill so uplifted ground looks like local rock. */
    private static BlockState deeper(Snapshot snap, int x, int z, RandomGenerator rng) {
        int d = 1 + rng.nextInt(2);
        BlockState s = snap.stateAt(x, z, d);
        // Never ore: a column rising twenty blocks was filled with twenty blocks of it. The rock under it instead.
        while (s != null && ore(s)) s = snap.stateAt(x, z, ++d);
        BlockState surface = snap.stateAt(x, z, 0);
        return copyable(s) ? s : copyable(surface) && !ore(surface) ? surface : Blocks.STONE.defaultBlockState();
    }

    /** The rock an ore lies in, as far as its block says: deepslate, netherrack or stone. */
    static BlockState hostOf(BlockState ore) {
        return (ore.is(net.minecraftforge.common.Tags.Blocks.ORES_IN_GROUND_DEEPSLATE) ? Blocks.DEEPSLATE
                : ore.is(net.minecraftforge.common.Tags.Blocks.ORES_IN_GROUND_NETHERRACK) ? Blocks.NETHERRACK
                : Blocks.STONE).defaultBlockState();
    }

    /** Ore in the ground, or a block of raw ore: what a quake moves but never makes more of. */
    static boolean ore(BlockState s) {
        return s != null && (s.is(net.minecraftforge.common.Tags.Blocks.ORES) || s.is(Blocks.RAW_IRON_BLOCK)
                || s.is(Blocks.RAW_COPPER_BLOCK) || s.is(Blocks.RAW_GOLD_BLOCK));
    }

    /**
     * Whether a block may be laid again somewhere else as ground: rock or soil the world made, nothing that holds
     * contents or works, nothing made -- but for a rift's step, which is the ground's own slab. A copy of a machine is a
     * second machine, empty.
     */
    private static boolean copyable(BlockState s) {
        return s != null && !s.isAir() && s.getFluidState().isEmpty() && !machinery(s)
                && (!s.hasBlockEntity() || EruptionHandler.isNaturalTerrain(s))
                && (!EruptionHandler.isWorked(s) || s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock);
    }

    /** Is this column in a structure the world generated? Server thread only; see {@link Snapshot#generatedAt}. */
    private static boolean insideGeneratedStructure(ServerLevel level, int x, int y, int z) {
        try {
            BlockPos pos = new BlockPos(x, y, z);
            net.minecraft.world.level.StructureManager mgr = level.structureManager();
            for (net.minecraft.world.level.levelgen.structure.Structure st
                    : mgr.getAllStructuresAt(pos).keySet()) {
                if (mgr.getStructureWithPieceAt(pos, st).isValid()) return true;
            }
            return false;
        } catch (Throwable t) {
            return false;      // an exotic structure source that cannot answer simply protects it
        }
    }

    /**
     * The mod's own working parts: cores, chambers, igniters and spring sources. Protected outright,
     * even when quakes may break builds, because half a geyser is a broken world, not a damaged one.
     */
    public static boolean machinery(BlockState s) {
        return s.is(ModBlocks.GEYSER_CORE.get())
                || s.is(ModBlocks.GEYSER_CHAMBER.get())
                || s.is(ModBlocks.GEYSER_IGNITER.get())
                || s.is(ModBlocks.VOLCANO_CORE.get())
                || s.is(ModBlocks.VOLCANO_IGNITER.get())
                || s.is(ModBlocks.SPRING_SOURCE.get());
    }

    /**
     * Is this ground to the quake, or a build it may break? A world-made structure moves like any other ground; see
     * Snapshot.generatedAt. Oil sandstone is named because a plan runs on a worker thread, where
     * {@link EruptionHandler#isPlayerPlaced} still gives generation's answer for it.
     */
    private static boolean moves(BlockState s, boolean mayBreakBuilds, boolean generated) {
        return mayBreakBuilds || generated || s.is(ModBlocks.OIL_SANDSTONE.get()) || !EruptionHandler.isPlayerPlaced(s);
    }

    /** May the quake remove this block? Never bedrock; never a build unless explicitly allowed. */
    private static boolean carvable(BlockState s, boolean mayBreakBuilds, boolean generated) {
        if (s == null || s.is(Blocks.BEDROCK)) return false;
        if (machinery(s)) return false;
        if (GeyserConfig.QUAKE_PRESERVES_ORES.get() && s.is(net.minecraftforge.common.Tags.Blocks.ORES)) return false;
        return moves(s, mayBreakBuilds, generated);
    }

    /** May the quake pick this block up and move or stack it? Same rules, plus it must be solid. */
    private static boolean liftable(BlockState s, boolean mayBreakBuilds, boolean generated) {
        if (s == null || s.isAir() || s.is(Blocks.BEDROCK)) return false;
        if (!s.getFluidState().isEmpty()) return false;
        if (TerrainProbe.isVegetation(s)) return false;   // nothing to carry; it is just ground cover
        if (machinery(s)) return false;
        if (GeyserConfig.QUAKE_PRESERVES_ORES.get() && s.is(net.minecraftforge.common.Tags.Blocks.ORES)) return false;
        return moves(s, mayBreakBuilds, generated);
    }
}
