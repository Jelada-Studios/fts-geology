// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.api;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.hydrology.WaterTable;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The one door into FT's Geology for an addon. What is here keeps its name, its arguments and its meaning from one
 * version to the next, whatever the classes behind it do; what is new is added beside it. An addon that asks only this
 * class does not break when the mod's insides change.
 *
 * <p>The server side answers for the overworld of one of the mod's own world types; asked of another world, it says
 * so ({@link #isGeologyWorld}) and the rest answer as for plain ground. Everything here may be called from the server
 * thread or from a world generation thread; it reads, and changes nothing.</p>
 *
 * <p>The client side is in {@link Client}, and only for the client.</p>
 *
 * <p>Events: {@link GeologySurfacePaintedEvent} on the server when the mod has finished a chunk's ground, and
 * {@link ThunderHeardEvent} on the client when a peal of the mod's thunder is played. For a mod that runs the rivers'
 * water ({@link #registerHydraulics}): {@link RiverBlocksChangedEvent}, {@link FloodEvent}, {@link DroughtEvent}.</p>
 *
 * <p>Version 8 adds, for a lesson, the nearest plate boundary as the ground shows it ({@link #nearestBoundary}) and
 * starting a quake of a given kind along a given strike ({@link #startQuakeAlong}), and stopping the quakes of a level
 * where they are ({@link #stopQuakes}).
 * Version 7 adds, on the client, a shelter from the rain for a mod whose roofs are no blocks of the world, a ship's
 * decks ({@link Client#registerShelter}, {@link Client#invalidatePrecipitation}), and the same for the server
 * ({@link #registerRainRoof}).
 * Version 6 adds, for a lesson, the plates at a column ({@link #plates}), a quake's fault and rupture on
 * {@link QuakeEvent} and when its waves reach a place ({@link #arrivals}), starting a quake ({@link #startQuake}) and
 * slowing the quakes ({@link #setQuakePace}), holding nature's own hazards back ({@link #holdNaturalHazards}) and a
 * column's climate for a chart ({@link #climate}), the storms and the highs and lows for a weather lesson ({@link #storms},
 * {@link #startStorm}, {@link #pressureSystems}) and marking a mod's buildings as built ({@link #markBuilt}).
 * Version 5 adds boxes the earthquakes leave alone ({@link #protectFromQuakes}) and {@link QuakeEvent}.
 * Version 2 adds the rivers' discharge and sources, the weather's forcing on them, the hydraulics registration and
 * the client's hooks for a mod that runs the rivers' water itself; and the world's generation revision, the regional
 * weather at a point on the server, and a few questions about river water and volcanoes. Nothing of version 1 changed.</p>
 */
public final class FtsGeologyApi {

    private FtsGeologyApi() {}

    /** This API's version: raised when something is added, never when something is taken away. Ask {@code >= 3}. */
    public static final int VERSION = 8;

    /** Version of the additive magma reading API, independent of the existing API version constant. */
    public static final int MAGMA_FIELD_VERSION = 1;

    // === The server ==========================================================

    /**
     * A roof that is no block of the world, for the server (version 7): a ship kept as an entity has decks. Where the
     * regional weather is on, the mod answers {@code Level.isRainingAt} whole for the place asked about, before
     * another mod's own hook on that question may be reached; a roof registered here is asked there, and under it
     * the answer is no (nothing is wetted, no fire put out, by the rain); with the regional weather off the roof
     * is asked too, before vanilla answers. The client's side is {@link Client#registerShelter}.
     */
    @FunctionalInterface
    public interface RainRoof {
        /**
         * Whether something of the mod's is over this block and keeps the rain off it. Asked on the server thread
         * whenever anything asks whether it rains on a block under a storm: keep it quick, and do not throw (a roof
         * that throws is dropped).
         */
        boolean covers(ServerLevel level, BlockPos pos);
    }

    /** Adds a roof for the server's rain (version 7). Several mods may each add theirs; the same one twice is kept once. */
    public static void registerRainRoof(RainRoof roof) {
        com.jeladastudios.ftsgeology.weather.RainRoofs.add(roof);
    }

    /**
     * Static magma reservoirs centred within the horizontal radius in blocks, nearest first.
     * Volcano readings on the server tick use sites already resolved by the volcano map.
     */
    public static java.util.List<com.jeladastudios.ftsgeology.magma.MagmaBody> magmaBodiesNear(
            ServerLevel level, int x, int z, int radiusBlocks) {
        return com.jeladastudios.ftsgeology.magma.MagmaField.bodiesNear(level, x, z, radiusBlocks);
    }

    /**
     * The strongest magma reservoir covering this column, if any. Depths are metres below local
     * ground. As with the volcano map, a site still being resolved can be absent on the server tick.
     */
    public static java.util.Optional<com.jeladastudios.ftsgeology.magma.MagmaBody> magmaUnder(
            ServerLevel level, int x, int z) {
        return com.jeladastudios.ftsgeology.magma.MagmaField.under(level, x, z);
    }

    /** Whether a level is built by the mod's own terrain (its normal or tall world type, or the default it sets). */
    public static boolean isGeologyWorld(ServerLevel level) {
        return GeologyWorld.isOwn(level);
    }

    /**
     * The river at a column, where there is one: how far the column is from the channel's middle, the channel's half
     * width at its flat bed, the water's height, and which way the water runs, as a unit vector across the ground
     * (zero in a lake). Blocks throughout. Empty where no channel or lake reaches the column, or outside the mod's world.
     *
     * @param within how far past a channel's bed a column still counts, blocks; 0 for the water itself
     */
    public static Optional<River> river(int x, int z, double within) {
        if (!RiverNetwork.ready()) return Optional.empty();
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() == Double.MAX_VALUE || !a.within(within)) return Optional.empty();
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(x, z, a)) return Optional.empty();
        return Optional.of(new River(a.distance(), a.halfWidth(), a.water(), a.fx(), a.fz(), a.lake()));
    }

    /**
     * A river at a column: {@code distance} from its middle and {@code halfWidth} of its bed in blocks, the
     * {@code water} level, the direction {@code flowX, flowZ} it runs in, and whether it is a {@code lake}.
     */
    public record River(double distance, double halfWidth, double water, double flowX, double flowZ, boolean lake) {}

    /**
     * Whether the river at a column runs underground there, in a cave under a dry valley (the {@code sunk} of
     * {@link #channel}): over it the valley floor is dry ground, not a river's bank. As cheap as {@link #river} and
     * asked the same way, for world generation. False where no channel reaches the column within {@code within}
     * blocks past its bed, in a lake, or outside the mod's world.
     */
    public static boolean riverSunk(int x, int z, double within) {
        if (!RiverNetwork.ready()) return false;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        return a.distance() != Double.MAX_VALUE && a.within(within) && !a.lake() && a.sunk();
    }

    /**
     * What the plates make of a column, by name, the role its ground and biome are laid by: {@code geothermal_basin},
     * {@code rift_valley}, {@code volcanic_highland}, {@code orogenic_highland}, {@code alluvial_plain},
     * {@code oceanic_ridge}, or {@code none} where the plates make nothing particular of it and outside the mod's
     * world. Cached: cheap enough to ask once a chunk during world generation.
     */
    public static String role(ServerLevel level, int x, int z) {
        if (!isGeologyWorld(level)) return "none";
        return GeologyRoles.roleAt(x, z).name().toLowerCase(Locale.ROOT);
    }

    /**
     * The belt of a mountain a point at height {@code y} would be clothed in, from the climate round it: {@code
     * montane_forest}, {@code subalpine_forest}, {@code treeline}, {@code alpine_meadow}, {@code alpine_scree} or
     * {@code snowfield} -- the names of the mod's belt biomes. Asked of any column, mountain or not.
     */
    public static String belt(ServerLevel level, int x, int y, int z) {
        ColumnClimate.At c = ColumnClimate.at(level, x, z);
        double summer = AltitudeBelts.summer(c.yearAtSea()) + AltitudeBelts.waver(x, z);
        return AltitudeBelts.belt(AltitudeBelts.at(summer, y, level.getSeaLevel(), ColumnClimate.metres())).key;
    }

    /** The height of the tree line over a column, from the climate round it. */
    public static int treeLine(ServerLevel level, int x, int z) {
        return ColumnClimate.at(level, x, z).treeLine(x, z, level.getSeaLevel());
    }

    /** The height of the snow line over a column, from the climate round it. */
    public static int snowLine(ServerLevel level, int x, int z) {
        return ColumnClimate.at(level, x, z).snowLine(x, z, level.getSeaLevel());
    }

    /**
     * How many blocks under the ground the water table stands at a column, by the mod's groundwater model; 0 where it is
     * at the surface, -1 where it is not known (the model off, or the column not generated).
     */
    public static int waterTableDepth(ServerLevel level, int x, int z) {
        int table = WaterTable.tableY(level, x, z);
        if (table == Integer.MIN_VALUE) return -1;
        int ground = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        return Math.max(0, ground - table);
    }

    /**
     * The rock that lies at a point by the mod's lithology -- what the plates put there before any soil, as it shows on
     * a cliff -- as a block state; plain stone where the model has nothing particular, or outside the mod's world.
     *
     * <p><b>Never from a worldgen feature:</b> it reads the ground off the level, which waits on the server thread for
     * the chunk, and the server thread is waiting for the feature. From a feature use
     * {@link #surfaceRock(net.minecraft.world.level.WorldGenLevel, int, int, int)} with the region the feature is given.</p>
     */
    public static BlockState surfaceRock(ServerLevel level, int x, int y, int z) {
        return com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.rockState(level, x, y, z);
    }

    /**
     * The same from a worldgen feature (version 4): the ground is read off the region the feature is given, whose
     * chunks are in hand, so nothing waits. The column must lie in the region, as a feature's own writes must.
     */
    public static BlockState surfaceRock(net.minecraft.world.level.WorldGenLevel region, int x, int y, int z) {
        return com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.rockState(region, x, y, z);
    }

    /**
     * A fall on a river (version 4): where the water lands, at the foot of the fall, and the water above and below it.
     */
    public record Fall(int x, int z, double top, double bottom) {}

    /**
     * The falls of the mod's rivers near a point (version 4): every length of river in the open whose water comes down
     * {@code minDrop} blocks or more over its own run, the length starting within {@code radius} blocks of the point.
     * The water falls as a curtain down each such step and scours a plunge pool at its foot where the drop is four
     * blocks (the tall and relief worlds: ten) or more. Falls come where a river's valley is steep -- a gorge, a lake's
     * outlet, a mountain stream -- not on a plain; in the normal world a four-block step wants a mountain cell. The
     * lengths not yet worked out are left out: ask again later for a cold region. Empty outside the mod's world.
     */
    public static List<Fall> falls(ServerLevel level, int x, int z, int radius, double minDrop) {
        if (!isGeologyWorld(level)) return List.of();
        List<Fall> out = new java.util.ArrayList<>();
        for (RiverNetwork.Point p : RiverNetwork.lengthsStartingIn(x - radius, z - radius, x + radius, z + radius)) {
            double drop = p.water() - p.waterEnd();
            if (drop < minDrop) continue;
            out.add(new Fall(Math.round(p.ex()), Math.round(p.ez()), p.water(), p.waterEnd()));
        }
        return out;
    }

    /** The soils the mod paints by the rock under the ground and the climate. */
    public enum Soil { NONE, LATERITE, BROWN_EARTH, RENDZINA, PODZOL, GRUS, LEACHED }

    /**
     * The soil the mod has laid at a column, by the rock under it and the climate: red {@code LATERITE} where it is hot
     * and wet, {@code BROWN_EARTH} over the same rock in cooler country, a thin {@code RENDZINA} over limestone and
     * marble (a flowery turf), {@code PODZOL} in cool wet forest, {@code GRUS} over granite where it is hot and dry,
     * {@code LEACHED} over granite elsewhere, {@code NONE} where it paints no soil. Reads the column's blocks: ask it of
     * generated ground.
     */
    public static Soil soil(ServerLevel level, int x, int z) {
        String kind = com.jeladastudios.ftsgeology.worldgen.SoilProfile.kindAt(level, x, z);
        return kind == null ? Soil.NONE : Soil.valueOf(kind);
    }

    /**
     * How strong a mantle plume is under a column, 0 none to 1 its centre. The relief world's Yellowstone counts as the
     * plume it stands on, out over its swell.
     */
    public static double plumeStrength(ServerLevel level, int x, int z) {
        return Math.max(HotspotMap.plumeStrength(level, x, z),
                com.jeladastudios.ftsgeology.tectonics.YellowstoneHotspot.strength(level, x, z));
    }

    // === Version 2: the rivers' water ========================================

    /** What a question about the rivers came to. */
    public enum Status {
        /** There is an answer. */
        PRESENT,
        /** There is none: no channel or lake reaches there, or the level is not the mod's. */
        ABSENT,
        /** The river network there is not worked out yet: ask again later (on the server thread it is being worked out). */
        NOT_READY
    }

    /**
     * A channel or lake at a column. Blocks throughout, discharge in cubic metres a second; never NaN.
     *
     * @param distance    from the channel's middle line (0 in a lake)
     * @param halfWidth   the channel's half width at its flat bed
     * @param water       the water's level
     * @param bed         the channel's floor under its middle line (a lake's floor where the column is in a lake)
     * @param flowX       which way the water runs, a unit vector across the ground; 0, 0 in a lake
     * @param lake        whether the column is in a lake
     * @param lakeId      the lake's identity, the same for every column of it and every time it is asked; 0 outside one
     * @param lakeLevel   the lake's water; 0 outside one
     * @param lakeOutlet  whether the column is on the way out of a lake, drawn from the lake to where its river goes on
     * @param head        whether the column is at the head of a river, where it rises
     * @param fromHead    how far down its river the column is, from the head
     * @param sunk        whether the river runs underground here, in a cave under a dry valley (see {@link #sources})
     * @param discharge   the long-run discharge carried here: 0.05 for every lattice node of its catchment (a spring's
     *                    rill about 1.6, a six-block river of the normal world about 8, one at the cap about 100), under
     *                    what the drawn channel carries; the climate's part is in the factors
     * @param catchment   the ground draining through here, blocks squared; at least this much where {@code capped}
     * @param capped      whether the catchment is past the network's count, and the discharge only "at least"
     * @param baseFactor  the season and the region's spell over the catchment now (1 on average), see {@link #forcing}
     * @param stormFactor the catchment's quick rise in a heavy rain on soaked ground now (1 with no rain)
     * @param lakeArea    the lake's water surface, blocks squared, the same in every column of it whatever is loaded;
     *                    0 outside one
     * @param lakeOwnDischarge what the lake's own ground gives, m^3/s: its {@link InflowKind#LAKE_OUTLET} source's
     *                    discharge, the same in every column of it (the rivers into the lake bring theirs on their own,
     *                    and {@code discharge} is all that leaves it); 0 outside one, or for a lake no river leaves
     */
    public record Channel(double distance, double halfWidth, double water, double bed, double flowX, double flowZ,
                          boolean lake, long lakeId, double lakeLevel, boolean lakeOutlet, boolean head, double fromHead,
                          boolean sunk, double discharge, double catchment, boolean capped, double baseFactor,
                          double stormFactor, double lakeArea, double lakeOwnDischarge) {}

    /** An answer about a channel: the channel itself only where {@code status} is PRESENT. */
    public record ChannelAnswer(Status status, Channel channel) {}

    /**
     * The channel or lake at a column, within {@code within} blocks past its bed ({@link #river} with more in it). Waits
     * as long as it takes for the network off the server thread; see {@link #channel(ServerLevel, int, int, double, long)}.
     */
    public static ChannelAnswer channel(ServerLevel level, int x, int z, double within) {
        return channel(level, x, z, within, -1L);
    }

    /**
     * The channel or lake at a column, within {@code within} blocks past its bed. Any thread. Off the server thread it
     * waits up to {@code waitMs} for the river network to be worked out there (below zero, as long as it takes; a square
     * of it takes a second or two) and answers NOT_READY past it; on the server thread it never waits, and a square not
     * yet worked out answers NOT_READY while it is worked out in the background. The same question always comes to the
     * same answer, whatever thread asks and whatever is loaded. The first question about a stretch of river may be slow
     * (its catchment is gathered once): ask from a background thread where you can.
     */
    public static ChannelAnswer channel(ServerLevel level, int x, int z, double within, long waitMs) {
        if (!isGeologyWorld(level)) return new ChannelAnswer(Status.ABSENT, null);
        var a = com.jeladastudios.ftsgeology.hydrology.RiverFlow.ask(level, x, z, within, waitMs);
        if (a.status() != com.jeladastudios.ftsgeology.hydrology.RiverFlow.PRESENT) {
            return new ChannelAnswer(a.status() == com.jeladastudios.ftsgeology.hydrology.RiverFlow.NOT_READY
                    ? Status.NOT_READY : Status.ABSENT, null);
        }
        return new ChannelAnswer(Status.PRESENT, new Channel(a.distance(), a.halfWidth(), a.water(), a.bed(), a.flowX(),
                a.flowZ(), a.lake(), a.lakeId(), a.lakeLevel(), a.lakeOutlet(), a.head(), a.fromHead(), a.sunk(),
                a.discharge(), a.catchment(), a.capped(), a.baseFactor(), a.stormFactor(), a.lakeArea(),
                a.lakeOwnDischarge()));
    }

    /** Where water comes into the river network, or leaves it. */
    public enum InflowKind {
        /** Where a river rises: its whole discharge comes in here. */
        HEAD,
        /** The way out of a lake: what the lake's own ground gives (the rivers into the lake bring their own). */
        LAKE_OUTLET,
        /** Where a channel crosses into a node's cell: what that ground and the streams too small to draw add. */
        LATERAL,
        /**
         * Where water leaves: a swallow hole a river falls into (its {@code linkId} names the cave), or with a
         * {@code linkId} of 0 a pond a river ends in, the ground closed round it. Treat it as an outlet, as the sea.
         */
        SINK,
        /** Where a cave's river comes out again, on the river it runs on in: what went into the sinks of its link. */
        RESURGENCE
    }

    /**
     * A source: a point on a channel's middle line, as a block column, and its long-run discharge (m^3/s). Below the
     * cap, a column's {@link Channel#discharge} is the sum of the sources up its river. {@code linkId} ties a cave's
     * sinks to its resurgence, the same every time the world is loaded; {@code linkLength} is the cave's length in blocks.
     */
    public record Inflow(int x, int z, double discharge, InflowKind kind, boolean capped, long linkId, double linkLength) {}

    /** An answer about a chunk's sources: the list only where {@code status} is PRESENT (it may be empty). */
    public record SourcesAnswer(Status status, List<Inflow> inflows) {}

    /**
     * The sources whose point lies in a chunk. Any thread. On the server thread a chunk not worked out yet answers
     * NOT_READY and is worked out in the background; off it, it is worked out there and then.
     */
    public static SourcesAnswer sources(ServerLevel level, int chunkX, int chunkZ) {
        if (!isGeologyWorld(level)) return new SourcesAnswer(Status.ABSENT, List.of());
        var list = com.jeladastudios.ftsgeology.hydrology.RiverFlow.sources(level, chunkX, chunkZ);
        if (list == null) return new SourcesAnswer(Status.NOT_READY, null);
        List<Inflow> out = new java.util.ArrayList<>(list.size());
        for (var s : list) {
            out.add(new Inflow(s.x(), s.z(), s.discharge(), InflowKind.valueOf(s.kind().name()), s.capped(), s.linkId(),
                    s.linkLength()));
        }
        return new SourcesAnswer(out.isEmpty() ? Status.ABSENT : Status.PRESENT, out);
    }

    /**
     * What the weather does to the rivers of a chunk now, over their long-run discharge.
     *
     * @param baseFactor    multiplies every source: the season (snow-fed rivers at the melt, a regime's wet season)
     *                      and the region's wet or dry spell; 1 on average
     * @param stormFactor   multiplies HEAD and LAKE_OUTLET sources: the quick rise of a catchment in a heavy rain on
     *                      soaked ground; 1 with no rain. Not for LATERAL: their storm water comes through
     *                      {@code runoffExcess} on your own ground
     * @param runoffExcess  by cell (4 by 4 blocks, index {@code (z & 15) / 4 * 4 + (x & 15) / 4}): rain running off the
     *                      ground beyond what it takes in, blocks of water a second a column, never below 0; for land
     *                      columns
     * @param openWater     by cell: rain on open water less what the air takes back, against the average, blocks a
     *                      second a column, either sign; for river and lake columns
     * @param leakance      by cell: how freely a river's bed leaks into the ground, per second
     * @param drawdown      by cell: how far the wells round it have drawn the ground's water down, blocks; a river over
     *                      it loses {@code leakance * drawdown} blocks a second, no more than
     *                      {@code leakance * (surface - bed + 1)} once the water is under its bed
     * @param cellsKnown    whether the chunk is loaded and its cells' values known; where not, the arrays are zero
     * @param seasonal      whether the seasons are kept (Serene Seasons)
     * @param seasonPhase   the time of year, 0 to 1 (0 without seasons); only information
     * @param seasonFactor  the season's part of baseFactor; only information
     * @param drought       how deep in a drought the region is, 0 to 1; only information (it is in baseFactor)
     * @param updatedTick   the game time the cells were last worked out, every 200 ticks
     */
    public record Forcing(double baseFactor, double stormFactor, float[] runoffExcess, float[] openWater, float[] leakance,
                          float[] drawdown, boolean cellsKnown, boolean seasonal, double seasonPhase, double seasonFactor,
                          double drought, long updatedTick) {}

    /**
     * The forcing of a chunk, loaded or not. Any thread; cheap. Every unit is in your clock, twenty ticks a second, though
     * the mod's ground runs faster (a game day is a week of it).
     */
    public static Forcing forcing(ServerLevel level, int chunkX, int chunkZ) {
        var v = com.jeladastudios.ftsgeology.hydrology.RiverForcing.at(level, chunkX, chunkZ);
        return new Forcing(v.baseFactor(), v.stormFactor(), v.runoffExcess(), v.openWater(), v.leakance(), v.drawdown(),
                v.cellsKnown(), v.seasonal(), v.seasonPhase(), v.seasonFactor(), v.drought(), v.updatedTick());
    }

    /**
     * A mod that runs the rivers' water itself, in a level. While one is registered the mod's own river rules stand
     * down there whatever its config says: the rivers' upkeep, their spilling through a bank, floods and seasonal high
     * water, the reservoirs' filling, the streams over a well's cone drying, the lakes falling in a drought, and a
     * fissure's graben filling with water. A dam too weak for the water against it still breaks (the wall is the mod's,
     * the water yours), the ground still moves its water with it ({@link RiverBlocksChangedEvent}), no rain pond is laid
     * in a chunk {@link Hydraulics#owns} owns, entities in the rivers are pushed by {@link Hydraulics#flow}, and Create
     * draws through {@link Hydraulics#drain}. Server thread; at any time (before the first tick is best). Registering
     * again replaces it; once is enough.
     */
    public static void registerHydraulics(ServerLevel level, Hydraulics hydraulics) {
        com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.register(level, hydraulics);
    }

    /** The mod's own river rules come back in a level, as its config has them. */
    public static void unregisterHydraulics(ServerLevel level) {
        com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.unregister(level);
    }

    /**
     * Whether a block is water the mod laid for a while and will take back: a flood over a river's banks, a river's
     * seasonal high water, a rain pond in a hollow. River water ({@code fts_geology:river_water}) all of it, not vanilla
     * water. The thin puddle of a rain shower is its own block ({@code fts_geology:puddle}), not a fluid. Server thread;
     * cheap enough to ask of every river column read.
     */
    public static boolean isFloodWater(ServerLevel level, BlockPos pos) {
        return com.jeladastudios.ftsgeology.hydrology.Floods.isFloodWater(level, pos);
    }

    /** Whether a block is the rivers' water, still or falling ({@code fts_geology:river_water}). Any thread. */
    public static boolean isRiverWater(BlockState state) {
        return state.getFluidState().getType() instanceof com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
    }

    /**
     * Whether the river at a block is running, not standing: by the registered hydraulics' flow where one runs the
     * level (faster than 5 cm a second), else by the block's own way. Server thread; false where the block is no river
     * water.
     */
    public static boolean flowing(ServerLevel level, BlockPos pos) {
        FluidState f = level.getFluidState(pos);
        if (!(f.getType() instanceof com.jeladastudios.ftsgeology.fluid.RiverWaterFluid)) return false;
        return com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.runningWay(level, pos, f) != 0;
    }

    // === Version 2: the world and the weather ================================

    /**
     * Which of the mod's terrain revisions a world was made with: a world keeps the ground of the version that made it,
     * and new ground in it is laid as then. 0 outside the mod's world. What each revision changed is listed, with its
     * number, on the constants of {@code com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision}; among them 3
     * the mountains belted by height, 7 the volcanic arcs belted too (wet arcs no longer {@code volcanic_highland}), 8
     * the large volcanoes' own ground, 9 green ledges, 13 basalt cliffs only on basalt coasts, 19 ore bodies cropping
     * out, 32 and 36 the rift's fissures, 37 wide rivers drawn as one curve.
     */
    public static int worldgenRevision(ServerLevel level) {
        return isGeologyWorld(level) ? com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.revision() : 0;
    }

    /**
     * Whether a world was made with one of those changes. Ask this rather than comparing {@link #worldgenRevision}: a
     * number can be held for a change still to come, and a world made before that change has it missing under its own,
     * higher, revision (52 in worlds made at 53 by 0.12.0's test jars). False outside the mod's world. Since 0.12.0.
     */
    public static boolean worldgenHas(ServerLevel level, int change) {
        return isGeologyWorld(level) && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(change);
    }

    /**
     * Whether a world's streams are another mod's: a world made with Streams Reflowing's streams. The mod keeps only its
     * big rivers (as wide as the river biome is painted on) and its lakes there, in its own river water, and
     * {@link #channel} answers for those alone; the streams are Streams', plain water. {@link #sources} still lists the
     * inflows of the whole network traced, the streams Streams draws in its place among them. False outside the mod's
     * world. Since 0.11.3.
     */
    public static boolean streamsByOtherMod(ServerLevel level) {
        return isGeologyWorld(level) && com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.trunksOnly();
    }

    /**
     * Whether the mod's regional weather runs in a level: its storms, highs and lows. Only the overworld, with
     * {@code regionalRain} on and not under TerraFirmaCraft. Where it does not, {@link #rainAt} is the level's one
     * weather and {@link #windAt} the prevailing wind alone. Any thread.
     */
    public static boolean weatherActive(ServerLevel level) {
        return com.jeladastudios.ftsgeology.weather.Storms.on(level);
    }

    /**
     * The wind at a place, blocks a second, towards +x and +z: round the highs and lows, gusts not counted. In the
     * overworld without {@link #weatherActive regional weather}, the prevailing wind alone; none in any other level.
     * Server thread.
     */
    public static net.minecraft.world.phys.Vec3 windAt(ServerLevel level, double x, double z) {
        if (!net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())) return net.minecraft.world.phys.Vec3.ZERO;
        double[] w = com.jeladastudios.ftsgeology.weather.Atmosphere.wind(level, x, z);
        return new net.minecraft.world.phys.Vec3(w[0] * 20.0, 0, w[1] * 20.0);
    }

    /**
     * How hard it rains at a place, 0 to 1, by the regional storms. On the server thread, now and with the lift over
     * the hills; on another thread, as the storms stood at their last copy (every five seconds), without it. Where the
     * {@link #weatherActive regional weather} does not run, on any thread, the level's one weather: a thunderstorm 1,
     * rain 0.4, none 0.
     */
    public static double rainAt(ServerLevel level, int x, int z) {
        if (!weatherActive(level)) return com.jeladastudios.ftsgeology.weather.Storms.worldRain(level);
        if (level.getServer().isSameThread()) return com.jeladastudios.ftsgeology.weather.Storms.intensityAt(level, x, z);
        return com.jeladastudios.ftsgeology.weather.Storms.sky().rain(x, z);
    }

    /**
     * The wind's gusting at a place on the server, as {@link Client#gust} has it on a client: how much of its mean
     * strength it blows with now, about 0.3 to 1.8, from the game time, the wind and the rain there. A client standing
     * there reads the same at the same tick. Server thread.
     */
    public static float gustAt(ServerLevel level, double x, double z) {
        double t = level.getGameTime();
        net.minecraft.world.phys.Vec3 w = windAt(level, x, z);
        float speed = (float) Math.hypot(w.x, w.z);
        float storm = com.jeladastudios.ftsgeology.weather.Storms.intensityAt(level, Mth.floor(x), Mth.floor(z));
        return gustOf(t, speed, storm);
    }

    /** The gusting for a time, a wind speed and a rain: the same reckoning on the server and on a client. */
    static float gustOf(double t, float speed, float storm) {
        double amp = Mth.clamp(0.12 + 0.04 * speed + 0.35 * storm, 0.0, 0.75);
        double n = 0.65 * wave(t, 50.0, 17) + 0.35 * wave(t, 12.0, 91);
        return (float) Math.max(0.3, 1.0 + amp * n);
    }

    private static double wave(double t, double scale, int salt) {
        int i = Mth.floor(t);
        return Mth.lerp(t - i, ValueNoise.noise(i, salt, scale), ValueNoise.noise(i + 1, salt, scale));
    }

    /**
     * Whether a large volcano's crater lies within {@code radius} blocks of a column (only one not extinct, with
     * {@code activeOnly}). Unlike {@link #nearActiveVent} it reads nothing loaded: the same at world generation as later,
     * and safe there. Any thread; on the server's thread, ground no volcano search has reached yet reads as none until a
     * background thread has worked it out, a second or so.
     */
    public static boolean nearVolcano(ServerLevel level, int x, int z, int radius, boolean activeOnly) {
        for (var s : com.jeladastudios.ftsgeology.volcano.VolcanoField.sitesInBox(level, x - radius, z - radius, x + radius, z + radius)) {
            if (activeOnly && s.activity() == com.jeladastudios.ftsgeology.volcano.VolcanoActivity.EXTINCT) continue;
            if (Math.hypot(s.x() - x, s.z() - z) <= radius) return true;
        }
        return false;
    }

    /**
     * Whether a live vent lies within {@code radius} blocks of a column: the crater of a large volcano that is not extinct,
     * or a geyser's vent loaded now. It reads what is loaded: not for world generation (see {@link #nearVolcano}, also for
     * the server's thread).
     */
    public static boolean nearActiveVent(ServerLevel level, int x, int z, int radius) {
        for (var s : com.jeladastudios.ftsgeology.volcano.VolcanoField.sitesInBox(level, x - radius, z - radius, x + radius, z + radius)) {
            if (s.activity() == com.jeladastudios.ftsgeology.volcano.VolcanoActivity.EXTINCT) continue;
            if (Math.hypot(s.x() - x, s.z() - z) <= radius) return true;
        }
        return com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity.anyWithin(level, x, z, radius);
    }

    // === Version 3: the ground and the landmarks (Feel the Nature) ===========

    /**
     * The ground the terrain lays at a column, in blocks: the natural surface before any river is cut into it, a desert's
     * dunes with it, read off the terrain's own model and not off the chunk, so it is the same loaded or not and costs no
     * chunk. NaN outside the mod's world or before its terrain is bound. Any thread; on the server's own, a dune in
     * country whose rivers are not worked out yet is left out. Since API 3.
     */
    public static double groundHeight(ServerLevel level, int x, int z) {
        if (!isGeologyWorld(level) || !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.ready()) return Double.NaN;
        double h = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(x, z);
        return h + com.jeladastudios.ftsgeology.worldgen.relief.Dunes.over(x, z, h);
    }

    /**
     * How far a column's ground stands over the country round it, in blocks: its {@link #groundHeight} less the mean
     * of eight readings {@code reach} blocks out from it. Positive on a ridge or a summit, about zero on a slope or a
     * plain, negative in a hollow: for wind and sound by exposure. NaN where the ground is not known. Any thread.
     * Since API 3.
     */
    public static double prominence(ServerLevel level, int x, int z, int reach) {
        double here = groundHeight(level, x, z);
        if (Double.isNaN(here)) return Double.NaN;
        double sum = 0;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            double g = groundHeight(level, x + (int) Math.round(Math.cos(a) * reach), z + (int) Math.round(Math.sin(a) * reach));
            if (Double.isNaN(g)) return Double.NaN;
            sum += g;
        }
        return here - sum / 8.0;
    }

    /**
     * The world's prevailing wind, a unit vector towards +x and +z: the way the wind blows long taken, which the highs
     * and lows turn round from day to day ({@link #windAt}) and the rain shadows lie down. Fixed by the seed. Zero in
     * any level but the overworld. Any thread. Since API 3.
     */
    public static net.minecraft.world.phys.Vec3 prevailingWind(ServerLevel level) {
        if (!net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())) return net.minecraft.world.phys.Vec3.ZERO;
        double a = com.jeladastudios.ftsgeology.weather.RainClimate.prevailing(level);
        return new net.minecraft.world.phys.Vec3(Math.cos(a), 0, Math.sin(a));
    }

    /**
     * A storm out now: where its middle is, its radius (blocks), its strength now (0 to 1, the rain under its middle
     * before the ground's lift and shadow), its drift (blocks a second towards +x and +z) and whether it thunders.
     */
    public record Storm(double x, double z, double radius, double strength, double vx, double vz, boolean thunder) {}

    /** The regional storms out now; empty where the {@link #weatherActive regional weather} does not run. Server thread. Since API 6. */
    public static List<Storm> storms(ServerLevel level) {
        if (!weatherActive(level)) return List.of();
        List<Storm> out = new java.util.ArrayList<>();
        for (double[] s : com.jeladastudios.ftsgeology.weather.Storms.stormsNow(level)) {
            out.add(new Storm(s[0], s[1], s[2], s[3], s[4] * 20.0, s[5] * 20.0, s[6] > 0));
        }
        return out;
    }

    /**
     * Sets a storm going for a lesson: {@code radius} blocks to its edge, of {@code strength} (0 to 1; over 0.78 it
     * thunders), drifting {@code vx, vz} blocks a second for {@code ticks}, at full strength from the start. The storms
     * where it starts are taken away. False where the {@link #weatherActive regional weather} does not run. Server
     * thread. Since API 6.
     */
    public static boolean startStorm(ServerLevel level, double x, double z, double radius, double strength, double vx,
                                     double vz, int ticks) {
        if (!weatherActive(level)) return false;
        return com.jeladastudios.ftsgeology.weather.Storms.spawnMoving(level, x, z, Mth.clamp(strength, 0.05, 1.0),
                Math.max(32, radius), vx / 20.0, vz / 20.0, Math.max(200, ticks));
    }

    /** Millimetres an hour of rain for a rain's strength as {@link #rainAt} gives it, as the mod's rain gauge reads it. Since API 6. */
    public static double rainMmPerHour(double rain) {
        return rain < com.jeladastudios.ftsgeology.weather.Storms.WET ? 0 : com.jeladastudios.ftsgeology.weather.Meteorology.rateOf(rain);
    }

    /** A high or a low: whether a low, where its middle is, its radius (blocks), and its pressure's departure now (hPa). */
    public record PressureSystem(boolean low, double x, double z, double radius, double hPa) {}

    /** The highs and lows now; empty where the {@link #weatherActive regional weather} does not run. Server thread. Since API 6. */
    public static List<PressureSystem> pressureSystems(ServerLevel level) {
        if (!weatherActive(level)) return List.of();
        List<PressureSystem> out = new java.util.ArrayList<>();
        for (double[] c : com.jeladastudios.ftsgeology.weather.Atmosphere.systemsNow(level)) {
            out.add(new PressureSystem(c[0] > 0, c[1], c[2], c[3], c[4]));
        }
        return out;
    }

    /** The pressure at a place reduced to the sea, hectopascals, now. Server thread. Since API 6. */
    public static double pressureAt(ServerLevel level, double x, double z) {
        return com.jeladastudios.ftsgeology.weather.Atmosphere.pressure(level, x, z);
    }

    /**
     * The ground's broad shape at a column, blocks: the terrain's height without its valleys and fine relief, cheap
     * enough for a map of many thousands of points. NaN outside the mod's world. Any thread. Since API 6.
     */
    public static double coarseGroundHeight(ServerLevel level, int x, int z) {
        if (!isGeologyWorld(level) || !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.ready()) return Double.NaN;
        return com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.coarseAt(x, z);
    }

    /**
     * Counts a block as built by a player, as if one had placed it: the quakes then shake it as a building, not as the
     * ground. For buildings a mod or a command sets. Server thread. Since API 6.
     */
    public static void markBuilt(ServerLevel level, BlockPos pos) {
        com.jeladastudios.ftsgeology.quake.PlayerBuilt.markBuilt(level, pos);
    }

    /** No longer counts a block as built by a player, as when a mod puts the ground back. Server thread. Since API 6. */
    public static void unmarkBuilt(ServerLevel level, BlockPos pos) {
        com.jeladastudios.ftsgeology.quake.PlayerBuilt.unmark(level, pos);
    }

    /** Whether a block is counted as built by a player. Server thread. Since API 6. */
    public static boolean isBuilt(ServerLevel level, BlockPos pos) {
        return com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, pos);
    }

    /**
     * A column's climate, for a lesson's climate chart.
     *
     * @param rainMm     the year's rain, millimetres: the biome's own, more near the sea and on a slope the wind climbs,
     *                   less behind a range upwind
     * @param regime     how the year shares it out: {@code mediterranean}, {@code oceanic}, {@code black_sea},
     *                   {@code continental}, {@code monsoon}, {@code tropical}, {@code arid} or {@code polar}
     * @param lift       how much the ground lifts the wind's rain, 0 to 1.5 (the rain is {@code 1 + lift} times more)
     * @param shadow     how much a range upwind takes of it, 0 to 0.75 (the rain is {@code 1 - shadow} times as much)
     * @param seaC       the year's mean temperature at the sea under the column, degrees Celsius
     * @param groundC    the same at the column's ground, cooled six and a half degrees a kilometre up
     * @param summerC    the warmest part of the year's mean at the ground
     * @param snowLine   the height of the snow line, blocks; {@code treeLine} the tree line's
     * @param monthMm    each month's rain, January first, as the regime shares out the year's
     * @param monthC     each month's mean temperature at the ground, January first
     */
    public record Climate(double rainMm, String regime, double lift, double shadow, double seaC, double groundC,
                          double summerC, int snowLine, int treeLine, double[] monthMm, double[] monthC) {}

    /**
     * The climate of a column; null outside the mod's world. Any thread; off the server's thread in the relief world,
     * as its ground is worked out for each 256-block square the first time it is asked for. Since API 6.
     */
    public static Climate climate(ServerLevel level, int x, int z) {
        if (!isGeologyWorld(level)) return null;
        var rain = com.jeladastudios.ftsgeology.weather.RainClimate.at(level, x, z);
        var c = com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(level, x, z);
        int sea = level.getSeaLevel();
        // The ground under any dune: the climate is the country's.
        double ground = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.ready()
                ? com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(x, z) : Double.NaN;
        int y = Double.isNaN(ground) ? sea : (int) Math.round(Math.max(sea, ground));
        double seaC = c.yearAtSea(), groundC = c.yearAt(y, sea), swing = c.swing();
        double[] mm = new double[12], deg = new double[12];
        for (int m = 0; m < 12; m++) {
            // The seasons' year starts with early spring, the first of March; July, mid-summer, is where the warmth peaks.
            double phase = Math.floorMod(m - 2, 12) / 12.0 + 0.5 / 12.0;
            mm[m] = rain.mm() / 12.0 * com.jeladastudios.ftsgeology.weather.RainClimate.seasonShare(rain.regime(), phase);
            deg[m] = groundC + swing * Math.cos((phase - com.jeladastudios.ftsgeology.worldgen.SeasonLine.WARMEST) * Math.PI * 2);
        }
        return new Climate(rain.mm(), rain.regime().name().toLowerCase(Locale.ROOT), rain.lift(), rain.shadow(), seaC,
                groundC, groundC + swing, c.snowLine(x, z, sea), c.treeLine(x, z, sea), mm, deg);
    }

    /** A named mountain laid from real ground: its name ({@code everest}, {@code k2}, {@code matterhorn}), where its crop's middle stands, and which way its long axis runs, radians from +x. */
    public record Landmark(String name, int x, int z, double bearing) {}

    /**
     * The named mountains of the mod's world: three, worked out once from the seed, empty outside the mod's world or
     * before its terrain is bound. The summit is near the crop's middle; {@link #groundHeight} finds it. Any thread.
     * Since API 3.
     */
    public static java.util.List<Landmark> landmarks(ServerLevel level) {
        if (!isGeologyWorld(level) || !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.ready()) return java.util.List.of();
        var p = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        if (p == null) return java.util.List.of();
        java.util.List<Landmark> out = new java.util.ArrayList<>();
        for (var s : com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.all(com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(), p)) {
            out.add(new Landmark(com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.LANDMARKS[s.which()], s.x(), s.z(), s.bearing()));
        }
        return out;
    }

    /**
     * Asks the earthquakes to leave a box alone: nothing in it is shaken off, felled or brought down, the rupture does
     * not move the ground under it, and no slide starts at it or the ground under it sinks. The shaking is still felt and
     * heard there, and dust still comes down. Kept with the level, so a box laid once stays after a restart. For a
     * feature built from plain blocks that a quake would read as a building: call it from the feature's own placing,
     * with its {@link net.minecraft.world.level.WorldGenLevel}, or from the server with the {@link ServerLevel}. Any
     * thread. Since API 5.
     */
    public static void protectFromQuakes(net.minecraft.world.level.LevelAccessor level,
                                         net.minecraft.world.level.levelgen.structure.BoundingBox box) {
        com.jeladastudios.ftsgeology.quake.QuakeShelters.protect(level, box);
    }

    /** Takes back a box laid with {@link #protectFromQuakes} (the same corners); whether one was there. Any thread. Since API 5. */
    public static boolean unprotect(net.minecraft.world.level.LevelAccessor level,
                                    net.minecraft.world.level.levelgen.structure.BoundingBox box) {
        return com.jeladastudios.ftsgeology.quake.QuakeShelters.unprotect(level, box);
    }

    /** Whether a block stands in a box laid with {@link #protectFromQuakes}. Server; any thread. Since API 5. */
    public static boolean isProtectedFromQuakes(ServerLevel level, BlockPos pos) {
        return com.jeladastudios.ftsgeology.quake.QuakeShelters.covers(level, pos);
    }

    // === Version 6: the plates and the quakes, for a lesson (FT's Geology: Classroom) ===

    /** P waves through the upper crust, metres a second, as the mod's quakes and seismographs run them. Since API 6. */
    public static final double P_WAVE_SPEED = com.jeladastudios.ftsgeology.instrument.SeismicWave.VP;

    /** S waves, metres a second: slower, and the strong shaking. Since API 6. */
    public static final double S_WAVE_SPEED = com.jeladastudios.ftsgeology.instrument.SeismicWave.VS;

    /** How fast a rupture runs along its fault, metres a second. Since API 6. */
    public static final double RUPTURE_SPEED = 2800.0;

    /** How many metres a block stands for across the ground in a level: 10 in the tall and relief worlds, 25 in the normal one. Since API 6. */
    public static double metresPerBlock(ServerLevel level) {
        return com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal();
    }

    /**
     * The plates at a column.
     *
     * @param boundary   what the nearest boundary does, however far: {@code subduction}, {@code collision}, {@code rift}
     *                   or {@code transform}
     * @param onFault    whether the column lies in that boundary's fault zone, where quakes break
     * @param distance   blocks to the boundary's line, straight across it
     * @param strikeX    which way the boundary's line runs, a unit vector
     * @param normalX    the way across it, towards the other plate
     * @param plate      this plate's crust, {@code oceanic} or {@code continental}; {@code neighbour} the other's
     * @param plateVelX  this plate's motion, in the model's own units (about -1 to 1). Times
     *                   {@code PlateSample.CM_PER_YEAR} it is what the instruments show, in centimetres a year
     * @param convergence how fast the two close, the same units; below 0 they part
     * @param shear      how fast they grind past each other
     * @param downGoing  on a convergent boundary, whether this is the plate that goes under
     * @param stress     how active the boundary is here, 0 to 1
     */
    public record Plates(String boundary, boolean onFault, double distance, double strikeX, double strikeZ,
                         double normalX, double normalZ, String plate, String neighbour, double plateVelX,
                         double plateVelZ, double convergence, double shear, boolean downGoing, double stress) {}

    /**
     * The plates at a column, as the ground shows the boundary: {@code distance}, {@code strike} and {@code normal} as
     * the line lies in the world, and a named mountain's fault in place of the plates' line on the mountain's own
     * ground (round 363; before, the plate model's straight direction, and a mountain's fault read kilometres past it).
     * Null outside the mod's world. Any thread. Since API 6.
     */
    public static Plates plates(ServerLevel level, int x, int z) {
        if (!isGeologyWorld(level)) return null;
        var s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.sample(level, x, z);
        return new Plates(com.jeladastudios.ftsgeology.quake.Earthquake.faultName(s.boundaryType()), s.onFault(),
                s.faultDistance(), s.faultStrikeX(), s.faultStrikeZ(), s.faultNormalX(), s.faultNormalZ(),
                s.plateKind().isOceanic() ? "oceanic" : "continental", s.neighbourKind().isOceanic() ? "oceanic" : "continental",
                s.plateVelX(), s.plateVelZ(), s.convergence(), s.shear(), s.downGoing(), s.stress());
    }

    /**
     * The nearest plate boundary from a point, as the ground shows it, for a lesson that takes the class to a fault.
     *
     * @param boundary what it does: {@code subduction}, {@code collision}, {@code rift} or {@code transform}
     * @param x        a point on its line, the one the walk across to it ended on
     * @param distance blocks from the point asked about to that point
     * @param strikeX  which way the line runs there, a unit vector
     * @param bearing  the same as a compass bearing, degrees clockwise from north, 0 to 180
     * @param landmark whether it is a named mountain's fault or belt
     */
    public record Boundary(String boundary, double x, double z, double distance, double strikeX, double strikeZ,
                           double bearing, boolean landmark) {}

    /**
     * The nearest plate boundary from a point, within {@code reach} blocks, as the ground shows it: the line where it
     * truly lies (the relief world bends its plates, and {@link Plates#normalX} is the unbent model's), and a named
     * mountain's fault only on that mountain's own ground. Null outside the mod's world or where the line is further
     * than {@code reach}. Any thread. Since API 8.
     */
    public static Boundary nearestBoundary(ServerLevel level, double x, double z, double reach) {
        if (!isGeologyWorld(level)) return null;
        var on = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.nearest(level, x, z, reach);
        if (on == null) return null;
        var r = on.reading();
        return new Boundary(com.jeladastudios.ftsgeology.quake.Earthquake.faultName(r.type()), on.x(), on.z(), on.walked(),
                r.strikeX(), r.strikeZ(), com.jeladastudios.ftsgeology.quake.RuptureLine.bearing(r.strikeX(), r.strikeZ()),
                r.landmark());
    }

    /**
     * Breaks a fault of a given kind at a place along a given strike ({@code strikeX, strikeZ}, a direction; east-west
     * where it is none): {@code subduction}, {@code collision}, {@code rift} or {@code transform}, as
     * {@link #startQuake(ServerLevel, BlockPos, String, double)} does with the strike of the plate model. For a lesson
     * that has found its fault with {@link #nearestBoundary}. A magnitude of 0 or less rolls one for the kind; a depth
     * of NaN rolls one too, otherwise kilometres (1 to 700). Server thread. Since API 8.
     */
    public static QuakeStart startQuakeAlong(ServerLevel level, BlockPos at, String fault, double magnitude, double depthKm,
                                             double strikeX, double strikeZ) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.QUAKES_ENABLED.get()) return new QuakeStart(false, "quakes_off", 0.0);
        if (!com.jeladastudios.ftsgeology.quake.Earthquake.hasPlates(level)) return new QuakeStart(false, "no_plates", 0.0);
        var type = com.jeladastudios.ftsgeology.quake.FixedQuake.fault(fault == null ? "" : fault);
        if (type == null) return new QuakeStart(false, "none", 0.0);
        double len = Math.hypot(strikeX, strikeZ);
        double sx = len > 1e-9 ? strikeX / len : 1.0, sz = len > 1e-9 ? strikeZ / len : 0.0;
        var s = com.jeladastudios.ftsgeology.tectonics.TectonicMap.sample(level, at.getX(), at.getZ());
        double m = magnitude > 0 ? magnitude
                : com.jeladastudios.ftsgeology.quake.Earthquake.rollMagnitude(type, Math.max(0.6, s.stress()), level.random);
        if (!Double.isNaN(depthKm)) {
            com.jeladastudios.ftsgeology.quake.Earthquake.depthOnce(Math.max(1.0, Math.min(700.0, depthKm)) * 1000.0);
        }
        try {
            com.jeladastudios.ftsgeology.quake.Earthquake.trigger(level, at, type, m, sx, sz, true);
        } finally {
            if (!Double.isNaN(depthKm)) com.jeladastudios.ftsgeology.quake.Earthquake.depthOnce(Double.NaN);
        }
        return new QuakeStart(true, fault, m);
    }

    /**
     * Stops the quakes of a level where they are, for a lesson that should not wait out a whole quake: the shaking, the
     * walls coming down, the liquefied ground, the slides and the aftershocks end at once, and the ground a rupture has
     * broken stays as it is, the rest of it never written. How many quakes were stopped. Server thread. Since API 8.
     */
    public static int stopQuakes(ServerLevel level) {
        return com.jeladastudios.ftsgeology.quake.Earthquake.stop(level);
    }

    /**
     * When a quake's waves reach a place, and how hard, as a player standing there feels them.
     *
     * @param distance  blocks to the nearest point of the rupture
     * @param sent      the tick the rupture front passes that point and sends its waves
     * @param pWave     the tick the P wave arrives: a short, quick jolt
     * @param sWave     the tick the S wave arrives: the strong shaking, which lasts {@code shaking} ticks
     * @param intensity the shaking on the mod's own scale, soft ground, the lie of the land (a hilltop shaken harder,
     *                  since round 363) and the rupture's way counted
     * @param mercalli  the same as a Modified Mercalli class, 1 to 12
     * @param felt      whether it is felt there at all
     */
    public record Arrivals(double distance, long sent, long pWave, long sWave, int shaking, double intensity,
                           int mercalli, boolean felt) {}

    /** When a quake's waves reach a column, at the quake's pace (see {@link #setQuakePace}). Server thread. Since API 6. */
    public static Arrivals arrivals(QuakeEvent quake, double x, double z) {
        java.util.List<com.jeladastudios.ftsgeology.quake.QuakePlanner.TracePoint> trace = new java.util.ArrayList<>();
        for (QuakeEvent.Point p : quake.rupture()) {
            trace.add(new com.jeladastudios.ftsgeology.quake.QuakePlanner.TracePoint(p.x(), p.z(), quake.strikeX(), quake.strikeZ(), 0.0));
        }
        var a = com.jeladastudios.ftsgeology.quake.FeltShaking.arrival(quake.level(), quake.epicentre(), trace,
                quake.magnitude(), quake.depthMetres(), quake.startTick(), x, z);
        return new Arrivals(a.distance(), a.sent(), a.pWave(), a.sWave(), a.lasts(), a.intensity(),
                com.jeladastudios.ftsgeology.quake.FeltShaking.mercalli(a.intensity()),
                a.intensity() >= com.jeladastudios.ftsgeology.quake.FeltShaking.floor());
    }

    /**
     * What came of asking for a quake: whether it {@code started}, on which {@code fault} ({@code none} where there is
     * none at the place, {@code quakes_off} where the config has quakes off) and how big.
     */
    public record QuakeStart(boolean started, String fault, double magnitude) {}

    /**
     * Breaks the fault at a place, as nature would: the real local fault, its strike and its kind; a magnitude of 0 or
     * less rolls one as the fault's own quakes are rolled. The quake comes after the mod's warning window and posts its
     * {@link QuakeEvent} at once. Nothing where the place lies inside a plate, or outside the overworld, the only
     * dimension with plates ({@code no_plates}). Server thread. Since API 6.
     */
    public static QuakeStart startQuake(ServerLevel level, BlockPos at, double magnitude) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.QUAKES_ENABLED.get()) return new QuakeStart(false, "quakes_off", 0.0);
        if (!com.jeladastudios.ftsgeology.quake.Earthquake.hasPlates(level)) return new QuakeStart(false, "no_plates", 0.0);
        String fault = com.jeladastudios.ftsgeology.quake.Earthquake.faultName(
                com.jeladastudios.ftsgeology.quake.Earthquake.faultHere(level, at));
        double m = com.jeladastudios.ftsgeology.quake.Earthquake.triggerHereMagnitude(level, at, magnitude);
        if (Double.isNaN(m)) return new QuakeStart(false, "none", 0.0);
        return new QuakeStart(true, fault, m);
    }

    /**
     * Breaks a fault of a given kind at a place, whatever the ground there: {@code subduction}, {@code collision},
     * {@code rift} or {@code transform}, along the local strike where there is a boundary and east-west where there is
     * none, so every kind can be shown side by side. The rupture runs its full length through any ground; nothing
     * outside the overworld ({@code no_plates}). Server thread. Since API 6.
     */
    public static QuakeStart startQuake(ServerLevel level, BlockPos at, String fault, double magnitude) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.QUAKES_ENABLED.get()) return new QuakeStart(false, "quakes_off", 0.0);
        if (!com.jeladastudios.ftsgeology.quake.Earthquake.hasPlates(level)) return new QuakeStart(false, "no_plates", 0.0);
        var type = switch (fault) {
            case "subduction" -> com.jeladastudios.ftsgeology.tectonics.FaultType.CONVERGENT_SUBDUCTION;
            case "collision" -> com.jeladastudios.ftsgeology.tectonics.FaultType.CONVERGENT_COLLISION;
            case "rift" -> com.jeladastudios.ftsgeology.tectonics.FaultType.DIVERGENT;
            case "transform" -> com.jeladastudios.ftsgeology.tectonics.FaultType.TRANSFORM;
            default -> null;
        };
        if (type == null) return new QuakeStart(false, "none", 0.0);
        var s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.sample(level, at.getX(), at.getZ());
        double sx = s.onFault() ? s.faultStrikeX() : 1.0, sz = s.onFault() ? s.faultStrikeZ() : 0.0;
        double m = magnitude > 0 ? magnitude
                : com.jeladastudios.ftsgeology.quake.Earthquake.rollMagnitude(type, Math.max(0.6, s.stress()), level.random);
        com.jeladastudios.ftsgeology.quake.Earthquake.trigger(level, at, type, m, sx, sz, true);
        return new QuakeStart(true, fault, m);
    }

    /**
     * As {@link #startQuake(ServerLevel, BlockPos, double)}, with the focus this many kilometres down (1 to 700) in place
     * of a depth rolled for the fault: a shallow focus to watch the waves cross the ground, a deep one to show how far
     * it is felt. Server thread. Since API 6.
     */
    public static QuakeStart startQuake(ServerLevel level, BlockPos at, double magnitude, double depthKm) {
        com.jeladastudios.ftsgeology.quake.Earthquake.depthOnce(Math.max(1.0, Math.min(700.0, depthKm)) * 1000.0);
        try {
            return startQuake(level, at, magnitude);
        } finally {
            com.jeladastudios.ftsgeology.quake.Earthquake.depthOnce(Double.NaN);
        }
    }

    /** As {@link #startQuake(ServerLevel, BlockPos, String, double)}, with the focus this many kilometres down. Since API 6. */
    public static QuakeStart startQuake(ServerLevel level, BlockPos at, String fault, double magnitude, double depthKm) {
        com.jeladastudios.ftsgeology.quake.Earthquake.depthOnce(Math.max(1.0, Math.min(700.0, depthKm)) * 1000.0);
        try {
            return startQuake(level, at, fault, magnitude);
        } finally {
            com.jeladastudios.ftsgeology.quake.Earthquake.depthOnce(Double.NaN);
        }
    }

    /**
     * Slows the quakes, for a lesson: their rupture, their waves and their shaking run {@code slower} times slower than
     * in nature (1 to 20; 1 is nature's pace, and what the mod starts with). Everything the waves carry keeps to it --
     * the view's shaking, the damage, the slides, the seismographs -- so the P and the S wave come in apart, the more so
     * the further off. It holds for the whole server until set again, and is not kept over a restart; set it before a
     * quake, not while one is being felt. Server thread. Since API 6.
     */
    public static void setQuakePace(ServerLevel level, double slower) {
        com.jeladastudios.ftsgeology.quake.FeltShaking.pace(slower);
    }

    /** How many times slower than in nature the quakes run now. Since API 6. */
    public static double quakePace(ServerLevel level) {
        return com.jeladastudios.ftsgeology.quake.FeltShaking.pace();
    }

    /**
     * Holds nature's own hazards back, for a lesson, or lets them go again: the faults' quakes (the large and the small
     * alike), the volcanoes' eruptions and the rifts' fissure eruptions. A quake started through {@link #startQuake}
     * still breaks, and its aftershocks still follow; an eruption already under way runs its course, and a volcano held
     * back only smokes. What might have broken out while held is not made up after. For the whole server; not kept
     * over a restart. Since API 6.
     */
    public static void holdNaturalHazards(ServerLevel level, boolean hold) {
        com.jeladastudios.ftsgeology.quake.NaturalHazards.hold(hold);
    }

    /** Whether nature's own hazards are held back now. Since API 6. */
    public static boolean naturalHazardsHeld(ServerLevel level) {
        return com.jeladastudios.ftsgeology.quake.NaturalHazards.held();
    }

    // === The client ==========================================================

    /** The weather over the player, as the mod's regional weather has it. Client only. */
    public static final class Client {

        private Client() {}

        /** Whether the server's regional weather is reaching this client; where not, the rest read as vanilla's. */
        public static boolean active() {
            return LocalWeather.active();
        }

        /** How hard it rains where the player stands, 0 to 1, eased between ticks. */
        public static float rain(float partialTick) {
            return LocalWeather.rain(partialTick);
        }

        /** How hard it is coming to rain here, 0 to 1: what the rain is easing towards. */
        public static float rainComing() {
            return LocalWeather.rainComing();
        }

        /** How much of a thunderstorm is over the player, 0 to 1. */
        public static float thunder(float partialTick) {
            return LocalWeather.thunder(partialTick);
        }

        /** The wind where the player stands, blocks a second towards +x. */
        public static float windX() {
            return LocalWeather.windX();
        }

        /** The wind where the player stands, blocks a second towards +z. */
        public static float windZ() {
            return LocalWeather.windZ();
        }

        /** How thick a ground fog lies round the player, 0 to 1. */
        public static float fog() {
            return LocalWeather.fog();
        }

        /**
         * The wind's gusting: how much of its mean strength it blows with now, about 0.3 to 1.8, rising and falling over
         * a few seconds and more so the stronger the wind and the stormier the sky. The same at the same moment on every
         * client. Multiply a wind sound's loudness or a plant's sway by it.
         */
        public static float gust(float partialTick) {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.level == null) return 1f;
            double t = mc.level.getGameTime() + partialTick;
            float speed = (float) Math.hypot(windX(), windZ());
            return gustOf(t, speed, LocalWeather.storm(partialTick));
        }

        /**
         * A mod's own height for the rivers' water as it draws it: the mod's fluid drawing, its foam and the leaves on the
         * water ask it first. Client only; once (registering again replaces it).
         */
        public static void registerSurface(SurfaceHeight surface) {
            com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.clientSurface(surface);
        }

        /**
         * A mod's own flow for the rivers on the client: what pushes the player and the boat they steer, and the way the
         * running water is drawn moving. Client only; once (registering again replaces it).
         */
        public static void registerFlow(ClientFlow flow) {
            com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.clientFlow(flow);
        }

        /**
         * A roof the world's height map knows nothing of: a ship that is drawn as an entity, not built of the world's
         * blocks, has decks all the same. The mod's rain and snow stop on it, their splashes fall there, and the rain
         * blown aslant by the wind does not come in under it from the open water beside. Since version 7.
         */
        @FunctionalInterface
        public interface PrecipitationShelter {
            /**
             * The height in this column that rain and snow stop at (nothing is drawn below it, and the splashes are
             * there): one over the shelter's topmost solid block; or {@code Integer.MIN_VALUE} for no shelter here.
             * Asked on the render thread as the rain's streaks are laid, once for each column a streak passes through
             * (a thousand or two columns a lay; a lay comes when the camera moves a block, the wind turns, every half
             * second, and on the frame after {@link #invalidatePrecipitation}): keep it quick, a look at what the
             * shelter already knows and not a search through entities, and do not throw (a shelter that throws is
             * dropped). A splash is not drawn on a shelter (the game's drops would fall through it); the rain is
             * heard there.
             */
            int shelterTop(net.minecraft.client.multiplayer.ClientLevel level, int x, int z);
        }

        /**
         * Adds a shelter from the rain (version 7). Client only; several mods may each add theirs, the highest in a
         * column counts. The same shelter added twice is kept once.
         */
        public static void registerShelter(PrecipitationShelter shelter) {
            com.jeladastudios.ftsgeology.client.RainShelters.add(shelter);
        }

        /**
         * Tells the rain that the shelters have moved (a ship under way, turning, riding a wave): its streaks are laid
         * again on the next frame rather than within half a second (version 7). Cheap to call every tick while
         * something moves; not needed while all stand still.
         */
        public static void invalidatePrecipitation() {
            com.jeladastudios.ftsgeology.client.RainShelters.moved();
        }

        /** What falls from the sky. {@code HAIL} is kept for when the mod has it; it is not given now. */
        public enum Precipitation { NONE, RAIN, SNOW, HAIL }

        /** What is falling where the player stands now: nothing, rain or snow, by the local weather and the biome. */
        public static Precipitation precipitation() {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.level == null || mc.player == null) return Precipitation.NONE;
            float rain = active() ? rain(1f) : mc.level.getRainLevel(1f);
            if (rain <= 0.01f) return Precipitation.NONE;
            var at = mc.player.blockPosition();
            return switch (mc.level.getBiome(at).value().getPrecipitationAt(at)) {
                case RAIN -> Precipitation.RAIN;
                case SNOW -> Precipitation.SNOW;
                default -> Precipitation.NONE;
            };
        }
    }
}
