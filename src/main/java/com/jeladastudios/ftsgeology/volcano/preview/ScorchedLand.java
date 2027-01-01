// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.volcano.lava.GreenRule;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The ground an ordinary eruption scorches -- the strip along a lava flow, the grass a gas pocket kills, the bare way of a
 * lahar -- turns green again by the same clock as a great eruption's burnt land ({@link BurntLand}, {@link GreenRule}). A
 * great eruption's land is known from its record; of the small ones each column scorched is noted here as it is done, two
 * bits a column and one time a chunk, and forgotten as soon as it is green and its later plants stand.
 *
 * <p>A column scorched is always near living ground, so it greens among the first of its country. One that is lava, rock
 * or anything built by its time is left as it is, and so is one a player turned over. Only land loaded with the chunks
 * round it is touched, a few chunks a tick, each looked at again no sooner than its next column falls due.</p>
 */
public final class ScorchedLand {

    private ScorchedLand() {}

    private static final int DAY = 24000;
    /** Chunks asked in a tick, and chunks whose land is read in one. */
    private static final int LOOKS = 8, READS = 1;
    /** Columns changed in a look at a chunk near a player, and far from every one; ticks to the next look with work left. */
    private static final int NEAR_CHANGES = 3, CHANGES = 64, AGAIN = 60;
    /** The longest a chunk goes unasked, and how long one waits whose ground lies under ash or a tree's wreck, ticks. */
    private static final int LONGEST = 1200;
    /** How far a scorched column lies from living ground, as {@link GreenRule.Land} counts it. */
    private static final double IN = 2;
    /** Most chunks kept. */
    static final int MOST = 50_000;

    /** When each chunk is to be looked at again; the place in the list of them. */
    private static final Long2LongOpenHashMap NEXT = new Long2LongOpenHashMap();
    private static long[] ring = {};
    private static int place;

    /** The ground of a column was scorched just now by an ordinary eruption. Server thread, and the overworld only. */
    public static void scorched(ServerLevel level, int x, int z) {
        if (!Level.OVERWORLD.equals(level.dimension()) || !level.getServer().isSameThread()) return;
        store(level).note(CalderaAftermath.key(x >> 4, z >> 4), column(x, z), level.getGameTime());
    }

    /** A player turned this column over: it stays as they left it. */
    static void theirs(ServerLevel level, int x, int z) {
        Store s = store(level);
        long key = CalderaAftermath.key(x >> 4, z >> 4);
        if (s.lands.containsKey(key)) s.done(key, column(x, z));
    }

    /** A column's number in its chunk, as {@link BurntLand} counts them. */
    static int column(int x, int z) {
        return (x & 15) << 4 | z & 15;
    }

    /** Makes all of it so many ticks older ({@code /geology burntland age}). */
    static void age(ServerLevel level, long ticks) {
        Store s = store(level);
        for (long[] l : s.lands.values()) l[0] -= ticks;
        s.setDirty();
        NEXT.clear();
    }

    /** How many chunks hold scorched ground still to turn green. */
    static int chunks(ServerLevel level) {
        return store(level).lands.size();
    }

    /** Forgets what is worked out, for a server that goes. */
    static void clear() {
        NEXT.clear();
        ring = new long[0];
        place = 0;
    }

    static void tick(ServerLevel level, boolean hurry) {
        int days = GeyserConfig.BURNT_LAND_GREEN_DAYS.get();
        Store s = store(level);
        if (days <= 0 || s.lands.isEmpty()) return;
        long now = level.getGameTime();
        if (place >= ring.length) {
            ring = s.lands.keySet().toLongArray();
            // A chunk whose last scorched column a player dug away leaves the record elsewhere; its time goes with it.
            NEXT.keySet().retainAll(s.lands.keySet());
            place = 0;
        }
        for (int i = 0, read = 0; i < LOOKS && read < READS && place < ring.length; i++) {
            long key = ring[place++];
            long[] l = s.lands.get(key);
            if (l == null || now < NEXT.get(key)) continue;
            int cx = (int) (key >> 32), cz = (int) key;
            if (!level.hasChunk(cx, cz) || !CalderaAftermath.ringLoaded(level, cx, cz)) continue;
            read++;
            NEXT.put(key, now + green(level, s, key, l, now, days, !hurry && BurntLand.near(level, cx, cz) ? NEAR_CHANGES : CHANGES));
            if (!s.lands.containsKey(key)) NEXT.remove(key);
        }
    }

    /** Greens what is due of a chunk, {@code most} columns of it; the ticks until it is to be looked at again. */
    private static long green(ServerLevel level, Store s, long key, long[] l, long now, int days, int most) {
        int cx = (int) (key >> 32), cz = (int) key, did = 0;
        long seed = level.getSeed();
        double age = (now - l[0]) / ((double) DAY * days), soonest = LONGEST;
        LevelChunk chunk = level.getChunk(cx, cz);
        BurntLand.Ground land = new BurntLand.Ground(level, cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // Begun at another column each time, so that what is made up slowly does not come in rows.
        int from = (int) (now * 7 & 255);
        for (int i = 0; i < 256; i++) {
            int c = (from + i * 109) & 255;
            boolean stands = Store.has(l, 256 + c);
            if (!stands && !Store.has(l, c)) continue;
            int x = cx * 16 + (c >> 4), z = cz * 16 + (c & 15);
            Biome biome = land.biome(level, x, z);
            double due = GreenRule.due(seed, x, z, new GreenRule.Land(IN, 0, land.wet(c), land.steep(c), GreenRule.climate(
                    biome.getBaseTemperature(), biome.getModifiedClimateSettings().downfall(), biome.hasPrecipitation())))
                    + (stands ? GreenRule.GROWN : 0);
            if (age < due) {
                soonest = Math.min(soonest, (due - age) * DAY * days);
                continue;
            }
            if (did >= most) return AGAIN;
            BlockPos ground = new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15), z);
            BlockPos above = ground.above();
            BlockState at = chunk.getBlockState(ground), over = chunk.getBlockState(above);
            // Nothing grows under ash or a tree's wreck: asked again later.
            if (BurntLand.covered(at) || BurntLand.covered(over)) continue;
            boolean own = PlayerBuilt.contains(level, ground) || PlayerBuilt.contains(level, above);
            if (stands || own) {
                if (!own && BurntLand.later(level, seed, ground, at, over)) did++;
                s.done(key, c);
            } else if (BurntLand.sprout(level, seed, ground, at, over, m)) {
                did++;
                s.stands(key, c);
            } else {
                s.done(key, c);
            }
        }
        return Math.max(AGAIN, (long) soonest);
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_scorched_land");
    }

    /** The columns still to green, by chunk: the time, four longs of bare columns, four of those whose plants are to come. */
    static final class Store extends SavedData {
        static final int WORDS = 9;
        final Long2ObjectOpenHashMap<long[]> lands = new Long2ObjectOpenHashMap<>();

        static boolean has(long[] l, int bit) {
            return (l[1 + (bit >> 6)] >>> (bit & 63) & 1) != 0;
        }

        /** A column scorched: the clock of its chunk begins again. */
        void note(long key, int c, long now) {
            long[] l = lands.get(key);
            if (l == null) {
                if (lands.size() >= MOST) return;
                lands.put(key, l = new long[WORDS]);
            } else if (l[0] == now && has(l, c)) return;
            l[0] = now;
            l[1 + (c >> 6)] |= 1L << (c & 63);
            l[5 + (c >> 6)] &= ~(1L << (c & 63));
            setDirty();
        }

        /** A column is green, its later plants to come. */
        void stands(long key, int c) {
            long[] l = lands.get(key);
            l[1 + (c >> 6)] &= ~(1L << (c & 63));
            l[5 + (c >> 6)] |= 1L << (c & 63);
            setDirty();
        }

        /** Nothing more is to come on a column; the chunk is forgotten with its last one. */
        void done(long key, int c) {
            long[] l = lands.get(key);
            if (l == null) return;
            l[1 + (c >> 6)] &= ~(1L << (c & 63));
            l[5 + (c >> 6)] &= ~(1L << (c & 63));
            boolean any = false;
            for (int i = 1; i < WORDS; i++) any |= l[i] != 0;
            if (!any) lands.remove(key);
            setDirty();
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            long[] at = tag.getLongArray("At"), all = tag.getLongArray("Land");
            for (int i = 0; i < at.length && (i + 1) * WORDS <= all.length; i++) {
                s.lands.put(at[i], java.util.Arrays.copyOfRange(all, i * WORDS, (i + 1) * WORDS));
            }
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            long[] at = new long[lands.size()], all = new long[at.length * WORDS];
            int i = 0;
            for (var e : lands.long2ObjectEntrySet()) {
                at[i] = e.getLongKey();
                System.arraycopy(e.getValue(), 0, all, WORDS * i++, WORDS);
            }
            tag.putLongArray("At", at);
            tag.putLongArray("Land", all);
            return tag;
        }
    }
}
