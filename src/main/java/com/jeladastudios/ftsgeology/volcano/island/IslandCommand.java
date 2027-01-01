// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.command.FindCommands;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.ColumnPosArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ColumnPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /geology volcano birth}: an island born out of the sea by command (round 409). Nothing begins one by itself.
 * <ul>
 *   <li>{@code sea [speed]} or {@code sea at <x> <z> [speed]}: begins one under the one asking or at a place; a place
 *       that will not do is said why, with the way to {@code find}.</li>
 *   <li>{@code find}: the nearest place that will do.</li>
 *   <li>{@code status}, {@code speed <n>}, {@code stage <name>} (runs ahead to it), {@code stop} and {@code go}: the
 *       nearest island.</li>
 *   <li>{@code again [speed]}: an island that has fallen quiet erupts again now ({@link IslandAgain}).</li>
 *   <li>{@code check}: counts what must not be there, holes in the sea and blocks hanging in the air.</li>
 * </ul>
 */
public final class IslandCommand {

    private IslandCommand() {}

    private static final double FASTEST = 20;

    public static LiteralArgumentBuilder<CommandSourceStack> birth() {
        LiteralArgumentBuilder<CommandSourceStack> stage = Commands.literal("stage");
        for (IslandClock.Stage s : IslandClock.Stage.values()) {
            if (s == IslandClock.Stage.TREMOR || s == IslandClock.Stage.OLD) continue;
            stage.then(Commands.literal(s.name().toLowerCase(Locale.ROOT)).executes(ctx -> stage(ctx.getSource(), s)));
        }
        LiteralArgumentBuilder<CommandSourceStack> fate = Commands.literal("fate");
        for (IslandClock.Fate f : IslandClock.Fate.values()) {
            fate.then(Commands.literal(f.name().toLowerCase(Locale.ROOT)).executes(ctx -> fate(ctx.getSource(), f)));
        }
        return Commands.literal("birth")
                .then(Commands.literal("sea").executes(ctx -> here(ctx.getSource(), 1))
                        .then(Commands.argument("speed", DoubleArgumentType.doubleArg(0.1, FASTEST))
                                .executes(ctx -> here(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "speed"))))
                        .then(Commands.literal("at").then(Commands.argument("place", ColumnPosArgument.columnPos())
                                .executes(ctx -> begin(ctx.getSource(), ColumnPosArgument.getColumnPos(ctx, "place"), 1))
                                .then(Commands.argument("speed", DoubleArgumentType.doubleArg(0.1, FASTEST))
                                        .executes(ctx -> begin(ctx.getSource(), ColumnPosArgument.getColumnPos(ctx, "place"),
                                                DoubleArgumentType.getDouble(ctx, "speed")))))))
                .then(Commands.literal("chance").executes(ctx -> chance(ctx.getSource())))
                .then(Commands.literal("find").executes(ctx -> find(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(Commands.literal("check").executes(ctx -> check(ctx.getSource())))
                .then(Commands.literal("speed").then(Commands.argument("speed", DoubleArgumentType.doubleArg(0.1, FASTEST))
                        .executes(ctx -> speed(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "speed")))))
                .then(stage)
                .then(Commands.literal("age").then(Commands.argument("days", DoubleArgumentType.doubleArg(1, 9600))
                        .executes(ctx -> age(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "days")))))
                .then(Commands.literal("again").executes(ctx -> again(ctx.getSource(), 1))
                        .then(Commands.argument("speed", DoubleArgumentType.doubleArg(0.1, FASTEST))
                                .executes(ctx -> again(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "speed")))))
                .then(fate)
                .then(Commands.literal("stop").executes(ctx -> stop(ctx.getSource(), true)))
                .then(Commands.literal("go").executes(ctx -> stop(ctx.getSource(), false)));
    }

    /** Why a place was turned down, as the one asking is told it. */
    static MutableComponent why(IslandSite.Why why, int depth) {
        return Component.translatable("command.fts_geology.island.no." + why.name().toLowerCase(Locale.ROOT), depth,
                IslandSite.SHALLOW, IslandSite.DEEP);
    }

    private static int here(CommandSourceStack source, double speed) {
        return begin(source, new ColumnPos((int) Math.floor(source.getPosition().x), (int) Math.floor(source.getPosition().z)), speed);
    }

    private static int begin(CommandSourceStack source, ColumnPos at, double speed) {
        ServerLevel level = source.getLevel();
        double r = GeyserConfig.SEA_ISLAND_RADIUS.get();
        SeaIslands all = SeaIslands.of(level);
        for (SeaIsland i : new java.util.ArrayList<>(all.all())) {
            // One that began by itself and that nobody has come to yet makes way.
            if (i.waits() && !SeaIslands.growing(level, i)) {
                all.remove(i);
                continue;
            }
            if (Math.hypot(i.plan.x() - at.x(), i.plan.z() - at.z()) < i.foot() + 4 * r) {
                source.sendFailure(Component.translatable("command.fts_geology.island.near", i.plan.x(), i.plan.z()));
                return 0;
            }
            if (i.state.stage.ordinal() < IslandClock.Stage.QUIET.ordinal() || i.again.active()) {
                source.sendFailure(Component.translatable(i.again.active() ? "command.fts_geology.island.again.busy" : "command.fts_geology.island.busy", i.plan.x(), i.plan.z()));
                return 0;
            }
        }
        IslandSite.Why people = IslandSite.people(level, at.x(), at.z(), GeyserConfig.SEA_ISLAND_KEEP_AWAY.get());
        if (people != IslandSite.Why.FINE) {
            source.sendFailure(why(people, 0));
            return 0;
        }
        UUID asker = source.getEntity() == null ? null : source.getEntity().getUUID();
        CompletableFuture.supplyAsync(() -> IslandSite.ask(level, at.x(), at.z(), r), FindCommands.fieldThread())
                .whenCompleteAsync((a, e) -> {
                    if (a == null) {
                        GeysersMod.LOGGER.warn("Island at {}, {}: the place could not be read", at.x(), at.z(), e);
                        return;
                    }
                    if (!a.fine()) {
                        source.sendFailure(why(a.why(), a.depth()).append(" ")
                                .append(Component.translatable("command.fts_geology.island.try_find").withStyle(s -> s.withUnderlined(true)
                                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/geology volcano birth find")))));
                        return;
                    }
                    all.begin(level, at.x(), at.z(), a.depth(), r, speed, asker);
                    double hours = SeaIslands.hours() / speed;
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.island.begun", at.x(), at.z(), a.depth(),
                            Math.round(hours * 60)).withStyle(ChatFormatting.GOLD), true);
                }, level.getServer());
        return 1;
    }

    private static volatile boolean searching;

    /** A birth as they come by themselves, now: somewhere off a player, of any fate. */
    private static int chance(CommandSourceStack source) {
        if (!SeaIslands.chance(source.getLevel())) {
            source.sendFailure(Component.translatable("command.fts_geology.island.none"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("command.fts_geology.island.searching"), false);
        return 1;
    }

    private static int find(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (searching) {
            source.sendFailure(Component.translatable("command.fts_geology.island.searching"));
            return 0;
        }
        searching = true;
        int x = (int) Math.floor(source.getPosition().x), z = (int) Math.floor(source.getPosition().z);
        double r = GeyserConfig.SEA_ISLAND_RADIUS.get();
        int keep = GeyserConfig.SEA_ISLAND_KEEP_AWAY.get();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.island.searching"), false);
        long until = System.nanoTime() + 60_000_000_000L;
        CompletableFuture.supplyAsync(() -> IslandSite.find(level, x, z, r, keep,
                        () -> System.nanoTime() > until || !level.getServer().isRunning()), FindCommands.fieldThread())
                .whenCompleteAsync((at, e) -> {
                    searching = false;
                    if (e != null) GeysersMod.LOGGER.warn("The search for an island's place failed", e);
                    if (at == null) {
                        GeysersMod.LOGGER.info("SEA_ISLAND place none within {} blocks of {}, {}", IslandSite.FIND_REACH, x, z);
                        source.sendFailure(Component.translatable("command.fts_geology.island.none"));
                        return;
                    }
                    int far = (int) Math.round(Math.hypot(at[0] - x, at[1] - z));
                    GeysersMod.LOGGER.info("SEA_ISLAND place found at {}, {} ({} blocks off)", at[0], at[1], far);
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.island.found", at[0], at[1], far).append(" ")
                            .append(Component.translatable("command.fts_geology.island.go_there").withStyle(s -> s.withUnderlined(true)
                                    .withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,
                                            "/tp @s " + (at[0] + 130) + " " + (level.getSeaLevel() + 20) + " " + at[1] + " 90 10"))))
                            .append(" ")
                            .append(Component.translatable("command.fts_geology.island.begin_there").withStyle(s -> s.withUnderlined(true)
                                    .withColor(ChatFormatting.GOLD).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,
                                            "/geology volcano birth sea at " + at[0] + " " + at[1])))), false);
                }, level.getServer());
        return 1;
    }

    private static SeaIsland target(CommandSourceStack source) {
        SeaIsland i = SeaIslands.of(source.getLevel()).nearest(source.getPosition().x, source.getPosition().z);
        if (i == null) source.sendFailure(Component.translatable("command.fts_geology.island.no_island"));
        return i;
    }

    private static int status(CommandSourceStack source) {
        SeaIsland i = target(source);
        if (i == null) return 0;
        Component line = SeaIslands.of(source.getLevel()).status(source.getLevel(), i);
        source.sendSuccess(() -> line, false);
        if (i.ahead != null) source.sendSuccess(() -> onItsWay(i), false);
        Component again = again(i);
        if (again != null) source.sendSuccess(() -> again, false);
        GeysersMod.LOGGER.info("SEA_ISLAND {} status: stage {} crest {} open {} laid {} due {} lacking {} held {} rim {} mean {} worst {} paused {}",
                i.id, i.state.stage, f(i.state.crest), f(i.state.open), i.laid, (long) i.state.due, i.lacking(), i.held, f(i.rim),
                f(i.meanMs), f(i.worstMs), i.paused);
        GeysersMod.LOGGER.info("ISLAND_DELTA {} pulses={} days={} {}", i.id, i.pours, f(i.days), i.delta.line());
        GeysersMod.LOGGER.info("ISLAND_AGAIN {} {}", i.id, i.again.line());
        i.worstMs = 0;
        return 1;
    }

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static int check(CommandSourceStack source) {
        SeaIsland i = target(source);
        if (i == null || i.bed == null) return 0;
        int[] n = i.faults(source.getLevel());
        long[] s = i.size(source.getLevel());
        GeysersMod.LOGGER.info("SEA_ISLAND {} check: dry cells under the sea {}, running water {}, water over it {}, gaps in columns {}, "
                        + "of {} columns; dry columns {} (radius {}), peak {}, blocks over the old floor {}, wanted {}",
                i.id, n[0], n[1], n[2], n[3], n[4], s[0], f(Math.sqrt(s[0] / Math.PI)), s[1], s[2],
                i.budget == null ? 0 : (long) i.budget.blocks(i.state.crest));
        double[] d = i.delta.slopes(source.getLevel(), 5, 40);
        GeysersMod.LOGGER.info("ISLAND_DELTA {} check: steepest slope under water over 5 blocks {} degrees, {} of {} places over 40; {}", i.id,
                f(d[0]), (long) d[1], (long) d[2], i.delta.line());
        source.sendSuccess(() -> Component.translatable("command.fts_geology.island.check", n[0], n[1] + n[2], n[3], n[4],
                Math.round(Math.sqrt(s[0] / Math.PI)), s[1]), false);
        return 1;
    }

    private static int speed(CommandSourceStack source, double speed) {
        SeaIsland i = target(source);
        if (i == null) return 0;
        int was = i.lavaPace();
        i.speed = speed;
        // What is left of the lava's pulse and its pause goes at the new pace.
        long now = source.getLevel().getGameTime();
        if (i.pourAt > now) i.pourAt = now + (i.pourAt - now) * was / i.lavaPace();
        SeaIslands.of(source.getLevel()).setDirty();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.island.speed", String.format(Locale.ROOT, "%.1f", speed)), true);
        return 1;
    }

    private static int stage(CommandSourceStack source, IslandClock.Stage to) {
        SeaIsland i = target(source);
        if (i == null) return 0;
        if (to.ordinal() <= i.state.stage.ordinal()) {
            source.sendFailure(Component.translatable("command.fts_geology.island.past", SeaIslands.stageName(i.state.stage)));
            return 0;
        }
        SeaIslands all = SeaIslands.of(source.getLevel());
        boolean again = i.ahead == to && i.aheadAll > 0;
        if (!again) {
            i.ahead = to;
            i.aheadAll = 0;
            i.settled = false;
            i.hurried = to.ordinal() >= IslandClock.Stage.CLOSING.ordinal();
            // One that was to give out early would skip the stage asked for.
            if (i.hurried) i.fate = IslandClock.Fate.ISLE;
        }
        i.stopped = false;
        all.askedBy(i, source.getEntity() == null ? null : source.getEntity().getUUID());
        all.setDirty();
        MutableComponent line = again ? onItsWay(i) : Component.translatable("command.fts_geology.island.ahead", SeaIslands.stageName(to));
        if (!SeaIslands.growing(source.getLevel(), i)) {
            line.append(" ").append(Component.translatable("command.fts_geology.island.ahead.far", SeaIslands.WATCHED, i.plan.x(), i.plan.z()));
        } else if (!again) {
            int lay = i.secondsTo(to);
            line.append(" ").append(to == IslandClock.Stage.LAVA
                    ? Component.translatable("command.fts_geology.island.ahead.lava", lay, lay + CRATER_SECONDS)
                    : Component.translatable("command.fts_geology.island.ahead.lays", lay));
        }
        source.sendSuccess(() -> line, true);
        return 1;
    }

    /** About how long the crater takes to be filled after a run ahead before lava comes up in it, seconds. */
    private static final int CRATER_SECONDS = 8;

    /** How far a run ahead has got. */
    private static MutableComponent onItsWay(SeaIsland i) {
        return Component.translatable("command.fts_geology.island.ahead.on", SeaIslands.stageName(i.ahead),
                i.aheadAll <= 0 ? 0 : (int) Math.min(99, 100 * i.aheadDone / i.aheadAll), i.aheadSeconds());
    }

    /** Lets days go by for an island that has fallen quiet, for the waves and the plants. */
    private static int age(CommandSourceStack source, double days) {
        SeaIsland i = target(source);
        if (i == null) return 0;
        if (i.state.stage.ordinal() < IslandClock.Stage.QUIET.ordinal() || i.ahead != null || i.again.active()) {
            source.sendFailure(Component.translatable("command.fts_geology.island.not_quiet"));
            return 0;
        }
        if (i.state.stage == IslandClock.Stage.QUIET) i.state.go(IslandClock.Stage.OLD);
        i.days += days;
        SeaIslands.of(source.getLevel()).setDirty();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.island.aged", Math.round(days),
                String.format(Locale.ROOT, "%.1f", i.days / IslandWaves.YEAR)), true);
        return 1;
    }

    /** Has an island that fell quiet erupt again now, as it does by itself after its rest. */
    private static int again(CommandSourceStack source, double speed) {
        SeaIsland i = target(source);
        if (i == null) return 0;
        if (i.again.active()) {
            source.sendFailure(Component.translatable("command.fts_geology.island.again.busy", i.plan.x(), i.plan.z()));
            return 0;
        }
        if (i.state.stage.ordinal() < IslandClock.Stage.QUIET.ordinal() || i.ahead != null || i.bed == null || i.budget == null) {
            source.sendFailure(Component.translatable("command.fts_geology.island.not_quiet"));
            return 0;
        }
        if (i.fate != IslandClock.Fate.ISLE) {
            source.sendFailure(Component.translatable("command.fts_geology.island.again.spent"));
            return 0;
        }
        IslandAgain.Why no = i.again.wake(source.getLevel());
        if (no != IslandAgain.Why.FINE) {
            source.sendFailure(Component.translatable("command.fts_geology.island.again.no." + no.name().toLowerCase(Locale.ROOT)));
            return 0;
        }
        i.stopped = false;
        i.speed = speed;
        SeaIslands.of(source.getLevel()).setDirty();
        MutableComponent line = Component.translatable("command.fts_geology.island.again.begun", i.plan.x(), i.plan.z(), i.again.count + 1);
        if (!i.delta.settled) line.append(" ").append(Component.translatable("command.fts_geology.island.again.cools"));
        if (!SeaIslands.growing(source.getLevel(), i)) {
            line.append(" ").append(Component.translatable("command.fts_geology.island.ahead.far", SeaIslands.WATCHED, i.plan.x(), i.plan.z()));
        }
        source.sendSuccess(() -> line.withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    /** What the status says of its later eruptions; null for one that has none to come and had none. */
    private static Component again(SeaIsland i) {
        if (i.again.active()) {
            return Component.translatable("command.fts_geology.island.again.on", i.again.count + 1,
                    Component.translatable("command.fts_geology.island.again.phase." + i.again.phase.name().toLowerCase(Locale.ROOT)));
        }
        if (i.state.stage != IslandClock.Stage.OLD || i.fate != IslandClock.Fate.ISLE) return null;
        double left = i.again.daysLeft();
        return left < 0 ? Component.translatable("command.fts_geology.island.again.never", i.again.count)
                : Component.translatable("command.fts_geology.island.again.next", i.again.count, Math.round(left));
    }

    /** Whether the eruption lasts: a shoal that never shows, an islet the waves take back, or an island. */
    private static int fate(CommandSourceStack source, IslandClock.Fate fate) {
        SeaIsland i = target(source);
        if (i == null) return 0;
        if (i.state.crest > fate.ends || i.state.stage.ordinal() > IslandClock.Stage.RING.ordinal()) {
            source.sendFailure(Component.translatable("command.fts_geology.island.past", SeaIslands.stageName(i.state.stage)));
            return 0;
        }
        i.fate = fate;
        SeaIslands.of(source.getLevel()).setDirty();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.island.fate." + fate.name().toLowerCase(Locale.ROOT)), true);
        return 1;
    }

    private static int stop(CommandSourceStack source, boolean stop) {
        SeaIsland i = target(source);
        if (i == null) return 0;
        i.stopped = stop;
        SeaIslands.of(source.getLevel()).setDirty();
        source.sendSuccess(() -> Component.translatable(stop ? "command.fts_geology.island.stopped" : "command.fts_geology.island.goes_on"), true);
        return 1;
    }
}
