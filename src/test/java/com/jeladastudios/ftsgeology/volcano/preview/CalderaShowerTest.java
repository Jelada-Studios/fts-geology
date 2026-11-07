package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The client's cosmetic bomb shower, and that the real bombs stayed as they were. */
class CalderaShowerTest {

    private static final double IGNITION = CalderaTimeline.IGNITION_TICK / 20.0;

    /** The real bombs (each a crater on the server) are exactly the ones before the shower came in. */
    @Test
    void realBombsUnchanged() {
        assertEquals(-6161892972525074611L, checksum(CalderaScene.bombs(42L, 30.0)));
        assertEquals(-8303743736713478710L, checksum(CalderaScene.bombs(-7L, 30.0)));
        assertEquals(2018933130131236063L, checksum(CalderaScene.bombs(123456789L, 30.0)));
        assertEquals(336, CalderaScene.bombs(42L, 30.0).size());
    }

    @Test
    void showerIsDeterministicAndThreeToFiveTimesAsMany() {
        for (long seed : new long[]{0, 42, -7, 123456789L}) {
            List<CalderaScene.Bomb> shower = CalderaScene.shower(seed, IGNITION);
            assertEquals(shower, CalderaScene.shower(seed, IGNITION));
            int real = CalderaScene.bombs(seed, IGNITION).size();
            double ratio = shower.size() / (double) real;
            assertTrue(ratio > 3 && ratio < 5, "ratio " + ratio + " (" + shower.size() + " / " + real + ")");
            // None of them is one of the real ones.
            for (CalderaScene.Bomb b : CalderaScene.bombs(seed, IGNITION)) assertFalse(shower.contains(b));
        }
        assertNotEquals(CalderaScene.shower(1, IGNITION), CalderaScene.shower(2, IGNITION));
    }

    @Test
    void showerSizesGoByAPowerLaw() {
        assertEquals(0.04, CalderaScene.showerSize(0), 1e-12);
        assertEquals(0.80, CalderaScene.showerSize(1), 1e-12);
        int all = 0, smoky = 0, tiny = 0;
        for (long seed = 0; seed < 10; seed++) {
            for (CalderaScene.Bomb b : CalderaScene.shower(seed, IGNITION)) {
                all++;
                assertTrue(b.size() >= 0.04 && b.size() <= 0.8, "size " + b.size());
                if (CalderaScene.smoky(b)) smoky++;
                if (b.size() < 0.1) tiny++;
            }
        }
        assertTrue(smoky > all * 0.15 && smoky < all * 0.25, smoky + " of " + all + " smoky");
        assertTrue(tiny > all * 0.35 && tiny < all * 0.5, tiny + " of " + all + " under a tenth");
    }

    @Test
    void showerFliesOverTheSameStretches() {
        int vents = 0, blast = 0, after = 0;
        for (long seed = 0; seed < 10; seed++) {
            for (CalderaScene.Bomb b : CalderaScene.shower(seed, IGNITION)) {
                assertTrue(b.start() >= IGNITION && b.start() < IGNITION + 266, "start " + b.start());
                assertTrue(b.vy() > 0 && b.flight() > 2 && b.flight() < 30, "flight " + b.flight());
                double[] end = b.at(b.flight());
                assertEquals(0, end[1], 1e-6);
                double d = Math.hypot(end[0], end[2]);
                assertTrue(d < 3_200, "lands " + d + " off");
                if (b.start() >= CalderaScene.ventOpens(0) && b.start() < CalderaScene.ventOpens(0) + 2) vents++;
                if (b.start() < IGNITION + 28) blast++;
                else after++;
            }
        }
        // Nothing before the blast (the opening column throws none); the ring vents' bursts once they open; the
        // blast's first half minute densest of all.
        assertTrue(vents > 0 && blast > 0 && after > 0);
        double blastRate = blast / 28.0, afterRate = after / 238.0;
        assertTrue(blastRate > 2.5 * afterRate, blastRate + " a second in the blast, " + afterRate + " after");
    }

    private static long checksum(List<CalderaScene.Bomb> list) {
        long h = 17;
        for (CalderaScene.Bomb b : list) {
            h = h * 31 + Double.doubleToLongBits(b.start());
            h = h * 31 + Double.doubleToLongBits(b.x());
            h = h * 31 + Double.doubleToLongBits(b.z());
            h = h * 31 + Double.doubleToLongBits(b.vx());
            h = h * 31 + Double.doubleToLongBits(b.vy());
            h = h * 31 + Double.doubleToLongBits(b.vz());
            h = h * 31 + Double.doubleToLongBits(b.size());
        }
        return h;
    }
}
