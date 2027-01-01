// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * The sunsets and sunrises of a volcanic winter, as plain sums (round 423). A great eruption puts sulphur high in the
 * air, where it hangs for months as a thin haze over the whole world: the low sun's light, already long on its way, is
 * scattered in it once more, and for as long as the haze lasts the evenings go a deep orange and red low down and a dusky
 * purple over it, as they did round the world after Krakatau (1883) and Pinatubo (1991).
 *
 * <p>Everything here is worked out from two numbers: how much of a super-eruption's haze there is now
 * ({@link #strength}), and how high the sun stands ({@code height}: the cosine of the time of day, 1 at noon, 0 with the
 * sun on the horizon, -1 at midnight). The game's own glow is there while that lies within {@link #WINDOW} of nought, and
 * so are all of these: noon and midnight are left as they were.</p>
 */
final class RedSunset {

    private RedSunset() {}

    /** How far from the horizon the sun is while the game draws its sunrise or sunset, as it has it. */
    static final float WINDOW = 0.4f;
    /** The far cold of the greatest winter there is, degrees (WinterClimate: 2.5): the haze is measured against it. */
    static final float WORST_FAR_COLD = 2.5f;

    /** The glow with the sun still up, on the horizon, just under it, and well under it: gold, deep orange, red, purple. */
    private static final float[][] GLOW = {
            {-0.40f, 0.42f, 0.15f, 0.34f},
            {-0.18f, 0.80f, 0.20f, 0.20f},
            {0.00f, 0.98f, 0.31f, 0.11f},
            {0.40f, 1.00f, 0.66f, 0.26f}};
    /** The purple of the sky over it, for a sky of brightness one. */
    private static final float ROSE_R = 1.30f, ROSE_G = 0.82f, ROSE_B = 1.22f;

    /**
     * How red the evenings are now, 0 to 1, for the cold the haze brings the whole world, degrees (WinterClimate#farOf):
     * it grows and fades with the winter, and a lesser eruption's is lesser. Not in proportion: a thin haze already
     * reddens a sunset well, and a thicker one adds less and less. Yellowstone's is nearly all of it; a Plinian
     * eruption's, three tenths of that haze, somewhat over a half.
     */
    static float strength(float farCold) {
        if (!(farCold > 0f)) return 0f;
        float haze = Math.min(1f, farCold / WORST_FAR_COLD);
        return (float) (1.0 - Math.exp(-2.8 * haze)) / (float) (1.0 - Math.exp(-2.8));
    }

    /** How near the sun is to the horizon, for the sky's and the clouds' tint: 1 just under it, 0 out of the window. */
    static float twilight(float height) {
        float off = Math.abs(height + 0.04f) / (WINDOW - 0.04f);
        if (off >= 1f) return 0f;
        float t = 1f - off;
        return t * t * (3f - 2f * t);
    }

    /**
     * The game's glow (red, green, blue, how solid) turned towards the haze's, by {@code strength}, into {@code out}.
     * The glow reaches further up as well: its solidity is brought nearer to one, and stays nought where it was nought,
     * so nothing jumps at the ends of the window.
     */
    static void glow(float[] game, float height, float strength, float[] out) {
        float[] low = GLOW[0], high = GLOW[GLOW.length - 1];
        for (int i = 0; i + 1 < GLOW.length; i++) {
            if (height >= GLOW[i][0]) {
                low = GLOW[i];
                high = GLOW[i + 1];
            }
        }
        float t = Math.max(0f, Math.min(1f, (height - low[0]) / (high[0] - low[0])));
        for (int c = 0; c < 3; c++) {
            float to = low[c + 1] + (high[c + 1] - low[c + 1]) * t;
            out[c] = game[c] + (to - game[c]) * strength;
        }
        float a = Math.max(0f, Math.min(1f, game[3]));
        out[3] = a + (float) (Math.pow(a, 0.7) - a) * strength;
    }

    /**
     * A colour of the sky, the clouds or the far fog turned towards a dusky purple of the same brightness, by
     * {@code share} of the way at the most, while the sun is near the horizon; into {@code out}.
     */
    static void dusk(double r, double g, double b, float height, float strength, float share, double[] out) {
        float k = share * strength * twilight(height);
        double lum = r * 0.3 + g * 0.59 + b * 0.11;
        out[0] = r + (lum * ROSE_R - r) * k;
        out[1] = g + (lum * ROSE_G - g) * k;
        out[2] = b + (lum * ROSE_B - b) * k;
    }
}
