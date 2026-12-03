package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OvercastTest {

    @Test void aFairSkyIsLeftAlone() {
        for (float cover : new float[]{0f, 0.04f, CloudRenderer.FAIR, 0.5f, 0.72f, Overcast.FROM}) {
            assertEquals(0f, Overcast.weight(cover, 1f), 0f, "cover " + cover);
        }
    }

    @Test void aShutDeckTakesNearlyAllTheWay() {
        assertEquals(Overcast.MOST, Overcast.weight(1f, 1f), 1e-6);
        assertEquals(Overcast.MOST, Overcast.weight(Overcast.SHUT, 1f), 1e-6);
        assertTrue(Overcast.weight(0.9f, 1f) > 0f && Overcast.weight(0.9f, 1f) < Overcast.MOST);
    }

    @Test void overTheDeckTheSkyIsClear() {
        assertEquals(0f, Overcast.weight(1f, 0f), 0f);
        assertEquals(Overcast.MOST * 0.6f, Overcast.weight(1f, 0.6f), 1e-6);
    }

    @Test void theRainOnThePlayerShutsTheDeck() {
        float[] out = new float[2];
        Overcast.deck(0.3f, 0.1f, 0.3f, out);
        assertEquals(1f, out[0], 1e-6);
        assertEquals(0.3f / 0.7f, out[1], 1e-6);
        assertEquals(Overcast.MOST, Overcast.weight(out[0], 1f), 1e-6);
        // No rain: the sky's own cover, held at the fair-weather least.
        Overcast.deck(0.01f, 0.2f, 0f, out);
        assertEquals(CloudRenderer.FAIR, out[0], 1e-6);
        assertEquals(0.2f, out[1], 1e-6);
    }

    @Test void theDeckIsDarkerTheDarkerTheCloud() {
        assertTrue(Overcast.deckShade(1f) < Overcast.deckShade(0.3f));
        assertEquals(0.72f - 0.28f - 0.1f * 20f / 60f, Overcast.deckShade(1f), 1e-6);
        assertEquals(0.72f - 0.1f, Overcast.underShade(0f, 120f), 1e-6);
    }

    @Test void blendKeepsTheColourAtNoneAndReachesTheDeckAtAll() {
        assertEquals(0.8f, Overcast.blend(0.8f, 0.3f, 0f), 0f);
        assertEquals(0.3f, Overcast.blend(0.8f, 0.3f, 1f), 1e-6);
        assertEquals(0.35f, Overcast.blend(0.8f, 0.3f, 0.9f), 1e-6);
    }
}
