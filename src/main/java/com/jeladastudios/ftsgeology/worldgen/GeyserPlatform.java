// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The flat of sinter round a natural geyser's mouth (worlds since {@code WorldgenRevision.GEYSER_PLATFORM}): a geyser
 * has crusted its ground white long before anyone sees it erupt, so it shows from the first. Laid on the ground as it
 * stands, a block's thickness, its size by the geyser's: a small one's a few blocks across, a middling one's nine, an Old
 * Faithful's nineteen. The mouth's own column and the four beside it are left as they are, the way the eruption bores
 * and walls its tube and a turbine is set over it.
 */
public final class GeyserPlatform {

    private GeyserPlatform() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** The size classes from a core's magnitude: 5-7 small, 8-12 middling, 13 and over large. */
    public static int sizeClass(int magnitude) {
        return com.jeladastudios.ftsgeology.eruption.GeyserClass.of(magnitude);
    }

    /** How much further than its radius a flat drawn out downhill may reach, as a share of it (CONE_SHAPES). */
    static final double REACH_PAST = 0.9;

    /** The flat's radius by size class, blocks. */
    static int radius(int sizeClass) {
        return sizeClass == 0 ? 2 : sizeClass == 1 ? 4 : 9;
    }

    /**
     * Lays the flat round the column at x, z. Nothing where the mouth stands in water, at the sea, or on a build.
     *
     * @return how many columns were laid
     */
    public static int lay(ServerLevel level, int x, int z, int magnitude, boolean allowPackedMud) {
        try (LiftedSteps steps = LiftedSteps.open(level, false, x, z)) {
            return flat(level, x, z, magnitude, allowPackedMud);
        }
    }

    private static int flat(ServerLevel level, int x, int z, int magnitude, boolean allowPackedMud) {
        int r = radius(sizeClass(magnitude));
        int mouth = StepClear.bare(level, x, z);
        if (mouth == Integer.MIN_VALUE || mouth <= level.getSeaLevel()) return 0;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return 0;
        // CONE_SHAPES: drawn out downhill, lobed, its edge fading into the land; held within REACH_PAST of a circle.
        GeyserShape shape = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CONE_SHAPES) ? GeyserShape.at(level, x, z) : null;
        int span = shape == null ? r + 1 : (int) Math.ceil((r + 1) * (1.0 + REACH_PAST));
        HotSpringSites.clearCanopy(level, x, z, shape == null ? r + 3 : span + 2);
        // The land's own half steps off the flat, the mouth's four sides and a block round it: each left a hole in it.
        StepClear.disc(level, x, z, span + 1);
        SteamVents.clear(level, x, z, Math.max(span + 1, SurfaceFeatures.geyserReach(magnitude)));
        int laid = 0;
        for (int dx = -span; dx <= span; dx++) {
            for (int dz = -span; dz <= span; dz++) {
                if (Math.abs(dx) + Math.abs(dz) <= 1) continue;   // the mouth and the four beside it
                double d = shape == null ? Math.sqrt(dx * dx + dz * dz) : shape.distance(dx, dz);
                if (shape != null && (dx * dx + dz * dz > span * span
                        || !com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz))) continue;
                // A ragged edge: the last block or so comes and goes.
                double edge = r + 0.6 * (SeedHash.rand01(SeedHash.hash(level.getSeed(), x + dx, z + dz, 0x6E75L)) - 0.3);
                if (d > edge) continue;
                int cx = x + dx, cz = z + dz;
                int g = StepClear.bareY(level, cx, cz);
                // Flat ground round the mouth only: a step of more than two is a bank, not the geyser's flat.
                if (g == Integer.MIN_VALUE || Math.abs(g - mouth) > 2) continue;
                if (TerrainProbe.hasFluidAbove(level, cx, cz)) continue;
                BlockPos p = new BlockPos(cx, g, cz);
                BlockState s = level.getBlockState(p);
                if (s.is(Blocks.BEDROCK) || s.hasBlockEntity()
                        || EruptionHandler.isGeyserGroundProtected(level, p, s, allowPackedMud)) continue;
                StepClear.clear(level, cx, g, cz, 2);
                // Mostly the bare deposit, a crusted block here and there towards the edge.
                boolean crust = d > r * 0.6 && SeedHash.rand01(SeedHash.hash(level.getSeed(), cx, cz, 0xC257L)) < 0.3;
                // Silica always: a geyser's water has come up through volcanic rock (a carbonate one only bubbles).
                Block b = crust ? ModBlocks.SINTER_CRUST.get() : ModBlocks.SINTER.get();
                level.setBlock(p, b.defaultBlockState(), FLAGS);
                laid++;
            }
        }
        if (shape != null) laid += shape.fade(level, x, z, r + 0.3);
        // A tree left standing on the flat's edge dies (DEAD_TREES).
        int box = shape == null ? r + 1 : span + 3;
        DeadTrees.inBox(level, x - box, z - box, 2 * box + 1, 2 * box + 1);
        return laid;
    }
}
