package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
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
        int r = radius(sizeClass(magnitude));
        int mouth = TerrainProbe.groundY(level, x, z);
        if (mouth == Integer.MIN_VALUE || mouth <= level.getSeaLevel()) return 0;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return 0;
        HotSpringSites.clearCanopy(level, x, z, r + 3);
        int laid = 0;
        for (int dx = -r - 1; dx <= r + 1; dx++) {
            for (int dz = -r - 1; dz <= r + 1; dz++) {
                if (Math.abs(dx) + Math.abs(dz) <= 1) continue;   // the mouth and the four beside it
                double d = Math.sqrt(dx * dx + dz * dz);
                // A ragged edge: the last block or so comes and goes.
                double edge = r + 0.6 * (SeedHash.rand01(SeedHash.hash(level.getSeed(), x + dx, z + dz, 0x6E75L)) - 0.3);
                if (d > edge) continue;
                int cx = x + dx, cz = z + dz;
                int g = TerrainProbe.groundY(level, cx, cz);
                // Flat ground round the mouth only: a step of more than two is a bank, not the geyser's flat.
                if (g == Integer.MIN_VALUE || Math.abs(g - mouth) > 2) continue;
                if (TerrainProbe.hasFluidAbove(level, cx, cz)) continue;
                BlockPos p = new BlockPos(cx, g, cz);
                BlockState s = level.getBlockState(p);
                if (s.is(Blocks.BEDROCK) || s.hasBlockEntity()
                        || EruptionHandler.isGeyserGroundProtected(level, p, s, allowPackedMud)) continue;
                TerrainProbe.clearVegetation(level, cx, g, cz, 2);
                // Mostly the bare deposit, a crusted block here and there towards the edge.
                boolean crust = d > r * 0.6 && SeedHash.rand01(SeedHash.hash(level.getSeed(), cx, cz, 0xC257L)) < 0.3;
                // Silica always: a geyser's water has come up through volcanic rock (a carbonate one only bubbles).
                Block b = crust ? ModBlocks.SINTER_CRUST.get() : ModBlocks.SINTER.get();
                level.setBlock(p, b.defaultBlockState(), FLAGS);
                laid++;
            }
        }
        // A tree left standing on the flat's edge dies (DEAD_TREES).
        DeadTrees.inBox(level, x - r - 1, z - r - 1, 2 * r + 3, 2 * r + 3);
        return laid;
    }
}
