// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where and when the ground breaks: every stretch of plate boundary keeps its own clock.
 *
 * <p>A real fault is not a coin tossed near whoever is standing by it. Each stretch of it loads up as the plates
 * creep past each other and lets go when it can hold no more, then is quiet for a while, then more and more likely
 * to go again -- the renewal of a seismic cycle. So every 256 blocks of boundary here keeps the game time it last
 * broke, and the chance it breaks now grows with the time since: a Rayleigh renewal, quiet straight after a
 * rupture and "due" long after one, with a mean of {@code quakeRecurrenceDays} over the boundary's stress. A stretch
 * first seen gets a past drawn from that same cycle, so arriving somewhere does not set everything off at once.</p>
 *
 * <p>Sizes follow Gutenberg and Richter from magnitude 5 up to the boundary's largest: ten fives for every six, ten
 * sixes for every seven. The small ones are felt only near the fault and the great ones far out, so a player living
 * on a boundary feels one every two or three game days and one some thousand blocks off every ten or so, most of
 * them from far away -- which the old way, a quake only ever within a hundred and twenty-eight blocks of a player,
 * could never give.</p>
 *
 * <p>The stretches looked after are those within {@code quakeFeltRange} of a player and within
 * {@code seismographRange} of a seismograph. A quake a player feels is a quake as ever: warned of, felt, broken
 * along its fault (from 5.5 up, unless it is deep in the slab) with the parts nobody has loaded waiting for them; one
 * nobody feels is only filed for the seismographs, which read it off when they next look. A rupture resets the clocks
 * of the stretches it ran along; one deep in the slab runs along nothing, and resets only its own.</p>
 *
 * <p>What a rupture lets go of is passed on to the stretches just beyond its ends ({@code quakes.stressTransfer}):
 * their clocks are put forward by a share of their own cycle, the whole share next to the rupture's end and less
 * further out ({@code TimeTerms.stressPush}), and how far each has been put forward since it last broke is kept, for
 * the risk panel to show. An experiment's fixed quake ({@link #ruptured}) resets and passes on as a natural one does,
 * though the faults' own quakes stay held back in experiment mode.</p>
 *
 * <p>Time here is game time: ticks of the world's clock, 24000 to a game day. A clock does not run while the world is
 * not running.</p>
 */
public final class FaultClocks {

    private FaultClocks() {}

    /** Blocks of boundary one clock keeps. */
    static final int SEG = 256;
    /** The smallest quake a clock counts: from here up the sizes are Gutenberg-Richter's. */
    static final double SMALLEST = 5.0;
    /** Cells whose boundary is looked up in a tick, at most: a player arriving somewhere new costs a few seconds. */
    private static final int LOOKUPS_PER_TICK = 24;
    /** Seismographs remembered, at most. */
    private static final int MOST_STATIONS = 64;

    /** One stretch of boundary: its point on the line, its kind, how hard it is pushed and which way it runs. */
    record Segment(int x, int z, FaultType type, double stress, double strikeX, double strikeZ) {}

    /** Per dimension: cells looked up (null value: no boundary in it), and cells still to be looked up. */
    private static final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<Segment>> CELLS = new HashMap<>();
    private static final Map<ResourceKey<Level>, LongArrayFIFOQueue> TODO = new HashMap<>();
    private static final Map<ResourceKey<Level>, LongOpenHashSet> QUEUED = new HashMap<>();
    private static final Segment NONE = new Segment(0, 0, FaultType.INTERIOR, 0, 0, 0);
    private static int timer;
    private static long rolled, broke, felt, filed, loaded, small, smallFelt, lookups, lookupNanos;
    /** The smallest of the small quakes. */
    static final double SMALL_FROM = 2.5;

    /** The clocks and the stations of one dimension, kept with the world. */
    static final class Clocks extends SavedData {
        /** Cell to the game time its stretch last broke (possibly before the world began). */
        final Long2LongOpenHashMap last = new Long2LongOpenHashMap();
        /** Cell to the ticks its clock has been put forward by ruptures beside it since it last broke. */
        final Long2LongOpenHashMap pushed = new Long2LongOpenHashMap();
        final LongOpenHashSet stations = new LongOpenHashSet();

        static Clocks load(CompoundTag tag) {
            Clocks c = new Clocks();
            long[] k = tag.getLongArray("Cells"), t = tag.getLongArray("Last");
            for (int i = 0; i < Math.min(k.length, t.length); i++) c.last.put(k[i], t[i]);
            long[] pk = tag.getLongArray("PushCells"), pt = tag.getLongArray("Pushed");
            for (int i = 0; i < Math.min(pk.length, pt.length); i++) c.pushed.put(pk[i], pt[i]);
            for (long s : tag.getLongArray("Stations")) c.stations.add(s);
            return c;
        }

        /** The stretch in this cell broke now: its clock starts again, and what was passed on to it is spent. */
        void broke(long k, long now) {
            last.put(k, now);
            pushed.remove(k);
        }

        /** The stretch in this cell is brought on by {@code ticks}: its clock put forward, and the push kept. */
        void push(long k, long ticks) {
            if (ticks <= 0) return;
            last.put(k, last.get(k) - ticks);
            pushed.addTo(k, ticks);
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("Cells", last.keySet().toLongArray());
            long[] t = new long[last.size()];
            int i = 0;
            for (long k : last.keySet()) t[i++] = last.get(k);
            tag.putLongArray("Last", t);
            long[] pk = pushed.keySet().toLongArray();
            long[] pt = new long[pk.length];
            for (int j = 0; j < pk.length; j++) pt[j] = pushed.get(pk[j]);
            tag.putLongArray("PushCells", pk);
            tag.putLongArray("Pushed", pt);
            tag.putLongArray("Stations", stations.toLongArray());
            return tag;
        }
    }

    private static Clocks of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Clocks::load, Clocks::new, "fts_geology_fault_clocks");
    }

    /** A seismograph stands here: the boundary round it keeps its clocks while nobody is near. */
    public static void station(ServerLevel level, BlockPos pos) {
        Clocks c = of(level);
        if (c.stations.contains(pos.asLong()) || c.stations.size() >= MOST_STATIONS) return;
        c.stations.add(pos.asLong());
        c.setDirty();
    }

    /**
     * Where the stretch of boundary at a place is in its cycle: {game days since it last broke, its mean days between
     * breaks}, or null where no boundary runs through the place's cell. What a trench across a fault reads from its
     * broken layers, and a map of the seismic gaps shows. A stretch nobody has watched is given its past here as it would
     * be when first watched.
     */
    public static double[] cycle(ServerLevel level, int x, int z) {
        long k = cell(Math.floorDiv(x, SEG), Math.floorDiv(z, SEG));
        Long2ObjectOpenHashMap<Segment> cells = CELLS.computeIfAbsent(level.dimension(), d -> new Long2ObjectOpenHashMap<>());
        Segment s = cells.get(k);
        if (s == null) {
            s = segmentIn(level, ChunkPos.getX(k), ChunkPos.getZ(k));
            cells.put(k, s);
        }
        if (s == NONE) return null;
        Clocks clocks = of(level);
        long now = level.getGameTime();
        double mean = meanTicks(s);
        if (!clocks.last.containsKey(k)) {
            long age = (long) (mean * Math.sqrt(2.0 / Math.PI) * Math.abs(level.random.nextGaussian()));
            clocks.last.put(k, now - age);
            clocks.setDirty();
        }
        return new double[]{Math.max(0, now - clocks.last.get(k)) / 24000.0, mean / 24000.0};
    }

    public static void clear() {
        CELLS.clear();
        TODO.clear();
        QUEUED.clear();
        timer = 0;
        rolled = broke = felt = filed = loaded = small = smallFelt = lookups = lookupNanos = 0;
    }

    private static long cell(int cx, int cz) {
        return ChunkPos.asLong(cx, cz);
    }

    /**
     * Game ticks of a stretch's mean recurrence: sixteen times the configured days, over its stress. Shaking is felt as
     * far as a real quake's is (see FeltShaking): a magnitude 5 seventy kilometres off, where it used to be ten. At the
     * old pace every boundary within reach was felt breaking ten times an hour, and did damage every day or two.
     */
    private static double meanTicks(Segment s) {
        return GeyserConfig.QUAKE_RECURRENCE_DAYS.get() * RECURRENCE * 24000.0 / scaled(LARGE_EXPONENT) / Math.max(0.15, s.stress());
    }

    /** How much less often the stretches break, and have their small quakes, than the config's numbers say. */
    private static final double RECURRENCE = 16.0, SMALL_SHARE = 0.025;

    /**
     * How a stretch's rates go with the world's scale, against the twenty-five metres a block they were set at. A
     * stretch of 256 blocks is less fault where a block is less, and shaking reaches more blocks: with the published
     * intensity equation and the tall world's own ten metres, a player on a boundary felt eleven small quakes an hour
     * where they had felt one, and damaging shaking came half again as often. Measured on a player on a straight, fully
     * stressed boundary (round 179): with a fifth of the small ones at twenty-five metres and these exponents, 1.6
     * quakes an hour are felt there at ten metres and 1.9 at twenty-five (1.8 before), and Mercalli VI comes every 35
     * and 49 game days (37 before).
     */
    private static double scaled(double exponent) {
        return Math.pow(com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal() / 25.0, exponent);
    }

    private static final double LARGE_EXPONENT = 0.55, SMALL_EXPONENT = 0.75;

    // === Every tick ==========================================================

    public static void tick(MinecraftServer server) {
        if (!GeyserConfig.QUAKES_ENABLED.get()) return;
        int interval = GeyserConfig.QUAKE_AMBIENT_INTERVAL.get();
        if (interval <= 0) return;
        ServerLevel level = server.overworld();
        lookUp(level);
        if (++timer < interval) return;
        timer = 0;
        // Held back for a lesson, or for an experiment (experimentMode): no stretch is rolled, and what might have broken
        // meanwhile is not made up after.
        if (NaturalHazards.held() || Experiments.mode()) return;
        roll(level, interval);
    }

    /** Finds the boundary in a few of the cells waiting to be looked at. */
    private static void lookUp(ServerLevel level) {
        LongArrayFIFOQueue todo = TODO.get(level.dimension());
        if (todo == null || todo.isEmpty()) return;
        Long2ObjectOpenHashMap<Segment> cells = CELLS.computeIfAbsent(level.dimension(), k -> new Long2ObjectOpenHashMap<>());
        LongOpenHashSet queued = QUEUED.get(level.dimension());
        long t0 = System.nanoTime();
        for (int n = 0; n < LOOKUPS_PER_TICK && !todo.isEmpty(); n++) {
            long k = todo.dequeueLong();
            queued.remove(k);
            cells.put(k, segmentIn(level, ChunkPos.getX(k), ChunkPos.getZ(k)));
            lookups++;
        }
        lookupNanos += System.nanoTime() - t0;
    }

    /**
     * The stretch of boundary a cell holds: the point on the line nearest the cell's middle, if that point is inside
     * the cell. Every stretch of a line through the world falls in one cell or another.
     *
     * <p>The line as the ground shows it ({@code ShownBoundary}, round 363): its point straight across from the
     * middle and its direction as it lies in the world, a named mountain's fault only on the mountain's own ground.
     * That costs five plate readings where one did, so a cell whose middle is plainly far from any line is let go on
     * one: the line as it lies is never nearer than a quarter of the plates' own distance ({@code ShownBoundary}
     * takes no slope below a quarter).</p>
     */
    static Segment segmentIn(ServerLevel level, int cx, int cz) {
        int x0 = cx * SEG, z0 = cz * SEG, mx = x0 + SEG / 2, mz = z0 + SEG / 2;
        if (!(com.jeladastudios.ftsgeology.tectonics.ShownBoundary.plates(level, mx, mz).faultDistance() < 4.0 * SEG)) return NONE;
        com.jeladastudios.ftsgeology.tectonics.ShownBoundary.Reading s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.at(level, mx, mz);
        double d = s.distance();
        if (!(d < SEG)) return NONE;
        int px = (int) Math.round(mx + s.normalX() * d), pz = (int) Math.round(mz + s.normalZ() * d);
        if (px < x0 || px >= x0 + SEG || pz < z0 || pz >= z0 + SEG) return NONE;
        com.jeladastudios.ftsgeology.tectonics.ShownBoundary.Reading on = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.at(level, px, pz);
        if (on.sample().faultType() == FaultType.INTERIOR) return NONE;
        return new Segment(px, pz, on.sample().faultType(), on.sample().stress(), on.strikeX(), on.strikeZ());
    }

    /** The cells within {@code reach} blocks of a point, looked up already or queued for it. */
    private static void around(ServerLevel level, int x, int z, int reach, LongOpenHashSet into) {
        Long2ObjectOpenHashMap<Segment> cells = CELLS.computeIfAbsent(level.dimension(), k -> new Long2ObjectOpenHashMap<>());
        LongArrayFIFOQueue todo = TODO.computeIfAbsent(level.dimension(), k -> new LongArrayFIFOQueue());
        LongOpenHashSet queued = QUEUED.computeIfAbsent(level.dimension(), k -> new LongOpenHashSet());
        int r = reach / SEG + 1, ccx = Math.floorDiv(x, SEG), ccz = Math.floorDiv(z, SEG);
        long r2 = (long) (reach + SEG) * (reach + SEG);
        for (int cx = ccx - r; cx <= ccx + r; cx++) {
            for (int cz = ccz - r; cz <= ccz + r; cz++) {
                long dx = cx * (long) SEG + SEG / 2 - x, dz = cz * (long) SEG + SEG / 2 - z;
                if (dx * dx + dz * dz > r2) continue;
                long k = cell(cx, cz);
                if (cells.containsKey(k)) {
                    into.add(k);
                } else if (queued.add(k)) {
                    todo.enqueue(k);
                }
            }
        }
    }

    /** Runs every stretch in reach on through {@code ticks} of its cycle, and breaks those whose time it is. */
    private static void roll(ServerLevel level, int ticks) {
        List<ServerPlayer> players = level.players();
        Clocks clocks = of(level);
        LongOpenHashSet near = new LongOpenHashSet();
        int feltReach = GeyserConfig.QUAKE_FELT_RANGE.get();
        for (ServerPlayer p : players) around(level, p.getBlockX(), p.getBlockZ(), feltReach, near);
        int hear = GeyserConfig.SEISMOGRAPH_RANGE.get();
        LongOpenHashSet gone = new LongOpenHashSet();
        for (long st : clocks.stations) {
            BlockPos at = BlockPos.of(st);
            // A station known to be gone is let go; one in a chunk nobody has loaded is taken as still there.
            if (com.jeladastudios.ftsgeology.util.Loaded.at(level, at)
                    && !(level.getBlockEntity(at) instanceof com.jeladastudios.ftsgeology.blockentity.SeismographBlockEntity)) {
                gone.add(st);
                continue;
            }
            around(level, at.getX(), at.getZ(), Math.min(hear, 4096), near);
        }
        if (!gone.isEmpty()) {
            clocks.stations.removeAll(gone);
            clocks.setDirty();
        }
        if (near.isEmpty()) return;
        Long2ObjectOpenHashMap<Segment> cells = CELLS.get(level.dimension());
        long now = level.getGameTime();
        List<Segment> due = new ArrayList<>();
        for (long k : near) {
            Segment s = cells.get(k);
            if (s == null || s == NONE) continue;
            double mean = meanTicks(s);
            if (!clocks.last.containsKey(k)) {
                // First seen: somewhere in its cycle, as a stretch of boundary nobody has watched would be.
                long age = (long) (mean * Math.sqrt(2.0 / Math.PI) * Math.abs(level.random.nextGaussian()));
                clocks.last.put(k, now - age);
                clocks.setDirty();
            }
            rolled++;
            if (level.random.nextDouble() < breakChance(now - clocks.last.get(k), mean, ticks)) due.add(s);
        }
        for (Segment s : due) breakAt(level, clocks, s, players);
        if (GeyserConfig.SMALL_QUAKES.get()) smallQuakes(level, near, cells, ticks, players);
    }

    /**
     * Rayleigh renewal with this mean: the chance a stretch goes in the next ticks, given it has held this long. Only
     * held that long by the odds up to {@link #OVERDUE} means, which seven in a thousand of watched stretches get past:
     * one nobody came near for years is no more ready to go than that, or coming back sets the whole boundary off.
     */
    static double breakChance(double held, double mean, int ticks) {
        return com.jeladastudios.ftsgeology.quake.risk.TimeTerms.chanceWithin(held, mean, ticks, OVERDUE);
    }

    /** How many means a stretch counts as having held at most, however long it has. */
    static final double OVERDUE = 2.5;

    /**
     * The small quakes between the large ones, 2.5 to 5: each stretch has them at its own rate by its stress, sizes by
     * Gutenberg-Richter (most of them small), anywhere along it. Nothing breaks; one a player feels, if only faintly,
     * is felt and recorded, and the rest only recorded for the seismographs.
     */
    private static void smallQuakes(ServerLevel level, LongOpenHashSet near, Long2ObjectOpenHashMap<Segment> cells, int ticks,
                                    List<ServerPlayer> players) {
        double rate = GeyserConfig.SMALL_QUAKE_RATE.get() * SMALL_SHARE * scaled(SMALL_EXPONENT) * ticks / 24000.0;
        if (rate <= 0) return;
        for (long k : near) {
            Segment s = cells.get(k);
            if (s == null || s == NONE) continue;
            // How many in this roll, Poisson: nearly always none, now and then one.
            double none = Math.exp(-rate * Math.max(0.15, s.stress()));
            double draw = level.random.nextDouble();
            while (draw > none) {
                smallQuake(level, s, players);
                draw *= level.random.nextDouble();
            }
        }
    }

    private static void smallQuake(ServerLevel level, Segment s, List<ServerPlayer> players) {
        double m = SMALL_FROM - Math.log10(1.0 - level.random.nextDouble() * (1.0 - Math.pow(10.0, -(SMALLEST - SMALL_FROM))));
        double along = (level.random.nextDouble() - 0.5) * SEG;
        int x = (int) Math.round(s.x() + s.strikeX() * along), z = (int) Math.round(s.z() + s.strikeZ() * along);
        double floor = FeltShaking.floor(), nearest = Double.MAX_VALUE;
        double depthM = Earthquake.quakeDepthMetres(s.type(), m, level.random);
        boolean anyone = false;
        for (ServerPlayer p : players) {
            double d = Math.hypot(p.getX() - x, p.getZ() - z);
            nearest = Math.min(nearest, d);
            if (FeltShaking.intensity(m, d, depthM) >= floor) anyone = true;
        }
        int y = com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)
                ? com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, x, z) : level.getSeaLevel();
        if (y == Integer.MIN_VALUE) y = level.getSeaLevel();
        BlockPos epi = new BlockPos(x, y, z);
        small++;
        if (anyone) {
            smallFelt++;
            Earthquake.tremor(level, epi, s.type(), m, s.strikeX(), s.strikeZ(), false, depthM);
        } else {
            com.jeladastudios.ftsgeology.instrument.SeismicNetwork.record(level, epi, s.type(), m, depthM);
        }
        com.jeladastudios.ftsgeology.util.Diagnostics.info("small quake: M{} {} at {} {}, {} blocks from the nearest player: {}",
                String.format(Locale.ROOT, "%.1f", m), s.type(), x, z, nearest == Double.MAX_VALUE ? "-" : String.valueOf((int) nearest),
                anyone ? "felt" : "filed for the seismographs");
    }

    /** One stretch lets go. */
    private static void breakAt(ServerLevel level, Clocks clocks, Segment s, List<ServerPlayer> players) {
        double m = magnitude(s.type(), level.random);
        double depthM = Earthquake.quakeDepthMetres(s.type(), m, level.random);
        boolean inSlab = depthM > Earthquake.DEEPEST_RUPTURE;
        long now = level.getGameTime();
        broke++;
        if (!inSlab) ranAlong(level, clocks, s, m, now);
        clocks.broke(cell(Math.floorDiv(s.x(), SEG), Math.floorDiv(s.z(), SEG)), now);
        clocks.setDirty();

        // Felt by anyone? Then it is a quake as any; otherwise only the seismographs hear of it.
        boolean anyone = false, faintly = false;
        double nearest = Double.MAX_VALUE;
        double range = FeltShaking.feltRange(m);
        // From the rupture, which runs along the fault both ways as far as a quake this size breaks.
        double reach = Math.min(8000.0, 0.5 * Math.pow(10.0, 0.69 * m - 3.22) * 1000.0
                / com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal());
        double sn = Math.hypot(s.strikeX(), s.strikeZ());
        for (ServerPlayer p : players) {
            double dx = p.getX() - s.x(), dz = p.getZ() - s.z();
            if (sn > 1e-6) {
                double along = Mth.clamp((dx * s.strikeX() + dz * s.strikeZ()) / sn, -reach, reach);
                dx -= along * s.strikeX() / sn;
                dz -= along * s.strikeZ() / sn;
            }
            double d = Math.sqrt(dx * dx + dz * dz);
            nearest = Math.min(nearest, d);
            if (d > range) continue;
            double i = FeltShaking.intensity(m, d);
            if (i >= FeltShaking.FELT) anyone = true;
            else if (i >= FeltShaking.floor()) faintly = true;
        }
        int y = com.jeladastudios.ftsgeology.util.Loaded.at(level, s.x(), s.z())
                ? com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, s.x(), s.z()) : level.getSeaLevel();
        if (y == Integer.MIN_VALUE) y = level.getSeaLevel();
        BlockPos epi = new BlockPos(s.x(), y, s.z());
        if (anyone) {
            felt++;
            if (m >= Aftershocks.RUPTURE_MIN) {
                // A great earthquake may be announced minutes before by a smaller one on the same spot.
                if (inSlab || !Aftershocks.foreshock(level, epi, s.type(), m, s.strikeX(), s.strikeZ())) {
                    Earthquake.natural(level, epi, s.type(), m, s.strikeX(), s.strikeZ(), depthM, false);
                }
            } else {
                Earthquake.tremor(level, epi, s.type(), m, s.strikeX(), s.strikeZ(), false, depthM);
            }
        } else if (faintly) {
            // Far off: only a faint tremor where anyone is, and the instruments' record; its ground waits unbroken.
            felt++;
            Earthquake.tremor(level, epi, s.type(), m, s.strikeX(), s.strikeZ(), false, depthM);
        } else {
            filed++;
            com.jeladastudios.ftsgeology.instrument.SeismicNetwork.record(level, epi, s.type(), m, depthM);
        }
        com.jeladastudios.ftsgeology.util.Diagnostics.info("fault clock: M{} {} at {} {}, {} deep, {} blocks from the nearest player: {}",
                String.format(Locale.ROOT, "%.1f", m), s.type(), s.x(), s.z(), com.jeladastudios.ftsgeology.tectonics.DepthScale.format(depthM),
                nearest == Double.MAX_VALUE ? "-" : String.valueOf((int) nearest), anyone ? "felt" : faintly ? "felt faintly" : "filed for the seismographs");
    }

    /** A rupture runs along the fault both ways: the stretches it crossed have let go too. */
    private static void ranAlong(ServerLevel level, Clocks clocks, Segment s, double m, long now) {
        int half = QuakePlanner.ruptureLengthBlocks(m) / 2;
        Long2ObjectOpenHashMap<Segment> cells = CELLS.get(level.dimension());
        int r = half / SEG + 1, ccx = Math.floorDiv(s.x(), SEG), ccz = Math.floorDiv(s.z(), SEG);
        for (int cx = ccx - r; cx <= ccx + r; cx++) {
            for (int cz = ccz - r; cz <= ccz + r; cz++) {
                long k = cell(cx, cz);
                Segment o = cells.get(k);
                if (o == null || o == NONE || o.type() != s.type()) continue;
                double d2 = Mth.square((double) o.x() - s.x()) + Mth.square((double) o.z() - s.z());
                if (d2 > Mth.square((double) half + SEG / 2)) continue;
                clocks.broke(k, now);
            }
        }
        // What the rupture let go of is passed on to the stretches just beyond its ends: they are loaded the more, and
        // brought nearer their own breaking, as each great quake on the North Anatolian Fault from 1939 to 1999 brought on
        // the next one west of it. Each by up to stressTransferShare of its cycle (a third), the more the nearer, out to
        // stressTransferReach stretches (two) past the stretches the rupture reset.
        if (!GeyserConfig.STRESS_TRANSFER.get()) return;
        int reach = GeyserConfig.STRESS_TRANSFER_REACH.get();
        double share = GeyserConfig.STRESS_TRANSFER_SHARE.get();
        int beyond = r + reach;
        for (int cx = ccx - beyond; cx <= ccx + beyond; cx++) {
            for (int cz = ccz - beyond; cz <= ccz + beyond; cz++) {
                long k = cell(cx, cz);
                Segment o = cells.get(k);
                if (o == null || o == NONE || o.type() != s.type() || !clocks.last.containsKey(k)) continue;
                double d = Math.sqrt(Mth.square((double) o.x() - s.x()) + Mth.square((double) o.z() - s.z()));
                if (d <= half + SEG / 2.0) continue;
                double push = com.jeladastudios.ftsgeology.quake.risk.TimeTerms.stressPush(d - half - SEG / 2.0, reach, share,
                        meanTicks(o), SEG);
                if (!(push > 0)) continue;
                clocks.push(k, (long) push);
                loaded++;
            }
        }
    }

    // === Experiments and the risk panel ======================================

    /** The stretch of boundary in a cell, looked up now if it has not been. Server thread. */
    private static Segment segmentAt(ServerLevel level, long k) {
        Long2ObjectOpenHashMap<Segment> cells = CELLS.computeIfAbsent(level.dimension(), d -> new Long2ObjectOpenHashMap<>());
        Segment s = cells.get(k);
        if (s == null) {
            s = segmentIn(level, ChunkPos.getX(k), ChunkPos.getZ(k));
            cells.put(k, s);
        }
        return s;
    }

    /** A stretch nobody has watched is given its past, as it would be when first watched. */
    private static void ensureClock(ServerLevel level, Clocks clocks, long k, Segment s) {
        if (clocks.last.containsKey(k)) return;
        double mean = meanTicks(s);
        long age = (long) (mean * Math.sqrt(2.0 / Math.PI) * Math.abs(level.random.nextGaussian()));
        clocks.last.put(k, level.getGameTime() - age);
        clocks.setDirty();
    }

    /**
     * An experiment's fixed quake broke the ground along {@code trace} ({@code Earthquake.fixed}): the stretches of
     * boundary within half a stretch of the trace have let go and their clocks start again (of whatever kind: the
     * experiment chooses the quake's kind, and may choose another than the boundary's), and what they let
     * go of is passed on to the stretches just beyond the trace's two ends ({@code quakes.stressTransfer}), each by
     * {@code TimeTerms.stressPush} of its own cycle from its distance past the end. A stretch beside the trace but not
     * beyond an end is left as it is. The cells round the trace and its ends are looked up here if nobody has looked at
     * them yet (in experiment mode nobody rolls the clocks), once each: some dozens of plate readings for a large quake,
     * once. The faults' own quakes stay held back; only the clocks move. Overworld only, where the clocks run.
     */
    public static void ruptured(ServerLevel level, List<QuakePlanner.TracePoint> trace, FaultType type) {
        if (trace.isEmpty() || type == FaultType.INTERIOR || !level.dimension().equals(Level.OVERWORLD)) return;
        Clocks clocks = of(level);
        long now = level.getGameTime();
        LongOpenHashSet near = new LongOpenHashSet();
        for (QuakePlanner.TracePoint t : trace) {
            int cx = Math.floorDiv(t.x(), SEG), cz = Math.floorDiv(t.z(), SEG);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) near.add(cell(cx + dx, cz + dz));
            }
        }
        LongOpenHashSet broken = new LongOpenHashSet();
        for (long k : near) {
            Segment o = segmentAt(level, k);
            if (o == NONE) continue;
            if (RuptureLine.distance(trace, o.x(), o.z()) > SEG / 2.0) continue;
            clocks.broke(k, now);
            broken.add(k);
        }
        int moved = 0;
        if (GeyserConfig.STRESS_TRANSFER.get()) {
            int reach = GeyserConfig.STRESS_TRANSFER_REACH.get();
            double share = GeyserConfig.STRESS_TRANSFER_SHARE.get();
            QuakePlanner.TracePoint first = trace.get(0), end = trace.get(trace.size() - 1);
            Long2LongOpenHashMap push = new Long2LongOpenHashMap();
            beyondEnd(level, first, end, -1, reach, share, broken, push);
            beyondEnd(level, end, first, 1, reach, share, broken, push);
            for (long k : push.keySet()) {
                Segment o = segmentAt(level, k);
                ensureClock(level, clocks, k, o);
                clocks.push(k, push.get(k));
                moved++;
                loaded++;
            }
        }
        clocks.setDirty();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("fault clocks: a fixed quake reset {} stretches and brought on {} beyond its ends",
                broken.size(), moved);
    }

    /**
     * The stretches beyond one end of a rupture, and how far each is brought on (into {@code out}, the larger where two
     * ends reach one stretch). Outward is from the other end to this one; where the two are one point, along the strike
     * ({@code sign} picks the way).
     */
    private static void beyondEnd(ServerLevel level, QuakePlanner.TracePoint end, QuakePlanner.TracePoint other, int sign,
                                  int reach, double share, LongOpenHashSet broken, Long2LongOpenHashMap out) {
        if (reach <= 0 || !(share > 0)) return;
        double ux = end.x() - other.x(), uz = end.z() - other.z();
        double n = Math.hypot(ux, uz);
        if (n < 1.0) {
            ux = sign * end.strikeX();
            uz = sign * end.strikeZ();
            n = Math.hypot(ux, uz);
        }
        if (n < 1e-6) return;
        ux /= n;
        uz /= n;
        int r = reach + 1, ecx = Math.floorDiv(end.x(), SEG), ecz = Math.floorDiv(end.z(), SEG);
        for (int cx = ecx - r; cx <= ecx + r; cx++) {
            for (int cz = ecz - r; cz <= ecz + r; cz++) {
                long k = cell(cx, cz);
                if (broken.contains(k)) continue;
                // A cell whose middle lies well behind the end cannot hold a stretch beyond it: not looked up.
                double mx = cx * (double) SEG + SEG / 2.0 - end.x(), mz = cz * (double) SEG + SEG / 2.0 - end.z();
                if (mx * ux + mz * uz < -SEG) continue;
                Segment o = segmentAt(level, k);
                if (o == NONE) continue;
                double ox = o.x() - end.x(), oz = o.z() - end.z();
                if (ox * ux + oz * uz <= 0) continue;
                double beyond = Math.max(0.0, Math.hypot(ox, oz) - SEG / 2.0);
                long ticks = (long) com.jeladastudios.ftsgeology.quake.risk.TimeTerms.stressPush(beyond, reach, share, meanTicks(o), SEG);
                if (ticks > out.get(k)) out.put(k, ticks);
            }
        }
    }

    /**
     * The stretch of boundary nearest a place, for the risk panel and {@code /geology risk}: where it is, how far, and
     * where it is in its cycle, in game days.
     *
     * @param x          the stretch's point on the boundary
     * @param z          the stretch's point on the boundary
     * @param distance   blocks from the place to that point
     * @param heldDays   game days since it last broke (counting what ruptures beside it have brought it on)
     * @param meanDays   its mean game days between breaks
     * @param pushedDays game days its clock has been put forward by ruptures beside it since it last broke
     */
    public record Nearest(int x, int z, double distance, double heldDays, double meanDays, double pushedDays) {}

    /** How many rings of cells round a place {@link #nearest} looks through at most: a thousand blocks and more. */
    private static final int NEAREST_RINGS = 4;

    /**
     * The nearest stretch of boundary within {@link #NEAREST_RINGS} cells of a place, or null where there is none (or
     * outside the overworld). Looked through ring by ring outwards, and no further once one is found nearer than the
     * next ring could hold; a cell nobody has looked at is looked up now, once (it is kept), so a first reading in new
     * country costs some plate readings and the next ones nearly nothing. A stretch nobody has watched is given its past
     * here, as {@link #cycle} gives it. Server thread.
     */
    public static Nearest nearest(ServerLevel level, int x, int z) {
        if (!level.dimension().equals(Level.OVERWORLD)) return null;
        int ccx = Math.floorDiv(x, SEG), ccz = Math.floorDiv(z, SEG);
        long best = 0;
        Segment bs = null;
        double bd = Double.MAX_VALUE;
        for (int r = 0; r <= NEAREST_RINGS; r++) {
            for (int cx = ccx - r; cx <= ccx + r; cx++) {
                for (int cz = ccz - r; cz <= ccz + r; cz++) {
                    if (Math.max(Math.abs(cx - ccx), Math.abs(cz - ccz)) != r) continue;
                    long k = cell(cx, cz);
                    Segment s = segmentAt(level, k);
                    if (s == NONE) continue;
                    double d = Math.hypot((double) s.x() - x, (double) s.z() - z);
                    if (d < bd) {
                        bd = d;
                        bs = s;
                        best = k;
                    }
                }
            }
            // Every point of a cell in the next ring is at least r cells away.
            if (bs != null && bd <= (double) r * SEG) break;
        }
        if (bs == null) return null;
        Clocks clocks = of(level);
        ensureClock(level, clocks, best, bs);
        double day = com.jeladastudios.ftsgeology.quake.risk.TimeTerms.TICKS_PER_DAY;
        return new Nearest(bs.x(), bs.z(), bd, Math.max(0, level.getGameTime() - clocks.last.get(best)) / day,
                meanTicks(bs) / day, clocks.pushed.get(best) / day);
    }

    /**
     * The chance a stretch that has held {@code heldDays} of a mean cycle of {@code meanDays} breaks within the next
     * {@code days}, by the clocks' own Rayleigh renewal (held capped at {@link #OVERDUE} means). Game days throughout.
     */
    public static double chanceWithinDays(double heldDays, double meanDays, double days) {
        return com.jeladastudios.ftsgeology.quake.risk.TimeTerms.chanceWithin(heldDays, meanDays, days, OVERDUE);
    }

    /** The largest a boundary of this kind breaks in. */
    static double largest(FaultType type) {
        return switch (type) {
            case CONVERGENT_SUBDUCTION -> 9.2;
            case CONVERGENT_COLLISION -> 8.0;
            case TRANSFORM -> 7.5;
            case DIVERGENT -> 7.0;
            case INTERIOR -> SMALLEST;
        };
    }

    /** Gutenberg-Richter with b = 1 from {@link #SMALLEST} to the boundary's largest. */
    static double magnitude(FaultType type, net.minecraft.util.RandomSource rng) {
        double span = largest(type) - SMALLEST;
        return SMALLEST - Math.log10(1.0 - rng.nextDouble() * (1.0 - Math.pow(10.0, -span)));
    }

    public static long rolled() {
        return rolled;
    }

    public static String summary() {
        int cells = 0, segments = 0;
        for (Long2ObjectOpenHashMap<Segment> m : CELLS.values()) {
            cells += m.size();
            for (Segment s : m.values()) if (s != NONE) segments++;
        }
        return String.format(Locale.ROOT, "fault clocks: %d cells looked up (%d in the ticks, %.1f ms, %.3f ms a cell), %d stretches of boundary, %d rolls, %d broke (%d felt, %d filed), %d stretches beyond them loaded, %d small quakes (%d felt)",
                cells, lookups, lookupNanos / 1e6, lookups == 0 ? 0.0 : lookupNanos / 1e6 / lookups, segments, rolled, broke,
                felt, filed, loaded, small, smallFelt);
    }
}
