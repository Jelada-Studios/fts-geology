// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.relief.StructureGround;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The terrain's own heights while a chunk is decorated, across its edges too (round 190,
 * {@link WorldgenRevision#EDGE_FREE}). The snow, the glacier ice and the named mountains' faces judge a column's slope
 * from its neighbours' ground as the terrain laid it ({@code OCEAN_FLOOR_WG}); over a chunk's edge that is the next
 * chunk's height map, which says what it says in the state that chunk is in. In a world made in single player the edge
 * rows came out lines of bare rock through the snow. In the relief world the ground of any column is the terrain's own
 * function ({@link ReliefChunkGenerator#top}), the same the fill was built from, so a column outside the chunk is read
 * off that instead.
 */
public final class EdgeHeights {

    private EdgeHeights() {}

    /** Whether this world reads its neighbours' ground off the terrain (the relief world, from EDGE_FREE on). */
    public static boolean free() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.EDGE_FREE);
    }

    /**
     * The first block over a column's ground as the terrain laid it, as {@code OCEAN_FLOOR_WG} gives it, while the
     * chunk at ({@code cx}, {@code cz}) is decorated: from the height map inside that chunk, and outside it, where
     * {@link #free()}, off the terrain itself.
     */
    public static int wg(LevelReader level, int cx, int cz, int x, int z) {
        if (((x >> 4) != cx || (z >> 4) != cz) && free()) return StructureGround.laidTop(x, z) + 1;
        return level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
    }

    /** The ground's top block at a column off the terrain itself (relief world only). */
    public static int top(int x, int z) {
        return StructureGround.laidTop(x, z);
    }

    /** Whether the surface rules' steep tests read a neighbour past the chunk's edge off the terrain (from EDGE_STEEP on). */
    public static boolean steepFree() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.EDGE_STEEP);
    }

    /**
     * The top block under {@code WORLD_SURFACE_WG} at a column while the surface rules run on {@code chunk}, as the
     * chunk's {@code getHeight} gives it (a block under the level's): from the chunk's height map inside it (an edge
     * column standing in for one past the edge), and outside, where {@link #steepFree()}, as the relief fill sets it.
     */
    public static int surfaceWg(ChunkAccess chunk, int x, int z) {
        ChunkPos p = chunk.getPos();
        if (((x >> 4) != p.x || (z >> 4) != p.z) && steepFree()) return StructureGround.laidSurfaceWg(x, z);
        return chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, Math.max(0, Math.min(15, x - p.getMinBlockX())),
                Math.max(0, Math.min(15, z - p.getMinBlockZ())));
    }
}
