// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import com.jeladastudios.ftsgeology.util.ColumnCache;

import java.util.Locale;

/**
 * Recognises ground the world generator already painted as geothermal, such as Terralith's
 * {@code yellowstone} and {@code caldera}, so {@link HotspotMap} can treat it as a live plume and
 * geysers land where the biome says they should.
 *
 * <p>Yellowstone is a hotspot and a caldera is what one leaves behind, so this reads the landscape
 * the way a geologist would. It writes nothing and matches by name, not mod id, so no terrain mod is
 * required; without one nothing matches.</p>
 */
public final class ThermalBiomes {

    private ThermalBiomes() {}

    /**
     * A name fragment worth reacting to, and how strongly.
     *
     * <p>Ordered most specific first: the first fragment found in the biome id wins, so
     * {@code terralith:yellowstone} is read as a geyser field rather than merely volcanic.</p>
     */
    private record Match(String fragment, double strength, boolean allowsVolcano, String label, double springs) {
        Match(String fragment, double strength, boolean allowsVolcano, String label) {
            this(fragment, strength, allowsVolcano, label, 1.0);
        }
    }

    /** The share of hot springs a Yellowstone keeps. */
    private static final double YELLOWSTONE_SPRINGS = 0.56;

    private static final Match[] MATCHES = {
            // Terralith's Yellowstone paints its own sinter and pools; the mod's springs on top of them crowded it,
            // so it takes fewer of them than a plume's own basin does.
            new Match("yellowstone", 1.00, true,  "a Yellowstone-type thermal basin", YELLOWSTONE_SPRINGS),
            new Match("geyser",      1.00, true,  "a geyser field"),
            // A caldera has already collapsed, so no new cone belongs in it, but it stays thermally
            // alive: springs and geysers still do.
            new Match("caldera",     0.95, false, "a collapsed caldera"),
            // Burnt's Geothermal biome: its own springs and sulphur go with our basins rather than beside them.
            new Match("geothermal",  0.90, true,  "a geothermal field"),
            new Match("crater",      0.90, false, "a volcanic crater"),
            new Match("hot_spring",  0.85, true,  "hot-spring country"),
            new Match("hotspring",   0.85, true,  "hot-spring country"),
            new Match("thermal",     0.85, true,  "thermal ground"),
            new Match("fumarole",    0.85, true,  "fumarole ground"),
            new Match("volcan",      0.80, true,  "volcanic ground"),
            new Match("lava_field",  0.70, true,  "a lava field"),
            new Match("basalt",      0.55, true,  "old basalt flows"),
    };

    /** No match. */
    private static final Match NONE = new Match("", 0.0, true, "");

    /**
     * How thermal the biome at this column is, 0 for ordinary ground and 1 for a named geyser field.
     */
    public static double strength(ServerLevel level, int blockX, int blockZ) {
        return lookup(level, blockX, blockZ).strength();
    }

    /**
     * Plain-language name for what the world generator put here, or an empty string. Used by the
     * inspection command so it is obvious WHY a column is being reported as a hotspot.
     */
    public static String label(ServerLevel level, int blockX, int blockZ) {
        return lookup(level, blockX, blockZ).label();
    }

    /**
     * Is this a caldera's floor (Terralith's {@code caldera} and the like)? The mod lays no soil of its own there: the
     * ground inside a collapsed volcano is ash, pumice and hydrothermally altered rock, and the soil it painted
     * round its springs and vents read as a lawn in a crater.
     */
    public static boolean isCaldera(ServerLevel level, int blockX, int blockZ) {
        return lookup(level, blockX, blockZ).fragment().equals("caldera");
    }

    /**
     * How many of the hot springs the ground would get here the biome keeps: fewer in a biome that already lays out a
     * geyser basin of its own.
     */
    public static double springScale(ServerLevel level, int blockX, int blockZ) {
        return lookup(level, blockX, blockZ).springs();
    }

    /** True unless the world generator has already put a collapsed edifice here. */
    public static boolean allowsVolcano(ServerLevel level, int blockX, int blockZ) {
        return lookup(level, blockX, blockZ).allowsVolcano();
    }

    // === Lookup =============================================================

    /**
     * Cached per 16-block cell, read at the cell's centre so every column in it gets the same answer
     * whichever asks first. Thermal biomes are hundreds of blocks across, and the map and suitability
     * commands sample tens of thousands of columns at a time.
     */
    private static final ColumnCache<Match> CACHE = new ColumnCache<>(15);

    private static Match lookup(ServerLevel level, int blockX, int blockZ) {
        if (!GeyserConfig.BIOME_ANCHORING.get()) return NONE;

        int cellX = blockX >> 4, cellZ = blockZ >> 4;
        // The cache is the overworld's alone.
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return classify(level, (cellX << 4) + 8, (cellZ << 4) + 8);
        if (!painted(level)) return NONE;
        long key = ColumnCache.key(cellX, cellZ);
        Match hit = CACHE.get(key);
        if (hit != null) return hit;

        int x = (cellX << 4) + 8, z = (cellZ << 4) + 8;
        Match found = classify(level, x, z);
        // Asked on the server's thread where the relief world's full tile is not built (a probe, a turbine, a fissure
        // eruption), the biome is the light tile's, without the coasts' refinements: kept, it was what a chunk made
        // there afterwards read for its springs and its basin's floor, so the ground came out one way when the server
        // had asked first and another the next session (round 180). Answered, not kept.
        if (com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntAt(x, z)) {
            BLUNT.increment();
            return found;
        }
        CACHE.put(key, found);
        return found;
    }

    /** Counted for the cost readout: lookups answered off the server thread's light tiles, and not kept. */
    private static final java.util.concurrent.atomic.LongAdder BLUNT = new java.util.concurrent.atomic.LongAdder();

    public static String summary() {
        return String.format(Locale.ROOT, "thermal biomes: %d cells asked off light tiles, not kept", BLUNT.sum());
    }

    /**
     * For trying it out (/geology debug bluntthermal, round 180): every cell of a box looked up here, as the server's
     * thread would outside a command, then classified again off this thread, as a chunk made there would have it; the
     * cells whose answers differ are logged. Call it on the server's thread outside a command.
     */
    public static void probe(ServerLevel level, int x0, int z0, int half) {
        int c0x = (x0 - half) >> 4, c1x = (x0 + half) >> 4, c0z = (z0 - half) >> 4, c1z = (z0 + half) >> 4;
        int nx = c1x - c0x + 1, nz = c1z - c0z + 1;
        Match[] here = new Match[nx * nz];
        boolean[] blunt = new boolean[nx * nz];
        int kept = 0;
        for (int i = 0; i < nx; i++) {
            for (int j = 0; j < nz; j++) {
                int x = ((c0x + i) << 4) + 8, z = ((c0z + j) << 4) + 8;
                blunt[i * nz + j] = com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntAt(x, z);
                here[i * nz + j] = lookup(level, x, z);
                if (blunt[i * nz + j] && CACHE.get(ColumnCache.key(c0x + i, c0z + j)) != null) kept++;
            }
        }
        int keptCells = kept;
        net.minecraft.Util.backgroundExecutor().execute(() -> {
            int asked = 0, differ = 0;
            java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
            for (int i = 0; i < nx; i++) {
                for (int j = 0; j < nz; j++) {
                    if (!blunt[i * nz + j]) continue;
                    asked++;
                    int x = ((c0x + i) << 4) + 8, z = ((c0z + j) << 4) + 8;
                    Match exact = classify(level, x, z);
                    Match got = here[i * nz + j];
                    if (exact.fragment().equals(got.fragment())) continue;
                    differ++;
                    kinds.merge((got.fragment().isEmpty() ? "-" : got.fragment()) + ">" + (exact.fragment().isEmpty() ? "-" : exact.fragment()), 1, Integer::sum);
                }
            }
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("bluntthermal: {} cells, {} asked off light tiles, {} kept, {} differ from a chunk's answer {}",
                    nx * nz, asked, keptCells, differ, kinds);
        });
    }

    /** The overworld's biome source's own list of what it can lay, and whether a thermal biome is on it. */
    private record Listed(java.util.Set<Holder<Biome>> biomes, boolean thermal) {}

    private static volatile Listed listed;

    /**
     * Whether the overworld's biome source can lay a thermal biome at all. Where none is on its list, which is every world
     * without a mod that brings one, no column need be asked: a column's biome in the relief world rests on its finished
     * ground, and the giants' search and the census ask over kilometres of country nobody has visited. The list is looked
     * through again when the source hands out another one, as it does once a mod has added its biomes to it.
     */
    private static boolean painted(ServerLevel level) {
        java.util.Set<Holder<Biome>> biomes = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
        Listed l = listed;
        if (l == null || l.biomes != biomes) {
            l = new Listed(biomes, biomes.stream().anyMatch(b -> matching(b) != NONE));
            listed = l;
        }
        return l.thermal;
    }

    /**
     * Asks the world biome source what sits here, read above the terrain. Up there the noise depth is
     * negative, which always matches a surface biome and never a cave biome, so no terrain height is
     * needed: finding one ran the whole noise column and was most of this mod's retrogen cost.
     */
    private static Match classify(ServerLevel level, int blockX, int blockZ) {
        // With no river among them where the rivers are traced round the volcanoes (CONE_RIVERS): a volcano's site asks
        // this, and whoever asked first, the answer kept has to be the same.
        return com.jeladastudios.ftsgeology.volcano.ConeGround.on()
                ? com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.withoutRivers(() -> match(level, blockX, blockZ))
                : match(level, blockX, blockZ);
    }

    private static Match match(ServerLevel level, int blockX, int blockZ) {
        try {
            ServerChunkCache chunkSource = level.getChunkSource();
            Climate.Sampler sampler = chunkSource.randomState().sampler();
            BiomeSource biomes = chunkSource.getGenerator().getBiomeSource();

            int sampleY = level.getMaxBuildHeight() - 8;

            Holder<Biome> biome = biomes.getNoiseBiome(
                    QuartPos.fromBlock(blockX),
                    QuartPos.fromBlock(sampleY),
                    QuartPos.fromBlock(blockZ), sampler);

            return matching(biome);
        } catch (Throwable t) {
            // An exotic world generator that cannot answer simply gets no anchoring.
            return NONE;
        }
    }

    /** What a biome is by its name. */
    private static Match matching(Holder<Biome> biome) {
        ResourceLocation id = biome.unwrapKey().map(k -> k.location()).orElse(null);
        if (id == null) return NONE;
        // Our own biomes are where they are because the geology put them there. Reading them back as
        // evidence of geology would let a geothermal basin argue itself into being hotter.
        if (id.getNamespace().equals(com.jeladastudios.ftsgeology.GeysersMod.MODID)) return NONE;
        String path = id.getPath().toLowerCase(Locale.ROOT);
        // Cave biomes sit under everything and must never be mistaken for surface geology.
        if (path.contains("cave") || path.contains("deep_dark")) return NONE;
        for (Match m : MATCHES) {
            if (path.contains(m.fragment())) return m;
        }
        return NONE;
    }

    /** Dropped alongside the other tectonic caches when a server stops. */
    public static void clearCache() {
        CACHE.clear();
        listed = null;
    }
}
