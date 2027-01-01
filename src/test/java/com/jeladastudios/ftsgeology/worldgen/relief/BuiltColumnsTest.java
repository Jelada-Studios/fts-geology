// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The columns by a structure that get no half step (STRUCTURE_STEPS): the boxes and the streets alone, no world. */
class BuiltColumnsTest {

    @BeforeAll
    static void blocks() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void aHouseHasItsBoxAndTheMarginAndNoMore() {
        BuiltColumns c = new BuiltColumns(32, -16);
        c.add(36, -12, 40, -9, BuiltColumns.MARGIN);
        for (int x = 32; x < 48; x++) {
            for (int z = -16; z < 0; z++) {
                assertEquals(x >= 34 && x <= 42 && z >= -14 && z <= -7, c.at(x, z), "at " + x + " " + z);
            }
        }
        assertEquals(9 * 8, c.count());
    }

    @Test
    void aBoxOverTheChunksEdgeIsLeftOutOnBothSides() {
        // A house ending on the west chunk's last column: its margin goes on into the next chunk.
        BuiltColumns west = new BuiltColumns(0, 0), east = new BuiltColumns(16, 0);
        west.add(10, 4, 15, 9, 2);
        east.add(10, 4, 15, 9, 2);
        assertTrue(west.at(15, 2) && west.at(15, 11) && !west.at(7, 5));
        assertTrue(east.at(16, 5) && east.at(17, 11) && !east.at(18, 5) && !east.at(16, 12));
    }

    @Test
    void aBoxOfAnotherChunkMarksNothing() {
        BuiltColumns c = new BuiltColumns(0, 0);
        c.add(18, 0, 30, 15, 2);
        assertEquals(0, c.count());
        c.add(17, 0, 30, 15, 2);
        assertTrue(c.at(15, 0));
    }

    @Test
    void twoPiecesAreCountedOnce() {
        BuiltColumns c = new BuiltColumns(0, 0);
        c.add(2, 2, 5, 5, 0);
        c.add(4, 4, 7, 7, 0);
        assertEquals(16 + 16 - 4, c.count());
    }

    @Test
    void aStreetIsItsPathTurnedAsThePieceIs() {
        // A path along the template's x axis at z 6, the piece turned a quarter: x goes to z and z to minus x.
        BuiltColumns c = new BuiltColumns(0, 0);
        for (int i = 0; i < 16; i++) c.paved(new BlockPos(i, 0, 6), new BlockPos(14, 70, 0), Rotation.CLOCKWISE_90);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) assertEquals(Math.abs(x - 8) <= BuiltColumns.BESIDE_STREET, c.at(x, z), "at " + x + " " + z);
        }
    }

    @Test
    void theSnowComesUpToItsDepthAwayFromAStreet() {
        // The street's own margin ends at x 1; the second one lies over the chunk's edge and counts as well.
        BuiltColumns c = new BuiltColumns(0, 0);
        c.add(0, 0, 0, 15, 1);
        c.add(17, 0, 18, 15, 0);
        int[] most = new int[16];
        for (int x = 0; x < 16; x++) most[x] = c.layersAt(x, 8);
        assertArrayEquals(new int[]{1, 1, 3, 5, 7, 8, 8, 8, 8, 8, 8, 8, 8, 8, 7, 5}, most);
        assertEquals(32, c.count());
    }

    @Test
    void airAndTheJointsOfAPieceAreNotBuilt() {
        assertFalse(BuiltColumns.lays(Blocks.AIR));
        assertFalse(BuiltColumns.lays(Blocks.JIGSAW));
        assertFalse(BuiltColumns.lays(Blocks.STRUCTURE_VOID));
        assertTrue(BuiltColumns.lays(Blocks.DIRT_PATH));
        assertTrue(BuiltColumns.lays(Blocks.WATER));
    }
}
