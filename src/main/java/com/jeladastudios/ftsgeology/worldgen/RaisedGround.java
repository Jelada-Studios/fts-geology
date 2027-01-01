// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.fml.ModList;

import java.util.function.IntPredicate;

/**
 * The ground as Dynamic Trees asks for it, where a mountain was raised over it ({@link WorldgenRevision#RAISED_FORESTS}).
 *
 * <p>The large volcanoes go up in the feature step. By then the game no longer keeps {@code WORLD_SURFACE_WG}, the height
 * map of the ground as the terrain laid it, so on a cone and its skirt that map goes on giving the ground now buried under
 * them. The game's own trees stand by the maps that are kept, and are not touched by it; Dynamic Trees looks its ground up
 * in the old one, tried every tree inside the rock, and left the forests of a whole cone bare.</p>
 *
 * <p>So once the mountain's share of a chunk is laid, and before anything grows, that one map of that one chunk is set to
 * the ground that is there now. Only where Dynamic Trees is installed: grass and flowers are placed by the same map, and
 * a world without that mod keeps every block it had. {@code OCEAN_FLOOR_WG} stays as it is, since the snow and the bare
 * faces judge a slope by the ground the terrain laid. Nothing is read out of another chunk.</p>
 */
public final class RaisedGround {

    private RaisedGround() {}

    /** Whether the world being made has a use for it. */
    private static boolean on() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded("dynamictrees") && WorldgenRevision.has(WorldgenRevision.RAISED_FORESTS);
    }

    /** Brings the chunk's {@code WORLD_SURFACE_WG} up to date; called once something was built on its ground. */
    static void settle(WorldGenLevel level, ChunkPos cp) {
        if (!on()) return;
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        Heightmap map = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        int bottom = chunk.getMinBuildHeight();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                int from = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz);
                int ground = ground(y -> stands(chunk.getBlockState(at.set(x, y, z))), from, bottom);
                if (ground < bottom) continue;
                int was = map.getFirstAvailable(dx, dz) - 1;
                if (ground > was) map.update(dx, ground, dz, chunk.getBlockState(at.set(x, ground, z)));
                // Dug away: told that its top block is gone, the map looks for the next one down by itself.
                else if (ground < was && chunk.getBlockState(at.set(x, was, z)).isAir()) map.update(dx, was, dz, Blocks.AIR.defaultBlockState());
            }
        }
    }

    /** The highest block from {@code from} down that is ground, or one under {@code bottom} where there is none. */
    static int ground(IntPredicate stands, int from, int bottom) {
        int y = from;
        while (y >= bottom && !stands.test(y)) y--;
        return y;
    }

    /**
     * Whether a block is ground or water, and not something that grew on it. A tree of the chunk beside this one may have
     * been finished first and lean over the edge; the height must come out the same whether it did or not.
     */
    static boolean stands(BlockState s) {
        if (s.isAir() || s.getBlock() instanceof LeavesBlock || s.getBlock() instanceof HugeMushroomBlock
                || s.getBlock() instanceof BeehiveBlock || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)) return false;
        return !s.getFluidState().isEmpty() || s.is(BlockTags.ICE)
                || s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }
}
