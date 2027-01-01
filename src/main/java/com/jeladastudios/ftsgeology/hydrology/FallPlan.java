// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import java.util.Arrays;

/**
 * Where a river's steep reach comes down as a waterfall (RIVER_FALLS, round 313). A river laid point by point under its
 * banks follows them down a valley side at whatever slope they fall: where a tributary comes into a deep main valley at
 * an angle, its banks fall with the valley's side, the water with them, three quarters of a block for every block for a
 * couple of lengths. Laid out on whole blocks that is a stair, a one-block step every column or two with a curtain of
 * falling water hung on each riser, and nowhere a fall. A real stream coming down a step that steep has cut back into
 * it: one fall at the head of the steep reach, a gorge under it where the fall has retreated, and a gentle reach in the
 * gorge from the plunge pool to the river below.
 *
 * <p>So each run of steep lengths (falling more than {@code slope} a block, one after another) that drops at least
 * {@code least} is laid again as a mountain stream comes down such a reach (round 316): a fall at the head of the run,
 * more down it at uneven spacing, one to four of the stream's widths apart and nearer where it is steeper, of uneven
 * heights (a few high, most low), sitting rather where hard rock crosses the stream, and between them the water coming
 * down in rapids, a block at a time. Round 313's first lay brought each run down in falls cut at even shares of its drop
 * at its points, and a long run read as a flight of equal falls at equal spacing, a stair of a built thing. The water is
 * only ever lowered, never raised: the banks cap the water from above only, so lowered water can never stand over one.
 * The water at the run's first and last points, the end level the river runs into and the floor it is held up to stay
 * as they were. Pure numbers here; {@code RiverPieces.lay} splits the length at each lip into two flat pieces, the upper
 * at the lip's water, the lower at the pool's.</p>
 */
final class FallPlan {
    private FallPlan() {}

    /**
     * Lays the falls on a length's points' water {@code qw} (0 to {@code n}, {@code step} blocks apart), from point
     * {@code firstFree} on: the points before it are held at a lake's level and left alone. A run is laid as falls only
     * where its drop is at least {@code least}. Under a fall the water lies never under {@code floorW} or under {@code low}
     * (per point, where the gorge under it would be cut deeper than the river may cut; null for none), and never over
     * where it was. Gives, per length, the lip's fraction along it where a fall comes down in it, NaN elsewhere; null
     * where no fall was laid, with the points untouched. {@code counts}, where given: runs seen, runs too short, falls
     * laid, runs whose end was taken down to {@code endTo}, added to.
     *
     * <p>A run that comes to the length's last point where it runs into another river ends at that river's water,
     * {@code endTo} (NaN where it runs into none, or it is not known): kept at the length's own end level, a block or two
     * over the river it joins, the pool stood over that river at the junction, a step of water at the seam. Only ever
     * taken down, and never under {@code floorW} or the gorge's {@code low}.</p>
     *
     * <p>The falls of a run are laid as a mountain stream's are (round 316, {@link #layRun}): one at the head of the run,
     * then more down it, as far apart as the stream is wide one to four times ({@code width}), nearer where the run is
     * steeper; each as high as a draw from a skewed spread round a height that grows with the run's steepness, a few
     * high, most low; the reach between two falls coming down in rapids, a block at a time. A fall rather sits where the
     * rock at its lip is hard and the rock under it softer ({@code hard}, per point, 0 soft to 1 hard; null for even
     * rock). All drawn from {@code seed}, the same wherever the river is laid from.</p>
     */
    static double[] lay(double[] qw, int n, double step, int firstFree, double slope, double least, double most,
                        double below, double lipIn, double floorW, double[] low, double endTo, int[] counts) {
        return lay(qw, n, step, firstFree, slope, least, most, below, lipIn, floorW, low, endTo, counts, 4.0, 0L, null,
                null, null);
    }

    /**
     * As above, with the stream's width, the dice's seed and the rock's hardness per point (see {@link #layRun}); per
     * length with a fall, the water over its lip and under it, into {@code lipUp} and {@code lipDown} where given (n
     * long): the length's water runs from its first point's down to the lip's upper water, falls to the lower and runs on
     * down to its last point's.
     */
    static double[] lay(double[] qw, int n, double step, int firstFree, double slope, double least, double most,
                        double below, double lipIn, double floorW, double[] low, double endTo, int[] counts,
                        double width, long seed, java.util.function.IntToDoubleFunction hard, double[] lipUp,
                        double[] lipDown) {
        double[] lipT = null;
        int q = Math.max(0, firstFree);
        while (q < n) {
            if (!steep(qw, q, step, slope)) {
                q++;
                continue;
            }
            int a = q;
            while (q < n && steep(qw, q, step, slope)) q++;
            int b = q;
            if (counts != null) counts[0]++;
            double end = b == n ? endAt(qw[n], endTo, floorW, low == null ? Double.NEGATIVE_INFINITY : low[n]) : qw[b];
            double d = qw[a] - end;
            if (d < least) {
                if (counts != null) counts[1]++;
                continue;
            }
            if (end < qw[b]) {
                qw[b] = end;
                if (counts != null) counts[3]++;
            }
            if (lipT == null) {
                lipT = new double[n];
                Arrays.fill(lipT, Double.NaN);
            }
            int laid = layRun(qw, a, b, n, step, slope, most, lipIn, floorW, low, width,
                    mix(seed ^ (a * 0x9E3779B97F4A7C15L) ^ (b * 0xC2B2AE3D27D4EB4FL)), hard, lipT, lipUp, lipDown);
            if (counts != null) counts[2] += laid;
        }
        return lipT;
    }

    /** The lowest a fall is, blocks: a drop under it is a step of the rapids. */
    static final double FALL_LOW = 2.0;
    /** A run's middling fall is this share of what the run drops over its spacing, and never over this share of the highest. */
    static final double MEDIAN_SHARE = 1.5, MEDIAN_MOST = 0.75;
    /**
     * How often a run's first fall is a high one taking HEAD_LOW to HEAD_HIGH of the run's drop: HEAD_SHARE of runs, and
     * HEAD_JOIN of those that come down into the river they join, a side valley hanging over the main one.
     */
    static final double HEAD_SHARE = 0.35, HEAD_JOIN = 0.6, HEAD_LOW = 0.45, HEAD_HIGH = 0.9;
    /** How widely the falls' heights spread round the middling one: the sigma of their logarithm. */
    static final double HEIGHT_SPREAD = 0.55;
    /** How fast the water comes down between two falls, in rapids and cascades, blocks a block: least and most. */
    static final double RAPID_LOW = 0.06, RAPID_HIGH = 0.3;
    /** How far apart two falls are, in the stream's widths: least and most. */
    static final double APART_LOW = 1.0, APART_HIGH = 4.0;
    /** How far into its length a lip may lie: first and last share, in LIP_STEPS even steps between. */
    static final double LIP_FIRST = 0.125, LIP_LAST = 0.625;
    static final int LIP_STEPS = 4;
    /** Kept so: how far a lip's water may stand over where the old water stood, blocks. */
    static final double LIP_LATEST = LIP_LAST, LIP_HOLD = 0.5;

    /**
     * One steep run, from point {@code a} to point {@code b}, laid as a mountain stream's falls; the number of falls laid.
     *
     * <p>Kept as a drop from the run's top, along the run in lengths: the new drop is never less than the old at a point,
     * nor more than {@link #LIP_HOLD} less between points, so no water is raised. The water comes down in rapids, at a
     * rate drawn for each reach, for as far as the last fall keeps it under the old water, and its next fall is drawn
     * among the places it reaches, a lip at any of a length's {@link #LIP_STEPS} steps from {@link #LIP_FIRST} to
     * {@link #LIP_LAST} of the way along (one lip to a length, since the length is split there): likeliest one to four of
     * the stream's widths down from the last, where the rock at the lip is hard and the rock under it soft. The first fall
     * comes down near the head of the run, where the old water fell away first. The fall's height is drawn round the
     * run's middling height, never under {@link #FALL_LOW} or under what keeps the water under it under the old water to
     * the next length's first lip, never over {@code most} where that allows, never past the run's end level. A run into
     * the river it joins ends in a fall down to that river where the last of its drop is a fall's. Floor and gorge hold
     * the water up at the points as in the plain lay; whatever is left under {@link #FALL_LOW} of a fall after that is
     * laid as rapids.</p>
     */
    static int layRun(double[] qw, int a, int b, int n, double step, double slope, double most, double lipIn,
                      double floorW, double[] low, double width, long seed, java.util.function.IntToDoubleFunction hard,
                      double[] lipT, double[] lipUp, double[] lipDown) {
        int m = b - a;
        double top = qw[a], d = top - qw[b];
        double[] old = new double[m + 1];
        for (int i = 0; i <= m; i++) old[i] = top - qw[a + i];
        double runSlope = d / (m * step);
        double apartMean = 0.5 * (APART_LOW + APART_HIGH) * width;
        double median = Math.max(FALL_LOW, Math.min(most * MEDIAN_MOST,
                MEDIAN_SHARE * Math.max(0.0, runSlope - 0.5 * (RAPID_LOW + RAPID_HIGH)) * Math.max(step, apartMean)));
        double first = Math.max(LIP_FIRST, Math.min(lipIn, LIP_LAST));
        // The falls laid, in order: where (in lengths from a), the drop from the top over the lip and under it, and the
        // rapids' rate after it (blocks a length).
        double[] fs = new double[m], fOver = new double[m], fUnder = new double[m], fRate = new double[m];
        int nf = 0;
        long h = seed;
        h = mix(h + 0x632BE59BD9B4E019L);
        double rate = rapids(h, step, slope);
        double s = 0.0, c = 0.0, last = Double.NaN, planned = Double.NaN;
        int lastLen = -1;
        // The places a lip may come down, their weights, and the planned next lip's: worked in these, once for the run.
        double[] where = new double[(m + 1) * (LIP_STEPS + 1)], wgt = new double[where.length];
        double[] tw = new double[where.length], tp = new double[where.length];
        while (c < d - 1e-9) {
            // The places the rapids reach from s and stay under the old water: every lip step past s, in lengths after the
            // last fall's.
            int cand = 0;
            boolean toEnd = true;
            scan:
            for (int j = Math.max(0, (int) Math.floor(s)); j < m; j++) {
                for (int k = 0; k <= LIP_STEPS; k++) {
                    double at = j + first + (LIP_LAST - first) * k / LIP_STEPS;
                    if (at <= s + 1e-9) continue;
                    if (c + rate * (at - s) < oldAt(old, at) - LIP_HOLD - 1e-9) {
                        toEnd = false;
                        break scan;
                    }
                    if (j > lastLen) where[cand++] = at;
                }
                if (c + rate * (j + 1 - s) < old[j + 1] - 1e-9) {
                    toEnd = false;
                    break;
                }
            }
            if (toEnd) break;
            if (cand == 0) {
                // Nowhere left to come down before the old water overtakes the rapids: the reach runs as steep as the old
                // water to the next length's first lip.
                double to = Math.min(m, lastLen + 1 + first);
                double steeper = (oldAt(old, to) - LIP_HOLD - c) / Math.max(1e-6, to - s);
                if (lastLen + 1 > s && lastLen + 1 <= m) {
                    steeper = Math.max(steeper, (old[lastLen + 1] - c) / Math.max(1e-6, lastLen + 1 - s));
                }
                rate = Math.max(rate * 1.01 + 1e-6, steeper + 1e-9);
                if (nf > 0) fRate[nf - 1] = rate;
                continue;
            }
            // The next fall: near the drawn spacing from the last, on hard rock; the first near the run's head.
            h = mix(h + 0x632BE59BD9B4E019L);
            double apart = (APART_LOW + (APART_HIGH - APART_LOW) * unit(h)) * width / step;
            double total = 0.0;
            for (int i = 0; i < cand; i++) {
                double gap = Double.isNaN(last) ? where[i] : where[i] - last;
                double want = Double.isNaN(last) ? 0.0 : apart;
                double near = Math.exp(-(gap - want) * (gap - want) / 0.5) + 0.03;
                int jl = (int) Math.floor(where[i]);
                wgt[i] = near * rockWeight(hard, a + jl, a + jl + 1);
                total += wgt[i];
            }
            h = mix(h + 0x632BE59BD9B4E019L);
            double pick = unit(h) * total;
            int chosen = cand - 1;
            for (int i = 0; i < cand; i++) {
                pick -= wgt[i];
                if (pick < 0) {
                    chosen = i;
                    break;
                }
            }
            // The place the last fall was made high enough to reach, where it still can be.
            if (!Double.isNaN(planned)) {
                for (int i = 0; i < cand; i++) if (Math.abs(where[i] - planned) < 1e-9) chosen = i;
            }
            double at = where[chosen];
            int jl = (int) Math.floor(at);
            double over = Math.min(d, c + rate * (at - s));
            // The rapids under it, and the fall's height: a skewed draw round the middling one, kept to what the reach under
            // it needs to the next length's first lip and to what is left.
            h = mix(h + 0x632BE59BD9B4E019L);
            double after = rapids(h, step, slope);
            h = mix(h + 0x632BE59BD9B4E019L);
            long h2 = mix(h ^ 0x5851F42D4C957F2DL);
            double gauss = Math.sqrt(-2.0 * Math.log(1.0 - unit(h))) * Math.cos(2.0 * Math.PI * unit(h2));
            double height = median * Math.exp(HEIGHT_SPREAD * gauss);
            // The run's head is where a stream drops off the valley side it hangs over: there, as often as not, one high
            // fall takes much of the run's drop, and the falls under it are small.
            if (nf == 0) {
                h = mix(h + 0x632BE59BD9B4E019L);
                if (unit(h) < (b == n ? HEAD_JOIN : HEAD_SHARE)) {
                    h = mix(h + 0x632BE59BD9B4E019L);
                    height = d * (HEAD_LOW + (HEAD_HIGH - HEAD_LOW) * unit(h));
                }
            }
            // Hard rock at the lip holds a higher fall, soft rock a lower one.
            if (hard != null) height *= 0.7 + 0.6 * hard.applyAsDouble(a + jl);
            // Where the next fall comes down, planned now: a lip in a later length, likeliest the drawn spacing on, on hard
            // rock; this fall is made high enough that the rapids under it reach that far under the old water.
            planned = Double.NaN;
            double next = m;
            if (jl + 1 < m) {
                h = mix(h + 0x632BE59BD9B4E019L);
                double gapWant = (APART_LOW + (APART_HIGH - APART_LOW) * unit(h)) * width / step;
                int lastJ = Math.min(m - 1, jl + 1 + (int) Math.ceil(Math.max(1.0, gapWant * 1.5)));
                double tot = 0.0;
                int nt = 0;
                for (int j = jl + 1; j <= lastJ; j++) {
                    double rock = rockWeight(hard, a + j, a + j + 1);
                    for (int k = 0; k <= LIP_STEPS; k++) {
                        double tAt = j + first + (LIP_LAST - first) * k / LIP_STEPS;
                        double g = tAt - at - gapWant;
                        tp[nt] = tAt;
                        tw[nt] = (Math.exp(-g * g / 2.0) + 0.03) * rock;
                        tot += tw[nt++];
                    }
                }
                h = mix(h + 0x632BE59BD9B4E019L);
                double pk = unit(h) * tot;
                next = tp[nt - 1];
                for (int i = 0; i < nt; i++) {
                    pk -= tw[i];
                    if (pk < 0) {
                        next = tp[i];
                        break;
                    }
                }
                planned = next;
            }
            double need = needTo(old, over, after, at, jl, m, next);
            // No higher than the highest fall for a planned place further on: then the next length's first lip.
            if (need > most && !Double.isNaN(planned)) {
                next = Math.min(m, jl + 1 + first);
                planned = next < m ? next : Double.NaN;
                need = needTo(old, over, after, at, jl, m, next);
            }
            double left = d - over;
            height = Math.max(Math.min(Math.max(height, FALL_LOW), most), need);
            if (b == n && left <= most && (left <= height * 1.6 || jl + 1 >= m)) {
                height = left;
                after = 0.0;
            }
            height = Math.min(height, left);
            fs[nf] = at;
            fOver[nf] = over;
            fUnder[nf] = over + height;
            fRate[nf++] = after;
            last = at;
            lastLen = jl;
            s = at;
            c = over + height;
            rate = after;
        }
        // The drop at each point, from the last fall before it and its rapids; before the first, the rapids from the top.
        double firstRate = nf > 0 ? (fOver[0]) / Math.max(1e-9, fs[0]) : rate;
        for (int i = 1; i <= m; i++) {
            int f = -1;
            for (int k = 0; k < nf; k++) if (fs[k] < i) f = k;
            double v = f < 0 ? firstRate * i : fUnder[f] + fRate[f] * (i - fs[f]);
            // At the run's end the water is the end level, whichever way it came down to it.
            double drop = i == m ? d : Math.min(d, v);
            double w = Math.max(floorW, top - drop);
            if (low != null) w = Math.max(w, low[a + i]);
            qw[a + i] = Math.min(top - old[i], w);
        }
        for (int i = m - 1; i > 0; i--) qw[a + i] = Math.min(top - old[i], Math.max(qw[a + i], qw[a + i + 1]));
        int laid = 0;
        for (int k = 0; k < nf; k++) {
            int jl = (int) Math.floor(fs[k]);
            int q = a + jl;
            double up = Math.min(top - fOver[k], qw[q]), down = Math.max(top - fUnder[k], qw[q + 1]);
            if (up - down < FALL_LOW - 1e-9) continue;
            lipT[q] = fs[k] - jl;
            if (lipUp != null) lipUp[q] = up;
            if (lipDown != null) lipDown[q] = down;
            laid++;
        }
        return laid;
    }

    /**
     * How high a fall at {@code at} (in length {@code jl}, the drop over its lip {@code over}) must be for the rapids under
     * it, at {@code after} a length, to stay under the old water as far as {@code next}.
     */
    private static double needTo(double[] old, double over, double after, double at, int jl, int m, double next) {
        double need = 0.0;
        for (int j = jl + 1; j <= Math.min(m, (int) Math.floor(next)); j++) need = Math.max(need, old[j] - over - after * (j - at));
        return Math.max(need, oldAt(old, next) - LIP_HOLD - over - after * (next - at));
    }

    /** The old drop from the run's top at {@code at} lengths along it, between its points as the old water ran. */
    private static double oldAt(double[] old, double at) {
        int j = Math.max(0, Math.min(old.length - 2, (int) Math.floor(at)));
        double t = Math.max(0.0, Math.min(1.0, at - j));
        return old[j] + (old[j + 1] - old[j]) * t;
    }

    /** A reach's rapids, drawn: blocks a length, never as steep as a steep length. */
    private static double rapids(long h, double step, double slope) {
        return Math.min((RAPID_LOW + (RAPID_HIGH - RAPID_LOW) * unit(h)), slope * 0.95) * step;
    }

    /**
     * How much likelier a fall is in the length from point {@code q} to {@code q1} for its rock: hard rock at the lip,
     * and harder than the rock under it, holds a fall; even rock (no {@code hard}) weighs the same everywhere.
     */
    static double rockWeight(java.util.function.IntToDoubleFunction hard, int q, int q1) {
        if (hard == null) return 1.0;
        double lip = hard.applyAsDouble(q), under = hard.applyAsDouble(q1);
        return 0.15 + lip + 3.0 * Math.max(0.0, lip - under);
    }

    private static double unit(long h) {
        return (h >>> 11) * 0x1.0p-53;
    }

    /** The 64-bit MurmurHash3 finaliser. */
    static long mix(long h) {
        h ^= (h >>> 33);
        h *= 0xFF51AFD7ED558CCDL;
        h ^= (h >>> 33);
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= (h >>> 33);
        return h;
    }

    /**
     * The water a run coming to a length's last point, its water there {@code last}, ends at where it runs into a river
     * standing at {@code endTo}: that river's water, never over {@code last}, never under {@code floorW} or {@code low}.
     * {@code last} itself where {@code endTo} is NaN.
     */
    static double endAt(double last, double endTo, double floorW, double low) {
        if (Double.isNaN(endTo)) return last;
        return Math.min(last, Math.max(endTo, Math.max(floorW, low)));
    }

    /**
     * Whether a column beside a fall leaves the fall's pool pieces out of its means ({@code RiverNetwork.lookRiver}):
     * where its nearest length is not one of them ({@code nearestFoot} false), the pool's pieces weigh something
     * ({@code footWeight}, of {@code weight} in all, their water summed by weight {@code footWater}), something else
     * weighs too, and the pool lies more than {@link #FOOT_UNDER} under the column's own water {@code nearestWater}: the
     * column is the upper water's.
     */
    static boolean leavesFootOut(boolean nearestFoot, double footWeight, double footWater, double weight,
                                 double nearestWater) {
        if (nearestFoot || footWeight <= 0 || weight - footWeight <= weight * 1e-9) return false;
        return footWater / footWeight < nearestWater - FOOT_UNDER;
    }

    /** How far under a column's water a fall's pool must lie to be left out of the column's means, blocks. */
    static final double FOOT_UNDER = 1.0;

    /**
     * Whether any length from point {@code from} on falls more than {@code slope} a block: where none does, no run is laid
     * and nothing need be worked out for falls.
     */
    static boolean anySteep(double[] qw, int n, double step, int from, double slope) {
        for (int q = Math.max(0, from); q < n; q++) if (steep(qw, q, step, slope)) return true;
        return false;
    }

    /** Whether the length from point {@code q} to the next falls more than {@code slope} a block. */
    static boolean steep(double[] qw, int q, double step, double slope) {
        return (qw[q] - qw[q + 1]) / Math.max(step, 1e-6) > slope;
    }
}
