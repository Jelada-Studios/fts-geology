// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A larch far off: highest over its stem, lower column by column, one tree over all the samples it covers. */
class FarConeTest {

    @Test
    void itFallsFromTheStemOutwards() {
        // The stem at -510 -765, held by the samples round it, on a tile left of and above the origin.
        MapTile t = new MapTile(-2, -3);
        int x = -510, z = -765;
        int before = Integer.MAX_VALUE;
        for (int out = 0; out <= 4; out++) {
            int cx = x + out, i = Math.floorDiv(cx + 512 + 2, 4), j = Math.floorDiv(z + 768 + 2, 4), k = MapTile.index(i, j);
            t.crownFrom[k] = 103;
            t.crownTo[k] = 123;
            t.crownCone[k] = MapTile.cone(x + 512 - i * 4, z + 768 - j * 4, 4.0);
            int top = t.crownTop(k, cx, z, 1);
            assertTrue(top < before && top >= 103, out + ": " + top + " after " + before);
            if (out == 0) assertEquals(123, top);
            before = top;
        }
        assertTrue(before <= 106);
    }

    @Test
    void anyOtherCrownIsAsHighOverItsWholeSample() {
        MapTile t = new MapTile(0, 0);
        t.crownFrom[0] = 70;
        t.crownTo[0] = 80;
        assertEquals(80, t.crownTop(0, 1, 1, 1));
        assertEquals(80, t.crownTop(0, 0, 0, 4));
    }

    /** By its tip's height a larch's lowest boughs would take the sample of a taller neighbour's crown. */
    @Test
    void countsAsHighAsItIsOverItsSample() {
        short beside = MapTile.cone(4, 0, 4.0), stem = MapTile.cone(0, 0, 4.0);
        assertEquals(123, MapTile.coneTop(stem, 103, 123, 2.0));
        int low = MapTile.coneTop(beside, 103, 123, 2.0);
        assertTrue(low < 118 && low > 103, "" + low);
        assertEquals(118, MapTile.coneTop((short) 0, 110, 118, 2.0));
    }
}
