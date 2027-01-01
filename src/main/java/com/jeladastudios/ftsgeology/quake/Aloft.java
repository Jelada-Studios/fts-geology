// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import net.minecraft.world.entity.player.Player;

/**
 * Whether a player is up in the air of their own accord, and so out of a quake's reach: flying (creative or spectator
 * flight) or gliding on an elytra. The ground's shaking comes up through what stands on it, and a player off it is not
 * shaken: no swaying view, no knocking about, nothing slowed. One jumping or falling is off the ground only a moment and
 * comes down into it, and one riding is carried by something that stands on it, so they stay shaken as before. A
 * spectator is always flying and counts as aloft whatever the flag says: no shaken view, no shoves, no slowed flight.
 *
 * <p>Read on both sides: the server leaves such a player out of the shaking it sends and the shoves it gives, and the
 * client keeps its view still under ground shaking already sent, for a player who takes off while it lasts.</p>
 */
public final class Aloft {

    private Aloft() {}

    /** Whether a player is aloft (see the class): flying, or gliding on an elytra. False for no player; true for a spectator. */
    public static boolean of(Player p) {
        return p != null && aloft(p.getAbilities().flying, p.isFallFlying(), p.isSpectator());
    }

    /** The rule itself, on what the player is doing: a spectator, flying or gliding is aloft; anything else is not. */
    static boolean aloft(boolean flying, boolean gliding, boolean spectator) {
        return spectator || flying || gliding;
    }
}
