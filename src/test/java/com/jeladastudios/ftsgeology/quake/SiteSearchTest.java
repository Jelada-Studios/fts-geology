// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The scoring of the experiment site finder: the same refusals as run, best first, nearest first. */
class SiteSearchTest {

    private static SiteSearch.Patch flat(int y) {
        return new SiteSearch.Patch(y, y, y, false);
    }

    @Test
    void refusalsFollowRunsOrder() {
        assertEquals(SiteSearch.OK, SiteSearch.refusal(new SiteSearch.Patch(60, 62, 60, false), 2, 6));
        assertEquals(SiteSearch.WALL, SiteSearch.refusal(new SiteSearch.Patch(60, 63, 60, false), 2, 6));
        // The middle high, the ground round it falling away: no wall, but a slope past max_spread.
        assertEquals(SiteSearch.SLOPE, SiteSearch.refusal(new SiteSearch.Patch(50, 64, 63, false), 2, 6));
        assertEquals(SiteSearch.OK, SiteSearch.refusal(new SiteSearch.Patch(58, 64, 63, false), 2, 6));
        // Water first, whatever the ground.
        assertEquals(SiteSearch.WATER, SiteSearch.refusal(new SiteSearch.Patch(10, 90, 10, true), 2, 6));
    }

    @Test
    void aPatchFromItsColumns() {
        int[] tops = {60, 61, 62, 63, 64, 65, 66, 67, 68};
        boolean[] wet = new boolean[9];
        SiteSearch.Patch p = SiteSearch.patch(tops, wet, 4);
        assertEquals(new SiteSearch.Patch(60, 68, 64, false), p);
        assertEquals(4, p.wall());
        assertEquals(8, p.spread());
        wet[8] = true;
        assertTrue(SiteSearch.patch(tops, wet, 4).wet());
    }

    @Test
    void aScoreCountsEachRefusalAndTheExcess() {
        List<SiteSearch.Patch> sites = List.of(flat(60), new SiteSearch.Patch(60, 65, 60, false),
                new SiteSearch.Patch(50, 60, 59, false), new SiteSearch.Patch(60, 60, 60, true));
        SiteSearch.Score s = SiteSearch.score(32, -64, sites, 2, 6);
        assertEquals(1, s.accepted());
        assertEquals(4, s.sites());
        assertEquals(1, s.water());
        assertEquals(1, s.walls());
        assertEquals(1, s.slopes());
        // Wall 5 is 3 over 2; slope 10 is 4 over 6; the wet site adds nothing.
        assertEquals(3 + 4, s.excess());
        assertEquals(5, s.worstWall());
        assertEquals(10, s.worstSpread());
        assertFalse(s.allTaken());
        assertEquals(Math.hypot(32, 64), s.distance(), 1e-9);
    }

    @Test
    void theBestHasMostSitesThenLeastExcessThenIsNearest() {
        SiteSearch.Score near = SiteSearch.score(32, 0, List.of(flat(60), flat(70)), 2, 6);
        SiteSearch.Score far = SiteSearch.score(640, 0, List.of(flat(60), flat(70)), 2, 6);
        SiteSearch.Score half = SiteSearch.score(0, 0, List.of(flat(60), new SiteSearch.Patch(60, 64, 60, false)), 2, 6);
        SiteSearch.Score worse = SiteSearch.score(0, 32, List.of(flat(60), new SiteSearch.Patch(60, 70, 60, false)), 2, 6);
        List<SiteSearch.Score> best = new ArrayList<>();
        for (SiteSearch.Score s : List.of(worse, far, half, near)) SiteSearch.keep(best, s, 3);
        assertEquals(List.of(near, far, half), best);
        SiteSearch.keep(best, worse, 3);
        assertEquals(3, best.size());
        assertFalse(best.contains(worse));
    }

    @Test
    void shiftsStartAtThePlanAndGrowOutward() {
        List<int[]> shifts = SiteSearch.shifts(200, 64);
        assertArrayEquals(new int[]{0, 0}, shifts.get(0));
        double last = 0;
        for (int[] s : shifts) {
            assertEquals(0, s[0] % 64);
            assertEquals(0, s[1] % 64);
            double d = Math.hypot(s[0], s[1]);
            assertTrue(d <= 200);
            assertTrue(d >= last);
            last = d;
        }
        // 0, the four at 64, the four at 90.5, the four at 128, the eight at 143.1, the four at 181.0, the four at 192.
        assertEquals(1 + 4 + 4 + 4 + 8 + 4 + 4, shifts.size());
    }

    @Test
    void theStepIsWholeChunks() {
        assertEquals(32, SiteSearch.step(500));
        assertEquals(64, SiteSearch.step(2000));
        for (int r = 64; r <= 10_000; r += 97) assertEquals(0, SiteSearch.step(r) % 16);
    }

    @Test
    void aPlanCopyMovesItsEpicentreOrItsFaultLine() throws Exception {
        String json = ExperimentPlan.EXAMPLE;
        assertTrue(json.contains("[1640, 590]"));
        String out = SiteSearch.moved(json, 320, -64, 1960, 526, 0);
        ExperimentPlan.Plan p = ExperimentPlan.parse("copy", out);
        assertEquals(1960, p.epicentreX());
        assertEquals(526, p.epicentreZ());
        assertEquals(1, p.side());
        assertEquals(-1, ExperimentPlan.parse("copy", SiteSearch.moved(json, 0, 0, 1640, 590, -1)).side());
        String line = json.replace("\"epicentre\": [1640, 590],", "\"fault_line\": [0, 0, 100, 0],");
        p = ExperimentPlan.parse("copy", SiteSearch.moved(line, 32, 64, 0, 0, 0));
        assertEquals(82, p.epicentreX());
        assertEquals(64, p.epicentreZ());
        assertEquals(100, p.length());
    }
}
