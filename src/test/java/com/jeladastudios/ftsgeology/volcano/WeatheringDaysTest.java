// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.volcano.lava.WeatherRule;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The days of set lava flows: time set back moves them along, and none is forgotten before its last stage. */
class WeatheringDaysTest {

    private static LavaWeathering.Store store(long setDay, long passed) {
        LavaWeathering.Store s = new LavaWeathering.Store();
        LavaWeathering.Flow f = new LavaWeathering.Flow();
        f.setDay = setDay;
        f.passed.put(7L, passed);
        s.flows.add(f);
        return s;
    }

    @Test
    void timeSetBackKeepsAFlowsAge() {
        LavaWeathering.Store s = store(295, 300);
        assertFalse(s.follow(300));
        assertTrue(s.follow(0));
        assertEquals(-5, s.flows.get(0).setDay);
        assertEquals(0, s.flows.get(0).passed.get(7L));
        assertFalse(s.follow(1));
        assertEquals(-5, s.flows.get(0).setDay);
    }

    @Test
    void anOldStoreStoppedByItGoesOn() {
        CompoundTag tag = store(295, 300).save(new CompoundTag());
        assertFalse(tag.contains("LastDay"));
        LavaWeathering.Store s = LavaWeathering.Store.load(tag);
        assertTrue(s.follow(12));
        assertEquals(7, s.flows.get(0).setDay);
        assertEquals(12, s.flows.get(0).passed.get(7L));
    }

    @Test
    void slowStagesAreWaitedFor() {
        WeatherRule.Stages slow = new WeatherRule.Stages(100, 200, 20);
        assertFalse(WeatherRule.forgotten(81, slow));
        assertFalse(WeatherRule.forgotten(260, slow));
        assertTrue(WeatherRule.forgotten(261, slow));
        assertTrue(WeatherRule.forgotten(81, new WeatherRule.Stages(3, 8, 20)));
    }
}
