// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import java.util.Arrays;
import java.util.Comparator;

/**
 * The order in which the network's seismographs picked up one earthquake: the first P wave first, as a seismological
 * network lists its picks, the nearer to whoever looks first where two came in on the same tick. The arithmetic alone,
 * for {@link StationNetwork}'s list and its tests.
 */
public final class ArrivalOrder {

    private ArrivalOrder() {}

    /**
     * The stations in the order their P waves came in.
     *
     * @param pAt      each station's P arrival, game ticks
     * @param distance each station's distance from where the list is seen from, to settle a tie
     * @return the stations' indices, the first arrival first
     */
    public static int[] order(long[] pAt, double[] distance) {
        Integer[] idx = new Integer[pAt.length];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        Arrays.sort(idx, Comparator.<Integer>comparingLong(i -> pAt[i]).thenComparingDouble(i -> distance[i]));
        int[] out = new int[idx.length];
        for (int i = 0; i < idx.length; i++) out[i] = idx[i];
        return out;
    }

    /** How long after the first arrival {@code pAt} came in, seconds, to a tenth, as the terminal shows it. */
    public static double lagSeconds(long pAt, long first) {
        return Math.round(Math.max(0, pAt - first) / 2.0) / 10.0;
    }
}
