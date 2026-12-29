package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /geology experiment findsite <plan> [radius] [here]}: looks for a place where every site of a plan's layout is
 * flat and dry enough for {@code run} ({@link ExperimentRun}), by moving the whole layout (the epicentre and every
 * house with it) round the plan's epicentre or the command's place, on a grid of whole chunks out to the radius,
 * nearest first, each place with the houses on the plan's side of the line and on the other. The search in the
 * generator's ground stops at the first {@link #ENOUGH} places where every site would be taken, or at the radius; those
 * places are then checked block by block in the loaded ground, as {@code run} checks them, one at a time, and the first
 * to pass ends it. It tells the places checked and the best others with their numbers, a line to teleport there and
 * one to write the plan's copy with that epicentre and side ({@code findsite save}).
 *
 * <p>The first search reads the ground cheaply and loads nothing: each site's tops come from the world's generator (the
 * ground as it is generated, before the small cuts, gullies and features a chunk gets, trees, buildings and anything
 * changed since), at a few columns round its middle, first nine, then forty-nine where every site of a shift passed the
 * nine. In the relief world that ground misses gullies and steps of a few to some thirty blocks, so most places it
 * finds fail a site or two block by block. It is read off the server's thread, one batch at a time on the game's own
 * background workers (no thread of its own); the server's thread only hands out the batches and gathers the scores. The
 * check after it asks for the sites' chunks with a ticket, as {@code run} does (some 150 chunks a place, made on the
 * game's workers), and reads them once all are in. Scoring: {@link SiteSearch}.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ExperimentSiteFinder {

    private ExperimentSiteFinder() {}

    /** The default radius of the search, blocks, and the largest allowed. */
    public static final int DEFAULT_RADIUS = 2000, MOST_RADIUS = 10_000;
    /**
     * How many places with every site taken end the search, and are then checked block by block in the loaded ground
     * (the first to pass ends it); how many places are told.
     */
    static final int ENOUGH = 10, TOLD = 5;
    /** The longest one place's chunks are waited for before it is passed over, seconds. */
    private static final int CHECK_WAIT_SECONDS = 90;
    /** The chunks round each site kept loaded while a place is checked: its own and the ring round it. */
    private static final TicketType<ChunkPos> TICKET = TicketType.create("fts_geology_findsite",
            java.util.Comparator.comparingLong(ChunkPos::toLong), 200);
    /** The longest a search may take before it tells what it has, seconds. */
    static final int MOST_SECONDS = 600;
    /** What a batch of shifts should take on a worker, nanoseconds: the batch size follows it. */
    private static final long BATCH_NANOS = 100_000_000L;
    /** The columns read round a site's middle, first and then in full: every three blocks out to its reach. */
    private static final int[] FIRST = {-ExperimentRun.SITE_REACH, 0, ExperimentRun.SITE_REACH};
    private static final int[] FULL = {-9, -6, -3, 0, 3, 6, 9};
    /** The most columns kept read before the store is emptied. */
    private static final int MOST_KEPT = 400_000;

    /**
     * A place found: its score, the epicentre there, the ground's top there for a teleport, the bearing and side used,
     * and how many of its sites the check in the loaded ground refused (-1 where it was not checked, -2 where its
     * chunks did not come in time).
     */
    public record Found(SiteSearch.Score score, int x, int z, int y, double strike, int side, int refused) {

        Found checked(int refused) {
            return new Found(score, x, z, y, strike, side, refused);
        }
    }

    private static final class Job {
        final ServerLevel level;
        final CommandSourceStack source;
        final ExperimentRun.PlanFile file;
        final int baseX, baseZ, radius, step;
        final List<int[]> shifts;
        final List<Found> best = new ArrayList<>();
        /** The places with every site taken, best first, to check in the loaded ground. */
        final List<Found> fulls = new ArrayList<>();
        boolean coarseDone;
        double coarseSeconds;
        long coarseMaxTick;
        int check;
        List<ExperimentPlan.Site> checkSites;
        long checkStart;
        int checkTick;
        Found verified;
        final Long2IntOpenHashMap tops = new Long2IntOpenHashMap();
        final long startNanos = System.nanoTime();
        final int startTick;
        int next, tried, full, batch = 4, columns, ticks;
        long maxTick, maxWork;
        CompletableFuture<List<Found>> pending;
        boolean stop, timeUp;

        Job(ServerLevel level, CommandSourceStack source, ExperimentRun.PlanFile file, int baseX, int baseZ, int radius) {
            this.level = level;
            this.source = source;
            this.file = file;
            this.baseX = baseX;
            this.baseZ = baseZ;
            this.radius = radius;
            this.step = SiteSearch.step(radius);
            this.shifts = SiteSearch.shifts(radius, step);
            this.startTick = level.getServer().getTickCount();
            tops.defaultReturnValue(Integer.MIN_VALUE);
        }
    }

    /** The search running now, and the last one finished (for {@code findsite save}). */
    private static Job JOB, LAST;
    /** How many searches have finished since the server started: a caller waiting on one tells its end by it. */
    private static int FINISHED;

    /**
     * How the last search ended, for {@link ExperimentAuto}: the count of searches finished, whether it was stopped or
     * ran out of time, whether a place passed the check block by block (then it is told first, rank 1), and the best
     * place's accepted sites of all.
     */
    public record Outcome(int serial, String plan, boolean stopped, boolean timeUp, boolean passed, int accepted, int sites) {}

    /** Whether a search is running now. */
    public static boolean running() {
        return JOB != null;
    }

    /** How many searches have finished since the server started. */
    public static int finished() {
        return FINISHED;
    }

    /** How the last search ended, or null where none has finished. */
    public static Outcome outcome() {
        Job job = LAST;
        if (job == null) return null;
        int accepted = 0, sites = job.file.plan().houses();
        if (!job.best.isEmpty()) {
            accepted = job.best.get(0).score().accepted();
            sites = job.best.get(0).score().sites();
        }
        return new Outcome(FINISHED, job.file.plan().name(), job.stop, job.timeUp, job.verified != null
                && !job.best.isEmpty() && job.best.get(0) == job.verified, accepted, sites);
    }

    /** Starts a search; the chat line to answer with (a failure where it did not start). */
    public static Component start(CommandSourceStack source, String name, int radius, boolean here) {
        if (JOB != null) {
            return Component.translatable("command.fts_geology.findsite.busy", JOB.file.plan().name()).withStyle(ChatFormatting.RED);
        }
        ExperimentRun.PlanFile file = ExperimentRun.readPlan(name);
        if (file.plan() == null) {
            return Component.translatable(file.refused().key(), file.refused().args()).withStyle(ChatFormatting.RED);
        }
        ServerLevel level = source.getLevel();
        int bx = here ? (int) Math.floor(source.getPosition().x) : file.plan().epicentreX();
        int bz = here ? (int) Math.floor(source.getPosition().z) : file.plan().epicentreZ();
        Job job = new Job(level, source, file, bx, bz, radius);
        JOB = job;
        return Component.translatable("command.fts_geology.findsite.started", name, String.valueOf(file.plan().houses()),
                String.valueOf(job.shifts.size()), String.valueOf(radius), String.valueOf(bx), String.valueOf(bz),
                String.valueOf(job.step)).withStyle(ChatFormatting.GOLD);
    }

    /** Asks the search running to stop and tell what it has; whether one ran. */
    public static boolean stop() {
        Job job = JOB;
        if (job == null) return false;
        job.stop = true;
        return true;
    }

    /**
     * Writes a copy of the last search's plan with the epicentre of the place told {@code rank}: a fault line moves with
     * it. The chat line to answer with.
     */
    public static Component save(int rank) {
        Job job = LAST;
        if (job == null || job.best.isEmpty()) return Component.translatable("command.fts_geology.findsite.nothing").withStyle(ChatFormatting.RED);
        if (rank < 1 || rank > job.best.size()) {
            return Component.translatable("command.fts_geology.findsite.no_rank", String.valueOf(rank), String.valueOf(job.best.size()))
                    .withStyle(ChatFormatting.RED);
        }
        Found f = job.best.get(rank - 1);
        ExperimentPlan.Plan plan = job.file.plan();
        String name = ExperimentPlan.siteName(plan.name(), rank);
        Path out = ExperimentRun.plansFolder().resolve(name + ".json");
        try {
            Files.writeString(out, SiteSearch.moved(job.file.json(), f.x() - plan.epicentreX(), f.z() - plan.epicentreZ(), f.x(), f.z(),
                    f.side() == plan.side() ? 0 : f.side()),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return Component.translatable("command.fts_geology.findsite.save_failed", out.toString(), e.toString()).withStyle(ChatFormatting.RED);
        }
        return Component.translatable("command.fts_geology.findsite.saved", out.toString(), String.valueOf(f.x()), String.valueOf(f.z()))
                .withStyle(ChatFormatting.GOLD)
                .append(" ")
                .append(button("command.fts_geology.findsite.run_button", "/geology experiment run " + name));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        Job job = JOB;
        if (job == null) return;
        MinecraftServer server = event.getServer();
        int tick = server.getTickCount();
        if (tick > job.startTick + 1) {
            job.maxTick = Math.max(job.maxTick, server.tickTimes[Math.floorMod(tick - 1, server.tickTimes.length)]);
            job.ticks++;
        }
        long t0 = System.nanoTime();
        try {
            work(job);
        } catch (Exception e) {
            GeysersMod.LOGGER.warn("Experiment site search failed", e);
            job.source.sendFailure(Component.translatable("command.fts_geology.findsite.failed", e.toString()));
            JOB = null;
        }
        job.maxWork = Math.max(job.maxWork, System.nanoTime() - t0);
    }

    private static void work(Job job) {
        if (job.pending != null) {
            if (!job.pending.isDone()) return;
            List<Found> got = job.pending.join();
            job.pending = null;
            job.tried += got.size() / 2;
            for (Found f : got) {
                keep(job.best, f, TOLD);
                if (f.score().allTaken()) {
                    job.full++;
                    keep(job.fulls, f, ENOUGH);
                }
            }
        }
        boolean timeUp = System.nanoTime() - job.startNanos > MOST_SECONDS * 1_000_000_000L;
        if (!job.coarseDone && (job.stop || timeUp || job.full >= ENOUGH || job.next >= job.shifts.size())) {
            job.coarseDone = true;
            job.coarseSeconds = (System.nanoTime() - job.startNanos) / 1e9;
            job.coarseMaxTick = job.maxTick;
        }
        if (job.coarseDone) {
            if (job.stop || timeUp || job.verified != null || job.check >= job.fulls.size()) {
                finish(job, timeUp);
            } else {
                check(job);
            }
            return;
        }
        int from = job.next, to = Math.min(job.shifts.size(), from + job.batch);
        job.next = to;
        List<int[]> part = new ArrayList<>(job.shifts.subList(from, to));
        ChunkGenerator generator = job.level.getChunkSource().getGenerator();
        RandomState random = job.level.getChunkSource().randomState();
        job.pending = CompletableFuture.supplyAsync(() -> batch(job, part, generator, random), Util.backgroundExecutor());
    }

    /** Reads and scores a batch of shifts. On a background worker; only one batch of a search runs at a time. */
    private static List<Found> batch(Job job, List<int[]> part, ChunkGenerator generator, RandomState random) {
        long t0 = System.nanoTime();
        if (job.tops.size() > MOST_KEPT) job.tops.clear();
        ExperimentPlan.Plan plan = job.file.plan();
        List<Found> out = new ArrayList<>();
        for (int[] s : part) {
            int ex = job.baseX + s[0], ez = job.baseZ + s[1];
            double strike = ExperimentRun.strike(job.level, plan.strike(), ex, ez);
            int y = (top(job, generator, random, ex, ez) >> 1) + 1;
            // The plan's side of the line, then the other.
            for (int side : new int[]{plan.side(), -plan.side()}) {
                List<ExperimentPlan.Site> sites = ExperimentPlan.layout(plan.at(ex, ez, side), strike);
                List<SiteSearch.Patch> patches = new ArrayList<>();
                boolean allPass = true;
                for (ExperimentPlan.Site site : sites) {
                    SiteSearch.Patch p = patch(job, generator, random, site.x(), site.z(), FIRST);
                    patches.add(p);
                    allPass &= SiteSearch.refusal(p, ExperimentRun.MOST_WALL, plan.maxSpread()) == SiteSearch.OK;
                }
                if (allPass) {
                    patches.clear();
                    for (ExperimentPlan.Site site : sites) patches.add(patch(job, generator, random, site.x(), site.z(), FULL));
                }
                SiteSearch.Score score = SiteSearch.score(ex - plan.epicentreX(), ez - plan.epicentreZ(), patches,
                        ExperimentRun.MOST_WALL, plan.maxSpread());
                out.add(new Found(score, ex, ez, y, strike, side, -1));
            }
        }
        long took = System.nanoTime() - t0;
        // The next batch sized to take about BATCH_NANOS.
        job.batch = (int) Math.max(1, Math.min(256, part.size() * BATCH_NANOS / Math.max(1, took)));
        return out;
    }

    /** A site's patch from its columns at the given offsets round its middle. */
    private static SiteSearch.Patch patch(Job job, ChunkGenerator generator, RandomState random, int cx, int cz, int[] at) {
        int n = at.length, middle = 0;
        int[] tops = new int[n * n];
        boolean[] wet = new boolean[n * n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int k = i * n + j;
                int v = top(job, generator, random, cx + at[i], cz + at[j]);
                tops[k] = v >> 1;
                wet[k] = (v & 1) != 0;
                if (at[i] == 0 && at[j] == 0) middle = k;
            }
        }
        return SiteSearch.patch(tops, wet, middle);
    }

    /**
     * The generator's top of the ground at a column, shifted up one bit, the low bit set where water stands over it.
     */
    private static int top(Job job, ChunkGenerator generator, RandomState random, int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        int v = job.tops.get(key);
        if (v != Integer.MIN_VALUE) return v;
        int ground = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, job.level, random) - 1;
        int surface = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, job.level, random) - 1;
        v = (ground << 1) | (surface > ground ? 1 : 0);
        job.tops.put(key, v);
        job.columns++;
        return v;
    }

    private static void keep(List<Found> best, Found f, int most) {
        int i = 0;
        while (i < best.size() && SiteSearch.BEST.compare(best.get(i).score(), f.score()) <= 0) i++;
        if (i >= most) return;
        best.add(i, f);
        while (best.size() > most) best.remove(best.size() - 1);
    }

    /**
     * Checks the next place with every site taken in the loaded ground, as {@code run} does: its sites' chunks are
     * asked for with a ticket (the game makes them on its workers) and, once all are in, every site is checked block by
     * block. The first place to pass ends the search.
     */
    private static void check(Job job) {
        Found f = job.fulls.get(job.check);
        ServerLevel level = job.level;
        ExperimentPlan.Plan plan = job.file.plan();
        int tick = level.getServer().getTickCount();
        if (job.checkSites == null) {
            job.checkSites = ExperimentPlan.layout(plan.at(f.x(), f.z(), f.side()), f.strike());
            job.checkStart = System.nanoTime();
            job.checkTick = tick - 100;
        }
        if (tick - job.checkTick >= 100) {
            job.checkTick = tick;
            for (ExperimentPlan.Site site : job.checkSites) {
                ChunkPos c = new ChunkPos(site.x() >> 4, site.z() >> 4);
                level.getChunkSource().addRegionTicket(TICKET, c, 1, c);
            }
        }
        int refused = 0;
        boolean in = true;
        for (ExperimentPlan.Site site : job.checkSites) {
            int cx = site.x() >> 4, cz = site.z() >> 4;
            for (int dx = -1; dx <= 1 && in; dx++) {
                for (int dz = -1; dz <= 1 && in; dz++) in = level.getChunkSource().getChunkNow(cx + dx, cz + dz) != null;
            }
        }
        if (!in) {
            if (System.nanoTime() - job.checkStart < CHECK_WAIT_SECONDS * 1_000_000_000L) return;
            refused = -2;
        } else {
            for (ExperimentPlan.Site site : job.checkSites) {
                int gy = ExperimentRun.groundY(level, site.x(), site.z());
                if (gy == Integer.MIN_VALUE
                        || ExperimentRun.site(level, site.spec().name(), site.x(), site.z(), gy, plan.maxSpread()) != null) {
                    refused++;
                }
            }
        }
        for (ExperimentPlan.Site site : job.checkSites) {
            ChunkPos c = new ChunkPos(site.x() >> 4, site.z() >> 4);
            level.getChunkSource().removeRegionTicket(TICKET, c, 1, c);
        }
        Found done = f.checked(refused);
        job.fulls.set(job.check, done);
        if (refused == 0) job.verified = done;
        job.check++;
        job.checkSites = null;
    }

    private static void finish(Job job, boolean timeUp) {
        JOB = null;
        LAST = job;
        job.timeUp = timeUp;
        FINISHED++;
        double seconds = (System.nanoTime() - job.startNanos) / 1e9;
        CommandSourceStack src = job.source;
        String head = timeUp ? "command.fts_geology.findsite.time_up" : job.stop ? "command.fts_geology.findsite.stopped"
                : "command.fts_geology.findsite.done";
        Component summary = Component.translatable(head, job.file.plan().name(), String.valueOf(job.tried),
                String.valueOf(job.shifts.size()), String.valueOf(job.full), dec(seconds, 1), String.valueOf(job.columns),
                dec(job.maxTick / 1e6, 1), dec(job.maxWork / 1e6, 2)).withStyle(ChatFormatting.GOLD);
        src.sendSuccess(() -> summary, false);
        GeysersMod.LOGGER.info("{}", summary.getString());
        if (job.check > 0) {
            int fewest = Integer.MAX_VALUE;
            for (int i = 0; i < job.check; i++) {
                int r = job.fulls.get(i).refused();
                if (r >= 0) fewest = Math.min(fewest, r);
            }
            String fw = fewest == Integer.MAX_VALUE ? "-" : String.valueOf(fewest);
            Component c = job.verified != null
                    ? Component.translatable("command.fts_geology.findsite.checked_ok", String.valueOf(job.check),
                            dec(job.coarseSeconds, 1), dec(job.coarseMaxTick / 1e6, 1)).withStyle(ChatFormatting.GREEN)
                    : Component.translatable("command.fts_geology.findsite.checked_none", String.valueOf(job.check), fw,
                            dec(job.coarseSeconds, 1), dec(job.coarseMaxTick / 1e6, 1)).withStyle(ChatFormatting.RED);
            src.sendSuccess(() -> c, false);
            GeysersMod.LOGGER.info("{}", c.getString());
            // The places checked go first, the one that passed at the top, in the order they were checked.
            List<Found> told = new ArrayList<>();
            if (job.verified != null) told.add(job.verified);
            for (int i = 0; i < job.check && told.size() < TOLD; i++) {
                if (job.fulls.get(i) != job.verified) told.add(job.fulls.get(i));
            }
            for (Found f : job.best) {
                if (told.size() >= TOLD) break;
                boolean dup = false;
                for (Found t : told) dup |= t.x() == f.x() && t.z() == f.z() && t.side() == f.side();
                if (!dup) told.add(f);
            }
            job.best.clear();
            job.best.addAll(told);
        }
        if (job.best.isEmpty()) return;
        if (!job.best.get(0).score().allTaken()) {
            src.sendSuccess(() -> Component.translatable("command.fts_geology.findsite.none_full").withStyle(ChatFormatting.RED), false);
        }
        for (int i = 0; i < job.best.size(); i++) {
            Found f = job.best.get(i);
            SiteSearch.Score s = f.score();
            int rank = i + 1;
            final MutableComponent line = Component.translatable("command.fts_geology.findsite.line", String.valueOf(rank),
                    String.valueOf(f.x()), String.valueOf(f.z()), String.valueOf(s.dx()), String.valueOf(s.dz()),
                    dec(s.distance(), 0), String.valueOf(s.accepted()), String.valueOf(s.sites()), String.valueOf(s.water()),
                    String.valueOf(s.walls()), String.valueOf(s.slopes()), String.valueOf(s.worstWall()),
                    String.valueOf(s.worstSpread()), dec(f.strike(), 0), String.valueOf(f.side()))
                    .withStyle(f.refused() == 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
            if (f.refused() != -1) {
                line.append(Component.translatable(f.refused() == 0 ? "command.fts_geology.findsite.line_ok"
                        : f.refused() == -2 ? "command.fts_geology.findsite.line_unloaded"
                        : "command.fts_geology.findsite.line_refused", String.valueOf(f.refused())));
            }
            line.append(" ")
                    .append(button("command.fts_geology.findsite.tp_button", "/tp @s " + f.x() + " " + f.y() + " " + f.z()))
                    .append(" ")
                    .append(button("command.fts_geology.findsite.save_button", "/geology experiment findsite save " + rank));
            src.sendSuccess(() -> line, false);
            GeysersMod.LOGGER.info("{}", line.getString());
        }
    }

    private static MutableComponent button(String key, String command) {
        return Component.translatable(key).withStyle(st -> st.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(command))));
    }

    private static String dec(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        Job job = JOB;
        if (job != null) job.stop = true;
        JOB = null;
        LAST = null;
    }
}
