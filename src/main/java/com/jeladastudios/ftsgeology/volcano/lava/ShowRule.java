// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * What a column of a running flow shows while it runs (round 391): open lava, a crust, or set rock, decided column by
 * column as the flow goes, so that the set flow is laid down in the process and never all at once at its end.
 *
 * <ul>
 * <li>A column whose lava has <b>stopped</b> (the model let its cell fall asleep: still for a while, and no vent pours
 *     into it) shows set rock as soon as its crust has closed, and till then the crust it has: the surface completes behind the front,
 *     where the lava has done moving, while the flow still runs ahead. A cell that wakes again under new lava shows
 *     lava again only where the new lava stands at least {@link #RISE} eighths over the rock shown, as fresh lava
 *     poured over it. A cell that wakes because the lava beside it drained away sinks with it, and its rock goes down
 *     with it from {@link #SINK} eighths on: a crust with nothing left under it does not stand.</li>
 * <li>A column that is <b>moving</b> shows open lava in a torn skin or a channel, and else by its crust: open,
 *     crusted, hot crust, as before. A crust once shown is not shown open again unless it is torn: it only
 *     thickens (and the blocks are not written back and forth as the seeded thresholds or the margin change).</li>
 * <li>A moving column at the <b>margin</b> of the sheet, with a side no lava has reached, shows at least a crust: the
 *     edge of a flow is its coldest part, so a crust rings the open lava and never a band of dull red outside it.</li>
 * </ul>
 *
 * <p>Pure rules over the numbers the flow model gives; the driver ({@code volcano.LavaFlow}) asks them per column
 * after each physics tick.</p>
 */
public final class ShowRule {

    private ShowRule() {}

    /** The model's bits that show a cell open: its skin torn, a channel, or a stream's open lava running through it. */
    public static final int OPEN_BITS = LavaGrid.BIT_TORN | LavaGrid.BIT_CHANNEL | LavaGrid.BIT_CARRIED;

    /** Stages as written: the three molten stages, and set rock. */
    public static final byte OPEN = 0, CRUSTED = 1, HOT = 2, ROCK = 3;
    /** Eighths new lava must stand over a column shown as rock to be written as lava again. */
    public static final int RISE = 2;
    /** Eighths the lava of a column shown as rock must have sunk under that rock for the rock to be written down to it. */
    public static final int SINK = 8;

    /**
     * The stage of a live column.
     *
     * @param asleep   the model's cell has stopped (asleep)
     * @param open     its skin is torn or it is part of a channel
     * @param margin   a side of it has had no lava yet
     * @param crust    the crust it has grown, m
     * @param crustedAt crust from which it shows crusted, m (seeded per column)
     * @param hotAt    crust from which it shows the hot crust, m (seeded per column)
     * @param shown    the molten stage the column shows now, or -1 where it shows none
     */
    public static byte live(boolean asleep, boolean open, boolean margin, double crust, double crustedAt, double hotAt,
                            int shown) {
        return live(asleep, open, margin, false, crust, crustedAt, hotAt, shown);
    }

    /**
     * The stage of a live column, with its levee (round 399, Y2): a moving column at the margin of a sheet wider than
     * its margins ({@code levee}: a side neighbour of it is lava that is no margin) shows a crust even where its skin is
     * torn, so every edge of a running flow wears the crust levee and the open lava runs inside it. A sheet one or two
     * columns wide has no inner column; there a torn skin shows open as before, or the whole stream would be crust.
     * Nor is a column that is the stream itself ({@link LavaGrid#BIT_CARRIED}) given for a levee (round 422): where a
     * narrow stream had a skinned column on both sides, the open column over it and the one under it were crusted, and
     * the stream lay in pieces. The caller gives such a column for an awake one as well, or the stopped ones at the
     * corners of a stream running aslant would have set.
     */
    public static byte live(boolean asleep, boolean open, boolean margin, boolean levee, double crust, double crustedAt,
                            double hotAt, int shown) {
        if (asleep && crust >= crustedAt) return ROCK;
        if (open && !(margin && levee)) return OPEN;
        byte s = crust >= hotAt ? HOT : crust >= crustedAt ? CRUSTED : OPEN;
        if (margin && s == OPEN) s = CRUSTED;
        if ((shown == CRUSTED || shown == HOT) && shown > s) s = (byte) shown;
        return s;
    }

    /**
     * Whether a column shown as set rock is written as lava again: only an awake cell whose lava stands at least
     * {@link #RISE} eighths over the rock (a fresh flow over it). Otherwise the rock stays as it is.
     */
    public static boolean reopens(boolean asleep, int shownT, int wantT) {
        return !asleep && wantT - shownT >= RISE;
    }

    /**
     * Whether the lava of a column shown as set rock has gone from under it (round 409): a cell that had stopped wakes
     * when the lava beside it drains away, and drains too. The rock stood on at its old height, a post a block wide and
     * nine high in the vent of an island whose lake went down between two pours. From {@link #SINK} eighths on the
     * column is written again as it is now, lava or rock; less than that is the give of a crust, and it stays.
     */
    public static boolean sinks(int shownT, int nowT) {
        return shownT - nowT >= SINK;
    }

    /**
     * Whether a column shown as set rock stays as it is: no fresh lava stands well over it ({@link #reopens}) and its own
     * has not drained from under it ({@link #sinks}). {@code wantT} is what it would show, thinned to the sheet's edge,
     * {@code nowT} the height its lava and rock have in the model.
     */
    public static boolean staysRock(boolean asleep, int shownT, int wantT, int nowT) {
        return !reopens(asleep, shownT, wantT) && !sinks(shownT, nowT);
    }

    /**
     * The eighths of rock at the margin of a set flow: half, two at least, so that the sheet thins to its edge and does
     * not stop in a wall. Elsewhere, and for a thin sheet, as it is.
     */
    public static int edgeEighths(int e, boolean margin) {
        return margin && e > 2 ? Math.max(2, (e + 1) / 2) : e;
    }

    /**
     * Rings over which a sheet thins to its edge (round 394, T2): a column at the edge shows two eighths at most, the
     * next ring in four, the next six; from the third ring in, what the model gives.
     */
    public static final int TAPER_RINGS = 3;

    /**
     * The most eighths a column shows by one column {@code ring} away that has had no lava (round 394, T2): the model's
     * Bingham sheet ends in a blunt front a block or more high, where the owner asks for a flow that thins to its edge in
     * eighths as Flowing Fluids water does and steps to its neighbour softly. Since round 428 only a free edge
     * thins the sheet: ground that stands {@code rise} eighths over the ground under the lava holds it as a bank does, and
     * the lava lies against it as high as it stands there. Thinned towards a bank as well, the sheet left a trough all
     * along the foot of the older ground, up to two blocks deep.
     */
    public static int edgeCap(int ring, int rise) {
        return Math.max(0, rise) + 2 * Math.max(1, ring);
    }

    /** {@code e} eighths under a cap of {@link #edgeCap}; one at the least where there was any. */
    public static int under(int e, int cap) {
        return Math.max(Math.min(e, 1), Math.min(e, cap));
    }

    /**
     * The eighths of rock a column sets into: what the model froze, but not under what is shown as rock already (its own
     * layers are not taken down) unless the lava sank away from under that ({@link #sinks}), and at least one where lava
     * was ever shown (no hole in the set sheet).
     */
    public static int setEighths(int frozen, boolean everLava, boolean shownRock, int shownRockE) {
        int e = frozen;
        if (shownRock && !sinks(shownRockE, e)) e = Math.max(e, shownRockE);
        if (everLava) e = Math.max(e, 1);
        return e;
    }

    /**
     * Whether the curtain of lava on a step's riser runs open (round 400, the owner's L3: the fall down a step was
     * there one moment and crust the next). Lava pouring over the lip of a step tears whatever skin it has, so the fall
     * stays open for as long as the lava over it moves, whatever its tread shows: a crusted tread, or a levee's crust at
     * the lip, still pours over the face. Only once the lava over it has stopped, or set, or the flow no longer runs,
     * does the curtain crust; and it opens again if the lava over it moves again.
     */
    public static boolean curtainOpen(boolean running, byte upperStage, boolean upperMoving) {
        return running && upperStage != ROCK && upperMoving;
    }
}
