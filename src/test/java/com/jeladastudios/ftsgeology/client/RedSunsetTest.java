// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.volcano.preview.WinterClimate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The red evenings of a volcanic winter: how strong for an eruption's size and age, and only with the sun low. */
class RedSunsetTest {

    /** The game's own glow at a sun's height (DimensionSpecialEffects.getSunriseColor). */
    private static float[] game(float height) {
        float f = height / 0.4f * 0.5f + 0.5f;
        float a = 1f - (1f - (float) Math.sin(f * Math.PI)) * 0.99f;
        return new float[]{f * 0.3f + 0.7f, f * f * 0.7f + 0.2f, 0.2f, a * a};
    }

    private static float strengthOf(double size, double age, double length) {
        double near = size * WinterClimate.timeFactor(age, length) * 18.0;
        return RedSunset.strength((float) WinterClimate.farOf(near, 18.0));
    }

    @Test void strengthFollowsTheEruptionsSize() {
        double year = 96 * 24000.0;
        float great = strengthOf(1.0, year, 3 * year), plinian = strengthOf(0.3, 0.25 * year, year);
        assertEquals(1f, great, 0.01f);
        assertTrue(plinian > 0.5f && plinian < 0.7f, "Plinian " + plinian);
        assertEquals(0f, RedSunset.strength(0f));
        assertEquals(0f, RedSunset.strength(Float.NaN));
    }

    @Test void itBuildsOverDaysAndFadesByTheEnd() {
        double year = 96 * 24000.0, day = 24000.0;
        float last = 0f;
        for (int d = 1; d <= 5; d++) {
            float now = strengthOf(0.3, d * day, year);
            assertTrue(now > last, "day " + d);
            last = now;
        }
        last = 1f;
        for (int d = 34; d < 96; d += 5) {
            float now = strengthOf(0.3, d * day, year);
            assertTrue(now <= last, "day " + d);
            last = now;
        }
        assertEquals(0f, strengthOf(0.3, year, year));
    }

    @Test void noonAndMidnightAreLeftAsTheyWere() {
        double[] out = new double[3];
        for (float height : new float[]{1f, 0.7f, 0.41f, -0.41f, -0.7f, -1f}) {
            assertEquals(0f, RedSunset.twilight(height), "height " + height);
            RedSunset.dusk(0.47, 0.65, 1.0, height, 1f, 1f, out);
            assertArrayEquals(new double[]{0.47, 0.65, 1.0}, out);
        }
    }

    @Test void theGlowIsRedderAndNothingJumpsAtTheWindowsEnds() {
        float[] out = new float[4];
        for (float height = -0.4f; height <= 0.4f; height += 0.01f) {
            float[] g = game(height);
            RedSunset.glow(g, height, 1f, out);
            for (int c = 0; c < 4; c++) assertTrue(out[c] >= 0f && out[c] <= 1f, "height " + height + " part " + c);
            assertTrue(out[3] >= g[3] - 1e-6f);
            if (Math.abs(height) < 0.3f) assertTrue(out[1] / out[0] < g[1] / g[0], "redder at " + height);
        }
        RedSunset.glow(game(0.4f), 0.4f, 1f, out);
        assertTrue(out[3] < 0.01f);
        RedSunset.glow(game(-0.4f), -0.4f, 1f, out);
        assertTrue(out[3] < 0.01f);
    }

    @Test void theGlowGoesFromGoldThroughRedToPurple() {
        float[] up = new float[4], down = new float[4], late = new float[4];
        RedSunset.glow(game(0.3f), 0.3f, 1f, up);
        RedSunset.glow(game(-0.12f), -0.12f, 1f, down);
        RedSunset.glow(game(-0.36f), -0.36f, 1f, late);
        assertTrue(up[1] > 0.5f && up[2] < 0.3f);
        assertTrue(down[0] > 3f * down[1]);
        assertTrue(late[2] > late[1]);
    }

    @Test void noHazeNoChange() {
        float[] g = game(0f), out = new float[4];
        RedSunset.glow(g, 0f, 0f, out);
        assertArrayEquals(g, out, 1e-6f);
    }

    @Test void theDuskKeepsTheSkysBrightness() {
        double[] out = new double[3];
        RedSunset.dusk(0.24, 0.33, 0.5, -0.04f, 1f, 0.6f, out);
        double before = 0.24 * 0.3 + 0.33 * 0.59 + 0.5 * 0.11, after = out[0] * 0.3 + out[1] * 0.59 + out[2] * 0.11;
        assertEquals(before, after, before * 0.08);
        assertTrue(out[0] > out[1] && out[2] > out[1]);
    }
}
