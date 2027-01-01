// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import net.minecraft.server.level.ServerLevel;

/**
 * The lava of an island born at sea (round 409): the bridge between the island, which lives in a package of its own, and
 * the lava model. The model knows the sea as a wall. A lava delta is that wall giving way: where lava reaches the sea it
 * is chilled and shattered, the rubble heaps up on the sea floor until it stands level with the face, and the next lava
 * runs out over it. So the island asks here which of the sea's columns the lava stands against, fills them itself (it
 * is the one that knows how to set rock in water, {@code SeaColumn}), and the model reads them again as ground.
 */
public final class IslandLava {

    private IslandLava() {}

    /** Is told of a column of the sea that molten lava stands against. */
    public interface Shore {
        void at(int x, int z);
    }

    /** Whether the vent still pours: its flow runs, and its clock, which may lag, has not come to the end of the pour. */
    public static boolean pouring(ServerLevel level, int x, int z) {
        LavaFlow f = flow(level, x, z);
        return f != null && f.pouring();
    }

    /** How far off the vent the lake's level is read, blocks, and in how many places. */
    private static final int LAKE_R = 10, LAKE_LOOKS = 24;

    /**
     * How far from the island's middle a flow of its own may have its vent, blocks: one down on the crater's floor, one of a
     * later eruption out on the side (round 423).
     */
    private static final int SAME = 100;

    /** On how many more columns, and how far round the vent, an island's lava wells up where no crater holds it. */
    static final int WELLS = 60;
    static final double WELL_R = 5.5;

    /** Seconds over which the rate of an island's vent follows its pulses: nine tenths of a change are done in eleven of them. */
    static final double EVEN = 5;

    /**
     * Pours lava at the vent, or feeds the flow that runs there already: {@code q} m3/s at its peak for {@code minutes}
     * of the game. Null when it runs, else why not ({@code busy}, {@code unloaded}, {@code no_ground}).
     */
    public static String pour(ServerLevel level, int x, int z, double q, double minutes) {
        return LavaFlows.startIsland(level, x, z, q, minutes);
    }

    /** The same from a row of columns, x and z one after the other, where a later eruption breaks out (round 423). */
    public static String pour(ServerLevel level, int[] row, double q, double minutes) {
        return LavaFlows.startIsland(level, row, q, minutes);
    }

    /**
     * The spatter of an island's fountains (round 409): they stood over a wide vent, so what they threw lies as a low
     * wall round it, and a lower one beside it where a second fountain played. Heaped on the vent itself, the same
     * volume was a spire.
     */
    static void spatter(ServerLevel level, LavaFlow f) {
        double all = f.spatterEighths(), way = (f.ventX * 31L + f.ventZ * 17L & 63) * Math.PI / 32;
        ConeGrowth.fall(level, f.ventX, f.ventZ, Math.max(2.5, f.craterRadius()), 3, 0.6 * all, "island");
        ConeGrowth.fall(level, f.ventX + (int) Math.round(6 * Math.cos(way)), f.ventZ + (int) Math.round(6 * Math.sin(way)),
                1.6, 2.6, 0.4 * all, "island");
    }

    /** Cubic metres of model lava that are written as one block of rock. */
    public static double metresACube() {
        double b = com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal();
        return b * b * b;
    }

    /** What a pour of {@code q} m3/s at its peak brings in so many game minutes, m3 in the model; {@code scale}: model seconds a game second. */
    public static double volume(double q, double minutes, double scale) {
        return LavaFlow.curveOf(q, minutes, scale).volumeTo(minutes * 60 * scale);
    }

    /** The flow of an island, still running, or null. */
    private static LavaFlow flow(ServerLevel level, int x, int z) {
        return LavaFlows.runningAt(level, x, z, SAME);
    }

    public static boolean runs(ServerLevel level, int x, int z) {
        return flow(level, x, z) != null;
    }

    /**
     * The face of the lava round the vent, the y of its highest block: the middle one of the columns that hold lava ten
     * blocks off. Over the vent itself the fountain heaps it up, and by that heap a lake far from full was called full:
     * the next pour was let go and the lava never came to the sea. {@link Integer#MIN_VALUE} with none running.
     */
    public static int lakeTop(ServerLevel level, int x, int z) {
        LavaFlow f = flow(level, x, z);
        if (f == null) return Integer.MIN_VALUE;
        int[] tops = new int[LAKE_LOOKS];
        int n = 0;
        for (int i = 0; i < LAKE_LOOKS; i++) {
            double a = i * 2 * Math.PI / LAKE_LOOKS;
            int cx = f.ventX + (int) Math.round(LAKE_R * Math.cos(a)), cz = f.ventZ + (int) Math.round(LAKE_R * Math.sin(a));
            if (f.holdsLava(cx, cz)) tops[n++] = f.lavaTop(cx, cz);
        }
        if (n == 0) return Integer.MIN_VALUE;
        java.util.Arrays.sort(tops, 0, n);
        return tops[n / 2];
    }

    /** Tells {@code shore} of some of the sea's columns the island's molten lava stands against, others each tick. */
    public static void shore(ServerLevel level, int x, int z, Shore shore) {
        LavaFlow f = flow(level, x, z);
        if (f != null) f.shore(shore);
    }

    /**
     * What the sea may break up of the lava at its shore: {@code cubes} blocks' worth at the most, out of the columns
     * {@code at} (x and z one after the other). It is taken as the lava's clock runs on; the answer is what was taken
     * since the last time this was asked, blocks.
     */
    public static double broken(ServerLevel level, int x, int z, int[] at, double cubes) {
        LavaFlow f = flow(level, x, z);
        return f == null ? 0 : f.broken(at, cubes * metresACube()) / metresACube();
    }

    /** Whether a column holds molten lava of the island's flow, one that has stopped and goes cold too (round 422). */
    public static boolean molten(ServerLevel level, int x, int z, int cx, int cz) {
        return LavaFlows.moltenAt(level, x, z, SAME, cx, cz);
    }

    /** A column of the sea stands filled to its face: ground to the lava from now on. */
    public static void filled(ServerLevel level, int x, int z, int cx, int cz) {
        LavaFlow f = flow(level, x, z);
        if (f != null) f.shoreFilled(cx, cz);
    }

    /** Whether a flow of the island's, running or going cold, has anything yet to do (round 422). */
    public static boolean busy(ServerLevel level, int x, int z) {
        return LavaFlows.unfinished(level, x, z, SAME);
    }

    /** Whether a flow or a kept lake answers for a column. */
    public static boolean owned(ServerLevel level, int x, int z) {
        return LavaFlows.owns(level, x, z);
    }

    /**
     * The island's lava is spent (round 422): it stands still and goes cold over {@code over} ticks at the lava's own
     * pace, from its edges in, the vent last. Asked again, it does nothing.
     */
    public static void goCold(ServerLevel level, int x, int z, long over) {
        LavaFlows.goCold(level, x, z, SAME, over);
    }

    /**
     * Ends the island's lava because days are about to pass over it at once: it sets where it lies. Returns whether all
     * its rock is written by now.
     */
    public static boolean ended(ServerLevel level, int x, int z) {
        return LavaFlows.ended(level, x, z, SAME);
    }

    /** Runs the island's lava {@code times} as fast as its own clock, or as fast as the lava timelapse where that is more. */
    public static void pace(ServerLevel level, int x, int z, int times) {
        LavaFlows.pace(level, x, z, SAME, Math.max(1, Math.min(LavaFlow.TIMELAPSE_MOST,
                Math.max(times, com.jeladastudios.ftsgeology.block.CoolingCrustBlock.lapse))));
    }
}
