// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ColorResolver;

/**
 * The colour of a hot spring's water. A hot pool on silica ground is clear and deep blue in its middle, where the water
 * is deepest and hottest and only blue light comes back out of it, and turquoise towards its rim, where the light comes
 * back off the pale sinter floor through less water (Grand Prismatic's and Morning Glory's blues); a pool on travertine
 * is milky with the carbonate it carries, a pale turquoise all over.
 *
 * <p>The game asks the water colour of a column through the biome colour resolver
 * ({@code BiomeColors.WATER_COLOR_RESOLVER}), and Embeddium asks it the same way for its own blending, so the tint is
 * given there (see {@code HotPoolWaterMixin}) and blended across the rim like any biome colour. The pools come from the
 * springs: each spring's block entity tells the client its pool's columns and its ground when its chunk is sent. The
 * table is read on the chunk builders' threads: it is replaced whole, never changed in place.</p>
 */
public final class ClientPoolTint {

    private ClientPoolTint() {}

    /** Silica pool: the middle, the rim. Travertine pool: the middle, the rim. */
    static final int SILICA_DEEP = 0x1F86C9, SILICA_RIM = 0x3DB3C6, TRAVERTINE_DEEP = 0x52BCC0, TRAVERTINE_RIM = 0x7ACFC3;
    /** How many columns in from the rim the water is the middle's colour. */
    static final int DEEP_FROM = 3;
    /** Kinds of pool, as the spring sends them. */
    public static final int SILICA = 0, TRAVERTINE = 1;

    /** Column to colour, every pool known; empty when there are none, which the resolver checks first. */
    private static volatile Long2IntOpenHashMap table = new Long2IntOpenHashMap();
    /** Each spring's pool by the spring's place, to take it out again. Touched on the client thread only. */
    private static final Long2ObjectOpenHashMap<int[]> POOLS = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<long[]> CELLS = new Long2ObjectOpenHashMap<>();

    /** The water colour at a column: the pool's, or what the biome said. */
    public static int tint(int x, int z, int biome) {
        Long2IntOpenHashMap t = table;
        int c = t.isEmpty() ? -1 : t.getOrDefault(key(x, z), -1);
        return SeaStain.over(x, z, c < 0 ? biome : c);
    }

    /** Wraps the game's water resolver so it answers with the pools' colour where there is a pool. */
    public static ColorResolver wrap(ColorResolver water) {
        return (biome, x, z) -> tint((int) Math.floor(x), (int) Math.floor(z), water.getColor(biome, x, z));
    }

    /**
     * A spring's pool as its block entity sent it.
     *
     * @param spring the block entity's place, packed
     * @param cells  the pool's columns, packed as {@link #key}
     * @param y      the pool's water line, to redraw its sections
     */
    public static void put(long spring, long[] cells, int kind, int y) {
        same();
        if (cells.length == 0) {
            remove(spring);
            return;
        }
        long[] old = CELLS.get(spring);
        if (old != null && java.util.Arrays.equals(old, cells) && POOLS.get(spring)[1] == y) return;
        CELLS.put(spring, cells);
        POOLS.put(spring, new int[]{kind, y});
        rebuild();
        redraw(cells, y);
        if (old != null) redraw(old, y);
    }

    /** The pools that steam, for {@link HotWaterSteam}: all but those a spring sent as cold. Client thread only. */
    static java.util.Collection<HotWaterSteam.Pool> steaming() {
        same();
        return STEAM.values();
    }

    /** Whether a column is a known pool's. */
    public static boolean has(int x, int z) {
        return table.containsKey(key(x, z));
    }

    /** Tells whether a spring's pool is warm: one whose spring has gone dormant keeps its colour and steams no more. */
    public static void warm(long spring, boolean warm) {
        long[] cells = CELLS.get(spring);
        if (cells == null || !warm) STEAM.remove(spring);
        else STEAM.put(spring, HotWaterSteam.Pool.of(cells, POOLS.get(spring)[1]));
    }

    private static final Long2ObjectOpenHashMap<HotWaterSteam.Pool> STEAM = new Long2ObjectOpenHashMap<>();

    /** A spring's chunk went away, or the spring did. */
    public static void remove(long spring) {
        long[] old = CELLS.remove(spring);
        int[] p = POOLS.remove(spring);
        STEAM.remove(spring);
        if (old == null) return;
        rebuild();
        redraw(old, p == null ? 64 : p[1]);
    }

    /** The level the pools were told in: another one (a new world, another dimension) starts with none. */
    private static Object levelSeen;

    private static void same() {
        Object now = Minecraft.getInstance().level;
        if (now != levelSeen) {
            clear();
            levelSeen = now;
        }
    }

    /** A new world or server: no pools. */
    public static void clear() {
        CELLS.clear();
        POOLS.clear();
        STEAM.clear();
        table = new Long2IntOpenHashMap();
    }

    /** Every column's colour from every pool: its distance in from the rim sets it. */
    private static void rebuild() {
        Long2IntOpenHashMap next = new Long2IntOpenHashMap();
        for (var e : CELLS.long2ObjectEntrySet()) {
            int kind = POOLS.get(e.getLongKey())[0];
            long[] cells = e.getValue();
            int[] in = inFromRim(cells);
            for (int i = 0; i < cells.length; i++) next.put(cells[i], colour(kind, in[i]));
        }
        table = next;
    }

    /** The colour of a pool's column this many columns in from its rim (1 on the rim). */
    static int colour(int kind, int in) {
        double t = Math.min(1.0, (in - 1) / (double) (DEEP_FROM - 1));
        return kind == TRAVERTINE ? mix(TRAVERTINE_RIM, TRAVERTINE_DEEP, t) : mix(SILICA_RIM, SILICA_DEEP, t);
    }

    /**
     * For each column, how far in from the rim it is: 1 for a column with a side out of the pool, then one more each
     * column further in, up to {@link #DEEP_FROM}.
     */
    static int[] inFromRim(long[] cells) {
        LongOpenHashSet set = new LongOpenHashSet(cells);
        int[] in = new int[cells.length];
        for (int i = 0; i < cells.length; i++) {
            int x = (int) (cells[i] >> 32), z = (int) cells[i];
            int d = DEEP_FROM;
            for (int r = 1; r < DEEP_FROM && d == DEEP_FROM; r++) {
                if (!set.contains(key(x + r, z)) || !set.contains(key(x - r, z))
                        || !set.contains(key(x, z + r)) || !set.contains(key(x, z - r))) d = r;
            }
            in[i] = d;
        }
        return in;
    }

    static int mix(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = (int) Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = (int) Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** As HotSpringShape packs a column. */
    static long key(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xFFFFFFFFL);
    }

    /** The pool's sections are drawn again, with the colour blended a few blocks past its rim. */
    private static void redraw(long[] cells, int y) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer == null || mc.level == null) return;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (long c : cells) {
            int x = (int) (c >> 32), z = (int) c;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        int blend = 8;
        // The game's own renderer keeps the water's colour per column: drawn again from that, the pool kept its old one.
        mc.level.clearTintCaches();
        mc.levelRenderer.setBlocksDirty(minX - blend, y - 12, minZ - blend, maxX + blend, y + 2, maxZ + blend);
    }
}
