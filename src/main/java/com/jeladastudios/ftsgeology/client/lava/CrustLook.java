// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The plain arithmetic of the vanilla look of a lava flow's surface (round 355), with nothing of the game in it, so
 * that it can be tested on its own.
 *
 * <p>The owner found the crust ramp ({@link CrustRamp}) odd beside vanilla lava: a made-up picture of plates that
 * stepped its frame column by column, now here, now there, and was drawn stretched on the walls of the steps. The
 * look here is the blocks' own: a column is open lava ({@code lava_still} on top, {@code lava_flow} on its sides), or
 * crusted or hot crust (the mod's cooling crust, the hot crust darker; vanilla's {@code magma} for the crusted
 * before round 389), each a whole sprite at sixteen pixels a
 * block, as {@code MoltenLavaBlock} is drawn. A column changes its look twice in its life at most, so its tile's crust
 * is built again only then.</p>
 *
 * <p>The stage comes from the packet's crust state, which the server scales by the same seeded factor it moves each
 * column's thresholds by, so that 102 and 255 are where the blocks under the surface turn crusted and hot crust.</p>
 *
 * <p>Walls are cut into strips a block high from their top down ({@link #strips}), each drawn with the sprite once, so
 * that a wall two or three blocks high shows the texture at the scale of one block, as a column of vanilla lava would,
 * never pulled out over the whole height.</p>
 */
public final class CrustLook {

    private CrustLook() {}

    /** The looks of a column: open lava, crusted, hot crust. */
    public static final int OPEN = 0, CRUSTED = 1, HOT = 2;
    /**
     * Crust states (0 to 255) from which a column shows crusted and hot crust: the server's thresholds, 0.04 m (round
     * 389; 0.1 m before) and 0.25 m of crust, over its hot crust threshold, which the state's 255 stands for.
     */
    public static final int CRUSTED_FROM = 41, HOT_FROM = 255;
    /** Most strips a wall is cut into; a taller wall's lowest strip takes the rest (walls are 24 blocks at most). */
    public static final int MOST_STRIPS = 32;
    /** Values a strip takes in {@link #strips}' output. */
    public static final int STRIP = 6;

    /** A column's look from its crust state. */
    public static int stage(int crust) {
        if (crust >= HOT_FROM) return HOT;
        if (crust >= CRUSTED_FROM) return CRUSTED;
        return OPEN;
    }

    /**
     * The grey a column's crust picture is multiplied by (round 389): crusted lava shows the cooling crust as it is,
     * black with glowing cracks; the thicker hot crust the same picture darker, its cracks dimmer as it cools.
     */
    public static float dim(int stage) {
        return stage == HOT ? 0.5f : 1f;
    }

    /** The glow of a column's crust in block light: crusted lava glows in its cracks, hot crust only a little. */
    public static int glow(int stage) {
        return stage == CRUSTED ? 12 : stage == HOT ? 7 : 15;
    }

    /**
     * Cuts a wall into strips a block high from its top down. The wall runs from end a to end b; at a it stands from
     * {@code a0} up to {@code a1}, at b from {@code b0} to {@code b1}, in blocks. Each strip is written to {@code out}
     * as {@link #STRIP} values: its bottom and top at a, its bottom and top at b, and how far down the sprite its bottom
     * reaches at a and at b, in blocks (its top always at the sprite's top, 0; a whole strip reaches 1). An end that
     * has run out of wall before the other gives a strip of no height there. Returns the strips written; none for a
     * wall with no height at either end.
     */
    public static int strips(float a0, float a1, float b0, float b1, float[] out) {
        int n = 0;
        for (int k = 0; k < MOST_STRIPS; k++) {
            float at = a1 - k, bt = b1 - k;
            if (at <= a0 + 1e-4f && bt <= b0 + 1e-4f) break;
            boolean last = k == MOST_STRIPS - 1;
            float ab = last ? a0 : Math.max(a0, at - 1), bb = last ? b0 : Math.max(b0, bt - 1);
            at = Math.max(at, a0);
            bt = Math.max(bt, b0);
            int o = STRIP * n++;
            out[o] = ab;
            out[o + 1] = at;
            out[o + 2] = bb;
            out[o + 3] = bt;
            out[o + 4] = Math.min(1f, at - ab);
            out[o + 5] = Math.min(1f, bt - bb);
        }
        return n;
    }
}
