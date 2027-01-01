// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.compat.TakeUpFlags;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.plants.WildPlants;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The lilies and the seagrass a lake, a river or a stream lost with its water, growing back. Low water takes the plants of
 * the layer that goes ({@link LakeDrying}, and a stream run dry its whole bed's), and nothing put them back: a lake near
 * players would have lost its lilies to its first drought for good. Each one taken so is remembered where it stood, with the
 * world, and once the water has stood at its usual level again it comes back on a day of its own, by its place, from half a
 * day to four days after.
 *
 * <p>Only what the low water took comes back: a lily a player picked was never remembered, and one a player laid is not
 * taken. Where something was built since, or anything but the water's own block stands, the plant is given up; where the
 * water is not back yet, or is frozen or in flood, it waits. In the worlds that have the wild plants (WILD_PLANTS), and not
 * with their setting at 0. Runtime only, in the chunks the rivers' upkeep looks over, one look for a chunk with nothing to
 * grow and at most {@link #MOST} plants a visit in one that has.</p>
 */
final class PlantsBack {

    private PlantsBack() {}

    /** What stood in a block of water: a lily on it, seagrass in it, the upper half of a tall seagrass in it. */
    static final byte LILY = 1, GRASS = 2, TALL = 4;

    /** The soonest a plant comes back after the water, and how much later the last of them does, in days. */
    static final double SOONEST = 0.5, SPREAD = 3.5;
    private static final double DAY = 24000.0;
    /** The most plants put back in a chunk in one visit. */
    static final int MOST = 8;

    /** The plants gone with the water, by chunk and place, and since when each chunk's water has been back. */
    static final class Gone {
        private final Long2ObjectOpenHashMap<Long2ByteOpenHashMap> plants = new Long2ObjectOpenHashMap<>();
        private final Long2LongOpenHashMap since = new Long2LongOpenHashMap();

        private static long chunkOf(long pos) {
            return ChunkPos.asLong(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
        }

        boolean any(int cx, int cz) {
            return plants.containsKey(ChunkPos.asLong(cx, cz));
        }

        byte at(long pos) {
            Long2ByteOpenHashMap in = plants.get(chunkOf(pos));
            return in == null ? 0 : in.get(pos);
        }

        void add(long pos, byte kind) {
            Long2ByteOpenHashMap in = plants.computeIfAbsent(chunkOf(pos), k -> new Long2ByteOpenHashMap());
            in.put(pos, (byte) (in.get(pos) | kind));
            since.remove(chunkOf(pos));
        }

        void remove(long pos) {
            long c = chunkOf(pos);
            Long2ByteOpenHashMap in = plants.get(c);
            if (in == null) return;
            in.remove(pos);
            if (!in.isEmpty()) return;
            plants.remove(c);
            since.remove(c);
        }

        void save(CompoundTag tag) {
            LongArrayList at = new LongArrayList();
            ByteArrayList kinds = new ByteArrayList();
            for (Long2ByteOpenHashMap in : plants.values()) {
                for (Long2ByteOpenHashMap.Entry e : in.long2ByteEntrySet()) {
                    at.add(e.getLongKey());
                    kinds.add(e.getByteValue());
                }
            }
            tag.putLongArray("Plants", at.toLongArray());
            tag.putByteArray("PlantKinds", kinds.toByteArray());
            LongArrayList back = new LongArrayList();
            for (Long2LongOpenHashMap.Entry e : since.long2LongEntrySet()) {
                back.add(e.getLongKey());
                back.add(e.getLongValue());
            }
            tag.putLongArray("WaterBack", back.toLongArray());
        }

        void load(CompoundTag tag) {
            long[] at = tag.getLongArray("Plants"), back = tag.getLongArray("WaterBack");
            byte[] kinds = tag.getByteArray("PlantKinds");
            for (int i = 0; i < Math.min(at.length, kinds.length); i++) add(at[i], kinds[i]);
            for (int i = 0; i + 1 < back.length; i += 2) since.put(back[i], back[i + 1]);
        }
    }

    /** Whether the plants low water takes are kept to grow back: in the worlds that have the wild plants, their setting over 0. */
    static boolean on(ServerLevel level) {
        return WildPlants.on(level);
    }

    /**
     * What is remembered of a block of water that goes: the seagrass in it (null where nothing in it goes), and whether a
     * lily lay on it; 0 for nothing. Kelp is left out: it is cut short, not taken, and a tall seagrass counts once, by its upper half.
     */
    static byte kindOf(BlockState s, boolean lilyGone) {
        int k = lilyGone ? LILY : 0;
        if (s == null) return (byte) k;
        if (s.is(Blocks.SEAGRASS)) k |= GRASS;
        else if (s.is(Blocks.TALL_SEAGRASS) && s.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) k |= TALL;
        return (byte) k;
    }

    static void remember(LakeDrying.LeftDry record, long pos, byte kind) {
        if (kind == 0) return;
        record.plants.add(pos, kind);
        record.setDirty();
    }

    /** Whether the plant of a place is due, the water having been back for {@code ticks}. */
    static boolean due(long pos, long ticks) {
        double roll = SeedHash.rand01(SeedHash.mix(pos ^ 0x5EA6A55L));
        return ticks >= DAY * (SOONEST + SPREAD * roll);
    }

    /**
     * Puts back the plants of a chunk that are due; how many. {@code low}: the water here is down now, so the wait begins
     * again once it is back, and so it does while a remembered column is one of {@code dried}, a stream the wells keep dry.
     */
    static int regrow(ServerLevel level, LevelChunk chunk, LongSet placed, LakeDrying.LeftDry record, boolean low, LongSet dried,
                      BlockPos.MutableBlockPos m) {
        Gone gone = record.plants;
        long c = chunk.getPos().toLong(), now = level.getGameTime();
        Long2ByteOpenHashMap in = gone.plants.get(c);
        if (in == null || !on(level)) return 0;
        long[] at = in.keySet().toLongArray();
        for (int i = 0; i < at.length && !low; i++) low = dried.contains(ChunkPos.asLong(BlockPos.getX(at[i]), BlockPos.getZ(at[i])));
        if (low) {
            if (gone.since.containsKey(c)) {
                gone.since.remove(c);
                record.setDirty();
            }
            return 0;
        }
        if (!gone.since.containsKey(c) || gone.since.get(c) > now) {
            gone.since.put(c, now);
            record.setDirty();
            return 0;
        }
        long ticks = now - gone.since.get(c);
        int back = 0;
        for (long pos : at) {
            if (back >= MOST) break;
            if (!due(pos, ticks)) continue;
            int r = put(level, chunk, pos, in.get(pos), placed, m);
            if (r < 0) continue;
            back += r;
            gone.remove(pos);
            record.setDirty();
        }
        return back;
    }

    /** Puts one plant back: 1 where it stands again, 0 where it is given up, -1 where it has to wait for the water. */
    private static int put(ServerLevel level, LevelChunk chunk, long pos, byte kind, LongSet placed, BlockPos.MutableBlockPos m) {
        BlockPos p = BlockPos.of(pos), over = p.above(), under = p.below();
        if (placed.contains(pos) || (kind & LILY) != 0 && placed.contains(over.asLong())) return 0;
        BlockState s = chunk.getBlockState(p), above = chunk.getBlockState(over);
        if (!river(s)) return s.isAir() || !s.getFluidState().isEmpty() || s.is(Blocks.ICE) ? -1 : 0;
        boolean lily = (kind & LILY) != 0, grass = (kind & GRASS) != 0, tall = (kind & TALL) != 0;
        // Seagrass is a block of plain water: only where that has still water or whole ground on every side.
        if ((grass || tall) && !still(level, chunk, p, m)) return -1;
        if (lily && !above.isAir()) {
            if (!above.getFluidState().isEmpty()) return -1;                        // a flood over it
            lily = false;
        }
        BlockState foot = Blocks.TALL_SEAGRASS.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER);
        grass &= Blocks.SEAGRASS.defaultBlockState().canSurvive(level, p);
        tall &= river(chunk.getBlockState(under)) && !placed.contains(under.asLong()) && foot.canSurvive(level, under)
                && still(level, chunk, under, m);
        if (!lily && !grass && !tall) return 0;
        // No word to the blocks round it: the water beside it stands as it did.
        if (tall) level.setBlock(under, foot, TakeUpFlags.QUIET);
        if (tall || grass) level.setBlock(p, tall ? foot.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER)
                : Blocks.SEAGRASS.defaultBlockState(), TakeUpFlags.QUIET);
        if (lily) level.setBlock(over, Blocks.LILY_PAD.defaultBlockState(), TakeUpFlags.QUIET);
        return 1;
    }

    /** The rivers' and lakes' own still water. */
    private static boolean river(BlockState s) {
        return s.is(ModBlocks.RIVER_WATER.get()) && s.getFluidState().isSource();
    }

    /** Whether a block has still water or whole ground on all four sides; a neighbour chunk not loaded counts as neither. */
    private static boolean still(ServerLevel level, LevelChunk chunk, BlockPos p, BlockPos.MutableBlockPos m) {
        for (int i = 0; i < 4; i++) {
            int x = p.getX() + (i == 0 ? 1 : i == 1 ? -1 : 0), z = p.getZ() + (i == 2 ? 1 : i == 3 ? -1 : 0);
            LevelChunk nc = (x >> 4) == chunk.getPos().x && (z >> 4) == chunk.getPos().z ? chunk
                    : level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (nc == null) return false;
            BlockState s = nc.getBlockState(m.set(x, p.getY(), z));
            if (!s.getFluidState().isSource() && !s.isSolidRender(level, m)) return false;
        }
        return true;
    }
}
