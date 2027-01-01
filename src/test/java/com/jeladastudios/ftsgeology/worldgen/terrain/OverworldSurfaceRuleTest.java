// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A data pack's overworld ground laid on its own biomes only, in worlds made since FOREIGN_GROUND_OWN (round 340). */
class OverworldSurfaceRuleTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void onlyOtherModsBiomesTakeThePacksGround() {
        assertTrue(OverworldSurfaceRule.takesForeignGround("wythers"));
        assertTrue(OverworldSurfaceRule.takesForeignGround("terralith"));
        assertFalse(OverworldSurfaceRule.takesForeignGround("minecraft"));
        assertFalse(OverworldSurfaceRule.takesForeignGround("fts_geology"));
    }

    @Test
    void aNewWorldLaysThePacksGroundOnItsOwnBiomesOnly() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.FOREIGN_GROUND_OWN));
        assertEquals("own", OverworldSurfaceRule.chosen("everywhere", "own"));
        // No biome of the pack's own: nothing of the pack's rule is laid.
        assertEquals(null, OverworldSurfaceRule.chosen("everywhere", null));
    }

    @Test
    void anOlderWorldKeepsThePacksGroundEverywhere() {
        WorldgenRevision.setForTests(WorldgenRevision.SHARED_PIPES, new int[]{52, 60});
        assertFalse(WorldgenRevision.has(WorldgenRevision.FOREIGN_GROUND_OWN));
        assertEquals("everywhere", OverworldSurfaceRule.chosen("everywhere", "own"));
    }

    @Test
    void theNumbersHeldForOtherBranchesAreMissingInANewWorld() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        for (int n = 99; n <= 100; n++) assertFalse(WorldgenRevision.has(n), "number " + n);
        assertTrue(WorldgenRevision.has(WorldgenRevision.FALL_BREAKS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.ASH_BEDS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_LIPS));
    }
}
