// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The running side of an experiment: keeping the named houses ({@link ExperimentHouses}) loaded while a quake shakes,
 * noticing when an experiment's quake ({@link FixedQuake}) and everything it brought down are over, and writing the
 * experiment file, one row a house a quake.
 *
 * <p><b>Keeping houses loaded.</b> A chunk that is not loaded is not shaken at all ({@link FeltShaking#loadedWithin}):
 * a house two thousand blocks from the player would come through a great quake untouched. While an experiment's quake
 * runs -- and in experiment mode ({@code experimentMode}) while any quake runs -- the chunks of every named house are
 * loaded at once and held by a ticket that ticks their blocks and the falling ones in and round them. The ticket is
 * renewed while the shaking, the walls coming down, the liquefied ground settling and the slides go on, and runs out a
 * little after they are all over. Nothing is kept with the world: a restart lets the houses go.</p>
 *
 * <p><b>The files.</b> In {@code config/fts_geology/experiments/} under the game's (or the server's) folder, one file
 * for each experiment's quake, {@code <world>-q<quake>-<date>-<time>.csv} (the quake's number is the game time it was
 * set off at, the date and time the computer's when it was): after the quake, a row for every named house within its
 * reach ({@link ShakingDamage#reach}, as far out as the shaking still harms a wall). A row for
 * {@code /geology built compare <name>} goes to the file of the level's last experiment quake, or, where there has
 * been none, to {@code <world>-compare-<date>.csv}. Its columns are in {@link ExperimentCsv}. Kept beside the configs
 * rather than in the world, so the files of three worlds end up in one folder, and stay when a test world is
 * deleted.</p>
 *
 * <p>A file open in a spreadsheet is locked on Windows and cannot be written. A row that cannot be written is kept in
 * memory and tried again, before anything else, the next time any row is written; the chat says which file it was and
 * that it may be open in a spreadsheet. Only rows written are counted. Rows still kept when the server stops are tried
 * once more and, failing that, given up (the log says so).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class Experiments {

    private Experiments() {}

    /**
     * Holds a house's chunk: its own chunk and the ring round it tick their entities (a block shaken off falls as one),
     * the next ring its blocks. Runs out by itself {@link #TICKET_TICKS} after its last renewal.
     */
    private static final int TICKET_TICKS = 400, TICKET_DISTANCE = 3;
    private static final TicketType<ChunkPos> TICKET = TicketType.create("fts_geology_experiment",
            java.util.Comparator.comparingLong(ChunkPos::toLong), TICKET_TICKS);

    /** How long everything must have been quiet before the rows are written, ticks: falling blocks have landed by then. */
    private static final int QUIET_TICKS = 200;
    /** The longest an experiment's quake is waited for before its rows are written all the same, ticks. */
    private static final int LONGEST = 24_000;

    /** An experiment's quake waiting to be over. */
    private static final class Watch {
        final ResourceKey<Level> dimension;
        final ExperimentHouses.QuakeRecord record;
        /** Each house's time terms read just before the quake was set off, by name in lower case. */
        final Map<String, DynamicRisk.Reading> before;
        long quietSince = -1;

        Watch(ResourceKey<Level> dimension, ExperimentHouses.QuakeRecord record, Map<String, DynamicRisk.Reading> before) {
            this.dimension = dimension;
            this.record = record;
            this.before = before == null ? Map.of() : before;
        }
    }

    private static final List<Watch> WATCHES = new ArrayList<>();
    /** Levels whose houses are being held, and since when everything there has been quiet (-1 while it is not). */
    private static final Map<ResourceKey<Level>, long[]> HOLDING = new LinkedHashMap<>();
    /** Rows that could not be written (a file open in a spreadsheet), by file, in order: tried again with the next row. */
    private static final Map<Path, List<String>> UNWRITTEN = new LinkedHashMap<>();
    /** Files whose header is not the experiment file's ({@link ExperimentCsv}): the time series' ({@link SeriesCsv}). */
    private static final Map<Path, String> HEADERS = new LinkedHashMap<>();

    /** Where a row went: its file, and whether it was written (or is kept to be tried again). */
    public record Written(Path file, boolean ok) {}

    /** Whether experiment mode is on: the server config's {@code experimentMode}, or an experiment's run going on. */
    public static boolean mode() {
        return GeyserConfig.EXPERIMENT_MODE.get() || ExperimentRun.running();
    }

    /** The chunks of every named house in a level, to be gone through by the shaking wherever the players are. */
    public static LongSet houseChunks(ServerLevel level) {
        ExperimentHouses h = ExperimentHouses.peek(level);
        return h == null ? LongSets.EMPTY_SET : h.chunks();
    }

    /**
     * A quake is starting in a level: an experiment's ({@code fixed}), or in experiment mode any. The named houses are
     * loaded now and held until it is over. Server thread.
     */
    public static void quakeStarted(ServerLevel level, boolean fixed) {
        if (!fixed && !mode()) return;
        ExperimentHouses h = ExperimentHouses.peek(level);
        if (h == null || h.all().isEmpty()) return;
        HOLDING.put(level.dimension(), new long[]{-1});
        hold(level, h, true);
    }

    /** Renews the houses' tickets; {@code load} loads any chunk of theirs not loaded yet, there and then. */
    private static void hold(ServerLevel level, ExperimentHouses h, boolean load) {
        for (long c : h.chunks()) {
            ChunkPos cp = new ChunkPos(c);
            level.getChunkSource().addRegionTicket(TICKET, cp, TICKET_DISTANCE, cp);
            // A house's chunk was there when it was marked: this reads it back from the disk, it makes nothing new.
            if (load && level.getChunkSource().getChunkNow(cp.x, cp.z) == null) level.getChunk(cp.x, cp.z, ChunkStatus.FULL, true);
        }
    }

    /**
     * An experiment's quake has been set off: its rows are written when it is over. {@code before} holds each house's
     * time terms read just before it was set off ({@link #timeBefore}), for the row's "before" columns.
     */
    static void watch(ServerLevel level, ExperimentHouses.QuakeRecord record, Map<String, DynamicRisk.Reading> before) {
        WATCHES.add(new Watch(level.dimension(), record, before));
        ExperimentSeries.quakeSetOff(level, record);
    }

    /**
     * Every house's time terms now ({@link DynamicRisk}), by name in lower case: read just before an experiment's quake
     * moves the fault clocks and goes into the quake history, so the row can set the time terms before the quake beside
     * those after. A walk through the kept quakes and the nearest stretch for each house; nothing is loaded.
     */
    static Map<String, DynamicRisk.Reading> timeBefore(ServerLevel level) {
        ExperimentHouses houses = ExperimentHouses.peek(level);
        if (houses == null) return Map.of();
        Map<String, DynamicRisk.Reading> out = new LinkedHashMap<>();
        for (ExperimentHouses.House h : houses.all()) {
            out.put(h.name.toLowerCase(java.util.Locale.ROOT), DynamicRisk.read(level, h.centreX(), h.centreZ()));
        }
        return out;
    }

    /**
     * The experiment quake in this level still waited for (its rows not yet written), or null: while there is one a
     * new experiment quake is refused.
     */
    public static ExperimentHouses.QuakeRecord pending(ServerLevel level) {
        for (Watch w : WATCHES) if (w.dimension.equals(level.dimension())) return w.record;
        return null;
    }

    /** Whether anything a quake set going is still going: the rupture, the shaking, walls, liquefied ground, slides. */
    static boolean busy() {
        return Earthquake.moving() || ShakingDamage.busy() || Collapse.busy() || Liquefaction.busy() || Landslides.busy();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        if (WATCHES.isEmpty() && HOLDING.isEmpty()) return;
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) return;
        boolean busy = busy();
        for (Iterator<Watch> it = WATCHES.iterator(); it.hasNext(); ) {
            Watch w = it.next();
            ServerLevel level = server.getLevel(w.dimension);
            if (level == null) {
                it.remove();
                continue;
            }
            long now = level.getGameTime();
            if (now < w.record.startAt() + 100) continue;
            if (busy) {
                w.quietSince = -1;
                if (now - w.record.startAt() < LONGEST) continue;
            } else if (w.quietSince < 0) {
                w.quietSince = now;
                continue;
            } else if (now - w.quietSince < QUIET_TICKS) {
                continue;
            }
            it.remove();
            finish(level, w.record, w.before, busy);
        }
        for (Iterator<Map.Entry<ResourceKey<Level>, long[]>> it = HOLDING.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<ResourceKey<Level>, long[]> e = it.next();
            ServerLevel level = server.getLevel(e.getKey());
            ExperimentHouses h = level == null ? null : ExperimentHouses.peek(level);
            if (h == null) {
                it.remove();
                continue;
            }
            boolean watched = false;
            for (Watch w : WATCHES) watched |= w.dimension.equals(e.getKey());
            long now = level.getGameTime();
            // A time series still running keeps them held too: its rows read the houses as they stand.
            if (busy || watched || ExperimentSeries.running(e.getKey())) {
                e.getValue()[0] = -1;
            } else if (e.getValue()[0] < 0) {
                e.getValue()[0] = now;
            } else if (now - e.getValue()[0] >= QUIET_TICKS) {
                // Let go: the tickets run out by themselves.
                it.remove();
                continue;
            }
            if (server.getTickCount() % 100 == 0) hold(level, h, false);
        }
    }

    /**
     * The quake is over: a row for every house in its reach, with its risk read again as it stands now beside the one
     * read at its snapshot (the "after" columns), and the time terms read just before the quake ({@code before}).
     */
    private static void finish(ServerLevel level, ExperimentHouses.QuakeRecord q, Map<String, DynamicRisk.Reading> before,
                               boolean timedOut) {
        // An automatic run's quake: its rows go to the run's file (ExperimentRun), not the quake's own.
        if (ExperimentRun.quakeOver(level, q, before, timedOut)) return;
        ExperimentHouses houses = ExperimentHouses.peek(level);
        if (houses == null) return;
        List<QuakePlanner.TracePoint> felt = q.felt();
        double reach = ShakingDamage.reach(q.magnitude());
        Path file = quakeFile(level, q);
        int rows = 0, failed = 0;
        long t0 = System.nanoTime();
        for (ExperimentHouses.House h : houses.all()) {
            if (RuptureLine.distance(felt, h.centreX(), h.centreZ()) > reach) continue;
            Map<String, Object> row = row(level, h, q, "auto", before.get(h.name.toLowerCase(java.util.Locale.ROOT)));
            if (append(file, ExperimentCsv.line(row))) rows++;
            else failed++;
        }
        GeysersMod.LOGGER.info("Experiment quake {}: rows and after readings took {} ms", q.id(),
                String.format(java.util.Locale.ROOT, "%.1f", (System.nanoTime() - t0) / 1.0e6));
        Component line = rows == 0 && failed == 0
                ? Component.translatable("command.fts_geology.experiment.none_in_reach", (int) Math.round(reach))
                : Component.translatable("command.fts_geology.experiment.rows", rows, file.toString());
        if (timedOut) GeysersMod.LOGGER.warn("Experiment quake {}: still busy after {} ticks; rows written all the same", q.id(), LONGEST);
        GeysersMod.LOGGER.info("Experiment quake {} over: {} house rows in {}{}", q.id(), rows, file,
                failed == 0 ? "" : ", " + failed + " kept to be written later");
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            if (!p.hasPermissions(2)) continue;
            if (rows > 0 || failed == 0) p.sendSystemMessage(line.copy().withStyle(ChatFormatting.GOLD));
            if (failed > 0) p.sendSystemMessage(locked(file, failed));
        }
    }

    /** The chat line for rows that could not be written to a file. */
    public static Component locked(Path file, int rows) {
        return Component.translatable("command.fts_geology.experiment.locked", rows, file.toString())
                .withStyle(ChatFormatting.RED);
    }

    // === The files ===========================================================

    /** The folder the experiment files go to. */
    public static Path folder() {
        return FMLPaths.CONFIGDIR.get().resolve("fts_geology").resolve("experiments");
    }

    /** The world's name as it goes into a file name, and the dimension's where it is not the overworld. */
    static String worldPart(ServerLevel level) {
        String world = level.getServer().getWorldData().getLevelName().replaceAll("[^A-Za-z0-9_-]+", "_");
        String dim = level.dimension().equals(Level.OVERWORLD) ? "" : "-" + level.dimension().location().getPath();
        return world + dim;
    }

    /** The name of a new experiment quake's file: {@code <world>-q<quake>-<yyyyMMdd-HHmmss>.csv}. */
    static String quakeFileName(ServerLevel level, long quakeId) {
        return ExperimentCsv.quakeFileName(worldPart(level), quakeId, LocalDateTime.now());
    }

    /** A quake's own file; for a quake recorded before quakes had files, the level's compare file. */
    private static Path quakeFile(ServerLevel level, ExperimentHouses.QuakeRecord q) {
        if (q != null && q.file() != null && !q.file().isEmpty()) return folder().resolve(q.file());
        return folder().resolve(ExperimentCsv.compareFileName(worldPart(level), LocalDateTime.now()));
    }

    /**
     * Where a {@code /geology built compare} row goes: the file of the level's last experiment quake, where there has
     * been one, or else the level's compare file for the day.
     */
    public static Path compareFile(ServerLevel level) {
        ExperimentHouses houses = ExperimentHouses.peek(level);
        return quakeFile(level, houses == null ? null : houses.last());
    }

    /**
     * Compares a house with its snapshot and writes its row to {@code file}, with the quake {@code q} (null for none
     * known): what {@code /geology built compare} and the end of an experiment's quake both do. Server thread.
     */
    public static Written write(ServerLevel level, ExperimentHouses.House h, ExperimentHouses.QuakeRecord q, String kind,
                                Path file) {
        Map<String, Object> row = row(level, h, q, kind, null);
        return new Written(file, append(file, ExperimentCsv.line(row)));
    }

    /**
     * A house's row: its record, the quake's, the comparison when its box is loaded, and the risk read again as the
     * house stands now ({@link #after}). {@code before}: its time terms just before the quake, null where not known.
     */
    static Map<String, Object> row(ServerLevel level, ExperimentHouses.House h, ExperimentHouses.QuakeRecord q, String kind,
                                   DynamicRisk.Reading before) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("time", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).substring(0, 19));
        r.put("game_time", level.getGameTime());
        r.put("world", level.getServer().getWorldData().getLevelName());
        r.put("seed", level.getSeed());
        r.put("blocks_to_km", DepthScale.metresPerBlockHorizontal() / 1000.0);
        r.put("row_kind", kind);
        r.put("house", h.name);
        r.put("x", h.centreX());
        r.put("y", h.minY);
        r.put("z", h.centreZ());
        r.put("size", h.sizeX() + "x" + h.sizeY() + "x" + h.sizeZ());
        r.put("snapshot_game_time", h.snapshotAt());
        ExperimentHouses.Profile p = h.profile();
        if (p != null) {
            r.put("material_class", p.material());
            r.put("material_share", p.materialShare());
            r.put("height", p.height());
            r.put("footing_depth", p.footing());
            r.put("isolator_share", p.isolatorShare());
            r.put("ground_type", p.ground());
            if (p.groundY() != Integer.MIN_VALUE) r.put("ground_y", p.groundY());
            r.put("site_response", p.siteResponse());
            // The lie of the land: the house's ground over the ground round it, and what that adds to the shaking.
            if (!Double.isNaN(p.relief())) {
                r.put("local_relief", p.relief());
                r.put("topo_amp", SiteResponse.topographyMercalli(p.relief()));
            }
            r.put("dist_plate_boundary", p.plateDistance());
            // The risk score, from what was read at the snapshot, before the quake (RiskReader).
            com.jeladastudios.ftsgeology.quake.risk.RiskScore.Inputs in = RiskReader.inputs(p);
            com.jeladastudios.ftsgeology.quake.risk.RiskScore.Result s = in == null ? null : RiskReader.score(in);
            // The volcano named: the strongest of those that reach the house, or the nearest where none does.
            RiskReader.Volcano named = s != null ? RiskReader.named(p.volcanoes(), s)
                    : p.volcanoes().isEmpty() ? RiskReader.Volcano.NONE : p.volcanoes().get(0);
            r.put("dist_volcano", named.distance());
            r.put("volcano_reach", named.reach());
            r.put("volcano_kind", named.kind());
            r.put("volcano_power", named.power());
            if (s != null) {
                r.put("volcano_count", s.volcanoCount());
                r.put("volcano_mode", GeyserConfig.RISK_VOLCANO_MODE.get().name());
                r.put("soil_class", p.soilClass());
                r.put("soil_s", in.soil());
                r.put("durability_d", in.durability());
                r.put("isolated", in.isolator() ? 1 : 0);
                r.put("F", s.f());
                r.put("V", s.v());
                r.put("L", s.l());
                r.put("M", s.m());
                r.put("T", s.t());
                r.put("I", s.i());
                r.put("H", s.h());
                r.put("height_scale", GeyserConfig.RISK_HEIGHT_SCALE.get());
                r.put("G", s.g());
                r.put("topography_scale", GeyserConfig.RISK_TOPOGRAPHY_SCALE.get());
                r.put("a", s.a());
                r.put("b", s.b());
                r.put("c", s.c());
                r.put("risk_score", s.score());
            }
        }
        if (q != null) {
            List<QuakePlanner.TracePoint> felt = q.felt();
            QuakePlanner.TracePoint a = felt.get(0), b = felt.get(felt.size() - 1);
            r.put("quake", q.id());
            r.put("fault_type", q.fault());
            r.put("mw", q.magnitude());
            r.put("depth_km", q.depthKm());
            r.put("epicentre_x", q.x());
            r.put("epicentre_z", q.z());
            r.put("strike_deg", q.strike());
            r.put("strike_source", q.strikeSource());
            r.put("rupture_x1", a.x());
            r.put("rupture_z1", a.z());
            r.put("rupture_x2", b.x());
            r.put("rupture_z2", b.z());
            r.put("rupture_length", q.feltLength());
            int cx = h.centreX(), cz = h.centreZ();
            r.put("dist_rupture", RuptureLine.distance(felt, cx, cz));
            // The ground actually broken, the scarp to be seen and measured from: no longer than the line above.
            r.put("broken_length", q.brokenLength());
            r.put("dist_broken", RuptureLine.distance(q.broken(), cx, cz));
            // The shaking the ground there had, as the mod reckons it for a wall: the law by distance, the ground, the
            // lie of the land, the way the rupture ran and the near-fault pulse. A footing or an isolator is the house's,
            // not the ground's.
            double[] far = new double[1];
            QuakePlanner.TracePoint at = FeltShaking.nearest(felt, cx, cz, far);
            double intensity = FeltShaking.intensity(q.magnitude(), far[0], q.depthKm() * 1000.0)
                    + (p == null ? 0.0 : p.siteResponse())
                    + (p == null ? 0.0 : SiteResponse.topographyMercalli(p.relief()) / ShakingMeasures.MMI_PER_INTENSITY)
                    + SiteResponse.directivity(new net.minecraft.core.BlockPos(q.x(), 0, q.z()), at, felt)
                    + ShakingDamage.nearFault(q.magnitude(), far[0]);
            double mmi = ShakingMeasures.mercalli(intensity);
            r.put("local_mmi", mmi);
            r.put("pga_g", ShakingMeasures.pgaG(mmi));
        }
        boolean loaded = ExperimentHouses.loaded(level, h);
        r.put("loaded", loaded ? 1 : 0);
        if (loaded && h.snapshotAt() >= 0) {
            HouseCounts.Counts c = ExperimentHouses.compare(level, h);
            r.put("blocks", c.blocks());
            r.put("gone", c.gone());
            r.put("moved", c.moved());
            r.put("fallen", c.fallen());
            r.put("sunk_blocks", c.sunk());
            r.put("sunk_columns", c.sunkColumns());
            r.put("damage_share", c.damageShare());
        }
        // The time terms at the house's middle, now (DynamicRisk): the last five columns.
        DynamicRisk.Reading t = DynamicRisk.read(level, h.centreX(), h.centreZ());
        r.put("minutes_since_quake", t.minutesSince());
        r.put("aftershock_rate", t.aftershockRate());
        r.put("clock_fill", t.clockFill());
        r.put("clock_prob", t.clockChance());
        r.put("stress_advance", t.stressDays());
        after(level, h, r, loaded, t, before);
        return r;
    }

    /**
     * The "after" columns, at the end of the row: the risk read again from the house as it stands now (its blocks after
     * the damage, the ground under it, its footing, the volcanoes round it), set beside the score read at its snapshot
     * before the quake; and the time terms before the quake beside those now, with the score they make where the config
     * weights them. The house is read only where its chunks are loaded, as they are held at the end of an experiment's
     * quake: one look through its box, the same a {@code /geology risk <house>} takes.
     */
    private static void after(ServerLevel level, ExperimentHouses.House h, Map<String, Object> r, boolean loaded,
                              DynamicRisk.Reading now, DynamicRisk.Reading before) {
        Object scoreBefore = r.get("risk_score");
        double sb = scoreBefore instanceof Double d ? d : Double.NaN;
        r.put("aftershock_share", now.aftershockShare());
        if (before != null) {
            r.put("clock_fill_before", before.clockFill());
            r.put("clock_prob_before", before.clockChance());
            r.put("aftershock_share_before", before.aftershockShare());
            if (!Double.isNaN(sb)) r.put("risk_dynamic_before", DynamicRisk.score(sb, before));
        }
        if (!loaded || h.profile() == null) return;
        ExperimentHouses.Profile p = ExperimentHouses.measure(level, h);
        com.jeladastudios.ftsgeology.quake.risk.RiskScore.Inputs in = RiskReader.inputs(p);
        if (in == null) return;
        com.jeladastudios.ftsgeology.quake.risk.RiskScore.Result s = RiskReader.score(in);
        r.put("risk_after", s.score());
        if (!Double.isNaN(sb)) r.put("risk_change", s.score() - sb);
        r.put("F_after", s.f());
        r.put("V_after", s.v());
        r.put("L_after", s.l());
        r.put("M_after", s.m());
        r.put("T_after", s.t());
        r.put("I_after", s.i());
        r.put("H_after", s.h());
        r.put("G_after", s.g());
        r.put("soil_class_after", p.soilClass());
        r.put("soil_s_after", in.soil());
        r.put("material_class_after", p.material());
        r.put("durability_d_after", in.durability());
        r.put("footing_depth_after", p.footing());
        r.put("isolator_share_after", p.isolatorShare());
        r.put("height_after", p.height());
        r.put("risk_dynamic_after", DynamicRisk.score(s.score(), now));
    }

    /**
     * Adds a line to a file, its header first if the file is new; the rows kept from earlier failures are tried first,
     * each file's in order. False where this line could not be written now: it is kept to be tried again.
     */
    private static boolean append(Path file, String line) {
        flushUnwritten();
        List<String> waiting = UNWRITTEN.get(file);
        if (waiting != null) {
            // That file is still locked: this line waits behind the ones before it, so the rows stay in order.
            waiting.add(line);
            return false;
        }
        if (writeLines(file, List.of(line))) return true;
        UNWRITTEN.computeIfAbsent(file, k -> new ArrayList<>()).add(line);
        return false;
    }

    /**
     * Adds a line to a file whose header is {@code header} (a file of another kind than the experiment file, the time
     * series'), kept and tried again as {@link #append} does where it cannot be written now.
     */
    static boolean appendTo(Path file, String header, String line) {
        HEADERS.put(file, header);
        return append(file, line);
    }

    /** Tries the kept rows again, file by file; those written are dropped from the list. */
    private static void flushUnwritten() {
        for (Iterator<Map.Entry<Path, List<String>>> it = UNWRITTEN.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Path, List<String>> e = it.next();
            if (!writeLines(e.getKey(), e.getValue())) continue;
            GeysersMod.LOGGER.info("Wrote {} kept experiment rows to {}", e.getValue().size(), e.getKey());
            it.remove();
        }
    }

    /** Writes lines to the end of a file, the header first if it is new. False where the file could not be written. */
    private static boolean writeLines(Path file, List<String> lines) {
        try {
            Files.createDirectories(file.getParent());
            boolean fresh = !Files.exists(file);
            StringBuilder text = new StringBuilder();
            if (fresh) text.append(HEADERS.getOrDefault(file, ExperimentCsv.header())).append('\n');
            for (String l : lines) text.append(l).append('\n');
            Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return true;
        } catch (IOException e) {
            GeysersMod.LOGGER.warn("Could not write the experiment file {} (open in a spreadsheet?): {}", file, e.toString());
            return false;
        }
    }

    /** The levels whose houses are held now, for the status line. */
    public static Set<ResourceKey<Level>> holding() {
        return new HashSet<>(HOLDING.keySet());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WATCHES.clear();
        HOLDING.clear();
        flushUnwritten();
        for (Map.Entry<Path, List<String>> e : UNWRITTEN.entrySet()) {
            GeysersMod.LOGGER.warn("{} experiment rows could not be written to {} and are lost", e.getValue().size(), e.getKey());
        }
        UNWRITTEN.clear();
        HEADERS.clear();
    }
}
