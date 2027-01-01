// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * The fog the weather's clouds go into without a shader pack ({@link CloudRenderer}): how far from the eye it starts and
 * how far it has taken a cloud whole. Plain sums, apart from the game.
 *
 * <p>The clouds fade over a stretch of ground, not of the line of sight: a cloud is clear to so many blocks away along
 * the ground and gone at so many, and seen from below (or above) its level those two places lie further along the line
 * of sight, by Pythagoras. Reckoned along the line of sight alone, clouds at 320 over lowlands at 64 stood past the fog's
 * start straight overhead, and at twelve chunks, where the game's own fog ends 192 blocks out, past its end: no cloud
 * anywhere in the sky.</p>
 *
 * <p>So the game's fog does not set how far the clouds are seen in clear air (its distance there is only the render
 * distance), but whatever closes it in does close the clouds' in, by the same share: a downpour, ash in the air, the
 * mist inside a cloud, a boss's fog, blindness. And the clouds' fog never ends past the far plane, where the picture is
 * cut off: at a short render distance the far cells go into the fog before the cut takes them. Where the clouds lie
 * past the far plane altogether (five chunks or less under clouds at 320, round 382) the caller clamps their depth
 * instead of cutting them, and gives an endless far plane here.</p>
 */
final class CloudFog {

    private CloudFog() {}

    /** How far inside the far plane the fog ends at the latest, blocks. */
    static final float INSIDE = 16f;

    /**
     * The clouds' fog for one frame: {@code out[0]} where it starts and {@code out[1]} where it ends, blocks from the
     * eye along the line of sight.
     *
     * @param fadeIn    how far along the ground a cloud is still clear, blocks
     * @param fadeOut   how far along the ground it is gone
     * @param gap       how far the eye is below or above the clouds' level, blocks (0 inside them)
     * @param depthFar  the far plane of the picture, blocks
     * @param gameStart where the game's fog starts this frame, as every mod has left it
     * @param gameEnd   where it ends
     * @param clearEnd  where the game's fog would end in clear air: the render distance in blocks
     */
    static void range(float fadeIn, float fadeOut, float gap, float depthFar, float gameStart, float gameEnd,
                      float clearEnd, float[] out) {
        // In clear air the game's fog starts a tenth of its length before its end, between 4 and 64 blocks (FogRenderer).
        float clearStart = clearEnd - Math.max(4f, Math.min(64f, clearEnd / 10f));
        float far = share(gameEnd, clearEnd), near = Math.min(far, share(gameStart, clearStart));
        double end = Math.hypot(fadeOut, gap) * far, start = Math.hypot(fadeIn, gap) * near;
        end = Math.max(1.0, Math.min(end, depthFar - INSIDE));
        // Always a stretch to fade over: cut off where it starts, the fog would be a wall.
        start = Math.max(0.0, Math.min(start, end * 0.85));
        out[0] = (float) start;
        out[1] = (float) end;
    }

    /** How much of its clear length a fog distance still has, 0 to 1; all of it where there is no length to compare. */
    private static float share(float now, float clear) {
        if (!(clear > 0f) || !(now < clear)) return 1f;
        return Math.max(0f, now / clear);
    }
}
