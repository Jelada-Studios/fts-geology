package com.jeladastudios.ftsgeology.client;

/**
 * The far eruption cloud taking the colour of the weather's air round it, under PMWeather (round 323). Plain choices
 * and numbers, apart from the game; the picture's side is ClientCalderaPreview's (keepSceneKey, the AirFit uniform) and
 * caldera_cloud.fsh's.
 *
 * <p>Why. Under PMWeather the whole eruption cloud is drawn in the pass after the level, and so after PMWeather's own
 * clouds, rain shafts and the grey they lay over the land, which are one screen-wide pass of its at the weather's stage
 * that writes no depth. Its air between the eye and the vent can never come in front of the column: the column stood
 * sharp and sunlit, its crowns clipped to white, on a hazy grey distance, as if pasted on. The cloud's own haze is made
 * for views of ten kilometres and more (seven parts in a hundred at 1200 blocks), and the game's fog, which PMWeather
 * pushes out of reach, adds none. So the picture PMWeather finished is copied small once a frame, read round each pixel
 * widely blurred, and the far cloud is taken toward it by its distance.</p>
 *
 * <p>Only a scene the server sent (a caldera's or a Plinian eruption's, not a small volcano's own cloud), in the pass
 * after the level, with the player's switch ({@code eruptionWeatherHaze}) on and PMWeather installed. Not under a
 * shader pack: there the target bound after the level is the pack's own, before its lighting, fog and grading are done
 * (they run after the level's last stage), so it does not hold the finished picture, and the cloud would be taken toward
 * the wrong colours. Without PMWeather nothing of this runs: no copy, the uniform off, the picture as it was.</p>
 */
final class WeatherHaze {

    private WeatherHaze() {}

    /**
     * How far off, blocks, the cloud has taken most of the air round it: the share is {@code 1 - exp(-distance /
     * REACH)} of {@link #MOST}. So the column at 1200 blocks is about half the air drawn round it, at 300 blocks under
     * a fifth, at 100 blocks a fifteenth.
     */
    static final double REACH = 1_000;
    /** The most of the air the cloud ever takes: past it the column would be lost in the weather's grey. */
    static final double MOST = 0.7;
    /** How much of its own colour the fire in the ash keeps against the air: as the bombs' glow keeps in the haze. */
    static final double FIRE_KEEPS = 0.6;

    /**
     * Whether the cloud drawn now takes the colour of the weather's air round it.
     *
     * @param small      a small volcano's own cloud (a summit's), not a scene the server sent
     * @param afterLevel the pass after the level (the only one that draws the whole cloud under PMWeather)
     * @param shaderPack a shader pack is in use
     * @param pmWeather  PMWeather is installed
     * @param on         the player's switch
     */
    static boolean on(boolean small, boolean afterLevel, boolean shaderPack, boolean pmWeather, boolean on) {
        return on && pmWeather && !small && afterLevel && !shaderPack;
    }

    /**
     * How much of the air round it a sample of the cloud takes, 0 to {@link #MOST}, as caldera_cloud.fsh works it out:
     * by its distance from the eye, none with the eye deep in the ash, and of the fire's share ({@code hot}, 0 to 1)
     * {@link #FIRE_KEEPS} kept to itself.
     */
    static double share(double blocks, double eyeInAsh, double hot) {
        double most = MOST * (1 - Math.max(0, Math.min(1, eyeInAsh)));
        return most * (1 - Math.exp(-Math.max(0, blocks) / REACH)) * (1 - FIRE_KEEPS * Math.max(0, Math.min(1, hot)));
    }

    /** The soft shoulder the cloud's colour is put through first, a channel at a time: unchanged up to 0.7. */
    static double shoulder(double c) {
        return c / (1 + 0.6 * Math.max(c - 0.7, 0));
    }
}
