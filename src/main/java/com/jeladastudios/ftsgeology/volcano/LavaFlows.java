// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.util.TickBudget;
import com.jeladastudios.ftsgeology.volcano.lava.LavaGrid;
import com.jeladastudios.ftsgeology.volcano.lava.LidRule;
import com.jeladastudios.ftsgeology.volcano.lava.PitFloor;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * The lava flows of the new model that are running (round 306, plan step 4), their tick and their commands.
 *
 * <p>At most {@code lavaMaxFlows} at once in the whole server (one in the prototype). Each level's flows run at the
 * end of that level's tick, from one pot: {@code min(TickBudget.slice(0.3), lavaFlowMsPerTick)}, shared out among
 * them. A flow that cannot do its physics in its share runs its clock slower (the status shows the clock and the
 * substeps it owes); its writes are held to {@code lavaWritesPerTick}. Nothing here scans blocks: a flow reads a
 * column's ground once, when its lava could first reach it.</p>
 *
 * <p>The command starts a flow, and with {@code lavaFlowModel} on so does each natural eruption (round 385, step 10:
 * {@link #startNatural}, sized by {@code EruptionLava}); with every slot taken the volcano waits for one and pours no
 * vanilla lava meanwhile (round 394, Y2), and a flow whose vent has stopped and whose lava lies at rest holds no slot.
 * Flows are not saved, though a volcano still erupting when the server is back starts what is left of its lava (round
 * 406): a server stopped in the middle of one keeps its
 * blocks, and the molten ones set on their own ({@link MoltenLavaBlock}'s orphan rule).</p>
 *
 * <p>Commands, for operators as the mod's other test commands are: {@code /geology lava start <x y z> [q] [minutes]
 * [fast|normal|slow]} (q the peak effusion rate in m3/s, default 15; minutes of effusion in game time, default 5; the
 * kind of eruption, round 375, by default a crater's own, seeded, and normal elsewhere: see {@code LavaFlow.Effusion}),
 * {@code /geology lava status} and {@code /geology lava stop} (every live cell set into rock at once, then the rock
 * written and the edges dressed).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class LavaFlows {

    private LavaFlows() {}

    static final List<LavaFlow> FLOWS = new ArrayList<>();
    /** Summits whose eruption's flow was started since the server started, by level ({@link #startedSince}). */
    private static final java.util.Set<String> NATURAL = new java.util.HashSet<>();

    static {
        MoltenLavaBlock.setOwner(new MoltenLavaBlock.Owner() {
            @Override
            public boolean owns(ServerLevel level, int x, int z) {
                return LavaFlows.owns(level, x, z);
            }

            @Override
            public void broken(ServerLevel level, int x, int z) {
                for (LavaFlow f : FLOWS) {
                    if (f.level == level) f.broken(x, z);
                }
            }

            @Override
            public com.jeladastudios.ftsgeology.block.CoolingCrustBlock.Rock rock(ServerLevel level, int x, int z) {
                return com.jeladastudios.ftsgeology.volcano.island.SeaIslands.on(level, x, z)
                        ? com.jeladastudios.ftsgeology.volcano.island.SeaIslands.crustRock(x, z)
                        : com.jeladastudios.ftsgeology.block.CoolingCrustBlock.Rock.BASALT;
            }
        });
    }

    /**
     * Whether a running flow, or a crater lake that stays molten ({@link LavaLakes}, round 375), answers for a column;
     * molten lava nothing answers for sets on its own.
     */
    public static boolean owns(ServerLevel level, int x, int z) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && f.owns(x, z)) return true;
        }
        return LavaLakes.owns(level, x, z);
    }

    /**
     * Writes now the columns flows taken over have let go and still hold queued within {@code r} of {@code (x, z)}
     * (review of round 389): a lid's blast digs the crater out next, and a let-go column written after the dig would
     * put the lid back. Returns the columns written.
     */
    static int settleHanded(ServerLevel level, int x, int z, double r) {
        int n = 0;
        for (LavaFlow f : FLOWS) {
            if (f.level == level && f.handedOff) n += f.writeHandedNear(x, z, r);
        }
        return n;
    }

    /**
     * Whether a running flow other than those in {@code besides} answers for a column (round 378): asked of a new vent
     * before the flows it takes over have let their columns go.
     */
    static boolean ownsBesides(ServerLevel level, int x, int z, java.util.Collection<LavaFlow> besides) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && !besides.contains(f) && f.owns(x, z)) return true;
        }
        return false;
    }

    /** Whether a flow other than {@code me}, or a kept lake, answers for a column: a wall to {@code me}'s lava. */
    static boolean ownsOther(ServerLevel level, int x, int z, LavaFlow me) {
        for (LavaFlow f : FLOWS) {
            if (f != me && f.level == level && f.owns(x, z)) return true;
        }
        return LavaLakes.owns(level, x, z);
    }

    /** Whether any flow is running. */
    public static boolean active() {
        return !FLOWS.isEmpty();
    }

    /** How many times the flows' share of a tick there is while an island's vent pours ({@link IslandLava}). */
    private static final int ISLAND_SHARE = 3;
    /** How many times that share its lava may take where a command has the birth run faster (round 420). */
    private static final int ISLAND_PACE = 4;

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        // Tephra falling round craters (round 389), a few columns a tick, flows or none.
        ConeGrowth.tick(level);
        if (FLOWS.isEmpty()) return;
        TickBudget.open(level.getServer().getTickCount());
        // An island being born pours several times what a volcano does, over thousands of columns (round 409): in the
        // common share its clock ran at a third and its lava did not come to the sea before the next pour. The island
        // itself hardly works while its lava runs, so that lava may take what the growing took.
        int island = 0;
        for (LavaFlow f : FLOWS) {
            if (f.level != level || f.state != LavaFlow.State.RUNNING || !f.pouring()) continue;
            if (com.jeladastudios.ftsgeology.volcano.island.SeaIslands.on(level, f.ventX, f.ventZ)) island = Math.max(island, Math.min(ISLAND_PACE, f.timelapse));
        }
        long pot = Math.min(TickBudget.slice(0.3), (long) (GeyserConfig.LAVA_FLOW_MS_PER_TICK.get() * 1e6 * (island > 0 ? ISLAND_SHARE : 1)));
        int here = 0, lapse = 1;
        for (LavaFlow f : FLOWS) {
            if (f.level != level) continue;
            here++;
            lapse = Math.max(lapse, f.timelapse);
        }
        // A flow in timelapse (round 375) may take its factor's share more, up to TIMELAPSE_MS a tick: an operator asked.
        if (lapse > 1) pot = Math.max(pot, Math.min(TIMELAPSE_MS, (long) (GeyserConfig.LAVA_FLOW_MS_PER_TICK.get() * 1e6 * lapse)));
        // So may an island's lava, told to keep up with a birth that runs faster (round 420), up to its own limit.
        if (island > 1) pot = Math.max(pot, (long) (GeyserConfig.LAVA_FLOW_MS_PER_TICK.get() * 1e6 * ISLAND_SHARE * island));
        if (here == 0) return;
        // The pot is shared by need (round 394, Y1): the flows that cost least last tick go first, each takes an even
        // share of what is left, and what a cheap flow leaves goes on to the dearer ones. An even split held a fast
        // flow beside slow ones to half its clock while they left most of their share unused, so the kinds of lava
        // ran at nearly one speed. The pot itself is unchanged.
        List<LavaFlow> mine = new ArrayList<>(here);
        for (LavaFlow f : FLOWS) if (f.level == level) mine.add(f);
        mine.sort(java.util.Comparator.comparingLong(f -> f.lastTickNanos));
        long left = Math.max(0L, pot);
        for (int i = 0; i < mine.size(); i++) {
            LavaFlow f = mine.get(i);
            long share = left / (mine.size() - i);
            long t0 = System.nanoTime();
            f.tick(share);
            long used = System.nanoTime() - t0;
            f.lastTickNanos = used;
            left = Math.max(0L, left - used);
        }
        if (level.getGameTime() % 100 == 0) dropLeftBehind(mine, level.getGameTime());
        for (Iterator<LavaFlow> it = FLOWS.iterator(); it.hasNext(); ) {
            LavaFlow f = it.next();
            if (f.level != level) continue;
            if (f.state == LavaFlow.State.DONE) {
                GeysersMod.LOGGER.info("Lava flow at {}, {} done: {} columns, reach {} blocks, {} blocks written, {} skipped, "
                                + "{} ms a tick on average, {} at worst, dressing {} at worst; {} fires lit, {} plants gone, "
                                + "{} snow layers melted, {} columns quenched", f.ventX, f.ventZ, f.columns(), f.reach(),
                        f.blocksWritten, f.blocksSkipped, fmt(f.meanMs(), 3), fmt(f.worstMs(), 3), fmt(f.worstDress / 1e6, 3),
                        f.touch.ignitions, f.touch.plantsGone + f.touch.plantsUnder, f.touch.snowLayers + f.touch.snowUnder,
                        f.touch.quenched);
                LavaWeathering.record(f);
                // The spatter and scoria its fountains threw, round its crater or vent (round 389, ConeGrowth).
                if (com.jeladastudios.ftsgeology.volcano.island.SeaIslands.on(level, f.ventX, f.ventZ)) IslandLava.spatter(level, f);
                else ConeGrowth.fall(level, f.ventX, f.ventZ, f.craterRadius(), com.jeladastudios.ftsgeology.volcano.lava.ConeRule.SPATTER_L,
                        f.spatterEighths(), "spatter");
                it.remove();
            }
        }
    }

    /**
     * Lets go of the oldest flows left behind in ground not in memory past {@link LidRule#LEFT_MOST} of them (round 406):
     * they hold no slot, so without a limit a long-running server gathered them until it stopped.
     */
    private static void dropLeftBehind(List<LavaFlow> mine, long now) {
        List<LavaFlow> left = new ArrayList<>();
        for (LavaFlow f : mine) if (f.leftBehind(now)) left.add(f);
        int go = LidRule.letGo(left.size());
        if (go == 0) return;
        left.sort(java.util.Comparator.comparingLong(f -> f.started));
        for (int i = 0; i < go; i++) {
            LavaFlow f = left.get(i);
            GeysersMod.LOGGER.info("Lava flow at {}, {} left behind in ground not in memory: let go", f.ventX, f.ventZ);
            f.leave();
        }
    }

    // What players change in the lava's way (round 406): the running flows read those columns again. Nothing is done
    // with no flow running, and a flow keeps only so many columns waiting (LavaFlow.changed).

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onPlaced(net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent event) {
        if (!FLOWS.isEmpty()) changed(event.getLevel(), event.getPos());
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onBroken(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && !event.isCanceled()) {
            com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.dug(level, event.getPos());
        }
        if (!FLOWS.isEmpty()) changed(event.getLevel(), event.getPos());
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onBlast(net.minecraftforge.event.level.ExplosionEvent.Detonate event) {
        if (FLOWS.isEmpty()) return;
        long last = Long.MIN_VALUE;
        for (net.minecraft.core.BlockPos p : event.getAffectedBlocks()) {
            long k = LavaLakes.col(p.getX(), p.getZ());
            if (k != last) changed(event.getLevel(), p);
            last = k;
        }
    }

    private static void changed(net.minecraft.world.level.LevelAccessor level, net.minecraft.core.BlockPos p) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level) f.changed(p.getX(), p.getZ());
        }
    }

    /**
     * The server is stopping, its world not saved yet (round 406): the flows are not saved, but what outlives them is
     * handed on: a crater's lake that stays molten, and the flow's ground, for its weathering.
     */
    @SubscribeEvent
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        for (LavaFlow f : FLOWS) {
            if (f.state == LavaFlow.State.DONE) continue;
            f.closing();
            LavaWeathering.record(f);
        }
    }

    /** The most a tick all flows in timelapse may take together, nanoseconds (round 375). */
    static final long TIMELAPSE_MS = 8_000_000L;

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        FLOWS.clear();
        NATURAL.clear();
        ConeGrowth.clear();
        // The timelapse is this world's: the next one opened in the same game starts at the usual pace (round 406).
        com.jeladastudios.ftsgeology.block.CoolingCrustBlock.lapse = 1;
    }

    // ------------------------------------------------------------------ commands

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        com.jeladastudios.ftsgeology.command.CommandAccess.register(event.getDispatcher(), Commands.literal("geology")
                .requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                .then(Commands.literal("lava")
                        .then(Commands.literal("start")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> start(ctx, 15.0, 5.0, null, false))
                                        .then(withKinds(Commands.argument("q", DoubleArgumentType.doubleArg(0.1, 1000.0))
                                                .executes(ctx -> start(ctx, DoubleArgumentType.getDouble(ctx, "q"), 5.0, null, true))
                                                .then(withKinds(Commands.argument("minutes", DoubleArgumentType.doubleArg(0.1, 600.0))
                                                        .executes(ctx -> start(ctx, DoubleArgumentType.getDouble(ctx, "q"),
                                                                DoubleArgumentType.getDouble(ctx, "minutes"), null, true)),
                                                        Double.NaN, Double.NaN, true)), Double.NaN, 5.0, true))
                                        .then(Commands.literal("fast").executes(ctx -> start(ctx, 15.0, 5.0, LavaFlow.Effusion.FAST, false)))
                                        .then(Commands.literal("normal").executes(ctx -> start(ctx, 15.0, 5.0, LavaFlow.Effusion.NORMAL, false)))
                                        .then(Commands.literal("slow").executes(ctx -> start(ctx, 15.0, 5.0, LavaFlow.Effusion.SLOW, false)))))
                        .then(Commands.literal("status").executes(LavaFlows::status))
                        .then(Commands.literal("weather").executes(LavaWeathering::status))
                        .then(Commands.literal("timelapse")
                                .then(Commands.argument("factor", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,
                                                LavaFlow.TIMELAPSE_MOST))
                                        .executes(LavaFlows::timelapse)))
                        .then(Commands.literal("save").executes(LavaFlows::saveNow))
                        .then(Commands.literal("census")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64))
                                                .executes(ctx -> census(ctx, 20, 1))
                                                .then(Commands.argument("every", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 12000))
                                                        .then(Commands.argument("times", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 10000))
                                                                .executes(ctx -> census(ctx,
                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "every"),
                                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "times"))))))))
                        .then(Commands.literal("break")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(LavaFlows::breakCrust)))
                        .then(Commands.literal("stop").executes(LavaFlows::stop))));
    }

    /**
     * Writes every loaded chunk to disk now, flushed (round 394, a test's snapshot): {@code save-all} is a dedicated
     * server's command only, so a scene run in a single-player client has none. Logs {@code LAVA_SAVED}.
     */
    private static int saveNow(CommandContext<CommandSourceStack> ctx) {
        boolean ok = ctx.getSource().getServer().saveEverything(true, true, true);
        GeysersMod.LOGGER.info("LAVA_SAVED ok={}", ok);
        return ok ? 1 : 0;
    }

    /** Counts a crater's lava from its blocks ({@link LavaCensus}, round 407), now and {@code times - 1} times more. */
    private static int census(CommandContext<CommandSourceStack> ctx, int every, int times)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        BlockPos p = BlockPosArgument.getBlockPos(ctx, "pos");
        String line = LavaCensus.ask(ctx.getSource().getLevel(), p.getX(), p.getZ(),
                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "radius"), every, times);
        ctx.getSource().sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    /** The flows with their vent within {@code r} of {@code (x, z)}, in a few words, for {@link LavaCensus}. */
    static String brief(ServerLevel level, int x, int z, int r) {
        StringBuilder b = new StringBuilder();
        for (LavaFlow f : FLOWS) {
            if (f.level != level || Math.hypot(f.ventX - x, f.ventZ - z) > r) continue;
            LavaGrid g = f.grid();
            b.append(String.format(Locale.ROOT, "| flow#%d %s %s emitted=%.0f molten=%.0f frozen=%.0f live=%d awake=%d waiting=%d mean=%.3f worst=%.2f ",
                    f.flowId, f.state, f.handedOff ? "handed" : f.effusion, g.emitted(), g.liveVolume(), g.frozen(), g.liveCells(),
                    g.awakeCells(), f.waitingColumns(), f.meanMs(), f.recentWorstMs()));
        }
        return b.toString();
    }

    /**
     * Breaks a crust as a player's pick does (round 394, T9, a test of the break path): the nearest column within
     * {@link #BREAK_LOOK} blocks of the given place whose top is a molten crust, else the column's top block at or under
     * it. It measures both sides of the break on its own, so the test does not take the break path's word: the melt
     * under the crust before (the eighths of molten lava in the column from the crust down, the crust's own
     * layers being the melt under its skin) and the open lava after (the eighths of open lava in the column). Logs
     * {@code LAVA_BREAK pos= block= molten_under= layers_out=}.
     */
    private static int breakCrust(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        net.minecraft.core.BlockPos at = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        net.minecraft.core.BlockPos p = null;
        for (int r = 0; r <= BREAK_LOOK && p == null; r++) {
            for (int dx = -r; dx <= r && p == null; dx++) {
                for (int dz = -r; dz <= r && p == null; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    net.minecraft.core.BlockPos q = columnTop(level, at.offset(dx, 0, dz));
                    net.minecraft.world.level.block.state.BlockState s = level.getBlockState(q);
                    if (s.getBlock() instanceof com.jeladastudios.ftsgeology.block.MoltenLavaBlock
                            && s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.STAGE) != com.jeladastudios.ftsgeology.block.MoltenLavaBlock.OPEN) p = q;
                }
            }
        }
        if (p == null) p = columnTop(level, at);
        net.minecraft.world.level.block.state.BlockState s = level.getBlockState(p);
        int before = moltenEighths(level, p, false);
        com.jeladastudios.ftsgeology.block.MoltenLavaBlock.breakCrust(level, p, s);
        int after = moltenEighths(level, p, true);
        String line = "LAVA_BREAK pos=" + p.getX() + "," + p.getY() + "," + p.getZ() + " kind=" + breakKind(s) + " block=" + s
                + " molten_under=" + before
                + " layers_out=" + after;
        GeysersMod.LOGGER.info(line);
        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(line), false);
        return 1;
    }

    /**
     * What the test break hit, by name (round 394, round 3): {@code crust} for molten lava under its skin (the crusted or
     * old stage, the lava block's own crust over its melt) and for a cooling crust block, {@code open} for open lava,
     * else {@code other}.
     */
    private static String breakKind(net.minecraft.world.level.block.state.BlockState s) {
        if (s.getBlock() instanceof com.jeladastudios.ftsgeology.block.MoltenLavaBlock) {
            return s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.STAGE) == com.jeladastudios.ftsgeology.block.MoltenLavaBlock.OPEN
                    ? "open" : "crust";
        }
        return s.getBlock() instanceof com.jeladastudios.ftsgeology.block.CoolingCrustBlock ? "crust" : "other";
    }

    /** How far round the given place the test break looks for a crust, blocks (three before round 394, round 3). */
    private static final int BREAK_LOOK = 6;

    /** The first block that is not air at or under {@code p}, sixteen down at most. */
    private static net.minecraft.core.BlockPos columnTop(ServerLevel level, net.minecraft.core.BlockPos p) {
        for (int i = 0; i < 16 && level.getBlockState(p).isAir(); i++) p = p.below();
        return p;
    }

    /** The eighths of molten lava from {@code p} down while it lasts (only open lava when {@code openOnly}). */
    private static int moltenEighths(ServerLevel level, net.minecraft.core.BlockPos p, boolean openOnly) {
        int sum = 0;
        net.minecraft.core.BlockPos.MutableBlockPos m = p.mutable();
        for (int i = 0; i < 16; i++, m.move(net.minecraft.core.Direction.DOWN)) {
            net.minecraft.world.level.block.state.BlockState s = level.getBlockState(m);
            if (!(s.getBlock() instanceof com.jeladastudios.ftsgeology.block.MoltenLavaBlock)) break;
            if (openOnly && s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.STAGE) != com.jeladastudios.ftsgeology.block.MoltenLavaBlock.OPEN) break;
            sum += s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.LAYERS);
        }
        return sum;
    }

    /**
     * Hangs the kind words (round 375: {@code fast}, {@code normal}, {@code slow}) under a start's argument node. NaN
     * q or minutes: read from the command's own arguments.
     */
    private static <T extends com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, T>> T withKinds(T node,
                                                                                                         double q, double minutes, boolean given) {
        for (LavaFlow.Effusion k : LavaFlow.Effusion.values()) {
            node.then(Commands.literal(k.name().toLowerCase(Locale.ROOT)).executes(ctx -> startKind(ctx, q, minutes, k, given)));
        }
        return node;
    }

    private static int startKind(CommandContext<CommandSourceStack> ctx, double q, double minutes, LavaFlow.Effusion kind,
                                 boolean given) {
        double rq = Double.isNaN(q) ? DoubleArgumentType.getDouble(ctx, "q") : q;
        double rm = Double.isNaN(minutes) ? DoubleArgumentType.getDouble(ctx, "minutes") : minutes;
        return start(ctx, rq, rm, kind, given);
    }

    /** What a start came to: the flow, or why none started (a lang key after {@code command.fts_geology.lava.}), and the flows it took over. */
    private static final class Launch {
        LavaFlow flow;
        String fail;
        /** Whether the flow ran in that crater already and goes on with the new eruption (round 407). */
        boolean goesOn;
        final List<LavaFlow> over = new ArrayList<>();
    }

    /**
     * Starts a flow at {@code (x, z)}: the command's and a volcano's (round 385) one way in. Takes over a flow still
     * live in the same crater, finds the vent's pit and its ground, and adds the flow; {@code asked} is the rate after
     * {@code lavaEffusionScale}.
     */
    private static Launch launch(ServerLevel level, int x0, int z0, double asked, double minutes, LavaFlow.Effusion kind,
                                 boolean given) {
        return launch(level, x0, z0, asked, minutes, kind, given, null, true);
    }

    /**
     * The same, for a natural eruption whose lava does {@code crater} in its crater (round 399, LavaFlow.start); null for
     * a command's. {@code pits} false: the vent stays where it is asked, no crater looked for round it (round 418).
     */
    private static Launch launch(ServerLevel level, int x0, int z0, double asked, double minutes, LavaFlow.Effusion kind,
                                 boolean given, com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater crater, boolean pits) {
        Launch out = new Launch();
        int most = GeyserConfig.LAVA_MAX_FLOWS.get();
        if (!Loaded.near(level, x0, z0, 16)) {
            out.fail = "unloaded";
            return out;
        }
        // A flow still live in the same crater, or whose lava the new vent stands on, is taken over (round 378,
        // LidRule): it stops, sets and lets the columns there go, so that the new flow finds the lid and blows it. It
        // does not count against the limit: it only writes its last rock.
        List<LavaFlow> over = new ArrayList<>();
        int handed = 0, resting = 0;
        for (LavaFlow o : FLOWS) {
            if (o.state == LavaFlow.State.DONE) continue;
            if (o.level != level) {
                // The limit is the whole server's: a flow at rest or left behind in another dimension holds none either.
                if (!o.holdsSlot(o.level.getGameTime())) resting++;
                continue;
            }
            if (o.handedOff) {
                handed++;
                continue;
            }
            int x = x0, z = z0;
            if (LidRule.takesOver(o.ventX, o.ventZ, x, z, LavaFlow.PIT_RADIUS, o.pit != null && o.pit.moved,
                    o.readNear(x, z, LidRule.RING + 2), o.lavaNear(x, z, LidRule.RING), false)) over.add(o);
            else if (!o.holdsSlot(level.getGameTime())) resting++;
        }
        if (LidRule.busy(FLOWS.size(), resting, over.size(), handed, most)) {
            out.fail = "busy";
            return out;
        }
        // Where the vent goes and whether it has ground, asked before any flow is stopped (review of round 378): a
        // start that fails must not cost a running flow its effusion. The columns of the flows to be taken over are
        // read as they stand.
        PitFloor.Result pit = pits ? LavaFlow.findPit(level, x0, z0, over) : PitFloor.none(x0, z0);
        if (!LavaFlow.ventHasGround(level, pit, over)) {
            out.fail = "no_ground";
            return out;
        }
        // A flow running in the very crater the new eruption opens in goes on, fed again (round 407): nothing of it is
        // stopped or set. One whose vent is elsewhere lets the ground at the new vent go, its own lake kept.
        LavaFlow on = null;
        for (LavaFlow o : over) {
            if (o.goesOn(pit) && (on == null || Math.hypot(o.ventX - pit.x, o.ventZ - pit.z) < Math.hypot(on.ventX - pit.x, on.ventZ - pit.z))) on = o;
        }
        for (LavaFlow o : over) {
            if (o == on) continue;
            o.parkLake();
            String was = o.state.name();
            long t0 = System.nanoTime();
            int let = o.handOver(pit.x, pit.z);
            GeysersMod.LOGGER.info("LAVA_TAKEOVER flow at {}, {} ({}) taken over by a new one at {}, {}: {} columns let go, "
                    + "{} blocks written now, {} columns queued, in {} ms", o.ventX, o.ventZ, was, x0, z0,
                    let, o.givenBlocks, o.handedLeft(), fmt((System.nanoTime() - t0) / 1e6, 2));
            out.over.add(o);
        }
        LavaFlow f = on;
        if (on != null) {
            on.again(pit, x0, z0, asked, minutes, kind, given, crater);
            out.goesOn = true;
        } else {
            f = LavaFlow.start(level, pit, x0, z0, asked, minutes, kind, given, !over.isEmpty(), crater);
            if (f == null) {
                out.fail = "no_ground";
                return out;
            }
            FLOWS.add(f);
        }
        GeysersMod.LOGGER.info("Lava flow started at {}, {}: {} m3/s at the peak for {} game minutes, clock {}",
                x0, z0, fmt(f.qPeak, 1), fmt(f.minutes, 1), fmt(f.clock(), 0));
        if (f.lidThrown > 0) GeysersMod.LOGGER.info("LAVA_LID blown at {}, {}: {} blocks of crust thrown out", f.ventX, f.ventZ, f.lidThrown);
        out.flow = f;
        return out;
    }

    private static String summit(ServerLevel level, int x, int z) {
        return level.dimension().location() + "|" + x + "|" + z;
    }

    /**
     * Notes that the eruption of the volcano with its summit at {@code (x, z)} has had its flow in this run of the server
     * (round 406): flows are not saved, so an eruption loaded in the middle of one that none is noted for lost its own.
     */
    public static void noteStarted(ServerLevel level, int x, int z) {
        NATURAL.add(summit(level, x, z));
    }

    /** Whether {@link #noteStarted} was called for that summit since the server started. */
    public static boolean startedSince(ServerLevel level, int x, int z) {
        return NATURAL.contains(summit(level, x, z));
    }

    /**
     * A natural eruption's lava through the model (round 385, plan step 10): a flow of this kind, peak rate (m3/s,
     * before {@code lavaEffusionScale}) and length at the volcano's summit. Null when it started; else why not, as
     * {@link #launch} names it: {@code busy} (the flow slots are full) or {@code unloaded}, which the volcano waits out
     * (round 394, Y2: {@code EruptionLava.waitsFor}), or {@code no_ground}, for which it pours its old vanilla lava.
     */
    public static String startNatural(ServerLevel level, int x, int z, double q, double minutes,
                                       com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Kind kind) {
        return startNatural(level, x, z, q, minutes, kind, com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater.FLOW);
    }

    /**
     * The same, its lava doing {@code crater} in the crater it pours into (round 399, the owner's L9): a Strombolian
     * eruption's lake to the brim and over, a Vulcanian one's crusted dome.
     */
    public static String startNatural(ServerLevel level, int x, int z, double q, double minutes,
                                       com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Kind kind,
                                       com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater crater) {
        LavaFlow.Effusion k = switch (kind) {
            case FAST -> LavaFlow.Effusion.FAST;
            case SLOW -> LavaFlow.Effusion.SLOW;
            default -> LavaFlow.Effusion.NORMAL;
        };
        Launch l = launch(level, x, z, q * GeyserConfig.LAVA_EFFUSION_SCALE.get(), minutes, k, true, crater, true);
        // Why none started is the volcano's to log (round 394, Y2): it tries again every few seconds while it waits.
        if (l.flow == null) return l.fail == null ? "no_ground" : l.fail;
        noteStarted(level, x, z);
        GeysersMod.LOGGER.info("LAVA_NATURAL flow at {}, {}: {} {} m3/s for {} game minutes, {} taken over, crater {}, {}",
                l.flow.ventX, l.flow.ventZ, k, fmt(l.flow.qPeak, 1), fmt(l.flow.minutes, 1), l.over.size(), crater,
                l.goesOn ? "goes on in its own lava" : "a new flow");
        return null;
    }

    /**
     * A flank eruption's lava through the model (round 418, {@link FlankVent}): poured from a row of vents, {@code row}
     * their x and z one after the other, the first the flow's own; held to {@code lavaReachBlocks} from the volcano's
     * crater round {@code (cx, cz)}, {@code craterR} blocks wide, and not from the vent. Null when it started; else why
     * not, as {@link #startNatural} says it.
     */
    static String startFlank(ServerLevel level, int cx, int cz, int craterR, int[] row, double q, double minutes,
                             com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Kind kind) {
        LavaFlow.Effusion k = switch (kind) {
            case FAST -> LavaFlow.Effusion.FAST;
            case SLOW -> LavaFlow.Effusion.SLOW;
            default -> LavaFlow.Effusion.NORMAL;
        };
        Launch l = launch(level, row[0], row[1], q * GeyserConfig.LAVA_EFFUSION_SCALE.get(), minutes, k, true, null, false);
        if (l.flow == null) return l.fail == null ? "no_ground" : l.fail;
        l.flow.reachFrom(cx, cz, craterR);
        l.flow.row(row);
        noteStarted(level, cx, cz);
        GeysersMod.LOGGER.info("LAVA_FLANK flow at {}, {} on the flank of the volcano at {}, {}: {} {} m3/s for {} game minutes, {} vents",
                l.flow.ventX, l.flow.ventZ, cx, cz, k, fmt(l.flow.qPeak, 1), fmt(l.flow.minutes, 1), row.length / 2);
        return null;
    }

    /** Whether a running flow has shown lava at a column, molten or set, or is about to (round 418). */
    static boolean lavaAt(ServerLevel level, int x, int z) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && (f.hadLava(x, z) || f.awaitsLava(x, z))) return true;
        }
        return false;
    }

    /** The running flows read a column's ground again: something other than a player laid a block there (round 418). */
    static void groundLaid(ServerLevel level, net.minecraft.core.BlockPos p) {
        changed(level, p);
    }

    /** The lava of an island born at sea (round 409, {@link IslandLava}): poured, or fed on, at its vent as it is asked for. */
    static String startIsland(ServerLevel level, int x, int z, double q, double minutes) {
        Launch l = launch(level, x, z, q, minutes, LavaFlow.Effusion.NORMAL, true);
        if (l.flow == null) return l.fail == null ? "no_ground" : l.fail;
        l.flow.evenSeconds = IslandLava.EVEN;
        return null;
    }

    /**
     * The lava of an island's later eruption (round 423): poured, or fed on, from a row of columns, x and z one after the
     * other, the first the flow's own; no crater is looked for round it, as it comes out at the foot of its cone.
     */
    static String startIsland(ServerLevel level, int[] row, double q, double minutes) {
        Launch l = launch(level, row[0], row[1], q, minutes, LavaFlow.Effusion.NORMAL, true, null, false);
        if (l.flow == null) return l.fail == null ? "no_ground" : l.fail;
        l.flow.row(row);
        l.flow.evenSeconds = IslandLava.EVEN;
        return null;
    }

    /**
     * Stops the flows running whose vent lies within {@code r} blocks of a place and lets their lava go cold over
     * {@code over} ticks at the usual pace, its edges first (round 422, {@link LavaFlow#stop(long)}).
     */
    static void goCold(ServerLevel level, int x, int z, int r, long over) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && f.state == LavaFlow.State.RUNNING && Math.hypot(f.ventX - x, f.ventZ - z) <= r) f.stop(over);
        }
    }

    /** Whether a flow whose vent lies within {@code r} blocks of a place is not done yet. */
    static boolean unfinished(ServerLevel level, int x, int z, int r) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && f.state != LavaFlow.State.DONE && Math.hypot(f.ventX - x, f.ventZ - z) <= r) return true;
        }
        return false;
    }

    /** Whether a flow whose vent lies within {@code r} blocks of a place, running or going cold, shows molten lava at a column. */
    static boolean moltenAt(ServerLevel level, int x, int z, int r, int cx, int cz) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && Math.hypot(f.ventX - x, f.ventZ - z) <= r && f.moltenAt(cx, cz)) return true;
        }
        return false;
    }

    /** Runs the flows whose vent lies within {@code r} blocks of a place, and those going cold there, so many times as fast. */
    static void pace(ServerLevel level, int x, int z, int r, int times) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && !f.handedOff && Math.hypot(f.ventX - x, f.ventZ - z) <= r) f.timelapse = times;
        }
    }

    /** Stops the flows whose vent lies within {@code r} blocks of a place, all at once; true once none of them has rock left to write. */
    static boolean ended(ServerLevel level, int x, int z, int r) {
        boolean done = true;
        for (LavaFlow f : FLOWS) {
            if (f.level != level || f.state == LavaFlow.State.DONE || Math.hypot(f.ventX - x, f.ventZ - z) > r) continue;
            if (f.state == LavaFlow.State.RUNNING || f.cooling()) f.stop(0);
            done = false;
        }
        return done;
    }

    /** The flow still running whose vent lies within {@code r} blocks of a place, or null. */
    static LavaFlow runningAt(ServerLevel level, int x, int z, int r) {
        for (LavaFlow f : FLOWS) {
            if (f.level == level && f.state == LavaFlow.State.RUNNING && !f.handedOff && Math.hypot(f.ventX - x, f.ventZ - z) <= r) return f;
        }
        return null;
    }

    private static int start(CommandContext<CommandSourceStack> ctx, double q, double minutes, LavaFlow.Effusion kind,
                             boolean given) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel level = src.getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        int most = GeyserConfig.LAVA_MAX_FLOWS.get();
        Launch l = launch(level, pos.getX(), pos.getZ(), q * GeyserConfig.LAVA_EFFUSION_SCALE.get(), minutes, kind, given);
        for (LavaFlow o : l.over) {
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.taken_over", o.ventX, o.ventZ), true);
        }
        if (l.flow == null) {
            if ("busy".equals(l.fail)) src.sendFailure(Component.translatable("command.fts_geology.lava.busy", most));
            else src.sendFailure(Component.translatable("command.fts_geology.lava." + l.fail));
            return 0;
        }
        LavaFlow f = l.flow;
        double rate = f.qPeak;
        if (l.goesOn) src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.goes_on", f.ventX, f.ventZ), true);
        src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.started", pos.getX(), pos.getY(), pos.getZ(),
                fmt(rate, 1), fmt(minutes, 1)), true);
        src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.kind."
                + f.effusion.name().toLowerCase(Locale.ROOT)), true);
        // An old crusted lid blown apart (round 375), in a crater or over one filled to its brim (round 378).
        if (f.lidThrown > 0) {
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.lid_blown", f.lidThrown), true);
        }
        if (f.pit != null && f.pit.moved) {
            // Asked for in a crater: the vent went to its floor (round 355); the notch is where the pond will spill.
            String spill = fmt(f.pitSpillBlocks(), 1);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.vent_moved", f.ventX, f.ventZ,
                    f.pit.notchX, f.pit.notchZ, spill), true);
            // The crater's lake (round 375): whether it stays molten, crusts into a lid or sets (round 395, LakeRule).
            String fate = f.fateName();
            src.sendSuccess(() -> Component.translatable("molten".equals(fate) ? "command.fts_geology.lava.lake_molten"
                    : "lid".equals(fate) ? "command.fts_geology.lava.lake_crusts" : "command.fts_geology.lava.lake_sets"), true);
            // How long it takes to fill, or that this flow is too small to: the crater's lava stays in the crater.
            String hold = fmt(f.pitHoldM3() / 1000.0, 0);
            double fill = f.pitFillGameSeconds();
            if (Double.isNaN(fill)) {
                String pour = fmt(f.totalPour() / 1000.0, 0);
                src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.pit_short", hold, pour), true);
            } else {
                String mins = fmt(fill / 60.0, 1);
                src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.pit_fill", hold, mins), true);
            }
        }
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        // The crater lakes kept after their flows (round 395): one log line each, for the tests.
        for (String line : LavaLakes.report(src.getLevel())) GeysersMod.LOGGER.info(line);
        if (FLOWS.isEmpty()) {
            src.sendFailure(Component.translatable("command.fts_geology.lava.none"));
            return 0;
        }
        for (LavaFlow f : FLOWS) {
            LavaGrid g = f.grid();
            String state = f.state == LavaFlow.State.RUNNING ? (f.paused ? "paused" : "running")
                    : f.state == LavaFlow.State.DRESSING ? "dressing" : "finishing";
            double emitted = g.emitted(), molten = g.liveVolume(), set = g.frozen();
            double error = emitted <= 0.0 ? 0.0 : Math.abs(emitted - molten - set - g.drained()) / emitted * 100.0;
            String line1 = String.format(Locale.ROOT, "LAVA_STATUS x=%d z=%d state=%s modelh=%.2f live=%d awake=%d cols=%d reach=%d deepest=%d",
                    f.ventX, f.ventZ, state, g.time() / 3600.0, g.liveCells(), g.awakeCells(), f.columns(), f.reach(), f.deepest);
            String line2 = String.format(Locale.ROOT, "LAVA_COST mean=%.3f worst=%.3f recent=%.3f owed=%d lost=%d writesWaiting=%d written=%d skipped=%d",
                    f.meanMs(), f.worstMs(), f.recentWorstMs(), f.owed(), f.substepsLost, f.waitingColumns(), f.blocksWritten, f.blocksSkipped);
            String line3 = String.format(Locale.ROOT, "LAVA_LEDGER emitted=%.1f inherited=%.1f molten=%.1f frozen=%.1f sea=%.1f error=%.4f%%",
                    emitted, g.inherited(), molten, set, g.drained(), error);
            GeysersMod.LOGGER.info(line1);
            GeysersMod.LOGGER.info(line2);
            GeysersMod.LOGGER.info(line3);
            GeysersMod.LOGGER.info(String.format(Locale.ROOT, "LAVA_PARTS since last status: substeps %.3f, refresh %.3f, writes %.3f, dress %.3f ms at worst in a tick; a substep %.3f ms on average (%d run), awake %d",
                    f.worstSteps / 1e6, f.worstRefresh / 1e6, f.worstWrites / 1e6, f.worstDress / 1e6,
                    f.substepsRun == 0 ? 0.0 : f.physicsNanos / 1e6 / f.substepsRun, f.substepsRun, g.awakeCells()));
            GeysersMod.LOGGER.info(f.partsStatus());
            LavaTouch t = f.touch;
            double touchMs = t.meanMs(f.lastTicks);
            GeysersMod.LOGGER.info(f.touchStatus());
            GeysersMod.LOGGER.info(f.wallStatus());
            GeysersMod.LOGGER.info(f.coolStatus());
            GeysersMod.LOGGER.info(f.characterStatus());
            String pond = f.pondStatus();
            if (pond != null) GeysersMod.LOGGER.info(pond);
            GeysersMod.LOGGER.info(f.waterStatus());
            String field = f.fieldStatus();
            GeysersMod.LOGGER.info(field);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.status_field", field), false);
            f.worstSteps = f.worstRefresh = f.worstWrites = f.worstDress = 0L;
            f.physicsNanos = f.substepsRun = 0L;
            double hoursPerGameSecond = f.clock() / 3600.0;
            double ticksRun = Math.max(1L, f.ticks);
            double clockShare = g.time() / (ticksRun / 20.0 * f.clock());
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.status", f.ventX, f.ventZ,
                    Component.translatable("command.fts_geology.lava.state." + state), fmt(g.time() / 3600.0, 2),
                    fmt(emitted, 0) + " m3", g.liveCells(), g.awakeCells(), f.columns(), f.reach(), f.deepest), false);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.status_cost", fmt(f.meanMs(), 3),
                    fmt(f.worstMs(), 3), fmt(f.recentWorstMs(), 3), f.owed(),
                    fmt(clockShare * 100.0, 0) + "% (" + fmt(hoursPerGameSecond * 60.0, 2) + " h/min)"), false);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.status_writes", f.waitingColumns(),
                    f.blocksWritten, f.blocksSkipped), false);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.status_ledger", fmt(emitted, 1),
                    fmt(molten, 1), fmt(set, 1), fmt(error, 4) + "%"), false);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.status_touch", t.ignitions,
                    t.plantsGone + t.plantsUnder, t.snowLayers + t.snowUnder, t.quenched, fmt(touchMs, 3)), false);
        }
        return FLOWS.size();
    }

    /**
     * {@code /geology lava timelapse <factor>} (round 375): every flow in the level runs that many times faster, its
     * spreading, crusting and setting alike, the server spending up to that many times the flows' share of a tick on
     * them (10 ms at most). 1 is normal again. For operators, as the other commands; a single player's own world needs
     * its cheats on, as for every /geology command.
     */
    private static int timelapse(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        int factor = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "factor");
        // The set crust goes cold by the same factor (round 394), whether or not a flow still runs.
        com.jeladastudios.ftsgeology.block.CoolingCrustBlock.lapse = factor;
        int n = 0;
        for (LavaFlow f : FLOWS) {
            if (f.level != src.getLevel()) continue;
            f.timelapse = factor;
            n++;
        }
        if (n == 0) {
            // Nothing flows here, but the factor holds: for the crust still cooling and the craters' lakes.
            GeysersMod.LOGGER.info("Lava timelapse {}, no flow running", factor);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.timelapse.set", factor), true);
            return 1;
        }
        double ms = Math.min(TIMELAPSE_MS / 1e6, GeyserConfig.LAVA_FLOW_MS_PER_TICK.get() * factor);
        GeysersMod.LOGGER.info("Lava timelapse {} on {} flows", factor, n);
        src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.timelapse", factor, fmt(ms, 1)), true);
        return 1;
    }

    /** Ticks over which a flow stopped by command goes cold: a minute, for whoever waits for it (round 422). */
    private static final int COMMAND_COOLS = 1200;

    /** Stops every flow: its lava stands still and goes cold in a minute, its edges first; asked again, at once. */
    private static int stop(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (FLOWS.isEmpty()) {
            src.sendFailure(Component.translatable("command.fts_geology.lava.none"));
            return 0;
        }
        for (LavaFlow f : FLOWS) {
            int live = f.stop(f.cooling() ? 0 : COMMAND_COOLS);
            int waiting = f.waitingColumns() + f.coolingColumns();
            GeysersMod.LOGGER.info("Lava flow at {}, {} stopped: {} live cells set, {} columns to write", f.ventX, f.ventZ, live, waiting);
            src.sendSuccess(() -> Component.translatable("command.fts_geology.lava.stopped", live, waiting), true);
        }
        return 1;
    }

    private static String fmt(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }
}
