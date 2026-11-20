package com.jeladastudios.ftsgeology.blockentity;

import com.jeladastudios.ftsgeology.block.GeothermalTurbineBlock;
import com.jeladastudios.ftsgeology.compat.CrankDrive;
import com.jeladastudios.ftsgeology.compat.ElectrodynamicsPower;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.EnergyStorage;
import net.minecraftforge.energy.IEnergyStorage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A geothermal turbine: steam from a well under it turns it, and it pushes Forge Energy into whatever is beside it or
 * on top of it. What it makes is read off the ground, the way a real plant is sited: it stands on a string of
 * {@link com.jeladastudios.ftsgeology.block.WellCasingBlock well casing}, and what counts is where the string ends.
 * The well has to reach a hot water reservoir of the mod's own -- a hot spring's bed, a spring's or a geyser's deep
 * chamber, a steam vent, a mud pot -- and the heat round its foot (the reservoir's magma bed above all) sets how hard
 * the turbine runs. A short well beside a pool reaches the pool's own bed and runs part way; a deep one bored down to
 * the chamber a spring or a geyser rises from runs flat out. Lava poured down a hole is not a reservoir: there is no
 * water there to make steam of. Where the foot reaches a hot spring's own chamber, the spring's age counts too: a
 * bare vent only just come up to daylight gives a fifth of what a spring that has finished growing gives.
 *
 * <p>A geyser's own vent is a well already: a turbine set on it caps the geyser, which stops erupting and sends its
 * steam through the turbine instead, with no casing needed, as much as the geyser has: a small one gives what a well at
 * full heat gives, an Old Faithful three times that (turbineLargestGeyserFactor), and less while its chamber is still
 * heating, nothing under the boil ({@link TurbineOutput}). It caps the geyser even then, so a cold geyser does not
 * erupt through a turbine that has stopped turning.</p>
 *
 * <p>Turbines close together draw on one reservoir and share it, and the same well away from the plate boundaries and
 * plumes that make geothermal ground runs weaker.</p>
 *
 * <p>Where Create is installed, a crankshaft set on its top (and only there: the rotor turns about the upright) takes
 * the work as rotation instead, as it does from a gas engine ({@link CrankDrive}). The shaft and the FE come out of one
 * store and the shaft is paid first: what it asked for is held back, the neighbours that take FE get what is over, and
 * the top, with the crank on it, gives no FE. So the stress the network is offered always has steam behind it.</p>
 */
public class GeothermalTurbineBlockEntity extends BlockEntity implements CrankDrive {

    /** How far round a well's foot the reservoir is read, either way. */
    public static final int FOOT = 2;
    /** Heat that runs a turbine flat out: a reservoir's magma bed, or a pool's beds and more. */
    public static final double HEAT_FULL = 8.0;
    /** How far apart two turbines have to stand before they stop sharing a reservoir. */
    private static final int SHARE_RADIUS = 8;
    /** Ticks between two readings of the ground: the reservoir does not change from one tick to the next. */
    private static final int SURVEY_EVERY = 100;
    private static final int CAPACITY = 50_000;
    /** How fast the rotor turns at each step of power, in degrees a tick, and how quickly it gets there. */
    private static final float SPIN_PER_POWER = 6.0f, SPIN_UP = 0.04f;
    /** Ticks without a draw after which a crankshaft on top counts as gone, and nothing more is held back for it. */
    private static final int SHAFT_GRACE = 2;

    /**
     * Where the turbines drawing on a reservoir are, per dimension, for sharing: one stood beside a well with no
     * well of its own draws nothing and takes nothing from it. Kept as each reads its ground, emptied as they go.
     */
    private static final Map<ResourceKey<Level>, LongOpenHashSet> PLACED = new HashMap<>();
    /**
     * Of those, the ones making anything now, per dimension: only these share a reservoir. A turbine capping a geyser
     * still under the boil stays in {@link #PLACED}, so the geyser stays capped, but takes no share of a hot well
     * beside it for steam it has not got. Kept under the lock of {@link #PLACED}.
     */
    private static final Map<ResourceKey<Level>, LongOpenHashSet> MAKING = new HashMap<>();

    /**
     * Only ever filled from inside: nothing else can put energy into a turbine. What leaves it in one call, pushed by
     * the turbine or drawn by a neighbour that pulls, is capped at {@link TurbineOutput#pushLimit} of what it makes, so
     * a puller cannot empty the whole store in one go. What a crankshaft on top asked for on its last draw is held back
     * from all of them: they see only what is over it, and the shaft takes its share straight from the store.
     */
    private static final class Buffer extends EnergyStorage {
        /** What the shaft asked for on its last draw, held back from everything else. */
        int reserve;

        Buffer() {
            super(CAPACITY, 0, TurbineOutput.PUSH_FLOOR);
        }

        void set(int amount) {
            energy = Math.max(0, Math.min(capacity, amount));
        }

        /** What may leave for anything but the shaft. */
        int spare() {
            return TurbineOutput.spare(energy, reserve);
        }

        /** Sets what is spare, the part held back for the shaft left as it is. */
        void setSpare(int amount) {
            set(Math.max(0, amount) + (energy - spare()));
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return super.extractEnergy(Math.min(maxExtract, spare()), simulate);
        }

        /** The most that may leave in one call. */
        void limit(int most) {
            maxExtract = Math.max(0, most);
        }
    }

    private final Buffer energy = new Buffer();
    private final LazyOptional<IEnergyStorage> handle = LazyOptional.of(() -> energy);
    /**
     * The same store as Electrodynamics' electricity, where it is installed: its wires take nothing else. They see only
     * what is spare, so they cannot take what is held back for a shaft.
     */
    private final LazyOptional<Object> volts = ElectrodynamicsPower.generator(energy::spare, () -> CAPACITY,
            energy::setSpare, this::setChanged);

    /** What the ground under it gives, before sharing, and what it made on the last tick after sharing. */
    private int well;
    private double heat;
    private boolean reservoir;
    /** Whether it stands capping a geyser's vent rather than on a well of its own. */
    private boolean onGeyser;
    private double region = 1.0;
    private int perTick;
    private int sharing = 1;
    private int nextSurvey;
    /** The geyser it caps: its magnitude (0 for none), how many wells its size is worth, and the share of its steam now. */
    private int geyserMagnitude;
    private double geyserFactor = 1.0, geyserSteam;
    /** Whether the capped geyser is the world's own (not a player's rig), and whether it is dead; both for the report. */
    private boolean geyserNatural, geyserDead;
    /** The spring whose chamber the well's foot reaches: its stage and last stage (-1 for none), and what that gives. */
    private int springStage = -1, springMax = -1;
    private double springShare = 1.0;
    /** A crankshaft on top: what it asked for and got on the tick it last drew, and that tick. */
    private int shaftAsk, shaftTook;
    private long shaftAt = TurbineOutput.SHAFT_NEVER;

    /** The rotor, on the client only: its angle now and a tick ago, and how fast it is turning. */
    private float spin, spinO, speed;

    public GeothermalTurbineBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.GEOTHERMAL_TURBINE.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, GeothermalTurbineBlockEntity be) {
        if (!(level instanceof ServerLevel server)) return;
        if (--be.nextSurvey <= 0) {
            be.nextSurvey = SURVEY_EVERY;
            be.survey(server);
        }
        int made = Math.min(be.perTick, CAPACITY - be.energy.getEnergyStored());
        if (made > 0) {
            be.energy.set(be.energy.getEnergyStored() + made);
            be.setChanged();
        }
        // The shaft is paid first: what it asked for is kept back from the FE that leaves now, for its next draw.
        be.energy.reserve = TurbineOutput.reserve(be.shaftCoupled(), be.shaftAsk, CAPACITY);
        be.push(level, pos);
        int power = be.power();
        if (state.getValue(GeothermalTurbineBlock.POWER) != power) {
            level.setBlock(pos, state.setValue(GeothermalTurbineBlock.POWER, power), Block.UPDATE_CLIENTS);
        }
    }

    /** Turns the rotor: it spins up to the speed its power sets over a couple of seconds, and coasts down to rest. */
    public static void clientTick(Level level, BlockPos pos, BlockState state, GeothermalTurbineBlockEntity be) {
        float target = state.getValue(GeothermalTurbineBlock.POWER) * SPIN_PER_POWER;
        be.speed += (target - be.speed) * SPIN_UP;
        if (target == 0 && be.speed < 0.05f) be.speed = 0;
        be.spinO = be.spin;
        be.spin += be.speed;
        if (be.spin >= 360f) {
            be.spin -= 360f;
            be.spinO -= 360f;
        }
    }

    /** The rotor's angle between the last tick and this one, in degrees, for the renderer. */
    public float spin(float partialTick) {
        return Mth.lerp(partialTick, spinO, spin);
    }

    /** The step of power the block state shows: 0 stood still, 1 to 3 by thirds of what one turbine can make. */
    private int power() {
        if (perTick <= 0) return 0;
        double f = perTick / (double) Math.max(1, GeyserConfig.TURBINE_MAX_FE.get());
        return f < 1.0 / 3.0 ? 1 : f < 2.0 / 3.0 ? 2 : 3;
    }

    /** Follows the well down to its foot, reads the reservoir there, and how many turbines share it. */
    private void survey(ServerLevel level) {
        BlockPos.MutableBlockPos at = worldPosition.mutable();
        int depth = 0;
        int most = GeyserConfig.TURBINE_WELL_DEPTH.get();
        while (depth < most) {
            at.move(Direction.DOWN);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, at) || !level.getBlockState(at).is(ModBlocks.WELL_CASING.get())) break;
            depth++;
        }
        well = depth;
        // What the last reading found, cleared first, so none of it outlives the ground it was read off.
        geyserMagnitude = 0;
        geyserFactor = 1.0;
        geyserSteam = 0.0;
        geyserNatural = false;
        geyserDead = false;
        springStage = -1;
        springMax = -1;
        springShare = 1.0;
        double h = 0;
        boolean found = false;
        GeyserCoreBlockEntity geyser = depth == 0 ? GeyserCoreBlockEntity.under(level, worldPosition) : null;
        onGeyser = geyser != null;
        if (onGeyser) {
            // The geyser's vent is the well, bored to its chamber on its magma bed. It counts as reached even while the
            // geyser is cold, so the turbine keeps it capped; what it makes is the geyser's size and steam, below.
            well = worldPosition.getY() - geyser.getBlockPos().getY();
            h = HEAT_FULL;
            found = true;
            geyserMagnitude = geyser.getMagnitude();
            // A player's rig (water over lava) is worth one well whatever its tank: the size is for the world's plumbing.
            geyserFactor = geyser.isEmergent() ? 1.0 : TurbineOutput.sizeFactor(geyserMagnitude,
                    GeyserCoreBlockEntity.MIN_MAGNITUDE, GeyserCoreBlockEntity.MAX_MAGNITUDE,
                    GeyserConfig.TURBINE_GEYSER_FACTOR.get());
            geyserSteam = geyser.turbineSteamShare();
            geyserNatural = !geyser.isEmergent();
            geyserDead = geyser.turbineDead();
        }
        if (depth > 0) {
            // Round the open foot of the string: the block under its last length, and two either way.
            Foot foot = readFoot(level, worldPosition.getX(), worldPosition.getY() - depth - 1, worldPosition.getZ());
            h = foot.heat();
            if (foot.reservoir()) found = true;
            if (foot.springMax() >= 0) {
                springStage = foot.springStage();
                springMax = foot.springMax();
                springShare = foot.springShare();
            }
        }
        heat = h;
        reservoir = found;
        drawing(level, reservoir && heat > 0);
        var fit = GeothermalSuitability.at(level, worldPosition.getX(), worldPosition.getZ());
        region = 0.35 + 0.65 * Math.max(fit.hotSpring(), fit.geyser());
        int max = GeyserConfig.TURBINE_MAX_FE.get(), min = GeyserConfig.TURBINE_MIN_FE.get();
        double full = 0;
        if (onGeyser) full = max * TurbineOutput.geyserShare(geyserFactor, geyserSteam, geyserNatural, geyserDead) * region;
        else if (reservoir && heat > 0) full = TurbineOutput.wellFe(heat, min, max, HEAT_FULL) * region * springShare;
        making(level, full > 0);
        sharing = neighbours(level);
        int now = TurbineOutput.shared(full, sharing);
        if (now != perTick) setChanged();
        perTick = now;
        energy.limit(TurbineOutput.pushLimit(perTick));
    }

    /**
     * What the ground round a well's foot holds: the heat of its blocks, whether one of them is a reservoir, and the
     * most grown of the springs whose chamber it reaches (stage and last stage -1, share 1, where it reaches none).
     */
    public record Foot(double heat, boolean reservoir, int springStage, int springMax, double springShare) {}

    /**
     * Reads the ground round a well's open foot at fx, fy, fz, {@link #FOOT} blocks either way (125 blocks), only in
     * chunks that are in: what a turbine and a heat exchanger on a well both go by.
     */
    public static Foot readFoot(ServerLevel level, int fx, int fy, int fz) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        double h = 0, bestSpring = -1, share = 1.0;
        boolean found = false;
        int stage = -1, max = -1;
        for (int dx = -FOOT; dx <= FOOT; dx++) {
            for (int dy = -FOOT; dy <= FOOT; dy++) {
                for (int dz = -FOOT; dz <= FOOT; dz++) {
                    at.set(fx + dx, fy + dy, fz + dz);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, at)) continue;
                    BlockState s = level.getBlockState(at);
                    if (isReservoir(s)) found = true;
                    h += heatOf(s);
                    // A spring's own chamber: the most grown of the springs in reach counts.
                    if (s.is(ModBlocks.SPRING_SOURCE.get())
                            && level.getBlockEntity(at) instanceof SpringSourceBlockEntity src) {
                        double q = TurbineOutput.springShare(src.stage(), src.maxStage());
                        if (q > bestSpring) {
                            bestSpring = q;
                            stage = src.stage();
                            max = src.maxStage();
                            share = q;
                        }
                    }
                }
            }
        }
        return new Foot(h, found, stage, max, share);
    }

    /** One of the mod's own hot water reservoirs or the ways up from them: what a well has to reach. */
    public static boolean isReservoir(BlockState s) {
        return s.is(ModBlocks.HOT_SPRING.get()) || s.is(ModBlocks.STEAM_VENT.get()) || s.is(ModBlocks.MUD_POT.get())
                || s.is(ModBlocks.GEYSER_CORE.get()) || s.is(ModBlocks.GEYSER_CHAMBER.get())
                || s.is(ModBlocks.SPRING_SOURCE.get()) || s.is(ModBlocks.VOLCANO_CORE.get());
    }

    /** How much heat one block round the well's foot gives. */
    public static double heatOf(BlockState s) {
        if (s.is(Blocks.MAGMA_BLOCK)) return 1.0;
        if (s.is(ModBlocks.GEYSER_CHAMBER.get()) || s.is(ModBlocks.GEYSER_CORE.get())
                || s.is(ModBlocks.SPRING_SOURCE.get()) || s.is(ModBlocks.VOLCANO_CORE.get())) return 3.0;
        if (s.is(ModBlocks.HOT_SPRING.get()) || s.is(ModBlocks.STEAM_VENT.get())) return 1.0;
        if (s.is(ModBlocks.MUD_POT.get())) return 0.5;
        FluidState f = s.getFluidState();
        if (f.is(FluidTags.LAVA)) return f.isSource() ? 1.0 : 0.5;
        return 0.0;
    }

    /** Whether a turbine drawing on the ground stands over this geyser core's vent, near where the vent opens. */
    public static boolean capsVent(ServerLevel level, BlockPos core, int mouthY) {
        synchronized (PLACED) {
            LongOpenHashSet all = PLACED.get(level.dimension());
            if (all == null) return false;
            for (long l : all) {
                BlockPos p = BlockPos.of(l);
                if (Math.abs(p.getX() - core.getX()) <= GeyserCoreBlockEntity.CAP_REACH
                        && Math.abs(p.getZ() - core.getZ()) <= GeyserCoreBlockEntity.CAP_REACH
                        && p.getY() >= mouthY - GeyserCoreBlockEntity.CAP_BELOW
                        && p.getY() <= mouthY + GeyserCoreBlockEntity.CAP_ABOVE) return true;
            }
        }
        return false;
    }

    /** Puts this turbine among those drawing on the ground, or takes it out. */
    private void drawing(ServerLevel level, boolean draws) {
        drawing(level, worldPosition, draws);
    }

    /**
     * Puts a block drawing on the ground at {@code pos} among those that cap a geyser's vent they stand over, or takes
     * it out: a turbine, and since round 277 a heat exchanger set on a vent.
     */
    public static void drawing(ServerLevel level, BlockPos pos, boolean draws) {
        synchronized (PLACED) {
            LongOpenHashSet all = PLACED.computeIfAbsent(level.dimension(), k -> new LongOpenHashSet());
            if (draws) all.add(pos.asLong());
            else all.remove(pos.asLong());
        }
    }

    /** Puts this turbine among those making anything now, which share a reservoir, or takes it out. */
    private void making(ServerLevel level, boolean makes) {
        making(level, worldPosition, makes);
    }

    /**
     * Puts a block at {@code pos} among those making anything now off a well or a geyser, which share a reservoir, or
     * takes it out: a turbine, and since round 277 a heat exchanger on a well or a geyser's vent.
     */
    public static void making(ServerLevel level, BlockPos pos, boolean makes) {
        synchronized (PLACED) {
            LongOpenHashSet all = MAKING.computeIfAbsent(level.dimension(), k -> new LongOpenHashSet());
            if (makes) all.add(pos.asLong());
            else all.remove(pos.asLong());
        }
    }

    /** How many turbines making anything, itself among them, stand near enough to share its reservoir. */
    private int neighbours(ServerLevel level) {
        return neighbours(level, worldPosition);
    }

    /** How many of those making anything, the one at {@code pos} among them, stand near enough to share its reservoir. */
    public static int neighbours(ServerLevel level, BlockPos pos) {
        int n = 0;
        int r2 = SHARE_RADIUS * SHARE_RADIUS;
        synchronized (PLACED) {
            LongOpenHashSet all = MAKING.get(level.dimension());
            if (all == null) return 1;
            for (long l : all) {
                BlockPos p = BlockPos.of(l);
                if (p.distSqr(pos) <= r2) n++;
            }
        }
        return Math.max(1, n);
    }

    /**
     * How many of those making anything stand capping one geyser core's vent (the box {@link #capsVent} asks about),
     * at least one: turbines and heat exchangers on one geyser divide its steam by what it is, not by distance.
     */
    public static int makingOver(ServerLevel level, BlockPos core, int mouthY) {
        int n = 0;
        synchronized (PLACED) {
            LongOpenHashSet all = MAKING.get(level.dimension());
            if (all == null) return 1;
            for (long l : all) {
                BlockPos p = BlockPos.of(l);
                if (Math.abs(p.getX() - core.getX()) <= GeyserCoreBlockEntity.CAP_REACH
                        && Math.abs(p.getZ() - core.getZ()) <= GeyserCoreBlockEntity.CAP_REACH
                        && p.getY() >= mouthY - GeyserCoreBlockEntity.CAP_BELOW
                        && p.getY() <= mouthY + GeyserCoreBlockEntity.CAP_ABOVE) n++;
            }
        }
        return Math.max(1, n);
    }

    /**
     * Hands stored energy to whatever takes it on its four sides and its top; its foot is the well. Only what is spare
     * leaves: a crankshaft on top takes no FE, and what it asked for is held back for it.
     */
    private void push(Level level, BlockPos pos) {
        if (energy.spare() <= 0) return;
        for (Direction d : Direction.values()) {
            if (d == Direction.DOWN) continue;
            BlockEntity other = level.getBlockEntity(pos.relative(d));
            if (other == null) continue;
            int offered = energy.extractEnergy(TurbineOutput.pushLimit(perTick), true);
            // Electrodynamics' electricity where the block takes it -- a wire takes nothing else -- and Forge Energy where not.
            int taken = ElectrodynamicsPower.give(other, d.getOpposite(), offered);
            if (taken < 0) {
                IEnergyStorage into = other.getCapability(ForgeCapabilities.ENERGY, d.getOpposite()).orElse(null);
                if (into == null || !into.canReceive()) continue;
                taken = into.receiveEnergy(offered, false);
            }
            if (taken > 0) {
                energy.extractEnergy(taken, false);
                setChanged();
            }
            if (energy.spare() <= 0) return;
        }
    }

    /** What it makes now, FE a tick: what a crankshaft on top offers the network. */
    @Override
    public double fullLoadFe() {
        return perTick;
    }

    /** Only on its top: the rotor turns about the upright, and the sides and the foot are FE and the well. */
    @Override
    public boolean couplesOn(Direction side) {
        return side == Direction.UP;
    }

    @Override
    public String crankLineKey() {
        return "block.fts_geology.crankshaft.goggles_turbine";
    }

    /** Takes up to {@code fe} for the shaft on top, straight from the store and before anything else; what it got. */
    @Override
    public int driveShaft(int fe) {
        if (level == null || level.isClientSide) return 0;
        long now = level.getGameTime();
        if (shaftAt != now) {
            // A new tick: its first draw.
            shaftAsk = 0;
            shaftTook = 0;
        }
        shaftAt = now;
        int want = Math.max(0, fe);
        shaftAsk += want;
        int got = Math.min(want, energy.getEnergyStored());
        if (got > 0) {
            energy.set(energy.getEnergyStored() - got);
            setChanged();
        }
        shaftTook += got;
        return got;
    }

    /** Whether a crankshaft on top has drawn in the last couple of ticks. */
    private boolean shaftCoupled() {
        return level != null && TurbineOutput.shaftCoupled(level.getGameTime(), shaftAt, SHAFT_GRACE);
    }

    /** What a right-click reads off it. */
    public List<Component> report() {
        List<Component> out = new ArrayList<>();
        if (onGeyser) {
            out.add(Component.translatable("message.fts_geology.turbine.geyser"));
        } else if (well == 0) {
            out.add(Component.translatable("message.fts_geology.turbine.no_well"));
        } else if (!reservoir) {
            out.add(Component.translatable("message.fts_geology.turbine.no_reservoir", well));
        } else if (heat <= 0) {
            out.add(Component.translatable("message.fts_geology.turbine.no_heat"));
        }
        if (onGeyser) {
            if (geyserDead) out.add(Component.translatable("message.fts_geology.turbine.geyser_dead"));
            else if (geyserSteam <= 0) out.add(Component.translatable(geyserNatural
                    ? "message.fts_geology.turbine.geyser_cold_well" : "message.fts_geology.turbine.geyser_cold"));
            out.add(Component.translatable("message.fts_geology.turbine.geyser_size", geyserMagnitude,
                    String.format(java.util.Locale.ROOT, "%.2f", geyserFactor),
                    String.format(java.util.Locale.ROOT, "%.0f", geyserSteam * 100)));
        }
        if (springMax >= 0) {
            out.add(Component.translatable("message.fts_geology.turbine.spring_stage", springStage, springMax,
                    String.format(java.util.Locale.ROOT, "%.0f", springShare * 100)));
        }
        out.add(Component.translatable("message.fts_geology.turbine.region",
                String.format(java.util.Locale.ROOT, "%.0f", region * 100)));
        out.add(Component.translatable("message.fts_geology.turbine.output", perTick, well,
                String.format(java.util.Locale.ROOT, "%.1f", heat), sharing));
        if (shaftCoupled()) out.add(Component.translatable("message.fts_geology.turbine.shaft", shaftTook, perTick));
        out.add(Component.translatable("message.fts_geology.turbine.stored", energy.getEnergyStored(), CAPACITY));
        return out;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level == null || level.isClientSide) return;
        nextSurvey = 1;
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
        if (level == null || level.isClientSide) return;
        forget(level, worldPosition);
    }

    /** Takes the block at {@code pos} out of those drawing on the ground and making anything: it is gone or unloading. */
    public static void forget(Level level, BlockPos pos) {
        synchronized (PLACED) {
            LongOpenHashSet all = PLACED.get(level.dimension());
            if (all != null) all.remove(pos.asLong());
            LongOpenHashSet makes = MAKING.get(level.dimension());
            if (makes != null) makes.remove(pos.asLong());
        }
    }

    /** Forgets every turbine: the server is going down, and the next may be another world. */
    public static void clearAll() {
        synchronized (PLACED) {
            PLACED.clear();
            MAKING.clear();
        }
    }

    @Override
    public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (cap == ForgeCapabilities.ENERGY && side != Direction.DOWN) return handle.cast();
        if (ElectrodynamicsPower.is(cap) && side != Direction.DOWN) return volts.cast();
        return super.getCapability(cap, side);
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        handle.invalidate();
        volts.invalidate();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("Energy", energy.getEnergyStored());
        // What the last reading of the ground found, for /data get block: recomputed on each survey, never read back.
        tag.putInt("PerTick", perTick);
        tag.putInt("Sharing", sharing);
        tag.putDouble("Region", region);
        tag.putInt("GeyserMagnitude", geyserMagnitude);
        tag.putDouble("GeyserFactor", geyserFactor);
        tag.putDouble("Steam", geyserSteam);
        tag.putInt("SpringStage", springStage);
        tag.putInt("SpringMax", springMax);
        tag.putDouble("SpringShare", springShare);
        boolean shaft = shaftCoupled();
        tag.putInt("ShaftFe", shaft ? shaftTook : 0);
        tag.putInt("ShaftReserve", shaft ? energy.reserve : 0);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        energy.set(tag.getInt("Energy"));
    }
}
