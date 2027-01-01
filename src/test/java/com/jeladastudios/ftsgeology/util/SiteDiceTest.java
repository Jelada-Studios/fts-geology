// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A site's dice: the same rolls for the same place, whatever was thrown before (round 179). */
class SiteDiceTest {

    @Test
    void sameSiteSameRolls() {
        RandomSource a = SiteDice.seeded(12345L, 100, -200, 0x5CA1D1CEL);
        RandomSource b = SiteDice.seeded(12345L, 100, -200, 0x5CA1D1CEL);
        for (int i = 0; i < 50; i++) assertEquals(a.nextLong(), b.nextLong());
    }

    @Test
    void anotherSiteOtherRolls() {
        assertNotEquals(SiteDice.seeded(12345L, 100, -200, 1L).nextLong(), SiteDice.seeded(12345L, 101, -200, 1L).nextLong());
        assertNotEquals(SiteDice.seeded(12345L, 100, -200, 1L).nextLong(), SiteDice.seeded(12346L, 100, -200, 1L).nextLong());
    }

    @Test
    void heldDiceNestAndComeBack() {
        RandomSource outer = RandomSource.create(1L), inner = RandomSource.create(2L);
        RandomSource none = SiteDice.hold(outer);
        RandomSource before = SiteDice.hold(inner);
        assertSame(outer, before);
        SiteDice.release(before);
        RandomSource top = SiteDice.hold(RandomSource.create(3L));
        assertSame(outer, top);
        SiteDice.release(top);
        SiteDice.release(none);
    }
}
