// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import com.jeladastudios.ftsgeology.quake.QuakePlanner;
import java.util.concurrent.CompletableFuture;

/**
 * Runs earthquakes: plans them on a worker thread, then applies the deformation on the server
 * thread a slice at a time. A real rupture takes tens of seconds to run along its fault, so a quake
 * tearing its way along over a few seconds is also the accurate choice.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class Earthquake {

    private Earthquake() {}

    /**
     * How every quake write goes: to the clients, without neighbour shape updates. A shape update ran
     * on six neighbours per block, cost more than the deformation itself, dropped every plant it
     * undermined as an item, and loaded the chunk next door on the server thread when the neighbour
     * lay in one that was not loaded. The settling passes clear what a shape update would have.
     */
    static final int FLAGS = net.minecraft.world.level.block.Block.UPDATE_CLIENTS
            | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE;

    /** A quake whose plan is ready and whose edits are being applied a few per tick. */
    private static final class Running {
        final ResourceKey<Level> dimension;
        final BlockPos epicentre;
        final QuakePlanner.Plan plan;
        final Deque<QuakePlanner.Edit> pending;
        /** The rupture itself, so a chunk that unloads mid-way can be parked and replayed later. */
        final FaultType type;
        final double depthMetres;
        final long seed;
        final boolean mayBreak;
        final List<QuakePlanner.TracePoint> trace;
        /** The rupture its shaking comes from: the trace carried on along its strike ({@link FeltShaking#rupture}). */
        final List<QuakePlanner.TracePoint> felt;
        /** Whether it may set volcanoes off once its ground has settled; an experiment's quake does not. */
        final boolean wakes;
        /** The number of its quiet zone (QuakeQuiet). */
        long zone;
        /** Chunks that went away while their ground was moving: the rest of their edits wait for them. */
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet parked = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        /** When the ground may start moving: the warning window lets seismographs sound first. */
        long startAt;
        int shakeTicks;
        int applied;
        int ticks;
        /** Whether the shaking of buildings has been set going; see {@link ShakingDamage}. */
        boolean shaking;

        Running(ResourceKey<Level> dimension, QuakePlanner.Plan plan, long startAt, FaultType type,
                double depthMetres, long seed, boolean mayBreak, List<QuakePlanner.TracePoint> trace,
                List<QuakePlanner.TracePoint> felt, boolean wakes) {
            this.dimension = dimension;
            this.epicentre = plan.epicentre();
            this.plan = plan;
            this.startAt = startAt;
            this.type = type;
            this.depthMetres = depthMetres;
            this.seed = seed;
            this.mayBreak = mayBreak;
            this.trace = trace;
            this.felt = felt;
            this.wakes = wakes;
            this.pending = new ArrayDeque<>(plan.edits());
            // The camera shake is capped even when the edits run for minutes: real strong motion
            // lasts tens of seconds.
            this.shakeTicks = Mth.clamp(plan.edits().size()
                    / Math.max(1, GeyserConfig.QUAKE_BLOCKS_PER_TICK.get()) + 40, 40, 400);
        }
    }

    private static final List<Running> ACTIVE = new ArrayList<>();

    /** Quakes whose ground is still being read, a slice a tick, before they are planned. */
    private static final List<Preparing> PREPARING = new ArrayList<>();

    private record Preparing(ResourceKey<Level> dimension, QuakePlanner.SnapshotJob job, List<QuakePlanner.TracePoint> trace,
                             BlockPos epicentre, FaultType type, double magnitude, double depthMetres, long seed,
                             boolean mayBreak, long startAt, RiverShield shield, java.util.Set<Long> loaded,
                             List<QuakePlanner.TracePoint> felt, boolean wakes) {}

    /** Quakes a worker is planning: neither reading nor moving, and a server going down must not lose them. */
    private static final java.util.Set<Preparing> PLANNING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** How long the ground of a new quake is read for in a tick. A quake is rare, and its warning gives the time. */
    private static final long PREPARE_NANOS = 15_000_000L;

    /** Whether a rupture is still moving the ground somewhere, or about to; the settling waits for it. */
    public static boolean moving() {
        return !ACTIVE.isEmpty() || !PREPARING.isEmpty() || !PLANNING.isEmpty() || PendingEdits.writing();
    }

    /** How far past a rupture's trace its ground may be moving, blocks: the widest band a quake deforms, and a margin. */
    private static final int MOVING_REACH = 192;

    /**
     * Whether ground in this box may still be moving: a quake being planned or applied whose trace comes within
     * {@link #MOVING_REACH}, or a parked chunk of a rupture being written in or beside the box. Settling and repairs ask
     * this rather than {@link #moving()}, which a parked chunk taken up again anywhere made true for the whole world.
     */
    public static boolean movingNear(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        ResourceKey<Level> dim = level.dimension();
        for (Running r : ACTIVE) {
            if (r.dimension.equals(dim) && traceNear(r.trace, r.epicentre, minX, minZ, maxX, maxZ)) return true;
        }
        for (Preparing p : PREPARING) {
            if (p.dimension().equals(dim) && traceNear(p.trace(), p.epicentre(), minX, minZ, maxX, maxZ)) return true;
        }
        for (Preparing p : PLANNING) {
            if (p.dimension().equals(dim) && traceNear(p.trace(), p.epicentre(), minX, minZ, maxX, maxZ)) return true;
        }
        return PendingEdits.writingNear(dim, (minX >> 4) - 1, (minZ >> 4) - 1, (maxX >> 4) + 1, (maxZ >> 4) + 1);
    }

    /** Whether a rupture's trace (or its epicentre, when it has none) comes within {@link #MOVING_REACH} of the box. */
    private static boolean traceNear(List<QuakePlanner.TracePoint> trace, BlockPos epicentre, int minX, int minZ, int maxX, int maxZ) {
        if (trace == null || trace.isEmpty()) {
            return epicentre == null || (epicentre.getX() + MOVING_REACH >= minX && epicentre.getX() - MOVING_REACH <= maxX
                    && epicentre.getZ() + MOVING_REACH >= minZ && epicentre.getZ() - MOVING_REACH <= maxZ);
        }
        for (QuakePlanner.TracePoint t : trace) {
            if (t.x() + MOVING_REACH >= minX && t.x() - MOVING_REACH <= maxX
                    && t.z() + MOVING_REACH >= minZ && t.z() - MOVING_REACH <= maxZ) return true;
        }
        return false;
    }

    // === Public API =========================================================

    /** The depth, metres, the next quake set off breaks at in place of one rolled for its fault; NaN for a rolled one. */
    private static double nextDepthMetres = Double.NaN;

    /**
     * Has the next quake set off break this deep, for a lesson showing a shallow or a deep focus; NaN clears it.
     * Server thread.
     */
    public static void depthOnce(double metres) {
        nextDepthMetres = metres;
    }

    /**
     * Triggers a quake at a column, taking the fault type and strike from the boundary as the ground shows it
     * ({@code ShownBoundary}: its direction as its line lies in the world, a named mountain's fault only on the
     * mountain's own ground). Returns false when the column is not on a fault - plate interiors do not rupture.
     */
    public static boolean triggerHere(ServerLevel level, BlockPos at, double magnitudeOverride) {
        return !Double.isNaN(triggerHereMagnitude(level, at, magnitudeOverride));
    }

    /** As {@link #triggerHere}, and what it rolled: the magnitude of the quake set off, NaN where none was. */
    public static double triggerHereMagnitude(ServerLevel level, BlockPos at, double magnitudeOverride) {
        if (!hasPlates(level)) return Double.NaN;
        PlateSample s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.sample(level, at.getX(), at.getZ());
        if (s.faultType() == FaultType.INTERIOR) return Double.NaN;
        double magnitude = magnitudeOverride > 0 ? magnitudeOverride
                : rollMagnitude(s.faultType(), s.stress(), level.random);
        trigger(level, at, s.faultType(), magnitude, s.faultStrikeX(), s.faultStrikeZ());
        return magnitude;
    }

    /**
     * Whether a dimension has plates to break: the overworld alone. A plate map read in the Nether or the End answers
     * with faults nobody can see there, and a quake's rupture writes its ground as a surface: an M7.5 in the End raised
     * ninety thousand blocks of end stone and broke the towers.
     */
    public static boolean hasPlates(ServerLevel level) {
        return Level.OVERWORLD.equals(level.dimension());
    }

    /** The fault a quake set off here would break: for a command to name it. */
    public static FaultType faultHere(ServerLevel level, BlockPos at) {
        return com.jeladastudios.ftsgeology.tectonics.ShownBoundary.plates(level, at.getX(), at.getZ()).faultType();
    }

    /** A fault's name as the API gives it: subduction, collision, rift, transform, or none inside a plate. */
    public static String faultName(FaultType type) {
        return switch (type) {
            case CONVERGENT_SUBDUCTION -> "subduction";
            case CONVERGENT_COLLISION -> "collision";
            case DIVERGENT -> "rift";
            case TRANSFORM -> "transform";
            default -> "none";
        };
    }

    private static List<com.jeladastudios.ftsgeology.api.QuakeEvent.Point> points(List<QuakePlanner.TracePoint> trace) {
        List<com.jeladastudios.ftsgeology.api.QuakeEvent.Point> out = new java.util.ArrayList<>(trace.size());
        for (QuakePlanner.TracePoint t : trace) out.add(new com.jeladastudios.ftsgeology.api.QuakeEvent.Point(t.x(), t.z()));
        return out;
    }

    /**
     * Triggers a quake of an explicit type, so every deformation style can be demonstrated
     * side by side on flat ground regardless of the local geology.
     */
    public static void trigger(ServerLevel level, BlockPos epicentre, FaultType type,
                               double magnitude, double strikeX, double strikeZ) {
        trigger(level, epicentre, type, magnitude, strikeX, strikeZ, false);
    }

    /**
     * @param forced true when the caller picked the fault type rather than reading it from the
     *               ground; a forced rupture runs its full length through any terrain
     */
    public static void trigger(ServerLevel level, BlockPos epicentre, FaultType type,
                               double magnitude, double strikeX, double strikeZ, boolean forced) {
        trigger(level, epicentre, type, magnitude, strikeX, strikeZ, forced, false);
    }

    /** The deepest a quake of nature's breaks the surface from, metres: those in a sinking slab are felt and leave no scarp. */
    static final double DEEPEST_RUPTURE = 50_000.0;

    /**
     * A quake nature sets off, broken this deep: from the crust it breaks the ground, from the slab under it it only
     * shakes. Not in {@link #trigger}: a command's or a lesson's quake breaks the ground at whatever depth it has.
     */
    static void natural(ServerLevel level, BlockPos at, FaultType type, double magnitude, double strikeX, double strikeZ,
                        double depthM, boolean aftershock) {
        natural(level, at, type, magnitude, strikeX, strikeZ, depthM, aftershock, true);
    }

    /** The same; {@code byNature} is false for an aftershock of a quake somebody started, whose own are not nature's either. */
    static void natural(ServerLevel level, BlockPos at, FaultType type, double magnitude, double strikeX, double strikeZ,
                        double depthM, boolean aftershock, boolean byNature) {
        if (depthM > DEEPEST_RUPTURE) {
            tremor(level, at, type, magnitude, strikeX, strikeZ, aftershock, depthM);
            return;
        }
        depthOnce(depthM);
        nature = byNature;
        try {
            trigger(level, at, type, magnitude, strikeX, strikeZ, false, aftershock);
        } finally {
            nature = false;
        }
        depthOnce(Double.NaN);
    }

    /** Whether the quake being set off now is nature's own, for its aftershocks (server thread). */
    private static boolean nature;

    /** @param aftershock true for one of another quake's aftershocks, which has none of its own */
    public static void trigger(ServerLevel level, BlockPos epicentre, FaultType type,
                               double magnitude, double strikeX, double strikeZ, boolean forced, boolean aftershock) {
        if (!GeyserConfig.QUAKES_ENABLED.get() || type == FaultType.INTERIOR || !hasPlates(level)) return;

        // Put the hypocentre on the fault first, so quakes fired from different spots follow one line: walked across to
        // the line as it lies in the world, a few steps where it bends (a single jump from a few hundred blocks out
        // landed off a bend by a fifth of the way).
        BlockPos epi = epicentre;
        PlateSample here = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.sample(level, epicentre.getX(), epicentre.getZ());
        if (here.onFault() && here.faultDistance() > 1.0) {
            com.jeladastudios.ftsgeology.tectonics.ShownBoundary.OnLine on = com.jeladastudios.ftsgeology.tectonics.ShownBoundary
                    .nearest(level, epicentre.getX(), epicentre.getZ(), 2.0 * here.faultDistance() + 64.0);
            epi = on != null
                    ? new BlockPos((int) Math.round(on.x()), epicentre.getY(), (int) Math.round(on.z()))
                    : new BlockPos(
                            epicentre.getX() + (int) Math.round(here.faultNormalX() * here.faultDistance()),
                            epicentre.getY(),
                            epicentre.getZ() + (int) Math.round(here.faultNormalZ() * here.faultDistance()));
        }
        // A rift's quake starts on its valley's axis, where the basalt strip is, and runs down it.
        if (type == FaultType.DIVERGENT) {
            double[] on = QuakePlanner.onRiftAxis(level.getSeed(), epi.getX(), epi.getZ());
            if (on != null) {
                double[] next = QuakePlanner.onRiftAxis(level.getSeed(), on[0] + strikeX * 32, on[1] + strikeZ * 32);
                epi = new BlockPos((int) Math.round(on[0]), epi.getY(), (int) Math.round(on[1]));
                if (next != null && Math.hypot(next[0] - on[0], next[1] - on[1]) > 4) {
                    double l = Math.hypot(next[0] - on[0], next[1] - on[1]);
                    strikeX = (next[0] - on[0]) / l;
                    strikeZ = (next[1] - on[1]) / l;
                }
            }
        }
        final BlockPos epicentreOnFault = epi;

        // Fixed polarity: which side dives comes from the boundary, not from the side sampled, so two
        // quakes on one margin never mirror it. Oceanic crust dives; between two of a kind, the lower
        // plate id does.
        double sx = strikeX, sz = strikeZ;
        if ((type == FaultType.CONVERGENT_SUBDUCTION || type == FaultType.CONVERGENT_COLLISION)
                && here.downGoing()) {
            sx = -strikeX;
            sz = -strikeZ;
        }

        // Every stage is timed and logged.
        long t0 = System.nanoTime();
        List<QuakePlanner.TracePoint> trace =
                QuakePlanner.traceFault(level, epicentreOnFault, type, magnitude, sx, sz, forced);
        long t1 = System.nanoTime();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("quake trace: {} points, {} blocks long, corridor +/-{} in {} ms",
                trace.size(), QuakePlanner.ruptureLengthBlocks(magnitude),
                QuakePlanner.deformationHalfWidth(type, magnitude), (t1 - t0) / 1_000_000);
        if (type == FaultType.DIVERGENT && !trace.isEmpty()) {
            double off = 0;
            for (QuakePlanner.TracePoint t : trace) {
                double[] on = QuakePlanner.onRiftAxis(level.getSeed(), t.x(), t.z());
                off += on == null ? 64 : Math.hypot(on[0] - t.x(), on[1] - t.z());
            }
            com.jeladastudios.ftsgeology.util.Diagnostics.info("rift quake from {}, {} to {}, {}: {} blocks off the axis on average",
                    trace.get(0).x(), trace.get(0).z(), trace.get(trace.size() - 1).x(), trace.get(trace.size() - 1).z(),
                    String.format(java.util.Locale.ROOT, "%.1f", off / trace.size()));
        }
        if (trace.isEmpty()) return;

        // What breaks the ground breaks in the crust, unless a lesson asked for a depth.
        double depthM = Double.isNaN(nextDepthMetres) ? crustalDepthMetres(type, level.random) : nextDepthMetres;
        nextDepthMetres = Double.NaN;
        launch(level, epicentreOnFault, type, magnitude, sx, sz, trace, FeltShaking.rupture(trace, magnitude), depthM,
                level.random.nextLong(), aftershock, true, true);
    }

    /**
     * A quake an experiment sets off (see {@link FixedQuake}): broken exactly where it is asked, along the trace it is
     * given, this deep, its shaking coming from {@code felt}, and its plan drawn from {@code seed}, so the same command
     * makes the same quake. Not moved onto a fault or a rift's axis, no aftershocks, no foreshock, and no volcano set
     * off by it. False where quakes are off or there are no plates. Server thread.
     */
    public static boolean fixed(ServerLevel level, BlockPos epicentre, FaultType type, double magnitude, double depthM,
                                List<QuakePlanner.TracePoint> trace, List<QuakePlanner.TracePoint> felt, long seed) {
        if (!GeyserConfig.QUAKES_ENABLED.get() || type == FaultType.INTERIOR || !hasPlates(level) || trace.isEmpty()) return false;
        QuakePlanner.TracePoint first = trace.get(0);
        launch(level, epicentre, type, magnitude, first.strikeX(), first.strikeZ(), trace, felt, depthM, seed, false, false, false);
        // The fault's clocks: the stretches it broke start again, and those beyond its ends are brought on.
        FaultClocks.ruptured(level, trace, type);
        return true;
    }

    /**
     * What every quake that breaks the ground does once its trace is known: its corridor registered, filed, announced,
     * felt, its aftershocks scheduled ({@code sequence}) and its ground read for the planner.
     */
    private static void launch(ServerLevel level, BlockPos epicentreOnFault, FaultType type, double magnitude, double sx,
                               double sz, List<QuakePlanner.TracePoint> trace, List<QuakePlanner.TracePoint> felt,
                               double depthM, long seed, boolean aftershock, boolean sequence, boolean wakes) {
        // An experiment's houses are loaded and kept so before the corridor is looked at (see Experiments).
        Experiments.quakeStarted(level, !wakes);
        long t1 = System.nanoTime();
        boolean mayBreak = GeyserConfig.QUAKES_BREAK_BUILDS.get();
        ResourceKey<Level> dim = level.dimension();

        RiverShield shield = RiverShield.survey(level, trace, type, magnitude);
        // The corridor's unloaded chunks are parked now; the loaded ones are read over the next ticks.
        java.util.Map<Long, List<QuakePlanner.TracePoint>> loaded =
                PendingEdits.register(level, epicentreOnFault, type, magnitude, depthM, seed, mayBreak, trace, shield);
        long t2 = System.nanoTime();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("quake register done in {} ms", (t2 - t1) / 1_000_000);
        QuakePlanner.SnapshotJob job = new QuakePlanner.SnapshotJob(level, trace, type, magnitude, null,
                new it.unimi.dsi.fastutil.longs.LongOpenHashSet(loaded.keySet()),
                ck -> PendingEdits.park(level, net.minecraft.world.level.ChunkPos.getX(ck), net.minecraft.world.level.ChunkPos.getZ(ck), epicentreOnFault, type, magnitude,
                        depthM, seed, mayBreak, loaded.get(ck), shield));

        // Filed for the instruments; a station in an unloaded chunk reads back what it missed.
        com.jeladastudios.ftsgeology.instrument.SeismicNetwork
                .record(level, epicentreOnFault, type, magnitude, depthM);
        // And kept with the world for the risk panel's time terms: when and where the ground last broke.
        QuakeHistory.record(level, trace, type, magnitude, level.getGameTime() + GeyserConfig.QUAKE_WARNING_TICKS.get(), aftershock);

        // The ground is held back by the warning window, which gives the planning below that long; the waves leave
        // when it moves, and the instruments know of the quake only as its P wave reaches them.
        long startAt = level.getGameTime() + GeyserConfig.QUAKE_WARNING_TICKS.get();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new com.jeladastudios.ftsgeology.api.QuakeEvent(
                level, epicentreOnFault, magnitude, depthM, startAt, true, aftershock, faultName(type), sx, sz, points(felt)));
        announce(level, trace, epicentreOnFault, type.name().toLowerCase(Locale.ROOT), magnitude, depthM, aftershock, startAt);
        // Its waves go out from the rupture as it runs, and are felt wherever each player is.
        FeltShaking.start(level, epicentreOnFault, felt, magnitude, depthM, startAt);
        // And the fault goes on slipping for days.
        // A main shock has its sequence; a large aftershock a small one of its own, as aftershocks breed theirs (ETAS).
        if (sequence && !aftershock) Aftershocks.afterMain(level, trace, type, magnitude, nature);
        else if (sequence && magnitude >= Aftershocks.BREEDS) Aftershocks.afterMain(level, trace, type, magnitude, true, nature);

        PREPARING.add(new Preparing(dim, job, trace, epicentreOnFault, type, magnitude, depthM, seed, mayBreak, startAt, shield,
                java.util.Set.copyOf(loaded.keySet()), felt, wakes));
    }

    /** Reads the ground of the quakes being prepared, a slice a tick, and has each planned once it is all in. */
    private static void prepare(net.minecraft.server.MinecraftServer server) {
        if (PREPARING.isEmpty()) return;
        long budget = PREPARE_NANOS / PREPARING.size();
        PREPARING.removeIf(p -> {
            ServerLevel level = server.getLevel(p.dimension());
            if (level == null) return true;
            // Its plan holds places in the ground as it is read: not read while another quake still moves that ground.
            if (behind(p)) return false;
            if (!p.job().step(budget) || !p.shield().ready()) return false;
            com.jeladastudios.ftsgeology.util.Diagnostics.info("quake snapshot: {}", p.job().timing());
            plan(level, p);
            return true;
        });
    }

    /** Whether another quake, begun before this one, has still to move ground this one's trace runs near. */
    private static boolean behind(Preparing p) {
        if (ACTIVE.isEmpty() && PLANNING.isEmpty() && PREPARING.get(0) == p) return false;
        int x0 = p.epicentre().getX(), x1 = x0, z0 = p.epicentre().getZ(), z1 = z0;
        for (QuakePlanner.TracePoint t : p.trace() == null ? List.<QuakePlanner.TracePoint>of() : p.trace()) {
            x0 = Math.min(x0, t.x());
            x1 = Math.max(x1, t.x());
            z0 = Math.min(z0, t.z());
            z1 = Math.max(z1, t.z());
        }
        for (Running r : ACTIVE) {
            if (!r.pending.isEmpty() && r.dimension.equals(p.dimension()) && traceNear(r.trace, r.epicentre, x0, z0, x1, z1)) return true;
        }
        for (Preparing q : PLANNING) {
            if (q.dimension().equals(p.dimension()) && traceNear(q.trace(), q.epicentre(), x0, z0, x1, z1)) return true;
        }
        for (Preparing q : PREPARING) {
            if (q == p) return false;
            if (q.dimension().equals(p.dimension()) && traceNear(q.trace(), q.epicentre(), x0, z0, x1, z1)) return true;
        }
        return false;
    }

    private static void plan(ServerLevel level, Preparing p) {
        QuakePlanner.Snapshot snap = p.job().snapshot();
        List<QuakePlanner.TracePoint> trace = p.trace();
        BlockPos epicentreOnFault = p.epicentre();
        FaultType type = p.type();
        double magnitude = p.magnitude(), depthM = p.depthMetres();
        long seed = p.seed(), startAt = p.startAt();
        boolean mayBreak = p.mayBreak();
        ResourceKey<Level> dim = p.dimension();
        PLANNING.add(p);
        // Worker thread: the expensive half. Touches nothing but the immutable snapshot.
        CompletableFuture
                .supplyAsync(() -> {
                    long p0 = System.nanoTime();
                    p.shield().await();
                    snap.shield = p.shield();
                    QuakePlanner.Plan plan = QuakePlanner.plan(snap, trace, epicentreOnFault, type,
                            magnitude, depthM, new Random(seed), mayBreak);
                    com.jeladastudios.ftsgeology.util.Diagnostics.info("quake plan: {} edits in {} ms, M{} {} deep",
                            plan.edits().size(), (System.nanoTime() - p0) / 1_000_000, String.format(Locale.ROOT, "%.1f", magnitude), DepthScale.format(depthM));
                    return plan;
                }, Util.backgroundExecutor())
                .thenAcceptAsync(plan -> {
                    // Called off, or the server gone down, while it was being worked out.
                    if (!level.getServer().isSameThread() || !PLANNING.remove(p)) return;
                    Running run = new Running(dim, plan, startAt, type, depthM, seed, mayBreak, trace, p.felt(), p.wakes());
                    ACTIVE.add(run);
                    // Everything geothermal in the corridor stands down until the ground has
                    // stopped moving AND the debris has landed. See QuakeQuiet.
                    run.zone = QuakeQuiet.open(level, plan.epicentre(), plan.ruptureLength(), plan.magnitude(), p.wakes(), seed);
                    com.jeladastudios.ftsgeology.util.Diagnostics.info("quake apply starting: {} edits queued", plan.edits().size());
                }, level.getServer())
                .exceptionally(t -> {
                    PLANNING.remove(p);
                    GeysersMod.LOGGER.warn("Earthquake planning failed: {}", t.toString());
                    return null;
                });
    }

    /**
     * A quake too small to break the ground, too deep to, or one out where nobody is: filed for the instruments, and
     * felt by whoever is near enough, but with no rupture. An aftershock's smaller jolts are these.
     */
    public static void tremor(ServerLevel level, BlockPos at, FaultType type, double magnitude,
                              double strikeX, double strikeZ, boolean aftershock) {
        tremor(level, at, type, magnitude, strikeX, strikeZ, aftershock, quakeDepthMetres(type, magnitude, level.random));
    }

    /** As above, broken this deep. */
    public static void tremor(ServerLevel level, BlockPos at, FaultType type, double magnitude,
                              double strikeX, double strikeZ, boolean aftershock, double depthM) {
        if (!GeyserConfig.QUAKES_ENABLED.get() || type == FaultType.INTERIOR || !hasPlates(level)) return;
        long startAt = level.getGameTime() + GeyserConfig.QUAKE_WARNING_TICKS.get();
        Experiments.quakeStarted(level, false);
        List<QuakePlanner.TracePoint> shaken = shake(level, at, type, kindKey(type, depthM), magnitude, strikeX, strikeZ, aftershock, depthM, startAt);
        ShakingDamage.start(level, at, shaken, magnitude, depthM, startAt);
        Landslides.start(level, at, shaken, magnitude, depthM, startAt);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("tremor: M{} at {} {}{}, {} deep",
                String.format(Locale.ROOT, "%.1f", magnitude), at.getX(), at.getZ(), aftershock ? ", an aftershock" : "", DepthScale.format(depthM));
    }

    /**
     * A quake a producing oil field brings on itself, its reservoir this deep: filed as what its faults are, told as
     * what it is, felt, and the ground left as it is.
     */
    public static void induced(ServerLevel level, BlockPos at, double magnitude, double strikeX, double strikeZ, double depthM) {
        if (!GeyserConfig.QUAKES_ENABLED.get() || !hasPlates(level)) return;
        long startAt = level.getGameTime() + GeyserConfig.QUAKE_WARNING_TICKS.get();
        shake(level, at, FaultType.DIVERGENT, "induced", magnitude, strikeX, strikeZ, false, depthM, startAt);
    }

    /** What every quake with no rupture does: filed for the instruments, told, felt. The points it is felt from. */
    private static List<QuakePlanner.TracePoint> shake(ServerLevel level, BlockPos at, FaultType type, String kind, double magnitude,
                                                       double strikeX, double strikeZ, boolean aftershock, double depthM, long startAt) {
        com.jeladastudios.ftsgeology.instrument.SeismicNetwork.record(level, at, type, magnitude, depthM);
        List<QuakePlanner.TracePoint> trace = List.of(new QuakePlanner.TracePoint(at.getX(), at.getZ(), strikeX, strikeZ, 0.0));
        List<QuakePlanner.TracePoint> shaken = FeltShaking.rupture(trace, magnitude);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new com.jeladastudios.ftsgeology.api.QuakeEvent(
                level, at, magnitude, depthM, startAt, false, aftershock, faultName(type), strikeX, strikeZ, points(shaken)));
        announce(level, trace, at, kind, magnitude, depthM, aftershock, startAt);
        FeltShaking.start(level, at, shaken, magnitude, depthM, startAt);
        return shaken;
    }

    /**
     * Calls off the shaking of what is going on. The ground goes on to where it was going, out of sight of any budget that
     * matters: a rupture stopped half way left its valley cut off with straight walls, and nothing came after to settle it
     * or bring its river and springs back. A quake still being read has not moved anything, and is forgotten.
     */
    public static int callOff(net.minecraft.server.MinecraftServer server) {
        int n = ACTIVE.size() + PREPARING.size() + PLANNING.size();
        NEWS.clear();
        for (Preparing p : PREPARING) PendingEdits.forget(server, p.seed());
        for (Preparing p : PLANNING) PendingEdits.forget(server, p.seed());
        PREPARING.clear();
        PLANNING.clear();
        for (Running run : ACTIVE) {
            ServerLevel level = server.getLevel(run.dimension);
            if (level == null) continue;
            int written = run.plan.edits().size() - run.pending.size();
            parkRest(level, run);
            settle(level, run, run.plan.edits().subList(0, Math.max(0, written)));
        }
        ACTIVE.clear();
        ShakingDamage.clear();
        Liquefaction.clear();
        Landslides.clear();
        return n;
    }

    /**
     * Stops the quakes of a level where they are ({@code /geology quake stop}, {@code FtsGeologyApi#stopQuakes}): for a
     * lesson whose quake should not run its whole two minutes. Unlike {@link #callOff} nothing goes on: the ground a
     * rupture has broken stays as it is broken and the rest of it is never written (not even in chunks that went away
     * on the way), nothing settles after it, and the shaking, the walls it was bringing down, the ground it was
     * liquefying and the slides stop with it, as do the aftershocks it had in store. A quake still being worked out is
     * forgotten. Only the overworld has plates, so the damage queues, kept for every level together, are emptied whole.
     * How many quakes were stopped, those still only shaking included. Server thread.
     */
    public static int stop(ServerLevel level) {
        net.minecraft.server.MinecraftServer server = level.getServer();
        ResourceKey<Level> dim = level.dimension();
        int n = 0;
        for (java.util.Iterator<Preparing> it = PREPARING.iterator(); it.hasNext(); ) {
            Preparing p = it.next();
            if (!p.dimension().equals(dim)) continue;
            PendingEdits.forget(server, p.seed());
            it.remove();
            n++;
        }
        for (java.util.Iterator<Preparing> it = PLANNING.iterator(); it.hasNext(); ) {
            Preparing p = it.next();
            if (!p.dimension().equals(dim)) continue;
            PendingEdits.forget(server, p.seed());
            it.remove();
            n++;
        }
        for (java.util.Iterator<Running> it = ACTIVE.iterator(); it.hasNext(); ) {
            Running run = it.next();
            if (!run.dimension.equals(dim)) continue;
            run.pending.clear();
            PendingEdits.dropParked(level, run.parked);
            PendingEdits.forget(server, run.seed);
            // Nothing moves here any more: its springs, geysers and volcanoes are let go as after any quake.
            QuakeQuiet.settling(level, run.zone);
            it.remove();
            n++;
        }
        NEWS.removeIf(news -> news.dimension().equals(dim));
        // A quake whose ground is all written still shakes: count it too, once.
        n = Math.max(n, FeltShaking.stop(dim));
        ShakingDamage.clear();
        Liquefaction.clear();
        Landslides.clear();
        Collapse.clear();
        Aftershocks.clear(level);
        GeysersMod.LOGGER.info("Quakes stopped in {}: {}", dim.location(), n);
        return n;
    }

    private static void parkRest(ServerLevel level, Running run) {
        for (QuakePlanner.Edit e : run.pending) {
            run.parked.add(net.minecraft.world.level.ChunkPos.asLong(e.pos().getX() >> 4, e.pos().getZ() >> 4));
            PendingEdits.parkEdit(level, e);
        }
        run.pending.clear();
    }

    /** What comes after a rupture has written all it is going to. */
    private static void settle(ServerLevel level, Running run, List<QuakePlanner.Edit> written) {
        // A chunk that went and came back while the rest was moving has its edits written now.
        PendingEdits.release(level, run.parked);
        // The shaking stops, but the ground it left is raw. Let it relax.
        Weathering.enqueue(level, written);
        // And the caves under it: an arch that stood for ten thousand years can fail in a minute.
        CaveCollapse.enqueue(level, run.plan);
        // What stood on ground that moved comes down with it.
        Collapse.wreckColumns(level, run.plan.wrecked(), 200);
        // A building on seismic isolators moves whole with its ground.
        PendingEdits.lift(level, run.seed, run.plan.lifts(), null);
        // How far the ground went down under each column, for the rivers laid again over it.
        com.jeladastudios.ftsgeology.hydrology.RiverRepair.quakeMoves(level, run.plan.moves());
        // The corridor stays shut until that settling is done.
        QuakeQuiet.settling(level, run.zone);
        // New springs are seeded now, but do not start climbing until the zone releases.
        com.jeladastudios.ftsgeology.hydrology.SpringSeeding.afterQuake(
                level, run.plan.epicentre(), run.plan.ruptureLength(), run.plan.magnitude());
    }

    /** The server is going down: what has not moved yet is kept with the world, to move when its chunks come back. */
    @SubscribeEvent
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        List<Preparing> unmoved = new ArrayList<>(PREPARING);
        unmoved.addAll(PLANNING);
        for (Preparing p : unmoved) {
            ServerLevel level = event.getServer().getLevel(p.dimension());
            if (level != null) PendingEdits.parkAll(level, p.epicentre(), p.type(), p.magnitude(), p.depthMetres(), p.seed(), p.mayBreak(), p.trace(), p.shield(), p.loaded());
        }
        PREPARING.clear();
        PLANNING.clear();
        for (Running run : ACTIVE) {
            ServerLevel level = event.getServer().getLevel(run.dimension);
            if (level == null) continue;
            // The rivers of what has moved are kept in a record of their own: they are put back after the restart.
            it.unimi.dsi.fastutil.longs.LongOpenHashSet moved = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
            int written = run.plan.edits().size() - run.pending.size();
            for (QuakePlanner.Edit e : run.plan.edits().subList(0, Math.max(0, written))) {
                moved.add(((long) (e.pos().getX() & ~15) << 32) | ((e.pos().getZ() & ~15) & 0xFFFFFFFFL));
            }
            com.jeladastudios.ftsgeology.hydrology.RiverRepair.afterQuake(level, moved.toLongArray());
            com.jeladastudios.ftsgeology.hydrology.RiverRepair.quakeMoves(level, run.plan.moves());
            parkRest(level, run);
            // A building on isolators moves once the ground kept for later under it is written, and what stood on moved
            // ground comes down then: both kept with the world.
            PendingEdits.lift(level, run.seed, run.plan.lifts(), null);
            PendingEdits.parkWrecks(level, run.plan.wrecked());
        }
        ACTIVE.clear();
        Weathering.riversOfWaiting(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        QuakeQuiet.restore(event.getServer());
        PendingEdits.restore(event.getServer());
    }

    /** Stops every running quake and forgets everything parked. */
    public static int cancelAll() {
        int n = ACTIVE.size() + PREPARING.size();
        NEWS.clear();
        ACTIVE.clear();
        PREPARING.clear();
        PLANNING.clear();
        PendingEdits.clear();
        Weathering.clear();
        QuakeQuiet.clear();     // nothing left to settle, so nothing left to wait for
        ShakingDamage.clear();
        Liquefaction.clear();
        Landslides.clear();
        Collapse.clear();
        return n;
    }

    // === Per-tick application ===============================================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        long t0 = System.nanoTime();
        applyPending(event);
        deliverNews(event.getServer());
        FeltShaking.tick(event.getServer());
        Aftershocks.tick(event.getServer());
        tickAmbient(event);
        com.jeladastudios.ftsgeology.util.ServerReport.add(com.jeladastudios.ftsgeology.util.ServerReport.Part.QUAKES, t0);
    }

    private static void applyPending(TickEvent.ServerTickEvent event) {
        // Shares the whole mod's tick budget with retrogen and volcano construction; see TickBudget.
        com.jeladastudios.ftsgeology.util.TickBudget.open(event.getServer().getTickCount());

        // Replay any parked rupture whose chunk has arrived. Time-budgeted, on the server thread.
        PendingEdits.drain(event.getServer(),
                com.jeladastudios.ftsgeology.util.TickBudget.slice(0.4));

        // Ground the last quake tore up goes on settling in the background.
        Weathering.drain(event.getServer(),
                com.jeladastudios.ftsgeology.util.TickBudget.slice(0.3));

        // Cave roofs the shaking loaded past what they could carry, coming down along the rupture.
        CaveCollapse.drain(event.getServer(),
                com.jeladastudios.ftsgeology.util.TickBudget.slice(0.2));

        // Buildings shedding what the shaking loosened, a few chunks at a time while the ground moves.
        ShakingDamage.drain(event.getServer(),
                com.jeladastudios.ftsgeology.util.TickBudget.slice(0.2));

        // Buildings on moved ground, and the parts of others the shaking broke, coming down.
        Collapse.drain(event.getServer(),
                com.jeladastudios.ftsgeology.util.TickBudget.slice(0.2));

        // Wet sand going quick under the shaking: boils, and what stands on it settling.
        Liquefaction.drain(event.getServer(),
                com.jeladastudios.ftsgeology.util.TickBudget.slice(0.15));

        // Steep slopes shedding their cover: shaken, or soaked through in a downpour.
        ServerLevel overworld = event.getServer().overworld();
        if (overworld != null) Landslides.rain(overworld);
        Landslides.drain(event.getServer(),
                com.jeladastudios.ftsgeology.util.TickBudget.slice(0.15));

        // New quakes' ground, read a slice at a time before they are planned.
        prepare(event.getServer());

        // Release quiet zones whose own debris has landed; after the drains, so it can happen this tick.
        for (ServerLevel l : event.getServer().getAllLevels()) {
            QuakeQuiet.tick(l);
        }

        if (ACTIVE.isEmpty()) return;
        int budget = GeyserConfig.QUAKE_BLOCKS_PER_TICK.get();
        // Hard wall-clock brake: a mis-estimated block count makes the quake slower, never the tick.
        // The visible half of the mod, so it may use whatever the tick has left.
        long deadline = System.nanoTime()
                + com.jeladastudios.ftsgeology.util.TickBudget.remaining();

        ACTIVE.removeIf(run -> {
            ServerLevel level = event.getServer().getLevel(run.dimension);
            if (level == null) return true;

            // Still in the warning window: filed and alerting, but the ground holds until startAt.
            if (level.getGameTime() < run.startAt) return false;
            if (!run.shaking) {
                run.shaking = true;
                // Shaken all along the rupture, out past where the ground was moved.
                List<QuakePlanner.TracePoint> shaken = run.felt;
                ShakingDamage.start(level, run.epicentre, shaken, run.plan.magnitude(), run.depthMetres, level.getGameTime());
                Liquefaction.start(level, run.epicentre, shaken, run.plan.magnitude(), run.depthMetres, level.getGameTime());
                Landslides.start(level, run.epicentre, shaken, run.plan.magnitude(), run.depthMetres, level.getGameTime());
            }

            int placed = 0;
            int examined = 0;
            int scanLimit = budget * 4;
            while (placed < budget && examined < scanLimit && !run.pending.isEmpty()
                    && System.nanoTime() < deadline) {
                QuakePlanner.Edit e = run.pending.poll();
                examined++;
                long ck = net.minecraft.world.level.ChunkPos.asLong(e.pos().getX() >> 4, e.pos().getZ() >> 4);
                if (!run.parked.contains(ck) && com.jeladastudios.ftsgeology.util.Loaded.at(level, e.pos())) {
                    QuakeWrites.giveBack(level, e);
                    QuakeWrites.set(level, e.pos(), com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, e.pos(), e.state()));
                    placed++;
                } else {
                    // The chunk went away since the snapshot: the rest of its edits wait for it, in order, and are
                    // written when it comes back. The whole rupture used to be planned there again from the ground
                    // half moved, and it moved twice: a column lifted twice over, the snow on it left in the air.
                    run.parked.add(ck);
                    PendingEdits.parkEdit(level, e);
                }
            }
            run.applied += placed;
            run.ticks++;
            if (run.ticks % 100 == 0) {
                com.jeladastudios.ftsgeology.util.Diagnostics.info("quake apply: {} placed, {} left, {} ticks",
                        run.applied, run.pending.size(), run.ticks);
            }
            run.shakeTicks--;
            boolean done = run.pending.isEmpty() && run.shakeTicks <= 0;
            if (done) {
                com.jeladastudios.ftsgeology.util.Diagnostics.info("quake finished: {} blocks over {} ticks, {} chunks left waiting",
                        run.applied, run.ticks, run.parked.size());
                com.jeladastudios.ftsgeology.util.Diagnostics.info("{}; {}; {}; {}; {}; {}", ShakingDamage.summary(),
                        FeltShaking.summary(), Liquefaction.summary(), Landslides.summary(), Collapse.summary(),
                        Structural.summary());
                settle(level, run, run.plan.edits());
            }
            return done;
        });
    }

    // === Ambient quakes =====================================================

    /**
     * The world's own quakes: each stretch of boundary breaks on its own clock, felt wherever a player is near
     * enough and heard by the seismographs further out; see {@link FaultClocks}.
     */
    private static void tickAmbient(TickEvent.ServerTickEvent event) {
        FaultClocks.tick(event.getServer());
    }

    // === Magnitude and depth ================================================

    /**
     * Magnitude from a truncated Gutenberg-Richter distribution (b = 1): each step up is about ten
     * times rarer. The bands follow the real order: subduction, collision, strike-slip, rift.
     */
    public static double rollMagnitude(FaultType type, double stress, RandomSource rng) {
        double lo, hi;
        switch (type) {
            case CONVERGENT_SUBDUCTION -> { lo = 6.5; hi = 9.2; }
            case CONVERGENT_COLLISION -> { lo = 6.0; hi = 8.0; }
            case TRANSFORM -> { lo = 5.2; hi = 7.5; }
            case DIVERGENT -> { lo = 4.5; hi = 7.0; }
            default -> { return 0.0; }
        }
        double span = hi - lo;
        // Inverse of the truncated Gutenberg-Richter distribution with b = 1.
        double u = rng.nextDouble();
        double m = lo - Math.log10(1.0 - u * (1.0 - Math.pow(10.0, -span)));
        // A locked, highly stressed fault has stored more to release, so it reaches higher within
        // its band - but the shape of the distribution stays the same.
        return Mth.clamp(m + stress * 0.6, lo, hi);
    }


    /**
     * How deep a quake breaks, in metres: in the crust ({@link #crustalDepthMetres}), or for some of the smaller ones
     * of a subduction zone in the slab under it, from sixty kilometres to a few hundred, and so the odd one under a
     * collision belt, as under the Hindu Kush.
     */
    public static double quakeDepthMetres(FaultType type, double magnitude, RandomSource rng) {
        if (magnitude < 7.5) {
            if (type == FaultType.CONVERGENT_COLLISION && rng.nextDouble() < 0.1) return (70 + 130 * rng.nextDouble()) * 1000.0;
            if (type == FaultType.CONVERGENT_SUBDUCTION && rng.nextDouble() < 0.3) return (60 + 400 * Math.pow(rng.nextDouble(), 1.6)) * 1000.0;
        }
        return crustalDepthMetres(type, rng);
    }

    /**
     * How deep a quake in the crust breaks, in metres. Crustal faults break between a few kilometres and the bottom of
     * the brittle crust, twenty or so. A subduction zone's great quakes are on its megathrust, ten to forty-five
     * kilometres down. An aftershock breaks here too: only a shallow main shock has a sequence.
     */
    static double crustalDepthMetres(FaultType type, RandomSource rng) {
        double km = switch (type) {
            case TRANSFORM -> 5 + 13 * rng.nextDouble();
            case DIVERGENT -> 3 + 9 * rng.nextDouble();
            case CONVERGENT_COLLISION -> 8 + 17 * rng.nextDouble();
            case CONVERGENT_SUBDUCTION -> 10 + 35 * rng.nextDouble();
            case INTERIOR -> 5 + 15 * rng.nextDouble();
        };
        return km * 1000.0;
    }

    /** What the news calls a quake with no rupture at this depth: under a thrust's belt, the slab is what broke, not the thrust. */
    private static String kindKey(FaultType type, double depthM) {
        boolean thrust = type == FaultType.CONVERGENT_SUBDUCTION || type == FaultType.CONVERGENT_COLLISION;
        return thrust && depthM > DEEPEST_RUPTURE ? "deep_slab" : type.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Told to everyone who will feel it and stands at a seismograph that records it (see {@code QuakeNews}), as soon as
     * that seismograph has read the first seconds of its P wave: the alert travels at the speed of light, the shaking
     * at the speed of the waves, so a player far out has seconds to spare. It was told the moment the rupture was set
     * off, ten seconds before the ground broke; no instrument knows of a quake before its waves come.
     */
    private static void announce(ServerLevel level, List<QuakePlanner.TracePoint> trace, BlockPos at, String kindKey,
                                 double magnitude, double depthMetres, boolean aftershock, long leaves) {
        // The magnitude is formatted here, not in the lang file: Minecraft's translation formatter
        // only understands %s, %d and positional %N$s, and throws on a %.1f.
        String m = String.format(Locale.ROOT, "%.1f", magnitude);
        Component kind = Component.translatable("quake.fts_geology.kind." + kindKey);
        Component msg = Component.translatable(aftershock ? "message.fts_geology.aftershock" : "message.fts_geology.earthquake",
                m, kind, DepthScale.format(depthMetres)).withStyle(ChatFormatting.RED);
        double radius = 260 + magnitude * 60;
        double r2 = radius * radius;
        java.util.Set<ServerPlayer> told = new java.util.HashSet<>(FeltShaking.within(level, trace, magnitude));
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(at.getX() + 0.5, p.getY(), at.getZ() + 0.5) <= r2) told.add(p);
        }
        for (ServerPlayer p : told) {
            // Its size and place only to whoever is at a seismograph that recorded it: the rest only feel it.
            long due = com.jeladastudios.ftsgeology.instrument.QuakeNews.informedAt(level, p, at.getX(), at.getZ(), magnitude,
                    depthMetres, leaves);
            if (due == Long.MAX_VALUE) continue;
            // Far out it says where: a great quake is felt thousands of blocks from where the ground broke.
            int dx = at.getX() - p.getBlockX(), dz = at.getZ() - p.getBlockZ();
            int d = (int) Math.round(Math.sqrt((double) dx * dx + (double) dz * dz));
            Component line = d < FAR ? msg : Component.translatable(
                    aftershock ? "message.fts_geology.aftershock_far" : "message.fts_geology.earthquake_far", m, kind, d,
                    Component.translatable("prospect.fts_geology.dir."
                            + com.jeladastudios.ftsgeology.instrument.Prospecting.bearingOf(dx, dz)),
                    DepthScale.format(depthMetres)).withStyle(ChatFormatting.RED);
            NEWS.add(new News(level.dimension(), p.getUUID(), line, due));
        }
    }

    /** Blocks from where the ground broke past which the alert says how far and which way. */
    private static final int FAR = 200;

    /** An alert for a player, due when the station they read has caught the quake. */
    private record News(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, java.util.UUID player,
                        Component line, long due) {}

    private static final List<News> NEWS = new java.util.ArrayList<>();

    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        NEWS.clear();
    }

    /**
     * The alerts that are due: over the hotbar for a few seconds unless the server wants them kept in chat; the P wave's
     * countdown follows.
     */
    private static void deliverNews(net.minecraft.server.MinecraftServer server) {
        if (NEWS.isEmpty()) return;
        NEWS.removeIf(n -> {
            ServerLevel level = server.getLevel(n.dimension());
            if (level == null) return true;
            if (level.getGameTime() < n.due()) return false;
            ServerPlayer p = server.getPlayerList().getPlayer(n.player());
            if (p != null) {
                if (GeyserConfig.QUAKE_CHAT.get()) p.sendSystemMessage(n.line());
                else p.displayClientMessage(n.line(), true);
            }
            return true;
        });
    }
}
