// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts;
import com.jeladastudios.ftsgeology.worldgen.terrain.BeltShift;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.tree.WoodStands.Kind;
import net.minecraft.world.level.biome.Climate;

/**
 * What the relief world's climate, heights and slopes are to the woods that turn ({@link WoodStands}).
 *
 * <p>The ground asked is the broad one ({@link ReliefGround#coarseAt}): the mountain sides without the valleys cut in
 * them, a function of the place that every thread gets the same from and that no tile stands behind, so a search for the
 * biome kilometres out costs no more than the climate does.</p>
 *
 * @param sampler the climate's; whichever one a caller has, they say the same of a place
 */
public record WoodLand(Climate.Sampler sampler, int sea) implements WoodStands.Country {

    /** The dampest a larch's country may be: it is a tree of cold, sunny, inland mountains. */
    static final double LARCH_WET = 0.35;
    /** The warmest the lowland round each wood may be over the year, degrees Celsius: neither stands over a savanna. */
    private static final double LARCH_WARM = 14, AUTUMN_WARM = 15.5;
    /** How far either way a slope is read, and the mountain a larch forest needs, in blocks. */
    private static final int SLOPE = 64, SIDE = 160;

    @Override
    public boolean sure() {
        return !ReliefYellowstone.unsure();
    }

    @Override
    public double uphill(int x, int z) {
        return StrictMath.atan2(rise(x, z, 0, SLOPE), rise(x, z, SLOPE, 0));
    }

    /** How much the ground climbs from one side of a place to the other, in blocks. */
    private static double rise(int x, int z, int dx, int dz) {
        return ReliefGround.coarseAt(x + dx, z + dz) - ReliefGround.coarseAt(x - dx, z - dz);
    }

    @Override
    public double middle(Kind kind, int x, int z) {
        double y = ReliefGround.coarseAt(x, z);
        if (y < sea + 8) return 0;
        ColumnClimate.At c = ColumnClimate.warmth(sampler, x, z);
        double summer = summer(c, y, x, z);
        // The middle of a larch forest lies half way up between the foot and the tree line; an autumn wood's in the
        // climate of oak and maple, in the hills over the plain rather than on it.
        double fit = kind == Kind.LARCH ? BigTrees.band(summer, 10, 14, 1.5) : BigTrees.band(summer, 14, 18.5, 1.5)
                * BigTrees.up(c.humidity(), 0.05, 0.4);
        if (fit <= 0 || quiet(x, z) < 1 || spreads(kind, x, z) < 0.6) return 0;
        double gx = rise(x, z, SLOPE, 0), gz = rise(x, z, 0, SLOPE), slope = Math.hypot(gx, gz) / (2 * SLOPE);
        if (kind == Kind.AUTUMN) return fit * BigTrees.up(slope, 0.10, 0.14) * BigTrees.down(slope, 0.5, 0.2);
        fit *= BigTrees.up(slope, 0.17, 0.12) * BigTrees.down(slope, 0.8, 0.3) * BigTrees.up(BeltShift.sunny(x, z), 0.35, 0.3);
        if (fit <= 0) return 0;
        // A mountain side, not a bank: the ground climbs on over it and falls away under it.
        double s = 1 / Math.max(1e-6, Math.hypot(gx, gz));
        int ux = (int) Math.round(gx * s * SIDE), uz = (int) Math.round(gz * s * SIDE);
        return fit * BigTrees.up(rise(x, z, ux, uz), 52, 40);
    }

    @Override
    public double spreads(Kind kind, int x, int z) {
        // Yellowstone's plateau is lodgepole pine and nothing else.
        if (ReliefYellowstone.climateWeight(x, z) > 0) return 0;
        ColumnClimate.At c = ColumnClimate.warmth(sampler, x, z);
        double land = kind == Kind.LARCH ? BigTrees.down(c.humidity(), LARCH_WET, 0.2) * BigTrees.down(c.yearAtSea(), LARCH_WARM, 4)
                : BigTrees.up(c.humidity(), -0.35, 0.15) * BigTrees.down(c.yearAtSea(), AUTUMN_WARM, 3);
        if (land > 0) land *= quiet(x, z);
        if (land <= 0) return 0;
        if (kind == Kind.LARCH) {
            // The shaded side of the mountain is the spruces'; level ground at its foot goes with the sunny side.
            land *= BigTrees.up(BeltShift.sunny(x, z), -0.25, 0.35);
            if (land <= 0) return 0;
        }
        double summer = summer(c, ReliefGround.coarseAt(x, z), x, z);
        // Down to the foot of the mountain and no farther out into the plain. Upwards the belts end it.
        return land * (kind == Kind.LARCH ? BigTrees.down(summer, 16.5, 1.2) : BigTrees.band(summer, 13.2, 19.5, 1));
    }

    /**
     * 1 off the volcanoes' country, 0 well inside it. No big tree stands on a large volcano's ground, and a wood that fell
     * on an arc was a biome of its name without one tree. By the arc's and the graben's own fields, as the volcanoes are
     * sited ({@link com.jeladastudios.ftsgeology.volcano.VolcanoField}): asking for the volcanoes themselves would come
     * back round to the biomes.
     */
    private static double quiet(int x, int z) {
        return BigTrees.down(Math.max(Relief.arc(x, z), Relief.graben(x, z)), 0.1, 0.2);
    }

    private double summer(ColumnClimate.At c, double y, int x, int z) {
        return c.yearAt((int) y, sea) + c.swing() + AltitudeBelts.waver(x, z);
    }
}
