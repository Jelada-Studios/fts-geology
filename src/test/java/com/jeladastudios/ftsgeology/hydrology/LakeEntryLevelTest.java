// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

/** A river's last length into a lake stands no lower than the lake ({@link RiverNetwork.Point#withLeast}). */
class LakeEntryLevelTest {

    private static RiverNetwork.Point length(float water, float waterEnd) {
        return new RiverNetwork.Point(0, 0, 10, 0, water, waterEnd, water - 4, waterEnd - 4, 11, 0, 0, 0, (byte) 0, (byte) 0, 1L);
    }

    @Test
    void theLowEndIsLiftedWithItsBed() {
        RiverNetwork.Point p = length(84, 78).withLeast(84);
        assertEquals(84, p.water());
        assertEquals(84, p.waterEnd());
        assertEquals(80, p.bed());
        assertEquals(80, p.bedEnd());
        assertEquals(11, p.halfWidth());
    }

    @Test
    void aLengthOverTheLevelStaysAsItIs() {
        RiverNetwork.Point p = length(88, 84);
        assertSame(p, p.withLeast(84));
        assertSame(p, p.withLeast(Float.NEGATIVE_INFINITY));
    }
}
