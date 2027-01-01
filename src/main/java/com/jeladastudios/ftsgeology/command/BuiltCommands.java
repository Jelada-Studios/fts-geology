// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.quake.ExperimentHouses;
import com.jeladastudios.ftsgeology.quake.Experiments;
import com.jeladastudios.ftsgeology.quake.HouseCounts;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.Locale;

/**
 * {@code /geology built mark|clear|count <from> <to>}: what the mod counts as built by a player in a box. Blocks a
 * player places are recorded as they are placed; a build pasted in with a schematic or WorldEdit, or set with
 * {@code /fill}, is not, and so quakes and landslides treat it as natural ground. Marking it makes it a build: its walls
 * shake as walls, it is left alone by the ground moving under a fault, and a wall of it holds a slope.
 *
 * <p>For an experiment, a house can be given a name ({@link ExperimentHouses}):</p>
 * <ul>
 *   <li>{@code /geology built mark <name> <from> <to>}: marks the box as above, keeps it as that house and takes its
 *   snapshot -- what stands where, and what the house is like (material, height, footing, isolators, ground). Put the
 *   box round the house from its floor up: a footing under the floor is found by itself, and earth inside the box would
 *   be marked as built too.</li>
 *   <li>{@code /geology built snapshot <name>}: the snapshot again, after the house is rebuilt for the next run; the
 *   box is marked as built again first, as mark does, so a house rebuilt with {@code /fill} or a schematic is a build
 *   on every run.</li>
 *   <li>{@code /geology built compare <name>}: the box against its snapshot -- blocks before, gone, moved, how far it
 *   sank, the share gone -- in chat and as a row of the experiment file, with the last experiment quake.</li>
 *   <li>{@code /geology built count <name>}, {@code list}, {@code forget <name>}: count its built blocks, list the
 *   houses, forget one (its blocks stay marked).</li>
 * </ul>
 * A name starts with a letter, so {@code mark 10 64 20 ...} is still read as a box.
 */
final class BuiltCommands {

    private BuiltCommands() {}

    /** The most blocks one command goes through. */
    private static final int MOST = 1 << 18;

    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("built")
                .then(box("mark", Mode.MARK).then(named(Commands.argument("name", StringArgumentType.word())
                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                .then(Commands.argument("to", BlockPosArgument.blockPos()).executes(BuiltCommands::markHouse))))))
                .then(box("clear", Mode.CLEAR))
                .then(box("count", Mode.COUNT).then(named(Commands.argument("name", StringArgumentType.word())
                        .executes(BuiltCommands::countHouse))))
                .then(Commands.literal("snapshot").then(named(Commands.argument("name", StringArgumentType.word())
                        .executes(BuiltCommands::snapshot))))
                .then(Commands.literal("compare").then(named(Commands.argument("name", StringArgumentType.word())
                        .executes(BuiltCommands::compare))))
                .then(Commands.literal("forget").then(named(Commands.argument("name", StringArgumentType.word())
                        .executes(BuiltCommands::forget))))
                .then(Commands.literal("list").executes(BuiltCommands::list));
    }

    /** The houses' names offered as the name is typed. */
    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> named(
            com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> arg) {
        return arg.suggests((c, b) -> {
            ExperimentHouses h = ExperimentHouses.peek(c.getSource().getLevel());
            return SharedSuggestionProvider.suggest(h == null ? java.util.List.<String>of()
                    : h.all().stream().map(x -> x.name).toList(), b);
        });
    }

    private enum Mode { MARK, CLEAR, COUNT }

    private static LiteralArgumentBuilder<CommandSourceStack> box(String name, Mode mode) {
        return Commands.literal(name).then(Commands.argument("from", BlockPosArgument.blockPos())
                .then(Commands.argument("to", BlockPosArgument.blockPos()).executes(ctx -> run(ctx, mode))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Mode mode) throws CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos a = BlockPosArgument.getLoadedBlockPos(ctx, "from"), b = BlockPosArgument.getLoadedBlockPos(ctx, "to");
        long volume = (long) (Math.abs(a.getX() - b.getX()) + 1) * (Math.abs(a.getY() - b.getY()) + 1)
                * (Math.abs(a.getZ() - b.getZ()) + 1);
        if (volume > MOST) {
            ctx.getSource().sendFailure(Component.literal("Too many blocks (" + volume + "); at most " + MOST));
            return 0;
        }
        int count = apply(level, a, b, mode);
        String what = switch (mode) {
            case MARK -> "blocks marked as built";
            case CLEAR -> "blocks no longer counted as built";
            case COUNT -> "blocks counted as built";
        };
        ctx.getSource().sendSuccess(() -> Component.literal(count + " " + what), false);
        return count;
    }

    /** Marks, clears or counts the built blocks of a box; how many it did. */
    private static int apply(ServerLevel level, BlockPos a, BlockPos b, Mode mode) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(a, b)) {
            if (level.getBlockState(p).isAir()) continue;
            switch (mode) {
                case MARK -> {
                    if (!PlayerBuilt.contains(level, p)) {
                        PlayerBuilt.markBuilt(level, p.immutable());
                        n++;
                    }
                }
                case CLEAR -> {
                    if (PlayerBuilt.contains(level, p)) {
                        PlayerBuilt.unmark(level, p.immutable());
                        n++;
                    }
                }
                case COUNT -> {
                    if (PlayerBuilt.contains(level, p)) n++;
                }
            }
        }
        return n;
    }

    /** A house's name: a letter, then letters, digits, - and _, up to 32 in all. */
    static boolean goodName(String name) {
        return name.matches("[A-Za-z][A-Za-z0-9_-]{0,31}");
    }

    private static int markHouse(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        String name = StringArgumentType.getString(ctx, "name");
        if (!goodName(name)) {
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.built.bad_name"));
            return 0;
        }
        BlockPos a = BlockPosArgument.getLoadedBlockPos(ctx, "from"), b = BlockPosArgument.getLoadedBlockPos(ctx, "to");
        if (Math.abs(a.getX() - b.getX()) + 1 > ExperimentHouses.MOST_ACROSS || Math.abs(a.getZ() - b.getZ()) + 1 > ExperimentHouses.MOST_ACROSS
                || Math.abs(a.getY() - b.getY()) + 1 > ExperimentHouses.MOST_HIGH) {
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.built.too_big",
                    ExperimentHouses.MOST_ACROSS, ExperimentHouses.MOST_HIGH));
            return 0;
        }
        if (!ExperimentHouses.loaded(level, Math.min(a.getX(), b.getX()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()), Math.max(a.getZ(), b.getZ()))) {
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.built.unloaded", name));
            return 0;
        }
        ExperimentHouses houses = ExperimentHouses.of(level);
        ExperimentHouses.House h = houses.put(name, a, b);
        int marked = apply(level, a, b, Mode.MARK);
        houses.snapshot(level, h);
        int blocks = h.blocks();
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.marked", h.name, blocks, marked)
                .withStyle(ChatFormatting.GOLD), false);
        profile(ctx.getSource(), h);
        return blocks;
    }

    /** The house of that name, or null with the failure said. */
    private static ExperimentHouses.House house(CommandContext<CommandSourceStack> ctx, boolean loaded) {
        ServerLevel level = ctx.getSource().getLevel();
        String name = StringArgumentType.getString(ctx, "name");
        ExperimentHouses houses = ExperimentHouses.peek(level);
        ExperimentHouses.House h = houses == null ? null : houses.get(name);
        if (h == null) {
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.built.unknown", name));
            return null;
        }
        if (loaded && !ExperimentHouses.loaded(level, h)) {
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.built.unloaded", h.name));
            return null;
        }
        return h;
    }

    private static int countHouse(CommandContext<CommandSourceStack> ctx) {
        ExperimentHouses.House h = house(ctx, true);
        if (h == null) return 0;
        int n = apply(ctx.getSource().getLevel(), new BlockPos(h.minX, h.minY, h.minZ), new BlockPos(h.maxX, h.maxY, h.maxZ), Mode.COUNT);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.count_named", h.name, n,
                h.minX, h.minY, h.minZ, h.maxX, h.maxY, h.maxZ), false);
        return n;
    }

    private static int snapshot(CommandContext<CommandSourceStack> ctx) {
        ExperimentHouses.House h = house(ctx, true);
        if (h == null) return 0;
        ServerLevel level = ctx.getSource().getLevel();
        // A rebuilt house (by /fill, /clone or a schematic) is marked as built again, as mark does: the marks of blocks
        // a quake took are dropped, and an unmarked house would shake as natural ground on the next run.
        int marked = apply(level, new BlockPos(h.minX, h.minY, h.minZ), new BlockPos(h.maxX, h.maxY, h.maxZ), Mode.MARK);
        ExperimentHouses.of(level).snapshot(level, h);
        int blocks = h.blocks();
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.snapshot", h.name, blocks, marked)
                .withStyle(ChatFormatting.GOLD), false);
        profile(ctx.getSource(), h);
        return blocks;
    }

    private static int compare(CommandContext<CommandSourceStack> ctx) {
        ExperimentHouses.House h = house(ctx, true);
        if (h == null) return 0;
        ServerLevel level = ctx.getSource().getLevel();
        HouseCounts.Counts c = ExperimentHouses.compare(level, h);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.compare", h.name, c.blocks(),
                c.gone(), c.fallen(), c.moved(), dec(c.sunk(), 2), c.sunkColumns(), dec(100.0 * c.damageShare(), 1))
                .withStyle(ChatFormatting.GOLD), false);
        // The last experiment quake, unless the snapshot was taken after it started: then it had no part in this.
        ExperimentHouses.QuakeRecord q = ExperimentHouses.of(level).last();
        if (q != null && h.snapshotAt() > q.startAt()) q = null;
        Experiments.Written w = Experiments.write(level, h, q, "compare", Experiments.compareFile(level));
        if (w.ok()) {
            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.row", w.file().toString())
                    .withStyle(ChatFormatting.GRAY), false);
        } else {
            ctx.getSource().sendSuccess(() -> Experiments.locked(w.file(), 1), false);
        }
        return c.gone();
    }

    private static int forget(CommandContext<CommandSourceStack> ctx) {
        ExperimentHouses.House h = house(ctx, false);
        if (h == null) return 0;
        ExperimentHouses.of(ctx.getSource().getLevel()).remove(h.name);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.forgot", h.name), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        ExperimentHouses houses = ExperimentHouses.peek(ctx.getSource().getLevel());
        java.util.List<ExperimentHouses.House> all = houses == null ? java.util.List.of() : houses.all();
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.list_head", all.size())
                .withStyle(ChatFormatting.GOLD), false);
        for (ExperimentHouses.House h : all) {
            int blocks = h.blocks();
            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.built.list_line", h.name,
                    h.minX, h.minY, h.minZ, h.maxX, h.maxY, h.maxZ, blocks), false);
        }
        return all.size();
    }

    /** What the house was like at its snapshot, as a line. */
    private static void profile(CommandSourceStack source, ExperimentHouses.House h) {
        ExperimentHouses.Profile p = h.profile();
        if (p == null) return;
        source.sendSuccess(() -> Component.translatable("command.fts_geology.built.profile", p.material(),
                dec(100.0 * p.materialShare(), 0), p.height(), dec(p.footing(), 1), dec(100.0 * p.isolatorShare(), 0),
                p.ground().isEmpty() ? "-" : p.ground(), dec(p.siteResponse(), 1), (int) Math.round(p.plateDistance()))
                .withStyle(ChatFormatting.GRAY), false);
        risk(source, p);
    }

    /**
     * The house's risk score as a line: the score and each term of the formula, then what the volcano and ground terms
     * were read from (see {@link com.jeladastudios.ftsgeology.quake.RiskReader}).
     */
    private static void risk(CommandSourceStack source, ExperimentHouses.Profile p) {
        com.jeladastudios.ftsgeology.quake.risk.RiskScore.Inputs in = com.jeladastudios.ftsgeology.quake.RiskReader.inputs(p);
        if (in == null) return;
        com.jeladastudios.ftsgeology.quake.risk.RiskScore.Result r = com.jeladastudios.ftsgeology.quake.RiskReader.score(in);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.built.risk", dec(r.score(), 1),
                sig(r.f()), sig(r.v()), sig(r.l()), sig(r.m()), sig(r.t()), sig(r.i()), sig(r.h())).withStyle(ChatFormatting.GOLD), false);
        com.jeladastudios.ftsgeology.quake.RiskReader.Volcano v = com.jeladastudios.ftsgeology.quake.RiskReader.named(p.volcanoes(), r);
        Component kind = v.kind().isEmpty() ? Component.literal("?") : Component.translatable("volcano.fts_geology.kind." + v.kind());
        Component volcano = Double.isNaN(v.distance())
                ? Component.translatable("command.fts_geology.built.risk_no_volcano")
                : r.volcanoCount() > 0
                ? Component.translatable("command.fts_geology.built.risk_volcanoes", r.volcanoCount(), kind,
                        (int) Math.round(v.distance()), (int) Math.round(v.reach()), dec(v.term().weight(), 2))
                : Component.translatable("command.fts_geology.built.risk_volcano", kind,
                        (int) Math.round(v.distance()), (int) Math.round(v.reach()));
        Component ground = p.soilClass().isEmpty() ? Component.literal("?")
                : Component.translatable("command.fts_geology.built.risk_ground." + p.soilClass());
        source.sendSuccess(() -> Component.translatable("command.fts_geology.built.risk_inputs", volcano, ground,
                Double.isNaN(in.soil()) ? "-" : dec(in.soil(), 2), dec(in.durability(), 0)).withStyle(ChatFormatting.GRAY), false);
    }

    /** A term of the formula: three decimals, or three figures where it is smaller than a hundredth. */
    private static String sig(double v) {
        if (v == 0 || Math.abs(v) >= 0.01) return dec(v, 3);
        return String.format(Locale.ROOT, "%.3g", v);
    }

    private static String dec(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }
}
