// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

/**
 * How steep the terrain map's ground must be to be drawn as bare rock far off, in the chunks' own terms: the cliff rule
 * of the rock sequences (LithologyRule) bares a column whose ground climbs a given rise within two blocks along either
 * axis -- three in a dry climate, more where plants hold the slope, two over the tree line (ALPINE_FACES).
 *
 * <p>The map once read the sum of the two axes' slopes, over sixteen blocks, against a fixed line of 1.4: a slope of
 * two to nearly three blocks a block before any rock showed, where the chunks bare one of a block and a half. Most of a
 * range's faces were drawn as grass far off and came out as rock when walked to (round 333).</p>
 *
 * <p>The chunks bring the rock in over a band, by a field, in patches: in the green the chance climbs over a band
 * under the rise, and over the tree line the alpine rise takes over by degrees. One map sample stands for sixteen
 * columns, so here the middle of each band is the line.</p>
 */
public final class LodSlope {

    /**
     * The cliff rule's own numbers (LithologyRule): the rise of worlds made before GREENER_GROUND, the rise over the
     * tree line, the blocks over the tree line the alpine rise comes in over, and the soft band per unit of green.
     */
    public static final double STEEP_RISE = 3.0, ALPINE_RISE = 2.0, ALPINE_FADE = 12.0, SOFT_BAND = 1.5;
    /**
     * How much steeper the ground the chunks read is, over two blocks, than the map's rise over eight: the map's samples
     * are four blocks apart and see the smooth part of a slope, while the chunks' rule reads every column of a ground
     * that is rougher than that. Read as it was, the map's rise left an alpine meadow's steep patches green far off where
     * the chunks bared them; at spawn of seed 12345 the meadow's bare and green columns parted best at a map rise of
     * one and a half against the chunks' two (round 333).
     */
    public static final double ROUGH = 4.0 / 3.0;
    /** How far past a channel's flat bed, in fault widths of the preset, the river owns the ground and no cliff is laid. */
    public static final double RIVER_BANK = 3.0;

    private LodSlope() {}

    /**
     * The steepest rise along either axis over two blocks, from the ground's difference across a sample along each
     * axis: from the sample {@code step} blocks one side of it to the one {@code step} blocks the other.
     */
    public static double rise(double acrossX, double acrossZ, int step) {
        return Math.max(Math.abs(acrossX), Math.abs(acrossZ)) / step;
    }

    /** The rise that bares the ground: the climate's {@code rise}, or past half the alpine fade over the tree line the alpine one. */
    public static double need(double rise, int ground, int treeLine) {
        return ground - treeLine >= ALPINE_FADE / 2 ? Math.min(rise, ALPINE_RISE) : rise;
    }

    /** Whether ground climbing {@code rise} over two blocks shows bare rock, against {@code need} and a soft band below it. */
    public static boolean bare(double rise, double need, double band) {
        return rise >= need - band / 2;
    }

    /** The least rise that could ever bare the ground for climate rises of {@code dry} and {@code humid}: under it, no need to ask. */
    public static double least(double dry, double humid) {
        return Math.min(ALPINE_RISE, Math.min(dry, humid)) - SOFT_BAND / 2;
    }
}
