package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.util.SeedHash;

import java.util.ArrayList;
import java.util.List;

/**
 * Where things are in one caldera preview, from its seed: the vents along the ring fracture (the shader draws their
 * columns, the client their bombs from the same places) and the volcanic bombs thrown out, each on its own arc.
 * Blocks, from the main vent at the ground. Pure arithmetic, the same on every client.
 */
public final class CalderaScene {

    /** The vents that open along the ring before the main blast. */
    public static final int VENTS = 4;
    /** The ring fracture's radius, blocks. */
    public static final double RING = 900;
    /** Seconds after the start the first vent opens, and between one vent and the next. */
    public static final double FIRST_VENT = 2.0, VENT_GAP = 5.5;
    /** Gravity on a bomb, blocks a second squared: the relief scale's ten metres a block, slowed for the eye. */
    public static final double GRAVITY = 30;
    /** Seconds of smoke trail behind a bomb. */
    public static final double TRAIL = 10;

    private CalderaScene() {}

    /** A vent's place, {x, z} blocks from the main vent: round the ring, a little in and out, the ring squashed north-south. */
    public static double[] vent(long seed, int i) {
        double a = turn(seed) + i * 1.571 + 0.7 * (SeedHash.rand01(SeedHash.hash(seed, i, 1, 0x7E17L)) - 0.5);
        double r = RING * (0.75 + 0.4 * SeedHash.rand01(SeedHash.hash(seed, i, 2, 0x7E17L)));
        return new double[]{Math.cos(a) * r, Math.sin(a) * r * 0.7};
    }

    private static double turn(long seed) {
        return SeedHash.rand01(SeedHash.hash(seed, 0, 0, 0x7A17L)) * Math.PI * 2;
    }

    /** Seconds after the start vent i opens. */
    public static double ventOpens(int i) {
        return FIRST_VENT + i * VENT_GAP;
    }

    /**
     * One bomb: thrown at {@code start} seconds after the scene's start from x, z (blocks, at the ground), at vx, vy,
     * vz blocks a second; {@code size} 0 to 1, from a lump the size of a fist to one the size of a house, for its
     * trail and the crater it blows.
     */
    public record Bomb(double start, double x, double z, double vx, double vy, double vz, double size) {
        /** Seconds in the air. */
        public double flight() {
            return 2 * vy / GRAVITY;
        }

        /** Where it is {@code t} seconds after it was thrown, {x, y, z} blocks. */
        public double[] at(double t) {
            return new double[]{x + vx * t, vy * t - GRAVITY * t * t / 2, z + vz * t};
        }
    }

    /**
     * The bombs: a few from each vent at each of its bursts until the main blast and a while after, and a great
     * many from round the main vent in the blast's first half minute, thrown far.
     *
     * @param ignition seconds after the start of the main blast
     */
    public static List<Bomb> bombs(long seed, double ignition) {
        List<Bomb> out = new ArrayList<>();
        long n = 0;
        for (int i = 0; i < VENTS; i++) {
            double[] v = vent(seed, i);
            // A burst about every three seconds, as the shader's fire bursts in the vent's column.
            for (double t = ventOpens(i) + 1.5; t < ignition + 120; t += 2.86) {
                int count = 1 + (int) (SeedHash.rand01(SeedHash.hash(seed, i, (int) (t * 10), 0xB0B1L)) * 2);
                for (int k = 0; k < count; k++) out.add(thrown(seed, n++, t, v[0], v[1], 12, 40, 70, 150, 0.15, 0.55));
            }
        }
        for (int k = 0; k < 70; k++) {
            double t = ignition + 25 * Math.pow(SeedHash.rand01(SeedHash.hash(seed, k, 3, 0xB0B2L)), 1.6);
            double a = SeedHash.rand01(SeedHash.hash(seed, k, 4, 0xB0B2L)) * Math.PI * 2;
            double r = 300 * Math.sqrt(SeedHash.rand01(SeedHash.hash(seed, k, 5, 0xB0B2L)));
            out.add(flung(seed, n++, t, Math.cos(a) * r, Math.sin(a) * r, 1.0, 0.35, 1.0));
        }
        // And on, fewer, while the column stands: about one a second for the next four minutes.
        for (int k = 0; k < 90; k++) {
            double t = ignition + 25 + 240 * SeedHash.rand01(SeedHash.hash(seed, k, 6, 0xB0B4L));
            double a = SeedHash.rand01(SeedHash.hash(seed, k, 7, 0xB0B4L)) * Math.PI * 2;
            double r = 300 * Math.sqrt(SeedHash.rand01(SeedHash.hash(seed, k, 8, 0xB0B4L)));
            out.add(flung(seed, n++, t, Math.cos(a) * r, Math.sin(a) * r, 0.85, 0.2, 0.8));
        }
        return out;
    }

    /**
     * How far a bomb of the main blast lands from where it was thrown, blocks, from a roll {@code u} of 0 to 1: most
     * (seven in ten) between seven hundred and thirteen hundred, a quarter on to eighteen hundred, the last one in
     * twenty as far as twenty-three hundred.
     */
    public static double reach(double u) {
        if (u < 0.7) return 700 + 600 * u / 0.7;
        if (u < 0.95) return 1_300 + 500 * (u - 0.7) / 0.25;
        return 1_800 + 500 * (u - 0.95) / 0.05;
    }

    /**
     * A bomb of the main blast, thrown to land {@link #reach} times {@code scale} away, steeply (fifty to seventy-two
     * degrees up), so the far ones climb high before they come down.
     */
    private static Bomb flung(long seed, long n, double t, double x, double z, double scale, double sizeLow, double sizeHigh) {
        double a = SeedHash.rand01(SeedHash.hash(seed, (int) n, 7, 0xB0B3L)) * Math.PI * 2;
        double range = scale * reach(SeedHash.rand01(SeedHash.hash(seed, (int) n, 8, 0xB0B3L)));
        double tan = Math.tan(Math.toRadians(50 + 22 * SeedHash.rand01(SeedHash.hash(seed, (int) n, 9, 0xB0B3L))));
        double side = Math.sqrt(range * GRAVITY / (2 * tan)), up = side * tan;
        double big = Math.pow(SeedHash.rand01(SeedHash.hash(seed, (int) n, 10, 0xB0B3L)), 2.2);
        return new Bomb(t, x, z, Math.cos(a) * side, up, Math.sin(a) * side, sizeLow + (sizeHigh - sizeLow) * big);
    }

    private static Bomb thrown(long seed, long n, double t, double x, double z, double sideLow, double sideHigh,
                               double upLow, double upHigh, double sizeLow, double sizeHigh) {
        double a = SeedHash.rand01(SeedHash.hash(seed, (int) n, 7, 0xB0B3L)) * Math.PI * 2;
        double side = sideLow + (sideHigh - sideLow) * SeedHash.rand01(SeedHash.hash(seed, (int) n, 8, 0xB0B3L));
        double up = upLow + (upHigh - upLow) * SeedHash.rand01(SeedHash.hash(seed, (int) n, 9, 0xB0B3L));
        // Most are small; a few are big.
        double big = Math.pow(SeedHash.rand01(SeedHash.hash(seed, (int) n, 10, 0xB0B3L)), 2.2);
        return new Bomb(t, x, z, Math.cos(a) * side, up, Math.sin(a) * side, sizeLow + (sizeHigh - sizeLow) * big);
    }
}
