// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The plan of a geyser's sinter (CONE_SHAPES): no circle. The water a geyser throws out runs off downhill, and the sinter
 * it leaves reaches furthest that way, so a cone and its flat are drawn out down the slope (Castle Geyser's mound,
 * Old Faithful's apron down to the Firehole), and their edge wanders round in a few lobes. A place's distance from the
 * mouth is read through this: {@link #distance} is the distance on a circle the same place would have, so a radius
 * rule laid on it comes out in this shape.
 *
 * <p>The way downhill is read off the land as the generator lays it, eight places round at {@link #SLOPE_REACH}; on
 * flat land it is the seed's. A pure function of the seed and the place, so a cone grown later has the same plan.</p>
 */
public final class GeyserShape {

    /** How much further the sinter reaches straight downhill than across the slope: a half again. */
    static final double DOWNHILL = 0.5;
    /** The lobes' depth, two and three round: a tenth and so. */
    static final double LOBE2 = 0.12, LOBE3 = 0.08;
    /** How far off the land is read for the way downhill, blocks. */
    static final int SLOPE_REACH = 6;

    private final double downhill, p2, p3;

    private GeyserShape(double downhill, double p2, double p3) {
        this.downhill = downhill;
        this.p2 = p2;
        this.p3 = p3;
    }

    /** The plan of the geyser at x, z. */
    public static GeyserShape at(ServerLevel level, int x, int z) {
        long seed = level.getSeed();
        double p2 = Mth.TWO_PI * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x5A41L));
        double p3 = Mth.TWO_PI * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x5A42L));
        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE, way = -1;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int g = ExplosionCraters.exactTop(level, x + (int) Math.round(SLOPE_REACH * Math.cos(a)),
                    z + (int) Math.round(SLOPE_REACH * Math.sin(a)));
            if (g == Integer.MIN_VALUE) continue;
            if (g < lowest) {
                lowest = g;
                way = k;
            }
            highest = Math.max(highest, g);
        }
        double downhill = way >= 0 && highest - lowest >= 1 ? way * Math.PI / 4
                : Mth.TWO_PI * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x5A43L));
        return new GeyserShape(downhill, p2, p3);
    }

    /** For the unit tests. */
    static GeyserShape of(double downhill, double p2, double p3) {
        return new GeyserShape(downhill, p2, p3);
    }

    /** How far out the plan reaches at its furthest, as a share of a circle's radius: for the loops' bounds. */
    public static double most() {
        return (1.0 + DOWNHILL) / (1.0 - LOBE2 - LOBE3);
    }

    /** The distance on a circle a place dx, dz off the mouth has in this plan. */
    public double distance(double dx, double dz) {
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 1e-6) return 0.0;
        double a = Math.atan2(dz, dx);
        double towards = Math.max(0.0, Math.cos(a - downhill));
        double stretch = 1.0 + DOWNHILL * towards * Math.sqrt(towards);
        double lobes = 1.0 + LOBE2 * Math.sin(2 * a + p2) + LOBE3 * Math.sin(3 * a + p3);
        return d / (stretch * lobes);
    }

    /** The way downhill, radians from +x towards +z. */
    public double downhill() {
        return downhill;
    }

    /** How far past a flat's edge its crust comes and goes, blocks, and the most of the ground it takes at the edge. */
    static final double FADE = 2.5, FADE_SHARE = 0.45;
    /** How far the runoff's crust runs on downhill past the flat's edge, blocks. */
    static final int RUNOFF = 8;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * The flat's edge fading into the land (CONE_SHAPES): past {@code edge} (a distance in this plan) a crusted block here
     * and there, fewer the further out, and a strip of crust running on downhill where the water runs off, so the white
     * does not end on a line in the grass. Only on soil and only where nothing stands on it but plants; never in a chunk
     * not loaded.
     *
     * @return the blocks laid
     */
    public int fade(ServerLevel level, int x, int z, double edge) {
        long seed = level.getSeed();
        int reach = (int) Math.ceil((edge + FADE) * most()) + 1;
        int laid = 0;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                double d = distance(dx, dz);
                if (d <= edge || d > edge + FADE) continue;
                double share = FADE_SHARE * (1.0 - (d - edge) / FADE);
                if (SeedHash.rand01(SeedHash.hash(seed, x + dx, z + dz, 0xFADEL)) >= share) continue;
                laid += crust(level, x + dx, z + dz);
            }
        }
        // The runoff: a block wide, on downhill from the edge, thinning out.
        double ux = Math.cos(downhill), uz = Math.sin(downhill);
        double start = edge * (1.0 + DOWNHILL);
        for (int t = 0; t <= RUNOFF; t++) {
            double along = start + t;
            int cx = x + (int) Math.round(ux * along), cz = z + (int) Math.round(uz * along);
            double keep = 0.85 - 0.08 * t;
            if (SeedHash.rand01(SeedHash.hash(seed, cx, cz, 0x2B0FL)) >= keep) continue;
            laid += crust(level, cx, cz);
            // A block either side now and then, where it spreads.
            if (SeedHash.rand01(SeedHash.hash(seed, cx, cz, 0x2B10L)) < 0.35) {
                laid += crust(level, cx + (int) Math.round(-uz), cz + (int) Math.round(ux));
            }
        }
        return laid;
    }

    /** A crusted block on a column's soil, if it is soil and loaded and dry. */
    private static int crust(ServerLevel level, int x, int z) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) return 0;
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE || TerrainProbe.hasFluidAbove(level, x, z)) return 0;
        BlockPos p = new BlockPos(x, g, z);
        BlockState s = level.getBlockState(p);
        if (!(s.is(BlockTags.DIRT) || s.is(Blocks.GRAVEL)) || s.hasBlockEntity()
                || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(s)) return 0;
        StepClear.clear(level, x, g, z, 2);
        level.setBlock(p, ModBlocks.SINTER_CRUST.get().defaultBlockState(), FLAGS);
        return 1;
    }
}
