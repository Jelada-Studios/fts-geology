// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.util.SeedHash;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.InflaterInputStream;

/**
 * Real mountain ground, from SRTM elevation data (viewfinderpanoramas.org, see {@code data/fts_geology/dem/README.txt}).
 * Each crop is a 43 by 29 km piece of a range, resampled to a 90 m grid with the range's trend along its long side
 * and its main divide down the middle. A mountain belt reads one crop after another along its boundary, the crop
 * chosen from the two plates and the stretch of boundary, so both sides of the line and every chunk agree.
 *
 * <p>Along the boundary the crops are laid every {@link #PERIOD} metres and overlap their neighbours by a tenth at
 * each end, blended there so that the relief keeps its spread (the mean of two unrelated ranges is a flat one).</p>
 */
public final class DemLibrary {

    private DemLibrary() {}

    /** Which ranges a belt draws from. */
    public enum Kind { YOUNG, WORN }

    private static final String[] YOUNG = {"alps_oetztal", "alps_bernina", "alps_valais", "alps_bernese",
            "alps_montblanc", "cauc_bezengi", "cauc_svaneti", "cauc_kazbek"};
    /**
     * The high ranges. In the normal world, at twenty-five metres to the block, they would stand through the sky;
     * in the tall one, at ten, they are the whole of a young belt, and the Alps would be foothills beside them.
     */
    private static final String[] HIGH = {"him_manaslu", "him_langtang", "him_choyu", "kara_baltoro", "kara_nanga"};
    private static final String[] WORN = {"app_valleyridge", "app_blueridge", "app_newriver"};

    /**
     * The three named mountains, in the order the rest of the mod counts them. Unlike every other crop these are
     * not tiled along a belt: each is laid down once in a world, at its own place, the way it stands on Earth.
     */
    public static final String[] LANDMARKS = {"everest", "k2", "matterhorn"};
    private static final String[] LANDMARK_FILES = {"land_everest", "land_k2", "land_matterhorn"};
    /**
     * The same three cut again from Copernicus GLO-30 at thirty metres (round 184), in the very frames of the ninety
     * metre ones: worlds made since {@link WorldgenRevision#SHARP_LANDMARKS}. At ninety metres a summit's horn and its
     * ridges were rounded off, and the Matterhorn's faces lay back at forty degrees.
     */
    private static final String[] LANDMARK_FILES_30 = {"land30_everest", "land30_k2", "land30_matterhorn"};

    /** A crop's length along the range, less its overlap, in metres. */
    private static final double PERIOD = 400 * 90.0;
    private static final double OVERLAP = 0.1;

    private record Crop(short[] v, int w, int h, double mpp, double mean, double peak) {}

    private static final class Holder {
        static final Crop[] YOUNG_NORMAL = load(YOUNG);
        static final Crop[] YOUNG_TALL = load(HIGH);
        static final Crop[] WORN_ALL = load(WORN);
        static final Crop[] LANDMARK = load(LANDMARK_FILES);
        static final Crop[] LANDMARK_30 = load(LANDMARK_FILES_30);
    }

    /** The named mountains' crops for the world running: the thirty metre ones since SHARP_LANDMARKS, if they loaded. */
    private static Crop[] landmarks() {
        return WorldgenRevision.has(WorldgenRevision.SHARP_LANDMARKS) && Holder.LANDMARK_30.length == LANDMARKS.length
                ? Holder.LANDMARK_30 : Holder.LANDMARK;
    }

    /** Which set of crops the world running reads, for the caches built over them: 1 the thirty metre ones, else 0. */
    public static int landmarkSet() {
        return landmarks() == Holder.LANDMARK_30 ? 1 : 0;
    }

    /** Whether the three named mountains are all there; without them nothing is placed at all. */
    public static boolean landmarksReady() {
        return landmarks().length == LANDMARKS.length;
    }

    /** How far a named mountain's crop reaches from its middle, in metres: half its short side and half its long one. */
    public static double landmarkHalfAcross(int which) {
        Crop c = landmarks()[which];
        return (c.h - 1) / 2.0 * c.mpp;
    }

    public static double landmarkHalfAlong(int which) {
        Crop c = landmarks()[which];
        return (c.w - 1) / 2.0 * c.mpp;
    }

    /** The tallest of the three over its own valley floor, in metres: what the lift is measured against. */
    public static double landmarkTallest() {
        double top = 0.0;
        for (Crop c : landmarks()) top = Math.max(top, c.peak);
        return top;
    }

    /** One named mountain's top over its own valley floor, in metres. */
    public static double landmarkPeak(int which) {
        return landmarks()[which].peak;
    }

    /** One named mountain's height in metres over its own valley floor, at a point measured from its middle. */
    public static double landmark(int which, double along, double across) {
        Crop c = landmarks()[which];
        double h = sample(c, along, across);
        Summit s = summit(which);
        return s == null ? h : Math.max(h, s.horn(along, across));
    }

    private static double sample(Crop c, double along, double across) {
        double u = (c.w - 1) / 2.0 + along / c.mpp;
        double v = (c.h - 1) / 2.0 - across / c.mpp;
        if (u < 0 || v < 0 || u > c.w - 1 || v > c.h - 1) return 0.0;
        return bicubic(c, u, v);
    }

    /**
     * Where each named mountain's own summit lies in its thirty metre crop, in metres from the crop's middle (round 186);
     * looked for round these points. The crops were cut in the ninety metre ones' frames, which were not drawn round the
     * summits: Everest's lies five kilometres off its crop's middle and K2's nine, and in the Matterhorn's crop the Dom
     * and the Weisshorn stand over the Matterhorn.
     */
    private static final double[][] SUMMIT_NEAR_30 = {{-1832, 5096}, {-5173, 7393}, {260, 944}};
    /**
     * How much of each summit thirty metres of radar cut off, in metres: the Matterhorn's horn is 4,478 m high and its
     * crop reaches 4,325 there. Everest's and K2's lose less, and stand under the world's roof besides.
     */
    private static final double[] HORN_30 = {0.0, 0.0, 153.0};
    /**
     * How far under its summit the faces a horn is drawn up from are read, in metres, in how many directions, and the
     * most they are looked for. Up to there the crop's faces stand at their own slopes; over it they are carried on up
     * to the summit, steeper the nearer the faces come in, so the ridges go on as ridges and the horn comes to a point
     * where thirty metres had rounded it into a dome.
     */
    private static final double HORN_RING = 150.0, HORN_MOST = 1000.0;
    private static final int HORN_DIRS = 72;

    /** A crop's own summit: where it lies, its top over the crop's floor with its horn, and the horn's reach. */
    private record Summit(double along, double across, double top, double ring, double[] reach, double most) {

        /** The horn's height at a point, or minus infinity off it. */
        double horn(double a, double c) {
            if (reach == null) return Double.NEGATIVE_INFINITY;
            double dx = a - along, dz = c - across;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d >= most) return Double.NEGATIVE_INFINITY;
            double t = Math.atan2(dz, dx) / (2 * Math.PI) * HORN_DIRS;
            if (t < 0) t += HORN_DIRS;
            int i = (int) t;
            double f = t - i, r = reach[i % HORN_DIRS] * (1 - f) + reach[(i + 1) % HORN_DIRS] * f;
            if (d >= r) return Double.NEGATIVE_INFINITY;
            return top - (top - ring) * d / r;
        }
    }

    private static final class Summits {
        static final Summit[] SET_30 = summits(Holder.LANDMARK_30, SUMMIT_NEAR_30, HORN_30);
    }

    /** The world running's named mountain's own summit, or null where its crops record none (the ninety metre ones). */
    private static Summit summit(int which) {
        if (landmarkSet() != 1 || which >= Summits.SET_30.length) return null;
        return Summits.SET_30[which];
    }

    /** A named mountain's own summit over its crop's floor in metres, horn and all; NaN where none is recorded. */
    public static double landmarkSummitTop(int which) {
        Summit s = summit(which);
        return s == null ? Double.NaN : s.top();
    }

    /** Where a named mountain's own summit lies from its crop's middle, {along, across} in metres; null where none is. */
    public static double[] landmarkSummitAt(int which) {
        Summit s = summit(which);
        return s == null ? null : new double[] {s.along(), s.across()};
    }

    private static Summit[] summits(Crop[] crops, double[][] near, double[] horn) {
        if (crops.length != near.length) return new Summit[0];
        Summit[] out = new Summit[crops.length];
        for (int w = 0; w < crops.length; w++) {
            Crop c = crops[w];
            double best = -1, ba = near[w][0], bc = near[w][1];
            for (double a = near[w][0] - 600; a <= near[w][0] + 600; a += 3) {
                for (double cc = near[w][1] - 600; cc <= near[w][1] + 600; cc += 3) {
                    double m = sample(c, a, cc);
                    if (m > best) {
                        best = m;
                        ba = a;
                        bc = cc;
                    }
                }
            }
            double[] reach = null;
            double most = 0;
            if (horn[w] > 0) {
                reach = new double[HORN_DIRS];
                for (int i = 0; i < HORN_DIRS; i++) {
                    double t = 2 * Math.PI * i / HORN_DIRS, r = 0;
                    while (r < HORN_MOST && sample(c, ba + Math.cos(t) * r, bc + Math.sin(t) * r) > best - HORN_RING) r += 5;
                    reach[i] = Math.max(r, 5);
                    most = Math.max(most, reach[i]);
                }
            }
            out[w] = new Summit(ba, bc, best + horn[w], best - HORN_RING, reach, most);
            GeysersMod.LOGGER.info("Named mountain {}'s summit in its crop: {} m over its floor at {}, {}{}", LANDMARKS[w],
                    Math.round(best + horn[w]), Math.round(ba), Math.round(bc), horn[w] > 0 ? ", horn " + Math.round(horn[w]) + " m" : "");
        }
        return out;
    }

    /** Whether the crops loaded, for the terrain to fall back on its own relief if they did not. */
    public static boolean available() {
        return Holder.YOUNG_NORMAL.length > 0 && Holder.WORN_ALL.length > 0;
    }

    /**
     * The ground's height in metres at {@code along} metres down a boundary and {@code across} metres off its line,
     * for the boundary between the two plates {@code pair} names. Measured from the crop's own valley floor, not
     * from the sea: laid on the ground absolute, a range's floor stood a thousand metres up and the whole belt sat
     * on a pedestal above the plain instead of rising out of it.
     */
    public static double metres(long seed, long pair, Kind kind, boolean tall, double along, double across) {
        Crop[] pool = kind == Kind.WORN ? Holder.WORN_ALL : tall ? Holder.YOUNG_TALL : Holder.YOUNG_NORMAL;
        if (pool.length == 0) return 0.0;
        double f = along / PERIOD;
        long k = (long) Math.floor(f);
        f -= k;
        double own = tile(seed, pair, pool, k, f, across);
        long other;
        double w;
        if (f < OVERLAP) {
            other = k - 1;
            w = 0.5 + 0.5 * smooth(f / OVERLAP);
        } else if (f > 1.0 - OVERLAP) {
            other = k + 1;
            w = 0.5 + 0.5 * smooth((1.0 - f) / OVERLAP);
        } else {
            return own;
        }
        double fo = other < k ? f + 1.0 : f - 1.0;
        double theirs = tile(seed, pair, pool, other, fo, across);
        Crop a = pick(seed, pair, pool, k), b = pick(seed, pair, pool, other);
        double v = 1.0 - w;
        // Blended about each crop's own mean and scaled back up, so the seam keeps its peaks and valleys.
        double mean = w * a.mean + v * b.mean;
        return mean + (w * (own - a.mean) + v * (theirs - b.mean)) / Math.sqrt(w * w + v * v);
    }

    private static Crop pick(long seed, long pair, Crop[] pool, long k) {
        long h = SeedHash.mix(seed ^ pair * 0x9E3779B97F4A7C15L ^ SeedHash.mix(k * 0xC2B2AE3D27D4EB4FL ^ 0xDE31L));
        return pool[(int) Long.remainderUnsigned(h, pool.length)];
    }

    /** One crop's height at {@code f} of the way along its period, flipped either way as its hash says. */
    private static double tile(long seed, long pair, Crop[] pool, long k, double f, double across) {
        Crop c = pick(seed, pair, pool, k);
        long h = SeedHash.mix(seed ^ pair ^ SeedHash.mix(k ^ 0x5F1A7L));
        double pad = (c.w - PERIOD / c.mpp) / 2.0;
        double u = f * PERIOD / c.mpp + pad;
        double v = (c.h - 1) / 2.0 - across / c.mpp;
        if ((h & 1) != 0) u = c.w - 1 - u;
        if ((h & 2) != 0) v = c.h - 1 - v;
        return bicubic(c, u, v);
    }

    /** Catmull-Rom between the grid's samples: a bilinear crop showed its 90 m cells as flat facets in the tall world. */
    private static double bicubic(Crop c, double u, double v) {
        u = Math.max(0, Math.min(c.w - 1, u));
        v = Math.max(0, Math.min(c.h - 1, v));
        int iu = (int) Math.floor(u), iv = (int) Math.floor(v);
        double fu = u - iu, fv = v - iv;
        double[] col = new double[4];
        for (int j = 0; j < 4; j++) {
            int y = Math.max(0, Math.min(c.h - 1, iv - 1 + j));
            int base = y * c.w;
            double p0 = c.v[base + Math.max(0, iu - 1)], p1 = c.v[base + iu];
            double p2 = c.v[base + Math.min(c.w - 1, iu + 1)], p3 = c.v[base + Math.min(c.w - 1, iu + 2)];
            col[j] = cubic(p0, p1, p2, p3, fu);
        }
        return cubic(col[0], col[1], col[2], col[3], fv);
    }

    private static double cubic(double p0, double p1, double p2, double p3, double t) {
        return p1 + 0.5 * t * (p2 - p0 + t * (2 * p0 - 5 * p1 + 4 * p2 - p3 + t * (3 * (p1 - p2) + p3 - p0)));
    }

    private static double smooth(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static Crop[] load(String[] names) {
        List<Crop> out = new ArrayList<>();
        for (String n : names) {
            try (InputStream in = open(n)) {
                if (in == null) {
                    GeysersMod.LOGGER.warn("Mountain crop {} is missing from the jar", n);
                    continue;
                }
                DataInputStream d = new DataInputStream(in);
                if (d.readInt() != 0x46544444 || d.readShort() != 1) throw new IOException("not a DEM crop");
                int w = d.readShort(), h = d.readShort(), mpp = d.readShort();
                d.readShort();
                DataInputStream z = new DataInputStream(new InflaterInputStream(d));
                short[] v = new short[w * h];
                for (int j = 0; j < h; j++) {
                    int prev = 0;
                    for (int i = 0; i < w; i++) {
                        int x = z.readShort();
                        int val = i == 0 ? x : prev + x;
                        v[j * w + i] = (short) val;
                        prev = val;
                    }
                }
                // Down to the crop's own valley floor, so that the belt's valleys come out at the height of the
                // country round them. A percentile rather than the least sample: one hole in the data would put the
                // whole range a hundred metres up.
                short[] sorted = v.clone();
                java.util.Arrays.sort(sorted);
                int base = sorted[(int) (0.01 * sorted.length)];
                long sum = 0;
                int top = 0;
                for (int i = 0; i < v.length; i++) {
                    v[i] = (short) (v[i] - base);
                    sum += v[i];
                    top = Math.max(top, v[i]);
                }
                out.add(new Crop(v, w, h, mpp, sum / (double) v.length, top));
            } catch (IOException e) {
                GeysersMod.LOGGER.warn("Mountain crop {} could not be read: {}", n, e.toString());
            }
        }
        GeysersMod.LOGGER.info("Real mountain ground: {} of {} crops read", out.size(), names.length);
        return out.toArray(new Crop[0]);
    }

    /**
     * The crop's bytes. The class path serves them in the development environment and from most jars; a mod jar is
     * its own module, which may keep a resource under a package-shaped path to itself, so the mod file is asked too.
     */
    private static InputStream open(String name) throws IOException {
        String path = "data/fts_geology/dem/" + name + ".dem";
        InputStream in = DemLibrary.class.getResourceAsStream("/" + path);
        if (in != null) return in;
        var file = net.minecraftforge.fml.ModList.get().getModFileById("fts_geology");
        if (file == null) return null;
        java.nio.file.Path p = file.getFile().findResource(path);
        return java.nio.file.Files.exists(p) ? java.nio.file.Files.newInputStream(p) : null;
    }
}
