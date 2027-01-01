// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When an island is born by itself: a birth that is due waits for its sea. */
class BirthClockTest {

    @Test
    void dueStaysDueUntilBorn() {
        BirthClock c = new BirthClock();
        assertFalse(c.beat(0.1, 0.1));
        assertTrue(c.beat(0.1, 0.05));
        for (int i = 0; i < 40; i++) assertTrue(c.beat(0.1, 0.9));
        assertEquals(2.0, c.days(), 1e-9);
        c.born();
        assertFalse(c.due());
        assertFalse(c.beat(0.1, 0.9));
        assertEquals(0.0, c.days());
    }

    @Test
    void anOrdinarySeaAfterTheDaysSet() {
        BirthClock c = new BirthClock();
        assertFalse(c.ordinary(10));
        c.beat(1, 0);
        for (int i = 0; i < 199; i++) c.beat(1, 0);
        assertFalse(c.ordinary(10));
        c.beat(1, 0);
        assertTrue(c.ordinary(10));
        assertFalse(c.ordinary(0), "0: never");
    }

    @Test
    void triesComeRarerWhereNoneIsFound() {
        BirthClock c = new BirthClock();
        c.beat(1, 0);
        int tries = 0;
        for (int i = 0; i < 80; i++) {
            if (!c.tries(100, 100)) continue;
            tries++;
            c.missed();
        }
        assertTrue(tries >= 10 && tries <= 13, "" + tries);
        // Someone who has gone on is looked round at once.
        c.tries(100, 100);
        c.missed();
        assertFalse(c.tries(200, 100));
        assertTrue(c.tries(700, 100));
    }

    @Test
    void savedWithTheWorld() {
        BirthClock c = new BirthClock(), d = new BirthClock(), e = new BirthClock();
        CompoundTag none = new CompoundTag(), tag = new CompoundTag();
        c.save(none);
        assertTrue(none.isEmpty());
        for (int i = 0; i < 21; i++) c.beat(1, 0);
        c.save(tag);
        d.load(tag);
        assertTrue(d.due());
        assertEquals(1.0, d.days(), 1e-9);
        e.load(none);
        assertFalse(e.due());
    }

    @Test
    void oneBirthInTheDaysSetWhereTheSeaIsNear() {
        Random r = new Random(3);
        BirthClock c = new BirthClock();
        double odds = IslandSetting.odds(BirthClock.BEAT, 30);
        int births = 0;
        for (int i = 0; i < 600 * 300; i++) {
            if (!c.beat(odds, r.nextDouble())) continue;
            births++;
            c.born();
        }
        assertEquals(300, births, 55);
    }

    @Test
    void ordinarySeaIsWeighedOnlyWhereAllowed() {
        IslandSetting.Reading arc = new IslandSetting.Reading(IslandSetting.Kind.ARC, 0.5);
        assertEquals(arc, IslandSetting.orOrdinary(arc, true));
        assertEquals(IslandSetting.Reading.NONE, IslandSetting.orOrdinary(IslandSetting.Reading.NONE, false));
        IslandSetting.Reading plain = IslandSetting.orOrdinary(IslandSetting.Reading.NONE, true);
        assertEquals(IslandSetting.Kind.ORDINARY, plain.kind());
        assertTrue(plain.weight() > 0 && plain.weight() < IslandSetting.LEAST);
    }
}
