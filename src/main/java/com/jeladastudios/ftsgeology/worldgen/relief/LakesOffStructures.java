// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.LakeFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Keeps the game's surface lava lakes out of the villages and off the other structures on the ground
 * (STRUCTURE_GROUND). The game lays its lakes before its houses and asks nothing about them, so one chunk in two
 * hundred had a pool of lava, and a village covers enough chunks to get one often: houses stood over it and burnt.
 * A lake that would lie within {@link #APART} blocks of a structure's piece is not laid at all; every other lake, and
 * every lake under the ground, is laid as it was.
 *
 * <p>The structures are read from where they start, which every chunk within {@link #STARTS} chunks has settled long
 * before any chunk gets its lakes; the pieces of all of them are known from there. The chunk's own list of the
 * structures reaching into it is not enough: a lake runs up to fifteen blocks out of its chunk. No block of another
 * chunk is read, and nothing that changes while the chunks are made, so a lake is laid or left out whatever order they
 * are made in.</p>
 */
public final class LakesOffStructures {

    private LakesOffStructures() {}

    /** How far a surface lava lake keeps from a structure's pieces, blocks. */
    static final int APART = 16;
    /** The ground a lake can take, blocks from its corner: the game carves it inside a square of sixteen. */
    static final int SIZE = 16;
    /** How far off a structure may start, chunks: as far as the game itself lets one reach. */
    private static final int STARTS = 8;

    /** Whether a lake about to be laid is a pool of lava on the ground beside a structure, in a world that has the rule. */
    public static boolean besideStructure(WorldGenLevel level, ChunkGenerator generator, BlockPos origin, LakeFeature.Configuration config) {
        if (!StructureGround.on() || !(generator instanceof ReliefChunkGenerator) || !(level instanceof WorldGenRegion region)) return false;
        // The lake's place on the ground is the height map's own; one laid under the ground starts five blocks below it or lower.
        if (origin.getY() < level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, origin.getX(), origin.getZ())) return false;
        // Asked with a random of its own: the lake's is not to be drawn from.
        if (!config.fluid().getState(RandomSource.create(0L), origin).getFluidState().is(FluidTags.LAVA)) return false;
        ChunkPos at = new ChunkPos(origin);
        for (int dx = -STARTS; dx <= STARTS; dx++) {
            for (int dz = -STARTS; dz <= STARTS; dz++) {
                if (!region.hasChunk(at.x + dx, at.z + dz)) continue;
                ChunkAccess chunk = region.getChunk(at.x + dx, at.z + dz, ChunkStatus.STRUCTURE_STARTS, false);
                if (chunk == null) continue;
                for (StructureStart start : chunk.getAllStarts().values()) {
                    if (start.isValid() && start.getStructure().step() == GenerationStep.Decoration.SURFACE_STRUCTURES
                            && beside(start, origin)) {
                        GeysersMod.LOGGER.debug("No lava lake on the ground at {}: a structure that starts at {} stands beside it", origin, start.getChunkPos());
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean beside(StructureStart start, BlockPos origin) {
        for (StructurePiece piece : start.getPieces()) {
            BoundingBox b = piece.getBoundingBox();
            if (!near(origin.getX(), origin.getZ(), b.minX(), b.minZ(), b.maxX(), b.maxZ())) continue;
            // A house's height is settled where it starts, and one far under the ground is no neighbour of the lake's. A
            // temple's or a hut's is only found as its first chunk is built, so there the height is not asked for.
            if (!(piece instanceof PoolElementStructurePiece)
                    || b.maxY() >= origin.getY() - APART - 4 && b.minY() <= origin.getY() + APART + 4) return true;
        }
        return false;
    }

    /** Whether the square a lake at a corner may take comes within {@link #APART} blocks of a box, from above. */
    static boolean near(int x, int z, int minX, int minZ, int maxX, int maxZ) {
        return minX <= x + SIZE - 1 + APART && maxX >= x - APART && minZ <= z + SIZE - 1 + APART && maxZ >= z - APART;
    }
}
