// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

/**
 * Whether a lake goes down a block in a drought or in the rivers' dry season, asked of the lake and not of its columns.
 *
 * <p>The upkeep of the waters ({@link RiverRepair}) looks over the chunks near a player and no others. Each chunk taken
 * down for itself, a lake wider than that reach stood in two levels: the water round the player a block under the rest,
 * and a straight wall of water across the lake along the edges of the chunks, which stayed there once the player had gone.
 * A lake is one water. It goes down whole, all its chunks in one look, or it does not go down.</p>
 *
 * <ul>
 *   <li>A lake no more than {@link #MOST} blocks either way goes down and comes back when every chunk it lies in is
 *   loaded. While some of them are not, its water is left as it stands.</li>
 *   <li>A wider one keeps its level the whole year round: it has the water for it. Where one was left in two levels it
 *   fills from the water beside, as after any loss.</li>
 * </ul>
 */
final class LakeFall {

    private LakeFall() {}

    /** The widest a lake may be, in blocks along x or z, to go down whole: ten chunks, loaded round one player. */
    static final int MOST = 160;

    /** What the upkeep does with a lake's water. */
    enum Level {
        /** Laid at the lake's own level. */
        FULL,
        /** Taken down a block. */
        LOW,
        /** Left as it stands until the whole lake is loaded. */
        LEAVE
    }

    /** Whether a lake lying in {@code box} (least x and z, greatest x and z) is small enough to go down whole. */
    static boolean whole(int[] box) {
        return box != null && box[2] - box[0] < MOST && box[3] - box[1] < MOST;
    }

    /** The level a lake is kept at: {@code dry} in a drought or a dry season, {@code loaded} with all its chunks there. */
    static Level level(int[] box, boolean dry, boolean loaded) {
        if (!whole(box)) return Level.FULL;
        return !loaded ? Level.LEAVE : dry ? Level.LOW : Level.FULL;
    }
}
