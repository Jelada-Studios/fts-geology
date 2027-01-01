// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

/**
 * How a river's water comes down to the lake it runs into (LEVEL_MOUTHS). The river's way into a lake was laid falling
 * evenly to its last point, which lies out in the lake, and the lake's own water covers the part of it past the shore: what
 * was left of the fall came down all at once in the open mouth, where the river is at its widest, in an arrow round the
 * river's end.
 *
 * <p>So the last reach of the river, all of the mouth where it widens toward the shore, stands at the lake's own level: the
 * lake reaches that far up the river's bed. Above it the river may stand over the lake only by a block for every
 * {@link #APART} blocks further from the lake's water, so it comes down in single steps well apart, in its own channel.
 * Where the river falls faster than that by itself it is let down under its banks by {@link #MOST} blocks at the most, less
 * the further it is from the lake, and keeps its own slope above: its steps come closer together, but no deep slot is cut
 * for it. The water is only ever lowered, and never under the lake; the bed and the banks are laid from it as anywhere.</p>
 *
 * <p>How far a place lies from the lake is asked of the lake's own grid, so two rivers that meet by the lake are held to
 * the same water there, and a place gives the same answer whichever river's cell it is asked from.</p>
 */
final class LevelMouths {

    private LevelMouths() {}

    /** The least of the river, from the lake's water on, that stands at the lake's level, blocks. */
    static final double FLAT = 20.0;
    /** The most of it, however wide the river, and what is added for the lake's grid, whose points lie apart, blocks. */
    static final double FLAT_MOST = 45.0, FLAT_OVER = 6.0;
    /** Where in its block the river's water stands at the lake's level, at the least and at the most. */
    static final double LEVEL_LOW = 0.05, LEVEL_HIGH = 0.3;
    /** How far apart the steps of one block above it lie at the least, blocks. */
    static final double APART = 20.0;
    /** How far under where its banks would have it the water is let down at the most, blocks. */
    static final double MOST = 3.0;
    /** Over how many blocks above the level reach a river that falls faster is left more and more to its own water. */
    static final double FADE = 120.0;
    /** Below a lake a river runs out of, how many blocks further from it it has to be for each block it may be let down. */
    static final double OUTLET = 12.0;

    /**
     * How far up from the lake's water a river stands at its level that is {@code half} wide either side and widens over
     * {@code widens} half widths. Its water is worked out at points {@code step} blocks apart and runs straight from one to
     * the next, so it begins to rise at the last point within this reach: a step's length is added.
     */
    static double flat(double half, double widens, double step) {
        return Math.max(FLAT, Math.min(FLAT_MOST, half * widens)) + FLAT_OVER + step;
    }

    /**
     * The level the river stands at by a lake at {@code water}: in the same block, and never close under the next. A rill's
     * bed lies as deep under its water wherever in the block that stands, so near the block's top it was a column wide at
     * the most, with gaps; and a river no more than a hair over a lake that stands there was a block over it.
     */
    static double level(double water) {
        double block = Math.floor(water);
        return block + Math.max(LEVEL_LOW, Math.min(LEVEL_HIGH, water - block));
    }

    /** The highest the water may stand {@code off} blocks from the water of a lake at {@code level}. */
    static double cap(double level, double flat, double off) {
        return level + Math.max(0.0, off - flat) / APART;
    }

    /** How far from a lake at {@code level} water at {@code water} may stand and still be let down, blocks. */
    static double reach(double water, double level, double flat) {
        return flat + Math.min(FADE, Math.max(0.0, water - level) * APART);
    }

    /**
     * The river's water at a place where it would stand at {@code water}, {@code off} blocks from the lake's water;
     * {@code own} is the water the place would have by its own slope and banks, whatever stands above it, and
     * {@code allowed} how far under that it may be let down at the most.
     */
    static double water(double water, double own, double level, double flat, double off, double allowed) {
        if (water <= level) return water;
        double most = MOST * (1.0 - BedProfile.smooth((off - flat) / FADE));
        double least = Math.max(level, own - Math.min(most, allowed));
        return Math.min(water, Math.max(cap(level, flat, off), least));
    }
}
