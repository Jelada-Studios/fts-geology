// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The channels' moving crust cells (round 306): the same picture as moving the texture coordinates, and the pool. */
class CrustScrollTest {

    @Test
    void keysHoldTheirParts() {
        Set<Integer> seen = new HashSet<>();
        for (int row = 0; row < 4; row++) {
            for (int f = 0; f < 16; f++) {
                for (int cls = 0; cls < 16; cls++) {
                    for (int dir = 0; dir < 16; dir++) {
                        int k = CrustScroll.key(row, f, cls, dir);
                        assertTrue(k >= 0 && k < CrustScroll.KEYS);
                        assertTrue((k & CrustScroll.NO_CELL) == 0);
                        assertEquals(row, CrustScroll.rowOf(k));
                        assertEquals(f, CrustScroll.frameOf(k));
                        assertEquals(cls, CrustScroll.classOf(k));
                        assertEquals(dir, CrustScroll.dirOf(k));
                        assertTrue(seen.add(k));
                    }
                }
            }
        }
        // A key flagged as drawn without a cell still fits the tile's short.
        assertTrue((CrustScroll.KEYS - 1 | CrustScroll.NO_CELL) <= Short.MAX_VALUE);
    }

    /**
     * The picture a column draws from a moved cell, moved only by its own offset, is the one it drew before from the
     * ramp's frame, moved by its own offset and the channel's together: every pixel, every pair of offsets.
     */
    @Test
    void aMovedCellDrawsWhatMovedCoordinatesDrew() {
        int[] frame = new int[256], cell = new int[256];
        for (int i = 0; i < 256; i++) frame[i] = 0x1000 + i * 7919;
        for (int o = 0; o < 256; o += 7) {
            CrustScroll.shift(frame, o, cell);
            for (int own = 0; own < 256; own += 5) {
                int both = CrustRamp.add(o, own);
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int before = frame[((z + (both >> 4)) & 15) << 4 | ((x + (both & 15)) & 15)];
                        int now = cell[((z + (own >> 4)) & 15) << 4 | ((x + (own & 15)) & 15)];
                        assertEquals(before, now, "offset " + o + " own " + own + " at " + x + "," + z);
                    }
                }
            }
        }
    }

    @Test
    void offsetsAddEachAxisWrapped() {
        assertEquals(0, CrustRamp.add(0, 0));
        assertEquals(0x00, CrustRamp.add(0x0F, 0x01));
        assertEquals(0x10, CrustRamp.add(0x0F, 0x11) & 0xF0);
        assertEquals(0x00, CrustRamp.add(0xF0, 0x10) & 0xF0);
        for (int a = 0; a < 256; a += 3) {
            for (int b = 0; b < 256; b += 11) {
                int s = CrustRamp.add(a, b);
                assertEquals(((a & 15) + (b & 15)) % 16, s & 15);
                assertEquals(((a >> 4) + (b >> 4)) % 16, s >> 4);
            }
        }
    }

    @Test
    void aKeysOffsetIsTheRampsOffset() {
        for (int cls = 8; cls < 16; cls++) {
            for (int dir = 0; dir < 16; dir++) {
                int k = CrustScroll.key(1, 9, cls, dir);
                for (double t = 0; t < 200; t += 3.25) {
                    assertEquals(CrustRamp.offset(t, CrustRamp.pixelsPerTick(cls), LavaContour.angle16(dir)),
                            CrustScroll.offsetAt(k, t));
                }
            }
        }
    }

    @Test
    void cellsLieUnderTheRampWithinTheTexture() {
        Set<Long> places = new HashSet<>();
        for (int c = 0; c < CrustScroll.CELLS; c++) {
            int x = CrustScroll.cellX(c), y = CrustScroll.cellY(c);
            assertTrue(x >= 0 && x + 16 <= CrustScroll.WIDTH);
            assertTrue(y >= CrustScroll.TOP && y + 16 <= CrustScroll.HEIGHT);
            assertTrue(places.add((long) x << 32 | y));
        }
        assertTrue(CrustScroll.WIDTH >= CrustRamp.FRAMES * CrustRamp.SIZE);
    }

    @Test
    void aHeldCellStaysAndAnUnheldOneGoes() {
        CrustScroll s = new CrustScroll();
        s.begin(1);
        int a = s.acquire(CrustScroll.key(0, 5, 8, 3)), b = s.acquire(CrustScroll.key(0, 6, 8, 3));
        assertTrue(a >= 0 && b >= 0 && a != b);
        assertEquals(a, s.acquire(CrustScroll.key(0, 5, 8, 3)));
        s.sweep();
        assertEquals(2, s.used());
        s.begin(2);
        s.hold(a);
        s.sweep();
        assertEquals(1, s.used());
        assertEquals(a, s.find(CrustScroll.key(0, 5, 8, 3)));
        assertEquals(-1, s.find(CrustScroll.key(0, 6, 8, 3)));
        // The freed cell is given out again.
        s.begin(3);
        s.hold(a);
        assertEquals(b, s.acquire(CrustScroll.key(2, 15, 12, 0)));
        s.sweep();
        assertEquals(2, s.used());
    }

    @Test
    void aFullPoolGivesNoCell() {
        CrustScroll s = new CrustScroll();
        s.begin(1);
        for (int k = 0; k < CrustScroll.CELLS; k++) assertTrue(s.acquire(k) >= 0);
        assertEquals(-1, s.acquire(CrustScroll.CELLS));
        // One already held is still found.
        assertEquals(s.find(7), s.acquire(7));
        s.begin(2);
        s.sweep();
        assertEquals(0, s.used());
        assertTrue(s.acquire(CrustScroll.CELLS) >= 0);
    }

    @Test
    void aCellIsWrittenOnlyWhenItsOffsetSteps() {
        CrustScroll s = new CrustScroll();
        s.begin(1);
        int key = CrustScroll.key(0, 7, 8, 0);
        int c = s.acquire(key);
        int[] out = new int[1];
        assertTrue(s.due(c, 0, out), "a new cell is written");
        assertEquals(CrustScroll.offsetAt(key, 0), out[0]);
        assertFalse(s.due(c, 0, out));
        // Class 8 runs 0.8 pixels a tick east: the offset steps on four ticks of five.
        int steps = 0;
        for (int t = 1; t <= 100; t++) if (s.due(c, t, out)) steps++;
        assertEquals(80, steps);
        s.invalidate();
        assertTrue(s.due(c, 100, out));
        // A free cell is never due.
        s.begin(2);
        s.sweep();
        assertFalse(s.due(c, 101, out));
    }

    @Test
    void theBudgetStopsBeforeABuildThatWouldRunOver() {
        assertTrue(CrustCache.withinBudget(0, 5, 5, 0.5), "the first build always goes");
        assertTrue(CrustCache.withinBudget(1, 0.2, 0.2, 0.5));
        assertFalse(CrustCache.withinBudget(1, 0.2, 0.47, 0.5));
        assertFalse(CrustCache.withinBudget(2, 0.45, 0.2, 0.5));
        assertTrue(CrustCache.withinBudget(1, 0.3, 0, 0.5), "an unknown cost is taken as none");
        assertFalse(CrustCache.withinBudget(1, 0.51, 0, 0.5));
    }
}
