// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;

/**
 * The blocks round the columns of one pass over a chunk (or one house), as {@link FootingRule} reads them, each block
 * read once: each block beside a run is asked by the columns on both sides of it, and the shaking and the structural
 * reading after it ask the same columns, whose groundwork is kept too. Kept for one pass only, on the server thread; what is built does
 * not change during it.
 *
 * <p>A block is open (air, water, or a block no one built with nothing to stand on: a plant, a thin snow layer, a
 * carpet), natural ground, built footing (stone, brick, concrete or metal, dry), other built work, or not known (in a
 * chunk not in memory, never read nor waited for). What players placed is asked of each block's own chunk.</p>
 */
final class FootingReads {

    private final ServerLevel level;
    private final List<BoundingBox> pieces;
    private final Long2ObjectOpenHashMap<LongSet> placed = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
    private final Long2ByteOpenHashMap kinds = new Long2ByteOpenHashMap();
    private final Long2DoubleOpenHashMap work = new Long2DoubleOpenHashMap();
    private final BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
    /** How many blocks were read (each block once), for the cost measurements. */
    int reads;

    /** Reads for one chunk's pass: {@code mine}, the blocks players placed in it, as the pass has them already. */
    FootingReads(ServerLevel level, LevelChunk chunk, LongSet mine, List<BoundingBox> pieces) {
        this.level = level;
        this.pieces = pieces;
        kinds.defaultReturnValue((byte) -1);
        work.defaultReturnValue(Double.NaN);
        if (chunk != null) {
            long key = chunk.getPos().toLong();
            chunks.put(key, chunk);
            if (mine != null) placed.put(key, mine);
        }
    }

    /** The cells round the column at {@code x}, {@code z}. */
    FootingRule.Cells around(int x, int z) {
        return (dx, y, dz) -> kind(x + dx, y, z + dz);
    }

    /** What the block at {@code x}, {@code y}, {@code z} is to the rule. */
    int kind(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        byte k = kinds.get(key);
        if (k >= 0) return k;
        k = (byte) read(x, y, z);
        kinds.put(key, k);
        return k;
    }

    /** {@link Structural#groundwork} for a column over its natural ground's top, worked out once per pass. */
    double groundwork(LevelChunk chunk, int x, int z, int ground, BlockPos.MutableBlockPos m) {
        long key = BlockPos.asLong(x, ground, z);
        double w = work.get(key);
        if (Double.isNaN(w)) {
            w = Structural.groundwork(level, chunk, x, z, ground, this, m);
            work.put(key, w);
        }
        return w;
    }

    private int read(int x, int y, int z) {
        reads++;
        int cx = x >> 4, cz = z >> 4;
        long ck = ChunkPos.asLong(cx, cz);
        LevelChunk chunk = chunks.get(ck);
        if (chunk == null) {
            if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx, cz)) return FootingRule.UNKNOWN;
            chunk = level.getChunkSource().getChunkNow(cx, cz);
            // Off the server thread the chunk source hands nothing out at once; the ticket said it is there.
            if (chunk == null) chunk = level.getChunk(cx, cz);
            chunks.put(ck, chunk);
        }
        n.set(x, y, z);
        BlockState s = chunk.getBlockState(n);
        if (s.isAir()) return FootingRule.OPEN;
        boolean wet = !s.getFluidState().isEmpty();
        LongSet mine = placed.get(ck);
        if (mine == null) {
            mine = PlayerBuilt.inChunk(level, cx, cz);
            placed.put(ck, mine);
        }
        if (Collapse.built(level, s, n, mine, pieces)) {
            return !wet && Structural.footing(s) ? FootingRule.FOOTING : FootingRule.BUILT;
        }
        if (wet || s.canBeReplaced() || s.getCollisionShape(level, n).isEmpty()) return FootingRule.OPEN;
        return FootingRule.GROUND;
    }
}
