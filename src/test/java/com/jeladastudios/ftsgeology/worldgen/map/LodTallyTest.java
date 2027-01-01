// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import com.jeladastudios.ftsgeology.worldgen.map.LodTally.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodTallyTest {

    @Test
    void groundDistancesAndTheirQuantiles() {
        LodTally t = new LodTally();
        int[] dys = {0, 1, -1, 2, -3, 4, 10, 0, 0, -12};
        for (int i = 0; i < dys.length; i++) {
            t.add("minecraft:plains", i % 2 == 0, dys[i], 0, 0, Kind.GRASS, Kind.GRASS, false, false, false, false, false, false);
        }
        assertEquals(10, t.columns());
        assertEquals(0.1, t.all.meanDy(), 1e-9);
        assertEquals(3.3, t.all.meanAbsDy(), 1e-9);
        assertEquals(2, t.absDyQuantile(0.5));
        assertEquals(12, t.absDyQuantile(1.0));
        assertEquals(40.0, t.shareOver(2), 1e-9);
        assertEquals(20.0, t.shareOver(8), 1e-9);
        assertEquals(5, t.onGrid.n);
        assertEquals(5, t.offGrid.n);
    }

    @Test
    void surfaceTreesAndWaterAreCountedByTheChunksKind() {
        LodTally t = new LodTally();
        t.add("a", true, 0, 0, 0, Kind.GRASS, Kind.ROCK, true, false, false, false, false, false);
        t.add("a", true, 0, 0, 0, Kind.ROCK, Kind.ROCK, false, false, false, false, false, false);
        t.add("b", true, 0, 0, 0, Kind.ROCK, Kind.ROCK, false, true, false, false, false, false);
        t.add("b", true, 0, 0, 0, Kind.WATER, Kind.ICE, false, false, true, true, false, true);
        assertEquals(100.0 / 3, t.missOf(Kind.ROCK), 1e-9);
        assertEquals(100.0, t.missOf(Kind.ICE), 1e-9);
        assertEquals(0.0, t.missOf(Kind.SNOW), 1e-9);
        assertEquals(2, t.all.surfaceMiss);
        assertEquals(2, t.all.treeMiss);
        assertEquals(0, t.all.wetMiss);
        assertEquals(1, t.chunkIce);
        assertEquals(0, t.lodIce);
        assertEquals(2, t.byBiome.get("a").n);
        assertEquals(1, t.byBiome.get("b").treeMiss);
    }

    @Test
    void theReportListsTheBiomesCommonestFirst() {
        LodTally t = new LodTally();
        for (int i = 0; i < 3; i++) t.add("x:rare", false, 1, 1, 1, Kind.SAND, Kind.SAND, false, false, false, false, false, false);
        for (int i = 0; i < 7; i++) t.add("x:common", false, 1, 1, 1, Kind.SAND, Kind.GRASS, false, false, false, false, false, false);
        t.skip();
        List<String> lines = t.report(2);
        assertEquals(6, lines.size());
        assertTrue(lines.get(4).contains("x:common"), lines.get(4));
        assertTrue(lines.get(5).contains("x:rare"), lines.get(5));
        assertTrue(lines.get(2).contains("sand>grass 7"), lines.get(2));
        assertEquals(1, t.skipped);
    }
}
