// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.plants;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.plants.PlantFields.Country;
import com.jeladastudios.ftsgeology.worldgen.plants.PlantFields.Plant;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TallSeagrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * What grows in the relief world's rivers and lakes, along their banks and over its plains beyond what the biomes grow themselves
 * (WILD_PLANTS): {@link PlantFields} says where, this puts it there. All of it is the game's own plants.
 *
 * <p>Laid in the last step of a chunk's making and by the chunk's own blocks alone: the land's plants before the slopes' half
 * steps, which lift them on ({@link com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs}), the water's after the
 * rivers have been cleared of what fell into them ({@link com.jeladastudios.ftsgeology.worldgen.RiverWater#clearReeds}).
 * What the biome has grown already stays; short grass may grow tall.</p>
 *
 * <p>Seagrass holds plain water of its own, a still source, and the river's water never moves: the two take each other for
 * one body ({@link RiverWaterFluid#seamless}), so none is drawn between them and neither runs into the other. A block of
 * the river's own water is left over the weed, so the surface, its current and what floats on it are as they were; only
 * in water a block deep that comes down nowhere is the weed's own water the surface. Where a player pulls the weed up, the plain water left on the bed is hidden under the river's in the same way.</p>
 */
public final class WildPlants {

    private WildPlants() {}

    private static final long ROLLS = 0x57494C44L, BUSHES = 0x42525348L;

    private static final LongAdder CHUNKS = new LongAdder(), LAND = new LongAdder(), BUSH = new LongAdder(), WEED = new LongAdder(),
            NANOS = new LongAdder();

    /** Whether a level's new land gets them: the relief world's overworld, made since the revision, with a share over nothing. */
    public static boolean on(ServerLevel level) {
        return WorldgenRevision.has(WorldgenRevision.WILD_PLANTS) && Relief.active() && level.dimension() == Level.OVERWORLD
                && GeologyWorld.isOwn(level) && !TfcCompat.active() && GeyserConfig.WILD_PLANTS.get() > 0;
    }

    // ---------------------------------------------------------------- which country

    /** Whether a biome is open grassland, laid out in drifts and fields all over; null where nothing of this grows at all. */
    private static Boolean plain(Holder<Biome> b) {
        ResourceKey<Biome> key = b.unwrapKey().orElse(null);
        if (key == null) return null;
        String path = key.location().getPath();
        if (key.location().getNamespace().equals(GeysersMod.MODID)) {
            return switch (path) {
                case "alluvial_plain", "rift_valley" -> Boolean.TRUE;
                // Hot, salt or burnt ground grows nothing more; the mountains have their own plants.
                case "geothermal_basin", "salt_lake", "volcanic_lake" -> null;
                default -> Boolean.FALSE;
            };
        }
        if (key == Biomes.PLAINS || key == Biomes.SUNFLOWER_PLAINS || key == Biomes.SAVANNA || key == Biomes.SAVANNA_PLATEAU) return Boolean.TRUE;
        if (key == Biomes.MUSHROOM_FIELDS || b.is(BiomeTags.IS_OCEAN)) return null;
        return Boolean.FALSE;
    }

    /** The country by the climate: dry in a savanna or an arid climate, cool under some eight degrees over the year. */
    private static Country country(Holder<Biome> b, ColumnClimate.At c, int y, int sea) {
        if (b.is(BiomeTags.IS_SAVANNA) || c.humidity() < -0.45) return Country.DRY;
        return c.yearAt(y, sea) < 8 ? Country.COOL : Country.GREEN;
    }

    /** A bush's own block: spruce where it is cool, acacia where it is dry, oak and some azalea elsewhere. Its leaves never fall. */
    private static BlockState leaves(Country c, double roll) {
        Block b = c == Country.COOL ? Blocks.SPRUCE_LEAVES : c == Country.DRY ? Blocks.ACACIA_LEAVES
                : roll < 0.22 ? Blocks.AZALEA_LEAVES : roll < 0.27 ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.OAK_LEAVES;
        return b.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
    }

    private static final Block[] GREEN_FLOWERS = {Blocks.POPPY, Blocks.DANDELION, Blocks.CORNFLOWER, Blocks.OXEYE_DAISY, Blocks.AZURE_BLUET,
            Blocks.ALLIUM, Blocks.ORANGE_TULIP, Blocks.WHITE_TULIP},
            COOL_FLOWERS = {Blocks.DANDELION, Blocks.OXEYE_DAISY, Blocks.AZURE_BLUET, Blocks.CORNFLOWER, Blocks.LILY_OF_THE_VALLEY},
            DRY_FLOWERS = {Blocks.DANDELION, Blocks.POPPY},
            TALL_FLOWERS = {Blocks.ROSE_BUSH, Blocks.PEONY, Blocks.LILAC};

    private static Block flower(Country c, long seed, int x, int z, boolean second) {
        Block[] of = c == Country.GREEN ? GREEN_FLOWERS : c == Country.COOL ? COOL_FLOWERS : DRY_FLOWERS;
        return of[PlantFields.kind(seed, x, z, of.length, second)];
    }

    // ---------------------------------------------------------------- the land

    /** Grows the plains' and the banks' plants in a chunk, before the slopes' half steps. Returns how many blocks it laid. */
    public static int land(WorldGenLevel level, ChunkPos cp) {
        ServerLevel server = level.getLevel();
        if (!on(server)) return 0;
        long t0 = System.nanoTime();
        CHUNKS.increment();
        int laid = 0;
        // None in a chunk a structure on the surface reaches into, and fewer towards it.
        if (!ForestFloor.structure(level, cp.x, cp.z)) laid = grow(level, server, cp);
        NANOS.add(System.nanoTime() - t0);
        return laid;
    }

    private static int grow(WorldGenLevel level, ServerLevel server, ChunkPos cp) {
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ(), sea = level.getSeaLevel(), most = chunk.getMaxBuildHeight() - 4;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        // The turf open to the sky: the top block itself, or the short grass on it.
        int[] top = new int[256];
        boolean any = false, all = true;
        for (int c = 0; c < 256; c++) {
            int x = x0 + (c >> 4), z = z0 + (c & 15), t = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            top[c] = Integer.MIN_VALUE;
            if (t <= sea - 1 || t > most) continue;
            BlockState s = chunk.getBlockState(at.set(x, t, z));
            if (s.is(Blocks.GRASS)) s = chunk.getBlockState(at.set(x, --t, z));
            if (!s.is(Blocks.GRASS_BLOCK)) continue;
            top[c] = t;
            any = true;
        }
        if (!any) return 0;
        long seed = Relief.seed();
        // The biomes by quarter squares, off the chunk itself.
        Boolean[] plain = new Boolean[16];
        Holder<Biome>[] biome = biomes(chunk, x0, z0, top);
        any = false;
        for (int q = 0; q < 16; q++) {
            int x = x0 + (q >> 2) * 4 + 1, z = z0 + (q & 3) * 4 + 1;
            if (biome[q] == null) continue;
            plain[q] = plain(biome[q]);
            if (plain[q] != null && (ReliefYellowstone.thermal(x, z) > 0 || ReliefYellowstone.reserved(x, z, 14))) plain[q] = null;
            any |= plain[q] != null;
        }
        if (!any) return 0;
        boolean[] built = null;
        for (int k = 0; k < 9; k++) {
            if (k == 4 || !ForestFloor.structure(level, cp.x + k / 3 - 1, cp.z + k % 3 - 1)) continue;
            if (built == null) built = new boolean[9];
            built[k] = true;
        }
        PlantFields fields = new PlantFields(seed, x0, z0, GeyserConfig.WILD_PLANTS.get());
        ColumnClimate.At[] corners = ColumnClimate.corners(server, x0, z0);
        boolean rivers = GeyserConfig.RIVERS.get() && RiverNetwork.ready();
        double[] near = new double[256], open = new double[256];
        Country[] country = new Country[256];
        boolean[] flat = new boolean[256];
        for (int c = 0; c < 256; c++) {
            if (top[c] == Integer.MIN_VALUE) continue;
            int dx = c >> 4, dz = c & 15, x = x0 + dx, z = z0 + dz;
            // The biome's squares of four frayed: each column asks a place near its own.
            long h = SeedHash.hash(seed, x, z, ROLLS);
            int jx = Math.max(0, Math.min(15, dx + (int) (h & 7) - 3)), jz = Math.max(0, Math.min(15, dz + (int) (h >> 3 & 7) - 3));
            int q = (jx >> 2) * 4 + (jz >> 2);
            if (plain[q] == null) continue;
            flat[c] = plain[q];
            open[c] = built == null ? 1 : ForestFloor.open(built, dx, dz);
            if (rivers) near[c] = bank(x, z, top[c], sea);
            if (!flat[c] && near[c] <= 0) continue;
            country[c] = country(biome[q], ColumnClimate.blend(corners, dx, dz), top[c], sea);
        }
        int bushes = bushes(chunk, at, fields, seed, x0, z0, sea, top, near, open, country, flat, corners), laid = 0;
        for (int c = 0; c < 256; c++) {
            if (country[c] == null || top[c] == Integer.MIN_VALUE) continue;
            int dx = c >> 4, dz = c & 15, x = x0 + dx, z = z0 + dz, t = top[c];
            double lush = lush(ColumnClimate.blend(corners, dx, dz).humidity());
            long h = SeedHash.hash(seed, x, z, ROLLS);
            if (near[c] > 0 && country[c] != Country.COOL && fields.reeds(dx, dz, open[c], h) && byQuietWater(x, z, t, sea)) {
                laid += reeds(chunk, at, x, t, z, h);
                continue;
            }
            Plant p = fields.at(dx, dz, country[c], lush, near[c], open[c], flat[c], h);
            if (p == Plant.NONE) continue;
            BlockState over = chunk.getBlockState(at.set(x, t + 1, z));
            if (p == Plant.BARE) {
                if (over.is(Blocks.GRASS)) chunk.setBlockState(at, Blocks.AIR.defaultBlockState(), false);
                continue;
            }
            if (!over.isAir() && (!over.is(Blocks.GRASS) || p == Plant.GRASS)) continue;
            Block b = switch (p) {
                case TALL_GRASS -> Blocks.TALL_GRASS;
                case FERN -> Blocks.FERN;
                case LARGE_FERN -> Blocks.LARGE_FERN;
                case FLOWER -> flower(country[c], seed, x, z, false);
                case OTHER_FLOWER -> flower(country[c], seed, x, z, true);
                case TALL_FLOWER -> TALL_FLOWERS[PlantFields.kind(seed ^ 5, x, z, TALL_FLOWERS.length, false)];
                default -> Blocks.GRASS;
            };
            // Level with the river's water its own reeds come after, and would take the lower half of a tall one.
            if (b instanceof DoublePlantBlock && near[c] > 0 && byWater(x, z, t, sea)) b = p == Plant.LARGE_FERN ? Blocks.FERN : Blocks.GRASS;
            if (b == Blocks.GRASS && !over.isAir()) continue;
            if (b instanceof DoublePlantBlock) {
                if (!chunk.getBlockState(at.set(x, t + 2, z)).isAir()) continue;
                chunk.setBlockState(at.set(x, t + 1, z), b.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), false);
                chunk.setBlockState(at.set(x, t + 2, z), b.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), false);
            } else {
                chunk.setBlockState(at.set(x, t + 1, z), b.defaultBlockState(), false);
            }
            laid++;
        }
        LAND.add(laid);
        BUSH.add(bushes);
        return laid + bushes;
    }

    @SuppressWarnings("unchecked")
    private static Holder<Biome>[] biomes(ChunkAccess chunk, int x0, int z0, int[] top) {
        Holder<Biome>[] out = new Holder[16];
        for (int q = 0; q < 16; q++) {
            // At the height of any of the square's open turf.
            int t = Integer.MIN_VALUE;
            for (int i = 0; i < 16 && t == Integer.MIN_VALUE; i++) t = top[((q >> 2) * 4 + (i >> 2)) * 16 + (q & 3) * 4 + (i & 3)];
            if (t != Integer.MIN_VALUE) out[q] = chunk.getNoiseBiome((x0 >> 2) + (q >> 2), t + 1 >> 2, (z0 >> 2) + (q & 3));
        }
        return out;
    }

    /** How damp a climate is, 0 to 1. */
    private static double lush(double humidity) {
        return Math.max(0, Math.min(1, (humidity + 0.4) / 0.8));
    }

    /** Whether a bank's ground stands no higher than its river's top block of water. */
    private static boolean byWater(int x, int z, int t, int sea) {
        int w = (int) Math.floor(RiverNetwork.at(x, z).water());
        return t <= (w <= sea ? sea - 1 : w);
    }

    /** How much of a river's bank a dry column is, by the network alone; see {@link PlantFields#bankNear}. */
    private static double bank(int x, int z, int t, int sea) {
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() == Double.MAX_VALUE || a.sunk() || a.lake() || !a.within(PlantFields.BANK_WIDE)) return 0;
        int w = (int) Math.floor(a.water());
        if (w <= sea) w = sea - 1;
        return PlantFields.bankNear(Math.max(0, a.distance() - a.halfWidth()), t - w, a.bank() == null ? 0 : a.bank().side());
    }

    /**
     * The low bushes: one place to each square of four, wholly inside it and so inside the chunk, a heart of leaves with
     * leaves on some of its sides and now and then on its top. In the cold half of them are sweet berries, in the dry some
     * are dead. Only on ground level with the heart's own.
     */
    private static int bushes(ChunkAccess chunk, BlockPos.MutableBlockPos at, PlantFields fields, long seed, int x0, int z0, int sea, int[] top,
                              double[] near, double[] open, Country[] country, boolean[] flat, ColumnClimate.At[] corners) {
        int laid = 0;
        for (int q = 0; q < 16; q++) {
            int cx = (q >> 2) * 4, cz = (q & 3) * 4;
            long h = SeedHash.hash(seed, x0 + cx, z0 + cz, BUSHES);
            int dx = cx + 1 + (int) (h & 1), dz = cz + 1 + (int) (h >> 1 & 1), c = dx * 16 + dz, t = top[c];
            if (country[c] == null || t == Integer.MIN_VALUE || open[c] <= 0) continue;
            if (SeedHash.rand01(SeedHash.mix(h + 1)) >= fields.bush(dx, dz, country[c], lush(ColumnClimate.blend(corners, dx, dz).humidity()), near[c], open[c], flat[c])) continue;
            if (!free(chunk, at, x0 + dx, t, z0 + dz)) continue;
            double kind = SeedHash.rand01(SeedHash.mix(h + 2)), year = ColumnClimate.blend(corners, dx, dz).yearAt(t, sea);
            if (country[c] == Country.DRY && kind < 0.3) {
                chunk.setBlockState(at.set(x0 + dx, t + 1, z0 + dz), Blocks.DEAD_BUSH.defaultBlockState(), false);
                top[c] = Integer.MIN_VALUE;
                laid++;
                continue;
            }
            boolean berries = country[c] == Country.COOL && year < 6 && kind < 0.5;
            BlockState leaf = leaves(country[c], kind);
            for (int k = 0; k < 5; k++) {
                double r = SeedHash.rand01(SeedHash.mix(h + 5 + k));
                int ox = k == 1 ? 1 : k == 2 ? -1 : 0, oz = k == 3 ? 1 : k == 4 ? -1 : 0, n = c + ox * 16 + oz;
                if (k > 0 && (r > (berries ? 0.4 : 0.55) || top[n] != t || !free(chunk, at, x0 + dx + ox, t, z0 + dz + oz))) continue;
                BlockState s = berries ? Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 1 + (int) (r * 7.4) % 3) : leaf;
                chunk.setBlockState(at.set(x0 + dx + ox, t + 1, z0 + dz + oz), s, false);
                top[n] = Integer.MIN_VALUE;
                laid++;
            }
            if (!berries && SeedHash.rand01(SeedHash.mix(h + 11)) < 0.45 && chunk.getBlockState(at.set(x0 + dx, t + 2, z0 + dz)).isAir()) {
                chunk.setBlockState(at, leaf, false);
                laid++;
            }
        }
        return laid;
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Whether a river's quiet water stands beside a column at its ground's own height, by the network, as its own reeds ask it. */
    private static boolean byQuietWater(int x, int z, int t, int sea) {
        boolean wet = false;
        for (int[] d : SIDES) {
            RiverNetwork.At n = RiverNetwork.at(x + d[0], z + d[1]);
            if (n.distance() == Double.MAX_VALUE || n.lake() || n.sunk()) continue;
            int w = (int) Math.floor(n.water());
            if (n.floor() > w - 0.5 || (w <= sea ? sea - 1 : w) != t) continue;
            if (n.quick()) return false;
            wet = true;
        }
        return wet;
    }

    private static int reeds(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int t, int z, long h) {
        if (!free(chunk, at, x, t, z)) return 0;
        int tall = 1 + (int) (SeedHash.rand01(SeedHash.mix(h + 7)) * 3), y = 1;
        for (; y <= tall && (y == 1 || chunk.getBlockState(at.set(x, t + y, z)).isAir()); y++) {
            chunk.setBlockState(at.set(x, t + y, z), Blocks.SUGAR_CANE.defaultBlockState(), false);
        }
        return y - 1;
    }

    private static boolean free(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int t, int z) {
        BlockState over = chunk.getBlockState(at.set(x, t + 1, z));
        return over.isAir() || over.is(Blocks.GRASS);
    }

    // ---------------------------------------------------------------- the water

    /** How far up and down a river its fall is read, in blocks. */
    private static final int REACH = 6;

    /**
     * Grows what stands in and on a chunk's water, once its rivers are cleared of the land's plants: weed on the beds of
     * rivers and lakes, lilies and reeds at a lake's edge, turf and willows on a river's bars, and a little weed under
     * the ice of a frozen sea. Returns how many plants it set.
     */
    public static int water(WorldGenLevel level, ChunkPos cp) {
        ServerLevel server = level.getLevel();
        if (!on(server)) return 0;
        long t0 = System.nanoTime();
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        int set = underIce(chunk, cp, level.getSeaLevel());
        if (GeyserConfig.RIVERS.get() && RiverNetwork.ready() && RiverSystem.ourWater()) set += fresh(chunk, server, cp, level.getSeaLevel());
        WEED.add(set);
        NANOS.add(System.nanoTime() - t0);
        return set;
    }

    private static int fresh(ChunkAccess chunk, ServerLevel server, ChunkPos cp, int sea) {
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ(), set = 0;
        long seed = Relief.seed();
        double share = GeyserConfig.WILD_PLANTS.get();
        ForestFloor.Patch beds = null, pads = null, bars = null;
        ColumnClimate.At[] corners = null;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        Block river = ModBlocks.RIVER_WATER.get();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = x0 + dx, z = z0 + dz;
                RiverNetwork.At a = RiverNetwork.at(x, z);
                if (a.distance() == Double.MAX_VALUE || a.sunk()) continue;
                int w = (int) Math.floor(a.water());
                boolean dry = a.floor() > w - 0.5;
                if (w <= sea) w = sea - 1;
                if (dry) {
                    if (a.lake() || !a.strand() && !a.bankBar()) continue;
                    if (bars == null) bars = PlantFields.bars(seed, x0, z0);
                    double patch = bars.at(dx, dz);
                    if (PlantFields.barGreen(patch, 1, share) <= 0) continue;
                    if (corners == null) corners = ColumnClimate.corners(server, x0, z0);
                    set += bar(chunk, at, seed, x, z, w, sea, patch, share, ColumnClimate.blend(corners, dx, dz), river);
                    continue;
                }
                if (!chunk.getBlockState(at.set(x, w, z)).is(river)) continue;
                if (beds == null) {
                    beds = PlantFields.beds(seed, x0, z0);
                    if (corners == null) corners = ColumnClimate.corners(server, x0, z0);
                }
                double patch = beds.at(dx, dz), lily = 0;
                if (a.lake()) {
                    if (pads == null) pads = PlantFields.pads(seed, x0, z0);
                    lily = pads.at(dx, dz);
                    set += shoreReeds(chunk, at, seed, x0, z0, dx, dz, w, sea, beds, share, corners);
                }
                // The most any bed has; the rest is asked only where that would do.
                boolean weed = PlantFields.inside(patch, PlantFields.bedShare(4, 0, 0, false, true) * share) > 0;
                if (!weed && PlantFields.pad(lily, 1, share) <= 0) continue;
                int g = w - 1;
                while (g > w - 24 && wet(chunk.getBlockState(at.set(x, g, z)), river)) g--;
                BlockState bed = chunk.getBlockState(at.set(x, g, z));
                boolean gravel = bed.is(Blocks.GRAVEL);
                if (!gravel && !bed.is(BlockTags.SAND) && !bed.is(BlockTags.DIRT) && !bed.is(Blocks.CLAY)) continue;
                int depth = w - g;
                long h = SeedHash.hash(seed, x, z, ROLLS + 1);
                double year = ColumnClimate.blend(corners, dx, dz).yearAt(w, sea);
                if (ReliefYellowstone.thermal(x, z) > 0 || a.lake() && lifeless(chunk, x, w, z)) continue;
                if (weed && weed(chunk, at, seed, x, z, x0, z0, w, g, sea, a, patch, share, gravel, year, h, river)) set++;
                double k = PlantFields.pad(lily, depth, share);
                if (k > 0 && year >= PADS_FROM && SeedHash.rand01(SeedHash.mix(h + 4)) < 0.2 + 0.35 * k && chunk.getBlockState(at.set(x, w + 1, z)).isAir()
                        && level(chunk, at, x, z, x0, z0, w, a)) {
                    // A lily lies on the river's own water (LilyOnRiverWaterMixin): no block of another water under it.
                    chunk.setBlockState(at.set(x, w + 1, z), Blocks.LILY_PAD.defaultBlockState(), false);
                    set++;
                }
            }
        }
        return set;
    }

    /** The mean of the year, in degrees, water lilies want, and a lake's reeds. */
    private static final double PADS_FROM = 10, REEDS_FROM = 8;

    /** The mean of the year under which a river's bed and its bars stay bare: a highland's rivers still have both. */
    private static final double HARD_WINTERS = -5;

    /** Whether a lake is one nothing grows in: a salt one or a hot one. */
    private static boolean lifeless(ChunkAccess chunk, int x, int y, int z) {
        ResourceKey<Biome> key = chunk.getNoiseBiome(x >> 2, y >> 2, z >> 2).unwrapKey().orElse(null);
        if (key == null || !key.location().getNamespace().equals(GeysersMod.MODID)) return false;
        String path = key.location().getPath();
        return path.equals("salt_lake") || path.equals("volcanic_lake") || path.equals("geothermal_basin");
    }

    /** The weed of one column of a river's or a lake's bed, {@code g} its ground and {@code w} its top block of water. */
    private static boolean weed(ChunkAccess chunk, BlockPos.MutableBlockPos at, long seed, int x, int z, int x0, int z0, int w, int g, int sea,
                                RiverNetwork.At a, double patch, double share, boolean gravel, double year, long h, Block river) {
        int depth = w - g, drop = a.lake() ? 0 : drop(x, z, a);
        boolean slack = !a.lake() && a.quick();
        double k = PlantFields.inside(patch, (slack ? PlantFields.slackShare(depth, drop) : PlantFields.bedShare(depth, drop, a.gravel(), gravel, a.lake())) * share);
        if (k <= 0) return false;
        // Ice-cold water grows less; where it is colder yet only a river come down to the sea has a little.
        double cold = year >= 5 ? 1 : year >= 0 ? 0.5 : year >= HARD_WINTERS || w == sea - 1 && depth >= 3 && !a.lake() ? 0.3 : 0;
        if (SeedHash.rand01(SeedHash.mix(h + 1)) >= PlantFields.bedThick(k, gravel) * cold) return false;
        if (slack && !sheltered(x, z)) return false;
        if (!chunk.getBlockState(at.set(x, g + 1, z)).getFluidState().isSource()) return false;
        // In water a block deep the weed's own plain water is the surface: only where nothing lets it run out.
        if (depth == 1 && !level(chunk, at, x, z, x0, z0, w, a)) return false;
        double roll = SeedHash.rand01(SeedHash.mix(h + 2));
        if (a.lake() && SeedHash.rand01(SeedHash.mix(h + 3)) < PlantFields.tallWeed(depth)) return kelp(chunk, at, x, z, g, PlantFields.weedHigh(depth, roll), river);
        seagrass(chunk, at, x, z, g, PlantFields.bedTall(depth, roll));
        return true;
    }

    private static void seagrass(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int z, int g, boolean tall) {
        if (tall && chunk.getBlockState(at.set(x, g + 2, z)).getFluidState().isSource()) {
            chunk.setBlockState(at.set(x, g + 1, z), Blocks.TALL_SEAGRASS.defaultBlockState().setValue(TallSeagrassBlock.HALF, DoubleBlockHalf.LOWER), false);
            chunk.setBlockState(at.set(x, g + 2, z), Blocks.TALL_SEAGRASS.defaultBlockState().setValue(TallSeagrassBlock.HALF, DoubleBlockHalf.UPPER), false);
        } else {
            chunk.setBlockState(at.set(x, g + 1, z), Blocks.SEAGRASS.defaultBlockState(), false);
        }
    }

    /** A stem of kelp grown as high as it will. */
    private static boolean kelp(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int z, int g, int high, Block river) {
        for (int y = 1; y <= high; y++) {
            BlockState s = chunk.getBlockState(at.set(x, g + y, z));
            if (!wet(s, river) || !s.getFluidState().isSource()) return false;
        }
        for (int y = 1; y <= high; y++) {
            chunk.setBlockState(at.set(x, g + y, z), y < high ? Blocks.KELP_PLANT.defaultBlockState()
                    : Blocks.KELP.defaultBlockState().setValue(GrowingPlantHeadBlock.AGE, GrowingPlantHeadBlock.MAX_AGE), false);
        }
        return true;
    }

    /**
     * Whether plain water at the surface here has still water at its own height or whole ground on all four sides, so that it
     * runs nowhere. Past the chunk's edge the network answers, and there only for water; a stream's channel over a crack is
     * left dry by the generator (CRACK_FALLS), so it is none.
     */
    private static boolean level(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int z, int x0, int z0, int w, RiverNetwork.At own) {
        for (int[] d : SIDES) {
            int nx = x + d[0], nz = z + d[1];
            if (nx < x0 || nz < z0 || nx > x0 + 15 || nz > z0 + 15) {
                RiverNetwork.At n = RiverNetwork.at(nx, nz);
                if (n.distance() == Double.MAX_VALUE || n.sunk() || Math.floor(n.water()) != Math.floor(own.water()) || n.floor() > Math.floor(n.water()) - 0.5
                        || com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(nx, nz, n)) return false;
                continue;
            }
            BlockState s = chunk.getBlockState(at.set(nx, w, nz));
            if (!s.getFluidState().isSource() && !s.isSolidRender(chunk, at)) return false;
        }
        return true;
    }

    /** How far a bar's shelter reaches over the water beside it, in blocks. */
    private static final int SHELTER = 3;

    /** Whether a bar or an islet of the river stands close by, by the network. */
    private static boolean sheltered(int x, int z) {
        for (int[] d : SIDES) {
            RiverNetwork.At n = RiverNetwork.at(x + d[0] * SHELTER, z + d[1] * SHELTER);
            if (n.distance() != Double.MAX_VALUE && n.strand()) return true;
        }
        return false;
    }

    /** Reeds on the soil beside a column of a lake, level with its water: in clumps, on the chunk's own columns only. */
    private static int shoreReeds(ChunkAccess chunk, BlockPos.MutableBlockPos at, long seed, int x0, int z0, int dx, int dz, int w, int sea,
                                  ForestFloor.Patch clumps, double share, ColumnClimate.At[] corners) {
        int laid = 0;
        for (int[] d : SIDES) {
            int nx = dx + d[0], nz = dz + d[1];
            if (nx < 0 || nz < 0 || nx > 15 || nz > 15) continue;
            BlockState soil = chunk.getBlockState(at.set(x0 + nx, w, z0 + nz));
            if (!soil.is(BlockTags.DIRT) && !soil.is(BlockTags.SAND)) continue;
            double k = PlantFields.inside(clumps.at(nx, nz), 0.42 * Math.min(1.5, share));
            if (k <= 0) continue;
            long h = SeedHash.hash(seed, x0 + nx, z0 + nz, ROLLS + 2);
            if (SeedHash.rand01(SeedHash.mix(h + 1)) >= 0.6 * k || ColumnClimate.blend(corners, nx, nz).yearAt(w, sea) < REEDS_FROM
                    || ReliefYellowstone.thermal(x0 + nx, z0 + nz) > 0 || lifeless(chunk, x0 + dx, w, z0 + dz)) continue;
            laid += reeds(chunk, at, x0 + nx, w, z0 + nz, h);
        }
        return laid;
    }

    /**
     * One column of a bar's dry top. Gravel and sand stay bare for the most part; in patches, on the ground the floods reach
     * least, turf has taken it, with grass and low willows on it, and reeds where slack water a block deep lies beside it.
     */
    private static int bar(ChunkAccess chunk, BlockPos.MutableBlockPos at, long seed, int x, int z, int w, int sea, double patch, double share,
                           ColumnClimate.At climate, Block river) {
        int t = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        double k = PlantFields.barGreen(patch, t - w, share), year = climate.yearAt(t, sea);
        if (k <= 0 || t - w > 4 || year < HARD_WINTERS || ReliefYellowstone.thermal(x, z) > 0) return 0;
        BlockState ground = chunk.getBlockState(at.set(x, t, z));
        if (!ground.is(Blocks.GRAVEL) && !ground.is(BlockTags.SAND)) return 0;
        long h = SeedHash.hash(seed, x, z, ROLLS + 3);
        double r = SeedHash.rand01(SeedHash.mix(h + 1)), r2 = SeedHash.rand01(SeedHash.mix(h + 2));
        // The patch's edge is frayed: single tufts out on the gravel.
        if (r >= 0.25 + 0.9 * k) return 0;
        // A turf with nothing on it lies only well inside a patch: by itself it is a green square on the gravel.
        double willow = 0.03 + 0.15 * k, tufts = willow + 0.5;
        if (r2 >= tufts && k < 0.5) return 0;
        chunk.setBlockState(at.set(x, t, z), Blocks.GRASS_BLOCK.defaultBlockState(), false);
        if (t == w && year >= REEDS_FROM && r2 < 0.3 && slackBeside(chunk, at, x, z, w, river)) return reeds(chunk, at, x, t, z, h);
        Country c = climate.humidity() < -0.45 ? Country.DRY : year < 8 ? Country.COOL : Country.GREEN;
        if (r2 < willow) {
            BlockState leaf = (c == Country.COOL ? Blocks.SPRUCE_LEAVES : c == Country.DRY ? Blocks.ACACIA_LEAVES : Blocks.OAK_LEAVES).defaultBlockState()
                    .setValue(LeavesBlock.PERSISTENT, true);
            chunk.setBlockState(at.set(x, t + 1, z), leaf, false);
            if (r2 < 0.3 * willow && chunk.getBlockState(at.set(x, t + 2, z)).isAir()) chunk.setBlockState(at, leaf, false);
            return 1;
        }
        if (r2 < willow + 0.1 && t > w && chunk.getBlockState(at.set(x, t + 2, z)).isAir()) {
            chunk.setBlockState(at.set(x, t + 1, z), Blocks.TALL_GRASS.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), false);
            chunk.setBlockState(at.set(x, t + 2, z), Blocks.TALL_GRASS.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), false);
            return 1;
        }
        if (r2 >= tufts) return 0;
        chunk.setBlockState(at.set(x, t + 1, z), (c == Country.COOL && r2 > willow + 0.38 ? Blocks.FERN : Blocks.GRASS).defaultBlockState(), false);
        return 1;
    }

    /** Whether water one block deep lies beside a column of a bar level with it, in the chunk's own columns. */
    private static boolean slackBeside(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int z, int w, Block river) {
        for (int[] d : SIDES) {
            int nx = x + d[0], nz = z + d[1];
            if (nx >> 4 != x >> 4 || nz >> 4 != z >> 4 || !chunk.getBlockState(at.set(nx, w, nz)).getFluidState().isSource()) continue;
            if (!wet(chunk.getBlockState(at.set(nx, w - 1, nz)), river)) return true;
        }
        return false;
    }

    /**
     * The thin growth under a frozen sea's ice, close to its coast: tufts of seagrass, and here and there some kelp. The
     * game's own frozen seas have none at all. The top block of water is left, to freeze.
     */
    private static int underIce(ChunkAccess chunk, ChunkPos cp, int sea) {
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ(), set = 0, w = sea - 1;
        boolean[] frozen = null;
        for (int q = 0; q < 16; q++) {
            Holder<Biome> b = chunk.getNoiseBiome((x0 >> 2) + (q >> 2), w >> 2, (z0 >> 2) + (q & 3));
            if (!b.is(Biomes.FROZEN_OCEAN) && !b.is(Biomes.DEEP_FROZEN_OCEAN)) continue;
            if (frozen == null) frozen = new boolean[16];
            frozen[q] = true;
        }
        if (frozen == null) return 0;
        long seed = Relief.seed();
        double share = GeyserConfig.WILD_PLANTS.get();
        ForestFloor.Patch beds = PlantFields.beds(seed, x0, z0);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int c = 0; c < 256; c++) {
            int dx = c >> 4, dz = c & 15, x = x0 + dx, z = z0 + dz;
            if (!frozen[(dx >> 2) * 4 + (dz >> 2)]) continue;
            double patch = beds.at(dx, dz);
            if (PlantFields.inside(patch, PlantFields.iceShare(6) * share) <= 0) continue;
            BlockState s = chunk.getBlockState(at.set(x, w, z));
            if (!s.is(Blocks.WATER) && !s.is(Blocks.ICE)) continue;
            int g = w - 1;
            while (g > w - 18 && chunk.getBlockState(at.set(x, g, z)).is(Blocks.WATER)) g--;
            int depth = w - g;
            double k = PlantFields.inside(patch, PlantFields.iceShare(depth) * share);
            if (k <= 0) continue;
            BlockState bed = chunk.getBlockState(at.set(x, g, z));
            boolean gravel = bed.is(Blocks.GRAVEL);
            if (!gravel && !bed.is(BlockTags.SAND) && !bed.is(BlockTags.DIRT) && !bed.is(Blocks.CLAY)) continue;
            long h = SeedHash.hash(seed, x, z, ROLLS + 1);
            if (SeedHash.rand01(SeedHash.mix(h + 1)) >= PlantFields.bedThick(k, gravel)) continue;
            double roll = SeedHash.rand01(SeedHash.mix(h + 2));
            if (depth < 6 || SeedHash.rand01(SeedHash.mix(h + 3)) >= 0.3) seagrass(chunk, at, x, z, g, depth > 3 && roll < 0.25);
            else if (!kelp(chunk, at, x, z, g, PlantFields.weedHigh(depth, roll), Blocks.WATER)) continue;
            set++;
        }
        return set;
    }

    /** Whether a block is water with nothing in it: the river's, or the sea's under it at a mouth. */
    private static boolean wet(BlockState s, Block river) {
        return s.is(river) || s.is(Blocks.WATER);
    }

    /** How many blocks the river's water comes down over a dozen round a column, by the network. */
    private static int drop(int x, int z, RiverNetwork.At a) {
        double n = Math.hypot(a.fx(), a.fz());
        if (n < 1e-6) return 0;
        int ox = (int) Math.round(REACH * a.fx() / n), oz = (int) Math.round(REACH * a.fz() / n);
        return Math.abs(level(x - ox, z - oz, a) - level(x + ox, z + oz, a));
    }

    private static int level(int x, int z, RiverNetwork.At own) {
        RiverNetwork.At a = RiverNetwork.at(x, z);
        return (int) Math.floor((a.distance() == Double.MAX_VALUE ? own : a).water());
    }

    // ---------------------------------------------------------------- the dark floor of the sea

    private static final long DEPTHS = 0x44454550L;

    /** What each feature met under the sea grows: 0 nothing of the sea's, 1 seagrass, 2 kelp, coral or sea pickles; asked once a feature. */
    private static final Map<PlacedFeature, Integer> SEA_PLANTS = Collections.synchronizedMap(new IdentityHashMap<>());

    /**
     * Whether one of the sea biomes' own plants is kept off a floor too deep for light. The game's seas are thirty blocks
     * deep and its biomes strew their plants at any depth; this world's go down over a hundred, and coral reefs stood on
     * the floor of the abyss. Asked of a placement the biome let through ({@code BiomeFilterMixin}), which is dropped, so
     * a coral is never cut in half at a chunk's edge and no other feature's dice change.
     */
    public static boolean tooDark(PlacementContext context, BlockPos pos) {
        WorldGenLevel level = context.getLevel();
        int depth = level.getSeaLevel() - pos.getY();
        if (depth <= PlantFields.DIM || !WorldgenRevision.has(WorldgenRevision.WILD_PLANTS)) return false;
        PlacedFeature f = context.topFeature().orElse(null);
        if (f == null) return false;
        Integer kind = SEA_PLANTS.get(f);
        if (kind == null) SEA_PLANTS.put(f, kind = seaPlant(f));
        if (kind == 0 || !on(level.getLevel())) return false;
        double roll = SeedHash.rand01(SeedHash.hash(level.getSeed() ^ pos.getY(), pos.getX(), pos.getZ(), DEPTHS));
        return roll >= PlantFields.seaKeeps(depth, kind == 1);
    }

    private static int seaPlant(PlacedFeature f) {
        int[] kind = {0};
        f.getFeatures().forEach(c -> {
            Feature<?> g = c.feature();
            if (g == Feature.SEAGRASS) kind[0] = Math.max(kind[0], 1);
            if (g == Feature.KELP || g == Feature.SEA_PICKLE || g == Feature.CORAL_TREE || g == Feature.CORAL_CLAW || g == Feature.CORAL_MUSHROOM) kind[0] = 2;
        });
        return kind[0];
    }

    /** What has been grown and what it cost since it was last asked, as one line. */
    public static String summaryAndReset() {
        long n = CHUNKS.sumThenReset();
        if (n == 0) return "";
        double per = 1.0 / n;
        return String.format(Locale.ROOT, "; wild plants over %d chunks: %.1f on the land, %.2f blocks of bushes, %.1f under water a chunk; %.3f ms a chunk",
                n, LAND.sumThenReset() * per, BUSH.sumThenReset() * per, WEED.sumThenReset() * per, NANOS.sumThenReset() * per / 1e6);
    }
}
