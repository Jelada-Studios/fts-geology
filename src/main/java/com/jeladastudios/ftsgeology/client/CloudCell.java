// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * One cell of the weather's cloud field ({@link CloudRenderer}): how thick it is and how soft its patch's rim. Plain
 * sums, apart from the game.
 *
 * <p>Round 392: seen from a high mountain under Distant Horizons the cells stood as great boxes in steps, ten to twenty
 * blocks thick and a thunderstorm's sixty more. Now they are near vanilla's twelve by four, and a patch's rim thins out
 * over its edge cells, so its outline is soft rather than a box's hard line. Which cells hold cloud is as before.</p>
 */
final class CloudCell {

    private CloudCell() {}

    /**
     * How thick a cell of cloud is, blocks (round 392): near vanilla's four-block layer, a little more in its patch's
     * middle. Fair-weather heaps rise in low domes, a low's deck a few blocks more, and a thunderstorm's towers higher
     * still. Seen from a high mountain the earlier cells, ten to twenty blocks thick and a storm's sixty more, stood as
     * great boxes in steps.
     *
     * @param depth how far inside its patch the cell lies, 0 at the edge, about 1 well in
     * @param dark  how dark the sky's deck is, 0 to 1 (over 0.35 a low's deck)
     * @param tower how much of a thunderstorm's tower stands here, 0 to 1
     */
    static float thickness(float depth, float dark, float tower) {
        float in = Math.min(depth, 1.5f);
        float thick = (dark > 0.35f ? 4f + 4f * in : 4f + 2.5f * in) + tower * 16f * Math.min(depth, 2f);
        return Math.min(thick, 40f);
    }

    /**
     * How much of a cloud's colour is left at a corner of its cell, by how many of the four cells round that corner hold
     * cloud (round 392): all of it inside a patch, less at its edge and least at a lone cell's corners, so a patch's rim
     * is soft rather than a hard box's line. Inside a patch nothing is thinned: thinned all over, an overcast deck showed
     * the blue sky through it.
     *
     * @param filled how many of the four cells round the corner hold cloud, 1 to 4
     */
    static float edgeAlpha(int filled) {
        return EDGE[Math.max(0, Math.min(4, filled))];
    }

    private static final float[] EDGE = {0f, 0.55f, 0.75f, 0.9f, 1f};
}
