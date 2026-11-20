package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;

import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.entity.BlockEntityType;
import java.util.HashMap;
import java.util.Map;
import static com.jeladastudios.ftsgeology.volcano.VolcanoPlan.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.CalderaEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.ApronEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoSummit.*;

/**
 * Carves a whole volcano and its geothermal field.
 *
 * <p>The edifice is a height field: every column works out the height the finished mountain reaches
 * there and fills up from its own ground, so a floating block cannot be expressed. Profile, summit,
 * rock and vent layout come from {@link VolcanoType}, so the four types are different landforms, and
 * a caldera digs. Small and medium volcanoes are emitted as a {@link VolcanoJob}, a slice per tick;
 * large ones are written during world generation.</p>
 */
public final class VolcanoBuilder {

    private VolcanoBuilder() {}

    /** How far below the local ground a lava vein must stay so it can never break out of a slope. */
    static final int LAVA_SURFACE_CLEARANCE = 6;

    /** How far from its centre a large volcano's live finishing reaches: vents, chimneys and ponds. */
    static final int LARGE_LIVE_REACH = 64;

    /** How far either side of its centre a big fissure keeps level ground for its ponds. */
    static final int POND_SEGMENT = 40;

    /** Builds the volcano with its base at the given position. Returns false if the site was refused. */
    public static boolean build(ServerLevel level, BlockPos summit, int magnitude) {
        return build(level, summit, magnitude, VolcanoSize.SMALL);
    }

    /**
     * A small volcano a player lit (the igniter): as {@link #build(ServerLevel, BlockPos, int)}, but fitted to the room
     * there is where the world's own would be refused (VolcanoPlan.layoutFitted), and where it still cannot stand,
     * {@link VolcanoPlan#refusal()} says why.
     */
    public static boolean buildLit(ServerLevel level, BlockPos summit, int magnitude) {
        VolcanoType type = VolcanoType.forLocation(level, summit.getX(), summit.getZ(), magnitude, SiteDice.of(level));
        return build(level, summit, magnitude, type, VolcanoSize.SMALL, false, null, true);
    }

    /** Builds a volcano of the given size, its shape chosen by the setting. */
    public static boolean build(ServerLevel level, BlockPos summit, int magnitude, VolcanoSize size) {
        VolcanoType type = VolcanoType.forLocation(level, summit.getX(), summit.getZ(),
                magnitude, SiteDice.of(level));
        return build(level, summit, magnitude, type, size);
    }

    /**
     * Raises the mountain again over a core that survived an earthquake. Runs the shaping steps only,
     * never the reservoir, conduit, vents or core: a fresh core would rebuild again in a loop, and a
     * second reservoir would cut through the edifice. The height is pinned to the original mountain,
     * since the cone only adds where the ground is below target.
     *
     * @return true if the rebuild was queued
     */
    public static boolean rebuildEdifice(ServerLevel level, BlockPos base, int magnitude,
                                         VolcanoType type, int summitY, VolcanoSize size) {
        if (size == VolcanoSize.LARGE) return false;
        Ctx c = layout(level, base, magnitude, type, size);
        if (c == null) return false;
        c.noFlankCones = true;

        // Pin the profile to the original mountain instead of the fresh roll layout just made.
        if (summitY > c.baseY) {
            c.summitY = summitY;
            c.coneHeight = summitY - c.baseY;
            c.coneBaseR = c.coneHeight > 0
                    ? (int) Math.round(c.craterR + c.coneHeight * c.coneSlope)
                    : c.craterR;
            if (type == VolcanoType.FISSURE) c.coneBaseR = c.fissureHalf;
        }

        VolcanoJob job = new VolcanoJob(level, "rebuild " + type + " @ " + c.x + "," + c.z).area(c.x, c.z, c.clearReach + 1);
        // No ramparts: they are added on top of whatever stands, so a second pass would stack them.
        queueEdifice(job, c, false);
        addSummit(job, c);
        addCraterClearing(job, c);
        job.add(lvl -> sealExposedLava(lvl, c));
        job.add(lvl -> verifyContainment(lvl, c));
        return VolcanoJob.enqueue(job);
    }

    /**
     * Plans a volcano of an explicit shape and size and queues it for construction.
     *
     * <p>Refuses {@link VolcanoSize#LARGE}. Those are raised only while new terrain generates; see
     * {@link VolcanoField} and {@link #generateFieldChunk}.</p>
     */
    public static boolean build(ServerLevel level, BlockPos base, int magnitude, VolcanoType type,
                                VolcanoSize size) {
        return build(level, base, magnitude, type, size, false, null);
    }

    /** As {@link #build(ServerLevel, BlockPos, int, VolcanoSize)}, for a volcano world generation raises. */
    public static boolean buildNatural(ServerLevel level, BlockPos summit, int magnitude, VolcanoSize size) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEEDED_SITES)) {
            VolcanoType type = VolcanoType.forLocation(level, summit.getX(), summit.getZ(), magnitude, SiteDice.of(level));
            return build(level, summit, magnitude, type, size, true, null);
        }
        // Its shape, its layout and every step of its building rolled from its own place (SiteDice).
        long dice = com.jeladastudios.ftsgeology.util.SeedHash.hash(level.getSeed(), summit.getX(), summit.getZ(), VOLCANO_DICE);
        net.minecraft.util.RandomSource before = SiteDice.hold(net.minecraft.util.RandomSource.create(dice));
        try {
            VolcanoType type = VolcanoType.forLocation(level, summit.getX(), summit.getZ(), magnitude, SiteDice.of(level));
            return build(level, summit, magnitude, type, size, true, dice);
        } finally {
            SiteDice.release(before);
        }
    }

    /** Names a volcano's dice among everything else rolled from the world's seed. */
    private static final long VOLCANO_DICE = 0x7011CA40L;

    private static boolean build(ServerLevel level, BlockPos base, int magnitude, VolcanoType type,
                                 VolcanoSize size, boolean natural, Long dice) {
        return build(level, base, magnitude, type, size, natural, dice, false);
    }

    private static boolean build(ServerLevel level, BlockPos base, int magnitude, VolcanoType type,
                                 VolcanoSize size, boolean natural, Long dice, boolean fitted) {
        // A large one is raised here only for /geology place ... large, at the table's size (VolcanoPlan.layout); the
        // world's own are written while new terrain generates.
        Ctx c = fitted ? VolcanoPlan.layoutFitted(level, base, magnitude, type, size) : layout(level, base, magnitude, type, size);
        if (c == null) return false;
        c.natural = natural;

        VolcanoJob job = new VolcanoJob(level, size + " " + type + " @ " + c.x + "," + c.z).area(c.x, c.z, c.clearReach + 1);
        if (dice != null) job.dice(dice);

        // 1-4. Canopy, edifice, caldera and apron.
        queueEdifice(job, c, true);

        // 5. The summit: each type finishes differently.
        addSummit(job, c);
        addCraterClearing(job, c);

        // 6. Plumbing, once the vent position is known.
        addLavaDisc(job, c);
        job.add(lvl -> plantCore(lvl, c));
        job.add(lvl -> carveConduit(lvl, c));
        job.add(lvl -> growLavaBranches(lvl, c));

        // 7. Flank outlets, spaced apart and laid out in this type's own pattern.
        job.add(lvl -> chooseVents(lvl, c));
        for (int i = 0; i < c.ventCount; i++) {
            final int idx = i;
            job.add(lvl -> cutVent(lvl, c, idx));
        }
        job.add(lvl -> cutFumaroles(lvl, c));
        job.add(lvl -> recordVents(lvl, c));

        // 8. The geothermal field around it, then the safety sweep.
        job.add(lvl -> placeField(lvl, c));
        job.add(lvl -> sealExposedLava(lvl, c));
        job.add(lvl -> verifyContainment(lvl, c));

        if (!VolcanoJob.enqueue(job)) return false;
        GeysersMod.LOGGER.debug("Volcano {} (magnitude {}, cone {}) queued at {}, {}, {}",
                type, magnitude, c.coneHeight, c.x, c.baseY, c.z);
        return true;
    }

    /**
     * The shaping passes, a row of columns per step: canopy, cone, a caldera's excavation, the apron,
     * and a big fissure's ramparts. Shared by a build and a rebuild.
     */
    static void queueEdifice(VolcanoJob job, Ctx c, boolean ramparts) {
        // Strip the canopy off the whole footprint before anything is raised.
        forEachRow(job, c.clearReach, dx -> lvl -> clearSiteRow(lvl, c, dx));
        // And the crowns that clearing cut off their trunks, in the ring round it.
        forEachRow(job, c.clearReach + 5, dx -> lvl -> dropLooseCrownsRow(lvl, c, dx));
        // The edifice, in rows reaching as far as the lobed foot can swing.
        if (c.coneHeight > 0) {
            forEachRow(job, coneReach(c), dx -> lvl -> buildConeRow(lvl, c, dx));
        }
        // A caldera does the opposite: it excavates its floor and throws up a ring scarp.
        if (c.type.excavates()) {
            forEachRow(job, calderaRingReach(c), dx -> lvl -> carveCalderaRow(lvl, c, dx));
        }
        // The debris apron that blends whatever we built into the countryside.
        forEachRow(job, c.apronReach, dx -> lvl -> buildApronRow(lvl, c, dx));
        if (ramparts && hasRamparts(c)) {
            int reach = c.fissureHalf + 4;
            forEachRow(job, reach, dx -> lvl -> {
                for (int dz = -reach; dz <= reach; dz++) {
                    fissureRampartColumn(lvl, c, c.x + dx, c.z + dz, false);
                }
            });
        }
    }

    /** Queues one step per row of a square footprint, so no single step is a stall. */
    static void forEachRow(VolcanoJob job, int reach,
                                   java.util.function.IntFunction<VolcanoJob.Step> rowStep) {
        for (int dx = -reach; dx <= reach; dx++) {
            job.add(rowStep.apply(dx));
        }
    }

    // === Large volcanoes ====================================================

    /** Markers whose summit is queued, with the tick it was queued at. Server thread only. */
    static final Map<Long, Long> FINISHING = new HashMap<>();
    /** A queued summit that has not replaced its marker after this long is tried again. */
    static final long FINISH_RETRY_TICKS = 6000L;

    public static void clearFinishing() {
        FINISHING.clear();
    }

    /** Plans a large volcano from its field seed. The same site gives the same mountain on any thread. */
    /**
     * For the cone survey (round 267): how many cinder cones a site's plan sets on its flanks (FLANK_CONES), and whether
     * it is a rift's stratovolcano with a second summit (RIFT_STRATO).
     */
    public static String flankSummary(ServerLevel level, VolcanoField.Site site) {
        Ctx c = fieldCtx(level, site);
        if (c == null) return "";
        return " " + c.activity.name().toLowerCase(java.util.Locale.ROOT) + ", " + FlankCones.of(c).length + " flank cones"
                + (c.rift ? c.twinShare > 0 ? ", rift, twin summit" : ", rift" : "")
                + (c.breach != null ? String.format(java.util.Locale.ROOT, ", breached towards %.0f deg%s",
                SectorCollapse.bearingDegrees(c), c.breach.domeR() > 0 ? " with a dome" : "") : "");
    }

    static Ctx fieldCtx(ServerLevel level, VolcanoField.Site site) {
        Ctx c = fieldPlan(level, site);
        if (c != null) c.natural = true;
        return c;
    }

    private static Ctx fieldPlan(ServerLevel level, VolcanoField.Site site) {
        Ctx c = plan(level, site.x(), site.baseY(), site.z(), site.magnitude(), site.type(),
                VolcanoSize.LARGE, RandomSource.create(site.seed()),
                TectonicMap.sampleCached(level, site.x(), site.z()), site.setting(), site.age(), level.getSeaLevel(),
                site.setting().ocean() ? VolcanoField.seaTemperature(level, site.x(), site.z()) : 0.0, site.activity());
        if (c != null && c.isle != null) c.isle.coastLand = VolcanoField.coastLand(level, c);
        if (c != null) {
            c.highland = highlandAt(level, site.x(), site.z());
            c.greenFlank = c.highland && VolcanoGround.greenArc(level, site.x(), site.z());
            // A lost flank (SECTOR_COLLAPSE), from the site's seed alone.
            if (c.isle == null) c.breach = SectorCollapse.plan(c, site.seed());
        }
        return c;
    }

    /** Where a site's vent will stand once built: its summit, or for a lost flank its dome's top (SECTOR_COLLAPSE). */
    public static int ventHeight(ServerLevel level, VolcanoField.Site site) {
        Ctx c = fieldCtx(level, site);
        if (c == null || c.breach == null) return site.summitY();
        return (int) Math.round(c.breach.floorY0() + c.breach.domeH());
    }

    /** Whether a site's volcano has lost a flank (SECTOR_COLLAPSE): its Plinian eruption then cuts no second crater. */
    public static boolean breached(ServerLevel level, VolcanoField.Site site) {
        Ctx c = fieldCtx(level, site);
        return c != null && c.breach != null;
    }

    /**
     * A large volcano's cone at one column, as the terrain map draws it for the far view (FAR_VIEW): the top of its rock,
     * whether the column is in its crater, the surface of the lake a dead crater holds there (MIN_VALUE where none) and
     * whether its ground is bare: crater and rim, young lava, a dry highland shield's flank or thick fresh tephra, as
     * {@link VolcanoGround} lays them; and whether the column is past the cone on its apron, which keeps the rivers'
     * channels through it. In a world made since CRATER_LAKES, whether a dead crater's lake is frozen over at the column,
     * and the block its top shows as the chunks lay it: the ice, snow or packed ice of a frozen lake, the gravel, black
     * sand and tuff of its shelf and strand, a cinder cone's scoria; null where the map's own choice stands.
     */
    public record MapCone(int top, boolean crater, int lake, boolean bare, boolean apron, boolean cold, boolean iced, String face) {
        MapCone(int top, boolean crater, int lake, boolean bare, boolean apron) {
            this(top, crater, lake, bare, apron, false, false, null);
        }
    }

    /** How thick fresh tephra has to lie for the map to show bare ash. */
    private static final double MAP_ASH = 0.5;

    /** The plans the map has asked for, by site seed: a plan is worked out once, not once a sample. */
    private static final java.util.concurrent.ConcurrentHashMap<Long, java.util.Optional<Ctx>> MAP_PLANS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * A chosen large volcano's cone at a column over ground {@code ground}, from the same plan and profile the chunks
     * build it by ({@link VolcanoEdifice#coneTargetY}), and past the cone its apron ({@link ApronEdifice#mapRise});
     * null outside both, at sea, or for a volcano at sea. The map had no volcano in it: the far view showed flat country
     * where a cone stood, and where the chunks were made the mountain rose out of it as a wall.
     */
    public static MapCone mapCone(ServerLevel level, VolcanoField.Site site, int x, int z, int ground) {
        if (site.setting() != VolcanoSetting.LAND) return null;
        Ctx c = MAP_PLANS.computeIfAbsent(site.seed(), k -> java.util.Optional.ofNullable(fieldCtx(level, site))).orElse(null);
        if (c == null || c.isle != null) return null;
        double dx = x - c.x, dz = z - c.z;
        double dist = Math.sqrt(dx * dx + dz * dz), ang = Math.atan2(dz, dx);
        if (dist > Math.max(c.apronReach, c.coneBaseR) + 1) return null;
        int top = c.coneHeight > 0 ? coneTargetY(c, x, z, ground, dist, ang) : Integer.MIN_VALUE;
        // A river's gorge through the flank, as the chunks cut it (GORGES): its channel is the map's own ground.
        if (top != Integer.MIN_VALUE) {
            double[] gorge = VolcanoGorge.shape(c, x, z, dist, ang);
            int capped = VolcanoGorge.cap(gorge, top, VolcanoEdifice.gullySmooth(c, x, z, ground, dist, ang, top));
            if (capped == VolcanoGorge.CHANNEL) return null;
            // Its tunnel is under the cone: the map shows the cone over it.
            if (capped != VolcanoGorge.TUNNEL) top = capped;
        }
        if (top == Integer.MIN_VALUE) {
            int rise = ApronEdifice.mapRise(c, x, z, ground, level.getSeaLevel());
            if (rise > 0 && c.breach != null && SectorCollapse.lobe(c, x, z) != null) {
                var shown = SectorCollapse.depositSkin(c, x, z);
                var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(shown.getBlock());
                return new MapCone(ground + rise, false, Integer.MIN_VALUE, VolcanoGround.bare(c, x, z, ground + rise), true,
                        false, false, key == null ? null : key.toString());
            }
            if (rise <= 0) return null;
            return new MapCone(ground + rise, false, Integer.MIN_VALUE, VolcanoGround.tephra(c, x, z) > MAP_ASH, true);
        }
        // The amphitheatre of a lost flank is no crater full of hot rock (SECTOR_COLLAPSE).
        boolean crater = dist <= craterEdge(c, ang) && !SectorCollapse.inBand(c, x, z);
        // A sleeping large shield's or caldera's drained pit (CRATER_LAKES, DormantCrater.pitDepth): its crust, the shore
        // round it and the rises on it stand as the summit job sinks them, not level with the rim. The far view drew the
        // crater full to the brim where the chunks had a pit three to six blocks deep.
        int pit = DormantCrater.pitDepth(c);
        if (pit > 0) {
            CraterFloor.Shape s = DormantCrater.shape(c);
            int pdx = x - DormantCrater.centreX(c), pdz = z - DormantCrater.centreZ(c);
            if (CraterFloor.inLake(s, pdx, pdz)) {
                top = DormantCrater.floorY(c) + (DormantCrater.shaped(c) ? CraterFloor.rise(s, pdx, pdz) : 0);
                crater = true;
            }
        }
        boolean live = c.activity != VolcanoActivity.EXTINCT;
        boolean bare = VolcanoGround.bare(c, x, z, top) || VolcanoGround.bareFlank(c) || VolcanoGround.tephra(c, x, z) > MAP_ASH;
        int lake = crater && !live ? craterLakeY(c) : Integer.MIN_VALUE;
        // A dead crater's lake as the chunks lay it (CRATER_LAKES): its ice and snow, its shelf and strand.
        boolean iced = false;
        String face = null;
        if (lake != Integer.MIN_VALUE && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CRATER_LAKES)) {
            iced = top < lake && craterLakeIced(level, c);
            net.minecraft.world.level.block.state.BlockState shown = iced
                    ? lakeIce(CraterLake.ice(lakeOf(c), x, z, ang, lake - top))
                    : craterSkin(c, x, z, top, dist, ang, null);
            if (shown != null) {
                var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(shown.getBlock());
                face = key == null ? null : key.toString();
            }
        }
        // A flank cone's scoria (FLANK_CONES), as the chunks lay it over a grassed flank.
        if (face == null && FlankCones.of(c).length > 0) {
            int index = FlankCones.at(c, x, z);
            if (index >= 0) {
                int host = coneHostY(c, x, z, ground, dist, ang);
                var shown = FlankCones.skin(c, index, x, z, Math.max(0, top - host),
                        net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
                if (!shown.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)) {
                    var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(shown.getBlock());
                    face = key == null ? null : key.toString();
                }
            }
        }
        return new MapCone(top, crater, lake, bare, false, DormantCrater.applies(c), iced, face);
    }

    /** Forgets the map's plans: the server is stopping, and the next world may be another. */
    public static void clearMapPlans() {
        VolcanoGorge.clear();
        MAP_PLANS.clear();
    }

    /**
     * Whether a site stands in an arc's volcanic highland, where nothing grasses over a flank. Only the mod's own
     * world type has the roles; anywhere else every volcano greens as it always did.
     */
    static boolean highlandAt(ServerLevel level, int x, int z) {
        return GeologyWorld.isOwn(level) && GeologyRoles.roleAt(x, z) == GeologyRoles.Role.VOLCANIC_HIGHLAND;
    }

    /**
     * How far a large volcano planned from this seed would write anything, how far its mountain goes,
     * where its summit would stand, its crater radius and its foot; null if it cannot stand on this base at all.
     */
    public static int[] largeFootprint(ServerLevel level, int x, int baseY, int z, int magnitude,
                                       VolcanoType type, long seed) {
        return largeFootprint(level, x, baseY, z, magnitude, type, seed, VolcanoSetting.LAND, 0.0, 0.0);
    }

    /** The whole plan of a large volcano from its field seed; null if it cannot stand on this base at all. */
    static Ctx largePlan(ServerLevel level, int x, int baseY, int z, int magnitude, VolcanoType type, long seed,
                         VolcanoSetting setting, double age, double seaTemp) {
        Ctx c = plan(level, x, baseY, z, magnitude, type, VolcanoSize.LARGE, RandomSource.create(seed),
                TectonicMap.sampleCached(level, x, z), setting, age, level.getSeaLevel(), seaTemp,
                VolcanoActivity.of(seed, x, z, type, setting));
        if (c != null) {
            c.highland = highlandAt(level, x, z);
            c.greenFlank = c.highland && VolcanoGround.greenArc(level, x, z);
        }
        return c;
    }

    /** {@link #largeFootprint} for a setting; in the sea {@code baseY} is the sea floor. */
    public static int[] largeFootprint(ServerLevel level, int x, int baseY, int z, int magnitude, VolcanoType type,
                                       long seed, VolcanoSetting setting, double age, double seaTemp) {
        Ctx c = largePlan(level, x, baseY, z, magnitude, type, seed, setting, age, seaTemp);
        if (c == null) return null;
        if (c.isle != null) {
            return new int[] {c.clearReach, c.isle.edifice, c.summitY, c.craterR, (int) Math.round(c.isle.footR)};
        }
        int edifice = switch (type) {
            case CALDERA -> calderaRingReach(c);
            case FISSURE -> c.fissureHalf + 4;
            default -> coneReach(c);
        };
        return new int[] {c.clearReach, edifice, c.summitY, c.craterR, c.coneBaseR};
    }

    /**
     * Writes this chunk's share of a large volcano while the chunk is generated: the cone, a caldera's
     * floor and scarp, the apron and a fissure's ramparts. Nothing outside the chunk is read or written.
     *
     * @return how many columns of the volcano fell in this chunk
     */
    /** How far one column may stand over every neighbour of it on a volcano's flank, blocks, before it is cut down. */
    private static final int SPIKE = 3;
    public static final java.util.concurrent.atomic.LongAdder SPIKES_CUT = new java.util.concurrent.atomic.LongAdder();

    /**
     * Cuts down the lone columns a chunk's share of a volcano left standing over every neighbour round it: pillars of
     * basalt tens of blocks tall, hollow under them where a hole into a cave or a tree's crown at the chunk's edge was
     * read as the ground. A real flank has no such pillar. Only the neighbours inside the chunk are compared: the next
     * chunk's share may not be built yet.
     */
    private static void trimSpikes(WorldGenLevel level, ChunkPos cp) {
        int[] top = new int[256];
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) top[lx * 16 + lz] = TerrainProbe.groundY(level, cp.getMinBlockX() + lx, cp.getMinBlockZ() + lz);
        }
        int[] dxs = {1, -1, 0, 0}, dzs = {0, 0, 1, -1};
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int t = top[lx * 16 + lz];
                if (t == Integer.MIN_VALUE) continue;
                int high = Integer.MIN_VALUE, known = 0;
                for (int d = 0; d < 4; d++) {
                    int nx = lx + dxs[d], nz = lz + dzs[d];
                    if (nx < 0 || nx >= 16 || nz < 0 || nz >= 16) continue;
                    int n = top[nx * 16 + nz];
                    if (n == Integer.MIN_VALUE) continue;
                    known++;
                    high = Math.max(high, n);
                }
                if (known < 2 || t - high <= SPIKE) continue;
                int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                for (int y = high + 2; y <= t + 1; y++) level.setBlock(m.set(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                top[lx * 16 + lz] = high + 1;
                SPIKES_CUT.increment();
            }
        }
    }

    public static int generateFieldChunk(WorldGenLevel level, net.minecraft.world.level.chunk.ChunkGenerator generator,
                                         ChunkPos cp, VolcanoField.Site site) {
        Ctx c = fieldCtx(level.getLevel(), site);
        if (c == null) return 0;
        RandomSource rng = RandomSource.create(0L);
        long reach2 = (long) (c.clearReach + 1) * (c.clearReach + 1);
        int columns = 0;
        // The ground each column is built from, read before any column is written: a hole into a cave is roofed at
        // its rim rather than filled from its floor. The relief world has a map of its ground and reads the rim off
        // it; the others read the chunk round the column.
        int[] floor = null;
        if (c.isle == null) {
            int[] natural = new int[256];
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    natural[lx * 16 + lz] = TerrainProbe.groundY(level, cp.getMinBlockX() + lx, cp.getMinBlockZ() + lz);
                }
            }
            floor = generator instanceof com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator
                    ? TerrainProbe.reliefGround(cp.getMinBlockX(), cp.getMinBlockZ(), natural)
                    : TerrainProbe.buildGround(level, cp.getMinBlockX(), cp.getMinBlockZ(), natural);
        }
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int gx = cp.getMinBlockX() + lx, gz = cp.getMinBlockZ() + lz;
                long dx = gx - c.x, dz = gz - c.z;
                if (dx * dx + dz * dz > reach2) continue;
                // Seeded by the column alone, so its dice fall the same whichever chunk came first.
                rng.setSeed(com.jeladastudios.ftsgeology.util.SeedHash.columnSeed(site.seed(), gx, gz));
                columns++;
                if (c.isle != null) {
                    OceanColumn.column(level, c, gx, gz, rng);
                    continue;
                }
                if (c.coneHeight > 0) coneColumn(level, c, gx, gz, rng, true, floor[lx * 16 + lz]);
                if (c.type.excavates()) calderaColumn(level, c, gx, gz, rng, true);
                apronColumn(level, c, gx, gz, rng, true, floor[lx * 16 + lz]);
                if (hasRamparts(c)) fissureRampartColumn(level, c, gx, gz, true);
            }
        }
        if (columns > 0 && c.isle == null) trimSpikes(level, cp);
        // The mountain's own ground: fresh tephra downwind of a live one, and its biomes over its footprint.
        if (columns > 0) VolcanoGround.paint(level, generator, cp, c);
        // An ocean biome grows nothing on dry land, so the island plants its own, once all its columns here stand.
        if (c.isle != null) OceanColumn.plant(level, generator, c, cp, site.seed());
        // An extinct volcano, on land or an old island, has no core to finish.
        if (site.setting().active() && site.activity() != VolcanoActivity.EXTINCT
                && cp.x == SectionPos.blockToSectionCoord(c.x) && cp.z == SectionPos.blockToSectionCoord(c.z)) {
            placeMarker(level, c);
        }
        return columns;
    }

    /**
     * Leaves a core flagged as unfinished in the magma chamber. The crater, conduit, vents and core
     * need a live world, so once its chunk ticks the marker queues them; see {@link #finishFieldVolcano}.
     */
    static void placeMarker(WorldGenLevel level, Ctx c) {
        net.minecraft.resources.ResourceLocation id =
                BlockEntityType.getKey(ModBlockEntities.VOLCANO_CORE.get());
        if (id == null) return;
        BlockPos p = new BlockPos(c.x, c.reservoirY, c.z);
        level.setBlock(p, TfcCompat.translate(level, p, ModBlocks.VOLCANO_CORE.get().defaultBlockState()), 2);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id.toString());
        tag.putInt("x", p.getX());
        tag.putInt("y", p.getY());
        tag.putInt("z", p.getZ());
        tag.putBoolean(VolcanoCoreBlockEntity.FIELD_PENDING, true);
        // Replaces the placeholder the region put down for the new block, so the core loads flagged.
        level.getChunk(p).setBlockEntityNbt(tag);
    }

    /**
     * Finishes a large volcano's summit from its marker: crater, core, conduit, vents and chimneys.
     * Called by the marker once a second until the chamber's lava has replaced it.
     */
    public static void finishFieldVolcano(ServerLevel level, BlockPos marker) {
        long key = marker.asLong();
        Long queued = FINISHING.get(key);
        if (queued != null && level.getGameTime() - queued < FINISH_RETRY_TICKS) return;
        // The field's cell round it not worked out yet (after a restart the cache starts empty, and on the server thread
        // an unknown cell reads as no site): asked for, and the marker tries again in a second, rather than taking
        // "not known yet" for "no site here" and turning a good marker to rock.
        if (!VolcanoField.readyAround(level, marker.getX(), marker.getZ(), 0)) return;

        VolcanoField.Site site = VolcanoField.siteAt(level, marker.getX(), marker.getZ());
        Ctx c = site == null ? null : fieldCtx(level, site);
        if (c == null || c.reservoirY != marker.getY()) {
            // Nothing in the field accounts for this core, so the field no longer agrees with the world.
            // Rock is better than a core with no mountain over it.
            GeysersMod.LOGGER.warn("Large volcano marker at {} matches no planned site; removed", marker);
            level.setBlock(marker, TfcCompat.translate(level, marker, Blocks.BASALT.defaultBlockState()), 3);
            return;
        }
        int area = Math.max(c.liveReach, (int) Math.ceil(c.lakeOuter)) + 8;
        // The work below asks for its own ground round the crater (VolcanoJob.area) and waits for it; with that off it
        // waits for players to have loaded all of it, which a short view distance may never do.
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.LARGE_SUMMIT_LOADS_GROUND.get() && !loaded(level, c.x, c.z, area)) return;
        if (com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(level, marker)) return;

        // Dropped unfinished (its ground gone for good), it is no longer being finished: the marker may ask again.
        VolcanoJob job = new VolcanoJob(level, "large " + c.type + " summit @ " + c.x + "," + c.z).area(c.x, c.z, area)
                .onDropped(() -> FINISHING.remove(key));
        if (c.type.excavates()) job.add(lvl -> collectCalderaLake(lvl, c));
        addSummit(job, c);
        addCraterClearing(job, c);
        // A dormant volcano's lake has crusted over its vent.
        job.add(lvl -> sealCrater(lvl, c));
        // A lost flank's amphitheatre has no funnel to shape (SECTOR_COLLAPSE): its vent is seated in its dome.
        if (c.breach == null && DormantCrater.shaped(c)) {
            int wall = DormantCrater.roughReach(c);
            for (int dx = -wall; dx <= wall; dx++) {
                final int row = dx;
                job.add(lvl -> DormantCrater.roughRow(lvl, c, row));
            }
            int pool = DormantCrater.shapeReach(c);
            for (int dx = -pool; dx <= pool; dx++) {
                final int row = dx;
                job.add(lvl -> DormantCrater.shapeRow(lvl, c, row));
            }
            job.add(lvl -> DormantCrater.vents(lvl, c));
        }
        if (c.breach == null && DormantCrater.applies(c)) {
            int across = DormantCrater.dressReach(c);
            for (int dx = -across; dx <= across; dx++) {
                final int row = dx;
                job.add(lvl -> DormantCrater.dressRow(lvl, c, row));
            }
            job.add(lvl -> DormantCrater.dressVents(lvl, c));
        }
        addLavaDisc(job, c);
        job.add(lvl -> plantCore(lvl, c));
        job.add(lvl -> carveConduit(lvl, c));
        job.add(lvl -> growLavaBranches(lvl, c));
        // Only a live volcano leaks lava from its flank vents.
        if (c.activity == VolcanoActivity.ACTIVE) {
            job.add(lvl -> chooseVents(lvl, c));
            for (int i = 0; i < c.ventCount; i++) {
                final int idx = i;
                job.add(lvl -> cutVent(lvl, c, idx));
            }
        }
        job.add(lvl -> cutFumaroles(lvl, c));
        job.add(lvl -> DormantCrater.dressFlanks(lvl, c));
        job.add(lvl -> recordVents(lvl, c));
        // Hot springs round a sleeping caldera's vent, fed by the heat still under it.
        if (c.activity == VolcanoActivity.DORMANT && c.type == VolcanoType.CALDERA) job.add(lvl -> placeField(lvl, c));
        job.add(lvl -> sealExposedLava(lvl, c));
        job.add(lvl -> verifyContainment(lvl, c));
        // Finished after its summit was blown off (its land loaded only now, or blown while this ran): cut down again.
        job.add(lvl -> {
            if (com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.blown(lvl, c.x, c.z)) {
                com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.redo(lvl, c.x, c.z);
            }
        });
        job.add(lvl -> FINISHING.remove(key));
        if (VolcanoJob.enqueue(job)) {
            FINISHING.put(key, level.getGameTime());
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Large {} at {}, {}: finishing its summit (base Y {}, summit Y {}, {})",
                    c.type, c.x, c.z, c.baseY, c.summitY, c.activity);
        }
    }

    /** Lists a large caldera's lake for its core, since generation laid it with no live pass to record it. */
    static void collectCalderaLake(ServerLevel level, Ctx c) {
        int r = (int) Math.ceil(c.lakeR) + 1;
        int lx = (int) Math.round(c.lakeX), lz = (int) Math.round(c.lakeZ);
        // A sleeping caldera's pool has sunk into a pit of its own (CRATER_LAKES): each crust cell goes down with it, and
        // it is the sunk cell that is listed, for the seal and for the lava when it wakes.
        int pit = DormantCrater.pitDepth(c);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (!inLake(c, lx + dx, lz + dz)) continue;
                BlockPos p = new BlockPos(lx + dx, c.calderaFloorY - 1, lz + dz);
                // A dormant lake was laid as crust, so it is listed by its shape for the seal.
                if (c.activity == VolcanoActivity.DORMANT || level.getBlockState(p).getFluidState().is(FluidTags.LAVA)) {
                    c.molten.add(pit > 0 ? DormantCrater.sink(level, p, pit) : p);
                }
            }
        }
        if (pit > 0) DormantCrater.wallPit(level, c, pit);
    }

    /** True when every chunk within {@code radius} blocks is loaded. */
    static boolean loaded(ServerLevel level, int x, int z, int radius) {
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx, cz)) return false;
            }
        }
        return true;
    }
}
