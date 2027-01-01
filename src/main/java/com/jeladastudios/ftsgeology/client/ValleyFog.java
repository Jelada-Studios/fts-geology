// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import java.util.Arrays;

/**
 * The morning fog of the valleys, as plain sums (round 423): when it lies, and where. On a clear, still, damp night the
 * ground loses its warmth to the sky and chills the air on it; the cold air is heavy, drains down the slopes and pools
 * on the valley floors, and there it fogs in the hours before dawn. The sun burns it off an hour or two after it rises.
 *
 * <p>Where it lies is worked out from the low ground round the eye, one height a chunk ({@link #lay}): the fog's top
 * stands a little over the lowest ground near by, higher and thicker the deeper the valley is cut, so that a ridge
 * stands clear over it and level ground has a thin mist at most. Lakes and rivers add to it.</p>
 */
final class ValleyFog {

    private ValleyFog() {}

    /** The day's ticks between which the fog gathers (from ten in the evening to four), and burns off after sunrise. */
    private static final float GATHERS = 16_000f, GATHERED = 22_000f, BURNS = 24_400f, GONE = 26_000f;
    /** Wind by the ground it still gathers in, and wind there that leaves none, blocks a second. */
    private static final float CALM = 1.6f, WINDY = 3.7f;
    /** How much of the wind the still air of a night keeps off the ground: off open ground, and off a deep valley's floor. */
    private static final float LULL = 0.2f, SHELTER = 0.5f;

    /** How much of its fog the hour has, 0 to 1: none from eight in the morning to ten in the evening. */
    static float hour(long dayTime) {
        float t = Math.floorMod(dayTime, 24_000L);
        // The night runs over the day's end: the morning counted on from it.
        if (t < 12_000f) t += 24_000f;
        return smooth(GATHERS, GATHERED, t) * (1f - smooth(BURNS, GONE, t));
    }

    /**
     * How ready the air is to fog on a still night, 0 to 1, by how full of water it is against what the day's mean
     * warmth holds: some eight degrees colder on a valley's floor before dawn, air a third full is dry still and air
     * nearly half full comes to what it can hold.
     */
    static float damp(double fullness) {
        return smooth(0.36f, 0.46f, (float) fullness);
    }

    /**
     * How much of it the wind leaves, 0 to 1: a wind stirs the cold air up with the warm over it. The wind told of is the
     * open country's by day. At night the cold air on the ground lies still under it, and the more so the higher the
     * hills round stand, {@code relief}: on a deep valley's floor there is about half of it.
     */
    static float calm(float windX, float windZ, float relief) {
        float kept = 1f - LULL - (SHELTER - LULL) * smooth(10f, 60f, relief);
        return 1f - smooth(CALM, WINDY, kept * (float) Math.hypot(windX, windZ));
    }

    /** The air's readiness {@code damp} with water lying round, {@code wet} of it: a lake's air is damper. Dry air stays dry. */
    static float byWater(float damp, float wet) {
        return damp <= 0f ? 0f : damp + 0.5f * wet * (1f - damp);
    }

    /** Whether a world with no weather told of has its fog this night: one in five, the same for everyone. */
    static boolean still(long dayTime) {
        return hash((int) Math.floorDiv(dayTime + 12_000L, 24_000L), 423) < 0.2f;
    }

    /** How much of it the sky lets gather, 0 to 1: under a lid of cloud the ground keeps its warmth, and rain stops it. */
    static float clear(float cover, float rain) {
        return (1f - 0.85f * smooth(0.55f, 0.90f, cover)) * (1f - smooth(0f, 0.12f, rain));
    }

    static float smooth(float from, float to, float x) {
        float t = Math.max(0f, Math.min(1f, (x - from) / (to - from)));
        return t * t * (3f - 2f * t);
    }

    // === Where it lies ============================================================

    /** A chunk not read yet, and one whose fog there is none of (a desert's, the open sea's). */
    static final short UNREAD = Short.MIN_VALUE;
    static final byte LAND = 0, WATER = 1, DRY = 2;
    /** How far round a chunk its low ground is looked for, and the high ground over it, chunks. */
    private static final int LOW = 4, HIGH = 10;
    /** Past the ground read the fog's floor sinks this much a chunk, to the lowest read, and is gone in so many chunks. */
    private static final float SINKS = 2f, FADES = 10f;
    /** How much of its edge the banks break up: some of them end early, some reach on. */
    private static final float BREAKS = 0.8f;

    /** How far the fog's top stands over the low ground, blocks: {@code relief} how far the hills round stand over it. */
    static float depth(float relief, float water) {
        return 4f + 22f * smooth(6f, 60f, relief) + 3f * water;
    }

    /** How thick it is there, 0 to 1. */
    static float density(float relief, float water) {
        return Math.min(1f, 0.08f + 0.92f * smooth(8f, 42f, relief) + 0.25f * water);
    }

    /** Over how many blocks a fog this deep thins out at its top: a shallow mist has an edge, a deep bank none. */
    static float soft(float depth) {
        return 3f + 0.6f * depth;
    }

    /**
     * How much of a bank there is so far to the fog's edge, 0 to 1: {@code left} runs from 1 where the ground is known to
     * 0 where it ends, and {@code bank} is the bank's own strength there ({@link #bank}). The weak ones go first, so the
     * fog ends in wisps and not in a line.
     */
    static float edge(float left, float bank) {
        return smooth(0f, 1f, left * (1f + BREAKS) - BREAKS * (1f - bank));
    }

    /**
     * The fog over a square of chunks: its top, world height, over how many blocks it thins out there, how thick it is
     * and how much of the way to its edge is left, both 0 to 1; and for the weather, how far the hills stand over each
     * place and how much water lies round it. One made and laid again each time.
     */
    static final class Layer {
        final int side;
        final float[] top, soft, density, left, relief, wet;
        private final float[] low, high, water, dry, off, spare;

        Layer(int side) {
            this.side = side;
            int n = side * side;
            top = new float[n];
            density = new float[n];
            soft = new float[n];
            left = new float[n];
            relief = new float[n];
            wet = new float[n];
            low = new float[n];
            high = new float[n];
            water = new float[n];
            dry = new float[n];
            off = new float[n];
            spare = new float[n];
        }
    }

    /**
     * Lays the fog over {@code side} by {@code side} chunks from the lowest ground read in each ({@link #UNREAD} where
     * none is) and what is there. Past what is read, over Distant Horizons' land, the nearest land's fog goes on a little
     * way and gives out ({@link Layer#left}), a little lower by the chunk, so that it keeps to the low ground there. {@code false} where nothing is read.
     */
    static boolean lay(short[] height, byte[] kind, Layer out) {
        int n = out.side;
        float least = Float.MAX_VALUE;
        for (int i = 0; i < height.length; i++) {
            boolean read = height[i] != UNREAD;
            if (read) least = Math.min(least, height[i]);
            out.low[i] = read ? height[i] : Float.NaN;
            out.high[i] = -out.low[i];
            out.off[i] = out.low[i];
            out.water[i] = kind[i] == WATER ? 1f : 0f;
            out.dry[i] = kind[i] == DRY ? 1f : 0f;
        }
        if (least == Float.MAX_VALUE) return false;
        lowest(out.low, out.spare, n, LOW);
        lowest(out.high, out.spare, n, HIGH);
        grow(out.low, out.spare, n, false);
        grow(out.high, out.spare, n, false);
        grow(out.off, out.spare, n, true);
        for (int i = 0; i < out.low.length; i++) out.low[i] = Math.max(least, out.low[i] - SINKS * out.off[i]);
        blur(out.low, out.spare, n, 2);
        blur(out.low, out.spare, n, 2);
        blur(out.high, out.spare, n, 3);
        blur(out.water, out.spare, n, 2);
        blur(out.dry, out.spare, n, 2);
        for (int i = 0; i < out.top.length; i++) {
            float relief = Math.max(0f, -out.high[i] - out.low[i]), water = Math.min(1f, 2.5f * out.water[i]);
            float depth = depth(relief, water);
            out.relief[i] = relief;
            out.wet[i] = water;
            out.top[i] = out.low[i] + depth;
            out.soft[i] = soft(depth);
            out.density[i] = density(relief, water) * (1f - Math.min(1f, 1.5f * out.dry[i]));
            out.left[i] = Math.max(0f, 1f - out.off[i] / FADES);
        }
        return true;
    }

    /** The lowest within {@code r} each way; what is not read (NaN) left out, and NaN where none is. */
    private static void lowest(float[] v, float[] spare, int n, int r) {
        for (int pass = 0; pass < 2; pass++) {
            int step = pass == 0 ? 1 : n, line = pass == 0 ? n : 1;
            for (int l = 0; l < n; l++) {
                for (int i = 0; i < n; i++) {
                    float least = Float.NaN;
                    for (int k = Math.max(0, i - r); k <= Math.min(n - 1, i + r); k++) {
                        float h = v[l * line + k * step];
                        if (h == h && !(least <= h)) least = h;
                    }
                    spare[l * line + i * step] = least;
                }
            }
            System.arraycopy(spare, 0, v, 0, v.length);
        }
    }

    /**
     * What is not read given its read neighbours' mean, ring by ring, until all is; or with {@code count} how many rings
     * off the nearest read place each is, 0 where it is read.
     */
    private static void grow(float[] v, float[] spare, int n, boolean count) {
        if (count) for (int i = 0; i < v.length; i++) if (v[i] == v[i]) v[i] = 0f;
        for (int round = 1; round <= 2 * n; round++) {
            boolean left = false;
            System.arraycopy(v, 0, spare, 0, v.length);
            for (int z = 0; z < n; z++) {
                for (int x = 0; x < n; x++) {
                    int i = z * n + x;
                    if (v[i] == v[i]) continue;
                    float sum = 0f;
                    int read = 0;
                    if (x > 0 && v[i - 1] == v[i - 1]) { sum += v[i - 1]; read++; }
                    if (x < n - 1 && v[i + 1] == v[i + 1]) { sum += v[i + 1]; read++; }
                    if (z > 0 && v[i - n] == v[i - n]) { sum += v[i - n]; read++; }
                    if (z < n - 1 && v[i + n] == v[i + n]) { sum += v[i + n]; read++; }
                    if (read > 0) spare[i] = count ? round : sum / read;
                    else left = true;
                }
            }
            System.arraycopy(spare, 0, v, 0, v.length);
            if (!left) return;
        }
    }

    /** The mean within {@code r} each way, the edges' own value going on past them. */
    private static void blur(float[] v, float[] spare, int n, int r) {
        for (int pass = 0; pass < 2; pass++) {
            int step = pass == 0 ? 1 : n, line = pass == 0 ? n : 1;
            for (int l = 0; l < n; l++) {
                int at = l * line;
                float sum = 0f;
                for (int k = -r; k <= r; k++) sum += v[at + Math.max(0, Math.min(n - 1, k)) * step];
                for (int i = 0; i < n; i++) {
                    spare[at + i * step] = sum / (2 * r + 1);
                    sum += v[at + Math.min(n - 1, i + r + 1) * step] - v[at + Math.max(0, i - r) * step];
                }
            }
            System.arraycopy(spare, 0, v, 0, v.length);
        }
    }

    /** A place's own unevenness, 0 to 1, the same each morning: the fog lies in banks, not in a sheet. */
    static float bank(int chunkX, int chunkZ) {
        return 0.5f * wave(chunkX / 5f, chunkZ / 5f) + 0.5f * wave(chunkX / 2.3f + 31.7f, chunkZ / 2.3f - 12.4f);
    }

    /** Smooth noise, 0 to 1, a cell to the unit. */
    private static float wave(float x, float z) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        float fx = smooth(0f, 1f, x - ix), fz = smooth(0f, 1f, z - iz);
        float north = hash(ix, iz) + (hash(ix + 1, iz) - hash(ix, iz)) * fx;
        float south = hash(ix, iz + 1) + (hash(ix + 1, iz + 1) - hash(ix, iz + 1)) * fx;
        return north + (south - north) * fz;
    }

    private static float hash(int x, int z) {
        int h = x * 374_761_393 + z * 668_265_263;
        h = (h ^ (h >>> 13)) * 1_274_126_177;
        return ((h ^ (h >>> 16)) & 0xFFFF) / 65_535f;
    }

    /** All read as not read. */
    static void clear(short[] height) {
        Arrays.fill(height, UNREAD);
    }
}
