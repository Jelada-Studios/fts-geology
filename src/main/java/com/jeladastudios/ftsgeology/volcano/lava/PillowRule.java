// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * How high the pillow lava a flow lays on the floor of shallow water beside it stands (round 395, reserve Y3).
 *
 * <p>Where lava runs into the sea or a lake its front is chilled at once: under the water it breaks out in lobes a
 * metre or so across, each quenched to a glassy rind before the next buds from it (pillow lava, seen on every
 * Hawaiian ocean entry and in old sea floors). Above the water the shore is the flow's own quenched rind of basalt.
 * The model does not enter water, so the flow builds no new land; only the floor next to the shore gets its pillows.
 * The first row of water beside the lava gets one or two blocks of them, the row beyond it none or one, and never so
 * many that the pile reaches the water's top: one block of water at least is always left over them, so the sea's
 * face and its shore line stay where they were.</p>
 */
public final class PillowRule {

    private PillowRule() {
    }

    /** Rows of water out from the shore that get pillows. */
    public static final int ROWS = 2;

    /**
     * Pillow blocks over the floor of a water column {@code depth} blocks deep, {@code row} columns out from the lava
     * (0 the one beside it), with the column's seeded number {@code h} in [0, 1). Zero where the water is too shallow
     * to hide a pillow under one block of water, and never as much as the depth.
     */
    public static int high(int depth, int row, double h) {
        if (depth < 2 || row < 0 || row >= ROWS) return 0;
        int want = row == 0 ? (h < 0.55 ? 2 : 1) : (h < 0.6 ? 1 : 0);
        return Math.max(0, Math.min(want, depth - 1));
    }
}
