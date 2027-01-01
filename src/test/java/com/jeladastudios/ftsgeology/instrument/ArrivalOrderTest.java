// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The order the network's seismographs picked up a quake in, as the terminal lists them. */
class ArrivalOrderTest {

    @Test
    void firstArrivalFirst() {
        long[] pAt = {1_040, 1_000, 1_100, 1_020};
        double[] distance = {10, 900, 50, 400};
        assertArrayEquals(new int[]{1, 3, 0, 2}, ArrivalOrder.order(pAt, distance));
    }

    @Test
    void aTieGoesToTheNearer() {
        long[] pAt = {500, 500, 480};
        double[] distance = {300, 100, 900};
        assertArrayEquals(new int[]{2, 1, 0}, ArrivalOrder.order(pAt, distance));
    }

    @Test
    void emptyAndOne() {
        assertEquals(0, ArrivalOrder.order(new long[0], new double[0]).length);
        assertArrayEquals(new int[]{0}, ArrivalOrder.order(new long[]{7}, new double[]{1}));
    }

    @Test
    void lagInTenthsOfASecond() {
        assertEquals(0.0, ArrivalOrder.lagSeconds(1_000, 1_000), 1e-9);
        assertEquals(1.5, ArrivalOrder.lagSeconds(1_030, 1_000), 1e-9);
        assertEquals(0.1, ArrivalOrder.lagSeconds(1_002, 1_000), 1e-9);
        assertEquals(0.0, ArrivalOrder.lagSeconds(990, 1_000), 1e-9);
    }
}
