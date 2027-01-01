// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A rupture's corridor settled in tiles (round 267): every column in exactly one tile, each tile one square. */
class WeatheringTilesTest {

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    @Test
    void everyColumnInExactlyOneTile() {
        // A slanted strip 1000 long and 176 wide, partly at negative coordinates.
        LongOpenHashSet all = new LongOpenHashSet();
        for (int i = 0; i < 1000; i++) {
            for (int w = -88; w <= 88; w++) all.add(key(-300 + i, -50 + i / 3 + w));
        }
        List<long[]> tiles = Weathering.tiles(all.toLongArray());
        LongOpenHashSet seen = new LongOpenHashSet();
        int sum = 0;
        int side = 1 << Weathering.TILE_SHIFT;
        for (long[] t : tiles) {
            sum += t.length;
            int tx = Math.floorDiv((int) (t[0] >> 32), side), tz = Math.floorDiv((int) t[0], side);
            for (long c : t) {
                assertTrue(seen.add(c), "a column in two tiles");
                assertEquals(tx, Math.floorDiv((int) (c >> 32), side));
                assertEquals(tz, Math.floorDiv((int) c, side));
            }
        }
        assertEquals(all.size(), sum);
        // A strip this size lies over a few dozen tiles, not hundreds.
        assertTrue(tiles.size() > 40 && tiles.size() < 120, "tiles: " + tiles.size());
    }
}
