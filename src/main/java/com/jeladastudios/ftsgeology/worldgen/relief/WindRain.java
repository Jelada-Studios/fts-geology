// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.util.SeedHash;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What rain the world's prevailing wind brings a place (OWN_CLIMATE), 0 none to about 1.4: the air followed down the wind
 * over the last fourteen kilometres of its way. It takes up water over the sea, rains it out little by little over the land
 * and all at once where a range makes it climb, and comes down the other side dry. So the coast the wind comes in over is
 * wet, the windward slopes of a range the wettest, the country behind it in its rain shadow, and the middle of a
 * continent dry. The wind is the one the storms go with ({@code weather.RainClimate#prevailing}).
 *
 * <p>The ground is read off the plates' own fields ({@link LargeForm#rough}) at their broadest, with no texture, basin or
 * valley: nothing here waits on the drainage, and nothing of the ground waits on this. It is worked out at nodes
 * {@value #STEP} blocks apart, a tile of them at a time, and read between them by a smooth curve.</p>
 */
final class WindRain {

    private WindRain() {}

    /** Blocks between the nodes, and one step of the air's way. */
    static final int STEP = 512;
    /** Nodes along a tile's side; the tile lies on one block of LargeForm's grid. */
    private static final int NODES = 16;
    private static final int SPAN = STEP * NODES;
    /** A tile's nodes with the one outside each edge the curve reads. */
    private static final int WIDE = NODES + 3;
    /** Steps of the air's way followed. */
    private static final int WAY = 28;
    /**
     * The ways it comes, as angles either side of the prevailing wind, and the share of each: a wind is not one line.
     * Followed along one, a cape's rain and a range's shadow ran inland with edges as straight as a ruler's.
     */
    private static final double[] FAN = {0.0, -0.4, 0.4}, FAN_SHARE = {0.5, 0.25, 0.25};
    private static final int KEPT = 256;

    private static final Map<Long, float[]> TILES = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, float[]> e) {
            return size() > KEPT;
        }
    };
    private static final Map<Long, CompletableFuture<float[]>> PENDING = new ConcurrentHashMap<>();
    private static volatile int generation;

    /** The last tile a thread read. */
    private static final class Last {
        long key;
        int generation = -1;
        float[] tile;
    }

    private static final ThreadLocal<Last> LAST = ThreadLocal.withInitial(Last::new);

    static void clear() {
        synchronized (TILES) {
            generation++;
            TILES.clear();
        }
    }

    /** The rain the wind brings a column. */
    static double at(int x, int z) {
        int tx = Math.floorDiv(x, SPAN), tz = Math.floorDiv(z, SPAN);
        float[] t = tile(tx, tz);
        double fx = (x - (double) tx * SPAN) / STEP + 0.5, fz = (z - (double) tz * SPAN) / STEP + 0.5;
        int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
        double ax = fx - i, az = fz - j;
        double v = 0;
        for (int a = 0; a < 3; a++) {
            double wx = weight(a, ax);
            for (int b = 0; b < 3; b++) v += wx * weight(b, az) * t[(i + a) * WIDE + j + b];
        }
        return v;
    }

    /** The quadratic spline's weight for the node before, at and after the nearest, {@code t} along: smooth all over. */
    private static double weight(int k, double t) {
        return switch (k) {
            case 0 -> 0.5 * (1 - t) * (1 - t);
            case 1 -> 0.75 - (t - 0.5) * (t - 0.5);
            default -> 0.5 * t * t;
        };
    }

    private static float[] tile(int tx, int tz) {
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        Last last = LAST.get();
        int gen = generation;
        if (last.generation == gen && last.key == key) return last.tile;
        float[] t = shared(tx, tz, key, gen);
        last.key = key;
        last.tile = t;
        last.generation = gen;
        return t;
    }

    /** For the stall report: how many are being worked out now. */
    static int pending() {
        return PENDING.size();
    }

    private static float[] shared(int tx, int tz, long key, int gen) {
        synchronized (TILES) {
            float[] hit = TILES.get(key);
            if (hit != null) return hit;
        }
        CompletableFuture<float[]> mine = new CompletableFuture<>();
        CompletableFuture<float[]> other = PENDING.putIfAbsent(key, mine);
        if (other != null) return other.join();
        try {
            float[] made = compute(Relief.seed(), Relief.params(), tx, tz);
            synchronized (TILES) {
                if (gen == generation) TILES.put(key, made);
            }
            mine.complete(made);
            return made;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            PENDING.remove(key, mine);
        }
    }

    private static float[] compute(long seed, GeologyParams p, int tx, int tz) {
        double wind = SeedHash.rand01(SeedHash.hash(seed, 0, 0, 0x5EE1L)) * Math.PI * 2;
        float[] out = new float[WIDE * WIDE];
        double[] way = new double[WAY + 1];
        // The ground the air meets, at the same nodes, each worked out as the first way that passes it asks.
        Country country = new Country(seed, p, tx * NODES - 1 - WAY - 2, tz * NODES - 1 - WAY - 2);
        for (int i = 0; i < WIDE; i++) {
            for (int j = 0; j < WIDE; j++) {
                double x = (double) tx * SPAN + (i - 1) * STEP, z = (double) tz * SPAN + (j - 1) * STEP;
                double v = 0;
                for (int f = 0; f < FAN.length; f++) {
                    double ux = -Math.cos(wind + FAN[f]) * STEP, uz = -Math.sin(wind + FAN[f]) * STEP;
                    for (int k = 0; k <= WAY; k++) way[k] = country.at(x + ux * k, z + uz * k);
                    v += FAN_SHARE[f] * rain(way);
                }
                out[i * WIDE + j] = (float) v;
            }
        }
        return out;
    }

    /** The broad ground of the nodes round a tile, as far as the air is followed. */
    private static final class Country {
        static final int SIDE = WIDE + 2 * WAY + 4;
        final long seed;
        final GeologyParams params;
        final int i0, j0;
        final float[] metres = new float[SIDE * SIDE];
        final double[] fields = new double[LargeForm.FIELDS];

        Country(long seed, GeologyParams params, int i0, int j0) {
            this.seed = seed;
            this.params = params;
            this.i0 = i0;
            this.j0 = j0;
            java.util.Arrays.fill(metres, Float.NaN);
        }

        double node(int i, int j) {
            int k = i * SIDE + j;
            float v = metres[k];
            if (Float.isNaN(v)) metres[k] = v = (float) broad(seed, params, (i0 + i) * STEP, (j0 + j) * STEP, fields);
            return v;
        }

        /** Between the four nodes round a point. */
        double at(double x, double z) {
            double fx = x / STEP - i0, fz = z / STEP - j0;
            int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
            double ax = fx - i, az = fz - j;
            return ReliefGround.lerp(ax, ReliefGround.lerp(az, node(i, j), node(i, j + 1)),
                    ReliefGround.lerp(az, node(i + 1, j), node(i + 1, j + 1)));
        }
    }

    /** What the air carries where its way is taken up, an old continent's air; how fast it fills over the sea, a step. */
    private static final double SET_OUT = 0.35, FILLS = 0.22;
    /**
     * What it loses over a step of flat land, and over a kilometre's climb; what the land's own damp keeps it at, how much
     * of the way back to that a step brings air dried by a range, and what the highest range leaves in it.
     */
    private static final double LAND_LOSS = 0.04, CLIMB_LOSS = 0.45, LAND_KEEPS = 0.30, LAND_GIVES = 0.06, RANGE_KEEPS = 0.08;

    /** The step up the wind the slope at a place is taken from. */
    private static final int FOOT = 2;

    /**
     * The rain at the end of the air's way over ground {@code way} metres over the sea, the place itself first and then
     * step by step up the wind.
     */
    static double rain(double[] way) {
        double wet = SET_OUT, before = SET_OUT;
        for (int k = way.length - 1; k >= 1; k--) {
            // What it still had at the foot of the last kilometre.
            if (k == FOOT) before = wet;
            if (way[k] < 0) {
                wet += (1 - wet) * FILLS;
                continue;
            }
            // Over flat land it dries to what the land's own damp keeps it at, and one dried by a range comes back to that.
            wet = wet > LAND_KEEPS ? Math.max(LAND_KEEPS, wet * (1 - LAND_LOSS)) : wet + (LAND_KEEPS - wet) * LAND_GIVES;
            double climb = Math.max(0, way[k - 1] - Math.max(0, way[k])) / 1000.0;
            wet = Math.max(Math.min(wet, RANGE_KEEPS), wet * (1 - Math.min(0.6, CLIMB_LOSS * climb)));
        }
        // Climbing here it rains out what it brought to the slope, coming down it hardly rains: the last kilometre.
        double slope = (Math.max(0, way[0]) - Math.max(0, way[FOOT])) / 1000.0;
        if (slope <= 0) return wet * Math.max(0.55, 1 + 0.45 * slope);
        double up = Math.min(1, slope);
        return (wet + (before - wet) * up) * (1 + 0.55 * up);
    }

    /**
     * The broad ground at a column in metres over the sea, as the air meets it: the coast, the continents' swells and
     * the belts' lifts of {@link ReliefGround#metres}, without anything finer than some kilometres.
     */
    static double broad(long seed, GeologyParams p, int x, int z, double[] fields) {
        LargeForm.rough(seed, p, x, z, fields);
        double c = fields[LargeForm.CRUST] + 0.9 * Simplex.fbm(seed ^ 0xC0A5L, x, z, 22000, 4, 0.55);
        double arc = fields[LargeForm.ARC];
        double base = c < 0 ? -200.0 + 3000.0 * arc
                : 60.0 + 250.0 * Math.min(1, c / 0.4)
                + 650.0 * ReliefGround.smooth((Simplex.fbm(seed ^ 0x9A1EL, x, z, 60000, 2, 0.5) - 0.12) / 0.3) * Math.min(1, c / 0.4)
                + 1500.0 * arc;
        double collision = fields[LargeForm.COLLISION];
        return base + (c < 0 ? 0.5 : 1.0) * ((2000.0 + 3000.0 * Math.max(0, Math.min(1, fields[LargeForm.STRENGTH]))) * collision
                + 750.0 * fields[LargeForm.WORN] + 800.0 * fields[LargeForm.SHOULDER]);
    }
}
