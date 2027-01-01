// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

/**
 * What may take the place of a volcanic ash layer ({@link VolcanicAshBlock#canBeReplaced}), kept apart from the block so
 * it can be tested without the game.
 *
 * <p>More ash, from a player's hand, deepens it, as snow does. Anything else placed there takes the place of a single
 * layer only, as with snow. And a block coming down as a falling block takes the place of any depth of ash: a falling
 * block comes to rest on the ash's own surface, inside the ash's cell, and the game sets it down in that cell or not at
 * all. Refused, it came back as an item: a volcano's bombs, coming down by the hundred on the ash of their own eruption,
 * left the flanks strewn with basalt items for the server to track. Now a bomb sinks into the ash and lies there as a
 * block, as it does on bare ground.</p>
 */
public final class AshPlacing {

    private AshPlacing() {}

    /**
     * Whether ash {@code layers} deep (1 to 8) gives way to what is being placed. {@code ashInHand}: more ash, from an
     * item; {@code clickedOnIt}: placed by clicking the ash itself rather than the block beside it, then
     * {@code fromAbove}: on its top face; {@code fallingBlock}: a falling block landing in its cell.
     */
    public static boolean replaceable(int layers, boolean ashInHand, boolean clickedOnIt, boolean fromAbove,
                                      boolean fallingBlock) {
        if (ashInHand && layers < 8) return !clickedOnIt || fromAbove;
        if (fallingBlock) return true;
        return layers == 1;
    }
}
