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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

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
 *
 * <p>A large stratovolcano's Plinian eruption (EruptionProfile.PLINIAN, plinianAftermath) is kept so too: its current
 * runs out some two kilometres by one down the mountain, five times as far as a player's view, and without this the land
 * past the view was left green for good, a straight edge of chunks on its flank. Each kept eruption knows its kind, and
 * every reach, the current's front and its ash are its own profile's ({@link #parts}, {@link #apply}); what only a
 * caldera has (its floor's collapse, the water boiled off its ring, its scene taken up again after a restart, the magma
 * field's spent reservoir, Yellowstone's command) is read from a caldera's record only.</p>
 */
@EventBusSubscriber(modid = GeysersMod.MODID)
public final class CalderaAftermath {

    /** The parts: the pressure wave, the current, the floor's collapse, the ash fall; and the water boiled off (bit 6). */
    static final int SHOCK = 1, CURRENT = 2, COLLAPSE = 4, ASH = 8, BOIL = 0x40;
    /**
     * Not a part but a debt (bit 7): the collapse left columns of the chunk standing for a player's build on them
     * (CalderaCollapse.lower), kept in {@link Kept#held}; the chunk is looked at again each time it is loaded, and the
     * columns nothing holds any more go down the rest of the way ({@link #settleHeld}).
     */
    static final int HELD = 0x80;
    /** No held columns. */
    private static final int[] NONE = new int[0];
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

    /** One eruption kept: what kind, where, its seed, when it started, its wind; and what each chunk of it has had. */
    static final class Kept {
        /** A caldera's (Yellowstone's, the preview's) or a stratovolcano's Plinian one: saved as "Kind". */
        final EruptionProfile.Kind kind;
        final BlockPos origin;
        final long seed, start;
        final float windX, windZ, scale, turn;
        /**
         * Kept again by hand after the eruption ran with a jar that did not keep it ({@code /geology plinian
         * aftermath}): what each chunk had live is not known, so a chunk whose ground is mostly under ash already is
         * taken for done ({@link #looksDone}).
         */
        boolean repair;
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
        /**
         * The columns the collapse left standing for a player's build, by chunk: each its place in the chunk and the
         * jolts it has had (CalderaCollapse.pack). Saved as "Held"; a chunk with any has {@link #HELD} in its parts.
         */
        final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<int[]> held = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();

        Kept(BlockPos origin, long seed, long start, float windX, float windZ, float scale, float turn) {
            this(EruptionProfile.Kind.CALDERA, origin, seed, start, windX, windZ, scale, turn);
        }

        Kept(EruptionProfile.Kind kind, BlockPos origin, long seed, long start, float windX, float windZ, float scale,
             float turn) {
            this.kind = kind;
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

        /** Its sizes and clock. */
        EruptionProfile profile() {
            return EruptionProfile.of(kind);
        }

        /** Whether its scene is over by the world's clock {@code now}. */
        boolean over(long now) {
            return now >= start + profile().duration();
        }

        /** Whether it is worked on at all: a Plinian one's only with plinianAftermath on. */
        boolean active() {
            return kind == EruptionProfile.Kind.CALDERA || GeyserConfig.PLINIAN_AFTERMATH.get();
        }

        /** Its name in the log. */
        String what() {
            return kind == EruptionProfile.Kind.PLINIAN ? "Plinian eruption" : "Caldera eruption";
        }
    }

    /**
     * The kind of a saved eruption: a caldera's for one saved before kinds were kept (all were then); null for one this
     * jar does not know, or one that is never kept (a summit's), which is let go rather than taken for a caldera's.
     */
    static EruptionProfile.Kind kindOf(CompoundTag e) {
        if (!e.contains("Kind")) return EruptionProfile.Kind.CALDERA;
        try {
            EruptionProfile.Kind kind = EruptionProfile.Kind.valueOf(e.getString("Kind"));
            return EruptionProfile.of(kind).aftermath() ? kind : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * The oldest of a kind let go past {@link #KEPT} of it: each kind counted alone, so a run of Plinian eruptions never
     * pushes Yellowstone's record out (nor the other way round).
     */
    static void evict(List<Kept> kept, EruptionProfile.Kind kind) {
        int n = 0;
        for (Kept k : kept) if (k.kind == kind) n++;
        for (java.util.Iterator<Kept> it = kept.iterator(); it.hasNext() && n > KEPT; ) {
            if (it.next().kind == kind) {
                it.remove();
                n--;
            }
        }
    }

    /**
     * The list a record is saved under: a caldera's in "Eruptions", any other kind's (a Plinian one's) in "Plinian". A
     * jar from before kinds were kept reads every record of "Eruptions" as a caldera's, and a Plinian eruption read so
     * was given a caldera's ring collapse and its boiled rivers; it never reads "Plinian". Records this jar's last
     * versions saved with their kind inside "Eruptions" are still read as what they are.
     */
    static String listOf(EruptionProfile.Kind kind) {
        return kind == EruptionProfile.Kind.CALDERA ? "Eruptions" : "Plinian";
    }

    /** Eruptions stopped by hand or cut off by another, kept so that none of them is kept again by hand. */
    static final int STOPPED_KEPT = 16;

    static final class Store extends SavedData {
        final List<Kept> kept = new ArrayList<>();
        /**
         * The eruptions stopped by hand or cut off by another while they ran, as seed and start tick in turn, the
         * latest {@link #STOPPED_KEPT}: {@code /geology plinian aftermath} refuses them. Their record was let go, but
         * SummitBlast's of the summit stayed, and the aftermath of an eruption that never ran its course was rebuilt.
         */
        final it.unimi.dsi.fastutil.longs.LongArrayList stopped = new it.unimi.dsi.fastutil.longs.LongArrayList();

        /** Notes an eruption as stopped, the oldest note let go past {@link #STOPPED_KEPT}. */
        void stopped(long seed, long start) {
            if (wasStopped(seed, start)) return;
            stopped.add(seed);
            stopped.add(start);
            while (stopped.size() > 2 * STOPPED_KEPT) stopped.removeElements(0, 2);
        }

        boolean wasStopped(long seed, long start) {
            for (int i = 0; i + 1 < stopped.size(); i += 2) {
                if (stopped.getLong(i) == seed && stopped.getLong(i + 1) == start) return true;
            }
            return false;
        }

        static Store load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            Store s = new Store();
            List<Tag> all = new ArrayList<>(tag.getList("Eruptions", Tag.TAG_COMPOUND));
            all.addAll(tag.getList("Plinian", Tag.TAG_COMPOUND));
            for (Tag t : all) {
                CompoundTag e = (CompoundTag) t;
                EruptionProfile.Kind kind = kindOf(e);
                if (kind == null) continue;
                Kept k = new Kept(kind, BlockPos.of(e.getLong("Origin")), e.getLong("Seed"), e.getLong("Start"),
                        e.getFloat("WindX"), e.getFloat("WindZ"), e.contains("Scale") ? e.getFloat("Scale") : 1f, e.getFloat("Turn"));
                k.turnedCurrent = e.getBoolean("Current2");
                k.backDone = e.getBoolean("BackDone");
                k.repair = e.getBoolean("Repair");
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
                loadHeld(e.getList("Held", Tag.TAG_COMPOUND), k);
                s.kept.add(k);
            }
            // In the order begun, as they are kept, the two lists read one after the other (a stable sort: records begun
            // at the same tick keep their order).
            s.kept.sort(java.util.Comparator.comparingLong(k -> k.start));
            long[] stopped = tag.getLongArray("Stopped");
            for (int i = 0; i + 1 < stopped.length; i += 2) s.stopped(stopped[i], stopped[i + 1]);
            publish(s);
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            ListTag list = new ListTag(), plinian = new ListTag();
            for (Kept k : kept) {
                CompoundTag e = new CompoundTag();
                e.putString("Kind", k.kind.name());
                e.putLong("Origin", k.origin.asLong());
                e.putLong("Seed", k.seed);
                e.putLong("Start", k.start);
                e.putFloat("WindX", k.windX);
                e.putFloat("WindZ", k.windZ);
                e.putFloat("Scale", k.scale);
                e.putFloat("Turn", k.turn);
                e.putBoolean("Current2", k.turnedCurrent);
                e.putBoolean("BackDone", k.backDone);
                if (k.repair) e.putBoolean("Repair", true);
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
                if (!k.held.isEmpty()) e.put("Held", saveHeld(k));
                (listOf(k.kind).equals("Eruptions") ? list : plinian).add(e);
            }
            tag.put("Eruptions", list);
            if (!plinian.isEmpty()) tag.put("Plinian", plinian);
            if (!stopped.isEmpty()) tag.putLongArray("Stopped", stopped.toLongArray());
            return tag;
        }
    }

    /**
     * A kept eruption's held columns as saved: a compound a chunk, "C" its key and "H" its columns (CalderaCollapse.pack,
     * an int each), only chunks with any; a few hundred bytes for a caldera with a village or two on its floor.
     */
    static ListTag saveHeld(Kept k) {
        ListTag out = new ListTag();
        for (var en : k.held.long2ObjectEntrySet()) {
            if (en.getValue().length == 0) continue;
            CompoundTag c = new CompoundTag();
            c.putLong("C", en.getLongKey());
            c.putIntArray("H", en.getValue());
            out.add(c);
        }
        return out;
    }

    /** Reads them back, each chunk with any marked {@link #HELD} (a record saved without the bit gets it here). */
    static void loadHeld(ListTag list, Kept k) {
        for (Tag t : list) {
            CompoundTag c = (CompoundTag) t;
            int[] cols = c.getIntArray("H");
            if (cols.length == 0) continue;
            long key = c.getLong("C");
            k.held.put(key, cols);
            k.done.put(key, (byte) (k.done.get(key) | HELD));
        }
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Store::new, Store::load), "fts_geology_caldera_aftermath");
    }

    /**
     * An eruption begins: kept with the world (with its impacts on), so land loaded after it is given its share.
     * Whether it was kept; one that was not is kept while it runs by LiveEruption instead.
     */
    static boolean begin(ServerLevel level, CalderaPreviewPacket p) {
        if (!GeyserConfig.CALDERA_PREVIEW_IMPACTS.get() || !Level.OVERWORLD.equals(level.dimension())) return false;
        if (!p.profile().aftermath()) return false;
        if (p.kind() == EruptionProfile.Kind.PLINIAN && !GeyserConfig.PLINIAN_AFTERMATH.get()) return false;
        Store s = store(level);
        s.kept.removeIf(k -> k.is(p));
        Kept made = new Kept(p.kind(), p.origin(), p.seed(), p.startTick(), p.windX(), p.windZ(), p.ringScale(),
                (float) p.turn());
        made.marks = p.marks();
        s.kept.add(made);
        evict(s.kept, made.kind);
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
        // A caldera's: the command reads the caldera's current.
        Kept k = null;
        for (int i = all.size() - 1; i >= 0 && k == null; i--) {
            if (all.get(i).kind == EruptionProfile.Kind.CALDERA) k = all.get(i);
        }
        if (k == null) return null;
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

    /** The columns of a chunk the collapse left standing for a player's build while the eruption ran (none if not kept). */
    static int[] heldColumns(ServerLevel level, CalderaPreviewPacket p, int cx, int cz) {
        Kept k = kept(level, p);
        if (k == null) return NONE;
        int[] h = k.held.get(key(cx, cz));
        return h == null ? NONE : h;
    }

    /** The columns of a chunk held now, after a jolt or a look again: kept, or let go with the chunk's {@link #HELD}. */
    static void holdColumns(ServerLevel level, CalderaPreviewPacket p, int cx, int cz, int[] held) {
        Kept k = kept(level, p);
        if (k == null) return;
        if (setHeld(k, cx, cz, held)) store(level).setDirty();
    }

    /** The chunks with held columns, for the live look again once the last jolt is in (CalderaCollapse.settleNext). */
    static it.unimi.dsi.fastutil.longs.LongArrayList heldChunks(ServerLevel level, CalderaPreviewPacket p) {
        Kept k = kept(level, p);
        return k == null ? new it.unimi.dsi.fastutil.longs.LongArrayList()
                : new it.unimi.dsi.fastutil.longs.LongArrayList(k.held.keySet());
    }

    /** A chunk's held columns set, its {@link #HELD} with them; whether anything changed. */
    static boolean setHeld(Kept k, int cx, int cz, int[] held) {
        long key = key(cx, cz);
        byte was = k.done.get(key);
        int[] old = k.held.get(key);
        if (held == null || held.length == 0) {
            if (old == null && (was & HELD) == 0) return false;
            k.held.remove(key);
            if ((was & HELD) != 0) k.done.put(key, (byte) (was & ~HELD));
            return true;
        }
        if (old != null && java.util.Arrays.equals(old, held) && (was & HELD) != 0) return false;
        k.held.put(key, held);
        k.done.put(key, (byte) (was | HELD));
        return true;
    }

    /**
     * A chunk's held columns looked at again (its ring loaded): each a build no longer holds goes down the jolts it
     * missed and is floored if the chunk was, the rest kept.
     */
    private static void settleHeld(ServerLevel level, Store s, Kept k, int cx, int cz) {
        long key = key(cx, cz);
        int[] h = k.held.get(key);
        int had = k.done.get(key);
        if (h != null && h.length > 0 && k.profile().collapse()) {
            h = CalderaCollapse.settle(level, cx, cz, k.origin.getX() + 0.5, k.origin.getZ() + 0.5, k.seed, k.scale, k.turn,
                    joltsOf(had), (had & COLLAPSE) != 0, h);
        } else {
            h = NONE;
        }
        if (setHeld(k, cx, cz, h)) s.setDirty();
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
            // A caldera's only: a stratovolcano's boils no ring, and its rivers run on.
            if (!k.profile().boil()) continue;
            // From the main blast: before the water is boiled off, nothing is to lay it again there.
            if (now < k.start + CalderaTimeline.IGNITION_TICK) continue;
            double dx = x + 0.5 - (k.origin.getX() + 0.5), dz = z + 0.5 - (k.origin.getZ() + 0.5);
            if (CalderaCollapse.inRing(dx, dz, k.scale, k.turn) < CalderaBoil.RING) return true;
        }
        return false;
    }

    /**
     * The kept calderas' places and starts ({x, z, start} in turn), for readers off the server's thread: written on it
     * whenever the record changes, read without waiting on it. A Plinian eruption's is not among them: no caldera's
     * reservoir was emptied by it.
     */
    private static volatile long[] ERUPTED = new long[0];

    private static void publish(Store s) {
        it.unimi.dsi.fastutil.longs.LongArrayList e = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (Kept k : s.kept) {
            if (k.kind != EruptionProfile.Kind.CALDERA) continue;
            e.add(k.origin.getX());
            e.add(k.origin.getZ());
            e.add(k.start);
        }
        ERUPTED = e.toLongArray();
    }

    @SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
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
            // A caldera's only: a Plinian one's scene comes back from LiveEruption, as what it is.
            if (!k.profile().resumesFromAftermath()) continue;
            if (now >= k.start && !k.over(now)) found = k;
        }
        if (found == null) return null;
        return new CalderaPreviewPacket(level.dimension().location(), found.origin, found.start, found.seed,
                found.windX, found.windZ, true, found.scale, found.turn,
                GeyserConfig.CALDERA_BOMB_AMOUNT.get().floatValue(), found.marks);
    }

    /** Whether {@link #resume} would take a caldera's eruption up again in this level now (it changes nothing). */
    static boolean pending(ServerLevel level) {
        if (!Level.OVERWORLD.equals(level.dimension())) return false;
        long now = level.getGameTime();
        for (Kept k : store(level).kept) {
            if (k.profile().resumesFromAftermath() && now >= k.start && !k.over(now)) return true;
        }
        return false;
    }

    /** {@code /geology caldera_preview stop}: an eruption stopped by hand leaves no aftermath on land loaded later. */
    static void forget(ServerLevel level, CalderaPreviewPacket p) {
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        Store s = store(level);
        boolean was = s.kept.removeIf(k -> k.is(p));
        // Noted whether it was kept or not (a Plinian one with plinianAftermath off): never to be kept again by hand.
        s.stopped(p.seed(), p.startTick());
        s.setDirty();
        if (was) publish(s);
    }

    /**
     * {@code /geology plinian aftermath}: the Plinian eruption of the blown summit nearest the command kept with the
     * world again, for a world where it ran with a jar that did not keep it, so its current and ash were left on only the
     * land round the players, a straight edge of green past their view. Rebuilt from SummitBlast's record of the summit
     * (its place, the eruption's seed, the main blast's tick: the scene began its ignition earlier; never scaled, never
     * turned), its wind the weather's then. What each chunk had live is not known: one mostly under ash already is taken
     * for done ({@link Kept#repair}); the rest is finished as it is loaded, and in the background.
     *
     * @return 1 if it was kept, else 0
     */
    public static int repairPlinian(net.minecraft.commands.CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (!Level.OVERWORLD.equals(level.dimension()) || !GeyserConfig.CALDERA_PREVIEW_IMPACTS.get()
                || !GeyserConfig.PLINIAN_AFTERMATH.get()) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.plinian.aftermath.off"));
            return 0;
        }
        double px = source.getPosition().x, pz = source.getPosition().z;
        SummitBlast.Blown best = null;
        for (SummitBlast.Blown b : SummitBlast.Store.of(level).all) {
            if (best == null || Math.hypot(b.x - px, b.z - pz) < Math.hypot(best.x - px, best.z - pz)) best = b;
        }
        if (best == null) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.plinian.aftermath.none"));
            return 0;
        }
        EruptionProfile p = EruptionProfile.PLINIAN;
        long start = best.at - p.ignition(), now = level.getGameTime();
        int x = best.x, z = best.z;
        if (now < start + p.duration()) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.plinian.aftermath.running", x, z));
            return 0;
        }
        Store s = store(level);
        // Stopped by hand or cut off by another before it ran its course: it left no aftermath to rebuild.
        if (s.wasStopped(best.seed, start)) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.plinian.aftermath.stopped", x, z));
            return 0;
        }
        for (Kept k : s.kept) {
            if (k.seed == best.seed && k.start == start) {
                source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.plinian.aftermath.kept", x, z));
                return 0;
            }
        }
        double[] wind = com.jeladastudios.ftsgeology.weather.Atmosphere.windAt(level, x, z, start);
        // The wind of that hour as this mod's own weather had it: under PMWeather the eruption blew on PMWeather's
        // wind, which is not kept, so the ash rebuilt may lie another way than it was seen to fall.
        if (com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.serverYields()) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(
                    "Plinian aftermath at {} {} rebuilt with this mod's own wind: PMWeather's wind of that hour is not kept", x, z);
        }
        Kept made = new Kept(EruptionProfile.Kind.PLINIAN, new BlockPos(x, best.top, z), best.seed, start,
                (float) wind[0], (float) wind[1], 1f, 0f);
        made.repair = true;
        // In the order begun, as they are kept.
        int at = s.kept.size();
        while (at > 0 && s.kept.get(at - 1).start > start) at--;
        s.kept.add(at, made);
        evict(s.kept, made.kind);
        // Older than the Plinian eruptions kept: let go again at once, nothing changed.
        if (!s.kept.contains(made)) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.plinian.aftermath.old", x, z, KEPT));
            return 0;
        }
        publish(s);
        s.setDirty();
        considerLoaded(level);
        int far = (int) Math.round(Math.hypot(x - px, z - pz));
        GeysersMod.LOGGER.info("Plinian eruption at {} kept again by hand for its aftermath: begun at tick {}, seed {}",
                made.origin, start, best.seed);
        source.sendSuccess(() -> net.minecraft.network.chat.Component.translatable(
                "command.fts_geology.plinian.aftermath.start", x, z, far), true);
        return 1;
    }

    /** How far round the command {@code /geology yellowstone fixpillars} looks by default, blocks; and the most. */
    static final int PILLAR_RADIUS = 256, PILLAR_RADIUS_MOST = 1024;
    /** Rounds of the pillar search: a pillar wider than two columns is let down from its corners in, a round each. */
    private static final int PILLAR_ROUNDS = 3;

    /** {@code /geology yellowstone fixpillars [radius]}, for an operator. */
    static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> fixPillarsCommand() {
        return net.minecraft.commands.Commands.literal("fixpillars").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                .executes(ctx -> fixPillars(ctx.getSource(), PILLAR_RADIUS))
                .then(net.minecraft.commands.Commands.argument("radius",
                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(16, PILLAR_RADIUS_MOST))
                        .executes(ctx -> fixPillars(ctx.getSource(),
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "radius"))));
    }

    /**
     * {@code /geology yellowstone fixpillars [radius]}: the pillars an older jar left standing on Yellowstone's sunken
     * floor let down, for a world that has them. That jar held a column for good wherever any player's mark lay in its
     * top fifty blocks (a torch down a mine, a block burnt off without a break), and single columns of the old ground
     * stood thirty blocks over the floor. In the loaded chunks round the command whose collapse is done, inside the
     * ring: the held columns kept with the world looked at again first ({@link #settleHeld}), then each column standing
     * as a pillar over its eight neighbours (CalderaCollapse.fixPillars) and not held by a build of a player's let down
     * to their ground, a few rounds. Only loaded land, each chunk with the ring round it loaded: nothing is loaded for it.
     * Only from the overworld, where the floor is: from another dimension its place would be read on the wrong land.
     *
     * @return the columns let down
     */
    static int fixPillars(net.minecraft.commands.CommandSourceStack source, int radius) {
        ServerLevel level = source.getServer().overworld();
        // Yellowstone's floor is the overworld's: the command's place read in another dimension is not on it.
        if (source.getLevel() != level) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.yellowstone.fixpillars.overworld"));
            return 0;
        }
        Store s = store(level);
        Kept k = null;
        for (int i = s.kept.size() - 1; i >= 0 && k == null; i--) {
            if (s.kept.get(i).kind == EruptionProfile.Kind.CALDERA) k = s.kept.get(i);
        }
        if (k == null) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.yellowstone.fixpillars.none"));
            return 0;
        }
        if (!k.over(level.getGameTime())) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.yellowstone.fixpillars.running"));
            return 0;
        }
        double ox = k.origin.getX() + 0.5, oz = k.origin.getZ() + 0.5;
        double px = source.getPosition().x, pz = source.getPosition().z;
        int c0x = (int) Math.floor((px - radius) / 16), c1x = (int) Math.floor((px + radius) / 16);
        int c0z = (int) Math.floor((pz - radius) / 16), c1z = (int) Math.floor((pz + radius) / 16);
        it.unimi.dsi.fastutil.longs.LongArrayList chunks = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int cx = c0x; cx <= c1x; cx++) {
            for (int cz = c0z; cz <= c1z; cz++) {
                if (Math.hypot(cx * 16 + 8 - px, cz * 16 + 8 - pz) > radius + 12) continue;
                if ((k.done.get(key(cx, cz)) & COLLAPSE) == 0) continue;
                if (!CalderaCollapse.reaches(cx, cz, ox, oz, k.scale, k.turn) || !Back.ringLoaded(level, cx, cz)) continue;
                chunks.add(key(cx, cz));
            }
        }
        long began = System.nanoTime();
        LongOpenHashSet changed = new LongOpenHashSet();
        int lowered = 0, held = 0;
        for (int round = 0; round < PILLAR_ROUNDS; round++) {
            int got = 0;
            held = 0;
            for (int i = 0; i < chunks.size(); i++) {
                long key = chunks.getLong(i);
                int cx = (int) (key >> 32), cz = (int) key;
                if (round == 0 && (k.done.get(key) & HELD) != 0) {
                    int[] before = k.held.get(key);
                    settleHeld(level, s, k, cx, cz);
                    int[] after = k.held.get(key);
                    int was = before == null ? 0 : before.length, now = after == null ? 0 : after.length;
                    if (now < was) {
                        got += was - now;
                        changed.add(key);
                    }
                }
                int[] r = CalderaCollapse.fixPillars(level, cx, cz, ox, oz, k.seed, k.scale, k.turn);
                got += r[0];
                held += r[1];
                if (r[0] > 0) changed.add(key);
            }
            lowered += got;
            if (got == 0) break;
        }
        // Distant Horizons' far view drawn again where the ground changed.
        for (long key : changed) {
            net.minecraft.world.level.chunk.LevelChunk c = level.getChunkSource().getChunkNow((int) (key >> 32), (int) key);
            if (c != null) com.jeladastudios.ftsgeology.compat.dh.DhChunkRefresh.refresh(level, c);
        }
        int n = lowered, h = held, all = chunks.size();
        GeysersMod.LOGGER.info("Yellowstone fixpillars at {}, {} (radius {}): {} columns let down in {} chunks, {} left on players' builds, {} ms",
                (int) px, (int) pz, radius, n, all, h, (System.nanoTime() - began) / 1_000_000);
        source.sendSuccess(() -> net.minecraft.network.chat.Component.translatable(
                "command.fts_geology.yellowstone.fixpillars.done", n, all, h), true);
        return n;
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
        return parts(cx, cz, ox, oz, scale, turn, turned, EruptionProfile.CALDERA);
    }

    /**
     * The same for an eruption of the profile's kind: its pressure wave out to its own reach, its current to its own
     * front, its ash to {@link #ASH_REACH} times its space; the collapse and the boiling only for one that has them (a
     * caldera's).
     */
    static int parts(int cx, int cz, double ox, double oz, double scale, double turn, boolean turned, EruptionProfile p) {
        // The chunk's nearest corner to the vent.
        double nx = Math.max(cx * 16 - ox, Math.min(0, cx * 16 + 15 - ox));
        double nz = Math.max(cz * 16 - oz, Math.min(0, cz * 16 + 15 - oz));
        double near = Math.hypot(nx, nz);
        int parts = 0;
        if (near <= p.shockReach()) parts |= SHOCK;
        // Out to where its wall touched: the edge it burnt and did not bury is the current's too.
        if (turned ? CalderaFallout.reaches(cx, cz, ox, oz, finalFront(p), turn)
                : CalderaFallout.legacyReaches(nx, nz, finalFront(p))) parts |= CURRENT;
        // The collapse wherever any column of the chunk may lie inside the ring (its outer step too).
        if (p.collapse() && CalderaCollapse.reaches(cx, cz, ox, oz, scale, turn)) parts |= COLLAPSE;
        if (near <= ASH_REACH * p.space()) parts |= ASH;
        if (p.boil() && CalderaBoil.reaches(cx, cz, ox, oz, scale, turn)) parts |= BOIL;
        return parts;
    }

    /**
     * Whether the umbrella's ash fell anywhere on a chunk (with its ashfall on), as {@link #apply} lays it: its nearest
     * corner under the umbrella at its fullest, carried downwind.
     */
    static boolean ashes(Kept k, int cx, int cz) {
        if (!GeyserConfig.VOLCANIC_ASHFALL.get() || (parts(k, cx, cz) & ASH) == 0) return false;
        EruptionProfile p = k.profile();
        double drift = 4_000 * p.space();
        double ux = k.origin.getX() + 0.5 + k.windX * drift * 0.55, uz = k.origin.getZ() + 0.5 + k.windZ * drift * 0.55;
        double umbrella = CalderaTimeline.UMBRELLA_RADIUS * CalderaTimeline.at(CalderaTimeline.DURATION).umbrella() * p.space();
        double nx = Math.max(cx * 16 - ux, Math.min(0, cx * 16 + 15 - ux));
        double nz = Math.max(cz * 16 - uz, Math.min(0, cz * 16 + 15 - uz));
        return AshSky.umbrellaDistance(nx, nz, k.windX * drift, k.windZ * drift, umbrella) < umbrella;
    }

    /** The parts a chunk lies in reach of for a kept eruption. */
    private static int parts(Kept k, int cx, int cz) {
        return parts(cx, cz, k.origin.getX() + 0.5, k.origin.getZ() + 0.5, k.scale, k.turn, k.turnedCurrent, k.profile());
    }

    /**
     * The current's front at the end of the scene, as the live sweep had it: the caldera's full reach (1) times the
     * eruption's space.
     */
    static double finalFront(EruptionProfile p) {
        return CalderaTimeline.at(CalderaTimeline.DURATION).front() * p.space();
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
            if (!k.over(now) || !k.active()) continue;
            int want = parts(k, cx, cz), had = k.done.get(key(cx, cz));
            // Done, unless columns of it were left standing for a build: looked at again at each load.
            if ((want == 0 || (had & want) == want) && (had & HELD) == 0) continue;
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
                // Let go before its turn came (a player flying on faster than the queue went): the background's, if it
                // runs, to go through again; else it waits for the chunk's next load.
                Back.dropped(level, cx, cz);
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
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel)) return;
        long t0 = System.nanoTime();
        try {
            tick(event);
        } finally {
            com.jeladastudios.ftsgeology.util.ServerReport.add(com.jeladastudios.ftsgeology.util.ServerReport.Part.SCENES, t0);
        }
    }

    private static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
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
            if (!k.over(now) || !k.active()) continue;
            finish(level, s, k, cx, cz);
        }
        long took = System.nanoTime() - began;
        boolean behind = level.getServer().getCurrentSmoothedTickTime() > PACE_MSPT;
        rest = (int) Math.min(behind ? 100 : 40, took / (behind ? 1_000_000L : 5_000_000L));
    }

    /**
     * What a kept eruption still owes a loaded chunk (its ring loaded), given and marked. One kept again by hand
     * ({@link Kept#repair}) takes a chunk mostly under ash already for one its scene went over, and only marks it. A
     * chunk with columns left standing for a build ({@link #HELD}) has them looked at again.
     */
    private static void finish(ServerLevel level, Store s, Kept k, int cx, int cz) {
        long key = key(cx, cz);
        int want = parts(k, cx, cz), had = k.done.get(key);
        int todo = want & ~had & ~HELD;
        boolean held = (had & HELD) != 0;
        if (todo == 0 && !held) return;
        if (todo != 0) {
            if (!(k.repair && looksDone(level, cx, cz))) {
                apply(level, k, cx, cz, k.origin.getX() + 0.5, k.origin.getZ() + 0.5, todo, joltsOf(had));
            }
            // Read again: the collapse (apply) keeps the columns it held, and the chunk's HELD with them.
            int now2 = k.done.get(key) | todo;
            if ((todo & COLLAPSE) != 0) now2 = (now2 & ~JOLT_MASK) | (CalderaCollapse.JOLTS << JOLT_SHIFT);
            k.done.put(key, (byte) now2);
            s.setDirty();
        }
        // Held before, and not just let down with the rest of the chunk (which looked at them again itself).
        if (held && (todo & COLLAPSE) == 0) settleHeld(level, s, k, cx, cz);
    }

    /** Columns of a chunk looked at for ash by {@link #looksDone}, on a grid this many blocks apart, and the fewest on land. */
    private static final int LOOK_STEP = 4, LOOK_LAND = 4;

    /**
     * Whether most of a chunk's ground is under volcanic ash already: an eruption kept again by hand takes it for one
     * its scene went over live. Sixteen columns on a grid, each its ground and the block over it; only this chunk read.
     */
    private static boolean looksDone(ServerLevel level, int cx, int cz) {
        net.minecraft.world.level.block.Block ash = com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int land = 0, ashed = 0;
        for (int dx = LOOK_STEP / 2; dx < 16; dx += LOOK_STEP) {
            for (int dz = LOOK_STEP / 2; dz < 16; dz += LOOK_STEP) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                if (TerrainProbe.hasFluidAbove(level, x, z)) continue;
                int g = TerrainProbe.groundY(level, x, z);
                if (g == Integer.MIN_VALUE) continue;
                land++;
                if (level.getBlockState(m.set(x, g, z)).is(ash) || level.getBlockState(m.set(x, g + 1, z)).is(ash)) ashed++;
            }
        }
        return mostAshed(land, ashed);
    }

    /** Whether {@code ashed} of {@code land} columns looked at is most of them, with enough land looked at to tell. */
    static boolean mostAshed(int land, int ashed) {
        return land >= LOOK_LAND && ashed * 2 > land;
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
        if (budget <= 0) {
            dropBack(level);
            return;
        }
        Store s = store(level);
        if (s.kept.isEmpty()) {
            dropBack(level);
            return;
        }
        long now = level.getGameTime();
        // Once the scene is over, as for land loaded later: while one runs, its own work goes on round the players.
        for (Kept c : s.kept) {
            if (!c.over(now)) return;
        }
        // The eruption begun last not yet gone through (a caldera's or a Plinian one's: one begun after another waits
        // its turn, not lost).
        Kept k = null;
        for (int i = s.kept.size() - 1; i >= 0 && k == null; i--) {
            Kept c = s.kept.get(i);
            if (!c.backDone && c.active()) k = c;
        }
        if (k == null) {
            dropBack(level);
            return;
        }
        Back b = BACK.get(level);
        if (b == null || b.k != k) {
            if (b != null) b.letGo(level);
            b = new Back(k);
            BACK.put(level, b);
        }
        if (b.order == null) b.order(level);
        b.grow(level);
        b.tick(level, budget, now);
        // The chunks passed by in a player's view or given up on, gone through once more after the rest, a while later.
        if (b.built && b.next >= b.order.size() && b.held.isEmpty() && b.again(now)) return;
        if (b.built && b.next >= b.order.size() && b.held.isEmpty()) {
            k.backDone = true;
            s.setDirty();
            GeysersMod.LOGGER.info("{} at {}: all its land gone through in the background, {} of {} chunks finished",
                    k.what(), k.origin, b.done, b.order.size());
        }
    }

    /**
     * The background work let go when there is none left to do (its eruption forgotten, let go past the kept ones, or
     * the work switched off): its tickets taken back and its chunks no longer counted as held, which kept them out of
     * the paced queue (Back.holds) for as long as the server ran.
     */
    private static void dropBack(ServerLevel level) {
        Back b = BACK.remove(level);
        if (b != null) b.letGo(level);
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
        /**
         * Chunks passed by in a player's view, or given up on as too slow to load, to be gone through again once the
         * rest is done ({@link #again}); and how many times that has been done, and the tick before which it waits.
         */
        final LongOpenHashSet later = new LongOpenHashSet();
        int rounds;
        long againAt = -1;
        /** How many times the chunks passed by are gone through again, and how long it waits before each, ticks. */
        static final int ROUNDS = 4, AGAIN_WAIT = 1200;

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
            // A stratovolcano's has no ring: its current's land only (grow).
            boolean ringed = k.profile().collapse();
            double reach = CalderaCollapse.RADIUS_X * k.scale + 32;
            int c0x = (int) Math.floor((ox - reach) / 16), c1x = (int) Math.floor((ox + reach) / 16);
            int c0z = (int) Math.floor((oz - reach) / 16), c1z = (int) Math.floor((oz + reach) / 16);
            java.util.List<double[]> ring = new ArrayList<>();
            LongOpenHashSet inRing = new LongOpenHashSet();
            for (int cx = c0x; cx <= c1x && ringed; cx++) {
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
            // Out to the current's own reach (a third of the caldera's for a Plinian eruption), and to where the
            // umbrella's ash fell: past the current its thin ash lay only on the land the players loaded, square to their
            // view, a hard edge in the grey a long way round (round 263).
            double front = finalFront(k.profile());
            int last = (int) Math.ceil((Math.max(Math.max(CalderaTimeline.FRONT_X, CalderaTimeline.FRONT_Z) * front,
                    ASH_REACH * k.profile().space()) + 32) / 16) + 1;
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
                        if (!CalderaFallout.reaches(cx, cz, ox, oz, front, k.turn) && !ashes(k, cx, cz)) continue;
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
            GeysersMod.LOGGER.info("{} at {}: {} chunks of its ring and {} under its current to finish while no one is there",
                    k.what(), k.origin, ringSize, order.size() - ringSize);
        }

        /** A chunk the queue of loaded land let go unloaded before doing it: gone through again after the rest. */
        static void dropped(ServerLevel level, int cx, int cz) {
            Back b = BACK.get(level);
            if (b == null) return;
            // Only one still owed something: the chunks round those the background held come and go by the hundred.
            int had = b.k.done.get(key(cx, cz));
            if ((parts(b.k, cx, cz) & ~had) == 0 && (had & HELD) == 0) return;
            b.later.add(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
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
                GeysersMod.LOGGER.info("{} at {}: chunks looked at {} of {}, finished in the background {}",
                        k.what(), k.origin, next, order.size(), done);
            }
            int steps = 0, nearer = 0;
            java.util.List<net.minecraft.server.level.ServerPlayer> players = level.players();
            while (holding < 3 && next < order.size() && steps++ < 1024) {
                // The waiting chunk nearest a player brought forward (a few a tick): someone coming back finds the land
                // round them finished first, not wherever the order had got to.
                if (!players.isEmpty() && nearer++ < 3) nearestForward(players);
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
            // Held chunks, all loaded round them, done: as many as the tick's milliseconds allow (the next ones wait a
            // tick for each the last took past them).
            long spent = 0;
            for (var e : held.long2LongEntrySet()) {
                if (e.getLongValue() < 0) continue;
                long key = e.getLongKey();
                int cx = net.minecraft.world.level.ChunkPos.getX(key), cz = net.minecraft.world.level.ChunkPos.getZ(key);
                // Taking too long (a slow disk, a server behind): given up for now, and tried again after the rest.
                if (now - e.getLongValue() > 1200) {
                    e.setValue(-now);
                    later.add(key);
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
                spent += took;
                if (done % 100 == 0) GeysersMod.LOGGER.info("{} at {}: {} of {} chunks finished in the background", k.what(), k.origin, done, order.size());
                if (spent >= budget * 1_000_000.0) {
                    rest = now + (long) Math.ceil(spent / (budget * 1_000_000.0));
                    break;
                }
            }
        }

        /** Chunks of the order looked at past the next one for one nearer a player. */
        static final int NEAR_WINDOW = 1024;

        /**
         * Of the next chunks in the order, the one nearest any player swapped to the front (the order's own sequence is
         * kept otherwise): only land not yet looked at, so nothing is done twice or passed by.
         */
        private void nearestForward(java.util.List<net.minecraft.server.level.ServerPlayer> players) {
            int end = Math.min(order.size(), next + NEAR_WINDOW);
            int best = -1;
            double bestD = Double.MAX_VALUE;
            for (int i = next; i < end; i++) {
                long key = order.getLong(i);
                double x = net.minecraft.world.level.ChunkPos.getX(key) * 16 + 8, z = net.minecraft.world.level.ChunkPos.getZ(key) * 16 + 8;
                for (net.minecraft.server.level.ServerPlayer p : players) {
                    double dx = x - p.getX(), dz = z - p.getZ(), d = dx * dx + dz * dz;
                    if (d < bestD) {
                        bestD = d;
                        best = i;
                    }
                }
            }
            if (best > next) {
                long a = order.getLong(next);
                order.set(next, order.getLong(best));
                order.set(best, a);
            }
        }

        /**
         * Whether the chunks passed by (in a player's view, or given up on) are gone through again now: once the rest is
         * done, a minute after the last time, a few times at most. Whether it was (the work is not over yet).
         */
        boolean again(long now) {
            if (later.isEmpty() || rounds >= ROUNDS) return false;
            if (againAt < 0) {
                againAt = now + AGAIN_WAIT;
                return true;
            }
            if (now < againAt) return true;
            rounds++;
            againAt = -1;
            for (long key : later) {
                // A chunk or one round it read as not saved whole (or still being asked) is asked again: it may have been
                // made and saved since, by a player flying past, and would be passed by again for good.
                int cx = net.minecraft.world.level.ChunkPos.getX(key), cz = net.minecraft.world.level.ChunkPos.getZ(key);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long n = net.minecraft.world.level.ChunkPos.asLong(cx + dx, cz + dz);
                        if (status.get(n) != 2) status.remove(n);
                    }
                }
                order.add(key);
            }
            later.clear();
            return true;
        }

        /** 1 to hold a chunk, -1 to pass it by, 0 to wait for its ring's status. */
        private int verdict(ServerLevel level, long key, int cx, int cz) {
            int had = k.done.get(key(cx, cz));
            int want = parts(k, cx, cz);
            if ((want & ~had) == 0 && (had & HELD) == 0) return -1;
            // In a player's view the queue of loaded land does it, once the chunk and its ring are loaded: it is put in
            // that queue, and looked at again after the rest in case it was let go unloaded first. One at the view's
            // edge never has its ring loaded while the player stays, and the queue cannot do it; passed by here as the
            // rest of the view was, it was never done, and a player's way through the ash left a straight strip of green
            // one chunk wide along it (round 263). It is held and done here as any other.
            if (seen(level, cx, cz) && ringLoaded(level, cx, cz)) {
                QUEUED.add(key(cx, cz));
                later.add(key);
                return -1;
            }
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
            CalderaAftermath.finish(level, store(level), k, cx, cz);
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
                                whole = net.minecraft.world.level.chunk.status.ChunkStatus.byName(c.getString("Status"))
                                        == net.minecraft.world.level.chunk.status.ChunkStatus.FULL;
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
        EruptionProfile p = k.profile();
        // The wave's own zones (a Plinian one's fells to 150 blocks, not the caldera's 900), as the live wave had them.
        if ((todo & SHOCK) != 0) CalderaShock.sweep(level, cx, cz, ox, oz, p);
        if ((todo & CURRENT) != 0) {
            java.util.BitSet swept = k.partly != null ? k.partly.remove(key(cx, cz)) : null;
            CalderaFallout.sweepRest(level, cx, cz, ox, oz, finalFront(p), p.space(), k.turn, swept, rng);
        }
        if ((todo & COLLAPSE) != 0) {
            int[] held = k.held.get(key(cx, cz));
            setHeld(k, cx, cz, CalderaCollapse.sinkWhole(level, cx, cz, ox, oz, k.seed, k.scale, k.turn, jolts,
                    held == null ? NONE : held));
        }
        // After the collapse, which carries the water down with the ground, and before the ash, laid on the dry bed.
        if ((todo & BOIL) != 0) CalderaBoil.boil(level, cx, cz, ox, oz, k.scale, k.turn, false);
        if ((todo & ASH) != 0 && GeyserConfig.VOLCANIC_ASHFALL.get()) {
            // The umbrella's middle carried downwind as it was while it rained ash, and its full reach (both the
            // eruption's own size).
            double drift = 4_000 * p.space();
            double ux = ox + k.windX * drift * 0.55, uz = oz + k.windZ * drift * 0.55;
            double umbrella = CalderaTimeline.UMBRELLA_RADIUS * CalderaTimeline.at(CalderaTimeline.DURATION).umbrella() * p.space();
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
