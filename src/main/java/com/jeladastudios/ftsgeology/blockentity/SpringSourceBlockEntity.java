// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.blockentity;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.eruption.VentPathfinder;
import com.jeladastudios.ftsgeology.quake.QuakeQuiet;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.HotSpringShape;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.List;
import java.util.Set;

/**
 * The mineral water line under a hot spring, and the spring it grows.
 *
 * <p>The line is the spring: it sits below anything a quake reaches and holds where water comes up
 * and what it carries. The pool above it is disposable; when one is destroyed the line grows
 * another.</p>
 *
 * <p>A spring grows in stages over in-game days, from one wet block to a wide basin with microbial
 * colour bands. It may remove its own deposit but never native ground, so it can widen past its old
 * rim without ever lowering the land under it.</p>
 */
public class SpringSourceBlockEntity extends BlockEntity {

    /** How often the source looks at itself, in ticks. Slow: this is geology, not machinery. */
    private static final int CHECK_INTERVAL = 40;

    /** Give up climbing after this many attempts that gain no height. */
    private static final int STALL_LIMIT = 20;

    /** Highest the conduit may climb above the ground it was built under. */
    private static final int CEILING_ALLOWANCE = 3;

    /** The last stage. 0 is a bare vent; 3 is a finished spring with its colour bands. */
    public static final int FINAL_STAGE = HotSpringShape.MAX_STAGE;

    /** Ticks in a Minecraft day. */
    private static final long DAY = 24000L;

    /** Shortest gap between two rebuilds of the same pool, in ticks. */
    private static final int REBUILD_COOLDOWN = 600;

    /** Rebuilds in a row before the spring stops trying and says why, once. */
    private static final int REBUILD_LIMIT = 8;

    /** The most one earthquake may move a spring's datum, so no run of quakes can sink it. */
    private static final int MAX_DATUM_SHIFT = 10;
    /** The same for a ring that moved as one block (round 267). */
    private static final int QUAKE_DATUM_SHIFT = 24;
    /** How long after a pool found no ground it tries again, ticks, and how many times for one quake. */
    private static final long QUAKE_RETRY = 6000L;
    private static final int QUAKE_RETRIES = 2;
    // --- state -------------------------------------------------------------

    /** The vent: where water issues. The warm bed sits one under it. */
    private int outletX;
    private int outletY = Integer.MIN_VALUE;
    private int outletZ;

    /** Top of the conduit so far. Climbs from the source towards daylight. */
    private int mouthY = Integer.MIN_VALUE;

    /** The oldest this spring may get. A spring in a terrace chain stops at stage 3 so pools do not overlap. */
    private int maxStage = FINAL_STAGE;

    /** 0 = a bare vent, up to {@link #FINAL_STAGE}. */
    private int stage;

    /** Game time the current stage started, so the next one knows when it is due. */
    private long stageSince;

    /** Consecutive climb attempts that gained no height. */
    private int stalled;

    /** Set when the outlet came out at the waterline, where no pool can be held. */
    private boolean dormant;
    /** What the players were last told of that. Not saved. */
    private boolean coldTold;

    /** The pool this spring last built, packed by column: what {@link HotSpringShape#health} measures. */
    private long[] poolCells = new long[0];

    /** Set once the conduit has reached daylight. A surfaced spring never re-opens its own vent. */
    private boolean surfaced;

    /** Rebuilds since the last time the pool was found intact, and when the last one happened. */
    private int rebuilds;
    private long lastRebuild = Long.MIN_VALUE;

    /** The last released quake this spring re-sited for, so the datum is re-measured once per quake. */
    private long resitedFor = Long.MIN_VALUE;
    /**
     * A pool a quake left no ground for tries again this long after (round 267), when the slopes round it have shed: the
     * game time of that try (0 for none), the quake it is for, how many it has had for it, and what it had answered
     * before it, put back so the quake is answered again.
     */
    private long retryAt, retryQuake, retryResite = Long.MIN_VALUE;
    private int retries;

    /**
     * The original ground level at the outlet, measured once and kept. Pools are sited from this, not
     * from the ground as it is now, which after a few stages is the spring's own excavation.
     */
    private int datumY = Integer.MIN_VALUE;

    /**
     * The ground the ring outside the pool gave when its stage was built (SPRING_FORM), and that stage: what a quake's
     * re-siting sets the ring as it is then against. The datum is read on the first stage's narrower ring, so on a slope
     * it and a later stage's ring stand blocks apart, and set against it a pool that had not moved was sunk.
     */
    private int ringY = Integer.MIN_VALUE;
    private int ringStage;

    /** Wall rock the conduit came up through; decides what the water precipitates. */
    private int carbonate;
    private int volcanic;

    public SpringSourceBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SPRING_SOURCE.get(), pos, state);
    }

    // === Public API =========================================================

    /** Called by the generator so a fresh line knows how old a spring it is allowed to grow. */
    public void setMaxStage(int s) {
        // A giant's line (GIANT_POOLS) is capped past the stages a spring grows through.
        this.maxStage = Math.max(1, Math.min(com.jeladastudios.ftsgeology.worldgen.HotSpringShape.GIANT_STAGE, s));
        setChanged();
    }


    /** Runs the spring up to a given age at once, stage by stage, exactly as slow growth does. */
    public boolean growTo(ServerLevel level, int target) {
        if (outletY == Integer.MIN_VALUE) return false;
        int reached = 0;
        for (int s = 1; s <= Math.max(1, Math.min(maxStage, target)); s++) {
            // Takes the canopy at each stage, since each stage is wider than the last.
            if (!applyStage(level, s, true)) break;
            reached = s;
        }
        if (reached == 0) return false;
        stage = reached;
        stageSince = level.getGameTime();
        // Water stands in daylight. Generation never goes through openVent, so the flag is set here.
        surfaced = true;
        setChanged();
        return true;
    }

    /** Where this line's vent is, or null if it has not reached the surface yet. */
    public BlockPos vent() {
        return outletY == Integer.MIN_VALUE ? null : new BlockPos(outletX, outletY, outletZ);
    }

    /** The columns of the pool this spring last built, packed as {@link HotSpringShape#pack} packs them. */
    public long[] poolCells() {
        return poolCells.clone();
    }

    /** The water line of that pool, or {@link Integer#MIN_VALUE} before one is built. */
    public int waterLine() {
        return HotSpringShape.waterY(datumY, Math.max(1, stage));
    }

    /**
     * Tells {@link com.jeladastudios.ftsgeology.heating.SpringHeat} this spring is flowing, for a heat exchanger set in
     * its pool's floor (round 277): its outlet, water line, pool radius and age. Nothing while it is dormant, drawn dry
     * by a well or a drought (its last known state: renewal switched off keeps it), boiled off by an eruption, or before
     * its vent has reached daylight; the record then goes stale and the exchanger cold.
     */
    private void noteHeat(ServerLevel level) {
        if (dormant || dry || !surfaced || outletY == Integer.MIN_VALUE) return;
        if (com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level, siteX(), siteZ())) return;
        int waterY = datumY != Integer.MIN_VALUE ? waterLine() : outletY;
        com.jeladastudios.ftsgeology.heating.SpringHeat.spring(level, worldPosition, outletX, outletZ, waterY,
                HotSpringShape.radiusFor(Math.max(1, stage)), stage, maxStage);
    }

    /** How old a spring this is, 0 before it reaches daylight. */
    public int stage() {
        return stage;
    }

    /**
     * Whether its water lays travertine (calcite) rather than silica sinter: the carbonate rock its conduit came up
     * through against the volcanic ({@link #deposit}). For the live panel.
     */
    public boolean laysTravertine() {
        return carbonate >= volcanic;
    }

    /** The carbonate and the volcanic wall blocks its conduit was seen to pass, {@link #laysTravertine}'s count. */
    public int carbonateSeen() {
        return carbonate;
    }

    public int volcanicSeen() {
        return volcanic;
    }

    /** Whether it has gone dormant: its outlet at the waterline, or the ground boiled off under it. */
    public boolean isDormant() {
        return dormant;
    }

    /** The oldest this spring may get ({@link #setMaxStage}): lower for a terrace chain or a pool on a slope. */
    public int maxStage() {
        return maxStage;
    }

    /** Records the vent the generator has just opened. */
    public void setVent(BlockPos vent) {
        this.outletX = vent.getX();
        this.outletY = vent.getY();
        this.outletZ = vent.getZ();
        this.mouthY = vent.getY();
        setChanged();
    }

    // === Ticking ============================================================

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  SpringSourceBlockEntity be) {
        if (!(level instanceof ServerLevel server) || !com.jeladastudios.ftsgeology.util.Loaded.ringed(server, pos)) return;
        if ((server.getGameTime() + pos.hashCode()) % CHECK_INTERVAL != 0) return;
        // Before anything that may stop the check short: a heat exchanger in the pool's floor goes by this, and a spring
        // still flowing through a quake, with renewal switched off or at the edge of the loaded ground is still warm.
        be.noteHeat(server);
        // A spring gone dormant steams no more, and one come back does: told to the players near it once.
        if (be.dormant != be.coldTold) {
            be.coldTold = be.dormant;
            be.sendPool(server);
        }
        if (!GeyserConfig.SPRING_RENEWAL_ENABLED.get()) return;
        // A spring in the ground an eruption boiled off and let down: dry for good, not refilled at its old level.
        if (com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(server, be.siteX(), be.siteZ())) {
            // Kept with it: when the eruption is no more kept with the world, it does not wake at its old level.
            if (!be.dormant) {
                be.dormant = true;
                be.setChanged();
            }
            return;
        }
        // Never rebuild into ground a quake is still moving.
        if (QuakeQuiet.isQuiet(server, be.siteX(), be.siteZ())) return;
        // Nor while the ground round the pool is still being settled: the zone is let go at its deadline with the quake's
        // own settling still running, and a pool rebuilt meanwhile had its rim shed into the hollow beside it.
        if (be.settlingNear(server)) return;
        // Nor reach past the loaded ground: what a rebuild or a stage's growth reads and writes out there would be loaded
        // by it, on the server thread, and let go again before the next check.
        if (!be.reachLoaded(server)) return;

        // Before the dormancy check: a quake is what makes a dormant spring worth another try, since
        // the ground it failed on has changed.
        if (be.resiteAfterQuake(server)) return;

        if (be.retryAt != 0 && server.getGameTime() >= be.retryAt) {
            be.retryAt = 0;
            // Only for the quake it gave up on, still remembered and still its last answer: after a restart the zone is
            // gone, and a pool woken then was dug out at its level before the quake. The check is given back, so the
            // quake is answered again by resiteAfterQuake on the next one.
            if (be.dormant && be.resitedFor == be.retryQuake && QuakeQuiet.released(server, be.siteX(), be.siteZ()) == be.retryQuake) {
                be.dormant = false;
                be.resitedFor = be.retryResite;
                com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} tries again after its quake ({} of {})",
                        be.siteX(), be.siteZ(), be.retries, QUAKE_RETRIES);
            }
            be.setChanged();
            return;
        }
        if (be.dormant) {
            // Given up, and its pool empty: its colours die as those of a spring drawn dry do.
            if (be.stage > 0 && be.surfaced && be.matsFaded < com.jeladastudios.ftsgeology.worldgen.SpringMats.STEPS
                    && !be.ventOpen(server)) be.tendMats(server, false);
            return;
        }
        if (be.adoptOldSave(server)) return;
        // Before the pool's health is read: a pool drawn dry is not a fouled one to be flushed back in.
        if (be.drawnDry(server)) return;
        be.tendMats(server, true);
        if (be.mendCut(server)) return;

        // A pool somebody has thrown a few blocks into is cleaned out and rebuilt at the age it had
        // reached. Only a pool that is mostly buried counts as a blocked outlet.
        if (be.datumY != Integer.MIN_VALUE && be.stage > 0) {
            HotSpringShape.Health h = be.poolHealth(server);
            if (h == HotSpringShape.Health.FINE) {
                be.rebuilds = 0;                     // intact: the run of rebuilds is over
            } else if (h == HotSpringShape.Health.FOULED) {
                if (be.rebuildBarred(server)) return;
                be.applyStage(server, be.stage);
                be.noteRebuild(server);
                GeysersMod.LOGGER.debug("Spring at {},{} flushed its pool", be.outletX, be.outletZ);
                return;
            }
        }

        if (!be.ventOpen(server)) {
            // The pool is gone. A spring that has reached daylight does not go back to climbing, or it
            // would rebuild from stage 1 over and over; it clears its own outlet instead.
            if (be.surfaced) {
                // Clear the outlet by rebuilding at the same stage. Moving a spring elsewhere is not
                // implemented, so this is what a blocked spring does.
                be.stalled++;
                be.setChanged();
                if (be.rebuildBarred(server)) return;
                if (be.applyStage(server, be.stage)) {
                    be.stalled = 0;
                    be.noteRebuild(server);
                    GeysersMod.LOGGER.debug("Spring at {},{} dug itself out",
                            be.siteX(), be.siteZ());
                } else if (be.stalled >= STALL_LIMIT) {
                    // Its pool will not go back here and nothing is changing: it rests until a quake moves the ground.
                    be.dormant = true;
                    com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} cannot hold a pool here; dormant until the ground moves",
                            be.siteX(), be.siteZ());
                }
                return;
            }

            if (be.stage != 0) {
                be.stage = 0;
                be.stageSince = server.getGameTime();
                be.setChanged();
            }
            // A source that cannot reach daylight stops trying; a quake overhead gives it another go.
            if (be.stalled >= STALL_LIMIT) return;
            be.climb(server, pos);
            return;
        }

        // Its own cap: a spring in a terrace chain would grow into its neighbour past it.
        if (be.stage >= be.maxStage) return;                 // finished; nothing left to do
        if (server.getGameTime() - be.stageSince < be.stageLength()) return;

        // Growth takes the canopy, since the pool widens; a same-stage flush does not.
        if (be.applyStage(server, be.stage + 1, true)) {
            be.stage++;
            be.stageSince = server.getGameTime();
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {} reached stage {}/{} ({} blocks across)",
                    // Its own ceiling, not the global one.
                    be.vent(), be.stage, be.maxStage, HotSpringShape.radiusFor(be.stage) * 2 + 1);
            be.setChanged();
        }
    }

    /**
     * The game time this spring began waiting on settling round it, or {@link Long#MIN_VALUE} while it waits on nothing.
     * The wait is cut off at quakeRepairWaitSeconds from here (round 267): it used to be counted from the newest quake
     * zone let go over the spring, ten minutes, and a corridor settled as one long job held a spring by the epicentre
     * broken for as long. Not kept with the world: after a restart the wait starts again.
     */
    private long waitSince = Long.MIN_VALUE;
    /** The quake the spring had last answered when that wait began: once it answers another, a new wait starts. */
    private long waitAnswered;

    /**
     * Whether landslide or cave settling, or a parked rupture, is still queued over this pool's ground and its bank.
     * Asked before any rebuild: a quake's corridor goes on settling after its zone is let go, and moves the ground round a
     * pool built in that time. Waited on at most quakeRepairWaitSeconds from the first wait. A quake still to be answered
     * also waits for every chunk its rebuild writes to be loaded, for as long as that takes.
     */
    private boolean settlingNear(ServerLevel level) {
        int r = HotSpringShape.radiusFor(Math.max(1, stage)) * 2 + 16;
        int x = siteX(), z = siteZ();
        boolean held = false;
        // A quake still to be answered. Its rebuild reads and writes out to the end of the pool's streak: a chunk there
        // not loaded would be loaded by it, and the settling parked on it would run over the new rim. And a rupture
        // parked on a chunk that came back is written there only on its turn, under the new rim if that came first.
        if (surfaced && stage > 0 && QuakeQuiet.released(level, x, z) > resitedFor) {
            int need = stage >= 3 ? Math.max(r, com.jeladastudios.ftsgeology.worldgen.SpringForm.WRITE_REACH + 2) : r;
            for (int cx = (x - need) >> 4; cx <= (x + need) >> 4; cx++) {
                for (int cz = (z - need) >> 4; cz <= (z + need) >> 4; cz++) {
                    if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx, cz)) return true;
                }
            }
            held = com.jeladastudios.ftsgeology.quake.PendingEdits.pendingNear(level, x, z, need);
        }
        held |= com.jeladastudios.ftsgeology.quake.Weathering.pendingNear(level, x, z, r)
                || com.jeladastudios.ftsgeology.quake.CaveCollapse.pendingNear(level, x, z, r);
        if (!held) {
            waitSince = Long.MIN_VALUE;
            return false;
        }
        long now = level.getGameTime();
        if (waitSince == Long.MIN_VALUE || waitAnswered != resitedFor) {
            waitSince = now;
            waitAnswered = resitedFor;
        }
        long cap = GeyserConfig.QUAKE_REPAIR_WAIT_SECONDS.get() * 20L;
        if (now - waitSince < cap) return true;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} waited {} s on the settling round it; going on",
                x, z, (now - waitSince) / 20);
        return false;
    }

    /**
     * Whether every chunk this spring's next rebuild or stage reads and writes is loaded: the pool and its bank at the
     * stage it may grow to, the canopy a growth clears round it, and from stage 3 the reach of its streak and terraces
     * (SpringForm.WRITE_REACH). A spring by a chunk loader, or at the simulation's edge, reached out to chunks that were
     * not loaded, and the server thread loaded them for it every time it flushed or grew.
     */
    private boolean reachLoaded(ServerLevel level) {
        // The next stage and its canopy only when it is due to grow; a flush or a rebuild is at the stage it has.
        boolean grows = stage < maxStage && level.getGameTime() - stageSince >= stageLength();
        int at = Math.max(1, grows ? stage + 1 : stage);
        int r = HotSpringShape.radiusFor(at) * 2 + 16 + (grows ? CANOPY_MARGIN : 0);
        int need = at >= 3 ? Math.max(r, com.jeladastudios.ftsgeology.worldgen.SpringForm.WRITE_REACH + 2) : r;
        int x = siteX(), z = siteZ();
        for (int cx = (x - need) >> 4; cx <= (x + need) >> 4; cx++) {
            for (int cz = (z - need) >> 4; cz <= (z + need) >> 4; cz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx, cz)) return false;
            }
        }
        return true;
    }

    /** How far past the pool's rim a stage's growth clears the canopy, blocks (as clearTrees does). */
    private static final int CANOPY_MARGIN = 12;

    /** Blocks the wells round a spring may draw its water down before its pool goes dry, and under which it comes back. */
    private static final double DRY_AT = 2.0, WET_AT = 1.0;

    /** Its pool drawn dry by the wells round it: see {@link #drawnDry}. */
    private boolean dry;

    /**
     * A spring rises on the water in the ground under it, and a well drawing that water down in a cone round it takes
     * the spring's away: past {@link #DRY_AT} blocks of drawdown at the vent its pool goes dry, and it stays so until the
     * cone has filled back in under {@link #WET_AT}, when the pool comes back as it was. Pamukkale's terraces went dry
     * so, their water taken off to the hotels. Returns true while the spring is dry: nothing else is done with it.
     */
    private boolean drawnDry(ServerLevel level) {
        if (!surfaced || stage <= 0 || datumY == Integer.MIN_VALUE) return false;
        double s = com.jeladastudios.ftsgeology.hydrology.Aquifer.drawdown(level, outletX + 0.5, outletZ + 0.5);
        // A long drought takes its water as a well does: under a tenth of its usual flow it dries, past a third it flows.
        double q = com.jeladastudios.ftsgeology.hydrology.SoilWater.springFlow(level, outletX, outletZ);
        s += Math.max(0.0, 0.6 - q) * 4.0;
        if (!dry && q > 1.2) gush(level, q);
        if (!dry) {
            if (s < DRY_AT) return false;
            drainPool(level);
            dry = true;
            tendMats(level, false);
            setChanged();
            sendPool(level);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} drawn dry: wells or a drought have its water {} blocks down",
                    siteX(), siteZ(), String.format(java.util.Locale.ROOT, "%.1f", s));
            return true;
        }
        if (s >= WET_AT) {
            tendMats(level, false);
            return true;
        }
        dry = false;
        // The same pool, and its own colours come back to it. Where it no longer holds water it is built anew, colours and all.
        if (refillPool(level)) {
            sendPool(level);
            farView(level);
        } else applyStage(level, stage);
        tendMats(level, true);
        setChanged();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} flows again: its water has come back up", siteX(), siteZ());
        return false;
    }

    /** The colours of a spring that has dried, or is growing them back ({@link com.jeladastudios.ftsgeology.worldgen.SpringMats}). */
    private int[] mats = new int[0];
    /** How many of their steps the colours have gone, whether the water is away, and the game time of the last step. */
    private int matsFaded;
    private boolean matsDry;
    private long matsSince;

    /** How far from a pool its own runoff's colours reach, blocks; a giant's fan runs on further. */
    private static final int MAT_REACH = com.jeladastudios.ftsgeology.worldgen.SpringForm.WRITE_REACH, GIANT_MAT_REACH = 98;

    /**
     * Its colours with its water: when the pool dries they fade a step at a time over springMatDays to the bare crust;
     * when it flows again they grow out the same way. Costs
     * nothing while the spring flows with all its colours, and between two steps.
     */
    private void tendMats(ServerLevel level, boolean wet) {
        if (wet && !matsDry && matsFaded == 0) return;
        double days = GeyserConfig.SPRING_MAT_DAYS.get();
        if (datumY == Integer.MIN_VALUE || stage <= 0 || !com.jeladastudios.ftsgeology.worldgen.HotSpringShape.springForm()) return;
        long now = level.getGameTime();
        int x = siteX(), z = siteZ(), w = waterLine();
        if (wet == matsDry) {
            // The water has just gone, or just come back.
            matsDry = !wet;
            matsSince = now;
            if (!wet) findMats(level);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{}: {} blocks of its colours {}", x, z, mats.length,
                    wet ? "watered again" : "left dry");
            farView(level);
            setChanged();
            return;
        }
        int steps = com.jeladastudios.ftsgeology.worldgen.SpringMats.STEPS;
        // Told to keep its colours (0 days).
        if (!wet && (matsFaded >= steps || days <= 0.0)) return;
        long each = Math.max(CHECK_INTERVAL, (long) (days * DAY / steps));
        int gone = com.jeladastudios.ftsgeology.worldgen.SpringMats.steps(now - matsSince, each);
        if (gone <= 0) return;
        // Those in ground that has come in since are found now.
        if (!wet) findMats(level);
        matsFaded = Mth.clamp(matsFaded + (wet ? -gone : gone), 0, steps);
        matsSince = now;
        BlockState crust = (com.jeladastudios.ftsgeology.worldgen.ThermalDeposit.travertine(level, x, z)
                ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
        int changed = com.jeladastudios.ftsgeology.worldgen.SpringMats.apply(level, x, z, w, mats, matsFaded, crust);
        if (wet && matsFaded == 0) mats = new int[0];
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{}: its colours {} steps of {} gone ({} blocks turned)",
                x, z, matsFaded, steps, changed);
        if (changed > 0) farView(level);
        setChanged();
    }

    /** Looks for the mats round it, but for those that stand nearer to another spring's pool. */
    private void findMats(ServerLevel level) {
        int x = siteX(), z = siteZ();
        int reach = stage >= HotSpringShape.GIANT_STAGE ? GIANT_MAT_REACH : MAT_REACH;
        List<com.jeladastudios.ftsgeology.worldgen.SpringMats.Neighbour> others = new java.util.ArrayList<>();
        int far = 2 * reach;
        for (int cx = (x - far) >> 4; cx <= (x + far) >> 4; cx++) {
            for (int cz = (z - far) >> 4; cz <= (z + far) >> 4; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof SpringSourceBlockEntity s && s != this && s.surfaced && s.stage > 0) {
                        others.add(new com.jeladastudios.ftsgeology.worldgen.SpringMats.Neighbour(s.siteX(), s.siteZ(),
                                HotSpringShape.radiusFor(s.stage)));
                    }
                }
            }
        }
        mats = com.jeladastudios.ftsgeology.worldgen.SpringMats.find(level, x, z, waterLine(), HotSpringShape.radiusFor(stage), reach,
                others, mats);
    }

    /**
     * A spring in spate after a wet spell: the water wells up hard through its vent, boiling the pool's face and
     * splashing, with the louder burble of it. Every check while it lasts.
     */
    private void gush(ServerLevel level, double q) {
        double x = outletX + 0.5, y = mouthY + 1.0, z = outletZ + 0.5;
        int n = (int) Math.round((q - 1.0) * 14);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.BUBBLE_COLUMN_UP, x, y - 0.6, z, n, 0.3, 0.2, 0.3, 0.05);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, x, y, z, n * 2, 0.5, 0.05, 0.5, 0.1);
        if (level.random.nextInt(3) == 0) {
            level.playSound(null, x, y, z, com.jeladastudios.ftsgeology.registry.ModSounds.POOL_BOIL.get(),
                    net.minecraft.sounds.SoundSource.BLOCKS, (float) (0.3 + 0.3 * (q - 1.0)), 0.9f);
        }
    }

    /** How long the current stage lasts, in ticks. */
    private long stageLength() {
        double days = switch (stage) {
            case 0, 1 -> GeyserConfig.SPRING_STAGE_ONE_DAYS.get();
            case 2 -> GeyserConfig.SPRING_STAGE_TWO_DAYS.get();
            default -> GeyserConfig.SPRING_STAGE_THREE_DAYS.get();
        };
        return Math.max(20L, (long) (days * DAY));
    }

    /**
     * Is there still water at the vent? Asked of the recorded pool, or of the whole basin before one is
     * recorded; never of a single column, which one frozen block would fool.
     */
    private boolean ventOpen(ServerLevel level) {
        if (outletY == Integer.MIN_VALUE) return false;
        if (datumY == Integer.MIN_VALUE || poolCells.length == 0) return anyWaterInBasin(level);
        return poolHealth(level) != HotSpringShape.Health.BLOCKED;
    }

    /** Is there any water at all in this spring's basin? The coarse fallback test. */
    private boolean anyWaterInBasin(ServerLevel level) {
        int waterY = datumY != Integer.MIN_VALUE ? waterLine() : outletY;
        int radius = HotSpringShape.radiusFor(Math.max(1, stage));
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                BlockPos p = new BlockPos(outletX + dx, waterY, outletZ + dz);
                if (!level.getBlockState(p).getFluidState().isEmpty()) return true;
            }
        }
        return false;
    }

    /**
     * Re-sites the spring on the ground a quake left, once per quake.
     *
     * <p>This re-measures the datum, which is otherwise never done because a spring re-measuring its
     * own basin walks downhill. Guards: only when a quake zone covered this column, once per zone,
     * only after the zone has released, and at most {@link #MAX_DATUM_SHIFT} blocks per quake.</p>
     *
     * @return true if this tick was spent re-siting
     */
    private boolean resiteAfterQuake(ServerLevel level) {
        long quake = QuakeQuiet.released(level, siteX(), siteZ());
        if (quake == 0L) return false;                     // no finished quake over this ground
        if (quake <= resitedFor) return false;             // already answered for this one
        if (quake != retryQuake) {
            retryQuake = quake;
            retries = 0;
            retryResite = resitedFor;
        }

        if (!surfaced || stage <= 0) {                     // never had a pool; let it climb
            resitedFor = quake;
            // A line that gave up surfacing gets another try on the moved ground.
            dormant = false;
            stalled = 0;
            setChanged();
            return false;
        }
        if (datumY == Integer.MIN_VALUE) {
            resitedFor = quake;
            setChanged();
            return false;
        }

        // Read the ground before touching anything: nothing is drained or stamped until a pool can go
        // back in.
        // The datum the ground round it gives now, read outside all the spring has built (its mound, its bank), by the
        // same water rule the pool is built to (HotSpringShape.waterY).
        int ring = HotSpringShape.datumAt(level, siteX(), siteZ(), stage);
        if (ring == Integer.MIN_VALUE) return false;       // cannot read the ground; try again later
        // What the ring is set against: the datum itself before SPRING_FORM; since, the same ring as read when this stage
        // was built, as the datum was read once on a narrower ring and on a slope the two stand blocks apart.
        boolean form = HotSpringShape.springForm();
        int ref = form && ringY != Integer.MIN_VALUE && ringStage == stage ? ringY : datumY;
        int target = datumY + (ring - ref);

        // A quake whose zone covered the spring but moved no ground under it (the ring stands where it stood) and left the
        // pool whole: answered without draining and building it again (round 267).
        if (Math.abs(ring - ref) <= 1 && !dormant && poolHealth(level) == HotSpringShape.Health.FINE) {
            resitedFor = quake;
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{}: the quake left its ground and pool as they were",
                    siteX(), siteZ());
            setChanged();
            return false;
        }

        // The ground moved, so a spring that had given up is worth another try.
        dormant = false;
        rebuilds = 0;
        lastRebuild = Long.MIN_VALUE;
        // Clear the old pool's water first, so the rebuilt spring does not stand in its spill.
        drainPool(level);
        // And what the shaking spilled round it: the new pool joins any still water beside it, and stood open through it.
        takeUpLooseWater(level);
        // resitedFor is stamped only once a pool is back in, below.

        // Has the ground moved? Measured on the ring outside the pool, never on the basin, which is the
        // spring's own excavation.
        if (Math.abs(ring - ref) <= 1) {
            // It has not: rebuild exactly where the spring was.
            if (!applyStage(level, stage)) return recoverPool(level, quake, target, ring);
            resitedFor = quake;
            // The ring it is set against stays as it was: a block the ground moved, let go now, still counts when the
            // next quake moves it another, or a run of quakes a block each would leave the pool standing over the ground.
            farView(level);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} rebuilt after a quake, same level",
                    siteX(), siteZ());
            setChanged();
            return true;
        }

        // It has: follow it, capped per quake so no run of quakes can sink the spring.
        int wanted = target;
        // A ring that moved as one block (the whole of it within a couple of blocks) is followed further: the cap is
        // there against walking a pool on broken ground, and a graben's floor drops more than ten in one quake.
        int[] heights = form ? com.jeladastudios.ftsgeology.worldgen.SpringForm.ringHeights(level, siteX(), siteZ(), stage) : null;
        int shift = heights != null && com.jeladastudios.ftsgeology.worldgen.SpringForm.spread(heights) <= 2
                ? QUAKE_DATUM_SHIFT : MAX_DATUM_SHIFT;
        int capped = Mth.clamp(wanted, datumY - shift, datumY + shift);
        int moved = capped - datumY;
        datumY = capped;
        if (!applyStage(level, stage)) {
            datumY = capped - moved;                        // put the datum back; nothing was built
            return recoverPool(level, quake, target, ring);
        }
        resitedFor = quake;
        if (form) ringAsBuilt(level, ring);
        farView(level);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} re-sited after a quake: ground moved {} blocks",
                siteX(), siteZ(), moved);
        setChanged();
        return true;
    }

    /**
     * For a pool that will not go back where it was because the quake broke the floor under it rather than
     * the ground around it. Its own basin is put back first, then the level the ground was left at is tried;
     * if neither holds a pool the spring gives up for this quake instead of trying again every check.
     *
     * @return true, since the check was spent either way
     */
    private boolean recoverPool(ServerLevel level, long quake, int target, int ring) {
        boolean form = HotSpringShape.springForm();
        resitedFor = quake;
        // A fault through the pool: the ring stands at two levels, and the one its median gave would not hold a pool.
        // The other side's level is tried (round 267).
        if (form && Math.abs(target - datumY) > 1 && trySides(level, ring)) return true;
        // On a volcano's own rock the basin is not cut back in: on a young cone that took half the cone away.
        boolean onRock = com.jeladastudios.ftsgeology.volcano.VolcanoSummit.standsOnVolcanicRock(level, siteX(), siteZ());
        if (!onRock && HotSpringShape.restoreBasin(level, poolCells, waterLine()) && applyStage(level, stage)) {
            farView(level);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} restored its basin after a quake", siteX(), siteZ());
            // Back at its own level: the ring keeps the reading it had there, so a ground that did move is followed next time.
            setChanged();
            return true;
        }
        int old = datumY;
        datumY = target;
        if (datumY != old && applyStage(level, stage)) {
            farView(level);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} followed the ground after a quake: {} blocks",
                    siteX(), siteZ(), datumY - old);
            if (form) ringAsBuilt(level, ring);
            setChanged();
            return true;
        }
        datumY = old;
        dormant = true;
        if (retries < QUAKE_RETRIES) {
            retries++;
            retryAt = level.getGameTime() + QUAKE_RETRY;
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} could not hold a pool after a quake; tries again in {} s",
                    siteX(), siteZ(), QUAKE_RETRY / 20);
        } else {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} could not hold a pool after a quake; dormant until the ground moves again",
                    siteX(), siteZ());
        }
        setChanged();
        return true;
    }

    /** The chunks a pool rebuilt after a quake writes, drawn again in Distant Horizons' far view. */
    private void farView(ServerLevel level) {
        int reach = Math.max(HotSpringShape.radiusFor(Math.max(1, stage)) * 2 + 16,
                HotSpringShape.springForm() ? com.jeladastudios.ftsgeology.worldgen.SpringForm.WRITE_REACH : 0);
        com.jeladastudios.ftsgeology.compat.dh.QuakeFarView.markAround(level, siteX(), siteZ(), reach);
    }

    /**
     * For a ring a fault split in two (SpringForm.splitSides): the pool built at the level of the side its median did not
     * give, then of the other, within the quake's shift cap; true if one held. The datum is put back if none did.
     */
    private boolean trySides(ServerLevel level, int ring) {
        int[] heights = com.jeladastudios.ftsgeology.worldgen.SpringForm.ringHeights(level, siteX(), siteZ(), stage);
        int[] sides = heights == null ? null : com.jeladastudios.ftsgeology.worldgen.SpringForm.splitSides(heights);
        if (sides == null) return false;
        int ref = ringY != Integer.MIN_VALUE && ringStage == stage ? ringY : datumY;
        int old = datumY;
        for (int side : new int[]{sides[0], sides[1]}) {
            if (side == ring) continue;
            datumY = Mth.clamp(old + (side - ref), old - QUAKE_DATUM_SHIFT, old + QUAKE_DATUM_SHIFT);
            if (datumY != old && applyStage(level, stage)) {
                ringAsBuilt(level, side);
                farView(level);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{}: a fault split its ground ({} and {}); built on the side at {}, {} blocks",
                        siteX(), siteZ(), sides[0], sides[1], side, datumY - old);
                setChanged();
                return true;
            }
        }
        datumY = old;
        return false;
    }

    /**
     * The ring a pool just rebuilt at a new level is set against from now on (SPRING_FORM): read again with the pool
     * standing there, as a stage's is when it is built, so its trimmed bank counts the same way next time; the reading
     * before the rebuild where it cannot be read.
     */
    private void ringAsBuilt(ServerLevel level, int before) {
        int after = HotSpringShape.datumAt(level, siteX(), siteZ(), stage);
        ringY = after == Integer.MIN_VALUE ? before : after;
        ringStage = stage;
    }

    /**
     * Takes the water out of the pool this spring last built, and nothing else: only its own columns,
     * and only within {@link #MAX_DATUM_SHIFT} of the old water line, so a neighbouring river or a
     * lower terrace is never drained.
     */
    private void drainPool(ServerLevel level) {
        if (poolCells.length == 0 || datumY == Integer.MIN_VALUE) return;
        // From the bottom up, so a funnel (SPRING_FORM) empties all the way: each cell over one taken up hangs over air.
        int waterY = waterLine();
        int lo = waterY - MAX_DATUM_SHIFT;
        int hi = waterY + MAX_DATUM_SHIFT;
        int cleared = 0;
        for (long c : poolCells) {
            int cx = HotSpringShape.unpackX(c), cz = HotSpringShape.unpackZ(c);
            for (int y = lo; y <= hi; y++) {
                BlockPos p = new BlockPos(cx, y, cz);
                if (level.getBlockState(p).getFluidState().isEmpty()) continue;
                if (!ourWater(level, p)) continue;
                level.setBlock(p, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
                cleared++;
            }
        }
        if (cleared > 0) {
            GeysersMod.LOGGER.debug("Spring at {},{} drained {} cells before rebuilding",
                    siteX(), siteZ(), cleared);
        }
    }

    /**
     * Puts the water back into the pool it was taken out of ({@link #drainPool}), and changes nothing else. A pool built
     * anew reads the ground as it is now, its own old rim and terraces with it, and comes out in another shape, with the
     * rings of the first one round it.
     *
     * @return false, and nothing done, where the pool is not all loaded or would run out: a rim broken since
     */
    private boolean refillPool(ServerLevel level) {
        if (poolCells.length == 0 || datumY == Integer.MIN_VALUE) return false;
        int w = waterLine();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet own = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(poolCells);
        List<BlockPos> fill = new java.util.ArrayList<>();
        for (long c : poolCells) {
            int cx = HotSpringShape.unpackX(c), cz = HotSpringShape.unpackZ(c);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, cx, cz)) return false;
            for (int y = w; ; y--) {
                // No floor within reach: the ground under it has gone.
                if (y < w - MAX_DATUM_SHIFT) return false;
                BlockPos p = new BlockPos(cx, y, cz);
                BlockState s = level.getBlockState(p);
                if (!s.isAir() && s.getFluidState().isEmpty()) break;
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    int nx = cx + d.getStepX(), nz = cz + d.getStepZ();
                    if (own.contains(HotSpringShape.key(nx, nz))) continue;
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, nx, nz)) return false;
                    BlockState side = level.getBlockState(p.relative(d));
                    if (side.canBeReplaced() && side.getFluidState().isEmpty()) return false;
                }
                if (s.isAir()) fill.add(p);
            }
        }
        if (fill.isEmpty()) return false;
        // From the bottom up, so that no water ever stands over air.
        fill.sort(java.util.Comparator.comparingInt(BlockPos::getY));
        for (BlockPos p : fill) level.setBlock(p, Blocks.WATER.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{}: its pool filled again, {} blocks of water", siteX(), siteZ(), fill.size());
        return true;
    }

    /** The most water cells one body may have and still be taken up as a quake's spill. */
    private static final int LOOSE_BODY_MAX = 20_000;

    /**
     * Takes up the water a quake left loose round the pool, before it is rebuilt: the old pool's water the ground carried
     * off its own deposit (into a crack, onto rock), and the thin water Flowing Fluids spread over the apron. A body of
     * still water, 6-connected, within the pool's reach and {@link #MAX_DATUM_SHIFT} of its line, is taken when it has
     * thin water in it or a face open to the air; a body running on past the reach is a lake's or a stream's and stays,
     * as does a closed one (a neighbour's whole pool). Vanilla water only: a river's is never touched.
     */
    private void takeUpLooseWater(ServerLevel level) {
        if (datumY == Integer.MIN_VALUE) return;
        int st = Math.max(1, stage);
        int reach = (int) Math.ceil(HotSpringShape.radiusFor(st) * 1.34)
                + com.jeladastudios.ftsgeology.worldgen.SpringForm.apronReach(st) + 2;
        long reachSq = (long) reach * reach;
        int w = waterLine();
        int lo = w - MAX_DATUM_SHIFT, hi = w + MAX_DATUM_SHIFT;
        int cx0 = siteX(), cz0 = siteZ();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        it.unimi.dsi.fastutil.longs.LongArrayList body = new it.unimi.dsi.fastutil.longs.LongArrayList();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        int taken = 0, bodies = 0;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if ((long) dx * dx + (long) dz * dz > reachSq) continue;
                for (int y = lo; y <= hi; y++) {
                    BlockPos start = new BlockPos(cx0 + dx, y, cz0 + dz);
                    if (seen.contains(start.asLong()) || !level.getBlockState(start).is(Blocks.WATER)) continue;
                    // One body: its cells, whether it runs past the reach, and whether it is loose.
                    body.clear();
                    queue.clear();
                    queue.add(start);
                    seen.add(start.asLong());
                    boolean beyond = false, loose = false;
                    while (!queue.isEmpty()) {
                        BlockPos p = queue.poll();
                        // Walked to its end even when too big, so no part of it is taken as a body of its own later.
                        body.add(p.asLong());
                        if (body.size() > LOOSE_BODY_MAX) beyond = true;
                        BlockState s = level.getBlockState(p);
                        if (!s.getFluidState().isSource()) loose = true;
                        for (Direction d : Direction.values()) {
                            q.setWithOffset(p, d);
                            BlockState n = level.getBlockState(q);
                            if (d != Direction.UP && n.isAir()) loose = true;
                            if (!n.is(Blocks.WATER)) {
                                // Still water of another kind beside it (a river's): a body that is not the spring's alone.
                                if (!n.getFluidState().isEmpty() && n.getFluidState().isSource()) beyond = true;
                                continue;
                            }
                            if (q.getY() < lo || q.getY() > hi) continue;      // a fall on down, or water over the band
                            long ddx = q.getX() - cx0, ddz = q.getZ() - cz0;
                            if (ddx * ddx + ddz * ddz > reachSq) { beyond = true; continue; }
                            if (seen.add(q.asLong())) queue.add(q.immutable());
                        }
                    }
                    if (beyond || !loose) continue;
                    // Top down, so no cell is left standing over one already taken.
                    body.sort((it.unimi.dsi.fastutil.longs.LongComparator) (a, b) -> Integer.compare(BlockPos.getY(b), BlockPos.getY(a)));
                    for (int i = 0; i < body.size(); i++) {
                        level.setBlock(BlockPos.of(body.getLong(i)), Blocks.AIR.defaultBlockState(),
                                com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
                    }
                    taken += body.size();
                    bodies++;
                }
            }
        }
        if (taken > 0) {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} took up {} cells of loose water in {} bodies before rebuilding",
                    cx0, cz0, taken, bodies);
        }
    }

    /** Water on the spring's own deposit, or hanging over air, is the spring's; water on sand or soil is a lake's. */
    private boolean ourWater(ServerLevel level, BlockPos p) {
        BlockState below = level.getBlockState(p.below());
        if (below.isAir()) return true;                     // hanging: the quake left it there
        if (below.is(Blocks.CALCITE) || below.is(ModBlocks.SINTER.get())
                || below.is(ModBlocks.HOT_SPRING.get())) return true;
        // A spring over limestone lines its pool with travertine (SPRING_FORM).
        if (below.is(ModBlocks.TRAVERTINE.get()) && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_FORM)) return true;
        return HotSpringShape.isMatBlock(below);
    }

    /**
     * Rebuilds, once, a spring saved before pool cells were recorded. Without the cell list its health
     * always reads BLOCKED and it could never recover.
     *
     * @return true if this tick was spent on the migration
     */
    private boolean adoptOldSave(ServerLevel level) {
        if (poolCells.length > 0) return false;
        if (!surfaced || stage <= 0 || datumY == Integer.MIN_VALUE) return false;
        if (!applyStage(level, stage)) {
            // Nothing can be built here now; leave it to the blocked-outlet path.
            surfaced = false;
            setChanged();
            return false;
        }
        GeysersMod.LOGGER.debug("Spring at {},{} adopted an older save ({} cells)",
                outletX, outletZ, poolCells.length);
        return true;
    }

    /** The spring's column: the outlet once it has surfaced, the block entity's own column before that. */
    private int siteX() {
        return outletY == Integer.MIN_VALUE ? worldPosition.getX() : outletX;
    }

    private int siteZ() {
        return outletY == Integer.MIN_VALUE ? worldPosition.getZ() : outletZ;
    }

    /** The state of the pool this spring last built. */
    private HotSpringShape.Health poolHealth(ServerLevel level) {
        if (datumY == Integer.MIN_VALUE || poolCells.length == 0) {
            return HotSpringShape.Health.BLOCKED;
        }
        return HotSpringShape.health(level, poolCells, waterLine());
    }

    /**
     * Is this spring rebuilding too often? At most one rebuild per {@link #REBUILD_COOLDOWN}; after
     * {@link #REBUILD_LIMIT} in a row it goes dormant and says so once.
     */
    private boolean rebuildBarred(ServerLevel level) {
        long now = level.getGameTime();
        if (lastRebuild != Long.MIN_VALUE && now - lastRebuild < REBUILD_COOLDOWN) return true;
        if (rebuilds >= REBUILD_LIMIT) {
            if (!dormant) {
                dormant = true;
                setChanged();
                com.jeladastudios.ftsgeology.util.Diagnostics.info(
                        "Spring at {},{} could not hold its pool after {} rebuilds; dormant",
                        outletX, outletZ, rebuilds);
            }
            return true;
        }
        return false;
    }

    private void noteRebuild(ServerLevel level) {
        lastRebuild = level.getGameTime();
        rebuilds++;
        setChanged();
    }

    // === Climbing ===========================================================

    /** One step of the climb: bore towards the real ground, not the canopy, and open the vent on arrival. */
    private void climb(ServerLevel level, BlockPos pos) {
        int probed = StepClear.bareY(level, pos.getX(), pos.getZ());
        int ground = probed != Integer.MIN_VALUE
                ? probed
                : level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ());
        int ceiling = ground + CEILING_ALLOWANCE;
        if (mouthY == Integer.MIN_VALUE) mouthY = pos.getY() + 1;

        // A quake can drop the ground under the mouth; keep the mouth under the new ceiling.
        mouthY = Math.min(mouthY, ceiling);
        int before = mouthY;

        // No pressure is passed, so VentPathfinder will clear natural rubble and refuse anything
        // player-built outright. The build safety is inherited rather than written again.
        BlockPos mouth = VentPathfinder.trace(level, pos, mouthY, ceiling, 0.0, true);
        mouthY = mouth.getY();

        if (mouthY > before) {
            stalled = 0;
            lineConduit(level, pos, before, mouthY);
            setChanged();
        }
        if (mouthY >= ground) {
            openVent(level, pos, ground);
            return;
        }
        if (mouthY <= before) stalled++;
    }

    /**
     * Lines the newly bored section and notes the rock it passed through, which decides the deposit:
     * carbonate rock gives travertine (Pamukkale), volcanic rock gives silica sinter (Yellowstone).
     */
    private void lineConduit(ServerLevel level, BlockPos pos, int fromY, int toY) {
        for (int y = fromY; y <= toY; y++) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos p = new BlockPos(pos.getX(), y, pos.getZ()).relative(d);
                BlockState s = level.getBlockState(p);
                if (s.isAir() || !s.getFluidState().isEmpty()) continue;
                if (s.is(Blocks.BEDROCK) || s.is(Blocks.CALCITE) || s.is(ModBlocks.SINTER.get())) continue;
                if (EruptionHandler.isPlayerPlaced(s)) continue;
                noteRock(s);
                if (level.random.nextInt(3) == 0) continue;      // patchy, not a tiled pipe
                level.setBlock(p, deposit(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    private void noteRock(BlockState s) {
        if (s.is(Blocks.CALCITE) || s.is(Blocks.TUFF) || s.is(Blocks.DRIPSTONE_BLOCK)
                || s.is(Blocks.SANDSTONE) || s.is(Blocks.SMOOTH_SANDSTONE)) {
            carbonate++;
        } else if (s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE)
                || s.is(Blocks.OBSIDIAN) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.GRANITE)
                || s.is(Blocks.DIORITE) || s.is(Blocks.ANDESITE)) {
            volcanic++;
        }
    }

    /** What this spring precipitates, from the rock its water came up through. */
    private BlockState deposit() {
        return carbonate >= volcanic
                ? Blocks.CALCITE.defaultBlockState()
                : ModBlocks.SINTER.get().defaultBlockState();
    }

    /** The conduit has reached daylight: open a single wet block and start the clock. */
    private void openVent(ServerLevel level, BlockPos pos, int ground) {
        // A spring surfacing at the waterline is a submarine spring. They are real, we do not model
        // them, and a basin there would drain into the sea. It sleeps rather than failing forever.
        if (ground - 1 <= level.getSeaLevel() + 1) {
            dormant = true;
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring line at {} surfaced at Y {}, at the waterline; dormant",
                    pos, ground);
            setChanged();
            return;
        }

        BlockPos vent = new BlockPos(pos.getX(), ground, pos.getZ());
        if (EruptionHandler.isPlayerPlaced(level.getBlockState(vent))
                || EruptionHandler.isPlayerPlaced(level.getBlockState(vent.below()))) {
            stalled++;
            setChanged();
            return;
        }

        // Retire any older bed in this column, or the new one sits on it and the buried bed reads dry.
        for (int dy = 1; dy <= 4; dy++) {
            BlockPos p = vent.below(dy);
            if (level.getBlockState(p).is(ModBlocks.HOT_SPRING.get())) {
                level.setBlock(p, deposit(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
            }
        }

        setVent(vent);
        // Water in daylight is a spring at once, a small one. The canopy comes off only here and on
        // growth.
        if (!applyStage(level, 1, true)) {
            // Counted across tries, or a spring that surfaces where no pool fits climbs and fails for ever.
            stalled++;
            if (stalled >= STALL_LIMIT) {
                dormant = true;
                com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring line at {} cannot open a pool at Y {}; dormant until the ground moves",
                        pos, ground);
            }
            setChanged();
            return;
        }
        stalled = 0;
        stage = 1;
        surfaced = true;
        rebuilds = 0;
        stageSince = level.getGameTime();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring line at {} broke surface at Y {}, carrying {}",
                pos, ground, deposit().getBlock().getName().getString());
        setChanged();
    }

    // === Growth =============================================================

    /** Builds the spring at a stage. All shaping lives in {@link HotSpringShape}; this picks the arguments. */
    private boolean applyStage(ServerLevel level, int toStage) {
        return applyStage(level, toStage, false);
    }

    private boolean applyStage(ServerLevel level, int toStage, boolean clearTrees) {
        if (datumY == Integer.MIN_VALUE) {
            datumY = HotSpringShape.datumFor(level, outletX, outletZ);
            if (datumY == Integer.MIN_VALUE) return false;
        }
        // A pool first made now is not cut off along the ground's half steps: those round it lie there by right.
        if (poolCells.length == 0) stepsLooked = true;
        List<BlockPos> pool =
                HotSpringShape.build(level, outletX, outletZ, toStage, datumY, clearTrees);
        if (pool.isEmpty()) return false;
        outletY = pool.get(0).getY();
        // Remembered so health() measures the pool that exists.
        poolCells = HotSpringShape.pack(pool);
        // Colours just painted are whole ones: what it had kept of the old is done with.
        mats = new int[0];
        matsFaded = 0;
        matsDry = false;
        if (level.getChunkSource().chunkMap.getPlayers(new net.minecraft.world.level.ChunkPos(worldPosition), false).size() > 0) sendPool(level);
        com.jeladastudios.ftsgeology.worldgen.SnowBelt.pool(level, pool);
        // The pipe bored back up to the floor this build laid over it (SPRING_PIPES), from this line's own source under
        // the vent.
        if (com.jeladastudios.ftsgeology.worldgen.HotSpringSites.pipes()
                && worldPosition.getX() == outletX && worldPosition.getZ() == outletZ) {
            com.jeladastudios.ftsgeology.worldgen.HotSpringSites.joinConduit(level, worldPosition, outletY);
        }
        // A new stage's ring, read as it was built: outside the pool and all it lays round itself (SPRING_FORM).
        if (ringStage != toStage && HotSpringShape.springForm()) {
            ringY = HotSpringShape.datumAt(level, outletX, outletZ, toStage);
            ringStage = toStage;
        }
        setChanged();
        return true;
    }

    /** Whether this pool has been looked over for half steps it was cut off along ({@link #mendCut}); kept with it. */
    private boolean stepsLooked;

    /** How far over and under its level a cut pool is looked through for the half steps left in it, blocks. */
    private static final int MEND_REACH = 8;

    /** The tick a cut pool was last looked for in: one pool a tick, so a country of springs coming in is spread out. */
    private static long lookedAt = Long.MIN_VALUE;

    /**
     * Mends a pool made before springs took the land's own half steps off their ground (StepClear): it was cut off along
     * them and its rim left in pieces. Looked over once in its life; where such steps still lie inside its rim and apron,
     * it is built again at the stage and the level it stands at, as after a quake. Not where a player has placed anything
     * in the chunks it would write in: then it stays as it is.
     *
     * @return true if the pool was built again, which spends this check
     */
    private boolean mendCut(ServerLevel level) {
        if (stepsLooked || !surfaced || stage <= 0 || datumY == Integer.MIN_VALUE || poolCells.length == 0
                || !HotSpringShape.springForm() || lookedAt == level.getGameTime()) return false;
        lookedAt = level.getGameTime();
        stepsLooked = true;
        setChanged();
        int steps = StepClear.leftovers(level, siteX(), siteZ(), com.jeladastudios.ftsgeology.worldgen.SpringForm.apronEdge(stage),
                datumY - MEND_REACH, datumY + MEND_REACH, false);
        if (steps == 0) return false;
        int reach = com.jeladastudios.ftsgeology.worldgen.SpringForm.footprint(stage);
        for (int cx = siteX() - reach >> 4; cx <= siteX() + reach >> 4; cx++) {
            for (int cz = siteZ() - reach >> 4; cz <= siteZ() + reach >> 4; cz++) {
                if (com.jeladastudios.ftsgeology.quake.PlayerBuilt.anyIn(level, cx, cz)) return false;
            }
        }
        try (com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps back =
                     com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.open(level, true)) {
            StepClear.leftovers(level, siteX(), siteZ(), reach, datumY - MEND_REACH, datumY + MEND_REACH, true);
            if (!applyStage(level, stage)) return false;
        }
        farView(level);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Spring at {},{} stood cut off along {} half steps of the ground; built again",
                siteX(), siteZ(), steps);
        return true;
    }

    // === Persistence ========================================================

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("OutletX", outletX);
        tag.putInt("OutletY", outletY);
        tag.putInt("OutletZ", outletZ);
        tag.putInt("MouthY", mouthY);
        tag.putInt("MaxStage", maxStage);
        tag.putInt("Stage", stage);
        tag.putLong("StageSince", stageSince);
        tag.putInt("Stalled", stalled);
        tag.putBoolean("Dormant", dormant);
        tag.putBoolean("DrawnDry", dry);
        if (matsDry || matsFaded > 0) {
            tag.putIntArray("Mats", mats);
            tag.putInt("MatsFaded", matsFaded);
            tag.putBoolean("MatsDry", matsDry);
            tag.putLong("MatsSince", matsSince);
        }
        tag.putInt("DatumY", datumY);
        if (ringY != Integer.MIN_VALUE) {
            tag.putInt("RingY", ringY);
            tag.putInt("RingStage", ringStage);
        }
        tag.putInt("Carbonate", carbonate);
        tag.putInt("Volcanic", volcanic);
        tag.putLongArray("PoolCells", poolCells);
        tag.putBoolean("Surfaced", surfaced);
        tag.putInt("Rebuilds", rebuilds);
        if (stepsLooked) tag.putBoolean("StepsLooked", true);
        tag.putLong("LastRebuild", lastRebuild);
        tag.putLong("ResitedFor", resitedFor);
        if (retryAt != 0) {
            tag.putLong("RetryAt", retryAt);
            tag.putLong("RetryQuake", retryQuake);
            tag.putLong("RetryResite", retryResite);
            tag.putInt("Retries", retries);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        outletX = tag.getInt("OutletX");
        outletZ = tag.getInt("OutletZ");
        outletY = tag.contains("OutletY") ? tag.getInt("OutletY") : Integer.MIN_VALUE;
        mouthY = tag.contains("MouthY") ? tag.getInt("MouthY") : Integer.MIN_VALUE;
        maxStage = tag.contains("MaxStage")
                ? Math.max(1, Math.min(com.jeladastudios.ftsgeology.worldgen.HotSpringShape.GIANT_STAGE, tag.getInt("MaxStage")))
                : FINAL_STAGE;   // older saves grew without a cap
        stage = tag.getInt("Stage");
        stageSince = tag.getLong("StageSince");
        stalled = tag.getInt("Stalled");
        dormant = tag.getBoolean("Dormant");
        dry = tag.getBoolean("DrawnDry");
        mats = com.jeladastudios.ftsgeology.worldgen.SpringMats.kept(tag.getIntArray("Mats"));
        matsFaded = tag.getInt("MatsFaded");
        matsDry = tag.getBoolean("MatsDry");
        matsSince = tag.getLong("MatsSince");
        datumY = tag.contains("DatumY") ? tag.getInt("DatumY") : Integer.MIN_VALUE;
        ringY = tag.contains("RingY") ? tag.getInt("RingY") : Integer.MIN_VALUE;
        ringStage = tag.getInt("RingStage");
        carbonate = tag.getInt("Carbonate");
        volcanic = tag.getInt("Volcanic");
        poolCells = tag.getLongArray("PoolCells");
        // Older saves: an assigned outlet means the conduit reached daylight, whatever the stage says.
        surfaced = tag.contains("Surfaced")
                ? tag.getBoolean("Surfaced")
                : outletY != Integer.MIN_VALUE;
        rebuilds = tag.getInt("Rebuilds");
        stepsLooked = tag.getBoolean("StepsLooked");
        lastRebuild = tag.contains("LastRebuild") ? tag.getLong("LastRebuild") : Long.MIN_VALUE;
        resitedFor = tag.contains("ResitedFor") ? tag.getLong("ResitedFor") : Long.MIN_VALUE;
        retryAt = tag.getLong("RetryAt");
        retryQuake = tag.getLong("RetryQuake");
        retryResite = tag.contains("RetryResite") ? tag.getLong("RetryResite") : Long.MIN_VALUE;
        retries = tag.getInt("Retries");
    }

    // === The pool's colour on the client ====================================

    /** Whether the pool lies on travertine, read once on the server: the client draws its water milky. */
    private int poolKind = -1;

    /**
     * What the client is told of this spring with its chunk: the pool's columns, its water line and its ground, so the
     * water is drawn in a hot pool's colour (ClientPoolTint). Nothing else of the spring goes to the client.
     */
    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        // Never empty: an empty tag reaches the client as none, and a pool drawn dry kept its colour there.
        if (poolCells.length == 0 || dry || outletY == Integer.MIN_VALUE) {
            tag.putBoolean("NoPool", true);
            return tag;
        }
        if (poolKind < 0 && level instanceof ServerLevel sl) {
            poolKind = com.jeladastudios.ftsgeology.worldgen.ThermalDeposit.travertine(sl, outletX, outletZ) ? 1 : 0;
        }
        tag.putLongArray("PoolCells", poolCells);
        tag.putInt("PoolY", outletY);
        tag.putInt("PoolKind", Math.max(0, poolKind));
        if (dormant) tag.putBoolean("Cold", true);
        return tag;
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    /** On the client: only the pool, never the spring's own state, which is the server's. */
    @Override
    public void handleUpdateTag(CompoundTag tag) {
        if (level == null || !level.isClientSide) return;
        com.jeladastudios.ftsgeology.client.ClientPoolTint.put(worldPosition.asLong(), tag.getLongArray("PoolCells"),
                tag.getInt("PoolKind"), tag.getInt("PoolY"));
        com.jeladastudios.ftsgeology.client.ClientPoolTint.warm(worldPosition.asLong(), !tag.getBoolean("Cold"));
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net,
                             net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket packet) {
        CompoundTag tag = packet.getTag();
        if (tag != null) handleUpdateTag(tag);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && level.isClientSide) com.jeladastudios.ftsgeology.client.ClientPoolTint.remove(worldPosition.asLong());
        // Dug out or unloaded: an exchanger in its pool gets nothing from it now, not half a minute on.
        if (level instanceof ServerLevel server) com.jeladastudios.ftsgeology.heating.SpringHeat.forget(server, worldPosition);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level != null && level.isClientSide) com.jeladastudios.ftsgeology.client.ClientPoolTint.remove(worldPosition.asLong());
        if (level instanceof ServerLevel server) com.jeladastudios.ftsgeology.heating.SpringHeat.forget(server, worldPosition);
    }

    /** Tells the players near it that its pool changed: a new stage, a rebuild, drawn dry. */
    private void sendPool(ServerLevel level) {
        BlockState s = getBlockState();
        level.sendBlockUpdated(worldPosition, s, s, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }
}
