// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;

import java.util.List;

/**
 * The game's own pods of granite, diorite, andesite and tuff, which the relief world keeps few and only where they can be
 * excused (ROCKS_IN_PLACE).
 *
 * <p>Vanilla has no geology to speak of and scatters these four through its stone as it scatters ore, balls of them up to
 * a dozen blocks across, everywhere alike. In a rift, over a hot spot and under the ocean the rock comes of one kind of
 * magma alone, and four others lying mixed through its walls are plainly wrong: there they are left out altogether.
 * Everywhere else the crust is old and has been through more than one arc and range, so the odd pod may stay, in about one
 * chunk in {@link #ONE_IN}. The four stay together, for they are what a player builds with from the first day, and in
 * most settings the rocks of the setting itself give only one or two of them within a day's walk.</p>
 *
 * <p>Whether a chunk has them is its own hash's answer and its setting's, both worked out from the seed: no block is read
 * and it does not matter which chunk is made first. Only the four features of vanilla's own names are asked about. The
 * dirt and gravel pods, every ore and every feature of another mod's name are laid as they are, and in the very places
 * they had: each feature draws from dice of its own, and the pods stay in the biomes' lists, so nobody's place in those
 * lists moves.</p>
 */
public final class LoosePods {

    private LoosePods() {}

    /** The pods' configured features, by name. */
    static final List<ResourceLocation> NAMES = List.of(new ResourceLocation("ore_granite"), new ResourceLocation("ore_diorite"),
            new ResourceLocation("ore_andesite"), new ResourceLocation("ore_tuff"));

    /** The registry the configurations below were looked up in: a new world, or a datapack's reload, has another. */
    private record Found(Registry<ConfiguredFeature<?, ?>> registry, Object[] configs) {}

    private static volatile Found found;

    /** One chunk in how many has the pods, outside the settings that have none. */
    static final int ONE_IN = 4;

    private static final long SALT = 0x446B0D5L;

    /** The last chunk asked about on this thread and its answer: a chunk asks once for each pod. */
    private static final class Last {
        private long seed, chunk;
        private GeologyParams params;
        private boolean known, pods;
    }

    private static final ThreadLocal<Last> LAST = ThreadLocal.withInitial(Last::new);

    /** Whether the four pods are laid in a chunk of a relief world. */
    static boolean inChunk(long seed, GeologyParams params, int cx, int cz) {
        if (!chosen(seed, cx, cz)) return false;
        Last last = LAST.get();
        long chunk = ChunkPos.asLong(cx, cz);
        if (!last.known || last.seed != seed || last.chunk != chunk || last.params != params) {
            last.pods = !oneMagma(seed, params, (cx << 4) + 8, (cz << 4) + 8);
            last.seed = seed;
            last.params = params;
            last.chunk = chunk;
            last.known = true;
        }
        return last.pods;
    }

    /** Whether a chunk is the one of its {@link #ONE_IN}, by its own hash. */
    static boolean chosen(long seed, int cx, int cz) {
        return Math.floorMod(SeedHash.hash(seed, cx, cz, SALT), (long) ONE_IN) == 0;
    }

    /** How far from the chunk's middle the setting is asked for too, blocks: a pod reaches past its chunk's edge. */
    private static final int REACH = 16;

    /** Whether a rift, a hot spot or the ocean floor lies at a place or beside it. */
    private static boolean oneMagma(long seed, GeologyParams params, int x, int z) {
        for (int i = 0; i < 5; i++) {
            int dx = i == 0 ? 0 : (i & 1) == 0 ? REACH : -REACH, dz = i == 0 ? 0 : i <= 2 ? REACH : -REACH;
            if (oneMagma(Lithology.column(seed, params, x + dx, z + dz).setting())) return true;
        }
        return false;
    }

    /** The settings whose rock comes of one kind of magma. */
    static boolean oneMagma(Lithology.Setting setting) {
        return setting == Lithology.Setting.RIFT || setting == Lithology.Setting.HOTSPOT || setting == Lithology.Setting.OCEAN_FLOOR;
    }

    /** Whether an ore feature about to be laid is one of the four, in a chunk of a relief world that has none. */
    public static boolean leftOut(FeaturePlaceContext<OreConfiguration> context) {
        if (!(context.chunkGenerator() instanceof ReliefChunkGenerator) || !WorldgenRevision.has(WorldgenRevision.ROCKS_IN_PLACE)) {
            return false;
        }
        Registry<ConfiguredFeature<?, ?>> registry = context.level().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);
        Found f = found;
        if (f == null || f.registry() != registry) {
            Object[] configs = new Object[NAMES.size()];
            for (int i = 0; i < configs.length; i++) {
                ConfiguredFeature<?, ?> feature = registry.get(NAMES.get(i));
                configs[i] = feature == null ? null : feature.config();
            }
            found = f = new Found(registry, configs);
        }
        for (Object c : f.configs()) {
            if (c == context.config()) {
                BlockPos at = context.origin();
                return !inChunk(TerrainContext.seed(), TerrainContext.params(), at.getX() >> 4, at.getZ() >> 4);
            }
        }
        return false;
    }
}
