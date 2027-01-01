// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

/**
 * The numbers behind the mod's Roman building materials: quicklime and pozzolana set together into Roman concrete, and
 * tuff and pumice are light stones to build with.
 *
 * <h2>Roman concrete</h2>
 * The Romans' {@code opus caementicium} was lime burnt from limestone, mixed with the volcanic ash dug at Pozzuoli on
 * the Bay of Naples (pozzolana), and rough stones (the {@code caementa}) laid in it. Lime mortar alone sets slowly,
 * as it takes up the air's carbon dioxide; with the ash it reacts with water and sets hard, even under the sea --
 * Vitruvius wrote of harbour piers poured into the water, and the piers of Caesarea and the dome of the Pantheon still
 * stand. Its walls came through two thousand years of the earthquakes of Italy and the Levant better than the stone
 * and brick round them, so it stands the shaking in this mod one class past ordinary concrete
 * ({@link #RESISTANT_SHIFT}), carries more over it ({@link #RESISTANT_LOAD}) and vaults further over open air
 * ({@link #RESISTANT_SPAN}).
 *
 * <h2>Light stone</h2>
 * Tuff, the ash of an eruption welded into rock, weighs about 1.5 tonnes a cubic metre against 2.6 for ordinary stone;
 * pumice, lava frothed into glass, 0.6 to 0.9. Naples and Pompeii are built of tuff, and the Pantheon's dome grades up
 * from heavy stone in its concrete at the foot to pumice at the crown. A wall of light stone weighs less on what carries
 * it ({@link #LIGHT}, {@link #LIGHTEST}), and a roof of it spends less of its strength holding itself up, so it carries
 * a layer or two more ash ({@link #ashHolds}).
 *
 * <p>Nothing here reads the world: the numbers and the two small rules are pure, so they are tested on their own.</p>
 */
public final class BuildingMaterials {

    private BuildingMaterials() {}

    /** Share of an ordinary stone's weight: tuff (about 1.5 t/m3 against 2.6) and pumice (about 0.6-0.9). */
    public static final double LIGHT = 0.6, LIGHTEST = 0.35;
    /** What a column of Roman concrete carries unshaken, blocks: between stone's 240 cap and obsidian's 800. */
    public static final double RESISTANT_LOAD = 400;
    /** How far out a Roman concrete vault reaches over open air, unshaken: arches and domes. */
    public static final int RESISTANT_SPAN = 8;
    /** Degrees of Mercalli later than rubble the resistant class comes to the same damage (timber's). */
    public static final double RESISTANT_SHIFT = 3.0;

    /** Random ticks one block gets in a game day at randomTickSpeed 1: 24000 / 4096. */
    public static final double RANDOM_TICKS_PER_DAY_AT_ONE = 24000.0 / 4096.0;

    /**
     * The chance per random tick that a mix out of water sets, for a mean of {@code days} game days at this
     * randomTickSpeed: 0 when days or speed is 0, at most 1. A block of a ticked section gets on average
     * {@code speed * 24000 / 4096} random ticks a game day, so one chance in that many times {@code days} sets it, on
     * average, in {@code days}.
     */
    public static double cureChance(double days, int randomTickSpeed) {
        if (days <= 0 || randomTickSpeed <= 0) return 0.0;
        return Math.min(1.0, 1.0 / (RANDOM_TICKS_PER_DAY_AT_ONE * randomTickSpeed * days));
    }

    /**
     * How many layers of ash a roof carries: by its strength as before (2 / 4 / 6 / 8 at strength {@code <= 6},
     * {@code <= 48}, {@code <= 120}, more), one layer more for light stone and two for the lightest, which spend less of
     * their strength holding themselves up; half in the rain, since wet ash weighs about twice what dry ash does, and at
     * least 1. Strength 800 or more is handled by the caller (never gives way).
     *
     * @param weight the block's share of an ordinary stone's weight: 1 for ordinary blocks, {@link #LIGHT},
     *               {@link #LIGHTEST}
     */
    public static int ashHolds(double strength, double weight, boolean wet) {
        int t = strength <= 6 ? 2 : strength <= 48 ? 4 : strength <= 120 ? 6 : 8;
        if (weight <= LIGHTEST) t += 2;
        else if (weight < 1.0) t += 1;
        return wet ? Math.max(1, t / 2) : t;
    }

    /**
     * The chance a mined block of tuff gives up a lump of pumice besides itself: the configured chance, raised by half
     * of it for each level of Fortune on the tool (so 4 % becomes 6, 8 and 10 %), at most 1.
     */
    public static double withFortune(double base, int fortune) {
        if (base <= 0) return 0.0;
        return Math.min(1.0, base * (1.0 + 0.5 * Math.max(0, fortune)));
    }
}
