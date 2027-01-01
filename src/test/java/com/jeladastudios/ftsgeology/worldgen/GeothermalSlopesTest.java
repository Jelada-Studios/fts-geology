// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A geothermal basin's slopes (HOT_SLOPES): their palette and the trunks left among the deposit. */
class GeothermalSlopesTest {

    private static byte[] chunk(byte fill) {
        byte[] s = new byte[256];
        java.util.Arrays.fill(s, fill);
        return s;
    }

    @Test
    void aTrunkInTheMiddleOfTheDepositIsSurrounded() {
        byte[] s = chunk(GeothermalBasin.LAID_HERE);
        s[8 * 16 + 8] = GeothermalBasin.OPEN;
        assertTrue(GeothermalBasin.surrounded(s, 8, 8));
    }

    @Test
    void aTrunkOnGrassOutsideTheBasinIsNot() {
        byte[] s = chunk(GeothermalBasin.OUTSIDE);
        s[8 * 16 + 8] = GeothermalBasin.OPEN;
        assertFalse(GeothermalBasin.surrounded(s, 8, 8));
    }

    @Test
    void aStripThreeWideAcrossTheDepositIsSurrounded() {
        // The band the floor rule left: three columns of grass between laid ground on both sides.
        byte[] s = chunk(GeothermalBasin.LAID_HERE);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 7; dz <= 9; dz++) s[dx * 16 + dz] = GeothermalBasin.OPEN;
        }
        assertTrue(GeothermalBasin.surrounded(s, 8, 8));
        assertTrue(GeothermalBasin.surrounded(s, 0, 7));
    }

    @Test
    void theRimWhereTheDepositEndsKeepsItsTrees() {
        // Laid only on one side, two columns off: five of the 24 round it.
        byte[] s = chunk(GeothermalBasin.OUTSIDE);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz <= 5; dz++) s[dx * 16 + dz] = GeothermalBasin.LAID_HERE;
        }
        s[8 * 16 + 7] = GeothermalBasin.OPEN;
        assertFalse(GeothermalBasin.surrounded(s, 8, 7));
    }

    @Test
    void aCornerIsJudgedByTheSideItHas() {
        byte[] s = chunk(GeothermalBasin.OUTSIDE);
        s[0] = GeothermalBasin.OPEN;
        // Of its eight columns in the chunk, three laid: three in eight.
        s[1] = s[16] = s[32] = GeothermalBasin.LAID_HERE;
        assertTrue(GeothermalBasin.surrounded(s, 0, 0));
        s[32] = GeothermalBasin.OPEN;
        assertFalse(GeothermalBasin.surrounded(s, 0, 0));
    }

    @Test
    void theSlopePalette() {
        int[] count = new int[3];
        for (int roll = 0; roll < 10; roll++) count[GeothermalBasin.slopeKind(roll, false, false)]++;
        assertEquals(4, count[GeothermalBasin.CRUST]);
        assertEquals(3, count[GeothermalBasin.DIRT]);
        assertEquals(3, count[GeothermalBasin.GRAVEL]);
        for (int roll = 0; roll < 10; roll++) {
            // A trunk's foot is always crust, which kills its tree; a caldera's bare floor has no dirt.
            assertEquals(GeothermalBasin.CRUST, GeothermalBasin.slopeKind(roll, false, true));
            assertTrue(GeothermalBasin.slopeKind(roll, true, false) != GeothermalBasin.DIRT);
        }
    }

    @Test
    void onlyWorldsMadeWithItHaveTheSlopes() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.HOT_SLOPES));
        for (int made = 106; made <= 110; made++) assertTrue(WorldgenRevision.has(made));
        WorldgenRevision.setForTests(WorldgenRevision.MOD_CAVE_BIOMES);
        assertFalse(WorldgenRevision.has(WorldgenRevision.HOT_SLOPES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }
}
