// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lahar;

/**
 * How a lahar's mud, a depth in blocks and parts of one, is written in whole blocks (round 409). Pure, so its cases
 * can be tested. Nothing here is lighter than a block: there is no layer of mud.
 */
public final class MudRule {

    private MudRule() {}

    /** Mud thinner than this over a column's ground is not written: it wets the ground and is gone. */
    public static final double SHOWN_FROM = 0.35;
    /** Mud already written stays until it is thinner than this. */
    public static final double GONE_UNDER = 0.2;
    /** A settled deposit thinner than this leaves nothing of itself. */
    public static final double LEAST = 0.12;
    /** How far the true height may be from a written one before it is written again: half a block and some slack. */
    static final double SLACK = 0.75;

    /**
     * The blocks of mud a column shows, counted from the block its ground's top is in.
     *
     * @param base  how far up in that block the ground's top is: 0 for whole ground, a half for a bottom slab
     * @param depth the mud over it
     * @param shown the blocks written now
     */
    public static int blocks(double base, double depth, int shown) {
        if (depth < (shown > 0 ? GONE_UNDER : SHOWN_FROM)) return 0;
        double exact = base + depth;
        if (shown > 0 && Math.abs(exact - shown) < SLACK) return shown;
        return Math.max(1, (int) Math.floor(exact + 0.5));
    }

    /**
     * What to add to every column's settled height before it is cut down to whole blocks, so that all of them together
     * hold what is to be left lying: rounded each on its own, a wide sheet under half a block would vanish and a thick
     * one grow. The same for every column, so the deposit's edge follows the mud's own thickness and does not speckle.
     *
     * @param settled each column's settled thickness, blocks (its share of what lay there, {@link LaharLaw#DEPOSIT_SHARE})
     * @param n       how many there are
     * @param total   blocks to be left lying
     */
    public static double offset(double[] settled, int n, double total) {
        double lo = 0.0, hi = 1.0;
        for (int i = 0; i < 24; i++) {
            double mid = 0.5 * (lo + hi);
            if (sum(settled, n, mid) < total) lo = mid;
            else hi = mid;
        }
        return hi;
    }

    /** Blocks a column keeps of its settled thickness with that offset ({@link #offset}). */
    public static int left(double settled, double offset) {
        return settled < LEAST ? 0 : (int) Math.floor(Math.min(settled + offset, settled + 1.0 - LEAST));
    }

    private static double sum(double[] settled, int n, double offset) {
        double s = 0.0;
        for (int i = 0; i < n; i++) s += left(settled[i], offset);
        return s;
    }
}
