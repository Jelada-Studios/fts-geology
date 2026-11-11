package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The cut a blown summit's land is brought down to. */
class SummitBlastTest {

    private static final int TOP = 300, DEPTH = 35;
    private static final long SEED = 77L;

    private static int cut(int dx, int dz) {
        return SummitBlast.cut(TOP, DEPTH, SEED, 1000 + dx, 2000 + dz, dx, dz);
    }

    @Test
    void theRimIsThirtyToFortyDownAndTheBowlUnderIt() {
        int rim = cut((int) SummitBlast.CRATER, 0);
        assertTrue(Math.abs(rim - (TOP - DEPTH)) <= 3, "rim " + rim);
        int middle = cut(0, 0);
        assertTrue(middle < rim - 10, "bowl " + middle);
        assertTrue(middle >= TOP - DEPTH - SummitBlast.BOWL - 3, "bowl not too deep " + middle);
    }

    @Test
    void itRisesOutwardOverTheFlanksAndEnds() {
        int last = Integer.MIN_VALUE / 2;
        for (int r = (int) SummitBlast.CRATER; r <= SummitBlast.REACH; r += 10) {
            int g = cut(r, 0);
            assertTrue(g > last - 5, "rises outward at " + r);
            last = g;
        }
        assertEquals(Integer.MAX_VALUE, cut(SummitBlast.REACH + 1, 0));
        assertEquals(Integer.MAX_VALUE, cut(70, 70));
    }

    @Test
    void theSameColumnTheSameCut() {
        assertEquals(cut(13, -21), cut(13, -21));
        double a = SummitBlast.rough(SEED, 5, 9);
        assertTrue(a >= 0 && a <= 1);
    }
}
