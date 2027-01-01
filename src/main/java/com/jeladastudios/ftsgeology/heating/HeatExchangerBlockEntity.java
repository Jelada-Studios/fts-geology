// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import com.jeladastudios.ftsgeology.blockentity.GeothermalTurbineBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.TurbineOutput;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.quake.QuakeQuiet;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.util.Stagger;
import com.jeladastudios.ftsgeology.util.Thaw;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The working part of a heat exchanger (round 277), and the only part of a heating network that ticks.
 *
 * <h2>Its source</h2>
 * Every five seconds ({@link #SURVEY_EVERY}) it reads what it stands on, the first that fits:
 * <ol>
 *   <li><b>A well.</b> A string of well casing under it, read down to its foot and round the foot exactly as a
 *       geothermal turbine reads it ({@link GeothermalTurbineBlockEntity#readFoot}). Exchangers and turbines on wells
 *       within eight blocks of each other share one reservoir, the turbine's own rule.</li>
 *   <li><b>A geyser's vent.</b> Set where a turbine would cap the geyser ({@link GeyserCoreBlockEntity#under}), it caps
 *       it the same way, even while the geyser is cold, and takes its heat by the geyser's size and steam. Exchangers
 *       and turbines making anything within eight blocks of it share it, the turbine's own rule.</li>
 *   <li><b>What it touches</b>, on its six faces: a hot spring's warm bed or its line's own block, or the pool's water
 *       under its water line (so set in the pool's floor, beside the bed, it takes nothing off the pool's surface); a
 *       steam vent or a mud pot the world made (one a player carried there and set down gives nothing). The best of
 *       them counts. Exchangers on one spring or one vent share it, however far apart they stand round it.</li>
 * </ol>
 * The spring is known through {@link SpringHeat}, which the spring writes while it flows: a spring dormant, drawn dry,
 * boiled off or unloaded gives nothing. {@link HeatOutput} turns all of it into radiators' heat, smoothed over a few
 * surveys.
 *
 * <h2>Its network</h2>
 * It walks its copper pipe ({@link HeatNetwork#walk}) on its first survey after loading, when a pipe or radiator near
 * it changed (at most every ten ticks), every survey while part of the pipe runs into ground still loading, and once a
 * minute besides. The radiators are served nearest first ({@link HeatOutput#serve}); each one kept hot is written in
 * the {@link RadiatorIndex} and lit. A radiator another exchanger with a lower position keeps hot is left to it and
 * costs nothing. A radiator whose block cannot be read without waiting for a chunk is skipped; it is written with no
 * neighbour or shape update, since only its look changes.
 *
 * <h2>The thaw</h2>
 * Round each radiator it keeps hot, a dozen cells of the box from a block under it to three over, three across (four
 * with heat to spare) are looked at each survey for snow and ice ({@link Thaw#sample}), only in ground that ticks and is
 * not shaking. What lies there melts in a couple of minutes, the snow of a volcanic winter with it, and the snow mixin
 * keeps new snow and ice off the same box ({@link RadiatorIndex#stopsSnow}).
 *
 * <h2>The crops</h2>
 * With Serene Seasons, the crops round the radiators it keeps hot are given, each survey, the random ticks the season
 * holds back from them ({@link HeatedCrops#tend}), so a heated room is a greenhouse. A volcanic winter's slow-down
 * leaves them alone by itself: it asks the {@link RadiatorIndex} ({@code WinterGreenhouse.warms}).
 */
public class HeatExchangerBlockEntity extends BlockEntity {

    /** Ticks between two readings of the source. */
    public static final int SURVEY_EVERY = 100;
    /** The least ticks between two walks of the pipe when something keeps changing. */
    private static final int WALK_GAP = 10;
    /** Ticks after which the pipe is walked again with nothing having changed: the safety net. */
    private static final int WALK_ANYWAY = 1200;
    /** How far under a radiator and over it the thaw looks: matches {@link RadiatorIndex#SNOW_BELOW}/{@code ABOVE}. */
    private static final int THAW_DOWN = -RadiatorIndex.SNOW_ABOVE, THAW_UP = RadiatorIndex.SNOW_BELOW;

    /** What it found to draw on at its last survey. */
    enum Source { OFF, NONE, SPRING, GEYSER, GEYSER_COLD, WELL, WELL_COLD, VENT, MUD }

    private HeatNetwork.Walk walk;
    private long lastWalk = Long.MIN_VALUE / 2;
    private boolean wantWalk;
    private int nextSurvey = 1;
    /** Whether it has surveyed since it was loaded: the second survey waits a gap of its own ({@link Stagger}). */
    private boolean surveyed;
    private boolean counted;

    private Source source = Source.NONE;
    /** What the source gives before sharing, how many share it, and the smoothed supply (-1 before the first survey). */
    private double warmth;
    private int sharing = 1;
    private double supply = -1;
    /** For the report: the spring's stage, the geyser's magnitude and steam, the well's depth and heat. */
    private int springStage, springMax, geyserMagnitude, wellDepth;
    private double geyserSteam, wellHeat;

    /** The radiators it keeps hot now, packed. */
    private final LongOpenHashSet hot = new LongOpenHashSet();
    /** For the report: radiators on the network, hot, kept by another exchanger, and skipped in ground still loading. */
    private int radiators, hotCount, others, skipped;
    private boolean ample;

    public HeatExchangerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.HEAT_EXCHANGER.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, HeatExchangerBlockEntity be) {
        if (!(level instanceof ServerLevel server)) return;
        if (!be.counted) {
            HeatNetwork.loaded(server, pos.asLong());
            be.counted = true;
        }
        long now = server.getGameTime();
        if ((now + (pos.asLong() & 7L)) % WALK_GAP == 0 && HeatNetwork.takeDirty(server, pos.asLong())) be.wantWalk = true;
        if (--be.nextSurvey <= 0) {
            // Exchangers loaded on one tick survey together once, then each at its own tick of the five seconds.
            be.nextSurvey = be.surveyed ? SURVEY_EVERY : Stagger.gap(pos.asLong(), SURVEY_EVERY);
            be.surveyed = true;
            be.survey(server, state);
        } else if (be.wantWalk && now - be.lastWalk >= WALK_GAP) {
            // A pipe or radiator changed: walk and serve again now, not at the next survey, so a broken pipe's far
            // radiators go cold within half a second. The source is not read again: that waits for the survey.
            be.walk(server);
            be.serve(server);
        }
    }

    private void survey(ServerLevel level, BlockState state) {
        long now = level.getGameTime();
        if (walk == null || wantWalk || walk.blockedChunks().length > 0 || now - lastWalk >= WALK_ANYWAY) walk(level);
        readSource(level);
        int hadHot = hotCount;
        double had = supply;
        supply = HeatOutput.smooth(supply, HeatOutput.shared(warmth, sharing));
        serve(level);
        thaw(level);
        HeatNetwork.READS.addAndGet(HeatedCrops.tend(level, hot, level.random));
        boolean lit = supply > 0;
        if (state.getValue(HeatExchangerBlock.LIT) != lit && Loaded.around(level, worldPosition)) {
            level.setBlock(worldPosition, state.setValue(HeatExchangerBlock.LIT, lit), RadiatorBlock.FLAGS);
        }
        // Saved only for /data get block: the chunk is marked for saving only when what it would show has changed.
        if (hadHot != hotCount || Math.abs(had - supply) > 0.05) setChanged();
    }

    // === The pipe ===========================================================

    private void walk(ServerLevel level) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int[] reads = {0};
        HeatNetwork.Cells cells = (x, y, z) -> {
            m.set(x, y, z);
            if (!Loaded.at(level, m)) return HeatNetwork.UNLOADED;
            reads[0]++;
            BlockState s = level.getBlockState(m);
            if (s.is(ModBlocks.HEAT_PIPE.get())) return HeatNetwork.PIPE;
            if (s.is(ModBlocks.RADIATOR.get())) return HeatNetwork.radiator(s.getValue(RadiatorBlock.FACING).get3DDataValue());
            if (s.is(ModBlocks.HEAT_EXCHANGER.get())) return HeatNetwork.EXCHANGER;
            return HeatNetwork.NONE;
        };
        walk = HeatNetwork.walk(cells, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(),
                GeyserConfig.HEATING_MAX_PIPE.get());
        lastWalk = level.getGameTime();
        wantWalk = false;
        HeatNetwork.watch(level, worldPosition.asLong(), walk.chunks(), walk.blockedChunks());
        HeatNetwork.WALKS.incrementAndGet();
        HeatNetwork.READS.addAndGet(reads[0]);
    }

    // === The source =========================================================

    private void readSource(ServerLevel level) {
        springStage = springMax = geyserMagnitude = wellDepth = 0;
        geyserSteam = wellHeat = 0;
        warmth = 0;
        sharing = 1;
        int reads = 0;
        if (!GeyserConfig.HEATING_ENABLED.get()) {
            source = Source.OFF;
            leaveSources(level);
            return;
        }
        double per = GeyserConfig.HEATING_PER_SOURCE.get();

        // A well: casing down from under it, as a turbine's.
        BlockPos.MutableBlockPos at = worldPosition.mutable();
        int depth = 0, most = GeyserConfig.TURBINE_WELL_DEPTH.get();
        while (depth < most) {
            at.move(Direction.DOWN);
            reads++;
            if (!Loaded.at(level, at) || !level.getBlockState(at).is(ModBlocks.WELL_CASING.get())) break;
            depth++;
        }
        if (depth > 0) {
            GeothermalTurbineBlockEntity.Foot foot = GeothermalTurbineBlockEntity.readFoot(level,
                    worldPosition.getX(), worldPosition.getY() - depth - 1, worldPosition.getZ());
            reads += 125;
            wellDepth = depth;
            wellHeat = foot.heat();
            if (foot.reservoir() && foot.heat() > 0) {
                warmth = HeatOutput.wellWarmth(foot.heat(), GeothermalTurbineBlockEntity.HEAT_FULL, foot.springShare(),
                        region(level), per);
            }
            source = warmth > 0 ? Source.WELL : Source.WELL_COLD;
            HeatSources.leave(level, worldPosition.asLong());
            GeothermalTurbineBlockEntity.drawing(level, worldPosition, false);
            GeothermalTurbineBlockEntity.making(level, worldPosition, warmth > 0);
            if (warmth > 0) sharing = GeothermalTurbineBlockEntity.neighbours(level, worldPosition);
            HeatNetwork.READS.addAndGet(reads);
            return;
        }

        // A geyser's vent: capped while it stands there, hot or not.
        GeyserCoreBlockEntity core = GeyserCoreBlockEntity.under(level, worldPosition);
        if (core != null) {
            HeatSources.leave(level, worldPosition.asLong());
            GeothermalTurbineBlockEntity.drawing(level, worldPosition, true);
            geyserMagnitude = core.getMagnitude();
            double factor = core.isEmergent() ? 1.0 : TurbineOutput.sizeFactor(geyserMagnitude,
                    GeyserCoreBlockEntity.MIN_MAGNITUDE, GeyserCoreBlockEntity.MAX_MAGNITUDE,
                    GeyserConfig.TURBINE_GEYSER_FACTOR.get());
            geyserSteam = core.turbineSteamShare();
            warmth = HeatOutput.geyserWarmth(factor, geyserSteam, core.getTemperatureC(),
                    GeyserConfig.BOILING_POINT_C.get(), core.turbineDead(), per);
            source = warmth > 0 ? Source.GEYSER : Source.GEYSER_COLD;
            GeothermalTurbineBlockEntity.making(level, worldPosition, warmth > 0);
            // Shared the turbine's way, by those making anything within eight blocks, so a turbine and an exchanger
            // count each other alike whichever of them caps the geyser.
            if (warmth > 0) sharing = GeothermalTurbineBlockEntity.neighbours(level, worldPosition);
            HeatNetwork.READS.addAndGet(reads);
            return;
        }
        GeothermalTurbineBlockEntity.forget(level, worldPosition);

        // What it touches: the best of its six faces.
        source = Source.NONE;
        long key = HeatSources.NONE;
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            n.setWithOffset(worldPosition, d);
            if (!Loaded.at(level, n)) continue;
            BlockState s = level.getBlockState(n);
            reads++;
            double w = 0;
            Source kind = Source.NONE;
            long k = HeatSources.NONE;
            SpringHeat.Spring spring = null;
            if (s.is(ModBlocks.STEAM_VENT.get()) || s.is(ModBlocks.MUD_POT.get())) {
                // One the world made: a vent carried home and set down is not a way up from anything.
                if (PlayerBuilt.contains(level, n)) continue;
                // No ground factor: the world sets vents and mud pots only on geothermal ground, and one carried
                // away does not count (above). With the factor a vent in Yellowstone's own basin (0.38 there) kept
                // not even one radiator hot.
                boolean vent = s.is(ModBlocks.STEAM_VENT.get());
                w = HeatOutput.contactWarmth(vent ? HeatOutput.VENT : HeatOutput.MUD, 1.0, per);
                kind = vent ? Source.VENT : Source.MUD;
                k = n.asLong();
            } else if (s.is(ModBlocks.SPRING_SOURCE.get())) {
                spring = SpringHeat.source(level, n);
            } else if (s.is(ModBlocks.HOT_SPRING.get())) {
                spring = SpringHeat.covering(level, n);
            } else if (s.getFluidState().is(FluidTags.WATER)) {
                spring = SpringHeat.covering(level, n);
                // Only the pool's water under its line: its surface cells are what keeps the pool whole.
                if (spring != null && n.getY() >= spring.waterY()) spring = null;
            }
            if (spring != null) {
                w = HeatOutput.springWarmth(spring.stage(), spring.maxStage(), per);
                kind = Source.SPRING;
                k = spring.key();
            }
            if (w > warmth) {
                warmth = w;
                source = kind;
                key = k;
                if (spring != null) {
                    springStage = spring.stage();
                    springMax = spring.maxStage();
                }
            }
        }
        sharing = HeatSources.draw(level, worldPosition.asLong(), warmth > 0 ? key : HeatSources.NONE, level.getGameTime());
        HeatNetwork.READS.addAndGet(reads);
    }

    /** How good geothermal ground the place is, as a turbine counts it: a third of a source off it, all of it on it. */
    private double region(ServerLevel level) {
        var fit = GeothermalSuitability.at(level, worldPosition.getX(), worldPosition.getZ());
        return 0.35 + 0.65 * Math.max(fit.hotSpring(), fit.geyser());
    }

    private void leaveSources(ServerLevel level) {
        HeatSources.leave(level, worldPosition.asLong());
        GeothermalTurbineBlockEntity.forget(level, worldPosition);
    }

    // === The radiators ======================================================

    /** Serves the radiators on the walked network from the smoothed supply, and writes what changed. */
    private void serve(ServerLevel level) {
        long me = worldPosition.asLong(), now = level.getGameTime();
        HeatNetwork.Walk w = walk == null ? HeatNetwork.Walk.EMPTY : walk;
        int count = w.radiators().length;
        BlockPos[] at = new BlockPos[count];
        BlockState[] states = new BlockState[count];
        int[] dist = new int[count];
        boolean[] was = new boolean[count];
        long[] holders = new long[count];
        int k = 0, reads = 0;
        others = 0;
        skipped = 0;
        for (int i = 0; i < count; i++) {
            BlockPos rp = BlockPos.of(w.radiators()[i]);
            // Not where a write would reach a chunk still on its way in.
            if (!Loaded.around(level, rp)) {
                skipped++;
                continue;
            }
            BlockState rs = level.getBlockState(rp);
            reads++;
            if (!rs.is(ModBlocks.RADIATOR.get())) {
                // Replaced without its own removal being heard (a mod's mass edit): walk again.
                wantWalk = true;
                continue;
            }
            long holder = RadiatorIndex.owner(level, rp);
            if (holder != RadiatorIndex.NOBODY && holder != me && holder < me) {
                others++;
                continue;
            }
            at[k] = rp;
            states[k] = rs;
            dist[k] = w.distances()[i];
            // Hot from this exchanger: its own in the index, or lit with nobody's entry (saved lit, the index empty
            // after a restart). Not one a higher exchanger keeps hot that this one takes over: the hold is for its own.
            was[k] = holder == me || (holder == RadiatorIndex.NOBODY && rs.getValue(RadiatorBlock.LIT));
            holders[k] = holder;
            k++;
        }
        int[] d = java.util.Arrays.copyOf(dist, k);
        boolean[] wh = java.util.Arrays.copyOf(was, k);
        double sup = Math.max(0, supply);
        HeatOutput.Served sv = HeatOutput.serve(sup, d, wh, GeyserConfig.HEATING_LOSS.get(), GeyserConfig.HEATING_AMPLE.get());
        ample = sv.ample();
        LongOpenHashSet now2 = new LongOpenHashSet();
        int lit = 0;
        for (int i = 0; i < k; i++) {
            BlockPos rp = at[i];
            if (i < sv.hot()) {
                if (!RadiatorIndex.put(level, rp, ample ? 2 : 1, me, now)) continue;
                now2.add(rp.asLong());
                lit++;
                if (!states[i].getValue(RadiatorBlock.LIT)) level.setBlock(rp, states[i].setValue(RadiatorBlock.LIT, true), RadiatorBlock.FLAGS);
            } else if (holders[i] == me || holders[i] == RadiatorIndex.NOBODY) {
                // Its own, or nobody's: cold now. One a higher exchanger keeps hot is left to it.
                RadiatorIndex.remove(level, rp, me);
                if (states[i].getValue(RadiatorBlock.LIT)) level.setBlock(rp, states[i].setValue(RadiatorBlock.LIT, false), RadiatorBlock.FLAGS);
            }
        }
        // Those it kept hot that are no longer on its network (the pipe broken) or no longer its to keep. Another
        // exchanger reaching one of them is told at once (map lookups only), so it takes it up within half a second
        // rather than at its next survey, and the radiator does not go cold for the five seconds between.
        for (long l : hot) {
            if (now2.contains(l)) continue;
            BlockPos rp = BlockPos.of(l);
            RadiatorIndex.remove(level, rp, me);
            reads += coolIfNobodys(level, rp);
            HeatNetwork.changed(level, rp);
        }
        hot.clear();
        hot.addAll(now2);
        radiators = count;
        hotCount = lit;
        HeatNetwork.READS.addAndGet(reads);
    }

    /** Turns a radiator cold if nobody keeps it hot and its block can be read and written now; the blocks read. */
    private static int coolIfNobodys(ServerLevel level, BlockPos rp) {
        if (!Loaded.around(level, rp)) return 0;
        BlockState rs = level.getBlockState(rp);
        if (rs.is(ModBlocks.RADIATOR.get()) && rs.getValue(RadiatorBlock.LIT) && RadiatorIndex.owner(level, rp) == RadiatorIndex.NOBODY) {
            level.setBlock(rp, rs.setValue(RadiatorBlock.LIT, false), RadiatorBlock.FLAGS);
        }
        return 1;
    }

    /** The thaw round each radiator it keeps hot. */
    private void thaw(ServerLevel level) {
        int r = GeyserConfig.HEATING_MELT.get();
        if (r <= 0 || hot.isEmpty()) return;
        int reach = ample ? r + 1 : r, samples = GeyserConfig.HEATING_MELT_SAMPLES.get();
        int reads = 0;
        for (long l : hot) {
            BlockPos rp = BlockPos.of(l);
            if (!level.shouldTickBlocksAt(ChunkPos.asLong(rp.getX() >> 4, rp.getZ() >> 4))) continue;
            if (!Loaded.near(level, rp.getX(), rp.getZ(), reach + 1)) continue;
            if (QuakeQuiet.isQuiet(level, rp)) continue;
            reads += Thaw.sample(level, rp, reach, THAW_DOWN, THAW_UP, samples, level.random);
        }
        HeatNetwork.READS.addAndGet(reads);
    }

    // === Going ==============================================================

    /** Broken: its radiators go cold now rather than on their own random tick, and another exchanger may take them. */
    void broken(ServerLevel level) {
        long me = worldPosition.asLong();
        for (long l : hot) {
            BlockPos rp = BlockPos.of(l);
            RadiatorIndex.remove(level, rp, me);
            coolIfNobodys(level, rp);
            HeatNetwork.changed(level, rp);
        }
        hot.clear();
        forget(level);
    }

    /** Out of every shared map: no block is written here, since it may be the chunk going. */
    private void forget(Level level) {
        if (!(level instanceof ServerLevel server)) return;
        long me = worldPosition.asLong();
        for (long l : hot) RadiatorIndex.remove(server, BlockPos.of(l), me);
        hot.clear();
        HeatNetwork.forget(server, me);
        HeatSources.leave(server, me);
        GeothermalTurbineBlockEntity.forget(server, worldPosition);
        counted = false;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        // The first survey on the first tick, so a radiator saved lit is not let go cold and lit again.
        nextSurvey = 1;
        surveyed = false;
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) forget(level);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level != null) forget(level);
    }

    // === What a right-click reads ===========================================

    public List<Component> report() {
        List<Component> out = new ArrayList<>();
        String key = "message.fts_geology.heating.";
        switch (source) {
            case OFF -> out.add(Component.translatable(key + "off"));
            case NONE -> out.add(Component.translatable(key + "source.none"));
            case SPRING -> out.add(Component.translatable(key + "source.spring", springStage, springMax));
            case GEYSER -> out.add(Component.translatable(key + "source.geyser", geyserMagnitude,
                    String.format(Locale.ROOT, "%.0f", geyserSteam * 100)));
            case GEYSER_COLD -> out.add(Component.translatable(key + "source.geyser_cold"));
            case WELL -> out.add(Component.translatable(key + "source.well", wellDepth,
                    String.format(Locale.ROOT, "%.1f", wellHeat)));
            case WELL_COLD -> out.add(Component.translatable(key + "source.well_cold", wellDepth));
            case VENT -> out.add(Component.translatable(key + "source.vent"));
            case MUD -> out.add(Component.translatable(key + "source.mud"));
        }
        if (source == Source.OFF) return out;
        out.add(Component.translatable(key + "warmth", String.format(Locale.ROOT, "%.1f", Math.max(0, supply)), sharing));
        HeatNetwork.Walk w = walk == null ? HeatNetwork.Walk.EMPTY : walk;
        out.add(Component.translatable(key + "network", w.length(), radiators, hotCount));
        if (others > 0) out.add(Component.translatable(key + "others", others));
        if (ample) out.add(Component.translatable(key + "ample"));
        if (hotCount > 0 && HeatedCrops.breaksCrops()) out.add(Component.translatable(key + "crops_broken"));
        if (w.capped()) out.add(Component.translatable(key + "capped", GeyserConfig.HEATING_MAX_PIPE.get()));
        if (w.blockedChunks().length > 0 || skipped > 0) out.add(Component.translatable(key + "partial"));
        return out;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        // What the last survey found, for /data get block: worked out again on each survey, never read back.
        tag.putString("Source", source.name().toLowerCase(Locale.ROOT));
        tag.putDouble("Warmth", warmth);
        tag.putInt("Sharing", sharing);
        tag.putDouble("Supply", Math.max(0, supply));
        tag.putInt("Pipe", walk == null ? 0 : walk.length());
        tag.putInt("Radiators", radiators);
        tag.putInt("Hot", hotCount);
        tag.putBoolean("Ample", ample);
    }
}
