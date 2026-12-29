package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.ShownBoundary;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An automatic experiment ({@code /geology experiment run <plan>}): builds the houses of a plan
 * ({@link ExperimentPlan}) from one template ({@link HouseTemplate}) on ground patches it lays itself, then sets off the
 * plan's fixed quake ({@link FixedQuake}) as many times as the plan says, writing a row for every house after each, and
 * puts every house and its ground back exactly as they were built before the next.
 *
 * <p><b>The steps.</b> The chunks of the houses (and the epicentre's) are held by a ticket of the run's own and loaded,
 * without stopping the server, as the game loads any chunk; then each site's ground is checked ({@link #site}: refused
 * where water, lava or ice lies on it, where higher ground round it would stand as a wall of more than
 * {@link #MOST_WALL} blocks over the cut patch, or where its ground rises and falls more than the plan's
 * {@code max_spread}) and its house built;
 * then each house's region (the patch, a ring round it, the air over it) is taken cell by cell ({@link RegionCells})
 * and the house is marked, as {@code /geology built mark} does. The sites are slots: in every repeat the houses of a
 * distance are shuffled over its slots ({@link ExperimentPlan#assign}, seed {@link ExperimentPlan#repeatSeed}, written
 * as {@code slot_seed}), so no factor always stands at the same place in the row. Then, for each repeat: every region
 * is put back to what was taken (nothing to put back the first time), and where another house stands in the slot now,
 * it is built there and its region taken again; each house's snapshot is taken again; the run waits a little and until
 * no quake and nothing it brought down is still moving; every region is compared with what was taken, block for block,
 * the count of cells that differ going into the rows ({@code restore_diffs}, 0 when all is well), hostile mobs in the
 * regions are sent away, and the quake is set off; and when the experiment's own watch says it is over
 * ({@link Experiments}: shaking, walls, liquefied ground and slides all quiet), the rows go to the run's file instead
 * of the quake's own. After the last repeat the regions are put back once more, experiment mode is set back to what
 * it was before the run, and the run lets the chunks go.</p>
 *
 * <p><b>The cost.</b> The work goes a house at a time, as many houses in a tick as fit in {@link #BUDGET_NANOS} (at
 * least one): a house is some five thousand cells read or written. Nothing scans while the quake runs. The longest tick
 * of the server and of the run's own work are kept and told by {@code /geology experiment run status}.</p>
 *
 * <p><b>The files</b>, in {@code config/fts_geology/experiments/runs/}: {@code <world>-<plan>-<date>-<time>.csv}, the
 * experiment file's columns ({@link ExperimentCsv}) after the run's own ({@link #RUN_COLUMNS}); and beside it
 * {@code ...-restore.csv}, a row for each house each time its region was put back: cells put back and cells still
 * different after (0). One run at a time, kept in memory only: a restart ends it (the rows written stay; the houses
 * stand as the last quake left them).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ExperimentRun {

    private ExperimentRun() {}

    /** Holds a house's chunk and the rings round it while the run lasts; renewed, it runs out a little after the run. */
    private static final int TICKET_TICKS = 600, TICKET_DISTANCE = 3;
    private static final TicketType<ChunkPos> TICKET = TicketType.create("fts_geology_experiment_run",
            java.util.Comparator.comparingLong(ChunkPos::toLong), TICKET_TICKS);
    /** How many chunks round each house must be loaded before it is built: the ground the hilltop term reads. */
    private static final int LOADED_RING = 2;
    /** The run's work in one tick, after which it waits for the next (one house at least). */
    private static final long BUDGET_NANOS = 10_000_000L;
    /** The longest the chunks are waited for, ticks. */
    private static final int LOAD_WAIT = 12_000;
    /** A tick longer than this counts as slow in the status. */
    private static final long SLOW_NANOS = 50_000_000L;
    /** Block changes made in building and putting back: the clients told, no neighbour updates, no drops. */
    private static final int FLAGS = 2 | 16;
    /** The ticks waited after the houses are put back before the regions are compared and the quake set off. */
    private static final int SETTLE_TICKS = 40;
    /** How far round a house's middle its site is checked, blocks: the region and two more. */
    static final int SITE_REACH = HouseTemplate.REGION + 2;
    /**
     * The most the ground round a site may stand over the top of its patch, blocks: the patch is cut level, so higher
     * ground round it is left as a wall; at three blocks over three columns Landslides count a slope steep
     * ({@code Landslides.STEEP}), so a wall of two cannot start a slide onto the house from outside its region.
     */
    static final int MOST_WALL = 2;

    /** The run's own columns, before the experiment file's. */
    public static final List<String> RUN_COLUMNS = List.of("run_id", "plan", "repeat", "factor", "level",
            "target_distance", "house_material", "house_footing", "house_isolator", "house_soil", "along_fault",
            "slot_seed", "restore_diffs");
    /** The restore file's columns. */
    public static final List<String> RESTORE_COLUMNS = List.of("run_id", "after_repeat", "house", "region_cells",
            "cells_put_back", "diffs_after", "items_removed");

    /** Where a run is. */
    public enum Stage { LOADING, BUILDING, CAPTURE, PREPARE, WAITING, QUAKE, FINAL, DONE }

    /**
     * A slot of the run, with the house that stands there: its site, the top of its ground patch, the house it is to
     * have in this repeat ({@code spec}) and the one built there now ({@code builtSpec}), its region as taken and what
     * of it counts as built.
     */
    static final class House {
        final ExperimentPlan.Site site;
        ExperimentPlan.HouseSpec spec, builtSpec;
        int groundY = Integer.MIN_VALUE;
        RegionCells<BlockState> region;
        final Map<Long, CompoundTag> blockEntities = new HashMap<>();
        final LongSet built = new LongOpenHashSet();
        int restoreDiffs;
        /** The repeat after which the region was last put back (or built afresh): FINAL skips it when that is the last. */
        int lastPutBack;

        House(ExperimentPlan.Site site) {
            this.site = site;
            this.spec = site.spec();
        }

        ExperimentPlan.Site site() {
            return site;
        }

        /** The name of the house to stand here in this repeat. */
        String name() {
            return spec.name();
        }

        ChunkPos chunk() {
            return new ChunkPos(site.x() >> 4, site.z() >> 4);
        }
    }

    /** The run going on. */
    static final class Run {
        final ResourceKey<Level> dimension;
        final ExperimentPlan.Plan plan;
        final String id;
        final Path file, restoreFile;
        final List<House> houses = new ArrayList<>();
        final double strike;
        /** The world's seed (for the slot order), the slot seed of the repeat going on, and experiment mode before the run. */
        long worldSeed, repeatSeed;
        boolean modeBefore;
        Stage stage = Stage.LOADING;
        int repeat = 1, done, cursor, rows, restoreRows, totalDiffs;
        long stageTick, startTick;
        final long startNanos = System.nanoTime();
        long repeatNanos;
        ExperimentHouses.QuakeRecord quake;
        boolean stopping;
        long maxTickAll, maxTickRepeats, maxWork, slowTicks, ticks;
        final List<Double> repeatSeconds = new ArrayList<>();

        Run(ResourceKey<Level> dimension, ExperimentPlan.Plan plan, String id, Path file, Path restoreFile, double strike) {
            this.dimension = dimension;
            this.plan = plan;
            this.id = id;
            this.file = file;
            this.restoreFile = restoreFile;
            this.strike = strike;
        }
    }

    private static Run RUN;

    /**
     * How the last run ended, for {@link ExperimentAuto}: its id, its file, whether it was stopped, its rows and
     * seconds. Only a run that reached its end is told here; one that failed or was ended by the server stopping is not.
     */
    public record Finished(String id, Path file, boolean stopped, int rows, double seconds) {}

    private static Finished LAST_FINISHED;

    /** How the last run that reached its end ended, or null. */
    public static Finished lastFinished() {
        return LAST_FINISHED;
    }

    /** What a status line tells. */
    public record Status(String id, Stage stage, int repeat, int repeats, int houses, int rows, double seconds,
                         double maxTickMs, double maxTickRepeatsMs, long slowTicks, double maxWorkMs, int diffs,
                         Path file, List<Double> repeatSeconds) {}

    // === The files ===========================================================

    /** The folder of the plans. */
    public static Path plansFolder() {
        return Experiments.folder().resolve("plans");
    }

    /** The folder of the runs' files. */
    public static Path runsFolder() {
        return Experiments.folder().resolve("runs");
    }

    /** Writes the example plan into the plans folder where it is not there yet; the file, or null where it failed. */
    public static Path writeExample() {
        Path f = plansFolder().resolve("example.json");
        try {
            Files.createDirectories(f.getParent());
            if (!Files.exists(f)) Files.writeString(f, ExperimentPlan.EXAMPLE, StandardCharsets.UTF_8);
            return f;
        } catch (IOException e) {
            GeysersMod.LOGGER.warn("Could not write the example experiment plan {}: {}", f, e.toString());
            return null;
        }
    }

    /** The plans in the folder, by name (the file name without .json). */
    public static List<String> plans() {
        List<String> out = new ArrayList<>();
        try (var s = Files.list(plansFolder())) {
            s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".json"))
                    .map(n -> n.substring(0, n.length() - 5)).filter(ExperimentPlan::goodName).sorted().forEach(out::add);
        } catch (IOException ignored) {
            // no folder yet: no plans
        }
        return out;
    }

    // === Starting and stopping ==============================================

    /** Why a run could not start, as a lang key and its arguments; or a started run's id. */
    public record Started(boolean ok, String key, Object[] args) {}

    /**
     * The bearing the houses are laid out along: the plan's, or where it gives none the one the fixed quake will take
     * itself at the epicentre (FixedQuake#start). Any thread (the plate readings are).
     */
    static double strike(ServerLevel level, double given, int x, int z) {
        if (!Double.isNaN(given)) return given;
        ShownBoundary.Reading shown = ShownBoundary.at(level, x, z);
        return FixedQuake.strike(Double.NaN, shown.sample().onFault(), shown.distance() <= FixedQuake.BELT_REACH,
                shown.strikeX(), shown.strikeZ()).degrees();
    }

    /** A plan read from its file, with its JSON text; or why it could not be read ({@code plan} null). */
    public record PlanFile(ExperimentPlan.Plan plan, String json, Path file, Started refused) {}

    /** Reads a plan from the plans folder by name. */
    public static PlanFile readPlan(String name) {
        if (!ExperimentPlan.goodName(name)) {
            return new PlanFile(null, null, null, new Started(false, "command.fts_geology.run.bad_name", new Object[]{name}));
        }
        Path f = plansFolder().resolve(name + ".json");
        if (!Files.isRegularFile(f)) {
            return new PlanFile(null, null, f, new Started(false, "command.fts_geology.run.no_plan", new Object[]{f.toString()}));
        }
        try {
            String json = Files.readString(f, StandardCharsets.UTF_8);
            return new PlanFile(ExperimentPlan.parse(name, json), json, f, null);
        } catch (IOException e) {
            return new PlanFile(null, null, f, new Started(false, "command.fts_geology.run.bad_plan", new Object[]{f.toString(), e.toString()}));
        } catch (ExperimentPlan.PlanException e) {
            return new PlanFile(null, null, f, new Started(false, "command.fts_geology.run.bad_plan", new Object[]{f.toString(), e.getMessage()}));
        }
    }

    /** Reads the plan and starts its run in a level. Server thread. */
    public static Started start(ServerLevel level, String name) {
        if (RUN != null) return new Started(false, "command.fts_geology.run.busy", new Object[]{RUN.id});
        PlanFile read = readPlan(name);
        if (read.plan() == null) return read.refused();
        ExperimentPlan.Plan plan = read.plan();
        if (!GeyserConfig.QUAKES_ENABLED.get() || !Earthquake.hasPlates(level)) {
            return new Started(false, "command.fts_geology.fixed.failed", new Object[0]);
        }
        if (Experiments.pending(level) != null) {
            return new Started(false, "command.fts_geology.run.quake_pending", new Object[0]);
        }
        double strike = strike(level, plan.strike(), plan.epicentreX(), plan.epicentreZ());
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String id = name + "-" + stamp;
        String base = Experiments.worldPart(level) + "-" + id;
        Run run = new Run(level.dimension(), plan, id, runsFolder().resolve(base + ".csv"),
                runsFolder().resolve(base + "-restore.csv"), strike);
        for (ExperimentPlan.Site s : ExperimentPlan.layout(plan, strike)) run.houses.add(new House(s));
        run.worldSeed = level.getSeed();
        assign(run);
        run.startTick = level.getServer().getTickCount();
        run.stageTick = run.startTick;
        // Experiment mode: no aftershocks, no natural quakes and no volcano woken while the run lasts; set back after.
        run.modeBefore = Experiments.mode();
        if (!run.modeBefore) {
            GeyserConfig.EXPERIMENT_MODE.set(true);
            GeyserConfig.SPEC.save();
        }
        RUN = run;
        hold(level, run);
        GeysersMod.LOGGER.info("Experiment run {}: {} houses, {} repeats, M{} {} at {} {}, strike {}, file {}", id,
                run.houses.size(), plan.repeats(), plan.magnitude(), plan.faultType(), plan.epicentreX(), plan.epicentreZ(),
                String.format(Locale.ROOT, "%.1f", strike), run.file);
        for (House h : run.houses) {
            GeysersMod.LOGGER.info("Experiment run {}: slot at {} {} ({} blocks along), repeat 1 house {} ({} {}), slot seed {}",
                    id, h.site().x(), h.site().z(), String.format(Locale.ROOT, "%.0f", h.site().along()), h.name(),
                    h.spec.factor(), h.spec.level(), run.repeatSeed);
        }
        return new Started(true, "command.fts_geology.run.started", new Object[]{id, run.houses.size(), plan.repeats(),
                String.format(Locale.ROOT, "%.0f", strike), run.file.toString()});
    }

    /**
     * Stops the run: no further quake. A quake under way is let finish and its rows written; then the regions are put
     * back and the run ends. Before the houses were taken, the run ends at once and leaves what it built. False where
     * there was no run.
     */
    public static boolean stop() {
        Run run = RUN;
        if (run == null) return false;
        run.stopping = true;
        if (run.stage == Stage.LOADING || run.stage == Stage.BUILDING || run.stage == Stage.CAPTURE) {
            run.stage = Stage.DONE;
        } else if (run.stage == Stage.PREPARE || run.stage == Stage.WAITING) {
            enter(run, Stage.FINAL, -1);
        }
        return true;
    }

    /** Draws which house stands in each slot in the run's repeat. */
    private static void assign(Run run) {
        run.repeatSeed = ExperimentPlan.repeatSeed(run.plan.slotSeed(), run.worldSeed, run.repeat);
        List<ExperimentPlan.Site> slots = new ArrayList<>();
        for (House h : run.houses) slots.add(h.site());
        List<ExperimentPlan.HouseSpec> specs = ExperimentPlan.assign(slots, run.repeatSeed);
        for (int i = 0; i < run.houses.size(); i++) run.houses.get(i).spec = specs.get(i);
    }

    /** Sets experiment mode back to what it was before the run, where the run turned it on. */
    private static void modeBack(ServerLevel level, Run run) {
        if (run.modeBefore || !Experiments.mode()) return;
        GeyserConfig.EXPERIMENT_MODE.set(false);
        GeyserConfig.SPEC.save();
        GeysersMod.LOGGER.info("Experiment run {}: experiment mode set back off", run.id);
        if (level != null) tell(level, Component.translatable("command.fts_geology.run.mode_back").withStyle(ChatFormatting.GRAY));
    }

    /** The run's status, or null where none runs. */
    public static Status status() {
        Run r = RUN;
        if (r == null) return null;
        return new Status(r.id, r.stage, r.repeat, r.plan.repeats(), r.houses.size(), r.rows,
                (System.nanoTime() - r.startNanos) / 1e9, r.maxTickAll / 1e6, r.maxTickRepeats / 1e6, r.slowTicks,
                r.maxWork / 1e6, r.totalDiffs, r.file, List.copyOf(r.repeatSeconds));
    }

    /**
     * A place to look at the row nearest the fault from: its distance from the fault line and its houses, the eye's
     * place and facing, and the ground under the row's middle (for one who cannot fly).
     */
    public record View(int distance, int houses, double x, double y, double z, float yaw, float pitch, int groundY) {}

    /** Blocks above the row's highest ground, and back from its middle away from the fault, of {@link #nearView}. */
    static final int VIEW_UP = 30, VIEW_BACK = 20;
    /** Degrees the eye of {@link #nearView} looks down. */
    static final float VIEW_PITCH = 40f;

    /**
     * Where to see the houses nearest the fault from once they are built, before the first quake: {@link #VIEW_UP}
     * blocks over the row's highest ground and {@link #VIEW_BACK} blocks back from its middle, looking {@link
     * #VIEW_PITCH} degrees down across the row towards the fault line. Null where no run is in that stretch (the first
     * repeat being prepared or waiting for its quake), or the run is in another world than {@code level}.
     */
    public static View nearView(ServerLevel level) {
        Run r = RUN;
        if (r == null || r.repeat != 1 || (r.stage != Stage.PREPARE && r.stage != Stage.WAITING)) return null;
        if (!level.dimension().equals(r.dimension) || r.houses.isEmpty()) return null;
        int near = Integer.MAX_VALUE;
        for (House h : r.houses) near = Math.min(near, h.site().spec().distance());
        double sx = 0, sz = 0;
        int n = 0, top = Integer.MIN_VALUE;
        for (House h : r.houses) {
            if (h.site().spec().distance() != near) continue;
            sx += h.site().x();
            sz += h.site().z();
            top = Math.max(top, h.groundY);
            n++;
        }
        if (n == 0 || top == Integer.MIN_VALUE) return null;
        double mx = sx / n + 0.5, mz = sz / n + 0.5;
        // Away from the fault: the side the houses were laid on.
        double[] across = RuptureLine.direction(r.strike + 90.0 * r.plan.side());
        double x = mx + across[0] * VIEW_BACK, z = mz + across[1] * VIEW_BACK;
        // Facing back across the row to the fault (yaw 0 looks to +z, 90 to -x).
        float yaw = (float) Math.toDegrees(Math.atan2(-across[1], -across[0])) - 90f;
        return new View(near, n, x, top + VIEW_UP, z, yaw, VIEW_PITCH, top);
    }

    // === The ticks ===========================================================

    private static void enter(Run run, Stage stage, long tick) {
        run.stage = stage;
        run.cursor = 0;
        if (tick >= 0) run.stageTick = tick;
    }

    /** Renews the tickets of every house's chunk and the epicentre's. */
    private static void hold(ServerLevel level, Run run) {
        for (House h : run.houses) {
            level.getChunkSource().addRegionTicket(TICKET, h.chunk(), TICKET_DISTANCE, h.chunk());
        }
        ChunkPos e = new ChunkPos(run.plan.epicentreX() >> 4, run.plan.epicentreZ() >> 4);
        level.getChunkSource().addRegionTicket(TICKET, e, 1, e);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        Run run = RUN;
        if (run == null) return;
        MinecraftServer server = event.getServer();
        int tick = server.getTickCount();
        // The server's last whole tick, as it measured it.
        long last = server.tickTimes[Math.floorMod(tick - 1, server.tickTimes.length)];
        if (tick > run.startTick + 1) {
            run.ticks++;
            run.maxTickAll = Math.max(run.maxTickAll, last);
            if (run.stage.ordinal() >= Stage.PREPARE.ordinal()) run.maxTickRepeats = Math.max(run.maxTickRepeats, last);
            if (last > SLOW_NANOS) run.slowTicks++;
        }
        ServerLevel level = server.getLevel(run.dimension);
        if (level == null) {
            RUN = null;
            modeBack(null, run);
            return;
        }
        long t0 = System.nanoTime();
        if ((tick - run.startTick) % 100 == 0 && run.stage != Stage.DONE) hold(level, run);
        try {
            step(level, run, tick, t0);
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.error("Experiment run {} failed", run.id, e);
            tell(level, Component.translatable("command.fts_geology.run.failed", run.id, e.toString()).withStyle(ChatFormatting.RED));
            RUN = null;
            modeBack(level, run);
            return;
        }
        long work = System.nanoTime() - t0;
        run.maxWork = Math.max(run.maxWork, work);
        if (run.stage == Stage.DONE && RUN == run) finish(level, run);
    }

    private static void step(ServerLevel level, Run run, int tick, long t0) {
        switch (run.stage) {
            case LOADING -> {
                if (!loaded(level, run)) {
                    if (tick - run.stageTick > LOAD_WAIT) {
                        tell(level, Component.translatable("command.fts_geology.run.load_timeout", run.id).withStyle(ChatFormatting.RED));
                        run.stage = Stage.DONE;
                    }
                    return;
                }
                ExperimentHouses named = ExperimentHouses.peek(level);
                int bad = 0;
                for (House h : run.houses) {
                    // A house of a run standing on the same spot (an earlier run of the plan): its ground, not its roof.
                    ExperimentHouses.House old = named == null ? null : oldHouseAt(named, h.site().x(), h.site().z());
                    if (old != null) {
                        h.groundY = old.minY - 1;
                        continue;
                    }
                    h.groundY = groundY(level, h.site().x(), h.site().z());
                    Component why = h.groundY == Integer.MIN_VALUE
                            ? Component.translatable("command.fts_geology.run.bad_site", h.name(), h.site().x(), h.site().z())
                            : site(level, h.name(), h.site().x(), h.site().z(), h.groundY, run.plan.maxSpread());
                    if (why != null) {
                        // Every bad site is told, so the plan can be mended once.
                        tell(level, why.copy().withStyle(ChatFormatting.RED));
                        bad++;
                    }
                }
                if (bad > 0) {
                    tell(level, Component.translatable("command.fts_geology.run.bad_sites", bad).withStyle(ChatFormatting.RED));
                    run.stage = Stage.DONE;
                    return;
                }
                int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
                for (House h : run.houses) {
                    low = Math.min(low, h.groundY);
                    high = Math.max(high, h.groundY);
                }
                tell(level, Component.translatable("command.fts_geology.run.loaded", run.houses.size(),
                        (tick - run.stageTick) / 20, low, high).withStyle(ChatFormatting.GRAY));
                enter(run, Stage.BUILDING, tick);
            }
            case BUILDING -> {
                while (run.cursor < run.houses.size()) {
                    build(level, run.houses.get(run.cursor++));
                    if (System.nanoTime() - t0 > BUDGET_NANOS) return;
                }
                enter(run, Stage.CAPTURE, tick);
            }
            case CAPTURE -> {
                while (run.cursor < run.houses.size()) {
                    capture(level, run.houses.get(run.cursor++));
                    if (System.nanoTime() - t0 > BUDGET_NANOS) return;
                }
                tell(level, Component.translatable("command.fts_geology.run.built", run.houses.size(),
                        (tick - run.startTick) / 20).withStyle(ChatFormatting.GOLD));
                enter(run, Stage.PREPARE, tick);
                run.repeatNanos = System.nanoTime();
            }
            case PREPARE -> {
                // Two passes: every house is put back first, then every snapshot is taken, so no snapshot reads the
                // ground of a neighbour still as the last quake left it (the hilltop term's ring reaches 32 blocks).
                int n = run.houses.size();
                while (run.cursor < 2 * n) {
                    int i = run.cursor++;
                    House h = run.houses.get(i % n);
                    if (i < n) {
                        if (run.repeat > 1) {
                            putBack(level, run, h, run.repeat - 1);
                            h.lastPutBack = run.repeat - 1;
                            // Another house stands in this slot in this repeat: built over the put-back ground, taken anew.
                            if (h.spec != h.builtSpec) {
                                build(level, h);
                                capture(level, h);
                            }
                        }
                    } else {
                        // The lie of the land is kept a minute; a reading from the quake's own time is not wanted.
                        if (i == n) SiteResponse.clear();
                        marks(level, h);
                        ExperimentHouses houses = ExperimentHouses.of(level);
                        ExperimentHouses.House eh = houses.get(h.name());
                        if (eh != null) houses.snapshot(level, eh);
                    }
                    if (System.nanoTime() - t0 > BUDGET_NANOS) return;
                }
                enter(run, Stage.WAITING, tick);
            }
            case WAITING -> {
                if (tick - run.stageTick < SETTLE_TICKS || Experiments.busy() || Experiments.pending(level) != null) return;
                fire(level, run, tick);
            }
            case QUAKE -> {
                // The rows are written by the experiment's watch (quakeOver); a quake that never got a watch ends the run.
                if (Experiments.pending(level) == null && run.quake != null && tick - run.stageTick > 200) {
                    GeysersMod.LOGGER.warn("Experiment run {}: quake {} is no longer waited for and gave no rows", run.id, run.quake.id());
                    enter(run, Stage.FINAL, tick);
                }
            }
            case FINAL -> {
                while (run.cursor < run.houses.size()) {
                    House h = run.houses.get(run.cursor++);
                    if (h.region != null) {
                        // Put back once after the last repeat done; not again where that was done already (a stop
                        // while the houses were being put back).
                        if (h.lastPutBack != run.done) {
                            putBack(level, run, h, run.done);
                            h.lastPutBack = run.done;
                        }
                        // A stop half way through a new order: the slot gets the house its name now points at.
                        if (h.spec != h.builtSpec) {
                            build(level, h);
                            capture(level, h);
                        }
                        marks(level, h);
                    }
                    if (System.nanoTime() - t0 > BUDGET_NANOS) return;
                }
                run.stage = Stage.DONE;
            }
            case DONE -> {
            }
        }
    }

    /** Whether every house's chunk and the rings round it are loaded, and the epicentre's chunk. */
    private static boolean loaded(ServerLevel level, Run run) {
        for (House h : run.houses) {
            ChunkPos c = h.chunk();
            for (int dx = -LOADED_RING; dx <= LOADED_RING; dx++) {
                for (int dz = -LOADED_RING; dz <= LOADED_RING; dz++) {
                    if (level.getChunkSource().getChunkNow(c.x + dx, c.z + dz) == null) return false;
                }
            }
        }
        return level.getChunkSource().getChunkNow(run.plan.epicentreX() >> 4, run.plan.epicentreZ() >> 4) != null;
    }

    /**
     * The top of the natural ground in a column, under trees, plants and snow; {@link Integer#MIN_VALUE} where water
     * stands over it (a site in a river, a lake or the sea). The chunk must be loaded.
     */
    static int groundY(ServerLevel level, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return Integer.MIN_VALUE;
        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = top; y > level.getMinBuildHeight(); y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!s.getFluidState().isEmpty()) return Integer.MIN_VALUE;
            if (s.isAir() || s.is(Blocks.SNOW) || TerrainProbe.isTreePart(s) || TerrainProbe.isVegetation(s)
                    || s.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    /** A house of an earlier run standing with its corner on this site's (any name: the order changes), or null. */
    private static ExperimentHouses.House oldHouseAt(ExperimentHouses named, int x, int z) {
        for (ExperimentHouses.House old : named.all()) {
            if (old.minX == x - HouseTemplate.HALF && old.minZ == z - HouseTemplate.HALF
                    && old.sizeX() == HouseTemplate.WIDTH && old.sizeZ() == HouseTemplate.WIDTH) return old;
        }
        return null;
    }

    /**
     * Checks a site before anything is built on it: every column within {@link #SITE_REACH} of the middle (the house,
     * its ground patch, the region's ring and two blocks more) must have its top ground free of water, lava and ice;
     * no top may stand more than {@link #MOST_WALL} blocks over the patch's top (the cut would leave a wall steep
     * enough to slide onto the house from outside the region); and the highest top may stand at most the plan's
     * {@code max_spread} over the lowest (no house on a hillside). Null where the site is good, else the chat line
     * that says why, with the numbers. The chunks must be loaded.
     */
    static Component site(ServerLevel level, String name, int cx, int cz, int groundY, int mostSpread) {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, lowX = cx, lowZ = cz, highX = cx, highZ = cz;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dz = -SITE_REACH; dz <= SITE_REACH; dz++) {
            for (int dx = -SITE_REACH; dx <= SITE_REACH; dx++) {
                int x = cx + dx, z = cz + dz;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
                for (int y = top; y > level.getMinBuildHeight(); y--) {
                    BlockState s = chunk.getBlockState(m.set(x, y, z));
                    if (!s.getFluidState().isEmpty()) {
                        String key = s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)
                                ? "command.fts_geology.run.site_lava" : "command.fts_geology.run.site_water";
                        return Component.translatable(key, name, cx, cz, x, y, z);
                    }
                    if (s.is(net.minecraft.tags.BlockTags.ICE)) {
                        return Component.translatable("command.fts_geology.run.site_ice", name, cx, cz, x, y, z);
                    }
                    if (s.isAir() || s.is(Blocks.SNOW) || TerrainProbe.isTreePart(s) || TerrainProbe.isVegetation(s)
                            || s.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
                    if (y < low) {
                        low = y;
                        lowX = x;
                        lowZ = z;
                    }
                    if (y > high) {
                        high = y;
                        highX = x;
                        highZ = z;
                    }
                    break;
                }
            }
        }
        if (high == Integer.MIN_VALUE) return null;
        if (high - groundY > MOST_WALL) {
            return Component.translatable("command.fts_geology.run.site_wall", name, cx, cz, groundY, high, highX,
                    highZ, high - groundY, MOST_WALL);
        }
        if (high - low > mostSpread) {
            return Component.translatable("command.fts_geology.run.site_slope", name, cx, cz, low, lowX, lowZ, high,
                    highX, highZ, SITE_REACH, mostSpread);
        }
        return null;
    }

    /** The block a kind of cell is in a variant. */
    static BlockState block(HouseTemplate.Kind k, ExperimentPlan.Variant v) {
        boolean wood = v.material() == ExperimentPlan.Material.WOOD;
        return switch (k) {
            case AIR -> Blocks.AIR.defaultBlockState();
            case STONE -> Blocks.STONE.defaultBlockState();
            case SAND -> Blocks.SAND.defaultBlockState();
            case MUD -> Blocks.MUD.defaultBlockState();
            case WATER -> Blocks.WATER.defaultBlockState();
            case FOOTING -> Blocks.GRAY_CONCRETE.defaultBlockState();
            case ISOLATOR -> ModBlocks.SEISMIC_ISOLATOR.get().defaultBlockState();
            case FLOOR, WALL, ROOF -> wood ? Blocks.OAK_PLANKS.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState();
            case CORNER -> wood ? Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.Y)
                    : Blocks.GRAY_CONCRETE.defaultBlockState();
            case KEEP -> null;
        };
    }

    /** Lays the ground patch of the house to stand in the slot and builds it, from the bottom up. */
    private static void build(ServerLevel level, House h) {
        ExperimentPlan.Variant v = h.spec.variant();
        h.built.clear();
        h.builtSpec = h.spec;
        int cx = h.site().x(), cz = h.site().z(), gy = h.groundY;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = -HouseTemplate.SOIL; dy <= HouseTemplate.CLEAR_TOP; dy++) {
            for (int dz = -HouseTemplate.PATCH; dz <= HouseTemplate.PATCH; dz++) {
                for (int dx = -HouseTemplate.PATCH; dx <= HouseTemplate.PATCH; dx++) {
                    HouseTemplate.Kind k = HouseTemplate.kind(v, dx, dy, dz);
                    BlockState s = block(k, v);
                    if (s == null) continue;
                    m.set(cx + dx, gy + dy, cz + dz);
                    if (HouseTemplate.built(k)) h.built.add(m.asLong());
                    if (level.getBlockState(m) != s) level.setBlock(m, s, FLAGS);
                }
            }
        }
    }

    /** The house's region as built, its block entities, and the house named and marked. */
    private static void capture(ServerLevel level, House h) {
        int r = HouseTemplate.REGION, gy = h.groundY;
        h.region = RegionCells.capture(h.site().x() - r, gy + HouseTemplate.REGION_BOTTOM, h.site().z() - r, 2 * r + 1,
                HouseTemplate.REGION_TOP - HouseTemplate.REGION_BOTTOM + 1, 2 * r + 1,
                (x, y, z) -> level.getBlockState(new BlockPos(x, y, z)));
        h.blockEntities.clear();
        LevelChunk chunk = level.getChunkSource().getChunkNow(h.site().x() >> 4, h.site().z() >> 4);
        if (chunk != null) {
            for (BlockEntity be : chunk.getBlockEntities().values()) {
                BlockPos p = be.getBlockPos();
                if (h.region.contains(p.getX(), p.getY(), p.getZ())) h.blockEntities.put(p.asLong(), be.saveWithFullMetadata());
            }
        }
        ExperimentHouses houses = ExperimentHouses.of(level);
        int x0 = h.site().x() - HouseTemplate.HALF, z0 = h.site().z() - HouseTemplate.HALF;
        houses.put(h.name(), new BlockPos(x0, gy + 1, z0),
                new BlockPos(x0 + HouseTemplate.WIDTH - 1, gy + HouseTemplate.HEIGHT, z0 + HouseTemplate.WIDTH - 1));
    }

    /**
     * Counts as built what the house is (its blocks, footing and isolators) and nothing else in its region: the marks
     * of blocks the quake moved into the ground, or took, are dropped, so the next repeat starts as the first.
     */
    private static void marks(ServerLevel level, House h) {
        ChunkPos c = h.chunk();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (long p : PlayerBuilt.inChunk(level, c.x, c.z)) {
            if (!h.region.contains(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p)) || h.built.contains(p)) continue;
            PlayerBuilt.unmark(level, m.set(p));
        }
        for (long p : h.built) {
            m.set(p);
            if (!level.getBlockState(m).isAir() && !PlayerBuilt.contains(level, m)) PlayerBuilt.markBuilt(level, m.immutable());
        }
    }

    /** A house's region with two blocks round it, for the entities in it. */
    private static AABB box(RegionCells<BlockState> region) {
        return new AABB(region.minX - 2, region.minY - 2, region.minZ - 2, region.minX + region.sizeX + 2,
                region.minY + region.sizeY + 2, region.minZ + region.sizeZ + 2);
    }

    /**
     * Puts a house's region back, clears what fell or dropped there (and hostile mobs), compares it again and writes
     * the restore row. The count that goes into the rows ({@code restore_diffs}) is taken again just before the quake
     * ({@link #fire}).
     */
    private static void putBack(ServerLevel level, Run run, House h, int afterRepeat) {
        RegionCells<BlockState> region = h.region;
        AABB box = box(region);
        List<Entity> loose = level.getEntitiesOfClass(Entity.class, box,
                e -> e instanceof ItemEntity || e instanceof FallingBlockEntity || (e instanceof Mob && e instanceof Enemy));
        for (Entity e : loose) e.discard();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int put = region.restore((x, y, z) -> level.getBlockState(m.set(x, y, z)), (x, y, z, s) -> {
            BlockPos p = new BlockPos(x, y, z);
            level.setBlock(p, s, FLAGS);
        });
        for (Map.Entry<Long, CompoundTag> e : h.blockEntities.entrySet()) {
            BlockEntity be = level.getBlockEntity(BlockPos.of(e.getKey()));
            if (be != null) {
                be.load(e.getValue());
                be.setChanged();
            }
        }
        int diffs = region.diffs((x, y, z) -> level.getBlockState(m.set(x, y, z)));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("run_id", run.id);
        row.put("after_repeat", afterRepeat);
        row.put("house", h.builtSpec == null ? h.name() : h.builtSpec.name());
        row.put("region_cells", region.cells());
        row.put("cells_put_back", put);
        row.put("diffs_after", diffs);
        row.put("items_removed", loose.size());
        if (Experiments.appendTo(run.restoreFile, String.join(",", RESTORE_COLUMNS), line(RESTORE_COLUMNS, row))) run.restoreRows++;
        if (diffs > 0) GeysersMod.LOGGER.warn("Experiment run {}: house {} differs in {} cells after being put back", run.id, h.name(), diffs);
    }

    /** The first few cells of a region that differ from what was taken, for the log: place (dy from the patch top), taken, now. */
    private static String differing(ServerLevel level, House h, int most) {
        RegionCells<BlockState> r = h.region;
        StringBuilder sb = new StringBuilder();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int n = 0;
        for (int y = r.minY; y < r.minY + r.sizeY && n < most; y++) {
            for (int z = r.minZ; z < r.minZ + r.sizeZ && n < most; z++) {
                for (int x = r.minX; x < r.minX + r.sizeX && n < most; x++) {
                    BlockState was = r.at(x, y, z), now = level.getBlockState(m.set(x, y, z));
                    if (was == now) continue;
                    if (n++ > 0) sb.append("; ");
                    sb.append(x).append(' ').append(y).append(' ').append(z).append(" (dy ").append(y - h.groundY).append(") ")
                            .append(was).append(" -> ").append(now);
                }
            }
        }
        return sb.toString();
    }

    /**
     * Sets the quake off: first every region is compared with what was taken, the count going into the rows
     * ({@code restore_diffs}: what changed between putting back and now, 0 when all is well), and hostile mobs in the
     * regions are sent away (a creeper's blast is not the quake's damage).
     */
    private static void fire(ServerLevel level, Run run, int tick) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int mobs = 0;
        for (House h : run.houses) {
            h.restoreDiffs = h.region.diffs((x, y, z) -> level.getBlockState(m.set(x, y, z)));
            run.totalDiffs += h.restoreDiffs;
            if (h.restoreDiffs > 0) {
                GeysersMod.LOGGER.warn("Experiment run {}: house {} differs in {} cells from what was taken, just before repeat {}: {}",
                        run.id, h.name(), h.restoreDiffs, run.repeat, differing(level, h, 8));
            }
            List<Mob> hostile = level.getEntitiesOfClass(Mob.class, box(h.region), e -> e instanceof Enemy);
            for (Mob e : hostile) e.discard();
            mobs += hostile.size();
        }
        if (mobs > 0) GeysersMod.LOGGER.info("Experiment run {}: {} hostile mobs sent away from the houses before repeat {}",
                run.id, mobs, run.repeat);
        ExperimentPlan.Plan p = run.plan;
        BlockPos at = new BlockPos(p.epicentreX(), level.getSeaLevel(), p.epicentreZ());
        FixedQuake.Started s = FixedQuake.start(level, at, FixedQuake.fault(p.faultType()), p.magnitude(), p.depthKm(),
                p.strike(), p.length());
        if (s == null) {
            tell(level, Component.translatable("command.fts_geology.fixed.failed").withStyle(ChatFormatting.RED));
            enter(run, Stage.FINAL, tick);
            return;
        }
        run.quake = s.record();
        if (Math.abs(s.record().strike() - run.strike) > 0.05) {
            GeysersMod.LOGGER.warn("Experiment run {}: the quake took strike {} where the houses were laid out for {}", run.id,
                    s.record().strike(), run.strike);
            tell(level, Component.translatable("command.fts_geology.run.strike_mismatch", run.repeat,
                    String.format(Locale.ROOT, "%.1f", s.record().strike()), String.format(Locale.ROOT, "%.1f", run.strike))
                    .withStyle(ChatFormatting.RED));
        }
        enter(run, Stage.QUAKE, tick);
        tell(level, Component.translatable("command.fts_geology.run.quake", run.repeat, p.repeats(),
                String.valueOf(s.record().id())).withStyle(ChatFormatting.GRAY));
    }

    /**
     * An experiment's quake is over ({@link Experiments}): where it is the run's, its rows go to the run's file and the
     * run goes on; true then, and the quake's own file is not written. Server thread.
     */
    static boolean quakeOver(ServerLevel level, ExperimentHouses.QuakeRecord q, Map<String, DynamicRisk.Reading> before,
                             boolean timedOut) {
        Run run = RUN;
        if (run == null || run.quake == null || run.quake.id() != q.id() || !run.dimension.equals(level.dimension())) return false;
        ExperimentHouses houses = ExperimentHouses.peek(level);
        int rows = 0, failed = 0;
        long t0 = System.nanoTime();
        for (House h : run.houses) {
            ExperimentHouses.House eh = houses == null ? null : houses.get(h.name());
            if (eh == null) {
                GeysersMod.LOGGER.warn("Experiment run {}: house {} is not in the named houses; no row for repeat {}", run.id,
                        h.name(), run.repeat);
                tell(level, Component.translatable("command.fts_geology.run.missing", h.name(), run.repeat).withStyle(ChatFormatting.RED));
                continue;
            }
            Map<String, Object> row = Experiments.row(level, eh, q, timedOut ? "run_timeout" : "run",
                    before.get(h.name().toLowerCase(Locale.ROOT)));
            ExperimentPlan.HouseSpec spec = h.spec;
            row.put("run_id", run.id);
            row.put("plan", run.plan.name());
            row.put("repeat", run.repeat);
            row.put("factor", spec.factor());
            row.put("level", spec.level());
            row.put("target_distance", spec.distance());
            row.put("house_material", spec.variant().level("material"));
            row.put("house_footing", spec.variant().footing());
            row.put("house_isolator", spec.variant().level("isolator"));
            row.put("house_soil", spec.variant().level("soil"));
            row.put("along_fault", String.format(Locale.ROOT, "%.1f", h.site().along()));
            row.put("slot_seed", run.repeatSeed);
            row.put("restore_diffs", h.restoreDiffs);
            if (Experiments.appendTo(run.file, header(), line(row))) rows++;
            else failed++;
        }
        run.rows += rows;
        run.done = run.repeat;
        double secs = (System.nanoTime() - run.repeatNanos) / 1e9;
        run.repeatSeconds.add(secs);
        GeysersMod.LOGGER.info("Experiment run {}: repeat {} of {} over, {} rows ({} kept), {} s, rows took {} ms", run.id,
                run.repeat, run.plan.repeats(), rows, failed, String.format(Locale.ROOT, "%.1f", secs),
                String.format(Locale.ROOT, "%.1f", (System.nanoTime() - t0) / 1e6));
        tell(level, Component.translatable("command.fts_geology.run.repeat_done", run.repeat, run.plan.repeats(), rows,
                String.format(Locale.ROOT, "%.0f", secs)).withStyle(ChatFormatting.GOLD));
        if (failed > 0) tell(level, Experiments.locked(run.file, failed));
        long tick = level.getServer().getTickCount();
        if (run.stopping || run.repeat >= run.plan.repeats()) {
            enter(run, Stage.FINAL, tick);
        } else {
            run.repeat++;
            assign(run);
            run.repeatNanos = System.nanoTime();
            enter(run, Stage.PREPARE, tick);
        }
        return true;
    }

    /** The run is over: the chat line and the log. */
    private static void finish(ServerLevel level, Run run) {
        RUN = null;
        modeBack(level, run);
        double secs = (System.nanoTime() - run.startNanos) / 1e9;
        LAST_FINISHED = new Finished(run.id, run.file, run.stopping, run.rows, secs);
        GeysersMod.LOGGER.info("Experiment run {} over: {} rows in {}, {} restore rows, {} cells different just before the quakes, "
                        + "{} s, longest server tick {} ms ({} in the repeats), {} ticks over 50 ms of {}, longest run work {} ms",
                run.id, run.rows, run.file, run.restoreRows, run.totalDiffs, String.format(Locale.ROOT, "%.0f", secs),
                ms(run.maxTickAll), ms(run.maxTickRepeats), run.slowTicks, run.ticks, ms(run.maxWork));
        tell(level, Component.translatable(run.stopping ? "command.fts_geology.run.stopped" : "command.fts_geology.run.done",
                run.id, run.rows, run.totalDiffs, String.format(Locale.ROOT, "%.0f", secs / 60.0), ms(run.maxTickRepeats),
                run.file.toString()).withStyle(ChatFormatting.GOLD));
    }

    private static String ms(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1e6);
    }

    /** Tells the operators on the server, and the log. */
    private static void tell(ServerLevel level, Component line) {
        GeysersMod.LOGGER.info("{}", line.getString());
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) p.sendSystemMessage(line);
        }
    }

    /** The run file's header: the run's columns, then the experiment file's. */
    public static String header() {
        List<String> all = new ArrayList<>(RUN_COLUMNS);
        all.addAll(ExperimentCsv.COLUMNS);
        return String.join(",", all);
    }

    /** A run file row. */
    static String line(Map<String, ?> row) {
        return line(RUN_COLUMNS, row) + "," + ExperimentCsv.line(row);
    }

    /** The cells of some columns of a row. */
    static String line(List<String> columns, Map<String, ?> row) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ExperimentCsv.cell(row.get(columns.get(i))));
        }
        return sb.toString();
    }

    /** The server stopping ends the run; experiment mode is set back while the server's config is still loaded. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        Run run = RUN;
        if (run == null) return;
        GeysersMod.LOGGER.warn("Experiment run {} ended by the server stopping, after {} rows", run.id, run.rows);
        RUN = null;
        modeBack(null, run);
    }
}
