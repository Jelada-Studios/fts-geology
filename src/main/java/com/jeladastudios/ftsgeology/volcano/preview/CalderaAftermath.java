package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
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

    /** The parts: the pressure wave, the current, the floor's collapse, the ash fall. */
    static final int SHOCK = 1, CURRENT = 2, COLLAPSE = 4, ASH = 8;
    /** How far out its ash is laid on land loaded later, blocks: further, it is a dusting the weather takes. */
    private static final double ASH_REACH = 5_000;
    /** Ash layers laid nearest the vent over the half hour, at most: about what a player beside it sees settle. */
    private static final int ASH_MOST = 8;
    /** Eruptions kept with a world, the oldest let go past that. */
    private static final int KEPT = 4;

    private static final LongArrayFIFOQueue QUEUE = new LongArrayFIFOQueue();
    private static final LongOpenHashSet QUEUED = new LongOpenHashSet();

    private CalderaAftermath() {}

    /** One eruption kept: where, its seed, when it started, its wind; and what each chunk of it has had. */
    static final class Kept {
        final BlockPos origin;
        final long seed, start;
        final float windX, windZ, scale, turn;
        final Long2ByteOpenHashMap done = new Long2ByteOpenHashMap();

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
                long[] keys = e.getLongArray("Chunks");
                byte[] parts = e.getByteArray("Parts");
                for (int i = 0; i < Math.min(keys.length, parts.length); i++) k.done.put(keys[i], parts[i]);
                s.kept.add(k);
            }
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

    /** {@code /geology caldera_preview stop}: an eruption stopped by hand leaves no aftermath on land loaded later. */
    static void forget(ServerLevel level, CalderaPreviewPacket p) {
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        Store s = store(level);
        if (s.kept.removeIf(k -> k.is(p))) s.setDirty();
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
        // The chunk's nearest corner to the vent.
        double nx = Math.max(cx * 16 - ox, Math.min(0, cx * 16 + 15 - ox));
        double nz = Math.max(cz * 16 - oz, Math.min(0, cz * 16 + 15 - oz));
        int parts = 0;
        if (Math.hypot(nx, nz) <= CalderaShock.REACH) parts |= SHOCK;
        if (CalderaFallout.inCurrent(nx, nz, finalFront()) <= CalderaFallout.BEHIND) parts |= CURRENT;
        // The ring the nearest corner falls in, or the middle of the chunk for a turned one.
        double cmx = cx * 16 + 8 - ox, cmz = cz * 16 + 8 - oz;
        if (Math.min(CalderaCollapse.inRing(nx, nz, scale, turn), CalderaCollapse.inRing(cmx, cmz, scale, turn) - 0.02) < 0.96) parts |= COLLAPSE;
        if (Math.hypot(nx, nz) <= ASH_REACH) parts |= ASH;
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
            int want = parts(cx, cz, k.origin.getX() + 0.5, k.origin.getZ() + 0.5, k.scale, k.turn);
            if (want == 0 || (k.done.get(key(cx, cz)) & want) == want) continue;
            long key = key(cx, cz);
            if (QUEUED.add(key)) QUEUE.enqueue(key);
            return;
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!Level.OVERWORLD.equals(level.dimension()) || QUEUE.isEmpty()) return;
        // Paced by its own cost: a chunk sunk thirty blocks and buried takes tens of milliseconds, so after each the
        // next waits a tick for every five it took, and none comes while the server is behind.
        if (rest > 0) {
            rest--;
            return;
        }
        if (level.getServer().getAverageTickTime() > PACE_MSPT) return;
        long began = System.nanoTime();
        long key = QUEUE.dequeueLong();
        QUEUED.remove(key);
        int cx = (int) (key >> 32), cz = (int) key;
        if (!level.hasChunk(cx, cz)) return;
        Store s = store(level);
        long now = level.getGameTime();
        for (Kept k : s.kept) {
            if (now < k.start + CalderaTimeline.DURATION) continue;
            double ox = k.origin.getX() + 0.5, oz = k.origin.getZ() + 0.5;
            int want = parts(cx, cz, ox, oz, k.scale, k.turn), had = k.done.get(key);
            int todo = want & ~had;
            if (todo == 0) continue;
            apply(level, k, cx, cz, ox, oz, todo);
            k.done.put(key, (byte) (had | todo));
            s.setDirty();
        }
        rest = (int) Math.min(40, (System.nanoTime() - began) / 5_000_000L);
    }

    /** Ticks still to wait before the next chunk, and the server's average tick past which none is done, ms. */
    private static int rest;
    private static final double PACE_MSPT = 40.0;

    /** What the eruption left on a chunk, the parts asked for, in the order it came: wave, current, collapse, ash. */
    private static void apply(ServerLevel level, Kept k, int cx, int cz, double ox, double oz, int todo) {
        RandomSource rng = level.getRandom();
        if ((todo & SHOCK) != 0) CalderaShock.sweep(level, cx, cz, ox, oz);
        if ((todo & CURRENT) != 0) {
            CalderaFallout.sweepAll(level, cx, cz, ox, oz, finalFront(), rng);
        }
        if ((todo & COLLAPSE) != 0) {
            CalderaCollapse.sinkWhole(level, cx, cz, ox, oz, k.seed, k.scale, k.turn);
        }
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
