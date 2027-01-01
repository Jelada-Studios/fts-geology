// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.worldgen.SeasonLine;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.concurrent.atomic.LongAdder;

/**
 * The thaw of a volcanic winter where nothing else keeps the seasons. With Serene Seasons the winter's snow and ice are
 * cleared by its own melting as the cold goes; without it nothing in the game melts a layer of snow or a frozen pond
 * (but a torch), so the winter laid none and its snow was only drawn falling. Now the winter lays them there too, as
 * the game's own weather does wherever it is cold enough, and this takes them away again: a few columns of each chunk
 * round a player every second, as Serene Seasons tries its own, a layer of snow or a block of ice at a time, wherever
 * it is no longer cold enough for them, while the winter runs and for as long again after it. As far out from a player
 * as the game's own weather lays snow (the chunks it ticks), so nothing is laid where this never comes.
 *
 * <p>As near as it can tell only what the winter laid: never where it is cold enough for snow by the place's own
 * climate now, never at or over the height the land keeps its snow in summer in the mod's own worlds (the snow and
 * the glaciers the world was made with), never what the mod saw a player place, and of ice only a frozen water's top
 * (ice with water under it): a road or a floor of ice is left. Snow nothing recorded as placed (a snow golem's
 * trail, a command's) does go with the winter's.</p>
 */
final class WinterThaw {

    private WinterThaw() {}

    /**
     * How many chunks out from a player it looks, and how many columns of each it tries a second: out to the 128 blocks
     * the game ticks a chunk's weather within, where the winter's snow is laid.
     */
    static final int REACH = 8, ROLLS = 8;
    /** The chance a try takes a layer of snow or a block of ice that has no business there. */
    static final double MELT = 0.2;
    /** The fewest game days it goes on after the winter has ended. */
    static final int DAYS_AFTER = 12;

    /** How long the thaw goes on after a winter that lasted {@code length} ticks: as long again, twelve days at the least. */
    static long after(long length) {
        return Math.max((long) DAYS_AFTER * AshSky.DAY, length);
    }
    /** How far under the land's own summer snow line a layer has to lie to be the winter's, blocks. */
    static final int UNDER_LINE = 3;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final LongAdder SNOW = new LongAdder(), ICE = new LongAdder();
    /** The summer snow line by quart column, the server's thread's own; emptied when it grows large. */
    private static final Long2IntOpenHashMap LINES = new Long2IntOpenHashMap();
    /**
     * Since BELT_FACES, the summer's warmth at the sea by quart column (the line itself is each block's: the quart's
     * climate and the block's own waver, as SeasonLine.lineAt has it); the server's thread's own.
     */
    private static final Long2DoubleOpenHashMap SEAS = new Long2DoubleOpenHashMap();

    static {
        LINES.defaultReturnValue(Integer.MAX_VALUE);
        SEAS.defaultReturnValue(Double.NaN);
    }

    /**
     * Whether snow or ice at a height is the winter's to take: it is not cold enough for it there now, and it lies
     * under the land's own summer snow line ({@code Integer.MIN_VALUE} where the land has none to tell).
     */
    static boolean winters(boolean coldNow, int y, int summerLine) {
        if (coldNow) return false;
        return summerLine == Integer.MIN_VALUE || y < summerLine - UNDER_LINE;
    }

    static void forget() {
        LINES.clear();
        SEAS.clear();
    }

    static String summary() {
        return SNOW.sum() + " layers of winter snow and " + ICE.sum() + " blocks of its ice thawed";
    }

    /** One second's tries round every player in the overworld. */
    static void pass(ServerLevel level) {
        LongOpenHashSet seen = new LongOpenHashSet();
        // The cold as the weather feels it: what is left of the winter counts (WinterGate answers inside the tick only).
        boolean was = WinterGate.within(true);
        try {
            for (ServerPlayer p : level.players()) {
                ChunkPos c = p.chunkPosition();
                for (int dx = -REACH; dx <= REACH; dx++) {
                    for (int dz = -REACH; dz <= REACH; dz++) {
                        if (!seen.add(ChunkPos.asLong(c.x + dx, c.z + dz))) continue;
                        LevelChunk chunk = level.getChunkSource().getChunkNow(c.x + dx, c.z + dz);
                        if (chunk != null) chunk(level, chunk);
                    }
                }
            }
        } finally {
            WinterGate.within(was);
        }
        if (LINES.size() > 8192) LINES.clear();
        if (SEAS.size() > 8192) SEAS.clear();
    }

    private static void chunk(ServerLevel level, LevelChunk chunk) {
        RandomSource rng = level.random;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        LongSet placed = null;
        for (int i = 0; i < ROLLS; i++) {
            float roll = rng.nextFloat();
            int lx = rng.nextInt(16), lz = rng.nextInt(16);
            int x = x0 + lx, z = z0 + lz;
            // The block over the highest that blocks motion: a single layer of snow lies there (it blocks none and is
            // not in the map); two layers and more, and ice, are that highest block themselves.
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, lx, lz) + 1;
            BlockState top = chunk.getBlockState(at.set(x, y, z));
            if (!top.is(Blocks.SNOW)) {
                y--;
                top = chunk.getBlockState(at.set(x, y, z));
            }
            boolean snow = top.is(Blocks.SNOW), ice = top.is(Blocks.ICE);
            if (!snow && !ice) continue;
            if (roll >= MELT) continue;
            Biome biome = level.getBiome(at).value();
            // Cold enough now keeps it whatever the line: asked first, the line is worked out only for the rest.
            if (biome.coldEnoughToSnow(at) || !winters(false, y, summerLine(x, z))) continue;
            if (placed == null) placed = PlayerBuilt.inChunk(level, chunk.getPos().x, chunk.getPos().z);
            if (placed.contains(at.asLong())) continue;
            // Of ice only a frozen water's top: ice laid on the ground or built over air is someone's, not the cold's.
            if (ice && !chunk.getFluidState(x, y - 1, z).is(net.minecraft.tags.FluidTags.WATER)) continue;
            if (ice) {
                level.setBlock(at, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
                level.neighborChanged(at, Blocks.WATER, at);
                ICE.increment();
                continue;
            }
            int layers = top.getValue(BlockStateProperties.LAYERS);
            if (layers > 1) {
                level.setBlock(at, top.setValue(BlockStateProperties.LAYERS, layers - 1), FLAGS);
            } else {
                level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                BlockState soil = chunk.getBlockState(at.set(x, y - 1, z));
                if (soil.hasProperty(BlockStateProperties.SNOWY) && soil.getValue(BlockStateProperties.SNOWY)) {
                    level.setBlock(at, soil.setValue(BlockStateProperties.SNOWY, false), FLAGS);
                }
            }
            SNOW.increment();
        }
    }

    private static int summerLine(int x, int z) {
        long key = ((long) (x >> 2) << 32) ^ ((z >> 2) & 0xFFFFFFFFL);
        // Since BELT_FACES the line is each block's own (SeasonLine.lineAt): the quart keeps only its warmth at the sea.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BELT_FACES)) {
            double seaC = SEAS.get(key);
            if (Double.isNaN(seaC)) {
                seaC = SeasonLine.summerAtSea(x, z);
                if (Double.isNaN(seaC)) return Integer.MIN_VALUE;
                SEAS.put(key, seaC);
            }
            return SeasonLine.summerLineAt(seaC, x, z);
        }
        int hit = LINES.get(key);
        if (hit != Integer.MAX_VALUE) return hit;
        int line = SeasonLine.summerLine(x, z);
        LINES.put(key, line);
        return line;
    }
}
