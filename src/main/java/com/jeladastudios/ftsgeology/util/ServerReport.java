// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jeladastudios.ftsgeology.network.ReportPacket;

/**
 * A report of how the mod runs on a server (serverReports), for whoever looks after it and for the mod's makers: every
 * serverReportMinutes one JSON line in {@code <world>/fts_geology/reports/report-<date>.jsonl}. A line holds the server's
 * tick time over the stretch (mean, worst, ticks over 50 and 200 ms), the mod's own share of it by part, timed where the
 * part runs (a pair of nanoTime calls, nothing read from the world), the players online, the mod's warnings (counted as
 * the log takes them, one sample each), what happened (quakes, eruptions, a volcano's own Plinian eruption drawn and
 * begun, attempts to stop one, players coming and going), and what the players' games told of drawing an eruption
 * (ClientReportPacket). {@code /geology report} hands it to whoever asks (ReportPacket), saved in their game folder.
 *
 * <p>Off (the default), nothing is gathered but the tick counters, and nothing is written or sent. Everything here runs
 * on the server thread but the warnings, which come from any thread and are kept under a lock.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ServerReport {
    private ServerReport() {}

    /** The parts of the mod timed on the server thread. */
    public enum Part { VOLCANOES, SPRINGS, QUAKES, RIVERS, RETROGEN, SCENES }

    private static final int PARTS = Part.values().length;
    /** Nanoseconds each part took over the stretch, and the most it took in one tick. */
    private static final long[] NANOS = new long[PARTS], WORST = new long[PARTS];
    /** This tick's so far, per part. */
    private static final long[] THIS_TICK = new long[PARTS];
    private static long tickStart, tickSum, tickMax, ticks, over50, over200;
    private static long stretchStart = System.currentTimeMillis();
    private static long chunksAt, chunkNanosAt;

    /** What happened over the stretch, at most {@link #MAX_EVENTS}; how many more were left out. */
    private static final List<JsonObject> EVENTS = new ArrayList<>();
    private static final int MAX_EVENTS = 400;
    private static int dropped;

    /** What each player's game last told, by name. */
    private static final Map<String, JsonObject> CLIENTS = new LinkedHashMap<>();
    /** When each player's game last told, ms: one a minute or so is plenty. */
    private static final Map<UUID, Long> TOLD_AT = new java.util.HashMap<>();

    /** The mod's warnings over the stretch: message pattern to {count, sample}. */
    private static final Map<String, Warning> WARNINGS = new LinkedHashMap<>();
    private static final int MAX_WARNINGS = 60;
    private static boolean listening;
    /** Whether reports were on at the last look, to tell the games online when it changes. */
    private static boolean wasOn;

    private static final class Warning {
        int count;
        String level, sample, stack;
    }

    /** Whether reports are on (serverReports); false before the server's config has loaded. */
    public static boolean on() {
        try {
            return GeyserConfig.SERVER_REPORTS.get();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** A part's time from {@code since} (System.nanoTime()) to now, added to this tick and the stretch. */
    public static void add(Part part, long since) {
        long n = System.nanoTime() - since;
        if (n > 0) THIS_TICK[part.ordinal()] += n;
    }

    /**
     * Something that happened, kept with the stretch: {@code type}, then name and value pairs (numbers as numbers,
     * the rest as text). Nothing while reports are off.
     */
    public static void event(String type, Object... pairs) {
        if (!on()) return;
        if (EVENTS.size() >= MAX_EVENTS) {
            dropped++;
            return;
        }
        JsonObject e = new JsonObject();
        e.addProperty("time", LocalDateTime.now().withNano(0).toString());
        e.addProperty("type", type);
        for (int i = 0; i + 1 < pairs.length; i += 2) put(e, String.valueOf(pairs[i]), pairs[i + 1]);
        EVENTS.add(e);
    }

    private static void put(JsonObject o, String key, Object v) {
        if (o.has(key)) key = key + "_";
        if (v instanceof Number n) o.addProperty(key, n);
        else if (v instanceof Boolean b) o.addProperty(key, b);
        else if (v instanceof net.minecraft.core.BlockPos p) o.addProperty(key, p.getX() + " " + p.getY() + " " + p.getZ());
        else o.addProperty(key, v == null ? "null" : String.valueOf(v));
    }

    /**
     * What a player's game told of drawing an eruption (ClientReportPacket); taken once in 8 seconds a player at most
     * (a game sends a minute's figures, or the rest when the eruption leaves its sight), kept as their latest and as
     * an event.
     */
    public static void client(ServerPlayer player, JsonObject told) {
        if (!on()) return;
        long now = System.currentTimeMillis();
        Long last = TOLD_AT.get(player.getUUID());
        if (last != null && now - last < 8_000) return;
        TOLD_AT.put(player.getUUID(), now);
        String name = player.getGameProfile().getName();
        told.addProperty("player", name);
        CLIENTS.put(name, told);
        if (CLIENTS.size() > 64) CLIENTS.remove(CLIENTS.keySet().iterator().next());
        if (EVENTS.size() < MAX_EVENTS) {
            JsonObject e = told.deepCopy();
            e.addProperty("time", LocalDateTime.now().withNano(0).toString());
            e.addProperty("type", "client");
            EVENTS.add(e);
        } else {
            dropped++;
        }
    }

    // === Ticks ==============================================================================================

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTickStart(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        tickStart = System.nanoTime();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTickEnd(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || tickStart == 0) return;
        long took = System.nanoTime() - tickStart;
        tickSum += took;
        tickMax = Math.max(tickMax, took);
        ticks++;
        if (took > 50_000_000L) over50++;
        if (took > 200_000_000L) over200++;
        for (int i = 0; i < PARTS; i++) {
            NANOS[i] += THIS_TICK[i];
            WORST[i] = Math.max(WORST[i], THIS_TICK[i]);
            THIS_TICK[i] = 0;
        }
        MinecraftServer server = event.getServer();
        if (server == null) return;
        boolean on = on();
        if (server.getTickCount() % 20 == 0 && on != wasOn) {
            if (on) {
                // On now: its first line covers only the time since, not the time it was off.
                resetStretch();
                synchronized (WARNINGS) {
                    WARNINGS.clear();
                }
                chunksAt = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.chunksMade();
                chunkNanosAt = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.fillNanos();
            } else {
                // Off now: the stretch it was in written, so it does not run on into the next time it is on.
                write(server, false);
            }
            wasOn = on;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                com.jeladastudios.ftsgeology.network.ModNetwork.sendTo(p, ReportPacket.wanted(on));
            }
        }
        if (!on) return;
        int every = GeyserConfig.SERVER_REPORT_MINUTES.get() * 60 * 20;
        if (server.getTickCount() % every == 0) write(server, false);
    }

    // === Players and the log ================================================================================

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        listen();
        resetStretch();
        CLIENTS.clear();
        TOLD_AT.clear();
        wasOn = on();
        chunksAt = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.chunksMade();
        chunkNanosAt = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.fillNanos();
        event("server_started", "version", version());
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        event("server_stopping");
        if (on()) write(event.getServer(), true);
        TOLD_AT.clear();
        CLIENTS.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        event("join", "player", player.getGameProfile().getName());
        // Its game told to say how it draws eruptions, while reports are on.
        if (on()) com.jeladastudios.ftsgeology.network.ModNetwork.sendTo(player,
                com.jeladastudios.ftsgeology.network.ReportPacket.wanted(true));
    }

    @SubscribeEvent
    public static void onQuake(com.jeladastudios.ftsgeology.api.QuakeEvent e) {
        event(e.breaksGround() ? "quake" : "tremor", "magnitude", Math.round(e.magnitude() * 10) / 10.0, "at", e.epicentre(),
                "depthMetres", Math.round(e.depthMetres()), "aftershock", e.aftershock(), "fault", e.fault(),
                "dimension", e.level().dimension().location());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) event("leave", "player", player.getGameProfile().getName());
    }

    /** The mod's own warnings and errors counted as the log takes them (once a game: the logger lives on). */
    private static synchronized void listen() {
        if (listening) return;
        listening = true;
        try {
            org.apache.logging.log4j.Logger raw = org.apache.logging.log4j.LogManager.getLogger("FTsGeology");
            if (!(raw instanceof org.apache.logging.log4j.core.Logger core)) return;
            org.apache.logging.log4j.core.appender.AbstractAppender appender =
                    new org.apache.logging.log4j.core.appender.AbstractAppender("fts_geology_report", null, null, true,
                            org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY) {
                        @Override
                        public void append(org.apache.logging.log4j.core.LogEvent e) {
                            if ("FTsGeology".equals(e.getLoggerName())
                                    && e.getLevel().isMoreSpecificThan(org.apache.logging.log4j.Level.WARN)) warned(e);
                        }
                    };
            appender.start();
            // Beside the appenders of the config the mod's logger already writes through (the root's, as a rule), not
            // as a config of its own: Logger.addAppender makes one, and the mod's lines stopped reaching the log.
            core.getContext().getConfiguration().getLoggerConfig("FTsGeology")
                    .addAppender(appender, org.apache.logging.log4j.Level.WARN, null);
        } catch (RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.debug("Report cannot count warnings: {}", e.toString());
        }
    }

    private static void warned(org.apache.logging.log4j.core.LogEvent e) {
        if (!on()) return;
        String pattern = e.getMessage().getFormat();
        if (pattern == null) pattern = e.getMessage().getFormattedMessage();
        String key = clip(pattern, 160);
        synchronized (WARNINGS) {
            Warning w = WARNINGS.get(key);
            if (w == null) {
                if (WARNINGS.size() >= MAX_WARNINGS) return;
                w = new Warning();
                w.level = e.getLevel().name();
                w.sample = clip(e.getMessage().getFormattedMessage(), 400);
                Throwable t = e.getThrown();
                if (t != null) w.stack = stack(t);
                WARNINGS.put(key, w);
            }
            w.count++;
        }
    }

    private static String stack(Throwable t) {
        StringBuilder sb = new StringBuilder(t.toString());
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < Math.min(12, st.length); i++) sb.append("\n  at ").append(st[i]);
        return sb.toString();
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    // === The line ===========================================================================================

    /** The stretch so far as a line of the report, its counters let go if {@code reset}. */
    public static JsonObject snapshot(MinecraftServer server, boolean reset) {
        JsonObject o = new JsonObject();
        long now = System.currentTimeMillis();
        o.addProperty("at", LocalDateTime.now().withNano(0).toString());
        o.addProperty("minutes", Math.round((now - stretchStart) / 6000.0) / 10.0);
        o.addProperty("version", version());
        var overworld = server.overworld();
        o.addProperty("gameDay", overworld == null ? -1 : Math.round(overworld.getGameTime() / 2400.0) / 10.0);
        JsonArray players = new JsonArray();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) players.add(p.getGameProfile().getName());
        o.add("players", players);

        JsonObject tick = new JsonObject();
        tick.addProperty("ticks", ticks);
        tick.addProperty("meanMs", ticks == 0 ? 0 : round(tickSum / (double) ticks / 1e6));
        tick.addProperty("worstMs", round(tickMax / 1e6));
        tick.addProperty("over50ms", over50);
        tick.addProperty("over200ms", over200);
        o.add("tick", tick);

        JsonObject ours = new JsonObject();
        long sum = 0;
        for (Part p : Part.values()) {
            JsonObject part = new JsonObject();
            part.addProperty("ms", round(NANOS[p.ordinal()] / 1e6));
            part.addProperty("worstTickMs", round(WORST[p.ordinal()] / 1e6));
            ours.add(p.name().toLowerCase(java.util.Locale.ROOT), part);
            sum += NANOS[p.ordinal()];
        }
        o.add("mod", ours);
        o.addProperty("modSharePercent", tickSum == 0 ? 0 : round(100.0 * sum / tickSum));

        long chunks = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.chunksMade();
        long chunkNanos = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.fillNanos();
        JsonObject gen = new JsonObject();
        long made = Math.max(0, chunks - chunksAt);
        gen.addProperty("reliefChunks", made);
        gen.addProperty("meanFillMs", made <= 0 ? 0 : round((chunkNanos - chunkNanosAt) / (double) made / 1e6));
        o.add("worldgen", gen);
        o.addProperty("dhRefresh", com.jeladastudios.ftsgeology.compat.dh.DhRefreshQueue.reportLine());

        Runtime rt = Runtime.getRuntime();
        o.addProperty("memoryMB", (rt.totalMemory() - rt.freeMemory()) >> 20);
        o.addProperty("memoryMaxMB", rt.maxMemory() >> 20);

        JsonArray warnings = new JsonArray();
        synchronized (WARNINGS) {
            for (Map.Entry<String, Warning> w : WARNINGS.entrySet()) {
                JsonObject j = new JsonObject();
                j.addProperty("level", w.getValue().level);
                j.addProperty("count", w.getValue().count);
                j.addProperty("message", w.getValue().sample);
                if (w.getValue().stack != null) j.addProperty("stack", w.getValue().stack);
                warnings.add(j);
            }
            if (reset) WARNINGS.clear();
        }
        o.add("warnings", warnings);

        JsonArray events = new JsonArray();
        for (JsonObject e : EVENTS) events.add(e);
        o.add("events", events);
        if (dropped > 0) o.addProperty("eventsLeftOut", dropped);
        JsonArray clients = new JsonArray();
        for (JsonObject c : CLIENTS.values()) clients.add(c);
        o.add("clientsLatest", clients);

        if (reset) {
            resetStretch();
            chunksAt = chunks;
            chunkNanosAt = chunkNanos;
        }
        return o;
    }

    private static void resetStretch() {
        java.util.Arrays.fill(NANOS, 0);
        java.util.Arrays.fill(WORST, 0);
        tickSum = tickMax = ticks = over50 = over200 = 0;
        EVENTS.clear();
        dropped = 0;
        stretchStart = System.currentTimeMillis();
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    static String version() {
        return net.minecraftforge.fml.ModList.get().getModContainerById(GeysersMod.MODID)
                .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
    }

    /** The folder the report's files are in. */
    public static Path folder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("fts_geology").resolve("reports");
    }

    /** The stretch written as a line of today's file and let go; on the I/O pool, or here when the server stops. */
    private static void write(MinecraftServer server, boolean now) {
        String line = snapshot(server, true) + "\n";
        Path file = folder(server).resolve("report-" + LocalDate.now() + ".jsonl");
        Runnable job = () -> {
            synchronized (FILES) {
                try {
                    if (!Files.exists(file)) prune(file.getParent());
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException e) {
                    GeysersMod.LOGGER.debug("Report line not written: {}", e.toString());
                }
            }
        };
        if (now) job.run();
        else net.minecraft.Util.ioPool().execute(job);
    }

    /** Report files more than {@link #KEEP_DAYS} days old deleted (the folder would otherwise only grow). */
    private static void prune(Path dir) {
        if (!Files.isDirectory(dir)) return;
        String oldest = "report-" + LocalDate.now().minusDays(KEEP_DAYS) + ".jsonl";
        try (var s = Files.list(dir)) {
            for (Path p : s.toList()) {
                String n = p.getFileName().toString();
                if (n.startsWith("report-") && n.endsWith(".jsonl") && n.compareTo(oldest) < 0) Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            GeysersMod.LOGGER.debug("Old report files not let go: {}", e.toString());
        }
    }

    private static final int KEEP_DAYS = 14;
    /** Held while a report file is written or read: one line never lands in the middle of another. */
    private static final Object FILES = new Object();

    /**
     * {@code /geology report}: the report handed to whoever asks, a player's saved in their game folder (ReportPacket,
     * ClientReport); the console is told where its files are.
     */
    public static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> command() {
        return net.minecraft.commands.Commands.literal("report").executes(ctx -> handOver(ctx.getSource()));
    }

    /** When each player last took a report: once a minute, since every player may (and each one is an event). */
    private static final Map<UUID, Long> TAKEN = new java.util.HashMap<>();

    private static int handOver(net.minecraft.commands.CommandSourceStack source) {
        if (!on()) {
            source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.report.off"));
            return 0;
        }
        MinecraftServer server = source.getServer();
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            long now = server.overworld().getGameTime();
            Long last = TAKEN.get(player.getUUID());
            // A time ahead of the clock is another world's, opened before this one in the same game.
            if (last != null && now >= last && now - last < 1200 && !source.hasPermission(2)) {
                source.sendFailure(net.minecraft.network.chat.Component.translatable("command.fts_geology.repair.wait"));
                return 0;
            }
            TAKEN.put(player.getUUID(), now);
        }
        if (player == null) {
            String where = folder(server).toAbsolutePath().toString();
            source.sendSuccess(() -> net.minecraft.network.chat.Component.translatable("command.fts_geology.report.folder", where), false);
            return 1;
        }
        // The stretch so far taken here; the files read on the I/O pool, the parts sent back on the server thread.
        String head = head(server);
        Path dir = folder(server);
        UUID who = player.getUUID();
        String name = player.getGameProfile().getName();
        net.minecraft.Util.ioPool().execute(() -> {
            String text = head + lines(dir, ReportPacket.MAX_PARTS * ReportPacket.PART - head.length());
            server.execute(() -> {
                ServerPlayer p = server.getPlayerList().getPlayer(who);
                if (p == null) return;
                List<String> parts = split(text, ReportPacket.PART, ReportPacket.MAX_PARTS);
                int id = (int) (System.nanoTime() & 0x7FFFFFFF);
                for (int i = 0; i < parts.size(); i++) {
                    com.jeladastudios.ftsgeology.network.ModNetwork.sendTo(p, new ReportPacket(id, i, parts.size(), parts.get(i)));
                }
                event("report_taken", "by", name, "kilobytes", text.length() / 1024);
                p.sendSystemMessage(net.minecraft.network.chat.Component.translatable("command.fts_geology.report.sending",
                        text.length() / 1024, parts.size()));
            });
        });
        return 1;
    }

    /**
     * Text cut into parts of at most {@code size} characters, never between the two halves of a surrogate pair, at
     * most {@code max} parts (the rest left off).
     */
    static List<String> split(String text, int size, int max) {
        List<String> out = new ArrayList<>();
        int from = 0;
        while (from < text.length() && out.size() < max) {
            int to = Math.min(text.length(), from + size);
            if (to < text.length() && Character.isHighSurrogate(text.charAt(to - 1))) to--;
            out.add(text.substring(from, to));
            from = to;
        }
        if (out.isEmpty()) out.add("");
        return out;
    }

    /** The report's heading and the stretch so far (not let go), for {@code /geology report}; server thread. */
    static String head(MinecraftServer server) {
        StringBuilder sb = new StringBuilder();
        sb.append("FT's Geology server report, ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .append(", mod ").append(version()).append("\n");
        sb.append("Lines below are JSON: one per ").append(GeyserConfig.SERVER_REPORT_MINUTES.get())
                .append(" minutes, from ").append(folder(server)).append("\n\n");
        sb.append("Now (the stretch not yet written):\n").append(snapshot(server, false)).append("\n\n");
        return sb.toString();
    }

    /**
     * The latest whole lines of the report's files, oldest first, within {@code room} characters (the newest kept,
     * none cut); any thread. A line half written as it is read is left out.
     */
    static String lines(Path dir, int room) {
        List<String> lines = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        try {
            if (Files.isDirectory(dir)) {
                List<Path> files;
                try (var s = Files.list(dir)) {
                    files = s.filter(p -> p.getFileName().toString().endsWith(".jsonl")).sorted().toList();
                }
                int used = 64;
                outer:
                for (int i = files.size() - 1; i >= 0; i--) {
                    String all;
                    synchronized (FILES) {
                        all = new String(Files.readAllBytes(files.get(i)), StandardCharsets.UTF_8);
                    }
                    String[] in = all.split("\n");
                    // The last piece is a whole line only if the file ends with its newline.
                    int last = all.endsWith("\n") ? in.length - 1 : in.length - 2;
                    for (int k = last; k >= 0; k--) {
                        if (in[k].isEmpty()) continue;
                        if (used + in[k].length() + 1 > room) break outer;
                        lines.add(in[k]);
                        used += in[k].length() + 1;
                    }
                }
            }
        } catch (IOException e) {
            sb.append("(the files could not be read: ").append(e).append(")\n");
        }
        sb.append("Written lines (").append(lines.size()).append(", oldest first):\n");
        for (int i = lines.size() - 1; i >= 0; i--) sb.append(lines.get(i)).append("\n");
        return sb.toString();
    }
}
