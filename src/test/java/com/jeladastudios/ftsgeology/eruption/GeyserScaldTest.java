// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GeyserScaldTest {
    private static final double EPSILON = 0.00001;

    @Test
    void waterLosesHalfItsHeatAtTheTop() {
        for (int cls = GeyserClass.SMALL; cls <= GeyserClass.LARGE; cls++) {
            double core = GeyserClass.scaldCoreRadius(cls);
            assertEquals(2 + cls, GeyserClass.scaldDamage(cls, core, 0, 10, false, 0), EPSILON);
            assertEquals((2 + cls) * 0.75, GeyserClass.scaldDamage(cls, core, 5, 10, false, 0), EPSILON);
            assertEquals((2 + cls) * 0.5, GeyserClass.scaldDamage(cls, core, 10, 10, false, 0), EPSILON);
            assertEquals(0, GeyserClass.scaldDamage(cls, core, 11, 10, false, 0), EPSILON);
        }
    }

    @Test
    void ringCoolsOutwardsAndEndsThreeBlocksAboveTheMouth() {
        for (int cls = GeyserClass.SMALL; cls <= GeyserClass.LARGE; cls++) {
            double outer = GeyserClass.scaldRadius(cls);
            double middle = (GeyserClass.scaldCoreRadius(cls) + outer) / 2;
            assertEquals(0.75 + cls * 0.25, GeyserClass.scaldDamage(cls, middle, 3, 20, false, 0), EPSILON);
            assertEquals(0.5, GeyserClass.scaldDamage(cls, outer, 3, 20, false, 0), EPSILON);
            assertEquals(0, GeyserClass.scaldDamage(cls, outer + 0.01, 0, 20, false, 0), EPSILON);
            assertEquals(0, GeyserClass.scaldDamage(cls, middle, 3.01, 20, false, 0), EPSILON);
        }
    }

    @Test
    void steamFadesAndStaysInTheShortInnerColumn() {
        for (int cls = GeyserClass.SMALL; cls <= GeyserClass.LARGE; cls++) {
            double core = GeyserClass.scaldCoreRadius(cls);
            assertEquals(1 + cls * 0.5, GeyserClass.scaldDamage(cls, core, 6, 10, true, 1), EPSILON);
            assertEquals(0.5 + cls * 0.25, GeyserClass.scaldDamage(cls, core, 6, 10, true, 0.5), EPSILON);
            assertEquals(0, GeyserClass.scaldDamage(cls, core, 6, 10, true, 0), EPSILON);
            assertEquals(0, GeyserClass.scaldDamage(cls, core, 6.01, 10, true, 1), EPSILON);
            assertEquals(0, GeyserClass.scaldDamage(cls, core + 0.01, 0, 10, true, 1), EPSILON);
            assertEquals(0, GeyserClass.scaldDamage(cls, 0, 0, 0, true, 1), EPSILON);
        }
    }
}
