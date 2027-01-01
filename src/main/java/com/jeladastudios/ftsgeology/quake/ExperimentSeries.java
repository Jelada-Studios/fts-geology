// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.risk.RiskScore;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The time series of an experiment ({@code /geology experiment series <everyMinutes> <totalMinutes>}): after an
 * experiment's quake (the one waited for now, or else the next one set off), every so many game minutes a row for each
 * named house and one for the quake's epicentre, to a file of its own ({@link SeriesCsv}). One series a level at a time;
 * kept in memory only, so a restart ends it (the rows written stay).
 *
 * <p>What it costs: once a second, a comparison of the game time with the next step's; at a step, for each house the
 * time terms ({@link DynamicRisk}), a look through its box for the score and the damage where it is loaded (as
 * {@code /geology risk <house>} and {@code /geology built compare} take), and the bare place at the epicentre. While a
 * series runs the houses stay held loaded ({@link Experiments}), so their rows are read from the houses as they stand;
 * the epicentre is read only as far as its chunk happens to be loaded (its ground unknown, L 0, where not).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ExperimentSeries {

    private ExperimentSeries() {}

    /** A series: its timetable, its quake once it has one, its file and how many steps are written. */
    static final class Series {
        final int every, total;
        final Path file;
        ExperimentHouses.QuakeRecord quake;
        int written;
        int rows;

        Series(int every, int total, Path file) {
            this.every = every;
            this.total = total;
            this.file = file;
        }
    }

    private static final Map<ResourceKey<Level>, Series> SERIES = new LinkedHashMap<>();

    /** What setting a series did. */
    public enum Start { WAITING, ATTACHED }

    /**
     * Sets a series for a level, over any one there was: on the experiment quake waited for now, where there is one,
     * else on the next one set off. Server thread.
     */
    public static Start start(ServerLevel level, int every, int total) {
        Path file = Experiments.folder().resolve(SeriesCsv.fileName(Experiments.worldPart(level), LocalDateTime.now()));
        Series s = new Series(every, total, file);
        ExperimentHouses.QuakeRecord pending = Experiments.pending(level);
        s.quake = pending;
        SERIES.put(level.dimension(), s);
        return pending == null ? Start.WAITING : Start.ATTACHED;
    }

    /** Ends a level's series; false where there was none. */
    public static boolean stop(ServerLevel level) {
        return SERIES.remove(level.dimension()) != null;
    }

    /** A level's series as the status line tells it: every, total, steps written, steps in all, rows, file; null for none. */
    public record Status(int every, int total, int written, int steps, int rows, Path file, boolean waiting) {}

    public static Status status(ServerLevel level) {
        Series s = SERIES.get(level.dimension());
        if (s == null) return null;
        return new Status(s.every, s.total, s.written, SeriesCsv.steps(s.every, s.total), s.rows, s.file, s.quake == null);
    }

    /** Whether a series runs in this level now (has its quake and steps still to write): its houses are kept held. */
    public static boolean running(ResourceKey<Level> dimension) {
        Series s = SERIES.get(dimension);
        return s != null && s.quake != null;
    }

    /** An experiment's quake was set off: a series waiting for one takes it. */
    static void quakeSetOff(ServerLevel level, ExperimentHouses.QuakeRecord record) {
        Series s = SERIES.get(level.dimension());
        if (s == null || s.quake != null) return;
        s.quake = record;
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) p.sendSystemMessage(Component.translatable("command.fts_geology.series.attached",
                    String.valueOf(record.id()), String.valueOf(s.every), String.valueOf(s.total))
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SERIES.isEmpty() || event.getServer() == null) return;
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) return;
        for (Iterator<Map.Entry<ResourceKey<Level>, Series>> it = SERIES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<ResourceKey<Level>, Series> e = it.next();
            Series s = e.getValue();
            ServerLevel level = server.getLevel(e.getKey());
            if (level == null) {
                it.remove();
                continue;
            }
            if (s.quake == null) continue;
            int k = SeriesCsv.due(s.quake.startAt(), level.getGameTime(), s.every, s.total, s.written);
            if (k >= 0) {
                step(level, s, k);
                s.written++;
            }
            if (SeriesCsv.done(s.every, s.total, s.written)) {
                it.remove();
                GeysersMod.LOGGER.info("Experiment series over: {} rows in {}", s.rows, s.file);
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (p.hasPermissions(2)) p.sendSystemMessage(Component.translatable("command.fts_geology.series.done",
                            String.valueOf(s.rows), s.file.toString()).withStyle(ChatFormatting.GOLD));
                }
            }
        }
    }

    /** Writes step {@code k}: a row for each house, then the epicentre's. */
    private static void step(ServerLevel level, Series s, int k) {
        long t0 = System.nanoTime();
        ExperimentHouses houses = ExperimentHouses.peek(level);
        int failed = 0;
        if (houses != null) {
            for (ExperimentHouses.House h : houses.all()) {
                if (write(s, house(level, s, k, h))) s.rows++;
                else failed++;
            }
        }
        if (write(s, epicentre(level, s, k))) s.rows++;
        else failed++;
        double ms = (System.nanoTime() - t0) / 1.0e6;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("experiment series step {}: {} ms", k,
                String.format(java.util.Locale.ROOT, "%.1f", ms));
        if (failed > 0) {
            for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
                if (p.hasPermissions(2)) p.sendSystemMessage(Experiments.locked(s.file, failed));
            }
        }
    }

    private static boolean write(Series s, Map<String, Object> row) {
        return Experiments.appendTo(s.file, SeriesCsv.header(), SeriesCsv.line(row));
    }

    /** The columns every row of a step has. */
    private static Map<String, Object> common(ServerLevel level, Series s, int k) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("time", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).substring(0, 19));
        r.put("game_time", level.getGameTime());
        r.put("world", level.getServer().getWorldData().getLevelName());
        ExperimentHouses.QuakeRecord q = s.quake;
        r.put("quake", q.id());
        r.put("mw", q.magnitude());
        r.put("fault_type", q.fault());
        r.put("epicentre_x", q.x());
        r.put("epicentre_z", q.z());
        r.put("series_every", s.every);
        r.put("series_step", k);
        r.put("series_minute", (long) k * s.every);
        return r;
    }

    /** The time terms at a point, and the score with them joined on. */
    private static void time(Map<String, Object> r, ServerLevel level, int x, int z, double score) {
        DynamicRisk.Reading t = DynamicRisk.read(level, x, z);
        r.put("minutes_since_quake", t.minutesSince());
        r.put("aftershock_rate", t.aftershockRate());
        r.put("aftershock_share", t.aftershockShare());
        r.put("aftershocks_fire", t.aftershocksFire() ? 1 : 0);
        r.put("clock_fill", t.clockFill());
        r.put("clock_prob", t.clockChance());
        r.put("clock_days", t.clockDays());
        r.put("clock_held_days", t.heldDays());
        r.put("clock_mean_days", t.meanDays());
        r.put("stress_advance", t.stressDays());
        r.put("stress_share", t.stressShare());
        r.put("aftershock_weight", GeyserConfig.RISK_AFTERSHOCK_WEIGHT.get());
        r.put("clock_weight", GeyserConfig.RISK_CLOCK_WEIGHT.get());
        if (!Double.isNaN(score)) r.put("risk_dynamic", DynamicRisk.score(score, t));
    }

    private static void terms(Map<String, Object> r, RiskScore.Result s) {
        r.put("F", s.f());
        r.put("V", s.v());
        r.put("L", s.l());
        r.put("M", s.m());
        r.put("T", s.t());
        r.put("I", s.i());
        r.put("H", s.h());
        r.put("G", s.g());
        r.put("a", s.a());
        r.put("b", s.b());
        r.put("c", s.c());
        r.put("risk_score", s.score());
    }

    /** A house's row: read as it stands where it is loaded, from its snapshot where not. */
    private static Map<String, Object> house(ServerLevel level, Series s, int k, ExperimentHouses.House h) {
        Map<String, Object> r = common(level, s, k);
        r.put("point", h.name);
        r.put("x", h.centreX());
        r.put("z", h.centreZ());
        boolean loaded = ExperimentHouses.loaded(level, h);
        r.put("read_now", loaded ? 1 : 0);
        ExperimentHouses.Profile p = loaded && h.profile() != null ? ExperimentHouses.measure(level, h) : h.profile();
        RiskScore.Inputs in = RiskReader.inputs(p);
        double score = Double.NaN;
        if (in != null) {
            RiskScore.Result res = RiskReader.score(in);
            terms(r, res);
            score = res.score();
        }
        time(r, level, h.centreX(), h.centreZ(), score);
        if (loaded && h.snapshotAt() >= 0) {
            HouseCounts.Counts c = ExperimentHouses.compare(level, h);
            r.put("gone", c.gone());
            r.put("damage_share", c.damageShare());
        }
        return r;
    }

    /** The epicentre's row: the bare place there, as {@code /geology risk} reads it. */
    private static Map<String, Object> epicentre(ServerLevel level, Series s, int k) {
        Map<String, Object> r = common(level, s, k);
        int x = s.quake.x(), z = s.quake.z();
        r.put("point", "epicentre");
        r.put("x", x);
        r.put("z", z);
        boolean loaded = level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
        r.put("read_now", loaded ? 1 : 0);
        RiskScore.Result res = RiskReader.score(RiskReader.inputs(level, x, z));
        terms(r, res);
        time(r, level, x, z, res.score());
        return r;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        for (Series s : SERIES.values()) {
            GeysersMod.LOGGER.info("Experiment series ended by the server stopping: {} of {} steps, {} rows in {}",
                    s.written, SeriesCsv.steps(s.every, s.total), s.rows, s.file);
        }
        SERIES.clear();
    }
}
