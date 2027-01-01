// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.mojang.brigadier.context.CommandContext;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import java.util.ArrayList;
import java.util.Locale;
import java.util.List;
import java.util.concurrent.CompletableFuture;


/** /geology terrain: the ground the generator makes, measured without loading a chunk, and its climate and rivers. */
public final class TerrainCommands {

    private TerrainCommands() {}

    /**
     * The generator's ground along a line from here, every eight blocks, without loading a chunk: for measuring
     * the terrain the plates make. Prints the heights as a row and a summary.
     */
    static int terrain(CommandContext<CommandSourceStack> ctx, int dx, int dz, int length) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (dx == 0 && dz == 0) dx = 1;
        BlockPos at = BlockPos.containing(source.getPosition());
        var generator = level.getChunkSource().getGenerator();
        var state = level.getChunkSource().randomState();
        int step = 8, n = length / step;
        StringBuilder row = new StringBuilder();
        int max = Integer.MIN_VALUE, min = Integer.MAX_VALUE, sum = 0, high = 0, sea = 0, steepest = 0, walls = 0;
        int sealevel = level.getSeaLevel(), previous = Integer.MIN_VALUE;
        for (int i = 0; i <= n; i++) {
            int x = at.getX() + dx * i * step, z = at.getZ() + dz * i * step;
            int y = generator.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, state);
            if (i > 0) row.append(' ');
            row.append(y);
            max = Math.max(max, y); min = Math.min(min, y); sum += y;
            if (y >= 120) high++;
            if (y < sealevel) sea++;
            if (previous != Integer.MIN_VALUE) {
                int rise = Math.abs(y - previous);
                steepest = Math.max(steepest, rise);
                if (rise >= 2 * step) walls++;
            }
            previous = y;
        }
        final int count = n + 1, fmax = max, fmin = min, fhigh = high, fsea = sea, fdx = dx, fdz = dz;
        final double mean = (double) sum / count;
        // A wall: two samples eight blocks apart whose ground differs by sixteen or more.
        String line = String.format(Locale.ROOT, "terrain from %d,%d along %+d,%+d for %d: max %d, min %d, mean %.1f, above 120: %d blocks, under sea: %d blocks, steepest step %d, walls %d",
                at.getX(), at.getZ(), fdx, fdz, length, fmax, fmin, mean, fhigh * step, fsea * step, steepest, walls);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        source.sendSuccess(() -> Component.literal(row.toString()).withStyle(ChatFormatting.GRAY), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("terrain heights: {}", row);
        return 1;
    }

    /**
     * The router's density down one column, for telling a two-dimensional spike from a three-dimensional one.
     *
     * <p>A cliff in the offset shows here as a column that is solid all the way from its top; a lump of the
     * blended noise standing on its own shows as solid, then air, then solid again. The slope of the density
     * between two heights is {@code -4 * factor / 128}, so the factor the column is actually being built with
     * can be read off it, and that is the number that decides how far the noise may move the surface.</p>
     */
    /**
     * Where the ground jumps at a plate's edge, for a test. Over a square round here, every place two samples
     * {@code step} apart stand on different plates is walked across a block at a time, and the biggest rise between two
     * neighbouring columns there is set against the ground's own slope just beyond, on both sides. A field that does not
     * meet itself across the line -- the rift of round 142, sunk on the continent's side and level on the ocean's --
     * shows as a jump many times the slope round it. Rivers cut their own walls and are left out. The worst go to the
     * log, with the kind of boundary and of the plates either side.
     */
    static int terrainSeams(CommandContext<CommandSourceStack> ctx, int half, int step) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        record Pos(int blockX, int blockY, int blockZ) implements net.minecraft.world.level.levelgen.DensityFunction.FunctionContext {}
        var router = level.getChunkSource().randomState().router();
        double span = level.getMaxBuildHeight() - level.getMinBuildHeight();
        double grad = 1.5 - (64.0 - level.getMinBuildHeight()) * (8.0 / span);
        long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
        var params = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        java.util.function.IntBinaryOperator ground = (x, z) ->
                (int) Math.round(128.0 + 128.0 * (router.depth().compute(new Pos(x, 64, z)) - grad));
        int n = 2 * (half / step) + 1;
        long[][] plate = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                plate[i][j] = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.sampleAt(seed, params,
                        at.getX() + (i - n / 2) * step, at.getZ() + (j - n / 2) * step).plateId();
            }
        }
        record Seam(int x, int z, int jump, double slope, String kind) {}
        List<Seam> seams = new ArrayList<>();
        int pad = 8, crossings = 0, rivers = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                    int a = i + d[0], b = j + d[1];
                    if (a >= n || b >= n || plate[i][j] == plate[a][b]) continue;
                    crossings++;
                    int x0 = at.getX() + (i - n / 2) * step, z0 = at.getZ() + (j - n / 2) * step;
                    int[] h = new int[step + 2 * pad + 1];
                    for (int t = 0; t < h.length; t++) h[t] = ground.applyAsInt(x0 + d[0] * (t - pad), z0 + d[1] * (t - pad));
                    int jump = 0, jt = pad;
                    for (int t = pad; t < pad + step; t++) {
                        int r = Math.abs(h[t + 1] - h[t]);
                        if (r > jump) { jump = r; jt = t; }
                    }
                    double outside = 0;
                    for (int t = 0; t < pad; t++) outside += Math.abs(h[t + 1] - h[t]);
                    for (int t = pad + step; t < h.length - 1; t++) outside += Math.abs(h[t + 1] - h[t]);
                    double slope = outside / (2.0 * pad);
                    int jx = x0 + d[0] * (jt - pad), jz = z0 + d[1] * (jt - pad);
                    if (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.near(jx, jz) > 0.0) { rivers++; continue; }
                    var s = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.sampleAt(seed, params, jx, jz);
                    String kind = s.boundaryType() + " " + s.plateKind() + "/" + s.neighbourKind();
                    seams.add(new Seam(jx, jz, jump, slope, kind));
                }
            }
        }
        seams.sort((p, q) -> Double.compare(q.jump() - 3 * q.slope(), p.jump() - 3 * p.slope()));
        int over6 = 0, over12 = 0, over20 = 0;
        java.util.Map<String, int[]> byKind = new java.util.TreeMap<>();
        for (Seam s : seams) {
            double excess = s.jump() - 3 * s.slope();
            if (excess > 6) over6++;
            if (excess > 12) over12++;
            if (excess > 20) over20++;
            int[] k = byKind.computeIfAbsent(s.kind(), x -> new int[2]);
            k[0]++;
            if (excess > 6) k[1]++;
        }
        String line = String.format(Locale.ROOT,
                "terrain seams at %d,%d, half %d every %d: %d crossings, %d by a river left out, jump over 3x the slope by 6+ %d, 12+ %d, 20+ %d",
                at.getX(), at.getZ(), half, step, crossings, rivers, over6, over12, over20);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        byKind.forEach((k, v) -> com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("terrain seams kind {}: {} crossings, {} jumps", k, v[0], v[1]));
        for (int i = 0; i < Math.min(15, seams.size()); i++) {
            Seam s = seams.get(i);
            String row = String.format(Locale.ROOT, "terrain seam %d,%d jump %d slope %.1f %s", s.x(), s.z(), s.jump(), s.slope(), s.kind());
            source.sendSuccess(() -> Component.literal(row).withStyle(ChatFormatting.GRAY), false);
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", row);
        }
        return 1;
    }

    static int terrainColumn(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        record Pos(int blockX, int blockY, int blockZ) implements net.minecraft.world.level.levelgen.DensityFunction.FunctionContext {}
        var router = level.getChunkSource().randomState().router();
        // The offset, read off the depth: depth = a gradient in y plus the offset, and the gradient at 64 is
        // known from the preset's own slope of one over a hundred and twenty-eight.
        double dep = router.depth().compute(new Pos(at.getX(), 64, at.getZ()));
        double span = level.getMaxBuildHeight() - level.getMinBuildHeight();
        double grad = 1.5 - (64.0 - level.getMinBuildHeight()) * (8.0 / span);
        int flat = (int) Math.round(128.0 + 128.0 * (dep - grad));
        StringBuilder row = new StringBuilder();
        int noCave = Integer.MIN_VALUE, withCave = Integer.MIN_VALUE, gaps = 0, eaten = 0;
        boolean wasSolid = false;
        for (int y = Math.min(level.getMaxBuildHeight() - 8, flat + 24); y >= Math.max(level.getMinBuildHeight() + 8, flat - 120); y -= 4) {
            double i0 = router.initialDensityWithoutJaggedness().compute(new Pos(at.getX(), y, at.getZ()));
            double d = router.finalDensity().compute(new Pos(at.getX(), y, at.getZ()));
            if (i0 > 0 && noCave == Integer.MIN_VALUE) noCave = y;
            if (d > 0 && withCave == Integer.MIN_VALUE) withCave = y;
            if (i0 > 0 && d <= 0) eaten++;
            if (d <= 0 && wasSolid) gaps++;
            wasSolid = d > 0;
            if (row.length() < 760) {
                row.append(y).append(':').append(String.format(Locale.ROOT, "%.2f/%.2f", i0, d)).append(' ');
            }
        }
        String line = String.format(Locale.ROOT,
                "terrain column at %d,%d: offset ground %d, first solid without caves %d, with them %d, samples caves ate %d, gaps %d",
                at.getX(), at.getZ(), flat, noCave, withCave, eaten, gaps);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        String river = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.describe(at.getX(), at.getZ());
        source.sendSuccess(() -> Component.literal("river: " + river), false);
        source.sendSuccess(() -> Component.literal(row.toString()).withStyle(ChatFormatting.GRAY), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("terrain density: {}", row);
        return 1;
    }

    /**
     * Whether a column's ground is a cave mouth rather than a face, for telling one from the other in a grid.
     *
     * <p>The generator's height counts an open cave as ground, so a cheese cave that reaches a hillside reads as a
     * step as deep as the cave. A seventy-four block step measured in the tall world's badlands was one of these:
     * one column wide, with the two columns either side of it within a block of each other, and the ground above
     * it whole. Without this the grid says "tallest step 74" and a round goes looking for a cliff that is not
     * there.</p>
     */
    private static String cavesAt(ServerLevel level, int x, int z) {
        record Pos(int blockX, int blockY, int blockZ) implements net.minecraft.world.level.levelgen.DensityFunction.FunctionContext {}
        var router = level.getChunkSource().randomState().router();
        double dep = router.depth().compute(new Pos(x, 64, z));
        double span = level.getMaxBuildHeight() - level.getMinBuildHeight();
        double grad = 1.5 - (64.0 - level.getMinBuildHeight()) * (8.0 / span);
        int flat = (int) Math.round(128.0 + 128.0 * (dep - grad));
        int noCave = Integer.MIN_VALUE, withCave = Integer.MIN_VALUE;
        for (int y = Math.min(level.getMaxBuildHeight() - 8, flat + 24);
             y >= Math.max(level.getMinBuildHeight() + 8, flat - 160); y -= 2) {
            if (noCave == Integer.MIN_VALUE
                    && router.initialDensityWithoutJaggedness().compute(new Pos(x, y, z)) > 0) noCave = y;
            if (withCave == Integer.MIN_VALUE
                    && router.finalDensity().compute(new Pos(x, y, z)) > 0) withCave = y;
            if (noCave != Integer.MIN_VALUE && withCave != Integer.MIN_VALUE) break;
        }
        if (noCave == Integer.MIN_VALUE || withCave == Integer.MIN_VALUE) return "no reading";
        return String.format(Locale.ROOT, "solid from %d, open to %d", noCave, withCave);
    }

    /** What the river network says about a column, for telling a channel's own wall from the hillside's. */
    private static String channelAt(int x, int z) {
        com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a =
                com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x, z);
        if (a.distance() == Double.MAX_VALUE) return "no channel";
        return String.format(Locale.ROOT, "channel %.1f out of a %.1f bed, water %.1f, floor %.1f",
                a.distance(), a.halfWidth(), a.water(), a.floor());
    }

    /**
     * The generator's ground on a square grid round here, for the shape of a mountain or a slope: the highest and
     * lowest ground, how much of the square lies within three blocks of the top (a flat-topped mountain has a lot),
     * how the high ground spreads, how many neighbouring samples stand at exactly the same height (ground stepped
     * into contour terraces has a lot, and shows them as lines up a hillside), and how many differ by more than
     * twice their spacing.
     */
    static int terrainGrid(CommandContext<CommandSourceStack> ctx, int half, int step) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        var generator = level.getChunkSource().getGenerator();
        var state = level.getChunkSource().randomState();
        int n = 2 * (half / step) + 1;
        int[][] h = new int[n][n];
        int max = Integer.MIN_VALUE, min = Integer.MAX_VALUE;
        long sum = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int x = at.getX() + (i - n / 2) * step, z = at.getZ() + (j - n / 2) * step;
                int y = generator.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                h[i][j] = y;
                max = Math.max(max, y);
                min = Math.min(min, y);
                sum += y;
            }
        }
        // The biggest rise between two neighbouring samples, and how many of them are cliffs: a shaved hillside
        // that stops dead shows up here and nowhere else in this line, because a single sheer face is a handful
        // of pairs out of tens of thousands and vanishes into every share.
        int tallest = 0, faces = 0, tallX = 0, tallZ = 0;
        int nearTop = 0, steep = 0, walls = 0, pairs = 0, flat = 0;
        int[] bands = new int[8];   // 160-179, 180-199, ... 300-319
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (h[i][j] >= max - 3) nearTop++;
                if (h[i][j] >= 160) bands[Math.min(7, (h[i][j] - 160) / 20)]++;
                for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                    int a = i + d[0], b = j + d[1];
                    if (a >= n || b >= n) continue;
                    int rise = Math.abs(h[i][j] - h[a][b]);
                    pairs++;
                    if (rise == 0) flat++;
                    if (rise >= step) steep++;
                    if (rise >= 2 * step) walls++;
                    if (rise > tallest) {
                        tallest = rise;
                        tallX = at.getX() + (i - n / 2) * step;
                        tallZ = at.getZ() + (j - n / 2) * step;
                    }
                    if (rise >= 8) faces++;
                }
            }
        }
        StringBuilder spread = new StringBuilder();
        for (int b = 0; b < bands.length; b++) {
            if (bands[b] > 0) spread.append(' ').append(160 + 20 * b).append('+').append(':').append(bands[b]);
        }
        String line = String.format(Locale.ROOT, "terrain grid at %d,%d, half %d every %d: %d samples, max %d, min %d, mean %.1f, within 3 of the top %d, level pairs %.1f%%, slope 1+ %.1f%%, slope 2+ %.1f%%, tallest step %d at %d,%d (%s), 8+ steps %d, high ground%s",
                at.getX(), at.getZ(), half, step, n * n, max, min, (double) sum / (n * n), nearTop, 100.0 * flat / Math.max(1, pairs),
                100.0 * steep / Math.max(1, pairs), 100.0 * walls / Math.max(1, pairs), tallest, tallX, tallZ,
                channelAt(tallX, tallZ) + "; " + cavesAt(level, tallX, tallZ),
                faces, spread.length() == 0 ? " none" : spread);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        return 1;
    }

    /**
     * The biomes the generator would pick on a square grid round here, asked above the ground so no cave biome
     * answers: each biome's share of the samples, and how far a biome runs along the grid's rows and columns before
     * the next one starts, on average, which is how large the patches are. Loads no chunk.
     */
    /**
     * The alluvial plains round here, counted as bodies of ground, by the rule the worlds made before round 129 use and
     * by today's: how many there are, how many of them are small pockets, and how much ground they cover.
     */
    /**
     * Where coal may go round here, nothing generated: of the land columns, the share in each rock setting and the
     * share in a basin where coal formed (see CoalGround), by setting.
     */
    static int terrainCoal(CommandContext<CommandSourceStack> ctx, int half, int step) {
        CommandSourceStack source = ctx.getSource();
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > 250_000) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n + ", keep it under 250000"));
            return 0;
        }
        long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
        var params = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        var settings = com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Setting.values();
        long[] land = new long[settings.length], basin = new long[settings.length];
        long[] nearest = new long[settings.length];
        java.util.Arrays.fill(nearest, Long.MAX_VALUE);
        int[][] where = new int[settings.length][2];
        long total = 0, sea = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int x = at.getX() + (i - n / 2) * step, z = at.getZ() + (j - n / 2) * step;
                total++;
                var col = com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.column(seed, params, x, z);
                if (col.setting() == com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Setting.OCEAN_FLOOR) {
                    sea++;
                    continue;
                }
                int k = col.setting().ordinal();
                land[k]++;
                if (com.jeladastudios.ftsgeology.worldgen.CoalGround.basin(source.getLevel(), x, z)) {
                    basin[k]++;
                    long d2 = (long) (x - at.getX()) * (x - at.getX()) + (long) (z - at.getZ()) * (z - at.getZ());
                    if (d2 < nearest[k]) { nearest[k] = d2; where[k][0] = x; where[k][1] = z; }
                }
            }
        }
        long landAll = total - sea, basinAll = 0;
        for (long b : basin) basinAll += b;
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT,
                "coal ground over %d samples: sea floor %.1f%%; of the land, in a basin %.1f%%", total,
                100.0 * sea / total, landAll == 0 ? 0 : 100.0 * basinAll / landAll));
        for (var s : settings) {
            int k = s.ordinal();
            if (land[k] == 0) continue;
            sb.append(String.format(Locale.ROOT, "; %s %.1f%% of land (basin %.0f%%)", s.name().toLowerCase(Locale.ROOT),
                    100.0 * land[k] / landAll, 100.0 * basin[k] / land[k]));
            if (basin[k] > 0) sb.append(String.format(Locale.ROOT, " nearest basin %d %d", where[k][0], where[k][1]));
        }
        String line = sb.toString();
        source.sendSuccess(() -> Component.literal(line), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(line);
        return 1;
    }

    static int terrainPlains(CommandContext<CommandSourceStack> ctx, int half, int step) {
        CommandSourceStack source = ctx.getSource();
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > 250_000) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n + ", keep it under 250000"));
            return 0;
        }
        long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
        var params = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        for (boolean bodies : new boolean[]{false, true}) {
            boolean[][] plain = new boolean[n][n];
            long started = System.nanoTime();
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    int x = at.getX() + (i - n / 2) * step, z = at.getZ() + (j - n / 2) * step;
                    plain[i][j] = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.decide(seed, params, x, z, bodies)
                            == com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role.ALLUVIAL_PLAIN;
                }
            }
            double micros = (System.nanoTime() - started) / 1000.0 / ((double) n * n);
            List<Integer> sizes = new ArrayList<>();
            boolean[][] seen = new boolean[n][n];
            int[] queue = new int[n * n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    if (!plain[i][j] || seen[i][j]) continue;
                    int head = 0, tail = 0;
                    queue[tail++] = i * n + j;
                    seen[i][j] = true;
                    while (head < tail) {
                        int c = queue[head++], ci = c / n, cj = c % n;
                        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                        for (int[] w : ways) {
                            int ni = ci + w[0], nj = cj + w[1];
                            if (ni < 0 || nj < 0 || ni >= n || nj >= n || seen[ni][nj] || !plain[ni][nj]) continue;
                            seen[ni][nj] = true;
                            queue[tail++] = ni * n + nj;
                        }
                    }
                    sizes.add(tail);
                }
            }
            sizes.sort(null);
            long area = 0;
            int under128 = 0, under256 = 0;
            for (int s : sizes) {
                long blocks = (long) s * step * step;
                area += blocks;
                if (blocks < 128L * 128) under128++;
                if (blocks < 256L * 256) under256++;
            }
            String line = String.format(Locale.ROOT,
                    "%s: %d plains, %d under 128x128 blocks, %d under 256x256, %.1f%% of the ground, largest %d blocks2, %.1f us a column",
                    bodies ? "since 129" : "before 129", sizes.size(), under128, under256, 100.0 * area / ((double) n * n * step * step),
                    sizes.isEmpty() ? 0L : (long) sizes.get(sizes.size() - 1) * step * step, micros);
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("[terrain plains] {}", line);
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    static int terrainBiomes(CommandContext<CommandSourceStack> ctx, int half, int step, boolean ground) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > 250_000) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n + ", keep it under 250000"));
            return 0;
        }
        var biomes = level.getChunkSource().getGenerator().getBiomeSource();
        var sampler = level.getChunkSource().randomState().sampler();
        int qy = net.minecraft.core.QuartPos.fromBlock(level.getMaxBuildHeight() - 16);
        String[][] name = new String[n][n];
        boolean[][] land = new boolean[n][n];
        int[][] bands = new int[n][n];
        java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int x = at.getX() + (i - n / 2) * step, z = at.getZ() + (j - n / 2) * step;
                int qx = net.minecraft.core.QuartPos.fromBlock(x), qz = net.minecraft.core.QuartPos.fromBlock(z);
                int askY = qy;
                if (ground) {
                    int top = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.top(x, z);
                    if (top != Integer.MIN_VALUE) askY = net.minecraft.core.QuartPos.fromBlock(top + 2);
                }
                var biome = biomes.getNoiseBiome(qx, askY, qz, sampler);
                bands[i][j] = bands(sampler.sample(qx, qy, qz));
                String b = biome.unwrapKey().map(k -> k.location().toString().replace("minecraft:", "")).orElse("?");
                name[i][j] = b;
                land[i][j] = !(biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN) || biome.is(net.minecraft.tags.BiomeTags.IS_DEEP_OCEAN)
                        || biome.is(net.minecraft.tags.BiomeTags.IS_RIVER) || biome.is(net.minecraft.tags.BiomeTags.IS_BEACH));
                counts.merge(b, 1, Integer::sum);
            }
        }
        int changes = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j + 1 < n; j++) {
                if (!name[i][j].equals(name[i][j + 1])) changes++;
                if (!name[j][i].equals(name[j + 1][i])) changes++;
            }
        }
        // Every sample lies on one row and one column; each line starts one run and every change starts another.
        double run = (double) step * 2 * n * n / (2 * n + changes);
        // The same over the land alone, stepping across rivers, beaches and the sea, which cut every line every few
        // hundred blocks whatever the size of the patches either side.
        long landSamples = 0, landRuns = 0, landChanges = 0, landSteps = 0, noBand = 0, ours = 0;
        long[] byParameter = new long[BAND_NAMES.length], everyStep = new long[BAND_NAMES.length];
        for (int line = 0; line < 2 * n; line++) {
            String previous = null;
            int previousBands = 0;
            for (int k = 0; k < n; k++) {
                int i = line < n ? line : k, j = line < n ? k : line - n;
                if (!land[i][j]) continue;
                landSamples++;
                // How often each parameter crosses a band on any step over the land, biome change or not: a
                // parameter that crosses on most steps anyway is not what makes the biomes change.
                if (previous != null) {
                    landSteps++;
                    for (int p = 0; p < BAND_NAMES.length; p++) {
                        if (crossed(previousBands, bands[i][j], p)) everyStep[p]++;
                    }
                }
                if (!name[i][j].equals(previous)) {
                    landRuns++;
                    if (previous != null) {
                        // Which climate parameters crossed a band of the biome table between the two samples.
                        landChanges++;
                        boolean any = false;
                        for (int p = 0; p < BAND_NAMES.length; p++) {
                            if (crossed(previousBands, bands[i][j], p)) {
                                byParameter[p]++;
                                any = true;
                            }
                        }
                        if (!any) noBand++;
                        if (previous.startsWith("fts_geology:") || name[i][j].startsWith("fts_geology:")) ours++;
                    }
                }
                previous = name[i][j];
                previousBands = bands[i][j];
            }
        }
        double landRun = landRuns == 0 ? 0.0 : (double) step * landSamples / landRuns;
        StringBuilder why = new StringBuilder();
        for (int p = 0; p < BAND_NAMES.length; p++) {
            why.append(String.format(Locale.ROOT, " %s %.0f/%.0f%%,", BAND_NAMES[p], 100.0 * byParameter[p] / Math.max(1, landChanges),
                    100.0 * everyStep[p] / Math.max(1, landSteps)));
        }
        StringBuilder top = new StringBuilder();
        final int total = n * n;
        counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(16).forEach(e ->
                top.append(String.format(Locale.ROOT, "%s %s %.1f%%", top.length() == 0 ? "" : ",", e.getKey(),
                        100.0 * e.getValue() / total)));
        String line = String.format(Locale.ROOT, "terrain biomes at %d,%d, half %d every %d: %d samples, %d biomes, mean run %.0f blocks, on land %.0f; land changes %d of %d steps, band crossed (at a change/on any step):%s none %.0f%%, one of ours %.0f%%;%s",
                at.getX(), at.getZ(), half, step, total, counts.size(), run, landRun, landChanges, landSteps, why,
                100.0 * noBand / Math.max(1, landChanges), 100.0 * ours / Math.max(1, landChanges), top);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        return 1;
    }

    /** The parameters of the overworld biome table, and the edges of its bands: a biome only changes across one. */
    private static final String[] BAND_NAMES = {"temperature", "humidity", "continentalness", "erosion", "weirdness"};
    private static final float[][] BAND_EDGES = {
            {-0.45F, -0.15F, 0.2F, 0.55F},
            {-0.35F, -0.1F, 0.1F, 0.3F},
            {-1.05F, -0.455F, -0.19F, -0.11F, 0.03F, 0.3F},
            {-0.78F, -0.375F, -0.2225F, 0.05F, 0.45F, 0.55F},
            {-0.93333334F, -0.7666667F, -0.56666666F, -0.4F, -0.26666668F, -0.05F, 0.05F, 0.26666668F, 0.4F,
                    0.56666666F, 0.7666667F, 0.93333334F}};

    /** Whether two samples lie in different bands of parameter {@code p}. */
    private static boolean crossed(int a, int b, int p) {
        return ((a ^ b) >> (3 * p) & (p == 4 ? 15 : 7)) != 0;
    }

    /** A sample's band in each parameter, three bits apiece and four for weirdness's thirteen slices. */
    private static int bands(net.minecraft.world.level.biome.Climate.TargetPoint t) {
        long[] v = {t.temperature(), t.humidity(), t.continentalness(), t.erosion(), t.weirdness()};
        int packed = 0;
        for (int p = 0; p < v.length; p++) {
            float value = net.minecraft.world.level.biome.Climate.unquantizeCoord(v[p]);
            int band = 0;
            for (float edge : BAND_EDGES[p]) if (value >= edge) band++;
            packed |= band << (3 * p);
        }
        return packed;
    }

    /** The level the water in a rift's crack stands to at a column (FISSURE_LEVELS), for the readout; empty without it. */
    private static String fissureWater(int x, int z) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS)) return "";
        int floor = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.top(x, z);
        int w = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.fissureWaterTop(x, z, floor);
        return w == Integer.MIN_VALUE ? ", dry" : ", water to y " + w;
    }

    /** The plate density fields at this column, as the terrain generator sees them, and the seeds in play. */
    static int terrainHere(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        record Pos(int blockX, int blockY, int blockZ) implements net.minecraft.world.level.levelgen.DensityFunction.FunctionContext {}
        Pos pos = new Pos(at.getX(), 64, at.getZ());
        StringBuilder sb = new StringBuilder();
        for (String f : new String[] {"continents", "erosion", "ridges", "relief", "spline", "grip", "dem", "range", "landmark", "valley", "crest", "graben"}) {
            sb.append(f).append(' ').append(String.format(Locale.ROOT, "%.3f", com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.Field.valueOf(f.toUpperCase(Locale.ROOT)), com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(), com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), at.getX(), at.getZ()))).append("; ");
        }
        var generator = level.getChunkSource().getGenerator();
        int base = generator.getBaseHeight(at.getX(), at.getZ(), net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, level.getChunkSource().randomState());
        sb.append(String.format(Locale.ROOT, "apron %.3f; belt %.3f; ",
                com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.apronAt(
                        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(),
                        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), at.getX(), at.getZ()),
                com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(
                        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.Field.BELT,
                        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(),
                        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), at.getX(), at.getZ())));
        var plate = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.sampleAt(com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(), com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), at.getX(), at.getZ());
        String line = String.format(Locale.ROOT, "terrain at %d,%d: %sbase %d, role %s%s; level seed %d, terrain seed %d, own %s, worldgen revision %d%s",
                at.getX(), at.getZ(), sb, base,
                com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.roleAt(at.getX(), at.getZ()),
                com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.worn(plate, com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed()) ? " (worn belt)" : "",
                level.getSeed(), com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(),
                com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level),
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.revision(),
                // The relief world's own climate settings, kept since it was made (ReliefClimate).
                com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                        ? ", " + com.jeladastudios.ftsgeology.worldgen.relief.ReliefClimate.describe() : "");
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        String edges = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.debugAt(
                com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(),
                com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), at.getX(), at.getZ());
        source.sendSuccess(() -> Component.literal(edges).withStyle(ChatFormatting.GRAY), false);
        // The relief world's own kernels and map ground, beside the plate reading they should agree with.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            var fissure = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.fissureAt(at.getX(), at.getZ());
            String kernels = String.format(Locale.ROOT, "relief at %d,%d: graben %.3f, arc %.3f, map ground %d, rift axis %s%s",
                    at.getX(), at.getZ(), com.jeladastudios.ftsgeology.worldgen.relief.Relief.graben(at.getX(), at.getZ()),
                    com.jeladastudios.ftsgeology.worldgen.relief.Relief.arc(at.getX(), at.getZ()),
                    com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.top(at.getX(), at.getZ()),
                    com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHere(at.getX(), at.getZ()),
                    fissure == null ? "" : String.format(Locale.ROOT, ", fissure drop %.1f depth %.1f pool %d%s%s%s",
                            fissure.drop(), fissure.depth(), fissure.pool(), fissure.lava() ? " lava" : "",
                            fissure.plug() > 0.0 ? String.format(Locale.ROOT, " plug %.1f", fissure.plug()) : "",
                            fissureWater(at.getX(), at.getZ())));
            source.sendSuccess(() -> Component.literal(kernels).withStyle(ChatFormatting.GRAY), false);
        }
        String made = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.describe(level);
        source.sendSuccess(() -> Component.literal(made).withStyle(ChatFormatting.GRAY), false);
        // The climate the mountains here are belted by: the sea-level temperature and the heights the lines lie at.
        var sampler = level.getChunkSource().randomState().sampler();
        int qx = net.minecraft.core.QuartPos.fromBlock(at.getX()), qz = net.minecraft.core.QuartPos.fromBlock(at.getZ());
        double t = com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.warmth(sampler, sampler.sample(qx, 0, qz), qx, qz);
        double yearC = com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.seaLevel(t);
        double seaC = com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.summer(yearC)
                + com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.waver(at.getX(), at.getZ());
        double metres = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.METRES_PER_BLOCK
                / com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params().horizontal();
        String belts = String.format(Locale.ROOT, "belts: climate temperature %.2f, at the sea %.1f C a year, %.1f C in summer, %.0f m a block; tree line y %d, snow line y %d; here (y %d) %.1f C in summer, %s; the lines' shift here %.2f C (its faces %.2f C)",
                t, yearC, seaC, metres, com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.treeLine(seaC, level.getSeaLevel(), metres),
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.snowLine(seaC, level.getSeaLevel(), metres), base,
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.at(seaC, base, level.getSeaLevel(), metres),
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.belt(
                        com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.at(seaC, base, level.getSeaLevel(), metres)),
                com.jeladastudios.ftsgeology.worldgen.terrain.BeltShift.at(at.getX(), at.getZ()),
                com.jeladastudios.ftsgeology.worldgen.terrain.BeltShift.faceAt(at.getX(), at.getZ()));
        source.sendSuccess(() -> Component.literal(belts).withStyle(ChatFormatting.GRAY), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", belts);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", com.jeladastudios.ftsgeology.worldgen.terrain.BeltShift.summary());
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("edges: {}", edges);
        return 1;
    }

    /**
     * How much the generator's rivers wind, on a square grid round here asked of the biome source above the ground:
     * the river cells joined eight ways into rivers, and for each river the longest path through it (the farthest
     * cell from the farthest cell, diagonals at root two) against the straight distance between that path's ends.
     * A straight river is 1. Rivers shorter than {@code minPath} cells are left out of the median. Loads no chunk.
     */
    static int terrainRivers(CommandContext<CommandSourceStack> ctx, int half, int step, int minPath) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > 250_000) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n + ", keep it under 250000"));
            return 0;
        }
        var biomes = level.getChunkSource().getGenerator().getBiomeSource();
        var sampler = level.getChunkSource().randomState().sampler();
        int qy = net.minecraft.core.QuartPos.fromBlock(level.getMaxBuildHeight() - 16);
        boolean[] river = new boolean[n * n];
        int rivers = 0;
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int x = at.getX() + (i - n / 2) * step, z = at.getZ() + (j - n / 2) * step;
                var biome = biomes.getNoiseBiome(net.minecraft.core.QuartPos.fromBlock(x), qy, net.minecraft.core.QuartPos.fromBlock(z), sampler);
                if (biome.is(net.minecraft.tags.BiomeTags.IS_RIVER)) { river[j * n + i] = true; rivers++; }
            }
        }
        int[] comp = new int[n * n], queue = new int[n * n];
        double[] dist = new double[n * n];
        java.util.List<Double> ratios = new java.util.ArrayList<>();
        java.util.List<String> longest = new java.util.ArrayList<>();
        int components = 0;
        for (int start = 0; start < n * n; start++) {
            if (!river[start] || comp[start] != 0) continue;
            components++;
            int head = 0, tail = 0;
            queue[tail++] = start; comp[start] = components;
            while (head < tail) {
                int c = queue[head++];
                int cx = c % n, cz = c / n;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int nx = cx + dx, nz = cz + dz;
                    if (nx < 0 || nz < 0 || nx >= n || nz >= n) continue;
                    int m = nz * n + nx;
                    if (river[m] && comp[m] == 0) { comp[m] = components; queue[tail++] = m; }
                }
            }
            int[] cells = java.util.Arrays.copyOf(queue, tail);
            int far = riverFarthest(river, n, cells, start, dist);
            int end = riverFarthest(river, n, cells, far, dist);
            double along = dist[end], straight = Math.hypot(end % n - far % n, end / n - far / n);
            if (along < minPath) continue;
            double ratio = straight < 1 ? 1.0 : along / straight;
            ratios.add(ratio);
            longest.add(String.format(Locale.ROOT, "%d cells, path %.0f, straight %.0f, sinuosity %.2f at %d,%d",
                    tail, along * step, straight * step, ratio,
                    at.getX() + (far % n - n / 2) * step, at.getZ() + (far / n - n / 2) * step));
        }
        java.util.Collections.sort(ratios);
        double median = ratios.isEmpty() ? 0 : ratios.get(ratios.size() / 2);
        double mean = ratios.stream().mapToDouble(d -> d).average().orElse(0);
        String line = String.format(Locale.ROOT, "rivers within %d of %d,%d every %d: %d samples, %d river (%.2f%%), %d rivers, %d of %d+ cells: sinuosity median %.2f, mean %.2f",
                half, at.getX(), at.getZ(), step, n * n, rivers, 100.0 * rivers / (n * n), components, ratios.size(), minPath, median, mean);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        for (String l : longest) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("   {}", l);
        return 1;
    }

    /** The river cell farthest along the river from {@code from}, by a search with root-two diagonals; fills dist. */
    private static int riverFarthest(boolean[] river, int n, int[] cells, int from, double[] dist) {
        for (int c : cells) dist[c] = Double.MAX_VALUE;
        java.util.PriorityQueue<double[]> pq = new java.util.PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        dist[from] = 0; pq.add(new double[]{0, from});
        int best = from;
        while (!pq.isEmpty()) {
            double[] top = pq.poll();
            int c = (int) top[1];
            if (top[0] > dist[c]) continue;
            if (dist[c] > dist[best]) best = c;
            int cx = c % n, cz = c / n;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) continue;
                int nx = cx + dx, nz = cz + dz;
                if (nx < 0 || nz < 0 || nx >= n || nz >= n) continue;
                int m = nz * n + nx;
                if (!river[m]) continue;
                double nd = dist[c] + (dx != 0 && dz != 0 ? Math.sqrt(2) : 1);
                if (nd < dist[m]) { dist[m] = nd; pq.add(new double[]{nd, m}); }
            }
        }
        return best;
    }

    /** The share of the generator's ground under the sea within a radius, on a 64-block grid. */
    static int terrainOcean(CommandContext<CommandSourceStack> ctx, int radius) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        var generator = level.getChunkSource().getGenerator();
        var state = level.getChunkSource().randomState();
        int sealevel = level.getSeaLevel();
        int total = 0, sea = 0, mountain = 0;
        for (int x = at.getX() - radius; x <= at.getX() + radius; x += 64) {
            for (int z = at.getZ() - radius; z <= at.getZ() + radius; z += 64) {
                int y = generator.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                total++;
                if (y < sealevel) sea++;
                if (y >= 150) mountain++;
            }
        }
        String line = String.format(Locale.ROOT, "terrain within %d of %d,%d: %d samples, %.1f%% under sea, %.1f%% at or over 150",
                radius, at.getX(), at.getZ(), total, 100.0 * sea / total, 100.0 * mountain / total);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        return 1;
    }

    /**
     * How many blocks of the mod's river water round here would take a naturally spawned salmon, by vanilla's rule
     * and by the one the mod widens it with. Needs the chunks loaded, so it is a measurement tool, not a player's.
     */
    public static int terrainFish(CommandContext<CommandSourceStack> ctx, int half) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        net.minecraft.world.level.block.Block river = ModBlocks.RIVER_WATER.get();
        int wet = 0, plain = 0, ours = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = at.getX() - half; x <= at.getX() + half; x++) {
            for (int z = at.getZ() - half; z <= at.getZ() + half; z++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) continue;
                int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z);
                for (int y = Math.max(level.getMinBuildHeight() + 1, top - 24); y <= top; y++) {
                    p.set(x, y, z);
                    if (!level.getBlockState(p).is(river)) continue;
                    wet++;
                    if (net.minecraft.world.entity.animal.WaterAnimal.checkSurfaceWaterAnimalSpawnRules(
                            net.minecraft.world.entity.EntityType.SALMON, level,
                            net.minecraft.world.entity.MobSpawnType.NATURAL, p, level.random)) {
                        plain++;
                    }
                    if (net.minecraft.world.entity.SpawnPlacements.checkSpawnRules(
                            net.minecraft.world.entity.EntityType.SALMON, level,
                            net.minecraft.world.entity.MobSpawnType.NATURAL, p, level.random)) {
                        ours++;
                    }
                }
            }
        }
        final String out = String.format(Locale.ROOT,
                "fish at %d,%d, half %d: %d river water blocks, %d take a salmon by vanilla's rule, %d by ours",
                at.getX(), at.getZ(), half, wet, plain, ours);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        source.sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /**
     * The channels round here against what the world holds: every loaded column inside a channel's flat bed should
     * have water at the traced level (the sea's at a mouth). Counts the dry ones, how many of those are at a mouth,
     * and what the floor under the water is made of.
     */
    public static int terrainRiversWet(CommandContext<CommandSourceStack> ctx, int half) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        int sea = level.getSeaLevel();
        int bed = 0, dry = 0, dryMouth = 0, dryNarrow = 0, sediment = 0, rock = 0, soil = 0, other = 0;
        java.util.List<String> eg = new java.util.ArrayList<>();
        java.util.TreeMap<String, Integer> under = new java.util.TreeMap<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = at.getX() - half; x <= at.getX() + half; x++) {
            for (int z = at.getZ() - half; z <= at.getZ() + half; z++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) continue;
                var a = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x, z);
                if (a.distance() == Double.MAX_VALUE || a.lake() || a.distance() > a.halfWidth()) continue;
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(x, z, a)) continue;
                int w = (int) Math.floor(a.water());
                if (a.floor() > w - 0.5) continue;
                boolean mouth = w <= sea;
                if (mouth) w = sea - 1;
                bed++;
                var s = level.getBlockState(p.set(x, w, z));
                boolean wet = !s.getFluidState().isEmpty() || s.is(net.minecraft.tags.BlockTags.ICE);
                if (!wet) {
                    dry++;
                    if (mouth || a.water() < sea + 2) dryMouth++;
                    if (a.halfWidth() < 1.5) dryNarrow++;
                    if (eg.size() < 6) eg.add(x + "," + w + "," + z + " " + s.getBlock().getDescriptionId().replace("block.minecraft.", ""));
                    continue;
                }
                int y = w;
                while (y > level.getMinBuildHeight() && !level.getBlockState(p.set(x, y, z)).getFluidState().isEmpty()) y--;
                var f = level.getBlockState(p.set(x, y, z));
                if (f.is(net.minecraft.world.level.block.Blocks.SAND) || f.is(net.minecraft.world.level.block.Blocks.GRAVEL)
                        || f.is(net.minecraft.world.level.block.Blocks.CLAY) || f.is(net.minecraft.world.level.block.Blocks.COBBLESTONE)) sediment++;
                else if (f.is(net.minecraft.tags.BlockTags.DIRT)) soil++;
                else if (f.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)) rock++;
                else other++;
                if (!f.is(net.minecraft.world.level.block.Blocks.SAND) && !f.is(net.minecraft.world.level.block.Blocks.GRAVEL)
                        && !f.is(net.minecraft.world.level.block.Blocks.CLAY) && !f.is(net.minecraft.world.level.block.Blocks.COBBLESTONE)) {
                    under.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(f.getBlock()).getPath(), 1, Integer::sum);
                }
            }
        }
        final String out = String.format(Locale.ROOT,
                "rivers wet within %d of %d,%d: %d bed columns, %d dry (%d at a mouth, %d on a rill) e.g. %s; floors: "
                        + "%d sediment, %d soil, %d rock, %d other %s",
                half, at.getX(), at.getZ(), bed, dry, dryMouth, dryNarrow, eg, sediment, soil, rock, other, under);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /**
     * What the rivers round here can carry, as a mod that runs their water reads it: across the river every four blocks
     * down its middle, the most the water the world holds could carry at critical flow (each wet column of the section
     * {@code h * sqrt(g h)}, its depth in blocks), against the long-run discharge there. Loaded chunks only. Counts the
     * sections that cannot carry it, and where they are: a lake's way out, a step's lip, elsewhere; and whether the
     * drawing or the ground made them shallow.
     */
    public static int terrainRiversCapacity(CommandContext<CommandSourceStack> ctx, int half) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        String[] result = new String[1];
        com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mayWait(() -> result[0] = riversCapacity(level, at, half));
        final String out = result[0];
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    private static String riversCapacity(ServerLevel level, BlockPos at, int half) {
        int sea = level.getSeaLevel();
        double fromLake = 1.0e4, lakeReach = 4 * 8.0 * com.jeladastudios.ftsgeology.hydrology.RiverNetwork.horizontal();
        java.util.List<Double> ratio = new java.util.ArrayList<>(), need = new java.util.ArrayList<>(), ratioApi = new java.util.ArrayList<>();
        int looked = 0, under = 0, uLake = 0, uLip = 0, uOther = 0, uGround = 0, uDrawn = 0, uNarrow = 0, notReady = 0;
        int underApi = 0, aLake = 0, aLip = 0, aOther = 0, aGround = 0, aDrawn = 0, columns = 0, groundHigh = 0;
        java.util.List<String> egApi = new java.util.ArrayList<>();
        int[] depthHist = new int[5];
        java.util.List<String> eg = new java.util.ArrayList<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = (at.getX() - half) & ~3; x <= at.getX() + half; x += 4) {
            for (int z = (at.getZ() - half) & ~3; z <= at.getZ() + half; z += 4) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) continue;
                var a = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x, z);
                if (a.distance() > 0.75 || a.lake() || a.sunk() || a.water() < sea + 1) continue;
                double fl = Math.hypot(a.fx(), a.fz());
                if (!(fl > 0.5)) continue;
                var c = com.jeladastudios.ftsgeology.api.FtsGeologyApi.channel(level, x, z, 0.0, -1L);
                if (c.status() != com.jeladastudios.ftsgeology.api.FtsGeologyApi.Status.PRESENT) {
                    notReady++;
                    continue;
                }
                double q = c.channel().discharge();
                if (!(q > 0.2)) continue;
                double fx = a.fx() / fl, fz = a.fz() / fl, nx = -fz, nz = fx;
                double cap = 0, centre = 0, capApi = 0, centreApi = 0;
                boolean high = false;
                int wet = 0;
                for (int k = -20; k <= 20; k++) {
                    int cx = (int) Math.round(x + k * nx), cz = (int) Math.round(z + k * nz);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, cx, cz)) continue;
                    double[] hb = columnWater(level, p, cx, cz, (int) Math.floor(a.water()) + 3);
                    double h = hb[0];
                    if (!(h > 0.01)) continue;
                    wet++;
                    cap += h * Math.sqrt(9.81 * h);
                    if (k == 0) centre = h;
                    // The same against the drawn water: the network's level here over the bed the world holds.
                    var c2 = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(cx, cz);
                    if (c2.distance() == Double.MAX_VALUE) continue;
                    double hApi = Math.max(0.0, c2.water() - hb[1]);
                    capApi += hApi * Math.sqrt(9.81 * hApi);
                    if (k == 0) centreApi = hApi;
                    columns++;
                    // Over by more than a block: past what laying a floor in whole blocks can leave.
                    if (!c2.lake() && hb[1] > c2.floor() + 1.0) {
                        groundHigh++;
                        if (Math.abs(k) <= 2) high = true;
                    }
                }
                if (wet == 0) continue;
                looked++;
                ratio.add(cap / q);
                ratioApi.add(capApi / q);
                double perColumn = q / wet;
                need.add(Math.cbrt(perColumn * perColumn / 9.81));
                boolean lake = a.fromHead() >= fromLake && a.fromHead() < fromLake + lakeReach;
                var down = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at((int) Math.round(x + 8 * fx), (int) Math.round(z + 8 * fz));
                boolean lip = down.distance() != Double.MAX_VALUE && Math.floor(down.water()) < Math.floor(a.water());
                if (capApi < q) {
                    underApi++;
                    if (lake) aLake++;
                    else if (lip) aLip++;
                    else aOther++;
                    if (high) aGround++;
                    else aDrawn++;
                    if (egApi.size() < 16) {
                        egApi.add(String.format(Locale.ROOT, "%d,%d q %.1f cap %.1f centre %.2f water %.2f bed %.2f hw %.1f %s%s", x, z, q,
                                capApi, centreApi, a.water(), a.bed(), a.halfWidth(), lake ? "lake" : lip ? "lip" : "other", high ? " ground" : ""));
                    }
                }
                if (cap >= q) continue;
                under++;
                depthHist[Math.min(4, (int) Math.floor(centre * 2))]++;
                if (lake) uLake++;
                else if (lip) uLip++;
                else uOther++;
                if (wet <= 2) uNarrow++;
                // The drawing's own depth in blocks here, against what the ground holds.
                int drawn = (int) Math.floor(a.water()) - (int) Math.floor(a.bed());
                if (centre < drawn - 0.5) uGround++;
                else uDrawn++;
                if (eg.size() < 12) {
                    eg.add(String.format(Locale.ROOT, "%d,%d q %.1f cap %.1f wet %d centre %.2f drawn %d hw %.1f %s", x, z, q, cap, wet,
                            centre, drawn, a.halfWidth(), lake ? "lake" : lip ? "lip" : "other"));
                }
            }
        }
        java.util.Collections.sort(ratio);
        java.util.Collections.sort(need);
        java.util.Collections.sort(ratioApi);
        String api = String.format(Locale.ROOT,
                "; against the drawn water: %d cannot carry it (%.1f%%): at a lake's way out %d, at a step's lip %d, elsewhere %d; "
                        + "ground over the drawn floor near the middle %d, as drawn %d; capacity over discharge 10%% %.2f, 50%% %.2f, 90%% %.2f; "
                        + "columns %d, ground over the drawn floor %d; e.g. %s",
                underApi, looked == 0 ? 0.0 : 100.0 * underApi / looked, aLake, aLip, aOther, aGround, aDrawn,
                pct(ratioApi, 0.1), pct(ratioApi, 0.5), pct(ratioApi, 0.9), columns, groundHigh, egApi);
        return String.format(Locale.ROOT,
                "rivers capacity within %d of %d,%d: %d sections (%d not ready), %d cannot carry their discharge at critical flow "
                        + "(%.1f%%): at a lake's way out %d, at a step's lip %d, elsewhere %d; two columns wide or less %d; "
                        + "shallower than drawn %d, as drawn %d; centre depth 0-0.5 %d, 0.5-1 %d, 1-1.5 %d, 1.5-2 %d, 2+ %d; "
                        + "capacity over discharge 10%% %.2f, 50%% %.2f, 90%% %.2f; depth needed 10%% %.2f, 50%% %.2f, 90%% %.2f; e.g. %s",
                half, at.getX(), at.getZ(), looked, notReady, under, looked == 0 ? 0.0 : 100.0 * under / looked, uLake, uLip, uOther,
                uNarrow, uGround, uDrawn, depthHist[0], depthHist[1], depthHist[2], depthHist[3], depthHist[4],
                pct(ratio, 0.1), pct(ratio, 0.5), pct(ratio, 0.9), pct(need, 0.1), pct(need, 0.5), pct(need, 0.9), eg) + api;
    }

    /**
     * How deep the water stands in a column, in blocks (the blocks of it under its top one, and the top one's height),
     * and the top of the bed under it; nought and NaN where the column holds no water.
     */
    private static double[] columnWater(ServerLevel level, BlockPos.MutableBlockPos p, int x, int z, int from) {
        int y = from, floor = Math.max(level.getMinBuildHeight(), from - 8);
        while (y > floor) {
            var s = level.getBlockState(p.set(x, y, z));
            if (!s.getFluidState().isEmpty()) break;
            if (!s.isAir() && !s.canBeReplaced()) return new double[]{0, Double.NaN};
            y--;
        }
        if (y <= floor) return new double[]{0, Double.NaN};
        floor = level.getMinBuildHeight();
        var top = level.getFluidState(p.set(x, y, z));
        double h = top.getHeight(level, p);
        y--;
        while (y > floor && !level.getFluidState(p.set(x, y, z)).isEmpty()) {
            h += 1.0;
            y--;
        }
        return new double[]{h, y + 1.0};
    }

    private static double pct(java.util.List<Double> sorted, double q) {
        if (sorted.isEmpty()) return Double.NaN;
        return sorted.get(Math.min(sorted.size() - 1, (int) Math.floor(q * sorted.size())));
    }

    /**
     * The large ore bodies over a square round here, from the model, without building a chunk: how many of each kind,
     * how many have streams below them, and the nearest few. Worked out off the server thread; answered in chat and log.
     */
    public static int terrainOreBodies(CommandContext<CommandSourceStack> ctx, int half) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        CommandSourceStack src = ctx.getSource();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            if (!com.jeladastudios.ftsgeology.worldgen.OreOutcrops.active(level)) return "no ore bodies in this world";
            int porphyry = 0, reef = 0, withStreams = 0;
            StringBuilder list = new StringBuilder();
            List<com.jeladastudios.ftsgeology.worldgen.OreOutcrops.Body> bodies =
                    com.jeladastudios.ftsgeology.worldgen.OreOutcrops.near(level, at.getX(), at.getZ(), (int) Math.round(half * 1.4143));
            int shown = 0;
            for (var b : bodies) {
                if (Math.abs(b.x() - at.getX()) > half || Math.abs(b.z() - at.getZ()) > half) continue;
                if (b.kind() == com.jeladastudios.ftsgeology.worldgen.OreOutcrops.Kind.PORPHYRY) porphyry++;
                else reef++;
                if (shown++ < 12) {
                    int segs = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()
                            ? com.jeladastudios.ftsgeology.worldgen.OreOutcrops.path(b).size() : 0;
                    if (segs > 0) withStreams++;
                    list.append(String.format(Locale.ROOT, "%n  %s at %d %d %d, reaches %d, %d stream lengths below",
                            b.kind(), b.x(), b.ground(), b.z(), b.reach(), segs));
                }
            }
            double km2 = (2.0 * half) * (2.0 * half) / 65536.0;
            return String.format(Locale.ROOT, "ore bodies within %d of %d,%d: %d porphyry, %d reef (%.2f per 256x256), of the nearest 12, %d with streams below%s",
                    half, at.getX(), at.getZ(), porphyry, reef, (porphyry + reef) / km2, withStreams, list);
        }, net.minecraft.Util.backgroundExecutor()).thenAccept(out -> {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
            src.sendSuccess(() -> Component.literal(out), false);
        });
        return 1;
    }

    /** What the hammer says of a large ore body on striking this block, logged too. */
    public static int terrainStrike(CommandContext<CommandSourceStack> ctx, BlockPos pos) {
        ServerLevel level = ctx.getSource().getLevel();
        CommandSourceStack src = ctx.getSource();
        net.minecraft.world.level.block.state.BlockState struck = level.getBlockState(pos);
        String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(struck.getBlock()).toString();
        // Run as a player, it writes in their notebook as the hammer would.
        if (src.getPlayer() != null) com.jeladastudios.ftsgeology.instrument.FieldNotebook.struck(src.getPlayer(), struck, pos);
        com.jeladastudios.ftsgeology.instrument.OreBodyReading.read(level, pos, struck).thenAcceptAsync(line -> {
            if (line != null && src.getPlayer() != null) com.jeladastudios.ftsgeology.instrument.FieldNotebook.find(src.getPlayer(), line, pos);
            String out = String.format(Locale.ROOT, "strike %s at %d %d %d: %s", name, pos.getX(), pos.getY(), pos.getZ(),
                    line == null ? "nothing on a large body" : line.getString());
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
            src.sendSuccess(() -> Component.literal(out), false);
        }, level.getServer());
        return 1;
    }

    /** The hammer's density reading struck at this block, logged too. */
    public static int terrainDensity(CommandContext<CommandSourceStack> ctx, BlockPos pos) {
        StringBuilder sb = new StringBuilder("density at " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + ":");
        for (Component c : com.jeladastudios.ftsgeology.instrument.DensityReading.read(ctx.getSource().getLevel(), pos, new boolean[1])) {
            sb.append("\n  ").append(c.getString());
        }
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(sb.toString());
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    /**
     * A pan dipped at the top of this column, {@code times} over, the spot counted as panned each time: what came up,
     * logged. With {@code reef}, at points down the stream below the nearest gold-bearing reef instead, a pan each.
     */
    public static int terrainPan(CommandContext<CommandSourceStack> ctx, BlockPos pos, int times, boolean reef) {
        ServerLevel level = ctx.getSource().getLevel();
        CommandSourceStack src = ctx.getSource();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            List<int[]> spots = new java.util.ArrayList<>();
            if (!reef) {
                spots.add(new int[]{pos.getX(), pos.getZ(), -1});
                return spots;
            }
            var near = com.jeladastudios.ftsgeology.worldgen.OreOutcrops.nearest(level, pos.getX(), pos.getZ(),
                    com.jeladastudios.ftsgeology.worldgen.OreOutcrops.Kind.REEF, 3000);
            if (near == null) return spots;
            // A point on each length of stream below it, in order down the stream.
            var segs = new java.util.ArrayList<>(com.jeladastudios.ftsgeology.worldgen.OreOutcrops.path(near));
            segs.sort(java.util.Comparator.comparingDouble(s -> s.d0()));
            for (var s : segs) {
                spots.add(new int[]{(int) Math.floor((s.x() + s.ex()) / 2), (int) Math.floor((s.z() + s.ez()) / 2),
                        (int) ((s.d0() + s.d1()) / 2)});
            }
            return spots;
        }, net.minecraft.Util.backgroundExecutor()).thenAcceptAsync(spots -> {
            if (spots.isEmpty()) {
                src.sendSuccess(() -> Component.literal("pan: no reef with a stream below it in reach"), false);
                return;
            }
            for (int[] s : spots) {
                int top = level.getChunk(s[0] >> 4, s[1] >> 4).getHeight(
                        net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, s[0] & 15, s[1] & 15);
                BlockPos water = new BlockPos(s[0], top, s[1]);
                BlockPos bed = com.jeladastudios.ftsgeology.instrument.Panning.bed(level, water);
                String where = String.format(Locale.ROOT, "pan at %d %d %d%s", s[0], top, s[1], s[2] >= 0 ? " (" + s[2] + " down the stream)" : "");
                if (bed == null) {
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}: no bed ({})", where,
                            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(water).getBlock()));
                    continue;
                }
                for (int i = 0; i < times; i++) {
                    int n = i;
                    com.jeladastudios.ftsgeology.instrument.Panning.swirl(level, bed).thenAccept(o -> {
                        String out = String.format(Locale.ROOT, "%s #%d on %s: %d gold; %s; %s", where, n + 1,
                                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(bed).getBlock()),
                                o.gold(), o.heavy().getString(), o.found() == null ? (o.workedOut() ? "worked out" : "nothing")
                                        : o.found().getString());
                        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
                        src.sendSuccess(() -> Component.literal(out), false);
                    });
                }
            }
        }, level.getServer());
        return 1;
    }

    /** The notebook of the player running this (as with {@code execute as}), logged. */
    public static int terrainNotebook(CommandContext<CommandSourceStack> ctx) {
        net.minecraft.server.level.ServerPlayer p = ctx.getSource().getPlayer();
        String out = p == null ? "notebook: run as a player" : "notebook of " + p.getName().getString() + ": "
                + com.jeladastudios.ftsgeology.instrument.FieldNotebook.pages(p);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /** The notebook's screen opened for the player running this, as the notebook opens it: for a look without a click. */
    public static int terrainNotebookOpen(CommandContext<CommandSourceStack> ctx) {
        net.minecraft.server.level.ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        net.minecraft.nbt.CompoundTag data = com.jeladastudios.ftsgeology.instrument.FieldNotebook.pages(p);
        data.putBoolean("Notebook", true);
        com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                new com.jeladastudios.ftsgeology.network.TerminalPacket(p.blockPosition(), data, true));
        return 1;
    }

    /** A core drilled down from this block and read out, as the drill would give it, logged too. */
    public static int terrainCore(CommandContext<CommandSourceStack> ctx, BlockPos pos) {
        ServerLevel level = ctx.getSource().getLevel();
        net.minecraft.world.item.ItemStack core = com.jeladastudios.ftsgeology.item.CoreDrillItem.drill(level, pos);
        StringBuilder sb = new StringBuilder("core at " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + ":");
        com.jeladastudios.ftsgeology.item.CoreSampleItem.describe(core, level, c -> sb.append("\n  ").append(c.getString()));
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(sb.toString());
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    /** The traced river nearest this column: its channel, the pool over it and the rock bar below it. */
    public static int terrainTrace(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        var a = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(at.getX(), at.getZ());
        String line;
        if (a.distance() == Double.MAX_VALUE) {
            line = String.format(Locale.ROOT, "no channel within reach of %d,%d; %s",
                    at.getX(), at.getZ(), com.jeladastudios.ftsgeology.hydrology.RiverNetwork.summary());
        } else {
            line = String.format(Locale.ROOT,
                    "%s %.1f blocks away, half width %.1f, floor %.1f, water %.1f, %.0f blocks from its head; ground here %d",
                    a.lake() ? "lake" : "channel", a.distance(), a.halfWidth(), a.bed(), a.water(), a.fromHead(),
                    level.getChunkSource().getGenerator().getBaseHeight(at.getX(), at.getZ(),
                            net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG,
                            level, level.getChunkSource().randomState()));
        }
        final String out = line;
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /** The rivers over a square round here: how much ground they hold, how they step down and how much they wind. */
    public static int terrainTraceGrid(CommandContext<CommandSourceStack> ctx, int half, int step) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        final String out = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.report(at.getX(), at.getZ(), half, step);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /** The rivers round here checked against what they promise: no crossings, no dead ends, no water going uphill. */
    /**
     * The rivers' flow as the API gives it, round the player: the channel at their column, the sources of their chunk
     * and its forcing, and a check over a square. Worked out off the server thread, answered in the chat and the log.
     */
    public static int terrainRiversFlow(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        ServerLevel level = ctx.getSource().getLevel();
        CommandSourceStack src = ctx.getSource();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            StringBuilder sb = new StringBuilder();
            try {
                var c =com.jeladastudios.ftsgeology.api.FtsGeologyApi.channel(level, at.getX(), at.getZ(), 4.0, 30000L);
                sb.append("channel ").append(c.status()).append(c.channel() == null ? "" : " " + c.channel()).append('\n');
                var s = com.jeladastudios.ftsgeology.api.FtsGeologyApi.sources(level, at.getX() >> 4, at.getZ() >> 4);
                sb.append("sources ").append(s.status()).append(s.inflows() == null ? "" : " " + s.inflows()).append('\n');
                var f = com.jeladastudios.ftsgeology.api.FtsGeologyApi.forcing(level, at.getX() >> 4, at.getZ() >> 4);
                sb.append(String.format(java.util.Locale.ROOT,
                        "forcing base %.3f storm %.3f season %.3f phase %.3f drought %.2f seasonal %s cells %s runoff %s open %s leak %s draw %s%n",
                        f.baseFactor(), f.stormFactor(), f.seasonFactor(), f.seasonPhase(), f.drought(), f.seasonal(), f.cellsKnown(),
                        java.util.Arrays.toString(f.runoffExcess()), java.util.Arrays.toString(f.openWater()),
                        java.util.Arrays.toString(f.leakance()), java.util.Arrays.toString(f.drawdown())));
                sb.append(com.jeladastudios.ftsgeology.hydrology.RiverFlow.audit(level, at.getX(), at.getZ(), half));
                sb.append(String.format(java.util.Locale.ROOT, "%napi version %d, revision %d", com.jeladastudios.ftsgeology.api.FtsGeologyApi.VERSION,
                        com.jeladastudios.ftsgeology.api.FtsGeologyApi.worldgenRevision(level)));
            } catch (Throwable t) {
                sb.append("failed: ").append(t);
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.error("river flow check", t);
            }
            String out = sb.toString();
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
            level.getServer().execute(() -> src.sendSuccess(() -> Component.literal(out), false));
        }, net.minecraft.Util.backgroundExecutor());
        return 1;
    }

    /**
     * Round 243: the large cones round here and the rivers under them, read only, for the work of keeping volcanoes off
     * rivers (revision 60, to come): for each land stratovolcano or shield whose mountain reaches into the box, the
     * channel columns (half width 1.5 and over, not a lake, not underground) inside its mountain's reach on a grid of 8
     * blocks, counted in its inner half, its middle and its outer fifth, with the widest. A river in the outer fifth
     * only is one a gorge through the flank would keep; one in the inner half would want the cone moved. On the
     * volcano search's own thread; the answer comes back when it is done.
     */
    public static int terrainRiversCones(CommandContext<CommandSourceStack> ctx, int half, boolean map) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            source.sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Surveying the cones round here and the rivers under them..."), false);
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            String out;
            try {
                out = coneRivers(level, at.getX(), at.getZ(), half, map);
            } catch (Throwable t) {
                out = "cone survey failed: " + t;
            }
            final String o = out;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(o);
            level.getServer().execute(() -> source.sendSuccess(() -> Component.literal(o), false));
        }, FindCommands.fieldThread());
        return 1;
    }

    /**
     * A measurement only (VOLCANO_SKIRTS): the ground's height at each column round here and the height with the large
     * cones' flanks and skirts on it, as the half steps read them, in hundredths of a block, a row of columns a line, to
     * a file beside the world.
     */
    public static int terrainSkirts(CommandContext<CommandSourceStack> ctx, int half) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            String out;
            try {
                int x0 = at.getX() - half, z0 = at.getZ() - half;
                var flanks = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.flanks(level, x0, z0, x0 + 2 * half, z0 + 2 * half);
                StringBuilder rows = new StringBuilder();
                for (int z = z0; z < z0 + 2 * half; z++) {
                    for (int x = x0; x < x0 + 2 * half; x++) {
                        double g = com.jeladastudios.ftsgeology.worldgen.relief.StructureGround.laidLevel(x, z);
                        double l = flanks == null ? g : flanks.level(x, z, g);
                        rows.append(Math.round(g * 100)).append(',').append(Double.isNaN(l) ? "n" : Math.round(l * 100)).append(' ');
                    }
                    rows.append('\n');
                }
                java.nio.file.Path file = java.nio.file.Path.of("fts_skirts_" + at.getX() + "_" + at.getZ() + ".txt");
                java.nio.file.Files.writeString(file, rows);
                out = "skirts written to " + file;
            } catch (Exception e) {
                out = "skirts failed: " + e;
            }
            final String o = out;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(o);
            level.getServer().execute(() -> source.sendSuccess(() -> Component.literal(o), false));
        }, FindCommands.fieldThread());
        return 1;
    }

    /**
     * Round 244, a measurement only: for each large land cone round here, the rivers as they are and as they would be
     * were the cone part of the ground they are traced on (RiverNetwork.coneProbe), for the work of sending rivers
     * round the volcanoes. Slow: a second network is traced round each cone, on the volcano search's own thread.
     */
    public static int terrainRiversConeProbe(CommandContext<CommandSourceStack> ctx, int half) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            source.sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Tracing the rivers again with each cone in the ground (slow)..."), false);
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            StringBuilder out = new StringBuilder("cone probe within " + half + " of " + at.getX() + "," + at.getZ() + ":");
            try {
                for (var s : com.jeladastudios.ftsgeology.volcano.VolcanoField.sitesInBox(level, at.getX() - half, at.getZ() - half,
                        at.getX() + half, at.getZ() + half)) {
                    if (s.setting().ocean()) continue;
                    if (s.type() != com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO
                            && s.type() != com.jeladastudios.ftsgeology.volcano.VolcanoType.SHIELD) continue;
                    // The plan once, before the second network asks for it from its own threads.
                    com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapCone(level, s, s.x(), s.z(), level.getSeaLevel());
                    String line = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.coneProbe(s.x(), s.z(), Math.max(1, s.edificeReach()),
                            (x, z, g) -> {
                                var m = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapCone(level, s, x, z, (int) Math.round(g));
                                return m == null ? g : Math.max(g, m.top());
                            });
                    String one = String.format(java.util.Locale.ROOT, " [%s %d,%d reach %d] %s;",
                            s.type() == com.jeladastudios.ftsgeology.volcano.VolcanoType.SHIELD ? "shield" : "strato", s.x(), s.z(),
                            s.edificeReach(), line);
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("cone probe{}", one);
                    out.append(one);
                }
            } catch (Throwable t) {
                out.append(" failed: ").append(t);
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("cone probe failed", t);
            }
            final String o = out.toString();
            level.getServer().execute(() -> source.sendSuccess(() -> Component.literal(o), false));
        }, FindCommands.fieldThread());
        return 1;
    }

    private static String coneRivers(ServerLevel level, int cx, int cz, int half, boolean map) {
        var sites = com.jeladastudios.ftsgeology.volcano.VolcanoField.sitesInBox(level, cx - half, cz - half, cx + half, cz + half);
        int cones = 0, none = 0, outerOnly = 0, middle = 0, inner = 0;
        StringBuilder each = new StringBuilder(), lines = new StringBuilder();
        for (var s : sites) {
            if (s.setting().ocean()) continue;
            // A fissure is a line of vents, not a cone: told apart, the water under its line and ramparts.
            if (s.type() == com.jeladastudios.ftsgeology.volcano.VolcanoType.FISSURE) {
                lines.append(String.format(java.util.Locale.ROOT, " fissure %d,%d: %s;", s.x(), s.z(), underCone(level, s, map)));
                continue;
            }
            if (s.type() != com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO
                    && s.type() != com.jeladastudios.ftsgeology.volcano.VolcanoType.SHIELD) continue;
            cones++;
            int r = Math.max(1, s.edificeReach());
            int in = 0, mid = 0, out = 0;
            double widest = 0;
            for (int dx = -r; dx <= r; dx += 8) {
                for (int dz = -r; dz <= r; dz += 8) {
                    double d = Math.hypot(dx, dz);
                    if (d > r) continue;
                    var a = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(s.x() + dx, s.z() + dz);
                    if (a.distance() == Double.MAX_VALUE || a.lake() || a.sunk() || !a.inChannel() || a.halfWidth() < 1.5) continue;
                    double t = d / r;
                    if (t < 0.5) in++;
                    else if (t < 0.8) mid++;
                    else out++;
                    widest = Math.max(widest, a.halfWidth());
                }
            }
            if (in > 0) inner++;
            else if (mid > 0) middle++;
            else if (out > 0) outerOnly++;
            else none++;
            each.append(String.format(java.util.Locale.ROOT, " %s %d,%d reach %d: inner %d, middle %d, outer %d, widest %.1f, %s%s;",
                    s.type() == com.jeladastudios.ftsgeology.volcano.VolcanoType.SHIELD ? "shield" : "strato",
                    s.x(), s.z(), r, in, mid, out, widest, underCone(level, s, map),
                    com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.flankSummary(level, s)));
        }
        return String.format(java.util.Locale.ROOT,
                "cones within %d of %d,%d: %d on land; no river under %d, in the outer fifth only %d, in the middle %d, in the "
                        + "inner half %d (channel columns on a grid of 8):", half, cx, cz, cones, none, outerOnly, middle, inner)
                + each + lines + com.jeladastudios.ftsgeology.worldgen.SurfaceFeatures.slotRivers(level, cx, cz, half);
    }

    /**
     * The water that lies under a cone itself, inside its lobed foot, however narrow, on a grid of four: channel and lake
     * columns and how far in the innermost channel comes, as a share of the way from the middle to the foot. With
     * {@code map} the country round it is written to a file in the server's folder as well, a line a row of columns eight
     * blocks apart: the ground with the cone on it, and the water over it or a dot.
     */
    private static String underCone(ServerLevel level, com.jeladastudios.ftsgeology.volcano.VolcanoField.Site s, boolean map) {
        int r = (int) (s.edificeReach() * 1.25), channel = 0, lake = 0;
        double nearest = 9.0;
        for (int dx = -r; dx <= r; dx += 4) {
            for (int dz = -r; dz <= r; dz += 4) {
                double share = com.jeladastudios.ftsgeology.volcano.ConeGround.footShare(level, s, s.x() + dx, s.z() + dz);
                if (share >= 1.0) continue;
                var a = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(s.x() + dx, s.z() + dz);
                if (a.distance() == Double.MAX_VALUE || a.sunk()) continue;
                if (a.lake()) {
                    lake++;
                } else if (a.inChannel()) {
                    channel++;
                    nearest = Math.min(nearest, share);
                }
            }
        }
        if (map) {
            int half = s.edificeReach() * 2;
            List<String> rows = new ArrayList<>();
            rows.add("#" + s.x() + " " + s.z() + " " + half + " 8 " + level.getSeaLevel());
            for (int dz = -half; dz <= half; dz += 8) {
                StringBuilder row = new StringBuilder();
                for (int dx = -half; dx <= half; dx += 8) {
                    int x = s.x() + dx, z = s.z() + dz;
                    double g = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(x, z);
                    var m = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapCone(level, s, x, z, (int) Math.floor(g));
                    var a = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x, z);
                    boolean wet = a.distance() != Double.MAX_VALUE && !a.sunk() && (a.lake() || a.distance() <= Math.max(a.halfWidth(), 4.0));
                    row.append((int) Math.max(Math.floor(g), m == null ? -999 : m.top())).append(' ')
                            .append(wet ? (a.lake() ? "L" : "R") + (int) Math.floor(a.water()) : ".").append(' ');
                }
                rows.add(row.toString());
            }
            java.nio.file.Path file = level.getServer().getServerDirectory().toPath().resolve("cone_" + s.x() + "_" + s.z() + ".txt");
            try {
                java.nio.file.Files.write(file, rows);
            } catch (java.io.IOException e) {
                return "map not written: " + e;
            }
        }
        return String.format(java.util.Locale.ROOT, "under the cone %d channel and %d lake columns, the innermost at %.2f of the foot",
                channel, lake, nearest);
    }

    public static int terrainRiversAudit(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        // Wet where the generator puts water over the ground: the sea, or the aquifer at sea level over a hollow.
        ServerLevel level = ctx.getSource().getLevel();
        var gen = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        java.util.function.BiPredicate<Integer, Integer> wet = (x, z) ->
                gen.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, random)
                        > gen.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, random);
        final String out = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.audit(at.getX(), at.getZ(), half, wet);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /**
     * Whether a dump of the terrain runs now: one at a time on the whole server, since each takes every worker thread the
     * chunks are built on until it ends.
     */
    private static final java.util.concurrent.atomic.AtomicBoolean DUMPING = new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * What the ground round here is like as a mountain range is measured: its height over its own valleys, the slopes
     * (median, nine-tenths and ninety-nine hundredths, in degrees, and the share over 30, 45 and 60), the relief within
     * one and five kilometres (the median over windows of the highest less the lowest), and the hypsometry (the share of
     * the ground in each fifth of its height). The same numbers as were taken off the real ranges the mod carries, so the
     * two can be laid side by side. From the generator's own heights, nothing generated, off the server thread; a shaded
     * relief written beside the server as {@code fts_relief_<x>_<z>.png}.
     */
    public static int terrainRelief(CommandContext<CommandSourceStack> ctx, int half, int step) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > 360_000) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n + ", keep it under 360000"));
            return 0;
        }
        var generator = level.getChunkSource().getGenerator();
        var state = level.getChunkSource().randomState();
        double mpb = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.METRES_PER_BLOCK
                / com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().horizontal();
        int sea = level.getSeaLevel();
        final int cx = at.getX(), cz = at.getZ();
        java.io.File out = level.getServer().getServerDirectory().toPath().resolve("fts_relief_" + cx + "_" + cz + ".png").toFile();
        if (!DUMPING.compareAndSet(false, true)) {
            source.sendFailure(Component.literal("Another dump is running: wait for it to end."));
            return 0;
        }
        CompletableFuture.supplyAsync(() -> {
            int[] h = new int[n * n];
            java.util.stream.IntStream.range(0, n).parallel().forEach(i -> {
                for (int j = 0; j < n; j++) {
                    h[i * n + j] = generator.getBaseHeight(cx + (i - n / 2) * step, cz + (j - n / 2) * step,
                            net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                }
            });
            return reliefReport(h, n, step, mpb, sea, cx, cz, out);
        }, Util.backgroundExecutor()).whenComplete((m, t) -> DUMPING.set(false)).thenAcceptAsync(msg -> {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(msg);
            source.sendSuccess(() -> Component.literal(msg), false);
        }, level.getServer()).exceptionally(t -> {
            source.sendFailure(Component.literal("Relief failed: " + t));
            return null;
        });
        return 1;
    }

    /**
     * The ground's heights over a square round here, written beside the server as
     * {@code fts_dump_<exact|offset>_<x>_<z>_<step>.bin} for tools to measure: "exact" as the generator builds the
     * column (its floor under any water, slow), "offset" the terrain's own surface with no three-dimensional noise and
     * no river cut (fast). Nothing generated, off the server thread. The file: "FTHD", version, samples a side, step,
     * centre x and z, metres a block, sea level, then the heights row by row (x outer) as shorts.
     */
    public static int terrainDump(CommandContext<CommandSourceStack> ctx, int half, int step, boolean exact) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > (exact ? 4_000_000L : 25_000_000L)) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n));
            return 0;
        }
        var generator = level.getChunkSource().getGenerator();
        var state = level.getChunkSource().randomState();
        double mpb = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.METRES_PER_BLOCK
                / com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().horizontal();
        int sea = level.getSeaLevel();
        final int cx = at.getX(), cz = at.getZ();
        java.io.File out = level.getServer().getServerDirectory().toPath()
                .resolve("fts_dump_" + (exact ? "exact" : "offset") + "_" + cx + "_" + cz + "_" + step + ".bin").toFile();
        long started = System.nanoTime();
        if (!DUMPING.compareAndSet(false, true)) {
            source.sendFailure(Component.literal("Another dump is running: wait for it to end."));
            return 0;
        }
        CompletableFuture.supplyAsync(() -> {
            short[] h = new short[n * n];
            java.util.stream.IntStream.range(0, n).parallel().forEach(i -> {
                for (int j = 0; j < n; j++) {
                    int x = cx + (i - n / 2) * step, z = cz + (j - n / 2) * step;
                    double y = exact
                            ? generator.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, state)
                            : com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(x, z);
                    h[i * n + j] = (short) Math.round(Double.isNaN(y) ? -999 : y);
                }
            });
            try (java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(
                    new java.io.FileOutputStream(out), 1 << 16))) {
                o.writeInt(0x46544844);
                o.writeInt(1);
                o.writeInt(n);
                o.writeInt(step);
                o.writeInt(cx);
                o.writeInt(cz);
                o.writeFloat((float) mpb);
                o.writeInt(sea);
                for (short v : h) o.writeShort(v);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return String.format(java.util.Locale.ROOT, "Dumped %d x %d heights (%s, step %d) to %s in %.1f s", n, n,
                    exact ? "exact" : "offset", step, out.getName(), (System.nanoTime() - started) / 1e9);
        }, Util.backgroundExecutor()).whenComplete((m, t) -> DUMPING.set(false)).thenAcceptAsync(msg -> {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(msg);
            source.sendSuccess(() -> Component.literal(msg), false);
        }, level.getServer()).exceptionally(t -> {
            source.sendFailure(Component.literal("Dump failed: " + t));
            return null;
        });
        return 1;
    }

    /**
     * One layer of the relief world's ground over a square round here, unrounded, written as
     * {@code fts_dump_layer-<name>_<x>_<z>_<step>.bin}: the same file as {@link #terrainDump} but version 2, the
     * values floats in metres (the ground's over the sea). The layers are {@link
     * com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround#LAYERS}.
     */
    public static int terrainLayerDump(CommandContext<CommandSourceStack> ctx, int half, int step, String name) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        int which = java.util.Arrays.asList(com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.LAYERS).indexOf(name);
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() || which < 0) {
            source.sendFailure(Component.literal("Only in the relief world; layers: "
                    + String.join(", ", com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.LAYERS)));
            return 0;
        }
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > 25_000_000L) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n));
            return 0;
        }
        double mpb = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.METRES_PER_BLOCK;
        int sea = level.getSeaLevel();
        final int cx = at.getX(), cz = at.getZ();
        java.io.File out = level.getServer().getServerDirectory().toPath()
                .resolve("fts_dump_layer-" + name + "_" + cx + "_" + cz + "_" + step + ".bin").toFile();
        long started = System.nanoTime();
        if (!DUMPING.compareAndSet(false, true)) {
            source.sendFailure(Component.literal("Another dump is running: wait for it to end."));
            return 0;
        }
        CompletableFuture.supplyAsync(() -> {
            float[] h = new float[n * n];
            java.util.stream.IntStream.range(0, n).parallel().forEach(i -> {
                for (int j = 0; j < n; j++) {
                    h[i * n + j] = (float) com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.layer(which,
                            cx + (i - n / 2) * step, cz + (j - n / 2) * step);
                }
            });
            try (java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(
                    new java.io.FileOutputStream(out), 1 << 16))) {
                o.writeInt(0x46544844);
                o.writeInt(2);
                o.writeInt(n);
                o.writeInt(step);
                o.writeInt(cx);
                o.writeInt(cz);
                o.writeFloat((float) mpb);
                o.writeInt(sea);
                for (float v : h) o.writeFloat(v);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return String.format(java.util.Locale.ROOT, "Dumped %d x %d of layer %s (step %d) to %s in %.1f s", n, n,
                    name, step, out.getName(), (System.nanoTime() - started) / 1e9);
        }, Util.backgroundExecutor()).whenComplete((m, t) -> DUMPING.set(false)).thenAcceptAsync(msg -> {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(msg);
            source.sendSuccess(() -> Component.literal(msg), false);
        }, level.getServer()).exceptionally(t -> {
            source.sendFailure(Component.literal("Dump failed: " + t));
            return null;
        });
        return 1;
    }

    private static String reliefReport(int[] h, int n, int step, double mpb, int sea, int cx, int cz, java.io.File out) {
        int[] sorted = h.clone();
        java.util.Arrays.sort(sorted);
        int floor = sorted[(int) (0.01 * sorted.length)], top = sorted[sorted.length - 1];
        // Slopes from the central differences, on land only.
        double[] slopes = new double[n * n];
        int k = 0;
        for (int i = 1; i < n - 1; i++) {
            for (int j = 1; j < n - 1; j++) {
                if (h[i * n + j] <= sea) continue;
                double gx = (h[(i + 1) * n + j] - h[(i - 1) * n + j]) / (2.0 * step);
                double gz = (h[i * n + j + 1] - h[i * n + j - 1]) / (2.0 * step);
                slopes[k++] = Math.toDegrees(Math.atan(Math.hypot(gx, gz)));
            }
        }
        java.util.Arrays.sort(slopes, 0, k);
        double over30 = 0, over45 = 0, over60 = 0;
        for (int i = 0; i < k; i++) {
            if (slopes[i] > 30) over30++;
            if (slopes[i] > 45) over45++;
            if (slopes[i] > 60) over60++;
        }
        String relief = String.format(Locale.ROOT, "%.0f m within 1 km, %.0f m within 5 km",
                reliefWithin(h, n, (int) Math.max(2, Math.round(1000 / (mpb * step)))) * mpb,
                reliefWithin(h, n, (int) Math.max(2, Math.round(5000 / (mpb * step)))) * mpb);
        int[] fifths = new int[5];
        for (int v : h) fifths[Math.max(0, Math.min(4, (int) (5.0 * (v - floor) / Math.max(1, top - floor))))]++;
        StringBuilder hyps = new StringBuilder();
        for (int f : fifths) hyps.append(String.format(Locale.ROOT, " %.0f%%", 100.0 * f / h.length));
        try {
            reliefPicture(h, n, step, sea, floor, top, out);
        } catch (java.io.IOException e) {
            return "Relief picture failed: " + e;
        }
        return String.format(Locale.ROOT,
                "relief at %d,%d, %d by %d every %d (%.0f m a block): ground %d..%d, over its floor %.0f m (median %.0f, nine-tenths %.0f); "
                        + "slopes on land %d samples, median %.1f, nine-tenths %.1f, 99%% %.1f deg, over 30 %.0f%%, 45 %.0f%%, 60 %.0f%%; %s; hypsometry%s; picture %s",
                cx, cz, n, n, step, mpb, floor, top, (top - floor) * mpb, (sorted[sorted.length / 2] - floor) * mpb,
                (sorted[(int) (0.9 * sorted.length)] - floor) * mpb, k,
                k == 0 ? 0 : slopes[k / 2], k == 0 ? 0 : slopes[(int) (0.9 * k)], k == 0 ? 0 : slopes[(int) (0.99 * k)],
                k == 0 ? 0 : 100 * over30 / k, k == 0 ? 0 : 100 * over45 / k, k == 0 ? 0 : 100 * over60 / k, relief, hyps, out.getName());
    }

    /** The median over windows {@code w} samples wide, half overlapping, of the highest less the lowest, in blocks. */
    private static double reliefWithin(int[] h, int n, int w) {
        List<Integer> r = new ArrayList<>();
        for (int i = 0; i + w <= n; i += Math.max(1, w / 2)) {
            for (int j = 0; j + w <= n; j += Math.max(1, w / 2)) {
                int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
                for (int a = i; a < i + w; a++) for (int b = j; b < j + w; b++) {
                    lo = Math.min(lo, h[a * n + b]);
                    hi = Math.max(hi, h[a * n + b]);
                }
                r.add(hi - lo);
            }
        }
        if (r.isEmpty()) return 0;
        java.util.Collections.sort(r);
        return r.get(r.size() / 2);
    }

    /** Shaded relief: lit from the north-west, tinted by height (green low, brown, grey, white high), the sea blue. */
    private static void reliefPicture(int[] h, int n, int step, int sea, int floor, int top, java.io.File out) throws java.io.IOException {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_RGB);
        double lx = -0.5, lz = -0.5, ly = 0.707;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int v = h[i * n + j];
                int rgb;
                if (v <= sea) {
                    rgb = 0x2050a0;
                } else {
                    double gx = (h[Math.min(n - 1, i + 1) * n + j] - h[Math.max(0, i - 1) * n + j]) / (2.0 * step);
                    double gz = (h[i * n + Math.min(n - 1, j + 1)] - h[i * n + Math.max(0, j - 1)]) / (2.0 * step);
                    double len = Math.sqrt(gx * gx + gz * gz + 1);
                    double shade = Math.max(0.15, (-gx * lx - gz * lz + ly) / len / 1.1);
                    double t = Math.max(0, Math.min(1, (v - sea) / (double) Math.max(1, top - sea)));
                    int r = (int) (t < 0.4 ? 90 + 200 * t : t < 0.75 ? 170 : 170 + 340 * (t - 0.75));
                    int g = (int) (t < 0.4 ? 150 : t < 0.75 ? 150 - 60 * (t - 0.4) : 129 + 500 * (t - 0.75));
                    int b = (int) (t < 0.4 ? 70 : t < 0.75 ? 90 : 90 + 660 * (t - 0.75));
                    rgb = (int) Math.min(255, r * shade) << 16 | (int) Math.min(255, g * shade) << 8 | (int) Math.min(255, b * shade);
                }
                img.setRGB(i, j, rgb);
            }
        }
        javax.imageio.ImageIO.write(img, "png", out);
    }

    /**
     * A picture of the rivers round here, drawn from the network and the raw ground alone. Nothing is generated, so a
     * whole region can be looked at in the time its rivers take to work out. Written beside the server as
     * {@code fts_rivers_<x>_<z>.png}: the ground shaded by height, the sea dark, lakes pale blue, channels blue.
     */
    public static int terrainRiversMap(CommandContext<CommandSourceStack> ctx, int half, int step) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()
                || !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.ready()) {
            source.sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        final int cx = at.getX(), cz = at.getZ();
        java.io.File out = level.getServer().getServerDirectory().toPath()
                .resolve("fts_rivers_" + cx + "_" + cz + ".png").toFile();
        CompletableFuture.supplyAsync(() -> riversPicture(cx, cz, half, step, out), Util.backgroundExecutor())
                .thenAcceptAsync(msg -> {
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(msg);
                    source.sendSuccess(() -> Component.literal(msg), false);
                }, level.getServer())
                .exceptionally(t -> {
                    source.sendFailure(Component.literal("River map failed: " + t));
                    return null;
                });
        return 1;
    }

    private static String riversPicture(int cx, int cz, int half, int step, java.io.File out) {
        int n = 2 * (half / step) + 1, mid = n / 2;
        double[][] h = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                h[i][j] = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(cx + (i - mid) * step, cz + (j - mid) * step);
            }
        }
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_RGB);
        int channel = 0, lake = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int x = cx + (i - mid) * step, z = cz + (j - mid) * step;
                double y = h[i][j];
                int r, g, b;
                if (y <= 63) {
                    r = 20; g = 40; b = 110;
                } else {
                    // Light from the north-west, so the valleys read.
                    double ex = (h[Math.min(n - 1, i + 1)][j] - h[Math.max(0, i - 1)][j]) / (2.0 * step);
                    double ez = (h[i][Math.min(n - 1, j + 1)] - h[i][Math.max(0, j - 1)]) / (2.0 * step);
                    double shade = Math.max(0.35, Math.min(1.25, 0.85 - 0.6 * (ex + ez)));
                    double t = Math.max(0, Math.min(1, (y - 63) / 260.0));
                    double lr = t < 0.5 ? 70 + 160 * t : 150 + 170 * (t - 0.5);
                    double lg = t < 0.5 ? 130 + 20 * t : 140 + 180 * (t - 0.5);
                    double lb = t < 0.5 ? 60 + 60 * t : 90 + 280 * (t - 0.5);
                    r = (int) Math.min(255, lr * shade);
                    g = (int) Math.min(255, lg * shade);
                    b = (int) Math.min(255, lb * shade);
                }
                com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a =
                        com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x, z);
                if (a.distance() != Double.MAX_VALUE && a.lake()) {
                    // A lake holds water only where its hollow is: it cuts no more than a couple of blocks.
                    if (Math.max(a.floor(), y - 2.0) < Math.floor(a.water()) - 0.5) { r = 110; g = 170; b = 235; lake++; }
                } else if (a.distance() != Double.MAX_VALUE && a.distance() <= Math.max(a.halfWidth(), step * 0.5)) {
                    r = 25; g = 70; b = 215;
                    channel++;
                }
                img.setRGB(i, j, (r << 16) | (g << 8) | b);
            }
        }
        try {
            javax.imageio.ImageIO.write(img, "png", out);
        } catch (java.io.IOException e) {
            return "River map failed: " + e;
        }
        return String.format(Locale.ROOT, "river map round %d,%d, %d blocks a pixel, %d pixels a side: %d channel, %d lake; %s",
                cx, cz, step, n, channel, lake, out.getAbsolutePath());
    }

    /**
     * The rivers round here where they reach the sea, as built: along each one's last lengths and on past its end, the
     * bed, the water and the ground either side, block by block. Counted per mouth: where the shore is (the first
     * column with water at sea level on both sides), the most the bed rises within six blocks seaward (a floor that
     * comes up at once), how far the lowest bed near the shore lies under the sea floor further out (a pit), how deep
     * the channel lies under the sea floor beside it once in the sea (a trench), how many columns before the shore have
     * ground four or more over the water close by on both sides (walls), and how many have no water (dry). Builds the
     * chunks it reads; a test command.
     */
    public static int terrainRiversMouthProfile(CommandContext<CommandSourceStack> ctx, int half, int max) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        ServerLevel level = ctx.getSource().getLevel();
        double h = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.horizontal();
        int seaTop = level.getSeaLevel() - 1;
        var paths = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mouthPaths(at.getX(), at.getZ(), half, max);
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "river mouths within %d of %d,%d: %d%n",
                half, at.getX(), at.getZ(), paths.size()));
        int[] riseHist = new int[8];
        int mouths = 0, walledMouths = 0, dryMouths = 0;
        double pitSum = 0, trenchSum = 0;
        int trenchN = 0;
        for (var path : paths) {
            // Every block along the lengths, then on straight past the end into the sea.
            List<double[]> s = new ArrayList<>();
            for (var p : path) {
                double dx = p.ex() - p.x(), dz = p.ez() - p.z(), len = Math.hypot(dx, dz);
                int n = Math.max(1, (int) Math.ceil(len));
                for (int k = 0; k < n; k++) {
                    double t = (double) k / n;
                    s.add(new double[]{p.x() + dx * t, p.z() + dz * t, dx / Math.max(len, 1e-6), dz / Math.max(len, 1e-6),
                            p.halfWidth(), p.water() + (p.waterEnd() - p.water()) * t, p.bed() + (p.bedEnd() - p.bed()) * t});
                }
            }
            if (s.isEmpty()) continue;
            double[] end = s.get(s.size() - 1);
            var lastP = path.get(path.size() - 1);
            int out = (int) Math.ceil(32 * h);
            for (int k = 1; k <= out; k++) {
                s.add(new double[]{lastP.ex() + end[2] * k, lastP.ez() + end[3] * k, end[2], end[3], end[4], Double.NaN, Double.NaN});
            }
            int n = s.size();
            int[] bed = new int[n], water = new int[n], left = new int[n], right = new int[n], sideFloor = new int[n];
            boolean[] seaBoth = new boolean[n];
            for (int i = 0; i < n; i++) {
                double[] q = s.get(i);
                int x = (int) Math.floor(q[0]), z = (int) Math.floor(q[1]);
                bed[i] = floorAt(level, x, z);
                water[i] = waterTop(level, x, z);
                // The ground either side, highest within four blocks past the channel's edge; and the floor further out.
                double nx = -q[3], nz = q[2], edge = q[4] + 1.0;
                int lo = Integer.MIN_VALUE, ro = Integer.MIN_VALUE;
                for (double d = edge; d <= edge + 4.0; d += 1.0) {
                    lo = Math.max(lo, floorAt(level, (int) Math.floor(q[0] + nx * d), (int) Math.floor(q[1] + nz * d)));
                    ro = Math.max(ro, floorAt(level, (int) Math.floor(q[0] - nx * d), (int) Math.floor(q[1] - nz * d)));
                }
                left[i] = lo;
                right[i] = ro;
                double far = edge + 6.0 * h;
                int fl = floorAt(level, (int) Math.floor(q[0] + nx * far), (int) Math.floor(q[1] + nz * far));
                int fr = floorAt(level, (int) Math.floor(q[0] - nx * far), (int) Math.floor(q[1] - nz * far));
                sideFloor[i] = Math.min(fl, fr);
                seaBoth[i] = waterTop(level, (int) Math.floor(q[0] + nx * far), (int) Math.floor(q[1] + nz * far)) == seaTop
                        && waterTop(level, (int) Math.floor(q[0] - nx * far), (int) Math.floor(q[1] - nz * far)) == seaTop
                        && water[i] == seaTop;
            }
            int shore = -1;
            for (int i = 0; i < n; i++) if (seaBoth[i]) { shore = i; break; }
            mouths++;
            var head = s.get(0);
            if (shore < 0) {
                sb.append(String.format(Locale.ROOT, "  %.0f %.0f: no open sea along it%n", end[0], end[1]));
                continue;
            }
            int from = Math.max(0, shore - (int) (48 * h)), to = Math.min(n - 1, shore + (int) (24 * h));
            int rise = 0, riseAt = 0;
            for (int i = from; i < to; i++) {
                for (int j = i + 1; j <= Math.min(to, i + 6); j++) {
                    if (bed[j] - bed[i] > rise) { rise = bed[j] - bed[i]; riseAt = i - shore; }
                }
            }
            int low = Integer.MAX_VALUE, lowAt = 0;
            for (int i = Math.max(0, shore - (int) (24 * h)); i <= Math.min(n - 1, shore + (int) (8 * h)); i++) {
                if (bed[i] < low) { low = bed[i]; lowAt = i - shore; }
            }
            List<Integer> outer = new ArrayList<>();
            for (int i = shore + (int) (16 * h); i < n; i++) outer.add(bed[i]);
            outer.sort(Integer::compare);
            int outBed = outer.isEmpty() ? bed[n - 1] : outer.get(outer.size() / 2);
            int pit = outBed - low;
            double trench = 0;
            int tn = 0;
            for (int i = shore; i < Math.min(n, shore + (int) (16 * h)); i++) { trench += sideFloor[i] - bed[i]; tn++; }
            trench = tn == 0 ? 0 : trench / tn;
            int walls = 0, dry = 0;
            for (int i = Math.max(0, shore - (int) (32 * h)); i < shore; i++) {
                if (water[i] == Integer.MIN_VALUE) { dry++; continue; }
                if (left[i] >= water[i] + 4 && right[i] >= water[i] + 4) walls++;
            }
            riseHist[Math.min(7, rise)]++;
            pitSum += pit;
            trenchSum += trench;
            trenchN++;
            if (walls >= 4) walledMouths++;
            if (dry >= 4) dryMouths++;
            // The bed every two blocks from 24 before the shore to 16 past it, the shore marked.
            StringBuilder prof = new StringBuilder();
            for (int i = Math.max(0, shore - (int) (24 * h)); i <= Math.min(n - 1, shore + (int) (16 * h)); i += 2) {
                if (i == shore || i == shore + 1) prof.append('|');
                prof.append(bed[i] == Integer.MIN_VALUE ? "?" : Integer.toString(bed[i])).append(' ');
            }
            // The drawn water and bed at the shore and at the end of the lengths, to set the built bed against; and
            // the raw ground along the channel against the raw ground beside it past the shore, to tell a groove the
            // fill dug from a valley the ground itself carries on under the sea.
            double[] atShore = s.get(shore), atEnd = end;
            for (int i = s.size() - 1; i >= 0; i--) if (!Double.isNaN(s.get(i)[5])) { atEnd = s.get(i); break; }
            double rawTrench = 0, rawEnd = Double.NaN;
            int rn = 0;
            for (int i = shore; i < Math.min(n, shore + (int) (16 * h)); i++) {
                double[] q = s.get(i);
                double nx = -q[3], nz = q[2], far = q[4] + 1.0 + 6.0 * h;
                double here = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt((int) Math.floor(q[0]), (int) Math.floor(q[1]));
                double l = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt((int) Math.floor(q[0] + nx * far), (int) Math.floor(q[1] + nz * far));
                double r = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt((int) Math.floor(q[0] - nx * far), (int) Math.floor(q[1] - nz * far));
                if (Double.isNaN(here) || Double.isNaN(l) || Double.isNaN(r)) continue;
                rawTrench += Math.min(l, r) - here;
                rn++;
                if (i == shore + 8) rawEnd = here;
            }
            sb.append(String.format(Locale.ROOT,
                    "  %.0f %.0f (from %.0f %.0f, half %.1f): shore %d blocks along, rise %d at %+d, low %d at %+d, sea floor past %d, pit %d, trench %.1f, walls %d, dry %d; bed %s; drawn at the shore water %.1f bed %.1f, at the end water %.1f bed %.1f; raw ground: trench %.1f over %d, at the channel 8 past the shore %.1f%n",
                    s.get(shore)[0], s.get(shore)[1], head[0], head[1], s.get(shore)[4], shore, rise, riseAt, low, lowAt,
                    outBed, pit, trench, walls, dry, prof, atShore[5], atShore[6], atEnd[5], atEnd[6],
                    rn == 0 ? 0 : rawTrench / rn, rn, rawEnd));
        }
        sb.append(String.format(Locale.ROOT,
                "summary: %d mouths, rise within 6 blocks 0..7+ %s, mean pit %.1f, mean trench %.1f, walled %d, dry %d",
                mouths, java.util.Arrays.toString(riseHist), trenchN == 0 ? 0 : pitSum / trenchN, trenchN == 0 ? 0 : trenchSum / trenchN,
                walledMouths, dryMouths));
        String text = sb.toString();
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(text);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return mouths;
    }

    /** The highest block that is not a liquid or a plant: the bed under water, the ground on land. Builds the chunk. */
    private static int floorAt(ServerLevel level, int x, int z) {
        var chunk = level.getChunk(x >> 4, z >> 4);
        int y = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        while (y > level.getMinBuildHeight()) {
            p.setY(y);
            var st = chunk.getBlockState(p);
            if (st.isAir() || !st.getFluidState().isEmpty() || st.is(net.minecraft.tags.BlockTags.LEAVES)
                    || st.is(net.minecraft.tags.BlockTags.LOGS) || st.canBeReplaced()) {
                y--;
                continue;
            }
            return y;
        }
        return y;
    }

    /** The top of the water in this column, or MIN_VALUE where there is none. */
    private static int waterTop(ServerLevel level, int x, int z) {
        var chunk = level.getChunk(x >> 4, z >> 4);
        int y = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        for (int k = 0; k < 24 && y > level.getMinBuildHeight(); k++, y--) {
            p.setY(y);
            var st = chunk.getBlockState(p);
            if (!st.getFluidState().isEmpty()) return y;
            if (!st.isAir() && !st.canBeReplaced() && !st.is(net.minecraft.tags.BlockTags.LEAVES)) return Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    /** A fingerprint of the rivers round here, to check that the same world gives the same rivers every time. */
    public static int terrainRiversLines(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        java.util.List<String> lines = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lines(at.getX(), at.getZ(), half);
        java.nio.file.Path file = ctx.getSource().getServer().getServerDirectory().toPath()
                .resolve("rivers_lines_" + at.getX() + "_" + at.getZ() + "_" + half + ".txt");
        try {
            java.nio.file.Files.write(file, lines);
        } catch (java.io.IOException e) {
            ctx.getSource().sendFailure(Component.literal("Could not write " + file + ": " + e));
            return 0;
        }
        final String out = "river lines within " + half + " of " + at.getX() + "," + at.getZ() + ": " + (lines.size() - 2)
                + " nodes written to " + file.getFileName();
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return lines.size();
    }

    /** The bends the rivers round here have left (OXBOWS). */
    public static int terrainRiversOxbows(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        for (String l : com.jeladastudios.ftsgeology.hydrology.RiverNetwork.oxbows(at.getX(), at.getZ(), half)) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(l);
            ctx.getSource().sendSuccess(() -> Component.literal(l), false);
        }
        return 1;
    }

    /** Every length of water laid round here, with the water at each of its ends, to a file in the server's folder. */
    public static int terrainRiversPoints(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        java.util.List<String> lines = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.points(at.getX(), at.getZ(), half);
        java.nio.file.Path file = ctx.getSource().getServer().getServerDirectory().toPath()
                .resolve("rivers_points_" + at.getX() + "_" + at.getZ() + "_" + half + ".txt");
        try {
            java.nio.file.Files.write(file, lines);
        } catch (java.io.IOException e) {
            ctx.getSource().sendFailure(Component.literal("Could not write " + file + ": " + e));
            return 0;
        }
        final String out = "river lengths within " + half + " of " + at.getX() + "," + at.getZ() + ": " + lines.size()
                + " written to " + file.getFileName();
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return lines.size();
    }

    /** The water each river and lake round here is laid at, node by node: for reading a step between two waters. */
    public static int terrainRiversLevels(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        java.util.List<String> lines = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.levels(at.getX(), at.getZ(), half);
        for (String l : lines) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(l);
            ctx.getSource().sendSuccess(() -> Component.literal(l), false);
        }
        return lines.size();
    }

    /** The lakes round here with a biome of their own, their kinds and middles, biggest first (LAKE_BIOMES). */
    public static int terrainRiversLakes(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        ServerLevel level = ctx.getSource().getLevel();
        var source = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.of(
                level.getChunkSource().getGenerator().getBiomeSource());
        if (source == null || !com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        List<String> lines = source.lakesAround(at.getX(), at.getZ(), half, level.getChunkSource().randomState().sampler());
        for (String l : lines) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(l);
            ctx.getSource().sendSuccess(() -> Component.literal(l), false);
        }
        return lines.size();
    }

    public static int terrainRiversHash(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No river network: this world type traces none."), false);
            return 0;
        }
        final String out = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.hash(at.getX(), at.getZ(), half);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(out);
        ctx.getSource().sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /**
     * The one thread the necks are listed on: a first asking of every cell can take a while, and the pool the chunks are
     * made on must not wait behind it.
     */
    private static final java.util.concurrent.ExecutorService NECKS_LIST = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "fts-necks-list");
        t.setDaemon(true);
        return t;
    });

    /**
     * The volcanic necks the generator stands within a square round here (DIKES), worked out off the server thread and
     * written to the log: how many, the nearest, and each with its size and its dikes. Nothing is generated.
     */
    public static int terrainNecks(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.on()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No volcanic necks: not a relief world made with them."), false);
            return 0;
        }
        long t0 = System.nanoTime();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            var list = com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.within(at.getX(), at.getZ(), half);
            StringBuilder b = new StringBuilder();
            b.append(String.format(java.util.Locale.ROOT, "Necks within %d of %d %d: %d", half, at.getX(), at.getZ(), list.size()));
            if (!list.isEmpty()) {
                var n = list.get(0);
                b.append(String.format(java.util.Locale.ROOT, ", nearest %d %d at %d blocks", n.x(), n.z(),
                        Math.round(Math.hypot(n.x() - at.getX(), n.z() - at.getZ()))));
            }
            b.append(String.format(java.util.Locale.ROOT, " (%d ms)", (System.nanoTime() - t0) / 1_000_000));
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(b.toString());
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(
                    com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.reasons());
            for (var s : list) {
                var c = s.shape();
                double longest = 0;
                for (var d : c.dikes()) longest = Math.max(longest, d.length());
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                        "Neck %d %d: plain %d, radius %d, height %d, top %d, %d dikes, longest %.0f, %d blocks away",
                        s.x(), s.z(), s.base(), c.radius(), c.height(), s.top(), c.dikes().length, longest,
                        Math.round(Math.hypot(s.x() - at.getX(), s.z() - at.getZ()))));
            }
        }, NECKS_LIST).exceptionally(t -> {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Listing the necks failed", t);
            return null;
        });
        ctx.getSource().sendSuccess(() -> Component.literal("Listing the necks to the log"), false);
        return 1;
    }

    /** The lone massifs round here (relief world, LONE_MASSIFS), one line each, also to the log. */
    public static int terrainMassifs(CommandContext<CommandSourceStack> ctx, int half) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        List<String> lines = com.jeladastudios.ftsgeology.worldgen.relief.ReliefMassifs.describeNear(at.getX(), at.getZ(), half);
        if (lines.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No lone massifs here."), false);
            return 0;
        }
        for (String line : lines) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(line);
            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return lines.size();
    }
}
