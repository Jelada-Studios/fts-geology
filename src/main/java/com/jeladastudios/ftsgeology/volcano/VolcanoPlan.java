// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.worldgen.HotSpringShape;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import java.util.ArrayList;
import java.util.List;
import static com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.CalderaEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.ApronEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoSummit.*;

/** Works out a volcano's dimensions from a random source, and checks the ground can carry it. */
public final class VolcanoPlan {

    private VolcanoPlan() {}

    // === Layout =============================================================

    /** Everything the steps need to know, computed once up front and then shared by all of them. */
    static final class Ctx {
        VolcanoType type;
        VolcanoSize size = VolcanoSize.SMALL;
        double coneSlope;
        /** Half the length of a fissure's line. */
        int fissureHalf;
        /** A caldera's ring scarp: how high it stands at its crest, and how far out it comes down. */
        double rimLift;
        int rimWidth = 6;
        /** Outer edge of a caldera's lava lake, from the centre. */
        double lakeOuter;
        /** A big caldera's round lava lake: its centre and radius. */
        double lakeX, lakeZ, lakeR;
        /** A big caldera's water lake on the floor, across from the lava lake: its centre and radius. */
        double pondX, pondZ, pondR;
        /** Length of one en-echelon segment of a fissure. */
        int segLen = 8;
        /**
         * How far from the centre the live finishing of a large volcano may reach. Zero means no
         * limit, which is right for anything built in one go into an area that is already loaded.
         */
        int liveReach;
        /** How much bigger than the size table this volcano is built, every length in blocks: see {@link #largeScale}. */
        double scale = 1.0;
        int magnitude;
        int x, z, baseY;
        int coneHeight, summitY, craterR, coneBaseR;
        int reservoirY, reservoirR;
        int clearReach, apronReach;
        /** How far the apron runs out past the edifice's own foot at each bearing. */
        double apronLen;
        /** Lava levels of a big fissure's ponds, by distance along the line, worked out once each. */
        final java.util.Map<Integer, Integer> pondLevels = new java.util.HashMap<>();
        int calderaFloorY, domeR, domeH;
        double lakeAngle, lakeWidth;
        double phaseA, phaseB, phaseC;
        int bandSeed;
        /**
         * The frozen lava flows down the flanks: a bearing and a wander phase each, and how far
         * they run. See {@link #flowAt}.
         */
        int flows;
        double[] flowAim = new double[0];
        double[] flowPhase = new double[0];
        double flowReach;
        /** Widens the tongues with the mountain, so a shield is not threaded rather than striped. */
        double flowWidth = 1.0;
        /** Exponent of the flank profile: above 1 concave. */
        double flankExponent = 1.0;
        /** Height of the ridges and gullies down the flank; 0 for a smooth one. */
        double ridgeHeight;
        double strikeX = 1, strikeZ = 0;
        int ventCount;
        /** Filled in by the summit step: the lava cell the core sits under. */
        BlockPos vent;
        int coreCraterR = 3;
        final List<BlockPos> ventSites = new ArrayList<>();
        final List<BlockPos> vents = new ArrayList<>();
        /** Steam-vent chimneys on the flanks: quiet most of the time, filthy during an eruption. */
        final List<BlockPos> fumaroles = new ArrayList<>();
        /**
         * Cells meant to be lava between eruptions: the crater pool, a caldera's lake, every pond of
         * a fissure swarm. Listed because a radius is the wrong shape for most of them.
         */
        final List<BlockPos> molten = new ArrayList<>();
        /** The ocean half of the plan, for a volcano rising from the sea floor; null on land. */
        OceanEdifice.Isle isle;
        /** How alive it is: a dormant volcano's crater is sealed, an extinct one has no core at all. */
        VolcanoActivity activity = VolcanoActivity.ACTIVE;
        /**
         * Raised by world generation rather than by a player: its core wakes at a random point of its cycle, where one
         * put down by a command or an igniter goes off at once.
         */
        boolean natural;
        /** Standing in an arc's volcanic highland, where a flank stays tuff and scree instead of grassing over. */
        boolean highland;
        /** In a wet arc in a world made since its volcanoes grass over (round 132): a highland flank under the tree line green. */
        boolean greenFlank;
        /**
         * A small or medium cone in a world made with VOLC_FIELDS: the climate at its base, which its skin asks
         * ({@link ConeSkin}) where it used to be grass; null keeps the old grass.
         */
        ConeSkin.Climate skinClimate;
        /** The world's own biomes and clay bands, for the cover of a large cone's skirt (VOLCANO_SKIRTS); null in older worlds. */
        volatile SkirtCover.Ground skirt;
        /** With {@link #skinClimate}: the cone stands on a geothermal basin's floor, where sinter takes the grass's place. */
        boolean skinHot;
        /** The crater cells a dormant volcano keeps crusted over, which turn to lava only while it erupts. */
        final List<BlockPos> seal = new ArrayList<>();
        /** A shaped dormant crater (CRATER_DOMES): the fumaroles of its floor's field, and how high rock stands on its crust. */
        int craterVents, craterRise;
        /** How many of its fumaroles have had the ground round them bleached (CRATER_DOMES). */
        int dressed;
        /**
         * An extinct crater's lake (CRATER_LAKES), worked out on first asking (VolcanoEdifice.lakeOf), and whether it is
         * frozen: 0 not yet asked, 1 frozen, -1 open water. The same answer whichever thread asks first.
         */
        CraterLake.Lake craterLake;
        byte craterIce;
        /** Whether {@link #strikeX}/{@link #strikeZ} are a fault's strike, not the default. */
        boolean strikeKnown;
        /** The cinder cones on its flanks (FLANK_CONES), worked out on first asking (FlankCones.of); null not yet. */
        volatile FlankCones.Cone[] flankCones;
        /** The old lava flows down its flanks (OWNER_420), worked out on first asking (OldFlows.of); null not yet. */
        volatile OldFlows.Flow[] oldFlows;
        /** Built again after a quake from fresh dice: no cones, which would stand somewhere else than the first ones. */
        boolean noFlankCones;
        /**
         * A rift's stratovolcano (RIFT_STRATO, VolcanoField.riftStrato): broad at the base with a steeper summit cone,
         * and in most of them a second, older summit (Mawenzi to Kilimanjaro's Kibo), worn and with no crater: its
         * centre, its radius and its height as a share of the cone's (0 for none).
         */
        boolean rift;
        double twinX, twinZ, twinR, twinShare;
        /** A flank lost (SECTOR_COLLAPSE), set from the site's seed for a field volcano; null for an unbroken cone. */
        SectorCollapse.Breach breach;
    }

    /** Why the last volcano asked for on this thread could not be laid out; {@link Refusal#NONE} when it could. */
    public enum Refusal { NONE, CEILING, FLOOR, SEA, WET, SPRING, ROUGH, HOLLOW }

    private static final ThreadLocal<Refusal> REFUSAL = ThreadLocal.withInitial(() -> Refusal.NONE);
    /**
     * The figure that goes with the last refusal on this thread, for the igniter to tell the player: for
     * {@link Refusal#SEA} the lowest ground Y a volcano may stand on by the sea, for {@link Refusal#CEILING} how many
     * blocks lower it must be lit. Zero for the others.
     */
    private static final ThreadLocal<Integer> REFUSAL_FIGURE = ThreadLocal.withInitial(() -> 0);
    /**
     * Whether the volcano being laid out on this thread is one a player lit (the igniter): it is fitted to the room
     * there is, a cone under the world's ceiling cut down to it, and stands on wetter and rougher ground than one
     * the world raises by itself would be given. The world's own are laid out as they always were.
     */
    private static final ThreadLocal<Boolean> FITTED = ThreadLocal.withInitial(() -> false);
    /** The least cone a fitted volcano is cut down to, blocks. */
    static final int FIT_LEAST = 5;

    public static Refusal refusal() {
        return REFUSAL.get();
    }

    /**
     * The message that tells a player why the last volcano asked for on this thread could not be raised, with its
     * figure ({@link #refusalFigure}) for the two that need one. {@link Refusal#NONE} after a failure means the queue
     * of volcanoes being built was full. Shared by the igniter and {@code /geology place}.
     */
    public static String refusalKey() {
        return switch (refusal()) {
            case FLOOR -> "message.fts_geology.volcano_failed.floor";
            case SEA -> "message.fts_geology.volcano_failed.sea";
            case WET -> "message.fts_geology.volcano_failed.wet";
            case SPRING -> "message.fts_geology.volcano_failed.spring";
            case ROUGH -> "message.fts_geology.volcano_failed.rough";
            case HOLLOW -> "message.fts_geology.volcano_failed.hollow";
            case CEILING -> "message.fts_geology.volcano_failed";
            case NONE -> "message.fts_geology.volcano_failed.busy";
        };
    }

    /** The figure that goes with {@link #refusal()}; see {@link #REFUSAL_FIGURE}. */
    public static int refusalFigure() {
        return REFUSAL_FIGURE.get();
    }

    /** {@link #layout} for a volcano a player lit: fitted to the place (see {@link #FITTED}). */
    static Ctx layoutFitted(ServerLevel level, BlockPos base, int magnitude, VolcanoType type, VolcanoSize size) {
        FITTED.set(true);
        try {
            return layout(level, base, magnitude, type, size);
        } finally {
            FITTED.set(false);
        }
    }

    private static <T> T refuse(Refusal why, T answer) {
        return refuse(why, 0, answer);
    }

    private static <T> T refuse(Refusal why, int figure, T answer) {
        REFUSAL.set(why);
        REFUSAL_FIGURE.set(figure);
        return answer;
    }

    /** How uneven the ground under a cone may be, blocks from lowest to highest: more for a volcano a player lit. */
    static int roughAllowed(boolean excavates, int radius, boolean fitted) {
        if (excavates) return 8 + radius / 6;
        return fitted ? 48 + 2 * radius : 24 + radius;
    }

    /** The share of a cone's ground that may be under water, in tenths: three for a cone a player lit, one otherwise. */
    static int wetAllowed(boolean excavates, boolean fitted) {
        return fitted && !excavates ? 3 : 1;
    }

    /**
     * How many blocks lower a volcano refused under the ceiling must stand for its cone to fit ({@link #fittedCone}):
     * a large one most of its cone, one a player lit {@link #FIT_LEAST} blocks of it, any other all of it.
     */
    static int lowerBy(int baseY, int ceiling, int coneHeight, boolean large, boolean fitted) {
        int least = large ? (int) Math.ceil(coneHeight * 0.6) : fitted ? FIT_LEAST : coneHeight;
        return Math.max(1, baseY - (ceiling - 1 - Math.max(1, least)));
    }

    /** The cone a volcano keeps where only {@code fit} blocks are free under the ceiling, or -1 if it cannot stand. */
    static int fittedCone(int coneHeight, int fit, boolean large, boolean fitted) {
        if (coneHeight == 0) return -1;
        if (large) return fit < coneHeight * 0.6 ? -1 : fit;
        return fitted && fit >= FIT_LEAST ? fit : -1;
    }

    static Ctx layout(ServerLevel level, BlockPos base, int magnitude, VolcanoType type,
                              VolcanoSize size) {
        return layout(level, base, magnitude, type, size, VolcanoActivity.ACTIVE);
    }

    /**
     * {@link #layout} for a small or medium cone of a given activity: a slot's stratovolcano in a world made with
     * VOLC_FIELDS may be dormant or extinct ({@link CompositeSlots#activity}). A large one keeps the table's ACTIVE.
     */
    static Ctx layout(ServerLevel level, BlockPos base, int magnitude, VolcanoType type,
                              VolcanoSize size, VolcanoActivity activity) {
        REFUSAL.set(Refusal.NONE);
        REFUSAL_FIGURE.set(0);
        // A large one raised after generation (/geology place ... large) keeps the table's size: scaled to the world's
        // mountains it would cover a square kilometre and more of land already played on.
        Ctx c = size == VolcanoSize.LARGE
                ? plan(level, base.getX(), base.getY(), base.getZ(), magnitude, type, size, SiteDice.of(level),
                        TectonicMap.sample(level, base.getX(), base.getZ()), VolcanoActivity.ACTIVE, 1.0)
                : plan(level, base.getX(), base.getY(), base.getZ(), magnitude, type, size,
                        SiteDice.of(level), TectonicMap.sample(level, base.getX(), base.getZ()), activity);
        if (c != null) c.highland = VolcanoBuilder.highlandAt(level, base.getX(), base.getZ());
        // VOLC_FIELDS: a small or medium cone's weathered ground follows its climate and hot ground, not grass everywhere.
        // A slot's dormant or extinct stratovolcano (VolcanoBuilder.buildNatural) takes ConeSkin's weathered rows; a lit,
        // placed or rebuilt cone is ACTIVE and takes the scoria row.
        if (c != null && size != VolcanoSize.LARGE && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VOLC_FIELDS)) {
            c.skinClimate = ConeSkin.climateAt(level, base);
            c.skinHot = com.jeladastudios.ftsgeology.worldgen.GeothermalBasin.springFloor(level, base.getX(), base.getZ()) >= 0.5;
        }
        // The site check scales with what we are actually about to occupy.
        return c != null && siteIsSuitable(level, c) ? c : null;
    }

    /**
     * Works out every dimension of a volcano from a random source. Kept apart from the site check so
     * a large volcano can be planned from its seed: every chunk, on any thread, gets the same mountain.
     *
     * @return null when the volcano cannot stand here at all
     */
    static Ctx plan(LevelHeightAccessor level, int x, int baseY, int z, int magnitude,
                            VolcanoType type, VolcanoSize size, RandomSource rng, PlateSample plate) {
        return plan(level, x, baseY, z, magnitude, type, size, rng, plate, VolcanoActivity.ACTIVE);
    }

    /** {@link #plan} for a volcano of a given activity: an extinct one is worn lower, gullied deeper, and has no flows. */
    static Ctx plan(LevelHeightAccessor level, int x, int baseY, int z, int magnitude, VolcanoType type,
                    VolcanoSize size, RandomSource rng, PlateSample plate, VolcanoActivity activity) {
        return plan(level, x, baseY, z, magnitude, type, size, rng, plate, activity, largeScale(size));
    }

    /**
     * How much bigger a large volcano is built than the size table says: the world's horizontal scale, so the
     * tall preset's mountains have volcanoes to match. Small and medium ones, raised after generation, and islands,
     * whose flanks run down to a sea floor that is not scaled, keep the table's sizes.
     */
    static double largeScale(VolcanoSize size) {
        return size == VolcanoSize.LARGE ? com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().horizontal() : 1.0;
    }

    /** {@link #plan} with every length in blocks multiplied by {@code scale}; the shares and slopes stay. */
    static Ctx plan(LevelHeightAccessor level, int x, int baseY, int z, int magnitude, VolcanoType type,
                    VolcanoSize size, RandomSource rng, PlateSample plate, VolcanoActivity activity, double scale) {
        Ctx c = new Ctx();
        c.scale = scale;
        c.activity = activity;
        c.type = type;
        c.size = size;
        c.magnitude = magnitude;
        c.x = x;
        c.z = z;
        c.baseY = baseY;

        c.craterR = (int) Math.round(size.craterRadius(type, magnitude, rng) * scale);
        c.coneHeight = (int) Math.round(size.coneHeight(type, magnitude, rng) * scale);
        // Rain and ice have taken the top off a mountain that stopped growing.
        if (activity == VolcanoActivity.EXTINCT) c.coneHeight = (int) Math.round(c.coneHeight * 0.85);
        c.coneSlope = size.coneSlope(type);
        // A rift's stratovolcano: its place alone says so, the same on every thread and in the far view.
        c.rift = size == VolcanoSize.LARGE && type == VolcanoType.STRATOVOLCANO && VolcanoField.riftStrato(x, z);
        if (c.rift) c.coneSlope = RIFT_SLOPE;
        int ceiling = level.getMaxBuildHeight() - 12;
        if (c.baseY + c.coneHeight >= ceiling) {
            // A giant on high ground is cut down to fit rather than lost, as long as most of it still
            // stands. Anything else is refused, as it always was.
            int fit = ceiling - 1 - c.baseY;
            int cone = fittedCone(c.coneHeight, fit, size == VolcanoSize.LARGE, FITTED.get());
            if (cone < 0) return refuse(Refusal.CEILING,
                    lowerBy(c.baseY, ceiling, c.coneHeight, size == VolcanoSize.LARGE, FITTED.get()), null);
            c.coneHeight = cone;
        }
        c.summitY = c.baseY + c.coneHeight;
        // A big stratocone has a gentler profile, so its top does not rise into a spike, and carries
        // ridges and gullies instead of a smooth skin.
        c.flankExponent = type == VolcanoType.STRATOVOLCANO && size == VolcanoSize.LARGE
                ? 1.5 : type.flankExponent();
        c.ridgeHeight = type == VolcanoType.STRATOVOLCANO && size != VolcanoSize.SMALL
                ? Math.min(5.0 * scale, c.coneHeight * 0.04) : 0.0;
        if (activity == VolcanoActivity.EXTINCT) c.ridgeHeight *= 2.0;

        c.coneBaseR = c.coneHeight > 0
                ? (int) Math.round(c.craterR + c.coneHeight * c.coneSlope)
                : c.craterR;
        c.fissureHalf = (int) Math.round(size.fissureHalfLength(magnitude, rng) * scale);
        if (type == VolcanoType.FISSURE) {
            // A fissure has no cone, but it is not a point either: the swarm runs for tens of blocks
            // along the strike and floods the ground around it, so the footprint is the LINE.
            c.coneBaseR = c.fissureHalf;
        }
        c.rimLift = size.rimLift(magnitude) * scale;
        c.rimWidth = (int) Math.round(size.rimWidth() * scale);
        c.liveReach = size == VolcanoSize.LARGE ? (int) Math.round(LARGE_LIVE_REACH * scale) : 0;
        // The apron is measured from the edifice's own foot at each bearing, so a lobe swinging out
        // can never swallow it and leave the cone ending on a step. A large one is capped so the whole
        // footprint stays inside VolcanoField's cell margin.
        double share = size.apronReach(type);
        c.apronLen = size == VolcanoSize.LARGE
                ? Mth.clamp(c.coneBaseR * share, 20.0 * scale, (type == VolcanoType.STRATOVOLCANO ? 130.0 : 56.0) * scale)
                : c.coneBaseR * share + 6;
        double foot = switch (type) {
            case CALDERA -> c.craterR * 1.34 + c.rimWidth;
            case FISSURE -> 0.0;
            default -> c.coneBaseR * 1.21;
        };
        c.apronReach = type == VolcanoType.FISSURE
                ? c.coneBaseR + (int) Math.round(c.coneBaseR * share) + 6
                : (int) Math.ceil(foot + c.apronLen) + 1;
        // Clear everything the volcano lays rock on, apron included, so no debris is spread under a
        // standing forest.
        c.clearReach = Math.max(Math.max(c.coneBaseR, c.craterR), c.apronReach) + 6;

        c.reservoirR = GeyserConfig.VOLCANO_RESERVOIR_RADIUS.get() + rng.nextInt(1 + magnitude / 3);
        c.reservoirY = Math.max(level.getMinBuildHeight() + 5, c.baseY - 45 - rng.nextInt(25));
        if (c.baseY - c.reservoirY < 12) return refuse(Refusal.FLOOR, null);

        c.phaseA = rng.nextDouble() * Math.PI * 2;
        c.phaseB = rng.nextDouble() * Math.PI * 2;
        c.phaseC = rng.nextDouble() * Math.PI * 2;
        c.bandSeed = rng.nextInt(64);

        // Where this mountain's flows went. Two to four of them, spread around the circle with
        // enough jitter that they are not symmetrical, each running a little past the foot of the
        // cone so the tongue carries on over the apron instead of stopping at a contour.
        // A stratocone keeps to a few flows; a shield carries a few more, but not so many that a big one is
        // combed with evenly spaced radial stripes.
        int moreFlows = rng.nextInt(3);
        c.flows = type == VolcanoType.STRATOVOLCANO ? 2 + moreFlows : 2 + moreFlows + c.coneBaseR / 80;
        c.flowAim = new double[c.flows];
        c.flowPhase = new double[c.flows];
        double spin = rng.nextDouble() * Math.PI * 2;
        for (int i = 0; i < c.flows; i++) {
            c.flowAim[i] = spin + i * (Math.PI * 2 / c.flows)
                    + (rng.nextDouble() - 0.5) * 0.9;
            c.flowPhase[i] = rng.nextDouble() * Math.PI * 2;
        }
        c.flowReach = Math.max(10, c.coneBaseR) * (1.05 + rng.nextDouble() * 0.45);
        // A big stratocone's or fissure's flows give out a fifth sooner, around the foot, instead of running on
        // far over the country.
        if (size == VolcanoSize.LARGE && (type == VolcanoType.STRATOVOLCANO || type == VolcanoType.FISSURE)) {
            c.flowReach *= 0.8;
        }
        // Flow width scales with the cone, so a big mountain is not threaded with thin lines. Many
        // narrow flows cover about a tenth of the flank without breaking a centreline.
        // Flows are thin tongues, not bands that widen with the mountain; a big shield's are broad sheets
        // rather than threads.
        c.flowWidth = (type == VolcanoType.FISSURE || type == VolcanoType.STRATOVOLCANO ? 0.8
                : type == VolcanoType.SHIELD ? (size == VolcanoSize.LARGE ? 2.4 : 1.1)
                : Math.max(1.0, c.coneBaseR / 34.0)) * scale;
        // An extinct mountain's flows weathered into its soil long ago.
        if (activity == VolcanoActivity.EXTINCT) c.flows = 0;

        // A small caldera is a pit; a big one's floor lies at the level of the land around it, and its
        // depth comes from the plateau rising round it rather than from digging.
        int depth = (int) Math.round(size.calderaDepth(rng) * scale);
        c.calderaFloorY = size == VolcanoSize.SMALL ? c.baseY - depth : c.baseY;
        c.domeR = Math.max(3, c.craterR / 3);
        c.domeH = (int) Math.round(size.domeHeight(rng) * scale);
        c.lakeAngle = rng.nextDouble() * Math.PI * 2;
        c.lakeWidth = Math.PI * (0.45 + rng.nextDouble() * 0.35);
        // A small caldera's lake is a crescent running most of the way to the ring. A big one has a small
        // round lake out towards the ring fault instead, where its eruptions come from.
        if (size == VolcanoSize.SMALL) {
            c.lakeOuter = c.craterR * 0.85;
        } else {
            double lakeDist = CalderaEdifice.ringRadius(c, c.lakeAngle) * 0.72;
            c.lakeR = 4.0 + 3.0 * (c.lakeWidth - Math.PI * 0.45) / (Math.PI * 0.35);
            c.lakeX = c.x + Math.cos(c.lakeAngle) * lakeDist;
            c.lakeZ = c.z + Math.sin(c.lakeAngle) * lakeDist;
            c.lakeOuter = lakeDist + c.lakeR;
            // The water lake in the low half of the floor, as Yellowstone Lake lies in its caldera's south-east.
            double pondAngle = c.lakeAngle + Math.PI + (rng.nextDouble() - 0.5) * 0.8;
            double pondDist = CalderaEdifice.ringRadius(c, pondAngle) * 0.55;
            c.pondR = c.craterR * (0.28 + rng.nextDouble() * 0.06);
            c.pondX = c.x + Math.cos(pondAngle) * pondDist;
            c.pondZ = c.z + Math.sin(pondAngle) * pondDist;
            if (type == VolcanoType.CALDERA) {
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Caldera at {},{}: floor {}, ring {}, pond at {},{} r {}",
                        c.x, c.z, c.calderaFloorY, c.craterR, Math.round(c.pondX), Math.round(c.pondZ), Math.round(c.pondR));
            }
        }
        c.segLen = 6 + rng.nextInt(5);

        if (plate.onFault()) {
            double len = Math.hypot(plate.faultStrikeX(), plate.faultStrikeZ());
            if (len > 1.0e-6) {
                c.strikeX = plate.faultStrikeX() / len;
                c.strikeZ = plate.faultStrikeZ() / len;
                c.strikeKnown = true;
            }
        }

        c.ventCount = Math.max(3, (int) Math.round(
                Mth.clamp(magnitude, 8, 22) * type.ventScale()));
        if (c.rift) riftShape(c);
        return c;
    }

    /** A rift stratovolcano's slope: broader than an arc's (2.0), as Kilimanjaro's base is. */
    static final double RIFT_SLOPE = 2.7;
    /** How many rift stratovolcanoes have a second summit, where it stands (a share of the base radius), how wide and how high. */
    static final double RIFT_TWIN_CHANCE = 0.6, RIFT_TWIN_AT = 0.50, RIFT_TWIN_R = 0.28, RIFT_TWIN_H = 0.62;

    /**
     * A rift stratovolcano's strike (its flank cones run along the rift) and its second summit: from a hash of the
     * plan's own phases, never from the plan's random source, so every other draw is as it was.
     */
    private static void riftShape(Ctx c) {
        com.jeladastudios.ftsgeology.tectonics.PlateSample r = com.jeladastudios.ftsgeology.worldgen.relief.Relief.rift(c.x, c.z);
        if (r != null) {
            double len = Math.hypot(r.faultStrikeX(), r.faultStrikeZ());
            if (len > 1.0e-6) {
                c.strikeX = r.faultStrikeX() / len;
                c.strikeZ = r.faultStrikeZ() / len;
                c.strikeKnown = true;
            }
        }
        long h = com.jeladastudios.ftsgeology.util.SeedHash.hash(Double.doubleToLongBits(c.phaseC), c.x, c.z, 0x7311L);
        if (com.jeladastudios.ftsgeology.util.SeedHash.rand01(h) >= RIFT_TWIN_CHANCE) return;
        // Across the rift's trend or along it, as Kilimanjaro's centres stand in a line across the rift.
        double aim = Math.atan2(c.strikeZ, c.strikeX)
                + (com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.mix(h)) < 0.5 ? 0.0 : Math.PI / 2)
                + (com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.mix(h + 1)) < 0.5 ? 0.0 : Math.PI)
                + (com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.mix(h + 2)) - 0.5) * 0.6;
        double at = RIFT_TWIN_AT * c.coneBaseR;
        c.twinX = c.x + Math.cos(aim) * at;
        c.twinZ = c.z + Math.sin(aim) * at;
        c.twinR = RIFT_TWIN_R * c.coneBaseR;
        c.twinShare = RIFT_TWIN_H;
    }

    /**
     * {@link #plan}, and for a volcano rising from the sea floor its island: how high it stood, how far it has sunk,
     * its rift zones, reef and shore. {@code baseY} is then the sea floor.
     */
    static Ctx plan(LevelHeightAccessor level, int x, int baseY, int z, int magnitude, VolcanoType type,
                    VolcanoSize size, RandomSource rng, PlateSample plate, VolcanoSetting setting, double age,
                    int seaY, double seaTemp, VolcanoActivity activity) {
        Ctx c = plan(level, x, baseY, z, magnitude, type, size, rng, plate, activity, setting.ocean() ? 1.0 : largeScale(size));
        if (c == null || !setting.ocean()) return c;
        OceanEdifice.plan(c, rng, setting, age, seaY, seaTemp);
        return c;
    }

    /** Rings the sea is looked for on round a volcano a player lit on low ground: three, sixteen blocks apart. */
    static final int COAST_RINGS = 3, COAST_RING_STEP = 16, COAST_BEARINGS = 8;
    /** Ring samples on deep water that make a body of water as large as the sea's edge: a quarter of them. */
    static final int COAST_DEEP_WATER = COAST_RINGS * COAST_BEARINGS / 4;
    /** How deep under the sea's level the ground under water must lie for the water to count as the sea's. */
    static final int COAST_DEEP = 3;

    /**
     * Whether ground at {@code ground} is too low for a volcano: at the sea's level or within two blocks over it. The
     * world's own and those put by command are refused there as they always were; one a player lit only where the
     * sea is near: an ocean or beach biome among the samples round it ({@code seaBiomes}), or deep water under a
     * quarter of them ({@code deepWater}), a body of water as large as the sea. A river plain or a low valley far
     * inland is not a shore, and takes the volcano.
     */
    static boolean lowGroundRefused(int ground, int seaLevel, boolean fitted, int seaBiomes, int deepWater) {
        if (ground > seaLevel + 2) return false;
        if (!fitted) return true;
        return seaBiomes > 0 || deepWater >= COAST_DEEP_WATER;
    }

    /**
     * The sea round a place, as {@link #lowGroundRefused} reads it: of the place itself and {@link #COAST_RINGS} rings
     * of {@link #COAST_BEARINGS} points round it out to 48 blocks, how many lie in an ocean or beach biome, and how many
     * under water over ground at least {@link #COAST_DEEP} blocks below the sea's level. Loaded ground only, once a
     * lighting: some twenty-five columns.
     */
    static int[] seaNear(ServerLevel level, int x, int z) {
        int seaLevel = level.getSeaLevel();
        int biomes = 0, deep = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int ring = 0; ring <= COAST_RINGS; ring++) {
            int n = ring == 0 ? 1 : COAST_BEARINGS;
            for (int k = 0; k < n; k++) {
                double a = 2.0 * Math.PI * k / n;
                int sx = x + (int) Math.round(Math.cos(a) * ring * COAST_RING_STEP);
                int sz = z + (int) Math.round(Math.sin(a) * ring * COAST_RING_STEP);
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, sx >> 4, sz >> 4)) continue;
                var biome = level.getBiome(at.set(sx, seaLevel, sz));
                if (com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.ocean(biome)
                        || com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.beach(biome)) biomes++;
                int g = TerrainProbe.groundY(level, sx, sz);
                if (g != Integer.MIN_VALUE && g <= seaLevel - COAST_DEEP
                        && level.getFluidState(at.set(sx, g + 1, sz)).is(net.minecraft.tags.FluidTags.WATER)) deep++;
            }
        }
        return new int[]{biomes, deep};
    }

    /** How far under the ground a structure's piece may lie and still keep a natural cone off it, blocks. */
    private static final int STRUCTURE_UNDER = 4;

    /**
     * Whether a structure stands at or over the ground where a natural small or medium cone or its apron would come
     * (VOLC_FIELDS; the large ones ask in {@link SiteCheck}): a cone raised over a village buried its houses. Read
     * from the chunks loaded round it and the starts they name; nothing is loaded or generated for it. A mineshaft, or
     * anything else well under the ground, does not count.
     */
    static boolean overStructure(ServerLevel level, Ctx c) {
        int reach = Math.max(Math.max(8, c.coneBaseR), c.apronReach);
        java.util.Set<net.minecraft.world.level.levelgen.structure.StructureStart> seen =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int cx = c.x - reach >> 4; cx <= c.x + reach >> 4; cx++) {
            for (int cz = c.z - reach >> 4; cz <= c.z + reach >> 4; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (var e : chunk.getAllReferences().entrySet()) {
                    if (e.getKey().type() == net.minecraft.world.level.levelgen.structure.StructureType.MINESHAFT) continue;
                    for (long home : e.getValue()) {
                        // The start's chunk may be past the loaded ground: as far as its structures it is there.
                        var at = level.getChunkSource().getChunk(net.minecraft.world.level.ChunkPos.getX(home),
                                net.minecraft.world.level.ChunkPos.getZ(home),
                                net.minecraft.world.level.chunk.ChunkStatus.STRUCTURE_STARTS, false);
                        var start = at == null ? null : at.getStartForStructure(e.getKey());
                        if (start == null || !start.isValid() || !seen.add(start)) continue;
                        for (var piece : start.getPieces()) {
                            var b = piece.getBoundingBox();
                            if (!within(c.x, c.z, reach, b.minX(), b.minZ(), b.maxX(), b.maxZ())) continue;
                            int px = Math.max(b.minX(), Math.min(b.maxX(), c.x)), pz = Math.max(b.minZ(), Math.min(b.maxZ(), c.z));
                            if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, px >> 4, pz >> 4)) continue;
                            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, px, pz);
                            if (b.maxY() >= ground - STRUCTURE_UNDER) return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** Whether a box on the ground reaches within {@code reach} blocks of a column. */
    static boolean within(int x, int z, int reach, int minX, int minZ, int maxX, int maxZ) {
        long dx = Math.max(0, Math.max(minX - x, x - maxX)), dz = Math.max(0, Math.max(minZ - z, z - maxZ));
        return dx * dx + dz * dz <= (long) reach * reach;
    }

    /**
     * Checks the ground can carry this volcano: refuses a shoreline, a mostly wet site, a hot spring
     * anywhere under the cone or apron, or, for a caldera, which excavates a flat floor, seriously
     * broken country.
     */
    static boolean siteIsSuitable(ServerLevel level, Ctx c) {
        int centre = TerrainProbe.groundY(level, c.x, c.z);
        if (centre == Integer.MIN_VALUE) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Volcano site at {},{} refused as hollow: no ground under its centre", c.x, c.z);
            return refuse(Refusal.HOLLOW, false);
        }
        // Not on a shoreline or the sea floor. Ground this low far from the sea, as the plains of a Relief world's
        // rivers are, is no shore: a volcano a player lit is refused there only with the sea near (seaNear).
        if (centre <= level.getSeaLevel() + 2) {
            boolean fitted = FITTED.get();
            int[] sea = fitted ? seaNear(level, c.x, c.z) : new int[2];
            if (lowGroundRefused(centre, level.getSeaLevel(), fitted, sea[0], sea[1])) {
                return refuse(Refusal.SEA, level.getSeaLevel() + 3, false);
            }
        }
        if (centre <= level.getMinBuildHeight() + 24) return refuse(Refusal.FLOOR, false);

        int radius = Math.max(8, c.coneBaseR);
        boolean large = c.size == VolcanoSize.LARGE;
        // Springs are looked for out to the apron's edge: rock raised round a pool stops at its water and
        // leaves the pool as a pit in the mountain.
        int springRadius = Math.max(radius, c.apronReach);
        // A small or medium one in a world with slots (VOLC_FIELDS) has one try in its cell, made as soon as the few
        // chunks round it are loaded: ground not loaded yet is not judged, where it once counted as a hollow and a wide
        // shield met from the wrong side was refused for good. The build loads its whole footprint before it writes.
        boolean lenient = large || com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VOLC_FIELDS);
        int lo = centre, hi = centre, wet = 0, blank = 0, samples = 0, unloaded = 0;
        String firstBlank = null;
        int stepSize = Math.max(2, radius / 8);
        for (int dx = -springRadius; dx <= springRadius; dx += stepSize) {
            for (int dz = -springRadius; dz <= springRadius; dz += stepSize) {
                int d2 = dx * dx + dz * dz;
                if (d2 > springRadius * springRadius) continue;
                boolean inner = d2 <= radius * radius;
                int sx = c.x + dx, sz = c.z + dz;
                // A large one raised where it is asked for (/geology place ... large) reaches past the loaded ground: what is not
                // loaded is not looked at.
                if ((!inner || lenient) && !com.jeladastudios.ftsgeology.util.Loaded.chunk(level, sx >> 4, sz >> 4)) continue;
                if (inner) samples++;
                int g = TerrainProbe.groundY(level, sx, sz);
                if (g == Integer.MIN_VALUE) {
                    if (inner) {
                        blank++;
                        if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, sx >> 4, sz >> 4)) unloaded++;
                        if (firstBlank == null) firstBlank = sx + "," + sz;
                    }
                    continue;
                }
                boolean fluid = !level.getBlockState(new BlockPos(sx, g + 1, sz)).getFluidState().isEmpty();
                if (HotSpringShape.isSpringGround(level.getBlockState(new BlockPos(sx, g, sz)), fluid)) return refuse(Refusal.SPRING, false);
                if (!inner) continue;
                if (fluid) wet++;
                lo = Math.min(lo, g);
                hi = Math.max(hi, g);
            }
        }
        if (samples == 0) return refuse(Refusal.HOLLOW, false);
        boolean fitted = FITTED.get();
        // Water is refused: a cone at a shoreline leaves a rampart, and a caldera below a lake drains it.
        if (wet * 10 > samples * wetAllowed(c.type.excavates(), fitted)) return refuse(Refusal.WET, false);
        if (blank * 8 > samples) {                                           // riddled with voids: no
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Volcano site at {},{} refused as hollow: {} of {} samples without ground ({} unloaded), "
                    + "the first at {}, radius {}", c.x, c.z, blank, samples, unloaded, firstBlank, radius);
            return refuse(Refusal.HOLLOW, false);
        }
        // A caldera cuts a flat floor and wants even ground; the others grow out of a slope.
        // A large cone is built over the hills round it as the world's own are.
        if (!large && hi - lo > roughAllowed(c.type.excavates(), radius, fitted)) return refuse(Refusal.ROUGH, false);
        return true;
    }
}
