// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import java.util.Arrays;
import java.util.function.DoubleUnaryOperator;

/**
 * Where a river's steep reach comes down as a waterfall, from the ground it runs over (FALL_BREAKS, round 321, the relief
 * world from revision 98). {@link FallPlan} lays a fall on every run of steep lengths that drops far enough, whatever the
 * ground under it does: a stream coming down an even hillside at four tenths of a block a block was gathered into a few
 * high curtains, the water under each lowered under the ground and the ground cut away round it, a narrow slot with a
 * curtain hung in it on a hillside with no step in it at all. Measured round two sites and spawn (round 318), half the
 * falls of six blocks and more stood on such even slopes; the ones that looked right stood where the ground itself breaks,
 * the edge of a valley side.
 *
 * <p>So a fall here comes down only where the ground breaks. Along a steep run the ground the river is laid over is read
 * at the places a lip may lie, and at each the most it drops over any eight blocks with the lip in them
 * ({@link #drop8}) is held against how steeply the ground falls round it over sixty-four ({@link #trend}): a break is
 * where the eight blocks drop at least {@link #LEAST}, and at least {@link #STEEPEN} times what the slope round them
 * would drop over eight ({@link #isBreak}). The run gets one fall, at its sharpest break, as high as the break and a
 * little over ({@link #breakHeight}); the water under it lies level at the pool's water until the old water comes down
 * under that. A run that comes down an even slope, and every steep length of a run besides the one its fall is in, comes
 * down as a cascade: at most one low step to a length ({@link #STEP_LOW} to {@link #STEP_HIGH} blocks), on the old water,
 * so the water keeps the ground's slope and never lies more than a step under where it was.</p>
 *
 * <p>A run that comes down into the river it joins looks for its break only in its last {@link #JOIN_LAST} blocks, where
 * the side valley comes over the main one. Where the ground has no break there, no fall is forced: the drop down to the
 * joined river is spread over the run's last lengths as cascade steps, at most {@link #STEP_HIGH} more to a length, and
 * what is left over stands as a step of water at the seam, counted.</p>
 *
 * <p>Pure numbers, as FallPlan's: the same contract to {@code RiverPieces.lay}. The water is only ever lowered, never
 * raised; never under the floor or the gorge's limit where it is lowered; the run's first point, and its last unless it
 * runs into the river it joins, stay as they were; each length with a lip is split there, the upper piece run down to the
 * lip's upper water, the lower from the lower water on, and no lip lower than {@link FallPlan#FALL_LOW}. All drawn from
 * the seed, the same wherever the river is laid from; the ground read only through the function handed in.</p>
 */
final class FallBreaks {
    private FallBreaks() {}

    /** How far apart the ground is read for the drop over eight blocks, blocks. */
    static final double SAMPLE = 4.0;
    /** The span the ground's drop at a lip is measured over, blocks. */
    static final double SPAN8 = 8.0;
    /** The span the ground's slope round a lip is measured over, blocks, centred on the lip. */
    static final double TREND = 64.0;
    /** The least the ground drops over SPAN8 at a break, blocks. */
    static final double LEAST = 4.0;
    /** A fall is never higher than the ground's drop over SPAN8 at its lip divided by this share. */
    static final double SHARE = 0.6;
    /** How many times what the slope round it would drop the ground must drop over SPAN8 at a break. */
    static final double STEEPEN = 2.0;
    /** How much higher than the ground's drop over SPAN8 a fall may be, blocks. */
    static final double OVER = 2.0;
    /** How far from its end a run into the river it joins may have its fall, blocks. */
    static final double JOIN_LAST = 32.0;
    /** A cascade step's height, least and most, blocks; a step under {@link FallPlan#FALL_LOW} is left as slope. */
    static final double STEP_LOW = 1.5, STEP_HIGH = 2.5;
    /** The slope the steepening is never measured against less than, blocks over SPAN8 (ground level or rising). */
    private static final double FLAT = 0.05;
    /** How much the dice move a cascade step about a length, as blocks of the ground's drop. */
    private static final double JITTER = 0.75;

    /**
     * Lays the falls and cascades on a length's points' water {@code qw} (0 to {@code n}, {@code step} blocks apart), from
     * point {@code firstFree} on, as {@link FallPlan#lay} does: runs of lengths falling more than {@code slope} a block,
     * laid only where a run drops at least {@code least}; no fall higher than {@code most}; the water never under
     * {@code floorW} or {@code low} (per point, null for none) where it is lowered, and never over where it was. A run
     * that comes to the length's last point where it runs into another river ends at that river's water {@code endTo}
     * (NaN where it runs into none) as far as the cascade can take it down ({@link FallPlan#endAt} for how far it may).
     * {@code groundAlong} gives the ground the river is laid over at a place so many blocks along the length from its
     * first point (point {@code q} at {@code q * step}), before it or past its end too.
     *
     * <p>Gives, per length, the lip's fraction along it where a fall or a cascade step comes down in it, NaN elsewhere,
     * with the water over the lip and under it in {@code lipUp} and {@code lipDown} (n long, where given); null where no
     * run was laid, with the points untouched. {@code counts}, where given, is added to as far as it is long: runs seen,
     * runs too short, lips laid (falls and steps), runs whose end was taken down to the river they join, falls laid on
     * a break, cascade steps laid, joins left with a step of water at the seam.</p>
     */
    static double[] lay(double[] qw, int n, double step, int firstFree, double slope, double least, double most,
                        double floorW, double[] low, double endTo, int[] counts, long seed, DoubleUnaryOperator groundAlong,
                        double[] lipUp, double[] lipDown) {
        double[] lipT = null;
        int q = Math.max(0, firstFree);
        while (q < n) {
            if (!FallPlan.steep(qw, q, step, slope)) {
                q++;
                continue;
            }
            int a = q;
            while (q < n && FallPlan.steep(qw, q, step, slope)) q++;
            int b = q;
            add(counts, 0);
            boolean join = b == n && !Double.isNaN(endTo);
            double end = b == n ? FallPlan.endAt(qw[n], endTo, floorW, low == null ? Double.NEGATIVE_INFINITY : low[n])
                    : qw[b];
            if (qw[a] - end < least) {
                add(counts, 1);
                continue;
            }
            if (lipT == null) {
                lipT = new double[n];
                Arrays.fill(lipT, Double.NaN);
            }
            layRun(qw, a, b, n, step, slope, most, floorW, low, join, end, counts,
                    FallPlan.mix(seed ^ (a * 0x9E3779B97F4A7C15L) ^ (b * 0xC2B2AE3D27D4EB4FL)), groundAlong, lipT, lipUp,
                    lipDown);
        }
        return lipT;
    }

    /**
     * The most the ground {@code g} drops over any {@link #SPAN8} blocks with the place {@code arc} in them, read every
     * {@link #SAMPLE} blocks: the window ending at the place, the one starting there, and those between.
     */
    static double drop8(DoubleUnaryOperator g, double arc) {
        double most = Double.NEGATIVE_INFINITY;
        for (double o = 0.0; o <= SPAN8 + 1e-9; o += SAMPLE) {
            double from = arc - o;
            most = Math.max(most, g.applyAsDouble(from) - g.applyAsDouble(from + SPAN8));
        }
        return most;
    }

    /** How steeply the ground {@code g} falls round {@code arc}, blocks a block over {@link #TREND} centred on it. */
    static double trend(DoubleUnaryOperator g, double arc) {
        return (g.applyAsDouble(arc - 0.5 * TREND) - g.applyAsDouble(arc + 0.5 * TREND)) / TREND;
    }

    /**
     * Whether the ground breaks where it drops {@code d8} over {@link #SPAN8} blocks and falls {@code trend} a block round
     * them, for a fall {@code h} high: the drop at least {@link #LEAST} and at least {@link #SHARE} of the fall, and at
     * least {@link #STEEPEN} times what the slope round it drops over the span (a level or rising slope round it counted
     * as a slight fall).
     */
    static boolean isBreak(double d8, double trend, double h) {
        if (!(d8 >= Math.max(LEAST, SHARE * h))) return false;
        return d8 / Math.max(FLAT, SPAN8 * trend) >= STEEPEN;
    }

    /**
     * How high a fall over a break dropping {@code d8} over {@link #SPAN8} blocks is: the break and {@link #OVER} more,
     * never more than the break over {@link #SHARE}, the {@code drop} the run has left under the lip, or {@code most}.
     */
    static double breakHeight(double d8, double drop, double most) {
        return Math.min(Math.min(d8 + OVER, d8 / SHARE), Math.min(drop, most));
    }

    /**
     * One steep run, from point {@code a} to point {@code b}, its end level {@code end} (the joined river's water, as far
     * as it may be taken down, where {@code join}): its fall where the ground breaks, its cascade elsewhere.
     *
     * <p>The places a lip may lie are FallPlan's: {@link FallPlan#LIP_STEPS} even steps from {@link FallPlan#LIP_FIRST}
     * to {@link FallPlan#LIP_LAST} of the way along each length, one lip to a length. At each the ground's drop over
     * eight blocks is read, and the drop over the four blocks under it; the fall comes down at the place that breaks
     * (only in the last {@link #JOIN_LAST} blocks of a run into a join) where the two together are the most, so that of
     * the places whose eight blocks hold the same edge it is the one at the top of the edge. Its upper water is the old
     * water there; under it the water lies level at the pool's, or the old water where that is lower. The cascade's step
     * in a length sits where the ground drops most, moved about by the dice where it drops evenly, and is drawn
     * {@link #STEP_LOW} to {@link #STEP_HIGH} high; under {@link FallPlan#FALL_LOW} it is no lip, and the length comes down
     * as a slope.</p>
     */
    private static void layRun(double[] qw, int a, int b, int n, double step, double slope, double most, double floorW,
                               double[] low, boolean join, double end, int[] counts, long seed, DoubleUnaryOperator g,
                               double[] lipT, double[] lipUp, double[] lipDown) {
        int m = b - a;
        double[] old = Arrays.copyOfRange(qw, a, b + 1), w = old.clone();
        int nc = FallPlan.LIP_STEPS + 1;
        // The ground at every place a lip may lie: its drop over eight blocks, and over the four under it.
        double[] d8 = new double[m * nc], near = new double[m * nc];
        for (int j = 0; j < m; j++) {
            for (int k = 0; k < nc; k++) {
                double arc = (a + j + frac(k)) * step;
                d8[j * nc + k] = drop8(g, arc);
                near[j * nc + k] = g.applyAsDouble(arc) - g.applyAsDouble(arc + SAMPLE);
            }
        }
        // The fall: at the break where the ground drops most, the run's last JOIN_LAST blocks only where it joins a river.
        double from = join ? n * step - JOIN_LAST - 1e-9 : Double.NEGATIVE_INFINITY;
        int best = -1;
        double bestScore = Double.NEGATIVE_INFINITY, bestH = 0.0;
        for (int i = 0; i < m * nc; i++) {
            int j = i / nc;
            double t = frac(i % nc), arc = (a + j + t) * step;
            if (arc < from || !(d8[i] >= LEAST) || d8[i] + near[i] <= bestScore) continue;
            double up = old[j] + (old[j + 1] - old[j]) * t;
            double h = breakHeight(d8[i], up - end, most);
            if (h < FallPlan.FALL_LOW - 1e-9 || !isBreak(d8[i], trend(g, arc), h)) continue;
            best = i;
            bestScore = d8[i] + near[i];
            bestH = h;
        }
        int jl = -1;
        double fallUp = Double.NaN, fallDown = Double.NaN;
        if (best >= 0) {
            jl = best / nc;
            double t = frac(best % nc);
            fallUp = old[jl] + (old[jl + 1] - old[jl]) * t;
            fallDown = Math.max(fallUp - bestH, floorAt(floorW, low, a + jl + 1));
            // Under the fall the water lies level at the pool's, or the old water's where that comes lower.
            for (int i = jl + 1; i <= m; i++) w[i] = Math.min(old[i], Math.max(fallDown, floorAt(floorW, low, a + i)));
        }
        // Into a join: what is left of the drop to the joined river spread over the run's last lengths after the fall,
        // at most STEP_HIGH more to a length; the rest stands at the seam.
        if (join) {
            double left = w[m] - end;
            if (left > 1e-9) {
                int js = Math.max(jl + 1, (int) Math.ceil((n * step - JOIN_LAST) / Math.max(step, 1e-6) - a - 1e-9));
                js = Math.max(0, js);
                int k = m - js;
                if (k > 0) {
                    double spread = Math.min(left, k * STEP_HIGH);
                    for (int i = js + 1; i <= m; i++) {
                        w[i] = Math.min(w[i], Math.max(w[i] - spread * (i - js) / k, floorAt(floorW, low, a + i)));
                    }
                }
            }
        }
        // Never rising downstream, never over the old water.
        for (int i = m - 1; i > 0; i--) w[i] = Math.min(old[i], Math.max(w[i], w[i + 1]));
        for (int i = 1; i <= m; i++) qw[a + i] = w[i];
        if (join && w[m] < old[m] - 1e-9) add(counts, 3);
        if (join && w[m] > end + 1e-9) add(counts, 6);
        // The fall's lip, kept to the points' water as it came out.
        boolean fell = false;
        if (jl >= 0) {
            double up = Math.min(fallUp, w[jl]), down = Math.max(fallDown, w[jl + 1]);
            if (up - down >= FallPlan.FALL_LOW - 1e-9) {
                lip(lipT, lipUp, lipDown, a + jl, frac(best % nc), up, down);
                add(counts, 2);
                add(counts, 4);
                fell = true;
            }
        }
        // The cascade: one low step in every length still steep, the fall's own excepted.
        for (int j = 0; j < m; j++) {
            if (fell && j == jl) continue;
            if ((w[j] - w[j + 1]) / Math.max(step, 1e-6) <= slope) continue;
            long h = FallPlan.mix(seed + (j + 1) * 0x632BE59BD9B4E019L);
            int pick = 0;
            double top = Double.NEGATIVE_INFINITY;
            for (int k = 0; k < nc; k++) {
                double s = d8[j * nc + k] + near[j * nc + k] + JITTER * unit(FallPlan.mix(h + k));
                if (s > top) {
                    top = s;
                    pick = k;
                }
            }
            double t = frac(pick);
            double up = Math.max(w[j + 1], Math.min(w[j], old[j] + (old[j + 1] - old[j]) * t));
            double drawn = STEP_LOW + (STEP_HIGH - STEP_LOW) * unit(FallPlan.mix(h ^ 0x5851F42D4C957F2DL));
            // A length taken down further than the one before it (into a join) takes the extra in its step.
            double extra = (old[j + 1] - w[j + 1]) - (old[j] - w[j]);
            double s = Math.min(Math.max(drawn, Math.min(extra, STEP_HIGH)), up - w[j + 1]);
            if (s < FallPlan.FALL_LOW - 1e-9) continue;
            lip(lipT, lipUp, lipDown, a + j, t, up, up - s);
            add(counts, 2);
            add(counts, 5);
        }
    }

    private static void lip(double[] lipT, double[] lipUp, double[] lipDown, int q, double t, double up, double down) {
        lipT[q] = t;
        if (lipUp != null) lipUp[q] = up;
        if (lipDown != null) lipDown[q] = down;
    }

    /**
     * How much wider either side than the river over the lip a fall's curtain is drawn, blocks. Drawn exactly as wide, the
     * curtain came out a column narrower than the river measured over it (six under seven, four under five, round 321):
     * the river's edge columns are water where their middle is just inside its width, but the curtain is hung only from
     * a column of the upper water standing beside the pool's, and the edge ones mostly were not.
     */
    static final double CURTAIN_OVER = 0.5;
    /**
     * How many times as wide as the river over the lip a fall's plunge pool is drawn (the design asks for one and a half
     * to two). The pool was the curtain's width and LIP_INSIDE either side: one and a quarter times a sixteen-block
     * river, a block or two wider than the river under a seven-block one.
     */
    static final double POOL_SPREAD = 1.75;

    /**
     * The half widths of the two pieces a length is split into at its lip (round 321): {@code {top, low}}, the upper
     * piece that runs to the lip and the lower piece, the pool's, from it. {@code hw} is the width the length would have
     * been drawn at, {@code above} the river's over the lip (the wider of the length's and the one before it), {@code
     * pool} the least the pool is drawn at (the plunge pool's widening of the old falls), {@code least} the narrowest a
     * river is drawn, {@code inside} how far inside the pool's either side the upper water comes to the lip, and {@code
     * reach} the widest the pool may be drawn: how far out the banks were read for the water, a pool past them standing
     * over ground nobody looked at.
     *
     * <p>A cascade's step ({@code step}) is no wider than the river, its upper water {@code inside} inside the lower's
     * either side. Where the river is too narrow for that (a stream a block and a half wide), the lower piece is widened
     * instead to the upper's width and {@code inside} either side: drawn as wide as the upper, the upper water's edge
     * column at the lip stood beside the lower piece's dry bank two and three blocks under it, a wall of water. A fall
     * gets a curtain {@link #CURTAIN_OVER} wider either side than the river over the lip, and a pool {@link #POOL_SPREAD}
     * times as wide as that river (no wider than {@code reach}), and in any case {@code inside} wider either side than the
     * curtain, so the curtain hangs with the pool's water beside it and never over the pool's bank.</p>
     */
    static double[] pieceWidths(boolean step, double hw, double above, double pool, double least, double inside,
                                double reach) {
        if (step) {
            double top = Math.max(least, hw - inside);
            return new double[]{top, Math.max(hw, top + inside)};
        }
        double river = Math.max(least, Math.max(hw, above));
        double top = river + CURTAIN_OVER;
        double low = Math.max(Math.max(hw, pool), Math.min(POOL_SPREAD * river, reach));
        return new double[]{top, Math.max(low, top + inside)};
    }

    /** The k-th place a lip may lie along a length, as a share of it. */
    private static double frac(int k) {
        return FallPlan.LIP_FIRST + (FallPlan.LIP_LAST - FallPlan.LIP_FIRST) * k / FallPlan.LIP_STEPS;
    }

    /** The lowest the water may be taken down to at point {@code q}. */
    private static double floorAt(double floorW, double[] low, int q) {
        return low == null ? floorW : Math.max(floorW, low[q]);
    }

    private static void add(int[] counts, int i) {
        if (counts != null && i < counts.length) counts[i]++;
    }

    private static double unit(long h) {
        return (h >>> 11) * 0x1.0p-53;
    }
}
