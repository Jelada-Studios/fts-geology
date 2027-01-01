// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.function.Predicate;

/**
 * Where the ground is warm, told from its blocks: what only hot water, steam and their deposits lay counts as a mark of
 * it. Asked as snow falls and as water freezes ({@code BiomeHeatMixin}), so that the snow a storm or a seasons mod lays
 * keeps the edge {@link SnowBelt} gave it: none on warm ground and in the bare fringe round it, and in the belt beyond no
 * deeper than the belt was laid. The snow is refused as it falls, so nothing has to be melted again and again.
 *
 * <p>The question is asked for a column in a few hundred each tick of a snowfall, nearly always far from anything warm:
 * the palettes of the sections round it answer that, and only beside a mark are blocks read.</p>
 */
public final class WarmGround {

    private WarmGround() {}

    /** A block only heat lays: sinter, travertine, microbial mats, mud pots, sulfur, a vent, a warm bed. */
    public static boolean mark(BlockState s) {
        return s.is(ModBlocks.SINTER_CRUST.get()) || s.is(ModBlocks.SINTER.get()) || s.is(ModBlocks.MUD_POT.get())
                || s.is(ModBlocks.NATIVE_SULFUR.get()) || s.is(ModBlocks.STEAM_VENT.get()) || s.is(ModBlocks.HOT_SPRING.get())
                || s.is(ModBlocks.TRAVERTINE.get()) || s.is(ModBlocks.TRAVERTINE_RIM.get())
                || s.is(ModBlocks.SINTER_SLAB.get()) || s.is(ModBlocks.SINTER_CRUST_SLAB.get())
                || HotSpringShape.isMatBlock(s);
    }

    /** Ground bleached or soaked by heat where a mark lies near, and ordinary ground elsewhere. */
    public static boolean pale(BlockState s) {
        return s.is(Blocks.CALCITE) || s.is(Blocks.CLAY) || s.is(Blocks.WHITE_TERRACOTTA) || s.is(Blocks.MUD);
    }

    /** Whether a chunk's palettes hold a block; one that was there once and is gone may still be named. */
    static boolean inChunk(LevelChunk chunk, Predicate<BlockState> what) {
        for (LevelChunkSection s : chunk.getSections()) {
            if (!s.hasOnlyAir() && s.maybeHas(what)) return true;
        }
        return false;
    }

    /** How far from a column the palettes are asked for a mark, blocks, across and up and down. */
    private static final int LOOK = 8;

    private static boolean marksNear(ServerLevel level, int x, int y, int z) {
        for (int cx = x - LOOK >> 4; cx <= x + LOOK >> 4; cx++) {
            for (int cz = z - LOOK >> 4; cz <= z + LOOK >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int sy = y - LOOK >> 4; sy <= y + LOOK >> 4; sy++) {
                    int i = chunk.getSectionIndexFromSectionY(sy);
                    if (i < 0 || i >= chunk.getSectionsCount()) continue;
                    LevelChunkSection s = chunk.getSection(i);
                    if (!s.hasOnlyAir() && s.maybeHas(WarmGround::mark)) return true;
                }
            }
        }
        return false;
    }

    /** Whether snow falling at {@code pos}, on the block under it, is kept off by warm ground. */
    public static boolean keepsSnowOff(ServerLevel level, BlockPos pos) {
        int x = pos.getX(), y = pos.getY() - 1, z = pos.getZ();
        if (!marksNear(level, x, y, z)) return false;
        BlockState here = level.getBlockState(pos);
        int layers = here.is(Blocks.SNOW) ? here.getValue(SnowLayerBlock.LAYERS) : 0;
        if (layers == 0) return distance(level, x, y, z, (int) Math.ceil(SnowThinning.FRINGE)) <= SnowThinning.fringe(x, z);
        // Snow already lies here: only a world whose snow piles up asks how deep it may get.
        if (level.getGameRules().getInt(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT) <= layers) return false;
        return layers >= SnowThinning.most(x, z, distance(level, x, y, z, LOOK));
    }

    /**
     * Whether water at {@code pos} lies by a hot deposit, on its bed or its rim: an acid pool stays open in the frost.
     */
    public static boolean keepsIceOff(ServerLevel level, BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (!marksNear(level, x, y, z)) return false;
        Reader read = new Reader(level);
        for (int a = -OPEN; a <= OPEN; a++) {
            for (int b = -OPEN; b <= OPEN; b++) {
                LevelChunk chunk = read.chunk(x + a, z + b);
                if (chunk != null && (mark(chunk.getBlockState(read.at.set(x + a, y - 1, z + b)))
                        || mark(chunk.getBlockState(read.at.set(x + a, y, z + b))))) return true;
            }
        }
        return false;
    }

    /** How far from its nearest mud pot or crust the water of an acid pool stays open, blocks. */
    private static final int OPEN = 3;

    /**
     * How far the nearest warm ground lies from a column, blocks, up to {@code r}; more than that where there is none. Each
     * column is asked at its own surface, as the belt is laid: on a slope that is well over or under this one's.
     */
    private static double distance(ServerLevel level, int x, int y, int z, int r) {
        Reader read = new Reader(level);
        double best = Double.MAX_VALUE;
        it.unimi.dsi.fastutil.longs.LongArrayList marks = null;
        for (int a = -r; a <= r; a++) {
            for (int b = -r; b <= r; b++) {
                double d = Math.hypot(a, b);
                if (d >= best || d > r) continue;
                LevelChunk chunk = read.chunk(x + a, z + b);
                if (chunk == null) continue;
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x + a & 15, z + b & 15);
                if (Math.abs(top - y) > LOOK) continue;
                BlockState s = chunk.getBlockState(read.at.set(x + a, top, z + b));
                if (!mark(s)) {
                    if (!pale(s)) continue;
                    // Clay and calcite lie in cold country too: warm only close to what heat alone lays, as in the belt.
                    if (marks == null) marks = marks(read, x, z, r + SnowBelt.PALE);
                    boolean by = false;
                    for (int i = 0; i < marks.size() && !by; i++) {
                        long k = marks.getLong(i);
                        by = Math.abs((int) (k >> 32) - x - a) <= SnowBelt.PALE && Math.abs((int) k - z - b) <= SnowBelt.PALE;
                    }
                    if (!by) continue;
                }
                best = d;
            }
        }
        return best;
    }

    /** The columns of a square round x, z whose surface is a mark, packed as {@link HotSpringShape#key}. */
    private static it.unimi.dsi.fastutil.longs.LongArrayList marks(Reader read, int x, int z, int r) {
        var out = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int a = -r; a <= r; a++) {
            for (int b = -r; b <= r; b++) {
                LevelChunk chunk = read.chunk(x + a, z + b);
                if (chunk == null) continue;
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x + a & 15, z + b & 15);
                if (mark(chunk.getBlockState(read.at.set(x + a, top, z + b)))) out.add(HotSpringShape.key(x + a, z + b));
            }
        }
        return out;
    }

    /** Reads beside a column over a chunk's edge without ever loading the next one: a chunk that is not there is none. */
    private static final class Reader {
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        private final ServerLevel level;
        private LevelChunk last;
        private long key = Long.MIN_VALUE;

        Reader(ServerLevel level) {
            this.level = level;
        }

        LevelChunk chunk(int x, int z) {
            long k = ChunkPos.asLong(x >> 4, z >> 4);
            if (k != key) {
                key = k;
                last = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            }
            return last;
        }
    }
}
