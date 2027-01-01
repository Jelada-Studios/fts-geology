// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.dh.QuakeFarView;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.IslandAgainPacket;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.IslandLava;
import com.jeladastudios.ftsgeology.volcano.VolcanoUnrest;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * An island that wakes again (round 423): what its birth began goes on, now and then, for as long as the island lasts.
 * {@link AgainRule} says when each eruption comes and what it brings; here it is laid.
 *
 * <ol>
 *   <li><b>The warning</b>: small quakes and more and more steam, a few minutes. Lava of the birth that is not cold yet is
 *       waited for.</li>
 *   <li><b>The cinders</b>: blasts at the vent, and a heap grows round it, column by column from the ground as it lies.</li>
 *   <li><b>The lava</b>, in a few pulses, by the model the birth's lava goes by: it rises in the pit at the heap's top and
 *       runs out through the breach in its rim (round 428). Where it comes to
 *       the sea it builds the delta on ({@link IslandDelta}).</li>
 *   <li><b>The cooling</b>, as after the birth; then the waves take up their work, on the new coast from its own first day
 *       ({@link IslandAge#grown}).</li>
 * </ol>
 *
 * <p>Like the birth it goes on only while someone is near enough to see it. It opens nowhere a player has built, nor
 * uphill of it, and by itself it does not wake at all under somebody's bed.</p>
 */
final class IslandAgain {

    /** Where an eruption stands. The packet sends the number. */
    enum Phase { NONE, WARNING, CINDERS, LAVA, COOLING }

    /** One place this eruption breaks out at, in its order, and the way its lava goes, radians. */
    private record Place(int vent, int x, int z, double way) {}

    /** What stands in an eruption's way. */
    enum Why { FINE, UNLOADED, BUILT, ROOM }

    /** How near a vent something built may stand, blocks; how far round the island a bed keeps it from waking by itself. */
    private static final double NEAR = 34, HOME = 48;
    /** Columns of ground read a tick before a heap is laid; how many ticks one round over a heap takes; rounds to make up what lags. */
    private static final int READ = 900, ROUND = 50, ROUNDS_MOST = 6;
    /** After the last pulse the lava runs out for so long at the least and at the most, and a pulse that lags is waited for so long, ticks. */
    private static final int AFTER = 1800, SPENT = 14000, LATE = 9000;
    /** The lava of one place goes cold over so many ticks when the next place opens. */
    private static final int HANDED = 3000;
    /** So many pulses more at the most, where the lava made less land than it was to. */
    private static final int ADDED = 3;
    /** The part of the pit's half width the lava wells up over, and the least, blocks. */
    private static final double WELLS = 0.8, WELLS_LEAST = 2.3;

    private final SeaIsland island;
    Phase phase = Phase.NONE;
    /** Eruptions over; the days on which the last thing ended, below nothing: not set yet. */
    int count;
    private double since = -1;
    /** The heaps it has laid, the last one perhaps not finished; and the years of the island each was laid in. */
    private final List<AgainRule.Cone> cones = new ArrayList<>();
    private final DoubleArrayList laidIn = new DoubleArrayList();
    private List<Place> places = List.of();
    private int at;
    /** Ticks in the phase at the island's own pace; whether the heap of this place has been worked out. */
    private double clock;
    private boolean solved;
    /** The lava: pulses begun, and the clock's times at which the one running ends and the next may begin. */
    private int pulse, refused;
    private double ends, next;
    /** The year it woke in, the columns of lava land there were then and how many more it is to make; pulses added to reach that. */
    private double woke = -1;
    private int had, wanted, added;
    /** The length of the added pulse that runs or comes next, and what all pulses so far lasted, game minutes. */
    private double extra, minutes;

    // Not kept over a restart.
    private boolean poured;
    private short[] ground;
    private AgainRule.Solver solver;
    private int read, turn, rounds, gained;
    private int[] columns;
    private AgainRule.Pulse[] pulses;
    private int[] mouths;
    private double arrived = -1;

    IslandAgain(SeaIsland island) {
        this.island = island;
    }

    boolean active() {
        return phase != Phase.NONE;
    }

    CompoundTag save() {
        CompoundTag c = new CompoundTag();
        c.putInt("count", count);
        c.putDouble("since", since);
        ListTag l = new ListTag();
        for (int i = 0; i < cones.size(); i++) {
            AgainRule.Cone k = cones.get(i);
            CompoundTag t = new CompoundTag();
            t.putInt("x", k.x());
            t.putInt("z", k.z());
            t.putDouble("ground", k.ground());
            t.putDouble("crest", k.crest());
            t.putBoolean("crater", k.crater());
            t.putInt("salt", k.salt());
            if (!Double.isNaN(k.way())) t.putDouble("way", k.way());
            t.putDouble("year", laidIn.getDouble(i));
            l.add(t);
        }
        c.put("cones", l);
        c.putString("phase", phase.name());
        if (!active()) return c;
        ListTag p = new ListTag();
        for (Place q : places) {
            CompoundTag t = new CompoundTag();
            t.putInt("vent", q.vent);
            t.putInt("x", q.x);
            t.putInt("z", q.z);
            t.putDouble("way", q.way);
            p.add(t);
        }
        c.put("places", p);
        c.putInt("at", at);
        c.putDouble("clock", clock);
        c.putBoolean("solved", solved);
        c.putInt("pulse", pulse);
        c.putDouble("ends", ends);
        c.putDouble("next", next);
        c.putDouble("woke", woke);
        c.putInt("had", had);
        c.putInt("wanted", wanted);
        c.putInt("added", added);
        c.putDouble("extra", extra);
        c.putDouble("minutes", minutes);
        return c;
    }

    /** An island of an earlier version has nothing of this: it joins in with its first rest before it. */
    void load(CompoundTag c) {
        count = c.getInt("count");
        since = c.contains("since") ? c.getDouble("since") : -1;
        for (Tag t : c.getList("cones", Tag.TAG_COMPOUND)) {
            CompoundTag k = (CompoundTag) t;
            cones.add(new AgainRule.Cone(k.getInt("x"), k.getInt("z"), k.getDouble("ground"), k.getDouble("crest"), k.getBoolean("crater"), k.getInt("salt"),
                    k.contains("way") ? k.getDouble("way") : Double.NaN));
            laidIn.add(k.getDouble("year"));
        }
        for (Phase p : Phase.values()) if (p.name().equals(c.getString("phase"))) phase = p;
        List<Place> l = new ArrayList<>();
        for (Tag t : c.getList("places", Tag.TAG_COMPOUND)) {
            CompoundTag p = (CompoundTag) t;
            l.add(new Place(p.getInt("vent"), p.getInt("x"), p.getInt("z"), p.getDouble("way")));
        }
        places = l;
        at = c.getInt("at");
        clock = c.getDouble("clock");
        solved = c.getBoolean("solved");
        pulse = c.getInt("pulse");
        ends = c.getDouble("ends");
        next = c.getDouble("next");
        woke = c.contains("woke") ? c.getDouble("woke") : -1;
        had = c.getInt("had");
        wanted = c.getInt("wanted");
        added = c.getInt("added");
        extra = c.getDouble("extra");
        minutes = c.getDouble("minutes");
        // One whose places were lost cannot go on: it is over.
        if (active() && at >= places.size()) phase = Phase.COOLING;
    }

    private AgainRule.Event event() {
        return AgainRule.event(island.plan.seed(), count);
    }

    // ------------------------------------------------------------------ when

    /** Whether islands wake by themselves in this world: as islands are born by themselves in it, and volcanoes erupt at all. */
    static boolean byThemselves() {
        return GeyserConfig.SEA_ISLANDS.get() && GeyserConfig.VOLCANO_ERUPTIONS.get()
                && GeyserConfig.SEA_ISLAND_AGAIN_DAYS.get() > 0;
    }

    /** Days until the next one by itself; below nothing where none is to come. */
    double daysLeft() {
        if (island.fate != IslandClock.Fate.ISLE || !byThemselves() || since < 0) return -1;
        return Math.max(0, since + GeyserConfig.SEA_ISLAND_AGAIN_DAYS.get() * event().gap() - island.days);
    }

    /** Asked now and then while someone is by and the island sleeps: wakes it when its time has come. */
    void maybe(ServerLevel level) {
        if (island.fate != IslandClock.Fate.ISLE) return;
        if (since < 0) since = island.days;
        if (arrived < 0) arrived = island.days;
        if (!byThemselves() || !island.delta.settled || daysLeft() > 0) return;
        // Not the moment someone comes in sight of it, each time.
        double due = since + GeyserConfig.SEA_ISLAND_AGAIN_DAYS.get() * event().gap();
        if (due < arrived && island.days < arrived + AgainRule.landfall(island.plan.seed(), count)) return;
        if (homes(level)) return;
        Why no = wake(level);
        if (no == Why.UNLOADED) return;
        if (no == Why.FINE) {
            island.speed = 1;
            GeysersMod.LOGGER.info("SEA_ISLAND {} wakes by itself on day {}", island.id, String.format(Locale.ROOT, "%.1f", island.days));
        } else {
            // Nowhere to break out this time: it goes on sleeping until the next.
            GeysersMod.LOGGER.info("SEA_ISLAND {} would wake but finds no vent: {}", island.id, no);
            count++;
            since = island.days;
        }
    }

    /** Nobody is by: the next to come is given a while before it wakes. */
    void alone() {
        arrived = -1;
    }

    /** Whether the world's spawn or the bed of someone on is on the island. */
    private boolean homes(ServerLevel level) {
        double r = island.foot() + HOME;
        BlockPos s = level.getSharedSpawnPos();
        if (Math.hypot(s.getX() - island.plan.x(), s.getZ() - island.plan.z()) < r) return true;
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            BlockPos b = p.getRespawnPosition();
            if (b != null && p.getRespawnDimension() == level.dimension() && Math.hypot(b.getX() - island.plan.x(), b.getZ() - island.plan.z()) < r) return true;
        }
        return false;
    }

    /** Begins the next eruption, if a place for it is found. */
    Why wake(ServerLevel level) {
        List<Place> found = new ArrayList<>();
        Why no = place(level, event(), found);
        if (no != Why.FINE) return no;
        places = found;
        at = 0;
        woke = island.days / IslandWaves.YEAR;
        had = island.delta.columns();
        // The island is to come out larger than it went into its rest, whatever the waves took meanwhile.
        wanted = Math.max(AgainRule.gains(event(), island.age.dry()), (int) (1.25 * island.age.taken()));
        added = 0;
        extra = minutes = 0;
        go(Phase.WARNING);
        StringBuilder where = new StringBuilder();
        for (Place p : found) where.append(event().vents()[p.vent].crater() ? " crater " : " side ").append(p.x).append(",").append(p.z);
        GeysersMod.LOGGER.info("SEA_ISLAND {} wakes: eruption {}, size {}, ashy {}, to make {} columns,{}", island.id, count + 1,
                String.format(Locale.ROOT, "%.2f", event().size()), event().ashy(), wanted, where);
        return Why.FINE;
    }

    private void go(Phase p) {
        phase = p;
        clock = 0;
        solved = false;
        pulse = refused = 0;
        ends = next = 0;
        poured = false;
        ground = null;
        solver = null;
        columns = null;
        pulses = null;
        mouths = null;
        read = turn = rounds = gained = 0;
    }

    // ------------------------------------------------------------------ where

    /** Finds this eruption's places in the world as it stands. */
    private Why place(ServerLevel level, AgainRule.Event e, List<Place> out) {
        IslandShape.Plan p = island.plan;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // Chunks with something of a player's in them, by their middles.
        IntArrayList built = new IntArrayList();
        int half = (int) island.foot() + 16;
        for (int cx = (p.x() - half) >> 4; cx <= (p.x() + half) >> 4; cx++) {
            for (int cz = (p.z() - half) >> 4; cz <= (p.z() + half) >> 4; cz++) {
                if (!PlayerBuilt.anyIn(level, cx, cz)) continue;
                built.add((cx << 4) + 8);
                built.add((cz << 4) + 8);
            }
        }
        boolean kept = false;
        for (int v = 0; v < e.vents().length; v++) {
            boolean crater = e.vents()[v].crater();
            if (crater) {
                if (level.getChunkSource().getChunkNow(p.x() >> 4, p.z() >> 4) == null) return Why.UNLOADED;
                if (free(built, p.x(), p.z(), p.notch())) {
                    out.add(new Place(v, p.x(), p.z(), p.notch()));
                    continue;
                }
                kept = true;
                // Taken: it looks for a way out at its side, unless that is this eruption's other place anyway.
                if (e.vents().length > 1) continue;
            }
            for (int i = 0; i < AgainRule.TRIES; i++) {
                double th = AgainRule.bearing(p, e.n(), i), coast = coast(level, m, th);
                if (Double.isNaN(coast)) return Why.UNLOADED;
                double d = AgainRule.out(p, e.n(), i, coast);
                if (d < 0) continue;
                int x = p.x() + (int) Math.round(Math.cos(th) * d), z = p.z() + (int) Math.round(Math.sin(th) * d), h = height(level, m, x, z);
                if (h == DeltaRule.NONE || h < 2) continue;
                if (!free(built, x, z, th)) {
                    kept = true;
                    continue;
                }
                out.add(new Place(v, x, z, th));
                break;
            }
        }
        return !out.isEmpty() ? Why.FINE : kept ? Why.BUILT : Why.ROOM;
    }

    private boolean free(IntArrayList built, int x, int z, double way) {
        for (int i = 0; i < built.size(); i += 2) {
            if (AgainRule.inTheWay(island.plan.x(), island.plan.z(), x, z, way, NEAR, built.getInt(i), built.getInt(i + 1))) return false;
        }
        return true;
    }

    /** How far out the dry land goes on a bearing from the ring's crest on, blocks from the middle; not a number while a chunk is missing. */
    private double coast(ServerLevel level, BlockPos.MutableBlockPos m, double th) {
        int from = (int) IslandShape.crater(island.plan, island.plan.end()), last = from, most = (int) (1.7 * island.plan.r());
        for (int d = from; d <= most && d - last < 4; d++) {
            int x = island.plan.x() + (int) Math.round(Math.cos(th) * d), z = island.plan.z() + (int) Math.round(Math.sin(th) * d);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) return Double.NaN;
            int h = height(level, m, x, z);
            if (h != DeltaRule.NONE && h >= 1) last = d;
        }
        return last;
    }

    /** Whole blocks over the sea a column's ground stands. */
    private int height(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        int h = chunk == null ? SeaColumn.NONE : SeaColumn.height(level, chunk, m, x, z, level.getSeaLevel());
        return h == SeaColumn.NONE ? DeltaRule.NONE : Math.floorDiv(h, SeaColumn.WHOLE);
    }

    // ------------------------------------------------------------------ one tick

    /** One tick of an eruption that runs. */
    void tick(ServerLevel level, IslandRocks rocks, BlockPos.MutableBlockPos m) {
        double pace = island.speed / (SeaIslands.hours() / IslandClock.HOURS);
        AgainRule.Event e = event();
        Phase was = phase;
        int wasAt = at;
        switch (phase) {
            case WARNING -> {
                clock += pace;
                // The birth's lava, or the last eruption's, is let go cold first.
                boolean cold = island.settle(level, false);
                if (clock >= AgainRule.warning(e) && cold) {
                    island.delta.begins();
                    go(Phase.CINDERS);
                }
            }
            case CINDERS -> {
                if (cinders(level, e, pace, rocks, m)) go(Phase.LAVA);
            }
            case LAVA -> {
                if (lava(level, e, rocks, m)) {
                    Phase then = over();
                    if (then == Phase.CINDERS) IslandLava.goCold(level, island.plan.x(), island.plan.z(), HANDED);
                    go(then);
                }
            }
            case COOLING -> {
                if (island.settle(level, false) && island.age.grown(level, island.days / IslandWaves.YEAR)) {
                    if (woke >= 0) island.age.spared(woke, island.days / IslandWaves.YEAR);
                    island.delta.ended();
                    count++;
                    since = island.days;
                    VolcanoUnrest.settle(vent(level));
                    GeysersMod.LOGGER.info("SEA_ISLAND {} sleeps again after eruption {}: {} blocks laid in all, {} columns of lava land", island.id, count,
                            island.laid, island.delta.columns());
                    go(Phase.NONE);
                }
            }
            default -> {
            }
        }
        if (phase != was || at != wasAt) {
            GeysersMod.LOGGER.info("SEA_ISLAND {} again: {} -> {} at vent {} of {}", island.id, was, phase, Math.min(at + 1, places.size()), places.size());
            tell(level, false);
        }
        if (level.getGameTime() % 20 == 0 && active() && phase != Phase.COOLING) {
            BlockPos v = vent(level);
            VolcanoUnrest.tick(level, v, 4, phase == Phase.WARNING ? 0.9 * Math.min(1, clock / AgainRule.warning(e)) : 1, phase == Phase.WARNING);
        }
    }

    /** What comes once a place is done: the next one's cinders, or the cooling. */
    private Phase over() {
        return ++at < places.size() ? Phase.CINDERS : Phase.COOLING;
    }

    private BlockPos vent(ServerLevel level) {
        return new BlockPos(island.plan.x(), level.getSeaLevel(), island.plan.z());
    }

    private AgainRule.Vent about(AgainRule.Event e) {
        return e.vents()[Math.min(places.get(at).vent, e.vents().length - 1)];
    }

    // ------------------------------------------------------------------ the cinders

    /** One tick of a heap: the ground read, the heap worked out, its columns raised after its crest. Returns whether it is done. */
    private boolean cinders(ServerLevel level, AgainRule.Event e, double pace, IslandRocks rocks, BlockPos.MutableBlockPos m) {
        Place p = places.get(at);
        int side = 2 * AgainRule.REACH + 1;
        if (columns == null) {
            if (ground == null) ground = new short[side * side];
            for (int n = 0; n < READ && read < ground.length; n++, read++) {
                int x = p.x - AgainRule.REACH + read / side, z = p.z - AgainRule.REACH + read % side;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) return false;
                int h = height(level, m, x, z);
                ground[read] = (short) (h == DeltaRule.NONE ? Short.MIN_VALUE : h);
            }
            if (read < ground.length) return false;
            AgainRule.Ground g = (x, z) -> {
                int h = ground[(x - p.x + AgainRule.REACH) * side + z - p.z + AgainRule.REACH];
                return h == Short.MIN_VALUE ? DeltaRule.NONE : h;
            };
            if (!solved) {
                double under = Math.max(0, g.at(p.x, p.z));
                boolean crater = about(e).crater();
                AgainRule.Cone c = new AgainRule.Cone(p.x, p.z, under, under, crater, island.plan.noise() + 7919 * (count * 4 + at) & 0xFFFFF, p.way);
                if (solver == null) {
                    solver = new AgainRule.Solver(c, g, AgainRule.cinders(e, island.plan.k()) * about(e).share(), AgainRule.most(island.plan, crater, under));
                }
                if (!solver.step()) return false;
                double crest = solver.crest();
                solver = null;
                cones.add(c.at(crest));
                laidIn.add(island.days / IslandWaves.YEAR);
                solved = true;
                GeysersMod.LOGGER.info("SEA_ISLAND {} heap at {}, {}: from {} to {} over the sea, {} blocks", island.id, p.x, p.z,
                        Math.round(under), String.format(Locale.ROOT, "%.1f", crest), Math.round(AgainRule.takes(c.at(crest), g, 2)));
            }
            AgainRule.Cone c = cones.get(cones.size() - 1);
            IntArrayList l = new IntArrayList();
            // Scattered, by a step prime to their number: in rows it would be seen coming.
            for (int i = 0; i < ground.length; i++) {
                int k = (int) ((long) i * 7919 % ground.length), x = p.x - AgainRule.REACH + k / side, z = p.z - AgainRule.REACH + k % side;
                double t = AgainRule.top(c, x, z);
                if (t > -60 && g.at(x, z) != DeltaRule.NONE && t > g.at(x, z)) l.add(k);
            }
            columns = l.toIntArray();
            ground = null;
        }
        AgainRule.Cone c = cones.get(cones.size() - 1);
        double all = AgainRule.throwing(e, about(e)), part = clock / all;
        clock += pace;
        blasts(level, p, c, part);
        if (columns.length == 0 || c.crest() - c.ground() < 1) return part >= 1;
        AgainRule.Cone now = c.at(AgainRule.crestAt(c, part));
        rocks.at(island.state.crest, false);
        rocks.cinders(true);
        long end = System.nanoTime() + (long) (GeyserConfig.SEA_ISLAND_MS.get() * 1e6 * Math.max(1, Math.min(5, pace)));
        boolean done = false;
        for (int n = (int) Math.ceil(columns.length / (double) ROUND * Math.max(1, Math.min(6, pace))); n > 0 && System.nanoTime() < end; n--) {
            int k = columns[turn];
            raise(level, now, p.x - AgainRule.REACH + k / side, p.z - AgainRule.REACH + k % side, rocks, m);
            if (++turn < columns.length) continue;
            turn = 0;
            if (part >= 1 && (gained == 0 || ++rounds >= ROUNDS_MOST)) {
                done = true;
                break;
            }
            gained = 0;
        }
        rocks.cinders(false);
        return done;
    }

    /** Raises one column of a heap by a block at the most. */
    private void raise(ServerLevel level, AgainRule.Cone c, int x, int z, IslandRocks rocks, BlockPos.MutableBlockPos m) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null || !Loaded.near(level, x, z, 2)) return;
        int sea = level.getSeaLevel(), has = SeaColumn.height(level, chunk, m, x, z, sea), to = SeaIsland.eighths(AgainRule.top(c, x, z));
        if (has == SeaColumn.NONE || to - has < 3) return;
        int whole = Math.floorDiv(has, SeaColumn.WHOLE);
        to = Math.min(to, (whole + 1) * SeaColumn.WHOLE);
        if (IslandLava.owned(level, x, z) || !island.freeUnder(level, x, z, whole, Math.floorDiv(to + 7, SeaColumn.WHOLE))) return;
        rocks.slope(0);
        int put = SeaColumn.raise(level, chunk, m, x, z, sea, to, true, rocks);
        if (put <= 0) return;
        island.laid += put;
        gained++;
        QuakeFarView.markChunk(level, x >> 4, z >> 4);
    }

    /** Throws aside who stands at the vent as a blast comes; now and then one is heard far off. */
    private void blasts(ServerLevel level, Place p, AgainRule.Cone c, double part) {
        long now = level.getGameTime();
        if (part >= 1) return;
        for (int s = 0; s < IslandAgainPacket.STREAMS; s++) {
            IslandJets.Jet j = IslandJets.jet(IslandAgainPacket.stream(island.plan.seed(), s), IslandJets.slot(now), 40);
            if (j.at() != now) continue;
            int y = level.getSeaLevel() + (int) top(c, part);
            island.throwOff(level, p.x, y, p.z);
            if (s == 0) {
                level.playSound(null, p.x, y, p.z, ModSounds.CALDERA_BOMB_FAR.get(), SoundSource.WEATHER, 1.1f, 0.8f + 0.2f * level.random.nextFloat());
            }
        }
    }

    /** How high the ground stands in the pit at a heap's top while its crest has come so far, blocks over the sea. */
    private static double top(AgainRule.Cone c, double part) {
        AgainRule.Cone now = c.at(AgainRule.crestAt(c, part));
        return Math.max(c.ground(), AgainRule.top(now, c.x(), c.z())) + 1;
    }

    // ------------------------------------------------------------------ the lava

    /** What all of the birth's lava was, m3 in the model. */
    private double birthLava() {
        return IslandCrater.volume(island.budget.last().dry(), IslandLava.metresACube(), GeyserConfig.LAVA_TIME_SCALE.get());
    }

    /** One tick of a place's lava. Returns whether it is spent. */
    private boolean lava(ServerLevel level, AgainRule.Event e, IslandRocks rocks, BlockPos.MutableBlockPos m) {
        int x = island.plan.x(), z = island.plan.z(), pace = island.lavaPace();
        long now = level.getGameTime();
        if (pulses == null) {
            double scale = GeyserConfig.LAVA_TIME_SCALE.get();
            pulses = AgainRule.pulses(island.plan.seed(), e, Math.min(places.get(at).vent, e.vents().length - 1),
                    birthLava() * AgainRule.lava(e) * about(e).share(), min -> IslandLava.volume(1, min, scale));
            mouths = mouths();
        }
        clock += pace;
        int planned = pulses.length + added, gained = island.delta.columns() - had;
        // Enough land already: what was still to come stays down.
        if (pulse > 0 && pulse < planned && at == places.size() - 1 && gained > 1.15 * wanted) planned = pulse;
        // The last one's flow, still going cold, is another's; ours runs from its first pulse on.
        boolean runs = pulse > 0 && IslandLava.runs(level, x, z);
        if (runs) IslandLava.pace(level, x, z, pace);
        if (pulse > 0 && !poured && !runs && ends - clock > 200) {
            // A flow is not kept over a restart: what is left of its pulse goes on.
            if (now % 20 != 0) return false;
            String no = IslandLava.pour(level, mouths, pulses[Math.min(pulse, pulses.length) - 1].rate(), (ends - clock) / 1200);
            if (no == null || no.equals("no_ground") && ++refused > 5) poured = true;
            return false;
        }
        if (runs && IslandLava.pouring(level, x, z) && clock >= ends && clock < ends + LATE) {
            // The flow's own clock lags: the pulse is let come to its end.
        } else if (pulse < planned) {
            if (clock >= next && now % 20 == 0) {
                AgainRule.Pulse q = pulse < pulses.length ? pulses[pulse] : new AgainRule.Pulse(pulses[pulses.length - 1].rate(), extra, 0);
                String no = IslandLava.pour(level, mouths, q.rate(), q.minutes());
                if (no == null) {
                    IslandLava.pace(level, x, z, pace);
                    pulse++;
                    minutes += q.minutes();
                    poured = true;
                    ends = clock + 1200 * q.minutes();
                    next = ends + 1200 * q.pause();
                    GeysersMod.LOGGER.info("SEA_ISLAND {} again: pulse {} of {}, {} m3/s for {} minutes, pace {}", island.id, pulse, pulses.length + added,
                            Math.round(q.rate()), String.format(Locale.ROOT, "%.1f", q.minutes()), pace);
                } else {
                    next = clock + 200;
                    if (no.equals("no_ground") && ++refused > 5) return true;
                }
            }
        } else if (!runs || clock > ends + AFTER && (island.delta.dried(now) || clock > ends + SPENT)) {
            // The last place's: where the land made falls short of what this eruption is to make, a little more comes.
            double lacks = at == places.size() - 1 && added < ADDED ? AgainRule.more(gained, wanted, minutes) : 0;
            if (lacks <= 0) return true;
            added++;
            extra = lacks;
            next = clock;
        }
        if (runs) island.delta.tick(level, rocks, m, pace);
        return false;
    }

    /**
     * The columns the lava wells up in, x and z one after the other, the middle one first: the floor of the pit at the
     * heap's top. It came out at the heap's foot until round 428, up to half the crater away from the fountain and the smoke.
     */
    private int[] mouths() {
        AgainRule.Cone c = cones.get(cones.size() - 1);
        double r = Math.max(WELLS_LEAST, WELLS * AgainRule.pit(c.crest() - c.ground()));
        IntArrayList out = new IntArrayList();
        out.add(c.x());
        out.add(c.z());
        for (int dx = (int) -r; dx <= r; dx++) {
            for (int dz = (int) -r; dz <= r; dz++) {
                if (dx == 0 && dz == 0 || Math.hypot(dx, dz) > r) continue;
                out.add(c.x() + dx);
                out.add(c.z() + dz);
            }
        }
        return out.toIntArray();
    }

    // ------------------------------------------------------------------ for the years after

    /** The highest the ground stands by the heaps in the crater at a column, blocks over the sea; minus a great deal with none. */
    double inCrater(int x, int z) {
        double t = -999;
        for (AgainRule.Cone c : cones) if (c.crater()) t = Math.max(t, AgainRule.top(c, x, z));
        return t;
    }

    /** Whether a column lies on a heap laid less than {@code years} before {@code now}, the island's years. */
    boolean fresh(int x, int z, double now, double years) {
        for (int i = cones.size() - 1; i >= 0; i--) {
            if (now - laidIn.getDouble(i) < years && AgainRule.top(cones.get(i), x, z) > -1) return true;
        }
        return false;
    }

    /** The island's year in which a column, {@code h} blocks over the sea, was last buried by a heap; below nothing where none lies. */
    double laidIn(int x, int z, double h) {
        for (int i = cones.size() - 1; i >= 0; i--) if (AgainRule.buries(cones.get(i), x, z, h)) return laidIn.getDouble(i);
        return -1;
    }

    // ------------------------------------------------------------------ told

    /** Tells everyone near how it stands; {@code over}: not to be drawn any more. */
    void tell(ServerLevel level, boolean over) {
        IslandAgainPacket p = null;
        for (ServerPlayer q : level.players()) {
            if (Math.hypot(q.getX() - island.plan.x(), q.getZ() - island.plan.z()) > SeaIslands.TOLD) continue;
            if (p == null) p = packet(level, over);
            com.jeladastudios.ftsgeology.network.ModNetwork.sendTo(q, p);
        }
    }

    private IslandAgainPacket packet(ServerLevel level, boolean over) {
        AgainRule.Event e = event();
        Place p = places.isEmpty() ? null : places.get(Math.min(at, places.size() - 1));
        double part = phase == Phase.WARNING ? clock / AgainRule.warning(e) : phase == Phase.CINDERS ? clock / AgainRule.throwing(e, about(e)) : 1;
        AgainRule.Cone c = (phase == Phase.CINDERS && solved || phase == Phase.LAVA || phase == Phase.COOLING) && !cones.isEmpty() ? cones.get(cones.size() - 1) : null;
        int x = p == null ? island.plan.x() : p.x, z = p == null ? island.plan.z() : p.z;
        double y = c != null ? level.getSeaLevel() + top(c, phase == Phase.CINDERS ? part : 1)
                : level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z);
        return new IslandAgainPacket(island.id, island.plan.seed(), island.plan.x(), island.plan.z(), level.getSeaLevel(),
                (byte) (over || island.stopped ? Phase.NONE : phase).ordinal(), (float) Math.max(0, Math.min(1, part)), (float) e.size(), x, (float) y, z,
                (float) island.plan.r(), told(level, c));
    }

    /** Where the lava comes out, x, height and z of its middle; empty before it does. */
    private float[] told(ServerLevel level, AgainRule.Cone c) {
        if (c == null || phase == Phase.CINDERS || places.isEmpty()) return new float[0];
        LevelChunk chunk = level.getChunkSource().getChunkNow(c.x() >> 4, c.z() >> 4);
        return new float[]{c.x() + 0.5f, chunk == null ? level.getSeaLevel() + (float) c.sill()
                : chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, c.x() & 15, c.z() & 15) + 1, c.z() + 0.5f};
    }

    /** One line for the log. */
    String line() {
        return String.format(Locale.ROOT, "again=%d phase=%s vent=%d/%d clock=%.0f pulse=%d heaps=%d days left %.1f", count, phase, at + 1, places.size(), clock,
                pulse, cones.size(), daysLeft());
    }
}
