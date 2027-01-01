// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import com.jeladastudios.ftsgeology.weather.StoneShelter;

/**
 * How a heated room feels in Tough As Nails (round 277, step 2): the small rules of the radiator's player modifier in
 * {@code compat.ToughAsNailsTemperature}, as pure arithmetic over a grid of cells so they can be tested without a
 * world.
 *
 * <p>Why not Tough As Nails' own heaters. Its block tag {@code toughasnails:heating_blocks} would take the radiator with
 * no code at all, since a tagged block counts while its {@code lit} is true, and the radiator has one. But a heater in
 * that tag is a campfire to it: one step warmer for every heater together, whatever the weather, so a hot radiator
 * would make a player hot in a warm biome or a Serene Seasons summer; it needs no closed room, so a radiator outdoors
 * would warm like a fire; it never gives a second step for heat to spare; and no switch of ours could turn it off. So
 * the radiator is left out of the tag, and the modifier here gives the steps itself.</p>
 *
 * <p>The rule. A player standing in a closed room (the stone house's own look round,
 * {@code StoneShelter.Tally.enclosed()}) with a hot radiator within {@code heatingWarmthReach} blocks that the player can see ({@link #sees}) is
 * one step warmer, two when the radiator's exchanger has heat to spare ({@link #warm}), and never past warm: a heated
 * room carries a cold player through the winter and never makes anyone hot. A room already at neutral is warmed one
 * step, to warm, as a room with a heater on is warm whatever the weather (round 278: a tuff house had taken a cold
 * night to neutral first, the radiators then gave nothing, and the room felt as if it were not heated at all). The
 * modifier runs after the stone house, so an icy night in a tuff house with ample heat comes to warm: the house takes
 * icy to cold, the radiators cold to warm, three steps in all.</p>
 *
 * <p>"Can see" keeps a radiator in the next room, or behind a one-block wall, from warming this one: the radiator index
 * is a box and knows nothing of walls. A straight line from the player's feet or head to the radiator, or to the cell
 * on top of it (a radiator set in the floor), must pass only through cells that do not close a room, the same cells
 * the look round counts as open: air, carpets, torches, chests, beds, fences, open doors.</p>
 */
public final class RadiatorWarmth {

    private RadiatorWarmth() {}

    /** The most steps a heated room gives: two, with heat to spare. */
    public static final int MOST = 2;
    /** The grace mark in a {@link #next} state: the one look of grace has been used. */
    static final int GRACE = 4;

    /**
     * Tough As Nails' level in a room kept by radiators of heat {@code heat} (1 hot, 2 with heat to spare, 0 none):
     * that many steps warmer, warm at the most; a level at warm or above, or no heat, is left as it is.
     */
    public static int warm(int level, int heat) {
        int steps = Math.max(0, Math.min(MOST, heat));
        if (steps == 0 || level >= StoneShelter.WARM) return level;
        return Math.min(StoneShelter.WARM, level + steps);
    }

    /** The parts of a packed warmth ({@link #pack}): the stone house, the heated room's heat (two bits), the ground. */
    public static final int HOUSE_BIT = 1, HEAT_SHIFT = 1, GEO_BIT = 8;

    /**
     * What warms a player by our hand, packed for the client's thermometer (round 278): the stone house eases the
     * level, {@code heat} (0 to 2) is the heated room's, {@code geo} the geothermal ground's step.
     */
    public static int pack(boolean house, int heat, boolean geo) {
        return (house ? HOUSE_BIT : 0) | (Math.max(0, Math.min(MOST, heat)) << HEAT_SHIFT) | (geo ? GEO_BIT : 0);
    }

    /**
     * Tough As Nails' level with a packed warmth laid on it, in the order the server's player modifiers take them: the
     * stone house one step toward neutral, then the heated room ({@link #warm}), then the geothermal ground one step
     * warmer while under warm. The thermometer in the player's hand shows this.
     */
    public static int shown(int level, int bits) {
        if ((bits & HOUSE_BIT) != 0 && level != StoneShelter.NEUTRAL) level = StoneShelter.towardNeutral(level);
        level = warm(level, (bits >> HEAT_SHIFT) & 3);
        if ((bits & GEO_BIT) != 0 && level < StoneShelter.WARM) level++;
        return level;
    }

    /**
     * The heat felt after one more look, so that a player stepping through a doorway does not start Tough As Nails'
     * change delay over and over: a look that finds heat takes it at once; a look that finds none keeps the last heat
     * one look more (the grace), and only then lets it go. {@code state} is the last answer of this method, 0 at the
     * start; the heat in it is {@link #heat}.
     */
    public static int next(int state, int found) {
        if (found > 0) return Math.min(MOST, found);
        int had = heat(state);
        if (had > 0 && (state & GRACE) == 0) return had | GRACE;
        return 0;
    }

    /** The heat in a {@link #next} state: 0, 1 or 2. */
    public static int heat(int state) {
        return state & 3;
    }

    /** Whether a cell closes a room, relative to the player's feet. */
    @FunctionalInterface
    public interface Cells {
        boolean closes(int dx, int dy, int dz);
    }

    /**
     * Whether the player sees a radiator {@code rx, ry, rz} from the feet: a clear line from the feet or the head
     * (one up) to the radiator itself, or to the cell on top of it when that cell is open too. At most four lines,
     * each no longer than the radiator is far, and the first clear one ends the look.
     */
    public static boolean sees(Cells cells, int rx, int ry, int rz) {
        for (int oy = 0; oy <= 1; oy++) {
            if (clear(cells, 0, oy, 0, rx, ry, rz, false)) return true;
        }
        for (int oy = 0; oy <= 1; oy++) {
            if (clear(cells, 0, oy, 0, rx, ry + 1, rz, true)) return true;
        }
        return false;
    }

    /**
     * Whether the cells on the straight line from one cell to another close nothing: every cell after the first, up
     * to the last one ({@code withEnd}) or short of it. The line takes one cell for each block along its longest axis,
     * the others rounded to the nearest cell, so a line of n blocks reads at most n cells. The first cell is not read:
     * it is where the player stands.
     */
    public static boolean clear(Cells cells, int fx, int fy, int fz, int tx, int ty, int tz, boolean withEnd) {
        int dx = tx - fx, dy = ty - fy, dz = tz - fz;
        int n = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        if (n == 0) return !withEnd || !cells.closes(fx, fy, fz);
        int last = withEnd ? n : n - 1;
        for (int i = 1; i <= last; i++) {
            int x = fx + along(dx, i, n), y = fy + along(dy, i, n), z = fz + along(dz, i, n);
            if (cells.closes(x, y, z)) return false;
        }
        return true;
    }

    /** {@code d * i / n} rounded to the nearest whole number, halves rounded up. */
    static int along(int d, int i, int n) {
        return Math.floorDiv(2 * d * i + n, 2 * n);
    }
}
