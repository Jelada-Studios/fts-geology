package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.ExperimentAuto;
import com.jeladastudios.ftsgeology.quake.ExperimentHouses;
import com.jeladastudios.ftsgeology.quake.ExperimentRun;
import com.jeladastudios.ftsgeology.quake.ExperimentSeries;
import com.jeladastudios.ftsgeology.quake.ExperimentSiteFinder;
import com.jeladastudios.ftsgeology.quake.Experiments;
import com.jeladastudios.ftsgeology.quake.FixedQuake;
import com.jeladastudios.ftsgeology.quake.SeriesCsv;
import com.jeladastudios.ftsgeology.quake.QuakePlanner;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.Locale;

/**
 * The commands of a quake experiment, beside {@code /geology built} ({@link BuiltCommands}):
 * <ul>
 *   <li>{@code /geology quake fixed <Mw> <depthKm> <faultType> [strikeDegrees] [lengthBlocks]}: a quake with nothing
 *   rolled, broken right here ({@link FixedQuake}).</li>
 *   <li>{@code /geology experiment [on|off|status]}: experiment mode (the world's {@code experimentMode} setting): no
 *   aftershocks, no volcano set off by a quake, the faults' own quakes held back, and the named houses kept loaded
 *   while any quake runs.</li>
 *   <li>{@code /geology experiment run [<plan>|status|stop]}: an automatic experiment from a plan file in
 *   {@code config/fts_geology/experiments/plans/} ({@link ExperimentRun}); the bare word tells the one running.</li>
 *   <li>{@code /geology experiment auto [<template>|stop]}: the whole experiment in this world with one command: the
 *   classroom addon's pace and the weather set, a plan named after the world copied from the template, the site
 *   search, the run on the place found and a short summary ({@link ExperimentAuto}).</li>
 *   <li>{@code /geology experiment series [<everyMinutes> <totalMinutes>|stop]}: a time series after an experiment's
 *   quake ({@link ExperimentSeries}); the bare word tells the one set.</li>
 * </ul>
 */
final class ExperimentCommands {

    private ExperimentCommands() {}

    /** The {@code fixed} branch of {@code /geology quake}. */
    static LiteralArgumentBuilder<CommandSourceStack> fixed() {
        return Commands.literal("fixed").then(Commands.argument("magnitude", DoubleArgumentType.doubleArg(1.0, 9.5))
                .then(Commands.argument("depthKm", DoubleArgumentType.doubleArg(0.5, 700.0))
                        .then(Commands.argument("faultType", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(TectonicCommands.FAULTS, b))
                                // No strike given: the nearest plate boundary's within its fault zone, else 90.
                                .executes(ctx -> fixed(ctx, Double.NaN, 0))
                                .then(Commands.argument("strikeDegrees", DoubleArgumentType.doubleArg(0.0, 360.0))
                                        .executes(ctx -> fixed(ctx, DoubleArgumentType.getDouble(ctx, "strikeDegrees"), 0))
                                        .then(Commands.argument("lengthBlocks", IntegerArgumentType.integer(16, 100_000))
                                                .executes(ctx -> fixed(ctx, DoubleArgumentType.getDouble(ctx, "strikeDegrees"),
                                                        IntegerArgumentType.getInteger(ctx, "lengthBlocks"))))))));
    }

    private static int fixed(CommandContext<CommandSourceStack> ctx, double strike, int length) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        String name = StringArgumentType.getString(ctx, "faultType");
        FaultType type = FixedQuake.fault(name);
        if (type == null) {
            source.sendFailure(Component.translatable("command.fts_geology.unknown_fault_type_s", name));
            return 0;
        }
        // One experiment quake at a time in a level: the rows of two would be mixed.
        ExperimentHouses.QuakeRecord waiting = Experiments.pending(level);
        if (waiting != null) {
            long since = Math.max(0, (level.getGameTime() - waiting.id()) / 20);
            source.sendFailure(Component.translatable("command.fts_geology.fixed.pending", String.valueOf(waiting.id()),
                    String.valueOf(since)));
            return 0;
        }
        double m = DoubleArgumentType.getDouble(ctx, "magnitude"), depth = DoubleArgumentType.getDouble(ctx, "depthKm");
        FixedQuake.Started s = FixedQuake.start(level, at, type, m, depth, strike, length);
        if (s == null) {
            source.sendFailure(Component.translatable("command.fts_geology.fixed.failed"));
            return 0;
        }
        ExperimentHouses.QuakeRecord r = s.record();
        QuakePlanner.TracePoint a = s.broken().get(0), b = s.broken().get(s.broken().size() - 1);
        QuakePlanner.TracePoint fa = s.felt().get(0), fb = s.felt().get(s.felt().size() - 1);
        long secs = Math.max(0, (r.startAt() - level.getGameTime()) / 20);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.fixed.started",
                dec(r.magnitude(), 1), dec(r.depthKm(), 1), r.fault(), dec(r.strike(), 0), r.x(), r.z(),
                a.x(), a.z(), b.x(), b.z(), r.brokenLength(), fa.x(), fa.z(), fb.x(), fb.z(), r.feltLength(), secs)
                .withStyle(ChatFormatting.GOLD), true);
        String why = "command.fts_geology.fixed.strike_" + r.strikeSource();
        Component strikeLine = FixedQuake.STRIKE_GIVEN.equals(r.strikeSource()) ? Component.translatable(why, dec(r.strike(), 0))
                : Component.translatable(why, dec(r.strike(), 0), dec(s.boundaryDistance(), 0),
                        Component.translatable("fault.fts_geology." + s.boundaryType().toLowerCase(Locale.ROOT)),
                        dec(FixedQuake.STRIKE_BELT.equals(r.strikeSource()) ? FixedQuake.BELT_REACH
                                : GeyserConfig.FAULT_WIDTH.get(), 0));
        source.sendSuccess(() -> strikeLine.copy().withStyle(ChatFormatting.YELLOW), true);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.fixed.houses", s.houses())
                .withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    /** {@code /geology experiment [on|off|status]}; the bare word prints the status too. */
    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("experiment")
                .executes(ExperimentCommands::status)
                .then(Commands.literal("status").executes(ExperimentCommands::status))
                .then(Commands.literal("on").executes(ctx -> set(ctx, true)))
                .then(Commands.literal("off").executes(ctx -> set(ctx, false)))
                .then(Commands.literal("run").executes(ExperimentCommands::runStatus)
                        .then(Commands.literal("status").executes(ExperimentCommands::runStatus))
                        .then(Commands.literal("stop").executes(ExperimentCommands::runStop))
                        .then(Commands.argument("plan", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    ExperimentRun.writeExample();
                                    return SharedSuggestionProvider.suggest(ExperimentRun.plans(), b);
                                })
                                .executes(ExperimentCommands::run)))
                .then(Commands.literal("auto").executes(ctx -> auto(ctx, ExperimentAuto.DEFAULT_TEMPLATE))
                        .then(Commands.literal("stop").executes(ExperimentCommands::runStop))
                        .then(Commands.argument("template", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    ExperimentRun.writeExample();
                                    return SharedSuggestionProvider.suggest(ExperimentRun.plans(), b);
                                })
                                .executes(ctx -> auto(ctx, StringArgumentType.getString(ctx, "template")))))
                .then(Commands.literal("findsite")
                        .then(Commands.literal("stop").executes(ExperimentCommands::findStop))
                        .then(Commands.literal("save").executes(ctx -> findSave(ctx, 1))
                                .then(Commands.argument("rank", IntegerArgumentType.integer(1, 5))
                                        .executes(ctx -> findSave(ctx, IntegerArgumentType.getInteger(ctx, "rank")))))
                        .then(Commands.argument("plan", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    ExperimentRun.writeExample();
                                    return SharedSuggestionProvider.suggest(ExperimentRun.plans(), b);
                                })
                                .executes(ctx -> find(ctx, ExperimentSiteFinder.DEFAULT_RADIUS, false))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(64, ExperimentSiteFinder.MOST_RADIUS))
                                        .executes(ctx -> find(ctx, IntegerArgumentType.getInteger(ctx, "radius"), false))
                                        .then(Commands.literal("here")
                                                .executes(ctx -> find(ctx, IntegerArgumentType.getInteger(ctx, "radius"), true))))))
                .then(Commands.literal("series").executes(ExperimentCommands::seriesStatus)
                        .then(Commands.literal("stop").executes(ExperimentCommands::seriesStop))
                        .then(Commands.argument("everyMinutes", IntegerArgumentType.integer(1, SeriesCsv.MOST_MINUTES))
                                .then(Commands.argument("totalMinutes", IntegerArgumentType.integer(1, SeriesCsv.MOST_MINUTES))
                                        .executes(ExperimentCommands::series))));
    }

    /**
     * {@code /geology experiment series <everyMinutes> <totalMinutes>}: a time series on the experiment quake waited
     * for now, or else on the next one ({@link ExperimentSeries}).
     */
    private static int series(CommandContext<CommandSourceStack> ctx) {
        int every = IntegerArgumentType.getInteger(ctx, "everyMinutes");
        int total = IntegerArgumentType.getInteger(ctx, "totalMinutes");
        String why = SeriesCsv.refuse(every, total);
        if (why != null) {
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.series.refused_" + why,
                    String.valueOf(SeriesCsv.MOST_MINUTES), String.valueOf(SeriesCsv.MOST_STEPS)));
            return 0;
        }
        ServerLevel level = ctx.getSource().getLevel();
        ExperimentSeries.Start set = ExperimentSeries.start(level, every, total);
        ExperimentSeries.Status s = ExperimentSeries.status(level);
        ctx.getSource().sendSuccess(() -> Component.translatable(set == ExperimentSeries.Start.ATTACHED
                ? "command.fts_geology.series.set_now" : "command.fts_geology.series.set_next", String.valueOf(every),
                String.valueOf(total), String.valueOf(s.steps()), s.file().toString()).withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    /**
     * {@code /geology experiment findsite <plan> [radius] [here]}: looks for a place where every site of the plan is
     * flat and dry enough, moving the whole layout ({@link ExperimentSiteFinder}); it answers over the next ticks.
     */
    private static int find(CommandContext<CommandSourceStack> ctx, int radius, boolean here) {
        ExperimentRun.writeExample();
        Component c = ExperimentSiteFinder.start(ctx.getSource(), StringArgumentType.getString(ctx, "plan"), radius, here);
        ctx.getSource().sendSuccess(() -> c, false);
        return 1;
    }

    private static int findStop(CommandContext<CommandSourceStack> ctx) {
        boolean had = ExperimentSiteFinder.stop();
        ctx.getSource().sendSuccess(() -> Component.translatable(had ? "command.fts_geology.findsite.stopping"
                : "command.fts_geology.findsite.none").withStyle(ChatFormatting.GOLD), false);
        return had ? 1 : 0;
    }

    private static int findSave(CommandContext<CommandSourceStack> ctx, int rank) {
        Component c = ExperimentSiteFinder.save(rank);
        ctx.getSource().sendSuccess(() -> c, false);
        return 1;
    }

    /** {@code /geology experiment run <plan>}: an automatic experiment from a plan file ({@link ExperimentRun}). */
    private static int run(CommandContext<CommandSourceStack> ctx) {
        ExperimentRun.writeExample();
        ExperimentRun.Started s = ExperimentRun.start(ctx.getSource().getLevel(), StringArgumentType.getString(ctx, "plan"));
        if (!s.ok()) {
            ctx.getSource().sendFailure(Component.translatable(s.key(), s.args()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.translatable(s.key(), s.args()).withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    /** {@code /geology experiment auto [template]}: the whole experiment in this world ({@link ExperimentAuto}). */
    private static int auto(CommandContext<CommandSourceStack> ctx, String template) {
        return ExperimentAuto.start(ctx.getSource(), template) ? 1 : 0;
    }

    /**
     * {@code /geology experiment run stop}, and {@code auto stop}: stops the run, and an automatic experiment at
     * whichever step it is (its site search too).
     */
    private static int runStop(CommandContext<CommandSourceStack> ctx) {
        boolean auto = ExperimentAuto.stop();
        boolean run = ExperimentRun.stop();
        String key = run ? "command.fts_geology.run.stopping" : auto ? "command.fts_geology.auto.stopping"
                : "command.fts_geology.run.none";
        ctx.getSource().sendSuccess(() -> Component.translatable(key, ExperimentRun.plansFolder().toString())
                .withStyle(ChatFormatting.GOLD), true);
        return run || auto ? 1 : 0;
    }

    private static int runStatus(CommandContext<CommandSourceStack> ctx) {
        ExperimentRun.writeExample();
        ExperimentRun.Status s = ExperimentRun.status();
        if (s == null) {
            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.run.none",
                    ExperimentRun.plansFolder().toString()).withStyle(ChatFormatting.GOLD), false);
            return 0;
        }
        StringBuilder times = new StringBuilder();
        for (double t : s.repeatSeconds()) {
            if (times.length() > 0) times.append(' ');
            times.append(dec(t, 0));
        }
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.run.status", s.id(),
                Component.translatable("command.fts_geology.run.stage." + s.stage().name().toLowerCase(Locale.ROOT)),
                String.valueOf(s.repeat()), String.valueOf(s.repeats()), String.valueOf(s.houses()), String.valueOf(s.rows()),
                dec(s.seconds() / 60.0, 1), dec(s.maxTickRepeatsMs(), 1), dec(s.maxTickMs(), 1), String.valueOf(s.slowTicks()),
                dec(s.maxWorkMs(), 1), String.valueOf(s.diffs()), times.length() == 0 ? "-" : times.toString(),
                s.file().toString()).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int seriesStop(CommandContext<CommandSourceStack> ctx) {
        boolean had = ExperimentSeries.stop(ctx.getSource().getLevel());
        ctx.getSource().sendSuccess(() -> Component.translatable(had ? "command.fts_geology.series.stopped"
                : "command.fts_geology.series.none").withStyle(ChatFormatting.GOLD), true);
        return had ? 1 : 0;
    }

    private static int seriesStatus(CommandContext<CommandSourceStack> ctx) {
        ExperimentSeries.Status s = ExperimentSeries.status(ctx.getSource().getLevel());
        if (s == null) {
            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.series.none")
                    .withStyle(ChatFormatting.GOLD), false);
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.translatable(s.waiting() ? "command.fts_geology.series.status_waiting"
                : "command.fts_geology.series.status", String.valueOf(s.every()), String.valueOf(s.total()),
                String.valueOf(s.written()), String.valueOf(s.steps()), String.valueOf(s.rows()), s.file().toString())
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int set(CommandContext<CommandSourceStack> ctx, boolean on) {
        GeyserConfig.EXPERIMENT_MODE.set(on);
        GeyserConfig.SPEC.save();
        return status(ctx);
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        ExperimentHouses h = ExperimentHouses.peek(level);
        int houses = h == null ? 0 : h.all().size();
        boolean on = Experiments.mode();
        boolean held = Experiments.holding().contains(level.dimension());
        ctx.getSource().sendSuccess(() -> Component.translatable(on ? "command.fts_geology.experiment.on"
                : "command.fts_geology.experiment.off", houses, Component.translatable(held
                ? "command.fts_geology.experiment.held" : "command.fts_geology.experiment.free"))
                .withStyle(ChatFormatting.GOLD), false);
        return on ? 1 : 0;
    }

    private static String dec(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }
}
