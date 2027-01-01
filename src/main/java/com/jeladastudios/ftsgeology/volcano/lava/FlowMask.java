// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * The columns a lava flow lies on, one bit each, kept by chunk (round 406). A flow is long and thin and its box is
 * mostly ground it never touched: weathered by the box, a flow's fifty days took apart whatever thin basalt, coarse
 * dirt or dug rock lay inside it, a player's path or an older flow included. Pure: no world is read here.
 */
public final class FlowMask {

    /** The four words of a chunk: 256 columns, {@code (z & 15) * 16 + (x & 15)}. */
    private static final int WORDS = 4;

    private final Long2ObjectOpenHashMap<long[]> chunks = new Long2ObjectOpenHashMap<>();

    private static long key(int cx, int cz) {
        return (long) cx << 32 | (cz & 0xFFFFFFFFL);
    }

    public void add(int x, int z) {
        int i = (z & 15) << 4 | (x & 15);
        chunks.computeIfAbsent(key(x >> 4, z >> 4), k -> new long[WORDS])[i >> 6] |= 1L << (i & 63);
    }

    public boolean has(int x, int z) {
        long[] w = chunks.get(key(x >> 4, z >> 4));
        if (w == null) return false;
        int i = (z & 15) << 4 | (x & 15);
        return (w[i >> 6] >>> (i & 63) & 1L) != 0;
    }

    /** Whether any column of a chunk is marked. */
    public boolean touches(int cx, int cz) {
        return chunks.containsKey(key(cx, cz));
    }

    public boolean isEmpty() {
        return chunks.isEmpty();
    }

    /** The same columns and all within {@code margin} of them, square: the scorched edge and the soil the front starts from. */
    public FlowMask widened(int margin) {
        FlowMask out = new FlowMask();
        for (Long2ObjectMap.Entry<long[]> e : chunks.long2ObjectEntrySet()) {
            int x0 = (int) (e.getLongKey() >> 32) << 4, z0 = (int) e.getLongKey() << 4;
            long[] w = e.getValue();
            for (int i = 0; i < 256; i++) {
                if ((w[i >> 6] >>> (i & 63) & 1L) == 0) continue;
                int x = x0 + (i & 15), z = z0 + (i >> 4);
                for (int dz = -margin; dz <= margin; dz++) {
                    for (int dx = -margin; dx <= margin; dx++) out.add(x + dx, z + dz);
                }
            }
        }
        return out;
    }

    /** The mask as numbers to save: for each chunk its key and its four words. */
    public long[] save() {
        long[] out = new long[chunks.size() * (WORDS + 1)];
        int n = 0;
        for (Long2ObjectMap.Entry<long[]> e : chunks.long2ObjectEntrySet()) {
            out[n++] = e.getLongKey();
            for (long w : e.getValue()) out[n++] = w;
        }
        return out;
    }

    /** The mask {@link #save} gave; null for numbers that are none (a flow kept before masks were: its box is used). */
    public static FlowMask load(long[] in) {
        if (in.length == 0 || in.length % (WORDS + 1) != 0) return null;
        FlowMask out = new FlowMask();
        for (int n = 0; n < in.length; n += WORDS + 1) {
            out.chunks.put(in[n], java.util.Arrays.copyOfRange(in, n + 1, n + 1 + WORDS));
        }
        return out;
    }
}
