// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The drops of a lava fountain (rounds 385 and 407): small near by, readable far off, falling back to the vent. */
class LavaDropletsTest {

    @Test
    void dropsAreSmallNearBy() {
        for (float share : new float[]{0f, 0.5f, 0.999f}) {
            float b = LavaDroplets.base(0.5f, share);
            assertTrue(b >= 0.05f && b <= 0.12f, "base " + b);
            assertEquals(b, LavaDroplets.size(b, 0), 1e-6);
        }
        assertEquals(LavaDroplets.CLOT, LavaDroplets.base(0.01f, 0.5f), 1e-6);
    }

    @Test
    void dropsGrowGentlyWithDistance() {
        float b = 0.08f;
        assertTrue(LavaDroplets.size(b, 50) > LavaDroplets.size(b, 10));
        assertEquals(b + (float) LavaDroplets.MOST_GROWTH, LavaDroplets.size(b, 500), 1e-6);
        assertEquals(b, LavaDroplets.size(b, -3), 1e-6);
        // Smaller on the screen the farther, all the same: never back to big squares.
        assertTrue(LavaDroplets.size(b, 150) / 150 < LavaDroplets.size(b, 40) / 40);
        assertTrue(LavaDroplets.size(b, 40) < 0.25f);
    }

    @Test
    void aDropLivesAboutItsFlight() {
        int life = LavaDroplets.lifetime(FountainJets.speed(10));
        assertTrue(life > 40 && life < 60, "life " + life);
        assertEquals(LavaDroplets.SHORTEST, LavaDroplets.lifetime(0.01));
        // The highest throw has the time to come all the way down.
        assertTrue(LavaDroplets.lifetime(FountainJets.FASTEST) < LavaDroplets.LONGEST);
        assertEquals(LavaDroplets.LONGEST, LavaDroplets.lifetime(5));
    }

    @Test
    void aFountainsDropsStayUnderTheCap() {
        assertTrue(LavaDroplets.perTick(12) > LavaDroplets.perTick(3));
        // The highest fountain, its drops thrown to three quarters of its height on the whole.
        assertTrue(LavaDroplets.perTick(1000) * LavaDroplets.lifetime(FountainJets.speed(25)) <= LavaDroplets.MOST_ALIVE);
        assertTrue(LavaDroplets.sideSpread(1.0) > LavaDroplets.sideSpread(0.3));
    }

    @Test
    void aFastDropIsAStreakAndASlowOneRound() {
        assertEquals(0.1, LavaDroplets.streak(0.1, 0), 1e-9);
        assertTrue(LavaDroplets.streak(0.1, 1.5) > 0.3 && LavaDroplets.streak(0.1, 9) <= 0.33);
        assertTrue(LavaDroplets.swell(0) > LavaDroplets.swell(0.3f) && LavaDroplets.swell(0.3f) > LavaDroplets.swell(1));
    }

    @Test
    void aDropGoesFromYellowThroughRedToDark() {
        assertTrue(LavaDroplets.colour(0f, 1) > 0.8f);
        for (int c = 0; c < 3; c++) {
            float was = 2f;
            for (float t = 0; t <= 1.2f; t += 0.05f) {
                float now = LavaDroplets.colour(t, c);
                assertTrue(now <= was + 1e-6f && now >= 0 && now <= 1, "channel " + c + " at " + t);
                was = now;
            }
        }
        assertTrue(LavaDroplets.colour(1f, 0) < 0.4f && LavaDroplets.colour(1f, 1) < 0.1f);
        // Red, not yellow, as it turns over.
        assertTrue(LavaDroplets.colour(0.5f, 0) > 2 * LavaDroplets.colour(0.5f, 1));
    }
}
