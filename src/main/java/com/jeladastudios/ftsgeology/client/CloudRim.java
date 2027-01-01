// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * The rim of the weather's cloud field ({@link CloudRenderer}): round, and thinning out to nothing in its outer ring.
 * Plain sums, apart from the game.
 *
 * <p>The field is a square of cells round the camera's cell, and its far cells go into the clouds' fog
 * ({@link CloudFog}), drawn in the fog's colour. Under Distant Horizons, where the game's own fog is off and the far
 * terrain reaches kilometres, that fog's colour (the pale blue of the horizon) is not the sky's above it: seen from high
 * up, near the deck, the fogged cells stood as a pale sheet ending in the straight lines and corners of the square
 * (round 384). So the corners are left out, the cells whose middles lie past a circle round the field's middle, and
 * over a ring inside that circle the clouds' colour thins out to nothing, from the fog's colour to the sky behind.</p>
 *
 * <p>Only the outer ring is thinned: thinned all over by their colour's alpha, an overcast deck once showed a ring of
 * blue sky round its middle. The rim is reckoned from the field's middle, the camera's cell when the field was last
 * worked out, not from the camera itself, so that the mesh need not be built again as the camera moves; the camera is
 * at most a few cells off it.</p>
 */
final class CloudRim {

    private CloudRim() {}

    /** Whether a cell is kept: its middle, {@code di} and {@code dj} cells off the field's middle, within {@code r} cells. */
    static boolean keeps(int di, int dj, int r) {
        return di * di + dj * dj <= r * r;
    }

    /**
     * How much of a cloud's colour is left at a point {@code dx}, {@code dz} blocks off the field's middle, 0 to 1: all of
     * it within {@code rim - ring} blocks, thinning evenly to nothing at {@code rim}, and none past it.
     */
    static float alpha(float dx, float dz, float rim, float ring) {
        float d2 = dx * dx + dz * dz, in = rim - ring;
        if (d2 <= in * in) return 1f;
        if (d2 >= rim * rim) return 0f;
        return (rim - (float) Math.sqrt(d2)) / ring;
    }
}
