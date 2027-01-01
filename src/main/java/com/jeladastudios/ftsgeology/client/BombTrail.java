// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * A bomb's smoke trail reckoned from its arc and the time alone: nothing is kept from one moment to the next, so the
 * whole of it, from the crater to the bomb, can be laid at any time with as many or as few puffs as there is room for.
 *
 * <p>The puffs are the game's own kind: square, facing the eye, each with the size, the glow, the swelling and the
 * thinning a puff dropped by the bomb at that place would have by now. They hang at a fixed ladder of places in the
 * flight ({@link #RUNGS}). Where the bombs are few and near they stand so close that they lie over one another; with
 * many bombs in the air every second one is left out, and the ones that stay are larger by as much as they stand
 * farther apart, so a trail gets coarser but never has a gap in it. A puff that is left out or comes back fades while
 * those beside it are already as large as they have to be, so nothing comes or goes at once. How far apart they stand
 * is counted in the smoke's own half widths there (the {@code level}): closest behind the bomb, widest in the old
 * smoke by the crater.</p>
 *
 * <p>A puff lives as long as the smoke of a bomb does ({@link #LEAST_LIFE}), or longer where its bomb is still in the
 * air by then: a trail stands whole till its bomb is down, thinner toward the crater, and goes from there on.</p>
 */
final class BombTrail {

    private BombTrail() {}

    /**
     * A bomb's flight: thrown at {@code start} seconds from x, y, z at vx, vy, vz blocks a second, pulled down by
     * {@code g}, down at {@code end} seconds; {@code size} the smoke's half width at the bomb, blocks.
     */
    record Arc(double start, double x, double y, double z, double vx, double vy, double vz, double g, double end,
               float size, int id) {
        double speed(double tau) {
            double fall = vy - g * tau;
            return Math.max(8, Math.sqrt(vx * vx + vz * vz + fall * fall));
        }
    }

    /** Takes a trail's puffs. */
    interface Sink {
        /**
         * One puff, its middle at x, y, z.
         *
         * @param size  its half width, blocks
         * @param alpha how thick, of a puff's usual
         * @param hot   how much it glows, 0 to 1
         * @param shape which of the puffs' shapes it has, 0 to 5
         * @param frame how far that has come apart, 0 to 3
         * @param along how far along the flight it lies, 0 at the crater to 1 at the strike
         * @param key   the same for the same puff from one moment to the next, and no other's
         */
        void puff(double x, double y, double z, float size, float alpha, float hot, int shape, int frame, float along,
                  long key);
    }

    /** The places in a flight a puff may hang at. */
    private static final int RUNGS = 1024;
    /**
     * The most halvings of the ladder that are skipped: rungs of a higher rank than this are always there, both ends of
     * the flight and three between them, so a trail is never left out whole however little room there is.
     */
    private static final int COARSEST = 8;
    /** Seconds from a bomb's strike till the last of its trail is gone. */
    static final double LINGER = 6;
    /** A puff's life, seconds: from the least to so much more, by its roll. */
    private static final double LEAST_LIFE = 3, MORE_LIFE = 2.5;
    /** What part of a longer life a puff has behind it when its bomb strikes: under half of it, it has begun to thin. */
    private static final double AT_STRIKE = 0.66;
    /** How many times its first width a puff grows to, from the least to so much more, and in what share of its life. */
    private static final double LEAST_GROWN = 1.9, MORE_GROWN = 0.9, GROWING = 0.5;
    /** The share of its life a puff glows. */
    private static final double GLOW = 0.09;
    /** The closest the puffs are hung, in half widths of the smoke, however much room there is. */
    private static final double FINEST = 0.8;
    /** The farthest apart, in their half widths, two puffs still make one trail: over this they are drawn larger. */
    private static final double TOUCHING = 1.4;
    /** Puffs asked for to those laid: they hang at rungs, and each trail has its ends. */
    private static final double LAID = 0.74;

    /** How many times its width at the bomb the smoke is wide after {@code age} seconds, most puffs' middle. */
    static double width(double age) {
        return swollen(age, LEAST_LIFE + MORE_LIFE / 2, LEAST_GROWN + MORE_GROWN / 2);
    }

    /** A puff's width after {@code age} seconds, of its first: fast at first, then slower, to {@code grown} times. */
    private static double swollen(double age, double life, double grown) {
        return 1 + (grown - 1) * Math.sqrt(Math.min(1, Math.max(0, age) / (GROWING * life)));
    }

    /**
     * How coarse each of {@code n} trails is to be laid, so that all of them take about {@code budget} puffs: how far
     * apart the puffs hang in half widths of the smoke there. Nearer bombs' trails are finer than far ones'.
     */
    static void levels(Arc[] arcs, int n, double seconds, double ex, double ey, double ez, double pixelsPerRadian,
                       int budget, float[] level) {
        double need = 0;
        for (int i = 0; i < n; i++) {
            Arc a = arcs[i];
            double fly = a.end - a.start, t = seconds - a.start, flown = Math.min(t, fly);
            if (flown <= 0) {
                level[i] = 1;
                continue;
            }
            double units = 0, step = flown / 12;
            for (int k = 0; k < 12; k++) {
                double tau = (k + 0.5) * step;
                units += a.speed(tau) * step / (a.size * width(t - tau));
            }
            // One being blown away gives its share back as it goes.
            units *= Math.max(0, 1 - Math.max(0, t - fly) / LINGER);
            double x = a.x + a.vx * flown - ex, y = a.y + a.vy * flown - a.g * flown * flown / 2 - ey;
            double z = a.z + a.vz * flown - ez;
            double pixels = a.size * pixelsPerRadian / Math.max(1, Math.sqrt(x * x + y * y + z * z));
            double fine = Math.max(0.7, Math.min(2.2, Math.sqrt(pixels / 3)));
            level[i] = (float) fine;
            need += units * fine;
        }
        double coarse = need / Math.max(1, LAID * budget);
        for (int i = 0; i < n; i++) level[i] = (float) Math.max(FINEST, coarse / level[i]);
    }

    /** Lays a trail as it stands at {@code seconds}, at a coarseness from {@link #levels}. Returns its puffs. */
    static int lay(Arc a, double seconds, float level, Sink out) {
        double fly = a.end - a.start, t = seconds - a.start;
        if (t <= 0 || fly <= 0 || t > fly + LINGER) return 0;
        double flown = Math.min(t, fly), rung = fly / RUNGS;
        // The finest any of it can be, near the bomb at its fastest: rungs under that are never drawn.
        double fastest = Math.max(a.speed(0), a.speed(flown));
        int least = (int) Math.max(0, Math.floor(step(a, fastest, 0, level, rung)));
        double larger = Math.max(1, level / TOUCHING);
        int made = 0;
        for (int k = 0; k <= RUNGS; k += 1 << least) {
            double tau = k * rung;
            if (tau > flown) break;
            double age = t - tau;
            int rank = k == 0 ? 10 : Integer.numberOfTrailingZeros(k);
            double keep = 1 - clamp((step(a, a.speed(tau), age, level, rung) - rank - 0.4) / 0.4);
            if (keep <= 0.01) continue;
            long key = (long) a.id << 16 | k;
            double usual = LEAST_LIFE + MORE_LIFE * hash(key, 1);
            double life = Math.min(Math.max(usual, (fly - tau) / AT_STRIKE), fly - tau + LINGER);
            double old = age / life;
            if (old >= 1) continue;
            // Thinner where it has to last longer than smoke does, or the old ends by the crater hid the column.
            double alpha = keep * (old < 0.45 ? 1 : 1 - (old - 0.45) / 0.55) * (usual < life ? Math.max(0.28, usual * usual / (life * life)) : 1);
            if (alpha <= 0.01) continue;
            double size = a.size * larger * swollen(age, usual, LEAST_GROWN + MORE_GROWN * hash(key, 2));
            // Hung a little off the arc, and drifting apart and up for its first second or so as any puff does.
            double drift = 0.62 * (1 - Math.exp(-age / 0.6)), off = a.size * (0.3 * larger + drift);
            double x = a.x + a.vx * tau + off * (hash(key, 3) - 0.5);
            double y = a.y + a.vy * tau - a.g * tau * tau / 2 + a.size * (0.5 * larger * (hash(key, 4) - 0.5) + 0.3 * drift);
            double z = a.z + a.vz * tau + off * (hash(key, 5) - 0.5);
            out.puff(x, y, z, (float) size, (float) alpha, (float) Math.max(0, 1 - age / (GLOW * usual)),
                    (int) (hash(key, 6) * 6), Math.min(3, (int) (old * 4)), (float) (tau / fly), key);
            made++;
        }
        return made;
    }

    /** How many halvings of the ladder the puffs skip where the bomb flew at {@code speed}, {@code age} seconds ago. */
    private static double step(Arc a, double speed, double age, float level, double rung) {
        // The logarithm to two, straight between the powers of two: smooth enough here, and there are many of them.
        double v = level * a.size * width(age) / (speed * rung);
        int whole = Math.getExponent(v);
        return Math.min(COARSEST, whole + v / Math.scalb(1.0, whole) - 1);
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    /** A roll of 0 to 1 for a puff's key. */
    private static double hash(long key, int salt) {
        long h = (key + salt * 0x632BE59BD9B4E019L) * 0x9E3779B97F4A7C15L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return ((h ^ h >>> 31) >>> 40) / (double) (1 << 24);
    }
}
