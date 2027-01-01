// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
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
     * Where the gap between the pool's rings and the fan is closed from in a world made since FAN_CLOSES
     * ({@link #closeGap}), blocks from the pool's place.
     */
    static final int NEAR = 20;

    private PrismaticFan() {}

    /** Paints this chunk's share of the fan round the pool at {@code gx, gz}. */
    public static void paintChunk(ServerLevel level, ChunkPos cp, int gx, int gz) {
        double off = Math.hypot(cp.getMiddleBlockX() - gx, cp.getMiddleBlockZ() - gz);
        if (off > MOST + 12 || off < FROM - 24) return;
        boolean colours = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FAN_COLOURS);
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
                if (d < FROM || d > MOST) continue;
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
                // FAN_COLOURS: the runoff's own colours, orange and brown, streak by streak and browner further out; the
                // yellow is the pool's rim only.
                if (colours) {
                    paint(level, m, x, z, streak < 0.55 - 0.35 * t ? orange : brown, true);
                    continue;
                }
                paint(level, m, x, z, t < 0.28 ? yellow : t < 0.65 ? orange : brown, true);
            }
        }
    }

    /**
     * The gap between the pool's own rings and the fan closed (FAN_CLOSES), once the pool is laid, by the pool's own
     * chunk (its ground round it is loaded, or it would not have been built): from {@link #NEAR} out to {@link #FROM},
     * the floor left bare round the pool, its sinter apron's crust and gravel, turned to yellow mat; its rim, its water
     * and the colours it laid are left. The fan began at a fixed distance, and where the pool is narrower a band of bare
     * floor cut its rings off from the fan. Done after the pool by its own chunk, the same whatever order the chunks
     * come in.
     */
    public static void closeGap(ServerLevel level, int gx, int gz) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FAN_CLOSES)) return;
        BlockState yellow = ModBlocks.MICROBIAL_MAT_YELLOW.get().defaultBlockState();
        BlockState orange = ModBlocks.MICROBIAL_MAT_ORANGE.get().defaultBlockState();
        BlockState brown = ModBlocks.MICROBIAL_MAT_BROWN.get().defaultBlockState();
        // FAN_COLOURS: brown, the pool's outermost ring carried on, with the odd orange streak; yellow laid a second ring.
        boolean colours = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FAN_COLOURS);
        long seed = level.getSeed();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = gx - FROM; x <= gx + FROM; x++) {
            for (int z = gz - FROM; z <= gz + FROM; z++) {
                double d = Math.hypot(x - gx, z - gz);
                if (d < NEAR || d >= FROM) continue;
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
                BlockState to = yellow;
                if (colours) {
                    int wedge = (int) Math.floor((Math.atan2(z - gz, x - gx) + Math.PI) / (Math.PI * 2) * 72);
                    to = SeedHash.rand01(SeedHash.hash(seed, gx + wedge, gz, 0x9F4A2L)) < 0.3 ? orange : brown;
                }
                paint(level, m, x, z, to, false);
            }
        }
    }

    /**
     * One column's top, if it is the land's own soft ground or sinter ({@code sinter}: the pool's rim is sinter, kept
     * where the fan only fills a gap), with what stood on it taken off.
     */
    private static void paint(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z, BlockState to, boolean sinter) {
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE || TerrainProbe.hasFluidAbove(level, x, z)) return;
        BlockState top = level.getBlockState(m.set(x, g, z));
        if (!(top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.DIRT) || top.is(Blocks.COARSE_DIRT) || top.is(Blocks.PODZOL)
                || top.is(Blocks.GRAVEL) || top.is(Blocks.SAND) || sinter && top.is(ModBlocks.SINTER.get())
                || top.is(ModBlocks.SINTER_CRUST.get()) || top.is(Blocks.MUD))) return;
        StepClear.off(level, x, g, z);
        for (int y = g + 1; y < g + 30; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (!TerrainProbe.isTreePart(s) && !TerrainProbe.isVegetation(s)) break;
            level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(m.set(x, g, z), to, Block.UPDATE_CLIENTS);
    }
}
