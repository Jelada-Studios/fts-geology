// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The lava steam's count (round 395): each puff counted for its life, the server's small time corrections waited out. */
class SteamCountTest {

    @Test
    void aPuffIsCountedForItsLife() {
        SteamCount c = new SteamCount();
        c.add(1000, 200);
        c.add(1010, 200);
        assertEquals(2, c.live(1199));
        assertEquals(1, c.live(1200));
        assertEquals(0, c.live(1210));
    }

    @Test
    void theServersCorrectionDoesNotClearIt() {
        SteamCount c = new SteamCount();
        c.add(1000, 200);
        assertEquals(1, c.live(1020));
        // Set back three ticks, and a puff born in them.
        assertEquals(1, c.live(1017));
        c.add(1017, 100);
        assertEquals(2, c.live(1019));
        assertEquals(1, c.live(1120));
        assertEquals(0, c.live(1200));
    }

    @Test
    void aRealJumpClearsIt() {
        SteamCount c = new SteamCount();
        c.add(5000, 200);
        assertEquals(0, c.live(5000 - SteamCount.BACK));
        c.add(4900, 200);
        assertEquals(0, c.live(4900 + SteamCount.RING));
    }
}
