package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextSlideTest {

    @Test void aLineThatFitsStaysPut() {
        for (int t = -5; t < 400; t++) {
            assertEquals(0, TextSlide.shift(0, t));
            assertEquals(0, TextSlide.shift(-40, t));
        }
    }

    @Test void aLongLineRestsSlidesToItsEndAndComesBack() {
        int over = 50;
        assertEquals(0, TextSlide.shift(over, 0));
        assertEquals(0, TextSlide.shift(over, TextSlide.REST - 1));
        assertEquals(1, TextSlide.shift(over, TextSlide.REST + 1));
        assertEquals(over, TextSlide.shift(over, TextSlide.REST + over));
        assertEquals(over, TextSlide.shift(over, 2 * TextSlide.REST + over - 1));
        assertEquals(over - 1, TextSlide.shift(over, 2 * TextSlide.REST + over + 1));
        assertEquals(0, TextSlide.shift(over, 2 * (TextSlide.REST + over)));
    }

    @Test void theSlideNeverLeavesItsRangeNorJumps() {
        int over = 37, last = TextSlide.shift(over, -200);
        for (int t = -199; t < 2000; t++) {
            int s = TextSlide.shift(over, t);
            assertTrue(s >= 0 && s <= over);
            assertTrue(Math.abs(s - last) <= 1);
            last = s;
        }
    }
}
