package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * {@code /geology experiment auto [template]}: the whole experiment in the world the command is given in, with one
 * command, for a class that runs the same plan in several worlds. It only chains the tools that are there already, in
 * the order the guide gives them by hand:
 * <ol>
 *   <li>Where the classroom addon is loaded (mod id {@code fts_classroom}), its own command {@code ders hiz 1} is given
 *   from the server, so the quakes run at their own pace for this session (the addon slows them ten times by default).
 *   The addon is not needed: the command is only sent through the server's dispatcher. The weather is set clear for a
 *   long time and its cycle turned off, so no rain or snow lays a layer on the houses.</li>
 *   <li>The template plan (by default {@code example}, which the run writes itself) is copied, values unchanged, to a
 *   plan named after the world ({@link ExperimentSummary#planName}, e.g. {@code New_World_2}). A plan of that name
 *   already there is used as it is, never written over, so a plan mended by hand is kept.</li>
 *   <li>The site search ({@link ExperimentSiteFinder}) looks within {@link #FIRST_RADIUS} blocks; its best place is
 *   taken only where every house passed the check block by block. Else it looks again within {@link #SECOND_RADIUS};
 *   else the command stops and says so. The place is saved as {@code findsite save 1} saves it
 *   ({@code <plan>_site1.json}).</li>
 *   <li>The run ({@link ExperimentRun}) is started on that copy; it tells its progress as it does when started by
 *   hand. Once its houses are built, before the first quake, a player who gave the command is taken up over the row
 *   nearest the fault, looking across it to the fault line, for the pictures ({@link #view}).</li>
 *   <li>When the run reaches its end (not when stopped), a short summary goes to chat ({@link ExperimentSummary}), read
 *   from the run's own file.</li>
 * </ol>
 * {@code /geology experiment auto stop} (or {@code run stop}) stops whichever step is going on: the search tells what it
 * has and nothing more is started; the run stops as {@code run stop} stops it.
 *
 * <p>Nothing here runs on another thread or reads blocks: it looks at the other two tools' state once a tick.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ExperimentAuto {

    private ExperimentAuto() {}

    /** The template plan used where none is given. */
    public static final String DEFAULT_TEMPLATE = "example";
    /** The radius of the first site search and of the second, blocks. */
    static final int FIRST_RADIUS = 6000, SECOND_RADIUS = ExperimentSiteFinder.MOST_RADIUS;
    /** How long the weather is set clear, ticks (a million seconds, as {@code /weather clear 1000000}). */
    private static final int CLEAR_TICKS = 20_000_000;

    private enum Step { SEARCH, RUN }

    private static final class Auto {
        final CommandSourceStack source;
        final ServerLevel level;
        final String plan;
        final long startNanos = System.nanoTime();
        Step step = Step.SEARCH;
        int radius, searchSerial;
        long runNanos;
        String runId;
        boolean stopping, viewed;

        Auto(CommandSourceStack source, String plan) {
            this.source = source;
            this.level = source.getLevel();
            this.plan = plan;
        }
    }

    private static Auto AUTO;

    /** Whether an automatic experiment is going on. */
    public static boolean running() {
        return AUTO != null;
    }

    /** Starts the automatic experiment; true where it started (it tells why not in chat). Server thread. */
    public static boolean start(CommandSourceStack source, String template) {
        if (AUTO != null || ExperimentSiteFinder.running() || ExperimentRun.status() != null) {
            source.sendFailure(Component.translatable("command.fts_geology.auto.busy"));
            return false;
        }
        ServerLevel level = source.getLevel();
        MinecraftServer server = level.getServer();
        // 1. The classroom addon's pace, and the weather.
        if (ModList.get().isLoaded("fts_classroom")) {
            try {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withPermission(4), "ders hiz 1");
                say(source, Component.translatable("command.fts_geology.auto.pace").withStyle(ChatFormatting.GRAY));
            } catch (RuntimeException e) {
                say(source, Component.translatable("command.fts_geology.auto.pace_failed", e.toString()).withStyle(ChatFormatting.RED));
            }
        }
        level.setWeatherParameters(CLEAR_TICKS, 0, false, false);
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        say(source, Component.translatable("command.fts_geology.auto.weather").withStyle(ChatFormatting.GRAY));
        // 2. The plan named after the world, copied from the template where it is not there yet.
        ExperimentRun.writeExample();
        if (!ExperimentPlan.goodName(template)) {
            source.sendFailure(Component.translatable("command.fts_geology.run.bad_name", template));
            return false;
        }
        String plan = ExperimentSummary.planName(server.getWorldData().getLevelName());
        Path from = ExperimentRun.plansFolder().resolve(template + ".json");
        Path to = ExperimentRun.plansFolder().resolve(plan + ".json");
        if (Files.isRegularFile(to)) {
            say(source, Component.translatable("command.fts_geology.auto.plan_kept", plan, to.toString()).withStyle(ChatFormatting.GRAY));
        } else {
            if (!Files.isRegularFile(from)) {
                source.sendFailure(Component.translatable("command.fts_geology.auto.no_template", template,
                        ExperimentRun.plansFolder().toString()));
                return false;
            }
            try {
                Files.writeString(to, Files.readString(from, StandardCharsets.UTF_8), StandardCharsets.UTF_8);
            } catch (Exception e) {
                source.sendFailure(Component.translatable("command.fts_geology.findsite.save_failed", to.toString(), e.toString()));
                return false;
            }
            say(source, Component.translatable("command.fts_geology.auto.plan_made", plan, template, to.toString())
                    .withStyle(ChatFormatting.GRAY));
        }
        // 3. The first search.
        Auto auto = new Auto(source, plan);
        if (!search(auto, FIRST_RADIUS)) return false;
        AUTO = auto;
        say(source, Component.translatable("command.fts_geology.auto.started", plan, template, String.valueOf(FIRST_RADIUS),
                String.valueOf(SECOND_RADIUS)).withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** Starts a site search for the automatic experiment; false where it did not start (the finder's line told why). */
    private static boolean search(Auto auto, int radius) {
        auto.step = Step.SEARCH;
        auto.radius = radius;
        auto.searchSerial = ExperimentSiteFinder.finished();
        Component c = ExperimentSiteFinder.start(auto.source, auto.plan, radius, false);
        say(auto.source, c);
        return ExperimentSiteFinder.running();
    }

    /**
     * Stops the automatic experiment at whichever step it is: a search is asked to stop (it tells what it has and
     * nothing more is started), a run is stopped as {@code run stop} stops it. False where none was going on.
     */
    public static boolean stop() {
        Auto auto = AUTO;
        if (auto == null) return false;
        auto.stopping = true;
        if (auto.step == Step.SEARCH) ExperimentSiteFinder.stop();
        else ExperimentRun.stop();
        return true;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        Auto auto = AUTO;
        if (auto == null) return;
        try {
            if (auto.step == Step.SEARCH) searched(auto);
            else ran(auto);
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.error("Automatic experiment failed", e);
            say(auto.source, Component.translatable("command.fts_geology.run.failed", auto.plan, e.toString()).withStyle(ChatFormatting.RED));
            AUTO = null;
        }
    }

    /** Once the search is over: the run on the place found, a second search, or the end. */
    private static void searched(Auto auto) {
        if (ExperimentSiteFinder.running()) return;
        ExperimentSiteFinder.Outcome o = ExperimentSiteFinder.outcome();
        if (o == null || o.serial() == auto.searchSerial) {
            end(auto, Component.translatable("command.fts_geology.auto.search_failed").withStyle(ChatFormatting.RED));
            return;
        }
        if (auto.stopping || o.stopped()) {
            end(auto, Component.translatable("command.fts_geology.auto.stopped").withStyle(ChatFormatting.GOLD));
            return;
        }
        if (!o.passed()) {
            if (auto.radius < SECOND_RADIUS) {
                say(auto.source, Component.translatable("command.fts_geology.auto.retry", String.valueOf(auto.radius),
                        String.valueOf(o.accepted()), String.valueOf(o.sites()), String.valueOf(SECOND_RADIUS))
                        .withStyle(ChatFormatting.YELLOW));
                if (!search(auto, SECOND_RADIUS)) {
                    end(auto, Component.translatable("command.fts_geology.auto.search_failed").withStyle(ChatFormatting.RED));
                }
                return;
            }
            end(auto, Component.translatable("command.fts_geology.auto.no_site", String.valueOf(auto.radius),
                    String.valueOf(o.accepted()), String.valueOf(o.sites()), auto.plan).withStyle(ChatFormatting.RED));
            return;
        }
        // Saved as findsite save 1 saves it: the place that passed block by block is told first.
        say(auto.source, ExperimentSiteFinder.save(1));
        String site = ExperimentPlan.siteName(auto.plan, 1);
        if (!Files.isRegularFile(ExperimentRun.plansFolder().resolve(site + ".json"))) {
            end(auto, Component.translatable("command.fts_geology.auto.search_failed").withStyle(ChatFormatting.RED));
            return;
        }
        ExperimentRun.writeExample();
        ExperimentRun.Started s = ExperimentRun.start(auto.level, site);
        if (!s.ok()) {
            end(auto, Component.translatable(s.key(), s.args()).withStyle(ChatFormatting.RED));
            return;
        }
        say(auto.source, Component.translatable(s.key(), s.args()).withStyle(ChatFormatting.GOLD));
        auto.runId = String.valueOf(s.args()[0]);
        auto.runNanos = System.nanoTime();
        auto.step = Step.RUN;
    }

    /** Once the run is over: the summary where it reached its end. */
    private static void ran(Auto auto) {
        if (!auto.viewed) view(auto);
        if (ExperimentRun.status() != null) return;
        ExperimentRun.Finished f = ExperimentRun.lastFinished();
        if (f == null || !f.id().equals(auto.runId)) {
            end(auto, Component.translatable("command.fts_geology.auto.run_failed").withStyle(ChatFormatting.RED));
            return;
        }
        if (auto.stopping || f.stopped()) {
            end(auto, Component.translatable("command.fts_geology.auto.stopped").withStyle(ChatFormatting.GOLD));
            return;
        }
        if (f.rows() == 0) {
            end(auto, Component.translatable("command.fts_geology.auto.run_failed").withStyle(ChatFormatting.RED));
            return;
        }
        summary(auto, f);
        double all = (System.nanoTime() - auto.startNanos) / 60e9, run = (System.nanoTime() - auto.runNanos) / 60e9;
        end(auto, Component.translatable("command.fts_geology.auto.done", ExperimentSummary.dec(all, 1),
                ExperimentSummary.dec(all - run, 1), ExperimentSummary.dec(run, 1)).withStyle(ChatFormatting.GOLD));
    }

    /**
     * Once, after the houses are built and before the first quake: a player who gave the command is taken up over the
     * row nearest the fault ({@link ExperimentRun#nearView}), looking across it to the fault line, for the pictures,
     * and told which row it is. One who cannot fly is set on the ground under that place instead, so as not to fall.
     * A console or RCON source is not moved. The run's timing is not touched: it is only a teleport.
     */
    private static void view(Auto auto) {
        ExperimentRun.View v = ExperimentRun.nearView(auto.level);
        if (v == null) return;
        auto.viewed = true;
        if (!(auto.source.getEntity() instanceof ServerPlayer player) || player.hasDisconnected()) return;
        double y = v.y();
        if (player.getAbilities().mayfly) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        } else {
            y = auto.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(v.x()), (int) Math.floor(v.z()));
        }
        player.teleportTo(auto.level, v.x(), y, v.z(), v.yaw(), v.pitch());
        say(auto.source, Component.translatable("command.fts_geology.auto.view", String.valueOf(v.distance()),
                String.valueOf(v.houses()), String.valueOf((int) Math.round(v.x())), String.valueOf((int) Math.round(y)),
                String.valueOf((int) Math.round(v.z()))).withStyle(ChatFormatting.AQUA));
    }

    /** The summary lines, from the rows of the run just over as its file holds them. */
    private static void summary(Auto auto, ExperimentRun.Finished f) {
        List<String> lines;
        try {
            lines = Files.readAllLines(f.file(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            say(auto.source, Component.translatable("command.fts_geology.auto.summary_failed", f.file().toString(), e.toString())
                    .withStyle(ChatFormatting.RED));
            return;
        }
        ExperimentSummary.Summary s = ExperimentSummary.of(lines, f.id());
        say(auto.source, Component.translatable("command.fts_geology.auto.summary_head", f.id(), String.valueOf(s.rows()))
                .withStyle(ChatFormatting.GOLD));
        for (ExperimentSummary.Group g : s.groups()) {
            say(auto.source, Component.translatable("command.fts_geology.auto.summary_line", String.valueOf(g.distance()),
                    g.factor(), g.level(), String.valueOf(g.n()), ExperimentSummary.dec(g.meanDamage(), 3),
                    ExperimentSummary.dec(g.meanRisk(), 2)).withStyle(ChatFormatting.WHITE));
        }
        say(auto.source, Component.translatable("command.fts_geology.auto.summary_file", f.file().toString())
                .withStyle(ChatFormatting.GRAY));
        String limit = ExperimentSummary.dec(ExperimentSummary.GAP_WARNING, 0);
        Component check = s.gapRows() == 0
                ? Component.translatable("command.fts_geology.auto.check_none").withStyle(ChatFormatting.YELLOW)
                : Component.translatable(s.gapLarge() ? "command.fts_geology.auto.check_warn" : "command.fts_geology.auto.check_ok",
                        ExperimentSummary.dec(s.meanGap(), 0), String.valueOf(s.gapRows()),
                        ExperimentSummary.dec(s.largestGap(), 0), limit)
                        .withStyle(s.gapLarge() ? ChatFormatting.RED : ChatFormatting.GREEN);
        say(auto.source, check);
    }

    private static void end(Auto auto, Component line) {
        AUTO = null;
        say(auto.source, line);
    }

    /** Tells the one who gave the command, and the log (a console or RCON source sees no line after its command). */
    private static void say(CommandSourceStack source, Component line) {
        GeysersMod.LOGGER.info("[auto] {}", line.getString());
        source.sendSuccess(() -> line, false);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        AUTO = null;
    }
}
