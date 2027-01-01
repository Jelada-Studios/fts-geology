// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

import com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.SpringSourceBlockEntity;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.GeyserClass;
import com.jeladastudios.ftsgeology.heating.SpringHeat;
import com.jeladastudios.ftsgeology.hydrology.WaterTable;
import com.jeladastudios.ftsgeology.instrument.RockTypes;
import com.jeladastudios.ftsgeology.quake.Liquefaction;
import com.jeladastudios.ftsgeology.quake.RiskReader;
import com.jeladastudios.ftsgeology.quake.risk.RiskScore;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.ShownBoundary;
import com.jeladastudios.ftsgeology.weather.RainClimate;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.netty.buffer.Unpooled;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The live panel's geyser and ground tabs ({@link LivePanel#GEYSER}, {@link LivePanel#GROUND}): the numbers behind the
 * nearest geyser or hot spring and the ground under the player, read only while a player has the tab open.
 *
 * <p><b>The geyser tab</b> reads the nearest cored geyser among the loaded cores within {@link #SEARCH} blocks
 * ({@link GeyserCoreBlockEntity#nearest}), or the nearest flowing hot spring if that is nearer ({@link SpringHeat}'s
 * record of the springs that report themselves flowing). A core gives its pressure model as it stands: its phase, its
 * temperature, the water and latent steam in its chamber, the pressure {@code P = T (V + S/1600) / room} against its
 * thresholds, its set boiling point beside the hydrostatic boiling curve at its chamber's depth ({@link GeoMath}), the
 * time to its next eruption as far as its model knows it, and the time between its last two eruptions. A spring has no
 * pressure model: its age, the depth of its conduit, the ground's warmth down there by the geothermal gradient and
 * whether water would boil at that depth, its flow and what it lays. The small block geysers play on each client's own
 * clock and the server knows nothing of them: the client shows the nearest one itself where it is nearer than these.</p>
 *
 * <p><b>The ground tab</b> reads the column the player stands on: the first runs of block down from the natural ground
 * (what {@code /geology column} lists, at most {@link #LAYERS} runs and {@link #COLUMN_DEPTH} blocks), the risk formula's
 * kind of ground and its s, the water table ({@link WaterTable}) and its parts, liquefaction's inputs and answer
 * ({@link Liquefaction#condition}), the generator's climate there ({@link ColumnClimate}, {@link RainClimate}) and the
 * plate and its boundary ({@link ShownBoundary#plates}).</p>
 *
 * <p>What it costs: the geyser tab a look through the loaded cores' positions, once a second; the ground tab a few dozen
 * blocks of one loaded column, a water table reading and the climate's, only when the player has moved to another
 * column or ten seconds have passed ({@link LivePanel}). Nothing is loaded. Server thread.</p>
 */
public final class GeoPanel {

    private GeoPanel() {}

    /** How far across the nearest geyser or spring is looked for, blocks: the farthest a large geyser is seen from. */
    public static final int SEARCH = 256;
    /** The most runs of block the ground tab lists, and how far down it looks, blocks. */
    static final int LAYERS = 6, COLUMN_DEPTH = 96;

    // === The geyser tab ======================================================

    /** The geyser tab's numbers for a player standing at {@code x, y, z}. */
    static CompoundTag geyser(ServerLevel level, int x, int z) {
        CompoundTag t = new CompoundTag();
        t.putInt("PX", x);
        t.putInt("PZ", z);
        GeyserCoreBlockEntity core = GeyserCoreBlockEntity.nearest(level, x, z, SEARCH);
        SpringHeat.Spring spring = SpringHeat.nearest(level, x, z, SEARCH);
        double dCore = core == null ? Double.MAX_VALUE
                : Math.hypot(core.getBlockPos().getX() - x, core.getBlockPos().getZ() - z);
        double dSpring = spring == null ? Double.MAX_VALUE : Math.hypot(spring.x() - x, spring.z() - z);
        t.putInt("Search", SEARCH);
        if (core == null && spring == null) {
            t.putString("Kind", "NONE");
            return t;
        }
        double mpb = DepthScale.readingMetresPerBlock();
        t.putDouble("Mpb", mpb);
        if (core != null && dCore <= dSpring) core(t, level, core, dCore, mpb);
        else spring(t, level, spring, dSpring, mpb);
        return t;
    }

    private static void core(CompoundTag t, ServerLevel level, GeyserCoreBlockEntity core, double d, double mpb) {
        BlockPos p = core.getBlockPos();
        t.putString("Kind", "CORE");
        t.putInt("X", p.getX());
        t.putInt("Y", p.getY());
        t.putInt("Z", p.getZ());
        t.putDouble("Dist", d);
        t.putInt("M", core.getMagnitude());
        t.putInt("Cls", GeyserClass.of(core.getMagnitude()));
        String phase = core.getPhase().name();
        t.putString("Phase", phase);
        t.putBoolean("Dead", core.turbineDead());
        t.putBoolean("Silent", core.isDrawnSilent());
        t.putBoolean("Natural", core.isNaturalCycle());
        double temp = core.getTemperatureC(), water = core.getWaterVolume(), room = core.getRoomVolume();
        double steam = core.getLatentSteam(), pressure = core.getPressure();
        int ratio = GeyserConfig.STEAM_EXPANSION_RATIO.get();
        double erupt = GeyserConfig.PRESSURE_ERUPTION_THRESHOLD.get(), safe = GeyserConfig.PRESSURE_SAFE_THRESHOLD.get();
        double boil = GeyserConfig.BOILING_POINT_C.get();
        t.putDouble("T", temp);
        t.putDouble("Vw", water);
        t.putDouble("Room", room);
        t.putDouble("S", steam);
        t.putInt("Ratio", ratio);
        t.putDouble("P", pressure);
        t.putDouble("Erupt", erupt);
        t.putDouble("Safe", safe);
        t.putDouble("Boil", boil);
        t.putDouble("MaxT", GeyserConfig.MAX_TEMPERATURE_C.get());
        // The chamber's depth under the mouth, and the boiling point the water there would have.
        int mouth = core.getVentMouthYRaw();
        if (mouth == Integer.MIN_VALUE) mouth = core.getVentTopY();
        if (mouth != Integer.MIN_VALUE && mouth > p.getY()) {
            int depth = mouth - p.getY();
            double metres = depth * mpb;
            t.putInt("Mouth", mouth);
            t.putInt("DepthB", depth);
            t.putDouble("DepthM", metres);
            t.putDouble("Kpa", GeoMath.hydrostaticKpa(metres));
            t.putDouble("BoilDepth", GeoMath.boilingAtDepthC(metres));
            t.putBoolean("Super", GeoMath.supercritical(GeoMath.hydrostaticKpa(metres)));
        }
        int cooldown = core.getCooldownSeconds(), preplay = core.getPreplaySeconds(), warned = core.getWarningSeconds();
        t.putInt("Cooldown", cooldown);
        t.putInt("Preplay", preplay);
        t.putInt("Warned", warned);
        t.putDouble("Next", GeoMath.nextEruptionSeconds(phase, cooldown, preplay, warned, pressure, erupt));
        if (core.getPhase() == GeyserCoreBlockEntity.Phase.ERUPTING) {
            t.putDouble("WaterLeft", Math.max(0, core.getEruptionTargetTicks() - core.getSpoutTicks()) / 20.0);
        }
        t.putInt("Count", core.getEruptionCount());
        long last = core.getLastEruptionAt(), now = level.getGameTime();
        t.putDouble("Since", last == Long.MIN_VALUE || now < last ? Double.NaN : (now - last) / 20.0);
        t.putDouble("LastInt", core.getLastInterval() > 0 ? core.getLastInterval() / 20.0 : Double.NaN);
        t.putDouble("Factor", core.getIntervalFactor());
    }

    private static void spring(CompoundTag t, ServerLevel level, SpringHeat.Spring s, double d, double mpb) {
        BlockPos source = BlockPos.of(s.key());
        t.putString("Kind", "SPRING");
        t.putInt("X", s.x());
        t.putInt("Z", s.z());
        t.putDouble("Dist", d);
        t.putInt("Stage", s.stage());
        t.putInt("MaxStage", s.maxStage());
        t.putInt("Radius", s.radius());
        t.putInt("WaterY", s.waterY());
        int depth = Math.max(0, s.waterY() - source.getY());
        double metres = depth * mpb;
        t.putInt("DepthB", depth);
        t.putDouble("DepthM", metres);
        GeothermalSuitability.Suitability fit = GeothermalSuitability.at(level, s.x(), s.z());
        double hot = Math.max(fit.volcano(), Math.max(fit.geyser(), fit.hotSpring()));
        double unrest = com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.near(level, new BlockPos(s.x(), s.waterY(), s.z()));
        int gradient = GeoMath.gradient(hot, unrest);
        double rock = GeoMath.rockC(gradient, metres);
        double boilDepth = GeoMath.boilingAtDepthC(metres);
        t.putDouble("Hot", hot);
        t.putDouble("Felt", GeoMath.felt(hot));
        t.putDouble("Unrest", unrest);
        t.putInt("Gradient", gradient);
        t.putDouble("RockT", rock);
        t.putDouble("Kpa", GeoMath.hydrostaticKpa(metres));
        t.putDouble("BoilDepth", boilDepth);
        boolean supercritical = GeoMath.supercritical(GeoMath.hydrostaticKpa(metres));
        t.putBoolean("Super", supercritical);
        t.putBoolean("Boils", !supercritical && rock >= boilDepth);
        t.putDouble("Flow", com.jeladastudios.ftsgeology.hydrology.SoilWater.springFlow(level, s.x(), s.z()));
        if (com.jeladastudios.ftsgeology.util.Loaded.block(level, source) && level.getBlockEntity(source) instanceof SpringSourceBlockEntity be) {
            t.putBoolean("Travertine", be.laysTravertine());
            t.putInt("Carb", be.carbonateSeen());
            t.putInt("Volc", be.volcanicSeen());
        }
    }

    // === The ground tab ======================================================

    /** The ground tab's numbers for the column at {@code x, z}; {@code Unloaded} where its chunk is not loaded. */
    static CompoundTag ground(ServerLevel level, int x, int z) {
        CompoundTag t = new CompoundTag();
        t.putInt("X", x);
        t.putInt("Z", z);
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) {
            t.putBoolean("Unloaded", true);
            return t;
        }
        int top = RiskReader.groundY(level, x, z);
        if (top == Integer.MIN_VALUE) top = TerrainProbe.groundY(level, x, z);
        if (top == Integer.MIN_VALUE) {
            t.putBoolean("Unloaded", true);
            return t;
        }
        double mpb = DepthScale.readingMetresPerBlock();
        t.putInt("Top", top);
        t.putDouble("Mpb", mpb);
        layers(t, level, chunk, x, top, z);

        // The risk formula's ground and its s, with the config's five values it picks from.
        RiskScore.Ground g = RiskReader.ground(level, x, z, top);
        t.putString("Ground", g == null ? "" : RiskScore.name(g));
        t.putDouble("Soil", RiskReader.soil(g));
        t.putDouble("SRock", RiskReader.soil(RiskScore.Ground.ROCK));
        t.putDouble("SSoil", RiskReader.soil(RiskScore.Ground.SOIL));
        t.putDouble("SWet", RiskReader.soil(RiskScore.Ground.WET_SOIL));
        t.putDouble("SSand", RiskReader.soil(RiskScore.Ground.SAND));
        t.putDouble("SSat", RiskReader.soil(RiskScore.Ground.SATURATED_SAND));

        // The water table, as /geology column gives it.
        WaterTable.Sample w = WaterTable.sample(level, x, z);
        t.putInt("TableY", w.tableY());
        t.putInt("Head", w.head());
        t.putInt("TableDepth", Math.max(0, top - w.tableY()));
        t.putBoolean("SpringLine", w.head() >= top && top > level.getSeaLevel());
        t.putInt("Base", w.base());
        t.putInt("Regional", w.regional());
        t.putInt("Unsat", w.unsaturated());
        t.putDouble("Subdual", GeyserConfig.WATER_TABLE_SUBDUAL.get());

        // Liquefaction's inputs and answer.
        Liquefaction.Condition c = Liquefaction.condition(level, x, top, z);
        if (c != null) {
            t.putInt("Loose", c.loose());
            t.putBoolean("Sandy", c.sandy());
            t.putBoolean("RockTop", c.rockTop());
            t.putBoolean("Beside", c.waterBeside());
            t.putBoolean("Wetland", c.wetland());
            if (c.tableDepth() != Integer.MIN_VALUE) t.putInt("LiqTable", c.tableDepth());
            t.putBoolean("Liquefies", c.liquefies());
        }

        // The generator's climate here.
        ColumnClimate.At climate = ColumnClimate.at(level, x, z);
        int sea = level.getSeaLevel();
        t.putDouble("TParam", climate.temperature());
        t.putDouble("HParam", climate.humidity());
        t.putDouble("TSea", climate.yearAtSea());
        t.putDouble("TYear", climate.yearAt(top, sea));
        t.putDouble("Height", Math.max(0, top - sea) * ColumnClimate.metres());
        RainClimate.Here rain = RainClimate.at(level, x, z);
        t.putDouble("Rain", rain.mm());
        t.putString("Regime", rain.regime().name());
        t.putDouble("Coast", rain.coast());
        t.putDouble("Lift", rain.lift());
        t.putDouble("Shadow", rain.shadow());

        // The plate and its nearest boundary.
        PlateSample s = ShownBoundary.plates(level, x, z);
        t.putString("Plate", s.plateKind().name());
        t.putString("Neighbour", s.neighbourKind().name());
        t.putString("Fault", s.faultType().name());
        t.putString("Boundary", s.boundaryType().name());
        t.putDouble("FaultDist", s.faultDistance());
        t.putDouble("Stress", s.stress());
        t.putDouble("Speed", s.plateSpeed() * PlateSample.CM_PER_YEAR);
        t.putDouble("Conv", s.convergence());
        t.putDouble("Shear", s.shear());
        return t;
    }

    /** The first {@link #LAYERS} runs of block down the column from {@code top}, within {@link #COLUMN_DEPTH} blocks. */
    private static void layers(CompoundTag t, ServerLevel level, LevelChunk chunk, int x, int top, int z) {
        ListTag list = new ListTag();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int floor = Math.max(level.getMinBuildHeight(), top - COLUMN_DEPTH + 1);
        String run = null;
        int runTop = top;
        String runClass = null;
        for (int y = top; y >= floor && list.size() < LAYERS; y--) {
            BlockState st = chunk.getBlockState(m.set(x, y, z));
            String id = BuiltInRegistries.BLOCK.getKey(st.getBlock()).toString();
            if (run != null && run.equals(id)) continue;
            if (run != null) list.add(layer(run, runClass, runTop, y + 1));
            run = id;
            runClass = RockTypes.classify(st).nameKey();
            runTop = y;
        }
        // The last run, cut at the floor of the look, unless the list was already full.
        if (run != null && list.size() < LAYERS) {
            int bottom = floor;
            list.add(layer(run, runClass, runTop, bottom));
            t.putBoolean("Cut", true);
        }
        t.put("Layers", list);
    }

    private static CompoundTag layer(String id, String cls, int top, int bottom) {
        CompoundTag l = new CompoundTag();
        l.putString("Id", id);
        l.putString("Cls", cls);
        l.putInt("Top", top);
        l.putInt("Bot", bottom);
        return l;
    }

    // === A check without a client ============================================

    /**
     * {@code /geology panel geyser|ground}: what the tab would send from where the command is run, with its size on the
     * wire and the time it took to read; for tests on a server with nobody on it.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("panel")
                .then(Commands.literal("geyser").executes(ctx -> dump(ctx.getSource(), true)))
                .then(Commands.literal("ground").executes(ctx -> dump(ctx.getSource(), false)));
    }

    private static int dump(CommandSourceStack source, boolean geyser) {
        BlockPos at = BlockPos.containing(source.getPosition());
        long t0 = System.nanoTime();
        CompoundTag tag = geyser ? geyser(source.getLevel(), at.getX(), at.getZ())
                : ground(source.getLevel(), at.getX(), at.getZ());
        double ms = (System.nanoTime() - t0) / 1.0e6;
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeByte(geyser ? LivePanel.GEYSER : LivePanel.GROUND);
        buf.writeNbt(tag);
        int bytes = buf.readableBytes();
        buf.release();
        String text = tag + " | " + bytes + " bytes, " + PanelFormat.fixed(ms, 3) + " ms";
        source.sendSuccess(() -> Component.literal(text), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("panel {}: {}", geyser ? "geyser" : "ground", text);
        return 1;
    }
}
