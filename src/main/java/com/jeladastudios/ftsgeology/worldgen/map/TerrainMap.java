package com.jeladastudios.ftsgeology.worldgen.map;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.dh.DhGenerationStats;
import com.jeladastudios.ftsgeology.compat.dh.DhGenerationStats.Metric;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.SnowCover;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * The terrain map of one of the mod's levels: its ground worked out once, a {@link MapTile} at a time, kept in memory
 * and beside the world, and read by everything that asks about ground far from any generated chunk -- the far view
 * first of all. Before it, Distant Horizons asked the terrain function, the river network and the biome source again for
 * every column of every request, a block a column at its finest.
 *
 * <p>A tile is worked out by whichever thread asks for it first; any other thread that asks meanwhile waits for that
 * one. What it holds is a pure function of the world's seed and its {@link WorldgenRevision}, so a tile read back from
 * disk is the tile that would be worked out again.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class TerrainMap {

    private static final Map<ResourceKey<Level>, TerrainMap> MAPS = new ConcurrentHashMap<>();
    private static final LongAdder COMPUTED = new LongAdder(), READ = new LongAdder(), NANOS = new LongAdder();
    /** Tiles kept in memory, the most recently used last. */
    private static final int KEPT = 1024;
    /** How deep the soil under the surface block is, and how steep ground must be to show bare rock. */
    public static final int SOIL = 3;
    private static final double BARE_SLOPE = 1.4;

    /** Rise over run from which the snow on a face lies in streaks, and over which it lies on none (SteepSnow). */
    private static final double STEEP_PATCHY = 0.70, STEEP_BARE = 1.28;
    private final ServerLevel level;
    private final BiomeSource biomes;
    private final Climate.Sampler sampler;
    private final int minY, maxY, sea;
    private final MapStore store;
    private final ConcurrentHashMap<Long, CompletableFuture<MapTile>> pending = new ConcurrentHashMap<>();
    private final LinkedHashMap<Long, MapTile> recent = new LinkedHashMap<>(KEPT * 2, 0.75f, true);

    private TerrainMap(ServerLevel level) {
        this.level = level;
        this.biomes = level.getChunkSource().getGenerator().getBiomeSource();
        this.sampler = level.getChunkSource().randomState().sampler();
        this.minY = level.getMinBuildHeight();
        this.maxY = level.getMaxBuildHeight();
        this.sea = level.getSeaLevel();
        Path root = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT));
        this.store = new MapStore(root.resolve("fts_geology").resolve("map").resolve("r" + WorldgenRevision.revision()));
    }

    /** The map of a level; only the mod's own levels have one worth asking. */
    public static TerrainMap of(ServerLevel level) {
        return MAPS.computeIfAbsent(level.dimension(), k -> new TerrainMap(level));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        for (TerrainMap m : MAPS.values()) m.store.close();
        MAPS.clear();
        com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.clearMapPlans();
    }

    public int sea() {
        return sea;
    }

    /** The tile a column is in: from memory, from disk, or worked out here and now. */
    public MapTile tileAt(int x, int z) {
        return tile(MapTile.tileOf(x), MapTile.tileOf(z));
    }

    public MapTile tile(int tx, int tz) {
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        synchronized (recent) {
            MapTile t = recent.get(key);
            if (t != null) { DhGenerationStats.add(Metric.RAM, 1); return t; }
        }
        CompletableFuture<MapTile> mine = new CompletableFuture<>();
        CompletableFuture<MapTile> theirs = pending.putIfAbsent(key, mine);
        if (theirs != null) { DhGenerationStats.add(Metric.WAITED, 1); return theirs.join(); }
        try {
            MapTile t = store.read(tx, tz);
            if (t != null) {
                READ.increment();
                DhGenerationStats.add(Metric.DISK, 1);
            } else {
                long t0 = System.nanoTime();
                long measured = DhGenerationStats.start();
                t = compute(tx, tz);
                DhGenerationStats.elapsed(Metric.COMPUTE_NS, measured);
                DhGenerationStats.add(Metric.COMPUTED, 1);
                NANOS.add(System.nanoTime() - t0);
                COMPUTED.increment();
                store.write(t);
            }
            synchronized (recent) {
                recent.put(key, t);
                if (recent.size() > KEPT) {
                    var it = recent.entrySet().iterator();
                    it.next();
                    it.remove();
                }
            }
            mine.complete(t);
            return t;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            pending.remove(key);
        }
    }

    /** The ground at a column, between the samples round it. */
    public double groundAt(int x, int z) {
        return tileAt(x, z).groundAt(x, z);
    }

    private MapTile compute(int tx, int tz) {
        if (!RawGround.ready()) throw new IllegalStateException("the terrain is not wired yet");
        MapTile t = new MapTile(tx, tz);
        int n = MapTile.N, m = n + 2, step = MapTile.STEP;
        int x0 = tx << MapTile.SHIFT, z0 = tz << MapTile.SHIFT;
        double[] g = new double[m * m];
        for (int i = -1; i <= n; i++) {
            for (int j = -1; j <= n; j++) {
                g[(i + 1) * m + j + 1] = RawGround.heightAt(x0 + i * step, z0 + j * step);
            }
        }
        boolean belted = WorldgenRevision.has(WorldgenRevision.CLIMATE_BELTS);
        boolean greener = WorldgenRevision.has(WorldgenRevision.GREENER_GROUND);
        boolean far = WorldgenRevision.has(WorldgenRevision.FAR_VIEW);
        int snowLine = SnowCover.line();
        com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone[] cones = far ? cones(g, x0, z0, m, step) : null;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int x = x0 + i * step, z = z0 + j * step;
                int c = (i + 1) * m + j + 1;
                double ground = g[c];
                double slope = (Math.abs(g[(i + 2) * m + j + 1] - g[i * m + j + 1])
                        + Math.abs(g[(i + 1) * m + j + 2] - g[(i + 1) * m + j])) / (4.0 * step);
                // The rise over run itself, for the snow and the faces as the chunks lay them (FAR_VIEW).
                double tan = far ? Math.hypot(g[(i + 2) * m + j + 1] - g[i * m + j + 1], g[(i + 1) * m + j + 2] - g[(i + 1) * m + j])
                        / (2.0 * step) : Double.NaN;
                var cone = cones == null ? null : cones[c];
                column(t, MapTile.index(i, j), x, z, ground, slope, belted, greener, snowLine, tan, cone);
            }
        }
        return t;
    }

    /**
     * The large volcanoes' cones and aprons over a tile's samples and the ring round it (FAR_VIEW), the ground in
     * {@code g} raised to each cone's profile and cut down to its crater, and raised by its apron past the foot; null
     * where neither reaches the tile. The map had none: the far view showed flat country where a cone stood, and where
     * the chunks were made it rose out of it as a wall.
     */
    private com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone[] cones(double[] g, int x0, int z0, int m, int step) {
        int n = m - 2;
        var sites = com.jeladastudios.ftsgeology.volcano.VolcanoField.sitesInBox(level, x0 - step, z0 - step,
                x0 + n * step, z0 + n * step);
        if (sites.isEmpty()) return null;
        var out = new com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone[m * m];
        boolean any = false;
        for (int i = -1; i <= n; i++) {
            for (int j = -1; j <= n; j++) {
                int k = (i + 1) * m + j + 1;
                // A cone where one stands, else the highest of the aprons round it.
                com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone best = null;
                for (var s : sites) {
                    var cone = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapCone(level, s, x0 + i * step, z0 + j * step,
                            (int) Math.floor(g[k]));
                    if (cone == null) continue;
                    if (!cone.apron()) {
                        best = cone;
                        break;
                    }
                    if (best == null || cone.top() > best.top()) best = cone;
                }
                if (best == null) continue;
                if (best.crater() || best.top() + 0.5 > g[k]) g[k] = best.top() + 0.5;
                out[k] = best;
                any = true;
            }
        }
        return any ? out : null;
    }

    /**
     * The snow line's surface on a slope (FAR_VIEW) as the snow lies there (SteepSnow): whole on gentle ground, in
     * streaks from thirty-five degrees and none over fifty-two, where the rock shows; a named mountain's face in its own.
     */
    private String snowOrRock(int x, int z, double tan, int top) {
        double bare = tan >= STEEP_BARE ? 1.0 : tan <= STEEP_PATCHY ? 0.0 : (tan - STEEP_PATCHY) / (STEEP_BARE - STEEP_PATCHY);
        if (bare <= 0.0 || SeedHash.rand01(SeedHash.hash(0L, x >> 3, z >> 3, 0x5A0BL)) >= bare) return "minecraft:snow_block";
        String face = faceOr(x, z, tan, null);
        return face != null ? face : bareRock(x, z, top);
    }

    /**
     * The bare rock at a sample's ground: plain stone, or in relief worlds made since BELT_ROCKS the rock the column
     * shows there, so a range's gneiss, schist and pale granite read from far off as they do close to.
     */
    private static String bareRock(int x, int z, int top) {
        if (!WorldgenRevision.has(WorldgenRevision.BELT_ROCKS) || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || !com.jeladastudios.ftsgeology.config.GeyserConfig.LITHOLOGY.get()) {
            return "minecraft:stone";
        }
        net.minecraft.world.level.block.state.BlockState rock =
                com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.surfaceRock(x, z, top);
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(rock.getBlock()).toString();
    }

    /** A named mountain's own rock at a face, or {@code otherwise}. */
    private static String faceOr(int x, int z, double tan, String otherwise) {
        net.minecraft.world.level.block.state.BlockState face = com.jeladastudios.ftsgeology.worldgen.LandmarkFaces.mapRock(x, z, tan);
        return face == null ? otherwise : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(face.getBlock()).toString();
    }

    /** One sample: the ground, any water over it, the biome and the blocks its surface shows. */
    private void column(MapTile t, int k, int x, int z, double ground, double slope, boolean belted, boolean greener, int snowLine,
                        double tan, com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone cone) {
        int top = clamp((int) Math.floor(ground));
        float water = Float.NaN;
        if (top < sea - 1) water = sea;
        // A dead crater holds a lake.
        if (cone != null && cone.lake() != Integer.MIN_VALUE && cone.lake() > top) water = cone.lake() + 1;
        // Over the snow line frozen (CRATER_LAKES): the far view shows its ice and drifted snow at the water's top as the
        // chunks lay them, not open water, nor one flat white plate.
        boolean frozen = cone != null && cone.iced() && cone.face() != null && cone.lake() != Integer.MIN_VALUE && cone.lake() > top;
        if (frozen) {
            top = clamp(cone.lake());
            ground = cone.lake() + 0.5;
            water = Float.NaN;
        }
        // The shelf, strand and cinder cone of a dead crater's lake (CRATER_LAKES), as the chunks lay them.
        String craterFace = cone != null && cone.lake() != Integer.MIN_VALUE ? cone.face() : null;
        // A cone buries the country it is built over, its rivers and lakes with it; its apron leaves the rivers their channels.
        if ((cone == null || cone.apron()) && RiverNetwork.ready()) {
            RiverNetwork.At a = RiverNetwork.at(x, z);
            if (a.distance() != Double.MAX_VALUE && !a.sunk() && (a.lake() || a.inChannel())) {
                int w = (int) Math.floor(a.water()) + 1;
                int bed = clamp((int) Math.floor(Math.min(a.bed(), a.water() - 1.0)));
                // A lake's shore shelves (LAKE_SHELVES): the floor drawn far off is the shelf, as the chunks have it.
                boolean shelved = a.lake() && !Double.isNaN(a.shelf());
                if (shelved) bed = Math.max(bed, (int) a.shelf());
                if (w > bed + 1 && w > sea) {
                    top = shelved && top < w - 1 ? Math.max(Math.min(top, bed), (int) a.shelf()) : Math.min(top, bed);
                    ground = shelved && ground < top ? top + 0.5 : Math.min(ground, top + 0.5);
                    water = w;
                }
            } else if (cone == null && a.bank() != null) {
                // A river's dry bank lies back to the valley floor (RIVER_BANKS), drawn far off as the chunks lay it.
                double laid = RiverNetwork.bankAt(x, z, ground);
                if (laid < ground) {
                    ground = laid;
                    top = clamp((int) Math.floor(ground));
                }
            }
        }
        Holder<Biome> biome = biomes.getNoiseBiome(x >> 2, Math.max(top, sea) >> 2, z >> 2, sampler);
        String belt = biome.unwrapKey().filter(r -> r.location().getNamespace().equals(GeysersMod.MODID))
                .map(r -> r.location().getPath()).orElse("");
        boolean wet = !Float.isNaN(water) && water > top + 1;
        String surface, soil = "minecraft:dirt", cover = null;
        if (frozen) {
            surface = cone.face();
            soil = "minecraft:ice";
        } else if (wet) {
            surface = craterFace != null ? craterFace : water - top > 6 ? "minecraft:gravel" : "minecraft:sand";
            soil = surface;
        } else if (cone != null && cone.crater() && cone.lake() == Integer.MIN_VALUE && !cone.cold()) {
            // A live crater is hot rock, snow line or not.
            surface = "minecraft:basalt";
            soil = "minecraft:tuff";
        } else if (!belted && top >= snowLine || biome.value().coldEnoughToSnow(new BlockPos(x, top + 1, z))) {
            surface = !Double.isNaN(tan) ? snowOrRock(x, z, tan, top) : slope > BARE_SLOPE * 1.5 ? bareRock(x, z, top) : "minecraft:snow_block";
        } else if (slope > BARE_SLOPE && slope > bareSlope(greener, x, z, top) || belt.equals("alpine_scree")) {
            String face = Double.isNaN(tan) ? null : faceOr(x, z, tan, null);
            surface = face != null ? face : bareRock(x, z, top);
            soil = "minecraft:stone";
        } else if (craterFace != null) {
            surface = craterFace;
            soil = "minecraft:tuff";
        } else if (cone != null && cone.face() != null && cone.lake() == Integer.MIN_VALUE) {
            // A lost flank's debris (SECTOR_COLLAPSE), as the chunks lay it.
            surface = cone.face();
            soil = "minecraft:tuff";
        } else if (cone != null && cone.bare()) {
            // A volcano's bare ground: its crater, young lava and fresh ash, where nothing grows yet.
            surface = cone.crater() ? "minecraft:basalt" : "fts_geology:volcanic_black_sand";
            soil = "minecraft:tuff";
        } else if (biome.is(BiomeTags.IS_BEACH) || biome.is(Tags.Biomes.IS_DESERT) || biome.is(Tags.Biomes.IS_SANDY)) {
            surface = biome.is(BiomeTags.IS_BADLANDS) ? "minecraft:red_sand" : "minecraft:sand";
            soil = biome.is(BiomeTags.IS_BADLANDS) ? "minecraft:terracotta" : "minecraft:sandstone";
        } else if (biome.is(BiomeTags.IS_BADLANDS)) {
            surface = "minecraft:terracotta";
            soil = "minecraft:terracotta";
        } else if (biome.is(Biomes.MANGROVE_SWAMP)) {
            // Mud under a close canopy, as the chunks build it: drawn as bare grass, the far mangroves were a flat
            // olive field (the swamp's own grass colour) beside the real ones' dark trees.
            surface = "minecraft:mud";
            soil = "minecraft:mud";
            cover = belt.isEmpty() ? canopy(biome, x, z) : beltCanopy(belt, x, z);
        } else {
            surface = "minecraft:grass_block";
            cover = belt.isEmpty() ? canopy(biome, x, z) : beltCanopy(belt, x, z);
        }
        t.ground[k] = (float) ground;
        t.water[k] = wet ? water : Float.NaN;
        t.biome[k] = t.biomeIndex(biome.unwrapKey().map(r -> r.location().toString()).orElse("minecraft:plains"));
        t.surface[k] = t.block(surface);
        t.soil[k] = t.block(soil);
        t.cover[k] = cover == null ? -1 : t.block(cover);
        t.liquid[k] = t.block("minecraft:water");
    }

    /**
     * How steep the ground must be to show bare rock: in worlds made since GREENER_GROUND, steeper where the climate is
     * wet and the ground under the tree line, as the ground's own cliff rule has it.
     */
    private double bareSlope(boolean greener, int x, int z, int top) {
        if (!greener) return BARE_SLOPE;
        var climate = com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(sampler, x, z);
        return BARE_SLOPE * com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.steepRise(climate, x, z, top) / 3.0;
    }

    /** The leaves over a column of a mountain's forest belts (see AltitudeBelts), or null; none in any other of ours. */
    private static String beltCanopy(String belt, int x, int z) {
        double cover;
        String leaves;
        switch (belt) {
            case "montane_forest" -> {
                cover = 0.7;
                leaves = SeedHash.rand01(SeedHash.hash(0L, x >> 2, z >> 2, 0xB17L)) < 0.3 ? "minecraft:spruce_leaves" : "minecraft:oak_leaves";
            }
            case "subalpine_forest" -> {
                cover = 0.6;
                leaves = "minecraft:spruce_leaves";
            }
            case "treeline" -> {
                cover = 0.15;
                leaves = "minecraft:spruce_leaves";
            }
            default -> {
                return null;
            }
        }
        return SeedHash.rand01(SeedHash.hash(0L, x >> 2, z >> 2, 0xD1ADL)) < cover ? leaves : null;
    }

    /** The leaves over a column of forest, or null where the trees stand too thin to close over it. */
    private static String canopy(Holder<Biome> biome, int x, int z) {
        double cover;
        String leaves;
        if (biome.is(Biomes.MANGROVE_SWAMP)) {
            cover = 0.7;
            leaves = "minecraft:mangrove_leaves";
        } else if (biome.is(Tags.Biomes.IS_SWAMP)) {
            cover = 0.25;
            leaves = "minecraft:oak_leaves";
        } else if (biome.is(BiomeTags.IS_JUNGLE)) {
            cover = 0.9;
            leaves = "minecraft:jungle_leaves";
        } else if (biome.is(BiomeTags.IS_TAIGA)) {
            cover = 0.65;
            leaves = "minecraft:spruce_leaves";
        } else if (biome.is(BiomeTags.IS_FOREST)) {
            cover = 0.75;
            leaves = "minecraft:oak_leaves";
        } else if (biome.is(BiomeTags.IS_SAVANNA)) {
            cover = 0.15;
            leaves = "minecraft:acacia_leaves";
        } else {
            return null;
        }
        return SeedHash.rand01(SeedHash.hash(0L, x >> 2, z >> 2, 0xD1ADL)) < cover ? leaves : null;
    }

    private int clamp(int y) {
        return Math.max(minY + 1, Math.min(maxY - 1, y));
    }

    public static String summary() {
        return String.format(java.util.Locale.ROOT, "terrain map: %d tiles worked out (%.1f ms each), %d read from disk",
                COMPUTED.sum(), COMPUTED.sum() == 0 ? 0.0 : NANOS.sum() / 1.0e6 / COMPUTED.sum(), READ.sum());
    }
}
