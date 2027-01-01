// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The jets of a lava fountain (round 407), with nothing of the game in it, so that it can be tested on its own.
 *
 * <p>A fountain drawn from one point read as a coloured pole. A real one is several jets at once, standing over the
 * whole of the vent or breaking through a lava lake's skin here and there, each breathing on its own as the gas under
 * it comes up in slugs, so the top is never level nor still; and now and then one of them is thrown over to a side and
 * its spatter lands on the crater's rim. The jets, their breathing and the arithmetic of a throw that comes down at a
 * given place are here; {@link VentFountain} finds the vent and makes the drops.</p>
 */
public final class FountainJets {

    private FountainJets() {}

    /** The fewest and the most jets a fountain has. */
    public static final int FEWEST = 3, MOST = 8;
    /** The least a jet falls back to between its surges, as a share of its own height. */
    public static final double LEAST_PULSE = 0.3;
    /** The fastest a drop is thrown up, blocks a tick (it rises some 33 blocks); the longest one is followed, ticks. */
    public static final double FASTEST = 1.7;
    private static final int LONGEST_FLIGHT = 240;

    /**
     * One jet: where it stands from the vent's middle, blocks; its height as a share of the fountain's; the lean of
     * its throw, blocks sideways a block up; and the two beats it breathes by, ticks and phases.
     */
    public record Jet(double x, double z, double share, double leanX, double leanZ, double slow, double quick,
                      double slowPhase, double quickPhase) {

        /** How high this jet plays at a tick, a share of its own height: {@link #LEAST_PULSE} to 1. */
        public double pulse(double tick) {
            double p = 0.68 + 0.24 * Math.sin(2 * Math.PI * tick / slow + slowPhase)
                    + 0.16 * Math.sin(2 * Math.PI * tick / quick + quickPhase);
            return Math.max(LEAST_PULSE, Math.min(1.0, p));
        }
    }

    /** How many jets a vent this wide has, its radius in blocks. */
    public static int count(double radius) {
        return (int) Math.max(FEWEST, Math.min(MOST, Math.round(2.4 + radius * 0.5)));
    }

    /**
     * How far from the middle the jets of a vent this wide stand, at most: over most of a small one, and over no more
     * than the middle of a wide lake, where they would else read as fires dotted over it and not as one fountain.
     */
    public static double reach(double radius) {
        return Math.min(14.0, Math.max(0.8, radius * 0.7));
    }

    /**
     * The jets of a vent whose open cells lie at {@code cells} (x and z from its middle, blocks). The first and highest
     * stands nearest the middle; each next one on the cell furthest from those already chosen among a few drawn at
     * random, lower than the first, and leaning a little outwards.
     */
    public static List<Jet> over(List<int[]> cells, double radius, long seed) {
        Random rng = new Random(seed);
        double reach = reach(radius);
        List<int[]> near = new ArrayList<>();
        int[] middle = {0, 0};
        double best = Double.MAX_VALUE;
        for (int[] c : cells) {
            double d = Math.hypot(c[0], c[1]);
            if (d <= reach) near.add(c);
            if (d < best) {
                best = d;
                middle = c;
            }
        }
        int n = near.size() < 4 ? FEWEST : count(radius);
        List<Jet> out = new ArrayList<>(n);
        for (int k = 0; k < n; k++) {
            double x, z;
            if (k == 0 || near.isEmpty()) {
                x = middle[0] + (k == 0 ? 0 : (rng.nextDouble() - 0.5) * 1.6);
                z = middle[1] + (k == 0 ? 0 : (rng.nextDouble() - 0.5) * 1.6);
            } else {
                double far = -1;
                x = middle[0];
                z = middle[1];
                for (int t = 0; t < 6; t++) {
                    int[] c = near.get(rng.nextInt(near.size()));
                    double cx = c[0] + (rng.nextDouble() - 0.5) * 0.8, cz = c[1] + (rng.nextDouble() - 0.5) * 0.8;
                    double least = Double.MAX_VALUE;
                    for (Jet j : out) least = Math.min(least, Math.hypot(cx - j.x(), cz - j.z()));
                    if (least > far) {
                        far = least;
                        x = cx;
                        z = cz;
                    }
                }
            }
            double out1 = Math.hypot(x, z), lean = 0.02 + 0.07 * rng.nextDouble();
            double a = out1 > 0.3 ? Math.atan2(z, x) + (rng.nextDouble() - 0.5) : rng.nextDouble() * 2 * Math.PI;
            if (k == 0) lean *= 0.4;
            out.add(new Jet(x, z, k == 0 ? 1.0 : 0.38 + 0.5 * rng.nextDouble(), Math.cos(a) * lean, Math.sin(a) * lean,
                    45 + 55 * rng.nextDouble(), 14 + 14 * rng.nextDouble(), rng.nextDouble() * 2 * Math.PI,
                    rng.nextDouble() * 2 * Math.PI));
        }
        return out;
    }

    /** How high a drop thrown up at {@code vy} blocks a tick rises, blocks, in the game's steps with its friction. */
    public static double rise(double vy) {
        double y = 0, v = vy;
        for (int t = 0; t < LONGEST_FLIGHT; t++) {
            v -= LavaDroplets.G;
            if (v <= 0) break;
            y += v;
            v *= LavaDroplets.FRICTION;
        }
        return y;
    }

    /**
     * The height a fountain asked to play {@code blocks} high is drawn at: no higher than the fastest drop rises. The
     * jets' shares, their breathing and the ragged top are all taken of this height. Taken of a taller one, every jet's
     * drops were held at the same fastest throw and the fountain ended in a level line (round 418).
     */
    public static double drawn(double blocks) {
        return Math.max(0.0, Math.min(rise(FASTEST), blocks));
    }

    /** The speed to throw a drop up at so that it rises {@code blocks} blocks, no faster than {@link #FASTEST}. */
    public static double speed(double blocks) {
        if (!(blocks > 0)) return 0;
        double lo = 0, hi = FASTEST;
        if (rise(hi) <= blocks) return hi;
        for (int i = 0; i < 24; i++) {
            double mid = (lo + hi) / 2;
            if (rise(mid) < blocks) lo = mid;
            else hi = mid;
        }
        return hi;
    }

    /**
     * Ticks a drop thrown up at {@code vy} flies until it comes down past the height {@code to} blocks over where it
     * started (under it when negative); where it never rises that high, until it is back where it started.
     */
    public static int flight(double vy, double to) {
        double y = 0, v = vy, goal = rise(vy) > to ? to : 0;
        for (int t = 1; t <= LONGEST_FLIGHT; t++) {
            v -= LavaDroplets.G;
            y += v;
            v *= LavaDroplets.FRICTION;
            if (v < 0 && y <= goal) return t;
        }
        return LONGEST_FLIGHT;
    }

    /** The sideways speed a drop must leave with to be {@code blocks} blocks off after {@code ticks} ticks. */
    public static double sideways(double blocks, int ticks) {
        double sum = (1 - Math.pow(LavaDroplets.FRICTION, ticks)) / (1 - LavaDroplets.FRICTION);
        return blocks / Math.max(1.0, sum);
    }

    /**
     * How many of a fountain's drops are made at this distance, of 1: all of them near, fewer and larger ones
     * ({@link LavaDroplets#size}) far off, where single drops are lost anyway.
     */
    public static double detail(double distance) {
        if (distance <= 64) return 1.0;
        if (distance <= 192) return 1.0 - 0.45 * (distance - 64) / 128;
        return Math.max(0.25, 0.55 - 0.3 * (distance - 192) / 200);
    }
}
