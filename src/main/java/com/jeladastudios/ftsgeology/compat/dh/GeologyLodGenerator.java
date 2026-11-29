package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.map.MapTile;
import com.jeladastudios.ftsgeology.worldgen.map.TerrainMap;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiDistantGeneratorMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBiomeWrapper;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * Distant Horizons' far terrain, drawn straight from the plate model instead of from generated chunks.
 *
 * <p>Distant Horizons fills the land past the render distance by generating real chunks there -- every noise sample,
 * every feature -- and keeping them; across the tall world's thousands of blocks that is most of what a pre-generation
 * costs, in time and in memory. Here it asks instead for the level of detail it wants, a column standing for anything
 * from one block to four thousand, and each column is answered from the level's {@link TerrainMap}: the ground every
 * four blocks, worked out once and kept beside the world, the sea and the rivers and lakes over it, snow, bare rock on
 * steep ground, sand on beaches and in deserts, and a canopy over the forests. When a chunk is really generated Distant
 * Horizons reads it and the approximation there gives way to the real ground.</p>
 *
 * <p>Before the map each column of each request asked the terrain function, the river network and the biome source
 * again, and Distant Horizons' pre-generation asks for every column at a block a column.</p>
 */
final class GeologyLodGenerator implements IDhApiWorldGenerator {

    /** Detail levels asked for: 0 is a block a column, 12 four thousand and ninety six. */
    private static final byte FINEST = 0, COARSEST = 12;
    /** Up to this detail a column's ground is read between the map's samples; past it a sample stands for it. */
    private static final int SMOOTH_DETAIL = 2;
    /** The canopy over a forest: how high over the ground it starts and how thick it is. */
    private static final int CANOPY_FROM = 4, CANOPY_THICK = 4;
    /** Full sky light. */
    private static final int SKY = 15;
    /**
     * How far along Distant Horizons is told each column is: finished and lit, as far as this generator ever takes it,
     * its light given span by span. Marked as no further than the surface, below the features its own generator mode
     * asks for, whole stretches of the far land (a lake's shore, a forest) were drawn black, unlit (round 196).
     */
    private static final EDhApiWorldGenerationStep STEP = EDhApiWorldGenerationStep.LIGHT;

    private static final LongAdder SOURCES = new LongAdder(), COLUMNS = new LongAdder(), NANOS = new LongAdder();
    /**
     * For the readout: the sources asked for, by place and detail, how many of them were asked for again, and at what
     * detail. The set of places asked is kept only while the verbose log is on: it is a concurrent set every worker of
     * Distant Horizons adds to for every source, and a player's game never reads it.
     */
    private static final java.util.Set<Long> ASKED = ConcurrentHashMap.newKeySet();
    private static final LongAdder AGAIN = new LongAdder();
    private static final LongAdder[] BY_DETAIL = new LongAdder[COARSEST + 1];

    static {
        for (int d = 0; d <= COARSEST; d++) BY_DETAIL[d] = new LongAdder();
    }

    private final DhGenerationStats stats = new DhGenerationStats();
    private final IDhApiLevelWrapper wrapper;
    private final ServerLevel level;
    private final int minY, maxY;
    private final Map<String, IDhApiBlockStateWrapper> blocks = new ConcurrentHashMap<>();
    private final Map<String, IDhApiBiomeWrapper> biomeWrappers = new ConcurrentHashMap<>();

    GeologyLodGenerator(IDhApiLevelWrapper wrapper, ServerLevel level) {
        this.wrapper = wrapper;
        this.level = level;
        this.minY = level.getMinBuildHeight();
        this.maxY = level.getMaxBuildHeight();
    }

    @Override
    public byte getSmallestDataDetailLevel() {
        return FINEST;
    }

    @Override
    public byte getLargestDataDetailLevel() {
        return COARSEST;
    }

    @Override
    public EDhApiWorldGeneratorReturnType getReturnType() {
        return EDhApiWorldGeneratorReturnType.API_DATA_SOURCES;
    }

    @Override
    public boolean runApiValidation() {
        return false;
    }

    @Override
    public void preGeneratorTaskStart() {}

    @Override
    public void close() {}

    @Override
    public CompletableFuture<Void> generateLod(int chunkMinX, int chunkMinZ, int posX, int posZ, byte detail,
                                               IDhApiFullDataSource source, EDhApiDistantGeneratorMode mode,
                                               ExecutorService pool, Consumer<IDhApiFullDataSource> done) {
        boolean measured = DhGenerationStats.enabled();
        long submitted = measured ? System.nanoTime() : 0;
        if (measured) stats.requested(detail);
        long count = (long) source.getWidthInDataColumns() * source.getWidthInDataColumns();
        CompletableFuture<Void> task = CompletableFuture.runAsync(() -> {
            if (measured) DhGenerationStats.enter(stats);
            try {
            if (!RawGround.ready()) throw new IllegalStateException("the terrain is not wired yet");
            if (com.jeladastudios.ftsgeology.util.Diagnostics.on()) {
                if (ASKED.size() > 200_000) ASKED.clear();
                if (!ASKED.add(((long) (chunkMinX & 0xFFFFFF) << 32) | ((long) (chunkMinZ & 0xFFFFFF) << 8) | (detail & 0xFF))) AGAIN.increment();
            }
            BY_DETAIL[Math.max(0, Math.min(COARSEST, detail))].increment();
            fill(chunkMinX * 16, chunkMinZ * 16, detail, source);
            // Never kept past this call: Distant Horizons reuses the object.
            done.accept(source);
            } finally { if (measured) DhGenerationStats.leave(); }
        }, pool);
        if (measured) task.whenComplete((unused, error) -> stats.finished(level.dimension().location().toString(), detail,
                count, submitted, task.isCancelled(), error));
        return task;
    }

    /** Fills every column of a data source whose north-west corner is at {@code x0, z0}. */
    private void fill(int x0, int z0, byte detail, IDhApiFullDataSource source) {
        long t0 = System.nanoTime();
        TerrainMap map = TerrainMap.of(level);
        int width = source.getWidthInDataColumns();
        int step = 1 << detail;
        List<DhApiTerrainDataPoint> column = new ArrayList<>(8);
        MapTile tile = null;
        RequestPalette<IDhApiBlockStateWrapper> blockPalette = new RequestPalette<>(this::block);
        RequestPalette<IDhApiBiomeWrapper> biomePalette = new RequestPalette<>(this::biome);
        java.util.function.Function<String, IDhApiBlockStateWrapper> resolveBlock = blockPalette::get;
        java.util.function.Function<String, IDhApiBiomeWrapper> resolveBiome = biomePalette::get;
        long measuredFill = DhGenerationStats.start(), mapNanos = 0;
        List<DhApiTerrainDataPoint> reference = measuredFill == 0 ? null : new ArrayList<>(8);
        for (int i = 0; i < width; i++) {
            for (int j = 0; j < width; j++) {
                int x = x0 + i * step + step / 2, z = z0 + j * step + step / 2;
                if (tile == null || tile.tx != MapTile.tileOf(x) || tile.tz != MapTile.tileOf(z)) {
                    long began = DhGenerationStats.start();
                    tile = map.tileAt(x, z);
                    if (began != 0) mapNanos += System.nanoTime() - began;
                }
                int k = tile.sampleAt(x, z);
                double g = detail <= SMOOTH_DETAIL ? tile.groundAt(x, z) : tile.ground(k);
                column.clear();
                column(tile, k, g, column, resolveBlock, resolveBiome);
                // Fixed local coordinates in every request exercise the uncached reference path.
                if (reference != null && i % 32 == 0 && j % 32 == 0) {
                    reference.clear();
                    column(tile, k, g, reference, this::block, this::biome);
                    if (!sameColumns(column, reference)) throw new IllegalStateException("DH column comparison failed at " + x + "," + z + " detail " + detail);
                    DhGenerationStats.add(DhGenerationStats.Metric.COMPARED, 1);
                }
                source.setApiDataPointColumn(i, j, STEP, column);
            }
        }
        if (measuredFill != 0) {
            DhGenerationStats.add(DhGenerationStats.Metric.MAP_NS, mapNanos);
            DhGenerationStats.add(DhGenerationStats.Metric.FILL_NS, System.nanoTime() - measuredFill - mapNanos);
        }
        COLUMNS.add((long) width * width);
        NANOS.add(System.nanoTime() - t0);
        SOURCES.increment();
        if (SOURCES.sum() % 200 == 0) com.jeladastudios.ftsgeology.util.Diagnostics.info("{}; {}", summary(), TerrainMap.summary());
    }

    /** One column's blocks, bottom to top, as spans of Y relative to the bottom of the world. */
    private void column(MapTile tile, int k, double g, List<DhApiTerrainDataPoint> out,
                        java.util.function.Function<String, IDhApiBlockStateWrapper> resolveBlock,
                        java.util.function.Function<String, IDhApiBiomeWrapper> resolveBiome) {
        int top = clamp((int) Math.floor(g));
        float water = tile.water(k);
        boolean wet = !Float.isNaN(water) && water > top + 1;
        IDhApiBiomeWrapper biome = resolveBiome.apply(tile.biome(k));
        String surface = tile.surface(k), soil = tile.soil(k);
        int y = minY;
        y = span(out, y, top - TerrainMap.SOIL + 1, "minecraft:stone", biome, 0, resolveBlock);
        y = span(out, y, top, soil, biome, 0, resolveBlock);
        // The ground's own light is the light over its top face: full in the open, less under water.
        int ground = wet ? DhSkyLight.ground(clamp((int) water) - (top + 1)) : SKY;
        y = span(out, y, top + 1, surface, biome, ground, resolveBlock);
        if (wet) {
            y = span(out, y, clamp((int) water), tile.liquid(k), biome, SKY, resolveBlock);
        } else {
            String leaves = tile.cover(k);
            if (leaves != null) {
                y = span(out, y, clamp(top + 1 + CANOPY_FROM), "minecraft:air", biome, SKY, resolveBlock);
                y = span(out, y, clamp(top + 1 + CANOPY_FROM + CANOPY_THICK), leaves, biome, SKY, resolveBlock);
            }
        }
        span(out, y, maxY, "minecraft:air", biome, SKY, resolveBlock);
    }

    /**
     * Adds the span from {@code from} up to {@code to} (exclusive), and returns where the next one starts. A span's
     * light is the light over its top face ({@link DhSkyLight}): what stands open to the sky, the ground under it
     * included, is given full sky light. Left dark for Distant Horizons to light, the edges between areas it had not
     * yet lit came out as black stripes across the land, and the coarse far land, which it never lights again, black.
     */
    private int span(List<DhApiTerrainDataPoint> out, int from, int to, String block, IDhApiBiomeWrapper biome, int sky, java.util.function.Function<String, IDhApiBlockStateWrapper> resolveBlock) {
        to = Math.min(to, maxY);
        if (to <= from) return from;
        out.add(DhApiTerrainDataPoint.create((byte) 0, 0, sky, from - minY, to - minY, resolveBlock.apply(block), biome));
        return to;
    }

    private static boolean sameColumns(List<DhApiTerrainDataPoint> a, List<DhApiTerrainDataPoint> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            var x = a.get(i); var y = b.get(i);
            if (x.detailLevel != y.detailLevel || x.bottomYBlockPos != y.bottomYBlockPos || x.topYBlockPos != y.topYBlockPos
                    || x.skyLightLevel != y.skyLightLevel || x.blockLightLevel != y.blockLightLevel
                    || !java.util.Objects.equals(x.blockStateWrapper, y.blockStateWrapper)
                    || !java.util.Objects.equals(x.biomeWrapper, y.biomeWrapper)) return false;
        }
        return true;
    }

    private int clamp(int y) {
        return Math.max(minY + 1, Math.min(maxY - 1, y));
    }

    private IDhApiBlockStateWrapper block(String id) {
        return blocks.computeIfAbsent(id, k -> {
            try {
                return k.equals("minecraft:air") ? DhApi.Delayed.wrapperFactory.getAirBlockStateWrapper()
                        : DhApi.Delayed.wrapperFactory.getDefaultBlockStateWrapper(k, wrapper);
            } catch (Exception e) {
                throw new IllegalStateException("no block " + k + " for Distant Horizons", e);
            }
        });
    }

    private IDhApiBiomeWrapper biome(String id) {
        return biomeWrappers.computeIfAbsent(id, k -> {
            try {
                return DhApi.Delayed.wrapperFactory.getBiomeWrapper(k, wrapper);
            } catch (Exception e) {
                GeysersMod.LOGGER.warn("Distant Horizons has no biome {}; drawing plains", k);
                try {
                    return DhApi.Delayed.wrapperFactory.getBiomeWrapper("minecraft:plains", wrapper);
                } catch (Exception again) {
                    throw new IllegalStateException(again);
                }
            }
        });
    }

    static String summary() {
        StringBuilder details = new StringBuilder();
        for (int d = 0; d <= COARSEST; d++) {
            long n = BY_DETAIL[d].sum();
            if (n > 0) details.append(details.length() == 0 ? "" : " ").append(d).append(':').append(n);
        }
        return String.format(java.util.Locale.ROOT,
                "Distant Horizons terrain: %d data sources (%d asked for again; by detail %s), %d columns, %.1f ms a source",
                SOURCES.sum(), AGAIN.sum(), details, COLUMNS.sum(), SOURCES.sum() == 0 ? 0.0 : NANOS.sum() / 1.0e6 / SOURCES.sum());
    }
}
