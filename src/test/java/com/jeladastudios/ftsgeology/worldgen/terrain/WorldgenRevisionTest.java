// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
        // The ash beds' own branch takes 101 and holds 98 to 100 for the others' changes (98 since taken by the falls).
        WorldgenRevision.setForTests(97, new int[]{52, 60});
        assertFalse(WorldgenRevision.has(WorldgenRevision.ASH_BEDS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.RIVER_LIPS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.ASH_BEDS));
        for (int held = 99; held <= 100; held++) assertFalse(WorldgenRevision.has(held));
    }

    @Test
    void worldsMadeBeforeTheSeaChangesNeverTakeThemUp() {
        // Round 351 takes 103 and 104 over the ash beds' 101 and 102; 99 and 100 stay held for the other branches.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SEA_BIOMES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.SEA_STRUCTURES));
        for (int held = 99; held <= 100; held++) assertFalse(WorldgenRevision.has(held));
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
    void worldsMadeBeforeTheSurfaceSlabsNeverTakeThemUp() {
        // Round 367: the slopes' half steps come with 106; a world made with 105 keeps its whole-block slopes.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SURFACE_SLABS));
        WorldgenRevision.setForTests(WorldgenRevision.MOD_CAVE_BIOMES, new int[]{52, 60, 98, 99, 100});
        assertFalse(WorldgenRevision.has(WorldgenRevision.SURFACE_SLABS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void worldsMadeAt105NeverTakeUpTheLoneMassifs() {
        // Round 385: the lone massifs come with 112; a world made now has 106 to 111 with them.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.LONE_MASSIFS));
        for (int made = 106; made <= 111; made++) assertTrue(WorldgenRevision.has(made));
        WorldgenRevision.setForTests(WorldgenRevision.MOD_CAVE_BIOMES, new int[]{52, 60, 99, 100});
        assertFalse(WorldgenRevision.has(WorldgenRevision.LONE_MASSIFS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void worldsMadeBeforeTheRockContactsKeepTheirPods() {
        // Round 400: the rock contacts come with 114; a world made with 105 keeps its pods.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.ROCK_CONTACTS));
        WorldgenRevision.setForTests(WorldgenRevision.MOD_CAVE_BIOMES, new int[]{52, 60, 99, 100});
        assertFalse(WorldgenRevision.has(WorldgenRevision.ROCK_CONTACTS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void worldsMadeBeforeTheShoreBandsNeverTakeThemUp() {
        // Round 400: beaches by the water come with 115; a world made with 105 keeps its shores.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SHORE_BANDS));
        WorldgenRevision.setForTests(WorldgenRevision.MOD_CAVE_BIOMES, new int[]{52, 60, 99, 100});
        assertFalse(WorldgenRevision.has(WorldgenRevision.SHORE_BANDS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void worldsMadeBeforeTheWideBeachesNeverTakeThemUp() {
        // Round 405: the quiet coasts' wide beaches come with 116; a world made with 115 keeps its shores.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.WIDE_BEACHES));
        WorldgenRevision.setForTests(WorldgenRevision.SHORE_BANDS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.WIDE_BEACHES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.SHORE_BANDS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void worldsMadeBeforeTheNecksNeverTakeThemUp() {
        // Round 378: the volcanic necks and dikes come with 109; a world made with 105 (or with 106 to 108)
        // keeps its plains bare.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.DIKES));
        assertTrue(WorldgenRevision.has(106));
        assertTrue(WorldgenRevision.has(108));
        WorldgenRevision.setForTests(WorldgenRevision.MOD_CAVE_BIOMES, new int[]{52, 60, 98, 99, 100});
        assertFalse(WorldgenRevision.has(WorldgenRevision.DIKES));
        WorldgenRevision.setForTests(108, new int[]{52, 60, 98, 99, 100});
        assertFalse(WorldgenRevision.has(WorldgenRevision.DIKES));
        assertTrue(WorldgenRevision.has(108));
    }

    @Test
    void aNewWorldHasEveryNumberButTheHeldOnes() {
        // The combined branches: 106 to 119 and 121 to 141 all with a new world, only 52, 60, 99, 100 and
        // 120 held.
        assertEquals(141, WorldgenRevision.CURRENT);
        assertArrayEquals(new int[]{52, 60, 99, 100, 120}, WorldgenRevision.ABSENT);
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        for (int n = 92; n <= WorldgenRevision.CURRENT; n++) {
            assertEquals(n != 99 && n != 100 && n != 120, WorldgenRevision.has(n), "revision " + n);
        }
    }

    @Test
    void aWorldOfTheLastTestJarKeepsItsFrozenRivers() {
        // Round 454: 140 went out to the testers, so what a river's snow is asked of comes with 141.
        WorldgenRevision.setForTests(WorldgenRevision.SNOWED_BANKS);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SNOWED_BANKS));
        assertFalse(WorldgenRevision.has(WorldgenRevision.SITED_RIVERS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SITED_RIVERS));
    }

    @Test
    void worldsMadeBeforeTheOxbowsKeepTheirMeadows() {
        // Round 440: the bends left behind by the rivers come with 138.
        WorldgenRevision.setForTests(WorldgenRevision.VOLCANO_SKIRTS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.OXBOWS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.OXBOWS));
    }

    @Test
    void worldsMadeBeforeTheBigTreesGetNone() {
        // Round 410: the big trees grow from 122 on, in new land of new worlds only.
        WorldgenRevision.setForTests(118);
        assertFalse(WorldgenRevision.has(WorldgenRevision.BIG_TREES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.BIG_TREES));
    }

    @Test
    void worldsMadeBeforeTheForestFloorKeepTheirBareWoods() {
        // Round 422: the woods' floor comes with 129.
        WorldgenRevision.setForTests(WorldgenRevision.OWNER_420);
        assertFalse(WorldgenRevision.has(WorldgenRevision.FOREST_FLOOR));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.FOREST_FLOOR));
    }

    @Test
    void worldsMadeBeforeTheThermalFieldsKeepTheirBasins() {
        // Round 423: the separate geothermal fields come with 130.
        WorldgenRevision.setForTests(WorldgenRevision.FOREST_FLOOR);
        assertFalse(WorldgenRevision.has(WorldgenRevision.THERMAL_FIELDS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.THERMAL_FIELDS));
    }

    @Test
    void worldsMadeBeforeTheCreekMouthsKeepTheirPools() {
        // Round 427: the creeks come into their lakes at the lake's water from 131 on.
        WorldgenRevision.setForTests(WorldgenRevision.THERMAL_FIELDS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.CREEK_MOUTHS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.CREEK_MOUTHS));
    }

    @Test
    void worldsMadeBeforeTheCraterStepsKeepTheirRing() {
        // Round 427: the half steps up to a sleeping shield's crater come with 132.
        WorldgenRevision.setForTests(WorldgenRevision.THERMAL_FIELDS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.CRATER_STEPS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.CRATER_STEPS));
    }

    @Test
    void worldsMadeBeforeTheSmoothFlanksKeepTheirLines() {
        // Round 428: a flank on the ground's own height, and a shield's summit as broad as its lake, come with 133.
        WorldgenRevision.setForTests(WorldgenRevision.CRATER_STEPS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS));
    }

    @Test
    void worldsMadeBeforeTheWideMouthsKeepTheirWalls() {
        // Round 428: the wider rivers come into their lakes at the lake's water from 134 on.
        WorldgenRevision.setForTests(WorldgenRevision.CRATER_STEPS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.WIDE_MOUTHS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.WIDE_MOUTHS));
    }

    @Test
    void worldsMadeBeforeTheStructureStepsKeepTheirVillagesWhole() {
        // Round 430: the half steps come into the structures' chunks with 135.
        WorldgenRevision.setForTests(WorldgenRevision.WIDE_MOUTHS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.STRUCTURE_STEPS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.STRUCTURE_STEPS));
    }

    @Test
    void worldsMadeBeforeTheWildPlantsKeepTheirBarePlains() {
        // Round 434: the plants of the rivers, the banks and the plains come with 136.
        WorldgenRevision.setForTests(WorldgenRevision.STRUCTURE_STEPS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.WILD_PLANTS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.WILD_PLANTS));
    }

    @Test
    void worldsMadeBeforeTheSandRoofsKeepTheirPits() {
        // Round 406: the caves keep under a desert's sand from 117 on.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.SAND_ROOFS));
        WorldgenRevision.setForTests(WorldgenRevision.WIDE_BEACHES);
        assertFalse(WorldgenRevision.has(WorldgenRevision.SAND_ROOFS));
        assertTrue(WorldgenRevision.has(WorldgenRevision.WIDE_BEACHES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void worldsMadeBeforeTheDunesNeverTakeThemUp() {
        // Round 406: the deserts' sand seas come with 118.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.DESERT_DUNES));
        WorldgenRevision.setForTests(WorldgenRevision.SAND_ROOFS);
        assertFalse(WorldgenRevision.has(WorldgenRevision.DESERT_DUNES));
        assertTrue(WorldgenRevision.has(WorldgenRevision.SAND_ROOFS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void worldsMadeBeforeTheOwnClimateNeverTakeItUp() {
        // Round 406: the relief world's own climate comes with 119.
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.OWN_CLIMATE));
        assertFalse(WorldgenRevision.has(120));
        WorldgenRevision.setForTests(WorldgenRevision.DESERT_DUNES);
        assertTrue(WorldgenRevision.has(WorldgenRevision.DESERT_DUNES));
        assertFalse(WorldgenRevision.has(WorldgenRevision.OWN_CLIMATE));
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

    @Test
    void aWorldMadeWithAHeldNumberIsNoticed() {
        // Made now: every held number is listed as missing, nothing to warn of.
        assertEquals(0, WorldgenRevision.heldButMadeWith(WorldgenRevision.CURRENT, WorldgenRevision.ABSENT).length);
        // An old world, made before any held number: nothing either.
        assertEquals(0, WorldgenRevision.heldButMadeWith(51, new int[0]).length);
        // A development world at 101 that had 98 to 100 but not 52 or 60; 98 is the falls now.
        assertArrayEquals(new int[]{99, 100}, WorldgenRevision.heldButMadeWith(101, new int[]{52, 60}));
        // A world at 59 made without 52: nothing held under 59 that it had.
        assertEquals(0, WorldgenRevision.heldButMadeWith(59, new int[]{52}).length);
        // At 61 without 52: 60 was made with, and this jar lacks it.
        assertArrayEquals(new int[]{60}, WorldgenRevision.heldButMadeWith(61, new int[]{52}));
    }

    @Test
    void worldsMadeWhileNinetyEightWasHeldNeverTakeTheFalls() {
        // Worlds made at 101 to 105 recorded 98 as missing; a world at 97 or older is under it; a new world has it.
        for (int made = 101; made <= 105; made++) {
            WorldgenRevision.setForTests(made, new int[]{52, 60, 98, 99, 100});
            assertFalse(WorldgenRevision.has(WorldgenRevision.FALL_BREAKS), "made at " + made);
        }
        WorldgenRevision.setForTests(97, new int[]{52, 60});
        assertFalse(WorldgenRevision.has(WorldgenRevision.FALL_BREAKS));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.FALL_BREAKS));
    }
}
