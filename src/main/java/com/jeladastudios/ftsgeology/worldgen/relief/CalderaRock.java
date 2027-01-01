// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.OreFilter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The rock under Yellowstone's caldera from its magma lens up to the ground (CALDERA_CAVES). The lens lay on the
 * world's floor with the country's cold deepslate two blocks over it, and nothing between it and the hot ground above
 * said they were one system. Now the rock tells it:
 *
 * <ul>
 * <li>a <b>contact aureole</b> over the lens: its own chilled crust shot through with veins of magma, then rock baked
 * dark, then rock bleached by the fluids driven off it, with veins of silica and sulphur, fading out upward in
 * tongues;</li>
 * <li><b>upflow zones</b>: under the hot fields of the caldera's floor (HotCrust) and under its geyser basins the rock
 * is altered all the way up from the lens, the path the hot water takes, so a shaft sunk in a hot field goes through
 * rotted, veined rock from the grass to the magma.</li>
 * </ul>
 *
 * <p>Laid with the chunk's fill, so the caves are cut through it after and the ores find it as they find any rock.
 * Pure: the zone and the rock of a block from the numbers of its column and the block's own noise.</p>
 */
public final class CalderaRock {

    private CalderaRock() {}

    /** What a block is to the system. */
    public static final byte PLAIN = 0, CRUST = 1, BAKED = 2, BLEACHED = 3, UPFLOW = 4;
    /** What it is made of; {@link #KEEP} leaves the country's own rock. */
    public static final byte KEEP = 0, MAGMA = 1, BASALT = 2, SMOOTH_BASALT = 3, BLACKSTONE = 4, ALTERED = 5, SINTER = 6,
            SULFUR = 7;

    /** How far over the lens's top each shell of the aureole reaches, blocks, before its contact is made uneven. */
    static final int CRUST_TOP = 2, BAKED_TOP = 8, BLEACHED_TOP = 25;
    /** The most the unevenness adds to the aureole's reach: over this no column without an upflow is asked about. */
    public static final int REACH = BLEACHED_TOP + 8;
    /** How far over {@link HotCrust#HOT_EDGE} a field's heat makes its upflow whole, and the same for a basin's. */
    static final double FIELD_FULL = 0.12, BASIN_FROM = 0.45, BASIN_FULL = 0.2;
    /** The strength from which the rock just under the ground is rotted too (Lithology's altered beds). */
    public static final double SURFACE_FROM = 0.5;

    /**
     * How strongly a column stands in an upflow zone, 0 outside one to 1 in its middle.
     *
     * @param ring    the caldera's ring at the column, 1 at its wall
     * @param hot     the hot fields' own noise (HotCrust.hot)
     * @param thermal the geyser basins' heat (ReliefYellowstone.thermal)
     */
    static double upflow(double ring, double hot, double thermal) {
        double in = 1.0 - ReliefGround.smooth((ring - 0.8) / 0.1);
        if (in <= 0) return 0;
        double field = (hot - HotCrust.HOT_EDGE) / FIELD_FULL, basin = (thermal - BASIN_FROM) / BASIN_FULL;
        return in * Math.max(0.0, Math.min(1.0, Math.max(field, basin)));
    }

    /** The same read for a column of the world; 0 with no caldera in reach. */
    public static double upflowAt(int x, int z) {
        double[] l = ReliefYellowstone.local(x, z);
        if (l == null || l[2] >= 0.9) return 0;
        double hot = HotCrust.hot(Relief.seed(), x, z);
        // A field at its full heat needs no word from the basins.
        double thermal = hot - HotCrust.HOT_EDGE >= FIELD_FULL ? 0 : ReliefYellowstone.thermal(x, z);
        return upflow(l[2], hot, thermal);
    }

    /**
     * The zone a block lies in.
     *
     * @param gap  blocks over the lens's top, 1 for the block that lies on it; a large number with no lens under
     * @param up   the column's upflow strength
     * @param lump the block's own noise, -1 to 1, a few blocks across: the contacts wander by it
     */
    static byte zone(int gap, double up, double lump) {
        if (gap <= CRUST_TOP + (lump > 0.3 ? 1 : 0)) return CRUST;
        if (gap <= BAKED_TOP + 3.0 * lump) return BAKED;
        if (gap <= BLEACHED_TOP + 8.0 * lump) return BLEACHED;
        // An upflow's edge in tongues, its middle whole.
        return up > 0 && up + 0.45 * lump > 0.4 ? UPFLOW : PLAIN;
    }

    /**
     * What a block of a zone is.
     *
     * @param gap   blocks over the lens's top
     * @param lump  the noise {@link #zone} was given
     * @param vein  a noise that is steep and narrow, -1 to 1: its zero crossings are the veins
     * @param vein2 a second, of another grain
     * @param roll  0 to 1, the same over a cell of two blocks
     */
    static byte rock(byte zone, int gap, double lump, double vein, double vein2, double roll) {
        double v = Math.abs(vein), w = Math.abs(vein2);
        switch (zone) {
            case CRUST:
                // Magma still in the cracks of its own crust, thicker right on the lens.
                if (v < (gap <= 1 ? 0.16 : 0.09)) return MAGMA;
                return roll < 0.55 ? BASALT : roll < 0.8 ? SMOOTH_BASALT : BLACKSTONE;
            case BAKED:
                if (gap <= 5 && v < 0.035) return MAGMA;
                // In bodies, not speckle: the lump decides, the roll only breaks their edges.
                double b = lump + 0.3 * (roll - 0.5);
                return b > 0.3 ? BASALT : b < -0.45 ? SMOOTH_BASALT : BLACKSTONE;
            case BLEACHED:
            case UPFLOW:
                if (v < 0.028) return SINTER;
                if (w < 0.012) return SULFUR;
                // A sound body of the country's rock here and there, more of them far from the heat.
                double sound = zone == UPFLOW ? 0.5 : 0.62 - 0.012 * Math.max(0, gap - BAKED_TOP);
                return vein2 > sound ? KEEP : ALTERED;
            default:
                return KEEP;
        }
    }

    /**
     * The block at a place under the caldera, or null where the country's own rock stays.
     *
     * @param gap blocks over the lens's top; a large number with no lens under the column
     * @param up  the column's upflow strength ({@link #upflowAt})
     */
    public static BlockState at(int x, int y, int z, int gap, double up) {
        if (gap > REACH && up <= 0) return null;
        double lump = ValueNoise.noise3D(x + 1777, y, z - 2903, 7.0, 6.0);
        byte zone = zone(gap, up, lump);
        if (zone == PLAIN) return null;
        double vein = ValueNoise.noise3D(x - 613, y, z + 389, 3.5, 9.0);
        double vein2 = zone == CRUST || zone == BAKED ? 0 : ValueNoise.noise3D(x + 4409, y, z + 157, 5.0, 12.0);
        double roll = SeedHash.rand01(SeedHash.hash(0x0CA1DE7AL, x >> 1, z >> 1, y >> 1));
        byte r = rock(zone, gap, lump, vein, vein2, roll);
        // Native sulfur the pack has turned off (disabledOres): the vein is the bleached rock round it. Asked only of a
        // sulfur vein, so every other block of the aureole pays nothing for the question.
        if (r == SULFUR && OreFilter.disabled(States.OF[SULFUR])) r = ALTERED;
        return States.OF[r];
    }

    /** The blocks, looked up once they exist. */
    private static final class States {
        static final BlockState[] OF = {
                null,
                Blocks.MAGMA_BLOCK.defaultBlockState(),
                Blocks.BASALT.defaultBlockState(),
                Blocks.SMOOTH_BASALT.defaultBlockState(),
                Blocks.BLACKSTONE.defaultBlockState(),
                ModBlocks.ALTERED_RHYOLITE.get().defaultBlockState(),
                ModBlocks.SINTER.get().defaultBlockState(),
                ModBlocks.NATIVE_SULFUR.get().defaultBlockState()};
    }
}
