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

    /** An eruption begins: kept with the world (with its impacts on), so land loaded after it is given its share. */
    static void begin(ServerLevel level, CalderaPreviewPacket p) {
        if (!GeyserConfig.CALDERA_PREVIEW_IMPACTS.get() || !Level.OVERWORLD.equals(level.dimension())) return;
        Store s = store(level);
        s.kept.removeIf(k -> k.is(p));
        s.kept.add(new Kept(p.origin(), p.seed(), p.startTick(), p.windX(), p.windZ(), p.ringScale(), (float) p.turn()));
        while (s.kept.size() > KEPT) s.kept.remove(0);
        publish(s);
        s.setDirty();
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
                GeyserConfig.CALDERA_BOMB_AMOUNT.get().floatValue());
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
        long best = 0;
        double bestD = Double.MAX_VALUE;
        boolean any = false;
        for (it.unimi.dsi.fastutil.longs.LongIterator it = QUEUED.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            int cx = (int) (key >> 32), cz = (int) key;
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
        QUEUED.remove(best);
        return best;
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!Level.OVERWORLD.equals(level.dimension()) || QUEUED.isEmpty()) return;
        // Paced by its own cost: a chunk sunk thirty blocks and buried takes tens of milliseconds, so after each the
        // next waits a tick for every five it took; while the server is behind, a tick for every one. It never stops
        // for a slow server: a heavy pack's server is behind all the time, and its villages would stand for good.
        if (rest > 0) {
            rest--;
            return;
        }
        long began = System.nanoTime();
        long key = nearest(level);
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
                    double rate = CalderaFallout.ashRate(Math.hypot(x - ux, z - uz), umbrella);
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
