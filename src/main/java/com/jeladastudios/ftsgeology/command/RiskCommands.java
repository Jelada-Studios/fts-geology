// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.Aftershocks;
import com.jeladastudios.ftsgeology.quake.DynamicRisk;
import com.jeladastudios.ftsgeology.quake.ExperimentHouses;
import com.jeladastudios.ftsgeology.quake.RiskMap;
import com.jeladastudios.ftsgeology.quake.RiskReader;
import com.jeladastudios.ftsgeology.quake.Topography;
import com.jeladastudios.ftsgeology.quake.risk.RiskAdvice;
import com.jeladastudios.ftsgeology.quake.risk.RiskMapGrid;
import com.jeladastudios.ftsgeology.quake.risk.RiskScore;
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
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Locale;

/**
 * {@code /geology risk} and {@code /geology risk <house>}: the settlement risk score ({@link RiskScore}) of the place the
 * command is given at, or of a house of the experiment ({@link ExperimentHouses}), with every term of the formula, what
 * each was read from and in what units, and one to three lines on what would lower it most ({@link RiskAdvice}).
 *
 * <p>Open to every player ({@link CommandAccess#OPEN}): it only reads, and a student's classmates on his server may
 * want to try their own houses. A place's reading is a few dozen blocks and a look through the loaded chunks round it
 * for volcanoes; a house's goes through its whole box, at most {@code ExperimentHouses.MOST_ACROSS} by
 * {@code MOST_HIGH}. So a player without operator rights waits {@code riskCooldownSeconds} between two readings
 * ({@link FindCooldown}); operators and the console never wait.</p>
 *
 * <p>A house is read as it stands now where its chunks are loaded, so a footing dug or isolators laid since its
 * snapshot show at once, and the snapshot is left as it was. Where it is not loaded, what was read at its snapshot is
 * given instead, and said so.</p>
 *
 * <p>Every number goes to the chat line as a string, so the lines carry only strings and components (as NeoForge
 * wants of a translatable's arguments).</p>
 */
final class RiskCommands {

    private RiskCommands() {}

    private static final String K = "command.fts_geology.risk.";
    /** How many lines of advice at most. */
    private static final int ADVICE = 3;

    private static final FindCooldown COOLDOWN = new FindCooldown();

    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("risk")
                .executes(RiskCommands::place)
                // The hazard map: operators only, though the rest of the branch is open to every player.
                .then(Commands.literal("map").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(16, RiskMapGrid.MOST_RADIUS))
                                .then(Commands.argument("step", IntegerArgumentType.integer(1, 4096))
                                        .executes(RiskCommands::map))))
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests((c, b) -> {
                            ExperimentHouses h = ExperimentHouses.peek(c.getSource().getLevel());
                            return SharedSuggestionProvider.suggest(h == null ? List.<String>of()
                                    : h.all().stream().map(x -> x.name).toList(), b);
                        })
                        .executes(RiskCommands::house));
    }

    /**
     * {@code /geology risk map <radius> <step>}: the hazard map round the place the command is given at
     * ({@link RiskMap}), made over the next ticks; the chat tells when it is written and what it cost.
     */
    private static int map(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        BlockPos at = BlockPos.containing(source.getPosition());
        int radius = IntegerArgumentType.getInteger(ctx, "radius"), step = IntegerArgumentType.getInteger(ctx, "step");
        RiskMapGrid.Grid g = RiskMap.grid(at.getX(), at.getZ(), radius, step);
        if (!RiskMap.start(source.getLevel(), source, at.getX(), at.getZ(), radius, step)) {
            source.sendFailure(Component.translatable(K + "map.busy"));
            return 0;
        }
        send(source, Component.translatable(K + "map.started", String.valueOf(g.n()), String.valueOf(g.n()),
                String.valueOf(g.step()), String.valueOf(at.getX()), String.valueOf(at.getZ()), String.valueOf(radius))
                .withStyle(ChatFormatting.GOLD));
        if (g.step() != step) {
            send(source, Component.translatable(K + "map.step_raised", String.valueOf(step), String.valueOf(g.step()),
                    String.valueOf(RiskMapGrid.MOST_CELLS)).withStyle(ChatFormatting.GRAY));
        }
        return g.cells();
    }

    // === The two readings ===================================================

    private static int place(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!mayRead(source)) return 0;
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        RiskReader.Place place = RiskReader.place(level, at.getX(), at.getZ());
        RiskScore.Inputs in = place.inputs();
        RiskScore.Params p = RiskReader.params();
        RiskScore.Result r = RiskScore.score(in, p);
        send(source, Component.translatable(K + "head_place", String.valueOf(at.getX()), String.valueOf(at.getZ()),
                score(r.score())).withStyle(ChatFormatting.GOLD));
        sum(source, r, p);
        fault(source, r, in, p);
        volcano(source, r, p, place.volcanoes());
        String groundNow = place.ground() == null ? "" : RiskScore.name(place.ground());
        ground(source, r, in, p, groundNow);
        dry(source, r, in, p, groundNow);
        send(source, Component.translatable(K + "m_place").withStyle(ChatFormatting.GRAY));
        topography(source, r, in, p);
        time(source, level, at.getX(), at.getZ(), r.score());
        advice(source, in, p, false, "", groundNow, place.volcanoes());
        // Standing in a named house: its own reading is the one to ask for.
        ExperimentHouses houses = ExperimentHouses.peek(level);
        boolean inHouse = false;
        if (houses != null) {
            for (ExperimentHouses.House h : houses.all()) {
                if (at.getX() < h.minX || at.getX() > h.maxX || at.getZ() < h.minZ || at.getZ() > h.maxZ) continue;
                send(source, Component.translatable(K + "in_house", h.name, h.name).withStyle(ChatFormatting.AQUA));
                inHouse = true;
                break;
            }
        }
        if (!inHouse) send(source, Component.translatable(K + "place_hint").withStyle(ChatFormatting.DARK_GRAY));
        return (int) Math.round(r.score());
    }

    private static int house(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        ServerLevel level = source.getLevel();
        ExperimentHouses houses = ExperimentHouses.peek(level);
        ExperimentHouses.House h = houses == null ? null : houses.get(name);
        if (h == null) {
            source.sendFailure(Component.translatable("command.fts_geology.built.unknown", name));
            return 0;
        }
        if (!mayRead(source)) return 0;
        boolean now = ExperimentHouses.loaded(level, h);
        ExperimentHouses.Profile profile = now ? ExperimentHouses.measure(level, h) : h.profile();
        RiskScore.Inputs in = RiskReader.inputs(profile);
        if (in == null) {
            source.sendFailure(Component.translatable(K + "no_reading", h.name));
            return 0;
        }
        RiskScore.Params p = RiskReader.params();
        RiskScore.Result r = RiskScore.score(in, p);
        send(source, Component.translatable(K + (now ? "head_house" : "head_house_snapshot"), h.name, score(r.score()))
                .withStyle(ChatFormatting.GOLD));
        if (now) before(source, level, houses, h, p, r.score());
        sum(source, r, p);
        fault(source, r, in, p);
        volcano(source, r, p, profile.volcanoes());
        ground(source, r, in, p, profile.soilClass());
        dry(source, r, in, p, profile.soilClass());
        send(source, Component.translatable(K + "m_house", term(r.m()), dec(100.0 * profile.materialShare(), 0),
                fabric(profile.material()), dec(in.durability(), 0)).withStyle(ChatFormatting.GRAY));
        send(source, Component.translatable(K + "t", term(r.t()), dec(in.footing(), 1), dec(p.footingScale(), 0))
                .withStyle(ChatFormatting.GRAY));
        if (!in.isolator()) {
            send(source, Component.translatable(K + "i_none", dec(100.0 * profile.isolatorShare(), 0),
                    dec(100.0 * GeyserConfig.RISK_ISOLATOR_SHARE.get(), 0)).withStyle(ChatFormatting.GRAY));
        } else {
            boolean near = in.faultDistance() <= p.isolatorNearFault();
            send(source, Component.translatable(K + (near ? "i_near" : "i_far"), term(r.i()),
                    dec(100.0 * profile.isolatorShare(), 0), dec(p.isolatorNearFault(), 0)).withStyle(ChatFormatting.GRAY));
        }
        if (p.heightScale() > 0) {
            send(source, Component.translatable(K + "h", term(r.h()), String.valueOf(profile.height()),
                    dec(p.heightScale(), 0)).withStyle(ChatFormatting.GRAY));
        } else {
            send(source, Component.translatable(K + "h_off").withStyle(ChatFormatting.GRAY));
        }
        topography(source, r, in, p);
        time(source, level, h.centreX(), h.centreZ(), r.score());
        advice(source, in, p, true, profile.material(), profile.soilClass(), profile.volcanoes());
        return (int) Math.round(r.score());
    }

    /**
     * The score before the last experiment quake, where the house's snapshot was taken before it: read from the
     * snapshot, as the experiment file's {@code risk_score} is, beside the score now and the change. Nothing where there
     * has been no experiment quake, or the snapshot was taken after it (the house built again for the next one).
     */
    private static void before(CommandSourceStack source, ServerLevel level, ExperimentHouses houses, ExperimentHouses.House h,
                               RiskScore.Params p, double now) {
        ExperimentHouses.QuakeRecord last = houses.last();
        if (last == null || h.snapshotAt() < 0 || h.snapshotAt() > last.startAt()) return;
        RiskScore.Inputs was = RiskReader.inputs(h.profile());
        if (was == null) return;
        double before = RiskScore.score(was, p).score();
        double minutes = Math.max(0L, level.getGameTime() - last.startAt()) / 1200.0;
        send(source, Component.translatable(K + "before_quake", dec(last.magnitude(), 1), dec(minutes, 1), score(before),
                score(now), (now - before >= 0 ? "+" : "") + score(now - before)).withStyle(ChatFormatting.AQUA));
    }

    /** Whether the source may read now: operators always, a player once their wait is over (and theirs starts). */
    private static boolean mayRead(CommandSourceStack source) {
        if (source.hasPermission(2)) return true;
        int wait = GeyserConfig.RISK_COOLDOWN.get();
        Object asker = source.getEntity() != null ? source.getEntity().getUUID() : source.getTextName();
        long nowMs = System.currentTimeMillis();
        long left = COOLDOWN.secondsLeft(asker, nowMs, wait);
        if (left > 0) {
            source.sendFailure(Component.translatable(K + "cooldown", String.valueOf(left)));
            return false;
        }
        COOLDOWN.start(asker, nowMs, wait);
        return true;
    }

    // === The lines ==========================================================

    /** The formula with its numbers in it, so it can be worked out again by hand. */
    private static void sum(CommandSourceStack source, RiskScore.Result r, RiskScore.Params p) {
        if (p.topographyScale() > 0) {
            send(source, Component.translatable(K + "sum_g", term(r.a()), term(r.f()), term(r.b()), term(r.v()), term(r.c()),
                    term(r.l()), term(r.m()), term(r.t()), term(r.i()), term(r.h()), term(r.g()), score(r.score()))
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }
        send(source, Component.translatable(K + "sum", term(r.a()), term(r.f()), term(r.b()), term(r.v()), term(r.c()),
                term(r.l()), term(r.m()), term(r.t()), term(r.i()), term(r.h()), score(r.score()))
                .withStyle(ChatFormatting.YELLOW));
    }

    /**
     * The topography term's line, a proposal for the student: only while it is on ({@code topographyScale} above 0).
     * The relief may be unknown where the ground round the place is not loaded: then G is 1.
     */
    private static void topography(CommandSourceStack source, RiskScore.Result r, RiskScore.Inputs in, RiskScore.Params p) {
        if (!(p.topographyScale() > 0)) return;
        if (Double.isNaN(in.relief())) {
            send(source, Component.translatable(K + "g_unknown").withStyle(ChatFormatting.GRAY));
            return;
        }
        send(source, Component.translatable(K + "g", term(r.g()), dec(in.relief(), 1), dec(Topography.FLAT, 0),
                dec(Topography.FULL - Topography.FLAT, 0), dec(p.topographyScale(), 0), dec(Topography.FULL, 0))
                .withStyle(ChatFormatting.GRAY));
    }

    /**
     * The risk's time terms at the place ({@link DynamicRisk}): the time since the last quake here, the aftershock rate,
     * the nearest stretch of boundary's clock and its chance to break, and how far ruptures beside it have brought it
     * on. Beside the score, not in it; the score with them joined on only where the config weights them.
     */
    private static void time(CommandSourceStack source, ServerLevel level, int x, int z, double base) {
        DynamicRisk.Reading t = DynamicRisk.read(level, x, z);
        if (Double.isNaN(t.minutesSince())) {
            send(source, Component.translatable(K + "time_since_none").withStyle(ChatFormatting.GRAY));
        } else {
            send(source, Component.translatable(K + "time_since", dec(t.lastMagnitude(), 1), dec(t.minutesSince(), 1))
                    .withStyle(ChatFormatting.GRAY));
        }
        send(source, Component.translatable(K + "time_aftershocks", dec(t.aftershockRate(), 2), dec(DynamicRisk.FROM, 1),
                dec(t.aftershockShare(), 3), dec(Aftershocks.P, 1), dec(Aftershocks.C, 0)).withStyle(ChatFormatting.GRAY));
        if (!t.aftershocksFire()) {
            send(source, Component.translatable(K + "time_aftershocks_held").withStyle(ChatFormatting.DARK_GRAY));
        }
        if (Double.isNaN(t.clockFill())) {
            send(source, Component.translatable(K + "time_clock_none").withStyle(ChatFormatting.GRAY));
        } else {
            send(source, Component.translatable(K + "time_clock", dec(t.faultDistance(), 0), dec(t.heldDays(), 1),
                    dec(t.meanDays(), 1), dec(t.clockFill(), 2), dec(t.clockDays(), 0), dec(100.0 * t.clockChance(), 1))
                    .withStyle(ChatFormatting.GRAY));
            send(source, Component.translatable(K + "time_stress", dec(t.stressDays(), 1), dec(100.0 * t.stressShare(), 1))
                    .withStyle(ChatFormatting.GRAY));
        }
        if (DynamicRisk.weighted()) {
            double wa = GeyserConfig.RISK_AFTERSHOCK_WEIGHT.get(), wk = GeyserConfig.RISK_CLOCK_WEIGHT.get();
            double clock = Double.isNaN(t.clockChance()) ? 0.0 : t.clockChance();
            send(source, Component.translatable(K + "time_dynamic", dec(wa, 2), dec(wk, 2), score(base), dec(wa, 2),
                    dec(t.aftershockShare(), 3), dec(wk, 2), dec(clock, 3), score(DynamicRisk.score(base, t)))
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void fault(CommandSourceStack source, RiskScore.Result r, RiskScore.Inputs in, RiskScore.Params p) {
        send(source, Component.translatable(K + "f", term(r.f()), dec(in.faultDistance(), 0), dec(p.faultTop(), 0),
                dec(p.faultOffset(), 0)).withStyle(ChatFormatting.GRAY));
    }

    /**
     * The volcano term's line: how many volcanoes reach here and the strongest of them, the nearest volcano where none
     * does, or that none is known; with the power's line where powers count.
     */
    private static void volcano(CommandSourceStack source, RiskScore.Result r, RiskScore.Params p,
                                List<RiskReader.Volcano> volcanoes) {
        RiskReader.Volcano v = RiskReader.named(volcanoes, r);
        Component line;
        boolean powers = false;
        if (Double.isNaN(v.distance())) {
            line = Component.translatable(K + "v_none", term(r.v()));
        } else {
            Component what = kindName(v.kind());
            String reach = Double.isNaN(v.reach()) ? "?" : dec(v.reach(), 0);
            if (r.volcanoCount() == 0) {
                line = Component.translatable(K + "v_out", term(r.v()), what, dec(v.distance(), 0), reach);
            } else if (p.volcanoMode() == RiskScore.VolcanoMode.NEAREST_COVERING) {
                line = Component.translatable(K + "v_reach", term(r.v()), what, dec(v.distance(), 0), reach,
                        dec(p.volcanoTop(), 0), dec(p.volcanoOffset(), 0));
            } else {
                int covering = 0;
                for (RiskReader.Volcano o : volcanoes) if (o.term().covers()) covering++;
                boolean sum = p.volcanoMode() == RiskScore.VolcanoMode.SUM;
                line = Component.translatable(K + (sum ? "v_sum" : "v_strongest"), term(r.v()), String.valueOf(covering),
                        what, dec(v.distance(), 0), reach, dec(v.term().weight(), 2), dec(p.volcanoTop(), 0),
                        dec(p.volcanoOffset(), 0));
                powers = true;
            }
        }
        send(source, line.copy().withStyle(ChatFormatting.GRAY));
        if (powers) {
            send(source, Component.translatable(K + "v_power", dec(GeyserConfig.RISK_VOLCANO_POWER_REACH.get(), 0))
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    /** A volcano's kind by its language key's last part, or "a volcano". */
    private static Component kindName(String kind) {
        return kind == null || kind.isEmpty() ? Component.translatable(K + "a_volcano")
                : Component.translatable("volcano.fts_geology.kind." + kind);
    }

    private static void ground(CommandSourceStack source, RiskScore.Result r, RiskScore.Inputs in, RiskScore.Params p,
                               String kind) {
        if (Double.isNaN(in.soil()) || kind == null || kind.isEmpty()) {
            send(source, Component.translatable(K + "l_unknown").withStyle(ChatFormatting.GRAY));
            return;
        }
        send(source, Component.translatable(K + "l", term(r.l()), groundName(kind), dec(in.soil(), 2),
                dec(p.soilPeak(), 2), dec(p.soilWidth(), 2)).withStyle(ChatFormatting.GRAY));
    }

    /**
     * On ground wetter or looser than dry soil (wet soil, sand, soaked sand), what the same reading would score on dry
     * soil: the ground's own share of the score, which the damage shows only under shaking.
     */
    private static void dry(CommandSourceStack source, RiskScore.Result r, RiskScore.Inputs in, RiskScore.Params p,
                            String kind) {
        double drySoil = RiskReader.soil(RiskScore.Ground.SOIL);
        if (!RiskScore.softerThanSoil(RiskScore.ground(kind)) || Double.isNaN(in.soil()) || Double.isNaN(drySoil)) return;
        RiskScore.Result dry = RiskScore.onDrySoil(in, p, drySoil);
        send(source, Component.translatable(K + "dry", dec(drySoil, 2), score(dry.score()), term(dry.l()), score(r.score()))
                .withStyle(ChatFormatting.AQUA));
    }

    /** One to three lines on what would lower the score most, or one saying nothing on the list would. */
    private static void advice(CommandSourceStack source, RiskScore.Inputs in, RiskScore.Params p, boolean building,
                               String material, String groundNow, List<RiskReader.Volcano> volcanoes) {
        RiskReader.Volcano named = RiskReader.named(volcanoes, RiskScore.score(in, p));
        RiskAdvice.Choices choices = RiskReader.choices(in, building);
        List<RiskAdvice.Option> options = RiskAdvice.choose(in, p, choices, ADVICE);
        if (options.isEmpty()) {
            send(source, Component.translatable(K + "advice_none", dec(100.0 * RiskAdvice.WORTH, 0))
                    .withStyle(ChatFormatting.GREEN));
            return;
        }
        send(source, Component.translatable(K + "advice_head").withStyle(ChatFormatting.GREEN));
        for (RiskAdvice.Option o : options) {
            String then = score(o.score());
            RiskScore.Inputs c = o.changed();
            Component line = switch (o.kind()) {
                case FOOTING -> Component.translatable(K + "advice.footing", dec(c.footing(), 0), dec(in.footing(), 1), then);
                case MATERIAL -> {
                    String stronger = RiskReader.strongerClass(in.durability());
                    yield Component.translatable(K + "advice.material", fabric(stronger), dec(c.durability(), 0),
                            fabric(material), dec(in.durability(), 0), then);
                }
                case ISOLATOR -> Component.translatable(K + "advice.isolator", then);
                case HEIGHT -> Component.translatable(K + "advice.height", dec(c.height(), 0), dec(in.height(), 0), then);
                case FAULT -> Component.translatable(K + "advice.fault", dec(c.faultDistance(), 0),
                        dec(in.faultDistance(), 0), then);
                case VOLCANO -> Component.translatable(K + "advice.volcano", dec(named.reach(), 0),
                        dec(named.distance(), 0), then);
                case GROUND -> {
                    RiskScore.Ground firmer = RiskReader.firmerGround(in.soil());
                    yield Component.translatable(K + "advice.ground", groundName(RiskScore.name(firmer)),
                            groundNow == null || groundNow.isEmpty() ? Component.literal("?") : groundName(groundNow), then);
                }
            };
            send(source, Component.literal("- ").append(line).withStyle(ChatFormatting.GREEN));
        }
    }

    // === Words and numbers ==================================================

    private static void send(CommandSourceStack source, Component line) {
        source.sendSuccess(() -> line, false);
    }

    /** A building class by name, with what such walls are built of. */
    private static MutableComponent fabric(String name) {
        if (name == null || name.isEmpty()) return Component.literal("?");
        return Component.translatable(K + "fabric." + name.toLowerCase(Locale.ROOT));
    }

    /** A kind of ground by its name in the experiment file ({@code RiskScore.name}). */
    private static MutableComponent groundName(String name) {
        if (name == null || name.isEmpty()) return Component.literal("?");
        return Component.translatable("command.fts_geology.built.risk_ground." + name);
    }

    /** A term of the formula: three decimals, or three figures where it is smaller than a hundredth. */
    static String term(double v) {
        if (Double.isNaN(v)) return "-";
        if (v == 0 || Math.abs(v) >= 0.01) return dec(v, 3);
        return String.format(Locale.ROOT, "%.3g", v);
    }

    /** The score: two decimals, or three figures where it is smaller than a hundredth. */
    static String score(double v) {
        if (Double.isNaN(v)) return "-";
        if (v == 0 || Math.abs(v) >= 0.01) return dec(v, 2);
        return String.format(Locale.ROOT, "%.3g", v);
    }

    private static String dec(double v, int places) {
        if (Double.isNaN(v)) return "-";
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }
}
