// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;

/**
 * Whether ground may be read without the server waiting for it. {@code Level.hasChunk} and {@code isLoaded} answer
 * whether a chunk is meant to be loaded -- it has a ticket -- not whether it has finished loading, and reading a chunk
 * still on its way in makes the server thread stop and wait for it. At the edge of the ground round a moving player
 * that is most chunks, and a round of hot springs being laid there held a live server for a sixth of its time. On the
 * server thread a chunk counts only once it is in memory and finished; elsewhere the ticket is all there is to go on.
 */
public final class Loaded {

    private Loaded() {}

    public static boolean chunk(LevelReader level, int cx, int cz) {
        if (level instanceof ServerLevel server && server.getServer().isSameThread()) {
            return server.getChunkSource().getChunkNow(cx, cz) != null;
        }
        return level.hasChunk(cx, cz);
    }

    public static boolean at(LevelReader level, BlockPos pos) {
        return chunk(level, pos.getX() >> 4, pos.getZ() >> 4);
    }

    public static boolean at(LevelReader level, int x, int z) {
        return chunk(level, x >> 4, z >> 4);
    }

    /** As {@link #at(LevelReader, BlockPos)}, and within the world's height: {@code isLoaded} without the wait. */
    public static boolean block(LevelReader level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && at(level, pos);
    }

    /**
     * Whether a block and the four beside it may be read: a block set at a chunk's edge updates its neighbours, and
     * one of them in a chunk still on its way in would hold the server up.
     */
    public static boolean around(LevelReader level, BlockPos pos) {
        int x = pos.getX(), z = pos.getZ();
        return chunk(level, x >> 4, z >> 4) && chunk(level, (x + 1) >> 4, z >> 4) && chunk(level, (x - 1) >> 4, z >> 4)
                && chunk(level, x >> 4, (z + 1) >> 4) && chunk(level, x >> 4, (z - 1) >> 4);
    }

    /**
     * Whether the ground within {@code r} blocks of a column may be read: other mods' blocks answer a neighbour's
     * change by looking a few blocks further (a moss patch spreading), and a chunk still on its way in there would hold
     * the server up. Every chunk the square touches is asked, not only its corners: from nine blocks out the square
     * can span three chunks a side, and the one in the middle of a side would be missed. Four lookups up to eight
     * blocks out, nine at most up to sixteen.
     */
    public static boolean near(LevelReader level, int x, int z, int r) {
        int d = Math.max(0, r);
        int cx0 = (x - d) >> 4, cx1 = (x + d) >> 4, cz0 = (z - d) >> 4, cz1 = (z + d) >> 4;
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                if (!chunk(level, cx, cz)) return false;
            }
        }
        return true;
    }

    /**
     * The biome at a place without waiting for its chunk: read off the chunk where it is in, worked out from the biome
     * source where it is not. {@code Level.getBiome} on the server thread waits for a chunk that is on its way in.
     */
    public static net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome(net.minecraft.world.level.Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server) || at(level, pos)) return level.getBiome(pos);
        return server.getUncachedNoiseBiome(net.minecraft.core.QuartPos.fromBlock(pos.getX()), net.minecraft.core.QuartPos.fromBlock(pos.getY()),
                net.minecraft.core.QuartPos.fromBlock(pos.getZ()));
    }

    /**
     * Whether a place's chunk and the eight round it are all in, as the game asks before a block's own tick: what lies
     * within sixteen blocks can be read. A block entity ticks as soon as its own chunk is in, and one near its edge that
     * reads round itself waited for the next. They follow at once: a chunk that ticks has them on their way.
     */
    public static boolean ringed(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().isPositionTicking(net.minecraft.world.level.ChunkPos.asLong(pos));
    }

    /**
     * Whether some of the ground within {@code r} blocks of a column, or of the chunks round it, is still on its way in:
     * asked for, and not finished. Work done once, and never again for ground it had to leave out, waits while this
     * holds. Ground that is not asked for is not waited for: with a simulation distance beyond the view distance, chunks
     * near enough to tick are never loaded, and waiting for those would never end.
     */
    public static boolean comingIn(ServerLevel level, int x, int z, int r) {
        int d = r + 16;
        for (int cx = (x - d) >> 4; cx <= (x + d) >> 4; cx++) {
            for (int cz = (z - d) >> 4; cz <= (z + d) >> 4; cz++) {
                if (level.getChunkSource().hasChunk(cx, cz) && level.getChunkSource().getChunkNow(cx, cz) == null) return true;
            }
        }
        return false;
    }
}
