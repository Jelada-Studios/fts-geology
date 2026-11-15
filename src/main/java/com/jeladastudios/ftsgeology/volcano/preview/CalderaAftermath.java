package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * What a caldera eruption did to land nobody was near while it went on. The pressure wave, the current, the ash and
 * the collapse are worked out while the eruption runs only round the players (a chunk at a time, as their fronts come
 * by); a caldera and its country are kilometres across, far more than anyone has loaded. So each eruption is kept with
 * the world, and every chunk of its country that is loaded after it is over, and has not had them, is given what the
 * eruption left there: its trees thrown down, its ground burnt and buried, the floor sunk, the ash laid. Once, a chunk a
 * tick, from what the chunk itself holds (nothing read or written outside it).
 *
 * <p>Each part a chunk has had, live or here, is marked for it, so nothing is done twice.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class CalderaAftermath {

    /** The parts: the pressure wave, the current, the floor's collapse, the ash fall; and the water boiled off (bit 6). */
    static final int SHOCK = 1, CURRENT = 2, COLLAPSE = 4, ASH = 8, BOIL = 0x40;
    /**
     * Beside the parts, the collapse's jolts a chunk has had (0 to {@link CalderaCollapse#JOLTS}), in these bits: a chunk
     * let down partly while the eruption ran is let down only the rest of the way later, never twice.
     */
    private static final int JOLT_SHIFT = 4, JOLT_MASK = 0x30;
    /** How far out its ash is laid on land loaded later, blocks: further, it is a dusting the weather takes. */
    private static final double ASH_REACH = 5_000;
    /** Ash layers laid nearest the vent over the half hour, at most: about what a player beside it sees settle. */
    private static final int ASH_MOST = 8;
    /** Eruptions kept with a world, the oldest let go past that. */
    private static final int KEPT = 4;

    /** Chunks waiting their turn; the one nearest a player goes first, so the ground a player comes to is done first. */
    private static final LongOpenHashSet QUEUED = new LongOpenHashSet();
    /** How often a chunk has been put back to wait for its creatures: past a few seconds' worth it goes on without. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap WAITS = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    private CalderaAftermath() {}

    /** One eruption kept: where, its seed, when it started, its wind; and what each chunk of it has had. */
    static final class Kept {
        final BlockPos origin;
        final long seed, start;
        final float windX, windZ, scale, turn;
        /** Made with the larger, turned current of round 229; false for an eruption saved by an older jar. */
        boolean turnedCurrent = true;
        /** The bombs marked by hand it began with (BombMarks), for its scene taken up again after a restart. */
        List<CalderaPreviewPacket.Mark> marks = List.of();
        /** Its land all gone through in the background: not again at each start. */
        boolean backDone;
        final Long2ByteOpenHashMap done = new Long2ByteOpenHashMap();
        /**
         * Chunks the current had swept only some columns of when the eruption ended, with those columns: the rest is
         * swept later, not the whole chunk again. Not kept with the world (a restart sweeps such a chunk whole).
         */
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet> partly;

        Kept(BlockPos origin, long seed, long start, float windX, float windZ, float scale, float turn) {
            this.origin = origin;
            this.seed = seed;
            this.start = start;
            this.windX = windX;
            this.windZ = windZ;
            this.scale = scale;
            this.turn = turn;
        }

        boolean is(CalderaPreviewPacket p) {
            return p.seed() == seed && p.startTick() == start;
        }
    }

    static final class Store extends SavedData {
        final List<Kept> kept = new ArrayList<>();

        static Store load(CompoundTag tag) {
            Store s = new Store();
            for (Tag t : tag.getList("Eruptions", Tag.TAG_COMPOUND)) {
                CompoundTag e = (CompoundTag) t;
                Kept k = new Kept(BlockPos.of(e.getLong("Origin")), e.getLong("Seed"), e.getLong("Start"),
                        e.getFloat("WindX"), e.getFloat("WindZ"), e.contains("Scale") ? e.getFloat("Scale") : 1f, e.getFloat("Turn"));
                k.turnedCurrent = e.getBoolean("Current2");
                k.backDone = e.getBoolean("BackDone");
                List<CalderaPreviewPacket.Mark> marks = new ArrayList<>();
                for (Tag mt : e.getList("Marks", Tag.TAG_COMPOUND)) {
                    CompoundTag m = (CompoundTag) mt;
                    if (marks.size() < CalderaPreviewPacket.MAX_MARKS) {
                        marks.add(new CalderaPreviewPacket.Mark(m.getInt("X"), m.getInt("Y"), m.getInt("Z"),
                                m.getFloat("Size"), m.getFloat("Seconds")));
                    }
                }
                k.marks = List.copyOf(marks);
                long[] keys = e.getLongArray("Chunks");
                byte[] parts = e.getByteArray("Parts");
                for (int i = 0; i < Math.min(keys.length, parts.length); i++) k.done.put(keys[i], parts[i]);
                s.kept.add(k);
            }
            publish(s);
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Kept k : kept) {
                CompoundTag e = new CompoundTag();
                e.putLong("Origin", k.origin.asLong());
                e.putLong("Seed", k.seed);
                e.putLong("Start", k.start);
                e.putFloat("WindX", k.windX);
                e.putFloat("WindZ", k.windZ);
                e.putFloat("Scale", k.scale);
                e.putFloat("Turn", k.turn);
                e.putBoolean("Current2", k.turnedCurrent);
                e.putBoolean("BackDone", k.backDone);
                if (!k.marks.isEmpty()) {
                    ListTag marks = new ListTag();
                    for (CalderaPreviewPacket.Mark m : k.marks) {
                        CompoundTag mt = new CompoundTag();
                        mt.putInt("X", m.x());
                        mt.putInt("Y", m.y());
                        mt.putInt("Z", m.z());
                        mt.putFloat("Size", m.size());
                        mt.putFloat("Seconds", m.seconds());
                        marks.add(mt);
                    }
                    e.put("Marks", marks);
                }
                long[] keys = new long[k.done.size()];
                byte[] parts = new byte[keys.length];
                int i = 0;
                for (var en : k.done.long2ByteEntrySet()) {
                    keys[i] = en.getLongKey();
                    parts[i++] = en.getByteValue();
                }
                e.putLongArray("Chunks", keys);
                e.putByteArray("Parts", parts);
                list.add(e);
            }
            tag.put("Eruptions", list);
            return tag;
        }
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_caldera_aftermath");
    }

    /**
     * An eruption begins: kept with the world (with its impacts on), so land loaded after it is given its share.
     * Whether it was kept; one that was not is kept while it runs by LiveEruption instead.
     */
    static boolean begin(ServerLevel level, CalderaPreviewPacket p) {
        if (!GeyserConfig.CALDERA_PREVIEW_IMPACTS.get() || !Level.OVERWORLD.equals(level.dimension())) return false;
        Store s = store(level);
        s.kept.removeIf(k -> k.is(p));
        Kept made = new Kept(p.origin(), p.seed(), p.startTick(), p.windX(), p.windZ(), p.ringScale(), (float) p.turn());
        made.marks = p.marks();
        s.kept.add(made);
        while (s.kept.size() > KEPT) s.kept.remove(0);
        publish(s);
        s.setDirty();
        return true;
    }

    /** A part done for a chunk while the eruption ran (or here). */
    static void mark(ServerLevel level, CalderaPreviewPacket p, int cx, int cz, int part) {
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        Store s = store(level);
        for (Kept k : s.kept) {
            if (!k.is(p)) continue;
            long key = key(cx, cz);
            byte was = k.done.get(key);
            if ((was & part) == part) return;
            k.done.put(key, (byte) (was | part));
            s.setDirty();
            return;
        }
    }

    /** The kept record of an eruption, or null. */
    private static Kept kept(ServerLevel level, CalderaPreviewPacket p) {
        if (!Level.OVERWORLD.equals(level.dimension())) return null;
        for (Kept k : store(level).kept) if (k.is(p)) return k;
        return null;
    }

    /**
     * The eruption begun last, kept with the world, for {@code /geology yellowstone here}: {origin x, origin z, turn,
     * start tick, the parts the chunk at x, z has had}; null if none is kept.
     */
    static double[] last(ServerLevel level, int x, int z) {
        if (!Level.OVERWORLD.equals(level.dimension())) return null;
        List<Kept> all = store(level).kept;
        if (all.isEmpty()) return null;
        Kept k = all.get(all.size() - 1);
        return new double[]{k.origin.getX() + 0.5, k.origin.getZ() + 0.5, k.turn, k.start, k.done.get(key(x >> 4, z >> 4))};
    }

    /**
     * Whether a chunk and the eight round it are loaded whole: only such a chunk is worked by the eruption, since what
     * is written at its edge reads the next chunk, and one not loaded is loaded there and then (made, if it never was),
     * the server's tick held up for seconds on a heavy pack.
     */
    public static boolean ringLoaded(ServerLevel level, int cx, int cz) {
        return Back.ringLoaded(level, cx, cz);
    }

    /** Chunks waiting in the aftermath's queue. */
    static int waiting() {
        return QUEUED.size();
    }

    /** Whether a chunk has had a part, live or here. */
    static boolean has(ServerLevel level, CalderaPreviewPacket p, int cx, int cz, int part) {
        Kept k = kept(level, p);
        return k != null && (k.done.get(key(cx, cz)) & part) == part;
    }

    /** How many of the collapse's jolts a chunk has had. */
    static int jolts(ServerLevel level, CalderaPreviewPacket p, int cx, int cz) {
        Kept k = kept(level, p);
        return k == null ? 0 : joltsOf(k.done.get(key(cx, cz)));
    }

    private static int joltsOf(int had) {
        return (had & JOLT_MASK) >> JOLT_SHIFT;
    }

    /** A chunk let down by the collapse's jolt {@code n} while the eruption ran. */
    static void jolted(ServerLevel level, CalderaPreviewPacket p, int cx, int cz, int n) {
        Kept k = kept(level, p);
        if (k == null) return;
        long key = key(cx, cz);
        byte was = k.done.get(key);
        if (joltsOf(was) >= n) return;
        k.done.put(key, (byte) ((was & ~JOLT_MASK) | (Math.min(n, CalderaCollapse.JOLTS) << JOLT_SHIFT)));
        store(level).setDirty();
    }

    /**
     * Whether a column lies where an eruption this world keeps has boiled the water off (CalderaBoil), its water gone
     * by now: the river's repair leaves it dry. A few kept eruptions at most, so a handful of sums.
     */
    static boolean boiledAt(ServerLevel level, int x, int z) {
        if (!Level.OVERWORLD.equals(level.dimension())) return false;
        Store s = store(level);
        if (s.kept.isEmpty()) return false;
        long now = level.getGameTime();
        for (Kept k : s.kept) {
            // From the main blast: before the water is boiled off, nothing is to lay it again there.
            if (now < k.start + CalderaTimeline.IGNITION_TICK) continue;
            double dx = x + 0.5 - (k.origin.getX() + 0.5), dz = z + 0.5 - (k.origin.getZ() + 0.5);
            if (CalderaCollapse.inRing(dx, dz, k.scale, k.turn) < CalderaBoil.RING) return true;
        }
        return false;
    }

    /**
     * The kept eruptions' places and starts ({x, z, start} in turn), for readers off the server's thread: written on it
     * whenever the record changes, read without waiting on it.
     */
    private static volatile long[] ERUPTED = new long[0];

    private static void publish(Store s) {
        long[] e = new long[s.kept.size() * 3];
        for (int i = 0; i < s.kept.size(); i++) {
            Kept k = s.kept.get(i);
            e[i * 3] = k.origin.getX();
            e[i * 3 + 1] = k.origin.getZ();
            e[i * 3 + 2] = k.start;
        }
        ERUPTED = e;
    }

    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        ERUPTED = new long[0];
    }

    /**
     * Whether an eruption this world keeps came from the caldera at {@code x, z} and is over (the magma field reads
     * its upper reservoir as spent after one). Safe from any thread: it reads what the server's thread last wrote.
     */
    public static boolean eruptedFrom(ServerLevel level, int x, int z) {
        if (!Level.OVERWORLD.equals(level.dimension())) return false;
        // The record is loaded with the level's data: asked on the server's thread, make sure it is.
        if (level.getServer().isSameThread()) store(level);
        long now = level.getGameTime();
        long[] e = ERUPTED;
        for (int i = 0; i + 2 < e.length; i += 3) {
            if (e[i] == x && e[i + 1] == z && now >= e[i + 2] && now - e[i + 2] >= CalderaTimeline.DURATION) return true;
        }
        return false;
    }

    /** As an eruption ends: the chunks its current had swept only partly, for the rest to be swept later. */
    static void handOver(ServerLevel level, CalderaPreviewPacket p,
                         it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet> partly) {
        Kept k = kept(level, p);
        if (k != null && partly != null && !partly.isEmpty()) k.partly = partly;
    }

    /**
     * As an eruption ends: every chunk loaded now is looked at as if it had just been loaded, so ground that stayed
     * loaded through it (past the live reach round the players, still waiting its turn, kept loaded by force) gets
     * what it did not have. The paced queue does the work.
     */
    static void considerLoaded(ServerLevel level) {
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        int view = level.getServer().getPlayerList().getViewDistance() + 1;
        for (net.minecraft.server.level.ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    if (level.hasChunk(cx, cz)) consider(level, cx, cz);
                }
            }
        }
        for (long pos : level.getForcedChunks()) {
            int cx = net.minecraft.world.level.ChunkPos.getX(pos), cz = net.minecraft.world.level.ChunkPos.getZ(pos);
            if (level.hasChunk(cx, cz)) consider(level, cx, cz);
        }
    }

    /**
     * An eruption still going on by the world's clock, kept from before the server last stopped: the scene to take up
     * again where it is (the one begun last, as they are kept in the order begun), or null.
     */
    static CalderaPreviewPacket resume(ServerLevel level) {
        if (!Level.OVERWORLD.equals(level.dimension())) return null;
        long now = level.getGameTime();
        Kept found = null;
        for (Kept k : store(level).kept) {
            if (now >= k.start && now < k.start + CalderaTimeline.DURATION) found = k;
        }
        if (found == null) return null;
        return new CalderaPreviewPacket(level.dimension().location(), found.origin, found.start, found.seed,
                found.windX, found.windZ, true, found.scale, found.turn,
                GeyserConfig.CALDERA_BOMB_AMOUNT.get().floatValue(), found.marks);
    }

    /** {@code /geology caldera_preview stop}: an eruption stopped by hand leaves no aftermath on land loaded later. */
    static void forget(ServerLevel level, CalderaPreviewPacket p) {
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        Store s = store(level);
        if (s.kept.removeIf(k -> k.is(p))) {
            s.setDirty();
            publish(s);
        }
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | (cz & 0xFFFFFFFFL);
    }

    /** The parts a chunk lies in reach of, for an eruption at {@code ox, oz}. */
    static int parts(int cx, int cz, double ox, double oz) {
        return parts(cx, cz, ox, oz, 1, 0);
    }

    /** The same for an eruption whose ring is scaled and turned. */
    static int parts(int cx, int cz, double ox, double oz, double scale, double turn) {
        return parts(cx, cz, ox, oz, scale, turn, true);
    }

    /** The same, with an eruption saved by an older jar ({@code turned} false) kept to its own current. */
    static int parts(int cx, int cz, double ox, double oz, double scale, double turn, boolean turned) {
        // The chunk's nearest corner to the vent.
        double nx = Math.max(cx * 16 - ox, Math.min(0, cx * 16 + 15 - ox));
        double nz = Math.max(cz * 16 - oz, Math.min(0, cz * 16 + 15 - oz));
        int parts = 0;
        if (Math.hypot(nx, nz) <= CalderaShock.REACH) parts |= SHOCK;
        // Out to where its wall touched: the edge it burnt and did not bury is the current's too.
        if (turned ? CalderaFallout.reaches(cx, cz, ox, oz, finalFront(), turn)
                : CalderaFallout.legacyReaches(nx, nz, finalFront())) parts |= CURRENT;
        // The collapse wherever any column of the chunk may lie inside the ring (its outer step too).
        if (CalderaCollapse.reaches(cx, cz, ox, oz, scale, turn)) parts |= COLLAPSE;
        if (Math.hypot(nx, nz) <= ASH_REACH) parts |= ASH;
        if (CalderaBoil.reaches(cx, cz, ox, oz, scale, turn)) parts |= BOIL;
        return parts;
    }

    private static double finalFront() {
        return CalderaTimeline.at(CalderaTimeline.DURATION).front();
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Level.OVERWORLD.equals(level.dimension())) return;
        int cx = event.getChunk().getPos().x, cz = event.getChunk().getPos().z;
        // The queue and the store are the server thread's: a load reported from elsewhere is handed to it.
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> consider(level, cx, cz));
            return;
        }
        consider(level, cx, cz);
    }

    private static void consider(ServerLevel level, int cx, int cz) {
        Store s = store(level);
        if (s.kept.isEmpty()) return;
        long now = level.getGameTime();
        for (Kept k : s.kept) {
            if (now < k.start + CalderaTimeline.DURATION) continue;
            int want = parts(cx, cz, k.origin.getX() + 0.5, k.origin.getZ() + 0.5, k.scale, k.turn, k.turnedCurrent);
            if (want == 0 || (k.done.get(key(cx, cz)) & want) == want) continue;
            long key = key(cx, cz);
            QUEUED.add(key);
            return;
        }
    }

    /** The waiting chunk nearest any player (or the first one, with none on), taken out of the queue. */
    private static long nearest(ServerLevel level) {
        java.util.List<net.minecraft.server.level.ServerPlayer> players = level.players();
        long best = Long.MIN_VALUE;
        double bestD = Double.MAX_VALUE;
        boolean any = false;
        for (it.unimi.dsi.fastutil.longs.LongIterator it = QUEUED.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            int cx = (int) (key >> 32), cz = (int) key;
            // Not loaded now: it is looked at again when it loads. Its ring not all loaded (a chunk at the edge of what
            // is held): what is written at its edge would read the next one, not loaded, and make the server load it
            // there and then; it waits.
            if (!level.hasChunk(cx, cz)) {
                it.remove();
                continue;
            }
            if (!Back.ringLoaded(level, cx, cz)) continue;
            // Held for the background's own work, done at its own pace: left to it (taken here once it lets go).
            if (Back.holds(level, cx, cz)) continue;
            double d = players.isEmpty() ? 0 : Double.MAX_VALUE;
            for (net.minecraft.server.level.ServerPlayer p : players) {
                double dx = cx * 16 + 8 - p.getX(), dz = cz * 16 + 8 - p.getZ();
                d = Math.min(d, dx * dx + dz * dz);
            }
            if (!any || d < bestD) {
                best = key;
                bestD = d;
                any = true;
                if (d == 0) break;
            }
        }
        if (any) QUEUED.remove(best);
        return best;
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        background(level);
        if (QUEUED.isEmpty()) return;
        // Paced by its own cost: a chunk sunk thirty blocks and buried takes tens of milliseconds, so after each the
        // next waits a tick for every five it took; while the server is behind, a tick for every one. It never stops
        // for a slow server: a heavy pack's server is behind all the time, and its villages would stand for good.
        if (rest > 0) {
            rest--;
            return;
        }
        long began = System.nanoTime();
        long key = nearest(level);
        if (key == Long.MIN_VALUE) return;
        int cx = (int) (key >> 32), cz = (int) key;
        if (!level.hasChunk(cx, cz)) return;
        // Its creatures are read in a little after its ground: the current's dead are waited for (at the back of the
        // queue, so the rest go on meanwhile).
        if (!level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(cx, cz)) && WAITS.addTo(key, 1) < 200) {
            QUEUED.add(key);
            rest = 1;
            return;
        }
        WAITS.remove(key);
        Store s = store(level);
        long now = level.getGameTime();
        for (Kept k : s.kept) {
            if (now < k.start + CalderaTimeline.DURATION) continue;
            double ox = k.origin.getX() + 0.5, oz = k.origin.getZ() + 0.5;
            int want = parts(cx, cz, ox, oz, k.scale, k.turn, k.turnedCurrent), had = k.done.get(key);
            int todo = want & ~had;
            if (todo == 0) continue;
            apply(level, k, cx, cz, ox, oz, todo, joltsOf(had));
            int now2 = had | todo;
            if ((todo & COLLAPSE) != 0) now2 = (now2 & ~JOLT_MASK) | (CalderaCollapse.JOLTS << JOLT_SHIFT);
            k.done.put(key, (byte) now2);
            s.setDirty();
        }
        long took = System.nanoTime() - began;
        boolean behind = level.getServer().getAverageTickTime() > PACE_MSPT;
        rest = (int) Math.min(behind ? 100 : 40, took / (behind ? 1_000_000L : 5_000_000L));
    }

    // === The caldera finished while no one is there =====================================================================

    /**
     * The caldera finished in the background (calderaBackgroundWork): once the eruption is over, the chunks of its
     * ring a player has not loaded are taken in turn, its rim first, and given what the eruption did to them (its
     * current, its floor's collapse, its boiling, its ash), so that a player coming back from afar finds it whole, and
     * Distant Horizons' far view shows it so. Only land already made and saved whole, each chunk with the ring round
     * it, is held loaded for this (a chunk's own status asked of its saved form first, off the server thread), so no
     * land is ever made for it; three chunks at a time, paced by what each took, a millisecond or two a tick.
     */
    private static void background(ServerLevel level) {
        double budget = GeyserConfig.CALDERA_BACKGROUND_WORK.get();
        if (budget <= 0) return;
        Store s = store(level);
        if (s.kept.isEmpty()) return;
        long now = level.getGameTime();
        // The eruption begun last whose floor is down.
        Kept k = s.kept.get(s.kept.size() - 1);
        // Once the scene is over, as for land loaded later: while it runs, its own work goes on round the players.
        if (now < k.start + CalderaTimeline.DURATION || k.backDone) return;
        Back b = BACK.get(level);
        if (b == null || b.k != k) {
            if (b != null) b.letGo(level);
            b = new Back(k);
            BACK.put(level, b);
        }
        if (b.order == null) b.order(level);
        b.grow(level);
        b.tick(level, budget, now);
        if (b.built && b.next >= b.order.size() && b.held.isEmpty()) {
            k.backDone = true;
            s.setDirty();
            GeysersMod.LOGGER.info("Caldera eruption at {}: all its land gone through in the background, {} of {} chunks finished",
                    k.origin, b.done, b.order.size());
        }
    }

    private static final java.util.Map<ServerLevel, Back> BACK = new java.util.WeakHashMap<>();
    private static final net.minecraft.server.level.TicketType<Long> BACK_TICKET =
            net.minecraft.server.level.TicketType.create("fts_geology_caldera_back", Long::compareTo, 400);

    /** The background work on one eruption: the chunks to do in order, what is known of their saved form, those held. */
    private static final class Back {
        final Kept k;
        it.unimi.dsi.fastutil.longs.LongArrayList order;
        int next, inFlight, done;
        long rest;
        /** A saved chunk's status as found: 1 asked, 2 saved whole, 3 not (or not saved at all). */
        final Long2ByteOpenHashMap status = new Long2ByteOpenHashMap();
        final java.util.concurrent.ConcurrentLinkedQueue<long[]> answers = new java.util.concurrent.ConcurrentLinkedQueue<>();
        /** Chunks being done: the tick their tickets went out (or, done, the tick they are let go), by chunk. */
        final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap held = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        /** Saved chunks asked about at once (most of a far ring was never made: those answer at once). */
        static final int ASKS = 32;

        Back(Kept k) {
            this.k = k;
        }

        /**
         * The ring's chunks, rim first (what is seen from afar and walked into first), then the rest of the land its
         * current went over, nearest the vent first, so a village razed far off does not stand as a lone square of ash
         * in green land. Only land in region files there are on disk: most of a current's reach was never made.
         */
        void order(ServerLevel level) {
            double ox = k.origin.getX() + 0.5, oz = k.origin.getZ() + 0.5;
            LongOpenHashSet regions = regions(level);
            double reach = CalderaCollapse.RADIUS_X * k.scale + 32;
            int c0x = (int) Math.floor((ox - reach) / 16), c1x = (int) Math.floor((ox + reach) / 16);
            int c0z = (int) Math.floor((oz - reach) / 16), c1z = (int) Math.floor((oz + reach) / 16);
            java.util.List<double[]> ring = new ArrayList<>();
            LongOpenHashSet inRing = new LongOpenHashSet();
            for (int cx = c0x; cx <= c1x; cx++) {
                for (int cz = c0z; cz <= c1z; cz++) {
                    if (!saved(regions, cx, cz) || !CalderaCollapse.reaches(cx, cz, ox, oz, k.scale, k.turn)) continue;
                    ring.add(new double[]{CalderaCollapse.inRing(cx * 16 + 8 - ox, cz * 16 + 8 - oz, k.scale, k.turn), cx, cz});
                    inRing.add(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
                }
            }
            ring.sort((p, q) -> Double.compare(q[0], p[0]));
            order = new it.unimi.dsi.fastutil.longs.LongArrayList(ring.size());
            for (double[] p : ring) order.add(net.minecraft.world.level.ChunkPos.asLong((int) p[1], (int) p[2]));
            this.regions = regions;
            this.inRing = inRing;
            this.ringSize = ring.size();
            built = !k.turnedCurrent;
            if (built) log();
        }

        /** The saved land round the vent (region files on disk), and the ring's chunks: for {@link #grow}. */
        private LongOpenHashSet regions, inRing;
        /** The current's land added so far: up to this many chunks from the vent's (a square ring each). */
        private int grown = -1;
        int ringSize;
        /** Every chunk to go through is in the order. */
        boolean built;

        /**
         * The rest of the land the current went over, added to the order after the ring a square ring of chunks round
         * the vent's at a time, nearest first, some sixteen thousand chunks looked at a tick: listing a current's
         * reach at once (half a million chunks) held up the server's tick.
         */
        void grow(ServerLevel level) {
            if (built) return;
            double ox = k.origin.getX() + 0.5, oz = k.origin.getZ() + 0.5;
            int vx = (int) Math.floor(ox / 16), vz = (int) Math.floor(oz / 16);
            int last = (int) Math.ceil((Math.max(CalderaTimeline.FRONT_X, CalderaTimeline.FRONT_Z) + 32) / 16) + 1;
            int looked = 0;
            while (looked < 16_000 && grown < last) {
                int r = ++grown;
                for (int dx = -r; dx <= r; dx++) {
                    // The square's edge only: its top and bottom rows whole, its sides at the two ends.
                    int step = dx == -r || dx == r ? 1 : 2 * r;
                    for (int dz = -r; dz <= r; dz += Math.max(1, step)) {
                        looked++;
                        int cx = vx + dx, cz = vz + dz;
                        if (!saved(regions, cx, cz) || inRing.contains(net.minecraft.world.level.ChunkPos.asLong(cx, cz))) continue;
                        if (!CalderaFallout.reaches(cx, cz, ox, oz, 1, k.turn)) continue;
                        order.add(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
                    }
                }
            }
            if (grown >= last) {
                built = true;
                regions = null;
                inRing = null;
                log();
            }
        }

        private void log() {
            GeysersMod.LOGGER.info("Caldera eruption at {}: {} chunks of its ring and {} under its current to finish while no one is there",
                    k.origin, ringSize, order.size() - ringSize);
        }

        /** Whether the background holds a chunk loaded (or one round it) for its own work on it. */
        static boolean holds(ServerLevel level, int cx, int cz) {
            Back b = BACK.get(level);
            if (b == null || b.held.isEmpty()) return false;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (b.held.getOrDefault(net.minecraft.world.level.ChunkPos.asLong(cx + dx, cz + dz), -1L) >= 0) return true;
                }
            }
            return false;
        }

        /** Whether the region file a chunk would be saved in is on disk. */
        private static boolean saved(LongOpenHashSet regions, int cx, int cz) {
            return regions.contains(net.minecraft.world.level.ChunkPos.asLong(cx >> 5, cz >> 5));
        }

        /** The region files of the level on disk, as region positions. */
        private static LongOpenHashSet regions(ServerLevel level) {
            LongOpenHashSet out = new LongOpenHashSet();
            java.nio.file.Path dir = net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),
                    level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)).resolve("region");
            try (java.nio.file.DirectoryStream<java.nio.file.Path> files = java.nio.file.Files.newDirectoryStream(dir, "r.*.*.mca")) {
                for (java.nio.file.Path f : files) {
                    String[] p = f.getFileName().toString().split("\\.");
                    if (p.length != 4) continue;
                    try {
                        out.add(net.minecraft.world.level.ChunkPos.asLong(Integer.parseInt(p[1]), Integer.parseInt(p[2])));
                    } catch (NumberFormatException ignored) {
                        // Not one of the game's.
                    }
                }
            } catch (java.io.IOException e) {
                GeysersMod.LOGGER.warn("Caldera eruption: the level's region files could not be listed ({}); its land is finished as players come", e.toString());
            }
            return out;
        }

        void tick(ServerLevel level, double budget, long now) {
            // What the saved land said.
            for (long[] a; (a = answers.poll()) != null; ) {
                inFlight--;
                status.put(a[0], (byte) (a[1] == 1 ? 2 : 3));
            }
            // Chunks done and read by now: let go.
            for (var it = held.long2LongEntrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (e.getLongValue() < 0 && now >= -e.getLongValue()) {
                    tickets(level, e.getLongKey(), false);
                    it.remove();
                }
            }
            // Questions out for the next chunks in turn and their rings, a few at a time.
            int look = next;
            while (inFlight < ASKS && look < order.size() && look < next + 512) {
                long key = order.getLong(look++);
                int cx = net.minecraft.world.level.ChunkPos.getX(key), cz = net.minecraft.world.level.ChunkPos.getZ(key);
                for (int dx = -1; dx <= 1 && inFlight < ASKS; dx++) {
                    for (int dz = -1; dz <= 1 && inFlight < ASKS; dz++) {
                        long n = net.minecraft.world.level.ChunkPos.asLong(cx + dx, cz + dz);
                        if (status.get(n) != 0) continue;
                        status.put(n, (byte) 1);
                        ask(level, n);
                    }
                }
            }
            // The next chunks to hold: in order, past those that need nothing or cannot be held.
            int holding = 0;
            for (long v : held.values()) if (v >= 0) holding++;
            if (now % 6000 == 0 && next < order.size()) {
                GeysersMod.LOGGER.info("Caldera eruption at {}: chunks looked at {} of {}, finished in the background {}",
                        k.origin, next, order.size(), done);
            }
            int steps = 0;
            while (holding < 3 && next < order.size() && steps++ < 1024) {
                long key = order.getLong(next);
                int cx = net.minecraft.world.level.ChunkPos.getX(key), cz = net.minecraft.world.level.ChunkPos.getZ(key);
                int verdict = verdict(level, key, cx, cz);
                if (verdict == 0) break;           // its ring not all known yet: wait
                next++;
                if (verdict < 0) continue;         // nothing to do, loaded by a player, or not saved whole
                held.put(key, now);
                tickets(level, key, true);
                holding++;
            }
            // The tickets of what still waits to be done kept alive (they last 400 ticks; a slow load may take longer).
            if (now % 200 == 0) {
                for (var e : held.long2LongEntrySet()) {
                    if (e.getLongValue() >= 0) renew(level, e.getLongKey());
                }
            }
            if (rest > now) return;
            // One held chunk, all loaded round it, done.
            for (var e : held.long2LongEntrySet()) {
                if (e.getLongValue() < 0) continue;
                long key = e.getLongKey();
                int cx = net.minecraft.world.level.ChunkPos.getX(key), cz = net.minecraft.world.level.ChunkPos.getZ(key);
                // Taking too long (a slow disk, a server behind): given up, the aftermath does it when a player comes.
                if (now - e.getLongValue() > 1200) {
                    e.setValue(-now);
                    continue;
                }
                if (!ringLoaded(level, cx, cz) || !level.areEntitiesLoaded(key)) continue;
                long began = System.nanoTime();
                finish(level, cx, cz);
                long took = System.nanoTime() - began;
                net.minecraft.world.level.chunk.LevelChunk c = level.getChunkSource().getChunkNow(cx, cz);
                if (c != null) com.jeladastudios.ftsgeology.compat.dh.DhChunkRefresh.refresh(level, c);
                e.setValue(-(now + 100));
                done++;
                rest = now + (long) Math.ceil(took / (budget * 1_000_000.0));
                if (done % 100 == 0) GeysersMod.LOGGER.info("Caldera eruption at {}: {} of {} chunks finished in the background", k.origin, done, order.size());
                break;
            }
        }

        /** 1 to hold a chunk, -1 to pass it by, 0 to wait for its ring's status. */
        private int verdict(ServerLevel level, long key, int cx, int cz) {
            int had = k.done.get(key(cx, cz));
            double ox = k.origin.getX() + 0.5, oz = k.origin.getZ() + 0.5;
            int want = parts(cx, cz, ox, oz, k.scale, k.turn, k.turnedCurrent);
            // In a player's view the eruption's own live work does it; anything else, loaded or not, is done here.
            if ((want & ~had) == 0 || seen(level, cx, cz)) return -1;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    byte st = status.get(net.minecraft.world.level.ChunkPos.asLong(cx + dx, cz + dz));
                    if (st == 0 || st == 1) return 0;
                    if (st == 3) return -1;
                }
            }
            return 1;
        }

        private void finish(ServerLevel level, int cx, int cz) {
            Store s = store(level);
            long key = key(cx, cz);
            double ox = k.origin.getX() + 0.5, oz = k.origin.getZ() + 0.5;
            int want = parts(cx, cz, ox, oz, k.scale, k.turn, k.turnedCurrent), had = k.done.get(key);
            int todo = want & ~had;
            if (todo == 0) return;
            apply(level, k, cx, cz, ox, oz, todo, joltsOf(had));
            int now2 = had | todo;
            if ((todo & COLLAPSE) != 0) now2 = (now2 & ~JOLT_MASK) | (CalderaCollapse.JOLTS << JOLT_SHIFT);
            k.done.put(key, (byte) now2);
            s.setDirty();
        }

        private void renew(ServerLevel level, long key) {
            int cx = net.minecraft.world.level.ChunkPos.getX(key), cz = net.minecraft.world.level.ChunkPos.getZ(key);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.getChunkSource().addRegionTicket(BACK_TICKET, new net.minecraft.world.level.ChunkPos(cx + dx, cz + dz), 0, key);
                }
            }
        }

        /** Whether a player is within view of a chunk. */
        private static boolean seen(ServerLevel level, int cx, int cz) {
            int view = level.getServer().getPlayerList().getViewDistance() + 1;
            for (net.minecraft.server.level.ServerPlayer p : level.players()) {
                int px = p.blockPosition().getX() >> 4, pz = p.blockPosition().getZ() >> 4;
                if (Math.abs(px - cx) <= view && Math.abs(pz - cz) <= view) return true;
            }
            return false;
        }

        static boolean ringLoaded(ServerLevel level, int cx, int cz) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (level.getChunkSource().getChunkNow(cx + dx, cz + dz) == null) return false;
                }
            }
            return true;
        }

        private void tickets(ServerLevel level, long key, boolean add) {
            int cx = net.minecraft.world.level.ChunkPos.getX(key), cz = net.minecraft.world.level.ChunkPos.getZ(key);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    net.minecraft.world.level.ChunkPos p = new net.minecraft.world.level.ChunkPos(cx + dx, cz + dz);
                    if (add) level.getChunkSource().addRegionTicket(BACK_TICKET, p, 0, key);
                    else level.getChunkSource().removeRegionTicket(BACK_TICKET, p, 0, key);
                }
            }
        }

        private void ask(ServerLevel level, long key) {
            net.minecraft.nbt.visitors.CollectFields fields = new net.minecraft.nbt.visitors.CollectFields(
                    new net.minecraft.nbt.visitors.FieldSelector(net.minecraft.nbt.StringTag.TYPE, "Status"));
            inFlight++;
            try {
                level.getChunkSource().chunkMap.chunkScanner().scanChunk(new net.minecraft.world.level.ChunkPos(key), fields)
                        .whenComplete((v, t) -> {
                            boolean whole = false;
                            if (t == null && fields.getResult() instanceof CompoundTag c) {
                                whole = net.minecraft.world.level.chunk.ChunkStatus.byName(c.getString("Status"))
                                        == net.minecraft.world.level.chunk.ChunkStatus.FULL;
                            }
                            answers.add(new long[]{key, whole ? 1 : 0});
                        });
            } catch (RuntimeException e) {
                answers.add(new long[]{key, 0});
            }
        }

        void letGo(ServerLevel level) {
            for (long key : held.keySet()) tickets(level, key, false);
            held.clear();
        }
    }

    /** Ticks still to wait before the next chunk, and the server's average tick past which none is done, ms. */
    private static int rest;
    private static final double PACE_MSPT = 40.0;

    /** What the eruption left on a chunk, the parts asked for, in the order it came: wave, current, collapse, ash. */
    private static void apply(ServerLevel level, Kept k, int cx, int cz, double ox, double oz, int todo, int jolts) {
        RandomSource rng = level.getRandom();
        if ((todo & SHOCK) != 0) CalderaShock.sweep(level, cx, cz, ox, oz);
        if ((todo & CURRENT) != 0) {
            java.util.BitSet swept = k.partly != null ? k.partly.remove(key(cx, cz)) : null;
            CalderaFallout.sweepRest(level, cx, cz, ox, oz, finalFront(), k.turn, swept, rng);
        }
        if ((todo & COLLAPSE) != 0) {
            CalderaCollapse.sinkWhole(level, cx, cz, ox, oz, k.seed, k.scale, k.turn, jolts);
        }
        // After the collapse, which carries the water down with the ground, and before the ash, laid on the dry bed.
        if ((todo & BOIL) != 0) CalderaBoil.boil(level, cx, cz, ox, oz, k.scale, k.turn, false);
        if ((todo & ASH) != 0 && GeyserConfig.VOLCANIC_ASHFALL.get()) {
            // The umbrella's middle carried downwind as it was while it rained ash, and its full reach.
            double drift = 4_000;
            double ux = ox + k.windX * drift * 0.55, uz = oz + k.windZ * drift * 0.55;
            double umbrella = CalderaTimeline.UMBRELLA_RADIUS * CalderaTimeline.at(CalderaTimeline.DURATION).umbrella();
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int x = cx * 16 + dx, z = cz * 16 + dz;
                    double rate = CalderaFallout.ashRate(
                            AshSky.umbrellaDistance(x - ux, z - uz, k.windX * drift, k.windZ * drift, umbrella), umbrella);
                    int layers = (int) Math.round(ASH_MOST * rate * (0.75 + 0.5 * rng.nextDouble()));
                    if (layers <= 0 || TerrainProbe.hasFluidAbove(level, x, z)) continue;
                    int g = TerrainProbe.groundY(level, x, z);
                    if (g == Integer.MIN_VALUE) continue;
                    VolcanoEruption.layAsh(level, x, g, z, layers);
                }
            }
        }
    }
}
