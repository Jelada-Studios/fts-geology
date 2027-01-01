// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.lithology;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Coarse rock lies deep (ROCKS_IN_PLACE): a dike's rock by its depth. */
class RocksInPlaceTest {

    @AfterEach
    void reset() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** The most the beds' raggedness moves a level, blocks. */
    private static final int RAGGED = 21;

    @Test
    void aDikeIsFineNearTheGroundAndCoarseDeep() {
        for (long i = 0; i < 4000; i++) {
            long h = SeedHash.mix(i);
            for (int ragged = -RAGGED; ragged <= RAGGED; ragged += 7) {
                assertEquals(Rock.BASALT, Lithology.dikeRock((int) (i % 24), ragged, h));
                assertEquals(Rock.GABBRO, Lithology.dikeRock(56 + (int) (i % 80), ragged, h));
            }
        }
    }

    @Test
    void theTwoLieAmongOneAnotherBetween() {
        int fine = 0, n = 0;
        for (long i = 0; i < 4000; i++) {
            if (Lithology.dikeRock(Lithology.DIKE_FINE, 0, SeedHash.mix(i)) == Rock.BASALT) fine++;
            n++;
        }
        assertTrue(fine > n / 4 && fine < 3 * n / 4, fine + " of " + n);
    }

    @Test
    void newWorldsOnly() {
        WorldgenRevision.setForTests(WorldgenRevision.OXBOWS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.ROCKS_IN_PLACE));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.ROCKS_IN_PLACE));
    }
}
