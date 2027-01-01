// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A volcano being built a slice at a time.
 *
 * <h2>Why not just build it</h2>
 * A large shield covers thousands of columns and writes tens of thousands of blocks. Done inside one
 * tick that is a visible stall, and doing it from a chunk-load event was what used to hang world
 * creation. But building a <em>smaller</em> volcano to stay cheap is the wrong trade: these are meant
 * to be the landmarks of the world.
 *
 * <p>So the builder produces an ordered list of steps instead - the site clearance, one step per ring
 * of the edifice, one per row of the apron, the summit, the plumbing, the vents - and they are drained
 * from the server tick against a wall-clock budget, exactly the way earthquake deformation is. The
 * mountain takes a few seconds to appear and the tick rate never notices. Steps run in order on the
 * server thread, so they can safely share state through the closure they are built from.</p>
 */
public final class VolcanoJob {

    /** One unit of building work. Kept small enough that a single step is never a stall by itself. */
    @FunctionalInterface
    public interface Step {
        void run(ServerLevel level);
    }

    private final ResourceKey<Level> dimension;
    private final Deque<Step> steps = new ArrayDeque<>();
    private final String label;
    private int done;
    /** Wall time spent running this job's steps, and its slowest single step. */
    private long nanos, slowest;
    private int slowestIndex;
    /** The ground the job writes on, kept loaded while it runs: its middle and how far out it reaches, or none. */
    private int areaX, areaZ, areaReach = -1;
    /** The level the ticket holding that ground is on, once taken, and the tick it was taken at. */
    private ServerLevel held;
    private long heldId;
    private int heldSince;
    /** The tick the ticket was last taken again, and the tick a started job first found its ground gone (-1: not gone). */
    private int heldRenewed, unloadedSince = -1;
    /** Run when the job is dropped unfinished, so whoever queued it may ask for it again; none, nothing. */
    private Runnable dropped;

    public VolcanoJob(ServerLevel level, String label) {
        this.dimension = level.dimension();
        this.label = label;
    }

    public void add(Step step) {
        steps.add(step);
    }

    /** The job's own dice, from its site (util.SiteDice), each step rolling from its place in the job; none, the level's. */
    private long dice;
    private boolean seeded;

    public VolcanoJob dice(long seed) {
        this.dice = seed;
        this.seeded = true;
        return this;
    }

    /**
     * The ground the steps write on. A step builds only where the ground is loaded: a column of a chunk that has gone
     * reads as no ground, and the step passes over it. A small volcano placed as a player flew past was built after its
     * chunks had gone -- its cone, its apron and the clearing of its trees passed over -- while the summit's steps, which
     * set their blocks straight, loaded what they wrote on: a crater and its lava lake on a thread of basalt twenty
     * blocks over the forest. With its ground named, a job holds it loaded until it is done, and waits for it.
     */
    public VolcanoJob area(int x, int z, int reach) {
        this.areaX = x;
        this.areaZ = z;
        this.areaReach = Math.max(0, reach);
        return this;
    }

    /**
     * What to do if the job is dropped after it has started, before it is done (its ground gone for good): a large summit
     * clears its place in VolcanoBuilder's list of summits being finished, so its marker asks for it again soon rather
     * than waiting out the retry time for a job that is no longer in the queue.
     */
    public VolcanoJob onDropped(Runnable r) {
        this.dropped = r;
        return this;
    }

    // === The queue ==========================================================

    private static final List<VolcanoJob> QUEUE = new ArrayList<>();

    /** Never let more than this many volcanoes wait at once; a backlog helps nobody. */
    private static final int MAX_QUEUED = 4;
    /** How long a job waits for its ground to load before it is given up; the ticket drops itself a little after. */
    private static final int WAIT_TICKS = 2400;
    private static final TicketType<Long> TICKET = TicketType.create("fts_geology_volcano", Long::compareTo, WAIT_TICKS + 600);
    /**
     * Ticks between takings of the same ticket again while the job holds it. The ticket drops itself WAIT_TICKS + 600
     * after it was last taken; a large summit that took longer than that (a slow server, many queued jobs ahead of it)
     * lost its ground half way, and having started it never expired: it held a place in the queue for ever. Taking
     * the same ticket again (same id) only sets its time anew, as CalderaAftermath's background work does.
     */
    private static final int RENEW_TICKS = 200;
    private static long nextTicket;

    /** Hands a finished plan to the tick loop. Refused if the queue is already backed up. */
    public static boolean enqueue(VolcanoJob job) {
        if (job.steps.isEmpty()) return false;
        if (QUEUE.size() >= MAX_QUEUED) {
            GeysersMod.LOGGER.debug("Volcano skipped ({} already building): {}", QUEUE.size(), job.label);
            return false;
        }
        QUEUE.add(job);
        GeysersMod.LOGGER.debug("Volcano queued: {} ({} steps)", job.label, job.steps.size());
        return true;
    }

    /** Drops everything still waiting; used when a server stops or a command cancels. */
    public static int clear() {
        int n = QUEUE.size();
        for (VolcanoJob job : QUEUE) job.release();
        QUEUE.clear();
        return n;
    }

    public static boolean busy() {
        return !QUEUE.isEmpty();
    }

    /** Whether the ground the job writes on is all loaded; asked first, it takes the ticket that loads it. */
    private boolean ready(ServerLevel level) {
        if (areaReach < 0) return true;
        if (held == null) {
            held = level;
            heldId = nextTicket++;
            heldSince = level.getServer().getTickCount();
            heldRenewed = heldSince;
            level.getChunkSource().addRegionTicket(TICKET, new ChunkPos(areaX >> 4, areaZ >> 4), ticketRadius(), heldId);
        }
        return VolcanoBuilder.loaded(level, areaX, areaZ, areaReach);
    }

    /** Takes the held ticket again (same id, so the same ticket with its time set anew) once RENEW_TICKS have passed. */
    private void renew(int now) {
        if (held == null || now - heldRenewed < RENEW_TICKS) return;
        heldRenewed = now;
        held.getChunkSource().addRegionTicket(TICKET, new ChunkPos(areaX >> 4, areaZ >> 4), ticketRadius(), heldId);
    }

    /**
     * Whether a job that has started has found its ground gone for longer than WAIT_TICKS: dropped then, as one that
     * never started is. With the ticket renewed the ground comes back unless something else is wrong (the level
     * unloading, a chunk that will not load), and a job waiting for ever only blocks the others.
     */
    private boolean lost(int now, boolean ready) {
        if (done == 0 || ready) {
            unloadedSince = -1;
            return false;
        }
        if (unloadedSince < 0) unloadedSince = now;
        return now - unloadedSince > WAIT_TICKS;
    }

    /** Lets the ground go and tells whoever queued the job that it is gone unfinished. */
    private void drop() {
        release();
        if (dropped != null) {
            try {
                dropped.run();
            } catch (Exception e) {
                GeysersMod.LOGGER.warn("Volcano drop hook failed ({}): {}", label, e.toString());
            }
        }
    }

    /** Chunks the ticket loads round the middle, enough for the whole reach and the blocks beside it. */
    private int ticketRadius() {
        return (areaReach >> 4) + 1;
    }

    /** Whether the job has waited for its ground longer than it is worth, never having started. */
    private boolean expired(ServerLevel level) {
        return held != null && done == 0 && level.getServer().getTickCount() - heldSince > WAIT_TICKS;
    }

    private void release() {
        if (held == null) return;
        held.getChunkSource().removeRegionTicket(TICKET, new ChunkPos(areaX >> 4, areaZ >> 4), ticketRadius(), heldId);
        held = null;
    }

    /**
     * Runs queued volcano steps until the budget runs out. The budget is a hard wall-clock deadline
     * rather than a step count, so a single unexpectedly heavy step can slow the build down but can
     * never lock the tick up. A job whose ground is still loading lets the next one run.
     */
    public static void drain(MinecraftServer server, long budgetNanos) {
        if (QUEUE.isEmpty() || server == null) return;
        long deadline = System.nanoTime() + budgetNanos;
        int now = server.getTickCount();
        // Every held ticket kept alive, those of jobs further down the queue too: they wait their turn on loaded ground.
        for (VolcanoJob j : QUEUE) j.renew(now);

        while (!QUEUE.isEmpty() && System.nanoTime() < deadline) {
            VolcanoJob job = null;
            ServerLevel level = null;
            for (int i = 0; i < QUEUE.size(); ) {
                VolcanoJob j = QUEUE.get(i);
                ServerLevel l = server.getLevel(j.dimension);
                if (l == null || j.expired(l)) {
                    if (l != null) GeysersMod.LOGGER.warn("Volcano given up, its ground never loaded: {}", j.label);
                    // As before: its marker tries again after the retry time, not at once on ground that will not load.
                    j.release();
                    QUEUE.remove(i);
                    continue;
                }
                boolean ready = j.ready(l);
                if (j.lost(now, ready)) {
                    GeysersMod.LOGGER.warn("Volcano given up after {} of its steps, its ground gone: {}", j.done, j.label);
                    j.drop();
                    QUEUE.remove(i);
                    continue;
                }
                if (ready) {
                    job = j;
                    level = l;
                    break;
                }
                i++;
            }
            if (job == null) return;

            while (!job.steps.isEmpty() && System.nanoTime() < deadline) {
                Step s = job.steps.poll();
                long started = System.nanoTime();
                net.minecraft.util.RandomSource before = job.seeded ? com.jeladastudios.ftsgeology.util.SiteDice.hold(
                        net.minecraft.util.RandomSource.create(com.jeladastudios.ftsgeology.util.SeedHash.mix(job.dice + job.done))) : null;
                try {
                    s.run(level);
                } catch (Exception e) {
                    GeysersMod.LOGGER.warn("Volcano step failed ({}): {}", job.label, e.toString());
                } finally {
                    if (job.seeded) com.jeladastudios.ftsgeology.util.SiteDice.release(before);
                }
                long took = System.nanoTime() - started;
                job.nanos += took;
                if (took > job.slowest) {
                    job.slowest = took;
                    job.slowestIndex = job.done;
                }
                job.done++;
            }
            if (job.steps.isEmpty()) {
                // Logged with its cost, so a slow build can be traced to the step that made it slow.
                com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano finished: {} ({} steps, {} ms, slowest step #{} {} ms)",
                        job.label, job.done, String.format(java.util.Locale.ROOT, "%.1f", job.nanos / 1e6),
                        job.slowestIndex, String.format(java.util.Locale.ROOT, "%.1f", job.slowest / 1e6));
                // The ground it wrote on is drawn again in Distant Horizons' far view, and held until it has been:
                // a volcano raised after its chunks were made was not there from far off.
                if (job.areaReach >= 0 && job.held != null) {
                    VolcanoJob finished = job;
                    com.jeladastudios.ftsgeology.compat.dh.DhRefreshQueue.add(level, job.areaX, job.areaZ, job.areaReach,
                            finished::release);
                } else {
                    job.release();
                }
                QUEUE.remove(job);
            }
        }
    }
}
