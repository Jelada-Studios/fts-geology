// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** How a river's water comes down to the lake it runs into ({@link LevelMouths}). */
class LevelMouthsTest {

    private static final double LAKE = LevelMouths.level(148.62), LENGTH = 20.0;

    /** The river's water {@code off} blocks from the lake where it would stand {@code over} blocks over it by itself. */
    private static double at(double over, double off, double flat) {
        return LevelMouths.water(LAKE + over, LAKE + over, LAKE, flat, off, LevelMouths.MOST);
    }

    @Test
    void theWholeMouthStandsAtTheLakesLevel() {
        for (double half : new double[]{0.75, 4, 8.6, 14, 26}) {
            double flat = LevelMouths.flat(half, 3.5, LENGTH);
            assertTrue(flat >= LENGTH + LevelMouths.FLAT);
            for (double off = 0; off <= flat; off++) assertEquals(148, Math.floor(at(2.4, off, flat)));
        }
        assertTrue(LevelMouths.flat(14, 3.5, LENGTH) > LevelMouths.flat(4, 3.5, LENGTH));
        assertEquals(LevelMouths.flat(26, 3.5, LENGTH), LevelMouths.flat(40, 3.5, LENGTH));
    }

    @Test
    void aGentleRiverComesDownInSingleStepsWellApart() {
        double flat = LevelMouths.flat(8.6, 3.5, LENGTH), last = -1;
        int prev = 148, steps = 0;
        for (double off = 0; off < 200; off += 0.5) {
            int top = (int) Math.floor(at(2.7, off, flat));
            assertTrue(top == prev || top == prev + 1);
            if (top != prev) {
                if (last >= 0) assertTrue(off - last >= LevelMouths.APART - 1.0, "steps " + (off - last) + " apart");
                last = off;
                steps++;
            }
            prev = top;
        }
        assertEquals(3, steps);
        // Far enough up it is the river's own water again.
        assertEquals(LAKE + 2.7, at(2.7, 200, flat));
        assertTrue(LevelMouths.reach(LAKE + 2.7, LAKE, flat) < 200);
    }

    @Test
    void aSteepRiverIsLetDownNoFurtherThanItsBanksAllow() {
        double flat = LevelMouths.flat(2, 3.5, LENGTH);
        for (double off = 0; off < 60; off++) {
            double own = LAKE + 0.4 * off, w = LevelMouths.water(own, own, LAKE, flat, off, LevelMouths.MOST);
            assertTrue(w <= own && w >= LAKE && own - w <= LevelMouths.MOST + 1e-9);
        }
        // What stands above it was let down already: that is not taken off again.
        assertEquals(LAKE + 5, LevelMouths.water(LAKE + 5, LAKE + 8, LAKE, flat, 0, LevelMouths.MOST), 1e-9);
    }

    @Test
    void theWaterIsNeverRaisedNorTakenUnderTheLake() {
        double flat = LevelMouths.flat(4, 3.5, LENGTH);
        assertEquals(LAKE - 0.7, at(-0.7, 10, flat));
        assertEquals(LAKE, at(0, 10, flat));
        for (double off = 0; off < 300; off += 7) assertTrue(at(1.3, off, flat) <= LAKE + 1.3);
        // Just out of a lake of its own a river is not let down at all.
        assertEquals(LAKE + 2, LevelMouths.water(LAKE + 2, LAKE + 2, LAKE, flat, 5, 0.0));
    }

    @Test
    void theRiversLevelLiesInTheLakesOwnBlock() {
        for (double water : new double[]{80, 80.2, 80.5, 80.999}) {
            double level = LevelMouths.level(water);
            assertEquals(80, Math.floor(level));
            assertTrue(level - 80 >= LevelMouths.LEVEL_LOW - 1e-9 && level - 80 <= LevelMouths.LEVEL_HIGH + 1e-9);
        }
    }
}
