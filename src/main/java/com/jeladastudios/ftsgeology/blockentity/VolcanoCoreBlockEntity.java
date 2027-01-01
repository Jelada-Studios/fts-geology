// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.blockentity;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * The brain of a volcano. A long, simple cycle:
 * <ul>
 *   <li><b>DORMANT</b> - quiet for 10-30 min (config), just the odd wisp of smoke.</li>
 *   <li><b>RUMBLING</b> - a ~30s warning: thick black smoke and a low rumble.</li>
 *   <li><b>ERUPTING</b> - ~1 min of lava fountaining from the crater, spilling down the slopes,
 *       hurling volcanic bombs, then it deepens the crater and goes back to sleep.</li>
 * </ul>
 * It only counts down while it actually has lava to draw on (its crater / magma chamber), so
 * mining the lava out puts it back to sleep.
 */
public class VolcanoCoreBlockEntity extends BlockEntity {

    public enum Phase { DORMANT, RUMBLING, ERUPTING }

    private Phase phase = Phase.DORMANT;
    private int timer = 200;          // ticks remaining in the current phase
    private int eruptionTicks = 0;
    /** The eruption tick of its last sweep over the lava. */
    private int lastCool = 0;
    /** Chunks a closing sweep could not get into; see sweepMissedGround. */
    private long[] coolMissed = new long[0];
    private int magnitude = 12;
    /** Lava cells poured so far this eruption, so a flow is a tongue and not a flood. */
    private int spilled = 0;
    /** Surface lava outlets across the mountainside: they smoke idle and seep lava mid-eruption. */
    private long[] surfaceVents = new long[0];
    /** Flank fumarole chimneys, so an eruption can blow filthy smoke out of them. */
    private long[] fumaroles = new long[0];
    /** Cells that must stay lava between eruptions; see setMoltenCells. */
    private long[] moltenCells = new long[0];
    private int craterR = 3;
    /**
     * This eruption's lava goes through the flow model (round 385, {@code lavaFlowModel}): it pours no vanilla lava,
     * and its crater's lake is not refilled when it ends; the model's own pond is its lake.
     */
    private boolean modelLava;
    /**
     * This eruption's lava waits for a flow to start (round 394, Y2): with {@code lavaFlowModel} on and every flow slot
     * taken, or its summit not loaded yet, it tries again every few seconds while it erupts and pours no vanilla lava
     * meanwhile. A flow started late pours what is left of its plan.
     */
    private boolean modelWaiting;
    /** Seconds to its next try while {@link #modelWaiting}. */
    private int modelRetry;
    /**
     * Ticks this eruption has gone on past its time waiting for a free flow for its crater's lava (round 399, the
     * owner's L9): a dome or a lake is what shows the eruption in its crater, so the eruption waits for it up to
     * {@link #CRATER_WAIT_TICKS}; not saved.
     */
    private int craterWaited;
    /** Ticks an eruption goes on at most past its time while its crater's lava waits for a free flow. */
    static final int CRATER_WAIT_TICKS = 2400;
    /** Game time this eruption opened at: its lava's plan is drawn from it, the same at every try. */
    private long modelSeedTick;
    /** Ticks quiet since the last eruption ended, counted with {@code lavaFlowModel} on: its lake crusts (round 385). */
    private int quietTicks;
    /** The top cells of the crater's lake that crusted over while it was quiet (round 385); empty while it is open. */
    private long[] crustCells = new long[0];
    /** An eruption's lava went through the flow model here and nobody has dug the vent out since ({@link #fed}). */
    private boolean poured;
    /** The crater was looked at for a lake to crust this quiet, and had none: not looked at again until it erupts. */
    private boolean crustLooked;

    /**
     * A dormant volcano: its crater crusted over and its vent plugged. The crater cells turn to lava when it wakes and
     * crust over again when the eruption ends; between times it sleeps far longer than a live one.
     */
    private boolean sealed;
    private long[] sealCells = new long[0];
    /**
     * How high rock stands on a sealed crater's crust: its rises and talus (CRATER_DOMES). Zero for a crater whose
     * crust is bare. It goes when the volcano wakes, or the lake would open under a lid of rock.
     */
    private int craterRise;

    public void setCraterRise(int blocks) {
        craterRise = Math.max(0, blocks);
        setChanged();
    }

    /** Seals the core of a dormant volcano over these crater cells and puts it to sleep. */
    public void setSealed(List<BlockPos> cells, ServerLevel level) {
        sealed = true;
        sealCells = new long[cells.size()];
        for (int i = 0; i < sealCells.length; i++) sealCells[i] = cells.get(i).asLong();
        timer = sealedRoll(level);
        setChanged();
    }

    /**
     * Starts a volcano the world raised with a whole quiet ahead of it, as after an eruption. It used to start at a
     * random point of its quiet, so one in ten was already restless the moment a player first came on it and went off
     * within minutes: a mountain that erupted because somebody walked up to it. One put down by a command or an igniter
     * keeps the short first wait.
     */
    public void wakeAtRandom(ServerLevel level) {
        timer = dormantRoll(level);
        setChanged();
    }

    private static int sealedRoll(ServerLevel level) {
        return (int) Math.min(Integer.MAX_VALUE / 2, dormantRoll(level) * GeyserConfig.DORMANT_VOLCANO_QUIET_FACTOR.get());
    }

    /**
     * Wakes a sealed volcano: the plug over its vent goes and its crater fills with lava. A column the flow model
     * answers for is left as it is (round 407): its last eruption's lake stands there, melt under its closed crust, and
     * the new one lifts it and bursts that crust itself. Emptied from the sleeping crater's floor up, the new eruption
     * began by digging the old one's lava out.
     */
    private void unseal(ServerLevel level, BlockPos pos) {
        BlockPos plug = pos.above(2);
        BlockState ps = level.getBlockState(plug);
        if (!com.jeladastudios.ftsgeology.volcano.LavaFlows.owns(level, plug.getX(), plug.getZ()) && !ps.is(Blocks.BEDROCK) && !ps.hasBlockEntity() && !EruptionHandler.isPlayerPlaced(ps)) {
            level.setBlock(plug, Blocks.AIR.defaultBlockState(), 3);
        }
        int opened = 0;
        if (craterRise > 0) {
            // What stood on the crust is blown out with the plug: the rises, the talus on the lake and its fumaroles'
            // chimneys, from the top down so nothing loose is left to fall into the lava.
            int up = Math.max(craterRise, 3);
            clearOverCrust(level, plug, up);
            for (long cell : sealCells) clearOverCrust(level, BlockPos.of(cell), up);
        }
        for (long cell : sealCells) {
            BlockPos p = BlockPos.of(cell);
            if (com.jeladastudios.ftsgeology.volcano.LavaFlows.owns(level, p.getX(), p.getZ())) continue;
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s)) continue;
            level.setBlock(p, Blocks.LAVA.defaultBlockState(), 3);
            opened++;
        }
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Dormant volcano at {} wakes: its crater opens ({} of {} cells)", pos, opened, sealCells.length);
    }

    /** Empties the cells over one cell of the crust, {@code up} of them, but for a player's and the flow model's lava. */
    private static void clearOverCrust(ServerLevel level, BlockPos crust, int up) {
        if (com.jeladastudios.ftsgeology.volcano.LavaFlows.owns(level, crust.getX(), crust.getZ())) return;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int k = up; k >= 1; k--) {
            BlockState s = level.getBlockState(m.set(crust.getX(), crust.getY() + k, crust.getZ()));
            if (s.isAir() || s.is(Blocks.BEDROCK) || s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s)) continue;
            level.setBlock(m, Blocks.AIR.defaultBlockState(), 2);
        }
    }

    /**
     * After an eruption a sealed volcano crusts over again: its crater cools and its vent is plugged. The flow model's
     * lake closes itself (round 407): a crust laid at the old floor's height stood over a lower lake.
     */
    private void reseal(ServerLevel level, BlockPos pos) {
        for (long cell : sealCells) {
            BlockPos p = BlockPos.of(cell);
            if (com.jeladastudios.ftsgeology.volcano.LavaFlows.owns(level, p.getX(), p.getZ())) continue;
            BlockState s = level.getBlockState(p);
            if (s.isAir() || s.getFluidState().is(FluidTags.LAVA)) {
                // A crust that cools on to dark rock: one that did not age glowed in the crater for good.
                com.jeladastudios.ftsgeology.util.Freeze.set(level, p, com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get()
                        .defaultBlockState().setValue(com.jeladastudios.ftsgeology.block.CoolingCrustBlock.AGES, true), 3);
            }
        }
        BlockPos plug = pos.above(2);
        BlockState ps = level.getBlockState(plug);
        if (!com.jeladastudios.ftsgeology.volcano.LavaFlows.owns(level, plug.getX(), plug.getZ())
                && (ps.isAir() || ps.getFluidState().is(FluidTags.LAVA))) {
            level.setBlock(plug, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, plug, Blocks.BLACKSTONE.defaultBlockState()), 3);
        }
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Dormant volcano at {} crusts over again", pos);
    }

    /** Ticks of quiet before a live crater's lake crusts over ({@code lavaCrustQuietMinutes}); 0: never. */
    static long crustAfterTicks() {
        return Math.round(GeyserConfig.LAVA_CRUST_QUIET_MINUTES.get() * 1200.0);
    }

    /**
     * A second of quiet for a live volcano with {@code lavaFlowModel} on (round 385, roadmap item 6): once it has been
     * quiet {@code lavaCrustQuietMinutes}, the top of its crater's lava lake crusts over, once, as a sleeping
     * volcano's crater does after its eruption. The cells are the lake the builder made ({@code moltenCells}), or with
     * none kept, the vanilla lava in the crater's disc at the summit; only those whose cell above is not lava. Nothing
     * else is read, and only this once a quiet.
     */
    private void crustWhileQuiet(ServerLevel level, BlockPos summit) {
        quietTicks = (int) Math.min(Integer.MAX_VALUE / 2, quietTicks + 20L);
        if (crustCells.length > 0 || crustLooked) return;
        if (!com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.crusts(quietTicks, crustAfterTicks())) return;
        if (com.jeladastudios.ftsgeology.util.Loaded.comingIn(level, summit.getX(), summit.getZ(), craterR)) return;
        crustLooked = true;
        List<BlockPos> cells = new java.util.ArrayList<>();
        if (moltenCells.length > 0) {
            for (long c : moltenCells) cells.add(BlockPos.of(c));
        } else {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -craterR; dz <= craterR; dz++) {
                    for (int dx = -craterR; dx <= craterR; dx++) {
                        if (dx * dx + dz * dz <= craterR * craterR) cells.add(summit.offset(dx, dy, dz));
                    }
                }
            }
        }
        java.util.ArrayList<Long> crusted = new java.util.ArrayList<>();
        for (BlockPos p : cells) {
            if (!com.jeladastudios.ftsgeology.util.Loaded.block(level, p)) continue;
            BlockState s = level.getBlockState(p);
            if (!s.is(Blocks.LAVA) || !s.getFluidState().isSource()) continue;
            if (level.getFluidState(p.above()).is(FluidTags.LAVA)) continue;
            com.jeladastudios.ftsgeology.util.Freeze.set(level, p, com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get()
                    .defaultBlockState().setValue(com.jeladastudios.ftsgeology.block.CoolingCrustBlock.AGES, true), 3);
            crusted.add(p.asLong());
        }
        crustCells = new long[crusted.size()];
        for (int i = 0; i < crustCells.length; i++) crustCells[i] = crusted.get(i);
        if (crustCells.length > 0) {
            GeysersMod.LOGGER.info("LAVA_CRUST volcano at {} quiet {} s: its lake crusts over ({} cells)",
                    worldPosition, quietTicks / 20, crustCells.length);
        }
    }

    /** Whether a lid's cell hangs in the air too far over the summit to be this crater's: no lava is put back there. */
    static boolean lidGone(int y, int summitY, boolean air) {
        return air && y > summitY + 6;
    }

    /**
     * The volcano wakes under a crusted lake (round 385): the gas under the lid blows it apart through the old bomb
     * path, harder the longer it sat ({@link com.jeladastudios.ftsgeology.volcano.lava.EruptionLava#lidBombs}), and
     * the lake under it is open lava again, for the flow to rise through. The lid's cells are lava again whatever they
     * set into meanwhile (its crust ages into rock), but never a block a player put there. Called whatever
     * {@code lavaFlowModel} now says, so that a lid made with it on does not stay for good when it is turned off.
     */
    private void blowCrust(ServerLevel level, BlockPos summit) {
        if (crustCells.length == 0) return;
        int opened = 0, top = summit.getY();
        for (long cell : crustCells) {
            BlockPos p = BlockPos.of(cell);
            if (!com.jeladastudios.ftsgeology.util.Loaded.block(level, p)) continue;
            // Under the flow model's own lake by now (round 407): its melt, not a lid to put vanilla lava in.
            if (com.jeladastudios.ftsgeology.volcano.LavaFlows.owns(level, p.getX(), p.getZ())) continue;
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s)) continue;
            // The lid of a lake whose summit was blown off under it since: open air now, high over the crater.
            if (lidGone(p.getY(), summit.getY(), s.isAir())) continue;
            boolean lid = s.isAir() || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get())
                    || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.MAGMA_BLOCK)
                    || s.getFluidState().is(FluidTags.LAVA);
            if (!lid) continue;
            level.setBlock(p, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, Blocks.LAVA.defaultBlockState()), 3);
            top = Math.max(top, p.getY());
            opened++;
        }
        int bombs = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.bombShare(
                com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.lidBombs(quietTicks, crustAfterTicks()),
                GeyserConfig.VOLCANO_BOMBS_PER_ERUPTION.get(), 24);
        BlockPos vent = mouth(level, summit), at = new BlockPos(vent.getX(), Math.max(top, vent.getY()), vent.getZ());
        for (int i = 0; i < bombs; i++) {
            VolcanoEruption.throwBomb(level, summit, at, magnitude, craterR, 1.0, com.jeladastudios.ftsgeology.network.VolcanoBombPacket.NO_STYLE);
        }
        level.playSound(null, at, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS,
                4.0F, 0.6F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER, at.getX() + 0.5, top + 1.0,
                at.getZ() + 0.5, 1, 0, 0, 0, 0);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, at.getX() + 0.5, top + 1.5,
                at.getZ() + 0.5, 30, craterR * 0.5, 1.0, craterR * 0.5, 0.05);
        GeysersMod.LOGGER.info("LAVA_LID volcano at {} wakes under its crust: {} cells open, {} bombs, quiet {} s",
                worldPosition, opened, bombs, quietTicks / 20);
        crustCells = new long[0];
    }

    /**
     * Pours this eruption's lava through the flow model (round 385, plan step 10): a flow sized for this eruption
     * ({@link com.jeladastudios.ftsgeology.volcano.lava.EruptionLava#plan}) at the summit, {@code lateTicks} into the
     * eruption (round 394, Y2: a flow that had to wait pours what is left of its plan). Null when the model answers for
     * it, a flow started or the plan pours none (or no more); else why no flow could start (see
     * {@code LavaFlows.startNatural}).
     */
    private String startModelLava(ServerLevel level, BlockPos summit,
                                  com.jeladastudios.ftsgeology.volcano.EruptionStyle style, long lateTicks) {
        long seed = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.seed(level.getSeed(), worldPosition.getX(),
                worldPosition.getY(), worldPosition.getZ(), modelSeedTick);
        com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Plan plan =
                com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.plan(kind != null ? kind : type, magnitude, style, seed);
        if (!plan.pours()) {
            GeysersMod.LOGGER.info("LAVA_NATURAL volcano at {} ({}): this eruption pours no lava",
                    worldPosition, style);
            return null;
        }
        // A dome or a lake pours its whole plan whenever it starts (round 399): it is sized by its crater, and it is
        // what shows the eruption there; a flow down the flank pours what is left of its plan.
        double minutes = plan.crater() == com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater.FLOW
                ? com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.minutesLeft(plan.minutes(), lateTicks) : plan.minutes();
        if (minutes <= 0) {
            GeysersMod.LOGGER.info("LAVA_NATURAL volcano at {}: no flow came free in time, this eruption pours no lava",
                    worldPosition);
            return null;
        }
        return com.jeladastudios.ftsgeology.volcano.LavaFlows.startNatural(level, summit.getX(), summit.getZ(), plan.q(),
                minutes, plan.kind(), plan.crater());
    }

    /** Whether this eruption's lava plan is a dome or a lake in its crater rather than a flow (round 399). */
    private boolean cratersLava(ServerLevel level, com.jeladastudios.ftsgeology.volcano.EruptionStyle style) {
        long seed = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.seed(level.getSeed(), worldPosition.getX(),
                worldPosition.getY(), worldPosition.getZ(), modelSeedTick);
        return com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.plan(kind != null ? kind : type, magnitude, style, seed)
                .crater() != com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater.FLOW;
    }

    /** Whether this eruption's lava goes through the flow model: it is on, and volcanoes pour lava at all (round 406). */
    private static boolean modelPours() {
        return GeyserConfig.LAVA_FLOW_MODEL.get() && GeyserConfig.VOLCANO_LAVA_BUDGET.get() > 0;
    }

    /**
     * An eruption whose flow was lost with the server (round 406): it is saved and goes on, its flow is not. Before, it
     * erupted on for the rest of its time with nothing coming out of its crater. It waits for a flow again, for what is
     * left of its lava ({@link com.jeladastudios.ftsgeology.volcano.lava.EruptionLava#resumeMinutes}).
     */
    private void resumeLava(ServerLevel level, BlockPos summit, com.jeladastudios.ftsgeology.volcano.EruptionStyle style) {
        com.jeladastudios.ftsgeology.volcano.LavaFlows.noteStarted(level, summit.getX(), summit.getZ());
        long seed = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.seed(level.getSeed(), worldPosition.getX(),
                worldPosition.getY(), worldPosition.getZ(), modelSeedTick);
        double minutes = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.resumeMinutes(
                com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.plan(kind != null ? kind : type, magnitude, style, seed),
                eruptionTicks);
        GeysersMod.LOGGER.info("LAVA_NATURAL volcano at {}: its flow was lost with the server {} s into the eruption, {} game minutes to pour",
                worldPosition, eruptionTicks / 20, String.format(java.util.Locale.ROOT, "%.1f", minutes));
        if (minutes <= 0) return;
        modelLava = false;
        modelWaiting = true;
        modelRetry = 0;
        setChanged();
    }

    /** Tries to pour this eruption's lava through the model, {@code lateTicks} into it (round 394, Y2). */
    private void tryModelLava(ServerLevel level, BlockPos summit, com.jeladastudios.ftsgeology.volcano.EruptionStyle style,
                              long lateTicks) {
        String why = startModelLava(level, summit, style, lateTicks);
        boolean was = modelWaiting;
        modelLava = why == null;
        if (modelLava) poured = true;
        modelWaiting = !modelLava && com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.waitsFor(why);
        modelRetry = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.WAIT_SECONDS;
        if (modelWaiting && !was) {
            GeysersMod.LOGGER.info("LAVA_NATURAL volcano at {} waits for a flow ({}): no vanilla lava meanwhile",
                    worldPosition, why);
        } else if (!modelLava && !modelWaiting) {
            GeysersMod.LOGGER.info("LAVA_NATURAL no flow at {}: {}, it pours vanilla lava", worldPosition, why);
        } else if (was && modelLava) {
            GeysersMod.LOGGER.info("LAVA_NATURAL volcano at {}: its wait for a flow ended {} s into the eruption",
                    worldPosition, lateTicks / 20);
        }
        setChanged();
    }

    public VolcanoCoreBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.VOLCANO_CORE.get(), pos, state);
    }

    public void setMagnitude(int m) {
        this.magnitude = Mth.clamp(m, 4, 40);
        setChanged();
    }

    public void setCraterRadius(int r) { this.craterR = Math.max(1, r); setChanged(); }

    /** Its magnitude, 4 to 40: how big its eruptions are. */
    public int magnitude() { return magnitude; }

    /** The radius of its crater, blocks. */
    public int craterRadius() { return craterR; }

    /** What kind of volcano it is, or null for a core saved before its kind was kept. */
    public com.jeladastudios.ftsgeology.volcano.VolcanoType volcanoKind() { return kind != null ? kind : type; }

    /** Sequence number of the last quake this volcano has already recharged for. */
    private long rechargedFor = Long.MIN_VALUE;

    /** Sequence number of the last quake this volcano has already rolled against for an eruption. */
    private long triggeredFor = Long.MIN_VALUE;

    /**
     * A large quake nearby can set a volcano off: the shaking lets gas out of the magma, as the 1960 Chile quake did
     * at Cordon Caulle a day and a half later. Asked once per quake; if it takes, the quiet left is cut to minutes.
     */
    private void answerQuake(ServerLevel level, BlockPos pos) {
        // An experiment's quakes are compared with each other: none of them sets a volcano off.
        if (!GeyserConfig.QUAKE_TRIGGERS_ERUPTIONS.get() || com.jeladastudios.ftsgeology.quake.Experiments.mode()) return;
        com.jeladastudios.ftsgeology.quake.QuakeQuiet.Trigger q =
                com.jeladastudios.ftsgeology.quake.QuakeQuiet.trigger(level, pos.getX(), pos.getZ());
        if (q == null || q.sequence() <= triggeredFor) return;
        triggeredFor = q.sequence();
        setChanged();
        double chance = GeyserConfig.QUAKE_ERUPTION_CHANCE.get()
                * Mth.clamp((q.magnitude() - 6.5) / 2.5, 0.0, 1.0)
                * Mth.clamp(1.0 - q.distance() / q.reach(), 0.0, 1.0);
        GeysersMod.LOGGER.debug("Volcano at {} felt an M{} quake {} blocks away: chance {}, quiet left {} ticks", pos,
                String.format(java.util.Locale.ROOT, "%.1f", q.magnitude()), (int) Math.round(q.distance()),
                String.format(java.util.Locale.ROOT, "%.2f", chance), timer);
        if (level.random.nextDouble() >= chance) return;
        int min = GeyserConfig.QUAKE_ERUPTION_DELAY_MIN_TICKS.get();
        int max = Math.max(min + 1, GeyserConfig.QUAKE_ERUPTION_DELAY_MAX_TICKS.get());
        int delay = min + level.random.nextInt(max - min);
        if (delay >= timer) return;
        timer = delay;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} woken by an M{} quake {} blocks away, erupting in {} s", pos,
                String.format(java.util.Locale.ROOT, "%.1f", q.magnitude()), (int) Math.round(q.distance()), delay / 20);
    }

    /**
     * What kind of volcano this is, kept for every size: a stratovolcano or a caldera erupts explosively and sends
     * pyroclastic flows down its flanks. Null on a core saved before it was kept, which is judged by its cone.
     */
    private com.jeladastudios.ftsgeology.volcano.VolcanoType kind;
    /**
     * A rift's stratovolcano (RIFT_STRATO): its basaltic to trachytic magma erupts as fire fountains and lava, the way
     * Nyiragongo's and Hekla's do, and only seldom in a Plinian column.
     */
    private boolean rift;
    /**
     * A lost flank (SECTOR_COLLAPSE): the bearing its amphitheatre opens on, radians, and half its opening, and the
     * distances from the vent its floor is read over for a pyroclastic flow's way down; NaN when the cone is whole.
     */
    private float breachBearing = Float.NaN, breachHalf, breachFrom, breachTo;
    /** How much rarer a rift stratovolcano's Plinian eruption is than an arc's. */
    private static final double RIFT_PLINIAN_SHARE = 0.25;
    /** For a core without a kind: 1 steep enough to be explosive, -1 not, 0 not looked at yet. Not saved. */
    private int steep;
    /** Whether the unrest before this eruption has begun; not saved, so a reload only logs it again. */
    private boolean restless;
    /**
     * This waking ends in a great Plinian eruption (stratoPlinianChance), drawn as the unrest began and told then: at
     * the moment it would have erupted, the eruption's scene begins instead and its summit is blown off.
     */
    private boolean plinian;
    /** This waking has had its Plinian draw (saved): a reload or a hold half way through does not draw it again. */
    private boolean plinianDrawn;
    /** How far its waking has gone (0 to 1) and how many steam blasts it has thrown, for its signs (not saved). */
    private float unrest;
    private int blasts;

    /**
     * The length of a waking an operator asked for ({@code /geology volcano unrest}), ticks: its unrest runs over this
     * instead of volcanoUnrestTicks, so the signs grow from nothing at the command to their full strength as it erupts.
     * Zero for a volcano's own waking. Saved, so a restart half way through keeps the waking's pace; gone as it rumbles.
     */
    private int commandWindow;

    /** Ticks a waking for a Plinian eruption lasts (stratoPlinianUnrestMinutes). */
    private static int plinianUnrestTicks() {
        return (int) Math.round(GeyserConfig.STRATO_PLINIAN_UNREST_MINUTES.get() * 1200);
    }
    /** Pyroclastic flows sent down this eruption, saved so a restart mid-eruption does not send them again. */
    private int flows;
    /** The tick of this eruption its next burst comes at (EruptionStyle). */
    private int burstAt;
    /** Bombs thrown so far this eruption, held to its style's budget; saved, or a reload gave it the whole of it again. */
    private int thrown;

    /**
     * The style its next eruption is made to take by {@code /geology volcano erupt style} (round 399, for tests of each
     * style's lava in one crater); null: its own. Let go when that eruption ends.
     */
    private com.jeladastudios.ftsgeology.volcano.EruptionStyle styleOverride;

    /**
     * This eruption is to open on the volcano's flank, or has (round 418, FlankVent): drawn as its waking begins, or
     * asked for by a command; null for an eruption from its crater. Saved.
     */
    private com.jeladastudios.ftsgeology.volcano.FlankVent flank;
    /** This waking has had its flank draw (saved), so that a reload does not draw it again. */
    private boolean flankDrawn;
    /** A sleeping volcano rumbles with its crater still closed, for its eruption is to come out of its flank (saved). */
    private boolean unsealLater;
    /** The cells of the crater's lava lake a flank eruption has lowered, to be filled again when it is over (saved). */
    private long[] sunk = new long[0];
    /** Seconds its eruption has been held back for a flank's ground still loading; not saved. */
    private int flankWaited;
    /** The most seconds an eruption waits for a place on its flank to be found and its ground to load. */
    private static final int FLANK_WAIT = 120;

    /** How this volcano erupts: by its type and size, or as a test command asked for this eruption. */
    private com.jeladastudios.ftsgeology.volcano.EruptionStyle style(ServerLevel level, BlockPos summit) {
        // Low on a flank the magma has lost much of its gas: fountains and a flow, whatever its crater does.
        if (phase == Phase.ERUPTING && flank != null) return com.jeladastudios.ftsgeology.volcano.EruptionStyle.HAWAIIAN;
        if (styleOverride != null) return styleOverride;
        if (rift) return com.jeladastudios.ftsgeology.volcano.EruptionStyle.STROMBOLIAN;
        return com.jeladastudios.ftsgeology.volcano.EruptionStyle.of(kind != null ? kind : type, magnitude, explosive(level, summit));
    }

    public void setBreach(com.jeladastudios.ftsgeology.volcano.SectorCollapse.Breach b) {
        this.breachBearing = (float) b.bearing();
        this.breachHalf = (float) Math.atan2(b.midHalf(), b.midDist());
        this.breachFrom = (float) Math.max(3.0, b.domeR() + 2);
        this.breachTo = (float) (b.headR() + 10);
        setChanged();
    }

    /** Whether this volcano has lost a flank: its eruptions come out of the amphitheatre, and cut no second crater. */
    public boolean breached() {
        return !Float.isNaN(breachBearing);
    }

    public void setRift(boolean rift) {
        this.rift = rift;
        setChanged();
    }

    public void setKind(com.jeladastudios.ftsgeology.volcano.VolcanoType k) {
        this.kind = k;
        setChanged();
    }

    /** Whether this volcano erupts explosively: a stratovolcano or a caldera, or for an older save, a steep cone. */
    private boolean explosive(ServerLevel level, BlockPos summit) {
        com.jeladastudios.ftsgeology.volcano.VolcanoType k = kind != null ? kind : type;
        if (k != null) {
            return k == com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO
                    || k == com.jeladastudios.ftsgeology.volcano.VolcanoType.CALDERA;
        }
        if (steep == 0) steep = com.jeladastudios.ftsgeology.volcano.PyroclasticFlow.steepCone(level, summit, craterR) ? 1 : -1;
        return steep > 0;
    }

    /** What this mountain was before anything happened to it, so it can be raised again. */
    private com.jeladastudios.ftsgeology.volcano.VolcanoType type;
    private BlockPos originalBase;
    private int originalSummitY = Integer.MIN_VALUE;

    private com.jeladastudios.ftsgeology.volcano.VolcanoSize size =
            com.jeladastudios.ftsgeology.volcano.VolcanoSize.SMALL;

    /**
     * NBT flag on a core world generation left in a large volcano's chamber. Such a core is a marker:
     * it finishes the summit and is then filled over. See {@code VolcanoBuilder.finishFieldVolcano}.
     */
    public static final String FIELD_PENDING = "FieldPending";
    private boolean fieldPending;

    /** Whether this is a large volcano's marker still to finish its summit. */
    public boolean isFieldPending() {
        return fieldPending;
    }

    /** Makes this a large volcano's marker, put back by VolcanoRepair where generation's had gone. */
    public void markFieldPending() {
        fieldPending = true;
        setChanged();
    }

    /**
     * How far from the middle the mountain and its apron reach, blocks, for the soil round it (VolcanicSoil); 0 for a
     * core planted before it was kept, whose reach is then judged from its shape.
     */
    private int soilReach;
    /** Whether this core's soil has been looked for on record since it loaded; not saved. */
    private boolean soilFiled;

    public void setSoilReach(int reach) {
        this.soilReach = Math.max(0, reach);
        setChanged();
    }

    /**
     * Puts a small or middling volcano's soil on record once a load, for a core that was planted before the record
     * was kept. A large volcano's core keeps no shape (its place is the field's) and is passed over.
     */
    private void fileSoil(ServerLevel level) {
        soilFiled = true;
        if (type == null || originalBase == null || size == com.jeladastudios.ftsgeology.volcano.VolcanoSize.LARGE) return;
        if (com.jeladastudios.ftsgeology.volcano.VolcanoSoils.known(level, originalBase.getX(), originalBase.getZ())) return;
        int reach = soilReach;
        if (reach <= 0) {
            // The cone at some two blocks out to every block up, the foot a fifth past it and the apron near half again.
            int height = originalSummitY == Integer.MIN_VALUE ? 12 : Math.max(4, originalSummitY - originalBase.getY());
            reach = Mth.clamp((int) Math.round((craterR + 2.0 * height) * 1.21 * 1.45) + 7, 16, 200);
        }
        com.jeladastudios.ftsgeology.volcano.VolcanoSoils.add(level, originalBase.getX(), originalBase.getZ(), reach,
                com.jeladastudios.ftsgeology.volcano.VolcanoSoils.FADE);
    }

    /** Called by the builder as the core is planted. */
    public void setShape(com.jeladastudios.ftsgeology.volcano.VolcanoType t,
                         com.jeladastudios.ftsgeology.volcano.VolcanoSize s, BlockPos base, int summitY) {
        this.type = t;
        this.size = s;
        this.originalBase = base.immutable();
        this.originalSummitY = summitY;
        setChanged();
    }

    /**
     * Raises the mountain again after an earthquake flattened it, once per quake. Stamped before the
     * job is queued, since the job outlives many of these checks.
     */
    private void rebuildAfterQuake(ServerLevel level, BlockPos pos, long quake) {
        if (type == null || originalBase == null || originalSummitY == Integer.MIN_VALUE) return;
        // A summit blown off in a Plinian eruption is gone for good.
        if (com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.blown(level, originalBase.getX(), originalBase.getZ())) return;
        // Is there actually a mountain missing? If the summit is still standing, leave it be.
        int here = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(
                level, originalBase.getX(), originalBase.getZ());
        if (here != Integer.MIN_VALUE && here >= originalSummitY - 2) return;

        rebuiltFor = quake;
        setChanged();
        // Only a dormant cone's core is sealed: it is raised again in its weathered skin, and while it sleeps its
        // crater crusts over again, its own seal cells too.
        com.jeladastudios.ftsgeology.volcano.VolcanoActivity activity = sealed
                ? com.jeladastudios.ftsgeology.volcano.VolcanoActivity.DORMANT
                : com.jeladastudios.ftsgeology.volcano.VolcanoActivity.ACTIVE;
        boolean asleep = sealed && phase == Phase.DORMANT;
        java.util.function.Consumer<ServerLevel> settle = asleep ? lvl -> {
            if (lvl.getBlockEntity(pos) instanceof VolcanoCoreBlockEntity core && core.sealed && core.phase == Phase.DORMANT) {
                core.reseal(lvl, pos);
            }
        } : null;
        if (com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.rebuildEdifice(
                level, originalBase, magnitude, type, originalSummitY, size, activity, asleep, settle)) {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} rebuilding after a quake ({} -> {})",
                    pos, here, originalSummitY);
        }
    }

    /** Sequence number of the last quake this volcano has already rebuilt for. */
    private long rebuiltFor = Long.MIN_VALUE;

    /**
     * The shape this core was built as, from NBT, or a guess for an older save: a fissure has a tiny
     * crater and many ponds, a caldera the widest crater. Null means it will not raise itself again.
     */
    private static com.jeladastudios.ftsgeology.volcano.VolcanoType readType(CompoundTag tag) {
        if (tag.contains("Type")) {
            try {
                return com.jeladastudios.ftsgeology.volcano.VolcanoType
                        .valueOf(tag.getString("Type"));
            } catch (IllegalArgumentException ignored) {
                // A type name from a future or renamed build. Fall through to the guess.
            }
        }
        int crater = tag.getInt("CraterR");
        int vents = tag.contains("SurfaceVents") ? tag.getLongArray("SurfaceVents").length : 0;
        int molten = tag.contains("MoltenCells") ? tag.getLongArray("MoltenCells").length : 0;
        if (crater <= 2 && vents > 20) return com.jeladastudios.ftsgeology.volcano.VolcanoType.FISSURE;
        if (crater >= 10 && molten > 30) return com.jeladastudios.ftsgeology.volcano.VolcanoType.CALDERA;
        return null;
    }

    /**
     * Puts the magma back after an earthquake has taken it, once per quake. Restores
     * {@code moltenCells}, the cells the builder said must stay lava; without this a quake that
     * sheared the lava from the core left the volcano cold for good.
     */
    private void refillAfterQuake(ServerLevel level, BlockPos pos) {
        long quake = com.jeladastudios.ftsgeology.quake.QuakeQuiet.released(
                level, pos.getX(), pos.getZ());
        if (quake == 0L || quake <= rechargedFor) return;
        // Judged by the lake itself, not by the core's neighbours: one lava cell left beside the core read
        // as an untouched lake while the rest of it had been filled with rock.
        if (moltenIntact(level) && hasLava(level, pos)) {
            stampRecharge(quake);
            return;
        }
        if (lastRefillTry != Long.MIN_VALUE && level.getGameTime() - lastRefillTry < REFILL_RETRY_TICKS) return;
        lastRefillTry = level.getGameTime();

        // Cool what the quake flung about first; coolScatteredLava only runs while erupting.
        long[] missed = VolcanoEruption.coolScatteredLava(level, pos.above(), craterR, 20 + magnitude,
                surfaceVents, moltenCells, sealCells, craterR + QUAKE_FLUNG);
        coolMissed = java.util.stream.LongStream.concat(java.util.Arrays.stream(coolMissed), java.util.Arrays.stream(missed))
                .distinct().toArray();

        int restored = refill(level, moltenCells);

        // The list can be empty on older saves, so the throat above the core is always tried too.
        if (restored == 0 && !hasLava(level, pos)) {
            restored = refill(level, new long[]{pos.above().asLong()});
        }

        if (restored > 0) {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} recharged after a quake: {} cells", pos, restored);
            stampRecharge(quake);
        } else if (++refillTries >= REFILL_TRIES) {
            // Nothing would take lava in three tries: said once, and no more sweeps for this quake.
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} could not refill its lake after a quake ({} molten cells recorded)",
                    pos, moltenCells.length);
            stampRecharge(quake);
        }
    }

    /**
     * Sweeps again when ground a sweep could not get into has come into memory, until none is left out: the flow on the
     * far side of the mountain from the only player nearby is still to cool, though the eruption is over.
     */
    private void sweepMissedGround(ServerLevel level, BlockPos summit) {
        for (long c : coolMissed) {
            if (level.getChunkSource().getChunkNow(net.minecraft.world.level.ChunkPos.getX(c), net.minecraft.world.level.ChunkPos.getZ(c)) == null) continue;
            coolMissed = VolcanoEruption.coolScatteredLava(level, summit, sealed ? 0 : craterR, lavaReach(), surfaceVents, moltenCells,
                    sealCells, craterR + CRATER_OWN);
            setChanged();
            return;
        }
    }

    /** How far past the crater standing lava is the volcano's own: in an eruption, and where a quake flung its lake. */
    private static final int CRATER_OWN = 4, QUAKE_FLUNG = 16;

    /** Tries at the current quake's refill and when the last was; not saved, so a reload allows a few more. */
    private int refillTries;
    private long lastRefillTry = Long.MIN_VALUE;
    private static final int REFILL_TRIES = 3;
    private static final long REFILL_RETRY_TICKS = 200L;

    private void stampRecharge(long quake) {
        rechargedFor = quake;
        refillTries = 0;
        lastRefillTry = Long.MIN_VALUE;
        setChanged();
    }

    /** Whether nine in ten of the cells meant to be molten still are. True when none are recorded. */
    private boolean moltenIntact(ServerLevel level) {
        if (moltenCells.length == 0) return true;
        int lava = 0;
        for (long c : moltenCells) {
            if (level.getBlockState(BlockPos.of(c)).getFluidState().is(FluidTags.LAVA)) lava++;
        }
        return lava * 10 >= moltenCells.length * 9;
    }

    /**
     * Puts lava back into cells a quake emptied or filled with rock, and takes off the rock it pushed over
     * them, so the lake is open again. Returns how many took it. Lava goes in only where it stays put:
     * <ol>
     *   <li>something solid underneath, or the core itself;</li>
     *   <li>all four horizontal neighbours solid or already lava;</li>
     *   <li>at or below local ground, never on a sheared-off pinnacle.</li>
     * </ol>
     */
    private int refill(ServerLevel level, long[] cells) {
        int restored = 0;
        for (long c : cells) {
            BlockPos p = BlockPos.of(c);
            BlockState s = level.getBlockState(p);
            if (!s.getFluidState().isEmpty()) continue;                  // already lava or water
            if (EruptionHandler.isPlayerPlaced(s) || s.hasBlockEntity()) continue;
            if (!contained(level, p)) continue;
            level.setBlock(p, Blocks.LAVA.defaultBlockState(), 2);
            restored++;
            for (int up = 1; up <= 3; up++) {
                BlockPos a = p.above(up);
                BlockState over = level.getBlockState(a);
                if (over.isAir() || !over.getFluidState().isEmpty()) break;
                if (EruptionHandler.isPlayerPlaced(over) || over.hasBlockEntity() || over.is(Blocks.BEDROCK)) break;
                level.setBlock(a, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        return restored;
    }

    /** Would lava placed here stay where it was put? See {@link #refill}. */
    private boolean contained(ServerLevel level, BlockPos p) {
        BlockPos below = p.below();
        boolean floored = below.equals(worldPosition)
                || level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                || !level.getBlockState(below).getFluidState().isEmpty();
        if (!floored) return false;

        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            BlockState ns = level.getBlockState(n);
            if (!ns.getFluidState().isEmpty()) continue;                 // lava next door is fine
            if (!ns.isFaceSturdy(level, n, d.getOpposite())) return false;
        }

        int ground = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(
                level, p.getX(), p.getZ());
        int ceiling = Math.max(ground == Integer.MIN_VALUE ? p.getY() : ground,
                worldPosition.getY() + 1);
        return p.getY() <= ceiling;
    }

    public void setSurfaceVents(List<BlockPos> vents) {
        long[] arr = new long[vents.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = vents.get(i).asLong();
        this.surfaceVents = arr;
        setChanged();
    }

    public void setFumaroles(List<BlockPos> vents) {
        long[] arr = new long[vents.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = vents.get(i).asLong();
        this.fumaroles = arr;
        setChanged();
    }

    /**
     * Cells meant to stay lava between eruptions: summit pool, caldera lake, fissure ponds. Kept as a
     * list because a radius cannot express those shapes.
     */
    public void setMoltenCells(List<BlockPos> cells) {
        long[] arr = new long[cells.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = cells.get(i).asLong();
        this.moltenCells = arr;
        setChanged();
    }

    /**
     * Drops from the list the chimneys that are no longer there: one the crater's opening blew away, one buried or
     * dug out. The smoke is drawn from the list, and went on rising from where they had stood.
     */
    private void forgetLostFumaroles(ServerLevel level) {
        int kept = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (long f : fumaroles) {
            at.set(f);
            // One whose chunk is not loaded is not asked about, and stays.
            if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, at.getX() >> 4, at.getZ() >> 4)
                    || level.getBlockState(at).is(com.jeladastudios.ftsgeology.registry.ModBlocks.STEAM_VENT.get())) {
                fumaroles[kept++] = f;
            }
        }
        if (kept == fumaroles.length) return;
        fumaroles = java.util.Arrays.copyOf(fumaroles, kept);
        setChanged();
    }

    /** Where in its crater it erupts ({@link com.jeladastudios.ftsgeology.volcano.CraterMouth}), and when it was looked for. */
    private BlockPos mouth;
    private long mouthAt = Long.MIN_VALUE;

    /**
     * Where in its crater this volcano erupts now (round 416): its lava lake's middle, or its dry floor's. Looked for
     * as it wakes and every ten seconds after, since the lake rises and spreads while it erupts.
     */
    private BlockPos mouth(ServerLevel level, BlockPos summit) {
        long now = level.getGameTime();
        if (mouth == null || now < mouthAt || now - mouthAt >= com.jeladastudios.ftsgeology.volcano.CraterMouth.EVERY) {
            long from = System.nanoTime();
            BlockPos found = com.jeladastudios.ftsgeology.volcano.CraterMouth.find(level, summit, craterR, mouth);
            if (!found.equals(mouth)) {
                com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} erupts from {}, {} blocks off its core (looked for in {} ms)", summit, found,
                        String.format(java.util.Locale.ROOT, "%.0f", Math.hypot(found.getX() - summit.getX(), found.getZ() - summit.getZ())),
                        String.format(java.util.Locale.ROOT, "%.2f", (System.nanoTime() - from) / 1e6));
            }
            mouth = found;
            mouthAt = now;
        }
        return mouth;
    }

    /** Tells nearby players what this volcano is doing, flank chimneys included, so their client can draw the smoke. */
    private void broadcastEruption(ServerLevel level, BlockPos summit) {
        if (fumaroles.length > 0) forgetLostFumaroles(level);
        byte code = phase == Phase.ERUPTING ? (byte) 2 : phase == Phase.RUMBLING ? (byte) 1 : restless ? (byte) 3 : (byte) 0;
        double[] wind = VolcanoEruption.windNow(level, summit);
        BlockPos vent = code == 0 ? summit : mouth(level, summit);
        long[] row = code == 0 || flank == null ? new long[0] : flank.row();
        boolean onFlank = phase == Phase.ERUPTING && flank != null;
        com.jeladastudios.ftsgeology.network.ModNetwork.sendEruption(level,
                new com.jeladastudios.ftsgeology.network.EruptionPacket(summit, vent, code, magnitude,
                        (float) wind[0], (float) wind[1], !onFlank && GeyserConfig.VOLCANIC_ASHFALL.get(), fumaroles,
                        eruptionTicks, phase == Phase.ERUPTING ? Math.max(0, timer) : 0, !onFlank && explosive(level, summit),
                        phase == Phase.RUMBLING ? 1f : restless && phase == Phase.DORMANT ? unrest : 0, plinian, blasts,
                        (byte) style(level, summit).ordinal(), row));
    }

    // ------------------------------------------------------------------ an eruption on its flank (round 418)

    /** The mountain its flank is looked for on, worked out once; not saved. */
    private com.jeladastudios.ftsgeology.volcano.FlankVent.Edifice edifice;

    /**
     * Whether an eruption of this volcano could open on its flank at all: a shield or a stratovolcano, its summit not
     * blown off, its lava poured through the flow model, and for one whose shape its core keeps, room enough on its
     * flanks. A large volcano's room is known only when its place in the world's plan is asked ({@link #lookForFlank}).
     */
    private boolean flankMayOpen(ServerLevel level) {
        com.jeladastudios.ftsgeology.volcano.VolcanoType k = volcanoKind();
        if (!modelPours() || com.jeladastudios.ftsgeology.volcano.lava.FlankRule.chance(k, 1.0) <= 0) return false;
        if (com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.blown(level, worldPosition.getX(), worldPosition.getZ())) return false;
        return !keepsShape() || smallEdifice().roomy();
    }

    /** Whether its own core says how high and wide it is: every volcano but a large one, whose place is the field's. */
    private boolean keepsShape() {
        return type != null && originalBase != null && originalSummitY != Integer.MIN_VALUE
                && size != com.jeladastudios.ftsgeology.volcano.VolcanoSize.LARGE;
    }

    private com.jeladastudios.ftsgeology.volcano.FlankVent.Edifice smallEdifice() {
        return com.jeladastudios.ftsgeology.volcano.FlankVent.small(volcanoKind(), size, originalBase, originalSummitY, craterR,
                breachBearing, breachHalf);
    }

    /** Draws whether this waking's eruption opens on the flank (volcanoFlankShare), once a waking; never a Plinian one's. */
    private void drawFlank(ServerLevel level) {
        double chance = com.jeladastudios.ftsgeology.volcano.lava.FlankRule.chance(volcanoKind(), GeyserConfig.VOLCANO_FLANK_SHARE.get());
        if (flankDrawn || flank != null || plinian || styleOverride != null || chance <= 0 || !flankMayOpen(level)) return;
        flankDrawn = true;
        setChanged();
        if (level.random.nextDouble() >= chance) return;
        flank = new com.jeladastudios.ftsgeology.volcano.FlankVent(false, level.random.nextLong());
        flankWaited = 0;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} is to erupt from its flank, if there is a place for it", worldPosition);
    }

    /**
     * A second of a waking whose eruption is to open on the flank: a place looked for, and once there is one its ground
     * held ticking, as the core's is. Nothing fits, or the lava's settings were turned off meanwhile: from its crater.
     */
    private void lookForFlank(ServerLevel level) {
        if (flank == null) return;
        if (plinian || !modelPours()) {
            giveUpFlank(level);
            return;
        }
        if (flank.found()) {
            holdGround(level, flank.main(), 2);
            return;
        }
        BlockPos summit = worldPosition.above();
        if (edifice == null) {
            if (keepsShape()) edifice = smallEdifice();
            else if (com.jeladastudios.ftsgeology.volcano.FlankVent.planReady(level, summit)) {
                edifice = com.jeladastudios.ftsgeology.volcano.FlankVent.large(level, summit, craterR, breachBearing, breachHalf);
            } else return;
        }
        switch (flank.search(level, edifice)) {
            case FOUND -> {
                setChanged();
                broadcastEruption(level, summit);
            }
            case NONE -> giveUpFlank(level);
            default -> { }
        }
    }

    /** No eruption on the flank after all: from its crater, and the operators told if one had asked for it. */
    private void giveUpFlank(ServerLevel level) {
        if (flank != null && flank.asked) {
            net.minecraft.network.chat.Component told = net.minecraft.network.chat.Component.translatable(
                    "command.fts_geology.volcano.flank_nowhere", worldPosition.getX(), worldPosition.getZ()).withStyle(net.minecraft.ChatFormatting.YELLOW);
            for (net.minecraft.server.level.ServerPlayer p : level.players()) if (p.hasPermissions(2)) p.sendSystemMessage(told);
        }
        flank = null;
        setChanged();
    }

    /** What a flank eruption of this volcano pours, drawn from the moment it opened. */
    private com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Plan flankPlan(ServerLevel level) {
        return com.jeladastudios.ftsgeology.volcano.FlankVent.plan(volcanoKind(), magnitude,
                com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.seed(level.getSeed(), worldPosition.getX(),
                        worldPosition.getY(), worldPosition.getZ(), modelSeedTick));
    }

    /**
     * The eruption opens on the flank: as long as its lava's plan, its crack torn and its lava started. Its crater is
     * left as it is, a sleeping volcano's still closed. False when no lava can be poured there: from the crater then.
     */
    private boolean openFlank(ServerLevel level, BlockPos summit) {
        if (!flank.clear(level)) return false;
        modelSeedTick = level.getGameTime();
        com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Plan plan = flankPlan(level);
        holdGround(level, flank.main(), eruptingHold(magnitude));
        flank.begin(level, (int) Math.round(plan.minutes() * 1200));
        eruptionTicks = 0;
        modelLava = modelWaiting = false;
        pourFlank(level, summit, 0);
        if (!modelLava && !modelWaiting) return false;
        phase = Phase.ERUPTING;
        timer = (int) Math.round(plan.minutes() * 1200);
        lastCool = spilled = flows = thrown = craterWaited = 0;
        com.jeladastudios.ftsgeology.util.ServerReport.event("eruption", "at", flank.main(), "magnitude", magnitude, "style", "FLANK");
        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(summit);
        return true;
    }

    /** Tries to start a flank eruption's lava, {@code late} ticks into it; it waits as a crater's does ({@link #tryModelLava}). */
    private void pourFlank(ServerLevel level, BlockPos summit, long late) {
        com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Plan plan = flankPlan(level);
        double minutes = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.minutesLeft(plan.minutes(), late);
        String why = minutes <= 0 ? null : flank.pour(level, summit, craterR, plan, minutes, late);
        modelLava = why == null;
        modelWaiting = !modelLava && com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.waitsFor(why);
        modelRetry = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.WAIT_SECONDS;
        if (!modelLava) GeysersMod.LOGGER.info("LAVA_FLANK no flow yet on the flank of the volcano at {}: {}", worldPosition, why);
        setChanged();
    }

    /**
     * A second of an eruption on the flank. Its crater only smokes: no bombs, no ash, no pyroclastic flow, and its lake
     * sinks a block or two as the magma under it runs out below ({@link com.jeladastudios.ftsgeology.volcano.FlankVent#sink}).
     * The ground round the vent is held as far out as an erupting summit's is, for its lava to run on over; held nearer,
     * the flow stood still where the loaded ground ended with nobody by.
     */
    private void flankSecond(ServerLevel level, BlockPos summit) {
        holdGround(level, flank.main(), eruptingHold(magnitude));
        idleSmoke(level, summit, 0.4f, true);
        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.tick(level, flank.main(), magnitude, 1.0, false);
        com.jeladastudios.ftsgeology.volcano.VolcanicGas.seep(level, flank.main(), 3, magnitude);
        if (modelLava && modelPours()
                && !com.jeladastudios.ftsgeology.volcano.LavaFlows.startedSince(level, summit.getX(), summit.getZ())) {
            // Its flow was lost with the server (resumeLava): what is left of it from the vents open now.
            com.jeladastudios.ftsgeology.volcano.LavaFlows.noteStarted(level, summit.getX(), summit.getZ());
            modelLava = false;
            modelWaiting = true;
            modelRetry = 0;
        }
        if (modelWaiting) {
            if (!modelPours()) modelWaiting = false;
            else if (--modelRetry <= 0) pourFlank(level, summit, eruptionTicks);
        }
        boolean told = flank.step(level, magnitude, eruptionTicks);
        double done = eruptionTicks / (double) Math.max(1, eruptionTicks + timer);
        int by = com.jeladastudios.ftsgeology.volcano.lava.FlankRule.sink(done, false);
        com.jeladastudios.ftsgeology.volcano.FlankVent.sinkKept(level, summit, craterR, by);
        if (!sealed && crustCells.length == 0 && by > 0) {
            long[] low = com.jeladastudios.ftsgeology.volcano.FlankVent.sink(level, moltenCells, summit.getY(), by);
            if (low.length > 0) sunk = java.util.stream.LongStream.concat(java.util.Arrays.stream(sunk), java.util.Arrays.stream(low)).distinct().toArray();
        }
        if ((timer -= 20) <= 0) endFlank(level, summit);
        else if (told) broadcastEruption(level, summit);
    }

    private void endFlank(ServerLevel level, BlockPos summit) {
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} is quiet again (its flank at {}, magnitude {})", worldPosition,
                flank.main(), magnitude);
        com.jeladastudios.ftsgeology.volcano.FlankVent.sinkKept(level, summit, craterR, 0);
        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(flank.main());
        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(summit);
        flank = null;
        flankDrawn = unsealLater = false;
        restless = plinianDrawn = false;
        unrest = 0;
        phase = Phase.DORMANT;
        timer = sealed ? sealedRoll(level) : dormantRoll(level);
        styleOverride = null;
        modelLava = modelWaiting = false;
        quietTicks = 0;
        crustLooked = false;
        broadcastEruption(level, summit);
    }

    /** Fills the crater's lowered lake up again, some of it a second; at once before an eruption from the crater. */
    private void raiseLake(ServerLevel level, boolean atOnce) {
        int before;
        do {
            before = sunk.length;
            if (before == 0) return;
            sunk = com.jeladastudios.ftsgeology.volcano.FlankVent.fill(level, sunk, atOnce ? 4096 : 12);
            setChanged();
        } while (atOnce && sunk.length < before);
        if (atOnce) sunk = new long[0];
    }

    /** How far a live volcano's deep rumble is heard, blocks. */
    private static final double RUMBLE_REACH = 160.0;

    /**
     * Now and then, a live volcano's deep rumble under the feet of those near it -- magma and gas moving in the conduit,
     * the long-period tremor of a restless mountain -- more often, and louder, as it wakes. Once a second, by chance.
     */
    private static void deepRumble(ServerLevel server, BlockPos summit, double unrest) {
        if (server.random.nextDouble() > 1.0 / 45.0 + unrest / 8.0) return;
        for (net.minecraft.server.level.ServerPlayer p : server.players()) {
            double d = Math.sqrt(p.distanceToSqr(summit.getX() + 0.5, p.getY(), summit.getZ() + 0.5));
            if (d > RUMBLE_REACH) continue;
            float near = (float) (1.0 - d / RUMBLE_REACH);
            p.playNotifySound(com.jeladastudios.ftsgeology.registry.ModSounds.QUAKE_RUMBLE.get(), net.minecraft.sounds.SoundSource.BLOCKS,
                    (0.12f + 0.5f * (float) unrest) * near, 0.45f + server.random.nextFloat() * 0.1f);
        }
    }

    /**
     * How long a volcano's hold on its ground outlasts its last renewal, ticks: renewed every second while it is restless
     * or erupting, it lets go a few seconds after it falls quiet.
     */
    private static final int HOLD_TICKS = 100;
    private static final net.minecraft.server.level.TicketType<Long> HOLD = net.minecraft.server.level.TicketType.create(
            "fts_geology_volcano_awake", Long::compareTo, HOLD_TICKS);

    /**
     * Keeps the core's chunk (and the ring round it) ticking. The game ticks a block entity only within the simulation
     * distance of a player (twelve chunks by default): a volcano woken by a command, an igniter or a walk past it stood
     * still the moment the player went a couple of hundred blocks off to watch, and never erupted while watched from
     * afar. Only while it is restless or erupting, some minutes; asleep, it keeps the old rule.
     *
     * <p>{@code distance} is the ticket's: its own chunk and those within {@code distance - 2} chunks tick their entities
     * (a bomb in flight is a falling block), those within {@code distance - 1} their blocks (a current running down the
     * mountain, lava spilling). Restless, 2: the core alone. Erupting, out as far as its bombs and currents go
     * ({@link #eruptingHold}): held at 2, a bomb that left the core's chunk stood still in the air over the flank.</p>
     */
    private static void holdGround(ServerLevel server, BlockPos pos, int distance) {
        server.getChunkSource().addRegionTicket(HOLD, new net.minecraft.world.level.ChunkPos(pos), distance, pos.asLong());
    }

    /**
     * The ticket's distance while a volcano of this magnitude erupts: 10 at 16 (entities ticking 128 blocks round it,
     * past the farthest Vulcanian bomb), up to 12 for the largest. Only for the minutes it erupts.
     */
    static int eruptingHold(int magnitude) {
        return Math.max(6, Math.min(12, 6 + magnitude / 4));
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, VolcanoCoreBlockEntity be) {
        if (!(level instanceof ServerLevel server) || !com.jeladastudios.ftsgeology.util.Loaded.ringed(server, pos)) return;
        // A marker world generation left for a large volcano. It is not a volcano yet: it finishes the
        // summit once the ground around it has loaded, and the chamber's lava then takes its place.
        if (be.fieldPending) {
            if (server.getGameTime() % 20L == 0L) {
                // Finishing reads the site's plan off the generator, which must come out exactly as it did at generation.
                com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mayWait(
                        () -> com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.finishFieldVolcano(server, pos));
            }
            return;
        }
        BlockPos summit = pos.above(); // the crater vent sits just above the core

        VolcanoEruption.tickBombs(server);
        // Per-tick spectacle.
        if (be.phase == Phase.RUMBLING) {
            VolcanoEruption.rumble(server, be.flank != null && be.flank.found() ? be.flank.main() : summit, server.getGameTime());
        } else if (be.phase == Phase.ERUPTING && be.flank != null) {
            // On its flank (FlankVent): no bombs, bursts or ash from its crater; the rest once a second.
            be.eruptionTicks++;
        } else if (be.phase == Phase.ERUPTING) {
            be.eruptionTicks++;
            com.jeladastudios.ftsgeology.volcano.EruptionStyle style = be.style(server, summit);
            int budget = style.budget(GeyserConfig.VOLCANO_BOMBS_PER_ERUPTION.get());
            if (VolcanoEruption.tickEruption(server, summit, be.mouth(server, summit), be.magnitude, be.craterR, be.eruptionTicks, style, be.thrown < budget)) be.thrown++;
            // Its bursts: each told to the clients at once, which draw and sound it; its bombs to the eruption's budget.
            if (style.bursts() && be.eruptionTicks >= be.burstAt) {
                be.burstAt = be.eruptionTicks + style.nextBurst(server.random);
                int n = Math.max(0, Math.min(style.bombs(server.random, GeyserConfig.VOLCANO_BOMBS_PER_ERUPTION.get()), budget - be.thrown));
                VolcanoEruption.burst(server, summit, be.mouth(server, summit), be.magnitude, be.craterR, style, n);
                be.thrown += n;
                be.blasts++;
                be.broadcastEruption(server, summit);
            }
        }
        // The heartbeat the client draws the smoke from. Every two seconds is plenty: the client
        // holds the state for longer than that, and lets the smoke die only once beats stop coming.
        if ((be.phase != Phase.DORMANT || be.restless) && server.getGameTime() % 40L == 0L) be.broadcastEruption(server, summit);

        if (server.getGameTime() % 20L != 0L) return; // the cycle ticks once a second
        // Restless or erupting: its ground is held ticking, so it goes on when the player has gone off to watch it.
        if (be.phase == Phase.ERUPTING) holdGround(server, pos, be.flank != null ? 3 : eruptingHold(be.magnitude));
        else if (be.phase != Phase.DORMANT || be.restless) {
            holdGround(server, pos, 2);
            // Its crater's ground to those who watch it wake, so its smoke is hidden behind its rim (SummitGround.waking).
            com.jeladastudios.ftsgeology.volcano.SummitGround.waking(server, summit);
        } else if (be.commandWindow > 0) {
            // Woken by an operator with its signs switched off (volcanoUnrest): not restless, but its clock runs on.
            holdGround(server, pos, 2);
        }
        if (!be.soilFiled) be.fileSoil(server);

        // A large stratovolcano's far clock (FarPlinian): kept while it sleeps quiet, given up while it wakes or erupts.
        if (be.phase == Phase.DORMANT && !be.restless && !be.plinian) {
            boolean[] wakes = new boolean[2];
            be.timer = com.jeladastudios.ftsgeology.volcano.FarPlinian.seen(server, pos, be.timer, be.magnitude, be.rift, be.sealed,
                    be.kind == com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO && be.magnitude >= 22
                            && !com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.blown(server, summit.getX(), summit.getZ())
                            // A dead one (no lava) keeps its clock stopped here, so it does not run on away either.
                            && be.fed(server),
                    wakes);
            if (wakes[1] && !wakes[0] && be.plinianDrawn) {
                be.plinianDrawn = false;
                be.setChanged();
            }
            if (wakes[0]) {
                // Woken for a Plinian eruption while away (drawn, told and its gap reserved there): its waking from here.
                be.plinian = true;
                be.plinianDrawn = true;
                be.setChanged();
            }
        } else {
            com.jeladastudios.ftsgeology.volcano.FarPlinian.forget(server, pos);
        }

        if (be.phase == Phase.RUMBLING || be.phase == Phase.DORMANT && (be.restless || be.commandWindow > 0)) be.lookForFlank(server);

        switch (be.phase) {
            case DORMANT -> {
                if (be.sunk.length > 0) be.raiseLake(server, false);
                // No new work in ground a quake is still moving; an eruption under way may finish.
                if (com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(server, pos)) return;
                // Restore magma a quake took, or hasLava stays false for good.
                long quake = com.jeladastudios.ftsgeology.quake.QuakeQuiet.released(
                        server, pos.getX(), pos.getZ());
                // Zero means no quake was released here; without the check a new volcano rebuilt itself at once.
                if (quake != 0L && quake > be.rebuiltFor) be.rebuildAfterQuake(server, pos, quake);
                be.refillAfterQuake(server, pos);
                be.sweepMissedGround(server, summit);
                // A waking for a Plinian eruption goes on without it: lava taken from round the core does not hold it back.
                if (be.poured && ventIsOpenLava(server, pos)) {
                    // Its vent is plain open lava again, so the old rule holds: taken away, the volcano is dead.
                    be.poured = false;
                    be.setChanged();
                }
                if (!be.plinian && !be.fed(server)) {
                    // Dead until it has lava again: a waking stops where it was, and its signs with it.
                    be.commandWindow = 0;
                    if (be.restless) {
                        be.restless = false;
                        be.unrest = 0;
                        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(summit);
                        be.broadcastEruption(server, summit);
                    }
                    return;
                }
                // Eruptions switched off, or held back for a lesson: it sleeps on with its lazy smoke, its clock
                // stopped, no swarm and no quake to wake it. Its crater still breathes gas, which volcanicGas governs.
                if (!GeyserConfig.VOLCANO_ERUPTIONS.get() || com.jeladastudios.ftsgeology.quake.NaturalHazards.held()) {
                    be.commandWindow = 0;
                    if (be.restless) {
                        be.restless = false;
                        be.unrest = 0;
                        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(summit);
                        be.broadcastEruption(server, summit);
                    }
                    if (!be.sealed) {
                        com.jeladastudios.ftsgeology.volcano.VolcanicGas.breatheQuietly(server, summit, be.craterR, be.magnitude,
                                be.surfaceVents);
                    }
                    be.idleSmoke(server, summit, 0.4f, true);
                    return;
                }
                be.answerQuake(server, pos);
                // The last minutes before it erupts: magma rising, a swarm under the mountain, the springs warming.
                // One an operator woke runs its waking over the time asked for (commandWindow).
                int window = be.commandWindow > 0 ? be.commandWindow
                        : com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.window(be.sealed);
                // A waking for a Plinian eruption is long: its signs grow over minutes, not the ordinary few.
                if (be.plinian) window = Math.max(window, plinianUnrestTicks());
                double unrest = 0.0;
                if (GeyserConfig.VOLCANO_UNREST.get() && be.timer <= window) {
                    unrest = 1.0 - be.timer / (double) window;
                    if (!be.restless) {
                        be.restless = true;
                        // Drawn once a waking: one already drawn (kept with the core) is not drawn again on a reload.
                        if (!be.plinian && !be.plinianDrawn) {
                            be.plinianDrawn = true;
                            be.plinian = be.plinianDue(server, summit);
                            // Its waking drawn out to its own length, from the start (a waking taken up late, as an old
                            // world's, keeps its own end).
                            if (be.plinian && be.timer > window - 40) {
                                be.timer = Math.max(be.timer, plinianUnrestTicks());
                                unrest = 0;
                            }
                            be.setChanged();
                        }
                        be.drawFlank(server);
                        com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} is restless: a swarm under it, eruption in about {} s",
                                pos, be.timer / 20);
                        be.unrest = (float) unrest;
                        be.broadcastEruption(server, summit);
                    }
                    com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.tick(server, summit, be.magnitude, unrest, true,
                            be.flank != null && be.flank.found() ? be.flank.main() : null);
                    com.jeladastudios.ftsgeology.volcano.VolcanicGas.seep(server, summit, be.craterR, be.magnitude, be.surfaceVents);
                    be.unrest = (float) unrest;
                    // Steam blasts as the magma heats the water over it (phreatic explosions): from halfway on, more
                    // often as it nears, the more before a Plinian eruption. Told to the clients at once.
                    if (unrest >= 0.4 && server.random.nextDouble()
                            < (0.008 + 0.04 * unrest) * (be.plinian ? 2.5 : 1) * (be.explosive(server, summit) ? 1 : 0.4)) {
                        be.blasts++;
                        be.broadcastEruption(server, summit);
                    }
                } else if (!be.sealed) {
                    // An open, live volcano breathes gas between eruptions too, into its crater and round its vents.
                    com.jeladastudios.ftsgeology.volcano.VolcanicGas.breatheQuietly(server, summit, be.craterR, be.magnitude,
                            be.surfaceVents);
                }
                if (!be.sealed || unrest > 0) deepRumble(server, summit, unrest);
                be.idleSmoke(server, summit, (float) (0.4 + 0.6 * unrest), true); // lazy smoke, thickening as it wakes
                // Its crater's lake crusts over with quiet time (round 385), with the flow model on.
                if (!be.sealed && GeyserConfig.LAVA_FLOW_MODEL.get()) be.crustWhileQuiet(server, summit);
                if ((be.timer -= 20) <= 0) {
                    GeysersMod.LOGGER.debug("Volcano at {} begins to rumble", pos);
                    // Its signs switched off (volcanoUnrest), nothing was drawn as they began: drawn now.
                    be.drawFlank(server);
                    // A sleeping volcano's crater stays closed while its eruption is to come out of its flank.
                    if (be.sealed) {
                        if (be.flank != null) be.unsealLater = true;
                        else be.unseal(server, pos);
                    }
                    be.commandWindow = 0;
                    be.phase = Phase.RUMBLING;
                    be.timer = GeyserConfig.VOLCANO_RUMBLE_TICKS.get();
                    be.broadcastEruption(server, summit);
                }
            }
            case RUMBLING -> {
                be.idleSmoke(server, summit, 1.0f, true); // building: heavier smoke from pool + all vents
                com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.tick(server, summit, be.magnitude, 1.0, true,
                        be.flank != null && be.flank.found() ? be.flank.main() : null);
                com.jeladastudios.ftsgeology.volcano.VolcanicGas.seep(server, summit, be.craterR, be.magnitude, be.surfaceVents);
                // Its steam blasts go on to the end, as often as at the waking's last.
                if (server.random.nextDouble() < 0.048 * (be.plinian ? 2.5 : 1) * (be.explosive(server, summit) ? 1 : 0.4)) {
                    be.blasts++;
                    be.broadcastEruption(server, summit);
                }
                be.timer -= 20;
                // Another eruption's scene running (one started by command): its great one waits, rumbling, for it
                // to end, rather than go off as its usual one; two never run at once.
                if (be.timer <= 0 && be.plinian
                        && com.jeladastudios.ftsgeology.volcano.preview.CalderaPreview.sceneLive(server)) {
                    be.timer = 20;
                    com.jeladastudios.ftsgeology.volcano.preview.CalderaPreview.naturalWaiting(server);
                    return;
                }
                if (be.timer <= 0 && be.plinian) {
                    be.plinian = false;
                    if (be.unsealLater) {
                        be.unseal(server, pos);
                        be.unsealLater = false;
                    }
                    be.setChanged();
                    // The great eruption instead of its usual one: the scene, its summit blown off; then a long sleep.
                    // Not while another eruption's scene runs: then its usual one.
                    if (com.jeladastudios.ftsgeology.volcano.preview.CalderaPreview.plinianNatural(server, summit, !be.breached())) {
                        be.phase = Phase.DORMANT;
                        be.timer = Math.max(1, dormantRoll(server) * 3);
                        be.restless = false;
                        be.plinianDrawn = false;
                        be.flankDrawn = false;
                        be.unrest = 0;
                        // A test style asked for this eruption goes with it, not to the next one (review of 399).
                        be.styleOverride = null;
                        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(summit);
                        be.broadcastEruption(server, summit);
                        return;
                    }
                }
                if (be.timer <= 0 && be.flank != null && !(be.flank.found() && be.flank.ready(server))) {
                    // The ground of its flank still loading: it rumbles on for it, a minute and a half at most.
                    if (++be.flankWaited <= FLANK_WAIT) {
                        be.timer = 20;
                        be.setChanged();
                        return;
                    }
                    be.giveUpFlank(server);
                }
                if (be.timer <= 0 && be.flank != null) {
                    if (be.openFlank(server, summit)) {
                        be.unsealLater = false;
                        be.broadcastEruption(server, summit);
                        be.setChanged();
                        return;
                    }
                    be.giveUpFlank(server);
                }
                if (be.timer <= 0) {
                    if (be.unsealLater) {
                        be.unseal(server, pos);
                        be.unsealLater = false;
                    }
                    be.raiseLake(server, true);
                    com.jeladastudios.ftsgeology.util.ServerReport.event("eruption", "at", summit, "magnitude", be.magnitude,
                            "style", String.valueOf(be.style(server, summit)));
                    // Snow on its summit melts under the hot ash and may run down it as a lahar (round 409).
                    com.jeladastudios.ftsgeology.volcano.Lahars.eruption(server, summit, be.craterR);
                    be.phase = Phase.ERUPTING;
                    be.eruptionTicks = 0;
                    be.lastCool = 0;
                    be.spilled = 0;
                    be.flows = 0;
                    // As long as its style erupts for, its first burst soon after it opens.
                    be.timer = (int) Math.round(GeyserConfig.VOLCANO_ERUPT_TICKS.get() * be.style(server, summit).duration);
                    be.burstAt = com.jeladastudios.ftsgeology.volcano.EruptionStyle.FIRST_BURST;
                    be.thrown = 0;
                    // A crusted lake's lid goes first, then the lava rises through the model or as before (round 385).
                    be.blowCrust(server, summit);
                    be.openVent(server);
                    be.modelLava = false;
                    be.modelWaiting = false;
                    be.craterWaited = 0;
                    if (modelPours()) {
                        be.modelSeedTick = server.getGameTime();
                        be.tryModelLava(server, summit, be.style(server, summit), 0);
                    }
                    be.broadcastEruption(server, summit);
                }
            }
            case ERUPTING -> {
                if (be.flank != null) {
                    be.flankSecond(server, summit);
                    be.setChanged();
                    return;
                }
                // The flank vents smoke hardest while erupting.
                be.idleSmoke(server, summit, 1.0f, false);
                com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.tick(server, summit, be.magnitude, 1.0, false);
                com.jeladastudios.ftsgeology.volcano.VolcanicGas.seep(server, summit, be.craterR, be.magnitude, be.surfaceVents);
                // Part of the column falls back and runs down the mountain, spaced out over the eruption.
                com.jeladastudios.ftsgeology.volcano.EruptionStyle style = be.style(server, summit);
                int flowsDue = GeyserConfig.PYROCLASTIC_FLOWS.get();
                if (flowsDue > 0 && be.flows < flowsDue && style.flows && be.explosive(server, summit)) {
                    int spacing = Math.max(20, (int) (GeyserConfig.VOLCANO_ERUPT_TICKS.get() * style.duration) / (flowsDue + 1));
                    // Not while its rim is still coming in: a flow that finds no rim to leave from is not tried again.
                    if (be.eruptionTicks >= spacing * (be.flows + 1) && !com.jeladastudios.ftsgeology.util.Loaded.comingIn(
                            server, summit.getX(), summit.getZ(), be.craterR * 3 / 2 + 4)) {
                        be.flows++;
                        // Down a lost flank's amphitheatre, the lowest of its floor (SECTOR_COLLAPSE); else over the rim's lowest notch.
                        if (be.breached()) {
                            com.jeladastudios.ftsgeology.volcano.PyroclasticFlow.startDown(server, summit, be.magnitude, be.craterR,
                                    be.breachBearing, be.breachHalf, be.breachFrom, be.breachTo);
                        } else {
                            com.jeladastudios.ftsgeology.volcano.PyroclasticFlow.start(server, summit, be.magnitude, be.craterR);
                        }
                    }
                }
                // Its lava still waiting for a flow tries again every few seconds (round 394, Y2); turned off, as before.
                if (be.modelLava && modelPours()
                        && !com.jeladastudios.ftsgeology.volcano.LavaFlows.startedSince(server, summit.getX(), summit.getZ())) {
                    be.resumeLava(server, summit, style);
                }
                if (be.modelWaiting) {
                    if (!modelPours()) be.modelWaiting = false;
                    else if (--be.modelRetry <= 0) be.tryModelLava(server, summit, style, be.eruptionTicks);
                }
                // Well lava up the crater, to a budget, so the flow is a tongue and not a flood.
                if (!be.modelLava && !be.modelWaiting && be.spilled < GeyserConfig.VOLCANO_LAVA_BUDGET.get() * style.lava
                        && VolcanoEruption.spillLava(server, summit)) {
                    be.spilled++;
                }
                // Flows petrify as they advance rather than waiting for the eruption to end, so
                // what you watch is a lava tongue turning to rock behind its own front.
                // Time gone by, not a multiple of it: this runs on the world's whole seconds, and the eruption's count
                // stops whenever nobody is near enough to tick it, so it comes back out of step with them.
                int cool = GeyserConfig.VOLCANO_LAVA_COOL_SECONDS.get();
                if (be.eruptionTicks - be.lastCool >= 20 * cool) {
                    be.lastCool = be.eruptionTicks;
                    VolcanoEruption.coolScatteredLava(server, summit, be.craterR,
                            be.lavaReach(), be.surfaceVents, be.moltenCells, be.sealCells, be.craterR + CRATER_OWN);
                }
                // The outlets trickle gently while it erupts - one random outlet each second.
                if (be.surfaceVents.length > 0) {
                    VolcanoEruption.seepVent(server,
                            BlockPos.of(be.surfaceVents[server.random.nextInt(be.surfaceVents.length)]).above(),
                            !GeyserConfig.LAVA_FLOW_MODEL.get());
                }
                // Its crater's lava still waiting for a free flow (round 399): the eruption goes on until it starts, for
                // two minutes at most, so that it does not end with nothing in its crater.
                if (be.timer - 20 <= 0 && be.modelWaiting && be.craterWaited < CRATER_WAIT_TICKS
                        && be.cratersLava(server, style)) {
                    be.craterWaited += 20;
                    be.timer = 40;
                }
                if ((be.timer -= 20) <= 0) {
                    if (be.sealed) {
                        // A sleeping volcano's crater does not stay a lake: all of it cools but the vent, which is plugged.
                        be.coolMissed = VolcanoEruption.coolScatteredLava(server, summit, 0, be.lavaReach(),
                                be.surfaceVents, be.moltenCells, be.sealCells, be.craterR + CRATER_OWN);
                        be.reseal(server, pos);
                    } else {
                        // The model's lava is its own lake (round 385): a refill would melt its set rock back to vanilla lava.
                        if (!be.modelLava && !be.modelWaiting) VolcanoEruption.formCrater(server, summit, be.craterR, be.moltenCells);
                        // Everything spilled OUTSIDE the crater cools to basalt/tuff; the crater lake
                        // stays molten, and the outlet trickles cool too.
                        be.coolMissed = VolcanoEruption.coolScatteredLava(server, summit, be.craterR, be.lavaReach(),
                                be.surfaceVents, be.moltenCells, be.sealCells, be.craterR + CRATER_OWN);
                    }
                    for (long v : be.surfaceVents) {
                        VolcanoEruption.dryVent(server, BlockPos.of(v).above());
                    }
                    com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} is quiet again ({}, magnitude {}, {} bombs of its own); {}; {}; {}; {}", pos,
                            style, be.magnitude, be.thrown, VolcanoEruption.bombSummary(), com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.summary(),
                            com.jeladastudios.ftsgeology.volcano.VolcanicGas.summary(),
                            com.jeladastudios.ftsgeology.volcano.AshLoad.summary());
                    com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(summit);
                    be.restless = false;
                    be.plinianDrawn = false;
                    be.flankDrawn = false;
                    be.unrest = 0;
                    be.phase = Phase.DORMANT;
                    be.timer = be.sealed ? sealedRoll(server) : dormantRoll(server);
                    be.styleOverride = null;
                    be.modelLava = false;
                    be.modelWaiting = false;
                    be.quietTicks = 0;
                    be.crustLooked = false;
                    be.broadcastEruption(server, summit);   // tells the client it is over
                }
            }
        }
        be.setChanged();
    }

    /**
     * Black smoke off the crater lake and the surface vents; intensity 0..1.
     *
     * @param deposit whether vents also lay sulfur; only while quiet, since sulfur is a fumarole
     *                product and an erupting vent pours lava
     */
    /**
     * How far round the summit an eruption's lava is gone through when it is turned to rock: further when the flows are
     * let run longer (volcanoLavaCoolSeconds), so a long flow's tongue is cooled too and not left molten past the sweep.
     */
    private int lavaReach() {
        return lavaReach(magnitude);
    }

    /** {@link #lavaReach} for a volcano of this magnitude, blocks. */
    public static int lavaReach(int magnitude) {
        int cool = GeyserConfig.VOLCANO_LAVA_COOL_SECONDS.get();
        return 20 + magnitude + 6 * Math.max(0, cool - 3);
    }

    private void idleSmoke(ServerLevel level, BlockPos summit, float intensity, boolean deposit) {
        // A few random samples of the crater lava pool.
        int puffs = 1 + Math.round(intensity * 3);
        for (int i = 0; i < puffs; i++) {
            int dx = level.random.nextInt(craterR * 2 + 1) - craterR;
            int dz = level.random.nextInt(craterR * 2 + 1) - craterR;
            // At the lake's own height where it has been looked for: it stands blocks over the core once it has risen.
            BlockPos p = new BlockPos(summit.getX() + dx, mouth != null ? mouth.getY() : summit.getY(), summit.getZ() + dz);
            if (com.jeladastudios.ftsgeology.util.Loaded.at(level, p) && level.getBlockState(p).getFluidState().is(FluidTags.LAVA)) {
                VolcanoEruption.smokeAt(level, p);
            }
        }
        // Smoke from the mountainside vents (all when rumbling, a random one when dormant).
        if (intensity >= 1.0f) {
            for (long v : surfaceVents) {
                BlockPos vp = BlockPos.of(v);
                VolcanoEruption.ventSmokeAt(level, vp);
                if (deposit) {
                    com.jeladastudios.ftsgeology.eruption.SulfurDeposits.depositAround(level, vp.above());
                }
            }
        } else if (surfaceVents.length > 0 && level.random.nextInt(3) == 0) {
            BlockPos v = BlockPos.of(surfaceVents[level.random.nextInt(surfaceVents.length)]);
            VolcanoEruption.ventSmokeAt(level, v);
            // Escaping gas oxidises at the opening and leaves a yellow sulfur crust behind.
            if (deposit) {
                com.jeladastudios.ftsgeology.eruption.SulfurDeposits.depositAround(level, v.above());
            }
        }
    }

    /** A new quiet for a volcano away from everyone (FarPlinian): a sealed one's longer, as here. */
    public static int quietRoll(ServerLevel level, boolean sealed) {
        return sealed ? sealedRoll(level) : dormantRoll(level);
    }

    /** A waking for a Plinian eruption's length in ticks (stratoPlinianUnrestMinutes). */
    public static int plinianWaking() {
        return plinianUnrestTicks();
    }

    private static int dormantRoll(ServerLevel level) {
        int min = GeyserConfig.VOLCANO_DORMANT_MIN_TICKS.get();
        int max = GeyserConfig.VOLCANO_DORMANT_MAX_TICKS.get();
        return min + level.random.nextInt(Math.max(1, max - min));
    }

    /** Is there lava adjacent to (or just above) the core to feed the eruption? */
    private static boolean hasLava(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos.above()).getFluidState().is(FluidTags.LAVA)) return true;
        for (Direction d : Direction.values()) {
            if (level.getBlockState(pos.relative(d)).getFluidState().is(FluidTags.LAVA)) return true;
        }
        return false;
    }

    /** Whether the vent over a core is plain open lava, not the flow model's own. */
    private static boolean ventIsOpenLava(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos.above());
        return s.getFluidState().is(FluidTags.LAVA)
                && !s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.MOLTEN_LAVA.get());
    }

    /**
     * Whether this volcano has lava to erupt (round 406): beside its core, or under the lid its own crust and its own
     * flows left on its vent ({@link com.jeladastudios.ftsgeology.volcano.lava.VentFeed}).
     */
    private boolean fed(ServerLevel level) {
        if (hasLava(level, worldPosition)) return true;
        BlockPos vent = worldPosition.above();
        boolean crusted = false;
        for (long c : crustCells) crusted |= c == vent.asLong();
        if (!crusted && !poured) return false;
        return com.jeladastudios.ftsgeology.volcano.lava.VentFeed.fed(false, crusted, poured, ventBuilt(level, vent));
    }

    /** Whether what stands in the vent is a player's, and not the volcano's own lid. */
    private static boolean ventBuilt(ServerLevel level, BlockPos vent) {
        BlockState s = level.getBlockState(vent);
        if (s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.MOLTEN_LAVA.get())) return false;
        return s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s)
                || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, vent);
    }

    /** An eruption opens on a vent its last flow left as rock: lava stands over the core again (round 406). */
    private void openVent(ServerLevel level) {
        if (hasLava(level, worldPosition) || !fed(level)) return;
        BlockPos vent = worldPosition.above();
        if (level.getBlockState(vent).is(com.jeladastudios.ftsgeology.registry.ModBlocks.MOLTEN_LAVA.get())) return;
        level.setBlock(vent, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, vent,
                Blocks.LAVA.defaultBlockState()), 3);
    }

    /** A player dug at {@code p}: out of a volcano's vent, that volcano has only the lava still beside its core. */
    public static void dug(ServerLevel level, BlockPos p) {
        if (!(level.getBlockEntity(p.below()) instanceof VolcanoCoreBlockEntity core)) return;
        if (!core.poured && core.crustCells.length == 0) return;
        core.poured = false;
        core.crustCells = java.util.Arrays.stream(core.crustCells).filter(c -> c != p.asLong()).toArray();
        core.setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("Phase", phase.ordinal());
        tag.putInt("Timer", timer);
        tag.putInt("EruptionTicks", eruptionTicks);
        tag.putInt("LastCool", lastCool);
        if (coolMissed.length > 0) tag.putLongArray("CoolMissed", coolMissed);
        tag.putInt("Magnitude", magnitude);
        tag.putInt("CraterR", craterR);
        if (surfaceVents.length > 0) tag.putLongArray("SurfaceVents", surfaceVents);
        if (fumaroles.length > 0) tag.putLongArray("Fumaroles", fumaroles);
        if (moltenCells.length > 0) tag.putLongArray("MoltenCells", moltenCells);
        tag.putLong("RechargedFor", rechargedFor);
        tag.putLong("RebuiltFor", rebuiltFor);
        tag.putLong("TriggeredFor", triggeredFor);
        if (sealed) tag.putBoolean("Sealed", true);
        if (craterRise > 0) tag.putInt("CraterRise", craterRise);
        if (sealCells.length > 0) tag.putLongArray("SealCells", sealCells);
        if (modelLava) tag.putBoolean("ModelLava", true);
        if (styleOverride != null) tag.putString("StyleOverride", styleOverride.name());
        if (modelWaiting) tag.putBoolean("ModelWaiting", true);
        if (modelSeedTick != 0L) tag.putLong("ModelSeedTick", modelSeedTick);
        tag.putBoolean("Poured", poured);
        if (quietTicks > 0) tag.putInt("QuietTicks", quietTicks);
        if (crustCells.length > 0) tag.putLongArray("CrustCells", crustCells);
        if (type != null) tag.putString("Type", type.name());
        if (kind != null) tag.putString("Kind", kind.name());
        if (rift) tag.putBoolean("Rift", true);
        if (!Float.isNaN(breachBearing)) {
            tag.putFloat("BreachBearing", breachBearing);
            tag.putFloat("BreachHalf", breachHalf);
            tag.putFloat("BreachFrom", breachFrom);
            tag.putFloat("BreachTo", breachTo);
        }
        if (flows > 0) tag.putInt("Flows", flows);
        if (phase == Phase.ERUPTING) {
            tag.putInt("Thrown", thrown);
            tag.putInt("BurstAt", burstAt);
        }
        if (originalBase != null) tag.putLong("OriginalBase", originalBase.asLong());
        tag.putInt("OriginalSummitY", originalSummitY);
        tag.putString("Size", size.name());
        if (soilReach > 0) tag.putInt("SoilReach", soilReach);
        if (fieldPending) tag.putBoolean(FIELD_PENDING, true);
        if (plinian) tag.putBoolean("Plinian", true);
        if (plinianDrawn) tag.putBoolean("PlinianDrawn", true);
        if (commandWindow > 0) tag.putInt("CommandWindow", commandWindow);
        if (flank != null) tag.put("Flank", flank.save());
        if (flankDrawn) tag.putBoolean("FlankDrawn", true);
        if (unsealLater) tag.putBoolean("UnsealLater", true);
        if (sunk.length > 0) tag.putLongArray("SunkCells", sunk);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        phase = Phase.values()[Math.floorMod(tag.getInt("Phase"), Phase.values().length)];
        timer = tag.getInt("Timer");
        eruptionTicks = tag.getInt("EruptionTicks");
        lastCool = tag.getInt("LastCool");
        coolMissed = tag.contains("CoolMissed") ? tag.getLongArray("CoolMissed") : new long[0];
        magnitude = tag.contains("Magnitude") ? tag.getInt("Magnitude") : 12;
        craterR = tag.contains("CraterR") ? tag.getInt("CraterR") : 3;
        surfaceVents = tag.contains("SurfaceVents") ? tag.getLongArray("SurfaceVents") : new long[0];
        // Absent on worlds from before flank fumaroles; empty means none.
        fumaroles = tag.contains("Fumaroles") ? tag.getLongArray("Fumaroles") : new long[0];
        moltenCells = tag.contains("MoltenCells") ? tag.getLongArray("MoltenCells") : new long[0];
        rechargedFor = tag.contains("RechargedFor") ? tag.getLong("RechargedFor") : Long.MIN_VALUE;
        rebuiltFor = tag.contains("RebuiltFor") ? tag.getLong("RebuiltFor") : Long.MIN_VALUE;
        triggeredFor = tag.contains("TriggeredFor") ? tag.getLong("TriggeredFor") : Long.MIN_VALUE;
        flows = tag.getInt("Flows");
        thrown = tag.getInt("Thrown");
        burstAt = tag.getInt("BurstAt");
        kind = null;
        rift = tag.getBoolean("Rift");
        breachBearing = tag.contains("BreachBearing") ? tag.getFloat("BreachBearing") : Float.NaN;
        breachHalf = tag.getFloat("BreachHalf");
        breachFrom = tag.getFloat("BreachFrom");
        breachTo = tag.getFloat("BreachTo");
        if (tag.contains("Kind")) {
            try {
                kind = com.jeladastudios.ftsgeology.volcano.VolcanoType.valueOf(tag.getString("Kind"));
            } catch (IllegalArgumentException ignored) {
                // A kind from a future or renamed build: judged by the cone instead.
            }
        }
        sealed = tag.getBoolean("Sealed");
        craterRise = tag.getInt("CraterRise");
        sealCells = tag.contains("SealCells") ? tag.getLongArray("SealCells") : new long[0];
        modelLava = tag.getBoolean("ModelLava");
        styleOverride = null;
        if (tag.contains("StyleOverride")) {
            try {
                styleOverride = com.jeladastudios.ftsgeology.volcano.EruptionStyle.valueOf(tag.getString("StyleOverride"));
            } catch (IllegalArgumentException ignored) {
                styleOverride = null;
            }
        }
        modelWaiting = tag.getBoolean("ModelWaiting");
        modelSeedTick = tag.getLong("ModelSeedTick");
        poured = tag.contains("Poured") ? tag.getBoolean("Poured")
                : com.jeladastudios.ftsgeology.volcano.lava.VentFeed.pouredBefore(modelSeedTick);
        quietTicks = tag.getInt("QuietTicks");
        crustCells = tag.contains("CrustCells") ? tag.getLongArray("CrustCells") : new long[0];
        crustLooked = false;
        type = readType(tag);
        originalBase = tag.contains("OriginalBase") ? BlockPos.of(tag.getLong("OriginalBase")) : null;
        originalSummitY = tag.contains("OriginalSummitY")
                ? tag.getInt("OriginalSummitY") : Integer.MIN_VALUE;
        soilReach = tag.getInt("SoilReach");
        // Every core saved before sizes existed was a small one.
        size = com.jeladastudios.ftsgeology.volcano.VolcanoSize.SMALL;
        if (tag.contains("Size")) {
            try {
                size = com.jeladastudios.ftsgeology.volcano.VolcanoSize.valueOf(tag.getString("Size"));
            } catch (IllegalArgumentException ignored) {
                // A size from a future build: treat it as small, the one that is never rebuilt wrong.
            }
        }
        fieldPending = tag.getBoolean(FIELD_PENDING);
        plinian = tag.getBoolean("Plinian");
        plinianDrawn = tag.getBoolean("PlinianDrawn");
        // Absent on a core saved before the command, or with no commanded waking: its own waking's length.
        commandWindow = Math.max(0, tag.getInt("CommandWindow"));
        flank = tag.contains("Flank") ? com.jeladastudios.ftsgeology.volcano.FlankVent.load(tag.getCompound("Flank")) : null;
        // A flank eruption whose place was not kept (a save from a broken write) goes on in its crater.
        if (flank != null && phase == Phase.ERUPTING && !flank.found()) flank = null;
        flankDrawn = tag.getBoolean("FlankDrawn");
        unsealLater = tag.getBoolean("UnsealLater");
        sunk = tag.contains("SunkCells") ? tag.getLongArray("SunkCells") : new long[0];
    }

    /** What an operator's command to a volcano came to ({@code /geology volcano}). */
    public enum Answer {
        DONE, ERUPTING, RUMBLING, COLD, UNFINISHED,
        /** Asked to erupt from its flank, which it has none to open for, or its lava is switched off. */
        NO_FLANK
    }

    /**
     * {@code /geology volcano erupt}: this volcano erupts at its next second. Asleep, it skips its quiet and its
     * rumble (a sealed one's crater opening first, as it would); rumbling, its rumble is cut short. It erupts as its
     * own rules have it: a large stratovolcano that has already drawn a Plinian eruption for this waking has that one,
     * and none is drawn here. Refused for a volcano with no lava under it, as its own clock would stand still, and for
     * a large volcano's marker still to finish its summit.
     */
    public Answer eruptNow(ServerLevel level) {
        return eruptNow(level, null);
    }

    /**
     * The same, its eruption made to take {@code style} (round 399, {@code /geology volcano erupt style}, a test
     * option); null: its own style.
     */
    public Answer eruptNow(ServerLevel level, com.jeladastudios.ftsgeology.volcano.EruptionStyle style) {
        return eruptNow(level, style, false, 20);
    }

    /**
     * The same, {@code onFlank} from its flank (round 418, {@code /geology volcano erupt flank}): a place is looked for
     * from now on, and the eruption waits, rumbling, until it is found; with none it erupts from its crater.
     * {@code rumble}: how long it still rumbles, ticks. A style asked for without the flank is its crater's.
     */
    public Answer eruptNow(ServerLevel level, com.jeladastudios.ftsgeology.volcano.EruptionStyle style, boolean onFlank, int rumble) {
        if (fieldPending) return Answer.UNFINISHED;
        if (phase == Phase.ERUPTING) return Answer.ERUPTING;
        if (onFlank && !flankMayOpen(level)) return Answer.NO_FLANK;
        if ((style != null || onFlank) && plinian) {
            // The style asked for, not the great eruption its waking had drawn; no new one is drawn for this waking. It
            // needs lava then, as any ordinary eruption does.
            if (!fed(level)) return Answer.COLD;
            plinian = false;
            plinianDrawn = true;
            com.jeladastudios.ftsgeology.volcano.FarPlinian.forget(level, worldPosition);
        }
        if (phase == Phase.DORMANT) {
            if (!plinian && !fed(level)) return Answer.COLD;
            if (sealed) {
                // Its crater stays closed for an eruption from its flank ({@link #unsealLater}).
                if (onFlank || flank != null && style == null) unsealLater = true;
                else unseal(level, worldPosition);
            }
            phase = Phase.RUMBLING;
        }
        askFlank(level, onFlank, style != null);
        // The rumble's count runs out at its next second, and the eruption opens as it always does.
        styleOverride = style;
        timer = Math.max(20, rumble);
        commandWindow = 0;
        setChanged();
        // Its ground held ticking from now, as a rumbling core holds it each second: a core found in loaded ground
        // beyond the simulation distance would otherwise wait for a player to come near.
        holdGround(level, worldPosition, 2);
        broadcastEruption(level, worldPosition.above());
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} made to erupt by command", worldPosition);
        return Answer.DONE;
    }

    /**
     * {@code /geology volcano unrest <minutes>}: its waking begins now and the eruption comes {@code ticks} from now,
     * the rumble at the end included (VolcanoClock.unrestTimer). The swarm, the warming springs and the steam blasts
     * are its own, drawn out or hurried to the time asked for. Its Plinian draw is made here, as the waking begins, by
     * the rules of a waking of its own: a large stratovolcano may draw one, and then wakes for as long as such a waking
     * lasts ({@link #ticksToEruption} tells the time it keeps). With the signs switched off (volcanoUnrest) none is
     * drawn, as none is then for a waking of its own, and it erupts at the time asked for.
     */
    public Answer unrestFor(ServerLevel level, int ticks) {
        return unrestFor(level, ticks, false);
    }

    /** What a command says of this waking's flank: asked for, or by a style asked for, taken back to the crater. */
    private void askFlank(ServerLevel level, boolean onFlank, boolean crater) {
        if (onFlank) {
            if (flank == null || !flank.found()) flank = new com.jeladastudios.ftsgeology.volcano.FlankVent(true, level.random.nextLong());
            flankWaited = 0;
        } else if (crater) {
            flank = null;
        }
        // None is drawn for a waking a command cuts short or decides, as no Plinian eruption is.
        if (onFlank || crater || phase == Phase.RUMBLING) flankDrawn = true;
    }

    /** The same, its eruption to come out of its flank if {@code onFlank} ({@link #eruptNow(ServerLevel,
     * com.jeladastudios.ftsgeology.volcano.EruptionStyle, boolean, int)}). */
    public Answer unrestFor(ServerLevel level, int ticks, boolean onFlank) {
        if (fieldPending) return Answer.UNFINISHED;
        if (phase == Phase.ERUPTING) return Answer.ERUPTING;
        if (phase == Phase.RUMBLING) return Answer.RUMBLING;
        if (onFlank && !flankMayOpen(level)) return Answer.NO_FLANK;
        if (onFlank) {
            // Not the great eruption its waking had drawn, and none drawn for this one.
            if (!fed(level)) return Answer.COLD;
            plinian = false;
            plinianDrawn = true;
        }
        if (!plinian && !fed(level)) return Answer.COLD;
        askFlank(level, onFlank, false);
        int t = com.jeladastudios.ftsgeology.volcano.VolcanoClock.unrestTimer(ticks, GeyserConfig.VOLCANO_RUMBLE_TICKS.get());
        // A large stratovolcano's far clock let go first: taken up at its next second, it would put its own time back.
        com.jeladastudios.ftsgeology.volcano.FarPlinian.forget(level, worldPosition);
        timer = t;
        commandWindow = t;
        unrest = 0;
        if (GeyserConfig.VOLCANO_UNREST.get() && !plinian && !plinianDrawn) {
            plinianDrawn = true;
            plinian = plinianDue(level, worldPosition.above());
            // Its waking drawn out to a Plinian waking's own length, from now.
            if (plinian) {
                timer = Math.max(t, plinianUnrestTicks());
                commandWindow = timer;
            }
        }
        setChanged();
        // Its ground held ticking from now, as a restless core holds it each second (see eruptNow).
        holdGround(level, worldPosition, 2);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} made restless by command, eruption in about {} s",
                worldPosition, ticksToEruption() / 20);
        return Answer.DONE;
    }

    /** Whether it is a dormant volcano's, its crater crusted over and its vent plugged ({@link #setSealed}). */
    public boolean sealedCrater() {
        return sealed;
    }

    /** The phase it is in, for {@code /geology volcano status}. */
    public Phase phase() {
        return phase;
    }

    /** Whether its waking has begun: its swarm and its other signs under way, the eruption minutes off. */
    public boolean isRestless() {
        return phase == Phase.DORMANT && restless;
    }

    /** Whether this waking ends in a great Plinian eruption, drawn already. */
    public boolean plinianComing() {
        return plinian;
    }

    /** Where its flank is to open or has opened, or null: an eruption from its crater, or no place found yet. */
    public BlockPos flankVent() {
        return flank != null && flank.found() ? flank.main() : null;
    }

    /** Whether it has no lava under it, so its clock stands still and it does not erupt. */
    public boolean cold(ServerLevel level) {
        return phase == Phase.DORMANT && !plinian && !fed(level);
    }

    /** Ticks until it erupts by its own clock, while its chunk ticks; none while it erupts. */
    public int ticksToEruption() {
        return com.jeladastudios.ftsgeology.volcano.VolcanoClock.ticksToEruption(phase.ordinal(), timer,
                GeyserConfig.VOLCANO_RUMBLE_TICKS.get());
    }

    /** Ticks its eruption still has to run; none unless it erupts. */
    public int eruptionLeft() {
        return phase == Phase.ERUPTING ? Math.max(0, timer) : 0;
    }

    /**
     * The key of its kind under {@code volcano.fts_geology.kind.}, as {@code /geology find} names a site's: a rift's
     * stratovolcano has its own. Null for a core saved before its kind was kept and whose shape says nothing.
     */
    public String kindKey() {
        com.jeladastudios.ftsgeology.volcano.VolcanoType k = kind != null ? kind : type;
        if (k == null) return null;
        String t = k.name().toLowerCase(java.util.Locale.ROOT);
        return rift && k == com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO ? t + "_rift" : t;
    }

    /**
     * Whether this waking is to end in a Plinian eruption: a large stratovolcano (magnitude 22 and up), its summit not
     * blown off already, the world stratoPlinianMinWorldDays old, by stratoPlinianChance, none of a volcano's own in the
     * world for stratoPlinianGapDays. Told to the players in the level if so.
     */
    private boolean plinianDue(ServerLevel level, BlockPos summit) {
        return drawPlinian(level, summit, magnitude, rift, kind);
    }

    /** {@link #plinianDue} for a volcano by what is known of it, here or away from everyone (FarPlinian). */
    public static boolean drawPlinian(ServerLevel level, BlockPos summit, int magnitude, boolean rift,
                                      com.jeladastudios.ftsgeology.volcano.VolcanoType kind) {
        double chance = GeyserConfig.STRATO_PLINIAN_CHANCE.get() * (rift ? RIFT_PLINIAN_SHARE : 1.0);
        if (chance <= 0 || kind != com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO || magnitude < 22) return false;
        if (com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.blown(level, summit.getX(), summit.getZ())) return false;
        // Not in a young world (stratoPlinianMinWorldDays), on its own clock; asked before the gap, so it is not spent.
        if (!com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.worldOldEnough(level.getGameTime(), GeyserConfig.STRATO_PLINIAN_MIN_WORLD_DAYS.get())) return false;
        long gap = (long) (GeyserConfig.STRATO_PLINIAN_GAP_DAYS.get() * 24_000);
        if (!com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.gapPassed(level, gap)) return false;
        if (level.random.nextDouble() >= chance) return false;
        // Its gap counted from now: another volcano waking in the next minutes does not draw one too.
        com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.reserve(level);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano at {} wakes for a Plinian eruption", summit);
        com.jeladastudios.ftsgeology.util.ServerReport.event("plinian_drawn", "at", summit, "magnitude", magnitude, "chance", chance,
                "wakingMinutes", GeyserConfig.STRATO_PLINIAN_UNREST_MINUTES.get());
        net.minecraft.network.chat.Component told = net.minecraft.network.chat.Component.translatable(
                "message.fts_geology.plinian.coming", summit.getX(), summit.getZ()).withStyle(net.minecraft.ChatFormatting.GOLD);
        for (net.minecraft.server.level.ServerPlayer p : level.players()) p.sendSystemMessage(told);
        return true;
    }
}
