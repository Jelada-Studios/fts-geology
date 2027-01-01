// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.lithology;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The paler, fewer layers of a range (PALE_BELTS): new worlds only, and the bands half as frequent. */
class PaleBeltsTest {

    @AfterEach
    void reset() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void olderWorldsKeepTheirLayers() {
        WorldgenRevision.setForTests(WorldgenRevision.MOD_CAVE_BIOMES);
        assertFalse(WorldgenRevision.has(WorldgenRevision.PALE_BELTS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.PALE_BELTS));
    }

    @Test
    void bandsComeInOneSliceOfSixteen() {
        int bands = 0, n = 200_000;
        long salt = 0x117E6L ^ 0x50L;
        for (int i = 0; i < n; i++) if ((Lithology.paleSlice(salt, i - n / 2) & 15) == 1) bands++;
        assertEquals(1.0 / 16.0, bands / (double) n, 0.004);
    }

    @Test
    void bedsAreWider() {
        assertTrue(Lithology.PALE_BED > 5 && Lithology.PALE_BAND > 3 && Lithology.PALE_FOLD_BED > 16);
    }
}
