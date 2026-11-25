package com.jeladastudios.ftsgeology.client;

/**
 * The air between the eye and a bomb's smoke: with distance a puff goes toward the horizon's colour and a little
 * fainter, and close by it is a shade darker. Bomb trails were the one flat grey however far off, so a trail in front
 * of a volcano and one a kilometre behind it read as lying side by side; painters call the cure aerial perspective.
 *
 * <p>The haze itself is the ash cloud's own (caldera_cloud.fsh: an exponential of the distance, thinner high up), so
 * trails and cloud match; over it a further share by distance, since a thin trail shows the air less than a cloud
 * bank does. Under a shader pack that further share is smaller: the pack lays its own fog over the puffs afterwards.
 * Glowing heads keep most of their fire. Pure numbers, tested in PuffHazeTest.</p>
 */
final class PuffHaze {

    private PuffHaze() {}

    /** The cloud's haze: the share lost a block, near the ground. */
    static final float RATE = 6.0e-5f;
    /** The further share: none within NEAR blocks, all of it from FULL on. */
    static final float NEAR = 100, FULL = 2000, EXTRA = 0.35f;
    /** Never more of the horizon's colour than this: a far trail is still a trail. */
    static final float MOST = 0.6f;
    /** How much fainter a far puff is at most, and how much darker a near one. */
    static final float FAINT = 0.2f, NEAR_DARK = 0.08f;
    /** How much of the further share is kept under a shader pack. */
    static final float PACK_CUE = 0.6f;

    static float smooth(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** The further share's strength at a distance, 0 to 1 (less under a pack). */
    static float cue(float dist, boolean pack) {
        return smooth(NEAR, FULL, dist) * (pack ? PACK_CUE : 1f);
    }

    /**
     * How much of the horizon's colour a puff takes.
     *
     * @param dist   blocks from the eye
     * @param height blocks over the eye (the air is thinner high up)
     * @param glow   how much it still glows, 0 to 1
     */
    static float share(float dist, float height, float glow, boolean pack) {
        float thin = smooth(1000, 6000, height);
        float air = 1 - (float) Math.exp(-dist * RATE * (1 - 0.75f * thin));
        float all = Math.min(MOST, air + (1 - air) * EXTRA * cue(dist, pack));
        return all * (1 - 0.6f * Math.max(0f, Math.min(1f, glow)));
    }

    /** How much of its strength a puff keeps at a distance. */
    static float alpha(float dist, boolean pack) {
        return 1 - FAINT * cue(dist, pack);
    }

    /** How light the smoke is at a distance: a shade darker close by. */
    static float shade(float dist) {
        return 1 - NEAR_DARK * (1 - smooth(0, NEAR, dist));
    }
}
