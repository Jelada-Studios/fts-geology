// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /geology debug lodcmp <half> <step>}: the far view's columns, as the terrain map draws them for Distant
 * Horizons ({@link LodColumn}), against the chunks really generated there -- the ground's height, the kind of block
 * its surface shows, water and ice, and trees -- over a box round the one who asks, counted over all and biome by biome,
 * and written a column a line beside the world for tools to read.
 *
 * <p>Only chunks already loaded and finished are read, through {@code getChunkNow}: the command never loads or
 * generates one, and a column whose chunk is not there is counted as skipped. Fill the box first (forceload, or a
 * pre-generator) and keep it loaded while the command runs. The chunks are read on the server's thread, a short walk
 * down each column sampled; the map's tiles, which may have to be worked out, the comparison and the file are done off
 * it.</p>
 *
 * <p>One column is read in every {@code step} by {@code step} cell, at a place in it picked by the world's seed. Half
 * the cells, in a chequer, give a column on the map's four-block grid and the other half one off it: on the grid the
 * map's ground is the very sample the relief world's chunks are filled from, so a difference there is the map's own;
 * off it, the blend between samples counts too.</p>
 */
public final class LodCompare {

    /** The most columns one run reads. */
    public static final int MOST = 200_000;
    /** How far down a column is walked from its highest block to find the ground under trees, plants and water. */
    private static final int WALK = 128;
    /** The commonest biomes listed. */
    private static final int BIOMES = 15;

    private LodCompare() {}

    /** One column of a real chunk, as read. */
    private record Seen(int x, int z, boolean grid, int ground, int high, LodTally.Kind kind, String block, boolean wet,
                        boolean iced, boolean tree, String biome) {}

    /** Runs the comparison round the command's source; the answer comes back to it when the work off the thread is done. */
    public static int run(CommandSourceStack source, int half, int step) {
        ServerLevel level = source.getLevel();
        if (!GeologyWorld.isOwn(level) || !RawGround.ready()) {
            source.sendFailure(Component.literal("not one of the mod's own world types: it has no terrain map"));
            return 0;
        }
        int cells = Math.max(1, 2 * half / step);
        if ((long) cells * cells > MOST) {
            source.sendFailure(Component.literal("too many columns: " + (long) cells * cells + " (at most " + MOST + ")"));
            return 0;
        }
        BlockPos at = BlockPos.containing(source.getPosition());
        int cx = at.getX(), cz = at.getZ();
        long started = System.nanoTime();
        long seed = level.getSeed();
        int sea = level.getSeaLevel(), minY = level.getMinBuildHeight(), maxY = level.getMaxBuildHeight();
        LodTally tally = new LodTally();
        List<Seen> seen = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        LevelChunk chunk = null;
        for (int i = 0; i < cells; i++) {
            for (int j = 0; j < cells; j++) {
                int bx = cx - half + i * step, bz = cz - half + j * step;
                long h = SeedHash.hash(seed, bx, bz, 0x10DC0A9L);
                int x = bx + (int) Math.floor(SeedHash.rand01(h) * step);
                int z = bz + (int) Math.floor(SeedHash.rand01(SeedHash.mix(h)) * step);
                boolean grid = ((i + j) & 1) == 0;
                if (grid) {
                    x = Math.floorDiv(x, MapTile.STEP) * MapTile.STEP;
                    z = Math.floorDiv(z, MapTile.STEP) * MapTile.STEP;
                } else if ((x & (MapTile.STEP - 1)) == 0 && (z & (MapTile.STEP - 1)) == 0) {
                    x += 1 + (int) (SeedHash.rand01(SeedHash.mix(h ^ 0x0FF6L)) * (MapTile.STEP - 1));
                }
                if (chunk == null || chunk.getPos().x != x >> 4 || chunk.getPos().z != z >> 4) {
                    chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                }
                Seen s = chunk == null ? null : read(chunk, m, x, z, grid, sea, minY);
                if (s == null) tally.skip();
                else seen.add(s);
            }
        }
        long read = System.nanoTime() - started;
        Path file = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
                .resolve(GeysersMod.MODID).resolve("lodcmp_" + cx + "_" + cz + "_" + half + "_" + step + ".csv");
        CompletableFuture.supplyAsync(() -> {
                    List<String> lines = compare(level, seen, tally, file, minY, maxY);
                    lines.add(speed(level, cx, cz, half, minY, maxY));
                    return lines;
                }, Util.backgroundExecutor())
                .thenAcceptAsync(lines -> {
                    String head = String.format(Locale.ROOT,
                            "lodcmp at %d,%d half %d step %d: %d columns compared, %d skipped (chunk not loaded); chunks read in %.0f ms on the server thread, all in %.1f s; %s",
                            cx, cz, half, step, tally.columns(), tally.skipped, read / 1e6, (System.nanoTime() - started) / 1e9, file);
                    GeysersMod.LOGGER.info("{}", head);
                    source.sendSuccess(() -> Component.literal(head).withStyle(ChatFormatting.GOLD), false);
                    for (String line : lines) {
                        GeysersMod.LOGGER.info("lodcmp {}", line);
                        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                    }
                }, level.getServer())
                .exceptionally(t -> {
                    GeysersMod.LOGGER.warn("lodcmp failed", t);
                    level.getServer().execute(() -> source.sendFailure(Component.literal("lodcmp failed: " + t)));
                    return null;
                });
        source.sendSuccess(() -> Component.literal("lodcmp: chunks read; comparing off the server thread").withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    /**
     * {@code /geology debug lodfind <half>}: the map's tiles over a box round the one who asks, worked out off the server
     * thread, and the ones that draw the most frozen water and the most trees standing in snow named with a sample of
     * each, so lodcmp can be sent where those are. Reads no chunk.
     */
    public static int find(CommandSourceStack source, int half) {
        ServerLevel level = source.getLevel();
        if (!GeologyWorld.isOwn(level) || !RawGround.ready()) {
            source.sendFailure(Component.literal("not one of the mod's own world types: it has no terrain map"));
            return 0;
        }
        BlockPos at = BlockPos.containing(source.getPosition());
        int t0x = MapTile.tileOf(at.getX() - half), t1x = MapTile.tileOf(at.getX() + half - 1);
        int t0z = MapTile.tileOf(at.getZ() - half), t1z = MapTile.tileOf(at.getZ() + half - 1);
        CompletableFuture.supplyAsync(() -> {
            TerrainMap map = TerrainMap.of(level);
            List<long[]> ice = new ArrayList<>(), trees = new ArrayList<>();
            for (int tx = t0x; tx <= t1x; tx++) {
                for (int tz = t0z; tz <= t1z; tz++) {
                    MapTile t = map.tile(tx, tz);
                    long ni = 0, nt = 0;
                    int si = -1, st = -1;
                    for (int k = 0; k < MapTile.N * MapTile.N; k++) {
                        if (!Float.isNaN(t.water(k)) && LodColumn.ICE.equals(t.liquid(k))) {
                            ni++;
                            si = k;
                        }
                        if (t.cover(k) != null && t.surface(k).equals("minecraft:snow_block")) {
                            nt++;
                            st = k;
                        }
                    }
                    if (ni > 0) ice.add(new long[]{ni, tx, tz, si});
                    if (nt > 0) trees.add(new long[]{nt, tx, tz, st});
                }
            }
            List<String> lines = new ArrayList<>();
            lines.add(String.format(Locale.ROOT, "lodfind round %d,%d half %d: %d tiles with ice, %d with trees in snow",
                    at.getX(), at.getZ(), half, ice.size(), trees.size()));
            for (var pair : List.of(Map.entry("ice", ice), Map.entry("trees in snow", trees))) {
                pair.getValue().sort((a, b) -> Long.compare(b[0], a[0]));
                for (int i = 0; i < Math.min(6, pair.getValue().size()); i++) {
                    long[] e = pair.getValue().get(i);
                    int k = (int) e[3];
                    int x = ((int) e[1] << MapTile.SHIFT) + (k / MapTile.N) * MapTile.STEP;
                    int z = ((int) e[2] << MapTile.SHIFT) + (k % MapTile.N) * MapTile.STEP;
                    lines.add(String.format(Locale.ROOT, "  %s: %d samples in tile %d,%d, one at %d,%d", pair.getKey(), e[0], e[1], e[2], x, z));
                }
            }
            return lines;
        }, Util.backgroundExecutor()).thenAcceptAsync(lines -> {
            for (String line : lines) {
                GeysersMod.LOGGER.info("lodfind {}", line);
                source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
            }
        }, level.getServer()).exceptionally(t -> {
            GeysersMod.LOGGER.warn("lodfind failed", t);
            return null;
        });
        source.sendSuccess(() -> Component.literal("lodfind: working out the map off the server thread").withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    /**
     * A column of a loaded chunk: walked down from its highest block past trees, plants and water to the ground. Null
     * if no ground turns up within reach.
     */
    private static Seen read(LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, boolean grid, int sea, int minY) {
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) + 1;
        int high = Integer.MIN_VALUE, fluidTop = Integer.MIN_VALUE;
        boolean tree = false, snow = false, iced = false;
        BlockState ground = null;
        for (int steps = 0; steps < WALK && y > minY; steps++, y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (TerrainProbe.isTreePart(s)) {
                tree = true;
                if (high == Integer.MIN_VALUE) high = y;
                continue;
            }
            if (s.is(Blocks.SNOW)) {
                snow = true;
                continue;
            }
            if (TerrainProbe.isVegetation(s)) continue;
            if (high == Integer.MIN_VALUE) high = y;
            if (!s.getFluidState().isEmpty() && !s.getFluidState().is(FluidTags.LAVA)) {
                if (fluidTop == Integer.MIN_VALUE) fluidTop = y;
                continue;
            }
            // Ice over water is the water's lid; ice on dry ground (a glacier's) is the ground.
            if (s.is(BlockTags.ICE) && !chunk.getBlockState(m.set(x, y - 1, z)).getFluidState().isEmpty()) {
                if (fluidTop == Integer.MIN_VALUE) {
                    fluidTop = y;
                    iced = true;
                }
                continue;
            }
            ground = s;
            break;
        }
        if (ground == null) return null;
        boolean wet = fluidTop != Integer.MIN_VALUE;
        LodTally.Kind kind = iced ? LodTally.Kind.ICE : wet ? LodTally.Kind.WATER : snow ? LodTally.Kind.SNOW : kindOf(ground);
        String block = iced ? "minecraft:ice" : wet ? "minecraft:water" : snow ? "minecraft:snow" : id(ground);
        String biome = chunk.getNoiseBiome(x >> 2, Math.max(y, sea) >> 2, z >> 2).unwrapKey()
                .map(k -> k.location().toString()).orElse("?");
        return new Seen(x, z, grid, y, high, kind, block, wet, iced, tree, biome);
    }

    /** The far view's columns for the chunks' ones, compared, counted and written out; the report's lines. */
    private static List<String> compare(ServerLevel level, List<Seen> seen, LodTally tally, Path file, int minY, int maxY) {
        TerrainMap map = TerrainMap.of(level);
        LodColumn fine = new LodColumn(minY, maxY), coarse = new LodColumn(minY, maxY);
        // The half steps, scree and boulders, as the far view draws them at its finest details.
        LodRubble.Rules rules = LodRubble.ofWorld(level);
        if (rules != null) fine.rubble(new LodRubble(rules, LodRubble.of(map), minY, maxY, 0, 0));
        Map<String, LodTally.Kind> kinds = new HashMap<>();
        try {
            Files.createDirectories(file.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                w.write("x,z,grid,biome,lod_biome,lod_ground,lod_ground_coarse,chunk_ground,dy,lod_high,chunk_high,"
                        + "lod_surface,chunk_surface,lod_kind,chunk_kind,lod_wet,chunk_wet,lod_ice,chunk_ice,lod_tree,chunk_tree\n");
                for (Seen s : seen) {
                    MapTile tile = map.tileAt(s.x, s.z);
                    fine.read(tile, s.x, s.z, true);
                    coarse.read(tile, s.x, s.z, false);
                    LodTally.Kind liquid = fine.wet ? kinds.computeIfAbsent(fine.liquid, LodCompare::kindOfId) : null;
                    boolean lodIced = liquid == LodTally.Kind.ICE;
                    LodTally.Kind lod = fine.wet ? (lodIced ? LodTally.Kind.ICE : LodTally.Kind.WATER)
                            : kinds.computeIfAbsent(fine.surface, LodCompare::kindOfId);
                    boolean lodTree = fine.leaves != null;
                    tally.add(s.biome, s.grid, fine.top - s.ground, coarse.top - s.ground, fine.highest() - s.high, lod, s.kind,
                            lodTree, s.tree, fine.wet, s.wet, lodIced, s.iced);
                    w.write(s.x + "," + s.z + "," + (s.grid ? 1 : 0) + "," + s.biome + "," + fine.biome + "," + fine.top + ","
                            + coarse.top + "," + s.ground + "," + (fine.top - s.ground) + "," + fine.highest() + "," + s.high + ","
                            + (fine.wet ? fine.liquid : fine.surface) + "," + s.block + "," + lod.label() + "," + s.kind.label() + ","
                            + bit(fine.wet) + "," + bit(s.wet) + "," + bit(lodIced) + "," + bit(s.iced) + "," + bit(lodTree) + ","
                            + bit(s.tree) + "\n");
                }
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return new ArrayList<>(tally.report(BIOMES));
    }

    /**
     * What the far view's columns cost over the box, with the rubble ({@link LodRubble}) and without: every column of
     * the box read and handed out as spans, request by request as Distant Horizons asks at its finest detail (a request
     * 64 columns a side, a column a block), after a round to warm the map's tiles, five rounds each way taken in turn;
     * and without at the next two details (two and four blocks a column), which draw no rubble. The reading only, not
     * Distant Horizons' own work with the spans.
     */
    private static String speed(ServerLevel level, int cx, int cz, int half, int minY, int maxY) {
        TerrainMap map = TerrainMap.of(level);
        LodRubble.Rules rules = LodRubble.ofWorld(level);
        StringBuilder out = new StringBuilder("lodspeed (ns a column, without the rubble / with it):");
        long[] sink = new long[1];
        LodColumn.Sink count = (from, to, block, sky) -> sink[0] += to - from;
        for (int detail = 0; detail <= 2; detail++) {
            long[] off = new long[1], on = new long[1];
            long cols = 0;
            for (int round = 0; round < 11; round++) {
                boolean with = round % 2 == 0;
                if (with && (rules == null || detail > 0)) continue;
                long t0 = System.nanoTime();
                cols = speedRound(map, rules, with, detail, cx - half, cz - half, 2 * half, minY, maxY, count);
                long ns = System.nanoTime() - t0;
                if (round == 0) continue;
                if (with) on[0] += ns;
                else off[0] += ns;
            }
            out.append(String.format(Locale.ROOT, " detail %d %.1f / %s;", detail, off[0] / 5.0 / Math.max(1, cols),
                    rules == null || detail > 0 ? "none" : String.format(Locale.ROOT, "%.1f (x%.3f)", on[0] / 5.0 / Math.max(1, cols),
                            off[0] == 0 ? 0.0 : on[0] / (double) off[0])));
        }
        return out.append(" (").append(sink[0] & 1).append(')').toString();
    }

    /** One round of {@link #speed}: the box's columns at a detail, request by request; how many were read. */
    private static long speedRound(TerrainMap map, LodRubble.Rules rules, boolean with, int detail, int x0, int z0, int side,
                                   int minY, int maxY, LodColumn.Sink sink) {
        int step = 1 << detail, span = 64 * step;
        long n = 0;
        for (int rx = x0; rx < x0 + side; rx += span) {
            for (int rz = z0; rz < z0 + side; rz += span) {
                LodColumn lod = new LodColumn(minY, maxY);
                if (with) lod.rubble(new LodRubble(rules, LodRubble.of(map), minY, maxY, rx, rz));
                MapTile tile = null;
                for (int i = 0; i < 64 && rx + i * step < x0 + side; i++) {
                    for (int j = 0; j < 64 && rz + j * step < z0 + side; j++) {
                        int x = rx + i * step + step / 2, z = rz + j * step + step / 2;
                        if (tile == null || tile.tx != MapTile.tileOf(x) || tile.tz != MapTile.tileOf(z)) tile = map.tileAt(x, z);
                        lod.read(tile, x, z, true, step);
                        lod.spans(sink);
                        n++;
                    }
                }
            }
        }
        return n;
    }

    private static int bit(boolean b) {
        return b ? 1 : 0;
    }

    private static String id(BlockState s) {
        return BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }

    /** The kind of a block the map names. */
    private static LodTally.Kind kindOfId(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null || !BuiltInRegistries.BLOCK.containsKey(key)) return LodTally.Kind.OTHER;
        return kindOf(BuiltInRegistries.BLOCK.get(key).defaultBlockState());
    }

    /**
     * The kind of a block, as it reads from far off. The half steps' grass slab is grass: it is tinted as the grass
     * block is, and Distant Horizons draws it a whole block in that colour. Counted as another kind, every step the far
     * view and the chunk did not lay alike read as a grass column of the wrong kind, on whichever side the step stood,
     * where all that differs is the height (round 377).
     */
    static LodTally.Kind kindOf(BlockState s) {
        if (s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW)) return LodTally.Kind.SNOW;
        if (s.is(BlockTags.ICE)) return LodTally.Kind.ICE;
        if (!s.getFluidState().isEmpty() && s.getFluidState().is(FluidTags.WATER)) return LodTally.Kind.WATER;
        if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)) return LodTally.Kind.TREE;
        if (s.is(Blocks.GRASS_BLOCK) || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.GRASS_SLAB.get())) {
            return LodTally.Kind.GRASS;
        }
        // So is the half steps' bare earth: a wood's floor steps in it.
        if (s.is(BlockTags.DIRT) || s.is(Blocks.MUD) || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.DIRT_SLAB.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.COARSE_DIRT_SLAB.get())) return LodTally.Kind.DIRT;
        if (s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.getBlock() instanceof FallingBlock
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.SAND_SLAB.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.RED_SAND_SLAB.get())) {
            return LodTally.Kind.SAND;
        }
        if (s.is(BlockTags.TERRACOTTA) || com.jeladastudios.ftsgeology.registry.ModBlocks.TERRACOTTA_SLABS.values().stream()
                .anyMatch(b -> s.is(b.get()))) return LodTally.Kind.TERRACOTTA;
        if (s.is(BlockTags.MINEABLE_WITH_PICKAXE)) return LodTally.Kind.ROCK;
        return LodTally.Kind.OTHER;
    }
}
