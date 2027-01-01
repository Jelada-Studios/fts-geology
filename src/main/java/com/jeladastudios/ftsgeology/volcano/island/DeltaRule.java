// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;

/**
 * The shapes of a lava delta, pure (round 420): the heap of pillows and rubble under water that carries a new column of
 * land, and what the land looks like once it has settled.
 *
 * <p>The heap is the one a sand pile makes: from the toe, level with the sea, it falls at its angle of rest, some 25 to 35
 * degrees by where it is, a little uneven, until it meets the sea floor as it lies. Many toes side by side make one long
 * slope of it that moves out as they do.</p>
 */
final class DeltaRule {

    private DeltaRule() {}

    /** The eight ways from a column, the four straight ones first. */
    static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1}, DZ = {0, 0, 1, -1, 1, -1, 1, -1};
    /** A floor that cannot be told or built on. */
    static final int NONE = Integer.MIN_VALUE;
    /** The slope's tangent, least and most: 25 and 34 degrees. */
    static final double LEAST = 0.47, MOST = 0.67;
    /** The deepest the foot of a heap may lie under the sea, blocks, and the most blocks one toe may lack: no more is built. */
    static final int DEEPEST = 24, HEAP_MOST = 4000;

    /** The ground's height at a column, whole blocks over the sea, or {@link #NONE}. */
    interface Floor {
        int at(int x, int z);
    }

    /** The slope at a place. */
    static double slope(int seed, int x, int z) {
        double n = 0.5 + 0.5 * ValueNoise.noise(x + seed, z - seed, 30);
        return LEAST + (MOST - LEAST) * Math.max(0, Math.min(1, n));
    }

    /** How high the heap of a toe {@code (x, z)} with slope {@code slope} stands at a column {@code d} blocks off it. */
    static int heapTop(int seed, double slope, double d, int cx, int cz) {
        if (d < 0.5) return 0;
        // Lobes a few blocks across: a slope with none was as plain as a roof.
        double rough = 0.45 + 0.45 * ValueNoise.noise(cx - seed, cz + seed, 4);
        return (int) Math.floor(-slope * d - rough);
    }

    /**
     * The blocks the floor lacks of a toe's heap, the lowest first; null where the heap finds no foot, over a floor too
     * deep or ground that cannot be told. Each is packed ({@link #dx}, {@link #dz}, {@link #level}).
     */
    static int[] heap(int seed, int x, int z, Floor floor) {
        double slope = slope(seed, x, z);
        IntArrayList out = new IntArrayList();
        IntArrayList open = new IntArrayList();
        IntOpenHashSet seen = new IntOpenHashSet();
        open.add(pack(0, 0, 0));
        seen.add(pack(0, 0, 0));
        for (int i = 0; i < open.size(); i++) {
            int c = open.getInt(i), dx = dx(c), dz = dz(c);
            int has = floor.at(x + dx, z + dz), to = heapTop(seed, slope, Math.hypot(dx, dz), x + dx, z + dz);
            // What cannot be built on carries nothing and stops nothing: a wreck's chest, ground past the island's reach.
            if (has == NONE || has >= to) continue;
            if (to < -DEEPEST) return null;
            for (int h = has + 1; h <= to; h++) out.add(pack(dx, dz, h));
            if (out.size() > HEAP_MOST) return null;
            for (int d = 0; d < 4; d++) {
                int o = pack(dx + DX[d], dz + DZ[d], 0);
                if (seen.add(o)) open.add(o);
            }
        }
        int[] all = out.toIntArray();
        // The level leads the packed number, so the lowest come first; of one level the nearest last, as rubble rolls down.
        Arrays.sort(all);
        return all;
    }

    private static int pack(int dx, int dz, int level) {
        return level + 200 << 16 | dx + 128 << 8 | dz + 128;
    }

    static int dx(int c) {
        return (c >> 8 & 255) - 128;
    }

    static int dz(int c) {
        return (c & 255) - 128;
    }

    /** The height a column stands at once the block is laid, blocks over the sea. */
    static int level(int c) {
        return (c >> 16) - 200;
    }

    /** Whether the sea keeps its water here until there is land on three sides: a coast in points and coves. */
    static boolean bay(int seed, int x, int z) {
        return ValueNoise.noise(x + 2 * seed, z - seed, 13) + 0.6 * ValueNoise.noise(x - seed, z + 2 * seed, 5) < -0.45;
    }

    // ------------------------------------------------------------------ once the lava has stopped (round 428)

    /** The narrowest a cove may be, and the most columns a pool cut off from the sea may have to be filled, blocks. */
    static final int COVE = 4, POOL_MOST = 500;
    /** Water this far off the new land is looked at: a channel narrower than a cove lies within it. */
    private static final int BESIDE = COVE - 1;

    /** Whether a column is open water. */
    interface Wet {
        boolean at(int x, int z);
    }

    /** A place on a map of columns, both numbers of any sign. */
    static long at(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    static int atX(long c) {
        return (int) (c >> 32);
    }

    static int atZ(long c) {
        return (int) c;
    }

    /**
     * The water beside new land that does not stay (round 428): what lies in no square of open water {@link #COVE} wide,
     * the chinks and slots the front left as it closed round them, and any pool with no way out to the sea at least that
     * wide. A real cove stays, and so does the whole of a pool that touches what a player built. {@code land}: the new
     * land's columns; {@code kept}: whether a player's block stands by a column.
     */
    static LongOpenHashSet fills(LongOpenHashSet land, Wet wet, Wet kept) {
        Long2ByteOpenHashMap water = new Long2ByteOpenHashMap(), square = new Long2ByteOpenHashMap();
        Wet w = (x, z) -> {
            long c = at(x, z);
            byte v = water.get(c);
            if (v == 0) water.put(c, v = (byte) (wet.at(x, z) ? 1 : 2));
            return v == 1;
        };
        // Whether the square with its lowest corner there is all water.
        Wet corner = (x, z) -> {
            long c = at(x, z);
            byte v = square.get(c);
            if (v == 0) {
                v = 1;
                for (int i = 0; i < COVE * COVE && v == 1; i++) if (!w.at(x + i / COVE, z + i % COVE)) v = 2;
                square.put(c, v);
            }
            return v == 1;
        };
        Wet open = (x, z) -> {
            if (!w.at(x, z)) return false;
            for (int i = 0; i < COVE * COVE; i++) if (corner.at(x - i / COVE, z - i % COVE)) return true;
            return false;
        };
        LongOpenHashSet out = new LongOpenHashSet(), looked = new LongOpenHashSet(), sea = new LongOpenHashSet();
        for (long c : land) {
            for (int dx = -BESIDE; dx <= BESIDE; dx++) {
                for (int dz = -BESIDE; dz <= BESIDE; dz++) {
                    int x = atX(c) + dx, z = atZ(c) + dz;
                    long o = at(x, z);
                    if (!looked.add(o) || !w.at(x, z)) continue;
                    if (!open.at(x, z)) out.add(o);
                    else if (!sea.contains(o)) pool(x, z, open, kept, sea, out);
                }
            }
        }
        return out;
    }

    /** Goes over the open water from a column: into {@code out} with it if it ends too soon to be the sea, else into {@code sea}. */
    private static void pool(int x, int z, Wet open, Wet kept, LongOpenHashSet sea, LongOpenHashSet out) {
        LongArrayList all = new LongArrayList();
        LongOpenHashSet seen = new LongOpenHashSet();
        all.add(at(x, z));
        seen.add(at(x, z));
        for (int i = 0; i < all.size(); i++) {
            long c = all.getLong(i);
            if (all.size() > POOL_MOST || sea.contains(c) || out.contains(c)) {
                (out.contains(c) && !sea.contains(c) && all.size() <= POOL_MOST ? out : sea).addAll(all);
                return;
            }
            if (kept.at(atX(c), atZ(c))) {
                sea.addAll(all);
                return;
            }
            for (int d = 0; d < 4; d++) {
                int ax = atX(c) + DX[d], az = atZ(c) + DZ[d];
                if (open.at(ax, az) && seen.add(at(ax, az))) all.add(at(ax, az));
            }
        }
        out.addAll(all);
    }

    /** What a column of the settled land is: plain rock, water that is filled, or black sand. */
    static final int ROCK = 0, FILL = 1, SAND = 2;

    /** Whether black sand gathers there; {@code coast}: how many columns from the sea, 1 at it. In the corners of the coast. */
    static boolean sand(int seed, int x, int z, int coast) {
        return coast <= 5 && ValueNoise.noise(x - 3 * seed, z + seed, 11) + 0.35 * ValueNoise.noise(x + seed, z + 3 * seed, 4) < -0.3;
    }

    /** What a place on the map of {@link #lie} is: not told, the sea, land that was there before, new land, water to be filled. */
    static final byte UNKNOWN = 0, SEA = 1, OLDER = 2, NEW = 3, GAP = 4;
    /** Eighths by which the new land may lie under the older beside it, and it rises over each column towards that. */
    static final int MEETS = 4;
    /** Older ground higher than this over the sea, eighths, is a cliff: the new land lies at its foot. */
    static final int CLIFF = 32;
    /** Eighths a column may stand over the second highest beside it, and under the lowest. */
    static final int PROUD = 8;

    /**
     * How high the new land lies once it is cold, eighths over the sea, by rows of x on a map {@code w} by {@code h}
     * (round 428). It stays as the lava left it. Only where the older land beside it stands higher it comes up to that,
     * within half a block, and falls away from it by half a block a column; a gap that was water lies level with the land
     * round it; and one column that stands up over all beside it, or lies under them, is brought in with them. Before,
     * the whole new coast was lifted by up to three blocks and the older one behind it was not.
     */
    static int[] lie(int w, int h, int[] has, byte[] what) {
        int[] t = new int[has.length], coast = coast(w, h, what);
        for (int i = 0; i < t.length; i++) t[i] = what[i] == SEA || what[i] == GAP || what[i] == UNKNOWN ? 0 : has[i];
        int[] up = new int[t.length];
        for (int round = 0; round < CLIFF / MEETS; round++) {
            boolean any = false;
            for (int i = 0; i < t.length; i++) {
                if (what[i] != NEW && what[i] != GAP) continue;
                int best = up[i];
                for (int d = 0; d < 4; d++) {
                    int o = beside(w, h, i, d);
                    if (o < 0) continue;
                    if (what[o] == OLDER && has[o] <= CLIFF) best = Math.max(best, has[o] - MEETS);
                    else if (what[o] == NEW || what[o] == GAP) best = Math.max(best, up[o] - MEETS);
                }
                // At the shore itself it stays low.
                best = Math.min(best, 8 + 6 * (coast[i] - 1));
                any |= best > up[i];
                up[i] = best;
            }
            if (!any) break;
        }
        for (int i = 0; i < t.length; i++) if (what[i] == NEW || what[i] == GAP) t[i] = Math.max(t[i], up[i]);
        for (int round = 0; round < 24; round++) {
            for (int i = 0; i < t.length; i++) {
                if (what[i] != GAP) continue;
                int all = 0, n = 0;
                for (int d = 0; d < 4; d++) {
                    int o = beside(w, h, i, d);
                    if (o < 0 || what[o] == UNKNOWN || what[o] == OLDER && has[o] > CLIFF) continue;
                    all += t[o];
                    n++;
                }
                t[i] = Math.max(2, Math.max(up[i], n == 0 ? 2 : Math.round(all / (float) n)));
            }
        }
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < t.length; i++) {
                if (what[i] != NEW && what[i] != GAP) continue;
                int first = -99, second = -99, least = 999;
                for (int d = 0; d < 4; d++) {
                    int o = beside(w, h, i, d);
                    int v = o < 0 || what[o] == UNKNOWN ? t[i] : t[o];
                    if (v > first) {
                        second = first;
                        first = v;
                    } else if (v > second) second = v;
                    least = Math.min(least, v);
                }
                if (t[i] > second + PROUD) t[i] = Math.max(1, second + PROUD / 2);
                else if (t[i] < least - PROUD / 2) t[i] = least;
            }
        }
        return t;
    }

    /** How many columns each place of new land lies from the sea, 1 at it; 99 where none is near. */
    static int[] coast(int w, int h, byte[] what) {
        int[] out = new int[what.length];
        Arrays.fill(out, 99);
        IntArrayList open = new IntArrayList();
        for (int i = 0; i < out.length; i++) {
            if (what[i] != NEW && what[i] != GAP) continue;
            for (int d = 0; d < 8 && out[i] == 99; d++) {
                int o = beside(w, h, i, d);
                if (o >= 0 && what[o] == SEA) out[i] = 1;
            }
            if (out[i] == 1) open.add(i);
        }
        for (int k = 0; k < open.size(); k++) {
            int i = open.getInt(k);
            for (int d = 0; d < 4; d++) {
                int o = beside(w, h, i, d);
                if (o < 0 || what[o] != NEW && what[o] != GAP || out[o] <= out[i] + 1) continue;
                out[o] = out[i] + 1;
                open.add(o);
            }
        }
        return out;
    }

    /** The place {@code d} of one on a map by rows of x, -1 past its edge. */
    private static int beside(int w, int h, int i, int d) {
        int x = i / h + DX[d], z = i % h + DZ[d];
        return x < 0 || z < 0 || x >= w || z >= h ? -1 : x * h + z;
    }
}
