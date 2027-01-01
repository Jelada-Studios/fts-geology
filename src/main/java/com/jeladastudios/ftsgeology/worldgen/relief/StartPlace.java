// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where a new relief world puts its first spawn (round 402): anywhere, as it always has (RANDOM), or near a kind of
 * ground the player wants to begin by. Only the spawn is chosen by it; the world's ground is the same whichever is
 * picked. The rules here are plain numbers, kept apart from the search ({@link ReliefStartPlace}) for the unit tests.
 */
public enum StartPlace {
    RANDOM, MOUNTAIN_FOOT, VOLCANO, RIFT, COAST, RIVER_PLAIN, YELLOWSTONE,
    /** The very point the player clicked on the world creation screen's map (round 416); the config cannot ask for it. */
    MAP;

    /** The name in the config and the language keys: "mountain_foot". */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The places a config can ask for: all but the map's, which needs a point. */
    public static final List<StartPlace> FOR_CONFIG = List.of(RANDOM, MOUNTAIN_FOOT, VOLCANO, RIFT, COAST, RIVER_PLAIN, YELLOWSTONE);

    /** A name from the config or a command, any case; RANDOM for one not known. */
    public static StartPlace parse(String s) {
        if (s == null) return RANDOM;
        String t = s.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        for (StartPlace p : values()) if (p.name().equals(t)) return p;
        return RANDOM;
    }

    /** How far the spawn may lie from the ground found for it, near and far, in blocks. */
    public static final int NEAR = 300, FAR = 1500;
    /** For the coast and the river plain: near the water, but off its banks. */
    public static final int WATER_NEAR = 40, WATER_FAR = 300;
    /**
     * How far past a large volcano's reach the spawn stays at least, blocks: the spawn then moves up to a few chunks to
     * grass, and stays out of the reach.
     */
    public static final int PAST_REACH = 200;

    /**
     * The distances from the ground found that a spawn is looked for at, {near, far}: for a volcano past its reach
     * (lava and ash fall inside it), as far out again beyond it as the others; for water close by; for the rest
     * {@link #NEAR} to {@link #FAR}. {@code reach} counts for a volcano only.
     */
    public static int[] band(StartPlace p, int reach) {
        return switch (p) {
            case COAST, RIVER_PLAIN -> new int[]{WATER_NEAR, WATER_FAR};
            case VOLCANO -> new int[]{Math.max(NEAR, reach + PAST_REACH), Math.max(FAR, reach + PAST_REACH + FAR - NEAR)};
            // Yellowstone's distances are from its caldera's wall (rimDistance); the band is wide enough to hold
            // its long side and its short one.
            case YELLOWSTONE -> new int[]{(int) ReliefYellowstone.HALF_ACROSS + NEAR, (int) ReliefYellowstone.HALF_LONG + FAR};
            default -> new int[]{NEAR, FAR};
        };
    }

    /**
     * How far a column lies outside a ring-shaped wall, blocks, from its distance to the middle and its reading on the
     * ring (1 on the wall, 2 twice as far out the same way): negative inside.
     */
    public static double rimDistance(double fromMiddle, double ring) {
        if (ring <= 0) return -fromMiddle;
        return fromMiddle - fromMiddle / ring;
    }

    /**
     * The points round a place to try for a spawn, nearest first: rings {@code step} apart from {@code near} to
     * {@code far}, a point about every {@code step} blocks round each, beginning on the side facing {@code facing}
     * (radians, the way to the world's normal spawn) and going out both ways from it.
     */
    public static List<int[]> around(int x, int z, int near, int far, int step, double facing) {
        List<int[]> out = new ArrayList<>();
        if (step <= 0 || far < near) return out;
        for (int r = near; r <= far; r += step) {
            int n = Math.max(8, (int) Math.round(2 * Math.PI * r / step));
            double each = 2 * Math.PI / n;
            for (int k = 0; k < n; k++) {
                // 0, +1, -1, +2, -2 ...: the facing side first.
                int j = (k + 1) / 2 * (k % 2 == 1 ? 1 : -1);
                double a = facing + j * each;
                out.add(new int[]{x + (int) Math.round(Math.cos(a) * r), z + (int) Math.round(Math.sin(a) * r)});
            }
        }
        return out;
    }

    /** Whether a point lies within {@code apart} blocks of any place already tried. */
    public static boolean nearAny(List<int[]> tried, int x, int z, int apart) {
        long a2 = (long) apart * apart;
        for (int[] t : tried) {
            long dx = x - t[0], dz = z - t[1];
            if (dx * dx + dz * dz < a2) return true;
        }
        return false;
    }

    /** The grid a water body is gone over on, blocks, and how many of its cells make it the sea: two square kilometres. */
    static final int BODY_STEP = 64, SEA_CELLS = 500;

    /** Whether a point's coarse ground lies under water at the sea's level. */
    @FunctionalInterface
    public interface Wet {
        boolean at(int x, int z);
    }

    /**
     * Whether the water at a point is the sea and not a closed hollow under its level: gone over cell by cell on a grid of
     * {@link #BODY_STEP} until it proves larger than {@link #SEA_CELLS} cells. The cells of a closed one are put in
     * {@code closed}, so its other shores are known at once. A search out of time ({@code late}) says no.
     */
    public static boolean openSea(int x, int z, Wet wet, java.util.Set<Long> closed, java.util.function.BooleanSupplier late) {
        java.util.ArrayDeque<int[]> todo = new java.util.ArrayDeque<>();
        java.util.Set<Long> body = new java.util.HashSet<>();
        int cx = Math.floorDiv(x, BODY_STEP), cz = Math.floorDiv(z, BODY_STEP);
        for (int dx = 0; dx <= 1; dx++) for (int dz = 0; dz <= 1; dz++) {
            join(cx + dx, cz + dz, wet, body, todo);
        }
        for (long k : body) if (closed.contains(k)) return false;
        while (!todo.isEmpty()) {
            if (body.size() > SEA_CELLS) return true;
            if (late.getAsBoolean()) return false;
            int[] c = todo.poll();
            join(c[0] + 1, c[1], wet, body, todo);
            join(c[0] - 1, c[1], wet, body, todo);
            join(c[0], c[1] + 1, wet, body, todo);
            join(c[0], c[1] - 1, wet, body, todo);
        }
        if (body.size() > SEA_CELLS) return true;
        closed.addAll(body);
        return false;
    }

    private static void join(int cx, int cz, Wet wet, java.util.Set<Long> body, java.util.ArrayDeque<int[]> todo) {
        long k = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        if (body.contains(k) || !wet.at(cx * BODY_STEP, cz * BODY_STEP)) return;
        body.add(k);
        todo.add(new int[]{cx, cz});
    }
}
