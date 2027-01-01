// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a volcano erupts by its type and size, and what each style's numbers come to. */
class EruptionStyleTest {

    @Test
    void theStyleFollowsTheMountain() {
        assertEquals(EruptionStyle.HAWAIIAN, EruptionStyle.of(VolcanoType.SHIELD, 30, false));
        assertEquals(EruptionStyle.HAWAIIAN, EruptionStyle.of(VolcanoType.FISSURE, 10, false));
        assertEquals(EruptionStyle.STROMBOLIAN, EruptionStyle.of(VolcanoType.STRATOVOLCANO, EruptionStyle.VULCANIAN_FROM - 1, true));
        assertEquals(EruptionStyle.VULCANIAN, EruptionStyle.of(VolcanoType.STRATOVOLCANO, EruptionStyle.VULCANIAN_FROM, true));
        assertEquals(EruptionStyle.VULCANIAN, EruptionStyle.of(VolcanoType.CALDERA, 8, true));
        // A core saved before it kept its type: by its cone.
        assertEquals(EruptionStyle.VULCANIAN, EruptionStyle.of(null, 12, true));
        assertEquals(EruptionStyle.HAWAIIAN, EruptionStyle.of(null, 12, false));
    }

    @Test
    void aFountainPoursAndTheOthersBurst() {
        assertFalse(EruptionStyle.HAWAIIAN.bursts());
        assertTrue(EruptionStyle.STROMBOLIAN.bursts() && EruptionStyle.VULCANIAN.bursts());
        assertTrue(EruptionStyle.HAWAIIAN.lava > EruptionStyle.STROMBOLIAN.lava && EruptionStyle.STROMBOLIAN.lava > EruptionStyle.VULCANIAN.lava);
        assertTrue(EruptionStyle.HAWAIIAN.ash < EruptionStyle.STROMBOLIAN.ash && EruptionStyle.STROMBOLIAN.ash < EruptionStyle.VULCANIAN.ash);
        assertTrue(EruptionStyle.HAWAIIAN.fountain > EruptionStyle.STROMBOLIAN.fountain);
        // Only the stiff magma's column falls back down the mountain.
        assertTrue(EruptionStyle.VULCANIAN.flows);
        assertFalse(EruptionStyle.STROMBOLIAN.flows || EruptionStyle.HAWAIIAN.flows);
        // Near bombs often, far bombs seldom.
        assertTrue(EruptionStyle.STROMBOLIAN.burstMost < EruptionStyle.VULCANIAN.burstLeast);
        assertTrue(EruptionStyle.STROMBOLIAN.reach < 1 && EruptionStyle.VULCANIAN.reach > 1);
    }

    @Test
    void burstsComeInTheirOwnTimeAndThrowTheirOwnBombs() {
        RandomSource rng = RandomSource.create(7);
        for (EruptionStyle s : new EruptionStyle[]{EruptionStyle.STROMBOLIAN, EruptionStyle.VULCANIAN}) {
            for (int i = 0; i < 500; i++) {
                int t = s.nextBurst(rng), n = s.bombs(rng, EruptionStyle.BOMBS_WRITTEN_FOR);
                assertTrue(t >= s.burstLeast && t <= s.burstMost);
                assertTrue(n >= s.bombsLeast && n <= s.bombsMost);
            }
            // The setting scales them, and none at none.
            assertEquals(0, s.bombs(rng, 0));
            assertTrue(s.bombs(rng, 4 * EruptionStyle.BOMBS_WRITTEN_FOR) >= 4 * s.bombsLeast);
            assertTrue(s.bombs(rng, 1) >= 1);
        }
        assertEquals(0, EruptionStyle.HAWAIIAN.bombs(rng, 40));
    }

    @Test
    void aPacketsByteNamesItsStyle() {
        for (EruptionStyle s : EruptionStyle.values()) assertEquals(s, EruptionStyle.byId(s.ordinal()));
        assertEquals(EruptionStyle.VULCANIAN, EruptionStyle.byId(99));
        assertEquals(EruptionStyle.VULCANIAN, EruptionStyle.byId(-1));
    }
}
