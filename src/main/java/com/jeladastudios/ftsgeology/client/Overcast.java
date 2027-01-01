// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * The sky and the fog under the weather's own overcast (round 318): plain sums, apart from the game, for
 * {@link ClientWeather}, which works the overcast out once a tick, and for the sky's and the fog's colour, which take it
 * each frame.
 *
 * <p>Vanilla greys its sky and its fog by the level's rain: the sky by up to three quarters, the fog by a half. The rain
 * the level tells here is the storm's at the player's place ({@code LocalWeather}), a half or a third in a steady rain,
 * so the sky round the horizon stayed nearly the blue of a fair day. The weather's deck over it closes at the first
 * drops, dark and grey, and is drawn only some 400 blocks out: from the ground its rim stood some thirty degrees over the
 * horizon, a dark lid with a wide band of bright pale-blue sky and fog under it. Under a closed deck the sky and the fog
 * are now drawn towards the deck's own grey, by as much as the deck is closed over the player, so its far edge goes into
 * a horizon of nearly its own colour. A fair sky, scattered heaps or clear, is left as it is: the deck counts only past
 * {@link #FROM} of the sky covered, which a fair sky or a dry low's grey never reaches.</p>
 */
final class Overcast {

    private Overcast() {}

    /**
     * The least rain drawn falling, and the least storm's rain over the player that closes the deck over them (round
     * 382): one number for both, so that no rain is ever drawn but under a closed deck. Drawn from the first trace of
     * rain, a few streaks fell at the fringe of a shower, and as a shower's rain eased out, from a sky the deck did not
     * close over until a fiftieth of a downpour.
     */
    static final float RAIN_SEEN = 0.02f;

    /** The rain drawn, 0 to 1, from the level's rain: none under {@link #RAIN_SEEN}. */
    static float rainDrawn(float rain) {
        return rain < RAIN_SEEN ? 0f : rain;
    }

    /** The cover from which the sky starts to close for this, and the cover by which it is shut. */
    static final float FROM = 0.85f, SHUT = 0.97f;
    /** How far the sky's and the fog's colour go towards the deck's under a shut deck: nearly all the way. */
    static final float MOST = 0.9f;
    /**
     * As {@link #MOST}, with the far clouds drawn under Distant Horizons (CloudReach): the horizon is greyed less, so a
     * storm's far edge and the clear sky or dark storm beyond it stand out against it, where under {@link #MOST} the
     * whole sky was one flat grey (round 384).
     */
    static final float FAR_MOST = 0.6f;

    /**
     * The deck over a place as the weather's clouds are drawn there (CloudRenderer's cells): {@code out[0]} how much of
     * the sky is cloud, {@code out[1]} how dark the cloud, given the sky's own cover and darkness there and the storm's
     * rain on the player's ground, which closes the sky over them whatever the storms' outline says.
     */
    static void deck(float cover, float dark, float localRain, float[] out) {
        cover = Math.max(cover, CloudRenderer.FAIR);
        if (localRain >= RAIN_SEEN) {
            cover = Math.max(cover, Math.min(1f, 0.9f + 0.1f * Math.min(1f, localRain / 0.25f)));
            dark = Math.max(dark, Math.min(1f, localRain / 0.7f));
        }
        out[0] = cover;
        out[1] = dark;
    }

    /**
     * How far the sky's colour goes towards the deck's, 0 to {@link #MOST}: none under a fair sky, nearly all under a shut
     * deck, and as much of that as the player is under the deck ({@code overhead}: 1 under it, less in its mist, 0 over it,
     * where the sky is clear and blue).
     */
    static float weight(float cover, float overhead) {
        return weight(cover, overhead, false);
    }

    /** As {@link #weight(float, float)}, up to {@link #FAR_MOST} only where the far clouds are drawn ({@code far}). */
    static float weight(float cover, float overhead, boolean far) {
        float t = clamp((cover - FROM) / (SHUT - FROM));
        return (far ? FAR_MOST : MOST) * t * t * (3 - 2 * t) * clamp(overhead);
    }

    /**
     * How bright a cloud's underside is drawn against the clouds' colour: the darker the cloud, and the thicker it is
     * over its underside, the darker (CloudRenderer's mesh).
     */
    static float underShade(float dark, float thick) {
        return 0.72f - 0.28f * dark - 0.1f * Math.min(1f, thick / 60f);
    }

    /**
     * The deck's own grey as seen from under it, against the clouds' colour: an underside of a steady rain's thickness.
     * The colour itself is the game's for the clouds, so it is dark at night and warm at sunset as the deck is.
     */
    static float deckShade(float dark) {
        return underShade(dark, 20f);
    }

    /** One channel of a colour taken {@code k} of the way towards the deck's. */
    static float blend(float colour, float deck, float k) {
        return colour + (deck - colour) * k;
    }

    /**
     * A cloud's colour where it rains, or thunders, harder than over the player (round 386): the game greys its clouds'
     * one colour by the rain and the thunder over the player (ClientLevel#getCloudColor), so a storm overhead is dark,
     * but the same storm a kilometre off, seen from clear air, was drawn in clear air's white with only its shading, a
     * light grey heap on the horizon. Here {@code r}, {@code g}, {@code b} are the clouds' colour as the game gives it,
     * with the rain {@code rainOver} and thunder {@code thunderOver} over the player in it; the colour is taken back to
     * before the player's thunder and greyed again as the game would for the rain {@code rainHere} and thunder
     * {@code thunderHere} at the cloud, each no less than the player's. Where neither is more than the player's, the colour
     * is left exactly as it is: clear sky, and the deck over a player in the rain, are drawn as before. The colour into
     * {@code out}.
     */
    static void stormTint(float r, float g, float b, float rainHere, float rainOver, float thunderHere, float thunderOver,
                          float[] out) {
        rainOver = clamp(rainOver);
        thunderOver = clamp(thunderOver);
        if (!(rainHere > rainOver) && !(thunderHere > thunderOver)) {
            out[0] = r;
            out[1] = g;
            out[2] = b;
            return;
        }
        // The game's own steps: the rain takes the colour 0.95 of the way to six tenths of its brightness, and the thunder
        // the colour then 0.95 of the way to a fifth of its brightness. The player's thunder is undone first, since the
        // rain's step comes before it.
        float t = 0.95f * thunderOver, l = luma(r, g, b) / (1f - 0.8f * t), grey = 0.2f * l;
        r = (r - t * grey) / (1f - t);
        g = (g - t * grey) / (1f - t);
        b = (b - t * grey) / (1f - t);
        float over = 0.95f * rainOver, here = 0.95f * clamp(Math.max(rainHere, rainOver));
        if (here > over) {
            float k = (here - over) / (1f - over);
            grey = 0.6f * luma(r, g, b) / (1f - 0.4f * over);
            r += (grey - r) * k;
            g += (grey - g) * k;
            b += (grey - b) * k;
        }
        t = 0.95f * clamp(Math.max(thunderHere, thunderOver));
        grey = 0.2f * luma(r, g, b);
        out[0] = r + (grey - r) * t;
        out[1] = g + (grey - g) * t;
        out[2] = b + (grey - b) * t;
    }

    /**
     * How much of a storm's own grey ({@link #stormTint}) is drawn, by the rain and thunder over the player: all of it
     * from clear air, none from under a rain of {@link #TINT_GONE} or more. Under the storm the player's own rain greys
     * the deck already, and the cells further in, greyed again by their storm, stood round them as a black ring.
     */
    static float fromOutside(float rainOver, float thunderOver) {
        float t = clamp((Math.max(rainOver, thunderOver) - RAIN_SEEN) / (TINT_GONE - RAIN_SEEN));
        return 1f - t * t * (3 - 2 * t);
    }

    /** The rain over the player under which a storm's own grey is no longer drawn (see {@link #fromOutside}). */
    static final float TINT_GONE = 0.3f;

    private static float luma(float r, float g, float b) {
        return r * 0.3f + g * 0.59f + b * 0.11f;
    }

    private static float clamp(float t) {
        return t < 0f ? 0f : t > 1f ? 1f : t;
    }
}
