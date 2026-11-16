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
