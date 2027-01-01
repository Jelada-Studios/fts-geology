// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Soil that shows what it weathered out of: red laterite over basalt and other iron-rich rock, thin
 * pale rendzina over limestone and marble, leached podzol over granite. Appearance only.
 *
 * <p>Only named rock counts. {@code RockTypes.classify} calls plain stone plutonic, which would turn
 * every hillside into podzol, so plain stone paints nothing. The feature runs everywhere, at a third of its
 * density in the quiet country where the only named rock is the generator's own granite, diorite, calcite and
 * dripstone, and in full near an active boundary or over a plume.</p>
 *
 * <p>Every column reads its own parent rock, and where the feature runs at all comes from stress
 * interpolated between the chunk corners, so a soil patch never ends on a chunk border.</p>
 *
 * <p>In worlds made since {@link WorldgenRevision#GREENER_GROUND} the soil lies as real soil does, under its turf: the
 * grass and what grows on it are left, and the colour goes into the blocks under it, to be seen in a cutting or a bank;
 * the top is painted only where it is bare or steep. The climate has its say as well as the rock (see {@link Kind}).
 * Before, the top block was painted, and a meadow came out patched with terracotta and calcite.</p>
 */
public final class SoilProfile {

    private SoilProfile() {}

    /** How deep under the surface to look for the parent rock before giving up. */
    private static final int PROBE_DEPTH = 12;

    /** Setting strength where soil starts to show, the deep structure's own floor, and where it is full. */
    private static final double GATE_MIN = 0.25, GATE_FULL = 0.40;

    private static final long SALT = 0x7A43E1C95D2F6B08L;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private enum Soil { NONE, LATERITE, RENDZINA, PODZOL }

    /** Paints this chunk's soil where the rock under it has anything to say. */
    public static void generate(WorldGenLevel level, ChunkPos cp) {
        // TFC lays its own rock and soil; the mod does not lay a second geology under it.
        if (TfcCompat.active()) return;
        if (!GeyserConfig.SOIL_FROM_BEDROCK.get()) return;

        ServerLevel model = level.getLevel();
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        // Four corners, shared with the neighbouring chunks, so the area this runs in has no edge.
        double s00 = setting(model, x0, z0);
        double s10 = setting(model, x0 + 16, z0);
        double s01 = setting(model, x0, z0 + 16);
        double s11 = setting(model, x0 + 16, z0 + 16);
        // A geothermal basin's floor is the basin's to paint: red earth between its sinter flats made a patchwork.
        double b00 = GeothermalBasin.basin(model, x0, z0);
        double b10 = GeothermalBasin.basin(model, x0 + 16, z0);
        double b01 = GeothermalBasin.basin(model, x0, z0 + 16);
        double b11 = GeothermalBasin.basin(model, x0 + 16, z0 + 16);
        long seed = level.getSeed() ^ SALT;
        // Worlds made since: the soil's colour under its grass, by the climate as well as the rock. Before: over it.
        boolean underGrass = WorldgenRevision.has(WorldgenRevision.GREENER_GROUND) && GeyserConfig.SOIL_UNDER_GRASS.get();
        ColumnClimate.At[] climate = underGrass ? ColumnClimate.corners(model, x0, z0) : null;
        boolean craters = !ExplosionCraters.touching(model, x0, z0, x0 + 15, z0 + 15).isEmpty();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                double s = Mth.lerp(dz / 16.0, Mth.lerp(dx / 16.0, s00, s10), Mth.lerp(dx / 16.0, s01, s11));
                double b = Mth.lerp(dz / 16.0, Mth.lerp(dx / 16.0, b00, b10), Mth.lerp(dx / 16.0, b01, b11));
                if (b > GeothermalBasin.FLOOR_MIN) continue;
                int x = x0 + dx, z = z0 + dz;
                // An old explosion crater's rubble is its own (EXPLOSION_CRATERS).
                if (craters && ExplosionCraters.claims(model, x, z)) continue;
                RandomSource rng = RandomSource.create(SeedHash.columnSeed(seed, x, z));
                // A third of the ground's patches in quiet country, rising over the gate band to all of them. The
                // patches thin by standing higher on their own field, so each one shrinks to its core: thinned
                // column by column a patch was a sprinkle of single blocks, and thinned a cell at a time its edge
                // ran straight along the cell's, which is a chunk border.
                double gate = Mth.clamp(QUIET_SHARE + (s - GATE_MIN) / (GATE_FULL - GATE_MIN), QUIET_SHARE, 1.0);

                // Patches on two scales, leaving about half the ground as ordinary soil.
                double n = ValueNoise.noise(x, z, 21.0) + 0.5 * ValueNoise.noise(x + 8192, z - 8192, 7.0);
                // A short feathered ramp: a patch is solid inside and frays only at its very edge. The ramp used to
                // span most of the patch, and the patch came out as a sprinkle of single blocks.
                double keep = (n - PATCH_CUT - QUIET_CUT * (1.0 - gate)) / 0.05;
                if (keep <= 0.0 || (keep < 1.0 && rng.nextDouble() > keep)) continue;

                if (underGrass) paintUnder(level, x, z, ColumnClimate.blend(climate, dx, dz));
                else paint(level, x, z);
            }
        }
    }

    /**
     * The soil laid at a column of a loaded world, by the name of its kind (see {@link Kind}; the API's own names), or
     * null where none is: the same choice the painting makes, by the rock read down the column, the climate and the
     * patch field. In worlds made before {@link WorldgenRevision#GREENER_GROUND} the climate does not count, as it did
     * not when they were painted.
     */
    public static String kindAt(ServerLevel level, int x, int z) {
        if (TfcCompat.active() || !GeyserConfig.SOIL_FROM_BEDROCK.get()) return null;
        if (GeothermalBasin.basin(level, x, z) > GeothermalBasin.FLOOR_MIN) return null;
        double gate = Mth.clamp(QUIET_SHARE + (setting(level, x, z) - GATE_MIN) / (GATE_FULL - GATE_MIN), QUIET_SHARE, 1.0);
        double n = ValueNoise.noise(x, z, 21.0) + 0.5 * ValueNoise.noise(x + 8192, z - 8192, 7.0);
        if (n - PATCH_CUT - QUIET_CUT * (1.0 - gate) <= 0.0) return null;
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return null;
        Soil soil = probe(level, x, g, z);
        if (soil == Soil.NONE) return null;
        boolean underGrass = WorldgenRevision.has(WorldgenRevision.GREENER_GROUND) && GeyserConfig.SOIL_UNDER_GRASS.get();
        if (!underGrass) return switch (soil) {
            case LATERITE -> Kind.LATERITE.name();
            case RENDZINA -> Kind.RENDZINA.name();
            default -> Kind.PODZOL.name();
        };
        ColumnClimate.At c = ColumnClimate.at(level, x, z);
        return kind(soil, c.yearAt(g, level.getSeaLevel()), c.humidity()).name();
    }

    /** The share of the painting that runs in quiet country, away from any boundary or plume. */
    private static final double QUIET_SHARE = 0.35;

    /**
     * Where the patch field turns to soil at full strength, and how much higher it has to stand as the gate closes: at
     * the quiet share, a third of the ground the full field paints.
     */
    private static final double PATCH_CUT = 0.14, QUIET_CUT = 0.615;

    /** How active the ground is here: boundary stress, or a plume's strength, whichever is more. */
    private static double setting(ServerLevel model, int x, int z) {
        PlateSample p = TectonicMap.sampleCached(model, x, z);
        double boundary = p.faultType() == FaultType.INTERIOR ? 0.0 : p.stress();
        return Math.max(boundary, HotspotMap.plumeStrength(model, x, z));
    }

    /** What the rock under this column is, read through whatever soil is lying on it. */
    private static Soil probe(LevelReader level, int x, int g, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = g; y > g - PROBE_DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            if (isCover(s)) continue;                  // still in the soil and loose stuff
            return parentRock(s);                      // the first real rock down there
        }
        return Soil.NONE;
    }

    /** Soil, sand and gravel: what sits ON the rock rather than being it. */
    private static boolean isCover(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.CLAY) || s.is(Blocks.MUD) || s.is(Blocks.PODZOL)
                || s.is(Blocks.COARSE_DIRT) || s.is(BlockTags.TERRACOTTA)
                || s.is(BlockTags.SNOW) || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)
                || TerrainProbe.isVegetation(s);
    }

    /**
     * The soil a given rock weathers into. Only named rock gets an answer; see the class note for
     * why plain stone deliberately does not.
     */
    private static Soil parentRock(BlockState s) {
        // Iron-rich: the iron oxidises and stains the ground red. Not tuff: ash weathers to a dark andosol, and as
        // laterite it painted every arc, where the rock is mostly ash, red.
        if (s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE)
                || s.is(ModBlocks.GABBRO.get()) || s.is(ModBlocks.PERIDOTITE.get())
                || s.is(ModBlocks.SERPENTINITE.get())) {
            return Soil.LATERITE;
        }
        // Carbonate: a thin, pale, alkaline soil that never gets deep.
        if (s.is(Blocks.CALCITE) || s.is(Blocks.DRIPSTONE_BLOCK)
                || s.is(ModBlocks.TRAVERTINE.get()) || s.is(ModBlocks.MARBLE.get())
                || s.is(ModBlocks.SINTER.get())) {
            return Soil.RENDZINA;
        }
        // Felsic and silica-rich: acid, leached, and poor.
        if (s.is(Blocks.GRANITE) || s.is(ModBlocks.RHYOLITE.get())
                || s.is(ModBlocks.QUARTZITE.get()) || s.is(ModBlocks.CHERT.get())) {
            return Soil.PODZOL;
        }
        return Soil.NONE;
    }

    /** One column of soil, if there is soil there and named rock under it. */
    private static void paint(WorldGenLevel level, int x, int z) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return;    // a lake bed is not a soil profile
        // Nor a caldera's floor, which is ash and altered rock; see ThermalBiomes.isCaldera.
        if (com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.isCaldera(level.getLevel(), x, z)) return;

        BlockPos at = new BlockPos(x, g, z);
        BlockState here = level.getBlockState(at);
        // Only actual soil is repainted. Sand, gravel, bare rock and everything the mod has already
        // laid down are left exactly as they are - this is a soil colour, not a resurfacing.
        if (!here.is(BlockTags.DIRT)) return;
        if (EruptionHandler.isPlayerPlaced(here)) return;

        Soil soil = probe(level, x, g, z);
        if (soil == Soil.NONE) return;

        BlockState put = block(soil, x, z).defaultBlockState();
        // Plants cannot stand on terracotta or calcite, and no shape update will knock them off.
        if (!put.is(BlockTags.DIRT)) TerrainProbe.clearGroundCover(level, x, g, z, 2);
        level.setBlock(at, put, FLAGS);
    }

    /**
     * What the soil comes to under a climate. Red laterite is the tropics' soil, made where it is hot and wet enough for
     * the rock to rot through; over the same basalt a temperate or cold country has an ordinary brown earth. A podzol
     * shows at the top only where it is cool and wet, under conifers; where it is hot and dry, granite crumbles to a
     * coarse gravelly grus instead. A rendzina is the same everywhere: thin, dark, under turf, the white rock just below.
     */
    private enum Kind { LATERITE, BROWN_EARTH, RENDZINA, PODZOL, GRUS, LEACHED }

    /** Mean yearly temperatures, degrees, and the climate's humidity, -1 to 1, the soils above form in. */
    private static final double LATERITE_WARMTH = 18.0, LATERITE_WET = -0.35;
    private static final double PODZOL_COOLEST = 0.0, PODZOL_WARMEST = 12.0, PODZOL_WET = -0.05;
    private static final double GRUS_WARMTH = 15.0, GRUS_DRY = -0.2;

    private static Kind kind(Soil soil, double year, double humidity) {
        return switch (soil) {
            case LATERITE -> year >= LATERITE_WARMTH && humidity > LATERITE_WET ? Kind.LATERITE : Kind.BROWN_EARTH;
            case RENDZINA -> Kind.RENDZINA;
            case PODZOL -> year >= PODZOL_COOLEST && year <= PODZOL_WARMEST && humidity > PODZOL_WET ? Kind.PODZOL
                    : year >= GRUS_WARMTH && humidity < GRUS_DRY ? Kind.GRUS : Kind.LEACHED;
            default -> null;
        };
    }

    /**
     * One column of soil the way the ground holds it: under its turf. The grass and what grows on it stay; the soil's
     * colour goes into the few blocks under it, where a cutting, a bank or a river shows it. The top is painted only
     * where it is bare already -- earth, coarse earth -- or too steep to hold its turf, where real soil shows too.
     */
    private static void paintUnder(WorldGenLevel level, int x, int z, ColumnClimate.At climate) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return;
        if (com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.isCaldera(level.getLevel(), x, z)) return;
        BlockPos at = new BlockPos(x, g, z);
        BlockState here = level.getBlockState(at);
        if (!here.is(BlockTags.DIRT)) return;
        if (EruptionHandler.isPlayerPlaced(here)) return;
        Soil soil = probe(level, x, g, z);
        if (soil == Soil.NONE) return;
        Kind kind = kind(soil, climate.yearAt(g, level.getSeaLevel()), climate.humidity());
        int r = Mth.clamp((int) Math.floor(5.0 + 5.0 * ValueNoise.noise(x + 4096, z + 4096, 5.0)), 0, 9);

        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int d = 1; d <= 3; d++) {
            BlockState s = level.getBlockState(m.set(x, g - d, z));
            if (!s.is(Blocks.DIRT) && !s.is(Blocks.COARSE_DIRT) && !s.is(Blocks.ROOTED_DIRT)) break;
            Block put = under(kind, r, d);
            if (put != null) level.setBlock(m, put.defaultBlockState(), FLAGS);
        }

        boolean bare = here.is(Blocks.DIRT) || here.is(Blocks.COARSE_DIRT) || here.is(Blocks.ROOTED_DIRT) || steep(level, x, g, z);
        Block top = bare ? bareTop(kind, soil, x, z, r) : turfTop(kind, r);
        if (top == null) return;
        BlockState put = top.defaultBlockState();
        if (!put.is(BlockTags.DIRT)) TerrainProbe.clearGroundCover(level, x, g, z, 2);
        level.setBlock(at, put, FLAGS);
    }

    /** What lies {@code d} blocks under the top, or null to leave the earth there. */
    private static Block under(Kind kind, int r, int d) {
        return switch (kind) {
            case LATERITE -> r < 5 ? Blocks.RED_TERRACOTTA : r < 8 ? Blocks.TERRACOTTA : Blocks.BROWN_TERRACOTTA;
            case BROWN_EARTH, PODZOL -> r < 4 ? Blocks.COARSE_DIRT : null;
            // A hand's depth of dark earth, then the rock.
            case RENDZINA -> d == 1 ? null : Blocks.CALCITE;
            case GRUS -> Blocks.COARSE_DIRT;
            case LEACHED -> r < 5 ? Blocks.COARSE_DIRT : null;
        };
    }

    /** The top where it was bare or steep. */
    private static Block bareTop(Kind kind, Soil soil, int x, int z, int r) {
        return switch (kind) {
            case BROWN_EARTH -> Blocks.COARSE_DIRT;
            case GRUS -> r < 7 ? Blocks.COARSE_DIRT : Blocks.GRAVEL;
            default -> block(soil, x, z);
        };
    }

    /** The top where turf stands on it: left, but for a cool wet forest's podzol and a dry country's grus, in patches. */
    private static Block turfTop(Kind kind, int r) {
        return switch (kind) {
            case PODZOL -> r < 5 ? Blocks.PODZOL : null;
            case GRUS -> r < 6 ? Blocks.COARSE_DIRT : null;
            default -> null;
        };
    }

    /** A column standing two blocks or more over a neighbour: a bank or a scar its turf does not hold on. */
    private static boolean steep(WorldGenLevel level, int x, int g, int z) {
        boolean own = WorldgenRevision.has(WorldgenRevision.CLEAN_FLANKS)
                && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        for (int[] o : SIDES) {
            if (own && (x + o[0] >> 4 != x >> 4 || z + o[1] >> 4 != z >> 4)) {
                if (dropsOver(level, x, g, z, o)) return true;
                continue;
            }
            int n = TerrainProbe.groundY(level, x + o[0], z + o[1]);
            if (n != Integer.MIN_VALUE && g - n >= 2) return true;
        }
        return false;
    }

    /**
     * {@link #steep} towards a column over the chunk's edge (CLEAN_FLANKS), told without reading it. The next chunk may not
     * have its volcano yet: a flank raised here stood tens of blocks over the bare country there, and the last column
     * before the edge was painted as a bank, a line of bare earth down a green flank. Where the column stands as the
     * terrain's function lays it, so does the one over the edge, and its height comes off the function. Where something
     * has been built on it, a volcano most of all, the slope is taken to run on over the edge as it comes to it.
     */
    private static boolean dropsOver(WorldGenLevel level, int x, int g, int z, int[] o) {
        if (Math.abs(com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.ground(x, z) - g) <= 1) {
            return g - com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.ground(x + o[0], z + o[1]) >= 2;
        }
        int behind = TerrainProbe.groundY(level, x - o[0], z - o[1]);
        return behind != Integer.MIN_VALUE && behind - g >= 2;
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static Block block(Soil soil, int x, int z) {
        // A slow field picks the block, not a die a column at a time: the patch is a few blobs of colour a handful of
        // blocks across, not confetti.
        int r = Mth.clamp((int) Math.floor(5.0 + 5.0 * ValueNoise.noise(x + 4096, z + 4096, 5.0)), 0, 9);
        return switch (soil) {
            // Red earth: red terracotta leads, the browner blocks break it up.
            case LATERITE -> r < 5 ? Blocks.RED_TERRACOTTA
                    : r < 7 ? Blocks.TERRACOTTA
                    : r < 9 ? Blocks.BROWN_TERRACOTTA
                    : Blocks.COARSE_DIRT;
            // Pale and thin, with the parent carbonate showing through where it is thinnest.
            case RENDZINA -> r < 3 ? Blocks.COARSE_DIRT
                    : r < 7 ? Blocks.CALCITE
                    : Blocks.WHITE_TERRACOTTA;
            // Leached: the grey-brown horizon of a podzol, over stony ground.
            case PODZOL -> r < 6 ? Blocks.PODZOL
                    : r < 8 ? Blocks.COARSE_DIRT
                    : Blocks.GRAVEL;
            default -> Blocks.DIRT;
        };
    }
}
