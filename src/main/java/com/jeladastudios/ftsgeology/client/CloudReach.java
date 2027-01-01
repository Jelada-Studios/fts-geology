// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * How far the weather's clouds reach under Distant Horizons, and how their far ring fades: plain sums, apart from the
 * game (see {@link CloudRenderer}).
 *
 * <p>The detailed field of twelve-block cells ends some 480 blocks round the camera, and Distant Horizons draws terrain
 * for kilometres past it: with the game's fog off there, the sky beyond the field stood empty, and in rain one flat grey
 * with no distant storm or clear sky to be seen (round 384). So under it a second, coarser field is drawn round the
 * first: cells of {@link #CELL} blocks from the detailed field's rim out to {@link #reach}, the end of Distant Horizons'
 * own far fog or {@link #CAP} blocks, whichever is nearer. Past some 1500 blocks the server sends no storms, only its
 * highs and lows, which hold no rain; further clouds would only be fair-weather heaps the client makes up.</p>
 *
 * <p>The two fields meet over the detailed field's outer ring, where its clouds thin out ({@link CloudRim}): the far
 * field's thicken over the same ring, so no seam is drawn. The far field thins out to nothing over its last
 * {@link #FADE_SHARE} of its reach, and both go into the clouds' fog over the whole of that length, from
 * {@link #FOG_IN} of it to {@link #FOG_OUT} of it, so the far clouds pale towards the horizon as far hills do.</p>
 */
final class CloudReach {

    private CloudReach() {}

    /** The far field's cells, blocks: four of the detailed field's. */
    static final int CELL = 48;
    /** The furthest the far field reaches, blocks. */
    static final float CAP = 2000f;
    /** The least reach worth a far field, blocks: a few of its cells past the detailed field's rim. */
    static final float LEAST = 720f;
    /** How much of the reach the far field thins out over, at its end. */
    static final float FADE_SHARE = 0.15f;
    /** The clouds' fog with the far field drawn, as shares of its reach along the ground: where it starts and where it would end. */
    static final float FOG_IN = 0.3f, FOG_OUT = 1.25f;
    /** A little inside Distant Horizons' own fog end, so the clouds are gone before its terrain is. */
    static final float INSIDE_FOG = 0.95f;

    /**
     * How far the far field reaches, blocks round the camera, or 0 where none is drawn.
     *
     * @param chunks  Distant Horizons' render distance, chunks (0 or less where it cannot say)
     * @param fogEnd  where its far fog ends, a share of that distance (its own setting; 1 where its fog is off)
     */
    static float reach(int chunks, float fogEnd) {
        if (chunks <= 0 || !(fogEnd > 0f)) return 0f;
        float far = Math.min(CAP, chunks * 16f * Math.min(fogEnd, 1f) * INSIDE_FOG);
        return far < LEAST ? 0f : far;
    }

    /**
     * Whether a far cell is drawn: some of it within {@code reach} of the fields' middle and some of it past
     * {@code inner}, where the detailed field starts to thin out. {@code x0}, {@code z0} its corner, blocks off the middle.
     */
    static boolean keeps(float x0, float z0, float inner, float reach) {
        float x1 = x0 + CELL, z1 = z0 + CELL;
        float nx = x0 > 0f ? x0 : (x1 < 0f ? -x1 : 0f), nz = z0 > 0f ? z0 : (z1 < 0f ? -z1 : 0f);
        float fx = Math.max(Math.abs(x0), Math.abs(x1)), fz = Math.max(Math.abs(z0), Math.abs(z1));
        return nx * nx + nz * nz < reach * reach && fx * fx + fz * fz > inner * inner;
    }

    /**
     * How much of a far cloud's colour is left at a point {@code dx}, {@code dz} blocks off the fields' middle, 0 to 1:
     * none within {@code inner}, thickening to all of it at {@code rim} (the detailed field's rim, over the same ring as
     * that field thins out), all of it to the last {@link #FADE_SHARE} of the reach, and thinning to nothing at the reach.
     */
    static float alpha(float dx, float dz, float inner, float rim, float reach) {
        float d = (float) Math.sqrt(dx * dx + dz * dz);
        if (d <= inner || d >= reach) return 0f;
        float in = d >= rim ? 1f : (d - inner) / (rim - inner);
        float from = reach * (1f - FADE_SHARE);
        float out = d <= from ? 1f : (reach - d) / (reach - from);
        return Math.min(in, out);
    }
}
