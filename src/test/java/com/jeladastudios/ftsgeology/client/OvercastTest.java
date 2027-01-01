// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
        assertEquals(Overcast.FAR_MOST, Overcast.weight(1f, 1f, true), 1e-6);
        assertEquals(0f, Overcast.weight(0.5f, 1f, true), 0f);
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

    @Test void noRainIsDrawnButUnderAShutDeck() {
        // Round 382: every rain drawn shuts the deck over the player; a trace under that is not drawn.
        float[] out = new float[2];
        for (float rain = 0f; rain <= 1f; rain += 0.001f) {
            if (Overcast.rainDrawn(rain) <= 0f) continue;
            Overcast.deck(0.04f, 0f, rain, out);
            assertTrue(out[0] >= 0.9f, "rain " + rain + " drawn under a cover of " + out[0]);
        }
        assertEquals(0f, Overcast.rainDrawn(0.019f), 0f);
        assertEquals(0.02f, Overcast.rainDrawn(0.02f), 0f);
        assertEquals(0.5f, Overcast.rainDrawn(0.5f), 0f);
    }

    /** The game's own cloud colour (ClientLevel#getCloudColor) from white at a daylight share, rain and thunder. */
    private static float[] game(float day, float rain, float thunder) {
        float r = 1f, g = 1f, b = 1f;
        if (rain > 0f) {
            float grey = (r * 0.3f + g * 0.59f + b * 0.11f) * 0.6f, k = 1f - rain * 0.95f;
            r = r * k + grey * (1f - k);
            g = g * k + grey * (1f - k);
            b = b * k + grey * (1f - k);
        }
        r *= day;
        g *= day;
        b *= day;
        if (thunder > 0f) {
            float grey = (r * 0.3f + g * 0.59f + b * 0.11f) * 0.2f, k = 1f - thunder * 0.95f;
            r = r * k + grey * (1f - k);
            g = g * k + grey * (1f - k);
            b = b * k + grey * (1f - k);
        }
        return new float[]{r, g, b};
    }

    @Test void aCloudNoStormierThanThePlayersSkyKeepsItsColour() {
        float[] out = new float[3];
        float[] c = game(0.9f, 0.6f, 0.4f);
        Overcast.stormTint(c[0], c[1], c[2], 0f, 0.6f, 0f, 0.4f, out);
        assertArrayEquals(c, out, 0f);
        Overcast.stormTint(c[0], c[1], c[2], 0.6f, 0.6f, 0.4f, 0.4f, out);
        assertArrayEquals(c, out, 0f);
        Overcast.stormTint(0.7f, 0.72f, 0.8f, 0.5f, 0.9f, 0f, 0f, out);
        assertArrayEquals(new float[]{0.7f, 0.72f, 0.8f}, out, 0f);
    }

    @Test void aStormSeenFromClearAirIsGreyedAsOverhead() {
        float[] out = new float[3];
        float[] clear = game(1f, 0f, 0f), storm = game(1f, 0.8f, 0.8f);
        Overcast.stormTint(clear[0], clear[1], clear[2], 0.8f, 0f, 0.8f, 0f, out);
        assertArrayEquals(storm, out, 1e-5f);
        assertTrue(out[0] < 0.3f, "a thunderstorm's colour is dark: " + out[0]);
        float[] dusk = game(0.5f, 0f, 0f), duskRain = game(0.5f, 1f, 0f);
        Overcast.stormTint(dusk[0], dusk[1], dusk[2], 1f, 0f, 0f, 0f, out);
        assertArrayEquals(duskRain, out, 1e-5f);
    }

    @Test void fromUnderOneRainAStormierCloudGetsItsOwnColour() {
        float[] out = new float[3];
        float[] here = game(0.8f, 0.3f, 0.2f), there = game(0.8f, 0.9f, 0.7f);
        Overcast.stormTint(here[0], here[1], here[2], 0.9f, 0.3f, 0.7f, 0.2f, out);
        assertArrayEquals(there, out, 1e-4f);
        // Only the thunder more: the rain is the player's.
        float[] bolt = game(0.8f, 0.3f, 0.9f);
        Overcast.stormTint(here[0], here[1], here[2], 0.1f, 0.3f, 0.9f, 0.2f, out);
        assertArrayEquals(bolt, out, 1e-4f);
    }

    @Test void aStormsOwnGreyIsDrawnOnlyFromOutsideTheRain() {
        assertEquals(1f, Overcast.fromOutside(0f, 0f), 0f);
        assertEquals(1f, Overcast.fromOutside(Overcast.RAIN_SEEN, 0f), 0f);
        assertEquals(0f, Overcast.fromOutside(Overcast.TINT_GONE, 0f), 0f);
        assertEquals(0f, Overcast.fromOutside(0.1f, 0.52f), 0f);
        float half = Overcast.fromOutside((Overcast.RAIN_SEEN + Overcast.TINT_GONE) / 2f, 0f);
        assertEquals(0.5f, half, 1e-5f);
    }
}
