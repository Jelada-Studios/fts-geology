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

    /** The cover from which the sky starts to close for this, and the cover by which it is shut. */
    static final float FROM = 0.85f, SHUT = 0.97f;
    /** How far the sky's and the fog's colour go towards the deck's under a shut deck: nearly all the way. */
    static final float MOST = 0.9f;

    /**
     * The deck over a place as the weather's clouds are drawn there (CloudRenderer's cells): {@code out[0]} how much of
     * the sky is cloud, {@code out[1]} how dark the cloud, given the sky's own cover and darkness there and the storm's
     * rain on the player's ground, which closes the sky over them whatever the storms' outline says.
     */
    static void deck(float cover, float dark, float localRain, float[] out) {
        cover = Math.max(cover, CloudRenderer.FAIR);
        if (localRain > 0.02f) {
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
        float t = clamp((cover - FROM) / (SHUT - FROM));
        return MOST * t * t * (3 - 2 * t) * clamp(overhead);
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

    private static float clamp(float t) {
        return t < 0f ? 0f : t > 1f ? 1f : t;
    }
}
