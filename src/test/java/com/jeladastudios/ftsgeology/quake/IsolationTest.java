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
    void overlappingPatchesShareColumns() {
        List<LongList> g = Isolation.groups(new long[]{at(0, 64, 0), at(2, 64, 2)});
        assertEquals(1, g.size());
        assertEquals(25 + 25 - 9, Isolation.footprint(g.get(0)).size());
    }

    @Test
    void footprintKeysMatchSnapshotKeys() {
        List<LongList> g = Isolation.groups(new long[]{at(-3, 64, -7)});
        assertTrue(Isolation.footprint(g.get(0)).contains(Isolation.key(-5, -9)));
        assertTrue(Isolation.footprint(g.get(0)).contains(Isolation.key(-1, -5)));
        assertFalse(Isolation.footprint(g.get(0)).contains(Isolation.key(0, -7)));
    }
}
