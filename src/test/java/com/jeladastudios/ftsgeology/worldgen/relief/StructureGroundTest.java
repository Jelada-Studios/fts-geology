// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The ground fitted to the structures standing on it (STRUCTURE_GROUND): the shape alone, no world. */
class StructureGroundTest {

    private static StructureGround.Pad house(int x, int z, int level) {
        return new StructureGround.Pad(x, z, x + 9, z + 9, level, false);
    }

    @Test
    void theGroundUnderAHouseOnASlopeIsItsFloor() {
        StructureGround s = new StructureGround(List.of(house(0, 0, 80)));
        for (int x = -1; x <= 10; x++) {
            for (int z = -1; z <= 10; z++) assertEquals(80, (int) Math.floor(s.shape(x, z, 74.5 + x)), "at " + x + " " + z);
        }
    }

    @Test
    void theGroundRunsOutIntoTheHillsideWithoutAStepAtTheEnd() {
        StructureGround s = new StructureGround(List.of(house(0, 0, 80)));
        double last = s.shape(-1, 5, 73);
        for (int x = -2; x >= -20; x--) {
            double v = s.shape(x, 5, 74 + x * 0.5);
            assertTrue(v <= last + 1e-9, "goes down away from the house at " + x);
            last = v;
            if (x <= -StructureGround.REACH) assertEquals(74 + x * 0.5, v);
        }
        // Ground within the slope the house allows is left as it is.
        assertEquals(81.4, s.shape(16, 5, 81.4));
    }

    @Test
    void twoHousesKeepTheirOwnFloors() {
        StructureGround s = new StructureGround(List.of(house(0, 0, 80), house(13, 0, 88)));
        for (int x = 0; x <= 9; x++) assertEquals(80, (int) Math.floor(s.shape(x, 5, 84)));
        for (int x = 13; x <= 22; x++) assertEquals(88, (int) Math.floor(s.shape(x, 5, 84)));
        double gap = s.shape(11, 5, 84);
        assertTrue(gap >= 80 && gap <= 89, "between: " + gap);
        // The order the pieces are read in does not matter.
        StructureGround r = new StructureGround(List.of(house(13, 0, 88), house(0, 0, 80)));
        for (int x = -15; x < 40; x++) assertEquals(s.shape(x, 3, 84), r.shape(x, 3, 84));
    }

    @Test
    void noPillarIsRaisedUnderATowerInTheAir() {
        StructureGround s = new StructureGround(List.of(house(0, 0, 160)));
        assertEquals(80, s.shape(5, 5, 80));
        assertTrue(s.shape(5, 5, 142) >= 160);
        double before = s.shape(5, 5, 80);
        for (double g = 80; g < 160; g += 0.5) {
            double v = s.shape(5, 5, g);
            assertTrue(v >= g && Math.abs(v - before) < 3, "no jump at " + g);
            before = v;
        }
    }

    @Test
    void aBuriedPieceOnlyHasGroundDrawnOverIt() {
        StructureGround s = new StructureGround(List.of(new StructureGround.Pad(0, 0, 9, 9, 70, true)));
        assertEquals(70, (int) Math.floor(s.shape(5, 5, 66)));
        assertEquals(90, s.shape(5, 5, 90));
    }

    @Test
    void whatIsGivenGrowsAllTheWayOut() {
        double last = 0;
        for (double e = 0; e <= 12; e += 0.1) {
            double a = StructureGround.give(e);
            assertTrue(a >= last);
            last = a;
        }
        assertTrue(StructureGround.give(11.2) > 1000);
    }

    @Test
    void aHallOpensOverItsFloorAndNotUnderIt() {
        assertTrue(0.8 * StructureGround.open(0, 0, 0, 0) > 0.3);
        assertTrue(0.8 * StructureGround.open(0, 0, 0, 12) > 0.3);
        assertTrue(StructureGround.open(0, 0, 0, -1) < 0);
        assertTrue(0.8 * StructureGround.open(7, 0, 0, 5) < 0.05);
    }

    private static StructureGround.Stood stood(int x0, int y0, int z0, int x1, int y1, int z1, double ground) {
        return new StructureGround.Stood(x0, y0, z0, x1, y1, z1, y0 + 1, ground, ground + 1);
    }

    @Test
    void anUpperStoreyAndACellarLeaveTheGroundToTheHouse() {
        StructureGround.Stood house = stood(0, 70, 0, 9, 75, 9, 70.5), upper = stood(1, 76, 1, 8, 80, 8, 70.5),
                cellar = stood(0, 66, 0, 9, 69, 9, 70.5), beside = stood(12, 74, 0, 20, 79, 9, 73.5);
        assertTrue(upper.grounded() && cellar.grounded());
        assertTrue(upper.yieldsTo(house) && cellar.yieldsTo(house));
        assertFalse(house.yieldsTo(upper) || house.yieldsTo(cellar));
        // The next house up the slope stands on its own ground.
        assertFalse(beside.yieldsTo(house) || house.yieldsTo(beside));
        // Something small in a house does not take the ground from it.
        assertFalse(house.yieldsTo(stood(4, 69, 4, 4, 72, 4, 70.5)));
    }

    @Test
    void aWalkBetweenTwoTowersAsksForNoGround() {
        assertFalse(stood(0, 90, 0, 9, 95, 3, 70.5).grounded());
        // A house with its door on the hill and its back in the air does.
        assertTrue(new StructureGround.Stood(0, 80, 0, 9, 88, 9, 81, 66, 80).grounded());
        // Sunk rooms do not.
        assertFalse(stood(0, 60, 0, 9, 65, 9, 80).grounded());
    }
}
