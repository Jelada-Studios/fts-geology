// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.risk.RiskScore;
import com.jeladastudios.ftsgeology.volcano.EruptionStyle;
import com.jeladastudios.ftsgeology.volcano.PyroclasticFlow;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.List;
import java.util.Locale;

/**
 * The game's side of the risk score ({@link RiskScore}): where each input of the formula is measured, for a place or
 * for a house of the experiment ({@link ExperimentHouses}).
 *
 * <ul>
 *   <li><b>d_fault</b>: blocks from the place to the nearest plate boundary as the ground shows it, straight across the
 *   line as it lies in the world ({@code ShownBoundary.at(...).distance()}), the boundary a fixed quake breaks along. A
 *   named mountain's own fault (Everest's, K2's, the Matterhorn's) counts only on the mountain's own ground: further
 *   out it was laid at its true distance from the summit, square to the mountain's bearing, which is drawn by chance,
 *   and read in place of the plates' boundary kilometres past the mountain where the ground shows another line. Known
 *   before any quake; the line a quake actually broke along is written apart in the experiment file
 *   ({@code dist_rupture}).</li>
 *   <li><b>d_volcano, its reach and its power</b>: the volcanoes known without loading anything -- every volcano core in
 *   a loaded chunk within {@link #CORE_SEARCH} blocks, small cones and placed ones included, and the large ones of the
 *   world's plan in the cells round the place ({@link VolcanoField#largeAround}) whose core is not among them. For each,
 *   the reach of its largest eruption down to the place's own ground, by its kind and magnitude (see {@link #reach}),
 *   and its power P (see {@link #power}). All of them go to the formula, which counts those whose reach covers the place
 *   ({@code RiskScore.volcanoes}, by the config's {@code volcanoMode}); with none covering it, V is the ash floor.</li>
 *   <li><b>s</b>: the ground under the house's middle column, below whatever is built on it and below the bottom of its
 *   footing ({@link #belowFooting}), never the footing's own blocks, in the formula's four kinds
 *   read as the mod reads ground for liquefaction ({@code Liquefaction.groundKind}): rock, soil, sand, soaked sand, and
 *   wet soil (dirt or grass the game would liquefy); the value of s for each from the config.</li>
 *   <li><b>D</b>: from the EMS-98 class most of the house's blocks belong to ({@code Structural.fabric}), through the
 *   config's table.</li>
 *   <li><b>h</b>: the house's mean footing depth, blocks of footing in the ground under its columns as the shaking counts
 *   them ({@code Structural.footingDepth}, up to sixteen; the mod's shaking gains nothing past eight, the formula does),
 *   from the block under the house's floor down: the floor is never footing ({@link FootingRule}).</li>
 *   <li><b>isolator</b>: whether at least the config's share of the house's columns stand over a seismic isolator.</li>
 *   <li><b>height</b>: the house's height, blocks, its tallest column from its lowest block to its highest (the
 *   profile's), for H; a bare place has none.</li>
 * </ul>
 *
 * <p>Everything here is read on a command (a house's snapshot), never on a tick. Nothing loads a chunk; a large volcano's
 * cell is worked out on the server thread if it is not known yet, as {@code VolcanoRepair} does.</p>
 *
 * <p><b>A volcano's power.</b> The mod gives an eruption no VEI (volcanic explosivity index): its size is its kind and
 * magnitude, which set how far its bombs, flows and lava go. So P is taken from that reach: the reach of its largest
 * eruption down to sea level, a measure of the volcano alone and not of the place, over the config's
 * {@code volcanoPowerReach} (1000 blocks by default, about a large stratovolcano's, so such a volcano counts about 1 and
 * a small cone whose bombs go a few dozen blocks a few hundredths).</p>
 */
public final class RiskReader {

    private RiskReader() {}

    /**
     * How far round a place volcano cores in loaded chunks are looked for, blocks. Further than any small volcano's
     * reach, so a cone beyond it would give the ash floor anyway.
     */
    public static final int CORE_SEARCH = 1024;
    /** The crater radius taken for a large volcano of the plan whose core is not loaded: it moves its bombs a few blocks. */
    private static final int LARGE_CRATER = 5;

    /** Cores this near a large volcano of the plan are taken for that volcano's own, so it is not counted twice. */
    private static final int SAME_VOLCANO = 64;

    /**
     * A volcano known round a place: its distance, the reach of its largest eruption down to the place's ground, its
     * kind (a language key's last part), magnitude and power.
     */
    public record Volcano(double distance, double reach, String kind, int magnitude, double power) {
        public static final Volcano NONE = new Volcano(Double.NaN, Double.NaN, "", 0, Double.NaN);

        /** As the formula sees it. */
        public RiskScore.Volcano term() {
            return new RiskScore.Volcano(distance, reach, power);
        }
    }

    /** The volcanoes as the formula sees them. */
    public static List<RiskScore.Volcano> terms(List<Volcano> volcanoes) {
        List<RiskScore.Volcano> out = new java.util.ArrayList<>(volcanoes.size());
        for (Volcano v : volcanoes) out.add(v.term());
        return out;
    }

    /** The volcano the score names (its {@code Result.volcano()}), or {@link Volcano#NONE}. */
    public static Volcano named(List<Volcano> volcanoes, RiskScore.Result r) {
        return r.volcano() >= 0 && r.volcano() < volcanoes.size() ? volcanoes.get(r.volcano()) : Volcano.NONE;
    }

    // === The config ==========================================================

    /** The formula's constants, from the config. */
    public static RiskScore.Params params() {
        return new RiskScore.Params(GeyserConfig.RISK_WEIGHT_FAULT.get(), GeyserConfig.RISK_WEIGHT_VOLCANO.get(),
                GeyserConfig.RISK_WEIGHT_GROUND.get(), GeyserConfig.RISK_FAULT_TOP.get(),
                GeyserConfig.RISK_FAULT_OFFSET.get(), GeyserConfig.RISK_VOLCANO_TOP.get(),
                GeyserConfig.RISK_VOLCANO_OFFSET.get(), GeyserConfig.RISK_ASH_FLOOR.get(),
                GeyserConfig.RISK_SOIL_PEAK.get(), GeyserConfig.RISK_SOIL_WIDTH.get(),
                GeyserConfig.RISK_FOOTING_SCALE.get(), GeyserConfig.RISK_ISOLATOR_FAR.get(),
                GeyserConfig.RISK_ISOLATOR_NEAR.get(), GeyserConfig.RISK_ISOLATOR_NEAR_FAULT.get(),
                GeyserConfig.RISK_VOLCANO_MODE.get(), GeyserConfig.RISK_HEIGHT_SCALE.get(),
                GeyserConfig.RISK_TOPOGRAPHY_SCALE.get());
    }

    /** s for a kind of ground, from the config; NaN for none known. */
    public static double soil(RiskScore.Ground g) {
        if (g == null) return Double.NaN;
        return switch (g) {
            case ROCK -> GeyserConfig.RISK_SOIL_ROCK.get();
            case SOIL -> GeyserConfig.RISK_SOIL_SOIL.get();
            case WET_SOIL -> GeyserConfig.RISK_SOIL_WET_SOIL.get();
            case SAND -> GeyserConfig.RISK_SOIL_SAND.get();
            case SATURATED_SAND -> GeyserConfig.RISK_SOIL_SATURATED.get();
        };
    }

    /** s for a ground kind written by name; NaN where the name is none of them. */
    public static double soil(String name) {
        if (name == null || name.isEmpty()) return Double.NaN;
        try {
            return soil(RiskScore.Ground.valueOf(name.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Double.NaN;
        }
    }

    /** D for a building class by name (a {@code Structural.Fabric}), from the config's table; 1 where it is not there. */
    public static double durability(String fabric) {
        return RiskScore.durability(fabric, GeyserConfig.RISK_DURABILITY.get(), 1.0);
    }

    // === Measuring ===========================================================

    /**
     * The natural ground's top under a column, below whatever is built on it, or {@link Integer#MIN_VALUE} where its
     * chunk is not loaded or no ground is found.
     */
    public static int groundY(ServerLevel level, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return Integer.MIN_VALUE;
        LongSet placed = PlayerBuilt.inChunk(level, x >> 4, z >> 4);
        int[] g = QuakePlanner.naturalGround(chunk, x, z, placed, List.of(), new BlockPos.MutableBlockPos());
        return g == null ? Integer.MIN_VALUE : g[0];
    }

    /** The kind of ground under a column, below what is built on it; null where its chunk is not loaded. */
    public static RiskScore.Ground ground(ServerLevel level, int x, int z) {
        return ground(level, x, z, groundY(level, x, z));
    }

    /**
     * The kind of ground in a column read down from {@code top}, the natural ground's top block; null where the chunk
     * is not loaded or {@code top} is {@link Integer#MIN_VALUE}.
     */
    public static RiskScore.Ground ground(ServerLevel level, int x, int z, int top) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null || top == Integer.MIN_VALUE) return null;
        // A tenth of a second at most for working the water table out where nobody has asked yet.
        return Liquefaction.groundKind(level, chunk, new BlockPos.MutableBlockPos(), x, top, z, System.nanoTime() + 100_000_000L);
    }

    /**
     * The natural ground's top under a house's column, below the bottom of its footing: the lower of the natural ground
     * the quakes find ({@link #groundY}, which already passes over blocks known to be built) and the first block under
     * the footing, followed down from the house's lowest block {@code houseBase} through footing blocks
     * ({@code Structural.footing}: stone, brick, concrete, metal) that are built ({@code Collapse.built}), as far as
     * twice the footing depth the shaking counts. So a footing is never read as the ground, whatever the ground reading
     * would make of it. {@link Integer#MIN_VALUE} where the chunk is not loaded or no ground is found.
     */
    public static int belowFooting(ServerLevel level, int x, int z, int houseBase) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return Integer.MIN_VALUE;
        LongSet placed = PlayerBuilt.inChunk(level, x >> 4, z >> 4);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int[] g = QuakePlanner.naturalGround(chunk, x, z, placed, List.of(), m);
        int y = houseBase - 1;
        for (int n = 0; n < Structural.FOOTING_MOST * 2; n++, y--) {
            net.minecraft.world.level.block.state.BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!Structural.footing(s) || !Collapse.built(level, s, m, placed, List.of())) break;
        }
        // y: the first block under the footing (or under the house where there is none).
        boolean footed = y < houseBase - 1;
        if (g == null) return footed ? y : Integer.MIN_VALUE;
        return footed ? Math.min(g[0], y) : g[0];
    }

    /**
     * Blocks from a column to the nearest plate boundary as the ground shows it ({@code ShownBoundary}), the one a fixed
     * quake breaks along; a named mountain's own fault only on the mountain's own ground. Any thread.
     */
    public static double faultDistance(ServerLevel level, int x, int z) {
        return com.jeladastudios.ftsgeology.tectonics.ShownBoundary.at(level, x, z).distance();
    }

    /**
     * How far the largest eruption of a volcano reaches, blocks: the farthest of
     * <ul>
     *   <li>its bombs ({@link VolcanoEruption#bombReach}, by its magnitude, crater, the config's bomb reach and its
     *   eruption style's: a shield or fissure throws a quarter as far, a large stratovolcano or caldera twice);</li>
     *   <li>its pyroclastic flows, for the kinds that send them (a stratovolcano of magnitude
     *   {@link EruptionStyle#VULCANIAN_FROM} and up, a caldera): the run of the flow's energy line from the collapsing
     *   column over the summit down to the place's own ground ({@link PyroclasticFlow#energyLineRun}), so lower ground
     *   is reached further out;</li>
     *   <li>its lava, as far as an eruption's lava is gone over when it cools ({@code VolcanoCoreBlockEntity.lavaReach}).</li>
     * </ul>
     * Ash goes further than all of these; it is the floor of V, not the reach.
     */
    public static double reach(VolcanoType type, int magnitude, int craterR, int summitY, int groundY) {
        EruptionStyle style = EruptionStyle.of(type, magnitude, false);
        double bombs = VolcanoEruption.bombReach(magnitude, craterR, style.reach);
        double flows = style.flows && groundY != Integer.MIN_VALUE ? PyroclasticFlow.energyLineRun(summitY, magnitude, groundY) : 0.0;
        double lava = VolcanoCoreBlockEntity.lavaReach(magnitude);
        return RiskScore.largestReach(bombs, flows, lava);
    }

    /**
     * A volcano's power P for the formula: the reach of its largest eruption down to sea level over the config's
     * {@code volcanoPowerReach} (see the class notes); 1 where that is 0 or less.
     */
    public static double power(ServerLevel level, VolcanoType type, int magnitude, int craterR, int summitY) {
        double scale = GeyserConfig.RISK_VOLCANO_POWER_REACH.get();
        if (!(scale > 0)) return 1.0;
        return reach(type, magnitude, craterR, summitY, level.getSeaLevel()) / scale;
    }

    /** Every volcano known round a place (see the class notes), nearest first; empty where none is known. */
    public static List<Volcano> volcanoes(ServerLevel level, int x, int z, int groundY) {
        List<Volcano> out = new java.util.ArrayList<>();
        List<BlockPos> cores = new java.util.ArrayList<>();
        int chunks = CORE_SEARCH >> 4;
        int cx0 = x >> 4, cz0 = z >> 4;
        long most = (long) CORE_SEARCH * CORE_SEARCH;
        for (int cx = cx0 - chunks; cx <= cx0 + chunks; cx++) {
            for (int cz = cz0 - chunks; cz <= cz0 + chunks; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof VolcanoCoreBlockEntity core) || core.isRemoved() || core.isFieldPending()) continue;
                    BlockPos p = core.getBlockPos();
                    long dx = p.getX() - x, dz = p.getZ() - z;
                    if (dx * dx + dz * dz > most) continue;
                    double d = Math.sqrt((double) (dx * dx + dz * dz));
                    VolcanoType type = core.volcanoKind();
                    // The vent sits just over the core.
                    double r = reach(type == null ? VolcanoType.STRATOVOLCANO : type, core.magnitude(), core.craterRadius(),
                            p.getY() + 1, groundY);
                    String kind = core.kindKey();
                    double pw = power(level, type == null ? VolcanoType.STRATOVOLCANO : type, core.magnitude(),
                            core.craterRadius(), p.getY() + 1);
                    out.add(new Volcano(d, r, kind == null ? "" : kind, core.magnitude(), pw));
                    cores.add(p);
                }
            }
        }
        // The large ones of the plan, unless one of the cores found is their own.
        for (VolcanoField.Site site : VolcanoField.largeAround(level, x, z)) {
            boolean loaded = false;
            for (BlockPos c : cores) {
                if (Math.hypot(c.getX() - site.x(), c.getZ() - site.z()) <= SAME_VOLCANO) loaded = true;
            }
            if (loaded) continue;
            double d = Math.hypot(x - site.x(), z - site.z());
            double r = reach(site.type(), site.magnitude(), LARGE_CRATER, site.summitY(), groundY);
            out.add(new Volcano(d, r, site.kindKey(), site.magnitude(),
                    power(level, site.type(), site.magnitude(), LARGE_CRATER, site.summitY())));
        }
        out.sort(java.util.Comparator.comparingDouble(Volcano::distance));
        return out;
    }

    // === The score ===========================================================

    /**
     * The inputs for a house, from what was read at its snapshot: its distance to the plate boundary, the volcanoes, its
     * ground, its main material, its footing, its isolators, its height and the lie of the land at it. Null for a snapshot
     * taken before the risk was read.
     */
    public static RiskScore.Inputs inputs(ExperimentHouses.Profile p) {
        if (p == null || p.soilClass() == null) return null;
        return new RiskScore.Inputs(p.plateDistance(), terms(p.volcanoes()), soil(p.soilClass()),
                durability(p.material()), p.footing(), p.isolatorShare() >= GeyserConfig.RISK_ISOLATOR_SHARE.get(),
                p.height(), p.relief());
    }

    /**
     * The inputs for a bare place, with no building on it: no footing, no isolators, and D = 1 (the weakest building),
     * so the score is the ground's own. Its chunk must be loaded for s; with it not loaded s is unknown and L counts 0.
     */
    public static RiskScore.Inputs inputs(ServerLevel level, int x, int z) {
        return place(level, x, z).inputs();
    }

    /** A bare place as read for the risk score: its inputs, and the volcanoes and the kind of ground they came from. */
    public record Place(RiskScore.Inputs inputs, List<Volcano> volcanoes, RiskScore.Ground ground) {}

    /** A bare place read for the risk score (see {@link #inputs(ServerLevel, int, int)}). Server thread. */
    public static Place place(ServerLevel level, int x, int z) {
        int g = groundY(level, x, z);
        List<Volcano> v = volcanoes(level, x, z, g);
        RiskScore.Ground ground = ground(level, x, z);
        RiskScore.Inputs in = new RiskScore.Inputs(faultDistance(level, x, z), terms(v),
                ground == null ? Double.NaN : soil(ground), 1.0, 0.0, false, 0.0, SiteResponse.relief(level, x, z));
        return new Place(in, v, ground);
    }

    // === What would lower it =================================================

    /** Building classes nobody builds a house of, left out of the advice on a stronger material. */
    private static final List<String> NOT_BUILT_OF = List.of("LOOSE", "FRAIL");

    /** The next stronger building class than D in the config's table, for the advice; null where there is none. */
    public static String strongerClass(double durability) {
        return com.jeladastudios.ftsgeology.quake.risk.RiskAdvice.strongerClass(durability,
                GeyserConfig.RISK_DURABILITY.get(), NOT_BUILT_OF);
    }

    /** The kind of ground with the lowest L, where it is lower than with s now, for the advice; null where none is. */
    public static RiskScore.Ground firmerGround(double soilNow) {
        RiskScore.Ground[] kinds = RiskScore.Ground.values();
        double[] s = new double[kinds.length];
        for (int i = 0; i < kinds.length; i++) s[i] = soil(kinds[i]);
        int best = com.jeladastudios.ftsgeology.quake.risk.RiskAdvice.firmerGround(soilNow, s, params());
        return best < 0 ? null : kinds[best];
    }

    /**
     * What the advice may change to, for these inputs: a footing as deep as the game's shaking counts
     * ({@code Structural.FOOTING_MOST}), the next stronger class, the firmest ground. Footing, material and isolators
     * only where there is a building.
     */
    public static com.jeladastudios.ftsgeology.quake.risk.RiskAdvice.Choices choices(RiskScore.Inputs in, boolean building) {
        String stronger = building ? strongerClass(in.durability()) : null;
        RiskScore.Ground firmer = firmerGround(in.soil());
        return new com.jeladastudios.ftsgeology.quake.risk.RiskAdvice.Choices(building, Structural.FOOTING_MOST,
                stronger == null ? Double.NaN : durability(stronger), firmer == null ? Double.NaN : soil(firmer));
    }

    /** The score for these inputs with the config's constants. */
    public static RiskScore.Result score(RiskScore.Inputs in) {
        return RiskScore.score(in, params());
    }
}
