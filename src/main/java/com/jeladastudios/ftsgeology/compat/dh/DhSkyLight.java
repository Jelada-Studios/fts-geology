// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

/**
 * The sky light Distant Horizons is handed for a span of ground. Kept apart from {@link GeologyLodGenerator}, which
 * names Distant Horizons' classes, so that it can be tested without them.
 *
 * <p>Distant Horizons draws a span's top face with the span's own light, and reads that light as the light just over
 * the block: from a real chunk it takes it one block up, and its own rough generator gives dry ground full sky light
 * and a sea floor fifteen less the water over it. The far land here once gave the ground none at all. Distant Horizons
 * 3.3 lights again only what it holds at a block a column; everything coarser it keeps as sent, so in a single player
 * world the far plains, the plateaus and the dry valleys were drawn black at noon, while the water and the steep
 * mountain sides -- seen by faces that take their light elsewhere -- looked right (two players' reports,
 * November 2026).</p>
 */
public final class DhSkyLight {

    /** Full sky light. */
    static final int SKY = 15;

    private DhSkyLight() {}

    /**
     * The sky light over ground with {@code depth} blocks of water on it: full on dry ground, a level less for every
     * block of water, none under fifteen or more.
     */
    public static int ground(int depth) {
        return Math.max(0, SKY - Math.max(0, depth));
    }
}
