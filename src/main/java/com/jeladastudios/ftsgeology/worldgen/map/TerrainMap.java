// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
    /**
     * From what value of the game's surface noise the scree belt is bare rock, as the mod's noise settings lay it (their
     * {@code alpine_scree} rule); under it the gentle ground keeps its grass.
     */
    private static final double SCREE_BARE = -0.25;
    /** From what value of the surface noise a dry rift's floor is bare, and of the second one its bare ground is basalt, not gravel. */
    private static final double RIFT_BARE = 0.1, RIFT_BASALT = 0.2;
    /** How far past or inside a river's bed edge a sample's distance is kept, in blocks: further, it is all the same. */
    private static final double EDGE_REACH = 64.0;
    private final ServerLevel level;
    private final BiomeSource biomes;
    private final Climate.Sampler sampler;
    /** The game's surface noise, as the surface rules read it: at the column, its height left out. */
    private final net.minecraft.world.level.levelgen.synth.NormalNoise surfaceNoise;
    /** The second of the game's surface noises, which parts the basalt from the gravel on a rift's floor. */
    private final net.minecraft.world.level.levelgen.synth.NormalNoise secondNoise;
    /** The noise the game shifts the badlands' clay bands by, and the pile of them, bottom to top ({@link ClayBands}). */
    private final net.minecraft.world.level.levelgen.synth.NormalNoise bandNoise;
    private volatile String[] bandPile;
    private final int minY, maxY, sea;
    private final MapStore store;
    private final ConcurrentHashMap<Long, CompletableFuture<MapTile>> pending = new ConcurrentHashMap<>();
    private final LinkedHashMap<Long, MapTile> recent = new LinkedHashMap<>(KEPT * 2, 0.75f, true);

    private TerrainMap(ServerLevel level) {
        this.level = level;
        this.biomes = level.getChunkSource().getGenerator().getBiomeSource();
        this.sampler = level.getChunkSource().randomState().sampler();
        this.bandNoise = level.getChunkSource().randomState().getOrCreateNoise(net.minecraft.world.level.levelgen.Noises.CLAY_BANDS_OFFSET);
        this.surfaceNoise = level.getChunkSource().randomState().getOrCreateNoise(net.minecraft.world.level.levelgen.Noises.SURFACE);
        this.secondNoise = level.getChunkSource().randomState().getOrCreateNoise(net.minecraft.world.level.levelgen.Noises.SURFACE_SECONDARY);
        this.minY = level.getMinBuildHeight();
        this.maxY = level.getMaxBuildHeight();
        this.sea = level.getSeaLevel();
        Path root = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT));
        this.store = new MapStore(MapStore.folder(root.resolve("fts_geology").resolve("map"), WorldgenRevision.revision(), inputs()));
    }

    /** What a tile is worked out from besides the seed and the revision: the settings it asks, and the biomes there are. */
    private String inputs() {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (var b : biomes.possibleBiomes()) ids.add(b.unwrapKey().map(k -> k.location().toString()).orElse("?"));
        java.util.Collections.sort(ids);
        return "rivers=" + com.jeladastudios.ftsgeology.config.GeyserConfig.RIVERS.get()
                + " lithology=" + com.jeladastudios.ftsgeology.config.GeyserConfig.LITHOLOGY.get()
                + " volcanoes=" + com.jeladastudios.ftsgeology.config.GeyserConfig.LARGE_VOLCANOES.get()
                + "," + com.jeladastudios.ftsgeology.config.GeyserConfig.LARGE_VOLCANO_CHANCE.get()
                + "," + com.jeladastudios.ftsgeology.config.GeyserConfig.OCEAN_VOLCANOES.get()
                + " steep=" + com.jeladastudios.ftsgeology.config.GeyserConfig.STEEP_RISE.get()
                + "," + com.jeladastudios.ftsgeology.config.GeyserConfig.HUMID_STEEP_RISE.get()
                + (com.jeladastudios.ftsgeology.worldgen.tree.ForestEdge.trees() ? "" : " edge=scrub")
                + " biomes=" + String.join(",", ids);
    }

    /** The map of a level; only the mod's own levels have one worth asking. */
    public static TerrainMap of(ServerLevel level) {
        // Of this very level: one asked for by a worker still busy with a closed world is not the next world's.
        return MAPS.compute(level.dimension(), (k, m) -> m != null && m.level == level ? m : new TerrainMap(level));
    }

    /** Set once the server has stopped: the ground is about to be taken away, and nothing worked out from here on is kept. */
    private volatile boolean closed;

    /** Before the ground and the rivers are cleared (TerrainContext), so no tile is worked out half with and half without them. */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        for (TerrainMap m : MAPS.values()) {
            m.closed = true;
            m.store.close();
        }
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
            standing();
            MapTile t = store.read(tx, tz);
            if (t != null) {
                READ.increment();
                DhGenerationStats.add(Metric.DISK, 1);
            } else {
                long t0 = System.nanoTime();
                long measured = DhGenerationStats.start();
                t = compute(tx, tz);
                // Distant Horizons does not wait for its workers as a world closes: a tile whose ground went from under
                // it came out as deep sea, or land without its rivers, and was read back as true ever after.
                standing();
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
        } catch (RuntimeException | Error e) {
            // An Error too (a full heap, another mod's biome code): the threads waiting for this tile waited for ever.
            mine.completeExceptionally(e);
            throw e;
        } finally {
            pending.remove(key);
        }
    }

    /** Throws where the world this map is of has closed, or its ground is not there. */
    private void standing() {
        if (closed || !RawGround.ready()) throw new IllegalStateException("the world of this terrain map is closed");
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
                double h = RawGround.heightAt(x0 + i * step, z0 + j * step);
                // A desert's dunes, as the chunks lay them over the finished ground (DESERT_DUNES).
                g[(i + 1) * m + j + 1] = h + com.jeladastudios.ftsgeology.worldgen.relief.Dunes.over(x0 + i * step, z0 + j * step, h);
            }
        }
        boolean belted = WorldgenRevision.has(WorldgenRevision.CLIMATE_BELTS);
        boolean greener = WorldgenRevision.has(WorldgenRevision.GREENER_GROUND);
        boolean far = WorldgenRevision.has(WorldgenRevision.FAR_VIEW);
        int snowLine = SnowCover.line();
        // Whether any of a geothermal basin's floor may lie on the tile.
        boolean basin = com.jeladastudios.ftsgeology.worldgen.GeothermalBasin.mapNear(x0, z0, x0 + MapTile.SIZE, z0 + MapTile.SIZE);
        com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone[] cones = null;
        java.util.List<com.jeladastudios.ftsgeology.volcano.VolcanoField.Site> sites = java.util.List.of();
        if (far) {
            sites = com.jeladastudios.ftsgeology.volcano.VolcanoField.skirtsInBox(level, x0 - step, z0 - step, x0 + n * step, z0 + n * step);
            cones = cones(sites, g, x0, z0, m, step);
        }
        com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.MapColumn[] necks = necks(g, x0, z0, m, step);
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
                // The steepest rise along either axis over two blocks, as the chunks' cliff rule reads it on their rougher ground.
                double rise = LodSlope.ROUGH * LodSlope.rise(g[(i + 2) * m + j + 1] - g[i * m + j + 1], g[(i + 1) * m + j + 2] - g[(i + 1) * m + j], step);
                var cone = cones == null ? null : cones[c];
                var neck = necks == null ? null : necks[c];
                column(t, MapTile.index(i, j), x, z, ground, slope, rise, belted, greener, snowLine, tan, cone, neck, basin, sites);
                t.raised[MapTile.index(i, j)] = neck != null && neck.neck() ? MapTile.ROCK
                        : neck == null && cone != null && !Double.isNaN(cone.level()) ? MapTile.FLANK
                        : neck != null || cone != null ? MapTile.RAISED : 0;
            }
        }
        // The big trees (BIG_TREES), each where the chunks lay it and as high, over the forest's own canopy.
        com.jeladastudios.ftsgeology.worldgen.tree.BigTrees.crowns(level, x0, z0, n, step, new com.jeladastudios.ftsgeology.worldgen.tree.BigTrees.Crowns() {
            @Override
            public void crown(int i, int j, int from, int to, com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species species) {
                put(i, j, from, to, species, (short) 0);
            }

            @Override
            public void cone(int i, int j, int from, int to, com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species species, int ox, int oz, double reach) {
                put(i, j, from, to, species, MapTile.cone(ox, oz, reach));
            }

            private void put(int i, int j, int from, int to, com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species species, short cone) {
                int k = MapTile.index(i, j), ground = (int) Math.floor(t.ground[k]);
                if (!Float.isNaN(t.water[k]) || to <= ground + 2) return;
                // Of two crowns over one sample the higher there, a cone's by its height over the sample: by its tip's, or by
                // whose stem is nearer, the lowest boughs of a small larch cut a notch into a taller neighbour's crown.
                if (t.crownTo[k] != 0) {
                    int was = MapTile.coneTop(t.crownCone[k], t.crownFrom[k], t.crownTo[k], step / 2.0), now = MapTile.coneTop(cone, Math.max(from, ground + 2), to, step / 2.0);
                    if (was > now || was == now && (cone == 0 || t.crownCone[k] == 0 || off(t.crownCone[k]) <= off(cone))) return;
                }
                t.crownFrom[k] = (short) Math.max(from, ground + 2);
                t.crownTo[k] = (short) to;
                t.crownCone[k] = cone;
                t.cover[k] = t.block(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                        com.jeladastudios.ftsgeology.worldgen.tree.TreeBlocks.leaves(species)).toString());
            }

            private int off(short cone) {
                int ox = (cone >> 10 & 31) - 16, oz = (cone >> 5 & 31) - 16;
                return ox * ox + oz * oz;
            }
        });
        edgeTrees(t, x0, z0, n, step);
        return t;
    }

    /**
     * The large volcanoes' cones and aprons over a tile's samples and the ring round it (FAR_VIEW), the ground in
     * {@code g} raised to each cone's profile and cut down to its crater, and raised by its apron past the foot; null
     * where neither reaches the tile. The map had none: the far view showed flat country where a cone stood, and where
     * the chunks were made it rose out of it as a wall.
     */
    private com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone[] cones(
            java.util.List<com.jeladastudios.ftsgeology.volcano.VolcanoField.Site> sites, double[] g, int x0, int z0, int m, int step) {
        int n = m - 2;
        if (sites.isEmpty()) return null;
        var out = new com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone[m * m];
        boolean any = false;
        for (int i = -1; i <= n; i++) {
            for (int j = -1; j <= n; j++) {
                int k = (i + 1) * m + j + 1;
                // A cone where one stands, else the highest of the aprons round it.
                com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone best = null;
                for (var s : sites) {
                    var cone = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapCone(level, s, x0 + i * step, z0 + j * step, g[k]);
                    if (cone == null) continue;
                    if (!cone.apron()) {
                        best = cone;
                        break;
                    }
                    if (best == null || cone.top() > best.top()) best = cone;
                }
                if (best == null) continue;
                // An apron laid on the ground keeps the ground's own fraction (OWNER_420), as the half steps on it are laid by.
                if (best.apron() && Double.isNaN(best.level()) && best.face() == null && best.top() > Math.floor(g[k]) && WorldgenRevision.has(WorldgenRevision.OWNER_420)) {
                    best = best.at(best.top() + g[k] - Math.floor(g[k]));
                }
                // A thin skirt raises the ground by less than a block (VOLCANO_SKIRTS): its height counts all the same.
                if (best.crater() || best.top() + 0.5 > g[k] || best.apron() && best.level() > g[k]) g[k] = Double.isNaN(best.level()) ? best.top() + 0.5 : best.level();
                out[k] = best;
                any = true;
            }
        }
        return any ? out : null;
    }

    /**
     * The volcanic necks and their talus over a tile's samples and the ring round it (DIKES), the ground in {@code g}
     * raised to them; null where none reaches the tile. No neck stands near a large volcano, so none meets a cone.
     */
    private static com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.MapColumn[] necks(double[] g, int x0, int z0, int m, int step) {
        int n = m - 2;
        var sites = com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.inBox(x0 - step, z0 - step, x0 + n * step, z0 + n * step);
        if (sites.isEmpty()) return null;
        long seed = com.jeladastudios.ftsgeology.worldgen.relief.Relief.seed();
        var out = new com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.MapColumn[m * m];
        boolean any = false;
        for (int k = 0; k < m * m; k++) {
            int x = x0 + (k / m - 1) * step, z = z0 + (k % m - 1) * step;
            com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.MapColumn best = null;
            for (var s : sites) {
                var c = com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.mapColumn(s, seed, x, z, g[k]);
                if (c != null && (best == null || c.rise() > best.rise())) best = c;
            }
            if (best == null) continue;
            g[k] += best.rise();
            out[k] = best;
            any = true;
        }
        return any ? out : null;
    }

    /**
     * The snow line's surface on a slope (FAR_VIEW) as the snow lies there (SteepSnow): whole on gentle ground, in
     * streaks from thirty-five degrees and none over fifty-two, where the rock shows; a named mountain's face in its own.
     * Which spots of a face show rock is the chunks' own noise ({@link com.jeladastudios.ftsgeology.worldgen.SteepSnow#patch}):
     * a die thrown for every square of eight blocks drew the snow on a face in squares (round 391).
     */
    private String snowOrRock(int x, int z, double tan, int top) {
        double bare = tan >= STEEP_BARE ? 1.0 : tan <= STEEP_PATCHY ? 0.0 : (tan - STEEP_PATCHY) / (STEEP_BARE - STEEP_PATCHY);
        if (bare <= 0.0 || com.jeladastudios.ftsgeology.worldgen.SteepSnow.patch(x, z) >= bare) return "minecraft:snow_block";
        String face = faceOr(x, z, tan, null);
        return face != null ? face : bareRock(x, z, top);
    }

    /**
     * What lies under the surface where it snows, seen in the sides of a slope's steps: rock under bare rock and in the
     * scree belt, more snow in the snowfields and on the named mountains, and earth only where grass grows under the
     * snow. Drawn as earth everywhere, every white range was striped brown from far off (round 418).
     */
    static String underSnow(String belt, String surface) {
        if (!surface.equals("minecraft:snow_block") || belt.equals("alpine_scree")) return "minecraft:stone";
        return belt.equals("snowfield") || belt.equals("everest") || belt.equals("k2") || belt.equals("matterhorn")
                ? "minecraft:snow_block" : "minecraft:dirt";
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

    /**
     * What a steep sample's surface shows where no named mountain's face does: in the relief world with its rocks (see
     * {@link #bareRock}) the face or the scree at its foot, as the cliff rule lays them (LithologyRule.steepSurface);
     * elsewhere the bare rock as before.
     */
    private String steepSurface(boolean greener, int x, int z, int top) {
        if (!WorldgenRevision.has(WorldgenRevision.BELT_ROCKS) || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || !com.jeladastudios.ftsgeology.config.GeyserConfig.LITHOLOGY.get()) {
            return bareRock(x, z, top);
        }
        var climate = greener ? com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(sampler, x, z) : null;
        net.minecraft.world.level.block.state.BlockState s =
                com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.steepSurface(x, z, top, climate);
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }

    /** A named mountain's own rock at a face, or {@code otherwise}. */
    private static String faceOr(int x, int z, double tan, String otherwise) {
        net.minecraft.world.level.block.state.BlockState face = com.jeladastudios.ftsgeology.worldgen.LandmarkFaces.mapRock(x, z, tan);
        return face == null ? otherwise : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(face.getBlock()).toString();
    }

    /** One sample: the ground, any water over it, the biome and the blocks its surface shows. */
    private void column(MapTile t, int k, int x, int z, double ground, double slope, double rise, boolean belted, boolean greener, int snowLine,
                        double tan, com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.MapCone cone,
                        com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.MapColumn neck, boolean basin,
                        java.util.List<com.jeladastudios.ftsgeology.volcano.VolcanoField.Site> sites) {
        int top = clamp((int) Math.floor(ground));
        float water = Float.NaN;
        if (top < sea - 1) water = sea;
        // Whether the water over the sample is still -- the sea, a lake -- and so freezes over where it snows.
        boolean still = !Float.isNaN(water);
        // A dead crater holds a lake.
        if (cone != null && cone.lake() != Integer.MIN_VALUE && cone.lake() > top) {
            water = cone.lake() + 1;
            still = false;
        }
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
        // A river's bed and banks are the river's, never a cliff, as the chunks' cliff rule has it.
        boolean riverside = false;
        // By a river, how far past its bed, the bed and the water's top at the sample, for the water's edge between samples.
        float riverEdge = Float.NaN, riverBed = Float.NaN, riverWater = Float.NaN, riverMiddle = Float.NaN;
        // What a dry bar, islet or stone in a river's channel is laid with (LOOSE_RIVERS).
        String strand = null;
        if ((cone == null || cone.apron()) && RiverNetwork.ready()) {
            RiverNetwork.At a = RiverNetwork.at(x, z);
            riverside = a.within(LodSlope.RIVER_BANK * com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params().horizontal())
                    || RiverNetwork.oxbowBank(x, z);
            boolean river = a.distance() != Double.MAX_VALUE && !a.sunk() && !a.lake();
            if (river && Float.isNaN(water)) {
                riverEdge = (float) Math.max(-EDGE_REACH, Math.min(EDGE_REACH, a.distance() - a.halfWidth()));
                riverBed = (float) a.bed();
                riverWater = (float) a.water();
                if (Math.abs(a.offMiddle()) - a.halfWidth() < EDGE_REACH && !a.dryTop()) riverMiddle = (float) a.offMiddle();
                // A dry top standing in the channel is as far past the bed's edge as the channel's side is where it stands
                // as high: read between samples, the water ends at it as at a bank.
                if (a.dryTop()) riverEdge = (float) Math.min(EDGE_REACH, Math.max(0.0, a.floor() - a.bed()) / LodRiver.WALL);
            }
            // A river holds its water out to where its channel's floor climbs to the water's top, as its water fill lays
            // it (RiverWater), past the flat bed: drawn to the bed's edge alone, every river was a block or two narrower far
            // off than close to (round 333).
            boolean holds = river && LodRiver.holds(a.floor(), a.water());
            double held;
            if (a.distance() != Double.MAX_VALUE && !a.sunk() && (a.lake() || a.inChannel() && !a.dryTop() || holds)) {
                int w = (int) Math.floor(a.water()) + 1;
                // A river's floor is the one its chunks have, sloping up to its banks and into its lakes (MEETING_BEDS).
                boolean flat = a.lake() || a.inChannel() && !RiverNetwork.bedsMeet();
                int bed = clamp((int) Math.floor(Math.min(flat ? a.bed() : a.floor(), a.water() - 1.0)));
                // A lake's shore shelves (LAKE_SHELVES): the floor drawn far off is the shelf, as the chunks have it.
                boolean shelved = a.lake() && !Double.isNaN(a.shelf());
                if (shelved) bed = Math.max(bed, (int) a.shelf());
                if (w > bed + 1 && w > sea) {
                    top = shelved && top < w - 1 ? Math.max(Math.min(top, bed), (int) a.shelf()) : Math.min(top, bed);
                    ground = shelved && ground < top ? top + 0.5 : Math.min(ground, top + 0.5);
                    water = w;
                    still = a.lake();
                }
            } else if (cone == null && a.dryTop()) {
                // A bar, an islet or a stone standing out of the river (LOOSE_RIVERS), as the chunks lay it.
                ground = Math.min(ground, a.floor());
                top = clamp((int) Math.floor(ground));
                strand = strandOf(x, z, top, sea, a);
            } else if (cone == null && !Double.isNaN(held = RiverNetwork.shoreBankAt(x, z, ground))) {
                // The land outside a lake's shore goes on level with its water and falls gently (HELD_SHORES), as the chunks
                // lay it; a river's channel through it is cut down to its own floor.
                ground = Math.max(ground, Math.min(held, Math.max(ground, RiverNetwork.floorAt(x, z))));
                top = clamp((int) Math.floor(ground));
            } else if (cone == null && a.bank() != null) {
                // A river's dry bank lies back to the valley floor (RIVER_BANKS), drawn far off as the chunks lay it.
                // (A neck's outer talus lies on the bank as it is laid back.)
                double talus = neck == null ? 0.0 : neck.rise();
                double laid = RiverNetwork.bankAt(x, z, ground - talus) + talus;
                if (laid < ground) {
                    ground = laid;
                    top = clamp((int) Math.floor(ground));
                }
                if (a.strand()) strand = strandOf(x, z, top, sea, a);
            } else if (cone == null) {
                // The bank and the silted ends of a bend the river has left (OXBOWS), as the chunks lay them.
                double laid = RiverNetwork.oxbowGround(x, z, ground);
                if (laid < ground) {
                    ground = laid;
                    top = clamp((int) Math.floor(ground));
                }
            }
        }
        Holder<Biome> biome = biomes.getNoiseBiome(x >> 2, Math.max(top, sea) >> 2, z >> 2, sampler);
        // A large volcano paints its own biomes over its mountain, which the biome source does not know: the belts by the
        // cone's height, not the country's under it.
        if (!sites.isEmpty() && Float.isNaN(water)) biome = onVolcano(sites, biome, x, z, top);
        String belt = biome.unwrapKey().filter(r -> r.location().getNamespace().equals(GeysersMod.MODID))
                .map(r -> r.location().getPath()).orElse("");
        boolean wet = !Float.isNaN(water) && water > top + 1;
        // A neck's own basalt, or the loose rock of its talus (DIKES).
        String neckFace = neck == null || neck.face() == null ? null
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(neck.face().getBlock()).toString();
        // The country's own surface -- its cliffs, its scree, a rift's floor -- lies buried under a mountain, which wears its own.
        boolean buried = cone != null && !cone.apron();
        String surface, soil = "minecraft:dirt", cover = null, rift;
        if (frozen) {
            surface = cone.face();
            soil = "minecraft:ice";
        } else if (wet) {
            surface = craterFace != null ? craterFace : water - top > 6 ? "minecraft:gravel" : "minecraft:sand";
            soil = surface;
        } else if (cone != null && cone.crater() && cone.lake() == Integer.MIN_VALUE && !cone.cold()) {
            // A live crater is hot rock, snow line or not, with its lake where the chunks have it (VOLC_FIELDS).
            surface = cone.face() != null ? cone.face() : "minecraft:basalt";
            soil = "minecraft:tuff";
        } else if (!belted && top >= snowLine || biome.value().coldEnoughToSnow(new BlockPos(x, top + 1, z)) && !thawed(belt, x, z, top)) {
            // The game's own snow lies on a volcano's cone however steep it is: only the ranges' faces shed theirs.
            boolean flank = cone != null && !cone.apron() && !cone.crater();
            surface = flank ? "minecraft:snow_block" : !Double.isNaN(tan) ? snowOrRock(x, z, tan, top)
                    : slope > BARE_SLOPE * 1.5 ? bareRock(x, z, top) : "minecraft:snow_block";
            // The trees stand in the snow: a snowy taiga, a grove, a cold forest high up keep their canopy. Drawn as an open
            // white field, the far spruce forests of cold country were missing beside the real ones (round 333).
            if (neckFace != null) {
                if (!surface.equals("minecraft:snow_block")) surface = neckFace;
                soil = neckFace;
            } else {
                soil = flank || cone != null && cone.bare() ? "minecraft:basalt" : underSnow(belt, surface);
                if (surface.equals("minecraft:snow_block")) cover = belt.isEmpty() ? canopy(biome, x, z) : beltCanopy(belt, x, z);
            }
        } else if (neckFace != null) {
            surface = neckFace;
            soil = neckFace;
        } else if (strand != null) {
            surface = strand;
            soil = strand;
        } else if (!buried && (rift = riftRock(x, z, top)) != null) {
            surface = rift;
            soil = rift;
        } else if (!riverside && neck == null && !buried && steep(greener, x, z, top, slope, rise)
                && !(com.jeladastudios.ftsgeology.worldgen.relief.Dunes.over(x, z, top) > 0.5)) {
            // Nor is a dune's slip face, which is sand however steep (ReliefChunkGenerator#sand).
            String face = Double.isNaN(tan) ? null : faceOr(x, z, tan, null);
            surface = face != null ? face : steepSurface(greener, x, z, top);
            // Scree is gravel all through; grown over, it has earth under its grass and stones.
            soil = surface.equals("minecraft:gravel") ? surface : surface.equals("minecraft:grass_block")
                    || surface.equals("minecraft:coarse_dirt") || surface.equals("minecraft:mossy_cobblestone")
                    ? "minecraft:dirt" : "minecraft:stone";
        } else if (belt.equals("alpine_scree") && !riverside && !buried && surfaceNoise.getValue(x, 0.0, z) >= SCREE_BARE) {
            // The scree belt is bare rock only where the surface noise says so (the relief world's surface rule); elsewhere
            // it keeps the grass of the gentle ground under it. Drawn all rock, its green patches were grey far off.
            surface = bareRock(x, z, top);
            soil = "minecraft:stone";
        } else if (craterFace != null) {
            surface = craterFace;
            soil = "minecraft:tuff";
        } else if (cone != null && cone.face() != null && cone.lake() == Integer.MIN_VALUE) {
            // A lost flank's debris (SECTOR_COLLAPSE), as the chunks lay it.
            surface = cone.face();
            soil = WorldgenRevision.has(WorldgenRevision.VOLCANO_SKIRTS)
                    ? com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapSoil(surface) : "minecraft:tuff";
            // The country's wood grows on on its earth, as on any other ground.
            if (soil.equals("minecraft:dirt")) cover = belt.isEmpty() ? canopy(biome, x, z) : beltCanopy(belt, x, z);
        } else if (cone != null && cone.bare()) {
            // A volcano's bare ground: its crater, young lava and fresh ash, where nothing grows yet.
            surface = cone.crater() ? "minecraft:basalt" : "fts_geology:volcanic_black_sand";
            soil = "minecraft:tuff";
        } else if (belt.equals("rift_valley") && !buried && (rift = riftFloor(greener, x, z)) != null) {
            surface = rift;
            soil = rift;
        } else if (com.jeladastudios.ftsgeology.worldgen.relief.SaltPans.shown(biome, biomes, sampler, x, top, z)) {
            // A closed basin's salt, as the chunks lay it (DRY_SALT): left out, the pans were sand far off and turned white
            // as their chunks came.
            surface = "fts_geology:salt_crust";
            soil = "minecraft:sandstone";
        } else if (biome.is(Biomes.WOODED_BADLANDS) && top >= WOODED_FROM) {
            // The badlands' woods stand on coarse earth and grass, not on red sand (the game's own rule).
            double n = Math.abs(surfaceNoise.getValue(x, 0.0, z));
            surface = n <= 0.1818 || n >= 0.5454 && n <= 0.909 ? "minecraft:coarse_dirt" : "minecraft:grass_block";
            soil = "minecraft:dirt";
            cover = belt.isEmpty() ? canopy(biome, x, z) : beltCanopy(belt, x, z);
        } else if (biome.is(BiomeTags.IS_BEACH) || biome.is(Tags.Biomes.IS_DESERT) || biome.is(Tags.Biomes.IS_SANDY)) {
            // A wide beach's shingle by the water, as the chunks lay it (WIDE_BEACHES).
            surface = biome.is(BiomeTags.IS_BADLANDS) ? clay(biome, x, top, z, "minecraft:red_sand")
                    : biome.is(BiomeTags.IS_BEACH) && com.jeladastudios.ftsgeology.worldgen.relief.Beaches.on()
                    && com.jeladastudios.ftsgeology.worldgen.relief.Beaches.shingle(x, z, ground) ? "minecraft:gravel" : "minecraft:sand";
            soil = biome.is(BiomeTags.IS_BADLANDS) ? "minecraft:terracotta" : "minecraft:sandstone";
        } else if (biome.is(BiomeTags.IS_BADLANDS)) {
            surface = clay(biome, x, top, z, "minecraft:terracotta");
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
        // The litter and moss of a forest's floor (FOREST_FLOOR), seen between the crowns.
        if (surface.equals("minecraft:grass_block") && (cone == null || !cone.bare())) {
            net.minecraft.world.level.block.Block floor =
                    com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.mapFloor(level, biome, x, z, 2.0 * slope);
            if (floor != null) surface = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(floor).toString();
        }
        // A geothermal basin's floor over whatever lay there, as the chunks paint it last, and no living tree on it: drawn
        // as the country round it, the white ground was green forest far off (round 423). The hot ground lies open in snowy
        // country too: left under the snow there, it kept the trees of the wood round it.
        if (basin && !wet && neckFace == null && (cone == null || cone.apron()) && top > sea && !lava(surface)) {
            net.minecraft.world.level.block.Block floor =
                    com.jeladastudios.ftsgeology.worldgen.GeothermalBasin.mapFloor(level, x, z, 2.0 * slope);
            if (floor != null) {
                surface = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(floor).toString();
                cover = null;
            }
        }
        t.ground[k] = (float) ground;
        t.water[k] = wet ? water : Float.NaN;
        // A big dead crater is painted with its lake's own biome on the chunk (VolcanoGround), which the biome source does not
        // know: the far lake was the country's blue and turned teal as its chunks came. The name only; what shows is chosen above.
        Holder<Biome> painted = cone == null || cone.painted() == null ? null : craterBiome(cone.painted());
        t.biome[k] = t.biomeIndex((painted != null ? painted : biome).unwrapKey().map(r -> r.location().toString()).orElse("minecraft:plains"));
        if (surface.equals(ClayBands.NAME)) t.banded(k, ClayBands.shift(bandNoise.getValue(x, 0.0, z)), bandPile(x, z));
        else t.surface[k] = t.block(surface);
        t.soil[k] = t.block(soil);
        t.cover[k] = cover == null ? -1 : t.block(cover);
        // Still water where it snows freezes over: the sea as the game freezes it, a lake as the river water lays its
        // ice (RiverWater); a river keeps running. Drawn open, the frozen lakes and seas of cold country were blue far
        // off and white close to (round 333). A crater's lake keeps its own rule (CRATER_LAKES, above).
        boolean iced = wet && still && com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.iced(biome, new BlockPos(x, (int) water - 1, z));
        t.liquid[k] = t.block(iced ? LodColumn.ICE : LodColumn.WATER);
        t.riverEdge[k] = riverEdge;
        t.riverBed[k] = riverBed;
        t.riverWater[k] = riverWater;
        t.riverMiddle[k] = riverMiddle;
    }

    /** The highest top block, in y, the badlands' red sand lies on (the relief world's surface rule): above it their clay is bare. */
    private static final int RED_SAND_TOP = 74;

    /**
     * What the badlands show at a top block of {@code y}: over their red sand the banded clay, whose colour each column's own
     * height gives ({@link ClayBands}), with the game's plain patches in it; {@code low} under that, in the wooded badlands and in every world but the relief one. Drawn as red
     * sand to their tops, they stood off the volcanoes' skirts far off and turned to clay as their chunks came.
     */
    private String clay(Holder<Biome> biome, int x, int y, int z, String low) {
        if (y <= RED_SAND_TOP || biome.is(Biomes.WOODED_BADLANDS)
                || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return low;
        if (y >= ORANGE_FROM) return "minecraft:orange_terracotta";
        double n = Math.abs(surfaceNoise.getValue(x, 0.0, z));
        return n <= 0.1818 || n >= 0.5454 && n <= 0.909 ? "minecraft:terracotta" : ClayBands.NAME;
    }

    /** From what height the badlands' top is plain orange clay (the relief world's surface rule). */
    private static final int ORANGE_FROM = 256;

    /** From what height the wooded badlands have earth and trees over their clay: the game's 97, and twice the usual depth of its surface. */
    private static final int WOODED_FROM = 103;

    /** The world's pile of clay bands, bottom to top, read off the game's own at one column. */
    private String[] bandPile(int x, int z) {
        String[] pile = bandPile;
        if (pile != null) return pile;
        pile = new String[ClayBands.COUNT];
        int shift = ClayBands.shift(bandNoise.getValue(x, 0.0, z));
        for (int y = 0; y < pile.length; y++) {
            pile[ClayBands.index(y, shift)] = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapBand(level, x, y, z);
        }
        return bandPile = pile;
    }

    /**
     * The rock of a continental rift's crack and of the strip of young basalt along it, as the chunks lay them on the
     * ground (RiftFissureRule, RiftAxisRule); null off both, and in every world but the relief one.
     */
    private static String riftRock(int x, int z, int top) {
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return null;
        if (!com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.tileAt(x, z).rift()) return null;
        net.minecraft.world.level.block.state.BlockState s =
                com.jeladastudios.ftsgeology.worldgen.lithology.RiftFissureRule.shown(x, top, z);
        if (s == null) {
            s = com.jeladastudios.ftsgeology.worldgen.lithology.RiftAxisRule.at(
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(), x, z);
        }
        return s == null ? null : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }

    /** Whether a surface is a volcano's own rock, which the geothermal floor leaves alone (HotspotSigns). */
    private static boolean lava(String surface) {
        return com.jeladastudios.ftsgeology.worldgen.HotspotSigns.volcanic(net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                new net.minecraft.resources.ResourceLocation(surface)).defaultBlockState());
    }

    /**
     * The bare patches on a rift valley's floor as the mod's noise settings lay them (their {@code rift_valley} rule):
     * gravel and basalt where the surface noise is high, since GREENER_GROUND only where the climate is dry; null where the
     * floor keeps its grass. Drawn all green, the floor turned grey and black as its chunks came.
     */
    private String riftFloor(boolean greener, int x, int z) {
        if (surfaceNoise.getValue(x, 0.0, z) < RIFT_BARE) return null;
        if (greener && !com.jeladastudios.ftsgeology.worldgen.lithology.ColumnTestRule.dry(
                com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.warmth(sampler, x, z))) return null;
        return secondNoise.getValue(x, 0.0, z) >= RIFT_BASALT ? "minecraft:basalt" : "minecraft:gravel";
    }

    /**
     * Whether the snow is taken off a volcano's bare ground again, as the chunks take it (SnowCover): its biome is a cold
     * one, and only over the belts' snow line does its snow stay.
     */
    private boolean thawed(String belt, int x, int z, int top) {
        return belt.equals("volcanic_highland") && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && top + 1 < com.jeladastudios.ftsgeology.worldgen.SnowCover.volcanoLine(
                com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(sampler, x, z), x, z, sea);
    }

    /** The biome the first of the volcanoes round a sample to paint it gives it, or {@code own} where none does. */
    private Holder<Biome> onVolcano(java.util.List<com.jeladastudios.ftsgeology.volcano.VolcanoField.Site> sites, Holder<Biome> own,
                                    int x, int z, int top) {
        var source = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.of(biomes);
        if (source == null) return own;
        for (var s : sites) {
            Holder<Biome> painted = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.mapBiome(level, s, source, sampler, x, z, top);
            if (painted != null) return painted;
        }
        return own;
    }

    /** The biome a dead crater is painted with, or null where the world has none. */
    private Holder<Biome> craterBiome(com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.Kind kind) {
        var source = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.of(biomes);
        return source == null ? null : source.craterLake(kind == com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.Kind.FROZEN);
    }

    /**
     * Whether a sample's ground is steep enough to show bare rock, as the chunks' cliff rule judges it (LodSlope): the
     * ground climbing its climate's rise within two blocks along either axis, less over the tree line. Without the rock
     * sequences the chunks have no such rule, and the map's old line holds.
     */
    private boolean steep(boolean greener, int x, int z, int top, double slope, double rise) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.LITHOLOGY.get()) {
            return slope > BARE_SLOPE && slope > bareSlope(greener, x, z, top);
        }
        if (!greener) return LodSlope.bare(rise, LodSlope.STEEP_RISE, 0.0);
        // Most ground is far gentler than any rise that bares it: no need to ask its climate.
        if (rise < LodSlope.least(com.jeladastudios.ftsgeology.config.GeyserConfig.STEEP_RISE.get(),
                com.jeladastudios.ftsgeology.config.GeyserConfig.HUMID_STEEP_RISE.get())) {
            return false;
        }
        var climate = com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(sampler, x, z);
        double need = com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.steepRise(climate, x, z, top);
        double band = LodSlope.SOFT_BAND * com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.green(climate, x, z, top);
        if (WorldgenRevision.has(WorldgenRevision.ALPINE_FACES)) need = LodSlope.need(need, top, climate.treeLine(x, z, sea));
        return LodSlope.bare(rise, need, band);
    }

    /**
     * How steep the ground must be to show bare rock, by the map's old line (worlds without the rock sequences): in
     * worlds made since GREENER_GROUND, steeper where the climate is
     * wet and the ground under the tree line, as the ground's own cliff rule has it.
     */
    private double bareSlope(boolean greener, int x, int z, int top) {
        if (!greener) return BARE_SLOPE;
        var climate = com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(sampler, x, z);
        return BARE_SLOPE * com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.steepRise(climate, x, z, top) / 3.0;
    }

    /**
     * The leaves over a column of a mountain's forest belts (see AltitudeBelts), or null; none in any other of ours. The
     * share under leaves is the chunks' own, counted column by column on ranges and on volcanoes' slopes (lodcmp, block 440).
     */
    private static String beltCanopy(String belt, int x, int z) {
        double cover;
        String leaves;
        switch (belt) {
            case "montane_forest" -> {
                cover = 0.63;
                leaves = SeedHash.rand01(SeedHash.hash(0L, x >> 2, z >> 2, 0xB17L)) < 0.3 ? "minecraft:spruce_leaves" : "minecraft:oak_leaves";
            }
            case "subalpine_forest" -> {
                cover = 0.55;
                leaves = "minecraft:spruce_leaves";
            }
            case "treeline" -> {
                cover = 0.13;
                leaves = "minecraft:spruce_leaves";
            }
            default -> {
                return null;
            }
        }
        return SeedHash.rand01(SeedHash.hash(0L, x >> 2, z >> 2, 0xD1ADL)) < cover ? leaves : null;
    }

    /** The single trees standing out from the forests' edges (LOOSE_BORDERS), each where the chunks grow it. */
    private void edgeTrees(MapTile t, int x0, int z0, int n, int step) {
        int last = (n - 1) * step;
        for (var s : com.jeladastudios.ftsgeology.worldgen.tree.ForestEdge.in(level, x0 - EDGE_CROWN, z0 - EDGE_CROWN,
                x0 + last + EDGE_CROWN, z0 + last + EDGE_CROWN)) {
            if (!s.tree()) continue;
            String leaves = null;
            for (int i = Math.max(0, -Math.floorDiv(x0 + EDGE_CROWN - s.x(), step)); i < n && x0 + i * step <= s.x() + EDGE_CROWN; i++) {
                for (int j = Math.max(0, -Math.floorDiv(z0 + EDGE_CROWN - s.z(), step)); j < n && z0 + j * step <= s.z() + EDGE_CROWN; j++) {
                    int k = MapTile.index(i, j), ground = (int) Math.floor(t.ground[k]);
                    if (!Float.isNaN(t.water[k]) || t.crownTo[k] > ground || s.y() + 5 <= ground + 2) continue;
                    if (leaves == null) {
                        leaves = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                                com.jeladastudios.ftsgeology.worldgen.tree.ForestEdge.leaves(s)).toString();
                    }
                    t.crownFrom[k] = (short) Math.max(s.y() + 2, ground + 2);
                    t.crownTo[k] = (short) (s.y() + 5);
                    t.cover[k] = t.block(leaves);
                }
            }
        }
    }

    /** How far a small tree's crown reaches from its trunk, in blocks. */
    private static final int EDGE_CROWN = 2;

    /**
     * The leaves over a column of forest, or null where the trees stand too thin to close over it. The share under leaves is
     * each wood's own in the chunks, counted column by column over dozens of them (LodCompare): one share for every
     * wood without a line of its own closed the open birch and flower woods and the taiga over far off.
     */
    private static String canopy(Holder<Biome> biome, int x, int z) {
        double cover;
        String leaves;
        if (biome.is(Biomes.MANGROVE_SWAMP)) {
            cover = 0.7;
            leaves = "minecraft:mangrove_leaves";
        } else if (biome.is(Tags.Biomes.IS_SWAMP)) {
            cover = 0.25;
            leaves = "minecraft:oak_leaves";
        } else if (biome.is(Biomes.SPARSE_JUNGLE)) {
            // Tagged a jungle, but its trees stand far apart.
            cover = 0.17;
            leaves = "minecraft:jungle_leaves";
        } else if (biome.is(BiomeTags.IS_JUNGLE)) {
            cover = 0.87;
            leaves = "minecraft:jungle_leaves";
        } else if (biome.is(Biomes.GROVE)) {
            // Tagged a forest, but a grove grows spruce.
            cover = 0.6;
            leaves = "minecraft:spruce_leaves";
        } else if (biome.is(Biomes.WINDSWEPT_FOREST)) {
            // Under no tag of a wood, like the two after it: drawn bare, their trees came only with their chunks.
            cover = 0.26;
            leaves = "minecraft:spruce_leaves";
        } else if (biome.is(Biomes.CHERRY_GROVE)) {
            cover = 0.3;
            leaves = "minecraft:cherry_leaves";
        } else if (biome.is(Biomes.WOODED_BADLANDS)) {
            cover = 0.35;
            leaves = "minecraft:oak_leaves";
        } else if (biome.is(BiomeTags.IS_TAIGA)) {
            cover = biome.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA) ? 0.61 : 0.55;
            leaves = "minecraft:spruce_leaves";
        } else if (biome.is(Biomes.FOREST)) {
            // An open wood in the chunks, just over half of it under leaves: drawn as close as the dark forest it was one
            // green sheet up to the first chunk, where the single trees began at a straight line.
            cover = 0.56;
            leaves = "minecraft:oak_leaves";
        } else if (biome.is(Biomes.FLOWER_FOREST)) {
            cover = 0.41;
            leaves = "minecraft:oak_leaves";
        } else if (biome.is(Biomes.DARK_FOREST)) {
            cover = 0.79;
            leaves = "minecraft:dark_oak_leaves";
        } else if (biome.is(Biomes.BIRCH_FOREST) || biome.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) {
            cover = 0.55;
            leaves = "minecraft:birch_leaves";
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

    /** What the chunks lay on a dry top of a river's channel whose top block is {@code top}; null where it keeps its soil. */
    private static String strandOf(int x, int z, int top, int sea, RiverNetwork.At a) {
        int w = (int) Math.floor(a.water());
        net.minecraft.world.level.block.state.BlockState s = w < sea ? null : com.jeladastudios.ftsgeology.worldgen.RiverWater.strandOf(
                com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(), x, z, top, w, w - sea, a);
        return s == null ? null : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }
}
