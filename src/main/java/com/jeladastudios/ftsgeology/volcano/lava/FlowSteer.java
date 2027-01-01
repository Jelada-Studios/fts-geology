// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * Steers a cell's outflow down its fall line (round 394, T1): the eight-neighbour flux of {@link LavaGrid} sends lava
 * to every lower neighbour by its own drop, so on a plain slope a cell feeds the neighbour straight down and the two
 * beside it on the diagonals as well, each a good share, and a flow from one vent opens into a triangle at 45 degrees
 * whatever its lava is like: the vanilla fan the owner turned down (frame 534). A real flow on a slope keeps to a
 * tongue a few times as long as it is wide; it widens only where its own thickness pushes it sideways.
 *
 * <p>The fix keeps the cell's whole outflow, and so its speed, and shares it again by direction. The drops per metre
 * to the lower neighbours, each along its own unit vector, add up to the cell's fall line; how well they agree, the
 * length of that sum over the sum of their lengths, is the coherence: about 0.83 on a plain slope, nought on the top
 * of a round mound (a vent on flat ground), where the lava should spread every way as before. A steered share s, from
 * nought at {@link #COHERENT_FROM} to the whole at {@link #COHERENT_AT}, goes down the fall line, to each direction by
 * its volume times {@code max(0, cos a)^}{@link #POWER} of its angle a to it; the rest is shared as the plain law
 * shares it. Where nothing goes down the fall line, the steered share is held back. No neighbour is given more than
 * its own cap (the relaxation cap of the flux law, which keeps two cells from swapping which is higher), so the sum
 * may come out a little smaller, never larger. The ground's own fall line over a few columns steers the same way
 * where it is the stronger (see the second {@code share}).</p>
 *
 * <p>Pure, with no state: it works on the caller's scratch arrays.</p>
 */
public final class FlowSteer {

    /** Coherence under which the shares are left as they are: a mound, a pit, a saddle. */
    public static final double COHERENT_FROM = 0.45;
    /** Coherence from which the shares are fully steered; a plain slope is about 0.83. */
    public static final double COHERENT_AT = 0.75;
    /** Sharpness of the steering: cos 45 degrees to this power is the diagonals' weight on a plain slope, 1/256: a flow
     * from one vent on an 18 degree plane then keeps a width of 5 to 8 columns over 70 (8 to 15 at power 8, 9 to 31
     * unsteered). */
    public static final double POWER = 16.0;

    private static final double INV_SQRT2 = 1.0 / Math.sqrt(2.0);

    private FlowSteer() {
    }

    /**
     * Shares the volumes {@code v[d]} (0 where nothing goes) again down the fall line, in place.
     *
     * @param v     the volume each direction would get, by {@link LavaGrid#DX}/{@link LavaGrid#DZ} order
     * @param rate  the head drop per metre toward each direction, 0 or less where nothing goes
     * @param cap   the most each direction may be given
     * @param scratch eight doubles the method may write
     * @param steer how strongly to steer, 0 (off, the plain eight-neighbour law) to 1
     * @return the coherence of the drops, for tests and the status
     */
    public static double share(double[] v, double[] rate, double[] cap, double[] scratch, double steer) {
        return share(v, rate, cap, scratch, steer, 0.0, 0.0);
    }

    /**
     * Ground slope, m per m, under which the ground's own fall line does not steer: a pad, a crater floor. From it the
     * steering grows to full at {@link #GROUND_FULL}.
     */
    public static final double GROUND_FROM = 0.02;
    /** Ground slope from which the ground's fall line steers fully: one block down in twelve columns. */
    public static final double GROUND_FULL = 0.08;

    /**
     * As {@link #share(double[], double[], double[], double[], double)}, with the fall line of the ground round the
     * cell as well, {@code (fx, fz)} in metres down per metre (round 394, T1): the drops to the eight neighbours alone
     * do not know a slope built in steps. On a staircase, the game's own slopes, a cell on a tread sees its neighbours
     * on the same tread as level, so the lava spread across each tread every way and the flow opened into a fan
     * again. Where the ground falls more steeply than {@link #GROUND_FROM} over a few columns, its fall line steers
     * the shares as the drops' own does, whichever is the stronger.
     */
    public static double share(double[] v, double[] rate, double[] cap, double[] scratch, double steer, double fx,
                               double fz) {
        return share(v, rate, cap, scratch, steer, fx, fz, false);
    }

    /**
     * As {@link #share(double[], double[], double[], double[], double, double, double)}; {@code sharp} steers by
     * {@code cos^}{@link #SHARP_POWER} where the ground's own fall line steers (round 394, round 2): at the power of
     * 16 a tongue on the game's staircase still widened from five columns to nine down a slope of seventy, by the
     * little the diagonals were given each substep; at 24 it keeps its width. A heading on level ground (a guess at the
     * way, not the ground's) keeps the softer power: at 24 a sheet from a vent on the flat grew arms along the axes.
     */
    public static double share(double[] v, double[] rate, double[] cap, double[] scratch, double steer, double fx,
                               double fz, boolean sharp) {
        double gx = 0.0, gz = 0.0, sumR = 0.0, sumV = 0.0;
        for (int d = 0; d < 8; d++) {
            if (v[d] <= 0.0 || rate[d] <= 0.0) continue;
            double r = rate[d];
            double k = (d & 1) == 0 ? 1.0 : INV_SQRT2;
            gx += r * LavaGrid.DX[d] * k;
            gz += r * LavaGrid.DZ[d] * k;
            sumR += r;
            sumV += v[d];
        }
        if (sumR <= 0.0 || sumV <= 0.0) return 0.0;
        double len = Math.sqrt(gx * gx + gz * gz);
        double coherence = len / sumR;
        double s = steer * clamp01((coherence - COHERENT_FROM) / (COHERENT_AT - COHERENT_FROM));
        double ux = len > 0.0 ? gx / len : 0.0, uz = len > 0.0 ? gz / len : 0.0;
        double fl = Math.sqrt(fx * fx + fz * fz);
        double sg = steer * clamp01((fl - GROUND_FROM) / (GROUND_FULL - GROUND_FROM));
        boolean groundSteers = sg > 0.0 && sg >= s;
        // Lava filling a hollow is not steered (round 394, Y1): where its own drops lead up the ground's fall line, as
        // at the inner foot of a crater's wall, the ground's way down is the hollow it already fills, so steering held
        // the lava back there for good and a crater's lake never rose over its floor. The plain law lets it climb out.
        if (groundSteers && len > 0.0 && (gx * fx + gz * fz) / (len * fl) < UPHILL) return coherence;
        if (groundSteers) {
            s = sg;
            ux = fx / fl;
            uz = fz / fl;
        }
        if (s <= 0.0) return coherence;
        // The steered share s of the outflow goes down the fall line, by each direction's volume times cos^POWER of
        // its angle to it; the rest stays as the plain law shares it. Where nothing goes down the fall line from here
        // (lava ahead stands higher), the steered share is held back: the lava piles until it can go on, and does not
        // spread sideways across a tread.
        double sumA = 0.0;
        for (int d = 0; d < 8; d++) {
            if (v[d] <= 0.0) {
                scratch[d] = 0.0;
                continue;
            }
            double k = (d & 1) == 0 ? 1.0 : INV_SQRT2;
            double cos = (LavaGrid.DX[d] * ux + LavaGrid.DZ[d] * uz) * k;
            double w = cos > 0.0 ? pow16(cos) : 0.0;
            if (sharp && groundSteers) {
                double c2 = cos * cos, c4 = c2 * c2;
                w *= c4 * c4;
            }
            double a = v[d] * w;
            scratch[d] = a;
            sumA += a;
        }
        // Only as much of the steered share goes as the open ways, by their volumes, lie near the fall line (round 394,
        // round 2): where the way straight down is shut or nearly so (lava ahead stands as high, at the foot of a slope
        // where the flow ponds) and the diagonals are open, the whole steered share went to them before, so the tongue
        // widened by two columns at every hold-up and opened into a fan at the slope's foot. The rest waits, as the
        // lava piles, until the way down opens.
        double hold = clamp01(sumA / (sumV * ALIGNED));
        double steered = sumA > 1.0e-12 * sumV ? hold * s * sumV / sumA : 0.0;
        for (int d = 0; d < 8; d++) {
            if (v[d] <= 0.0) continue;
            double w = v[d] * (1.0 - s) + scratch[d] * steered;
            v[d] = w > cap[d] ? cap[d] : w;
        }
        return coherence;
    }

    /** {@code a} to the {@link #POWER}, by squaring: this runs for every awake cell and direction each substep. */
    static double pow16(double a) {
        double b = a * a;
        b *= b;
        b *= b;
        return b * b;
    }

    /** Sharpness of the steering by the ground's own fall line where the caller asks for it sharp (round 394, round 2). */
    public static final double SHARP_POWER = 24.0;

    /**
     * The weight ({@code cos^}{@link #POWER}) of a way 22.5 degrees off the fall line, half way to a diagonal: where the
     * open ways' volume-weighted weight is at least this the whole steered share goes; a smaller one sends it in
     * proportion (the diagonals alone, 45 degrees off, about one part in seventy).
     */
    static final double ALIGNED = 0.2817;

    /**
     * The cosine between the lava's own drops and the ground's fall line under which the lava is taken to be filling a
     * hollow (round 394, Y1): its drops lead more than 120 degrees off the way down, so up the ground's slope.
     */
    static final double UPHILL = -0.5;

    private static double clamp01(double a) {
        return a < 0.0 ? 0.0 : a > 1.0 ? 1.0 : a;
    }

    /**
     * Lava pouring over a step spreads a little to its sides (round 399, the owner's L1): a tongue steered down the fall
     * line went over every riser of a staircase one or two columns wide, all of it open lava with no room for a crust
     * levee beside it. Where the steepest drop of a cell passes {@code stepRate} (m per m), {@code spread} of its
     * outflow is handed to its side directions: those it could pour into at all ({@code rate} above 0) that lead
     * across the main way, not on along it nor back, by their drops, each held to its own cap. Elsewhere nothing
     * changes. The outflow's sum is kept.
     */
    public static void stepSpread(double[] v, double[] rate, double[] cap, double stepRate, double spread) {
        if (spread <= 0.0) return;
        int main = stepWay(v, rate, stepRate);
        double sum = 0.0;
        for (int d = 0; d < 8; d++) sum += v[d];
        if (main < 0 || sum <= 0.0) return;
        double mx = LavaGrid.DX[main], mz = LavaGrid.DZ[main], ml = Math.sqrt(mx * mx + mz * mz);
        double sideR = 0.0;
        for (int d = 0; d < 8; d++) {
            if (d == main || rate[d] <= 0.0 || !across(d, mx / ml, mz / ml)) continue;
            sideR += rate[d];
        }
        if (sideR <= 0.0) return;
        double give = Math.min(spread * sum, v[main]), given = 0.0;
        for (int d = 0; d < 8; d++) {
            if (d == main || rate[d] <= 0.0 || !across(d, mx / ml, mz / ml)) continue;
            double add = Math.min(give * rate[d] / sideR, Math.max(0.0, cap[d] - v[d]));
            v[d] += add;
            given += add;
        }
        v[main] -= given;
    }

    /** The way a cell pours over a step: its steepest drop with lava going, if that passes {@code stepRate}; else -1. */
    public static int stepWay(double[] v, double[] rate, double stepRate) {
        int main = -1;
        double top = 0.0;
        for (int d = 0; d < 8; d++) {
            if (v[d] > 0.0 && rate[d] > top) {
                top = rate[d];
                main = d;
            }
        }
        return top >= stepRate ? main : -1;
    }

    /** Whether direction {@code d} leads across the unit way {@code (ux, uz)}: within 30 degrees of square to it. */
    static boolean across(int d, double ux, double uz) {
        double dx = LavaGrid.DX[d], dz = LavaGrid.DZ[d], l = Math.sqrt(dx * dx + dz * dz);
        return Math.abs((dx * ux + dz * uz) / l) < 0.5;
    }
}
