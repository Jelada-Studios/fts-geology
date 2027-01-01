// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.quake.QuakeQuiet;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability;
import com.jeladastudios.ftsgeology.tectonics.ThermalBiomes;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.relief.Simplex;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The ground a geyser basin stands on. The sinter flat is the floor of the whole basin, as at Norris
 * or the Upper Geyser Basin, and the pools sit in it.
 *
 * <p>The floor is a function of how deep inside a basin a column is, not a hull around spring
 * cores, which would need a saved record of every core placed.</p>
 *
 * <p>{@link HotspotMap#basinStrength} ends in {@code getBaseHeight}, so it is sampled at the four
 * chunk corners, shared with neighbouring chunks, and interpolated per column. That also gives a
 * ramp at the edge rather than a chunk-aligned wall. Each column rolls its own dice, so the floor
 * comes out the same whichever chunk is built first.</p>
 */
public final class GeothermalBasin {

    private GeothermalBasin() {}

    /** Below this share of plume strength there is no basin; the same gate {@link HotspotSigns} uses. */
    private static final double PLUME_THRESHOLD = 0.12;

    /** Where the floor starts appearing at all, as a fraction of basin depth. */
    static final double FLOOR_MIN = 0.30;

    /** Where it becomes continuous. Between the two it thins out, so the edge is a fade. */
    private static final double FLOOR_FULL = 0.60;

    /**
     * The most a column may differ from its neighbour and still count as floor, so the paint does
     * not climb valley sides.
     */
    private static final int MAX_STEP = 2;

    private static final long SALT = 0x2C9D71E4A35B08F7L;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Paints this chunk's share of the basin floor, if it is standing in one. */
    public static void generate(WorldGenLevel level, ChunkPos cp) {
        if (!GeyserConfig.HOTSPOTS_ENABLED.get()) return;

        ServerLevel model = level.getLevel();
        int mx = cp.getMiddleBlockX(), mz = cp.getMiddleBlockZ();
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        // A relief rift's crack (RIFT_FIELDS, round 173): its heat falls off within a few blocks of the crack, too
        // fast for the corners, so it is read column by column and laid with its own palette (see paintRift); the
        // corners then carry only the plume's and the other boundaries' heat.
        boolean crack = riftFields() && (crackHeat(x0, z0) > 0 || crackHeat(x0 + 16, z0) > 0
                || crackHeat(x0, z0 + 16) > 0 || crackHeat(x0 + 16, z0 + 16) > 0);
        // A large volcano's footprint is its own ground, not a basin floor, except a caldera's floor. The edge of that
        // ground is asked about column by column below; only a chunk well inside it is skipped whole. A crack's ground
        // stops at the mountain itself, not at the edge of its apron: a rift running past a big cone a kilometre off
        // was bare of any sign for all of the apron's width.
        double margin = crack ? com.jeladastudios.ftsgeology.volcano.VolcanoField.bodyMargin(model, mx, mz)
                : com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(model, mx, mz);
        if (margin < -VOLCANO_FADE - 16 && !com.jeladastudios.ftsgeology.volcano.VolcanoField.onCalderaFloor(model, mx, mz)) return;
        CHUNKS[crack ? 1 : 0].increment();
        if (riftFields()) CHUNKS[2].increment();
        // Four corners, not 256 columns and not one centre. See the class note.
        double s00 = crack ? besidesRift(model, x0, z0) : basin(model, x0, z0);
        double s10 = crack ? besidesRift(model, x0 + 16, z0) : basin(model, x0 + 16, z0);
        double s01 = crack ? besidesRift(model, x0, z0 + 16) : basin(model, x0, z0 + 16);
        double s11 = crack ? besidesRift(model, x0 + 16, z0 + 16) : basin(model, x0 + 16, z0 + 16);
        if (!crack && Math.max(Math.max(s00, s10), Math.max(s01, s11)) <= FLOOR_MIN) return;

        // The ground of the whole chunk in one pass, so the flatness test below is free rather than
        // trebling the number of height queries.
        int[] ground = new int[256];
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                ground[dx * 16 + dz] = StepClear.bareY(level, x0 + dx, z0 + dz);
            }
        }

        long seed = level.getSeed() ^ SALT;
        // Not on a named mountain's own body or its snow (round 186, see NamedMountain): its valleys keep their basins.
        NamedMountain mountain = NamedMountain.near(mx, mz);
        boolean craters = !ExplosionCraters.touching(model, x0, z0, x0 + 15, z0 + 15).isEmpty();
        // Which of the chunk's columns the basin reached and which it laid (HOT_SLOPES), for the trunks left standing
        // on soil among the deposit; the chunk's own columns only, so the answer is the same whichever chunk comes first.
        byte[] state = hotSlopes() ? new byte[256] : null;
        int painted = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                double u = dx / 16.0, v = dz / 16.0;
                double s = Mth.lerp(v, Mth.lerp(u, s00, s10), Mth.lerp(u, s01, s11));
                int x = x0 + dx, z = z0 + dz;
                if (mountain != null && (s > FLOOR_MIN || crack) && mountain.heatOff(level, x, ground[dx * 16 + dz], z)) continue;
                // An old explosion crater's rubble and water are its own (EXPLOSION_CRATERS).
                if (craters && ExplosionCraters.claims(model, x, z)) continue;
                if (crack) {
                    double rh = crackHeat(x, z);
                    if (rh > s) {
                        RandomSource rng = RandomSource.create(SeedHash.columnSeed(seed, x, z));
                        if (paintRift(level, model, x, z, ground, dx, dz, rh, rng)) painted++;
                        continue;
                    }
                }
                if (s <= FLOOR_MIN) continue;
                // Acid ground (ACID_GROUND): its own dice, so the rest of the floor rolls as it did; laid whole, no thinning.
                if (state != null) state[dx * 16 + dz] = OPEN;
                if (s >= ACID_DEPTH && acid(model, x, z) && isFloor(ground, dx, dz) && volcanoClearance(model, x, z) >= 1.0) {
                    if (paintAcid(level, x, z, ground[dx * 16 + dz])) {
                        painted++;
                        CHUNKS[3].increment();
                        if (state != null) state[dx * 16 + dz] = LAID_HERE;
                    }
                    continue;
                }
                RandomSource rng = RandomSource.create(SeedHash.columnSeed(seed, x, z));
                // Thins out towards the rim instead of ending on a line, the way the sterile halo
                // around a single spring already does.
                double keep = (s - FLOOR_MIN) / (FLOOR_FULL - FLOOR_MIN);
                // And out along a large volcano's circle, so the floor does not end on a chunk edge there.
                keep *= volcanoClearance(model, x, z);
                if (keep < 1.0 && rng.nextDouble() > keep) continue;
                if (!isFloor(ground, dx, dz)) {
                    // Too steep for the floor: a slope's own ground (HOT_SLOPES).
                    if (state != null && paintSlope(level, x, z, ground[dx * 16 + dz], rng)) {
                        painted++;
                        state[dx * 16 + dz] = LAID_HERE;
                    }
                    continue;
                }
                if (paint(level, x, z, ground[dx * 16 + dz], s, rng)) {
                    painted++;
                    if (crack) RIFT[6].increment();
                    else CHUNKS[3].increment();
                    if (state != null) state[dx * 16 + dz] = LAID_HERE;
                }
            }
        }
        // A trunk the dice or the water left on its soil, with the deposit all round it, dies with the rest (HOT_SLOPES).
        if (state != null && DeadTrees.on()) {
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    if (state[dx * 16 + dz] != OPEN || !surrounded(state, dx, dz)) continue;
                    if (crustUnderTrunk(level, x0 + dx, z0 + dz, ground[dx * 16 + dz])) painted++;
                }
            }
        }
        if (painted > 0) {
            GeysersMod.LOGGER.debug("Geothermal basin floor at {},{}: {} columns", x0, z0, painted);
        }
    }

    /** How far past a large volcano's mountain the painted ground reaches its full share. */
    static final int VOLCANO_FADE = 24;

    /**
     * 0 on a large volcano's own ground, 1 from {@link #VOLCANO_FADE} blocks past its mountain, a ramp between; a
     * caldera's floor is painted like any basin.
     */
    static double volcanoClearance(ServerLevel level, int x, int z) {
        double margin = com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, x, z);
        if (margin >= VOLCANO_FADE + 8) return 1.0;
        if (com.jeladastudios.ftsgeology.volcano.VolcanoField.onCalderaFloor(level, x, z)) return 1.0;
        return Mth.clamp((margin - 8) / VOLCANO_FADE, 0.0, 1.0);
    }

    /** As {@link #volcanoClearance}, out from a large volcano's mountain rather than its apron: a rift crack's ground. */
    static double bodyClearance(ServerLevel level, int x, int z) {
        double margin = com.jeladastudios.ftsgeology.volcano.VolcanoField.bodyMargin(level, x, z);
        if (margin >= VOLCANO_FADE + 8) return 1.0;
        if (com.jeladastudios.ftsgeology.volcano.VolcanoField.onCalderaFloor(level, x, z)) return 1.0;
        return Mth.clamp((margin - 8) / VOLCANO_FADE, 0.0, 1.0);
    }

    /**
     * How deep inside a basin this column sits, 0 outside one. Mirrors the first branch of
     * {@link HotspotMap#basinStrength}: a thermal biome is a basin by itself, but the seed grid needs
     * a plume under it.
     */
    /**
     * Whether a column is on a geothermal basin's floor, which its springs crust over with sinter: the surface rule's
     * test. Beside a relief rift's crack (RIFT_FIELDS) only the plume's and the other boundaries' basins count, as the
     * crack's ground is laid in patches by {@link #paintRift}; counted with the crack's heat the rule laid a white
     * sheet of sinter and crust over all of the basin biome's band, twenty blocks either side (round 173).
     */
    public static boolean onFloor(ServerLevel level, int x, int z) {
        if (!riftFields()) return basin(level, x, z) > FLOOR_MIN;
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(x, z);
        Double hit = BESIDES_CACHE.get(key);
        if (hit == null) {
            hit = besidesRift(level, x, z);
            if (!com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntAt(x, z)) BESIDES_CACHE.put(key, hit);
        }
        return hit > FLOOR_MIN || yellowstone(level, x, z) > FLOOR_MIN;
    }

    /** Whether the ground here is hot enough for a basin to bare it and crust it over: no wood grows on it. */
    public static boolean hot(ServerLevel level, int x, int z) {
        return basin(level, x, z) > FLOOR_MIN || onFloor(level, x, z);
    }

    /**
     * How far onto a basin's floor a place is, 0 to 1, for the springs a floor is crowded with. Beside a relief rift's
     * crack (RIFT_FIELDS) by the heat the springs are sited by, full out to some twenty-four blocks: by the basin's
     * depth there were a third as many springs along it once the heat was made to fall off from the crack.
     */
    public static double springFloor(ServerLevel level, int x, int z) {
        // With THERMAL_FIELDS a floor is a field's, beside a crack as elsewhere: the springs between them stand alone.
        double depth = ThermalFields.on(x, z) ? Math.max(besidesRift(level, x, z),
                com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.fieldHeat(x, z)) : riftFields() ? Math.max(besidesRift(level, x, z),
                com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.springHeat(x, z)) : basin(level, x, z);
        // Yellowstone's geyser basins.
        depth = Math.max(depth, yellowstone(level, x, z));
        return Mth.clamp((depth - FLOOR_MIN) / 0.30, 0.0, 1.0);
    }

    private static final com.jeladastudios.ftsgeology.util.ColumnCache<Double> BESIDES_CACHE =
            new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    static double basin(ServerLevel level, int x, int z) {
        // Asked at chunk corners by this and by the soil painting; a corner is shared by four chunks and two askers.
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(x, z);
        Double hit = BASIN_CACHE.get(key);
        if (hit != null) return hit;
        double v = basinUncached(level, x, z);
        // Off the server thread's light tiles (see ThermalBiomes.lookup): answered, not kept.
        if (!com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntAt(x, z)) BASIN_CACHE.put(key, v);
        return v;
    }

    private static final com.jeladastudios.ftsgeology.util.ColumnCache<Double> BASIN_CACHE =
            new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    public static void clear() {
        ThermalFields.clear();
        BASIN_CACHE.clear();
        BESIDES_CACHE.clear();
    }

    private static double basinUncached(ServerLevel level, int x, int z) {
        double p = ThermalBiomes.strength(level, x, z);
        if (p >= 0.8) return p;          // Terralith's Yellowstone and friends, free of charge

        // The geothermal fields (THERMAL_FIELDS): over an arc or a ridge as over a plume, and on a rift's crack.
        if (ThermalFields.on(x, z)) {
            return Math.max(ThermalFields.depth(x, z), Math.max(crackHeat(x, z), yellowstone(level, x, z)));
        }
        double plume = HotspotMap.sample(level, x, z).strength() <= PLUME_THRESHOLD
                ? 0.0
                : HotspotMap.basinStrength(level, x, z);

        // Yellowstone's geyser basins: a continental hot spot's, laid out as on the real map.
        return Math.max(Math.max(plume, boundary(level, x, z)),
                yellowstone(level, x, z));
    }

    /**
     * Geothermal ground along a spreading ridge or subduction arc, as opposed to over a plume.
     * Collision and transform boundaries get hot springs but no basin floor, having no shallow heat
     * source. Sampled at the chunk corners through the quart-cached tectonic map.
     */
    private static double boundary(ServerLevel level, int x, int z) {
        return GeothermalSuitability.boundaryHeat(level, x, z);
    }

    // === A relief rift's crack (RIFT_FIELDS, round 173) ======================

    /** How much of the ground beside a crack is altered against its heat: all of it from 0.77 up, half at 0.38. */
    private static final double COVER = 1.3;

    /** The heat over which a crack's ground may be the white flat: some twelve blocks from its edge, in a field. */
    private static final double WHITE_HEAT = 0.62;

    /** The heat over which its runoff grows mats: some thirty blocks; further out the ground is only bleached. */
    private static final double MAT_HEAT = 0.4;

    /** Counted for the cost readout: columns beside a crack asked, left uncovered, refused as not flat, painted. */
    private static final java.util.concurrent.atomic.LongAdder[] RIFT = {new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder()};

    /** Chunks asked without a crack, with one, in a world with the rift fields; columns painted off a crack. */
    private static final java.util.concurrent.atomic.LongAdder[] CHUNKS = {new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder()};

    /** Blocks laid beside a crack: white flat, mud, mats, crust, other. */
    private static final java.util.concurrent.atomic.LongAdder[] LAID = {new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder()};

    public static String riftSummary() {
        return String.format(java.util.Locale.ROOT, "basin chunks: %d without a crack, %d with one (%d in a rift-field world), %d columns painted off a crack;"
                        + " crack columns: %d asked, %d left by the patches, %d by a volcano, %d not flat, %d refused, %d painted"
                        + " (white %d, mud %d, mats %d, crust %d, other %d); %d painted by a plume beside a crack",
                CHUNKS[0].sum(), CHUNKS[1].sum(), CHUNKS[2].sum(), CHUNKS[3].sum(),
                RIFT[0].sum(), RIFT[1].sum(), RIFT[4].sum(), RIFT[2].sum(), RIFT[5].sum(), RIFT[3].sum(),
                LAID[0].sum(), LAID[1].sum(), LAID[2].sum(), LAID[3].sum(), LAID[4].sum(), RIFT[6].sum());
    }

    /** For trying it out (round 173): what makes a column's basin depth, for the debug command. */
    public static String explain(ServerLevel level, int x, int z) {
        var plate = com.jeladastudios.ftsgeology.tectonics.TectonicMap.sampleCached(level, x, z);
        double[] c = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(x, z, 80);
        var v = com.jeladastudios.ftsgeology.volcano.VolcanoField.nearestLarge(level, x, z);
        String vs = v == null ? "no large volcano" : String.format(java.util.Locale.ROOT,
                "large volcano %s M%d at %d,%d base %d summit %d, reach %d body %d, %s, %s, age %.2f",
                v.type(), v.magnitude(), v.x(), v.z(), v.baseY(), v.summitY(), v.reach(), v.edificeReach(), v.setting(), v.activity(), v.age());
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", vs);
        return String.format(java.util.Locale.ROOT,
                "basin at %d,%d: %.3f (thermal biome %.3f, plume %.3f basin %.3f, boundary %.3f: %s stress %.3f, axis heat %.3f,"
                        + " beside the rift %.3f); large volcano margin %.0f, caldera floor %s, clearance %.2f; crack %s",
                x, z, basinUncached(level, x, z), ThermalBiomes.strength(level, x, z), HotspotMap.sample(level, x, z).strength(),
                HotspotMap.basinStrength(level, x, z), boundary(level, x, z), plate.faultType(), plate.stress(),
                com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z), besidesRift(level, x, z),
                com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, x, z),
                com.jeladastudios.ftsgeology.volcano.VolcanoField.onCalderaFloor(level, x, z), volcanoClearance(level, x, z),
                c == null ? "none" : String.format(java.util.Locale.ROOT, "along %.0f off %.1f field %.2f fissure %.2f", c[0], c[1], c[2], c[3]));
    }

    /** Whether the world lays the heat along its rifts' cracks (relief, RIFT_FIELDS). */
    private static boolean riftFields() {
        return com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FIELDS);
    }

    /** The heat beside a rift's crack at a column, 0 off one. */
    private static double crackHeat(int x, int z) {
        return Math.max(0.0, com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z));
    }

    /**
     * Whether a column lies deep enough in a geothermal basin for an old explosion crater (EXPLOSION_CRATERS): beside a
     * relief rift's crack in one of its geothermal fields, or deep in a plume's or another boundary's basin. {@code fast}
     * leaves the thermal biomes out, for the census over kilometres (each asks the biome at the ground).
     */
    static boolean craterGround(ServerLevel level, int x, int z, boolean fast) {
        return craterGround(level, x, z, fast, ExplosionCraters.FIELD_HEAT);
    }

    /** {@link #craterGround}, beside a crack from {@code heat} up: the census counts a basin by a field's hotter core. */
    static boolean craterGround(ServerLevel level, int x, int z, boolean fast, double heat) {
        if (riftFields() && crackHeat(x, z) >= heat) return true;
        double plume = HotspotMap.sample(level, x, z).strength() <= PLUME_THRESHOLD ? 0.0 : HotspotMap.basinStrength(level, x, z);
        if (plume >= ExplosionCraters.PLUME_DEPTH) return true;
        if (ThermalFields.on(x, z)) {
            if (ThermalFields.depth(x, z) >= ExplosionCraters.PLUME_DEPTH) return true;
        } else if (!(riftFields() && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z) >= 0)
                && boundary(level, x, z) >= ExplosionCraters.PLUME_DEPTH) return true;
        return !fast && ThermalBiomes.strength(level, x, z) >= ExplosionCraters.PLUME_DEPTH;
    }

    /** Whether a column is in a geothermal field beside a relief rift's crack, as hot as a crater wants. */
    /** Yellowstone's basins, in the overworld only: the other dimensions share its coordinates, not its ground. */
    private static double yellowstone(ServerLevel level, int x, int z) {
        return net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())
                ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.thermal(x, z) : 0;
    }

    static boolean crackField(int x, int z) {
        return riftFields() && crackHeat(x, z) >= ExplosionCraters.FIELD_HEAT;
    }

    static boolean craterGround(ServerLevel level, int x, int z) {
        return craterGround(level, x, z, false);
    }

    /** A basin's depth at a column without the rift's crack: the thermal biomes, a plume, the other boundaries. */
    private static double besidesRift(ServerLevel level, int x, int z) {
        double p = ThermalBiomes.strength(level, x, z);
        if (p >= 0.8) return p;
        if (ThermalFields.on(x, z)) return ThermalFields.depth(x, z);
        double plume = HotspotMap.sample(level, x, z).strength() <= PLUME_THRESHOLD ? 0.0 : HotspotMap.basinStrength(level, x, z);
        double axis = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z);
        return Math.max(plume, axis >= 0 ? 0.0 : boundary(level, x, z));
    }

    /**
     * One column beside a rift's crack. The ground the steam and the runoff alter, as along the fissures of Krafla and
     * Hengill: patches as much of the ground as the heat is (all of it at the crack, half at twenty-four blocks, a
     * patch here and there at fifty) with the grass between; only flat ground, not the fault's steps or the slopes;
     * the white sinter flat only by the crack in a field ({@link #WHITE_HEAT}); mats, mud and mud pots in the warm
     * runoff nearer than {@link #MAT_HEAT}; crust, bleached soil and gravel everywhere. Before, the sinter flat of a
     * plume's basin was laid along the whole band, a white sheet over the crack, its steps and its slopes. Off a
     * large volcano's mountain only, not its apron: a rift a kilometre past a big cone was bare for the apron's width.
     */
    private static boolean paintRift(WorldGenLevel level, ServerLevel model, int x, int z, int[] ground, int dx, int dz,
                                     double heat, RandomSource rng) {
        RIFT[0].increment();
        if (heat < 0.06) return false;
        // Acid ground near the crack (ACID_GROUND): laid whole, not in patches, on flat ground off a volcano's mountain.
        if (heat >= ACID_HEAT && acid(model, x, z)) {
            if (bodyClearance(model, x, z) < 1.0 || !isFlat(ground, dx, dz)) return false;
            if (paintAcid(level, x, z, ground[dx * 16 + dz])) {
                RIFT[3].increment();
                return true;
            }
            return false;
        }
        if (!riftCover(x, z, heat, rng)) {
            RIFT[1].increment();
            return false;
        }
        if (rng.nextDouble() > bodyClearance(model, x, z)) {
            RIFT[4].increment();
            return false;
        }
        if (!isFlat(ground, dx, dz)) {
            RIFT[2].increment();
            return false;
        }
        RIFT[5].increment();
        int g = ground[dx * 16 + dz];
        if (level instanceof ServerLevel live && QuakeQuiet.isQuiet(live, x, z)) return false;
        if (g <= level.getSeaLevel()) return false;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return false;
        BlockPos at = new BlockPos(x, g, z);
        BlockState here = level.getBlockState(at);
        if (here.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(here)) return false;
        if (HotSpringShape.isCrust(here) || isBasinFloor(here) || here.is(ModBlocks.SINTER.get())) return false;
        if (HotspotSigns.volcanic(here)) return false;
        // A volcano's apron keeps its tephra: black sand, and the ash laid over the soil.
        if (here.is(ModBlocks.VOLCANIC_BLACK_SAND.get()) || level.getBlockState(at.above()).is(ModBlocks.VOLCANIC_ASH.get())) return false;
        RIFT[5].decrement();
        RIFT[3].increment();
        StepClear.cover(level, x, g, z, 2);
        Block b = riftBlock(model, x, z, heat, rng);
        // A tree on the white flat dies (DEAD_TREES): the deposit under its trunk, not the flat's gravel or calcite.
        if (RIFT_WHITE.get()[0] && DeadTrees.on() && !DeadTrees.killsTree(b.defaultBlockState())
                && level.getBlockState(at.above()).is(net.minecraft.tags.BlockTags.LOGS)) b = deposit(model, x, z);
        if (b == ModBlocks.SINTER.get() || b == ModBlocks.TRAVERTINE.get() || b == Blocks.CALCITE) LAID[0].increment();
        else if (b == Blocks.MUD || b == ModBlocks.MUD_POT.get()) LAID[1].increment();
        else if (b == ModBlocks.SINTER_CRUST.get()) LAID[3].increment();
        else if (b == ModBlocks.MICROBIAL_MAT_BROWN.get() || b == ModBlocks.MICROBIAL_MAT_YELLOW.get()
                || b == ModBlocks.MICROBIAL_MAT_ORANGE.get() || b == ModBlocks.MICROBIAL_MAT_GREEN.get()) LAID[2].increment();
        else LAID[4].increment();
        level.setBlock(at, TfcCompat.translate(level, at, b.defaultBlockState()), FLAGS);
        return true;
    }

    /**
     * Whether a column beside a crack is altered ground. Patches, not a sprinkle: two scales of noise, spread out even over
     * 0 to 1 (bunched round the middle, a heat of 0.45 covered a third of the ground instead of the half meant), so the
     * share covered goes with the heat.
     */
    private static boolean riftCover(int x, int z, double heat, RandomSource rng) {
        double n = 0.65 * ValueNoise.noise(x + 911, z - 377, 9.0) + 0.35 * ValueNoise.noise(x - 1713, z + 5021, 3.0);
        double cover = 1.0 / (1.0 + Math.exp(-n / 0.17));
        return over(Math.min(1.0, COVER * heat) - cover, 0.0, 0.04, rng);
    }

    /** Whether the last {@link #riftBlock} on this thread was of the white flat. */
    private static final ThreadLocal<boolean[]> RIFT_WHITE = ThreadLocal.withInitial(() -> new boolean[1]);

    /** The block of an altered column beside a crack, by its heat (see {@link #paintRift}). */
    private static Block riftBlock(ServerLevel model, int x, int z, double heat, RandomSource rng) {
        double flat = flatPatch(x, z);
        double wet = wetPatch(x, z);
        // Every kind of ground by its own field, a patch of each, the edges frayed a little: picked column by column the
        // bleached ground was a speckle of four blocks, and the mats one orange blot to a patch.
        double mat = ValueNoise.noise(x + 2222, z + 3333, 5.0);
        double kind = ValueNoise.noise(x - 777, z + 999, 12.0) + 0.06 * (rng.nextDouble() - 0.5);
        Block b;
        boolean white = heat > WHITE_HEAT && over(flat, 0.2, 0.15, rng);
        RIFT_WHITE.get()[0] = white;
        if (white) {
            b = flatBlock(model, x, z, rng);
        } else if (heat > 0.55 && over(wet, 0.6, 0.15, rng)) {
            b = rng.nextInt(7) == 0 ? ModBlocks.MUD_POT.get() : Blocks.MUD;
        } else if (heat > MAT_HEAT && over(mat, 0.42, 0.08, rng)) {
            // Mats where the runoff spreads warm, in strings rather than blots, by how warm: yellow nearest the crack,
            // orange, then brown and green where it has cooled, as down the runoff of Grand Prismatic.
            double t = heat + 0.2 * ValueNoise.noise(x - 5555, z + 1234, 11.0);
            b = t > 0.8 ? ModBlocks.MICROBIAL_MAT_YELLOW.get() : t > 0.62 ? ModBlocks.MICROBIAL_MAT_ORANGE.get()
                    : t > 0.46 ? ModBlocks.MICROBIAL_MAT_BROWN.get() : ModBlocks.MICROBIAL_MAT_GREEN.get();
        } else if (kind < -0.3) {
            b = Blocks.GRAVEL;
        } else if (kind < 0.05) {
            b = Blocks.COARSE_DIRT;
        } else if (kind < 0.4) {
            b = ModBlocks.SINTER_CRUST.get();
        } else {
            b = Blocks.TUFF;
        }
        return b;
    }

    /** Flat ground: no neighbour more than a block up or down, so a fault's step or a slope is left as it is. */
    private static boolean isFlat(int[] ground, int dx, int dz) {
        int here = ground[dx * 16 + dz];
        if (here == Integer.MIN_VALUE) return false;
        for (int i = 0; i < 4; i++) {
            int nx = dx + (i == 0 ? -1 : i == 1 ? 1 : 0);
            int nz = dz + (i == 2 ? -1 : i == 3 ? 1 : 0);
            if (nx < 0 || nx > 15 || nz < 0 || nz > 15) continue;
            int n = ground[nx * 16 + nz];
            if (n != Integer.MIN_VALUE && Math.abs(n - here) > 1) return false;
        }
        return true;
    }

    /** Flat enough to be floor rather than the bank above it. */
    private static boolean isFloor(int[] ground, int dx, int dz) {
        int here = ground[dx * 16 + dz];
        if (here == Integer.MIN_VALUE) return false;
        for (int i = 0; i < 4; i++) {
            int nx = dx + (i == 0 ? -1 : i == 1 ? 1 : 0);
            int nz = dz + (i == 2 ? -1 : i == 3 ? 1 : 0);
            if (nx < 0 || nx > 15 || nz < 0 || nz > 15) continue;   // chunk edge: what we have
            int n = ground[nx * 16 + nz];
            if (n == Integer.MIN_VALUE) continue;
            if (Math.abs(n - here) > MAX_STEP) return false;
        }
        return true;
    }

    // === Slopes (HOT_SLOPES) ===============================================

    /** A column's part in the basin, for {@link #surrounded}: outside it, reached but not laid, laid. */
    static final byte OUTSIDE = 0, OPEN = 1, LAID_HERE = 2;

    /** How far round a trunk the deposit is looked for, blocks, within the trunk's own chunk. */
    static final int SURROUND = 2;

    /** Slope columns laid, trunks given crust for the deposit round them. */
    private static final java.util.concurrent.atomic.LongAdder[] SLOPES = {new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder()};

    /** Whether the world's basins lay their slopes too (HOT_SLOPES). */
    private static boolean hotSlopes() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.HOT_SLOPES);
    }

    /**
     * Whether a column has the deposit all round it: of its chunk's columns within {@link #SURROUND} blocks, at least
     * three, and at least three in eight, were laid: a strip of grass three wide between laid ground is reached.
     * Columns in the next chunk are not asked, so a trunk on the chunk's edge is judged by the side it has; a column
     * outside the basin counts as not laid.
     */
    static boolean surrounded(byte[] state, int dx, int dz) {
        int seen = 0, laid = 0;
        for (int ox = -SURROUND; ox <= SURROUND; ox++) {
            for (int oz = -SURROUND; oz <= SURROUND; oz++) {
                if (ox == 0 && oz == 0) continue;
                int nx = dx + ox, nz = dz + oz;
                if (nx < 0 || nx > 15 || nz < 0 || nz > 15) continue;
                seen++;
                if (state[nx * 16 + nz] == LAID_HERE) laid++;
            }
        }
        return laid >= 3 && laid * 8 >= seen * 3;
    }

    /**
     * One column too steep for the floor: a bank, a slope's break, a ridge's crest. The steam and the hot soil kill
     * what grows there too, but the white flat and the mats belong to standing water, so the slope gets crust, coarse
     * dirt and gravel, and only where it was soil: a bare rock step stays rock. A trunk's foot is always crust, so the
     * tree dies with the rest (DeadTrees).
     *
     * @return true if anything was written
     */
    private static boolean paintSlope(WorldGenLevel level, int x, int z, int g, RandomSource rng) {
        BlockPos at = new BlockPos(x, g, z);
        BlockState here = slopeGround(level, x, z, g, at);
        if (here == null) return false;
        boolean trunk = DeadTrees.on() && level.getBlockState(at.above()).is(net.minecraft.tags.BlockTags.LOGS);
        if (!trunk && !here.is(net.minecraft.tags.BlockTags.DIRT)) return false;
        boolean bare = com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.isCaldera(level.getLevel(), x, z);
        int kind = slopeKind(rng.nextInt(10), bare, trunk);
        Block b = kind == CRUST ? ModBlocks.SINTER_CRUST.get() : kind == DIRT ? Blocks.COARSE_DIRT : Blocks.GRAVEL;
        // Gravel only on something that holds it.
        if (b == Blocks.GRAVEL && level.getBlockState(at.below()).isAir()) b = ModBlocks.SINTER_CRUST.get();
        StepClear.cover(level, x, g, z, 2);
        level.setBlock(at, TfcCompat.translate(level, at, b.defaultBlockState()), FLAGS);
        SLOPES[0].increment();
        return true;
    }

    /** The slope's palette: sinter crust, coarse dirt, gravel. */
    static final int CRUST = 0, DIRT = 1, GRAVEL = 2;

    /**
     * The slope's block by a roll of 0 to 9: crust four in ten, coarse dirt three (gravel on a caldera's bare floor),
     * gravel three; a trunk's foot is crust.
     */
    static int slopeKind(int roll, boolean bare, boolean trunk) {
        if (trunk || roll < 4) return CRUST;
        if (roll < 7) return bare ? GRAVEL : DIRT;
        return GRAVEL;
    }

    /** A trunk's foot left on soil among the deposit, turned to crust; true if it was. */
    private static boolean crustUnderTrunk(WorldGenLevel level, int x, int z, int g) {
        BlockPos at = new BlockPos(x, g, z);
        if (!level.getBlockState(at.above()).is(net.minecraft.tags.BlockTags.LOGS)) return false;
        BlockState here = slopeGround(level, x, z, g, at);
        if (here == null || DeadTrees.killsTree(here)) return false;
        level.setBlock(at, TfcCompat.translate(level, at, ModBlocks.SINTER_CRUST.get().defaultBlockState()), FLAGS);
        SLOPES[1].increment();
        return true;
    }

    /** The ground block of a column the slope rules may lay, or null where {@link #paint} would refuse it too. */
    private static BlockState slopeGround(WorldGenLevel level, int x, int z, int g, BlockPos at) {
        if (g == Integer.MIN_VALUE) return null;
        if (level instanceof ServerLevel live && QuakeQuiet.isQuiet(live, x, z)) return null;
        if (g <= level.getSeaLevel()) return null;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return null;
        BlockState here = level.getBlockState(at);
        if (here.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(here)) return null;
        if (HotSpringShape.isCrust(here) || isBasinFloor(here) || HotspotSigns.volcanic(here)) return null;
        return here;
    }

    /**
     * One column of basin floor.
     *
     * @return true if anything was written
     */
    private static boolean paint(WorldGenLevel level, int x, int z, int g, double s, RandomSource rng) {
        // Ground still moving; only a live world has quakes.
        if (level instanceof ServerLevel live && QuakeQuiet.isQuiet(live, x, z)) return false;
        if (g <= level.getSeaLevel()) return false;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return false;   // a pool or a lake

        BlockPos at = new BlockPos(x, g, z);
        BlockState here = level.getBlockState(at);
        if (here.is(Blocks.BEDROCK)) return false;
        if (EruptionHandler.isPlayerPlaced(here)) return false;
        // A spring's own work always wins, its colour bands above all.
        if (HotSpringShape.isCrust(here) || isBasinFloor(here)) return false;
        if (HotspotSigns.volcanic(here)) return false;              // a volcano's own rock

        // Patches, not a sprinkle: two slow noise fields give sinter flats, crusted ground and wet hollows.
        double flat = flatPatch(x, z);
        double wet = wetPatch(x, z);

        StepClear.cover(level, x, g, z, 2);
        // A caldera's floor gets no soil of the mod's: its wet hollows are crusted, not mud.
        boolean bare = com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.isCaldera(level.getLevel(), x, z);

        // A tree standing here dies of the water (DEAD_TREES): the ground under its trunk is the deposit, never the gravel,
        // calcite or mud a living tree can stand on, so the surface pass finds it (DeadTrees).
        boolean trunk = DeadTrees.on() && level.getBlockState(at.above()).is(net.minecraft.tags.BlockTags.LOGS);
        if (over(wet, 0.52, 0.20, rng) && s > 0.45) {
            BlockState mud = mudBlock(bare, rng).defaultBlockState();
            if (trunk && !DeadTrees.killsTree(mud)) mud = ModBlocks.SINTER_CRUST.get().defaultBlockState();
            level.setBlock(at, TfcCompat.translate(level, at, mud), FLAGS);
            if (rng.nextInt(440) == 0) HotspotSigns.chimney(level, at, rng);
            return true;
        }

        if (over(flat, 0.12, 0.22, rng)) {
            // The sinter flat itself: the pale bare floor the basin is named for.
            Block fb = flatBlock(level.getLevel(), x, z, rng);
            if (trunk && !DeadTrees.killsTree(fb.defaultBlockState())) fb = deposit(level.getLevel(), x, z);
            level.setBlock(at, TfcCompat.translate(level, at, fb.defaultBlockState()), FLAGS);
            if (s > 0.7 && rng.nextInt(800) == 0) HotspotSigns.chimney(level, at, rng);
            return true;
        }

        Block b = betweenBlock(level.getLevel(), x, z, bare, rng);
        if (trunk && !DeadTrees.killsTree(b.defaultBlockState())) b = ModBlocks.SINTER_CRUST.get();
        level.setBlock(at, TfcCompat.translate(level, at, b.defaultBlockState()), FLAGS);
        return true;
    }

    /** A mud flat's block: mud pots among vanilla mud, not one block stamped over and over. */
    private static Block mudBlock(boolean bare, RandomSource rng) {
        return rng.nextInt(7) == 0 ? ModBlocks.MUD_POT.get() : bare ? ModBlocks.SINTER_CRUST.get() : Blocks.MUD;
    }

    /**
     * Between the flats, ground the runoff has poisoned: the same palette the halo round a single spring already uses, so
     * the two meet without a seam. Over limestone the crust there is travertine's, not sinter's (BASIN_DEPOSIT).
     */
    private static Block betweenBlock(ServerLevel level, int x, int z, boolean bare, RandomSource rng) {
        Block b = rng.nextInt(3) == 0 ? ModBlocks.SINTER_CRUST.get() : HotSpringSites.haloBlock(rng, bare);
        return b == ModBlocks.SINTER.get() && basinDeposit() && ThermalDeposit.travertine(level, x, z) ? ModBlocks.TRAVERTINE.get() : b;
    }

    // === The far view ========================================================

    /** How much the ground climbs in a block before the far view takes it for a slope, not a floor (see {@link #MAX_STEP}). */
    private static final double MAP_STEEP = 2.0;

    /**
     * Whether a box may hold any of a basin's floor, for the far view's tile ({@link #mapFloor}): in a world with
     * geothermal fields (THERMAL_FIELDS) only where one of them or a rift's crack is near; in one without, always.
     */
    public static boolean mapNear(int x0, int z0, int x1, int z1) {
        if (!GeyserConfig.HOTSPOTS_ENABLED.get()) return false;
        if (!ThermalFields.on() || ThermalFields.near(x0, z0, x1, z1)) return true;
        double half = Math.max(x1 - x0, z1 - z0) * 0.75;
        return com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance((x0 + x1) >> 1, (z0 + z1) >> 1, half + 64.0) >= 0;
    }

    /**
     * What a basin's floor shows at a column, for the far view, or null where the chunks lay none there: the same depth
     * between the same corners, the same dice and the same choice of block as {@link #generate} makes, so the far view and
     * the chunk agree column by column but for what only the blocks know (a pool, a trunk, a step in the ground). Read off
     * the map alone, no block asked. Yellowstone's basins are left to the far view as it had them.
     *
     * @param climb how much the ground climbs here, blocks to a block
     */
    public static Block mapFloor(ServerLevel level, int x, int z, double climb) {
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.climateWeight(x, z) > 0.0) return null;
        double rh = riftFields() ? crackHeat(x, z) : 0.0;
        // Nothing of the four corners' heat near here: the corners themselves are not asked.
        if (rh <= 0.0 && mapHeat(level, x, z) <= FLOOR_MIN * 0.5) return null;
        int x0 = x & ~15, z0 = z & ~15;
        boolean crack = riftFields() && (rh > 0 || crackHeat(x0, z0) > 0 || crackHeat(x0 + 16, z0) > 0
                || crackHeat(x0, z0 + 16) > 0 || crackHeat(x0 + 16, z0 + 16) > 0);
        double u = (x - x0) / 16.0, v = (z - z0) / 16.0;
        double s = Mth.lerp(v, Mth.lerp(u, corner(level, x0, z0, crack), corner(level, x0 + 16, z0, crack)),
                Mth.lerp(u, corner(level, x0, z0 + 16, crack), corner(level, x0 + 16, z0 + 16, crack)));
        RandomSource rng = RandomSource.create(SeedHash.columnSeed(level.getSeed() ^ SALT, x, z));
        if (crack && rh > s) {
            if (climb > 1.0) return null;
            if (rh >= ACID_HEAT && acid(level, x, z)) return bodyClearance(level, x, z) < 1.0 ? null : mapAcid(level, x, z);
            if (rh < 0.06 || !riftCover(x, z, rh, rng) || rng.nextDouble() > bodyClearance(level, x, z)) return null;
            return riftBlock(level, x, z, rh, rng);
        }
        if (s <= FLOOR_MIN) return null;
        if (s >= ACID_DEPTH && climb <= MAP_STEEP && acid(level, x, z) && volcanoClearance(level, x, z) >= 1.0) return mapAcid(level, x, z);
        double keep = (s - FLOOR_MIN) / (FLOOR_FULL - FLOOR_MIN) * volcanoClearance(level, x, z);
        if (keep < 1.0 && rng.nextDouble() > keep) return null;
        if (climb > MAP_STEEP) {
            if (!hotSlopes()) return null;
            int kind = slopeKind(rng.nextInt(10), false, false);
            return kind == CRUST ? ModBlocks.SINTER_CRUST.get() : kind == DIRT ? Blocks.COARSE_DIRT : Blocks.GRAVEL;
        }
        if (over(wetPatch(x, z), 0.52, 0.20, rng) && s > 0.45) return mudBlock(false, rng);
        if (over(flatPatch(x, z), 0.12, 0.22, rng)) return flatBlock(level, x, z, rng);
        return betweenBlock(level, x, z, false, rng);
    }

    /** The most heat a basin near a column can have, cheaply: the fields' depth, or before them the ground's own heat. */
    private static double mapHeat(ServerLevel level, int x, int z) {
        if (ThermalFields.on(x, z)) return ThermalFields.near(x - 16, z - 16, x + 16, z + 16) ? 1.0 : 0.0;
        double heat = boundary(level, x, z);
        return HotspotMap.plumeStrength(level, x, z) > PLUME_THRESHOLD * 0.5 ? 1.0 : heat;
    }

    private static double corner(ServerLevel level, int x, int z, boolean crack) {
        return crack ? besidesRift(level, x, z) : basin(level, x, z);
    }

    /** The acid ground's block for the far view, by {@link #paintAcid}'s own dice; a vent shows its sulfur. */
    private static Block mapAcid(ServerLevel level, int x, int z) {
        double vent = ventDistance(level.getSeed(), x, z);
        Block b = vent < 0.5 ? ModBlocks.NATIVE_SULFUR.get()
                : acidBlock(x, z, vent, RandomSource.create(SeedHash.columnSeed(level.getSeed() ^ ACID_SALT, x, z)));
        return b == ModBlocks.NATIVE_SULFUR.get() && OreFilter.disabled(b) ? bleached(x, z, 0.0) : b;
    }

    /** The bare deposit of a place's water: travertine over limestone and marble, sinter elsewhere. */
    private static Block deposit(ServerLevel level, int x, int z) {
        return basinDeposit() && ThermalDeposit.travertine(level, x, z) ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get();
    }

    /**
     * Is this noise value past a threshold, decided with a die inside a band either side of it? Two
     * materials chosen this way interfinger across the band instead of meeting on a line.
     *
     * @param band how far either side of the threshold the two materials mix
     */
    private static boolean over(double value, double threshold, double band, RandomSource rng) {
        double p = (value - (threshold - band)) / (2.0 * band);
        if (p <= 0.0) return false;
        if (p >= 1.0) return true;
        return rng.nextDouble() < p;
    }

    /** Whether the world's basins lay one deposit each (BASIN_DEPOSIT). */
    private static boolean basinDeposit() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BASIN_DEPOSIT);
    }

    /**
     * A column of the white flat: since BASIN_DEPOSIT one deposit in patches, travertine over limestone and marble, silica
     * elsewhere ({@link ThermalDeposit#flat}); before, carbonate and silica rolled column by column.
     */
    private static Block flatBlock(ServerLevel level, int x, int z, RandomSource rng) {
        if (basinDeposit()) return ThermalDeposit.flat(level, x, z);
        return flatBlock(rng);
    }

    /** Carbonate and silica, in the proportions a long-lived flat lays them down. */
    private static Block flatBlock(RandomSource rng) {
        int r = rng.nextInt(10);
        if (r < 5) return ModBlocks.SINTER.get();
        if (r < 8) return ModBlocks.TRAVERTINE.get();
        return Blocks.CALCITE;
    }

    // === Acid ground (ACID_GROUND) ===========================================

    /** How deep in a plume's basin acid ground may lie, and how near a rift's crack (its heat). */
    static final double ACID_DEPTH = 0.45, ACID_HEAT = 0.45;

    /** The slow field picking which part of a basin is acid: over this, about a third of the floor. */
    static final double ACID_EDGE = 0.22;

    /** How far apart the acid ground's steam vents are, about: one cell in two of this many blocks has one. */
    static final int VENT_CELL = 12;

    private static final long ACID_SALT = 0x3AC1D5E9F0B27C41L, VENT_SALT = 0x7E47A11C05D2B963L;

    /** Acid columns laid: bleached, sulfur, mud, mud pots, vents; trunks given clay. */
    private static final java.util.concurrent.atomic.LongAdder[] ACID = {new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder(),
            new java.util.concurrent.atomic.LongAdder(), new java.util.concurrent.atomic.LongAdder()};

    public static String acidSummary() {
        return String.format(java.util.Locale.ROOT, "acid ground: %d bleached, %d sulfur, %d mud, %d mud pots, %d vents, %d trunks on clay;"
                        + " hot slopes: %d columns, %d trunks among the deposit",
                ACID[0].sum(), ACID[1].sum(), ACID[2].sum(), ACID[3].sum(), ACID[4].sum(), ACID[5].sum(), SLOPES[0].sum(), SLOPES[1].sum());
    }

    /** Whether the world lays acid ground in its silica basins (ACID_GROUND). */
    private static boolean acidGround() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.ACID_GROUND);
    }

    /**
     * Whether any of a chunk's ground may be acid by the slow field alone, read on a grid of two blocks with room for what
     * the field can climb between (under 0.15 in a block and a half): most chunks are not, and need not be looked at for
     * trees on clay.
     */
    static boolean acidNear(int x0, int z0) {
        for (int i = 0; i <= 16; i += 2) {
            for (int j = 0; j <= 16; j += 2) {
                if (acidField(x0 + i, z0 + j) >= ACID_EDGE - 0.2) return true;
            }
        }
        return false;
    }

    /**
     * The slow field a basin's sinter flats lie in where it is high, -1 to 1. In the geothermal fields (THERMAL_FIELDS) it
     * is simplex noise of the same spread: the older lattice noise drew its patches with square corners along x and z,
     * plain to see from above.
     */
    private static double flatPatch(int x, int z) {
        return ThermalFields.on(x, z) ? Simplex.fbm(0x41F1A7L, x, z, 64.0, 2, 0.4) : ValueNoise.noise(x, z, 34.0);
    }

    /** The same for its wet hollows. */
    private static double wetPatch(int x, int z) {
        return ThermalFields.on(x, z) ? Simplex.fbm(0x3E7A11L, x, z, 36.0, 2, 0.4) : ValueNoise.noise(x + 4096, z - 4096, 19.0);
    }

    /** The slow field, -1 to 1, a basin's acid part lying where it is high. */
    static double acidField(int x, int z) {
        if (ThermalFields.on(x, z)) return Simplex.fbm(0xAC1DL, x, z, 104.0, 3, 0.4);
        return 0.75 * ValueNoise.noise(x + 6131, z - 2903, 56.0) + 0.25 * ValueNoise.noise(x - 911, z + 3373, 13.0);
    }

    /**
     * Whether a column of a basin's floor is acid ground: in a silica basin only (travertine's water is not acid), where
     * the slow field is high, its edge frayed by the column's own die.
     */
    static boolean acid(ServerLevel model, int x, int z) {
        if (!acidGround()) return false;
        double f = acidField(x, z);
        if (f < ACID_EDGE - 0.05) return false;
        if (f < ACID_EDGE + 0.05) {
            RandomSource die = RandomSource.create(SeedHash.columnSeed(model.getSeed() ^ ACID_SALT, x, z));
            if (!over(f, ACID_EDGE, 0.05, die)) return false;
        }
        return !ThermalDeposit.travertine(model, x, z);
    }

    /** How far a column is from the nearest of the acid ground's steam vents, blocks: one at a hashed place in every other cell. */
    static double ventDistance(long seed, int x, int z) {
        int cx = Math.floorDiv(x, VENT_CELL), cz = Math.floorDiv(z, VENT_CELL);
        double best = Double.MAX_VALUE;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                long h = SeedHash.hash(seed, cx + i, cz + j, VENT_SALT);
                if (SeedHash.rand01(h) > 0.5) continue;
                int vx = (cx + i) * VENT_CELL + 2 + (int) ((h >>> 20) & 7);
                int vz = (cz + j) * VENT_CELL + 2 + (int) ((h >>> 40) & 7);
                best = Math.min(best, Math.hypot(vx - x, vz - z));
            }
        }
        return best;
    }

    /**
     * One column of acid ground, as at Norris: native sulfur crusted round each steam vent, mud and close-set mud pots in
     * the wet hollows, the rest bleached white and grey in patches (calcite, clay, white terracotta, a little crust). No
     * plant is left on it, and under a tree's trunk it is clay, so the surface pass takes the tree off (DeadTrees).
     */
    private static boolean paintAcid(WorldGenLevel level, int x, int z, int g) {
        if (level instanceof ServerLevel live && QuakeQuiet.isQuiet(live, x, z)) return false;
        if (g == Integer.MIN_VALUE || g <= level.getSeaLevel()) return false;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return false;
        BlockPos at = new BlockPos(x, g, z);
        BlockState here = level.getBlockState(at);
        if (here.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(here)) return false;
        // A spring's or a fumarole field's own work wins, as on the rest of the floor.
        if (HotSpringShape.isCrust(here) || isBasinFloor(here) || here.is(ModBlocks.SINTER.get())) return false;
        if (HotspotSigns.volcanic(here)) return false;
        if (here.is(ModBlocks.VOLCANIC_BLACK_SAND.get()) || level.getBlockState(at.above()).is(ModBlocks.VOLCANIC_ASH.get())) return false;
        RandomSource rng = RandomSource.create(SeedHash.columnSeed(level.getSeed() ^ ACID_SALT, x, z));
        boolean trunk = level.getBlockState(at.above()).is(net.minecraft.tags.BlockTags.LOGS);
        StepClear.cover(level, x, g, z, 2);
        double vent = ventDistance(level.getSeed(), x, z);
        Block b;
        if (trunk) {
            b = Blocks.CLAY;
            ACID[5].increment();
        } else if (vent < 0.5) {
            HotspotSigns.chimney(level, at, rng);
            if (level.getBlockState(at).is(ModBlocks.STEAM_VENT.get())) {
                ACID[4].increment();
                return true;
            }
            b = ModBlocks.NATIVE_SULFUR.get();
        } else {
            b = acidBlock(x, z, vent, rng);
        }
        if (b == ModBlocks.NATIVE_SULFUR.get() && OreFilter.disabled(b)) {
            // Sulfur turned off as an ore (disabledOres): the bleached ground round it instead, the dice left as they were.
            b = bleached(x, z, 0.0);
        }
        if (b == ModBlocks.NATIVE_SULFUR.get()) ACID[1].increment();
        else if (b == Blocks.MUD) ACID[2].increment();
        else if (b == ModBlocks.MUD_POT.get()) ACID[3].increment();
        else if (b != Blocks.CLAY || !trunk) ACID[0].increment();
        level.setBlock(at, TfcCompat.translate(level, at, b.defaultBlockState()), FLAGS);
        return true;
    }

    /** How wide a patch of acid ground of its own is, blocks from its middle, and how far its edge wanders from that. */
    static final int PATCH_RADIUS = 13, PATCH_WANDER = 5;

    /** The most the ground may step down to a neighbour under such a patch: it lies on the gentle ground, not the banks. */
    private static final int PATCH_STEP = 2;

    private static final long PATCH_SALT = 0x5AC1D9A7C4L;

    /**
     * A patch of acid ground with a few small pools, where a hot field's only level ground lies high and dry ({@link
     * GiantPools}): the water stands deep under it, mostly steam comes up, and what little water gathers at the top is made
     * acid by it. The ground is {@link #paintAcid}'s own (vents, sulfur, mud pots, bleached soil), its pools a few blocks
     * across, of mud or of shallow water. Laid by the surface pass from ground that is loaded all round.
     *
     * @return how many columns were laid
     */
    static int acidPatch(ServerLevel level, int x, int z) {
        int box = PATCH_RADIUS + PATCH_WANDER, laid = 0;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet warm = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int dx = -box; dx <= box; dx++) {
            for (int dz = -box; dz <= box; dz++) {
                int px = x + dx, pz = z + dz;
                double edge = PATCH_RADIUS + PATCH_WANDER * Simplex.fbm(level.getSeed() ^ PATCH_SALT, px, pz, 16.0, 2, 0.5);
                if (dx * dx + dz * dz > edge * edge || com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(px, pz).within(2.0)) continue;
                int g = StepClear.bareY(level, px, pz);
                if (g == Integer.MIN_VALUE || stepsDown(level, px, pz, g, PATCH_STEP)) continue;
                if (paintAcid(level, px, pz, g)) {
                    laid++;
                    warm.add(HotSpringShape.key(px, pz));
                }
            }
        }
        long h = SeedHash.hash(level.getSeed(), x, z, PATCH_SALT);
        double turn = SeedHash.rand01(h) * Math.PI * 2;
        for (int k = 0; k < 3; k++) {
            double a = turn + k * Math.PI * 2 / 3;
            patchPool(level, x + (int) Math.round(7 * Math.cos(a)), z + (int) Math.round(7 * Math.sin(a)), 2 + (int) (h >>> (8 + k) & 1), k == 0);
            // Between the pools a vent each, whatever the acid ground's own dice gave: steam is most of what comes up here.
            double b = a + Math.PI / 3;
            patchVent(level, x + (int) Math.round(9 * Math.cos(b)), z + (int) Math.round(9 * Math.sin(b)), h + k);
        }
        DeadTrees.inBox(level, x - box, z - box, 2 * box + 1, 2 * box + 1, true);
        SnowBelt.round(level, warm);
        return laid;
    }

    /** Whether a column's top is dry land a patch may put a vent or its sulfur on: not water, not a vent, not a build. */
    private static boolean patchGround(ServerLevel level, BlockPos top) {
        BlockState here = level.getBlockState(top);
        return here.getFluidState().isEmpty() && level.getFluidState(top.above()).isEmpty() && !here.is(Blocks.BEDROCK)
                && !here.is(ModBlocks.STEAM_VENT.get()) && !HotspotSigns.volcanic(here) && !EruptionHandler.isPlayerPlaced(here);
    }

    /** One steam vent of a patch, its sulfur round it. */
    private static void patchVent(ServerLevel level, int x, int z, long dice) {
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE || g <= level.getSeaLevel()) return;
        BlockPos at = new BlockPos(x, g, z);
        if (!patchGround(level, at)) return;
        if (!HotspotSigns.chimney(level, at, RandomSource.create(SeedHash.mix(dice)))) return;
        for (int[] d : SIDES) {
            BlockPos by = new BlockPos(x + d[0], StepClear.bareY(level, x + d[0], z + d[1]), z + d[1]);
            if (by.getY() == g && patchGround(level, by) && !OreFilter.disabled(ModBlocks.NATIVE_SULFUR.get())) {
                level.setBlock(by, ModBlocks.NATIVE_SULFUR.get().defaultBlockState(), FLAGS);
            }
        }
    }

    private static boolean stepsDown(ServerLevel level, int x, int z, int g, int most) {
        for (int[] d : SIDES) {
            int o = StepClear.bareY(level, x + d[0], z + d[1]);
            if (o == Integer.MIN_VALUE || g - o > most) return true;
        }
        return false;
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /**
     * One small pool of a patch, a block deep: of water over mud pots, or of mud. Only a column whose four neighbours stand
     * as high is dug, so the pool is held by the ground round it; what lies next to it is crusted with sinter.
     */
    private static void patchPool(ServerLevel level, int x, int z, int r, boolean water) {
        int w = StepClear.bareY(level, x, z);
        if (w == Integer.MIN_VALUE || w <= level.getSeaLevel()) return;
        // Which columns first, all of them: a column dug would read as a step to the next.
        java.util.List<int[]> cells = new java.util.ArrayList<>();
        for (int dx = -r - 1; dx <= r + 1; dx++) {
            for (int dz = -r - 1; dz <= r + 1; dz++) {
                int px = x + dx, pz = z + dz;
                if (Math.hypot(dx, dz) > r + 1.2 || StepClear.bareY(level, px, pz) != w || stepsDown(level, px, pz, w, 0)) continue;
                BlockPos at = new BlockPos(px, w, pz);
                BlockState here = level.getBlockState(at);
                if (here.is(ModBlocks.STEAM_VENT.get()) || here.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(here)
                        || TerrainProbe.hasFluidAbove(level, px, pz)) continue;
                cells.add(new int[]{px, pz});
            }
        }
        for (int[] c : cells) {
            BlockPos at = new BlockPos(c[0], w, c[1]);
            StepClear.cover(level, c[0], w, c[1], 2);
            boolean pot = (SeedHash.columnSeed(level.getSeed() ^ PATCH_SALT, c[0], c[1]) >>> 17 & 3) == 0;
            if (Math.hypot(c[0] - x, c[1] - z) > r + 0.2) {
                level.setBlock(at, ModBlocks.SINTER_CRUST.get().defaultBlockState(), FLAGS);
            } else if (water) {
                level.setBlock(at.below(), (pot ? ModBlocks.MUD_POT.get() : Blocks.CLAY).defaultBlockState(), FLAGS);
                level.setBlock(at, Blocks.WATER.defaultBlockState(), FLAGS);
            } else {
                level.setBlock(at, (pot ? ModBlocks.MUD_POT.get() : Blocks.MUD).defaultBlockState(), FLAGS);
            }
        }
    }

    /** The block of a column of acid ground off its vents' mouths: sulfur round a vent, mud in the hollows, else bleached. */
    private static Block acidBlock(int x, int z, double vent, RandomSource rng) {
        if (vent <= 1.6 && rng.nextDouble() < 0.85 || vent <= 2.6 && rng.nextDouble() < 0.45) return ModBlocks.NATIVE_SULFUR.get();
        if (over(wetPatch(x, z), 0.35, 0.18, rng)) {
            return rng.nextInt(3) == 0 ? ModBlocks.MUD_POT.get() : Blocks.MUD;
        }
        return bleached(x, z, 0.08 * (rng.nextDouble() - 0.5));
    }

    /** The bleached ground's block, in patches, their edges frayed by {@code fray}. */
    private static Block bleached(int x, int z, double fray) {
        double kind = ValueNoise.noise(x - 3517, z + 1291, 7.0) + fray;
        return kind < -0.3 ? Blocks.CLAY : kind < 0.1 ? Blocks.CALCITE : kind < 0.45 ? Blocks.WHITE_TERRACOTTA : ModBlocks.SINTER_CRUST.get();
    }

    /** Anything this has already laid down, so a second pass cannot repaint its own work. */
    private static boolean isBasinFloor(BlockState s) {
        return s.is(ModBlocks.SINTER_CRUST.get())
                || s.is(ModBlocks.TRAVERTINE.get())
                || s.is(ModBlocks.MUD_POT.get())
                || s.is(ModBlocks.STEAM_VENT.get())
                || s.is(ModBlocks.NATIVE_SULFUR.get());
    }
}
