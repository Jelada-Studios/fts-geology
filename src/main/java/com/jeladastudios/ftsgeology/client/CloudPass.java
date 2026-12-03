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
 * own, which the player chose there (two kinds of cloud would fill the sky); not where PMWeather is installed, whose own
 * clouds fill the sky and to which this mod's are yielded (compat/pmweather); and not where its depth cannot be read
 * this frame. In those cases the game's call is left as it was: with the option on the clouds are drawn there, as
 * before; with it off there are none, as before, rather than clouds painted over the nearer mountains.</p>
 */
final class CloudPass {

    private CloudPass() {}

    /**
     * Whether the clouds are drawn from the mod's own pass this frame.
     *
     * @param ours        the weather's clouds are wanted here: the setting on, the sky told by the server, no ash hiding them
     * @param pmWeather   PMWeather is installed, whose clouds this mod's are yielded to
     * @param farTerrain  Distant Horizons is there and drawing its terrain
     * @param pack        a shader pack is in use
     * @param fabulous    the game draws with Fabulous graphics
     * @param farClouds   Distant Horizons draws clouds of its own
     * @param depthRead   its far terrain's depth can be read this frame
     */
    static boolean own(boolean ours, boolean pmWeather, boolean farTerrain, boolean pack, boolean fabulous, boolean farClouds,
                       boolean depthRead) {
        return ours && !pmWeather && farTerrain && !pack && !fabulous && !farClouds && depthRead;
    }
}
