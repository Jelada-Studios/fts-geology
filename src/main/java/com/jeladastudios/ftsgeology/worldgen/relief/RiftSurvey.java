// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * For trying it out (round 173): the ground beside a relief rift's cracks over the loaded chunks of a box, by how far
 * from the crack's edge a column is -- 0-8, 8-16, 16-32 and 32-64 blocks -- what its top block is: grass and soil,
 * the white flat (sinter, travertine, calcite), crust, mats, mud, water, other; how wide the white flat runs across
 * the box's rows; how many springs and steam vents the band holds, and how long its axis is.
 */
public final class RiftSurvey {

    private RiftSurvey() {}

    private static final String[] KIND = {"grass", "white", "crust", "mat", "mud", "water", "other"};
    private static final double[] EDGE = {0, 8, 16, 32, 64};

    public static String survey(ServerLevel level, int cx, int cz, int half) {
        long[][] n = new long[EDGE.length - 1][KIND.length];
        List<Integer> runs = new ArrayList<>();
        int springs = 0, springsNear = 0, vents = 0, missing = 0;
        double alongMin = Double.MAX_VALUE, alongMax = -Double.MAX_VALUE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        java.util.Map<String, Integer> ids = new java.util.HashMap<>();
        List<String> whiteAt = new ArrayList<>();
        for (int z = cz - half; z <= cz + half; z++) {
            int run = 0;
            for (int x = cx - half; x <= cx + half; x++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) {
                    missing++;
                    run = endRun(runs, run);
                    continue;
                }
                double[] c = ReliefGround.crackAt(x, z, EDGE[EDGE.length - 1]);
                if (c == null || c[3] < 0.5) {
                    run = endRun(runs, run);
                    continue;
                }
                if (c[1] < 8) {
                    alongMin = Math.min(alongMin, c[0]);
                    alongMax = Math.max(alongMax, c[0]);
                }
                int bin = 0;
                while (bin < EDGE.length - 2 && c[1] >= EDGE[bin + 1]) bin++;
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
                BlockState s = chunk.getBlockState(m.set(x, top, z));
                int y = top;
                // Under a plant or a leaf, its ground; a chimney, mud or a mat is the ground itself.
                while (y > top - 4 && (s.isAir() || s.getFluidState().isEmpty() && (s.canBeReplaced()
                        || s.is(net.minecraft.tags.BlockTags.LEAVES) || s.is(net.minecraft.tags.BlockTags.LOGS)))) {
                    y--;
                    s = chunk.getBlockState(m.set(x, y, z));
                }
                int k = kind(s);
                n[bin][k]++;
                if (k != 0 && k != 5) {
                    ids.merge(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock()).toString(), 1, Integer::sum);
                    if (k == 1 && whiteAt.size() < 4) whiteAt.add(x + "," + y + "," + z);
                }
                run = k == 1 ? run + 1 : endRun(runs, run);
                for (int dy = -2; dy <= 3; dy++) {
                    BlockState v = chunk.getBlockState(m.set(x, top + dy, z));
                    if (v.is(ModBlocks.STEAM_VENT.get())) {
                        vents++;
                        break;
                    }
                }
                if (s.is(ModBlocks.HOT_SPRING.get()) || chunk.getBlockState(m.set(x, y - 1, z)).is(ModBlocks.HOT_SPRING.get())) {
                    springs++;
                    if (c[1] < 24) springsNear++;
                }
            }
            endRun(runs, run);
        }
        StringBuilder sb = new StringBuilder("rift survey:");
        long all = 0, painted = 0;
        for (int b = 0; b < EDGE.length - 1; b++) {
            long t = 0;
            for (long v : n[b]) t += v;
            all += t;
            painted += t - n[b][0] - n[b][5];
            sb.append(String.format(Locale.ROOT, " [%.0f-%.0f: %d cols", EDGE[b], EDGE[b + 1], t));
            for (int k = 0; k < KIND.length; k++) {
                sb.append(String.format(Locale.ROOT, " %s %.0f%%", KIND[k], t == 0 ? 0.0 : 100.0 * n[b][k] / t));
            }
            sb.append(']');
        }
        Collections.sort(runs);
        double km = alongMax > alongMin ? (alongMax - alongMin) * 10.0 / 1000.0 : 0.0;
        sb.append(String.format(Locale.ROOT, "; altered %.0f%% of the band; white runs %d, median %d, p90 %d, max %d; axis %.1f km,"
                        + " steam vent columns %d (%.1f/km), spring columns %d (%.0f%% within 24); %d columns not loaded",
                all == 0 ? 0.0 : 100.0 * painted / all, runs.size(), runs.isEmpty() ? 0 : runs.get(runs.size() / 2),
                runs.isEmpty() ? 0 : runs.get((int) (runs.size() * 0.9)), runs.isEmpty() ? 0 : runs.get(runs.size() - 1),
                km, vents, km == 0 ? 0.0 : vents / km, springs, springs == 0 ? 0.0 : 100.0 * springsNear / springs, missing));
        sb.append("; tops ");
        ids.entrySet().stream().sorted((p, q) -> q.getValue() - p.getValue()).limit(14)
                .forEach(e -> sb.append(e.getKey()).append(' ').append(e.getValue()).append(", "));
        sb.append("white at ").append(whiteAt);
        return sb.toString();
    }

    private static int endRun(List<Integer> runs, int run) {
        if (run > 0) runs.add(run);
        return 0;
    }

    private static int kind(BlockState s) {
        if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.PODZOL) || s.is(Blocks.ROOTED_DIRT)
                || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.SNOW)) return 0;
        if (s.is(ModBlocks.SINTER.get()) || s.is(ModBlocks.TRAVERTINE.get()) || s.is(Blocks.CALCITE)) return 1;
        if (s.is(ModBlocks.SINTER_CRUST.get())) return 2;
        if (s.is(ModBlocks.MICROBIAL_MAT_ORANGE.get()) || s.is(ModBlocks.MICROBIAL_MAT_YELLOW.get())
                || s.is(ModBlocks.MICROBIAL_MAT_BROWN.get()) || s.is(ModBlocks.MICROBIAL_MAT_GREEN.get())) return 3;
        if (s.is(Blocks.MUD) || s.is(ModBlocks.MUD_POT.get())) return 4;
        if (s.is(ModBlocks.STEAM_VENT.get()) || s.is(ModBlocks.NATIVE_SULFUR.get())) return 2;
        if (!s.getFluidState().isEmpty()) return 5;
        return 6;
    }
}
