package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Grand Prismatic's outer fan: past the pool's own coloured rings and its sinter apron, the runoff spreads over the
 * basin in a broad fan of bacterial mats, yellow nearest the pool, then orange, then rusty brown, in streaks that follow
 * the water out, with white sinter showing between them; reaching further one way, downhill towards the river, than the
 * others. What makes the real spring "grand" from a distance is this fan as much as the pool.
 *
 * <p>Laid a chunk at a time from the surface pass of every chunk it covers (as Mammoth's terraces are), on the ground's
 * own top: nothing outside the chunk is read or written. Trees and plants on it are taken off; water, rivers and the
 * pool itself are left alone.</p>
 */
public final class PrismaticFan {

    /** Where the fan starts, past the pool's rings and apron, and how far it reaches at most, blocks. */
    static final int FROM = 44, MOST = 96;
    /**
     * Where the fan starts in a world made since FAN_CLOSES: in from {@link #FROM}, filling with yellow mat the bare
     * floor left between the pool's rings and the fan where the pool is narrower; what the pool laid is left alone.
     */
    static final int NEAR = 20;

    private PrismaticFan() {}

    /** Paints this chunk's share of the fan round the pool at {@code gx, gz}. */
    public static void paintChunk(ServerLevel level, ChunkPos cp, int gx, int gz) {
        double off = Math.hypot(cp.getMiddleBlockX() - gx, cp.getMiddleBlockZ() - gz);
        boolean closes = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FAN_CLOSES);
        int from = closes ? NEAR : FROM;
        if (off > MOST + 12 || off < from - 24) return;
        long seed = level.getSeed();
        // The way the fan runs furthest: the world's, for this pool.
        double downhill = SeedHash.rand01(SeedHash.hash(seed, gx, gz, 0x9F4A1L)) * Math.PI * 2;
        BlockState yellow = ModBlocks.MICROBIAL_MAT_YELLOW.get().defaultBlockState();
        BlockState orange = ModBlocks.MICROBIAL_MAT_ORANGE.get().defaultBlockState();
        BlockState brown = ModBlocks.MICROBIAL_MAT_BROWN.get().defaultBlockState();
        BlockState sinter = ModBlocks.SINTER.get().defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = cp.getMinBlockX(); x <= cp.getMaxBlockX(); x++) {
            for (int z = cp.getMinBlockZ(); z <= cp.getMaxBlockZ(); z++) {
                double dx = x - gx, dz = z - gz, d = Math.hypot(dx, dz);
                if (d < from || d > MOST) continue;
                // Between the pool's rings and the fan: the bare floor only, never the pool's sinter rim.
                if (d < FROM) {
                    paint(level, m, x, z, yellow, false);
                    continue;
                }
                double angle = Math.atan2(dz, dx);
                // Reaching furthest downhill, least uphill.
                double reach = 62 + 30 * Math.cos(angle - downhill);
                // Streaks that follow the water out: the angle read in narrow wedges, each its own length.
                int wedge = (int) Math.floor((angle + Math.PI) / (Math.PI * 2) * 72);
                double streak = SeedHash.rand01(SeedHash.hash(seed, gx + wedge, gz, 0x9F4A2L));
                double end = reach * (0.75 + 0.3 * streak);
                if (d > end) continue;
                double t = (d - FROM) / Math.max(1, end - FROM);
                // A scatter of white between the streaks, more of it towards the fan's end.
                if (SeedHash.rand01(SeedHash.hash(seed, x, z, 0x9F4A3L)) < 0.08 + 0.25 * t * t) {
                    paint(level, m, x, z, sinter, true);
                    continue;
                }
                paint(level, m, x, z, t < 0.28 ? yellow : t < 0.65 ? orange : brown, true);
            }
        }
    }

    /**
     * One column's top, if it is the land's own soft ground or sinter ({@code sinter}: the pool's rim is sinter, kept
     * where the fan only fills a gap), with what stood on it taken off.
     */
    private static void paint(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z, BlockState to, boolean sinter) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE || TerrainProbe.hasFluidAbove(level, x, z)) return;
        BlockState top = level.getBlockState(m.set(x, g, z));
        if (!(top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.DIRT) || top.is(Blocks.COARSE_DIRT) || top.is(Blocks.PODZOL)
                || top.is(Blocks.GRAVEL) || top.is(Blocks.SAND) || sinter && top.is(ModBlocks.SINTER.get())
                || top.is(ModBlocks.SINTER_CRUST.get()) || top.is(Blocks.MUD))) return;
        for (int y = g + 1; y < g + 30; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (!TerrainProbe.isTreePart(s) && !TerrainProbe.isVegetation(s)) break;
            level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(m.set(x, g, z), to, Block.UPDATE_CLIENTS);
    }
}
