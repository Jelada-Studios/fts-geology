// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * Whether a new lava flow blows apart a crusted lid over an old lake (round 378), and how it takes over a flow still
 * setting in the same crater.
 *
 * <p>Round 375 asked the lid only of a vent moved to a pit's floor, and only where the old lake had set into rock. Two
 * client runs of round 377 showed that this missed both ways a player meets a lid: a crater filled to its brim has no
 * pit left (its lake is as high as its notch, so the vent stays where it was asked and the lid was never looked at),
 * and a lake whose flow was still writing its rock was a wall to the new flow (its columns were the old flow's, so the
 * new one found no ground and did not start at all). Here the lid is asked wherever a flow starts, of its vent's own
 * ring, whatever the old flow's state: a flow still running or setting in the crater hands its crater's columns over
 * first ({@link #takesOver}), and the lid is a lid where most of the ring is set lava or crusted molten lava, about as
 * high as the vent ({@link #blows}): a lake's face is flat, an old flow on a slope is not.</p>
 *
 * <p>Pure, so that the tests can ask it.</p>
 */
public final class LidRule {

    private LidRule() {}

    /** Columns from the vent the lid is looked for in (a disc), and the share of them that must be lid, in tenths. */
    public static final int RING = 4, SHARE_TENTHS = 6;
    /** Blocks a ring column's top may lie over or under the vent's for the ring to count as a lake's flat face. */
    public static final int FLAT = 1;

    /**
     * Whether the ring round a new vent is a lid to blow: of its {@code all} columns, {@code lid} topped by set lava or
     * crusted molten lava and {@code flat} within {@link #FLAT} of the vent's top, both {@link #SHARE_TENTHS} tenths
     * or more. An open molten lake (no lid), bare ground, or an old flow's rock on a slope does not blow.
     */
    public static boolean blows(int lid, int flat, int all) {
        return all > 0 && lid * 10 >= all * SHARE_TENTHS && flat * 10 >= all * SHARE_TENTHS;
    }

    /** The share of the ring, in tenths, that must be crusted molten lava for a lid with no pit and no lake under it. */
    public static final int CRUST_TENTHS = 3;

    /**
     * The same, and whether there is a lake under the lid at all (review of round 378): a flat sheet of set lava is
     * also what an old flow on flat ground, a caldera's basalt floor or the Nether's basalt deltas show, and none of
     * them hides a lake. So the lid blows only where the vent went to a crater's floor ({@code pit}), where a molten
     * lake was let go or a live flow taken over there ({@code lake}), or where {@code crusted} of the ring's columns,
     * {@link #CRUST_TENTHS} tenths or more, are still molten lava under its crust.
     */
    public static boolean blows(int lid, int flat, int all, int crusted, boolean pit, boolean lake) {
        if (lake && lid * 10 >= all * SHARE_TENTHS && flat * 10 >= all * LAKE_FLAT_TENTHS) return true;
        if (!blows(lid, flat, all)) return false;
        return pit || lake || crusted * 10 >= all * CRUST_TENTHS;
    }

    /**
     * The share of the ring, in tenths, that must be flat where a lake is known to lie under it (round 389): a crater's
     * lake set into rock by the flow taken over shows its face, but the ring of {@link #RING} columns also takes in
     * the crater's walls where the lake is small, and a lake that set as a pond is lumpier than an open one. Round 389
     * saw 49 of 49 columns lid and 21 flat over a known lake, and nothing blew.
     */
    public static final int LAKE_FLAT_TENTHS = 4;

    /**
     * How many of the ring's column tops lie within {@link #FLAT} of their median (round 389): the lake's face, not
     * the vent's own top. The vent's column is the crater's deepest, and its top may stand under or over the face the
     * rest of the lid shows; measured against it, a flat lid counted as rough. Sorts {@code tops} in place.
     */
    public static int flatAboutMedian(int[] tops, int n) {
        if (n <= 0) return 0;
        java.util.Arrays.sort(tops, 0, n);
        int median = tops[n / 2], flat = 0;
        for (int i = 0; i < n; i++) if (Math.abs(tops[i] - median) <= FLAT) flat++;
        return flat;
    }

    /** Whether a column {@code (dx, dz)} from a crater's middle lies within its radius {@code r}. */
    public static boolean insideCrater(double dx, double dz, double r) {
        return r > 0 && dx * dx + dz * dz <= r * r;
    }

    /**
     * Whether there is a lake under a lid with no pit at the vent (round 378): a molten lake held in the ring, a live
     * flow taken over there, the vent in a known volcano's crater, or on the lake of a crater an earlier flow poured
     * into ({@link CraterBook}). A crater filled to its brim whose lake set to basalt long ago is one of the last two;
     * a flat basalt plain is none of them.
     */
    public static boolean lakeUnder(boolean lakeInRing, boolean tookOver, boolean knownCrater, boolean recordedLake) {
        return lakeInRing || tookOver || knownCrater || recordedLake;
    }

    /**
     * Whether a flow still live (running, or writing its rock) at {@code (vx, vz)} is taken over by a new one asked at
     * {@code (x, z)}: its vent within {@code radius} columns (the reach of the pit search, so in the same crater), and
     * either it filled a crater ({@code pit}) and has read a column within {@link #RING} {@code + 2} of the new vent
     * ({@code readNear}), or its lava lies within {@link #RING} of the new vent ({@code lavaNear}), so the new vent is
     * on it. It then stops, sets the columns there and lets them go, and the new flow answers for them. A flow on an
     * open flank whose read ring alone reaches the new vent runs on (review of round 378: it was stopped before, and
     * lost the rest of its effusion), and so does one further off. A flow let go once is not taken over again
     * ({@code handedOff}): its columns there are the new flow's already.
     */
    public static boolean takesOver(int vx, int vz, int x, int z, int radius, boolean pit, boolean readNear,
                                    boolean lavaNear, boolean handedOff) {
        if (handedOff || !(pit && readNear || lavaNear)) return false;
        long dx = vx - x, dz = vz - z;
        return dx * dx + dz * dz <= (long) radius * radius;
    }

    /**
     * Whether a new flow takes over a kept lake (round 406): the nearest of the lake's columns lies {@code near2}
     * columns from the vent, squared, within {@link #RING}, or, with the vent on a pit's floor, within that pit's own
     * reach (its {@code pitColumns} as a disc, half as far again and two to spare, as a flow taken over lets its crater
     * go). Before, every lake whose vent lay within 48 columns was let go, pit or no pit: a flow started on the outer
     * flank, or in the crater beside, cost a volcano a lake its lava never came near.
     */
    public static boolean takesLake(double near2, boolean pit, int pitColumns) {
        if (near2 <= (double) RING * RING) return true;
        double r = 1.5 * Math.sqrt(Math.max(0, pitColumns) / Math.PI) + 2.0;
        return pit && near2 <= r * r;
    }

    /** Columns a second the old crust over a lake breaks up outwards from the vent, and the most seconds a patch lags. */
    private static final double FOUNDER_PACE = 2.5, FOUNDER_LAG = 5.0;

    /**
     * Whether the crust that lay over a crater's lake as an eruption began has foundered {@code away} columns from the
     * vent {@code seconds} into it (round 407): a lava lake turns over from where the new melt wells up, plate by plate,
     * within a minute or so ({@code u}, a seeded number in [0, 1) for the plate: how far it lags).
     */
    public static boolean foundered(double away, double seconds, double u) {
        return seconds >= away / FOUNDER_PACE + FOUNDER_LAG * u;
    }

    /**
     * Whether an eruption {@code at} model seconds along its curve of {@code end} keeps the lake it feeds open at a patch
     * (round 407; {@code u}, a seeded number in [0, 1) for the patch): over most of the curve everywhere, and the crust
     * comes back patch by patch as it dies down and shortly after.
     */
    public static boolean pouring(double at, double end, double u) {
        return at < (0.75 + 0.4 * u) * end;
    }

    /** Flows let go to new ones and still writing their last rock that may be at once, at most. */
    public static final int HANDED_MOST = 3;

    /**
     * Whether a new flow must wait for room: {@code running} flows now, {@code takenOver} of them to be handed over to
     * it and {@code handed} let go to others before, at most {@code most} at once. A flow let go is no longer counted:
     * it only writes its last rock. Those are held to {@link #HANDED_MOST}, so that the command repeated in one
     * crater does not stack flows that still write.
     */
    public static boolean busy(int running, int takenOver, int handed, int most) {
        return running - takenOver - handed >= most || takenOver + handed > HANDED_MOST;
    }

    /**
     * As {@link #busy(int, int, int, int)}, with {@code resting} of the running flows (none of them taken over or let
     * go) past their vent's end and with no cell awake (round 394, Y2): their lava only lies in its pond until it sets,
     * at a few hundredths of a millisecond a tick, and does not hold a slot. One volcano's ponded crater kept the only
     * slot for twenty minutes, and the next volcano to erupt poured vanilla lava.
     */
    public static boolean busy(int running, int resting, int takenOver, int handed, int most) {
        return busy(running - Math.max(0, resting), takenOver, handed, most);
    }

    /**
     * Game ticks a flow may stand paused at ground not in memory, or wait to write there, before it counts as left
     * behind (half a minute, round 406): the volcano's hold on its ground ends a few seconds after its eruption, and a
     * front that then asked for ground nobody is near stood still for good.
     */
    public static final int LEFT_AFTER = 600;
    /** Flows left behind that a level keeps at most, for a player who comes back; past it the oldest is let go. */
    public static final int LEFT_MOST = 8;

    /**
     * Whether a flow holds one of the {@code lavaMaxFlows} slots (round 406): not one at rest, and not one paused for
     * {@link #LEFT_AFTER} ticks or more, which runs no substep and costs next to nothing. Before, three flows left with
     * their fronts on the move held every slot until somebody went back to those very chunks, and no volcano on the
     * server poured lava. When such a flow runs on it does so over the limit: all share one pot of time.
     */
    public static boolean holdsSlot(boolean resting, long pausedFor) {
        return !resting && pausedFor < LEFT_AFTER;
    }

    /** How many of {@code left} flows left behind, the oldest first, are to be let go now. */
    public static int letGo(int left) {
        return Math.max(0, left - LEFT_MOST);
    }
}
