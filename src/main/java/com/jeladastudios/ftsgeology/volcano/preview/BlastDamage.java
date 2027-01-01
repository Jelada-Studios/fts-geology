// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * How hard an eruption's pressure wave strikes at a distance, and what of the land gives way to it: plain numbers, no
 * world. {@link PressureWave} does to the blocks what this says.
 *
 * <p>A blast is measured by its peak overpressure, here in pounds a square inch as the tables have it. Near its source
 * it falls about as one over the distance, further off faster. An eruption says how far out three of its values lie, and
 * the curve is drawn through them, straight between each two on a log-log sheet:</p>
 * <ul>
 *   <li>{@link #FELLS}, 5 psi: a forest is blown down (Glasstone and Dolan, The Effects of Nuclear Weapons, 1977,
 *       chapter 5; the felled ring round Mount St. Helens in 1980);</li>
 *   <li>{@link #STRIPS}, 2 psi: trees stand, their leaves and thin branches gone in good part (St. Helens' belt of
 *       standing dead trees);</li>
 *   <li>{@link #FAINT}, 1 psi: nothing more than a shaking, and here the end of it.</li>
 * </ul>
 * <p>The caldera's own three, 900, 1600 and 2500 blocks, fit one power of the distance (-1.6) all the way.</p>
 *
 * <p>No belt has an edge. A forest is not made of one tree: the share of it that gives way at a pressure climbs
 * smoothly about the pressure that takes half of it ({@link #share}), steeply for trunks, slowly for leaves.</p>
 *
 * @param fell  blocks out to which the trees go down
 * @param strip blocks out to which they are stripped
 * @param reach blocks at which the wave does nothing any more; 0 for an eruption without one
 */
public record BlastDamage(double fell, double strip, double reach) {

    /** The overpressures at the three distances, and the most reckoned with at the vent itself, psi. */
    static final double FELLS = 5, STRIPS = 2, FAINT = 1, MOST = 30;

    /** The great caldera eruption's three distances, blocks. */
    public static final double CALDERA_FELL = 900, CALDERA_STRIP = 1_600, CALDERA_REACH = 2_500;

    /** Trees that stand through it even where the forest is down: about one in eight, as snags. */
    static final double SNAGS = 0.125;
    /** The most of the open turf that is torn up. */
    static final double TURF = 0.8;
    /** What the wave takes from a body at the vent, half hearts. */
    static final double WORST_BLOW = 30;

    /** The peak overpressure {@code r} blocks from the vent, psi: {@link #MOST} at the most, 0 past the reach. */
    public double psi(double r) {
        if (reach <= 0 || fell <= 0 || r >= reach) return 0;
        if (r <= fell) return Math.min(MOST, FELLS * fell / Math.max(r, 1e-6));
        // An eruption that gives the two inner distances as one still has its forest thin out over some ground.
        double strips = Math.min(Math.max(strip, fell * 1.25), 0.5 * (fell + reach));
        return r <= strips ? between(r, fell, FELLS, strips, STRIPS) : between(r, strips, STRIPS, reach, FAINT);
    }

    /** The value at {@code r} on the straight log-log line through two points. */
    private static double between(double r, double r0, double p0, double r1, double p1) {
        double t = Math.log(r / r0) / Math.log(r1 / r0);
        return p0 * Math.pow(p1 / p0, t);
    }

    /** The share of a great many alike things that gives way at {@code psi}: a half at {@code half}, the climb by {@code steep}. */
    static double share(double psi, double half, double steep) {
        return psi <= 0 ? 0 : 1 / (1 + Math.pow(half / psi, steep));
    }

    /** What is left of an effect as the pressure comes down to nothing: whole above 1.5 psi, none at 1. */
    private static double last(double psi) {
        return Math.max(0, Math.min(1, (psi - FAINT) / 0.5));
    }

    /** The share of the trees thrown down. */
    public static double treesDown(double psi) {
        return (1 - SNAGS) * share(psi, 4.2, 8);
    }

    /** The share of the leaves blown off. */
    public static double leavesOff(double psi) {
        return share(psi, 2.9, 3.6) * last(psi);
    }

    /** The share of the small plants and the snow swept away. */
    public static double plantsOff(double psi) {
        return share(psi, 1.65, 10) * last(psi);
    }

    /** The share of the open grass torn down to its soil. */
    public static double turfTorn(double psi) {
        return TURF * share(psi, 4.4, 8);
    }

    /** The share of a build's glass, doors, torches and the like broken, where that is allowed. */
    public static double fittingsBroken(double psi) {
        return psi < STRIPS ? 0 : share(psi, 1.8, 6);
    }

    /** What the wave takes from a body, half hearts: {@link #WORST_BLOW} at the vent, nothing at the reach. */
    public static double blow(double psi) {
        return psi <= FAINT ? 0 : WORST_BLOW * Math.pow((psi - FAINT) / (MOST - FAINT), 0.8);
    }

    /** How fast it throws a body outwards, blocks a tick: the wind behind the front, 0 at the reach. */
    public static double shove(double psi) {
        return psi <= FAINT ? 0 : 0.32 * Math.sqrt(psi - FAINT);
    }

    /**
     * A number from 0 to 1 that belongs to a place, the same each time it is asked: a chunk the wave has half gone over
     * when it is let go is gone over again later, to the same end, and nothing is taken twice.
     */
    static double lot(int x, int y, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ y * 0x165667B19E3779F9L ^ salt * 0xD6E8FEB86659FD93L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        h ^= h >>> 32;
        return (h >>> 11) * 0x1.0p-53;
    }

    /**
     * The same, but alike for neighbours within {@code cell} blocks: half of it the patch's own and half the block's,
     * spread out again to fall evenly between 0 and 1. A crown loses whole boughs then and the turf goes in patches,
     * where a lot for each block alone left both as an even sieve.
     */
    static double patchy(int x, int y, int z, int cell, int salt) {
        double s = 0.5 * (lot(Math.floorDiv(x, cell), Math.floorDiv(y, cell), Math.floorDiv(z, cell), salt)
                + lot(x, y, z, salt + 1));
        return s < 0.5 ? 2 * s * s : 1 - 2 * (1 - s) * (1 - s);
    }
}
