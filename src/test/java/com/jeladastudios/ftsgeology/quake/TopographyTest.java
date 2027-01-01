// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The lie of the land's share of the shaking: the relief read off the rings, and what it adds. */
class TopographyTest {

    private static final double E = 1e-9;

    @Test
    void theRingsAreEightWaysAtEachRadius() {
        int[][] ring = Topography.ring();
        assertEquals(Topography.RADII.length * Topography.DIRECTIONS, ring.length);
        for (int i = 0; i < ring.length; i++) {
            int r = Topography.RADII[i / Topography.DIRECTIONS];
            assertEquals(r, Math.hypot(ring[i][0], ring[i][1]), 0.75, "each column as far out as its ring");
        }
        assertArrayEquals(new int[]{16, 0}, ring[0]);
        assertArrayEquals(new int[]{11, 11}, ring[1]);
        assertArrayEquals(new int[]{0, 32}, ring[Topography.DIRECTIONS + 2]);
    }

    @Test
    void reliefIsTheMiddleOverTheRingsMean() {
        double[] flat = new double[16];
        java.util.Arrays.fill(flat, 64);
        assertEquals(0.0, Topography.relief(64, flat), E);
        assertEquals(10.0, Topography.relief(74, flat), E, "a hill ten blocks over its ring");
        assertEquals(-6.0, Topography.relief(58, flat), E, "a hollow");
    }

    @Test
    void unreadColumnsArePassedOverWithTheirOpposite() {
        double[] ring = new double[16];
        java.util.Arrays.fill(ring, Double.NaN);
        // Three opposite pairs of the inner ring: 0 and 4, 1 and 5, 2 and 6.
        int[] read = {0, 4, 1, 5, 2, 6};
        for (int i : read) ring[i] = 60 + i;
        assertEquals(70 - (60 + 64 + 61 + 65 + 62 + 66) / 6.0, Topography.relief(70, ring), E, "the mean of the six read");
        ring[3] = 90;
        assertEquals(70 - (60 + 64 + 61 + 65 + 62 + 66) / 6.0, Topography.relief(70, ring), E, "a column whose opposite is unread is passed over");
        ring[0] = Double.NaN;
        assertTrue(Double.isNaN(Topography.relief(70, ring)), "fewer than the fewest: unknown");
        assertTrue(Double.isNaN(Topography.relief(Double.NaN, new double[16])), "the middle unread: unknown");
        assertTrue(Double.isNaN(Topography.relief(70, null)));
    }

    @Test
    void aSlopeReadOnOneSideIsNotAHill() {
        int[][] at = Topography.ring();
        double[] ring = new double[at.length];
        // A plane rising half a block a block eastward through a middle at 64.
        for (int i = 0; i < at.length; i++) ring[i] = 64 + 0.5 * at[i][0];
        assertEquals(0.0, Topography.relief(64, ring), E, "a whole plane is flat");
        // Only the downhill (west) side loaded.
        for (int i = 0; i < at.length; i++) if (at[i][0] > 0) ring[i] = Double.NaN;
        double r = Topography.relief(64, ring);
        assertTrue(Double.isNaN(r) || Math.abs(r) < E, "never read as a hill: " + r);
    }

    @Test
    void theIncreaseRisesFromFlatToFull() {
        assertEquals(0.0, Topography.mercalliIncrease(0, 0.6), E, "flat ground");
        assertEquals(0.0, Topography.mercalliIncrease(-20, 0.6), E, "a valley gets nothing");
        assertEquals(0.0, Topography.mercalliIncrease(Topography.FLAT, 0.6), E);
        assertEquals(0.3, Topography.mercalliIncrease((Topography.FLAT + Topography.FULL) / 2, 0.6), E, "half way");
        assertEquals(0.6, Topography.mercalliIncrease(Topography.FULL, 0.6), E);
        assertEquals(0.6, Topography.mercalliIncrease(80, 0.6), E, "never past the most");
        assertEquals(0.8, Topography.mercalliIncrease(40, 0.8), E);
    }

    @Test
    void anUnknownReliefOrNoMostAddsNothing() {
        assertEquals(0.0, Topography.mercalliIncrease(Double.NaN, 0.6), E);
        assertEquals(0.0, Topography.mercalliIncrease(30, 0.0), E);
        assertEquals(0.0, Topography.mercalliIncrease(30, -1.0), E);
        assertEquals(0.0, Topography.mercalliIncrease(30, Double.NaN), E);
    }
}
