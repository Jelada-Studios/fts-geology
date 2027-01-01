// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.volcano.lava.GreenRule;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The record of the ground ordinary eruptions scorched: kept over a save, and forgotten column by column. */
class ScorchedLandTest {

    private static final long KEY = CalderaAftermath.key(-7, 12);

    @Test
    void aScorchedColumnIsKeptUntilItsPlantsHaveCome() {
        ScorchedLand.Store s = new ScorchedLand.Store();
        int a = ScorchedLand.column(-100, 200), b = ScorchedLand.column(-97, 207);
        s.note(KEY, a, 500);
        s.note(KEY, b, 900);
        ScorchedLand.Store t = ScorchedLand.Store.load(s.save(new CompoundTag()));
        long[] l = t.lands.get(KEY);
        assertEquals(900, l[0], "the clock runs from the last column scorched");
        assertTrue(ScorchedLand.Store.has(l, a) && ScorchedLand.Store.has(l, b));
        t.stands(KEY, a);
        assertFalse(ScorchedLand.Store.has(l, a));
        assertTrue(ScorchedLand.Store.has(l, 256 + a), "green, its plants to come");
        t.done(KEY, a);
        assertTrue(t.lands.containsKey(KEY));
        t.done(KEY, b);
        assertTrue(t.lands.isEmpty(), "nothing is kept of a chunk that is green again");
    }

    @Test
    void aColumnScorchedAgainIsBareAgain() {
        ScorchedLand.Store s = new ScorchedLand.Store();
        s.note(KEY, 77, 10);
        s.stands(KEY, 77);
        s.note(KEY, 77, 4000);
        long[] l = s.lands.get(KEY);
        assertTrue(ScorchedLand.Store.has(l, 77) && !ScorchedLand.Store.has(l, 256 + 77));
        assertEquals(4000, l[0]);
    }

    @Test
    void theStripBesideAFlowGreensWithinTheClock() {
        int half = 0, all = 0;
        for (int x = 0; x < 200; x++) {
            for (int z = 0; z < 200; z++) {
                double due = GreenRule.due(12345L, x, z, new GreenRule.Land(2, 0, 0, 0.3, 1));
                if (due <= 1) half++;
                assertTrue(due <= GreenRule.LAST);
                all++;
            }
        }
        assertTrue(half > all / 2, "most of it by the days to half: " + half + " of " + all);
    }
}
