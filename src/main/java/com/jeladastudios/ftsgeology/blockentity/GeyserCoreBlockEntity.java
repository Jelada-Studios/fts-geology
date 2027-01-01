// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.blockentity;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.eruption.GeyserClass;
import com.jeladastudios.ftsgeology.eruption.GeyserTiming;
import com.jeladastudios.ftsgeology.eruption.GeyserUnrest;
import com.jeladastudios.ftsgeology.eruption.SteamScald;
import com.jeladastudios.ftsgeology.network.GeyserPacket;
import com.jeladastudios.ftsgeology.eruption.VentPathfinder;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.resources.ResourceKey;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The thermodynamic core of a geyser system.
 *
 * <p>Runs a five-phase state machine. Heavy thermodynamics recompute once per second
 * (every 20 ticks); the eruption jet field runs every tick while {@link Phase#ERUPTING}
 * so it can keep re-filling surface fluid from re-entering the vent.</p>
 *
 * <h2>Pressure model</h2>
 * <pre>P = (T &times; V_water) / V_room</pre>
 * where {@code V_water} is measured in "steam-equivalent" units - each real water block
 * flashing to steam contributes {@code steamExpansionRatio} (~1600) of expansion.
 */
public class GeyserCoreBlockEntity extends BlockEntity {

    public enum Phase {
        /** Below boiling; heat source slowly warming the chamber. */
        HEATING,
        /** Boiling; converting water to latent steam pressure, cracking the crust. */
        PRESSURIZING,
        /** P exceeded threshold; venting steam + water upward, jet field active. */
        ERUPTING,
        /** P vented below safe; surface water draining back in (Flowing Fluids). */
        RECHARGING,
        /** Cold-shocked; heat source re-warming on the cooldown timer. */
        COOLING
    }

    // --- Simulated state ----------------------------------------------------
    private double temperatureC = 20.0;     // T
    private double waterVolume = 0.0;        // V_su  (real water blocks tracked in chamber)
    private double roomVolume = 1.0;         // V_oda (air/void inside chamber; never 0)
    private double pressure = 0.0;           // P
    private double latentSteam = 0.0;        // accumulated steam-equivalent pressure points
    private Phase phase = Phase.HEATING;

    private int eruptionCount = 0;
    private int cooldownTimer = 0;           // loaded seconds remaining in COOLING
    /** Latest thermodynamic sample, reused by the cycle; sampled once per loaded second. */
    private double nearbyUnrest;
    private double yellowstoneProgress = -1;
    private int unrestStep = -1, pendingUnrestStep = -1;
    private long unrestKickAt;
    /** What the wait now running was divided by when it was cut: undone exactly at the next step. NaN: not known. */
    private double cooldownDivisor = Double.NaN;
    /** Highest unrest already applied to this wait; saved so reloading never reapplies the full cut. */
    private double cooldownUnrest;
    /** Explicit provenance for new cores; absent on disk only for worlds made before the natural cycle clock. */
    private boolean naturalCycle;
    private boolean cycleOriginKnown = true;
    private boolean primed;
    private int eruptionTicks = 0;           // ticks spent in current eruption
    private int eruptionTargetTicks = 0;     // how long this eruption's water plays in the open (from its class)

    /**
     * Ticks this eruption's water has played in the open. The water phase is counted from when it first reaches the air,
     * not from the first second: a vent still boring up through a hundred blocks of rock would otherwise spend a small
     * geyser's whole eruption under ground.
     */
    private int spoutTicks = 0;
    /** Ticks left of the steam phase after the water, one and a half times as long as the water played. */
    private int steamLeft = 0;

    /** The ground the cone round the mouth stands on, and how high its rim stands over it (0: no cone laid at generation). */
    private int coneBase = UNKNOWN_CONE;
    private int coneRim = 0;
    private static final int UNKNOWN_CONE = Integer.MIN_VALUE;

    /** What the clients near were last told this geyser is doing (GeyserPacket.stage), and when. */
    private transient byte toldStage = 0;
    private transient long toldAt = Long.MIN_VALUE;
    private transient int toldHeight;
    /** How often a playing geyser tells the clients near it, ticks: they draw the column in between. */
    private static final int BEAT_TICKS = 40;

    /** Diagnostic: total server ticks this core has processed. If it stays 0, the ticker is dead. */
    private int tickCount = 0;

    /**
     * Size tier of the system, ~ the chamber radius in blocks. Assigned at generation.
     * Drives everything the player sees: bigger magnitude -> bigger chamber survey, longer
     * eruptions, stronger blast/jet, wider mineral cone. A radius-5 vent is a short 5-10 min
     * spouter; a radius-20 vent erupts for the better part of an hour.
     */
    private int magnitude = MIN_MAGNITUDE;
    public static final int MIN_MAGNITUDE = 5;
    public static final int MAX_MAGNITUDE = 20;

    /**
     * Y of the vent's open mouth (the surface opening for a shaft-connected geyser). Stamped at
     * generation when the shaft is carved and the surface Y is known. {@link #UNKNOWN_MOUTH_Y}
     * means "buried / not stamped" - the mouth is then found dynamically each tick.
     */
    private int ventMouthY = UNKNOWN_MOUTH_Y;
    private static final int UNKNOWN_MOUTH_Y = Integer.MIN_VALUE;
    /** Max blocks the vent may rise above the original ground surface - the surface chimney height. */
    private static final int SURFACE_CHIMNEY_HEIGHT = 2;

    /**
     * The highest cell the vent has bored up to. Each active trace resumes here, so the vent works
     * its way to daylight across eruptions instead of re-climbing from the core.
     */
    private int ventTopY = UNKNOWN_MOUTH_Y;

    /**
     * How far a turbine may stand from the core's axis, and how far under and over the vent's mouth, and still sit on
     * the vent: the vent can jog a block sideways on its way up, and the mouth is walled by its own sinter.
     */
    public static final int CAP_REACH = 2, CAP_BELOW = 6, CAP_ABOVE = 2;

    /** Where the loaded cores are, per dimension, so a turbine set on a vent can find the core under it. */
    private static final Map<ResourceKey<Level>, LongOpenHashSet> LOADED = new HashMap<>();

    /** Last mouth resolved by the pathfinder (transient cache for the per-tick jet). */
    private transient BlockPos currentMouth;

    /**
     * Packed positions of secondary fumaroles - the cave/air breakthroughs of the root-vent
     * network (see {@code VentNetwork}). The core puffs weak steam from these while hot, and a
     * gentle scald when erupting. Empty for geysers with no branches that reached open space.
     */
    private long[] fumaroleTips = new long[0];

    /**
     * Cells this eruption has filled with water, so {@link #endEruption} can take them back.
     * Persisted: a chunk unloading mid-eruption must not leave the pool behind for good.
     */
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet spilledWater =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    /**
     * True for a geyser that formed from a <em>player-built</em> water-over-rock-over-lava
     * setup (see {@code EmergentGeyserHandler}). When {@code emergentDestructive} is on, its
     * eruption uses a block-breaking blast - the "it blows up your house" behaviour - instead
     * of the build-safe non-destructive one natural geysers use.
     */
    private boolean emergent = false;

    /**
     * Cached interior chamber cells (air/water), discovered once via a bounded flood-fill
     * that treats {@code GeyserChamberBlock} markers and solid rock as walls. Persisted in
     * NBT so a chunk reload doesn't re-scan. Invalidated (set null) whenever the vent
     * geometry changes - i.e. at each eruption boundary.
     */
    private long[] chamberCells = null;
    /** Baseline cell budget (small geysers); scaled up by magnitude, hard-capped below. */
    private static final int MAX_CHAMBER_CELLS = 512;
    /** Absolute ceiling on surveyed cells regardless of magnitude - protects TPS. */
    private static final int MAX_CHAMBER_CELLS_HARD_CAP = 4096;
    /** Largest half-extent (in blocks) the flood-fill may wander from the core on X/Z. */
    private static final int MAX_CHAMBER_SCAN_HALF_EXTENT = 24;

    public GeyserCoreBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.GEYSER_CORE.get(), pos, state);
    }

    // === Ticking ============================================================

    public static void serverTick(Level level, BlockPos pos, BlockState state, GeyserCoreBlockEntity be) {
        if (!(level instanceof ServerLevel server) || !com.jeladastudios.ftsgeology.util.Loaded.ringed(server, pos)) return;
        be.migrateCycleOrigin();
        be.tickCount++; // diagnostic heartbeat

        // Player-built geysers switched off: one caught mid-eruption winds down, then the rig lies still.
        if (be.emergent && !GeyserConfig.EMERGENT_ENABLED.get()) {
            if (be.phase == Phase.ERUPTING) be.endEruption(server, pos, be.cachedMouth(server, pos));
            return;
        }

        // A volcano's crater took the ground from under its mouth: it plays no more (saved).
        if (be.retired) return;
        if (!be.emergent && (server.getGameTime() + pos.getX()) % 100L == 0L && be.leftInTheAir(server, pos)) {
            be.retire(server, pos);
            return;
        }

        // In the ground an eruption has boiled off and let down: the geyser is dead. Its plumbing still knows the
        // old ground's height, and would wall a chimney of sinter in the air over the new floor and spout water
        // from it: it stops, and once takes down what it had built over the old mouth.
        if (!be.emergent && server.getGameTime() % 20L == 0L
                && com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(server, pos.getX(), pos.getZ())) {
            be.quench(server, pos);
            return;
        }
        if (be.quenched && !be.cleared && server.getGameTime() % 20L == 0L) {
            be.quenched = false;
            be.setChanged();
        }
        if (be.quenched) return;

        // Per-tick work: only the eruption jet needs sub-second resolution. It uses the mouth
        // cached by the once-per-second resolve so we don't re-trace/breach every tick.
        if (be.phase == Phase.ERUPTING) {
            be.eruptionTicks++;
            EruptionHandler.tickJetField(server, pos, be.cachedMouth(server, pos), be);
        }

        long now = server.getGameTime();
        if (now % 10L != 0L) return;

        // Its steam and hot ground keep the snow off the mound and round the vent (round 278), once in five seconds,
        // the cores spread over the five seconds.
        if (now % 100L == Math.floorMod(pos.getX() + pos.getZ(), 10) * 10L) thawRound(server, pos);

        if (be.phase == Phase.PRESSURIZING) {
            BlockPos mouth = be.cachedMouth(server, pos);
            boolean open = SteamScald.enabled() && !be.drawnSilent && be.openForScald(server, pos, mouth);
            EruptionHandler.tickFumaroleHazard(server, mouth, be, open);
        }

        // Thermodynamics recompute once per second.
        if (now % 20L == 0L) {
            be.surveyChamber(server, pos);
            be.advanceThermodynamics(server, pos);
            be.runStateMachine(server, pos);
            be.setChanged();
        }
        be.tickColumnScald(server, pos, now);
    }

    /**
     * How far across from its vent a geyser keeps the ground clear of snow and ice, blocks (the same reach as no snow
     * falls there, see mixin/BiomeHeatMixin), and the columns it looks at each time.
     */
    public static final int THAW_REACH = 8;
    static final int THAW_COLUMNS = 32;

    /**
     * The snow and ice on the ground round the vent melt (round 278): {@link #THAW_COLUMNS} columns at random within
     * {@link #THAW_REACH}, so a mound snowed over before the geyser woke, or before this, is clear in a minute or two.
     * The vent rises over the core, so the core's column stands for it. Nothing where the ground is still loading.
     */
    private static void thawRound(ServerLevel level, BlockPos pos) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.near(level, pos.getX(), pos.getZ(), THAW_REACH + 1)) return;
        com.jeladastudios.ftsgeology.util.Thaw.surface(level, pos.getX(), pos.getZ(), THAW_REACH, THAW_COLUMNS, level.random);
    }

    private boolean openForScald(ServerLevel level, BlockPos core, BlockPos mouth) {
        return EruptionHandler.spoutsInOpen(level, mouth) && (ventMouthY == UNKNOWN_MOUTH_Y
                || !GeothermalTurbineBlockEntity.capsVent(level, core, ventMouthY));
    }

    /** Use the height from the last heartbeat, so the damage follows the column players see. */
    private void tickColumnScald(ServerLevel level, BlockPos core, long now) {
        if (!SteamScald.enabled() || toldHeight <= 0) return;
        boolean water = toldStage == GeyserPacket.WATER && phase == Phase.ERUPTING
                && (!emergent || waterVolume >= 1.0);
        boolean steam = toldStage == GeyserPacket.STEAM && phase != Phase.ERUPTING && steamLeft > 0;
        if (!water && !steam) return;
        BlockPos mouth = cachedMouth(level, core);
        if (!openForScald(level, core, mouth)) return;
        int duration = GeyserClass.steamTicks(Math.min(spoutTicks, eruptionTargetTicks));
        double remaining = steam && duration > 0 ? (steamLeft - now % 20L) / (double) duration : 0;
        EruptionHandler.scaldColumn(level, mouth, GeyserClass.of(magnitude), toldHeight, steam, remaining);
    }

    // === Environment survey =================================================

    /**
     * Measures the chamber: water (V_su) and air (V_oda) over the cached interior cells only, plus
     * adjacent heat sources. O(cells), capped at {@link #MAX_CHAMBER_CELLS}.
     */
    private void surveyChamber(ServerLevel level, BlockPos pos) {
        if (chamberCells == null) {
            chamberCells = discoverChamberCells(level, pos);
        }

        double water = 0.0;
        int air = 0;
        for (long packed : chamberCells) {
            BlockPos p = BlockPos.of(packed);
            BlockState s = level.getBlockState(p);
            FluidState fs = s.getFluidState();
            if (fs.is(FluidTags.WATER)) {
                // Finite-water aware: a partial Flowing Fluids cell (level 1..8) counts
                // fractionally rather than as a whole block.
                water += Math.max(1, fs.getAmount()) / 8.0;
            } else if (s.isAir()) {
                air++;
            }
        }

        // Heat sources: the immediate 6-neighborhood, plus the 3x3 pool directly beneath (a wide
        // lava reservoir gives more heat and thus more thermal mass / faster recharge).
        double heat = 0.0;
        for (Direction d : Direction.values()) {
            heat += heatWeightAt(level.getBlockState(pos.relative(d)));
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue; // centre already counted as the 'below' neighbour
                heat += heatWeightAt(level.getBlockState(pos.offset(dx, -1, dz))) * 0.25;
            }
        }

        this.waterVolume = Math.min(water, 48.0); // cap so an aquifer leak can't over-read water
        // Clamp the room volume: a big (or leaky) air pocket would otherwise dilute P = T*V_su/V_room
        // to nearly nothing and the geyser would never reach the eruption threshold.
        this.roomVolume = Mth.clamp(air, 1.0, 10.0);
        this.cachedHeatWeight = heat;
    }

    private transient double cachedHeatWeight = 0.0;

    /**
     * Heat contribution of one neighbouring block. Flowing Fluids can leave lava in partial
     * states (levels 1..8) or flowing across the chunk; we key off the {@link FluidTags#LAVA}
     * tag - which matches source <em>and</em> flowing lava at any fill - and scale by amount
     * so even a thin lava trickle still heats the chamber, just less than a full source.
     * A magma block counts as a full heat unit.
     */
    private static double heatWeightAt(BlockState s) {
        if (s.is(Blocks.MAGMA_BLOCK)) return 1.0;
        FluidState fs = s.getFluidState();
        if (fs.is(FluidTags.LAVA)) {
            return Mth.clamp(fs.getAmount() / 8.0, 0.15, 1.0);
        }
        return 0.0;
    }

    /**
     * Bounded breadth-first flood-fill outward from the cell above the core. Expansion stops
     * at any non-interior block - {@code GeyserChamberBlock} markers, solid rock, etc. - so the
     * shell built during (retro)generation naturally delimits the volume. Additional guards
     * cap the extent on all axes, never cross the safety ceiling, and bound total cells.
     */
    private long[] discoverChamberCells(ServerLevel level, BlockPos core) {
        List<Long> cells = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();

        // Extent and cell cap scale with magnitude so a big basin is fully surveyed, but both
        // stay bounded to protect TPS.
        int extent = Mth.clamp(magnitude, 6, MAX_CHAMBER_SCAN_HALF_EXTENT);
        int cellCap = Mth.clamp(magnitude * magnitude * 4, MAX_CHAMBER_CELLS, MAX_CHAMBER_CELLS_HARD_CAP);

        int maxY = GeyserConfig.RETROGEN_MAX_Y.get();
        int topBound = core.getY() + GeyserConfig.CHAMBER_TARGET_HEIGHT.get() + magnitude + 3;
        int bottomBound = core.getY() - 2;

        // From the cell over the core, or where that is blocked -- gravel from the roof, fallen in during an
        // eruption, lying on the core -- from the nearest open cell of the chamber round it.
        BlockPos start = core.above();
        search:
        for (int r = 0; r <= 3 && !chamberInterior(level.getBlockState(start)); r++) {
            for (int dy = 1; dy <= 1 + r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        BlockPos p = core.offset(dx, dy, dz);
                        if (chamberInterior(level.getBlockState(p))) {
                            start = p;
                            break search;
                        }
                    }
                }
            }
        }
        queue.add(start);
        seen.add(start.asLong());

        while (!queue.isEmpty() && cells.size() < cellCap) {
            BlockPos p = queue.poll();
            BlockState s = level.getBlockState(p);
            if (!chamberInterior(s)) continue; // walls (rock / chamber markers) bound the volume

            cells.add(p.asLong());

            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (n.getY() >= maxY || n.getY() < bottomBound || n.getY() > topBound) continue;
                if (Math.abs(n.getX() - core.getX()) > extent) continue;
                if (Math.abs(n.getZ() - core.getZ()) > extent) continue;
                if (seen.add(n.asLong())) {
                    queue.add(n);
                }
            }
        }

        long[] out = new long[cells.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = cells.get(i);
        }
        return out;
    }

    /** A cell of the chamber's volume: open, or holding its water. */
    private static boolean chamberInterior(BlockState s) {
        return s.isAir() || s.getFluidState().is(FluidTags.WATER);
    }

    /** Forces a chamber re-scan on the next tick (call when vent geometry changes). */
    private void invalidateChamberCache() {
        this.chamberCells = null;
    }

    /** The "pressure building" cue: bubbles and a hiss that rise as pressure nears the threshold. */
    private void emitPressureCue(ServerLevel level, BlockPos hiss) {
        if (chamberCells == null) return;
        double boiling = GeyserConfig.BOILING_POINT_C.get();
        if (temperatureC < boiling * 0.6) return; // nothing to show until it's genuinely warming

        double ratio = Mth.clamp(pressure / GeyserConfig.PRESSURE_ERUPTION_THRESHOLD.get(), 0.0, 1.5);
        int cap = 3 + (int) (ratio * 6);
        int emitted = 0;
        for (long packed : chamberCells) {
            if (emitted >= cap) break;
            BlockPos p = BlockPos.of(packed);
            if (level.getBlockState(p).getFluidState().is(FluidTags.WATER)) {
                level.sendParticles(ParticleTypes.BUBBLE_COLUMN_UP,
                        p.getX() + 0.5, p.getY() + 0.6, p.getZ() + 0.5, 2, 0.2, 0.1, 0.2, 0.02);
                if (temperatureC >= boiling) {
                    level.sendParticles(ParticleTypes.SPLASH,
                            p.getX() + 0.5, p.getY() + 0.9, p.getZ() + 0.5, 1, 0.2, 0.05, 0.2, 0.01);
                }
                emitted++;
            }
        }

        // Rising steam-whistle once we're past the halfway mark, roughly twice a second.
        if (ratio >= 0.5 && level.getGameTime() % 30L < 20L) {
            float p01 = (float) Mth.clamp(ratio, 0.0, 1.0);
            level.playSound(null, hiss, com.jeladastudios.ftsgeology.registry.ModSounds.GEYSER_PREPLAY.get(), SoundSource.BLOCKS,
                    0.3f + 0.7f * p01, 0.5f + 0.9f * p01);
        }
    }

    /**
     * Removes the highest {@code count} water cells from the chamber - the basin visibly empties
     * as its water is spouted out. Returns how many were removed. Draining the top first makes
     * the water level fall naturally.
     */
    private int drainChamberWater(ServerLevel level, int count) {
        if (chamberCells == null) return 0;
        int removed = 0;
        for (int k = 0; k < count; k++) {
            long best = 0L;
            int bestY = Integer.MIN_VALUE;
            for (long packed : chamberCells) {
                BlockPos p = BlockPos.of(packed);
                if (p.getY() > bestY && level.getBlockState(p).getFluidState().is(FluidTags.WATER)) {
                    bestY = p.getY();
                    best = packed;
                }
            }
            if (bestY == Integer.MIN_VALUE) break; // basin is dry
            level.setBlock(BlockPos.of(best), Blocks.AIR.defaultBlockState(), 2);
            removed++;
        }
        return removed;
    }

    /** Refills the lowest empty chamber cell with water - groundwater/intake between eruptions. */
    private boolean refillChamberWater(ServerLevel level) {
        if (chamberCells == null) return false;
        long best = 0L;
        int bestY = Integer.MAX_VALUE;
        for (long packed : chamberCells) {
            BlockPos p = BlockPos.of(packed);
            if (p.getY() < bestY && level.getBlockState(p).isAir()) {
                bestY = p.getY();
                best = packed;
            }
        }
        if (bestY == Integer.MAX_VALUE) return false; // chamber already full
        level.setBlock(BlockPos.of(best), Blocks.WATER.defaultBlockState(), 2);
        return true;
    }

    // === Thermodynamics =====================================================

    private void advanceThermodynamics(ServerLevel level, BlockPos pos) {
        double heatGain = cachedHeatWeight * GeyserConfig.HEAT_PER_LAVA_NEIGHBOR.get() * 20.0; // per-second
        // Magma rising under a restless volcano nearby heats the ground water: the geyser goes off more often.
        yellowstoneProgress = com.jeladastudios.ftsgeology.volcano.preview.YellowstoneUnrest.progressAt(level, pos);
        nearbyUnrest = GeyserUnrest.clamp(com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.near(level, pos));
        heatGain *= 1.0 + 2.0 * nearbyUnrest;
        double cooling = GeyserConfig.AMBIENT_COOLING_PER_TICK.get() * 20.0;

        // Cold surface water flooding in during recharge is a strong heat sink.
        if (phase == Phase.RECHARGING && waterVolume > 0) {
            cooling += waterVolume * 2.0;
        }

        temperatureC += heatGain - cooling;
        temperatureC = Mth.clamp(temperatureC, 20.0, GeyserConfig.MAX_TEMPERATURE_C.get());

        double boiling = GeyserConfig.BOILING_POINT_C.get();

        // Above boiling: flash water into latent steam pressure points. Not in a vent at rest: hours of it would set the
        // next eruption off the second the cooldown ends.
        if (phase == Phase.COOLING) {
            latentSteam = 0.0;
        } else if (temperatureC >= boiling && waterVolume > 0) {
            double flashed = Math.min(waterVolume, temperatureC / boiling); // hotter => flashes faster
            latentSteam += flashed * GeyserConfig.STEAM_EXPANSION_RATIO.get();
        }

        // P = (T * V_su) / V_room, augmented by already-latent steam.
        double base = (temperatureC * (waterVolume + latentSteam / GeyserConfig.STEAM_EXPANSION_RATIO.get()))
                / roomVolume;
        this.pressure = base;
    }

    // === State machine ======================================================

    private void runStateMachine(ServerLevel level, BlockPos pos) {
        if (!emergent && level.getGameTime() % 100 == 0) drawnSilent = drawnDown(level) >= DRAWN_SILENT;
        double boiling = GeyserConfig.BOILING_POINT_C.get();
        double erupt = GeyserConfig.PRESSURE_ERUPTION_THRESHOLD.get();
        double safe = GeyserConfig.PRESSURE_SAFE_THRESHOLD.get();
        double crackP = GeyserConfig.CRUST_EROSION_PRESSURE.get();
        // Re-trace the live vent mouth once per second. While erupting the trace is allowed to
        // breach/reroute, so a plugged vent blasts back open and a capped one force-breaches.
        // A turbine set on the vent takes the steam: the geyser no longer erupts, and nothing bores through it.
        boolean capped = ventMouthY != UNKNOWN_MOUTH_Y
                && GeothermalTurbineBlockEntity.capsVent(level, pos, ventMouthY);
        BlockPos mouth = resolveMouth(level, pos, phase == Phase.ERUPTING && !capped);

        // Secondary fumaroles puff whenever the system is hot; they bite (lightly) mid-eruption.
        if ((phase == Phase.PRESSURIZING || phase == Phase.ERUPTING) && fumaroleTips.length > 0) {
            EruptionHandler.tickBranchFumaroles(level, fumaroleTips, phase == Phase.ERUPTING,
                    SteamScald.enabled() && !capped && EruptionHandler.spoutsInOpen(level, mouth));
        }

        // Visible/audible "it's building" cue: the chamber water bubbles harder and hisses
        // louder as it heats and pressurises, so you can tell it's about to blow.
        if (phase == Phase.HEATING || phase == Phase.PRESSURIZING) {
            // Heard at the mouth, from up here; one that will not go off keeps quiet at the core.
            emitPressureCue(level, capped || drawnSilent ? pos : mouth);
        }

        // The steam phase after the water runs on its own clock, whatever the chamber does meanwhile.
        if (phase != Phase.ERUPTING && steamLeft > 0) steamLeft = Math.max(0, steamLeft - 20);

        // Yellowstone's last two minutes (GeyserClock.FINALE): a natural geyser on the caldera goes off at once, from
        // wherever it was in its cycle, and plays without a stop until the eruption. One the wells have drawn down or a
        // turbine caps is left as it is.
        long finale = emergent || capped || drawnSilent ? -1
                : com.jeladastudios.ftsgeology.eruption.GeyserClock.finaleLeft(
                        com.jeladastudios.ftsgeology.eruption.GeyserClock.window(), pos.getX() + 0.5, pos.getZ() + 0.5,
                        level.getGameTime());
        if (finale >= 0) {
            temperatureC = Math.max(temperatureC, boiling + 1.0);
            if (phase != Phase.ERUPTING) beginEruption(level, pos, mouth);
            // The water plays on to the eruption and a little past this second's look.
            eruptionTargetTicks = (int) Math.min(Integer.MAX_VALUE / 4, Math.max(eruptionTargetTicks, spoutTicks + finale + 40));
        }

        switch (phase) {
            case COOLING -> {
                respondToUnrest(level);
                // Residual steam while it's still warm - a dormant vent keeps wisping, no water.
                if (temperatureC > boiling * 0.4 && steamLeft == 0) {
                    EruptionHandler.emitSteamWisps(level, mouth, 0.25f);
                }
                if (level.getGameTime() % GeyserConfig.CHAMBER_REFILL_INTERVAL_TICKS.get() < 20L) {
                    refillChamberWater(level); // basin slowly refills while dormant
                }
                if (--cooldownTimer <= 0) {
                    phase = Phase.HEATING;
                }
            }
            case HEATING -> {
                EruptionHandler.emitSteamWisps(level, mouth, 0.3f);
                if (temperatureC >= boiling) {
                    phase = Phase.PRESSURIZING;
                    warningSeconds = 0;
                }
            }
            case PRESSURIZING -> {
                EruptionHandler.emitSteamWisps(level, mouth, 1.0f);
                int warning = minimumPreplaySeconds();
                if (warningSeconds < MAX_WARNING_SECONDS) warningSeconds++;
                if (pressure >= crackP) {
                    EruptionHandler.erodeCrust(level, mouth);
                }
                if (capped) {
                    latentSteam = 0.0;          // drawn off through the turbine, never built into an eruption
                    warningSeconds = 0;         // the warning only counts while it is free to go off
                } else if (drawnSilent) {
                    // The wells have its water: it only steams, as Beowawe's and Steamboat Springs' geysers did once
                    // the geothermal wells round them were drilled.
                    latentSteam = 0.0;
                    warningSeconds = 0;
                } else if (pressure >= erupt && warningSeconds >= warning) {
                    beginEruption(level, pos, mouth);
                }
                // If we lost heat before erupting, fall back.
                if (temperatureC < boiling) {
                    phase = Phase.HEATING;
                }
            }
            case ERUPTING -> {
                if (capped) {
                    endEruption(level, pos, mouth);
                    break;
                }
                // Venting bleeds latent steam and pressure each second.
                double vented = Math.max(latentSteam * 0.25, 500.0);
                latentSteam = Math.max(0.0, latentSteam - vented);
                // Wall the mouth every second, so water cannot run off sideways and a sinter tube
                // grows with the climbing vent.
                EruptionHandler.buildChimneyRim(level, mouth);
                // Spout only where the vent opens to air, so a vent still boring through rock builds
                // no standing column. Natural geysers are groundwater-fed; only a sealed rig runs dry.
                boolean hasWater = !emergent || waterVolume >= 1.0;
                boolean atExit = level.getBlockState(mouth.above()).isAir();
                // The water phase counts while it plays in the open, not while it pours into a cave on the way up; a
                // player's rig, under whatever roof it was built, as soon as it spouts.
                boolean inOpen = emergent ? atExit : EruptionHandler.spoutsInOpen(level, mouth);
                if (hasWater && inOpen) spoutTicks += 20;
                if (hasWater && atExit) {
                    EruptionHandler.ventEruption(level, mouth, spilledWater);
                    EruptionHandler.depositSinterRunoff(level, mouth, magnitude);
                    if (!emergent) EruptionHandler.awardSpoutSeen(level, mouth);
                    // A sealed rig (emergent) drains ONLY while it's actually spouting - so its
                    // water isn't wasted during the boring phase - and dies when the basin empties.
                    if (emergent && level.getGameTime() % GeyserConfig.CHAMBER_DRAIN_INTERVAL_TICKS.get() < 20L) {
                        drainChamberWater(level, 1);
                    }
                }
                // A natural vent is groundwater-fed and keeps its basin topped up.
                if (!emergent && level.getGameTime() % GeyserConfig.CHAMBER_REFILL_INTERVAL_TICKS.get() < 20L) {
                    refillChamberWater(level);
                }

                boolean basinDry = emergent && atExit && waterVolume < 1.0;
                // End on: the class's time of water in the open, a vent that has bored for as long again as the longest
                // spout and still not got out, a drained sealed rig, or the chamber going cold (heat source removed)
                // with pressure collapsed.
                if (spoutTicks >= eruptionTargetTicks
                        || eruptionTicks >= eruptionTargetTicks + GeyserConfig.WATER_SPOUT_MAX_TICKS.get()
                        || basinDry || (temperatureC < boiling && pressure < safe)) {
                    endEruption(level, pos, mouth);
                }
            }
            case RECHARGING -> {
                // Water has stopped, but the vent keeps venting weaker steam as it settles; in the steam phase the
                // clients draw the thick column.
                if (steamLeft == 0) EruptionHandler.emitSteamWisps(level, mouth, 0.45f);
                EruptionHandler.drawSurfaceWaterIn(level, mouth, GeyserConfig.RECHARGE_INTAKE_FRACTION.get());
                if (level.getGameTime() % GeyserConfig.CHAMBER_REFILL_INTERVAL_TICKS.get() < 20L) {
                    refillChamberWater(level); // basin refills as surface water drains back in
                }
                // Thermal shock: cold intake drops us below boiling -> cooldown. A chamber no water can reach -- choked, or
                // its intake cut off -- settles into it after a while all the same, rather than hanging hot for good.
                // Thermal shock: cold intake drops us below boiling -> cooldown.
                if (temperatureC < boiling || ++rechargeSeconds > RECHARGE_MOST_SECONDS) {
                    enterCooldown(level);
                }
            }
        }
        tellClients(level, mouth, capped);
    }

    /**
     * Tells the players near enough to see it what the geyser is doing: the preplay, the water or the steam, from where,
     * how high and for how long. Their clients draw the column from it at their own frame rate; the server sends one
     * small packet every {@link #BEAT_TICKS} ticks while there is something to see, and one more when it stops. Where
     * the mouth is not open to the air -- still boring, under a turbine -- there is nothing to see.
     */
    private void tellClients(ServerLevel level, BlockPos mouth, boolean capped) {
        boolean open = !capped && EruptionHandler.spoutsInOpen(level, mouth);
        byte stage = 0;
        int left = 0;
        if (open && phase == Phase.ERUPTING && spoutTicks > 0) {
            stage = com.jeladastudios.ftsgeology.network.GeyserPacket.WATER;
            left = Math.max(BEAT_TICKS, eruptionTargetTicks - spoutTicks);
        } else if (open && phase != Phase.ERUPTING && steamLeft > 0) {
            stage = com.jeladastudios.ftsgeology.network.GeyserPacket.STEAM;
            left = steamLeft;
        } else if (open && phase == Phase.PRESSURIZING && !drawnSilent
                && (naturalCycle || pressure >= GeyserConfig.PRESSURE_ERUPTION_THRESHOLD.get() * 0.5)) {
            stage = com.jeladastudios.ftsgeology.network.GeyserPacket.PREPLAY;
            left = Math.max(BEAT_TICKS * 2, (minimumPreplaySeconds() - warningSeconds) * 20);
        }
        long now = level.getGameTime();
        if (stage == toldStage && (stage == 0 || now - toldAt < BEAT_TICKS)) return;
        toldStage = stage;
        toldAt = now;
        // Up as far as the air goes over the mouth: a vent that came out under an overhang plays against it.
        int height = GeyserClass.columnHeight(magnitude);
        if (stage != 0) {
            BlockPos.MutableBlockPos m = mouth.mutable();
            for (int dy = 1; dy <= height; dy++) {
                m.setY(mouth.getY() + dy);
                if (m.getY() >= level.getMaxBuildHeight() || !level.getBlockState(m).isAir()) {
                    height = dy - 1;
                    break;
                }
            }
        }
        toldHeight = Math.min(127, Math.max(0, height));
        int age = stage == GeyserPacket.WATER ? spoutTicks
                : stage == com.jeladastudios.ftsgeology.network.GeyserPacket.STEAM
                ? Math.max(0, GeyserClass.steamTicks(Math.min(spoutTicks, eruptionTargetTicks)) - steamLeft)
                : stage == GeyserPacket.PREPLAY ? warningSeconds * 20 : 0;
        com.jeladastudios.ftsgeology.network.ModNetwork.sendGeyser(level, new com.jeladastudios.ftsgeology.network.GeyserPacket(
                mouth, stage, (byte) GeyserClass.of(magnitude), (byte) toldHeight, age, left));
    }

    private void beginEruption(ServerLevel level, BlockPos pos, BlockPos mouth) {
        phase = Phase.ERUPTING;
        eruptionTicks = 0;
        spoutTicks = 0;
        steamLeft = 0;
        // The water phase by the geyser's class, ten seconds for the smallest to two minutes for an Old Faithful, the
        // config's ticks per magnitude stretching or shortening it and its cap capping it, so no geyser floods the world.
        eruptionTargetTicks = fullEruptionTicks();
        eruptionCount++;
        // The time from the last eruption's onset to this one's, for the live panel.
        long began = level.getGameTime();
        if (lastEruptionAt != Long.MIN_VALUE && began > lastEruptionAt) lastInterval = began - lastEruptionAt;
        lastEruptionAt = began;
        // A natural large geyser's eruptions vary, short and long, and its next wait follows (GeyserTiming).
        if (naturalCycle && GeyserClass.of(magnitude) == GeyserClass.LARGE) {
            eruptionTargetTicks = Math.max(20, (int) Math.round(eruptionTargetTicks
                    * GeyserTiming.eruptionShare(worldPosition.asLong(), eruptionCount)));
        }
        eruptionTargetTicks = GeyserUnrest.waterTicks(eruptionTargetTicks, worldPosition.asLong(), nearbyUnrest);
        // Only blow the lid if the vent is actually capped - if the roof is already open, there's
        // nothing to break, so don't fire a pointless explosion.
        BlockState above = level.getBlockState(mouth.above());
        boolean capped = !above.isAir() && above.getFluidState().isEmpty();
        if (emergent && GeyserConfig.EMERGENT_DESTRUCTIVE.get() && capped) {
            EruptionHandler.destructiveBurst(level, mouth, magnitude); // breaks blocks (even underwater)
        } else if (!emergent) {
            EruptionHandler.primaryBlast(level, mouth, magnitude);
        }
        // Violent first instant: fling the pool the vent broke into + launch entities high.
        EruptionHandler.onsetWaterBurst(level, mouth, magnitude);
        invalidateChamberCache(); // breach opens new cells; re-survey next tick
    }

    /** Game time of the last eruption's onset, and the ticks from the one before it to it (saved; for the live panel). */
    private long lastEruptionAt = Long.MIN_VALUE, lastInterval = -1;

    /** Set once an eruption's boiling has killed the geyser (saved): it does nothing more; and once its chimney is down. */
    private boolean quenched, cleared;

    /** Set once a volcano's crater has taken the ground from under the geyser's mouth (saved): it plays no more. */
    private boolean retired;
    /** How far over the ground round it a geyser's mouth has to stand to have been left in the air, blocks. */
    private static final int LEFT_HIGH = 6;
    /** How far from the pipe the ground round it is read, blocks: past the pipe's own water, on the cone's skirt. */
    private static final int BESIDE = 4;

    /**
     * Whether the geyser's mouth has been left in the air over a large volcano's summit. A geyser laid on the cone
     * before its summit was finished kept the height of its mouth; the crater was then cut through its pipe, and the
     * trace up the pipe climbed on through the crater's air to where the mouth had been, where the geyser went on
     * playing: steam and water from nowhere, over the crater. Only on a large volcano's upper body, so a geyser a
     * player has dug round, or one that opens in a cave, is never taken for one.
     */
    private boolean leftInTheAir(ServerLevel level, BlockPos pos) {
        if (ventMouthY == UNKNOWN_MOUTH_Y) return false;
        // The ground beside the pipe, the highest of four sides: down the pipe's own column the probe reads through
        // the water standing in it to the rock under, and every sound geyser's mouth stood high over that. On a slope
        // the uphill side stands over the mouth's foot, and a sound geyser there is never taken for one left hanging.
        int ground = Integer.MIN_VALUE;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            int x = pos.getX() + BESIDE * d.getStepX(), z = pos.getZ() + BESIDE * d.getStepZ();
            if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, x >> 4, z >> 4)) return false;
            int g = TerrainProbe.groundY(level, x, z);
            if (g == Integer.MIN_VALUE) return false;
            ground = Math.max(ground, g);
        }
        if (ventMouthY - coneRim - ground < LEFT_HIGH) return false;
        return com.jeladastudios.ftsgeology.volcano.VolcanoField.onUpperBody(level, pos.getX(), pos.getZ());
    }

    private void retire(ServerLevel level, BlockPos pos) {
        if (phase == Phase.ERUPTING) endEruption(level, pos, cachedMouth(level, pos));
        retired = true;
        steamLeft = 0;
        setChanged();
        // Its spout and steam stop on the screens near too.
        tellClients(level, cachedMouth(level, pos), true);
        com.jeladastudios.ftsgeology.util.Diagnostics.info(
                "Geyser at {} plays no more: a volcano's crater took the ground from under its mouth (mouth at {})",
                pos, ventMouthY);
    }

    /** The geyser killed by an eruption: what it was doing stopped, and its chimney left in the air taken down. */
    private void quench(ServerLevel level, BlockPos pos) {
        if (phase == Phase.ERUPTING) endEruption(level, pos, cachedMouth(level, pos));
        if (!quenched) {
            quenched = true;
            steamLeft = 0;
            setChanged();
            // Its spout and steam stop on the screens near too.
            tellClients(level, cachedMouth(level, pos), true);
        }
        if (cleared || ventMouthY == UNKNOWN_MOUTH_Y) return;
        // Down the mouth's column from over the old mouth to the first ground that is neither deposit nor water, and
        // whether open air lies on the way: a chimney left over the floor that went down from under it. A geyser
        // still on its ground has its pipe full of water down from the mouth, and is left as it is until then.
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int floor = Integer.MIN_VALUE, open = 0, gap = 0;
        for (int y = ventMouthY + 2; y > ventMouthY - 64 && y > level.getMinBuildHeight(); y--) {
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(pos.getX(), y, pos.getZ()))) return;
            BlockState s = level.getBlockState(m);
            if (s.isAir()) {
                gap = Math.max(gap, ++open);
                continue;
            }
            open = 0;
            if (!s.getFluidState().isEmpty() || com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.deposit(s)) continue;
            floor = y;
            break;
        }
        if (floor == Integer.MIN_VALUE || floor >= ventMouthY - 6 || gap < 3) return;
        // And the ground round it gone down too: a pipe emptied of its water is a gap with rock round it.
        int open4 = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            m.set(pos.getX() + 2 * d.getStepX(), ventMouthY - 8, pos.getZ() + 2 * d.getStepZ());
            if (com.jeladastudios.ftsgeology.util.Loaded.at(level, m) && level.getBlockState(m).isAir()) open4++;
        }
        if (open4 < 3) return;
        cleared = true;
        setChanged();
        int took = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 && dz != 0) continue;
                for (int y = ventMouthY + 2; y > floor; y--) {
                    m.set(pos.getX() + dx, y, pos.getZ() + dz);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) continue;
                    BlockState s = level.getBlockState(m);
                    if (EruptionHandler.isPlayerPlaced(s)) continue;
                    if (com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.deposit(s) || s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                        level.setBlock(m, Blocks.AIR.defaultBlockState(), 2);
                        took++;
                    }
                }
            }
        }
        if (took > 0) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("Geyser at {} quenched by an eruption: {} blocks of its chimney over the old ground taken down", pos, took);
    }

    private void endEruption(ServerLevel level, BlockPos pos, BlockPos mouth) {
        phase = Phase.RECHARGING;
        rechargeSeconds = 0;
        EruptionHandler.removeJetField(level, mouth, spilledWater);
        // The steam phase, one and a half times as long as the water played; none if it never got out.
        steamLeft = spoutTicks > 0 ? GeyserClass.steamTicks(Math.min(spoutTicks, eruptionTargetTicks)) : 0;
        // The water that ran down its sides leaves a course of sinter: the cone grows, eruption by eruption. Only where
        // it came out in the open, and laid from the ground round the mouth, not from wherever the vent stood at first.
        if (spoutTicks > 0 && !emergent && EruptionHandler.spoutsInOpen(level, mouth)
                && eruptionCount % GeyserConfig.CONE_BUILD_ERUPTIONS.get() == 0) {
            if (coneBase == UNKNOWN_CONE) coneBase = com.jeladastudios.ftsgeology.eruption.GeyserCone.groundRound(level, mouth.getX(), mouth.getZ());
            com.jeladastudios.ftsgeology.eruption.GeyserCone.grow(level, mouth.getX(), mouth.getZ(), coneBase, mouth.getY(), magnitude);
        }
        setChanged();
        invalidateChamberCache(); // geometry settled; refresh cell set for the recharge survey
    }

    /** Whether a block is of this geyser's cone: over the cone's ground, no further out than one may be drawn. */
    public boolean coneHolds(BlockPos p) {
        if (coneBase == UNKNOWN_CONE || p.getY() <= coneBase) return false;
        return Math.hypot(p.getX() - worldPosition.getX(), p.getZ() - worldPosition.getZ())
                <= com.jeladastudios.ftsgeology.eruption.GeyserCone.furthest(magnitude);
    }

    /** The cone laid round the mouth at generation: its ground, and its rim's height over it. */
    public void setCone(int base, int rim) {
        this.coneBase = base;
        this.coneRim = Math.max(0, rim);
        setChanged();
    }

    /**
     * Traces the live vent mouth from the chamber via {@link VentPathfinder}, caching the result
     * for the per-tick jet. {@code active} (erupting) lets the trace breach/reroute obstructions;
     * otherwise it only reports where the vent is currently blocked.
     */
    private BlockPos resolveMouth(ServerLevel level, BlockPos pos, boolean active) {
        // Ceiling: fixed once, from the real ground (TerrainProbe) plus a short chimney. A live
        // WORLD_SURFACE read would chase its own sinter tower upward and count tree canopy as ground.
        if (ventMouthY == UNKNOWN_MOUTH_Y) {
            ventMouthY = probedCeiling(level, pos);
            setChanged();
        } else if (ventTopY == UNKNOWN_MOUTH_Y) {
            // Old stamps may be tree-inflated; re-measure only while the vent has bored nothing.
            int probed = probedCeiling(level, pos);
            // A cone laid at generation stands its rim over the ground: the vent opens at the rim's top.
            if (ventMouthY > probed + 1 + coneRim) {
                ventMouthY = probed;
                setChanged();
            }
        }
        int ceilingY = ventMouthY;
        // Resume from the frontier we last bored to, not the core - so the per-second rise cap in
        // VentPathfinder limits NEW upward progress and the vent climbs gradually. First time, start
        // at the top of the sealed chamber (the natural rock cap is right above it).
        int startY = ventTopY != UNKNOWN_MOUTH_Y
                ? ventTopY
                : pos.getY() + GeyserConfig.CHAMBER_TARGET_HEIGHT.get();
        // No boring while the ground overhead is still moving; the bored column is left as it is.
        boolean bore = active
                && !com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(level, pos);
        // Only the existing once-per-second trace checks covers. Preplay and residual steam may
        // lift a loose lid, but keep passive tracing and all of the cycle's timing unchanged.
        boolean weakPlay = !active && !drawnSilent && !GeothermalTurbineBlockEntity.capsVent(level, pos, ventMouthY)
                && !com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(level, pos)
                && (steamLeft > 0 || phase == Phase.PRESSURIZING
                && (naturalCycle || pressure >= GeyserConfig.PRESSURE_ERUPTION_THRESHOLD.get() * 0.5));
        double plugStrength = bore ? 1.0 : weakPlay ? com.jeladastudios.ftsgeology.eruption.PlugRules.STEAM_FORCE : 0.0;
        BlockPos mouth = VentPathfinder.trace(level, pos, startY, ceilingY, pressure, bore,
                com.jeladastudios.ftsgeology.eruption.GeyserClass.of(magnitude), plugStrength);
        if (bore && (ventTopY == UNKNOWN_MOUTH_Y || mouth.getY() > ventTopY)) {
            ventTopY = mouth.getY(); // advance the frontier so next second resumes here
        }
        this.currentMouth = mouth;
        return mouth;
    }

    /** Where the vent may open: the real ground over the core plus a short chimney. */
    private static int probedCeiling(ServerLevel level, BlockPos pos) {
        int g = StepClear.bareY(level, pos.getX(), pos.getZ());
        if (g == Integer.MIN_VALUE) {
            g = level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ());
        }
        return g + SURFACE_CHIMNEY_HEIGHT;
    }

    /** Last-resolved mouth for per-tick use; resolves passively on first access if needed. */
    private BlockPos cachedMouth(ServerLevel level, BlockPos pos) {
        return currentMouth != null ? currentMouth : resolveMouth(level, pos, false);
    }

    /**
     * Seconds of warning before an eruption at the least: a chamber that has filled while it rested is over the
     * threshold from its first second at the boil.
     */
    private static final int WARNING_SECONDS = 20;
    /** Leave room for the packet's conversion to ticks and its heartbeat grace without wrapping the age. */
    private static final int MAX_WARNING_SECONDS = Integer.MAX_VALUE / 20 - BEAT_TICKS * 2;
    private int warningSeconds;

    private int minimumPreplaySeconds() {
        return naturalCycle ? GeyserTiming.preplaySeconds(worldPosition.asLong(), magnitude) : WARNING_SECONDS;
    }

    /**
     * Stamps how the core was made without consuming the world's placement dice. Natural systems start hot but at
     * rest, with their own first quiet wait; command and player cores retain the cold, unprimed heating start.
     * Called after the system is assembled, so the chamber, mouth and size are already assigned.
     */
    public void initialiseCycle(boolean natural) {
        naturalCycle = natural;
        cycleOriginKnown = true;
        if (natural && !primed && eruptionCount == 0 && phase == Phase.HEATING && tickCount == 0) {
            temperatureC = Math.max(20.0, GeyserConfig.MAX_TEMPERATURE_C.get() - 1.0);
            phase = Phase.COOLING;
            // The first thermodynamic tick may be less than a second away. Round up so the entire minimum is owed.
            cooldownTimer = GeyserTiming.firstWaitSeconds(worldPosition.asLong(), magnitude) + 1;
            warningSeconds = 0;
            latentSteam = 0.0;
            pressure = 0.0;
            primed = true;
        }
        setChanged();
    }

    /**
     * Older NBT has no provenance. A stamped mouth identifies an assembled system; an emergent rig or an unstamped
     * core block stays player-built. Only a cold, never-surveyed, never-erupted natural core receives the first wait.
     * An older stamped command system has the same NBT as a natural one and follows this same migration.
     */
    private void migrateCycleOrigin() {
        if (cycleOriginKnown) return;
        // Only a core that has never run is taken for a natural one: a core placed from the item or by an older
        // command that has already ticked has a stamped mouth too, and keeps the configured cooldown it ran by.
        boolean neverRun = eruptionCount == 0 && phase == Phase.HEATING && temperatureC <= 20.0 && latentSteam == 0.0
                && chamberCells == null;
        naturalCycle = !emergent && ventMouthY != UNKNOWN_MOUTH_Y && neverRun;
        cycleOriginKnown = true;
        if (naturalCycle && !primed) initialiseCycle(true);
        setChanged();
    }

    /** Seconds a geyser stays recharging at most, and how long this one has. */
    private static final int RECHARGE_MOST_SECONDS = 300;
    private int rechargeSeconds;

    /** Blocks the wells round a natural geyser may draw its water down before it only steams. */
    private static final double DRAWN_SILENT = 3.0;
    /** Drawn down past that at the last look, once every five seconds. */
    private boolean drawnSilent;

    /** Blocks the wells round this geyser have drawn the water it refills from down by. */
    private double drawnDown(ServerLevel level) {
        return com.jeladastudios.ftsgeology.hydrology.Aquifer.drawdown(level, worldPosition.getX() + 0.5, worldPosition.getZ() + 0.5);
    }

    /** The water a full eruption of this geyser's class plays, ticks: its class's, by the config, under the cap. */
    private int fullEruptionTicks() {
        return Math.min((int) Math.round(GeyserClass.waterTicks(magnitude)
                        * GeyserConfig.ERUPTION_TICKS_PER_MAGNITUDE.get() / 200.0),
                GeyserConfig.WATER_SPOUT_MAX_TICKS.get());
    }

    private void enterCooldown(ServerLevel level) {
        phase = Phase.COOLING;
        if (naturalCycle) {
            cooldownTimer = GeyserTiming.intervalSeconds(worldPosition.asLong(), magnitude, eruptionCount,
                    spoutTicks, fullEruptionTicks(), GeyserConfig.GEYSER_INTERVAL_SCALE.get());
        } else {
            int min = GeyserConfig.COOLDOWN_TICKS_MIN.get();
            int max = GeyserConfig.COOLDOWN_TICKS_MAX.get();
            cooldownTimer = min + level.random.nextInt(Math.max(1, max - min));
        }
        // A natural geyser refills from the water in the ground: drawn down by the wells round it, it takes the longer.
        if (!emergent) this.cooldownTimer = (int) Math.min(Integer.MAX_VALUE / 2, cooldownTimer * (1.0 + drawnDown(level)));
        // And by how much water the ground has: sooner after a wet spell, slower in a drought (see SoilWater.springFlow).
        if (!emergent) {
            double q = com.jeladastudios.ftsgeology.hydrology.SoilWater.springFlow(level, worldPosition.getX(), worldPosition.getZ());
            this.cooldownTimer = (int) Math.min(Integer.MAX_VALUE / 2, cooldownTimer * Math.max(0.6, Math.min(2.5, 1.0 / (0.35 + 0.65 * q))));
        }
        // What a quake did to its plumbing, easing back over its eruptions.
        this.cooldownTimer = (int) Math.min(Integer.MAX_VALUE / 2, cooldownTimer * intervalFactor);
        if (naturalCycle) {
            cooldownTimer = GeyserTiming.quietSeconds(cooldownTimer, eruptionTicks, rechargeSeconds,
                    minimumPreplaySeconds());
        }
        cooldownUnrest = nearbyUnrest;
        cooldownTimer = yellowstoneProgress >= 0 ? yellowstoneQuiet(cooldownTimer)
                : GeyserUnrest.cooldown(cooldownTimer, worldPosition.asLong(), cooldownUnrest);
        cooldownDivisor = yellowstoneProgress >= 0
                ? com.jeladastudios.ftsgeology.volcano.preview.YellowstoneGeyserRules.divisor(yellowstoneProgress)
                : 1.0 / GeyserUnrest.waitFactor(cooldownUnrest);
        intervalFactor = 1.0 + (intervalFactor - 1.0) * 0.97;
        this.latentSteam = 0.0;
        this.pressure = 0.0;
    }

    /**
     * Yellowstone wakes cooling geysers in staggered steps, including their first natural wait.
     * Elsewhere the existing volcanic response and quiet-world dice remain unchanged.
     */
    private void respondToUnrest(ServerLevel level) {
        if (yellowstoneProgress >= 0) {
            int step = (int) Math.floor(yellowstoneProgress * 20);
            // A new manual window may start while this core still remembers the previous one.
            if (step < unrestStep || pendingUnrestStep > step) unrestStep = pendingUnrestStep = -1;
            if (step > unrestStep && pendingUnrestStep < 0) {
                pendingUnrestStep = step;
                unrestKickAt = level.getGameTime() + 20L * com.jeladastudios.ftsgeology.volcano.preview.YellowstoneGeyserRules.delay(worldPosition.asLong(), step);
            }
            if (pendingUnrestStep >= 0 && level.getGameTime() >= unrestKickAt) {
                // The wait as it would be with no unrest: the cut it was given undone, by what that cut divided it by.
                double undo = Double.isNaN(cooldownDivisor) ? 1.0 / GeyserUnrest.waitFactor(cooldownUnrest) : cooldownDivisor;
                int baseline = (int) Math.min(Integer.MAX_VALUE / 2, Math.ceil(cooldownTimer * undo));
                int cut = yellowstoneQuiet(baseline);
                if (cut < cooldownTimer) {
                    cooldownTimer = cut;
                    cooldownDivisor = com.jeladastudios.ftsgeology.volcano.preview.YellowstoneGeyserRules.divisor(yellowstoneProgress);
                }
                cooldownUnrest = nearbyUnrest;
                unrestStep = pendingUnrestStep;
                pendingUnrestStep = -1;
            }
            return;
        }
        unrestStep = pendingUnrestStep = -1;
        if (naturalCycle && eruptionCount == 0 || nearbyUnrest <= cooldownUnrest) return;
        if (level.random.nextDouble() >= GeyserUnrest.cutChance(nearbyUnrest)) return;
        cooldownTimer = GeyserUnrest.remaining(cooldownTimer, worldPosition.asLong(), cooldownUnrest, nearbyUnrest);
        cooldownUnrest = nearbyUnrest;
    }

    /** Preserve the full preplay even if it alone exceeds the target interval. */
    private int yellowstoneQuiet(int baseline) {
        return com.jeladastudios.ftsgeology.volcano.preview.YellowstoneGeyserRules.quiet(baseline, worldPosition.asLong(),
                yellowstoneProgress, com.jeladastudios.ftsgeology.volcano.preview.YellowstoneUnrest.oldFaithful(worldPosition),
                minimumPreplaySeconds() + (eruptionTicks + 19) / 20 + rechargeSeconds);
    }

    /**
     * How much longer, or shorter, than its own the time between eruptions has been since a quake shook the geyser's
     * plumbing. Earthquakes open some of a geyser's cracks and close others: Old Faithful's interval lengthened after
     * the Hebgen Lake quake of 1959 and again after Borah Peak in 1983, while other geysers in the basin woke up.
     */
    private double intervalFactor = 1.0;

    /** A quake shook the ground here this hard (intensity): the plumbing shifts, and a hard enough jolt sets it off. */
    public void shaken(ServerLevel level, double intensity) {
        if (intensity < 4.5 || emergent) return;
        double f = Math.exp(level.random.nextGaussian() * 0.25 * (intensity - 4.0));
        intervalFactor = Math.max(0.4, Math.min(2.5, intervalFactor * f));
        if (intensity >= 6.0 && phase == Phase.COOLING && !(naturalCycle && eruptionCount == 0)) {
            cooldownTimer = Math.min(cooldownTimer, 40 + level.random.nextInt(200));
        }
        setChanged();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("geyser at {} shaken at intensity {}: its interval now {} of its own",
                worldPosition, String.format(java.util.Locale.ROOT, "%.1f", intensity), String.format(java.util.Locale.ROOT, "%.2f", intervalFactor));
    }

    // === Accessors used by EruptionHandler ==================================

    public Phase getPhase() { return phase; }
    public double getPressure() { return pressure; }
    public double getTemperatureC() { return temperatureC; }
    public int getMagnitude() { return magnitude; }
    public int getEruptionTicks() { return eruptionTicks; }
    public double getWaterVolume() { return waterVolume; }
    public double getRoomVolume() { return roomVolume; }
    public double getHeatWeight() { return cachedHeatWeight; }
    public int getVentMouthYRaw() { return ventMouthY; }
    public int getVentTopY() { return ventTopY; }
    public int getTickCount() { return tickCount; }
    public int getSpoutTicks() { return spoutTicks; }
    public int getEruptionTargetTicks() { return eruptionTargetTicks; }
    public int getSteamLeft() { return steamLeft; }
    public int getEruptionCount() { return eruptionCount; }
    public double getLatentSteam() { return latentSteam; }
    /** Loaded seconds still to wait while {@link Phase#COOLING}. */
    public int getCooldownSeconds() { return cooldownTimer; }
    /** Seconds of preplay so far while {@link Phase#PRESSURIZING}, and the least this geyser plays before it goes. */
    public int getWarningSeconds() { return warningSeconds; }
    public int getPreplaySeconds() { return minimumPreplaySeconds(); }
    public boolean isNaturalCycle() { return naturalCycle; }
    /** What quakes have done to its interval, times its own. */
    public double getIntervalFactor() { return intervalFactor; }
    /** Whether the wells round it have drawn its water down so far that it only steams. */
    public boolean isDrawnSilent() { return drawnSilent; }
    /** Game time of the last eruption's onset ({@link Long#MIN_VALUE} for none seen), and the ticks before it from the one before (-1: not known). */
    public long getLastEruptionAt() { return lastEruptionAt; }
    public long getLastInterval() { return lastInterval; }
    public void setEmergent(boolean e) { this.emergent = e; setChanged(); }

    /** Whether a player built this one (water over rock over lava), not the world. */
    public boolean isEmergent() { return emergent; }

    /** Whether this geyser sends no steam at all: dead under a caldera or a crater, or a player's rig switched off. */
    public boolean turbineDead() {
        return quenched || retired || emergent && !GeyserConfig.EMERGENT_ENABLED.get();
    }

    /**
     * The share of its full steam this geyser sends through a turbine capping it, 0 to 1
     * ({@link TurbineOutput#steamShare}): its pressure over what its chamber holds, capped, at the hottest it gets. None
     * while it lies dead under a caldera or a volcano's crater, nor for a player's rig while those are switched off:
     * its tick stops for all three, and its heat and pressure would otherwise stand frozen at the last they read.
     */
    public double turbineSteamShare() {
        if (turbineDead()) return 0.0;
        return TurbineOutput.steamShare(pressure, temperatureC, waterVolume, roomVolume,
                GeyserConfig.BOILING_POINT_C.get(), GeyserConfig.MAX_TEMPERATURE_C.get());
    }

    /** Assigned once at generation time. Clamped to [{@link #MIN_MAGNITUDE}, {@link #MAX_MAGNITUDE}]. */
    public void setMagnitude(int m) {
        this.magnitude = Mth.clamp(m, MIN_MAGNITUDE, MAX_MAGNITUDE);
        invalidateChamberCache(); // extent depends on magnitude; force a re-survey
        setChanged();
    }


    /**
     * The core whose vent opens just under or at this spot, or null: its axis within {@link #CAP_REACH} blocks, its
     * mouth no more than {@link #CAP_BELOW} blocks over the spot nor {@link #CAP_ABOVE} under it.
     */
    public static GeyserCoreBlockEntity under(ServerLevel level, BlockPos top) {
        long[] cores;
        synchronized (LOADED) {
            LongOpenHashSet all = LOADED.get(level.dimension());
            if (all == null || all.isEmpty()) return null;
            cores = all.toLongArray();
        }
        GeyserCoreBlockEntity best = null;
        int bestD = Integer.MAX_VALUE;
        for (long l : cores) {
            BlockPos p = BlockPos.of(l);
            int dx = Math.abs(p.getX() - top.getX()), dz = Math.abs(p.getZ() - top.getZ());
            if (dx > CAP_REACH || dz > CAP_REACH || p.getY() >= top.getY()) continue;
            if (!(level.getBlockEntity(p) instanceof GeyserCoreBlockEntity core)) continue;
            int mouth = core.ventMouthY;
            if (mouth == UNKNOWN_MOUTH_Y || top.getY() < mouth - CAP_BELOW || top.getY() > mouth + CAP_ABOVE) continue;
            if (dx + dz < bestD) {
                bestD = dx + dz;
                best = core;
            }
        }
        return best;
    }

    /**
     * The loaded core nearest a column within {@code radius} blocks across, or null: for the live panel, from the set of
     * loaded cores, no blocks read but the cores' own.
     */
    public static GeyserCoreBlockEntity nearest(ServerLevel level, int x, int z, int radius) {
        long[] cores;
        synchronized (LOADED) {
            LongOpenHashSet all = LOADED.get(level.dimension());
            if (all == null || all.isEmpty()) return null;
            cores = all.toLongArray();
        }
        GeyserCoreBlockEntity best = null;
        long bestD = (long) radius * radius;
        for (long l : cores) {
            BlockPos p = BlockPos.of(l);
            long dx = p.getX() - x, dz = p.getZ() - z;
            if (dx * dx + dz * dz > bestD) continue;
            if (!(level.getBlockEntity(p) instanceof GeyserCoreBlockEntity core) || core.isRemoved()) continue;
            bestD = dx * dx + dz * dz;
            best = core;
        }
        return best;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!(level instanceof ServerLevel)) return;
        synchronized (LOADED) {
            LOADED.computeIfAbsent(level.dimension(), k -> new LongOpenHashSet()).add(worldPosition.asLong());
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        forget();
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        forget();
    }

    private void forget() {
        if (!(level instanceof ServerLevel)) return;
        synchronized (LOADED) {
            LongOpenHashSet all = LOADED.get(level.dimension());
            if (all != null) all.remove(worldPosition.asLong());
        }
    }

    /** Whether a loaded core's vent lies within {@code radius} blocks, across the ground, of a column. */
    public static boolean anyWithin(ServerLevel level, int x, int z, int radius) {
        synchronized (LOADED) {
            LongOpenHashSet all = LOADED.get(level.dimension());
            if (all == null) return false;
            long r2 = (long) radius * radius;
            for (long l : all) {
                long dx = BlockPos.getX(l) - x, dz = BlockPos.getZ(l) - z;
                if (dx * dx + dz * dz <= r2) return true;
            }
        }
        return false;
    }

    /** Forgets every core: the server is going down, and the next may be another world. */
    public static void clearAll() {
        synchronized (LOADED) {
            LOADED.clear();
        }
    }

    /** Stamped once at generation when the surface shaft is carved. */
    public void setVentMouthY(int y) {
        this.ventMouthY = y;
        setChanged();
    }

    /**
     * Stamped at generation where the whole pipe was laid with the geyser (NATURAL_PIPES): the vent's trace starts at the
     * pipe's top, under the mouth, as it would once it had bored that far.
     */
    public void setVentTopY(int y) {
        this.ventTopY = y;
        setChanged();
    }

    /** Records the secondary-fumarole positions produced by the branching-vent carver. */
    public void setFumaroleTips(List<BlockPos> tips) {
        long[] arr = new long[tips.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = tips.get(i).asLong();
        }
        this.fumaroleTips = arr;
        setChanged();
    }

    // === Persistence ========================================================

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putDouble("Temperature", temperatureC);
        if (quenched) tag.putBoolean("Quenched", true);
        if (retired) tag.putBoolean("Retired", true);
        if (cleared) tag.putBoolean("Cleared", true);
        tag.putDouble("WaterVolume", waterVolume);
        tag.putDouble("RoomVolume", roomVolume);
        tag.putDouble("Pressure", pressure);
        tag.putDouble("LatentSteam", latentSteam);
        tag.putInt("Phase", phase.ordinal());
        tag.putInt("EruptionCount", eruptionCount);
        if (lastEruptionAt != Long.MIN_VALUE) tag.putLong("LastEruptionAt", lastEruptionAt);
        if (lastInterval > 0) tag.putLong("LastInterval", lastInterval);
        tag.putInt("CooldownTimer", cooldownTimer);
        tag.putDouble("CooldownUnrest", cooldownUnrest);
        tag.putInt("UnrestStep", unrestStep);
        tag.putInt("PendingUnrestStep", pendingUnrestStep);
        tag.putLong("UnrestKickAt", unrestKickAt);
        if (!Double.isNaN(cooldownDivisor)) tag.putDouble("CooldownDivisor", cooldownDivisor);
        // Keep an unknown old origin unknown if the chunk is saved before its first server tick.
        if (cycleOriginKnown) tag.putBoolean("NaturalCycle", naturalCycle);
        tag.putBoolean("Primed", primed);
        tag.putInt("WarningSeconds", warningSeconds);
        tag.putInt("RechargeSeconds", rechargeSeconds);
        tag.putDouble("IntervalFactor", intervalFactor);
        tag.putInt("Magnitude", magnitude);
        tag.putInt("EruptionTargetTicks", eruptionTargetTicks);
        tag.putInt("EruptionTicks", eruptionTicks);
        if (spoutTicks > 0) tag.putInt("SpoutTicks", spoutTicks);
        if (steamLeft > 0) tag.putInt("SteamLeft", steamLeft);
        if (coneBase != UNKNOWN_CONE) tag.putInt("ConeBase", coneBase);
        if (coneRim > 0) tag.putInt("ConeRim", coneRim);
        if (ventMouthY != UNKNOWN_MOUTH_Y) {
            tag.putInt("VentMouthY", ventMouthY);
        }
        if (ventTopY != UNKNOWN_MOUTH_Y) {
            tag.putInt("VentTopY", ventTopY);
        }
        tag.putBoolean("Emergent", emergent);
        if (fumaroleTips.length > 0) {
            tag.putLongArray("FumaroleTips", fumaroleTips);
        }
        if (!spilledWater.isEmpty()) {
            tag.putLongArray("SpilledWater", spilledWater.toLongArray());
        }
        if (chamberCells != null) {
            tag.putLongArray("ChamberCells", chamberCells);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        temperatureC = tag.getDouble("Temperature");
        quenched = tag.getBoolean("Quenched");
        retired = tag.getBoolean("Retired");
        cleared = tag.getBoolean("Cleared");
        waterVolume = tag.getDouble("WaterVolume");
        roomVolume = Math.max(1.0, tag.getDouble("RoomVolume"));
        pressure = tag.getDouble("Pressure");
        latentSteam = tag.getDouble("LatentSteam");
        phase = Phase.values()[Math.floorMod(tag.getInt("Phase"), Phase.values().length)];
        eruptionCount = tag.getInt("EruptionCount");
        lastEruptionAt = tag.contains("LastEruptionAt") ? tag.getLong("LastEruptionAt") : Long.MIN_VALUE;
        lastInterval = tag.contains("LastInterval") ? tag.getLong("LastInterval") : -1;
        cooldownTimer = tag.getInt("CooldownTimer");
        cooldownUnrest = GeyserUnrest.clamp(tag.getDouble("CooldownUnrest"));
        nearbyUnrest = 0.0;
        yellowstoneProgress = -1;
        unrestStep = tag.contains("UnrestStep") ? tag.getInt("UnrestStep") : -1;
        pendingUnrestStep = tag.contains("PendingUnrestStep") ? tag.getInt("PendingUnrestStep") : -1;
        unrestKickAt = tag.getLong("UnrestKickAt");
        cooldownDivisor = tag.contains("CooldownDivisor") ? tag.getDouble("CooldownDivisor") : Double.NaN;
        cycleOriginKnown = tag.contains("NaturalCycle");
        naturalCycle = tag.getBoolean("NaturalCycle");
        primed = tag.getBoolean("Primed");
        warningSeconds = Mth.clamp(tag.getInt("WarningSeconds"), 0, MAX_WARNING_SECONDS);
        rechargeSeconds = Math.max(0, tag.getInt("RechargeSeconds"));
        intervalFactor = tag.contains("IntervalFactor") ? tag.getDouble("IntervalFactor") : 1.0;
        magnitude = tag.contains("Magnitude")
                ? Mth.clamp(tag.getInt("Magnitude"), MIN_MAGNITUDE, MAX_MAGNITUDE)
                : MIN_MAGNITUDE;
        eruptionTargetTicks = tag.getInt("EruptionTargetTicks");
        eruptionTicks = tag.getInt("EruptionTicks");
        spoutTicks = tag.getInt("SpoutTicks");
        steamLeft = tag.getInt("SteamLeft");
        coneBase = tag.contains("ConeBase") ? tag.getInt("ConeBase") : UNKNOWN_CONE;
        coneRim = tag.getInt("ConeRim");
        ventMouthY = tag.contains("VentMouthY") ? tag.getInt("VentMouthY") : UNKNOWN_MOUTH_Y;
        ventTopY = tag.contains("VentTopY") ? tag.getInt("VentTopY") : UNKNOWN_MOUTH_Y;
        emergent = tag.getBoolean("Emergent");
        fumaroleTips = tag.contains("FumaroleTips") ? tag.getLongArray("FumaroleTips") : new long[0];
        spilledWater.clear();
        if (tag.contains("SpilledWater")) {
            for (long key : tag.getLongArray("SpilledWater")) spilledWater.add(key);
        }
        chamberCells = tag.contains("ChamberCells") ? tag.getLongArray("ChamberCells") : null;
    }
}
