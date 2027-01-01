// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

/**
 * Where the weather's clouds ({@link CloudRenderer}) are drawn from in a frame: from the game's own cloud call, as
 * always, or from a pass of this mod's own at the same point of the frame, tested pixel by pixel against Distant
 * Horizons' far terrain. Plain choices, apart from the game.
 *
 * <p>Why a pass of its own (round 318). Distant Horizons switches the game's Clouds option off at every launch (its
 * setting {@code overrideVanillaGraphicsSettings}, on unless the player turns it off), because the game's clouds are
 * drawn over its far terrain: that terrain is in none of the game's depth. With the option off the game never makes its
 * cloud call, and so never asks this mod for its clouds: a player with Distant Horizons saw no weather clouds at all,
 * without a shader pack. So while Distant Horizons draws, the clouds are drawn from the mod's own pass, right after the
 * particles where the game would draw them, whatever the option says; a mountain of its far terrain nearer than a cloud
 * hides the cloud there, and a cloud hides the far terrain behind it. The game's own call, if it is made, then draws
 * nothing more.</p>
 *
 * <p>Not under a shader pack, which draws its own clouds (or the game's, its own way); not with Fabulous graphics, whose
 * clouds have a target of their own (Distant Horizons turns it off too); not while Distant Horizons draws clouds of its
 * own (two kinds of cloud would fill the sky; since round 382 they are held off wherever the weather's are drawn, see
 * {@link #holdFarCloudsOff}); and not where its depth cannot be read this frame. In those cases the game's
 * call is left as it was: with the option on the clouds are drawn there, as before; with it off there are none, as
 * before, rather than clouds painted over the nearer mountains.</p>
 */
final class CloudPass {

    private CloudPass() {}

    /**
     * Whether the clouds are drawn from the mod's own pass this frame.
     *
     * <p>Also where Distant Horizons does not draw (round 382): where the Clouds option is off the game makes no cloud
     * call, and players saw the weather's rain falling out of a sky with no cloud in it, the deck it falls from never
     * drawn. Only where the clouds are {@link #wanted} for all the option is off (round 383): Distant Horizons switched it
     * off at launch, its own clouds on, and its far terrain is not drawn after all. The weather's clouds are drawn from
     * the mod's own pass then, with the game's own cloud shader. Under a shader pack and with Fabulous graphics the option
     * is left to say, as before.</p>
     *
     * @param ours        the weather's clouds are wanted here: the setting on, the sky told by the server, no ash hiding
     *                    them, and clouds {@link #wanted} at all
     * @param farTerrain  Distant Horizons is there and drawing its terrain
     * @param pack        a shader pack is in use
     * @param fabulous    the game draws with Fabulous graphics
     * @param farClouds   Distant Horizons draws clouds of its own
     * @param depthRead   its far terrain's depth can be read this frame
     * @param gameCalls   the game makes its own cloud call this frame: the Clouds option is on
     */
    static boolean own(boolean ours, boolean farTerrain, boolean pack, boolean fabulous, boolean farClouds, boolean depthRead,
                       boolean gameCalls) {
        if (!ours || pack || fabulous) return false;
        if (farTerrain) return !farClouds && depthRead;
        return !gameCalls;
    }

    /**
     * Whether clouds are wanted at all, by the game's Clouds option (round 383, the owner's rule). The option on: yes.
     * Off by the player's hand: no clouds, the weather's no more than the game's, and no pass of the mod's own. Distant
     * Horizons, though, switches it off by itself at every launch (its setting {@code overrideVanillaGraphicsSettings}, on
     * unless the player turns it off), so where it is there and does so, the option off says nothing of the player; its
     * own Clouds setting, the player's, says instead: on, the weather's clouds are drawn in place of its own; off, none.
     *
     * @param gameCalls       the Clouds option is on
     * @param farSwitchesOff  Distant Horizons is there and switches the option off by itself
     * @param playerFarClouds the player has Distant Horizons' own clouds on (as set, not as this mod holds them)
     */
    static boolean wanted(boolean gameCalls, boolean farSwitchesOff, boolean playerFarClouds) {
        return gameCalls || farSwitchesOff && playerFarClouds;
    }

    /**
     * Whether Distant Horizons' own clouds are held off: wherever the weather's clouds are drawn without a shader pack
     * (round 382). Its clouds are on unless the player turns them off, and while they were on the weather's clouds stood
     * aside for them (see {@link #own}): its clouds are a fixed field that knows nothing of the weather, so the rain fell
     * from its fair-weather layer or from no cloud at all. Held off through its API, never in its config file, and handed
     * back as the player has them where the weather's clouds are not drawn.
     *
     * <p>Never where the mod's pass cannot draw over its far terrain (round 383): its cloud shader not loaded, or its
     * depth not read lately. Held off then, its clouds left the sky with no cloud of either kind; handed back, they are
     * drawn as before round 382.</p>
     *
     * @param ours              the weather's clouds are wanted here
     * @param wanted            clouds are {@link #wanted} at all
     * @param pack              a shader pack is in use
     * @param fabulous          the game draws with Fabulous graphics
     * @param farTerrain        Distant Horizons is there and drawing its terrain
     * @param shaderReady       the mod's cloud shader for its far terrain is loaded
     * @param depthMissedLately its far terrain's depth could not be read lately when the pass asked for it
     */
    static boolean holdFarCloudsOff(boolean ours, boolean wanted, boolean pack, boolean fabulous, boolean farTerrain,
                                    boolean shaderReady, boolean depthMissedLately) {
        if (!ours || !wanted || pack || fabulous) return false;
        return !farTerrain || shaderReady && !depthMissedLately;
    }

    /**
     * Whether a frame's asking for Distant Horizons' depth counts as a miss (for {@link #holdFarCloudsOff}): asked and not
     * read, once it has drawn a frame in this level. Before its first frame there, at a join or in a new dimension, its
     * depth is missing as a matter of course, and counted then its own clouds came back for twenty seconds.
     *
     * @param asked   the pass asked for its depth this frame
     * @param read    the depth could be read
     * @param drawn   it has told of a frame drawn since the level now shown was first seen
     */
    static boolean countsMiss(boolean asked, boolean read, boolean drawn) {
        return asked && !read && drawn;
    }

    /**
     * Whether the clouds' back faces are left out: where the depth is clamped to the far plane (a short render distance)
     * every face past it has the same depth, and a cloud's paler top and far sides, drawn after its underside, were
     * painted over it, with a pale edge across a rain deck seen from below. The faces towards the eye are never the back
     * ones, so what is seen from outside the clouds stays whole. Not where the eye is among the clouds, whose own cloud
     * is then seen from inside, nor for the fast clouds, which have no top.
     *
     * @param clamp   the depth is clamped to the far plane
     * @param fancy   the clouds are drawn with tops and sides
     * @param eye     the eye's height
     * @param lowest  the lowest underside of the clouds drawn
     * @param highest the highest top of them
     */
    static boolean cullsBack(boolean clamp, boolean fancy, double eye, double lowest, double highest) {
        return clamp && fancy && (eye < lowest - 1.0 || eye > highest + 1.0);
    }
}
