// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability;
import com.jeladastudios.ftsgeology.tectonics.ThermalBiomes;
import com.jeladastudios.ftsgeology.volcano.VolcanoBuilder;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.List;
import static com.jeladastudios.ftsgeology.worldgen.RetrogenHandler.*;
import static com.jeladastudios.ftsgeology.worldgen.HotSpringSites.*;

/** Surface features placed once a chunk has loaded: hot springs, geysers and small volcanoes, where the setting allows them. */
public final class SurfaceFeatures {

    private SurfaceFeatures() {}

    /** No neighbour shape updates: at the edge of the loaded area they load the next chunk on the server thread. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    // === Generation =========================================================

    /** How much denser hot springs get on properly geothermal ground. */
    static final double GEOTHERMAL_SPRING_BOOST = 1.25;

    /**
     * How much denser they get deep on a painted basin floor. It comes on top of the plume's own boost, and
     * above this the colour bands of neighbouring pools run into one another.
     */
    static final double BASIN_SPRING_BOOST = 1.7;
    /**
     * Along a continental rift's axis (relief world): the springs' chance within {@code AXIS_SPRINGS_NEAR} blocks of
     * the basalt strip is multiplied by {@code AXIS_SPRINGS_BOOST}, falling to {@code AXIS_SPRINGS_FEW} at
     * {@code AXIS_SPRINGS_FAR} and beyond (RIFT_FISSURES).
     */
    static final double AXIS_SPRINGS_NEAR = 60.0, AXIS_SPRINGS_FAR = 250.0, AXIS_SPRINGS_BOOST = 2.5, AXIS_SPRINGS_FEW = 0.25;
    /**
     * From RIFT_ECHELON on, the chance follows the axis's own heat ({@link com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround#axisHeat}):
     * multiplied by {@code FIELD_SPRINGS} where the heat is full, in a geothermal field beside the crack, and by
     * {@code FIELD_SPRINGS_NONE} where there is none, the rift's floor away from the line. Before, within sixty blocks
     * of the strip the chance was two and a half times, beyond two hundred and fifty a quarter: half the springs
     * still stood more than sixty blocks from any crack, and nowhere were they a field.
     */
    static final double FIELD_SPRINGS = 5.0, FIELD_SPRINGS_NONE = 0.03;
    /** How far past a large volcano's body its heat still floors the hot-spring fit, in blocks. */
    static final int APRON_SPRINGS = 250;
    /** The hot-spring fit on a large volcano's lower flank: a few pools, not a field. */
    static final double BODY_SPRINGS = 0.15;
    /** The chance of a spring in a chunk inside a foot cluster; four or so come of a cluster's fourteen chunks. */
    static final double FOOT_CLUSTER_CHANCE = 0.35;

    /** Springs the surface pass expected since the last report: the sum of its per-chunk chances. */
    static final java.util.concurrent.atomic.DoubleAdder EXPECTED_SPRINGS = new java.util.concurrent.atomic.DoubleAdder();

    /** 0 on ordinary country, rising to 1 over a plume, a spreading ridge or a subduction arc. */
    static double geothermalGround(ServerLevel level, int x, int z) {
        double plume = com.jeladastudios.ftsgeology.tectonics.HotspotMap.sample(level, x, z).strength();
        double boundary = com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability.boundaryHeat(level, x, z);
        // Doubled before clamping, so the full boost covers a corridor's working width, not only its
        // centre line.
        return Math.min(1.0, Math.max(plume, boundary) * 2.0);
    }

    /**
     * Nanoseconds spent on each part of the surface pass since the last report: suitability, signs, basin,
     * soil, springs, volcanoes. Geysers are what is left of the whole pass.
     */
    static final long[] PART_NANOS = new long[6];

    private static long lap(int part, long since) {
        long now = System.nanoTime();
        PART_NANOS[part] += now - since;
        return now;
    }

    static int generateInChunk(ServerLevel level, LevelChunk chunk) {
        int built = layInChunk(level, chunk);
        // The snow round the warm ground this chunk now has (SNOW_BELTS): a pool's and an acid patch's own are done with them.
        RetrogenHandler.part(chunk.getPos(), "snow round warm ground", () -> SnowBelt.chunk(level, chunk));
        return built;
    }

    private static int layInChunk(ServerLevel level, LevelChunk chunk) {
        ChunkPos cp = chunk.getPos();
        // Mixed rather than the seed with the chunk position XORed in: the legacy generator's first number then
        // barely changed along z, so whole columns of chunks passed the spring roll together and springs stood in rows.
        RandomSource rng = RandomSource.create(com.jeladastudios.ftsgeology.util.SeedHash.mix(
                com.jeladastudios.ftsgeology.util.SeedHash.columnSeed(level.getSeed(), cp.x, cp.z) ^ 0x5F7A1CEL));

        int maxY = GeyserConfig.RETROGEN_MAX_Y.get();   // e.g. -30 (exclusive ceiling)
        int minY = GeyserConfig.RETROGEN_MIN_Y.get();   // e.g. -60
        int chamberH = GeyserConfig.CHAMBER_TARGET_HEIGHT.get();

        // One tectonic sample per chunk decides what belongs here; see GeothermalSuitability.
        long t = System.nanoTime();
        int centreX = cp.getMinBlockX() + 8, centreZ = cp.getMinBlockZ() + 8;
        GeothermalSuitability.Suitability fit = GeyserConfig.TECTONIC_PLACEMENT.get()
                ? GeothermalSuitability.at(level, centreX, centreZ)
                : new GeothermalSuitability.Suitability(1.0, 1.0, 1.0, "Tectonic placement disabled.");
        t = lap(0, t);

        // Deep geology runs first, from the queue, or was already written at generation. So is the
        // painting for any chunk generated since GeologySurfaceFeature existed.
        if (!RetrogenHandler.PAINT_CURRENT.contains(RetrogenHandler.keyOf(level, chunk))) {
            // Fumarole fields over geothermal ground.
            RetrogenHandler.part(cp, "fumaroles", () -> HotspotSigns.generate(level, cp));
            t = lap(1, t);
            // The basin floor the springs stand on.
            RetrogenHandler.part(cp, "basin floor", () -> GeothermalBasin.generate(level, cp));
            RetrogenHandler.part(cp, "hot crust", () -> com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.generate(level, cp));
            t = lap(2, t);
            // The soil each named rock weathers into; four probes and out over ordinary country.
            RetrogenHandler.part(cp, "soil", () -> SoilProfile.generate(level, cp));
            lap(3, t);
            RetrogenHandler.part(cp, "painted event", () ->
                    net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new com.jeladastudios.ftsgeology.api.GeologySurfacePaintedEvent(level, cp)));
        }

        // Features may read and write across chunk borders; from the tick queue, a forced load only
        // queues more work.

        // An occasional hot spring, up to a quarter denser on geothermal ground, ramped rather than
        // switched on at a line.
        t = System.nanoTime();
        double springBoost = 1.0 + (GEOTHERMAL_SPRING_BOOST - 1.0) * geothermalGround(level, centreX, centreZ);
        // A painted basin floor is meant to be crowded with pools, so there it climbs to BASIN_SPRING_BOOST.
        double floor = GeothermalBasin.springFloor(level, centreX, centreZ);
        springBoost = Math.max(springBoost, 1.0 + (BASIN_SPRING_BOOST - 1.0) * floor);
        double springFit = fit.hotSpring();
        // A large volcano's body is its own ground; its summit builds any springs it gets. A caldera's floor is a
        // basin. The apron and the country out to APRON_SPRINGS blocks past the body is where springs cluster, as
        // they do round Fuji, Hakone or Beppu: the mountain's own heat carries them there whatever the arc's stress
        // says, so the fit is floored and fades out with distance.
        double margin = com.jeladastudios.ftsgeology.volcano.VolcanoField.bodyMargin(level, centreX, centreZ);
        if (margin < 0) {
            if (com.jeladastudios.ftsgeology.volcano.VolcanoField.onCalderaFloor(level, centreX, centreZ)) {
                // a basin: as it is
            } else if (com.jeladastudios.ftsgeology.volcano.VolcanoField.bodyShare(level, centreX, centreZ) >= 0.5) {
                springFit = BODY_SPRINGS;   // the lower flank: a few, where the heat is nearest the surface
            } else {
                springFit = 0.0;
            }
        } else if (margin < APRON_SPRINGS) {
            springFit = Math.max(springFit, 0.6 * (1.0 - margin / APRON_SPRINGS));
        }
        double springChance = GeyserConfig.HOT_SPRING_SPAWN_CHANCE.get() * springFit * springBoost
                * ThermalBiomes.springScale(level, centreX, centreZ);
        // In a continental rift (relief world) the springs line the axis: the fissures are where the water comes up
        // hot, as along the Gregory rift's floor. Spread over the whole floor, the springs, the basalt strip and the
        // cracks read as three unrelated things.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_ECHELON)) {
            double heat = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.springHeat(centreX, centreZ);
            if (heat >= 0) springChance *= FIELD_SPRINGS_NONE + (FIELD_SPRINGS - FIELD_SPRINGS_NONE) * heat;
        } else if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FISSURES)) {
            double off = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(centreX, centreZ, AXIS_SPRINGS_FAR);
            if (off >= 0) {
                double near = net.minecraft.util.Mth.clamp((off - AXIS_SPRINGS_NEAR) / (AXIS_SPRINGS_FAR - AXIS_SPRINGS_NEAR), 0.0, 1.0);
                springChance *= AXIS_SPRINGS_BOOST + (AXIS_SPRINGS_FEW - AXIS_SPRINGS_BOOST) * near;
            }
        }
        // At a big mountain's foot the springs come in groups: inside a cluster most chunks get one.
        if (com.jeladastudios.ftsgeology.volcano.VolcanoField.footCluster(level, centreX, centreZ)
                <= com.jeladastudios.ftsgeology.volcano.VolcanoField.FOOT_CLUSTER_R) {
            springChance = Math.max(springChance, FOOT_CLUSTER_CHANCE);
        }
        // Yellowstone's geyser basins are crowded with springs, whatever the plates say.
        // (The overworld's: other dimensions share its coordinates but not its Yellowstone.)
        double yellowstone = net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())
                ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.thermal(centreX, centreZ) : 0;
        if (yellowstone > 0) springChance = Math.max(springChance, YELLOWSTONE_SPRINGS * yellowstone);
        // So are the other geothermal fields (THERMAL_FIELDS): with the ground between them bare, this is where the springs are.
        else if (floor > 0 && com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(centreX, centreZ)) {
            springChance = Math.max(springChance, THERMAL_SPRINGS
                    * com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.depth(centreX, centreZ));
        }
        EXPECTED_SPRINGS.add(Math.min(1.0, springChance));
        // The water has to be there too: on a spring line the table reaches the surface and every spring can; the
        // deeper the dry ground above it, the fewer come up. Asked only once the dice have fallen for a spring: a
        // table reading costs a stack of generator columns, and under Terralith's terrain that was two fifths of
        // the server thread when every chunk asked.
        // A basin's giant pool, where its middle is in this chunk (GIANT_POOLS): before the chunk's own spring, its own dice.
        RetrogenHandler.part(cp, "giant pool", () -> GiantPools.tryChunk(level, cp));
        RetrogenHandler.part(cp, "Yellowstone's named springs", () -> yellowstoneSpots(level, cp, minY, chamberH, maxY, rng));
        double springDie = springChance;
        RetrogenHandler.part(cp, "spring", () -> {
        if (!spaced()) {
            if (rng.nextDouble() < springDie && waterAllows(level, centreX, centreZ, rng)) {
                if (yellowstone > 0) yellowstoneSpring(level, cp, rng);
                else generateHotSpring(level, cp, rng);
            }
        } else {
            // SPRING_SPACING: the chunk's old dice are thrown as they were and let go, so the volcano's and the geyser's
            // rolls after them fall as before; the spring itself comes of the seed's dice and its neighbours' claims.
            if (rng.nextDouble() < springDie && waterAllows(level, centreX, centreZ, rng)) {
                if (yellowstone > 0) yellowstoneDraws(cp, rng);
                else hotSpringDraws(cp, rng);
            }
            spacedSpring(level, cp, springDie, yellowstone > 0);
        }
        });
        // A warm spring's travertine stair on a limestone or marble slope (TRAVERTINE_TERRACES): dice of its own, the
        // chunk's untouched.
        RetrogenHandler.part(cp, "travertine", () -> TravertineTerraces.tryChunk(level, cp));
        // Trees standing on the deposit die (DEAD_TREES): this chunk's own trunks, their crowns whole round them now.
        RetrogenHandler.part(cp, "dead trees", () -> DeadTrees.inChunk(level, chunk));
        t = lap(4, t);
        // Volcanoes are rare and only where magma is generated; VolcanoJob spreads the build over ticks.
        // VOLC_FIELDS: the chunk's die is still thrown but builds nothing, so the draws generateVolcano made after it
        // are skipped and the geyser dice below differ from revision 105 in chunks whose die passed; the small
        // composite cone stands only at its cell's seeded slot, in the one chunk that holds the slot point. The slots are
        // the relief world's (its arcs and rifts hold the basins they count); other world types keep the chunk's die.
        boolean slots = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VOLC_FIELDS);
        if (fit.volcano() > 0 && rng.nextDouble() < GeyserConfig.VOLCANO_SPAWN_CHANCE.get() * fit.volcano()) {
            if (!slots) RetrogenHandler.part(cp, "volcano", () -> generateVolcano(level, cp, rng));
        }
        if (slots) RetrogenHandler.part(cp, "volcano", () -> slotVolcano(level, cp));
        lap(5, t);

        // One candidate column per chunk keeps density low and cost bounded.
        double chance = GeyserConfig.CHAMBER_SPAWN_CHANCE.get() * fit.geyser();
        // In Yellowstone's basins the geysers stand on their own lattice, one chunk in nine, so no two are closer than
        // three chunks: a basin of them, not a crowd.
        if (yellowstone > 0.05) {
            chance = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.geyserChunk(level.getSeed(), cp.x, cp.z)
                    ? YELLOWSTONE_GEYSERS * yellowstone : 0;
        }
        if (chance <= 0 || rng.nextDouble() >= chance) return 0;

        int localX = rng.nextInt(12) + 2; // keep away from chunk borders (2..13)
        int localZ = rng.nextInt(12) + 2;
        int worldX = cp.getMinBlockX() + localX;
        int worldZ = cp.getMinBlockZ() + localZ;
        if (onNamedMountain(level, worldX, worldZ)) return 0;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.reserved(worldX, worldZ, 12)) return 0;
        // Not in an old explosion crater or on its rim (EXPLOSION_CRATERS): its flat and cone would stand in the water.
        if ((ExplosionCraters.near(level, worldX, worldZ, 12) || com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.near(level, worldX, worldZ, 12)) || GiantPools.near(level, worldX, worldZ, 12)) return 0;

        // Choose a core Y that leaves room for the chamber below the safety ceiling.
        int coreY = minY + 1;
        int chamberTop = coreY + chamberH; // must stay strictly below maxY
        if (chamberTop >= maxY) return 0;

        BlockPos corePos = new BlockPos(worldX, coreY, worldZ);

        if (!columnIsCarvable(level, corePos, chamberH, maxY)) return 0;

        int magnitude = pickMagnitude(rng);
        // GEYSER_SITING: not where its flat and cone would stand mostly on what is not the land's own.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_SITING)) {
            int[] at = geyserSite(level, cp, worldX, worldZ, magnitude);
            if (at == null) return 0;
            if (at[0] != worldX || at[1] != worldZ) {
                if (onNamedMountain(level, at[0], at[1])) return 0;
                if ((ExplosionCraters.near(level, at[0], at[1], 12) || com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.near(level, at[0], at[1], 12)) || GiantPools.near(level, at[0], at[1], 12)) return 0;
                corePos = new BlockPos(at[0], coreY, at[1]);
                if (!columnIsCarvable(level, corePos, chamberH, maxY)) return 0;
            }
        }
        // BARE_SUMMITS: not on the upper half of a large volcano, where the crater is cut after and takes its ground.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BARE_SUMMITS)
                && com.jeladastudios.ftsgeology.volcano.VolcanoField.onUpperBody(level, corePos.getX(), corePos.getZ())) return 0;
        // GEYSER_FIELDS: not on a slope, where its flat stood on a ledge.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_FIELDS)
                && BlockGeysers.mapSpread(level, corePos.getX(), corePos.getZ(),
                com.jeladastudios.ftsgeology.eruption.GeyserCone.reach(magnitude) + CORED_SLOPE_PAST) > CORED_SLOPE_MOST) return 0;
        // FITTED_SPRINGS: a smaller geyser where the ground is not level under a big one's cone, or none.
        if (HotSpringSites.fitted()) {
            magnitude = levelMagnitude(HotSpringSites.standing(level), corePos.getX(), corePos.getZ(), magnitude);
            if (magnitude == 0) {
                HotSpringSites.geyserRefused(corePos.getX(), corePos.getZ(), "a slope");
                return 0;
            }
        }
        // SPRING_SPACING: not with its cone or its flat over a pool already standing there.
        if (spaced() && HotSpringSites.springBuiltNear(level, corePos.getX(), corePos.getZ(), geyserReach(magnitude) + 2,
                com.jeladastudios.ftsgeology.eruption.GeyserCone.reach(magnitude), List.of())) {
            HotSpringSites.geyserRefused(corePos.getX(), corePos.getZ(), "built pool near");
            return 0;
        }
        // Natural packed mud under a natural geyser's flat and cone counts as ground in worlds made with GEYSER_MUD.
        buildSystem(level, corePos, chamberH, magnitude, rng, com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_MUD));
        GeysersMod.LOGGER.debug("Geyser system (magnitude {}) placed at {}", magnitude, corePos);
        return 0;
    }

    /**
     * How far past a cored geyser's cone the land is read for a slope, and the most it may rise or fall there
     * (GEYSER_FIELDS).
     */
    static final int CORED_SLOPE_PAST = 4, CORED_SLOPE_MOST = 4;

    /** The most the ground may rise and fall under a cored geyser's cone, blocks (FITTED_SPRINGS). */
    static final int CORED_LEVEL_MOST = 2;

    /**
     * The magnitude a geyser may have here (FITTED_SPRINGS): as rolled where the ground is level under its whole cone, else
     * the largest of a class below that has it so, or 0.
     */
    static int levelMagnitude(HotSpringSites.Ground ground, int x, int z, int magnitude) {
        for (int m : new int[]{magnitude, 12, 7}) {
            if (m > magnitude) continue;
            int r = com.jeladastudios.ftsgeology.eruption.GeyserCone.reach(m) + 1;
            if (HotSpringSites.rise(ground, x, z, r, CORED_LEVEL_MOST) <= CORED_LEVEL_MOST) return m;
        }
        return 0;
    }

    /** The most of a natural geyser's footprint that may be ground not the land's own (GEYSER_SITING). */
    static final double FOREIGN_MOST = 0.2;

    /** Other places in the chunk a natural geyser is tried at when its first one is refused (GEYSER_SITING). */
    private static final int SITE_TRIES = 4;

    /**
     * Where a natural geyser goes in this chunk (GEYSER_SITING): the place drawn, unless more than {@link #FOREIGN_MOST}
     * of the ground its flat and cone cover tops out in blocks the land did not lay (a build, or a mod's packed mud, which
     * the cone and flat step round, leaving a ragged hole); then the first of a few other places in the chunk, picked by
     * the seed, that passes. Null where none does.
     */
    private static int[] geyserSite(ServerLevel level, ChunkPos cp, int x, int z, int magnitude) {
        int reach = Math.max(com.jeladastudios.ftsgeology.eruption.GeyserCone.reach(magnitude), 2);
        if (foreignShare(level, x, z, reach) <= FOREIGN_MOST) return new int[]{x, z};
        for (int i = 0; i < SITE_TRIES; i++) {
            long h = com.jeladastudios.ftsgeology.util.SeedHash.hash(level.getSeed(), cp.x, cp.z, 0x6E75E1L + i);
            int ax = cp.getMinBlockX() + 2 + (int) (com.jeladastudios.ftsgeology.util.SeedHash.rand01(h) * 12);
            int az = cp.getMinBlockZ() + 2 + (int) (com.jeladastudios.ftsgeology.util.SeedHash.rand01(h * 31 + 7) * 12);
            if (foreignShare(level, ax, az, reach) <= FOREIGN_MOST) return new int[]{ax, az};
        }
        return null;
    }

    /**
     * The share of the columns within a reach of a place, every second one read, whose top is a block the land did not
     * lay ({@link EruptionHandler#isPlayerPlaced}). Columns in chunks not loaded are not read.
     */
    static double foreignShare(ServerLevel level, int x, int z, int reach) {
        int read = 0, foreign = 0;
        for (int dx = -reach; dx <= reach; dx += 2) {
            for (int dz = -reach; dz <= reach; dz += 2) {
                if (dx * dx + dz * dz > reach * reach) continue;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE) continue;
                read++;
                if (EruptionHandler.isPlayerPlaced(level.getBlockState(new BlockPos(x + dx, g, z + dz)))) foreign++;
            }
        }
        return read == 0 ? 0.0 : foreign / (double) read;
    }

    /**
     * Places a full deep geyser system with its core at {@code corePos}, after the same safety check
     * as natural generation.
     */
    public static boolean forcePlace(ServerLevel level, BlockPos corePos, int magnitude, RandomSource rng) {
        return forcePlace(level, corePos, magnitude, rng, false);
    }

    /** Allows placement commands to use natural packed mud for the geyser's surface deposits. */
    public static boolean forcePlace(ServerLevel level, BlockPos corePos, int magnitude, RandomSource rng,
                                     boolean allowPackedMud) {
        int maxY = GeyserConfig.RETROGEN_MAX_Y.get();
        int chamberH = GeyserConfig.CHAMBER_TARGET_HEIGHT.get();
        if (corePos.getY() + chamberH + 1 >= maxY) return false;        // must fit below the ceiling
        if (corePos.getY() <= level.getMinBuildHeight() + 1) return false; // no room beneath for the heat source
        buildSystem(level, corePos, chamberH, magnitude, rng, allowPackedMud, false);
        return true;
    }

    /** Does the groundwater let a spring come up here: always on a spring line, with falling odds over dry ground. */
    private static boolean waterAllows(ServerLevel level, int x, int z, RandomSource rng) {
        if (!GeyserConfig.WATER_TABLE_ENABLED.get()) return true;
        com.jeladastudios.ftsgeology.hydrology.WaterTable.Sample table =
                com.jeladastudios.ftsgeology.hydrology.WaterTable.sampleCached(level, x, z);
        if (table.isSpringLine(level.getSeaLevel())) return true;
        return rng.nextDouble() < net.minecraft.util.Mth.clamp(1.0 - table.depthToWater() / 24.0, 0.3, 1.0);
    }

    static void generateHotSpring(ServerLevel level, ChunkPos cp, RandomSource rng) {
        int x = cp.getMinBlockX() + rng.nextInt(12) + 2, z = cp.getMinBlockZ() + rng.nextInt(12) + 2;
        // On a continental rift's axis (relief world, RIFT_ECHELON) the pool sits as near the crack as the chunk lets it:
        // of a few places in the chunk, the one nearest the crack's edge. Put anywhere in the chunk, a spring whose chunk
        // was chosen for the crack stood a dozen blocks off it, its rings further.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_ECHELON)
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z) > 0) {
            // Since FISSURE_LEVELS no nearer than the widest pool reaches: one laid over the crack hung over its air.
            double clear = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS)
                    ? HotSpringSites.crackClearance(HotSpringShape.MAX_STAGE) : 0;
            double best = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, 64.0);
            if (best < 0) best = 64.0;
            else if (best < clear) best = Double.MAX_VALUE;
            for (int i = 0; i < AXIS_SPRING_TRIES; i++) {
                int cx = cp.getMinBlockX() + rng.nextInt(12) + 2, cz = cp.getMinBlockZ() + rng.nextInt(12) + 2;
                double d = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(cx, cz, 64.0);
                if (d >= clear && d < best) {
                    best = d;
                    x = cx;
                    z = cz;
                }
            }
        }
        // Not on a named mountain's own body or its snow (round 186, see NamedMountain); its valleys keep their springs.
        if (onNamedMountain(level, x, z)) return;
        placeHotSpringAt(level, x, z);
    }

    /** Whether a column of a made chunk is on a named mountain's own body or its snow (see NamedMountain). */
    private static boolean onNamedMountain(ServerLevel level, int x, int z) {
        NamedMountain mountain = NamedMountain.near(x, z);
        return mountain != null && mountain.heatOff(level, x,
                level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
    }

    /** Places in a chunk tried for the one nearest a rift's crack, when the chunk is on the axis. */
    private static final int AXIS_SPRING_TRIES = 6;

    // === Spaced springs (SPRING_SPACING) ====================================

    /** Whether a world's springs are spaced by the seed's claims and kept off pools already standing (SPRING_SPACING). */
    static boolean spaced() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_SPACING);
    }

    /**
     * The chunk's dice {@link #yellowstoneSpring} threw before SPRING_SPACING, thrown the same way and let go: the place,
     * and the stage where the place was not on the named ground.
     */
    private static void yellowstoneDraws(ChunkPos cp, RandomSource rng) {
        int x = cp.getMinBlockX() + rng.nextInt(12) + 2, z = cp.getMinBlockZ() + rng.nextInt(12) + 2;
        if (!com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.reserved(x, z, 10)) rng.nextFloat();
    }

    /**
     * The chunk's dice {@link #generateHotSpring} threw before SPRING_SPACING, thrown the same way and let go: the place,
     * and on a rift's axis the places tried for the one nearest its crack.
     */
    private static void hotSpringDraws(ChunkPos cp, RandomSource rng) {
        int x = cp.getMinBlockX() + rng.nextInt(12) + 2, z = cp.getMinBlockZ() + rng.nextInt(12) + 2;
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_ECHELON)
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z) > 0) {
            for (int i = 0; i < AXIS_SPRING_TRIES; i++) {
                rng.nextInt(12);
                rng.nextInt(12);
            }
        }
    }

    /** Whether a chunk's spring is one of a Yellowstone basin's, by its middle: pure of where it is, so a neighbour can ask. */
    private static boolean basinChunk(ServerLevel level, int cx, int cz) {
        return net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.thermal(cx * 16 + 8, cz * 16 + 8) > 0;
    }

    /**
     * What the claims ask of any chunk in this world (SPRING_SPACING): the seed's roll and rank; the site, moved on a
     * rift's axis to the nearest of the chunk's places to the crack as {@link #generateHotSpring} moves it; the stage, a
     * basin's two or three or the country's two to four. Every answer is the generator's arithmetic and the seed's, never
     * the blocks, so it is the same asked of a chunk not yet built.
     */
    static SpringClaims.Chunks claimChunks(ServerLevel level) {
        long seed = level.getSeed();
        return new SpringClaims.Chunks() {
            @Override public double roll(int cx, int cz) { return SpringClaims.roll(seed, cx, cz); }
            @Override public long prio(int cx, int cz) { return SpringClaims.prio(seed, cx, cz); }
            @Override public int[] site(int cx, int cz) { return basinChunk(level, cx, cz) ? SpringClaims.site(seed, cx, cz) : spacedSite(seed, cx, cz); }
            @Override public int stage(int cx, int cz) {
                return basinChunk(level, cx, cz) ? SpringClaims.basinStage(seed, cx, cz) : SpringClaims.stage(seed, cx, cz);
            }
            // The room its terraces and twin may take (HotSpringSites.systemReach): chains outside the basins only.
            @Override public int systemReach(int cx, int cz) {
                boolean basin = basinChunk(level, cx, cz);
                return HotSpringSites.systemReach(seed, cx, cz, site(cx, cz), stage(cx, cz), !basin);
            }
        };
    }

    /**
     * A chunk's spring site outside the basins (SPRING_SPACING): the seed's, or on a continental rift's axis the nearest
     * of the chunk's places to the crack, no nearer than the widest pool reaches, as {@link #generateHotSpring} picks it
     * from the chunk's dice.
     */
    private static int[] spacedSite(long seed, int cx, int cz) {
        int[] s = SpringClaims.site(seed, cx, cz);
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_ECHELON)
                || com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(s[0], s[1]) <= 0) return s;
        double clear = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS)
                ? HotSpringSites.crackClearance(HotSpringShape.MAX_STAGE) : 0;
        double best = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(s[0], s[1], 64.0);
        if (best < 0) best = 64.0;
        else if (best < clear) best = Double.MAX_VALUE;
        for (int i = 1; i <= AXIS_SPRING_TRIES; i++) {
            int[] c = SpringClaims.candidate(seed, cx, cz, i);
            double d = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(c[0], c[1], 64.0);
            if (d >= clear && d < best) {
                best = d;
                s = c;
            }
        }
        return s;
    }

    /**
     * The chunk's spring in worlds made since SPRING_SPACING: built only where its roll fell under its chance and no
     * neighbour's spring that went before would touch it ({@link SpringClaims#claims}), at the claim's site and stage, so
     * whichever of two chunks is built first the same one of their springs stands. The ground is asked only then.
     */
    private static void spacedSpring(ServerLevel level, ChunkPos cp, double springChance, boolean basin) {
        // The spacing keeps out a good share of the springs rolled: more are rolled for it (round 260).
        springChance = Math.min(0.95, springChance * SPACED_CHANCE);
        long seed = level.getSeed();
        if (!(SpringClaims.roll(seed, cp.x, cp.z) < springChance)) return;
        SpringClaims.Chunks chunks = claimChunks(level);
        int[] s = chunks.site(cp.x, cp.z);
        if (!SpringClaims.claims(cp.x, cp.z, springChance, chunks)) {
            HotSpringSites.refused(s[0], s[1], "spacing");
            return;
        }
        if (!waterAllows(level, cp.getMinBlockX() + 8, cp.getMinBlockZ() + 8, SpringClaims.waterDie(seed, cp.x, cp.z))) return;
        int stage = chunks.stage(cp.x, cp.z);
        // Its terraces and twin held to the claim, as its first pool is (HotSpringSites.Claim).
        HotSpringSites.Claim claim = new HotSpringSites.Claim(chunks, cp.x, cp.z, !basinChunk(level, cp.x, cp.z));
        if (basin) {
            if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.reserved(s[0], s[1], 10)) return;
            HotSpringSites.placeHotSpringAt(level, s[0], s[1], stage, stage, claim);
        } else {
            if (onNamedMountain(level, s[0], s[1])) return;
            HotSpringSites.placeHotSpringAt(level, s[0], s[1], HotSpringShape.MAX_STAGE, stage, claim);
        }
    }

    /** {@link #waterAllows(ServerLevel, int, int, RandomSource)} with a die of the chunk's own rather than its dice. */
    private static boolean waterAllows(ServerLevel level, int x, int z, double die) {
        if (!GeyserConfig.WATER_TABLE_ENABLED.get()) return true;
        com.jeladastudios.ftsgeology.hydrology.WaterTable.Sample table =
                com.jeladastudios.ftsgeology.hydrology.WaterTable.sampleCached(level, x, z);
        if (table.isSpringLine(level.getSeaLevel())) return true;
        return die < net.minecraft.util.Mth.clamp(1.0 - table.depthToWater() / 24.0, 0.3, 1.0);
    }

    /** How far from a cored geyser's mouth its cone and its flat reach, blocks, the flat drawn out downhill at its widest. */
    static int geyserReach(int magnitude) {
        int flat = GeyserPlatform.radius(GeyserPlatform.sizeClass(magnitude)) + 1;
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CONE_SHAPES)) {
            flat = (int) Math.ceil(flat * (1.0 + GeyserPlatform.REACH_PAST));
        }
        return Math.max(com.jeladastudios.ftsgeology.eruption.GeyserCone.reach(magnitude), flat);
    }

    /**
     * Attempts a natural volcano in this chunk. Only called where the tectonic model generates magma,
     * so collision belts and strike-slip faults have none. {@link VolcanoBuilder#build} refuses sites
     * without room for a cone.
     */
    static void generateVolcano(ServerLevel level, ChunkPos cp, RandomSource rng) {
        int x = cp.getMinBlockX() + rng.nextInt(12) + 2;
        int z = cp.getMinBlockZ() + rng.nextInt(12) + 2;
        volcanoAt(level, x, z, rng, 96, com.jeladastudios.ftsgeology.volcano.VolcanoActivity.ACTIVE);
    }

    /** How far a slotted small volcano keeps from a large one's mountain (VOLC_FIELDS). */
    static final int SLOT_LARGE_MARGIN = 600;

    /**
     * A small composite volcano at its cell's seeded slot (VOLC_FIELDS, {@link com.jeladastudios.ftsgeology.volcano.CompositeSlots}):
     * only in the chunk that holds the slot point, and only where the slot is used and its basin has room. The slot
     * point is tried first, then up to three more points of the same chunk drawn from the slot's own dice, so a slot
     * whose point falls in a stream or on a crater rim still gets its cone a few blocks off. The chunk's dice are not
     * touched. The slot's die also says how alive its cone is ({@link com.jeladastudios.ftsgeology.volcano.CompositeSlots#activity}):
     * about half its stratovolcanoes are dormant or extinct.
     */
    private static void slotVolcano(ServerLevel level, ChunkPos cp) {
        // volcanoSpawnChance 0 still turns natural small volcanoes off, as it did when it was the chunk's die.
        if (GeyserConfig.VOLCANO_SPAWN_CHANCE.get() <= 0) return;
        long seed = level.getSeed();
        int cx = com.jeladastudios.ftsgeology.volcano.CompositeSlots.cellOf(cp.getMinBlockX());
        int cz = com.jeladastudios.ftsgeology.volcano.CompositeSlots.cellOf(cp.getMinBlockZ());
        int[] at = com.jeladastudios.ftsgeology.volcano.CompositeSlots.slot(seed, cx, cz);
        // Where rivers go round the volcanoes (CONE_RIVERS) a slot's cone is seated a little way off its point if a river
        // is in its way: any chunk that near the point may be the one that holds it.
        boolean seated = com.jeladastudios.ftsgeology.volcano.ConeGround.on();
        int off = seated ? SEAT_RINGS * SEAT_STEP + 16 : 0;
        if (Math.abs((at[0] >> 4) - cp.x) > off >> 4 || Math.abs((at[1] >> 4) - cp.z) > off >> 4) return;
        com.jeladastudios.ftsgeology.volcano.CompositeSlots.Fit heat = GeyserConfig.TECTONIC_PLACEMENT.get()
                ? (x, z) -> GeothermalSuitability.at(level, x, z).volcano()
                : (x, z) -> 1.0;
        if (seated) {
            // The seat only for a slot in use, and the slots round it only in the one chunk that holds the seat.
            if (!com.jeladastudios.ftsgeology.volcano.CompositeSlots.used(seed, cx, cz, heat)) return;
            at = slotSeat(level, cx, cz);
            if (at[0] >> 4 != cp.x || at[1] >> 4 != cp.z) return;
        }
        if (!com.jeladastudios.ftsgeology.volcano.CompositeSlots.kept(seed, cx, cz, heat)) return;
        RandomSource own = RandomSource.create(com.jeladastudios.ftsgeology.volcano.CompositeSlots.rollSeed(seed, cx, cz));
        com.jeladastudios.ftsgeology.volcano.VolcanoActivity activity =
                com.jeladastudios.ftsgeology.volcano.CompositeSlots.activity(seed, cx, cz);
        int px = Mth.clamp(at[0] - cp.getMinBlockX(), 2, 13), pz = Mth.clamp(at[1] - cp.getMinBlockZ(), 2, 13);
        for (int i = 0; i < 4; i++) {
            if (i > 0) {
                px = own.nextInt(12) + 2;
                pz = own.nextInt(12) + 2;
            }
            com.jeladastudios.ftsgeology.volcano.SmallVolcanoes.Cone cone =
                    volcanoAt(level, cp.getMinBlockX() + px, cp.getMinBlockZ() + pz, own, SLOT_LARGE_MARGIN, activity);
            if (cone != null) {
                // What stands in the slot, for /geology find volcano: an extinct cone has no core to find it by.
                com.jeladastudios.ftsgeology.volcano.SmallVolcanoes.record(level, cx, cz, cone);
                return;
            }
        }
        com.jeladastudios.ftsgeology.volcano.SmallVolcanoes.record(level, cx, cz,
                com.jeladastudios.ftsgeology.volcano.SmallVolcanoes.Cone.none(at[0], at[1]));
    }

    /** How many rings round a slot's point a seat for its cone is looked for on, and how far apart they are, blocks. */
    private static final int SEAT_RINGS = 4, SEAT_STEP = 32;
    /** The seats worked out, by slot cell: many chunks near one ask, and the search reads the rivers wide. */
    private static final java.util.Map<Long, int[]> SEATS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Forgets the seats: the server is stopping, and the next world may be another. */
    public static void clearSeats() {
        SEATS.clear();
    }

    /**
     * Where the cone of a slot in use stands (CONE_RIVERS): the slot's point, or the nearest place round it where its foot
     * keeps off the rivers and lakes; where none has room for the cone as rolled, the one with room for the largest, and
     * the slot's point where there is room for none. Worked out from the seed, the plates and the river network alone, so
     * it is the same whichever chunk asks first. A slot's points are far enough apart for two cones to keep apart still.
     * Every place asked about lies within the river squares a chunk near the point waited for (RetrogenHandler).
     */
    public static int[] slotSeat(ServerLevel level, int cx, int cz) {
        long seed = level.getSeed();
        long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        int[] known = SEATS.get(key);
        if (known != null) return known;
        int[] point = com.jeladastudios.ftsgeology.volcano.CompositeSlots.slot(seed, cx, cz), best = point;
        com.jeladastudios.ftsgeology.volcano.VolcanoActivity activity =
                com.jeladastudios.ftsgeology.volcano.CompositeSlots.activity(seed, cx, cz);
        int most = -1;
        long started = System.nanoTime();
        search:
        for (int ring = 0; ring <= SEAT_RINGS; ring++) {
            for (int k = 0; k < (ring == 0 ? 1 : 8); k++) {
                double a = Math.PI * 0.25 * k + ring * 0.39;
                int x = point[0] + (int) Math.round(Math.cos(a) * ring * SEAT_STEP);
                int z = point[1] + (int) Math.round(Math.sin(a) * ring * SEAT_STEP);
                double g = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(x, z);
                if (ring > 0 && g <= level.getSeaLevel() + 3) continue;
                int rolled = naturalMagnitude(level, x, z, RandomSource.create(
                        com.jeladastudios.ftsgeology.volcano.CompositeSlots.rollSeed(seed, cx, cz)));
                int fits = VolcanoBuilder.clearOfRivers(level, new BlockPos(x, (int) g, z), rolled, activity);
                if (fits > most) {
                    most = fits;
                    best = new int[] {x, z};
                }
                if (fits == rolled) break search;
            }
        }
        SEATS.put(key, best);
        GeysersMod.LOGGER.debug("Small volcano slot {},{}: seat {},{}, magnitude {}, {} us", point[0], point[1], best[0], best[1], most,
                (System.nanoTime() - started) / 1000);
        return best;
    }

    /** The magnitude a small volcano is rolled at a place: a busy arc or rift builds big, a plume bigger, a quiet margin small. */
    private static int naturalMagnitude(ServerLevel level, int x, int z, RandomSource rng) {
        double stress = com.jeladastudios.ftsgeology.tectonics.TectonicMap.sampleCached(level, x, z).stress();
        double plume = com.jeladastudios.ftsgeology.tectonics.HotspotMap.plumeStrength(level, x, z);
        return Math.min(19, 8 + (int) Math.round(8 * stress) + rng.nextInt(4) + (int) Math.round(4 * plume));
    }

    /**
     * For the cone survey: the slots in use whose point lies in a square and dry, how many of their cones, as rolled,
     * would stand over a river or a lake at the slot's own point, and what becomes of those: seated a little way off,
     * made smaller there, or left out. Not where the ground itself turns a cone down.
     */
    public static String slotRivers(ServerLevel level, int x, int z, int half) {
        long seed = level.getSeed();
        com.jeladastudios.ftsgeology.volcano.CompositeSlots.Fit heat = (a, b) -> GeothermalSuitability.at(level, a, b).volcano();
        int dry = 0, over = 0, moved = 0, smaller = 0, none = 0;
        StringBuilder where = new StringBuilder();
        for (int cx = com.jeladastudios.ftsgeology.volcano.CompositeSlots.cellOf(x - half); cx <= com.jeladastudios.ftsgeology.volcano.CompositeSlots.cellOf(x + half); cx++) {
            for (int cz = com.jeladastudios.ftsgeology.volcano.CompositeSlots.cellOf(z - half); cz <= com.jeladastudios.ftsgeology.volcano.CompositeSlots.cellOf(z + half); cz++) {
                int[] at = com.jeladastudios.ftsgeology.volcano.CompositeSlots.slot(seed, cx, cz);
                if (!com.jeladastudios.ftsgeology.volcano.CompositeSlots.kept(seed, cx, cz, heat)) continue;
                double g = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(at[0], at[1]);
                if (g <= level.getSeaLevel() + 3 || com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(at[0], at[1]).within(0.0)) continue;
                dry++;
                long dice = com.jeladastudios.ftsgeology.volcano.CompositeSlots.rollSeed(seed, cx, cz);
                var activity = com.jeladastudios.ftsgeology.volcano.CompositeSlots.activity(seed, cx, cz);
                int rolled = naturalMagnitude(level, at[0], at[1], RandomSource.create(dice));
                boolean clear = VolcanoBuilder.clearOfRivers(level, new BlockPos(at[0], (int) g, at[1]), rolled, activity) == rolled;
                int[] seat = slotSeat(level, cx, cz);
                int there = naturalMagnitude(level, seat[0], seat[1], RandomSource.create(dice));
                int fits = VolcanoBuilder.clearOfRivers(level, new BlockPos(seat[0],
                        (int) com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(seat[0], seat[1]), seat[1]), there, activity);
                if (!clear) over++;
                if (!clear && fits < 0) none++;
                else if (!clear && fits < there) smaller++;
                else if (!clear) moved++;
                where.append(' ').append(at[0]).append(',').append(at[1]).append(clear ? " clear" : " over water, seat " + seat[0] + "," + seat[1])
                        .append(" m").append(rolled).append("->").append(fits).append(' ').append(activity).append(';');
            }
        }
        return " slots in use on dry ground " + dry + ", cones as rolled over a river or lake " + over + ": seated off it " + moved
                + ", smaller " + smaller + ", left out " + none + ":" + where;
    }

    /**
     * A small volcano with its summit at this column, if the ground takes it. {@code largeMargin} is how far it keeps
     * from a large volcano's mountain; {@code activity} what its slot rolled (a stratovolcano keeps it). The cone when
     * it is started, else null.
     */
    private static com.jeladastudios.ftsgeology.volcano.SmallVolcanoes.Cone volcanoAt(
            ServerLevel level, int x, int z, RandomSource rng, int largeMargin, com.jeladastudios.ftsgeology.volcano.VolcanoActivity activity) {
        // Real ground, not the tree canopy.
        int summitY = StepClear.bareY(level, x, z);
        if (summitY == Integer.MIN_VALUE) return null;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return null;   // never in a lake or the sea
        if (summitY <= level.getMinBuildHeight() + 20) return null;
        if ((ExplosionCraters.near(level, x, z, 24) || com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.near(level, x, z, 24)) || GiantPools.near(level, x, z, 24)) return null;
        BlockPos summit = new BlockPos(x, summitY, z);
        if (EruptionHandler.isPlayerPlaced(level.getBlockState(summit))) return null;

        // Not on the flank of a large one; the field is pure arithmetic, so no record is needed.
        if (com.jeladastudios.ftsgeology.volcano.VolcanoField.nearLarge(level, x, z, largeMargin)) return null;

        // The cone's size follows the heat under it: a busy arc or rift builds big, a plume bigger, a quiet
        // margin small.
        int magnitude = naturalMagnitude(level, x, z, rng);
        // Off the rivers with its whole foot, smaller if it has to be (CONE_RIVERS), not only with its middle.
        if (com.jeladastudios.ftsgeology.volcano.ConeGround.on()) {
            magnitude = VolcanoBuilder.clearOfRivers(level, summit, magnitude, activity);
            if (magnitude < 0) return null;
        }
        com.jeladastudios.ftsgeology.volcano.VolcanoSize size =
                com.jeladastudios.ftsgeology.volcano.VolcanoSize.forMagnitude(magnitude);
        com.jeladastudios.ftsgeology.volcano.VolcanoType type = VolcanoBuilder.buildNatural(level, summit, magnitude, size, activity);
        if (type != null) {
            GeysersMod.LOGGER.debug("Natural {} volcano (magnitude {}) placed at {}", size, magnitude, summit);
            return new com.jeladastudios.ftsgeology.volcano.SmallVolcanoes.Cone(x, z, summitY, type,
                    com.jeladastudios.ftsgeology.volcano.CompositeSlots.forType(activity, type), magnitude, true);
        }
        return null;
    }

    /**
     * Weighted size roll: most vents are small short-lived spouters, a few are mid-sized,
     * and large hour-long geysers are rare landmarks.
     */
    /** The chance of a hot spring, and of a cored geyser, a chunk has in the middle of a Yellowstone geyser basin. */
    static final double YELLOWSTONE_SPRINGS = 0.3, YELLOWSTONE_GEYSERS = 0.55;
    /** The chance of a spring in a chunk of the middle of a geothermal field (THERMAL_FIELDS). */
    static final double THERMAL_SPRINGS = 0.3;
    /** How many more springs are rolled where they are spaced (SPRING_SPACING), for those the spacing keeps out. */
    static final double SPACED_CHANCE = 1.5;

    /**
     * A spring in one of Yellowstone's basins: small pools mostly (stage two, now and then three), so the named great
     * pool stands out among them as Grand Prismatic does, and none on the ground kept round Old Faithful and Grand
     * Prismatic.
     */
    private static void yellowstoneSpring(ServerLevel level, ChunkPos cp, RandomSource rng) {
        int x = cp.getMinBlockX() + rng.nextInt(12) + 2, z = cp.getMinBlockZ() + rng.nextInt(12) + 2;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.reserved(x, z, 10)) return;
        HotSpringSites.placeHotSpringAt(level, x, z, rng.nextFloat() < 0.2f ? 3 : 2);
    }
    /**
     * Yellowstone's named places, each built where its spot falls in this chunk: Old Faithful (the largest cored
     * geyser), Grand Prismatic (a giant pool) and Mammoth's travertine terraces.
     */
    private static void yellowstoneSpots(ServerLevel level, ChunkPos cp, int minY, int chamberH, int maxY, RandomSource rng) {
        if (!com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.enabled()
                || !net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())) return;
        for (int which = 0; which < 3; which++) {
            int[] at = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.spot(which);
            if (at == null) continue;
            // Mammoth's hillside is laid a chunk at a time, by every chunk it covers.
            if (which == com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.MAMMOTH) {
                MammothTerraces.chunk(level, cp, at[0], at[1]);
                continue;
            }
            // Grand Prismatic's fan of mats, likewise a chunk at a time round it.
            if (which == com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.GRAND_PRISMATIC) {
                PrismaticFan.paintChunk(level, cp, at[0], at[1]);
            }
            if (at[0] >> 4 != cp.x || at[1] >> 4 != cp.z) continue;
            boolean built = switch (which) {
                case com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.GRAND_PRISMATIC -> {
                    boolean laid = HotSpringSites.placeGiantAt(level, at[0], at[1], true);
                    if (laid) PrismaticFan.closeGap(level, at[0], at[1]);
                    yield laid;
                }
                default -> {
                    BlockPos core = new BlockPos(at[0], minY + 1, at[1]);
                    if (core.getY() + chamberH >= maxY || !columnIsCarvable(level, core, chamberH, maxY)) yield false;
                    buildSystem(level, core, chamberH, 20, rng, com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                            com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_MUD));
                    yield true;
                }
            };
            GeysersMod.LOGGER.info("Yellowstone: {} at {}, {}: {}", which == 0 ? "Old Faithful" : "Grand Prismatic",
                    at[0], at[1], built ? "built" : "refused");
        }
    }

    static int pickMagnitude(RandomSource rng) {
        double r = rng.nextDouble();
        if (r < 0.75) return 5 + rng.nextInt(3);   // 5-7   common
        if (r < 0.95) return 8 + rng.nextInt(5);   // 8-12  uncommon
        return 13 + rng.nextInt(8);                // 13-20 rare landmark
    }

    /**
     * Verifies the whole vertical extent (heat source cell up through chamber + rock cap) is
     * natural rock/fluid only. If any player-placed block is present, or any cell sits at/above
     * the safety ceiling, the column is rejected.
     */
    static boolean columnIsCarvable(ServerLevel level, BlockPos core, int chamberH, int maxY) {
        for (int dy = -1; dy <= chamberH + 1; dy++) {
            BlockPos p = core.above(dy);
            if (p.getY() >= maxY) return false;                 // never breach the ceiling
            BlockState s = level.getBlockState(p);
            if (EruptionHandler.isPlayerPlaced(s)) return false; // respect player builds
            // Require solid-ish natural matrix around the chamber shell for realism.
            if (dy == chamberH + 1 && !(s.is(Blocks.DEEPSLATE) || s.is(Blocks.STONE) || com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.isRock(s)
                    || capsSince(level, p, s))) {
                return false; // need a real rock cap on top
            }
        }
        return true;
    }

    /**
     * GEYSER_CAPS: any of the land's own rock caps a chamber, whatever it is called: a full block with no fluid in it
     * that does not fall and holds nothing (no block entity). Under a caldera or a volcano the rock is altered rhyolite,
     * basalt or tuff, and a chamber there was refused for the name of its cap.
     */
    private static boolean capsSince(ServerLevel level, BlockPos p, BlockState s) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_CAPS)) return false;
        return s.isSolidRender(level, p) && s.getFluidState().isEmpty() && !s.hasBlockEntity()
                && !(s.getBlock() instanceof net.minecraft.world.level.block.FallingBlock);
    }

    static void buildSystem(ServerLevel level, BlockPos core, int chamberH, int magnitude, RandomSource rng, boolean allowPackedMud) {
        buildSystem(level, core, chamberH, magnitude, rng, allowPackedMud, true);
    }

    /** The same assembly for natural sites and commands; only the starting clock differs. */
    private static void buildSystem(ServerLevel level, BlockPos core, int chamberH, int magnitude, RandomSource rng,
                                    boolean allowPackedMud, boolean natural) {
        // A water basin over a heat bed, capped by rock; width and depth scale with magnitude.
        int rad = Mth.clamp(magnitude / 5, 1, 3);          // 1 -> 3x3, 3 -> 7x7
        // Mostly water with just a shallow air gap under the cap - a water reservoir, not an air
        // tank - so V_su stays high and pressure actually builds.
        int waterDepth = Math.max(1, chamberH - 1);

        // NATURAL_CHAMBERS: a hollow of its own shape, as many cells a layer as the box below, so the same pressure.
        boolean hollow = HotSpringSites.chambers();
        if (hollow) NaturalChamber.build(level, core, ModBlocks.GEYSER_CORE.get().defaultBlockState(), rad, chamberH, waterDepth);
        // 1. Containment floor, then a solid magma heat bed under the core. Fluid lava would mix with
        //    the chamber water or drain away; magma is inert and reads as full heat.
        if (!hollow) fillLayer(level, core.below(2), rad + 1, Blocks.DEEPSLATE);
        if (!hollow) {
            fillLayer(level, core.below(1), rad, Blocks.MAGMA_BLOCK);
            // Skin the bed's open faces, so a nearby cave does not show a slab of magma.
            MagmaSealing.sealSlab(level, core.below(1), rad);

            // 2. Core level: rock ring separating lava from water, with the core at its centre.
            fillLayer(level, core, rad, Blocks.DEEPSLATE);
            level.setBlock(core, ModBlocks.GEYSER_CORE.get().defaultBlockState(), FLAGS);
        }
        GeyserCoreBlockEntity coreBe =
                level.getBlockEntity(core) instanceof GeyserCoreBlockEntity be ? be : null;
        if (coreBe != null) coreBe.setMagnitude(magnitude);

        // 3. Water basin, then an air gap, walled against caves. No cap: the chamber opens into the vent.
        for (int dy = 1; dy <= chamberH && !hollow; dy++) {
            fillLayer(level, core.above(dy), rad, dy <= waterDepth ? Blocks.WATER : Blocks.AIR);
            ringWall(level, core.above(dy), rad + 1);
        }

        // 4. No pre-carved shaft: during eruptions VentPathfinder bores up a few blocks a second,
        //    erupting into any cave on the way, up to a fixed ceiling of the original ground plus a
        //    short chimney.
        // Its flat of sinter first (GEYSER_PLATFORM), which takes any tree off its mouth, so the mouth is set over the ground.
        // Then its cone on the flat (GEYSER_CONE), its throat open down the middle: the vent opens at the throat's top.
        int coneTop = Integer.MIN_VALUE;
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_PLATFORM)) {
            // The half steps round it come back once flat and cone both stand.
            try (com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps steps =
                         com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.open(level, false, core.getX(), core.getZ())) {
                GeyserPlatform.lay(level, core.getX(), core.getZ(), magnitude, allowPackedMud);
                if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                        com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_CONE)) {
                    int base = StepClear.bareY(level, core.getX(), core.getZ());
                    coneTop = com.jeladastudios.ftsgeology.eruption.GeyserCone.build(level, core.getX(), core.getZ(), base, magnitude, allowPackedMud);
                    if (coneTop != Integer.MIN_VALUE && coreBe != null) coreBe.setCone(base, coneTop - base);
                }
            }
        }
        int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, core.getX(), core.getZ());
        if (coreBe != null) {
            coreBe.setVentMouthY(coneTop != Integer.MIN_VALUE ? coneTop : surfaceY + SURFACE_CHIMNEY_HEIGHT);
        }
        // NATURAL_PIPES: its pipe laid whole, chamber to mouth, rather than bored up a few blocks an eruption.
        if (coreBe != null && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.NATURAL_PIPES)) {
            int top = layPipe(level, core, chamberH, coneTop != Integer.MIN_VALUE);
            if (top != Integer.MIN_VALUE) coreBe.setVentTopY(top);
        }

        // 5. Grow root-like side vents; record cave/air breakthroughs as secondary fumaroles.
        List<BlockPos> tips = VentNetwork.growBranches(level, core, chamberH, magnitude, rng);
        if (coreBe != null && !tips.isEmpty()) {
            coreBe.setFumaroleTips(tips);
        }
        if (coreBe != null) coreBe.initialiseCycle(natural);
    }

    /**
     * A cored geyser's pipe (NATURAL_PIPES): water from over its chamber up to under its mouth's ground, wandering on the
     * way ({@link NaturalPipe}), held inside its chunk; with a cone, the ground block under its throat is opened too, so the
     * pipe runs into it. The vent's trace then finds its mouth from the first play on.
     *
     * @return the top of the open way laid, or MIN_VALUE where the pipe was not laid
     */
    static int layPipe(ServerLevel level, BlockPos core, int chamberH, boolean cone) {
        int x = core.getX(), z = core.getZ();
        int ground = StepClear.bareY(level, x, z);
        int bottom = core.getY() + chamberH + 1;
        if (ground == Integer.MIN_VALUE || ground - 1 <= bottom + 4) return Integer.MIN_VALUE;
        int minX = (x & ~15) + 2, minZ = (z & ~15) + 2;
        List<BlockPos> cells = NaturalPipe.course(level.getSeed(), x, z, bottom, ground - 1, true,
                minX, minX + 11, minZ, minZ + 11);
        if (NaturalPipe.lay(level, cells, ModBlocks.SINTER.get().defaultBlockState()) == 0) return Integer.MIN_VALUE;
        for (BlockPos p : cells) {
            if (p.getY() == ground - 1 && p.getX() == x && p.getZ() == z && !level.getBlockState(p).is(Blocks.WATER)) return Integer.MIN_VALUE;
        }
        if (!cone) return ground - 1;
        BlockPos neck = new BlockPos(x, ground, z);
        if (!NaturalPipe.fits(level.getBlockState(neck))) return ground - 1;
        level.setBlock(neck, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(level.getBlockState(neck)));
        return ground;
    }

    /** Fills a solid square layer of side (2*rad+1), skipping player-placed blocks. */
    static void fillLayer(ServerLevel level, BlockPos center, int rad, net.minecraft.world.level.block.Block block) {
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dz = -rad; dz <= rad; dz++) {
                BlockPos p = center.offset(dx, 0, dz);
                if (EruptionHandler.isPlayerPlaced(level.getBlockState(p))) continue;
                // The heat bed stays vanilla magma, which is what the cores read as heat; it is sealed out of sight.
                BlockState put = block == Blocks.MAGMA_BLOCK ? block.defaultBlockState()
                        : com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, block.defaultBlockState());
                level.setBlock(p, put, FLAGS);
            }
        }
    }

    /** Seals the perimeter ring of a chamber layer with rock where it would otherwise leak (air/fluid). */
    static void ringWall(ServerLevel level, BlockPos center, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue; // perimeter cells only
                BlockPos p = center.offset(dx, 0, dz);
                BlockState s = level.getBlockState(p);
                if (EruptionHandler.isPlayerPlaced(s)) continue;
                if (s.isAir() || !s.getFluidState().isEmpty()) {
                    level.setBlock(p, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, Blocks.DEEPSLATE.defaultBlockState()), FLAGS);
                }
            }
        }
    }
}
