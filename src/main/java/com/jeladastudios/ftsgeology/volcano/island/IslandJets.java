// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * When an island's vent throws, how high and which way (round 409), pure: the server, which lays the rock that falls,
 * and every client, which draws it flying, work out the same jets from the island's seed and the world's own clock, so
 * nothing is sent for them. A wet eruption works in single blasts, one every few seconds, black and pointed like
 * cypresses; every few minutes they run together into an uprush that stands for a minute or more and reaches twice as
 * high (Thorarinsson's Surtsey). Between blasts there is only steam.
 */
public final class IslandJets {

    private IslandJets() {}

    /** The clock is cut into slots of this many ticks with one blast in each; it comes within the first {@link #SPREAD}. */
    public static final int SLOT = 150, SPREAD = 90;
    /** Uprushes: one in most slots of this many ticks. */
    public static final int RUSH_SLOT = 4800;
    /** How high blasts and uprushes reach over the sea, blocks. */
    public static final double LEAST = 38, MOST = 85, RUSH_LEAST = 80, RUSH_MOST = 135;
    /** The most fingers a blast has. */
    public static final int FINGERS = 9;
    /** Gravity and drag of what is thrown, blocks a tick each tick and the share of its speed kept: rock through air. */
    public static final double GRAVITY = 0.05, DRAG = 0.988;

    /** One finger of a blast: the way it goes, how far it leans, how high, how many ticks after the first, and how broad. */
    public record Finger(double bearing, double lean, double height, int after, double spread) {}

    /** One blast: the tick it comes, the way most of it goes, its height and its fingers. */
    public record Jet(long at, double bearing, double height, Finger[] fingers) {}

    /** A long uprush: its first and last tick and how high it stands. */
    public record Rush(long from, long until, double height) {
        public boolean on(long now) {
            return now >= from && now < until;
        }
    }

    private static double dice(long seed, long slot, int what) {
        return SeedHash.rand01(SeedHash.mix(SeedHash.mix(seed ^ slot * 0x9E3779B97F4A7C15L) + what * 0xC2B2AE3D27D4EB4FL));
    }

    /** The slot a tick lies in. */
    public static long slot(long now) {
        return Math.floorDiv(now, SLOT);
    }

    /**
     * The blast of a slot, for a crest standing at {@code crest} over the sea: held down by the water over the vent until
     * the crest breaks the face.
     */
    public static Jet jet(long seed, long slot, double crest) {
        long at = slot * SLOT + (long) (dice(seed, slot, 1) * SPREAD);
        double reach = reach(crest);
        double u = dice(seed, slot, 2);
        double height = (LEAST + (MOST - LEAST) * u) * reach;
        double bearing = dice(seed, slot, 3) * 2 * Math.PI;
        Finger[] f = new Finger[5 + (int) (dice(seed, slot, 4) * (FINGERS - 4))];
        for (int i = 0; i < f.length; i++) {
            double a = dice(seed, slot, 10 + i * 5), b = dice(seed, slot, 11 + i * 5), c = dice(seed, slot, 12 + i * 5);
            // Most lean the blast's own way, some anywhere; the ones that lean most reach least high.
            double way = bearing + (i % 3 == 2 ? 2 * Math.PI * a : 2.2 * (a - 0.5));
            double lean = Math.toRadians(35) * b;
            double high = height * (i == 0 ? 1 : 0.5 + 0.5 * c) * (1 - 0.35 * b);
            f[i] = new Finger(way, lean, high, i == 0 ? 0 : (int) (dice(seed, slot, 13 + i * 5) * 14),
                    0.6 + 0.8 * dice(seed, slot, 14 + i * 5));
        }
        return new Jet(at, bearing, height, f);
    }

    /** The share of its height a blast keeps with the crest this high over the sea: next to none eight blocks down. */
    public static double reach(double crest) {
        return Math.max(0.15, Math.min(1, (crest + 8) / 12));
    }

    /** The uprush of the slot a tick lies in, or null where that slot has none. */
    public static Rush rush(long seed, long now) {
        long slot = Math.floorDiv(now, RUSH_SLOT);
        if (dice(seed, slot, 101) < 0.15) return null;
        // Around 80 seconds as a rule, from a quarter of a minute to nearly three.
        double u = dice(seed, slot, 102);
        long length = (long) (20 * (15 + 160 * u * u * (0.6 + 0.4 * u) + 45 * u));
        long from = slot * RUSH_SLOT + (long) (dice(seed, slot, 103) * (RUSH_SLOT - length - 200));
        return new Rush(from, from + length, RUSH_LEAST + (RUSH_MOST - RUSH_LEAST) * dice(seed, slot, 104));
    }

    /** One of the fingers an uprush is made of, one after another: its {@code n}th beat, with the whole of it {@code height} high. */
    public static Finger beat(long seed, long n, double height) {
        double lean = 0.16 * Math.sqrt(-2 * Math.log(Math.max(1e-6, dice(seed, n, 201)))) * 0.75;
        return new Finger(dice(seed, n, 202) * 2 * Math.PI, Math.min(0.45, lean), height * (0.55 + 0.45 * dice(seed, n, 203)) * (1 - 0.6 * Math.min(0.45, lean)),
                0, 0.7 + 0.7 * dice(seed, n, 204));
    }

    /** The speed to throw with, blocks a tick, to reach {@code height} against {@link #GRAVITY} and {@link #DRAG}. */
    public static double launch(double height) {
        double lo = 0, hi = 12;
        for (int i = 0; i < 24; i++) {
            double v = (lo + hi) / 2;
            if (apex(v) < height) lo = v;
            else hi = v;
        }
        return (lo + hi) / 2;
    }

    /** How high something thrown straight up at {@code v} blocks a tick gets. */
    static double apex(double v) {
        double y = 0;
        for (int i = 0; i < 600; i++) {
            v = (v - GRAVITY) * DRAG;
            if (v <= 0) return y;
            y += v;
        }
        return y;
    }

    /** Ticks something thrown at {@code v} up takes to come back to where it was thrown from. */
    public static int flight(double v) {
        double y = 0;
        for (int i = 1; i < 2000; i++) {
            v = (v - GRAVITY) * DRAG;
            y += v;
            if (y <= 0) return i;
        }
        return 2000;
    }
}
