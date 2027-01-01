// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.InflaterInputStream;

/**
 * Real ground's texture, laid over the large form: square patches cut from real elevation data (viewfinderpanoramas'
 * DEM3, 90 m), each kept as its high-pass part only -- the hills, ridges and valleys within a few kilometres -- and
 * sorted by the kind of country it was cut from. Built offline (round 167, {@code PatchLib}); nothing is learnt or
 * trained, the ground itself is copied.
 *
 * <p>A column takes its texture by tiling and blending (Heitz and Neyret 2018): the plane is cut into triangles a few
 * hundred blocks across; every corner picks, from its own hash, a patch of the right kind of country, a place in it
 * and a turn; a point reads the three patches of its triangle's corners round its own position and blends them with
 * weights that keep the texture's spread -- a plain average of three textures is a flatter texture. The weights are
 * sharpened so most of a triangle shows one patch, and the blend only fills the seams. Nothing repeats and nothing
 * shows a seam, and every kind of country keeps the roughness real ground of that kind has.</p>
 */
final class ReliefTexture {

    private ReliefTexture() {}

    /** Metres of real ground a patch sample covers, and blocks of the world it is laid at. */
    private static final double SAMPLE_METRES = 90.0;
    /** The triangles' edge, in patch samples. */
    private static final double LATTICE = 40.0;
    /** How sharply a triangle's corners take over from each other. */
    private static final double SHARPEN = 4.0;

    private static int size;
    private static short[][] patches;
    private static float[] rms;
    private static int[][] byClass;
    private static volatile boolean loaded, missing;

    /**
     * Sheets whose ground is a country of its own -- dune seas (Rub al Khali, the Sahara's ergs, the Namib), tower and
     * doline karst (Guilin, the Dinarides), young volcanic ground (Iceland, Java) -- kept out of the common texture: a
     * dune field on a temperate plain is wrong. For their own places, later.
     */
    private static final java.util.Set<String> SPECIAL = java.util.Set.of("F39", "H32", "SF33", "G49", "L33", "ISL", "SB49");

    /**
     * Whether the texture is in the jar, read the first time it is asked. Once read, the answer comes from the two
     * volatile flags without the lock: every column of every chunk asks it, from every worker thread at once, and the
     * lock round {@link #load} made them queue. {@code loaded} is written last in {@link #load}, after the tables, so a
     * thread that sees it set sees the tables too.
     */
    static boolean available() {
        if (!loaded && !missing) load();
        return !missing;
    }

    private static synchronized void load() {
        if (loaded || missing) return;
        try (InputStream raw = ReliefTexture.class.getResourceAsStream("/fts_geology/relief/patches.bin")) {
            if (raw == null) {
                missing = true;
                GeysersMod.LOGGER.warn("The relief world's ground texture is not in the jar; the ground is left smooth");
                return;
            }
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(raw), 1 << 16))) {
                if (in.readInt() != 0x46545250) throw new IOException("not a patch library");
                int version = in.readInt();
                int p = in.readInt();
                in.readFloat();
                String[] sheets = new String[0];
                if (version >= 2) {
                    sheets = new String[in.readInt()];
                    for (int s = 0; s < sheets.length; s++) sheets[s] = in.readUTF();
                }
                int n = in.readInt();
                short[][] ps = new short[n][];
                float[] r = new float[n];
                List<List<Integer>> classes = new ArrayList<>();
                for (int c = 0; c < ReliefGround.CLASSES; c++) classes.add(new ArrayList<>());
                for (int i = 0; i < n; i++) {
                    int cls = in.readUnsignedByte();
                    int sheet = in.readUnsignedByte();
                    r[i] = in.readFloat();
                    short[] d = new short[p * p];
                    for (int k = 0; k < d.length; k++) d[k] = in.readShort();
                    ps[i] = d;
                    if (sheet < sheets.length && SPECIAL.contains(sheets[sheet])) continue;
                    classes.get(Math.min(ReliefGround.CLASSES - 1, cls)).add(i);
                }
                int[][] bc = new int[ReliefGround.CLASSES][];
                for (int c = 0; c < bc.length; c++) bc[c] = classes.get(c).stream().mapToInt(Integer::intValue).toArray();
                // A kind with no patch borrows the nearest kind that has some.
                for (int c = 0; c < bc.length; c++) {
                    for (int d = 1; bc[c].length == 0 && d < bc.length; d++) {
                        if (c - d >= 0 && classes.get(c - d).size() > 0) bc[c] = bc[c - d];
                        else if (c + d < bc.length && classes.get(c + d).size() > 0) bc[c] = bc[c + d];
                    }
                }
                size = p;
                patches = ps;
                rms = r;
                byClass = bc;
                loaded = true;
                GeysersMod.LOGGER.info("Relief texture: {} patches of {}x{} samples", n, p, p);
            }
        } catch (IOException e) {
            missing = true;
            GeysersMod.LOGGER.warn("Could not read the relief world's ground texture: {}", e.toString());
        }
    }

    /** The texture at a column in metres, from the shares of each kind of country there. */
    static double metres(long seed, int x, int z, double[] classes) {
        double u = x * ReliefGround.METRES_PER_BLOCK / SAMPLE_METRES, v = z * ReliefGround.METRES_PER_BLOCK / SAMPLE_METRES;
        // The triangle the point is in, on a skewed lattice.
        double su = u / LATTICE, sv = v / LATTICE;
        double gx = su, gz = -0.57735027 * su + 1.15470054 * sv;
        int bx = (int) Math.floor(gx), bz = (int) Math.floor(gz);
        double fx = gx - bx, fz = gz - bz, fw = 1.0 - fx - fz;
        int ax, az, cx, cz, dx, dz;
        double w1, w2, w3;
        if (fw > 0) {
            w1 = fw; w2 = fz; w3 = fx;
            ax = bx; az = bz; cx = bx; cz = bz + 1; dx = bx + 1; dz = bz;
        } else {
            w1 = -fw; w2 = 1 - fz; w3 = 1 - fx;
            ax = bx + 1; az = bz + 1; cx = bx + 1; cz = bz; dx = bx; dz = bz + 1;
        }
        w1 = Math.pow(w1, SHARPEN);
        w2 = Math.pow(w2, SHARPEN);
        w3 = Math.pow(w3, SHARPEN);
        double ws = w1 + w2 + w3;
        w1 /= ws; w2 /= ws; w3 /= ws;
        double norm = Math.sqrt(w1 * w1 + w2 * w2 + w3 * w3);
        double out = 0, cw = 0;
        Laid[] laid = LAID.get();
        for (int c = 0; c < ReliefGround.CLASSES; c++) {
            double share = classes[c];
            if (share < 0.01) continue;
            long salt = seed ^ (0x7E57L + c * 0x9E3779B97F4A7C15L);
            double t = w1 * corner(laid, salt, c, ax, az, u, v) + w2 * corner(laid, salt, c, cx, cz, u, v)
                    + w3 * corner(laid, salt, c, dx, dz, u, v);
            out += share * t / norm;
            cw += share * share;
        }
        // Independent textures mixed are flatter too: the kinds' shares are blended by the same rule.
        return cw > 0 ? out / Math.sqrt(cw) * sum(classes) : 0.0;
    }

    private static double sum(double[] a) {
        double s = 0;
        for (double v : a) if (v >= 0.01) s += v;
        return s;
    }

    /** One corner's patch read round the point: its own patch, offset and turn. */
    private static double corner(Laid[] kept, long salt, int cls, int i, int j, double u, double v) {
        long h = mix(salt ^ i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL);
        int slot = (int) (h >>> 58);
        Laid l = kept[slot];
        if (l == null || l.hash != h || l.cls != cls) kept[slot] = l = lay(h, cls);
        // The corner's own place on the plane, back through the skew.
        double cu = i * LATTICE, cv = (j + 0.57735027 * i) / 1.15470054 * LATTICE;
        double du = u - cu, dv = v - cv;
        double lu = l.cos * du - l.sin * dv, lv = l.sin * du + l.cos * dv;
        return sample(l.patch, l.u + lu, l.v + lv);
    }

    /** How a corner's patch is laid, by the corner's own hash: the patch, its turn and the place in it. */
    private record Laid(long hash, int cls, short[] patch, double cos, double sin, double u, double v) {}

    /** The corners a thread read last: a run of nearby columns reads the same few, and a turn's cosine costs more than the read. */
    private static final ThreadLocal<Laid[]> LAID = ThreadLocal.withInitial(() -> new Laid[64]);

    private static Laid lay(long hash, int cls) {
        long h = hash;
        int[] list = byClass[cls];
        short[] p = patches[list[(int) ((h >>> 1) % list.length)]];
        h = mix(h);
        double angle = (h >>> 11) * (2 * Math.PI / (1L << 53));
        h = mix(h);
        // Somewhere in the patch far enough from its edges for a whole triangle to fit round it.
        double margin = LATTICE * 1.2 + 1;
        double span = size - 2 * margin - 1;
        double ou = margin + ((h >>> 11) & 0xFFFF) / 65535.0 * span;
        double ov = margin + ((h >>> 27) & 0xFFFF) / 65535.0 * span;
        return new Laid(hash, cls, p, Math.cos(angle), Math.sin(angle), ou, ov);
    }

    private static double sample(short[] p, double a, double b) {
        int n = size;
        a = Math.max(0, Math.min(n - 1.001, a));
        b = Math.max(0, Math.min(n - 1.001, b));
        int i = (int) a, j = (int) b;
        double fa = a - i, fb = b - j;
        double v00 = p[i * n + j], v10 = p[(i + 1) * n + j], v01 = p[i * n + j + 1], v11 = p[(i + 1) * n + j + 1];
        return ((v00 * (1 - fa) + v10 * fa) * (1 - fb) + (v01 * (1 - fa) + v11 * fa) * fb) * 0.25;
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }
}
