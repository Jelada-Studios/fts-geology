// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.block.BasaltLayerBlock;
import com.jeladastudios.ftsgeology.block.CoolingCrustBlock;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.network.LavaFieldPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.volcano.island.SeaIslands;
import com.jeladastudios.ftsgeology.volcano.lava.CoolGround;
import com.jeladastudios.ftsgeology.volcano.lava.ConeRule;
import com.jeladastudios.ftsgeology.volcano.lava.CraterBook;
import com.jeladastudios.ftsgeology.volcano.lava.EffusionCurve;
import com.jeladastudios.ftsgeology.volcano.lava.FieldTrack;
import com.jeladastudios.ftsgeology.volcano.lava.LavaArrivals;
import com.jeladastudios.ftsgeology.volcano.lava.LavaField;
import com.jeladastudios.ftsgeology.volcano.lava.LavaGrid;
import com.jeladastudios.ftsgeology.volcano.lava.PitFloor;
import com.jeladastudios.ftsgeology.volcano.lava.ShowRule;
import com.jeladastudios.ftsgeology.volcano.lava.LavaSettings;
import com.jeladastudios.ftsgeology.volcano.lava.LakeLook;
import com.jeladastudios.ftsgeology.volcano.lava.LidRule;
import com.jeladastudios.ftsgeology.volcano.lava.LavaType;
import com.jeladastudios.ftsgeology.volcano.lava.RockPalette;
import com.jeladastudios.ftsgeology.volcano.lava.Rheology;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * One lava flow of the new model in a world (round 306, plan step 4): the pure model ({@link LavaGrid}) run on the
 * server thread against the world's ground, and its lava written into the world as {@link MoltenLavaBlock} layers that
 * crust over and are handed to rock when they freeze.
 *
 * <h2>The ground</h2>
 * The model asks for a column's ground once, the first time lava could reach it (server-model 7.1). It is read from the
 * {@code MOTION_BLOCKING_NO_LEAVES} heightmap and then down through air, plants, snow, leaves and vanilla lava (a
 * crater's lake, which the flow's lava replaces) to the first solid
 * block; a partial basalt layer, or an old molten layer, counts its eighths. A column is no ground at all to the model,
 * and the lava goes round it, where the way down meets water (a quench wall: the molten column beside it is written as
 * a rind of rock, see {@link LavaTouch}), a tree's trunk (the lava stands round it rather than leave the tree hanging;
 * the trunk may catch fire, {@link LavaTouch}), a fumarole's chimney (round 400) or nothing
 * solid within 48 blocks. A block a player placed is ground of its own height: lava runs round it or over it, never
 * into it. Only chunks in memory are read. A column in a chunk that is not stops the flow's clock until the chunk is in
 * memory again (pause at unloaded ground, plan section 1, "Pausing"): no lava is lost at the edge and none piles up
 * against it, the flow simply waits.
 *
 * <h2>What is written, and when</h2>
 * After each physics tick (5 game ticks, 8 substeps at the 72 clock) every live cell's column is given what it should
 * show: its lava and its set lava, in eighths of a block ({@code lavaThicknessScale} times thicker than the model), and
 * a stage: open where the surface is torn or a channel runs, crusted once its crust passes 0.1 m, hot crust past
 * 0.25 m, each threshold moved by a seeded 25 % per column so a field freckles over instead of turning in rows
 * (plan section 4, item 4). A column is queued for writing when it has none yet (a front must be seen: a live cell
 * shows at least one eighth), when its level moved by two eighths or more, or when its stage changed (server-model 8.2).
 * Of a column thicker than two blocks only the top two are molten; under them is hot crust, which nobody sees.
 *
 * <p>When a cell freezes its column is written as its rock (server-model 11.1): basalt under the top, an ageing
 * {@link CoolingCrustBlock} on top, and a partial top as the mod's basalt layers, a block of one to eight eighths. The
 * whole flow shows one rock (round 385, {@link RockPalette}): a pahoehoe flow smooth basalt, its layers smooth too;
 * an aa flow basalt with blackstone in patches (an aa top an eighth rougher or smoother, seeded). Its thickness is the lava that set there, in whole blocks and eighths. Every rock
 * goes through {@code TfcCompat.translate}, and the column is marked as new bare ground ({@code BiomeScars}).</p>
 *
 * <h2>The write queue</h2>
 * Each block set makes every player near rebuild that chunk section's mesh, so writes are grouped by section (plan
 * 3.3): a section's queued columns are written together, at most once every two seconds, and a flow sets at most
 * {@code lavaWritesPerTick} blocks a tick. Rock for frozen cells waits behind the live lava, and a column whose stage
 * alone has changed (it crusted) waits five seconds behind both, so that a section's columns crust together; when a
 * section is written, what waits for it in the other queues goes with it (round 355). The front waits for no section
 * (round 399, {@code lavaFrontFirst}): a column's first lava goes into a line of its own, each step's new columns
 * nearest the vent first, and a fifth of the line is written every tick, so that the front creeps on block by block
 * and what it touches goes block by block too, while the client draws each new block rising (the client's
 * {@code LavaRise}). A frozen column that shows its
 * rock already is not written again. A column queued twice is written once, as it then is. Only blocks whose state changes are set, with {@code UPDATE_CLIENTS} (a plant taken off
 * with all updates, so a tall plant's top goes with it); nothing is ever written into water (the Flowing Fluids flags
 * never arise), into a block entity, bedrock, a volcano core or a block a player placed: such a block is skipped and
 * counted.
 *
 * <h2>The end</h2>
 * A flow whose vent has stopped and whose every cell has frozen finishes its writes and is done. One that is stopped (by
 * command, by an island gone quiet, or its pond a day old) freezes in the model at once, but its lava goes cold over
 * some time, from its edges in and at the vent last (round 422, {@link #stop(long)}). Its rock is laid as it goes (round 391, {@link ShowRule}): a column whose
 * lava has stopped sets into its crust and rock while the flow still runs, the snow under a column's first lava goes
 * at once, and a column set into rock drapes the risers beside it; every column where molten lava was shown keeps an
 * eighth of rock at least, and no column's rock is ever taken down. Nothing is written at the end: the evening-out of
 * the cooled ground ({@link CoolGround}, round 355) and the scorched ring of {@link LavaDress} that ran there are no
 * longer run for the flow model. Nothing is saved: after a restart its blocks stay and the
 * molten ones set by the orphan rule of
 * {@link MoltenLavaBlock}.
 */
final class LavaFlow {

    enum State { RUNNING, FINISHING, DRESSING, DONE }

    /** Game ticks a physics tick spans (plan 3.1). */
    static final int PHYSICS_TICKS = 5;
    /** Physics ticks of substeps a flow may owe before its clock is let fall behind. */
    private static final int MOST_OWED = 4;
    /**
     * Game ticks between two batches of writes to one chunk section (plan 3.3): each batch makes the players near draw
     * the section again, so a section's columns are let gather for two seconds. The smooth surface the client drew ran
     * ahead of the blocks and hid the wait (round 355); since round 391 the blocks are drawn as a fluid whose corners
     * ease between columns, and a shorter wait wrote a third more blocks for a flow on a slope.
     */
    private static final int SECTION_GAP = 40;

    /**
     * The ticks between two batches of one section now: {@link #SECTION_GAP}, shorter in a timelapse as the writes a
     * tick are more (round 399): at twenty times the model's pace a section gathered forty ticks of change and was
     * written in one go, a burst of whole blocks, and the flow seemed to jump on every two seconds.
     */
    private int sectionGap() {
        return SECTION_GAP / Math.min(4, Math.max(1, timelapse));
    }
    /**
     * Game ticks a section's columns whose stage alone has changed are held before they are written, unless the
     * section is written for other columns first, when they go with them (round 355).
     */
    private static final int STAGE_HOLD = 100;
    /** The write queues, as {@link #serve} and {@link #drain} are told which they work on. */
    private static final int LAVA_Q = 0, ROCK_Q = 1, STAGE_Q = 2;
    /** Sections looked at for writing in a tick, at most, so ones waiting on unloaded ground cost little. */
    private static final int SECTIONS_A_TICK = 64;
    /**
     * Crust over which a column shows crusted and hot crust, m (server-model 5.6); each moved by a seeded 25 %. Crusted
     * from 4 cm (round 389; 10 cm before): a pahoehoe sheet skins over in minutes and shows black crust with glowing
     * cracks from then on, while 10 cm took 1.6 model hours untorn, and a flat flow held to the cost budget reached only
     * 2.8 model hours in its first 4.6 minutes, so it stayed one open orange sheet with a few crusted squares.
     */
    private static final double CRUSTED_AT = 0.04, HOT_AT = 0.25;
    /** Lava a column may show, eighths: 24 blocks. */
    private static final int MOST_EIGHTHS = 24 * 8;
    /** How far down from the heightmap the ground is looked for. */
    private static final int GROUND_DEPTH = 48;
    /**
     * How far round the asked vent a pit is looked for, columns (round 355): wider than a large stratovolcano's
     * crater of 33 and its rim.
     */
    static final int PIT_RADIUS = 48;
    /**
     * How far round it a pit wider than that is searched, columns: a large stratovolcano's crater is up to seventy
     * blocks from its middle to its rim at the relief world's scale, and one searched no farther than its own wall was
     * taken to spill there, a few blocks over its lake.
     */
    static final int PIT_LOOK = 80;
    /** Blocks a pit must sink under its rim's lowest notch for the vent to move to its floor: a crater, not a dip. */
    private static final double PIT_DEPTH = 2.0;
    /**
     * Set lava, metres, over which a frozen column keeps at least one eighth of rock: the model's own film (stop rule
     * 3). Rounded to the nearest eighth as server-model 8.2 has it, the thin sheets of a flow on a steep flank (0.05 to
     * 0.6 m, under half an eighth at 10 m a block) set into nothing: a flow of 3200 molten columns left 262 columns of
     * rock when it was stopped, and with a quarter of an eighth kept, 821 of 3054. With this a flow sets into the
     * footprint it showed while molten (a live column shows at least an eighth, server-model 8.2), at the price of
     * more rock than it poured on its thin parts: an eighth is 1.25 m at 10 m a block. Which of the two the owner
     * wants is an open question of Gate A.
     */
    private static final double KEEP_FILM = 0.05;

    /** Stage of a column as written: the three molten stages, and set rock. */
    private static final byte OPEN = 0, CRUSTED = 1, HOT = 2, ROCK = 3;
    /** Rock of a frozen column. */
    private static final byte PAHOEHOE = 0, AA = 1, DRAINED = 2;
    /** No level looked at yet. */
    private static final int NONE = Integer.MIN_VALUE;

    /** One block column the model has read. */
    private static final class Col {
        /** The block lava is written from, and the eighths of ground already in it (a partial layer), 0..7. */
        final int y0;
        final int baseE;
        /** The partial block that stood at {@link #y0}, put back if the lava goes; null where it was air. */
        BlockState baseState;
        /** Eighths over {@code y0 * 8} written, ground's own included, and the stage written. */
        int shownT;
        byte shownStage = OPEN;
        boolean written;
        /** What the column should show now. */
        int wantT;
        byte wantStage = OPEN;
        byte rock = PAHOEHOE;
        boolean queued, finalDone;
        /** Waiting in the stage queue: its stage alone has changed (see STAGE_HOLD). */
        boolean stageQueued;
        /** Water beside it: written as a rind of rock, not glowing lava (round 341); and as last written. */
        boolean quenched, shownQuench;
        /** The highest lava level over {@link #y0} whose sides {@link LavaTouch} has looked at; NONE before. */
        int touchedTop = NONE;
        /** Molten lava, or rock with thickness, has been written here once: the column is where the lava lay (round 355). */
        boolean everLava;
        /** Part of a crater lake that stays molten: it froze in the model, but is written as the lake's face (round 375). */
        boolean lake;
        /**
         * Let go to a new flow that took this one over (round 378, {@link #handOver}): written as its rock, no longer
         * this flow's to write, even out, drape or dress.
         */
        boolean given;
        /**
         * A player took a block of it away (round 385): its next write compares every block with what stands in the
         * world, not only those its own last write changed, so that the hole is filled.
         */
        boolean recheck;
        /** Set in the model but still shown molten, its turn to go cold yet to come (round 422); the eighths it sets to. */
        boolean setting;
        int setT;
        /** Its cell moved at its last look (not asleep): lava pours on over a step's lip from it (round 400, curtains). */
        boolean moving;

        Col(int y0, int baseE, BlockState baseState) {
            this.y0 = y0;
            this.baseE = baseE;
            this.baseState = baseState;
            this.shownT = baseE;
            this.wantT = baseE;
        }
    }

    final ServerLevel level;
    /** The vent; a new eruption in the same crater may move it ({@link #again}). */
    int ventX, ventZ;
    final long started;
    /** The peak rate, m3/s, and game minutes of the eruption that feeds the flow now. */
    double qPeak, minutes;
    private final LavaGrid grid;
    private final double eighthM, thickScale;
    private final int perPhysics;
    private final long seed;

    private final Long2ObjectOpenHashMap<Col> cols = new Long2ObjectOpenHashMap<>();
    /** Columns whose chunk was not in memory when the model asked for their ground. */
    private final LongOpenHashSet waiting = new LongOpenHashSet();
    /** Columns another flow answered for when the model asked for their ground: read again once it lets them go. */
    private final LongOpenHashSet walled = new LongOpenHashSet();
    /** Columns to write, by chunk section, in the order the sections were first queued; rock behind lava. */
    private final Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> lavaQueue = new Long2ObjectLinkedOpenHashMap<>();
    private final Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> rockQueue = new Long2ObjectLinkedOpenHashMap<>();
    /** Columns whose stage alone has changed, by section, and when each section's first of them was queued. */
    private final Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> stageQueue = new Long2ObjectLinkedOpenHashMap<>();
    private final Long2LongOpenHashMap stageSince = new Long2LongOpenHashMap();
    private final Long2LongOpenHashMap lastBatch = new Long2LongOpenHashMap();
    /**
     * The front's columns (round 399, {@code lavaFrontFirst}): those getting their first lava, in the order they are to
     * be written, each step's new ones nearest the vent first. They wait for no section: {@link #writeFront} takes a
     * share of them every tick, so that a step's new front is laid over the ticks till the next step, block by block.
     */
    private final LongArrayFIFOQueue frontQueue = new LongArrayFIFOQueue();
    /** The new front columns of the step being looked at, sorted into {@link #frontQueue} when the look is done. */
    private final it.unimi.dsi.fastutil.longs.LongArrayList frontNew = new it.unimi.dsi.fastutil.longs.LongArrayList();
    /** Game ticks a step's new front is spread over (the physics tick's span). */
    private static final int FRONT_SPREAD = PHYSICS_TICKS;
    /** A section whose batch ran out of this tick's writes, carried on first next tick, and its queue. */
    private long openSection = Long.MIN_VALUE;
    private int openKind;

    State state = State.RUNNING;
    private int owed, inPhysics;
    long substepsLost;
    boolean paused;
    /** Game time since when the flow stands paused, and when a column was last written; {@code MIN_VALUE} for neither. */
    private long pausedSince = Long.MIN_VALUE, lastWriteAt = Long.MIN_VALUE;
    /** The least time a tick's writes have, ns, with the mod's budget spent (round 406). */
    private static final long WRITE_FLOOR_NANOS = 100_000L;

    // What status reports.
    long ticks, tickNanos, worstNanos, blocksWritten, blocksSkipped, columnsQueued;
    private final long[] recent = new long[600];
    private int recentAt;
    int deepest;
    /** The longest a tick spent on each part since status last asked: substeps, the refresh, the writes, ns. */
    long worstSteps, worstRefresh, worstWrites, worstDress;
    /** Time spent in substeps and substeps finished, for the mean cost of one. */
    long physicsNanos, substepsRun;
    /**
     * Sums since status last asked, for the mean cost of each part of a tick (round 340): ticks, the whole tick,
     * substeps, the refresh, the writes (and inside them the block sets alone), the field; blocks set and columns
     * written.
     */
    long iTicks, iTotal, iSteps, iRefresh, iWrites, iSets, iField, iBlocks, iColumns, iTouch;
    /** The most blocks the writes set in one tick since status last asked (round 378). */
    long worstTickBlocks;
    /**
     * What the writes cost the players' clients since status last asked (round 355): columns written by why (its first
     * lava, its level moved, its stage alone changed, its rock, and ones written that set nothing), the blocks set for
     * each, the chunk sections sent block changes (one packet each a tick) and the sections a client draws again
     * (each block set marks its own section and any it touches within a block, as the game's renderer does), summed
     * tick by tick.
     */
    long iColFirst, iColLevel, iColStage, iColRock, iColIdle, iSetFirst, iSetLevel, iSetStage, iSetRock, iSecSent, iSecDrawn;
    /** The sections sent changes and drawn again this tick, counted at its end. */
    private final LongOpenHashSet tickSent = new LongOpenHashSet(), tickDrawn = new LongOpenHashSet();

    private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

    /** The flow's number in the client's field, one on for each flow since the server started. */
    final int flowId;
    private static int nextFlowId = 1;
    /** The field the client draws the smooth surface from (client-smooth 2.3), made at the first snapshot. */
    private FieldTrack track;
    private final LavaArrivals arrivals = new LavaArrivals();
    /** Players sent the field, each with the keyframe still to come to him, or null. */
    private final java.util.Map<ServerPlayer, FieldTrack.KeyStream> watchers = new java.util.IdentityHashMap<>();
    private FieldTrack.KeyStream periodic;
    /** Columns ahead of the front where lava cannot go (water, a trunk), so their ground is read once. */
    private final LongOpenHashSet noGround = new LongOpenHashSet();
    /** What the flow does to what it touches: plants, snow, fire, water (round 341). */
    final LavaTouch touch;
    private long lastField = Long.MIN_VALUE, lastKeyframe;
    private int fieldMinX, fieldMaxX, fieldMinZ, fieldMaxZ;
    /** What the field costs: nanoseconds and snapshots, the worst, and bytes sent (to all players together). */
    long fieldNanos, fieldWorst, fieldSnaps, fieldBytes, keyBytes, lastDeltaBytes, biggestDelta;

    /** The lava this flow pours (round 375: the kind of the eruption, {@link Effusion}). */
    LavaType type;
    private final LavaSettings settings;
    /** The eruption's kind (round 375). */
    Effusion effusion = Effusion.NORMAL;

    /**
     * The kinds of effusion (round 375, the owner's third point): fast, a hot fluid basalt poured at two and a half
     * times the rate, that runs thin and far and fills a crater quickly; normal, the Hawaiian basalt; slow, a basaltic
     * andesite poured at two fifths of the rate, thick and short.
     */
    enum Effusion {
        FAST(LavaType.FLUID_BASALT, 2.5), NORMAL(LavaType.BASALT, 1.0), SLOW(LavaType.BASALTIC_ANDESITE, 0.4);

        final LavaType type;
        /** Times the default rate a command without one pours. */
        final double rate;

        Effusion(LavaType type, double rate) {
            this.type = type;
            this.rate = rate;
        }

        /**
         * A crater's own kind, seeded by where its floor is, so a volcano keeps its character from one eruption to the
         * next: three in ten fast, a quarter slow, the rest normal.
         */
        static Effusion ofCrater(int x, int z, long worldSeed) {
            long h = (long) (x >> 2) * 0x9E3779B97F4A7C15L ^ (long) (z >> 2) * 0xC2B2AE3D27D4EB4FL ^ worldSeed ^ 0xEF05L;
            h ^= h >>> 29;
            h *= 0xBF58476D1CE4E5B9L;
            h ^= h >>> 32;
            double u = (h >>> 11) / (double) (1L << 53);
            return u < 0.3 ? FAST : u < 0.75 ? NORMAL : SLOW;
        }
    }

    private LavaFlow(ServerLevel level, int x, int z, double qPeak, double minutes, LavaType type) {
        this.level = level;
        this.ventX = x;
        this.ventZ = z;
        this.qPeak = qPeak;
        this.minutes = minutes;
        this.started = level.getGameTime();
        this.flowId = nextFlowId++;
        double mpb = com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal();
        this.eighthM = mpb / 8.0;
        this.thickScale = GeyserConfig.LAVA_THICKNESS_SCALE.get();
        double timeScale = GeyserConfig.LAVA_TIME_SCALE.get();
        LavaSettings set = new LavaSettings();
        set.dx = mpb;
        this.settings = set;
        set.maxLiveCells = GeyserConfig.LAVA_MAX_LIVE_CELLS.get();
        // Whole substeps of the model's fixed dt in a physics tick of 5 game ticks (0.25 game seconds).
        this.reachBlocks = GeyserConfig.LAVA_REACH_BLOCKS.get();
        this.perPhysics = Math.max(1, (int) Math.round(timeScale * PHYSICS_TICKS / 20.0 / set.dt));
        this.seed = level.getSeed() ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ started;
        this.type = type;
        this.grid = new LavaGrid(type, Rheology.of(type), this::ground, set, seed);
        this.touch = new LavaTouch(level, this);
        grid.keepJournal();
        this.modelPerGameSecond = perPhysics * set.dt * 20.0 / PHYSICS_TICKS;
        // The lava timelapse in force is every flow's, one that starts under it too (round 407).
        this.timelapse = Math.max(1, Math.min(TIMELAPSE_MOST, com.jeladastudios.ftsgeology.block.CoolingCrustBlock.lapse));
        pourBy(qPeak, minutes);
    }

    // --- How far lava may run (round 409, lavaReachBlocks) ------------------------------------------------------

    /** The furthest the lava may run from its crater's edge, blocks; 0 for no limit. Asked again at each eruption. */
    private int reachBlocks;
    /** Columns the model was told are a wall because they lie past it, to be asked again if the limit grows. */
    private final LongOpenHashSet beyond = new LongOpenHashSet();
    /** From what share of the limit on lava counts as there, and must not heap up ({@link LavaGrid#setEdge}). */
    private static final double REACH_HOLDS = 0.85;

    /** Whether a column lies further from the crater than {@code share} of what the lava may run; never one of the crater's own. */
    private boolean past(int x, int z, double share) {
        if (reachBlocks <= 0) return false;
        boolean of = !Double.isNaN(reachR);
        double far = (of ? reachR : craterRadius()) + share * reachBlocks, dx = x - (of ? reachX : ventX), dz = z - (of ? reachZ : ventZ);
        return dx * dx + dz * dz > far * far && !(pit != null && pit.moved && pit.has(x, z));
    }

    /**
     * The crater the limit is counted from where that is not the vent's own (round 418): a vent on a volcano's flank keeps
     * to the limit round the volcano's crater, or its lava would reach that much further out. NaN: the vent's own.
     */
    private double reachR = Double.NaN;
    private int reachX, reachZ;

    /** Counts the lava's limit from this crater from now on ({@link #reachR}). */
    void reachFrom(int x, int z, double r) {
        reachX = x;
        reachZ = z;
        reachR = r;
        takeReach();
    }

    /**
     * Pours from these columns, x and z one after the other, from now on (round 418, a flank eruption's row): those with
     * no ground the model can read left out, and nothing changed when none is left.
     */
    void row(int[] xz) {
        if (state != State.RUNNING || handedOff) return;
        int[] ok = new int[xz.length];
        int n = 0;
        for (int i = 0; i + 1 < xz.length; i += 2) {
            if (!Loaded.chunk(level, xz[i] >> 4, xz[i + 1] >> 4) || Double.isNaN(ground(xz[i], xz[i + 1]))) continue;
            ok[n++] = xz[i];
            ok[n++] = xz[i + 1];
        }
        if (n > 0) grid.setVents(java.util.Arrays.copyOf(ok, n));
    }

    /** Takes the limit in force for the eruption that begins now, and has the ground past an older one asked again. */
    private void takeReach() {
        reachBlocks = GeyserConfig.LAVA_REACH_BLOCKS.get();
        grid.setEdge(reachBlocks > 0 ? (x, z) -> past(x, z, REACH_HOLDS) : null);
        if (beyond.isEmpty()) return;
        long[] was = beyond.toLongArray();
        beyond.clear();
        for (long k : was) {
            grid.unblock(kx(k), kz(k));
            grid.wakeRound(kx(k), kz(k));
        }
    }

    /**
     * Effusion over model time: the asked game minutes at this clock, a rise of one game minute (or a fifth of the whole
     * for a short one) and the slow decline of the map tool's runs (Wadge 1981).
     */
    private EffusionCurve curveOf(double q, double minutes) {
        return curveOf(q, minutes, modelPerGameSecond);
    }

    /** The same curve for any clock, {@code modelPerGameSecond} model seconds a game second. */
    static EffusionCurve curveOf(double q, double minutes, double modelPerGameSecond) {
        double end = minutes * 60.0 * modelPerGameSecond;
        double rise = Math.min(60.0 * modelPerGameSecond, end / 5.0);
        return new EffusionCurve(q, rise, 8 * 3600.0, end);
    }

    /** How far along its curve the eruption is by the game's clock, model s: a crater's lake is fed by it ({@link LavaGrid#keepPace}). */
    private double pourClock;

    /** Pours at this peak rate for this long from now on, by the usual curve; the vents are named after. */
    private void pourBy(double q, double minutes) {
        this.qPeak = q;
        this.minutes = minutes;
        this.curve = curveOf(q, minutes);
        grid.again(type, curve);
        pourClock = 0.0;
    }

    /**
     * Seconds of the game over which the vent's rate follows its curve ({@link LavaGrid#even}), however fast the flow runs;
     * 0 for at once. An island's lava comes in pulses, and at its fast paces they jumped from nothing to all within a second
     * or two (round 428).
     */
    double evenSeconds;

    /** The vent's effusion over model time, and model seconds a game second at this flow's clock. */
    private EffusionCurve curve;
    private final double modelPerGameSecond;

    /** Time the last pit search took, ns, for the pit's log line. */
    private static long lastPitNanos;

    /**
     * The pit round a vent asked at {@code (x, z)} ({@link PitFloor}, round 355). The columns of the flows in
     * {@code takenOver}, which are to let them go to the new flow, are read as they stand (round 378): before, the pit
     * was looked for after they had been let go.
     */
    static PitFloor.Result findPit(ServerLevel level, int x, int z, java.util.Collection<LavaFlow> takenOver) {
        double eighthM = com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal() / 8.0;
        BlockPos.MutableBlockPos pm = new BlockPos.MutableBlockPos();
        long t0 = System.nanoTime();
        // A kept lake the vent is asked on is read as the ground it is (round 406): it was a wall to the search, so a
        // volcano erupting again through its own lake found no crater, and its new flow kept none of it.
        // Its floor, not its face (round 407): the melt is the crater's filling, whatever it stands at.
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap near = LavaLakes.bedsUnder(level, x, z, false, 0);
        PitFloor.Result pit = wholePit((px, pz) -> peekGround(level, pm, eighthM, px, pz, takenOver, near), x, z, PIT_DEPTH * 8.0 * eighthM);
        if (pit.moved) {
            // A lake lying further off in the same crater is its filling too: found by the pit, and the pit found again.
            it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap all = LavaLakes.bedsUnder(level, pit.x, pit.z, true, pit.columns);
            if (all != null && (near == null || all.size() > near.size())) {
                if (near != null) all.putAll(near);
                pit = wholePit((px, pz) -> peekGround(level, pm, eighthM, px, pz, takenOver, all), x, z, PIT_DEPTH * 8.0 * eighthM);
            }
        }
        lastPitNanos = System.nanoTime() - t0;
        return pit;
    }

    /**
     * The pit round a place, searched {@link #PIT_RADIUS} out; one that fills most of that is a crater wider than it,
     * searched again {@link #PIT_LOOK} out for its true rim. The wider search counts only where its floor is the same:
     * open country whose low ground lies farther off never draws a vent to it.
     */
    private static PitFloor.Result wholePit(com.jeladastudios.ftsgeology.volcano.lava.LavaGround ground, int x, int z, double minDepth) {
        PitFloor.Result pit = PitFloor.find(ground, x, z, PIT_RADIUS, minDepth);
        if (!pit.moved || pit.columns < 0.5 * Math.PI * PIT_RADIUS * PIT_RADIUS) return pit;
        PitFloor.Result wide = PitFloor.find(ground, x, z, PIT_LOOK, minDepth);
        return wide.moved && wide.floor == pit.floor && wide.spill > pit.spill ? wide : pit;
    }

    /**
     * Whether a flow can start at the vent of {@code pit}: its column has ground, and no running flow but those in
     * {@code takenOver} answers for it. Asked before any flow is taken over (review of round 378).
     */
    static boolean ventHasGround(ServerLevel level, PitFloor.Result pit, java.util.Collection<LavaFlow> takenOver) {
        if (!Loaded.chunk(level, pit.x >> 4, pit.z >> 4) || LavaFlows.ownsBesides(level, pit.x, pit.z, takenOver)) return false;
        return readColumn(level, new BlockPos.MutableBlockPos(), pit.x, pit.z) != null;
    }

    /**
     * A new flow from the pit already found ({@link #findPit}), or null when there is no ground to pour on there now. In
     * a pit (a crater) the vent goes to its floor (round 355), so that the lava fills it as a pond and leaves over the
     * lowest notch of its rim. {@code tookOver}: a live flow there was taken over for it, so there is a lake under any
     * lid at its vent ({@link LidRule#blows}). {@code kind} null: the crater's own in a crater, else normal; {@code
     * rateGiven} false, the rate is the kind's share of {@code qPeak}, and a fast flow in a crater is poured at least
     * fast enough to fill it and spill in three fifths of its minutes (round 375). {@code craterMode}: what a natural
     * eruption's lava does in its crater (round 399, the owner's L9; {@link
     * com.jeladastudios.ftsgeology.volcano.lava.EruptionLava#craterPour}), null for a command's. Melt that lies in the
     * crater already is taken in as it is (round 407, {@link #takeIn}).
     */
    static LavaFlow start(ServerLevel level, PitFloor.Result pit, int x, int z, double qPeak, double minutes, Effusion kind,
                          boolean rateGiven, boolean tookOver,
                          com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater craterMode) {
        double eighthM = com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal() / 8.0;
        long pitNanos = lastPitNanos;
        // A molten lake here is taken over, a crusted lid over an old lake blown apart (round 375). Asked wherever a
        // flow starts (round 378): a crater filled to its brim has no pit left, its vent stays where it was asked, and
        // its lid is there all the same; with no pit, only over a lake (review of round 378).
        boolean lakeInRing = false;
        for (int dz = -LidRule.RING; dz <= LidRule.RING && !lakeInRing; dz++) {
            for (int dx = -LidRule.RING; dx <= LidRule.RING; dx++) {
                if (dx * dx + dz * dz <= LidRule.RING * LidRule.RING && LavaLakes.owns(level, pit.x + dx, pit.z + dz)) {
                    lakeInRing = true;
                    break;
                }
            }
        }
        // A crater filled to its brim whose lake set long ago (the owner's plan item 359-4): a known volcano's, or one an
        // earlier flow poured into. Asked only with no pit: with one the lid is asked as before.
        String known = null;
        boolean recorded = false;
        if (!pit.moved && Loaded.chunk(level, pit.x >> 4, pit.z >> 4)) {
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pit.x, pit.z) - 1;
            known = LavaCraters.knownCrater(level, pit.x, pit.z);
            recorded = LavaCraters.recorded(level, pit.x, pit.z, top);
            if (known != null || recorded) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(
                    "LAVA_CRATER at {},{}: known={} recorded={}", pit.x, pit.z, known, recorded);
        }
        java.util.List<LavaLakes.Lake> released = LavaLakes.release(level, pit.x, pit.z, pit.moved, pit.columns);
        // A crater that holds melt is not blown apart and dug out (round 407, the owner's word): the melt stays, and the
        // new lava rises in it. Only a crust over it is thrown, once the melt is this flow's (burstLid).
        LongOpenHashSet meltCols = new LongOpenHashSet();
        boolean melt = meltThere(released, pit, meltCols);
        int craterR = pit.moved ? Math.max(2, (int) Math.round(Math.sqrt(pit.columns / Math.PI))) : LidRule.RING;
        // The crater an earlier flow poured into, as the book has it from before its lake set (round 389).
        CraterBook.Entry crater = null;
        if (Loaded.chunk(level, pit.x >> 4, pit.z >> 4)) {
            crater = LavaCraters.entryAt(level, pit.x, pit.z,
                    level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pit.x, pit.z) - 1);
        }
        int thrown = melt ? 0 : blowLid(level, pit.x, pit.z, craterR, pit.moved,
                LidRule.lakeUnder(lakeInRing, tookOver, known != null, recorded));
        int dugFloor = Integer.MAX_VALUE;
        if (thrown > 0 && crater != null) {
            // The blast digs the crater out to its old floor and throws the rock over the cone (round 389, ConeGrowth).
            double rLake = Math.max(1.0, (crater.r() - 2) / 1.2);
            // What the flows taken over still hold queued there is written first, so it does not refill the dig.
            int settled = LavaFlows.settleHanded(level, crater.x(), crater.z(), rLake + 1.0);
            if (settled > 0) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("CONE_DIG at {},{}: {} let-go columns written first",
                    crater.x(), crater.z(), settled);
            // How the waking balances a deeper, wider crater against a higher lip (round 395, the owner's E2): by the
            // volcano's kind (a strato blasts its crater out, a shield builds its lip up) and the eruption's strength.
            long wake0 = System.nanoTime();
            LavaCraters.Kind vk = LavaCraters.kindAt(level, crater.x(), crater.z());
            Effusion ek = kind != null ? kind : Effusion.ofCrater(crater.x(), crater.z(), level.getSeed());
            double volume = (rateGiven ? qPeak : qPeak * ek.rate) * minutes * 60.0;
            double ex = ConeRule.explosivity(vk != null ? vk.type() : null, ek.type);
            double st = ConeRule.strength(vk != null ? vk.magnitude() : -1, volume);
            int deepen = ConeRule.deepen(ex, st), widen = ConeRule.widen(ex, st), lip = ConeRule.lip(ex, st);
            int dug = ConeGrowth.digCrater(level, crater.x(), crater.z(), rLake, crater.floorY(), crater.spillY(), deepen, widen, meltCols);
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("CONE_DIG at {},{}: {} eighths dug out of a crater r={} floor {} spill {}",
                    crater.x(), crater.z(), dug, String.format(java.util.Locale.ROOT, "%.1f", rLake), crater.floorY(), crater.spillY());
            if (dug > 0) {
                dugFloor = crater.floorY() - deepen;
                ConeGrowth.fall(level, crater.x(), crater.z(), rLake + widen + 1.0, Math.max(3.0, rLake), dug + 8.0 * thrown, "blast");
            }
            // The lip the fountains' spatter builds up round the lake (a rampart), at once, so the pit is found in it.
            int lipY = crater.spillY() + lip;
            int laid = ConeGrowth.rampart(level, crater.x(), crater.z(), rLake, rLake + widen, lipY, lip);
            // The crater is a pit again: the vent goes down to its new floor, and its lake is the volcano's once more.
            PitFloor.Result again = findPit(level, x, z, java.util.List.of());
            long againNanos = lastPitNanos;
            double b = 8.0 * eighthM;
            if (again.moved && !Double.isNaN(again.spill) && again.spill / b < lipY - 0.5) {
                // The rim's low spot lies past the rampart's ring: built up there too, and the pit looked for once more.
                int more = ConeGrowth.rampartAt(level, again.notchX, again.notchZ, lipY, lip);
                if (more > 0) {
                    laid += more;
                    again = findPit(level, x, z, java.util.List.of());
                    againNanos += lastPitNanos;
                }
            }
            boolean took = again.moved && ventHasGround(level, again, java.util.List.of());
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                    "CONE_WAKE at %d,%d: kind=%s magnitude=%d lava=%s volume=%.0f m3 explosive=%.2f strength=%.2f deepen=%d "
                            + "widen=%d lip=%d (to %d) rampart=%d eighths; pit again moved=%s floor=%.1f spill=%.1f "
                            + "columns=%d taken=%s search %.2f ms, all %.2f ms",
                    crater.x(), crater.z(), vk != null ? vk.type() : "none", vk != null ? vk.magnitude() : -1, ek.type,
                    volume, ex, st, deepen, widen, lip, lipY, laid, again.moved, again.floor / b, again.spill / b,
                    again.columns, took, againNanos / 1e6, (System.nanoTime() - wake0) / 1e6));
            if (took) {
                pit = again;
                pitNanos += againNanos;
            }
        }
        if (pit.moved && !Double.isNaN(pit.spill)) {
            // The crater this flow pours into, for a flow after it once its lake has set (round 378); its floor the
            // one dug out again where a blast dug it (round 389).
            double b = 8.0 * eighthM;
            LavaCraters.record(level, pit.x, pit.z, (int) Math.round(1.2 * Math.sqrt(pit.columns / Math.PI)) + 2,
                    Math.min(dugFloor, (int) Math.floor(pit.floor / b)), (int) Math.ceil(pit.spill / b));
        }
        Effusion k = kind != null ? kind : pit.moved ? Effusion.ofCrater(pit.x, pit.z, level.getSeed()) : Effusion.NORMAL;
        LavaFlow f = new LavaFlow(level, pit.x, pit.z, rateGiven ? qPeak : qPeak * k.rate, minutes, k.type);
        f.effusion = k;
        f.pit = pit;
        f.pitEighthM = eighthM;
        f.lidThrown = thrown;
        f.lakesTaken = released.size();
        f.takeLakes(released);
        int lakeCols = meltCols.size() + (pit.moved ? f.takeVanillaLava() : 0);
        // No dome stands on an open lake (round 407): stiff lava poured into one is the lake's.
        f.dome = craterMode == com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater.DOME
                && (lidOver(released) || f.heldM3() <= 0.0);
        if (pit.moved) f.lakeOf(pit);
        f.rimColumns = lakeCols == 0 ? pit.columns : Math.min(pit.columns, lakeCols);
        if (Double.isNaN(f.ground(pit.x, pit.z))) return null;
        if (melt && lidOver(released)) f.burstLid(craterR);
        f.founder();
        f.begin(x, z, qPeak, minutes, rateGiven, craterMode, pitNanos);
        return f;
    }

    /**
     * The columns the lake's crusted rim is as wide for ({@link LakeLook#rimFor}): the crater's, or, for a lake the
     * eruption came to, that lake's own, so that its rim does not widen over open lava at a takeover (round 407).
     */
    private int rimColumns;

    /** The lake of the crater {@code pit}: its seed, its drift from the vent to the rim's notch, and its fate. */
    private void lakeOf(PitFloor.Result pit) {
        lakeSeed = level.getSeed() ^ ((long) pit.x * 0x9E3779B97F4A7C15L) ^ ((long) pit.z * 0xC2B2AE3D27D4EB4FL);
        double dx = pit.notchX - pit.x, dz = pit.notchZ - pit.z, d = Math.hypot(dx, dz);
        lakeDirX = d > 0 ? dx / d : 1.0;
        lakeDirZ = d > 0 ? dz / d : 0.0;
        // The lake's fate goes by its volcano's activity (round 395, LakeRule); a crater no volcano answers for by
        // its seed. Asked again while the flow runs until the planned volcanoes round it are worked out.
        resolveFate();
    }

    /**
     * Sizes the eruption and opens its vents (round 407; a new flow's and one that goes on alike): by the crater it
     * pours into and the melt there already ({@link com.jeladastudios.ftsgeology.volcano.lava.EruptionLava#craterPour}),
     * drawn out where the rate would pass {@code Q_MOST}; from several vents across a wide crater's floor.
     */
    private void begin(int askedX, int askedZ, double q0, double minutes0, boolean rateGiven,
                       com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater craterMode, long pitNanos) {
        double q = rateGiven ? q0 : q0 * effusion.rate, min = minutes0;
        double held = heldAtStart = heldM3(), hold = pitHoldM3();
        if (pit.moved && craterMode != null) {
            // A volcano's own eruption: its share of the crater. The pour is the peak rate times the curve's shape.
            double shape = shape(min), pour = q * shape;
            double want = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.craterPour(craterMode, pour, hold, held);
            if (shape > 0 && Math.abs(want - pour) > 1e-6 * pour) {
                while (want / shape(min) > com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Q_MOST
                        && min < com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.MINUTES_MOST) min *= 1.1;
                q = Math.min(com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Q_MOST, want / shape(min));
            }
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                    "LAVA_CRATERMODE vent %d,%d mode=%s hold=%.0f m3 held=%.0f m3 planned=%.0f m3 pour=%.0f m3 q=%.2f m3/s minutes=%.1f",
                    pit.x, pit.z, dome || craterMode != com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater.DOME
                            ? craterMode : "DOME into an open lake", hold, held, pour, q * shape(min), q, min));
        } else if (pit.moved && effusion == Effusion.FAST && !rateGiven) {
            // Fast enough to fill what is left of the crater and spill within three fifths of its time.
            double need = Math.max(0.0, hold - held), byThen = curveOf(1.0, min).volumeTo(0.6 * min * 60.0 * modelPerGameSecond);
            if (byThen > 0) q = Math.max(q, Math.min(500.0, 1.1 * need / byThen));
        }
        pourBy(q, min);
        takeReach();
        grid.setBasin(null);
        grid.addVent(pit.x, pit.z);
        int vents = 1;
        if (pit.moved) {
            grid.setBasin(pit::has);
            // Room for the crater's own columns beside what an earlier eruption still has running down the flank.
            int most = GeyserConfig.LAVA_MAX_LIVE_CELLS.get();
            settings.maxLiveCells = Math.max(most, Math.max(pit.columns * 5 / 4 + 1000,
                    Math.min(3 * most, grid.liveCells() + pit.columns + 500)));
            int n = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.vents(q, pit.columns);
            double turn = hash(pit.x, pit.z, 0x7E17L) * 2.0 * Math.PI, r = 0.45 * craterRadius();
            for (int i = 1; i < n; i++) {
                double a = turn + 2.0 * Math.PI * i / (n - 1), d = r * (0.7 + 0.6 * hash(pit.x + i, pit.z, 0x7E18L));
                int vx = pit.x + (int) Math.round(d * Math.cos(a)), vz = pit.z + (int) Math.round(d * Math.sin(a));
                if (!pit.has(vx, vz) || Double.isNaN(ground(vx, vz))) continue;
                grid.addVent(vx, vz);
                vents++;
            }
        } else if (com.jeladastudios.ftsgeology.volcano.island.SeaIslands.on(level, pit.x, pit.z)) {
            // An island's vent whose crater is filled (round 413): its pour is a great one, and all of it through one
            // column stood up as a post under the fountain. What the fountain throws falls back over a few blocks round
            // the vent, so the lava wells up over those.
            double turn = hash(pit.x, pit.z, 0x7E17L) * 2.0 * Math.PI;
            for (int i = 0; i < IslandLava.WELLS; i++) {
                double a = turn + i * 2.399963, d = IslandLava.WELL_R * Math.sqrt((i + 1.0) / IslandLava.WELLS);
                int vx = pit.x + (int) Math.round(d * Math.cos(a)), vz = pit.z + (int) Math.round(d * Math.sin(a));
                if (vx == pit.x && vz == pit.z || Double.isNaN(ground(vx, vz))) continue;
                grid.addVent(vx, vz);
                vents++;
            }
        }
        if (!Double.isNaN(pit.spill)) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                    "LAVA_PIT asked %d,%d vent %d,%d moved=%s floor=%.3f spill=%.3f notch %d,%d columns=%d hold=%.0f m3 held=%.0f m3 "
                            + "pour=%.0f m3 fill=%.0f s vents=%d inherited=%.0f m3 search %.2f ms",
                    askedX, askedZ, pit.x, pit.z, pit.moved, pit.floor / (8.0 * pitEighthM), pit.spill / (8.0 * pitEighthM), pit.notchX,
                    pit.notchZ, pit.columns, hold, held, totalPour(), pitFillGameSeconds(), vents, grid.inherited(), pitNanos / 1e6));
        }
    }

    /** What a peak rate of one m3/s pours in this many game minutes, m3: the curve's shape. */
    private double shape(double minutes) {
        EffusionCurve c = curveOf(1.0, minutes);
        return c.volumeTo(c.tEnd);
    }

    // --- A new eruption in the crater of this flow, and the melt a crater holds (round 407) --------------------

    /**
     * Whether a new eruption with its vent in {@code to} feeds this flow on rather than taking it over: the flow runs, and
     * both have their vents in one crater, or neither in any.
     */
    boolean goesOn(PitFloor.Result to) {
        if (state != State.RUNNING || handedOff || pit == null || pit.moved != to.moved) return false;
        return !to.moved || to.has(ventX, ventZ) || Math.hypot(ventX - to.x, ventZ - to.z) <= craterRadius();
    }

    /**
     * A new eruption in this flow's own crater (round 407, the owner's word three times over: "the lava's rise began
     * again by destroying its own lava"). Before, the flow was stopped, its melt set into rock where it lay, the crater
     * dug out and filled again from the floor. Now the flow goes on: its melt, its heat, its lake's face and what runs
     * down the flank stay as they are, not a block is written for it, and the new eruption's vents pour into it from
     * where it stands. The ledger runs on: what was poured before is still in it. A crust closed over the lake bursts
     * over the vent ({@link #burstLid}); the melt under it stays.
     */
    void again(PitFloor.Result to, int x, int z, double q, double minutes, Effusion kind, boolean rateGiven,
               com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater craterMode) {
        long t0 = System.nanoTime();
        long pitNanos = lastPitNanos;
        double before = grid.liveVolume();
        boolean lid = dome || permanentLake && lakeFate == com.jeladastudios.ftsgeology.volcano.lava.LakeRule.LID;
        boolean wasLake = permanentLake && pit.moved;
        // The spatter of the eruption that is over falls round its crater now, as at a flow's end.
        ConeGrowth.fall(level, ventX, ventZ, craterRadius(), com.jeladastudios.ftsgeology.volcano.lava.ConeRule.SPATTER_L,
                spatterEighths(), "spatter");
        spattered = grid.emitted() - grid.inherited();
        // What the model froze under the lake's face is the melt it shows.
        double hot = meltHeat(), melted = 0.0;
        if (permanentLake) {
            for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
                Col c = en.getValue();
                int cx = kx(en.getLongKey()), cz = kz(en.getLongKey());
                if (c.given || !lakeMelt(cx, cz, c)) continue;
                melted += grid.remelt(cx, cz, hot);
                c.lake = false;
            }
            // Their going into rock is no news any more.
            grid.drainFrozen(this::frozen);
        }
        effusion = kind != null ? kind : to.moved ? Effusion.ofCrater(to.x, to.z, level.getSeed()) : Effusion.NORMAL;
        type = effusion.type;
        ventStopped = Double.POSITIVE_INFINITY;
        ventX = to.x;
        ventZ = to.z;
        pit = to;
        lidThrown = 0;
        java.util.List<LavaLakes.Lake> released = LavaLakes.release(level, to.x, to.z, to.moved, to.columns);
        lakesTaken = released.size();
        takeLakes(released);
        boolean asDome = craterMode == com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.Crater.DOME;
        dome = asDome && (lid || heldM3() <= 0.0); // no dome stands on an open lake
        if (to.moved) {
            fateFinal = false;
            rimColumns = wasLake ? Math.min(rimColumns, to.columns) : to.columns;
            if (wasLake) resolveFate();
            else lakeOf(to);
            takeVanillaLava();
            double b = 8.0 * pitEighthM;
            LavaCraters.record(level, to.x, to.z, (int) Math.round(1.2 * Math.sqrt(to.columns / Math.PI)) + 2,
                    (int) Math.floor(to.floor / b), (int) Math.ceil(to.spill / b));
        }
        if (lid) burstLid((int) Math.round(Math.max(2.0, craterRadius())));
        founder();
        begin(x, z, q, minutes, rateGiven, craterMode, pitNanos);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                "LAVA_GOESON flow at %d,%d goes on with a new eruption: %d live columns, %.0f m3 of melt before, %.0f after "
                        + "(%.0f m3 of it melted again under its lake's face, %.0f m3 of old lakes and craters' lava), in %.2f ms",
                ventX, ventZ, grid.liveCells(), before, grid.liveVolume(), melted * eighthM * 8.0 * eighthM * 8.0, grid.inherited(),
                (System.nanoTime() - t0) / 1e6));
    }

    /** Of the lava poured, m3, what an earlier eruption's spatter was counted from already ({@link #spatterEighths}). */
    private double spattered;

    /** Heat of the melt of an old lake, K: a lake fed from below stays near its vent's heat. */
    private double meltHeat() {
        return type.tStop + 0.8 * (type.tVent - type.tStop);
    }

    /**
     * Whether the eruption still fills its crater, its vent's chunk in memory (round 407). Such a flow does not stand
     * still because its front, an earlier eruption's down the flank, has come to ground not in memory: that ground is a
     * wall to it until it is back.
     */
    private boolean craterFills() {
        return pit != null && pit.moved && grid.curveTime() < curve.tEnd
                && curve.volumeTo(grid.curveTime()) < pitHoldM3() - heldAtStart && Loaded.chunk(level, ventX >> 4, ventZ >> 4);
    }

    /** The melt in the crater now, m3; 0 outside one. */
    private double heldM3() {
        if (pit == null || !pit.moved) return 0.0;
        double sum = 0.0;
        for (LongIterator it = cols.keySet().iterator(); it.hasNext(); ) {
            long k = it.nextLong();
            if (pit.has(kx(k), kz(k))) sum += grid.thickness(kx(k), kz(k));
        }
        return sum * eighthM * 8.0 * eighthM * 8.0;
    }

    /**
     * Whether the lakes let go to a new flow are melt in its crater rather than a puddle at its edge: within {@link
     * LidRule#RING} of its vent, or a quarter of its pit. Their columns go into {@code cols}.
     */
    private static boolean meltThere(java.util.List<LavaLakes.Lake> lakes, PitFloor.Result pit, LongOpenHashSet cols) {
        boolean near = false;
        for (LavaLakes.Lake k : lakes) {
            for (long p : k.tops) {
                if (p == Long.MIN_VALUE) continue;
                cols.add(key(BlockPos.getX(p), BlockPos.getZ(p)));
                near |= Math.hypot(BlockPos.getX(p) - pit.x, BlockPos.getZ(p) - pit.z) <= LidRule.RING;
            }
        }
        return near || pit.moved && !cols.isEmpty() && cols.size() * 4 >= pit.columns;
    }

    /** Whether the largest of these lakes lies under a lid (a dormant volcano's, a dome's). */
    private static boolean lidOver(java.util.List<LavaLakes.Lake> lakes) {
        LavaLakes.Lake most = null;
        for (LavaLakes.Lake k : lakes) if (most == null || k.tops.length > most.tops.length) most = k;
        return most != null && most.fate == com.jeladastudios.ftsgeology.volcano.lava.LakeRule.LID;
    }

    /**
     * Takes in a column's melt that stands in the world already, from its bed up to {@code topE} (eighths of a block both):
     * live lava of this flow from now on, as hot as an old lake's. {@code stage} its look now, or -1 for vanilla lava,
     * which the flow's own takes the place of as its columns are written. Nothing is written here.
     */
    private void takeIn(int x, int z, int bedE, int topE, int stage) {
        long k = key(x, z);
        Col have = cols.get(k);
        if (topE <= bedE || have != null && (have.given || have.everLava || have.wantT > have.baseE)) return;
        Col c = new Col(Math.floorDiv(bedE, 8), Math.floorMod(bedE, 8), null);
        c.wantT = topE - c.y0 * 8;
        if (stage >= 0) {
            c.written = c.everLava = true;
            c.shownT = c.wantT;
            c.shownStage = c.wantStage = (byte) stage;
            c.touchedTop = topIndex(c.shownT);
        }
        walled.remove(k);
        waiting.remove(k);
        cols.put(k, c);
        grid.unblock(x, z);
        grid.reground(x, z);
        // The model's own depth: the roughness it adds to the ground, which a deep pond is written over, taken off.
        double shown = CoolGround.meltOf((c.wantT - c.baseE) * eighthM, thickScale), h = shown;
        for (int i = 0; i < 4; i++) h = shown - pondLift(x, z, h);
        grid.adopt(x, z, Math.max(0.1, h), meltHeat());
        // The lake's own columns; what had run out over the rim cools as any flow does.
        if (pit == null || !pit.moved || pit.has(x, z) || Math.hypot(x - ventX, z - ventZ) <= craterRadius() + 2.0) adopted.add(k);
    }

    /**
     * Columns taken in from the crater's vanilla lava that still show open: that lake has no crust anywhere, and a third
     * of it turned to crust at once as the first eruption began. Its rim and its plates form over the eruption instead,
     * patch by patch ({@link #stillBright}).
     */
    private final LongOpenHashSet bright = new LongOpenHashSet();

    /** Whether a column of {@link #bright} shows open yet: till the lake crusts over there ({@link #pouring}). */
    private boolean stillBright(int x, int z, long k) {
        if (!bright.contains(k)) return false;
        if (pouring(x, z)) return true;
        bright.remove(k);
        return false;
    }

    /**
     * Whether the eruption still feeds the lake too hard for a crust to lie on it at a column (round 407): over its
     * curve and a little past its end, patch by patch ({@link LidRule#pouring}).
     */
    private boolean pouring(int x, int z) {
        return !dome && LidRule.pouring(grid.curveTime(), curve.tEnd, hash(x >> 2, z >> 2, 0xB19L));
    }

    /**
     * The crust that lay over the crater's lake as this eruption began, not foundered yet, and when it began (game
     * time). A new eruption's melt turns the whole lake over: its old crust breaks up outwards from the vent and sinks
     * ({@link LidRule#foundered}), the lake lies open while the eruption pours into it ({@link #pouring}), and only the
     * row at the shore keeps a crust. Before, the lid burst over the vent alone and the lake took the look of one at
     * rest, near three parts in four of a small crater's dark while it filled.
     */
    private final LongOpenHashSet oldCrust = new LongOpenHashSet();
    private long crustAt;

    /** Notes the crust over the crater's lake for the eruption that begins to break up; none for a dome, which is crust. */
    private void founder() {
        oldCrust.clear();
        if (dome || pit == null || !pit.moved) return;
        crustAt = level.getGameTime();
        for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
            Col c = en.getValue();
            long k = en.getLongKey();
            if (c.given || !c.written || c.shownT <= c.baseE || c.shownStage != CRUSTED && c.shownStage != HOT) continue;
            if (pit.has(kx(k), kz(k))) oldCrust.add(k);
        }
    }

    /** The look of a lake's column while the eruption pours: its old crust until that founders, open lava after. */
    private byte breaking(int x, int z, long k, int edge, long now, byte look) {
        if (oldCrust.contains(k)) {
            double u = hash(x >> 1, z >> 1, 0xF0DL);
            if (!LidRule.foundered(Math.hypot(x - ventX, z - ventZ), (now - crustAt) / 20.0, u)) {
                byte shown = cols.get(k).shownStage;
                return shown == ROCK ? look : shown;
            }
            oldCrust.remove(k);
        }
        return look != OPEN && edge > 1 && pouring(x, z) ? OPEN : look;
    }

    /** Vanilla lava standing in the crater (the lake a volcano is made with): its melt too, from its bed up. How many columns. */
    private int takeVanillaLava() {
        long t0 = System.nanoTime();
        int n = 0;
        int r0 = pit.searched();
        for (int dz = -r0; dz <= r0; dz++) {
            for (int dx = -r0; dx <= r0; dx++) {
                int x = ventX + dx, z = ventZ + dz;
                if (!pit.has(x, z) || !Loaded.chunk(level, x >> 4, z >> 4)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockState s = level.getBlockState(m.set(x, y, z));
                if (!s.is(Blocks.LAVA) || !s.getFluidState().isSource() || LavaFlows.ownsOther(level, x, z, this)) continue;
                Col c = readColumn(level, m, x, z);
                if (c == null || (y + 1) * 8 > pit.spill / pitEighthM + 8) continue;
                takeIn(x, z, c.y0 * 8 + c.baseE, (y + 1) * 8, -1);
                bright.add(key(x, z));
                n++;
            }
        }
        if (n > 0) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("LAVA_CRATERLAVA vent {},{}: {} columns of the crater's own lava "
                + "taken in in {} ms", ventX, ventZ, n, String.format(java.util.Locale.ROOT, "%.2f", (System.nanoTime() - t0) / 1e6));
        return n;
    }

    /**
     * The crust closed over a lake bursts where the new lava comes up (round 407): the blast throws the crust within
     * three columns of the vent out as bombs and opens the lake there. Only the crust goes: the melt under it stays at
     * its level, and the rest of the lid breaks up outwards from there ({@link #founder}). Where less than
     * {@link LidRule#SHARE_TENTHS} tenths of the lid's ring is hot crust there is none to burst.
     */
    private void burstLid(int craterR) {
        int all = 0, hot = 0, top = Integer.MIN_VALUE;
        for (int dz = -LidRule.RING; dz <= LidRule.RING; dz++) {
            for (int dx = -LidRule.RING; dx <= LidRule.RING; dx++) {
                if (dx * dx + dz * dz > LidRule.RING * LidRule.RING) continue;
                Col c = cols.get(key(ventX + dx, ventZ + dz));
                if (c == null || !c.written || c.shownStage == ROCK || c.shownT <= c.baseE) continue;
                all++;
                if (c.shownStage == HOT) hot++;
                top = Math.max(top, c.y0 + topIndex(c.shownT));
            }
        }
        boolean blows = all > 0 && hot * 10 >= all * LidRule.SHARE_TENTHS;
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("LAVA_LID at {},{}: crust over melt, {} of {} columns hot crust, blows={}",
                ventX, ventZ, hot, all, blows);
        if (!blows) return;
        int thrown = 0;
        for (int dz = -3; dz <= 3; dz++) {
            for (int dx = -3; dx <= 3; dx++) {
                if (dx * dx + dz * dz > 9) continue;
                int x = ventX + dx, z = ventZ + dz;
                Col c = cols.get(key(x, z));
                if (c == null || !c.written || c.shownStage == ROCK || c.shownStage == OPEN || c.shownT <= c.baseE
                        || !Loaded.near(level, x, z, 1)) continue;
                c.wantStage = OPEN;
                c.wantT = c.shownT;
                write(x, z, c);
                thrown++;
            }
        }
        if (thrown == 0) return;
        lidThrown = thrown;
        throwLid(level, ventX, top, ventZ, craterR, thrown);
    }

    /**
     * A flow taken over elsewhere than in its own crater, or done but for its writes, hands its crater's lake on as it
     * stands before it lets its columns go (round 407): melt stays melt, and the new flow takes the lake in or leaves it.
     */
    void parkLake() {
        if (!permanentLake || lakeKept >= 0) return;
        keepLake(true);
        LongOpenHashSet kept = new LongOpenHashSet();
        for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
            Col c = en.getValue();
            long k = en.getLongKey();
            if (c.given || !(c.lake || keptLakeCol(kx(k), kz(k))) || c.shownT <= c.baseE || c.shownStage == ROCK) continue;
            c.given = c.finalDone = true;
            c.queued = c.stageQueued = false;
            kept.add(k);
        }
        grid.freezeWhere((x, z) -> kept.contains(key(x, z)));
        permanentLake = false;
    }

    /**
     * A flow tick longer than this, and than twice its budget (a timelapse spends its own budget every tick), is logged
     * with its parts (LAVA_SLOWTICK), once in a hundred ticks at most.
     */
    private static final long SLOW_TICK_NANOS = 8_000_000L;
    /** Tells a tick that was long because the lava had much to do from one the machine gave to other threads. */
    private static final java.lang.management.ThreadMXBean THREADS = java.lang.management.ManagementFactory.getThreadMXBean();
    private long slowLogged = Long.MIN_VALUE / 2;
    /** Milliseconds the collector has stopped or slowed the game for so far, all its kinds together. */
    private static long gcMillis() {
        long ms = 0;
        for (java.lang.management.GarbageCollectorMXBean b : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
            ms += Math.max(0L, b.getCollectionTime());
        }
        return ms;
    }

    /** The collector's time at the last look, taken every hundred ticks: a slow tick's line says what was the collector's. */
    private long gcSeen;

    /** When the wind over the vent was last read for the field (round 375). */
    private long windAt = Long.MIN_VALUE / 2;

    /** The pit found round the asked vent, and the metres of an eighth it was measured in; null before start. */
    PitFloor.Result pit;

    // --- The crater's lake (round 375) -------------------------------------------------------------------------

    /** Blocks of an old lake's crusted lid thrown out when this flow started, and molten lakes it took over. */
    int lidThrown, lakesTaken;
    /**
     * Whether this crater's lake is kept as a lake once the vent has stopped: molten, or crusting into a lid (round
     * 395, {@link com.jeladastudios.ftsgeology.volcano.lava.LakeRule#kept}); its columns never set into rock.
     */
    boolean permanentLake;
    /** The lake's fate ({@link com.jeladastudios.ftsgeology.volcano.lava.LakeRule}): molten, lid or sets. */
    byte lakeFate = com.jeladastudios.ftsgeology.volcano.lava.LakeRule.SETS;
    /** The activity of the volcano whose crater this is, or null where none answers for it. */
    VolcanoActivity lakeActivity;
    /** Whether the fate was found with the planned volcanoes round the crater worked out (it is not asked again). */
    private boolean fateFinal;
    /**
     * Whether this flow is a Vulcanian eruption's dome (round 399, {@code EruptionLava.Crater#DOME}): its lake is kept
     * under a lid (a live volcano's too), mostly closed from the start ({@link
     * com.jeladastudios.ftsgeology.volcano.lava.LakeRule#domeAge}).
     */
    boolean dome;

    /**
     * Finds the crater lake's fate (round 395, {@link com.jeladastudios.ftsgeology.volcano.lava.LakeRule}): by the
     * planned volcano's seeded activity once its cell is worked out (a cell not worked out yet is queued, and the fate
     * asked again from {@link #lookAtLake}), meanwhile by a volcano core's, or by the crater's seed. Until it is final the
     * lake is kept, so that its columns stay its face; a lake found to be an extinct volcano's sets when the flow ends.
     */
    void resolveFate() {
        if (fateFinal || pit == null || !pit.moved) return;
        long fate0 = System.nanoTime();
        boolean ready = LavaCraters.plannedReady(level, pit.x, pit.z);
        // The planned volcano answers with its chunk unloaded too; a command's core only from loaded chunks, so with the
        // vent's chunk away and no answer the fate is not taken as final by the crater's seed.
        VolcanoActivity a = LavaCraters.activityAt(level, pit.x, pit.z);
        if (a == null && !Loaded.chunk(level, pit.x >> 4, pit.z >> 4)) ready = false;
        byte fate = com.jeladastudios.ftsgeology.volcano.lava.LakeRule.fate(a, LakeLook.permanent(pit.x, pit.z, level.getSeed()));
        // A dome crusts over whatever its volcano's activity: a plug of stiff lava, not an open lake (round 399).
        if (dome && fate == com.jeladastudios.ftsgeology.volcano.lava.LakeRule.MOLTEN) fate = com.jeladastudios.ftsgeology.volcano.lava.LakeRule.LID;
        if (!ready && !com.jeladastudios.ftsgeology.volcano.lava.LakeRule.kept(fate)) {
            fate = com.jeladastudios.ftsgeology.volcano.lava.LakeRule.LID;
        }
        boolean changed = fate != lakeFate || a != lakeActivity;
        boolean wasKept = permanentLake;
        lakeActivity = a;
        lakeFate = fate;
        permanentLake = !handedOff && com.jeladastudios.ftsgeology.volcano.lava.LakeRule.kept(fate);
        fateFinal = ready;
        // Found extinct late, while the flow still runs or finishes: the columns already frozen as the lake's face set.
        if (wasKept && !permanentLake && !handedOff && lakeKept < 0) setLakeColumns();
        if (changed || ready) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("LAVA_LAKEFATE vent {},{} activity={} fate={} final={} in {} ms",
                pit.x, pit.z, lakeActivity, fateName(), fateFinal, String.format(java.util.Locale.ROOT, "%.2f",
                        (System.nanoTime() - fate0) / 1e6));
    }

    /** A kept lake's columns set after all (its fate was found extinct late): written as rock, as a taken-over lake's are. */
    private void setLakeColumns() {
        for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
            Col c = en.getValue();
            if (!c.lake || c.given) continue;
            c.lake = false;
            c.wantStage = ROCK;
            c.wantT = Math.max(c.wantT, c.baseE + 8);
            queue(kx(en.getLongKey()), kz(en.getLongKey()), c, true);
        }
    }
    /**
     * Lake columns written as rock while the lake is kept (round 395, for the test): by the cooling rule before the
     * column joined the lake's face, and kept columns handed over shown as rock.
     */
    int lakeRockLive, lakeRockLost;
    /**
     * The columns of old lakes, and of a crater's vanilla lava, this flow took in as melt ({@link #takeIn}, round 407):
     * they are the lake's for as long as the flow keeps one, never set into rock and never the cooling rule's.
     */
    private final LongOpenHashSet adopted = new LongOpenHashSet();
    /** The old lakes' distances to the shore: {@link #lakeEdges} is worked out anew with every look at the face. */
    private final it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap oldEdges = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();

    /**
     * Takes in the lakes let go to this flow ({@link LavaLakes#release}) as the melt they are, each column from its bed
     * to its face (round 407; before, the new lava was poured on the lake's face as on ground, and a crust drifting on
     * it was blown up as a lid). With no pit at its vent (a pool too shallow for one) the lake's fate, drift and seed
     * stay the old one's; in a pit they are the crater's, as {@link #resolveFate} finds them.
     */
    private void takeLakes(java.util.List<LavaLakes.Lake> lakes) {
        int n = 0;
        for (LavaLakes.Lake k : lakes) {
            for (int i = 0; i < k.tops.length; i++) {
                long p = k.tops[i];
                if (p == Long.MIN_VALUE) continue;
                int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
                int layers = 8, stage = HOT;
                if (Loaded.chunk(level, x >> 4, z >> 4)) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (!s.is(ModBlocks.MOLTEN_LAVA.get())) continue; // dug or built over since
                    layers = s.getValue(MoltenLavaBlock.LAYERS);
                    stage = s.getValue(MoltenLavaBlock.STAGE);
                }
                takeIn(x, z, LavaLakes.bed(level, m, k, i), y * 8 + layers, stage);
                oldEdges.put(key(x, z), k.edge[i]);
                n++;
            }
        }
        if (n == 0) return;
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                "LAVA_LAKETAKEN vent %d,%d: %d columns of %d kept lakes taken in as melt, %.0f m3", ventX, ventZ, n, lakes.size(),
                grid.inherited()));
        if (pit != null && pit.moved) return;
        LavaLakes.Lake k = lakes.get(0);
        permanentLake = true;
        lakeFate = k.fate;
        fateFinal = true;
        lakeSeed = k.seed;
        lakeDirX = k.dirX;
        lakeDirZ = k.dirZ;
    }

    /** The lake's seed and the way its plates drift: from the vent towards the rim's notch. */
    private long lakeSeed;
    private double lakeDirX = 1.0, lakeDirZ;
    /** The look of each column of the lake now ({@link LakeLook}), and its distance to the shore; and when found. */
    private final it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap lakeLooks = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();
    private final it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap lakeEdges = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();
    /**
     * Half the long range below zero, as {@link #windAt}: {@code now - Long.MIN_VALUE} overflows to a negative number,
     * so the face was never looked at, no column was ever the lake's, and the molten crater lake set into rock by the
     * cooling rule (round 394's open fault, found in round 395).
     */
    private long lakeAt = Long.MIN_VALUE / 2;
    /** Game ticks between two looks at the lake's face. */
    private static final int LAKE_EVERY = 40;

    /**
     * Whether column {@code (x, z)} is part of the crater's lake ({@link com.jeladastudios.ftsgeology.volcano.lava.LakeRule#pond}):
     * in the flow and in the pit: the cone's outer flank lies lower still, and lava that ran down it was taken for the
     * lake's and never set (round 407). The depth asked is the model's own and not only what is shown: a column at the
     * sheet's edge is shown thinned to two eighths ({@link ShowRule#taper}), so by its shown depth it was never the
     * lake's, never lifted with it, and stayed a hole at the old floor along the shore while the lake rose blocks over it.
     */
    private boolean pond(int x, int z, double spillE) {
        Col c = cols.get(key(x, z));
        if (c == null || !pit.has(x, z)) return false;
        double h = grid.thickness(x, z) + grid.deposit(x, z);
        int e = Math.max(c.wantT - c.baseE, h > 0 ? eighths(h + pondLift(x, z, h)) : 0);
        return com.jeladastudios.ftsgeology.volcano.lava.LakeRule.pond(c.y0 * 8 + c.baseE, e, spillE);
    }

    /**
     * Every {@link #LAKE_EVERY} ticks: the face of the crater's lake ({@link LakeLook}) for each of its columns, the
     * plates drifted on; a molten lake's columns that have frozen in the model are queued again where their look moved.
     */
    private void lookAtLake() {
        long now = level.getGameTime();
        if (pit == null || !pit.moved || now - lakeAt < LAKE_EVERY) return;
        lakeAt = now;
        if (!fateFinal) resolveFate();
        lakeLooks.clear();
        lakeEdges.clear();
        double spillE = pit.spill / pitEighthM;
        int r0 = pit.searched();
        // The lake's columns, then each one's distance to its shore by layers out from the shore (round 399, Y4): the
        // rim may now be six columns wide, and a ring search that far round every column cost 3.5 times as much.
        it.unimi.dsi.fastutil.longs.LongOpenHashSet lake = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int dz = -r0; dz <= r0; dz++) {
            for (int dx = -r0; dx <= r0; dx++) {
                if (pond(ventX + dx, ventZ + dz, spillE)) lake.add(key(ventX + dx, ventZ + dz));
            }
        }
        it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap dist = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();
        it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue ring = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
        for (it.unimi.dsi.fastutil.longs.LongIterator it = lake.iterator(); it.hasNext(); ) {
            long k = it.nextLong();
            int x = kx(k), z = kz(k);
            shore:
            for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                    if (!lake.contains(key(x + i, z + j))) {
                        dist.put(k, (byte) 1);
                        ring.enqueue(k);
                        break shore;
                    }
                }
            }
        }
        while (!ring.isEmpty()) {
            long k = ring.dequeueLong();
            int d = dist.get(k);
            if (d >= LakeLook.SHORE_MOST) continue;
            int x = kx(k), z = kz(k);
            for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                    long n = key(x + i, z + j);
                    if (lake.contains(n) && !dist.containsKey(n)) {
                        dist.put(n, (byte) (d + 1));
                        ring.enqueue(n);
                    }
                }
            }
        }
        for (int dz = -r0; dz <= r0; dz++) {
            for (int dx = -r0; dx <= r0; dx++) {
                int x = ventX + dx, z = ventZ + dz;
                if (!lake.contains(key(x, z))) continue;
                int edge = dist.getOrDefault(key(x, z), (byte) (LakeLook.SHORE_MOST + 1));
                long k = key(x, z);
                byte look = (byte) LakeLook.look(x, z, ventX, ventZ, now / 20.0, lakeDirX, lakeDirZ, edge, lakeSeed,
                        LakeLook.rimFor(rimColumns));
                // A dome is crust as it rises, but for its middle (round 399).
                if (dome) look = (byte) com.jeladastudios.ftsgeology.volcano.lava.LakeRule.look(
                        com.jeladastudios.ftsgeology.volcano.lava.LakeRule.LID, look, x, z, edge,
                        com.jeladastudios.ftsgeology.volcano.lava.LakeRule.domeAge(), lakeSeed);
                if (look != OPEN && !bright.isEmpty() && stillBright(x, z, k)) look = OPEN;
                look = breaking(x, z, k, edge, now, look);
                lakeLooks.put(k, look);
                lakeEdges.put(k, (byte) edge);
                Col c = cols.get(k);
                if (c.lake && c.wantStage != look) {
                    c.wantStage = look;
                    queueStage(x, z, c);
                }
            }
        }
    }

    /** The crust state a lake column is drawn with by the client, for its look; -1 for a column not in the lake. */
    private int lakeCrustQ(int x, int z) {
        long k = key(x, z);
        if (!lakeLooks.containsKey(k)) return -1;
        byte look = lakeLooks.get(k);
        return look == OPEN ? 0 : look == CRUSTED ? 170 : 255;
    }

    /**
     * Hands a molten lake's columns to {@link LavaLakes} as the flow ends; with {@code asItStands} (the server stops,
     * round 406) those still molten in the model too.
     */
    private void keepLake(boolean asItStands) {
        it.unimi.dsi.fastutil.longs.LongArrayList tops = new it.unimi.dsi.fastutil.longs.LongArrayList();
        it.unimi.dsi.fastutil.bytes.ByteArrayList edges = new it.unimi.dsi.fastutil.bytes.ByteArrayList();
        it.unimi.dsi.fastutil.ints.IntArrayList beds = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
            Col c = en.getValue();
            int x = kx(en.getLongKey()), z = kz(en.getLongKey());
            if (c.given || !(c.lake || asItStands && keptLakeCol(x, z)) || c.shownT <= c.baseE) continue;
            if (c.shownStage == ROCK) {
                lakeRockLost++;
                continue;
            }
            tops.add(BlockPos.asLong(x, c.y0 + topIndex(c.shownT), z));
            beds.add(c.y0 * 8 + c.baseE);
            edges.add(lakeEdges.getOrDefault(en.getLongKey(),
                    oldEdges.getOrDefault(en.getLongKey(), (byte) (LakeLook.SHORE_MOST + 1))));
        }
        LavaLakes.add(level, ventX, ventZ, lakeDirX, lakeDirZ, lakeSeed, tops.toLongArray(), edges.toByteArray(), beds.toIntArray(), lakeFate,
                dome ? com.jeladastudios.ftsgeology.volcano.lava.LakeRule.domeAge() : 0L);
        lakeKept = tops.size();
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("LAVA_LAKEKEPT vent {},{} fate={} activity={} columns={} lost_as_rock={} rock_before_face={}",
                ventX, ventZ, fateName(), lakeActivity, lakeKept, lakeRockLost, lakeRockLive);
    }

    /** Columns handed to {@link LavaLakes} as a molten lake; -1 before it is handed over. */
    int lakeKept = -1;

    /** Whether every column of the kept lake has been written as the lake's face (none waits in a queue). */
    private boolean lakeWritten() {
        for (Col c : cols.values()) {
            if (c.lake && (c.queued || c.stageQueued)) return false;
        }
        return true;
    }

    /** The lake's fate for the logs: molten, lid, sets, or none outside a crater. */
    String fateName() {
        if ((pit == null || !pit.moved) && !permanentLake) return "none";
        return lakeFate == com.jeladastudios.ftsgeology.volcano.lava.LakeRule.MOLTEN ? "molten"
                : lakeFate == com.jeladastudios.ftsgeology.volcano.lava.LakeRule.LID ? "lid" : "sets";
    }

    /**
     * Whether column {@code (x, z)} is the kept lake's (round 395): on its face as last looked at, or in the pond by its
     * depth now. The face is looked at only every {@link #LAKE_EVERY} ticks; a column that filled in between is the
     * lake's all the same, and never shown as the cooling rule's rock.
     */
    private boolean keptLakeCol(int x, int z) {
        if (!permanentLake) return false;
        if (adopted.contains(key(x, z))) return true;
        if (pit == null || !pit.moved) return false;
        return lakeLooks.containsKey(key(x, z)) || pond(x, z, pit.spill / pitEighthM);
    }

    /**
     * A crater floor's block that is a lid of an old lake: what a lava flow sets into, or molten lava crusted over
     * (round 378: a lake whose flow was let go before it set, or a lasting lake's plates).
     */
    static boolean lidRock(BlockState s) {
        if (s.is(ModBlocks.MOLTEN_LAVA.get())) return s.getValue(MoltenLavaBlock.STAGE) != MoltenLavaBlock.OPEN;
        return s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.MAGMA_BLOCK)
                || s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || s.is(ModBlocks.BASALT_LAYER.get());
    }

    /**
     * Blows apart a crusted lid over an old lava lake round a new vent at {@code (vx, vz)} (round 375): where most of
     * the floor within {@link LidRule#RING} columns of the vent is set lava or crusted molten lava, and about as high as
     * the vent's own top (a lake's face, {@link LidRule#blows}), and there is a lake under it (the vent went to a pit's
     * floor, a lake or a live flow was taken over, or the ring is still molten under its crust: a flat basalt plain is
     * no lid), the gas and the rising lava under it burst it. The
     * lid's top block (two over the vent) is taken from a seeded three in four of the columns within three of the vent,
     * and as many bombs (sixteen at most) are thrown out of the crater, {@code craterR} columns round, by the eruptions'
     * own bomb path ({@link VolcanoEruption#throwBomb}), with a bang and a spray of lava. Returns the blocks taken; 0
     * where the floor is no lid. A column a running flow answers for is left alone.
     */
    private static int blowLid(ServerLevel level, int vx, int vz, int craterR, boolean pitMoved, boolean lake) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        if (!Loaded.near(level, vx, vz, LidRule.RING + 1)) return 0;
        int ventTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, vx, vz) - 1;
        int lid = 0, flat = 0, all = 0, crusted = 0;
        int r = LidRule.RING;
        int[] tops = new int[(2 * r + 1) * (2 * r + 1)];
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz > r * r) continue;
                int x = vx + dx, z = vz + dz;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                all++;
                BlockState top = level.getBlockState(m.set(x, y, z));
                if (lidRock(top)) lid++;
                if (top.is(ModBlocks.MOLTEN_LAVA.get()) && top.getValue(MoltenLavaBlock.STAGE) != MoltenLavaBlock.OPEN) crusted++;
                if (Math.abs(y - ventTop) <= LidRule.FLAT) flat++;
                tops[all - 1] = y;
            }
        }
        // Flat about the ring's own median face as well (round 389): the vent's top may stand off the lake's face.
        flat = Math.max(flat, LidRule.flatAboutMedian(tops, all));
        boolean blows = LidRule.blows(lid, flat, all, crusted, pitMoved, lake);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("LAVA_LID at {},{}: {} of {} columns lid, {} flat, {} crusted, "
                + "pit={} lake={}, blows={}", vx, vz, lid, all, flat, crusted, pitMoved, lake, blows);
        if (!blows) return 0;
        int taken = 0, topY = Integer.MIN_VALUE;
        for (int dz = -3; dz <= 3; dz++) {
            for (int dx = -3; dx <= 3; dx++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > 9) continue;
                int x = vx + dx, z = vz + dz;
                if (LavaFlows.owns(level, x, z)) continue;
                long h = (long) x * 0x9E3779B97F4A7C15L ^ (long) z * 0xC2B2AE3D27D4EB4FL ^ level.getGameTime();
                h ^= h >>> 29;
                h *= 0xBF58476D1CE4E5B9L;
                if (((h >>> 11) & 3) == 0) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                topY = Math.max(topY, y);
                for (int k = 0; k < (d2 <= 2 ? 2 : 1); k++) {
                    m.set(x, y - k, z);
                    BlockState s = level.getBlockState(m);
                    if (!lidRock(s) || PlayerBuilt.contains(level, m)) break;
                    level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    taken++;
                }
            }
        }
        if (taken == 0) return 0;
        throwLid(level, vx, topY, vz, craterR, taken);
        return taken;
    }

    /** A burst lid's bombs (sixteen at most, by the server's setting), its bang and its spray of lava. */
    private static void throwLid(ServerLevel level, int vx, int topY, int vz, int craterR, int taken) {
        BlockPos summit = new BlockPos(vx, topY, vz);
        int bombs = com.jeladastudios.ftsgeology.volcano.lava.EruptionLava.bombShare(Math.min(16, taken),
                com.jeladastudios.ftsgeology.config.GeyserConfig.VOLCANO_BOMBS_PER_ERUPTION.get(), 16);
        for (int i = 0; i < bombs; i++) VolcanoEruption.throwBomb(level, summit, 0, craterR);
        level.playSound(null, summit, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS,
                4.0F, 0.7F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER, vx + 0.5, topY + 1.0, vz + 0.5,
                1, 0, 0, 0, 0);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LAVA, vx + 0.5, topY + 1.0, vz + 0.5,
                40, 2.0, 0.5, 2.0, 0.0);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, vx + 0.5, topY + 1.5, vz + 0.5,
                30, 2.0, 1.0, 2.0, 0.05);
    }

    private double pitEighthM;

    /** The radius of the crater this flow poured into, blocks, or half a block round a vent with no crater. */
    double craterRadius() {
        return pit != null && pit.moved ? Math.max(1.0, Math.sqrt(pit.columns / Math.PI)) : 0.5;
    }

    /**
     * The eighths of spatter and scoria this flow's fountains threw round its vent ({@link
     * com.jeladastudios.ftsgeology.volcano.lava.ConeRule#SPATTER_SHARE} of the lava it poured), for its cone.
     */
    double spatterEighths() {
        double perEighth = eighthM * 8.0 * eighthM * 8.0 * eighthM;
        return perEighth > 0 ? com.jeladastudios.ftsgeology.volcano.lava.ConeRule.SPATTER_SHARE
                * Math.max(0.0, grid.emitted() - grid.inherited() - spattered) / perEighth : 0.0;
    }

    /** The melt the crater held when the eruption that feeds the flow now began, m3. */
    private double heldAtStart;

    /** What the pit holds up to its spill level, m3; 0 with no pit. */
    double pitHoldM3() {
        if (pit == null) return 0.0;
        double mpb = pitEighthM * 8.0;
        return pit.hold * mpb * mpb;
    }

    /** The flow's whole effusion, m3. */
    double totalPour() {
        return curve.volumeTo(curve.tEnd);
    }

    /**
     * Game seconds from the start until the vent has poured what the pit holds, when it should begin to spill; NaN
     * when the whole flow pours less. The lava set in the pit as it fills stays in it, so this is near.
     */
    double pitFillGameSeconds() {
        double t = curve.timeToPour(Math.max(0.0, pitHoldM3() - heldAtStart));
        return Double.isNaN(t) ? Double.NaN : t / modelPerGameSecond;
    }

    /** The pit's spill level, the top of its rim's lowest notch, in blocks; NaN with no pit. */
    double pitSpillBlocks() {
        return pit == null ? Double.NaN : pit.spill / (8.0 * pitEighthM);
    }

    /**
     * Where the lava stands in the pit it started in, for the status command: the vent column's surface, the rim's
     * notch and what stands on it, in blocks, and how far the lava reaches from the vent; or null with no pit.
     */
    /** Small ponds and the step curtains, for the status (round 400). */
    String waterStatus() {
        return String.format(java.util.Locale.ROOT,
                "LAVA_WATER vent %d,%d ponds small=%d large=%d looks=%d pondCols=%d waterSet=%d curtains=%d opened=%d set=%d",
                ventX, ventZ, pondsSmall, pondsLarge, pondLooks, pondCols, waterQuenched, curtains.size(), curtainsOpened, curtainsSet);
    }

    String pondStatus() {
        if (pit == null || !pit.moved) return null;
        Col v = cols.get(key(ventX, ventZ));
        Col n = cols.get(key(pit.notchX, pit.notchZ));
        double surface = v == null ? Double.NaN : (v.y0 * 8 + Math.max(v.shownT, v.wantT)) / 8.0;
        int notchLava = n == null ? 0 : Math.max(0, Math.max(n.shownT, n.wantT) - n.baseE);
        double spill = pit.spill / (8.0 * pitEighthM);
        return String.format(java.util.Locale.ROOT,
                "LAVA_POND vent %d,%d surface=%.3f floor=%.3f spill=%.3f overSpill=%+.3f notch %d,%d lava=%d eighths reach=%d",
                ventX, ventZ, surface, pit.floor / (8.0 * pitEighthM), spill, surface - spill, pit.notchX, pit.notchZ,
                notchLava, reach());
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static int kx(long k) {
        return (int) (k >> 32);
    }

    private static int kz(long k) {
        return (int) k;
    }

    /** Whether this flow still answers for a column: it has read it and not yet written its rock. */
    boolean owns(int x, int z) {
        Col c = cols.get(key(x, z));
        return c != null && !c.finalDone;
    }

    /**
     * A player took a molten block of a column away (round 385, {@link MoltenLavaBlock.Owner#broken}): the column is
     * written again as the model has it, after the stage queue's hold, every block compared with the world's.
     */
    void broken(int x, int z) {
        Col c = cols.get(key(x, z));
        if (c == null || c.given || !c.written || c.finalDone) return;
        c.recheck = true;
        queueStage(x, z, c);
    }

    /**
     * A dry column's ground went lower since the model read it (round 385, {@link LavaTouch}: the snow that was its
     * ground melted beside the lava): read again, so that lava running into the hollow lies on what is there now and
     * is never written over air. Only a column with no lava of this flow's yet, molten or set, and none waiting.
     */
    void reground(int x, int z) {
        long k = key(x, z);
        Col c = cols.get(k);
        if (c == null || c.written || c.everLava || c.queued || c.stageQueued || c.given) return;
        cols.remove(k);
        if (!grid.reground(x, z)) {
            cols.put(k, c);
        } else {
            regrounds++;
        }
    }

    /** Whether this flow has lava at a column, written, set or waiting to be written. */
    boolean holdsLava(int x, int z) {
        Col c = cols.get(key(x, z));
        return c != null && (c.written || c.everLava || c.queued || c.stageQueued);
    }

    /**
     * Whether a column has shown lava. One written as bare ground has not: a film came over it and set into nothing
     * (round 409; {@link #holdsLava} takes it for lava, and it kept its grass, a green block alone in the flow).
     */
    boolean hadLava(int x, int z) {
        Col c = cols.get(key(x, z));
        return c != null && (c.everLava || c.written && c.shownT > c.baseE);
    }

    /** Whether lava only waits to be written at a column that has none to show yet: it may yet run off without. */
    boolean awaitsLava(int x, int z) {
        Col c = cols.get(key(x, z));
        return c != null && !c.everLava && (c.queued || c.stageQueued);
    }

    /** Columns read again since the flow started because their ground melted ({@link #reground}). */
    long regrounds;

    /** Whether a column shows molten lava now (written, not yet rock): what {@link LavaTouch} asks of a source. */
    boolean molten(long k) {
        Col c = cols.get(k);
        return c != null && c.written && c.shownStage != ROCK && c.shownT > c.baseE;
    }

    /** The highest block of lava a column shows, or the block under its ground's top where it shows none. */
    int lavaTop(int x, int z) {
        Col c = cols.get(key(x, z));
        return c == null ? Integer.MIN_VALUE : c.y0 + topIndex(c.shownT);
    }

    /** The half step a dry column was read on was scorched (round 406): it is the scorched slab the lava comes onto. */
    void stepScorched(int x, int z, BlockState now) {
        Col c = cols.get(key(x, z));
        if (c != null && c.baseState != null && halfStep(c.baseState) && halfStep(now)) c.baseState = now;
    }

    /** The first block over the ground the model reads at a column, or the lowest there is where it has read none. */
    int groundTop(int x, int z) {
        Col c = cols.get(key(x, z));
        return c == null ? Integer.MIN_VALUE : c.y0;
    }

    // ------------------------------------------------------------------ the ground

    /** The model's ground at a column, metres; NaN where lava does not go (see the class comment). */
    private double ground(int x, int z) {
        long k = key(x, z);
        Col have = cols.get(k);
        if (have != null) return (have.y0 * 8.0 + have.baseE) * eighthM;
        // Further than lava may run (lavaReachBlocks): a wall, as water is.
        if (past(x, z, 1.0)) {
            beyond.add(k);
            return Double.NaN;
        }
        // A column another running flow has read and not yet set into rock is a wall: one flow writes a column at a
        // time, so neither builds on the other's molten blocks or clears them.
        // It is asked again once no flow answers for it (review of round 378): a flow taken over writes its rock over
        // the next seconds, and the new one must not stay walled in by it.
        if (LavaFlows.ownsOther(level, x, z, this)) {
            walled.add(k);
            return Double.NaN;
        }
        if (!Loaded.chunk(level, x >> 4, z >> 4)) {
            waiting.add(k);
            return Double.NaN;
        }
        Col c = readColumn(level, m, x, z);
        if (c == null) {
            // A small shallow pond (round 400): its face is ground to the lava, which fills it as it comes.
            int face = pondFace(x, z);
            if (face == Integer.MIN_VALUE) {
                if (wet.size() < WET_MOST && !level.getFluidState(m.set(x,
                        level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z)).isEmpty()) wet.add(k);
                return Double.NaN;
            }
            c = new Col(face + 1, 0, null);
            pondCols++;
        }
        cols.put(k, c);
        return (c.y0 * 8.0 + c.baseE) * eighthM;
    }

    // ------------------------------------------------------------------ small ponds (round 400)

    /**
     * Lava into a small pond (round 400, the owner's L4: the pool was only ringed with basalt and its water stayed).
     * Lava that runs into a small shallow pond boils its water and goes on into it: its front is chilled at once into
     * lobes with a glassy, broken rind (pillow lava and the glassy rubble of a lava delta, as on every Hawaiian ocean
     * entry), which build out from the shore until the pond is filled, under a cloud of steam. In the game the water of
     * such a pond is ground to the flow at its face: the lava runs on over it as over the land round it, and as each
     * column's first lava comes the water under it is set to that rubble, basalt with one block in four obsidian,
     * with a burst of steam ({@link #quenchUnder}); so the pond fills column by column as far as the lava goes, and no
     * water is left under the lava or hangs over a hole. A large body of water, a deep one, flowing water or a river
     * stays a wall: the lava stops at its shore, its rind set by the water ({@link LavaTouch}), as before. The rubble
     * comes from nothing: a delta's glassy rubble swells to far more than the lava that made it, and the model's lava
     * stays as it is.
     *
     * <p>Which water is a small pond: still water whose face, the same level throughout, spans no more than
     * {@link #POND_MOST} columns and is nowhere more than {@link #POND_DEEPEST} blocks deep, all of it in chunks in
     * memory, none of it placed by a player, its floor and shore not laid by one and no farmland on its shore (a pool,
     * an aquarium, a field's water stays; lavaFillsPonds off keeps every pond a wall). Looked at once for each pond, the first time the model asks for the
     * ground of one of its columns; at most {@link #POND_LOOKS} ponds a flow.</p>
     */
    static final int POND_MOST = 256, POND_DEEPEST = 4, POND_LOOKS = 16;
    /** Pond faces looked at: the face's y for a small pond's column, {@link #NOT_POND} for any other water looked at. */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap pondFaces = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final int NOT_POND = Integer.MIN_VALUE;
    int pondLooks, pondCols, pondsSmall, pondsLarge;

    /** The y of a small pond's face at a column, or {@code Integer.MIN_VALUE} where it is none. */
    private int pondFace(int x, int z) {
        long k = key(x, z);
        if (pondFaces.containsKey(k)) return pondFaces.get(k);
        if (pondLooks >= POND_LOOKS || !com.jeladastudios.ftsgeology.config.GeyserConfig.LAVA_FILLS_PONDS.get()) return NOT_POND;
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        int face = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockState top = level.getBlockState(q.set(x, face, z));
        // A frozen pond's ice is its face: the lava melts it as it comes.
        boolean iced = top.is(Blocks.ICE) && stillWater(level.getBlockState(q.set(x, face - 1, z)));
        if (!(iced || stillWater(top)) || !level.getBlockState(q.set(x, face + 1, z)).isAir()) {
            return NOT_POND;
        }
        pondLooks++;
        // The face, column by column out from here, to its shore or till it is too large.
        it.unimi.dsi.fastutil.longs.LongArrayList seen = new it.unimi.dsi.fastutil.longs.LongArrayList();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet in = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue open = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
        open.enqueue(k);
        in.add(k);
        boolean small = true, known = false;
        while (!open.isEmpty()) {
            long c = open.dequeueLong();
            int cx = kx(c), cz = kz(c);
            seen.add(c);
            if (pondFaces.containsKey(c)) {
                // The rest of a water looked at before (round 406): its answer holds here too, and this is no new look.
                // Before, the front along a lake's shore used up every look of the flow on that one lake, and the
                // small pond farther down stayed a wall.
                small = pondFaces.get(c) == face;
                known = true;
                break;
            }
            if (seen.size() > POND_MOST || !Loaded.chunk(level, cx >> 4, cz >> 4)) {
                small = false;
                break;
            }
            int depth = 0;
            int y0 = level.getBlockState(q.set(cx, face, cz)).is(Blocks.ICE) ? face - 1 : face;
            for (int y = y0; depth <= POND_DEEPEST; y--, depth++) {
                BlockState w = level.getBlockState(q.set(cx, y, cz));
                if (!w.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                    // The pond's floor: a floor a player laid is a pool, never filled (review of round 400).
                    if (PlayerBuilt.contains(level, q)) depth = POND_DEEPEST + 1;
                    break;
                }
                if (!stillWater(w) || PlayerBuilt.contains(level, q)) {
                    depth = POND_DEEPEST + 1;
                    break;
                }
            }
            if (depth > POND_DEEPEST) {
                small = false;
                break;
            }
            for (int d = 0; d < 4; d++) {
                int nx = cx + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = cz + (d == 2 ? 1 : d == 3 ? -1 : 0);
                long n = key(nx, nz);
                if (in.contains(n)) continue;
                if (!Loaded.chunk(level, nx >> 4, nz >> 4)) {
                    small = false;
                    break;
                }
                BlockState ns = level.getBlockState(q.set(nx, face, nz));
                if (!ns.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && !ns.is(Blocks.ICE)) {
                    // Its shore: a wall a player built (a pool, an aquarium) or a field's farmland keeps the water
                    // (review of round 400).
                    if (ns.is(Blocks.FARMLAND) || PlayerBuilt.contains(level, q)) {
                        small = false;
                        break;
                    }
                    continue;
                }
                in.add(n);
                open.enqueue(n);
            }
            if (!small) break;
        }
        int verdict = small ? face : NOT_POND;
        if (known) pondLooks--;
        else if (small) pondsSmall++;
        else pondsLarge++;
        // Every column looked at keeps the verdict, so that the next column of a large lake asks no more.
        for (long c : in) pondFaces.put(c, verdict);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("lava flow at {}, {}: water at {}, {} face {} is {} ({} columns looked at)",
                ventX, ventZ, x, z, face, small ? "a small pond, filled as the lava comes" : "no small pond, a wall", seen.size());
        return verdict;
    }

    /** Still vanilla water: a source block of water, not flowing water nor a river's own fluid. */
    private static boolean stillWater(BlockState s) {
        net.minecraft.world.level.material.FluidState f = s.getFluidState();
        return f.is(net.minecraft.tags.FluidTags.WATER) && f.isSource()
                && f.getType() == net.minecraft.world.level.material.Fluids.WATER;
    }

    /**
     * A column's ground as the model reads it (see the class comment), or null where it has none. Vanilla lava, a
     * crater's lava lake, is no ground: the way down goes through it to the rock under it, and the flow's own lava
     * takes its place when it is written (round 355: a crater's lake was a wall before, so lava started in a crater
     * could not fill it).
     */
    private static Col readColumn(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int floor = Math.max(level.getMinBuildHeight(), y - GROUND_DEPTH);
        for (; y >= floor; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (s.is(Blocks.LAVA)) continue;
            // Open molten lava hands out a fluid (round 391) and is read as the layers it is, as before.
            if (!s.getFluidState().isEmpty() && !s.is(ModBlocks.MOLTEN_LAVA.get())) return null;
            // A frozen pond is water to the lava (round 394, round 2, T8): its ice melts where the lava comes
            // (LavaTouch), and a flow read the ice as ground, ran onto it and set its rock over the water.
            if (s.is(Blocks.ICE)) {
                boolean pond = level.getBlockState(m.set(x, y - 1, z)).getFluidState().is(net.minecraft.tags.FluidTags.WATER);
                m.set(x, y, z);
                if (pond) return null;
            }
            // A fumarole's chimney (round 400, the owner's L8): the lava goes round it, as round a trunk, and never
            // climbs onto its cap, placed or natural.
            if (s.is(ModBlocks.STEAM_VENT.get())) return null;
            boolean built = PlayerBuilt.contains(level, m);
            if (!built) {
                if (s.is(BlockTags.LOGS)) return null;
                if (TerrainProbe.isTreePart(s) || TerrainProbe.isVegetation(s) || s.is(Blocks.SNOW)) continue;
                // A few layers of ash are cover as snow is (round 416): read as a whole block of ground, the lava lay
                // on air over them. A block of it and more is ground.
                if (s.is(ModBlocks.VOLCANIC_ASH.get())
                        && s.getValue(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS) < 8) continue;
            }
            // Something a player put on the ground there (round 406: a field, a torch, a rail, a carpet), low enough for
            // the search to have passed it by: the lava goes round it as round a wall. Before, it was led over the
            // column, could not write its lowest block where the thing stood, and hung over it.
            BlockState on = level.getBlockState(m.set(x, y + 1, z));
            boolean thing = !on.isAir() && !on.is(Blocks.LAVA) && !on.is(ModBlocks.MOLTEN_LAVA.get()) && PlayerBuilt.contains(level, m);
            m.set(x, y, z);
            if (thing) return null;
            // A half step (round 402): ground half a block high, the slab the column's partial block.
            if (!built && halfStep(s)) return new Col(y, SLAB_EIGHTHS, s);
            int layers = s.is(ModBlocks.BASALT_LAYER.get()) ? s.getValue(BasaltLayerBlock.LAYERS)
                    : s.is(ModBlocks.MOLTEN_LAVA.get()) ? s.getValue(MoltenLavaBlock.LAYERS) : 8;
            return layers >= 8 || built ? new Col(y + 1, 0, null) : new Col(y, layers, s);
        }
        return null;
    }

    /** The eighths of ground a bottom half slab is to the lava. */
    static final int SLAB_EIGHTHS = 4;

    /**
     * Whether a block is a bottom half slab, dry (round 402): the half steps a Relief world lays on its slopes (grass,
     * rock, sandstone), and any other bottom slab no player placed. Read as a whole block, as before, the lava stood
     * on air half a block over the step's top, a gap under every flow that crossed a stepped slope. The slab is now the
     * column's partial block, four eighths of ground, as a partial basalt layer is: the lava is written into its place
     * from its top, buries it when it sets, and the slab comes back if the lava goes. A waterlogged slab holds water
     * and is read as water (a wall, or a small pond's face); a top or double slab is a whole block.
     */
    static boolean halfStep(BlockState s) {
        return s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock
                && s.getValue(net.minecraft.world.level.block.SlabBlock.TYPE) == net.minecraft.world.level.block.state.properties.SlabType.BOTTOM
                && s.getFluidState().isEmpty();
    }

    /**
     * The plants and snow over a half step whose place the lava takes (round 402): a column's first lava comes into the
     * slab's block, not the one over it, so a grass slab's flower stood on the lava. They go as the lava comes (a tall
     * plant's both halves); nothing a player placed.
     */
    private void clearOverStep(int x, int z, Col c) {
        for (int i = 1; i <= 2; i++) {
            BlockPos p = m.set(x, c.y0 + i, z);
            BlockState up = level.getBlockState(p);
            if (!(TerrainProbe.isVegetation(up) || up.is(Blocks.SNOW)) || PlayerBuilt.contains(level, p)) return;
            level.setBlock(p, Blocks.AIR.defaultBlockState(), FlowingFluidsRivers.airFlags(up));
            dirtied(x, c.y0 + i, z);
            blocksWritten++;
            iBlocks++;
        }
    }

    /**
     * What the melt of a column of this flow lies on, metres as {@link #ground} gives it: its own ground and the lava
     * set in it, or, in a crater's kept lake, its ground alone (what the model froze there is melt under the lake's
     * face). NaN where the flow has no melt (round 407).
     */
    private double meltBed(int x, int z) {
        Col c = cols.get(key(x, z));
        if (c == null || c.given) return Double.NaN;
        double ground = (c.y0 * 8.0 + c.baseE) * eighthM;
        if (lakeMelt(x, z, c)) return ground;
        return grid.isLive(x, z) ? ground + CoolGround.shownDepth(grid.deposit(x, z), thickScale) : Double.NaN;
    }

    /** Whether all of a column's lava, set in the model or not, is melt under a kept lake's face. */
    private boolean lakeMelt(int x, int z, Col c) {
        return c.lake || c.wantStage != ROCK && c.wantT > c.baseE && keptLakeCol(x, z);
    }

    /**
     * The ground at a column for the vent's pit search ({@link PitFloor}), metres as {@link #ground} gives it, read
     * without keeping it; NaN where there is none, where the chunk is not in memory or another flow or a kept lake
     * holds the column, but for the {@code lakes} the flow is to take over.
     */
    private static double peekGround(ServerLevel level, BlockPos.MutableBlockPos m, double eighthM, int x, int z,
                                     java.util.Collection<LavaFlow> takenOver,
                                     it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap lakes) {
        if (!Loaded.chunk(level, x >> 4, z >> 4)) return Double.NaN;
        // Under melt, a flow's or a kept lake's, the ground is what the melt lies on (round 407).
        for (LavaFlow o : takenOver) {
            double bed = o.meltBed(x, z);
            if (!Double.isNaN(bed)) return bed;
        }
        if (LavaFlows.ownsBesides(level, x, z, takenOver)) return Double.NaN;
        if (LavaLakes.owns(level, x, z)) {
            long k = LavaLakes.col(x, z);
            return lakes == null || !lakes.containsKey(k) ? Double.NaN : lakes.get(k) * eighthM;
        }
        Col c = readColumn(level, m, x, z);
        return c == null ? Double.NaN : (c.y0 * 8.0 + c.baseE) * eighthM;
    }

    // ------------------------------------------------------------------ the tick

    /**
     * One game tick of the flow in {@code budgetNanos}. The parts that must keep up go first and the model takes what
     * they leave (round 340; before, the model had a fixed 60 % and the field ran outside the budget, so a big flow
     * spent 0.66 ms a tick of a 0.5 ms budget and its clock still fell behind): the writes, held to
     * {@code lavaWritesPerTick} blocks and half the budget while the model runs; the client's field, a snapshot every
     * five ticks; then the substeps until the budget is spent, at least one slice of cells, so the flow moves on even
     * when the rest took it all.
     */
    void tick(long budgetNanos) {
        long t0 = System.nanoTime(), cpu0 = THREADS.getCurrentThreadCpuTime(), groundTook = 0L;
        long now = level.getGameTime();
        long end = t0 + budgetNanos;
        boolean running = state == State.RUNNING;
        if (running) {
            if (!waiting.isEmpty() && now % 20 == 0) retryWaiting();
            if (!walled.isEmpty() && now % 10 == 5) retryWalled();
            if (!wet.isEmpty() && now % WET_EVERY == 11) lookAtWet();
            if (!changes.isEmpty() && !grid.midSubstep()) readChanged();
            paused = !waiting.isEmpty() && !craterFills();
            if (!paused) pausedSince = Long.MIN_VALUE;
            else if (pausedSince == Long.MIN_VALUE) pausedSince = now;
        }
        long w0 = System.nanoTime();
        long b0 = iBlocks;
        if (coolAt != null) cool(now);
        // A little time for the writes whatever is left of the mod's budget (round 406): in a level that ticks after
        // others have spent it, the model moved on a slice a tick and not one block of it was written.
        writes(Math.max(running && !paused ? t0 + budgetNanos / 2 : end, t0 + WRITE_FLOOR_NANOS), now);
        worstTickBlocks = Math.max(worstTickBlocks, iBlocks - b0);
        long wt = System.nanoTime() - w0;
        iWrites += wt;
        worstWrites = Math.max(worstWrites, wt);
        long j0 = System.nanoTime();
        touch.tick(now);
        if (now % CURTAIN_EVERY == 0 && !curtains.isEmpty()) curtains(false);
        iTouch += System.nanoTime() - j0;
        long f0 = System.nanoTime();
        if (state != State.DONE) field(now);
        long fieldTook = System.nanoTime() - f0;
        fieldNanos += fieldTook;
        iField += fieldTook;
        fieldWorst = Math.max(fieldWorst, fieldTook);
        long stepNanos = 0L;
        if (state == State.RUNNING) {
            if (!paused) {
                pourClock += clock() / 20.0;
                if (evenSeconds > 0.0) grid.even(evenSeconds * clock());
                // A few substeps behind the clock is the pace of the passes, not a debt.
                if (pit != null && pit.moved) grid.keepPace(pourClock - 2.0 * perPhysics * timelapse * grid.dt());
                if ((now - started) % PHYSICS_TICKS == 0) {
                    owed += perPhysics * timelapse;
                    if (owed > MOST_OWED * perPhysics * timelapse) {
                        substepsLost += owed - MOST_OWED * perPhysics * timelapse;
                        owed = MOST_OWED * perPhysics * timelapse;
                    }
                }
                // A substep is cut where the time runs out and goes on next tick (LavaGrid.stepPart); at least one
                // slice of cells a tick, so the flow moves on even when the mod's budget is spent.
                int ran = 0;
                while (owed > 0 && (ran == 0 || System.nanoTime() < end)) {
                    long s0 = System.nanoTime();
                    boolean done = grid.stepPart(end);
                    long took = System.nanoTime() - s0;
                    stepNanos += took;
                    groundTook += grid.groundNanos();
                    physicsNanos += took;
                    ran++;
                    if (!done) break;
                    owed--;
                    substepsRun++;
                    if (!changes.isEmpty()) readChanged();
                    breakUp();
                    if (++inPhysics >= perPhysics) {
                        inPhysics = 0;
                        long r0 = System.nanoTime();
                        refresh();
                        long rt = System.nanoTime() - r0;
                        iRefresh += rt;
                        worstRefresh = Math.max(worstRefresh, rt);
                    }
                    if (!waiting.isEmpty() && !craterFills()) break;
                }
            }
            grid.drainFrozen(this::frozen);
            if (grid.time() >= ventEnd() && grid.liveCells() == 0) state = State.FINISHING;
            else if (com.jeladastudios.ftsgeology.volcano.lava.PondRule.setsNow(grid.time(), ventEnd(), grid.liveCells())) {
                // Lava ponded in a hollow or a crater: set where it lies a day after the vent stopped (PondRule).
                int set = stop(Math.round(com.jeladastudios.ftsgeology.volcano.lava.PondRule.OVER_HOURS * 3600.0 * 20.0 * timelapse / clock()));
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("LAVA_PONDSET flow at {}, {}: {} live cells set {} model h after the vent stopped",
                        ventX, ventZ, set, com.jeladastudios.ftsgeology.volcano.lava.PondRule.SET_HOURS);
            }
        }
        iSteps += stepNanos;
        worstSteps = Math.max(worstSteps, stepNanos);
        if (state == State.FINISHING) grid.drainFrozen(this::frozen);
        if (state == State.FINISHING && permanentLake && lakeKept < 0 && now % 20 == 0 && !fateFinal) {
            resolveFate();
        }
        if (state == State.FINISHING && permanentLake && lakeKept < 0 && now % 20 == 0 && lakeWritten()) {
            // The crater's lake is handed over once its own columns are written (round 395), not when the last column
            // of the flow is: lava that ran far down the cone into unloaded chunks held a dormant crater's lake back.
            keepLake(false);
        }
        if (state == State.FINISHING && frontQueue.isEmpty() && lavaQueue.isEmpty() && rockQueue.isEmpty() && stageQueue.isEmpty()
                && coolAt == null && touch.burning() == 0) {
            // Every column has its rock, laid as the flow went (round 391): nothing more is written at the end. The
            // evening-out, the drape and the scorched ring that ran here after the last column set are gone; the
            // drape is laid column by column as each sets (drapeAround).
            if (permanentLake && lakeKept < 0) keepLake(false);
            curtains(true);
            state = State.DONE;
            com.jeladastudios.ftsgeology.util.Diagnostics.info("lava flow at {}, {} set: {} riser blocks draped as it went",
                    ventX, ventZ, draped);
            if (com.jeladastudios.ftsgeology.util.Diagnostics.on()) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(coolStatus());
            // The last snapshot: the client is told the flow is done.
            field(now);
        }
        iSecSent += tickSent.size();
        iSecDrawn += tickDrawn.size();
        tickSent.clear();
        tickDrawn.clear();
        long spent = System.nanoTime() - t0;
        if (spent > Math.max(SLOW_TICK_NANOS, 2 * budgetNanos) && ticks - slowLogged >= 100) {
            slowLogged = ticks;
            // Which part of a slow tick took the time (round 395, E2): the one-off at a flow's start was put down to the
            // volcano's plan being worked out, unmeasured.
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                    "LAVA_SLOWTICK flow at %d,%d tick %d state %s: %.2f ms (writes %.2f, field %.2f, steps %.2f, new ground in them "
                            + "%.2f, rest %.2f; the thread ran for %.0f of them; the collector %d ms since the last look, blocks %d)",
                    ventX, ventZ, ticks, state, spent / 1e6, wt / 1e6, fieldTook / 1e6, stepNanos / 1e6, groundTook / 1e6,
                    (spent - wt - fieldTook - stepNanos) / 1e6, (THREADS.getCurrentThreadCpuTime() - cpu0) / 1e6, gcMillis() - gcSeen, iBlocks - b0));
        }
        if (ticks % 100 == 0) gcSeen = gcMillis();
        iTicks++;
        iTotal += spent;
        ticks++;
        tickNanos += spent;
        worstNanos = Math.max(worstNanos, spent);
        recent[recentAt] = spent;
        recentAt = (recentAt + 1) % recent.length;
    }

    /** Columns that were in unloaded chunks: read again once their chunk is in memory. */
    private void retryWaiting() {
        LongIterator it = waiting.iterator();
        while (it.hasNext()) {
            long k = it.nextLong();
            int x = kx(k), z = kz(k);
            if (!Loaded.chunk(level, x >> 4, z >> 4)) continue;
            it.remove();
            grid.unblock(x, z);
        }
    }

    /** Columns another flow answered for: read again, and lava let in, once no flow does (review of round 378). */
    private void retryWalled() {
        it.unimi.dsi.fastutil.longs.LongArrayList free = new it.unimi.dsi.fastutil.longs.LongArrayList();
        LongIterator it = walled.iterator();
        while (it.hasNext()) {
            long k = it.nextLong();
            if (LavaFlows.ownsOther(level, kx(k), kz(k), this)) continue;
            it.remove();
            free.add(k);
        }
        // After the loop: reading the ground again may wall a column once more.
        for (int i = 0; i < free.size(); i++) grid.unblock(kx(free.getLong(i)), kz(free.getLong(i)));
    }

    /**
     * A tree's trunk stood in this column and has burnt away (round 355): the model reads its ground again, so the lava
     * runs in where the trunk was a wall to it.
     */
    void groundFreed(int x, int z) {
        changed(x, z);
    }

    // ------------------------------------------------------------------ what changes in the lava's way (round 406)

    /** Columns whose blocks changed, to be read again between two substeps ({@link #readChanged}). */
    private final LongLinkedOpenHashSet changes = new LongLinkedOpenHashSet();
    /** The most columns kept to be read again, and the most read in a tick. */
    private static final int CHANGES_MOST = 4096, CHANGES_A_TICK = 64;
    /** Columns the lava was kept out of by water, asked now and then whether the water is gone. */
    private final LongLinkedOpenHashSet wet = new LongLinkedOpenHashSet();
    /** The most of them kept, how often they are asked, ticks, and how many at a time. */
    private static final int WET_MOST = 1024, WET_EVERY = 20, WET_A_LOOK = 8;
    /** Columns read again because a block there changed, and sleeping cells woken beside them. */
    long changesRead, changesWoke;

    /**
     * A block of a column changed (round 406): a wall dug through or put up, a dike blown away, a trunk burnt. The
     * ground a flow has read is kept for good, so before a dug wall went on holding the lava back, and lava ran up to a
     * new one at the height of the ground under it. The column is read again between two substeps. One the flow has
     * lava on is left: what is put onto lava is no ground of its, and its rock stands on what it was laid on.
     */
    void changed(int x, int z) {
        if (state == State.RUNNING && changes.size() < CHANGES_MOST) changes.add(key(x, z));
    }

    /** Reads the changed columns again; only between two substeps, so that no volume is on its way into one. */
    private void readChanged() {
        for (int i = 0; i < CHANGES_A_TICK && !changes.isEmpty(); i++) {
            long k = changes.removeFirstLong();
            int x = kx(k), z = kz(k);
            pondFaces.remove(k);
            noGround.remove(k);
            wet.remove(k);
            if (waiting.contains(k) || walled.contains(k) || holdsLava(x, z)) continue;
            changesRead++;
            if (cols.containsKey(k)) reground(x, z);
            else grid.unblock(x, z);
            changesWoke += grid.wakeRound(x, z);
        }
    }

    /** Asks a few of the columns water keeps the lava out of whether the water is gone: a pond drained, a bucket filled. */
    private void lookAtWet() {
        for (int i = Math.min(WET_A_LOOK, wet.size()); i > 0; i--) {
            long k = wet.removeFirstLong();
            int x = kx(k), z = kz(k);
            if (Loaded.chunk(level, x >> 4, z >> 4) && readColumn(level, m, x, z) != null) changed(x, z);
            else wet.add(k);
        }
    }

    /** How many of the columns kept out by water are asked in a tick while an island's lava builds out into the sea. */
    private static final int SHORE_A_TICK = 48;

    /**
     * Tells an island (round 409, {@link IslandLava}) of the sea's columns its molten lava stands against, some each tick
     * in their turn. The island fills them as the lava is broken up there ({@link #broken}) and says so once one stands
     * level with the sea ({@link #shoreFilled}).
     */
    void shore(IslandLava.Shore shore) {
        if (state != State.RUNNING) return;
        for (int i = Math.min(SHORE_A_TICK, wet.size()); i > 0; i--) {
            long k = wet.removeFirstLong();
            wet.add(k);
            int x = kx(k), z = kz(k);
            if ((molten(key(x + 1, z)) || molten(key(x - 1, z)) || molten(key(x, z + 1)) || molten(key(x, z - 1)))
                    && Loaded.near(level, x, z, 5)) shore.at(x, z);
        }
    }

    /** Whether a column shows molten lava. */
    boolean moltenAt(int x, int z) {
        return molten(key(x, z));
    }

    /** A column of the sea was filled to its face (round 420): the model reads it as ground and the lava runs on over it. */
    void shoreFilled(int x, int z) {
        changed(x, z);
        relight(x + 1, z);
        relight(x - 1, z);
        relight(x, z + 1);
        relight(x, z - 1);
    }

    /** The columns the sea breaks lava up at, x and z one after the other; how much more it may, and what it has, m3. */
    private int[] breaking = new int[0];
    private double toBreak, broke;
    /** The share of a block's thickness of lava that stays in a column the sea breaks up: it goes on glowing. */
    private static final double BREAK_LEAVES = 0.3;

    /**
     * Has the sea break up {@code volume} m3 at the most of the melt in these columns, evenly, as the model's clock runs
     * on. Returns what it broke since this was last asked.
     */
    double broken(int[] at, double volume) {
        breaking = at;
        toBreak = volume;
        double b = broke;
        broke = 0;
        return b;
    }

    /** Takes the melt the sea breaks up, between two substeps. */
    private void breakUp() {
        int n = breaking.length / 2;
        if (n == 0 || toBreak <= 0) return;
        double each = toBreak / n, leave = BREAK_LEAVES * com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal();
        for (int i = 0; i < n; i++) broke += grid.drain(breaking[2 * i], breaking[2 * i + 1], each, leave);
        toBreak = 0;
    }

    /** A column chilled by the sea that no longer stands beside it (round 409): fresh lava reaches its face again. */
    private void relight(int x, int z) {
        Col c = cols.get(key(x, z));
        if (c == null || !c.quenched || c.finalDone || !c.written || c.given) return;
        for (int d = 0; d < 4; d++) {
            int sx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), sz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
            // Water alone keeps it chilled: with any fluid asked, the molten lava beside it kept it so for good.
            if (level.getFluidState(m.set(sx, c.y0 - 1, sz)).is(net.minecraft.tags.FluidTags.WATER) || level.getFluidState(m.set(sx, c.y0, sz)).is(net.minecraft.tags.FluidTags.WATER)) return;
        }
        c.quenched = false;
        queue(x, z, c, false);
    }

    // ------------------------------------------------------------------ a stopped flow going cold (round 422)

    /** The columns a stop froze that still show molten lava, gathered while it freezes them; null outside a stop. */
    private it.unimi.dsi.fastutil.longs.LongArrayList stillMolten;
    /**
     * What is still to come of a stopped flow's cooling, soonest first: the time in ticks at the usual pace over the
     * column's number and what it shows then; null while nothing cools. The columns, how far the list is done, and the
     * cooling's own clock, which a timelapse runs faster.
     */
    private long[] coolAt, coolCols;
    private int coolNext;
    private double coolClock;
    /** Columns whose time came while their ground was not in memory, in their order: they set once it is back. */
    private final LongArrayFIFOQueue coolLate = new LongArrayFIFOQueue();
    /** Two steps of one column closer together than this, ticks as they pass, are one. */
    private static final int COOL_STEP = 60;
    /**
     * Columns the cooling lets into the write queues, as times the blocks a tick may set: beyond that its clock waits.
     * With all of them let in at once, the queues wrote them section by section, which is what is to be seen no more.
     */
    private static final int COOL_ROOM = 8;
    /** Without a write for so long, ticks, what waits in the queues waits for ground not in memory: it holds nothing up. */
    private static final int COOL_STUCK = 100;

    /** Whether lava of this flow, stopped, is still to go cold. */
    boolean cooling() {
        return coolAt != null;
    }

    /** Columns of a stopped flow still to go cold. */
    int coolingColumns() {
        if (coolAt == null) return 0;
        int n = 0;
        for (long k : coolCols) {
            Col c = cols.get(k);
            if (c != null && c.setting) n++;
        }
        return n;
    }

    /** Lays out the cooling of the columns a stop froze over {@code over} ticks at the usual pace ({@link CoolOrder}). */
    private void layOutCooling(long over) {
        int n = stillMolten.size();
        coolCols = stillMolten.toLongArray();
        stillMolten = null;
        if (n == 0) return;
        int[] x = new int[n], z = new int[n], thick = new int[n];
        boolean[] channel = new boolean[n];
        for (int i = 0; i < n; i++) {
            Col c = cols.get(coolCols[i]);
            x[i] = kx(coolCols[i]);
            z[i] = kz(coolCols[i]);
            thick[i] = c.setT - c.baseE;
            channel[i] = c.rock == DRAINED;
        }
        float[] share = com.jeladastudios.ftsgeology.volcano.lava.CoolOrder.shares(x, z, thick, channel, ventX, ventZ, seed);
        double step = COOL_STEP * (double) timelapse;
        long[] at = new long[3 * n];
        int k = 0;
        for (int i = 0; i < n; i++) {
            double rock = share[i] * (double) over, next = rock;
            at[k++] = coolStep(rock, i, ROCK);
            byte shown = cols.get(coolCols[i]).shownStage;
            double hot = com.jeladastudios.ftsgeology.volcano.lava.CoolOrder.CRUSTS * rock;
            if (shown < HOT && next - hot >= step) at[k++] = coolStep(next = hot, i, HOT);
            double skin = com.jeladastudios.ftsgeology.volcano.lava.CoolOrder.SKINS * rock;
            if (shown < CRUSTED && next - skin >= step) at[k++] = coolStep(skin, i, CRUSTED);
        }
        at = java.util.Arrays.copyOf(at, k);
        java.util.Arrays.sort(at);
        coolAt = at;
        coolNext = 0;
        coolClock = 0;
    }

    private static long coolStep(double at, int column, byte stage) {
        return Math.min(Integer.MAX_VALUE, (long) at) << 32 | (long) column << 2 | stage;
    }

    /**
     * One tick of a stopped flow's cooling: the columns whose time has come skin over or set, as many as the writes can
     * take. A few steps of a sorted list; the blocks go through the flow's own queues, held to its writes a tick.
     */
    private void cool(long now) {
        coolClock += timelapse;
        boolean due = coolNext < coolAt.length && (coolAt[coolNext] >>> 32) <= coolClock;
        if (due || !coolLate.isEmpty() && now % 20 == 0) {
            int room = COOL_ROOM * GeyserConfig.LAVA_WRITES_PER_TICK.get() * Math.min(4, timelapse);
            if (lastWriteAt != Long.MIN_VALUE && now - lastWriteAt < COOL_STUCK) room -= waitingColumns();
            for (int i = now % 20 == 0 ? coolLate.size() : 0; i > 0; i--) {
                long k = coolLate.dequeueLong();
                Col c = cols.get(k);
                if (c == null || c.given || !c.setting) continue;
                if (room > 0 && sectionLoaded(SectionPos.asLong(kx(k) >> 4, c.y0 >> 4, kz(k) >> 4))) {
                    set(kx(k), kz(k), c);
                    room--;
                } else {
                    coolLate.enqueue(k);
                }
            }
            for (; coolNext < coolAt.length && (coolAt[coolNext] >>> 32) <= coolClock; coolNext++) {
                if (room <= 0) {
                    // The writes are behind: the cooling waits for them, and what comes after keeps its distance.
                    coolClock = coolAt[coolNext] >>> 32;
                    break;
                }
                long k = coolCols[(int) (coolAt[coolNext] & 0xFFFFFFFFL) >>> 2];
                byte stage = (byte) (coolAt[coolNext] & 3);
                Col c = cols.get(k);
                if (c == null || c.given || !c.setting) continue;
                if (!sectionLoaded(SectionPos.asLong(kx(k) >> 4, c.y0 >> 4, kz(k) >> 4))) {
                    if (stage == ROCK) coolLate.enqueue(k);
                    continue;
                }
                if (stage == ROCK) {
                    set(kx(k), kz(k), c);
                } else {
                    c.wantStage = stage;
                    queue(kx(k), kz(k), c, false);
                }
                room--;
            }
        }
        if (coolNext < coolAt.length) {
            // Lava that only waits its turn is not left behind.
            lastWriteAt = Math.max(lastWriteAt, now - COOL_STUCK);
        } else if (coolLate.isEmpty()) {
            coolAt = null;
        }
    }

    /** A column of a stopped flow sets now: its rock is queued. */
    private void set(int x, int z, Col c) {
        c.setting = false;
        c.wantT = c.setT;
        c.wantStage = ROCK;
        queue(x, z, c, true);
    }

    /** What still cools of a stopped flow is queued as rock at once. */
    private void coolNow() {
        if (coolAt == null) return;
        for (long k : coolCols) {
            Col c = cols.get(k);
            if (c != null && c.setting && !c.given) set(kx(k), kz(k), c);
        }
        coolLate.clear();
        coolAt = null;
    }

    /**
     * Stops the vent and freezes every live cell now. Nothing flows from then on; the lava that shows is written as its
     * rock over {@code over} ticks at the usual pace, a timelapse as many times faster, from its edges in and at the
     * vent last (round 422, {@link CoolOrder}); with {@code over} 0 as fast as the writes go, also what an earlier stop
     * left cooling. Returns the cells that were live.
     */
    int stop(long over) {
        int live = grid.liveCells();
        if (over <= 0) coolNow();
        else if (state == State.RUNNING && live > 0) stillMolten = new it.unimi.dsi.fastutil.longs.LongArrayList(live);
        grid.freezeAll();
        grid.drainFrozen(this::frozen);
        if (stillMolten != null) layOutCooling(over);
        waiting.clear();
        walled.clear();
        changes.clear();
        wet.clear();
        paused = false;
        pausedSince = Long.MIN_VALUE;
        // The vent is stopped as well (round 406): with its end still ahead of a clock that no longer runs, a flow
        // stopped in ground not in memory never came to rest and held its slot.
        ventStopped = Math.min(ventStopped, grid.time());
        lastWriteAt = Math.max(lastWriteAt, level.getGameTime());
        if (state == State.RUNNING) state = State.FINISHING;
        return live;
    }

    /** Whether this flow holds one of the {@code lavaMaxFlows} slots now ({@link LidRule#holdsSlot}, round 406). */
    boolean holdsSlot(long now) {
        return LidRule.holdsSlot(resting(), pausedSince == Long.MIN_VALUE ? 0L : now - pausedSince);
    }

    /**
     * Whether this flow is left behind (round 406): paused at ground not in memory, or with only its last columns to
     * write and all of them in such ground, for {@link LidRule#LEFT_AFTER} ticks.
     */
    boolean leftBehind(long now) {
        if (state == State.RUNNING) return pausedSince != Long.MIN_VALUE && now - pausedSince >= LidRule.LEFT_AFTER;
        return state == State.FINISHING && lastWriteAt != Long.MIN_VALUE && now - lastWriteAt >= LidRule.LEFT_AFTER
                && !(frontQueue.isEmpty() && lavaQueue.isEmpty() && rockQueue.isEmpty() && stageQueue.isEmpty() && coolAt == null);
    }

    /**
     * Ends a flow left behind (round 406, {@link LidRule#letGo}): its crater's lake is handed on as it stands and the
     * flow is done; the molten blocks it wrote set on their own ({@link MoltenLavaBlock}'s orphan rule), and the rock it
     * had still to write in ground nobody is near is not written.
     */
    void leave() {
        stop(0);
        if (permanentLake && lakeKept < 0) keepLake(false);
        state = State.DONE;
        field(level.getGameTime());
    }

    /**
     * The server is stopping (round 406): a running flow is not saved, but its crater's molten lake is handed on now,
     * as {@link LavaLakes} keeps it with the world. Before, the lake was recorded only once the flow had ended, up to
     * twenty minutes after the eruption, and a world closed before that lost it: its lava set as rock.
     */
    void closing() {
        if (state != State.DONE && permanentLake && lakeKept < 0) keepLake(true);
    }

    /**
     * Whether this flow has read a column within {@code r} columns of {@code (x, z)}, not let go yet: it is in a new
     * vent's way there.
     */
    boolean readNear(int x, int z, int r) {
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz > r * r) continue;
                Col c = cols.get(key(x + dx, z + dz));
                if (c != null && !c.given) return true;
            }
        }
        return false;
    }

    /** Whether this flow's lava has lain within {@code r} columns of {@code (x, z)}: a new vent there is on it. */
    boolean lavaNear(int x, int z, int r) {
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz > r * r) continue;
                Col c = cols.get(key(x + dx, z + dz));
                if (c != null && !c.given && (c.everLava || c.wantT > c.baseE)) return true;
            }
        }
        return false;
    }

    /** Columns let go to a new flow ({@link #handOver}) and the blocks written for them in the command. */
    int givenColumns, givenBlocks;
    /** Whether this flow was taken over by a new one: it only writes its last rock, and is not taken over again. */
    boolean handedOff;
    /**
     * Columns let go whose rock is still to be written, nearest the new vent first: written ahead of the rest of the
     * flow's queues, at {@code lavaWritesPerTick} as every write is. The new flow reads each once it is written.
     */
    private final LongArrayFIFOQueue handed = new LongArrayFIFOQueue();

    /** Columns let go whose rock is still queued. */
    int handedLeft() {
        return handed.size();
    }

    /**
     * A new flow asked at {@code (x, z)} takes this one over (round 378, {@link LidRule#takesOver}): the vent stops and
     * every live cell sets, as {@link #stop} does; then the columns of this flow's crater (those whose ground lies at or
     * under its pit's spill level, near its vent), and with no crater those within {@link LidRule#RING} {@code + 2} of
     * the new vent, are let go to the new flow. A lake that was to stay molten is the new flow's now: its columns,
     * molten lake face until now, are to be written as rock as well (review of round 378). Those within
     * {@link LidRule#RING} of the new vent, the ring its lid is looked for in, are written as their rock at once (49
     * columns at most), so that the new vent has its ground and its lid; the rest stay queued and are written first of
     * this flow's writes, nearest the new vent first, at the flow's usual cap a tick, and this flow answers for each
     * until then (the new flow reads it again once it is written). Their rock is not evened out, draped or dressed
     * after (the new flow's lava lies on it). The rest of this flow writes its rock and dresses its edges as before.
     * Bounded: one pass over the flow's columns. Returns the columns let go.
     */
    int handOver(int x, int z) {
        permanentLake = false;
        handedOff = true;
        double spillE = pit != null && pit.moved ? pit.spill / pitEighthM : Double.NaN;
        int near = LidRule.RING + 2;
        // The crater: under its spill level and within half as far again as its own radius (with two to spare), so
        // that the flow's lava down the slope outside, under the spill level too, is not taken.
        long basinR = pit != null && pit.moved ? Math.round(1.5 * Math.sqrt(pit.columns / Math.PI)) + 2 : 0;
        // Only the lava let go sets now (round 389): the vent stops, and what spilled out of the crater runs on down the
        // slope with nothing more coming, as a flow whose vent has stopped does. It was all frozen at once before.
        if (state == State.RUNNING) {
            ventStopped = Math.min(ventStopped, grid.time());
            grid.freezeWhere((cx, cz) -> letGo(cx, cz, x, z, near, spillE, basinR));
            grid.drainFrozen(this::frozen);
            if (grid.liveCells() == 0) stop(0);
        } else if (coolAt == null) {
            stop(0);
        }
        int given = 0, blocks = 0;
        it.unimi.dsi.fastutil.longs.LongArrayList due = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
            Col c = en.getValue();
            if (c.given) continue;
            int cx = kx(en.getLongKey()), cz = kz(en.getLongKey());
            if (c.lake) {
                // A lasting lake's column froze earlier as its molten face; the lake is not kept now, so it sets
                // (review of round 378), let go or not.
                c.lake = false;
                c.wantStage = ROCK;
                c.wantT = Math.max(c.wantT, c.baseE + 8);
                queue(cx, cz, c, true);
            }
            if (!letGo(cx, cz, x, z, near, spillE, basinR)) continue;
            // Still going cold after a stop: it sets now, the rest of that lava in its own time (round 422).
            if (c.setting) set(cx, cz, c);
            // Every live cell here has frozen, so its rock is what is due; held to rock all the same, so that the
            // column is let go once it is written.
            if ((c.queued || c.stageQueued) && c.wantStage != ROCK) c.wantStage = ROCK;
            // Let go: nothing this flow does later queues it again, evens it out or dresses it.
            c.given = true;
            given++;
            if (c.queued || c.stageQueued) due.add(en.getLongKey());
            else c.finalDone = true;
        }
        // Nearest the new vent first.
        long[] order = due.toLongArray();
        long[] d2 = new long[order.length];
        Integer[] idx = new Integer[order.length];
        for (int i = 0; i < order.length; i++) {
            long dx = kx(order[i]) - x, dz = kz(order[i]) - z;
            d2[i] = dx * dx + dz * dz;
            idx[i] = i;
        }
        java.util.Arrays.sort(idx, (p, q) -> Long.compare(d2[p], d2[q]));
        long ring = (long) LidRule.RING * LidRule.RING;
        for (Integer i : idx) {
            long k = order[i];
            Col c = cols.get(k);
            int cx = kx(k), cz = kz(k);
            if (d2[i] <= ring && Loaded.near(level, cx, cz, 1)) {
                c.queued = false;
                c.stageQueued = false;
                blocks += write(cx, cz, c);
            } else {
                // Stays in its section's queue too: one in a chunk not in memory is written from there once it is back.
                handed.enqueue(k);
            }
        }
        givenColumns += given;
        givenBlocks += blocks;
        return given;
    }

    /**
     * Whether a column is let go to a new flow at {@code (x, z)} ({@link #handOver}): within {@code near} of the new
     * vent, or in this flow's crater (ground at or under its spill level, within {@code basinR} of its vent).
     */
    private boolean letGo(int cx, int cz, int x, int z, int near, double spillE, long basinR) {
        long nx = cx - x, nz = cz - z;
        if (nx * nx + nz * nz <= (long) near * near) return true;
        if (Double.isNaN(spillE)) return false;
        Col c = cols.get(key(cx, cz));
        long vx = cx - ventX, vz = cz - ventZ;
        return c != null && c.y0 * 8 + c.baseE <= spillE && vx * vx + vz * vz <= basinR * basinR;
    }

    /** Model time the vent was stopped by a takeover, s; infinite while it pours as its curve says. */
    private double ventStopped = Double.POSITIVE_INFINITY;

    /** Whether the vent has lava to pour yet, whatever the game's clock says: a flow over its budget runs behind it. */
    boolean pouring() {
        return grid.time() < ventEnd() && !grid.curveOver();
    }

    /** Model time the vent stops, s: its curve's end, or a takeover's. */
    private double ventEnd() {
        return Math.min(grid.time() - grid.curveTime() + curve.tEnd, ventStopped);
    }

    /**
     * Whether its vent has stopped and none of its cells is awake (round 394, Y2): its lava lies in its pond or at
     * rest on the ground until it sets, and it does not hold one of the {@code lavaMaxFlows} slots. A flow that only
     * writes its last columns rests too (round 406).
     */
    boolean resting() {
        return state == State.FINISHING || state != State.DONE && grid.time() >= ventEnd() && grid.awakeCells() == 0;
    }

    /**
     * Writes at once the let-go columns still queued within {@code r} of {@code (x, z)} (review of round 389,
     * {@link LavaFlows#settleHanded}): their rock is down before a blast digs the crater, so that nothing of this flow
     * is written into the dug crater after. One pass over the flow's columns; those not in memory wait as before.
     */
    int writeHandedNear(int x, int z, double r) {
        double r2 = r * r;
        int n = 0;
        for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
            Col c = en.getValue();
            if (!c.given || !(c.queued || c.stageQueued)) continue;
            int cx = kx(en.getLongKey()), cz = kz(en.getLongKey());
            double dx = cx - x, dz = cz - z;
            if (dx * dx + dz * dz > r2 || !Loaded.near(level, cx, cz, 1)) continue;
            c.queued = false;
            c.stageQueued = false;
            givenBlocks += write(cx, cz, c);
            n++;
        }
        return n;
    }

    /** Writes the let-go columns waiting ({@link #handOver}) while the writes last; one not in memory waits in its queue. */
    private void drainHanded(int[] left, long deadline) {
        while (!handed.isEmpty() && left[0] > 0 && System.nanoTime() < deadline) {
            long k = handed.dequeueLong();
            Col c = cols.get(k);
            if (c == null || !(c.queued || c.stageQueued)) continue;
            int x = kx(k), z = kz(k);
            if (!Loaded.near(level, x, z, 1)) continue;
            c.queued = false;
            c.stageQueued = false;
            left[0] -= write(x, z, c);
        }
    }

    // ------------------------------------------------------------------ what each column shows

    /** A seeded number in [0, 1) for a column. */
    private double hash(int x, int z, long salt) {
        long k = seed ^ salt ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        k = (k ^ (k >>> 30)) * 0xBF58476D1CE4E5B9L;
        k = (k ^ (k >>> 27)) * 0x94D049BB133111EBL;
        k ^= k >>> 31;
        return (k >>> 11) * 0x1.0p-53;
    }

    /**
     * The seeded factor a column's crust thresholds are moved by. The client's field is sent the crust over the
     * column's own hot crust threshold, so that its surface turns crusted and hot crust where the blocks do.
     */
    private double crustScale(int x, int z) {
        return 0.75 + 0.5 * hash(x, z, 0x5A17L);
    }

    /**
     * Lava deeper than this, m, has its written surface lifted by the model's ground roughness under it, fully from
     * {@link #POND_FULL} (round 355). The model's head is ground, roughness and lava; the blocks were written from the
     * ground without the roughness, so a pond whose head is level showed the roughness's bumps, an eighth or so up and
     * down. A thin sheet keeps its thickness as it was: on it the roughness is what tips the lobes.
     */
    private static final double POND_FROM = 2.0, POND_FULL = 6.0;

    /** What a column's written lava of {@code depth} metres is lifted by: its share of the ground roughness. */
    private double pondLift(int x, int z, double depth) {
        if (depth <= POND_FROM) return 0.0;
        double w = Math.min(1.0, (depth - POND_FROM) / (POND_FULL - POND_FROM));
        return w * grid.roughnessAt(x, z);
    }

    private int eighths(double metres) {
        return (int) Math.min(MOST_EIGHTHS, Math.round(CoolGround.shownDepth(metres, thickScale) / eighthM));
    }

    /** After each physics tick: what every live column should show, and the ones that changed enough queued. */
    private void refresh() {
        lookAtLake();
        grid.visitLive(this::live);
        if (!frontNew.isEmpty()) {
            // Nearest the vent first (round 399): the new front is laid outward from what is already there, not in the
            // grid's row order, so a lobe creeps on rather than filling in from one side.
            long[] ks = frontNew.toLongArray();
            long[] order = new long[ks.length];
            for (int i = 0; i < ks.length; i++) {
                long dx = kx(ks[i]) - ventX, dz = kz(ks[i]) - ventZ;
                order[i] = (dx * dx + dz * dz) << 20 | i;
            }
            java.util.Arrays.sort(order);
            for (long o : order) frontQueue.enqueue(ks[(int) (o & 0xFFFFF)]);
            frontNew.clear();
        }
    }

    private void live(int x, int z, double h, double deposit, double crust, int bits) {
        Col c = cols.get(key(x, z));
        if (c == null || c.given) return;
        c.moving = (bits & LavaGrid.BIT_ASLEEP) == 0;
        int e = eighths(h + deposit + pondLift(x, z, h + deposit));
        if (e < 1) e = 1; // a front must be seen
        long lk = key(x, z);
        // Thinner to the sheet's edge, in eighths (round 394, T2); a crater's lake keeps its level face.
        boolean keptLake = keptLakeCol(x, z);
        int now = c.baseE + e;
        if (e > 2 && !keptLake && !lakeLooks.containsKey(lk)) e = thinned(x, z, c, e);
        int want = c.baseE + e;
        byte stage;
        // A stream a column or two wide runs open from end to end (round 422): the model says which of its cells carry it,
        // the stopped ones at its corners among them. None of them wears the levee of a wide sheet's edge, nor sets.
        boolean carried = (bits & LavaGrid.BIT_CARRIED) != 0;
        if (lakeLooks.containsKey(lk)) {
            // The crater's lake shows its own face: plates, cracks, the rim (round 375).
            stage = lakeLooks.get(lk);
        } else if (keptLake) {
            // A kept lake's column not on the face yet (round 395): as it shows, or its hot crust till the face is looked
            // at again, never the cooling rule's rock.
            stage = lakeFace(c);
        } else {
            // What the column shows as the flow runs (round 391, ShowRule): a stopped cell sets into its crust and
            // rock now, not at the flow's end.
            double u = crustScale(x, z);
            boolean edge = margin(x, z);
            stage = ShowRule.live((bits & LavaGrid.BIT_ASLEEP) != 0 && !carried, (bits & ShowRule.OPEN_BITS) != 0,
                    edge, edge && !carried && innerSide(x, z), crust, CRUSTED_AT * u, HOT_AT * u,
                    c.written && c.shownStage != ROCK && c.shownT > c.baseE ? c.shownStage : -1);
        }
        boolean asleep = (bits & LavaGrid.BIT_ASLEEP) != 0;
        if (keptLake && c.written && c.shownStage == ROCK) lakeRockLive++;
        if (c.written && c.shownStage == ROCK && !keptLake && (!carried && ShowRule.staysRock(asleep, c.shownT, want, now)
                || (carried || ShowRule.sinks(c.shownT, now)) && builtOn(x, z, c))) {
            // Shown as rock already: it stays as it is unless fresh lava stands well over it, its own lava has drained
            // from under it (ShowRule.staysRock) or a stream runs through it; and one a player has built on is not taken
            // down.
            c.wantT = c.shownT;
            c.wantStage = ROCK;
            return;
        }
        if (stage == ROCK) {
            c.rock = rockOf(bits);
            // A lake's set edge; any other edge is thin already ({@link #thinned}), and against a bank it stays level.
            if (keptLake || lakeLooks.containsKey(lk)) want = c.baseE + ShowRule.edgeEighths(e, margin(x, z));
        }
        c.wantT = want;
        c.wantStage = stage;
        c.finalDone = false;
        deepest = Math.max(deepest, e);
        if (stage == ROCK) {
            // A stopped column sets: written as its rock at once, with its first lava if it had none shown yet.
            queue(x, z, c, true);
        } else if (!c.written) {
            // A column's first lava is written at once (round 391): the blocks are the picture now, drawn as a fluid,
            // and no smooth surface runs ahead of them to wait for (client-smooth 2.4, rule 2, before). Since round 399
            // it waits for no section either: the front goes into its own line, written a share every tick.
            if (GeyserConfig.LAVA_FRONT_FIRST.get()) {
                if (!c.queued && !c.given) {
                    c.queued = true;
                    columnsQueued++;
                    frontNew.add(lk);
                }
            } else {
                queue(x, z, c, false);
            }
        } else if (c.shownStage == ROCK || Math.abs(want - c.shownT) >= 2) {
            // Live again over its rock (or over the nothing a film set into): written as a front is, at once.
            queue(x, z, c, false);
        } else if (c.shownStage != stage) {
            queueStage(x, z, c);
        }
    }

    /** Whether a player has set a block on a column's rock or in it: that rock is not taken down, whatever its lava does. */
    private boolean builtOn(int x, int z, Col c) {
        for (int i = topIndex(c.shownT) + 1; i >= 0; i--) if (PlayerBuilt.contains(level, m.set(x, c.y0 + i, z))) return true;
        return false;
    }

    /** What a kept lake's column with no look of its own shows: what it shows now, or hot crust where that is none. */
    private static byte lakeFace(Col c) {
        return c.written && c.shownStage != ROCK && c.shownT > c.baseE ? c.shownStage : HOT;
    }

    /** A cell that froze: its column is to be written as its rock. */
    private void frozen(int x, int z, double deposit, int bits) {
        Col c = cols.get(key(x, z));
        if (c == null || c.given) return;
        if (keptLakeCol(x, z)) {
            // A lake that is kept: its column is written as the lake's face, not as rock (round 375, round 395).
            int e = eighths(deposit + pondLift(x, z, deposit));
            e = Math.max(adopted.contains(key(x, z)) ? 1 : 8, e);
            c.wantT = c.baseE + e;
            c.wantStage = lakeLooks.containsKey(key(x, z)) ? lakeLooks.get(key(x, z)) : lakeFace(c);
            c.lake = true;
            queue(x, z, c, false);
            return;
        }
        int e = eighths(deposit + pondLift(x, z, deposit));
        // A sheet that set thinner than half an eighth keeps one, unless it was a mere film: see KEEP_FILM.
        if (e == 0 && deposit >= KEEP_FILM) e = 1;
        byte wasRock = c.rock;
        c.rock = rockOf(bits);
        if (palette() == RockPalette.ROUGH && c.rock == AA && (e & 7) != 0) {
            // An aa top an eighth rougher or smoother, seeded; within its block. The cooled ground's evening-out
            // (CoolGround) sees it, so the roughness never breaks its rule.
            int r = Math.max(1, Math.min(7, (e & 7) + (int) Math.floor(hash(x, z, 0xAA01L) * 3.0) - 1));
            e = (e & ~7) + r;
        }
        // Thinner at the margin, never under the rock it shows already, never a hole where lava was shown (round 391,
        // ShowRule).
        e = ShowRule.setEighths(e > 2 ? thinned(x, z, c, e) : e, c.everLava, c.written && c.shownStage == ROCK,
                c.shownT - c.baseE);
        if (c.written && c.shownStage == ROCK && c.baseE + e < c.shownT && builtOn(x, z, c)) e = c.shownT - c.baseE;
        if (stillMolten != null && c.written && c.shownStage != ROCK && c.shownT > c.baseE) {
            // Shown molten as the flow is stopped: it goes cold in its turn (round 422, layOutCooling).
            c.setT = c.baseE + e;
            c.finalDone = false;
            if (!c.setting) stillMolten.add(key(x, z));
            c.setting = true;
            return;
        }
        c.wantT = c.baseE + e;
        c.wantStage = ROCK;
        if (!c.queued && !c.stageQueued && settled(c, wasRock)) return;
        queue(x, z, c, true);
    }

    /**
     * Whether a column is at the margin of the sheet (round 391): a side of it has had no lava, shown or wanted. Its
     * open lava is shown crusted, as the coldest part of the flow, so that a crust and not a band of dull red rings it.
     */
    private boolean margin(int x, int z) {
        for (int d = 0; d < 4; d++) {
            Col n = cols.get(key(x + (d == 0 ? 1 : d == 1 ? -1 : 0), z + (d == 2 ? 1 : d == 3 ? -1 : 0)));
            if (n == null || !(n.everLava || n.wantT > n.baseE)) return true;
        }
        return false;
    }

    /**
     * The eighths a column shows, thinner to the sheet's free edge (round 394, T2; {@link ShowRule#edgeCap}): the columns
     * within {@link ShowRule#TAPER_RINGS} of it that have had no lava are looked for ring by ring (the diamond of each
     * distance), each with its ground (round 428). Stopped at the first that lies no higher than the ground here, as no
     * other can thin the sheet more, so a column deep inside costs at most 24 look-ups.
     */
    private int thinned(int x, int z, Col c, int e) {
        int cap = Integer.MAX_VALUE, base = c.y0 * 8 + c.baseE;
        for (int r = 1; r <= ShowRule.TAPER_RINGS; r++) {
            for (int i = 0; i < r; i++) {
                int a = r - i, b = i;
                cap = Math.min(cap, Math.min(Math.min(edgeCap(x, z, a, b, r, base), edgeCap(x, z, -b, a, r, base)),
                        Math.min(edgeCap(x, z, -a, -b, r, base), edgeCap(x, z, b, -a, r, base))));
                if (cap <= ShowRule.edgeCap(r, 0)) return ShowRule.under(e, cap);
            }
        }
        return ShowRule.under(e, cap);
    }

    /** What the column {@code (dx, dz)} off one leaves it; no bound where it has had lava, or lies out of the flow's sight. */
    private int edgeCap(int x, int z, int dx, int dz, int r, int base) {
        Col n = cols.get(key(x + dx, z + dz));
        if (n != null) return n.everLava || n.wantT > n.baseE ? Integer.MAX_VALUE : ShowRule.edgeCap(r, n.y0 * 8 + n.baseE - base);
        // No ground is known there. Beside lava it was asked: water, or a trunk, and an edge. Else it lies behind ground that
        // was looked at already, nearer by.
        boolean seen = r == 1 || dx != 0 && hasLava(x + dx - Integer.signum(dx), z + dz) || dz != 0 && hasLava(x + dx, z + dz - Integer.signum(dz));
        return seen ? ShowRule.edgeCap(r, 0) : Integer.MAX_VALUE;
    }

    /** Whether a side neighbour of a margin column is lava and no margin itself: the sheet is wider than its edges. */
    private boolean innerSide(int x, int z) {
        for (int d = 0; d < 4; d++) {
            int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
            if (hasLava(nx, nz) && !margin(nx, nz)) return true;
        }
        return false;
    }

    /** Whether a column has had lava, shown or wanted: the test {@link #margin} makes of each side. */
    private boolean hasLava(int x, int z) {
        Col n = cols.get(key(x, z));
        return n != null && (n.everLava || n.wantT > n.baseE);
    }

    /** The rock kind of a cell by its bits: a drained channel, aa (or a levee), or pahoehoe. */
    private static byte rockOf(int bits) {
        return (bits & LavaGrid.BIT_CHANNEL) != 0 ? DRAINED : (bits & (LavaGrid.BIT_AA | LavaGrid.BIT_LEVEE)) != 0 ? AA : PAHOEHOE;
    }

    /**
     * Whether a column that froze shows its rock already, so that it need not be written: a cell at the front freezes,
     * is woken by new lava and freezes again many times over, most of them a film that never showed (round 355: such
     * columns were four in five of the columns written, and set nothing). One that never showed lava and sets into
     * nothing stays unwritten, so that lava coming back to it is shown as a front's first lava is.
     */
    private boolean settled(Col c, byte wasRock) {
        if (c.written) {
            if (c.shownStage != ROCK || c.shownT != c.wantT || wasRock != c.rock || c.shownQuench != c.quenched) return false;
        } else if (c.wantT > c.baseE) {
            return false;
        }
        c.finalDone = true;
        return true;
    }

    // ------------------------------------------------------------------ the set ground, laid as the flow goes

    /** Time the end of a flow took, ns (nothing since round 391), and the evening-out's counts, kept for the status. */
    long evenNanos;
    int evenChanged, evenFilled;
    /** Columns whose first write was their rock with thickness: they froze before their first lava was shown. */
    int rockFirst;

    /**
     * The basalt drape (round 375; laid as the flow goes since round 391): where the lava pours down a step from one
     * of its columns to a lower one, the riser between them, the face of the upper column's ground over the lower one's
     * lava, is turned to the skin the lava fall leaves on it, a cooling crust that ages into basalt. Laid as soon as
     * both columns have had lava, the riser of whichever of the two stands higher: {@link #DRAPE_MOST} blocks at most, natural ground only (stone, dirt, sand, gravel, terracotta, snow and
     * ice), never a block a player placed. Each pair of columns is draped once.
     */
    private static final int DRAPE_MOST = 8;
    int draped, drapeAsked, drapeKept;
    /** Pairs of columns draped already, by the lower key of the two and the side (0 east, 1 south). */
    private final LongOpenHashSet drapedPairs = new LongOpenHashSet();

    /** Drapes the risers between a column just written with lava or rock and its neighbours that have had lava. */
    private void drapeAround(int x, int z, Col c) {
        for (int d = 0; d < 4; d++) {
            int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
            Col n = cols.get(key(nx, nz));
            if (n == null || !n.everLava || n.given) continue;
            long pair = d == 0 ? key(x, z) << 1 : d == 1 ? key(nx, nz) << 1 : d == 2 ? key(x, z) << 1 | 1 : key(nx, nz) << 1 | 1;
            if (!drapedPairs.add(pair)) continue;
            int cTop = Math.floorDiv(c.y0 * 8 + c.wantT, 8), nTop = Math.floorDiv(n.y0 * 8 + n.wantT, 8);
            if (nTop <= c.y0 - 1) drapeRiser(x, z, c.y0, nTop, c);
            else if (cTop <= n.y0 - 1) drapeRiser(nx, nz, n.y0, cTop, n);
        }
    }

    /** Turns the riser of column x, z from its lava's floor {@code y0} down to {@code lowTop} into the drape's rock. */
    private void drapeRiser(int x, int z, int y0, int lowTop, Col upper) {
        if (!Loaded.near(level, x, z, 8)) return;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = Math.max(lowTop, y0 - DRAPE_MOST); y < y0; y++) {
            drapeAsked++;
            p.set(x, y, z);
            BlockState s = level.getBlockState(p);
            if (!drapeable(s) || PlayerBuilt.contains(level, p)) {
                drapeKept++;
                continue;
            }
            // While the lava above runs, the riser is a curtain of it pouring over the face (round 394, T7); it
            // crusts and opens again with the lava over it, and sets with the column above it (curtains). Since round
            // 400 every riser of a running flow is looked after so, not only those first laid open.
            boolean curtain = com.jeladastudios.ftsgeology.volcano.lava.ShowRule.curtainOpen(pours(upper),
                    upper.shownStage, upper.moving);
            level.setBlock(p, curtain ? curtain() : drapeRock(x, z), Block.UPDATE_CLIENTS);
            if (state == State.RUNNING || upper.setting) curtains.put(p.asLong(), key(x, z));
            draped++;
            blocksWritten++;
            iBlocks++;
        }
    }

    /**
     * The curtains (round 394, T7): riser blocks of a lava fall drawn as open lava pouring down the face while the
     * lava above runs, by block place to the column above. Each follows that column ({@link
     * com.jeladastudios.ftsgeology.volcano.lava.ShowRule#curtainOpen}, round 400): open lava while the lava over it moves,
     * whatever skin its tread shows, the glowing crust of the drape once it has stopped (and open again if it moves
     * again), and vanilla basalt, the wall's own face turned, once it is rock or the flow ends. Nothing hangs: a curtain
     * block takes the place of the face's own ground and stands on the face below it.
     */
    private final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap curtains = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
    /** Game ticks between two looks at the curtains. */
    private static final int CURTAIN_EVERY = 20;
    private static BlockState curtain() {
        return ModBlocks.MOLTEN_LAVA.get().defaultBlockState().setValue(MoltenLavaBlock.LAYERS, 8)
                .setValue(MoltenLavaBlock.STAGE, (int) OPEN);
    }

    /** Whether a column's lava may still hang over a step: the flow runs, or, stopped, has not skinned over there yet. */
    private boolean pours(Col c) {
        return state == State.RUNNING || c.setting && c.shownStage == OPEN;
    }

    int curtainsSet;
    /** Curtains opened again under lava that moved once more (round 400). */
    int curtainsOpened;

    /** Sets the curtains whose column above has crusted or set; all of them as basalt at the flow's end. */
    private void curtains(boolean end) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        var it = curtains.long2LongEntrySet().fastIterator();
        while (it.hasNext()) {
            var e = it.next();
            Col c = cols.get(e.getLongValue());
            byte stage = end || c == null || c.given ? ROCK : c.shownStage;
            boolean open = stage != ROCK
                    && com.jeladastudios.ftsgeology.volcano.lava.ShowRule.curtainOpen(pours(c), stage, c.moving);
            p.set(e.getLongKey());
            if (!Loaded.at(level, p)) continue;
            BlockState here = level.getBlockState(p);
            boolean molten = here.is(ModBlocks.MOLTEN_LAVA.get()), crust = here.is(ModBlocks.COOLING_LAVA_CRUST.get());
            if (stage == ROCK) {
                if (molten || crust) level.setBlock(p, rock(Blocks.BASALT.defaultBlockState(), p.getX(), p.getY(), p.getZ()), Block.UPDATE_CLIENTS);
                it.remove();
                curtainsSet++;
            } else if (open && crust) {
                level.setBlock(p, curtain(), Block.UPDATE_CLIENTS);
                curtainsOpened++;
            } else if (!open && molten) {
                level.setBlock(p, drapeRock(p.getX(), p.getZ()), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** Snow and ice blocks a column's ground may lose under its first lava, from the top down. */
    private static final int SNOW_MOST = 4;
    int snowMelted;

    /**
     * The snow under a column's first lava (round 391): snow blocks, powder snow and ice at the top of its ground go
     * at once, as the lava comes, and their place is taken by the flow's basalt, so that no white rises between the
     * steps of the flow and the ground the model read stays where it was. A snow layer and the plants in the way are
     * taken by the write itself ({@link #writable}).
     *
     * <p>So is the hollow where such snow was (round 407): {@link LavaTouch} melts the snow beside the lava, and a
     * column the model had lava on already but had not shown yet kept its old ground ({@link #reground}); its lava was
     * then written over the air the snow had left, a film hanging a block or two over a snowy slope.</p>
     */
    private void meltUnder(int x, int z, Col c) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int top = c.y0 - 1;
        // What the melting left of it: air, or the last of the snow. Filled only where ground is found under it.
        int hollow = 0;
        while (hollow < SNOW_MOST && meltedAway(level.getBlockState(p.set(x, top - hollow, z)))) hollow++;
        if (hollow == SNOW_MOST) return;
        for (int y = top; y > top - hollow; y--) {
            level.setBlock(p.set(x, y, z), rock(Blocks.BASALT.defaultBlockState(), x, y, z), Block.UPDATE_CLIENTS);
            hollowsFilled++;
            blocksWritten++;
            iBlocks++;
        }
        top -= hollow;
        for (int y = top; y > top - SNOW_MOST; y--) {
            p.set(x, y, z);
            BlockState s = level.getBlockState(p);
            if (!(s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.ICE) || s.is(Blocks.PACKED_ICE)
                    || s.is(Blocks.BLUE_ICE)) || PlayerBuilt.contains(level, p)) return;
            level.setBlock(p, rock(Blocks.BASALT.defaultBlockState(), x, y, z), Block.UPDATE_CLIENTS);
            snowMelted++;
            blocksWritten++;
            iBlocks++;
        }
    }

    /** Blocks of melted snow filled under a column's first lava ({@link #meltUnder}), for the status line. */
    int hollowsFilled;

    /** Whether a block is what melting snow leaves behind: nothing, or a layer of it. */
    private static boolean meltedAway(BlockState s) {
        return s.isAir() || s.is(Blocks.SNOW);
    }

    /** Water blocks under a column a quench sets at most, and the own rock it may look through to find them. */
    private static final int WATER_UNDER_MOST = POND_DEEPEST, ROCK_OVER_WATER = 2;
    int waterQuenched;

    /**
     * The water under a column's lava (round 394, round 2, T8): where lava came to lie on the top of a pond (its rind
     * set into the water's top block), the rock sat on water with the pond under it. The lava sinks and boils the
     * water away as it comes: the water under its foot, through the flow's own rock, down to four blocks, is set to
     * basalt, one block in four glassy obsidian, in a burst of steam that drifts with the wind ({@link LavaTouch}).
     * Never a block a player placed or one with a block entity. A few block reads a column, as its first lava comes
     * and as it sets.
     */
    private void quenchUnder(int x, int z, Col c) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int y = c.y0 - 1;
        for (int k = 0; k < ROCK_OVER_WATER; k++, y--) {
            BlockState s = level.getBlockState(p.set(x, y, z));
            if (s.getFluidState().is(net.minecraft.tags.FluidTags.WATER) || s.is(Blocks.ICE)) break;
            if (!ownBlock(s) || s.is(ModBlocks.MOLTEN_LAVA.get())) return;
        }
        for (int d = 0, n = 0; d < WATER_UNDER_MOST && n <= WATER_UNDER_MOST; n++, y--) {
            p.set(x, y, z);
            BlockState s = level.getBlockState(p);
            // A frozen pond's ice goes with its water (round 400), and is not counted in the four: a pond iced over
            // four deep leaves no water shut in under its rock (review of round 400).
            boolean ice = s.is(Blocks.ICE);
            if (!(s.getFluidState().is(net.minecraft.tags.FluidTags.WATER) || ice) || s.hasBlockEntity()
                    || PlayerBuilt.contains(level, p)) return;
            if (!ice) d++;
            boolean glass = hash(x, z, 0x0B52L + y) < 0.25;
            level.setBlock(p, rock((glass ? Blocks.OBSIDIAN : Blocks.BASALT).defaultBlockState(), x, y, z), Block.UPDATE_CLIENTS);
            waterQuenched++;
            blocksWritten++;
            iBlocks++;
            touch.steamAt(x, y, z, key(x, z));
        }
    }

    /** The flow's one rock palette ({@link RockPalette}, round 385): blackstone for pahoehoe (round 389), basalt for aa. */
    byte palette() {
        return RockPalette.of(type);
    }

    /**
     * What a riser of the drape turns to: the glowing skin of the lava that runs down it, a cooling crust that ages
     * into vanilla basalt (round 391), as the body of the flow under its black top, so that a flow down a staircase
     * shows no bare steps between its treads while it runs, and the walls of the set staircase show the columns.
     */
    private BlockState drapeRock(int x, int z) {
        return crust(CoolingCrustBlock.Rock.BASALT);
    }

    /** Natural ground a lava fall's drape may turn to basalt. */
    private static boolean drapeable(BlockState s) {
        if (s.hasBlockEntity() || !s.getFluidState().isEmpty()) return false;
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND)
                || s.is(Blocks.GRAVEL) || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.TUFF) || s.is(Blocks.CALCITE)
                || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.PACKED_ICE);
    }

    private void queue(int x, int z, Col c, boolean rock) {
        if (c.queued || c.given) return;
        c.queued = true;
        columnsQueued++;
        enqueue(rock ? rockQueue : lavaQueue, x, z, c);
    }

    /** Queues a column whose stage alone has changed, unless it waits for a write already. */
    private void queueStage(int x, int z, Col c) {
        if (c.queued || c.stageQueued || c.given) return;
        c.stageQueued = true;
        columnsQueued++;
        long sec = enqueue(stageQueue, x, z, c);
        if (!stageSince.containsKey(sec)) stageSince.put(sec, level.getGameTime());
    }

    private long enqueue(Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> q, int x, int z, Col c) {
        long sec = SectionPos.asLong(x >> 4, c.y0 >> 4, z >> 4);
        LongArrayFIFOQueue list = q.get(sec);
        if (list == null) {
            list = new LongArrayFIFOQueue();
            q.put(sec, list);
        }
        list.enqueue(key(x, z));
        return sec;
    }

    private Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> queueOf(int kind) {
        return kind == ROCK_Q ? rockQueue : kind == STAGE_Q ? stageQueue : lavaQueue;
    }

    /** Columns waiting to be written. */
    int waitingColumns() {
        int n = frontQueue.size();
        for (LongArrayFIFOQueue q : lavaQueue.values()) n += q.size();
        for (LongArrayFIFOQueue q : rockQueue.values()) n += q.size();
        for (LongArrayFIFOQueue q : stageQueue.values()) n += q.size();
        return n;
    }

    // ------------------------------------------------------------------ writing

    private void writes(long deadline, long now) {
        // A flow in timelapse writes faster too, up to four times, or its blocks fall behind its model (round 375).
        int cap = GeyserConfig.LAVA_WRITES_PER_TICK.get() * Math.min(4, timelapse);
        int[] left = {cap};
        if (!handed.isEmpty()) {
            // Columns let go to a new flow first: it waits for each (round 378).
            drainHanded(left, deadline);
            if (left[0] <= 0 || System.nanoTime() >= deadline) return;
        }
        if (!frontQueue.isEmpty()) {
            writeFront(left, deadline);
            if (left[0] <= 0 || System.nanoTime() >= deadline) return;
        }
        if (openSection != Long.MIN_VALUE) {
            Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> q = queueOf(openKind);
            LongArrayFIFOQueue list = q.get(openSection);
            if (list != null && !sectionLoaded(openSection)) {
                // Its ground left memory since: the rest stays queued, and serve() takes it up once it is back.
                openSection = Long.MIN_VALUE;
            } else {
                if (list == null || drain(list, openKind, left, deadline)) {
                    q.remove(openSection);
                    if (openKind == STAGE_Q) stageSince.remove(openSection);
                    lastBatch.put(openSection, now);
                    long done = openSection;
                    openSection = Long.MIN_VALUE;
                    rideAlong(done, left, deadline);
                }
                if (left[0] <= 0 || System.nanoTime() >= deadline) return;
            }
        }
        if (!serve(LAVA_Q, left, deadline, now)) return;
        if (!serve(ROCK_Q, left, deadline, now)) return;
        serve(STAGE_Q, left, deadline, now);
    }

    /**
     * Writes whole sections of one queue while writes and time last; false once either has run out. A section is
     * written at most once every {@link #sectionGap} ticks, and a section of the stage queue not before its first
     * column there has waited {@link #STAGE_HOLD}.
     */
    private boolean serve(int kind, int[] left, long deadline, long now) {
        Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> q = queueOf(kind);
        int looked = 0;
        while (!q.isEmpty() && looked < SECTIONS_A_TICK) {
            if (left[0] <= 0 || System.nanoTime() >= deadline) return false;
            looked++;
            long sec = q.firstLongKey();
            LongArrayFIFOQueue list = q.get(sec);
            boolean held = kind == STAGE_Q && now - stageSince.getOrDefault(sec, now) < STAGE_HOLD;
            if (held || now - lastBatch.getOrDefault(sec, Long.MIN_VALUE / 2) < sectionGap() || !sectionLoaded(sec)) {
                // Not yet, or its ground is not in memory: to the back of the line.
                q.removeFirst();
                q.putAndMoveToLast(sec, list);
                if (q.size() == 1) return true;
                continue;
            }
            if (drain(list, kind, left, deadline)) {
                q.remove(sec);
                if (kind == STAGE_Q) stageSince.remove(sec);
                lastBatch.put(sec, now);
                rideAlong(sec, left, deadline);
            } else {
                openSection = sec;
                openKind = kind;
                return false;
            }
        }
        return true;
    }

    /**
     * Writes this tick's share of the front (round 399): a {@link #FRONT_SPREAD}th of the line, one column at least, so
     * that a step's new front goes out over the ticks till the next step rather than all in the tick it was found; the
     * line is never let fall further behind than that, as its share grows with it. A column whose ground has left memory
     * since goes to the section queue, which waits for it.
     */
    private void writeFront(int[] left, long deadline) {
        int share = Math.max(1, (frontQueue.size() + FRONT_SPREAD - 1) / FRONT_SPREAD);
        while (share > 0 && !frontQueue.isEmpty()) {
            if (left[0] <= 0 || System.nanoTime() >= deadline) return;
            long k = frontQueue.dequeueLong();
            Col c = cols.get(k);
            if (c == null || !c.queued) continue;
            int x = kx(k), z = kz(k);
            c.queued = false;
            if (!sectionLoaded(SectionPos.asLong(x >> 4, c.y0 >> 4, z >> 4))) {
                // Straight into its section's queue, a column let go to a new flow too: queue() turns those away, and
                // drainHanded drops one whose ground is not in memory, so it would never be written (review of 399).
                c.queued = true;
                enqueue(lavaQueue, x, z, c);
                continue;
            }
            left[0] -= write(x, z, c);
            share--;
            frontWrites++;
        }
    }

    /** Front columns written from {@link #frontQueue} (round 399). */
    long frontWrites;

    /**
     * After a section's batch: the columns of the same section waiting in the other queues are written with it while
     * the writes last, so that the players near draw the section once for all of them (round 355). What is left stays
     * queued.
     */
    private void rideAlong(long sec, int[] left, long deadline) {
        for (int kind = LAVA_Q; kind <= STAGE_Q; kind++) {
            Long2ObjectLinkedOpenHashMap<LongArrayFIFOQueue> q = queueOf(kind);
            LongArrayFIFOQueue list = q.get(sec);
            if (list == null) continue;
            if (!drain(list, kind, left, deadline)) return;
            q.remove(sec);
            if (kind == STAGE_Q) stageSince.remove(sec);
        }
    }

    private boolean sectionLoaded(long sec) {
        int x = (SectionPos.x(sec) << 4) + 8, z = (SectionPos.z(sec) << 4) + 8;
        // The section's chunk and its neighbours: a block set at the chunk's edge updates the next one.
        return Loaded.near(level, x, z, 9);
    }

    /**
     * Writes the columns of one section of a queue until the writes run out; true when it is empty. A column queued in
     * the stage queue and then in another is written by whichever comes first, as it then is, and skipped by the
     * other.
     */
    private boolean drain(LongArrayFIFOQueue list, int kind, int[] left, long deadline) {
        while (!list.isEmpty()) {
            if (left[0] <= 0 || System.nanoTime() >= deadline) return false;
            long k = list.dequeueLong();
            Col c = cols.get(k);
            // A column let go to a new flow is written here too while its rock is due (round 378).
            if (c == null || !(kind == STAGE_Q ? c.stageQueued : c.queued)) continue;
            c.queued = false;
            c.stageQueued = false;
            left[0] -= write(kx(k), kz(k), c);
        }
        return true;
    }

    /** Writes a column as it should be now; returns the blocks set. */
    private int write(int x, int z, Col c) {
        lastWriteAt = level.getGameTime();
        int oldT = c.shownT, newT = c.wantT;
        byte oldStage = c.shownStage, newStage = c.wantStage;
        boolean wasWritten = c.written;
        int top = Math.max(topIndex(oldT), topIndex(newT));
        int set = 0;
        boolean oldQ = c.shownQuench, newQ = c.quenched;
        for (int i = 0; i <= top; i++) {
            BlockState was = wasWritten ? stateAt(c, x, z, i, oldT, oldStage, oldQ) : null;
            BlockState want = stateAt(c, x, z, i, newT, newStage, newQ);
            if (was != null && was == want && !c.recheck) continue;
            BlockPos p = m.set(x, c.y0 + i, z);
            BlockState here = level.getBlockState(p);
            if (here == want) continue;
            // The half step the column was read on is the lava's to take (round 402).
            if (!writable(here, p) && !(i == 0 && c.baseState != null && halfStep(here) && here.getBlock() == c.baseState.getBlock())) {
                blocksSkipped++;
                continue;
            }
            if (!want.isAir() && !here.isAir() && !ownBlock(here)) touch.under(x, c.y0 + i, z, here);
            long s0 = System.nanoTime();
            if (want.isAir()) {
                level.setBlock(p, want, FlowingFluidsRivers.airFlags(here));
            } else {
                boolean plant = TerrainProbe.isVegetation(here);
                level.setBlock(p, want, plant ? Block.UPDATE_ALL : Block.UPDATE_CLIENTS);
            }
            iSets += System.nanoTime() - s0;
            set++;
            dirtied(p.getX(), p.getY(), p.getZ());
        }
        if (!wasWritten) {
            iColFirst++;
            iSetFirst += set;
        } else if (newStage == ROCK) {
            iColRock++;
            iSetRock += set;
        } else if (oldT != newT) {
            iColLevel++;
            iSetLevel += set;
        } else {
            iColStage++;
            iSetStage += set;
        }
        if (set == 0) iColIdle++;
        if (newStage == ROCK && newT > c.baseE && !SeaIslands.on(level, x, z)) BiomeScars.mark(level, x, c.y0 + topIndex(newT), z);
        // The snow under its first lava goes at once, and a column set into rock drapes its risers (round 391).
        if (newT > c.baseE && !c.everLava) meltUnder(x, z, c);
        if (newT > c.baseE && !c.everLava && topIndex(newT) < 1 && c.baseState != null && halfStep(c.baseState)) clearOverStep(x, z, c);
        // Water under the lava is set to rock as the lava comes and as it sets (round 394, round 2, T8).
        if (newT > c.baseE && (!c.everLava || newStage == ROCK && oldStage != ROCK)) quenchUnder(x, z, c);
        c.shownT = newT;
        c.shownStage = newStage;
        c.shownQuench = newQ;
        c.written = true;
        c.recheck = false;
        if (newStage == ROCK) c.finalDone = true;
        // Lava or its rock with thickness: a cell may freeze before its first lava was due to be shown, and its
        // column is then written straight as rock; the lava lay there all the same.
        if (newT > c.baseE && !c.everLava) {
            c.everLava = true;
            if (newStage == ROCK) rockFirst++;
        }
        if (newT > c.baseE) drapeAround(x, z, c);
        // The sides of each level the lava stands at for the first time: what it does to what is there (LavaTouch).
        if (newStage != ROCK && newT > c.baseE) {
            int nt = topIndex(newT);
            if (nt > c.touchedTop) {
                int from = c.touchedTop == NONE ? -1 : c.touchedTop + 2;
                c.touchedTop = nt;
                if (touch.scan(x, z, c.y0, from, nt + 1, newStage, level.getGameTime()) && !c.quenched) {
                    // Water beside it: written again at once as its rind.
                    c.quenched = true;
                    touch.quenched++;
                    queue(x, z, c, false);
                }
            }
        }
        blocksWritten += set;
        iBlocks += set;
        iColumns++;
        return Math.max(1, set);
    }

    /** Counts the section a block set was sent in, and the sections a client draws again for it (see iSecDrawn). */
    private void dirtied(int x, int y, int z) {
        tickSent.add(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        for (int sx = (x - 1) >> 4; sx <= (x + 1) >> 4; sx++) {
            for (int sy = (y - 1) >> 4; sy <= (y + 1) >> 4; sy++) {
                for (int sz = (z - 1) >> 4; sz <= (z + 1) >> 4; sz++) tickDrawn.add(SectionPos.asLong(sx, sy, sz));
            }
        }
    }

    /** Index over {@code y0} of the highest block a column of T eighths has something in; -1 for none. */
    private static int topIndex(int t) {
        return t <= 0 ? -1 : (t - 1) >> 3;
    }

    /** The state of block {@code y0 + i} of a column showing T eighths at a stage. */
    private BlockState stateAt(Col c, int x, int z, int i, int t, byte stage, boolean quench) {
        if (t <= c.baseE) {
            return i == 0 && c.baseState != null ? c.baseState : Blocks.AIR.defaultBlockState();
        }
        int full = t >> 3, rest = t & 7;
        int top = rest > 0 ? full : full - 1;
        if (i > top) return Blocks.AIR.defaultBlockState();
        int layers = i < full ? 8 : rest;
        if (stage != ROCK && quench) {
            // Quenched against water: a rind of cooling basalt, a partial top as basalt layers (design 3.4, item 1).
            return layers < 8 ? ModBlocks.BASALT_LAYER.get().defaultBlockState().setValue(BasaltLayerBlock.LAYERS, layers)
                    : crust(CoolingCrustBlock.Rock.BASALT);
        }
        if (stage != ROCK) {
            if (i >= top - 1) {
                return ModBlocks.MOLTEN_LAVA.get().defaultBlockState().setValue(MoltenLavaBlock.LAYERS, layers)
                        .setValue(MoltenLavaBlock.STAGE, (int) stage);
            }
            return crust(CoolingCrustBlock.Rock.BASALT);
        }
        if (layers < 8) {
            // The top of a fresh flow is black (round 391, every palette; pahoehoe alone since round 389): a partial
            // top is the layers drawn black (BasaltLayerBlock.SMOOTH).
            return ModBlocks.BASALT_LAYER.get().defaultBlockState().setValue(BasaltLayerBlock.LAYERS, layers)
                    .setValue(BasaltLayerBlock.SMOOTH, !quench);
        }
        if (i == full - 1) {
            if (quench) {
                // Glassy where still lava met still water: one in four obsidian (design 3.4, the honest note).
                return hash(x, z, 0x0B51L) < 0.25 ? rock(Blocks.OBSIDIAN.defaultBlockState(), x, c.y0 + i, z)
                        : rock(Blocks.BASALT.defaultBlockState(), x, c.y0 + i, z);
            }
            // A fresh flow's top sets black and glassy (round 389 pahoehoe, round 391 every flow): blackstone; the body
            // under it and the walls of its steps are vanilla basalt, the columns of a set flow.
            return crust(seaBorn() ? com.jeladastudios.ftsgeology.volcano.island.SeaIslands.crustRock(x, z) : CoolingCrustBlock.Rock.BLACKSTONE);
        }
        if (full >= ENTABLATURE_FROM && i >= full / 3 && i < full - 1) {
            // The entablature of a thick flow: its joints fan and twist, so its columns lie every way (round 375).
            double h = hash(x, z, 0xE47AL + c.y0 + i);
            net.minecraft.core.Direction.Axis axis = h < 0.4 ? net.minecraft.core.Direction.Axis.X
                    : h < 0.8 ? net.minecraft.core.Direction.Axis.Z : net.minecraft.core.Direction.Axis.Y;
            return rock(Blocks.BASALT.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, axis),
                    x, c.y0 + i, z);
        }
        // The colonnade: upright columns, as the cooling front from the ground below sets them (vanilla basalt).
        return rock(Blocks.BASALT.defaultBlockState(), x, c.y0 + i, z);
    }

    /** 1 where this is the lava of an island born at sea, 0 where it is not, -1 not asked yet. */
    private int seaBorn = -1;

    /** An island's sheet goes cold into a mix of rocks (round 420): all of one it lay in the sea as a plate. */
    private boolean seaBorn() {
        if (seaBorn < 0) seaBorn = SeaIslands.on(level, ventX, ventZ) ? 1 : 0;
        return seaBorn == 1;
    }

    /**
     * Whole blocks of rock from which a set flow shows the two tiers of columnar jointing (round 375): a colonnade of
     * upright columns in its lower third, an entablature of fanning, twisted ones above it, under its crust, as thick
     * basalt flows set (Spry 1962, Long and Wood 1986, recalled). Thinner flows are colonnade throughout.
     */
    static final int ENTABLATURE_FROM = 3;

    private static BlockState crust(CoolingCrustBlock.Rock rock) {
        return ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState().setValue(CoolingCrustBlock.AGES, true)
                .setValue(CoolingCrustBlock.ROCK, rock);
    }

    private BlockState rock(BlockState s, int x, int y, int z) {
        return TfcCompat.translate(level, new BlockPos(x, y, z), s);
    }

    /**
     * Whether the flow may set a block where this one stands: air, plants, snow and leaves, a crater's vanilla lava,
     * and what the flow itself wrote there (only blocks from the column's first lava block up are ever written, and
     * those were air, plants or vanilla lava when its ground was read). Never water, a block entity, bedrock, a volcano core or a block a player placed.
     */
    private boolean writable(BlockState s, BlockPos p) {
        if (s.isAir()) return true;
        // A crater's vanilla lava: the ground was read through it, and the flow's lava takes its place.
        if (s.is(Blocks.LAVA)) return true;
        if (s.is(ModBlocks.MOLTEN_LAVA.get())) return true;
        if (!s.getFluidState().isEmpty() || s.hasBlockEntity()) return false;
        if (s.is(Blocks.BEDROCK) || s.is(ModBlocks.VOLCANO_CORE.get())) return false;
        if (PlayerBuilt.contains(level, p)) return false;
        // Obsidian only where this flow's quench could have set it, and never in a portal's frame: a frame cast with a
        // bucket is no block a player placed, and the flow took it for its own glass.
        if (s.is(Blocks.OBSIDIAN)) return hash(p.getX(), p.getZ(), 0x0B51L) < 0.25 && !nearPortal(p);
        if (ownBlock(s)) return true;
        // Fire the flow lit beside a tree, or one that spread, burns where the lava comes: the lava takes its place.
        return s.is(BlockTags.LEAVES) || TerrainProbe.isVegetation(s) || s.is(Blocks.SNOW) || s.is(BlockTags.FIRE)
                // Ash that fell there since the ground was read (round 416): the lava takes it in. Refused, a rising
                // lake left a hole a block deep over every column a little ash lay on.
                || s.is(ModBlocks.VOLCANIC_ASH.get());
    }

    /** Whether a nether portal stands next to this block: the block is part of a lit frame. */
    private boolean nearPortal(BlockPos p) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (level.getBlockState(p.relative(d)).is(Blocks.NETHER_PORTAL)) return true;
        }
        return false;
    }

    /** A block the flow itself writes (its basalt translated on a TFC world too). */
    private static boolean ownBlock(BlockState s) {
        return s.is(ModBlocks.MOLTEN_LAVA.get()) || s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || s.is(ModBlocks.BASALT_LAYER.get())
                || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.OBSIDIAN)
                || TfcCompat.isRock(s);
    }

    // ------------------------------------------------------------------ the client's field

    /** Game ticks between two snapshots of the field, as the physics ticks come. */
    static final int FIELD_TICKS = PHYSICS_TICKS;
    /** Game ticks between two keyframes to everyone watching. */
    static final int KEYFRAME_TICKS = 200;
    /** The most bytes a keyframe part may hold; one part a tick to a player. */
    static final int KEY_PART_BYTES = 32 * 1024;
    /** How far from the flow's columns a player is sent its field, blocks, and the slack before he is let go. */
    static final int FIELD_RANGE = 256, FIELD_SLACK = 32;

    /**
     * The tick's work for the client's field: every {@link #FIELD_TICKS} ticks a snapshot of the live columns and the
     * ring ahead of the front, and its delta to every player watching; every tick one keyframe part to each player
     * that has one to come (a new watcher, or every {@link #KEYFRAME_TICKS} ticks everyone).
     *
     * <p>A column's surface goes out as its true height (molten and set lava over its ground, {@code
     * lavaThicknessScale} as written), or the top of the block written there if that stands higher: the written level
     * moves only by two eighths at a time and a live column shows at least one, so the block can stand above the true
     * height, and the mesh must never be under the block (design 2.4, rule 1).</p>
     */
    private void field(long now) {
        if (track == null) {
            Col v = cols.get(key(ventX, ventZ));
            int baseY = v == null ? level.getSeaLevel() : v.y0;
            track = new FieldTrack(flowId, ventX, ventZ, baseY);
            // Nye's plastic toe, L = rho g H^2 / (2 tau), for a 2 m sheet at the type's yield near its eruption heat.
            double tau = Math.max(10.0, grid.rheology.yieldStrength(1400.0));
            double toe = 2600.0 * 9.81 * 4.0 / (2.0 * tau) / (eighthM * 8.0);
            track.toeLength = (int) Math.max(0, Math.min(255, Math.round(toe * 16.0)));
            lastKeyframe = now;
        }
        boolean done = state == State.DONE;
        if (done || lastField == Long.MIN_VALUE || now - lastField >= FIELD_TICKS) snapshot(now, done);
        if (done) return;
        // Keyframe parts: a new watcher's own first, else the one to everyone.
        if (periodic != null && periodic.done()) periodic = null;
        byte[] commonBytes = null;
        for (java.util.Map.Entry<ServerPlayer, FieldTrack.KeyStream> e : watchers.entrySet()) {
            FieldTrack.KeyStream own = e.getValue();
            byte[] bytes;
            if (own != null) {
                bytes = track.keyPart(own, now, FIELD_TICKS, KEY_PART_BYTES).encode();
                if (own.done()) e.setValue(null);
            } else if (periodic != null) {
                if (commonBytes == null) commonBytes = track.keyPart(periodic, now, FIELD_TICKS, KEY_PART_BYTES).encode();
                bytes = commonBytes;
            } else {
                continue;
            }
            keyBytes += bytes.length;
            fieldBytes += bytes.length;
            ModNetwork.sendTo(e.getKey(), new LavaFieldPacket(bytes));
        }
        // A periodic part built for nobody (everyone still on his own keyframe) is still a step of the stream.
        if (periodic != null && commonBytes == null && !watchers.isEmpty()) track.keyPart(periodic, now, FIELD_TICKS, KEY_PART_BYTES);
    }

    /** One snapshot of the field: the columns put, the delta sent, the watchers brought up to date. */
    private void snapshot(long now, boolean done) {
        long prev = lastField == Long.MIN_VALUE ? now : lastField;
        lastField = now;
        fieldSnaps++;
        arrivals.begin(now, FIELD_TICKS);
        track.begin();
        fieldMinX = fieldMinZ = Integer.MAX_VALUE;
        fieldMaxX = fieldMaxZ = Integer.MIN_VALUE;
        double mpb = eighthM * 8.0;
        double modelPerTick = clock() / 20.0;
        double gridTime = grid.time();
        double dt = grid.dt();
        if (!done) {
            grid.visitField((x, z, h, deposit, crust, bits, firstLava, outflow, dir) -> {
                Col c = cols.get(key(x, z));
                if (c == null) return;
                long liveTick = now;
                if (!Double.isNaN(firstLava) && modelPerTick > 0) {
                    liveTick = now - Math.round((gridTime - firstLava) / modelPerTick);
                    liveTick = Math.max(prev, Math.min(now, liveTick));
                }
                long arrive = arrivals.live(x, z, liveTick, (bits & LavaGrid.BIT_ASLEEP) == 0);
                double ground = (c.y0 * 8 + c.baseE) / 8.0;
                double top = ground + CoolGround.shownDepth(h + deposit + pondLift(x, z, h + deposit), thickScale) / mpb;
                // A live column shows at least an eighth, as its block will once written (round 389): a thin front
                // was drawn a few hundredths of a block thick, under the grass, and showed only when its section's
                // blocks were written, every two seconds on flat ground.
                if (h > 0.0) top = Math.max(top, ground + 1.0 / 8.0);
                if (c.written) top = Math.max(top, (c.y0 * 8 + c.shownT) / 8.0);
                int crustQ = (bits & (LavaGrid.BIT_TORN | LavaGrid.BIT_CHANNEL)) != 0 ? 0
                        : (int) Math.max(0, Math.min(255, Math.round(crust / (HOT_AT * crustScale(x, z)) * 255.0)));
                int lakeQ = lakeCrustQ(x, z);
                if (lakeQ >= 0) crustQ = lakeQ;
                int vel = 0;
                if (dir >= 0 && h > 1e-3 && outflow > 0) {
                    double blocksPerSecond = outflow / dt / (mpb * h) / mpb * clock();
                    vel = (dir * 2) << 4 | LavaField.speedClass(blocksPerSecond);
                }
                int out = ((bits & LavaGrid.BIT_CHANNEL) != 0 ? 1 << 3 : 0) | ((bits & LavaGrid.BIT_LEVEE) != 0 ? 1 << 4 : 0);
                put(x, z, top, ground, crustQ, vel, arrive, out);
            });
            arrivals.ring((x, z) -> {
                if (!Loaded.chunk(level, x >> 4, z >> 4)) return false;
                Col c = cols.get(key(x, z));
                if (c != null) return !c.written || c.shownT <= c.baseE;
                long k = key(x, z);
                if (noGround.contains(k)) return false;
                if (!Double.isNaN(ground(x, z))) return true;
                noGround.add(k);
                return false;
            }, (x, z, arrive) -> {
                Col c = cols.get(key(x, z));
                if (c == null || uphill(x, z, c)) return;
                double ground = (c.y0 * 8 + c.baseE) / 8.0;
                put(x, z, ground, ground, 0, 0, arrive, 0);
            });
            track.lobe = arrivals.lobe();
        }
        // The vent, its fountain and the wind over it, for the client's spray, soot and steam (round 375).
        track.ventX = ventX;
        track.ventZ = ventZ;
        Col vc = cols.get(key(ventX, ventZ));
        track.ventY = vc == null ? track.ventY : vc.y0 + Math.floorDiv(Math.max(vc.shownT, vc.wantT), 8);
        // Only while the vent pours: a stopped, paused or setting flow plays no fountain.
        track.fountain = done || state != State.RUNNING || paused ? 0 : (int) Math.round(com.jeladastudios.ftsgeology.volcano.lava.Fountain.blocks(
                grid.rate(), type, eighthM * 8.0));
        if (now - windAt >= 100) {
            windAt = now;
            double[] w = com.jeladastudios.ftsgeology.weather.Atmosphere.wind(level, ventX, ventZ);
            track.windX = (int) Math.round(w[0] * 200.0);
            track.windZ = (int) Math.round(w[1] * 200.0);
        }
        LavaField d = track.delta(now, FIELD_TICKS, done ? LavaField.DONE : 0);
        byte[] bytes = d.encode();
        lastDeltaBytes = bytes.length;
        biggestDelta = Math.max(biggestDelta, bytes.length);
        // Who watches: players in this level near the field's columns (or the vent, before it has any).
        boolean none = fieldMinX == Integer.MAX_VALUE;
        int x0 = none ? ventX : fieldMinX, x1 = none ? ventX : fieldMaxX;
        int z0 = none ? ventZ : fieldMinZ, z1 = none ? ventZ : fieldMaxZ;
        for (java.util.Iterator<ServerPlayer> wi = watchers.keySet().iterator(); wi.hasNext(); ) {
            ServerPlayer p = wi.next();
            if (p.isRemoved() || p.level() != level) {
                wi.remove(); // his client lets the level's flows go itself
            } else if (far(p, x0, x1, z0, z1) > FIELD_RANGE + FIELD_SLACK) {
                // Let go for distance: his client is told to forget the flow, so that if he comes back he starts
                // afresh from his own keyframe and keeps no tile that emptied while he was away.
                wi.remove();
                if (!done) ModNetwork.sendTo(p, new LavaFieldPacket(track.forget(now).encode()));
            }
        }
        for (ServerPlayer p : level.players()) {
            if (done || watchers.containsKey(p)) continue;
            if (far(p, x0, x1, z0, z1) > FIELD_RANGE) continue;
            watchers.put(p, new FieldTrack.KeyStream(track.tileKeys()));
        }
        for (ServerPlayer p : watchers.keySet()) {
            ModNetwork.sendTo(p, new LavaFieldPacket(bytes));
            fieldBytes += bytes.length;
        }
        if (!done && now - lastKeyframe >= KEYFRAME_TICKS) {
            lastKeyframe = now;
            periodic = new FieldTrack.KeyStream(track.tileKeys());
        }
        if (done) watchers.clear();
    }

    /**
     * Whether a column of the ring ahead of the front stands over every live lava within two columns of it (round
     * 389): lava does not run up a wall, so the client is not told it will arrive there. A lake against a crater's wall
     * kept its edge cells awake while it rose, and the ring foretold the wall's top columns at every snapshot; the
     * client took them in, drew a sheet of no thickness flush on the rock and coated the wall down to the lake, which
     * showed as glowing seams along the wall's block edges and a strip of lava standing on a riser. An eighth of give.
     */
    private boolean uphill(int x, int z, Col c) {
        int g = c.y0 * 8 + c.baseE;
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                if (dx == 0 && dz == 0) continue;
                Col n = cols.get(key(x + dx, z + dz));
                if (n == null || n.wantStage == ROCK || n.wantT <= n.baseE) continue;
                if (n.y0 * 8 + n.wantT + 1 >= g) return false;
            }
        }
        return true;
    }

    private void put(int x, int z, double top, double ground, int crust, int vel, long arrive, int bits) {
        int topQ = (int) Math.round((top - track.baseY) * 16.0);
        topQ = Math.max(LavaField.ABSENT + 1, Math.min(Short.MAX_VALUE, topQ));
        int thick = (int) Math.max(0, Math.min(255, Math.round((top - ground) * 16.0)));
        track.put(x, z, (short) topQ, thick, crust, vel, arrive, bits);
        fieldMinX = Math.min(fieldMinX, x);
        fieldMaxX = Math.max(fieldMaxX, x);
        fieldMinZ = Math.min(fieldMinZ, z);
        fieldMaxZ = Math.max(fieldMaxZ, z);
    }

    /** How far a player stands from the box of the field's columns, across the ground. */
    private static double far(ServerPlayer p, int x0, int x1, int z0, int z1) {
        double dx = Math.max(0, Math.max(x0 - p.getX(), p.getX() - (x1 + 1)));
        double dz = Math.max(0, Math.max(z0 - p.getZ(), p.getZ() - (z1 + 1)));
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * The mean cost of each part of a tick since status last asked, ms, the blocks and columns written a second, and
     * the columns waiting; the sums start again.
     */
    String partsStatus() {
        double n = Math.max(1L, iTicks);
        double secs = n / 20.0;
        String s = String.format(java.util.Locale.ROOT,
                "LAVA_MEAN ticks=%d total=%.3f steps=%.3f refresh=%.3f writes=%.3f sets=%.3f field=%.3f touchJobs=%.3f other=%.3f ms; "
                        + "blocks/s=%.1f worstTickBlocks=%d handedLeft=%d cols/s=%.1f waiting=%d; "
                        + "cols first/level/stage/rock/idle=%d/%d/%d/%d/%d blocks=%d/%d/%d/%d sections sent/s=%.1f drawn/s=%.1f",
                iTicks, iTotal / 1e6 / n, iSteps / 1e6 / n, iRefresh / 1e6 / n, iWrites / 1e6 / n, iSets / 1e6 / n,
                iField / 1e6 / n, iTouch / 1e6 / n, (iTotal - iSteps - iRefresh - iWrites - iField - iTouch) / 1e6 / n, iBlocks / secs,
                worstTickBlocks, handed.size(), iColumns / secs, waitingColumns(), iColFirst, iColLevel, iColStage, iColRock, iColIdle,
                iSetFirst, iSetLevel, iSetStage, iSetRock, iSecSent / secs, iSecDrawn / secs);
        lastTicks = iTicks;
        iTicks = iTotal = iSteps = iRefresh = iWrites = iSets = iField = iBlocks = iColumns = iTouch = 0L;
        worstTickBlocks = 0L;
        iColFirst = iColLevel = iColStage = iColRock = iColIdle = iSetFirst = iSetLevel = iSetStage = iSetRock = 0L;
        iSecSent = iSecDrawn = 0L;
        return s;
    }

    /** Ticks of the last {@link #partsStatus} interval, for the interaction means. */
    long lastTicks;

    /** The interaction figures for the status line, over the interval {@link #partsStatus} just closed. */
    String touchStatus() {
        return touch.status(lastTicks) + " changesRead=" + changesRead + " woke=" + changesWoke + " regrounds=" + regrounds
                + " hollowsFilled=" + hollowsFilled;
    }

    /**
     * How the written lava and the drawn sheet meet the steps of the ground, for the status line (round 355, item L2):
     * <ul>
     * <li>the molten blocks written; those with nothing solid under them (hanging); those beside a step, a side open
     *     to a column whose top lies a block or more under the block's base, and beside a drop, two blocks or more;
     *     and the open-stage ones of those beside a drop, whose side shows glowing lava over it;</li>
     * <li>the columns written two eighths or more thicker than the model's sheet stands now, and the most;</li>
     * <li>the walls of the steps between two columns of the flow side by side, in square blocks: the whole step from
     *     the lower surface to the higher, which the client once drew all in lava, and the part of it over the higher
     *     column's own ground, its own lava; the rest is the ground's step; and of its own lava the part over a drop
     *     ({@code LavaSheet.DROP}), which the client draws as crust;</li>
     * <li>the sides of the sheet at its edge, its own lava over its ground, and the part of them over a drop as far as
     *     the flow has read the ground beyond.</li>
     * </ul>
     * Reads a few blocks a column, once a status: never on a tick.
     */
    String wallStatus() {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int molten = 0, hanging = 0, byStep = 0, byDrop = 0, openByDrop = 0, thicker = 0, mostThicker = 0;
        for (Long2ObjectOpenHashMap.Entry<Col> e : cols.long2ObjectEntrySet()) {
            Col c = e.getValue();
            if (!c.written || c.shownStage == ROCK || c.shownT <= c.baseE) continue;
            int x = kx(e.getLongKey()), z = kz(e.getLongKey());
            int over = c.shownT - c.wantT;
            if (over >= 2) {
                thicker++;
                mostThicker = Math.max(mostThicker, over);
            }
            for (int i = 0; i <= topIndex(c.shownT); i++) {
                int y = c.y0 + i;
                BlockState s = level.getBlockState(p.set(x, y, z));
                if (!s.is(ModBlocks.MOLTEN_LAVA.get())) continue;
                molten++;
                if (open(level.getBlockState(p.set(x, y - 1, z)))) hanging++;
                // How far the top beside it lies under the block's base, at most two blocks, the deepest of its sides.
                int deepest = 0;
                for (int d = 0; d < 4 && deepest < 2; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    int k = 0;
                    while (k < 3 && open(level.getBlockState(p.set(nx, y - k, nz)))) k++;
                    deepest = Math.max(deepest, k - 1);
                }
                if (deepest >= 1) byStep++;
                if (deepest >= 2) {
                    byDrop++;
                    if (s.getValue(MoltenLavaBlock.STAGE) == MoltenLavaBlock.OPEN) openByDrop++;
                }
            }
        }
        // The steps of the drawn sheet: each pair of live columns side by side once (east and south of each).
        double mpb = eighthM * 8.0;
        it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap top = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        grid.visitLive((x, z, h, deposit, crust, bits) -> {
            Col c = cols.get(key(x, z));
            if (c == null) return;
            double t = (c.y0 * 8 + c.baseE) / 8.0 + CoolGround.shownDepth(h + deposit, thickScale) / mpb;
            if (c.written) t = Math.max(t, (c.y0 * 8 + c.shownT) / 8.0);
            top.put(key(x, z), t);
        });
        double whole = 0.0, own = 0.0, lip = 0.0, edge = 0.0, edgeLip = 0.0, tallest = 0.0;
        long tallestAt = 0L;
        for (it.unimi.dsi.fastutil.longs.Long2DoubleMap.Entry e : top.long2DoubleEntrySet()) {
            int x = kx(e.getLongKey()), z = kz(e.getLongKey());
            Col self = cols.get(e.getLongKey());
            double selfGround = (self.y0 * 8 + self.baseE) / 8.0;
            // Its sides at the edge of the sheet: its own lava over its ground, over a drop where the ground beyond
            // (as far as the flow has read it) lies two blocks or more under its own.
            for (int d = 0; d < 4; d++) {
                long nk = d == 0 ? key(x + 1, z) : d == 1 ? key(x - 1, z) : d == 2 ? key(x, z + 1) : key(x, z - 1);
                if (top.containsKey(nk)) continue;
                double wall = e.getDoubleValue() - selfGround;
                edge += wall;
                Col beyond = cols.get(nk);
                if (beyond != null && (beyond.y0 * 8 + beyond.baseE) / 8.0 <= selfGround - 2.0) edgeLip += wall;
            }
            for (int d = 0; d < 2; d++) {
                long nk = d == 0 ? key(x + 1, z) : key(x, z + 1);
                if (!top.containsKey(nk)) continue;
                double a = e.getDoubleValue(), b = top.get(nk);
                long hiKey = a >= b ? e.getLongKey() : nk;
                Col hi = cols.get(hiKey);
                double hiTop = Math.max(a, b), loTop = Math.min(a, b);
                double hiGround = (hi.y0 * 8 + hi.baseE) / 8.0;
                whole += hiTop - loTop;
                double mine = Math.max(0.0, hiTop - Math.max(loTop, hiGround));
                if (hiTop - loTop - mine > tallest) {
                    tallest = hiTop - loTop - mine;
                    tallestAt = hiKey;
                }
                own += mine;
                if (loTop <= hiGround - 2.0) lip += mine;
            }
        }
        return String.format(java.util.Locale.ROOT,
                "LAVA_WALLS molten=%d hanging=%d byStep=%d byDrop=%d openByDrop=%d thicker=%d most=%d stepWall=%.1f ownWall=%.1f "
                        + "groundWall=%.1f lipWall=%.1f edgeWall=%.1f edgeLip=%.1f tallestRiser=%.1f at %d %d",
                molten, hanging, byStep, byDrop, openByDrop, thicker, mostThicker, whole, own, whole - own, lip, edge, edgeLip,
                tallest, kx(tallestAt), kz(tallestAt));
    }

    /**
     * The flow's character for the status (round 394, Y1): its kind of effusion and lava, the rate it pours now and at
     * its peak, the fountain over its vent in blocks (0 once the vent has stopped), its crater's lake (molten for a lake
     * that stays, crusts for one that sets, none outside a crater), and the timelapse factor with the model hours run
     * a game second, so that a test can see the factor speed the model and the crust's cooling alike. Reads no blocks.
     */
    String characterStatus() {
        double now = grid.rate();
        double fountainNow = state != State.RUNNING || paused ? 0.0
                : com.jeladastudios.ftsgeology.volcano.lava.Fountain.blocks(now, type, eighthM * 8.0);
        String lake = fateName();
        double ticksRun = Math.max(1L, ticks);
        return String.format(java.util.Locale.ROOT,
                "LAVA_KIND x=%d z=%d kind=%s lava=%s rate=%.1f peak=%.1f fountain=%.1f lake=%s lapse=%d crust_lapse=%d model_s_per_game_s=%.1f",
                ventX, ventZ, effusion.name().toLowerCase(java.util.Locale.ROOT), type.name().toLowerCase(java.util.Locale.ROOT),
                now, qPeak, fountainNow, lake, timelapse, com.jeladastudios.ftsgeology.block.CoolingCrustBlock.lapse,
                grid.time() / (ticksRun / 20.0));
    }

    /**
     * The set flow's figures for the status line and the flow's end (round 355, the cooled ground): over the columns
     * where molten lava was written, those set into rock and those that set into nothing; the eighths of rock; the
     * columns by thickness of rock; the whole rock blocks and the tops by layers; the pairs of columns side by side
     * whose rock differs by more than an eighth, and those whose set surfaces break the cooled ground's rule
     * ({@link CoolGround}); the columns at the flow's edge, and those standing more than the rule lets them over the
     * ground beyond. Reads no blocks.
     */
    String coolStatus() {
        int cooled = 0, holes = 0, full = 0, edges = 0, edgeBad = 0, pairs = 0, stepGt1 = 0, ruleBad = 0;
        long eighths = 0;
        int[] byE = new int[6];
        int[] tops = new int[8];
        for (Long2ObjectOpenHashMap.Entry<Col> en : cols.long2ObjectEntrySet()) {
            Col c = en.getValue();
            if (!c.everLava) continue;
            int x = kx(en.getLongKey()), z = kz(en.getLongKey());
            int e = c.shownStage == ROCK ? Math.max(0, c.shownT - c.baseE) : Math.max(0, c.wantT - c.baseE);
            if (e == 0) {
                holes++;
            } else {
                cooled++;
                eighths += e;
                byE[e == 1 ? 0 : e == 2 ? 1 : e == 3 ? 2 : e < 8 ? 3 : e < 16 ? 4 : 5]++;
                full += c.shownT >> 3;
                tops[c.shownT & 7]++;
            }
            int g = c.y0 * 8 + c.baseE, s = g + e;
            for (int d = 0; d < 4; d++) {
                long nk = d == 0 ? key(x + 1, z) : d == 1 ? key(x, z + 1) : d == 2 ? key(x - 1, z) : key(x, z - 1);
                Col o = cols.get(nk);
                if (o == null) continue;
                int og = o.y0 * 8 + o.baseE;
                if (!o.everLava) {
                    edges++;
                    if (!CoolGround.fits(s, g, og, og)) edgeBad++;
                    continue;
                }
                if (d >= 2) continue; // each pair of the flow's own once
                int oe = o.shownStage == ROCK ? Math.max(0, o.shownT - o.baseE) : Math.max(0, o.wantT - o.baseE);
                pairs++;
                if (Math.abs(e - oe) > 1) stepGt1++;
                if (!CoolGround.fits(s, g, og + oe, og) || !CoolGround.fits(og + oe, og, s, g)) ruleBad++;
            }
        }
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < 8; i++) t.append(i == 0 ? "" : ",").append(tops[i]);
        return String.format(java.util.Locale.ROOT,
                "LAVA_COOL cooled=%d holes=%d eighths=%d fullBlocks=%d e1=%d e2=%d e3=%d e4to7=%d e8to15=%d e16up=%d "
                        + "tops0to7=%s pairs=%d stepGt1=%d ruleBad=%d edgeSides=%d edgeBad=%d moved=%d cut=%d filled=%d changed=%d evenMs=%.2f rockFirst=%d draped=%d/%d kept=%d",
                cooled, holes, eighths, full, byE[0], byE[1], byE[2], byE[3], byE[4], byE[5], t, pairs, stepGt1, ruleBad,
                edges, edgeBad, smoothMoved, smoothCut, evenFilled, evenChanged, evenNanos / 1e6, rockFirst, draped, drapeAsked, drapeKept);
    }

    /** Eighths of rock the cooled ground's evening-out moved and took off ({@link CoolGround}). */
    long smoothMoved, smoothCut;

    /** Nothing solid to stand on or to hold lava in: air, a plant, fire, snow. */
    private static boolean open(BlockState s) {
        return s.isAir() || s.is(BlockTags.FIRE) || s.is(Blocks.SNOW) || TerrainProbe.isVegetation(s);
    }

    /** The field's figures for the status line. */
    String fieldStatus() {
        if (track == null) return "LAVA_FIELD none";
        double secs = Math.max(1L, ticks) / 20.0;
        return String.format(java.util.Locale.ROOT,
                "LAVA_FIELD id=%d cols=%d fronts=%d pace=%.1f lobe=%d watchers=%d snaps=%d mean=%.3f worst=%.3f ms "
                        + "lastDelta=%dB biggestDelta=%dB keyframes=%dB sent=%.0fB/s",
                flowId, track.columns(), arrivals.fronts(), arrivals.pace(), arrivals.lobe(), watchers.size(), fieldSnaps,
                ticks == 0 ? 0.0 : fieldNanos / 1e6 / ticks, fieldWorst / 1e6, lastDeltaBytes, biggestDelta, keyBytes,
                fieldBytes / secs);
    }

    // ------------------------------------------------------------------ status

    LavaGrid grid() {
        return grid;
    }

    /** Model seconds a game second this flow runs at, its timelapse included. */
    double clock() {
        return perPhysics * timelapse * new LavaSettings().dt * 20.0 / PHYSICS_TICKS;
    }

    /**
     * How many times faster than its own clock this flow runs (round 375, {@code /geology lava timelapse}): its
     * spreading, crusting and setting alike, for watching one flow and its cooling in a few minutes. 1 normal.
     */
    int timelapse = 1;

    /** What this flow's tick took last time, nanoseconds: the order the tick's pot is shared in (round 394, Y1). */
    long lastTickNanos;
    /** The most a timelapse may be. */
    static final int TIMELAPSE_MOST = 20;

    double meanMs() {
        return ticks == 0 ? 0.0 : tickNanos / 1e6 / ticks;
    }

    double worstMs() {
        return worstNanos / 1e6;
    }

    double recentWorstMs() {
        long w = 0;
        for (long r : recent) w = Math.max(w, r);
        return w / 1e6;
    }

    int owed() {
        return owed;
    }

    int columns() {
        int n = 0;
        for (Col c : cols.values()) if (c.written && c.shownT > c.baseE) n++;
        return n;
    }

    /**
     * The box the written columns lie in, {x0, z0, x1, z1} inclusive, or null for none: what {@link LavaWeathering}
     * keeps of a finished flow (round 385).
     */
    int[] footprint() {
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (Long2ObjectOpenHashMap.Entry<Col> e : cols.long2ObjectEntrySet()) {
            Col c = e.getValue();
            if (!c.written || c.shownT <= c.baseE) continue;
            int x = kx(e.getLongKey()), z = kz(e.getLongKey());
            x0 = Math.min(x0, x);
            z0 = Math.min(z0, z);
            x1 = Math.max(x1, x);
            z1 = Math.max(z1, z);
        }
        return x0 > x1 ? null : new int[] {x0, z0, x1, z1};
    }

    /** The columns {@link #footprint} boxes, each marked (round 406): the flow's own ground, for {@link LavaWeathering}. */
    com.jeladastudios.ftsgeology.volcano.lava.FlowMask mask() {
        com.jeladastudios.ftsgeology.volcano.lava.FlowMask out = new com.jeladastudios.ftsgeology.volcano.lava.FlowMask();
        for (Long2ObjectOpenHashMap.Entry<Col> e : cols.long2ObjectEntrySet()) {
            Col c = e.getValue();
            if (c.written && c.shownT > c.baseE) out.add(kx(e.getLongKey()), kz(e.getLongKey()));
        }
        return out;
    }

    /** How far from the vent the furthest written column lies, blocks. */
    int reach() {
        double best = 0.0;
        for (Long2ObjectOpenHashMap.Entry<Col> e : cols.long2ObjectEntrySet()) {
            Col c = e.getValue();
            if (!c.written || c.shownT <= c.baseE) continue;
            double d = Math.hypot(kx(e.getLongKey()) - ventX, kz(e.getLongKey()) - ventZ);
            if (d > best) best = d;
        }
        return (int) Math.round(best);
    }
}
