// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lahar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The mud on made-up ground (round 409): how far it spreads, that it keeps to a valley, that none goes missing. */
class LaharModelTest {

    /** Runs until the time or until it stands still. */
    private static void run(LaharModel m, double seconds) {
        while (m.time() < seconds && !m.still()) assertTrue(m.stepPart(Long.MAX_VALUE));
    }

    /** Columns with mud {@code least} deep or deeper; the farthest of them along x and off it; the deepest. */
    private static double[] shape(LaharModel m, double least) {
        double[] out = new double[5];
        m.visit((x, z, face, tops) -> {
            for (int i = 0; i < 4; i++) {
                if (Double.isNaN(tops[i]) || face - tops[i] < least) continue;
                out[0]++;
                out[1] = Math.max(out[1], x + (i & 1));
                out[2] = Math.max(out[2], Math.abs(z + (i >> 1)));
                out[3] = Math.max(out[3], face - tops[i]);
                out[4] += face - tops[i];
            }
        });
        return out;
    }

    @Test
    void onLevelGroundItCoversWhatTheLawAsks() {
        double v = 10_000;
        LaharModel m = new LaharModel((x, z) -> 64.0, 1L, 0, 0, v, LaharLaw.sourceSeconds(v));
        run(m, 200);
        double[] s = shape(m, 0.3);
        double law = LaharLaw.planArea(v);
        assertTrue(s[0] > 0.6 * law && s[0] < 1.5 * law, "columns " + s[0] + ", law " + law);
        assertTrue(s[3] < 3.5, "deepest " + s[3]);
        assertEquals(v, m.volume(), 1.0);
        assertTrue(Math.abs(m.ledgerError()) < 1e-4);
        assertTrue(m.sourceDry());
    }

    /** A valley falling one in twelve along x, its sides rising one in two from a floor ten blocks wide. */
    private static double valley(int x, int z) {
        return Math.floor(200 - x / 12.0 + Math.max(0, Math.abs(z) - 5) / 2.0);
    }

    @Test
    void itRunsDownAValleyAndKeepsToIt() {
        double v = 5_000;
        LaharModel m = new LaharModel(LaharModelTest::valley, 1L, 0, 0, v, LaharLaw.sourceSeconds(v));
        run(m, 60);
        double[] s = shape(m, 0.5);
        assertTrue(s[1] > 150, "reach " + s[1]);
        assertTrue(s[2] < 25, "off the floor " + s[2]);
        assertTrue(s[3] < 8, "deepest " + s[3]);
    }

    @Test
    void itGoesRoundAWallAndNeverIntoIt() {
        // A house of walls in the way, forty blocks down a gentle slope.
        LaharModel m = new LaharModel((x, z) -> x >= 30 && x < 44 && Math.abs(z) < 8 ? Double.NaN : 100 - Math.floor(x / 10.0), 1L,
                0, 0, 8_000, 60);
        run(m, 90);
        assertEquals(0.0, m.depth(36, 0));
        assertTrue(shape(m, 0.5)[1] > 50);
    }

    @Test
    void mudFindsItsLevelInsideACell() {
        // Four columns, one a pit two deep: it fills first.
        assertEquals(9.0, LaharModel.level(new double[] {10, 10, 10, 8}, 0.25), 1e-9);
        assertEquals(10.5, LaharModel.level(new double[] {10, 10, 10, 8}, 1.0), 1e-9);
        assertEquals(6.0, LaharModel.level(new double[] {5, Double.NaN, Double.NaN, 5}, 1.0), 1e-9);
        assertTrue(Double.isNaN(LaharModel.level(new double[] {Double.NaN, Double.NaN, Double.NaN, Double.NaN}, 1.0)));
    }

    @Test
    void cutIntoPiecesAStepGivesTheSameMud() {
        LaharModel a = new LaharModel(LaharModelTest::valley, 1L, 0, 0, 3_000, 30), b = new LaharModel(LaharModelTest::valley, 1L, 0, 0, 3_000, 30);
        for (int i = 0; i < 400; i++) {
            a.stepPart(Long.MAX_VALUE);
            // A deadline gone by lets it do its least and come back.
            int calls = 0;
            while (!b.stepPart(0L)) assertTrue(++calls < 100_000);
        }
        double[] sa = shape(a, 0.0), sb = shape(b, 0.0);
        for (int i = 0; i < sa.length; i++) assertEquals(sa[i], sb[i], 0.0);
    }

    @Test
    void aSavedLaharGoesOnWithAllItsMud() {
        double v = 4_000, secs = 40;
        LaharModel a = new LaharModel(LaharModelTest::valley, 1L, 0, 0, v, secs);
        for (int i = 0; i < 300; i++) a.stepPart(Long.MAX_VALUE);
        double out = LaharModel.poured(v, secs, a.time());
        assertEquals(out, a.volume(), 1.0);
        LaharModel b = new LaharModel(LaharModelTest::valley, 1L, 0, 0, v - out, secs - a.time());
        a.visit((x, z, face, tops) -> b.restore(x, z, a.cellDepth(x, z)));
        assertEquals(out, b.volume(), 1.0);
        double[] sa = shape(a, 0.05), sb = shape(b, 0.05);
        assertEquals(sa[0], sb[0], 0.0);
        assertEquals(sa[4], sb[4], 1.0);
        run(b, 60);
        assertEquals(v, b.volume(), 2.0);
        assertTrue(b.sourceDry());
    }

    @Test
    void groundThatOpensLetsTheMudThrough() {
        boolean[] open = {false};
        LaharModel m = new LaharModel((x, z) -> Math.abs(z) > 6 || x < -10 ? Double.NaN : x >= 20 && x < 22 && !open[0] ? Double.NaN : 80 - x / 8, 1L, 0, 0,
                2_000, 20);
        run(m, 30);
        assertTrue(shape(m, 0.2)[1] < 20);
        open[0] = true;
        assertFalse(m.midSubstep());
        for (int z = -6; z <= 6; z++) for (int x = 20; x < 22; x++) m.unblock(x, z);
        for (int i = 0; i < 400; i++) m.stepPart(Long.MAX_VALUE);
        assertTrue(shape(m, 0.2)[1] > 30, "reach " + shape(m, 0.2)[1]);
    }

    @Test
    void atTheEdgeOfTheLoadedGroundTheMudRunsOn() {
        // The world ends at forty blocks: left alone the mud stands there many blocks deep.
        LaharModel.Ground end = (x, z) -> x >= 40 || Math.abs(z) > 8 ? Double.NaN : 100 - Math.floor(x / 4.0);
        LaharModel kept = new LaharModel(end, 1L, 0, 0, 3_000, 30), let = new LaharModel(end, 1L, 0, 0, 3_000, 30);
        double lost = 0.0;
        while (kept.time() < 60) {
            kept.stepPart(Long.MAX_VALUE);
            let.stepPart(Long.MAX_VALUE);
            for (int z = -8; z <= 8; z += 2) lost += let.drain(39, z, 1.0);
        }
        assertTrue(shape(kept, 0.5)[3] > 6.0, "kept " + shape(kept, 0.5)[3]);
        assertTrue(shape(let, 0.5)[3] < 3.5, "let run on " + shape(let, 0.5)[3]);
        assertEquals(3_000, let.volume() + lost, 1.0);
    }
}
