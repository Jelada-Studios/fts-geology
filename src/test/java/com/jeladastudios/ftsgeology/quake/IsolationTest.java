// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import it.unimi.dsi.fastutil.longs.LongList;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The seismic isolators' patches and buildings: what one carries, and which stand together. */
class IsolationTest {

    private static long at(int x, int y, int z) {
        return BlockPos.asLong(x, y, z);
    }

    @Test
    void oneCarriesItsPatchFromItsHeightUp() {
        long p = at(10, 64, -20);
        assertTrue(Isolation.carries(p, 10, 64, -20));
        assertTrue(Isolation.carries(p, 12, 70, -18));
        assertTrue(Isolation.carries(p, 8, 64 + Isolation.HEIGHT, -22));
        assertFalse(Isolation.carries(p, 13, 70, -20), "three across is outside the patch");
        assertFalse(Isolation.carries(p, 10, 63, -20), "the ground under it is not carried");
        assertFalse(Isolation.carries(p, 10, 65 + Isolation.HEIGHT, -20));
    }

    @Test
    void touchingPatchesAreOneBuilding() {
        long[] iso = {at(0, 64, 0), at(5, 64, 0), at(10, 65, 0), at(40, 64, 40), at(0, 90, 0)};
        List<LongList> g = Isolation.groups(iso);
        assertEquals(2, g.size(), "a row of three with one high over it, and one far off");
        assertEquals(4, g.get(0).size(), "an upper floor's isolator moves with the ones under it");
        assertEquals(25 * 3, Isolation.footprint(g.get(0)).size(), "three patches side by side, none shared");
        assertEquals(64, Isolation.base(g.get(0)));
    }

    @Test
    void aBuildingIsKnownByTheSameNameFromEveryChunk() {
        long a = at(14, 64, 3), b = at(19, 64, 3);
        assertEquals(Isolation.id(new long[]{a, b}), Isolation.id(new long[]{b, a}));
        assertEquals(Isolation.id(new long[]{a, b}), Isolation.id(new long[]{at(14, 61, 3), at(19, 61, 3)}), "and once it has moved");
        var chunks = Isolation.chunksOf(new long[]{a});
        assertTrue(chunks.contains(net.minecraft.world.level.ChunkPos.asLong(0, 0)));
        assertTrue(chunks.contains(net.minecraft.world.level.ChunkPos.asLong(1, 0)), "its patch reaches over the chunk's edge");
        assertEquals(2, chunks.size());
    }

    @Test
    void overlappingPatchesShareColumns() {
        List<LongList> g = Isolation.groups(new long[]{at(0, 64, 0), at(2, 64, 2)});
        assertEquals(1, g.size());
        assertEquals(25 + 25 - 9, Isolation.footprint(g.get(0)).size());
    }

    @Test
    void shareIsAllOffAnIsolator() {
        assertEquals(1.0, Isolation.share(false, 0.0, 10, 0.7, 0.1), 1e-12);
        assertEquals(1.0, Isolation.share(false, 500.0, 10, 0.7, 0.1), 1e-12);
    }

    @Test
    void shareOnAnIsolatorFarAndNearTheFault() {
        assertEquals(0.1, Isolation.share(true, 50.0, 10, 0.7, 0.1), 1e-12);
        assertEquals(0.1, Isolation.share(true, 10.5, 10, 0.7, 0.1), 1e-12);
        assertEquals(0.7, Isolation.share(true, 10.0, 10, 0.7, 0.1), 1e-12, "on the edge of the near band");
        assertEquals(0.7, Isolation.share(true, 0.0, 10, 0.7, 0.1), 1e-12);
        assertEquals(0.1, Isolation.share(true, 0.0, 0, 0.7, 0.1), 1e-12, "a near band of 0 is none");
        assertEquals(0.1, Isolation.share(true, Double.MAX_VALUE, 10, 0.7, 0.1), 1e-12, "no rupture at all");
        assertEquals(0.0, Isolation.share(true, 50.0, 10, 0.7, 0.0), 1e-12, "0 is full protection");
        assertEquals(1.0, Isolation.share(true, 50.0, 10, 0.7, 1.5), 1e-12, "held to one");
    }

    private static QuakePlanner.TracePoint tp(int x, int z) {
        return new QuakePlanner.TracePoint(x, z, 1.0, 0.0, 0.0);
    }

    @Test
    void faultDistanceIsToTheLineNotItsPoints() {
        List<QuakePlanner.TracePoint> trace = List.of(tp(0, 0), tp(32, 0), tp(64, 32));
        assertEquals(0.0, Isolation.faultDistance(trace, 16, 0), 1e-9, "half way between two points is on the fault");
        assertEquals(5.0, Isolation.faultDistance(trace, 16, 5), 1e-9);
        assertEquals(5.0, Isolation.faultDistance(trace, -3, 4), 1e-9, "past the end, from the end point");
        assertEquals(Math.sqrt(2) * 4, Isolation.faultDistance(trace, 48, 24), 1e-9, "off the bent stretch, square to it");
        assertEquals(5.0, Isolation.faultDistance(List.of(tp(10, 10)), 13, 14), 1e-9, "a single point");
        assertEquals(Double.MAX_VALUE, Isolation.faultDistance(List.of(), 0, 0));
    }

    @Test
    void footprintKeysMatchSnapshotKeys() {
        List<LongList> g = Isolation.groups(new long[]{at(-3, 64, -7)});
        assertTrue(Isolation.footprint(g.get(0)).contains(Isolation.key(-5, -9)));
        assertTrue(Isolation.footprint(g.get(0)).contains(Isolation.key(-1, -5)));
        assertFalse(Isolation.footprint(g.get(0)).contains(Isolation.key(0, -7)));
    }
}
