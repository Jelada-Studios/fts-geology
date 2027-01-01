// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A river's bed and a lake's meet with no wall between them (MEETING_BEDS). */
class MeetingBedsTest {

    /** A tub: a river's flat bed, as deep at its edge as in its middle. */
    private static double tub(double off, double deep, double wet, double share) {
        return MeetingBeds.depth(deep, deep, wet - off, wet, share, wet);
    }

    @Test
    void aWideRiversSideIsASlope() {
        for (double deep : new double[]{3, 4, 5, 7}) {
            for (double wet : new double[]{6, 9, 14, 22}) {
                double before = 0;
                for (double off = wet; off >= 0; off -= 1.0) {
                    double d = tub(off, deep, wet, 0);
                    assertTrue(d >= before - 1e-9, "deeper toward the middle");
                    if (off < wet - 1) assertTrue(d - before <= MeetingBeds.SLOPE + 1e-9, deep + " deep, " + wet + " wide, " + off + " off: a wall");
                    before = d;
                }
                assertTrue(tub(0, deep, wet, 0) >= Math.min(deep, MeetingBeds.EDGE + MeetingBeds.SLOPE * wet) - 1e-9);
            }
        }
    }

    @Test
    void aBoatStillPasses() {
        for (double wet = 1.0; wet < 25; wet += 0.5) {
            for (double share = 0; share <= 1.0; share += 0.25) {
                for (double deep = 2.0; deep < 8; deep += 0.5) {
                    assertTrue(tub(0, deep, wet, share) >= MeetingBeds.BOAT - 1e-9, wet + " " + deep + " " + share);
                }
            }
        }
    }

    @Test
    void theBedFallsAwayFromABarAsFromTheBank() {
        RiverBed.Bed bend = new RiverBed.Bed(0.4f, 0.02f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0.35f);
        double wet = 12, edge = Double.NaN;
        for (double v = -1; v <= 1; v += 0.01) {
            double from = RiverBed.fromBar(bend, 1.0, v, wet, 100, 96.0, 4.5);
            if (Double.isNaN(edge) && from <= 0) edge = v;
        }
        assertTrue(edge > 0.0 && edge < 0.6, "the bar's edge at " + edge);
        double dry = RiverBed.pointBar(edge + 0.02, 0.35, 100.5, 96.0);
        assertTrue(dry > 99.5 - 0.1, "dry just past it, at " + dry);
        assertEquals(Double.MAX_VALUE, RiverBed.fromBar(bend, 0.0, 0.5, wet, 100, 96.0, 4.5), 0);
        assertEquals(MeetingBeds.BOAT, MeetingBeds.depth(4.0, 4.0, 0.5, wet, 0, 0), 1e-9);
    }

    @Test
    void aBrookKeepsItsBed() {
        assertEquals(1.5, tub(1.5, 1.5, 2.0, 0), 1e-9);
        assertEquals(3.0, tub(2.0, 3.0, 2.5, 0), 1e-9);
    }

    @Test
    void theBedGoesOverIntoTheMouthsWithNoStep() {
        assertEquals(1.0, MeetingBeds.share(0), 1e-9);
        assertEquals(0.0, MeetingBeds.share(MeetingBeds.REACH), 1e-9);
        double before = tub(0, 7, 14, 0);
        for (double out = MeetingBeds.REACH; out >= 0; out -= 1.0) {
            double d = tub(0, 7, 14, MeetingBeds.share(out));
            assertTrue(Math.abs(d - before) < 0.25, out + " blocks from the shore");
            before = d;
        }
        // At the shore it is the bed that runs on under the lake.
        for (double off = 0; off < 11; off += 1.0) {
            double mouth = RiverPieces.mouthDepth(7, off / 14, 0.0);
            assertEquals(Math.min(mouth, MeetingBeds.EDGE + MeetingBeds.SLOPE * (14 - off)), tub(off, 7, 14, 1.0), 1e-9);
        }
    }

    @Test
    void noRidgeIsLeftBetweenTwoRiversThatJoin() {
        // On the edge of its own channel, but well inside the one it runs into.
        assertEquals(6.0, MeetingBeds.in(-1.0, 4.0, 2.0), 1e-9);
        assertEquals(5.0, MeetingBeds.in(3.0, -8.0, 2.0), 1e-9);
    }

    @Test
    void theFarViewsSlopeIsTheSlopeOfTheSides() {
        for (double off = 14; off >= 0; off -= 1.0) {
            assertEquals(Math.min(6.0, MeetingBeds.EDGE + MeetingBeds.SLOPE * (14 - off)), MeetingBeds.sloped(6.0, 14 - off, 14), 1e-9);
        }
        // A stream with no room for the slope keeps its flat bed, and nothing is ever made deeper.
        assertEquals(3.0, MeetingBeds.sloped(3.0, 0.5, MeetingBeds.SIDE_FROM), 1e-9);
        assertEquals(0.25, MeetingBeds.sloped(0.25, 3.0, 9.0), 1e-9);
    }
}
