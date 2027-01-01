// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.blockentity;

/**
 * What a geothermal turbine makes, as pure arithmetic on what its survey of the ground read (round 276).
 *
 * <h2>A well</h2>
 * A turbine on a string of well casing makes the configured least over the faintest heat round the string's foot, and
 * the configured most from {@link GeothermalTurbineBlockEntity#HEAT_FULL} on, straight between. Where the foot reaches
 * a hot spring's own chamber, the spring's age counts too: a bare vent that has only just reached daylight gives a
 * fifth of what a spring that has finished growing gives, and each stage between a step more.
 *
 * <h2>A geyser</h2>
 * A turbine set on a geyser's vent caps it, and the geyser's steam goes through the turbine instead of up into the
 * air. Two things set how much:
 * <ul>
 *   <li><b>Its size.</b> The smallest geyser (magnitude 5) is worth one well at full heat, the largest (magnitude 20,
 *       an Old Faithful) the configured number of them, three by default, and those between straight between. The
 *       scale runs on the magnitude, not the size class, so no step at 7/8 or 12/13 surprises anyone.</li>
 *   <li><b>Its pressure.</b> A capped geyser does not build steam over an eruption's worth: its latent steam is let
 *       off every second, so it settles at what its water and its heat hold, {@code T(V + min(V, T/boil))/room}. The
 *       share is that pressure now over the same figure at the hottest a chamber gets. Nothing under the boil, about a
 *       fifth at it, all of it once the chamber is at its hottest; it does not depend on the chamber's room, since the
 *       room divides both.</li>
 * </ul>
 *
 * <h2>A shaft</h2>
 * Where Create is installed, a crankshaft on the turbine's top turns a shaft from the same store the Forge Energy
 * leaves from, and the shaft is paid first: what it asked for on its last draw is held back in the store, and the
 * neighbours that take FE get only what is over that. A shaft that has not drawn for a couple of ticks is gone, and
 * nothing is held back for it.
 *
 * <p>No Minecraft here, only {@link Math}, so the tests run without the game.</p>
 */
public final class TurbineOutput {

    private TurbineOutput() {}

    /** Below this many blocks of water a chamber gives no steam to speak of. */
    public static final double DRY_WATER = 1.0;
    /**
     * The least a turbine hands any one neighbour, or lets any one taker draw, in a call: what Electrodynamics' copper
     * wire carries at the turbine's 120 V.
     */
    public static final int PUSH_FLOOR = 2_000;

    /** A well at a heat: {@code min} over the faintest, {@code max} from {@code heatFull} on, straight between. */
    public static double wellFe(double heat, int min, int max, double heatFull) {
        if (heat <= 0) return 0;
        int lo = Math.min(min, max);
        double t = heatFull <= 0 ? 1.0 : Math.min(1.0, heat / heatFull);
        return lo + (max - lo) * t;
    }

    /**
     * How many wells at full heat a geyser sends through a turbine: its size times its steam share. One the world made
     * ({@code natural}) never gives less than one well, as every geyser gave before round 276, so a turbine already
     * capping a slow-heating geyser in a played world keeps what it made; its size and steam only add to that. A
     * player's rig follows its steam alone, and a dead geyser ({@code dead}: buried, retired, switched off) gives none.
     */
    public static double geyserShare(double factor, double steam, boolean natural, boolean dead) {
        if (dead) return 0;
        double share = Math.max(0, factor) * Math.max(0, steam);
        return natural ? Math.max(1.0, share) : share;
    }

    /**
     * How many wells at full heat a geyser of this magnitude is worth: one at the smallest, {@code largest} at the
     * largest, straight between, and clamped to those two outside them.
     */
    public static double sizeFactor(int magnitude, int min, int max, double largest) {
        if (max <= min) return largest;
        double t = Math.max(0.0, Math.min(1.0, (magnitude - min) / (double) (max - min)));
        return 1.0 + (largest - 1.0) * t;
    }

    /**
     * The share of its full steam a capped geyser sends through: its pressure now over the pressure its chamber, capped,
     * holds at the hottest it gets. None under the boil, in a dry chamber or a chamber with no room.
     */
    public static double steamShare(double pressure, double temperatureC, double water, double room,
                                    double boiling, double hottest) {
        if (water < DRY_WATER || temperatureC < boiling || room <= 0) return 0.0;
        if (hottest <= boiling || boiling <= 0) return 1.0;
        double full = hottest * (water + Math.min(water, hottest / boiling)) / room;
        return full <= 0 ? 0.0 : Math.max(0.0, Math.min(1.0, pressure / full));
    }

    /** How far a spring has grown towards its own last stage: a bare vent a fifth (of four stages), a grown spring all. */
    public static double springShare(int stage, int maxStage) {
        int top = Math.max(1, maxStage);
        int s = Math.max(0, Math.min(top, stage));
        return (1.0 + s) / (1.0 + top);
    }

    /** One turbine's part of what the reservoir gives, shared among the turbines drawing on it: rounded, then shared. */
    public static int shared(double full, int sharing) {
        return (int) Math.round(Math.max(0.0, full)) / Math.max(1, sharing);
    }

    /**
     * The most that leaves it in one call, pushed or drawn: {@link #PUSH_FLOOR}, which an Old Faithful at the default
     * settings stays under, or all it makes where a config makes it more, so a high setting never strands energy in
     * the buffer while one taker could take it all.
     */
    public static int pushLimit(int perTick) {
        return Math.max(PUSH_FLOOR, perTick);
    }

    /**
     * When a turbine's shaft last drew, for one whose shaft never has: far enough back that no grace reaches it, and
     * near enough to nothing that the game time less it never overflows (a {@link Long#MIN_VALUE} there would).
     */
    public static final long SHAFT_NEVER = -1_000L;

    /** Whether a shaft that last drew at {@code lastDraw} still counts as coupled at {@code now}. */
    public static boolean shaftCoupled(long now, long lastDraw, int grace) {
        long since = now - lastDraw;
        return since >= 0 && since <= grace;
    }

    /** What the store holds back for a shaft: what it asked for, no more than the store holds, and none once it is gone. */
    public static int reserve(boolean coupled, int asked, int capacity) {
        return coupled ? Math.max(0, Math.min(asked, capacity)) : 0;
    }

    /** What may leave the store for anything but the shaft: what it holds over what is held back. */
    public static int spare(int stored, int reserve) {
        return Math.max(0, stored - Math.max(0, reserve));
    }
}
