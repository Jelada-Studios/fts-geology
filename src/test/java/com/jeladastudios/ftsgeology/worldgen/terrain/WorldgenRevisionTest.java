package com.jeladastudios.ftsgeology.worldgen.terrain;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A world's revision and the numbers held under it for changes still to come (round 218: 52 for the strata). */
class WorldgenRevisionTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void aNewWorldHasItsOwnChangesButNotTheHeldNumber() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SPRING_FORM));
        assertTrue(WorldgenRevision.has(WorldgenRevision.CRACK_FALLS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.BED_PROFILES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.LAKE_LIPS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.CRATER_DOMES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.BED_EASE));
        assertTrue(WorldgenRevision.has(WorldgenRevision.HOT_CRUST));
        assertTrue(WorldgenRevision.has(WorldgenRevision.CALDERA_CAVES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_BANKS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_REACHES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_HOLDS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_JOINS));
        assertFalse(WorldgenRevision.has(52));
        // 60 is held for the volcanoes kept off the rivers, still to come.
        assertFalse(WorldgenRevision.has(60));
    }

    @Test
    void aWorldMadeWhileTheDomesWereHeldNeverTakesThemUp() {
        // A world made at 63 by a jar that held 62 recorded it as missing.
        WorldgenRevision.setForTests(63, new int[]{52, 60, 62});
        assertTrue(WorldgenRevision.has(WorldgenRevision.LAKE_LIPS));
        assertFalse(WorldgenRevision.has(WorldgenRevision.CRATER_DOMES));
        assertFalse(WorldgenRevision.has(WorldgenRevision.RIVER_BANKS));
        assertFalse(WorldgenRevision.has(WorldgenRevision.RIVER_REACHES));
    }

    @Test
    void aWorldMadeWithTheBanksHasNotTheReaches() {
        // A world made at 92 keeps its rivers' widths and its banks' kerbs as they were laid.
        WorldgenRevision.setForTests(92, new int[]{52, 60});
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_BANKS));
        assertFalse(WorldgenRevision.has(WorldgenRevision.RIVER_REACHES));
    }

    @Test
    void aWorldMadeWithTheReachesHasNotTheHolds() {
        // A world made at 93 keeps its rivers held up as they were laid, through hollows and into lakes.
        WorldgenRevision.setForTests(93, new int[]{52, 60});
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_REACHES));
        assertFalse(WorldgenRevision.has(WorldgenRevision.RIVER_HOLDS));
    }

    @Test
    void aWorldMadeWithTheHoldsHasNotTheJoins() {
        // A world made at 94 keeps its lakes' second ways out and the banks round its junctions as they were laid.
        WorldgenRevision.setForTests(94, new int[]{52, 60});
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_HOLDS));
        assertFalse(WorldgenRevision.has(WorldgenRevision.RIVER_JOINS));
        WorldgenRevision.setForTests(63, new int[]{52, 60, 62});
        assertFalse(WorldgenRevision.has(WorldgenRevision.RIVER_JOINS));
    }

    @Test
    void aWorldMadeAtNinetySevenHasNoAshBeds() {
        // The ash beds' own branch takes 101 and holds 98 to 100 for the others' changes.
        WorldgenRevision.setForTests(97, new int[]{52, 60});
        assertFalse(WorldgenRevision.has(WorldgenRevision.ASH_BEDS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_LIPS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.ASH_BEDS));
        for (int held = 98; held <= 100; held++) assertFalse(WorldgenRevision.has(held));
    }

    @Test
    void worldsMadeBeforeTheSeaChangesNeverTakeThemUp() {
        // Round 351 takes 103 and 104 over the ash beds' 101 and 102; 98 to 100 stay held for the other branches.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SEA_BIOMES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.SEA_STRUCTURES));
        for (int held = 98; held <= 100; held++) assertFalse(WorldgenRevision.has(held));
        for (int made = 101; made <= 102; made++) {
            WorldgenRevision.setForTests(made, new int[]{52, 60, 98, 99, 100});
            assertFalse(WorldgenRevision.has(WorldgenRevision.SEA_BIOMES));
            assertFalse(WorldgenRevision.has(WorldgenRevision.SEA_STRUCTURES));
            assertTrue(WorldgenRevision.has(WorldgenRevision.ASH_BEDS));
        }
    }

    @Test
    void worldsMadeBeforeTheModCaveBiomesNeverTakeThemUp() {
        // Round 352: Alex's Caves' biomes come with 105, a world made with 104 (the sea changes) stays without them.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES));
        WorldgenRevision.setForTests(WorldgenRevision.SEA_STRUCTURES, new int[]{52, 60, 98, 99, 100});
        assertFalse(WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.SEA_BIOMES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void anOlderWorldHasNoneOfThem() {
        WorldgenRevision.setForTests(51, new int[0]);
        assertFalse(WorldgenRevision.has(WorldgenRevision.SPRING_FORM));
        assertFalse(WorldgenRevision.has(52));
        assertTrue(WorldgenRevision.has(WorldgenRevision.CRACK_FALLS));
    }

    @Test
    void aWorldMadeWithTheChangeAtItsNumberHasIt() {
        // Once the strata come in under 52, a world made then records nothing missing.
        WorldgenRevision.setForTests(53, new int[0]);
        assertTrue(WorldgenRevision.has(52));
    }

    @Test
    void aCorruptOrHugeStampLoadsAndAsksTheOldWay() {
        // A revision of a billion made a table too big to hold; one under nought, a table of negative length.
        assertEquals(WorldgenRevision.CURRENT + 1, WorldgenRevision.tableOf(Integer.MAX_VALUE, new int[0]).length);
        assertEquals(1, WorldgenRevision.tableOf(-5, new int[0]).length);
        WorldgenRevision.setForTests(Integer.MAX_VALUE, new int[]{52, WorldgenRevision.CURRENT + 3});
        assertTrue(WorldgenRevision.has(WorldgenRevision.CRATER_LAKES));
        assertFalse(WorldgenRevision.has(52));
        // Numbers past this jar's: under the revision and not left out.
        assertTrue(WorldgenRevision.has(WorldgenRevision.CURRENT + 2));
        assertFalse(WorldgenRevision.has(WorldgenRevision.CURRENT + 3));
        assertFalse(WorldgenRevision.has(-1));
        WorldgenRevision.setForTests(-5, new int[0]);
        assertFalse(WorldgenRevision.has(WorldgenRevision.SPRING_FORM));
        assertFalse(WorldgenRevision.has(WorldgenRevision.CURRENT + 1));
    }

    @Test
    void theStampKeepsTheListAndOldStampsReadEmpty() {
        WorldgenRevision.Stamp s = new WorldgenRevision.Stamp();
        s.revision = 53;
        s.without = new int[]{52};
        CompoundTag tag = s.save(new CompoundTag());
        WorldgenRevision.Stamp back = WorldgenRevision.Stamp.load(tag);
        assertEquals(53, back.revision);
        assertArrayEquals(new int[]{52}, back.without);

        WorldgenRevision.Stamp old = new WorldgenRevision.Stamp();
        old.revision = 51;
        CompoundTag oldTag = old.save(new CompoundTag());
        assertFalse(oldTag.contains("without"));
        assertEquals(0, WorldgenRevision.Stamp.load(oldTag).without.length);
    }
}
