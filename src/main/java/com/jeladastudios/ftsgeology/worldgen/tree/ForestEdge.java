// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraftforge.common.Tags;

import java.util.ArrayList;
import java.util.List;

/**
 * The loose edge of a forest (LOOSE_BORDERS): single trees and bushes standing out into the open country beside it, fewer
 * the farther out. The game grows each biome's trees up to the biome's own border and not a step past it, so a forest ended
 * at a wall of trunks.
 *
 * <p>How near a forest is comes from the biomes at the corners of a coarse grid round the place, asked of the generator and
 * kept: about one question a chunk. Which places bear a tree is a throw of the seed's dice for each small cell of the
 * world, and of two too close together the better throw stands. No block is read to decide any of it, so every chunk and
 * the far view get one answer.</p>
 */
public final class ForestEdge {

    private ForestEdge() {}

    /** What stands at a place: which trees the forest beside it has, and whether it is a tree there or a bush; the lower its lot, the better. */
    public record Spot(int x, int y, int z, Wood wood, boolean tree, int roll, double lot) {}

    /** The trees of a forest, as its edge has them. */
    public enum Wood { OAK, BIRCH, MIXED, SPRUCE, JUNGLE }

    /** The grid the forests are looked for on, how many of its steps either way, and how far a forest is felt, in blocks. */
    private static final int GRID = 16, STEPS = 4;
    private static final double REACH = 62.0;
    /** The cells of the dice, in blocks, and the share of them taken right at a forest's edge, before those too close are thinned. */
    private static final int CELL = 4;
    private static final double AT_EDGE = 0.8;
    /** How near another spot with a better lot is too near, in blocks: less than a cell, so only the cells beside one can hold it. */
    private static final int APART = 3;
    /** How fast the trees thin with the share of forest round a place, and the share under which none stands. */
    private static final double THINNING = 1.1, LEAST = 0.015;

    /** A corner's answer: a wood's ordinal, or one of these. */
    private static final byte OPEN = -1, NEITHER = -2;

    private static final ColumnCache<Byte> CORNERS = new ColumnCache<>(15);
    private static final ColumnCache<Object> SPOTS = new ColumnCache<>(15);
    private static final Object NONE = new Object();
    private static volatile Object keptOf;
    private static volatile long keptSeed;

    public static boolean on(ServerLevel level) {
        return WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS) && Relief.active() && level.dimension() == Level.OVERWORLD
                && GeologyWorld.isOwn(level) && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active();
    }

    /** With Dynamic Trees every tree is one of its own, which these are not: only the bushes stand then, and no tree. */
    public static boolean trees() {
        return net.minecraftforge.fml.ModList.get() == null || !net.minecraftforge.fml.ModList.get().isLoaded("dynamictrees");
    }

    /** The forest a biome is, {@link #OPEN} for country a tree may stand out in, {@link #NEITHER} for all else. */
    static byte kind(Holder<Biome> b) {
        String own = b.unwrapKey().filter(k -> k.location().getNamespace().equals(GeysersMod.MODID)).map(k -> k.location().getPath()).orElse("");
        switch (own) {
            case "montane_forest", "autumn_forest" -> { return (byte) Wood.MIXED.ordinal(); }
            case "subalpine_forest", "larch_forest" -> { return (byte) Wood.SPRUCE.ordinal(); }
            case "alluvial_plain", "rift_valley", "alpine_meadow" -> { return OPEN; }
            default -> { }
        }
        if (!own.isEmpty() || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_BEACH) || b.is(Tags.Biomes.IS_SWAMP)
                || b.is(Biomes.WOODED_BADLANDS) || b.is(Biomes.SPARSE_JUNGLE) || b.is(Tags.Biomes.IS_MUSHROOM)) return NEITHER;
        if (b.is(BiomeTags.IS_JUNGLE)) return (byte) Wood.JUNGLE.ordinal();
        if (b.is(BiomeTags.IS_TAIGA) || b.is(Biomes.GROVE)) return (byte) Wood.SPRUCE.ordinal();
        if (b.is(Biomes.BIRCH_FOREST) || b.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) return (byte) Wood.BIRCH.ordinal();
        if (b.is(BiomeTags.IS_FOREST)) return (byte) Wood.OAK.ordinal();
        if (b.is(Tags.Biomes.IS_PLAINS) || b.is(BiomeTags.IS_SAVANNA) || b.is(BiomeTags.IS_BADLANDS) || b.is(Tags.Biomes.IS_DESERT)
                || b.is(Biomes.MEADOW) || b.is(Biomes.SNOWY_PLAINS)) return OPEN;
        return NEITHER;
    }

    private static Holder<Biome> biome(ServerLevel level, Climate.Sampler sampler, int x, int z, int top) {
        return level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(x >> 2, Math.max(top, level.getSeaLevel()) + 1 >> 2, z >> 2, sampler);
    }

    /** The forest at a corner of the grid. */
    private static byte corner(ServerLevel level, Climate.Sampler sampler, int gx, int gz, boolean keep) {
        long key = ColumnCache.key(gx, gz);
        Byte known = CORNERS.get(key);
        if (known != null) return known;
        int x = gx * GRID, z = gz * GRID;
        byte k = kind(biome(level, sampler, x, z, ReliefChunkGenerator.top(x, z)));
        // As with the big trees: the server's own thread may not know the rivers yet.
        if (keep) CORNERS.put(key, k);
        return k;
    }

    /** What one corner {@code d2} blocks squared away counts for. */
    private static double weight(double d2) {
        double w = 1.0 - d2 / (REACH * REACH);
        return w <= 0 ? 0 : w * w;
    }

    /** The share of a cell's places taken where forest is {@code share} of the country round it, 0 to 1. */
    static double chance(double share) {
        return share < LEAST ? 0 : AT_EDGE * Math.pow(Math.min(1.0, 2.0 * share), THINNING);
    }

    /** Whether a spot gives way to another: too near it, and with the worse lot. Of any two, both sides say the same. */
    static boolean givesWay(Spot s, Spot to) {
        int dx = s.x - to.x, dz = s.z - to.z;
        if (dx * dx + dz * dz > APART * APART) return false;
        if (s.lot != to.lot) return s.lot > to.lot;
        return s.x != to.x ? s.x > to.x : s.z > to.z;
    }

    /** Whether a cell's spot stands beside those of the eight cells round it. */
    private static boolean stands(ServerLevel level, Climate.Sampler sampler, long seed, int cx, int cz, Spot s, boolean keep) {
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (i == 0 && j == 0) continue;
                Spot near = spot(level, sampler, seed, cx + i, cz + j, keep);
                if (near != null && givesWay(s, near)) return false;
            }
        }
        return true;
    }

    /** What a cell's own dice give it, or null; it stands if no better one is too near ({@link #stands}). */
    private static Spot spot(ServerLevel level, Climate.Sampler sampler, long seed, int cx, int cz, boolean keep) {
        long key = ColumnCache.key(cx, cz);
        Object known = SPOTS.get(key);
        if (known != null) return known == NONE ? null : (Spot) known;
        Spot s = find(level, sampler, seed, cx, cz, keep);
        if (keep) SPOTS.put(key, s == null ? NONE : s);
        return s;
    }

    private static Spot find(ServerLevel level, Climate.Sampler sampler, long seed, int cx, int cz, boolean keep) {
        long h = SeedHash.hash(seed, cx, cz, 0xED6EL);
        double lot = SeedHash.rand01(h);
        if (lot >= AT_EDGE) return null;
        long h2 = SeedHash.mix(h ^ 0x51ED270BL);
        int x = cx * CELL + (int) Math.floorMod(h2, (long) CELL), z = cz * CELL + (int) Math.floorMod(h2 >>> 20, (long) CELL);
        int gx = Math.floorDiv(x + GRID / 2, GRID), gz = Math.floorDiv(z + GRID / 2, GRID);
        // Every other corner first: most country has no forest anywhere near its open ground, or no open ground.
        boolean any = false;
        for (int i = -STEPS; i <= STEPS && !any; i++) {
            for (int j = -STEPS; j <= STEPS && !any; j++) {
                if ((gx + i & 1) != 0 || (gz + j & 1) != 0) continue;
                double dx = (gx + i) * GRID - x, dz = (gz + j) * GRID - z;
                any = weight(dx * dx + dz * dz) > 0 && corner(level, sampler, gx + i, gz + j, keep) >= 0;
            }
        }
        if (!any) return null;
        double[] of = new double[Wood.values().length];
        double all = 0, forest = 0;
        for (int i = -STEPS; i <= STEPS; i++) {
            for (int j = -STEPS; j <= STEPS; j++) {
                double dx = (gx + i) * GRID - x, dz = (gz + j) * GRID - z, w = weight(dx * dx + dz * dz);
                if (w <= 0) continue;
                all += w;
                byte k = corner(level, sampler, gx + i, gz + j, keep);
                if (k < 0) continue;
                forest += w;
                of[k] += w;
            }
        }
        double share = forest / all;
        if (lot >= chance(share)) return null;
        int top = ReliefChunkGenerator.top(x, z), sea = level.getSeaLevel();
        if (top <= sea) return null;
        Holder<Biome> here = biome(level, sampler, x, z, top);
        if (kind(here) != OPEN) return null;
        int low = top, high = top;
        for (int i = 0; i < 4; i++) {
            int t = ReliefChunkGenerator.top(x + (i == 0 ? 1 : i == 1 ? -1 : 0), z + (i == 2 ? 1 : i == 3 ? -1 : 0));
            low = Math.min(low, t);
            high = Math.max(high, t);
        }
        if (high - low > 3 || SurfaceSlabs.wetOver(x, z, top, sea) || BigTrees.inBed(x, z) || BigTrees.taken(level, x, z, top)) return null;
        int most = 0;
        for (int k = 1; k < of.length; k++) if (of[k] > of[most]) most = k;
        int roll = (int) (h2 >>> 44 & 0xFF);
        // Trees near the forest and bushes farther out. Where no tree can stand its place is left empty, not given to a
        // bush, which would make a hedge along the forest: in the badlands and the desert there is scrub alone.
        boolean tree = SeedHash.rand01(SeedHash.mix(h2 ^ 0x7EE5L)) < 0.45 + 0.7 * share;
        if (tree && (high - low > 2 || !trees() || here.is(BiomeTags.IS_BADLANDS) || here.is(Tags.Biomes.IS_DESERT))) return null;
        return new Spot(x, top + 1, z, Wood.values()[most], tree, roll, lot);
    }

    /** Everything standing in a box of blocks, its trunk in it. */
    public static List<Spot> in(ServerLevel level, int x0, int z0, int x1, int z1) {
        if (!on(level)) return List.of();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        long seed = Relief.seed();
        if (keptOf != sampler || keptSeed != seed) {
            synchronized (CORNERS) {
                CORNERS.clear();
                SPOTS.clear();
                keptOf = sampler;
                keptSeed = seed;
            }
        }
        boolean keep = !level.getServer().isSameThread();
        List<Spot> out = new ArrayList<>();
        for (int cx = Math.floorDiv(x0, CELL); cx <= Math.floorDiv(x1, CELL); cx++) {
            for (int cz = Math.floorDiv(z0, CELL); cz <= Math.floorDiv(z1, CELL); cz++) {
                Spot s = spot(level, sampler, seed, cx, cz, keep);
                if (s != null && s.x >= x0 && s.x <= x1 && s.z >= z0 && s.z <= z1
                        && stands(level, sampler, seed, cx, cz, s, keep)) out.add(s);
            }
        }
        return out;
    }

    /** The game's tree a spot grows. */
    private static ResourceKey<ConfiguredFeature<?, ?>> tree(Spot s) {
        return switch (s.wood) {
            case OAK -> s.roll < 200 ? TreeFeatures.OAK : TreeFeatures.BIRCH;
            case BIRCH -> TreeFeatures.BIRCH;
            case MIXED -> s.roll < 90 ? TreeFeatures.SPRUCE : s.roll < 210 ? TreeFeatures.OAK : TreeFeatures.BIRCH;
            case SPRUCE -> s.roll < 60 ? TreeFeatures.PINE : TreeFeatures.SPRUCE;
            case JUNGLE -> TreeFeatures.JUNGLE_TREE_NO_VINE;
        };
    }

    /** The leaves of a spot's crown. */
    public static Block leaves(Spot s) {
        return switch (s.wood) {
            case OAK -> s.roll < 200 || !s.tree ? Blocks.OAK_LEAVES : Blocks.BIRCH_LEAVES;
            case BIRCH -> s.tree ? Blocks.BIRCH_LEAVES : Blocks.OAK_LEAVES;
            case MIXED -> s.roll < 90 ? Blocks.SPRUCE_LEAVES : s.roll < 210 || !s.tree ? Blocks.OAK_LEAVES : Blocks.BIRCH_LEAVES;
            case SPRUCE -> Blocks.SPRUCE_LEAVES;
            case JUNGLE -> Blocks.JUNGLE_LEAVES;
        };
    }

    /** Lays what stands in a chunk, at generation; how many. */
    public static int generate(WorldGenLevel level, ChunkGenerator generator, ChunkPos cp) {
        List<Spot> spots = in(level.getLevel(), cp.getMinBlockX(), cp.getMinBlockZ(), cp.getMaxBlockX(), cp.getMaxBlockZ());
        if (spots.isEmpty() || SurfaceSlabs.structureIn(level.getChunk(cp.x, cp.z))) return 0;
        var features = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);
        int n = 0;
        for (Spot s : spots) {
            BlockPos at = new BlockPos(s.x, s.y, s.z);
            if (!level.getBlockState(at).canBeReplaced() || !level.getFluidState(at).isEmpty()) continue;
            BlockState under = level.getBlockState(at.below());
            if (s.tree) {
                ConfiguredFeature<?, ?> tree = features.get(tree(s));
                if (tree != null && under.is(BlockTags.DIRT)
                        && tree.place(level, generator, RandomSource.create(SeedHash.hash(level.getSeed(), s.x, s.z, 0xED6FL)), at)) n++;
            } else if (under.is(BlockTags.DIRT) || under.is(BlockTags.SAND) || under.is(BlockTags.TERRACOTTA)) {
                bush(level, s, at);
                n++;
            }
        }
        return n;
    }

    /** A bush: one log with leaves round it and over it, its corners bare or not by the dice. */
    private static void bush(WorldGenLevel level, Spot s, BlockPos at) {
        Block log = s.wood == Wood.SPRUCE || s.wood == Wood.MIXED && s.roll < 90 ? Blocks.SPRUCE_LOG
                : s.wood == Wood.JUNGLE ? Blocks.JUNGLE_LOG : Blocks.OAK_LOG;
        level.setBlock(at, log.defaultBlockState(), Block.UPDATE_CLIENTS);
        BlockState leaf = leaves(s).defaultBlockState();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int far = Math.abs(dx) + Math.abs(dz);
                if (far == 2 && (s.roll >> (dx + 1 + (dz + 1) / 2) & 1) == 0) continue;
                if (far > 0) leaf(level, at.offset(dx, 0, dz), leaf, far);
            }
        }
        leaf(level, at.above(), leaf, 1);
    }

    private static void leaf(WorldGenLevel level, BlockPos at, BlockState leaf, int distance) {
        BlockState was = level.getBlockState(at);
        if (was.isAir() || was.canBeReplaced() && was.getFluidState().isEmpty()) {
            level.setBlock(at, leaf.setValue(LeavesBlock.DISTANCE, distance), Block.UPDATE_CLIENTS);
        }
    }
}
