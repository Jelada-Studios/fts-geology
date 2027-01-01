// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.SetCache;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * The channels and lakes drawn over the drainage lattice, as the lengths a column is measured against.
 *
 * <p>Every node owns a cell: the points nearer to it, in the barycentric sense, than to the other two corners of the
 * triangle they lie in. The cells cover the ground without overlapping, and whatever a node draws stays inside its own
 * cell, so the rivers of different nodes cannot cross. Water passes from one cell to the next at the lowest point of
 * the line between them -- where the valley crosses it, not half way along the edge -- and inside a cell it follows
 * the valley, traced over the ground on a fine grid.</p>
 *
 * <p>A river ends where another water begins. A river that joins a bigger one is carried on through the bigger one's
 * cell to its channel; a river running into a lake, to the lake's water; into the sea, to where the ground goes under
 * the sea. The node that receives the water draws those last reaches, so two rivers joining the same channel meet it one
 * after the other and never cross. A lake is not drawn from its nodes but from the hollow itself: the ground under its
 * water, flooded out from its deepest points and no further than a few steps past its own cells.</p>
 *
 * <p>The water comes down the river and never goes up. At every point it is under the filled surface and a block under
 * the lower of the two banks, and no higher than it was just upstream.</p>
 */
final class RiverPieces {

    static final byte CHANNEL = 0, LAKE = 1, JOIN = 2;

    /** Blocks between the points of a length, at the normal world's layout. */
    static final double STEP = 8.0;
    /** The deepest a channel is cut under its water, in blocks at the normal world's layout. */
    static final double DEPTH = 3.0;
    /** A new stream's half width in blocks, in any layout: a rill two blocks across, with no gaps down its middle. */
    static final double HALF_MIN = 0.75;
    /** A grown river's half width, at the normal world's layout. */
    static final double HALF_GROWN = 7.0;
    /**
     * How fast a stream widens with the ground it drains: the power of the drained share its width follows. At 1.5 a
     * river that drained half the most any does was still a third of the width of the widest, and a stream stayed a
     * rill for most of its way down; at 0.6 it is two thirds.
     */
    static final double WIDEN = 0.6;
    /** How deep a stream runs for its width: a rill a block and a half, a river its full depth. */
    static final double DEPTH_LEAST = 1.5, DEPTH_BASE = 0.6, DEPTH_PER_HALF = 0.6;
    /** How steeply a channel's wall climbs out of its bed, and how far over the water it is carried. */
    static final double WALL = 2.0, BANK_RISE = 2.0;
    /** How far under its water a lake's floor lies, where the hollow is not already deeper. */
    static final double LAKE_BED = 2.0;
    /**
     * A hollow shallower than this is not a lake: the river cuts through its rim instead. Most of the hollows the
     * lattice finds on flat ground are a block deep or less -- noise in the ground, not lakes -- and filled, they
     * dotted every plain with ponds and put a tenth of the land under water.
     */
    static final double LAKE_MIN_DEPTH = 4.0;
    /** The least depth an arid hollow's lake, held under its brim, is drawn at: a salt lake is a shallow sheet. */
    static final double HELD_MIN_DEPTH = 1.0;

    /** Whether a lake is one held under its brim with no way out: an arid basin's, in the relief world only. */
    private static boolean held(DrainageLattice.Lake lake) {
        return lake.closed() && lake.members.length > 0 && com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief();
    }

    /** Whether the drawn lake of this owner is one held under its brim ({@link #held}): an arid basin's, a salt lake. */
    boolean held(LakeMask mask) {
        return held(lat.lake(mask.owner));
    }
    /** How far under its raw ground a channel may be cut; the density clamps the cut at this. */
    static final double MAX_SHAVE = 12.0;
    /** The deepest gorge a channel cuts through a hill in its way, in blocks at the normal world's layout. */
    static final double CUT_MAX = 32.0;
    /** The share of springs that rise in an eye, and how wide an eye is, in blocks at the normal world's layout. */
    static final double EYE_SHARE = 0.4, EYE_HALF = 1.8;
    /** How many points a river out of a lake keeps the lake's level for. */
    static final int LAKE_HOLD = 2;
    /**
     * How far from a river's mouth the water it runs into may reach and still be a lagoon, how wide a bar may be cut
     * through, in blocks at the normal world's layout, and the step the water is searched at.
     */
    static final double INLET_REACH = 64.0, INLET_BAR = 16.0, INLET_STEP = 4.0;
    /** The most water a lagoon may hold, in steps of the search, before it is taken for the sea. */
    static final int INLET_BUDGET = 3000;
    /** A fall of this many blocks between two points, and the points below it that get a plunge pool. */
    static final double POOL_FALL = 4.0, POOL_WIDE = 1.8, POOL_DIG = 0.3, POOL_DIG_MAX = 3.0;
    static final int POOL_RUN = 3;
    /** How much of its width a torrent keeps, and the gradients that ramp between a torrent and a lowland river. */
    static final double STEEP_NARROW = 0.7, STEEP_FROM = 0.15, STEEP_OVER = 0.5;
    /**
     * The most a channel's width changes from one point to the next, as a ratio. A torrent is narrower than the river
     * it becomes, but a steep length drawn a third as wide as the gentle ones either side of it read as a river pinched
     * shut and let out again.
     */
    static final double WIDTH_STEP = 1.2;
    /**
     * In worlds made since RIVER_SHAPES (round 165): a torrent keeps four fifths of its width, a plunge pool widens it by
     * a quarter and is dug at most a block and a half deeper, and the width changes by no more than this many blocks
     * every sixteen.
     */
    static final double STEEP_NARROW_SHAPED = 0.8, POOL_WIDE_SHAPED = 1.25, POOL_DIG_SHAPED = 1.5, WIDTH_PER_16 = 1.0;
    /**
     * RIVER_FALLS (round 313, see {@link FallPlan}): a length falling more than FALL_SLOPE a block is steep; a run of steep
     * lengths dropping at least FALL_LEAST blocks (a height: not times the world's width) comes down as falls at its top, none over
     * FALL_MAX where the run's points allow (the curtain RiverWater hangs before LAKE_OUTLETS, well under its spill). Under
     * a fall the water lies FALL_BELOW a block over the reach's end level, and the lip lies FALL_LIP_IN blocks into the
     * fall's length.
     */
    static final double FALL_SLOPE = 1.0 / 3.0, FALL_LEAST = 6.0, FALL_MAX = 16.0, FALL_BELOW = 0.05, FALL_LIP_IN = 1.0;
    /**
     * RIVER_FALLS: a fall's plunge pool is dug FALL_POOL of the fall's height under the bed, at most FALL_POOL_MAX blocks
     * (times the world's width), and shallows back to the plain bed over the FALL_POOL_RUN points below it.
     */
    static final double FALL_POOL = 0.4, FALL_POOL_MAX = 4.0;
    /** RIVER_FALLS (round 316): how far inside the pool's width a fall's lip stays either side, blocks. */
    static final double LIP_INSIDE = 1.5;
    static final int FALL_POOL_RUN = 2;
    /**
     * CREEK_MOUTHS: up to this half width a river is a creek ({@link Creek}), blocks: four blocks across where it comes
     * down steeply (STEEP_NARROW_SHAPED), and so at any fall of its own.
     */
    static final double CREEK_HALF = 2.5;
    /**
     * CREEK_MOUTHS: the most a creek's bed lies under its water in the pool at a fall's foot and on its way into a lake,
     * blocks: two blocks of water wherever the water stands in its block.
     */
    static final double CREEK_DEEP = 1.5;
    /**
     * WIDE_MOUTHS: how far under a lake's water the bed of a river comes in, at most, blocks: a grown river's own depth.
     * The pool under a fall at the shore is left behind there and not carried into the lake.
     */
    static final double MOUTH_DEEP = DEPTH + 1.0;
    /** WIDE_MOUTHS: how far out from the shore a river's bed comes up a block to the lake's floor, blocks. */
    static final double MOUTH_TREAD = 4.0;
    /**
     * RIVER_FALLS: what a river fall's two pieces carry as their {@code under}: the piece above the lip and the piece
     * below it. Under nought, so neither is {@link RiverNetwork.Point#sunk}; a stretch gone underground is marked 1 over
     * them.
     */
    static final byte FALL_TOP = -1, FALL_FOOT = -2;
    /**
     * FALL_BREAKS: how many counts {@link FallBreaks#lay} is handed: FallPlan's four (runs, runs too short, falls laid,
     * ends taken down to a join), then breaks found, cascade steps laid and steps left at a join, and one spare.
     */
    static final int FALL_COUNTS = 8;
    /**
     * FALL_BREAKS: the ground along a length is read every BREAK_SAMPLE blocks at most (between its points, only where
     * the break test asks), and past either end at BREAK_PAST and twice that along the end's own direction, for the
     * slope round a place near the end. Blocks, whatever the world's width: the test is on blocks of ground.
     */
    static final double BREAK_SAMPLE = 4.0, BREAK_PAST = 16.0;
    /** How much deeper under the sea, per unit of layout past the normal world's, a mouth is carried out to. */
    static final double MOUTH_DEEPER = 2.0;
    /** A river that the ground closes round ends in a pond this wide, as a share of the lattice cell. */
    static final double SINK_HALF = 0.33;
    /** Where a river's length is counted from, for a river that leaves a lake: far enough that no spring opens there. */
    private static final float FROM_LAKE = 1.0e4f;

    /**
     * How a way through a cell is weighed. A step costs its length, times one more for every VALLEY blocks (at the
     * normal layout) it stands over the lower end of the way, times a slow noise that lets a way across flat ground
     * wander; climbing costs UPHILL a block on top. Water keeps to the floor of its valley and, where there is none,
     * meanders.
     */
    private static final double VALLEY = 3.0, UPHILL = 2.0, WIGGLE = 1.5, WIGGLE_WAVE = 3.0;
    /**
     * Blocks of height a slow noise adds to the line between two cells when the crossing is picked. On a slope the
     * ground settles where the water crosses; on flat ground every point of the line is as low as the next, the middle
     * won every time, and a river crossing a plain ran from the middle of one edge to the middle of the next in a
     * straight row of cells.
     */
    private static final double HANDOFF_WANDER = 2.0;
    /** Grid steps a way runs straight along the line between two cells as it leaves and enters one. */
    private static final double LEAD = 1.1;
    /** Corner-cutting passes over a way. */
    private static final int SMOOTH_PASSES = 1;
    /** Grid steps either side of a crossing a smooth way ({@link #curve}) keeps no point of its own in. */
    private static final double CURVE_CLEAR = 2.5;
    /** How far round a river bends, in its own half widths: a bend two to three channel widths across. */
    private static final double FILLET = 5.0;
    /**
     * A wide river's curve may run where the ground stands no more than this over the ground at the crossings, blocks
     * (WIDE_BENDS): the valley's floor, a block and a half over the water, not its sides, which rise two blocks for
     * every block out.
     */
    private static final double WIDE_RISE = 4.0;
    /**
     * How far from a straight line the grid's way may stray before it is kept, in half widths: a wide river does not
     * follow every kink of a trace laid out a grid step at a time.
     */
    private static final double STRAIGHTEN = 3.0;
    /** How far over its lower bank the water may be held to meet the water it runs into; the bank is built up. */
    private static final double BANK_HOLD = 2.0;
    /** Grid points to a height tile. */
    private static final int TILE = 8;
    /** A node's neighbour slots in turn round it: east, north-east, north, and on. */
    private static final int[] RING = {0, 4, 1, 5, 2, 6, 3, 7};
    /** Where the water crosses from one cell to the next: this far along the line between them, either way of middle. */
    private static final double HANDOFF_SPAN = 0.8;
    private static final int HANDOFF_SAMPLES = 6;
    /** How far past its own cells a lake's water may reach, in grid steps, following the hollow. */
    private static final int LAKE_REACH = 3;
    /** How far past its own cells a lake fills the bays worn into a filled plain ({@link #bays}), in blocks. */
    private static final double BAY_REACH = 640.0;

    private final DrainageLattice lat;
    final DrainageLattice.Ground ground;
    private final double h;
    /** Rivers shallower and of a steadier width (RIVER_SHAPES, round 165): only in worlds made since. */
    private final boolean shapes;
    /** THROUGH_GORGES: a river cuts through a ridge deeper than the old gorge allowance. */
    private final boolean throughGorges;
    /** A river held up only by water that is held up itself (JOIN_BACKWATER): see {@link #heldBelow}. */
    private final boolean heldOnly;
    /** A river swung round to come into the river it joins at an angle (ENTRY_ANGLES): see {@link #steer}. */
    private final boolean entries;
    /** A river carried on into the river it joins leaves the crossing the way it reached it (EASY_ENTRIES): see {@link #join}. */
    private final boolean easyEntries;
    /** SLANT_JOINS: a way in that would meet its river square, or against its flow, goes to a place further down it. */
    private final boolean slantJoins;
    /** A way drawn as one smooth curve from crossing to crossing (SMOOTH_WAYS): see {@link #curve}. */
    private final boolean smooth;
    /** A mouth's bed past the shore at the sea's own floor (SEA_BEDS): see {@link #rampBed}. */
    private final boolean seaBeds;
    /** A river's turn between two cells shared between them (SMOOTH_BENDS): see {@link #heading}. */
    private final boolean bends;
    /** A wide river's bends taken over as many cells as its width asks (WIDE_BENDS): see {@link #heading} and {@link #curve}. */
    private final boolean wide;
    /** A wide river's curve spaced by the distance between its controls (ROUND_BENDS): see {@link #centripetal}. */
    private final boolean round;
    /** A river out of a lake level for as long as it runs beside the lake (LAKE_OUTLETS): see the lay that takes a lake. */
    private final boolean outlets;
    /** LAKE_LIPS: a lake's outflow leaves at the lake's level and ramps down through its shelf (relief world only). */
    private final boolean lips;
    /** LAKE_WAYS_HELD: a lake's way out is held at the lake's level by the lake's own water beside it. */
    private final boolean waysHeld;
    /** OUTLET_SEATS: a lake that ran out past its own lip stands at the lip, its river laid finely down from it (relief world only). */
    private final boolean seats;
    /** VALLEY_MEETS: two cells that both leave a wide river's curve meet at their crossing. */
    private final boolean valleyMeets;
    /** A wide river swings from side to side over the flat ground by the sea (SEA_MOUTHS): see {@link #swung}. */
    private final boolean swings;
    /** Every river's line is moved into bends (LOOSE_RIVERS): see {@link RiverWays}. Not where only the trunks are drawn. */
    /** FILL_EDGES: a lake fills the bays worn into a filled plain. */
    private final boolean bays;
    /** HELD_SHORES: a raised part of a lake stands no higher than its own rim ({@link #rim}). */
    private final boolean rims;

    /** How far past its own cells a lake's water may stand, over what a few grid steps come to, in blocks. */
    double bayReach() {
        return bays ? BAY_REACH : 0.0;
    }
    final boolean loose;
    /** LEVEL_BEDS: a low river's bed has its deep line, its bars, its pools and its riffles ({@link BedProfile}). */
    private final boolean lowBeds;
    /** The bent lines, or null where the rivers keep their own. */
    final RiverWays ways;
    /**
     * RIVER_HOLDS: a river into a shallow hollow not drawn as a lake is held up as far as the hollow's own water (see
     * {@link #holdCap}), and a way into a lake by the lake's own water beside it (see {@link #join}). The relief world only.
     */
    private final boolean riverHolds;
    /**
     * RIVER_JOINS: a lake's way out laid as a river's join -- a member of the lake that leaves through the river another
     * member's way out made -- reads the lake's own water at its banks, as the lake's own way out does (LAKE_WAYS_HELD):
     * read as the lake's bed they let it down under the lake before the river it joins held it up again. The relief
     * world only.
     */
    private final boolean waysOut;
    /**
     * RIVER_FALLS: a channel's steep reach comes down as a fall at its top, with a gentle reach in a gorge and a plunge
     * pool under it ({@link FallPlan}). The relief world only.
     */
    private final boolean falls;
    /**
     * FALL_BREAKS: a steep run comes down as a fall only where the ground under it breaks, and as a cascade of low steps
     * where it does not ({@link FallBreaks}); a fall's curtain as wide as the river over it, its pool wider still. The
     * relief world only.
     */
    private final boolean fallBreaks;
    /** CREEK_MOUTHS: a creek digs no pool, and comes into a lake at the lake's water ({@link Creek}). The relief world only. */
    private final boolean creeks;
    /** WIDE_MOUTHS: every wider river too comes into a lake at the lake's water ({@link Creek#wide}). The relief world only. */
    private final boolean wideMouths;
    /** Only short narrows between a lake's parts (SHORT_STRAITS): see {@link #STRAIT_LONG}. */
    private final boolean shortStraits;
    /** A basin's water drawn as the few lakes it really is, with rivers between them (JOINED_LAKES): see {@link #settle}. */
    private final boolean joinedLakes;
    /** LEVEL_MOUTHS: a river comes to the lake it runs into at the lake's own level ({@link LevelMouths}); the relief world only. */
    private final boolean levelMouths;
    /** Rivers run on through a lake that is not drawn (CROSSED_DIMPLES): see {@link #underLake}. */
    private final boolean crossDimples;
    /** Rivers run on over a lake's dry cells to its water (DRY_LAKE_WAYS): see {@link #dryWays}. */
    private final boolean dryLakeWays;
    /** Cells drawn as one curve, and cells where the curve strayed and the old way was drawn instead. */
    final LongAdder curved = new LongAdder(), cornered = new LongAdder();
    final int areaMin;
    /**
     * The catchment a lake's outflow needs for the lake to be drawn: the old smallest river's, whatever the smallest river
     * drawn now (SMALL_STREAMS), so the smaller streams do not bring a pond into every dimple their heads lie in.
     */
    static final int LAKE_MIN = RiverNetwork.AREA_MIN;
    /** Blocks between the points a way is traced over and a lake is flooded on. */
    final int grid;
    private final long seed;

    private final SetCache<RiverNetwork.Point[]> made = new SetCache<>(13);
    private final SetCache<Boolean> drawn = new SetCache<>(10), deep = new SetCache<>(10);
    private final SetCache<Cell> cells = new SetCache<>(12);
    private final SetCache<Handoff> handoffs = new SetCache<>(12);
    private final SetCache<float[]> heights = new SetCache<>(13);
    private final SetCache<LakeMask> masks = new SetCache<>(10);
    /** Members of drawn lakes, by {@link #lies}. */
    private final SetCache<Boolean> byWater = new SetCache<>(11), bareTold = new SetCache<>(11), spills = new SetCache<>(11);
    private final SetCache<DryWays> dryWayCache = new SetCache<>(10);

    final LongAdder channels = new LongAdder(), joins = new LongAdder(), fallbacks = new LongAdder(),
            dams = new LongAdder(), gorges = new LongAdder(), eyes = new LongAdder(), pools = new LongAdder(), inlets = new LongAdder(), inletOpen = new LongAdder(), inletBig = new LongAdder(), inletShut = new LongAdder(), bankClamps = new LongAdder(), lakeMasks = new LongAdder(), sinks = new LongAdder(),
            mouths = new LongAdder(), dryJoins = new LongAdder(), gridReads = new LongAdder(), backwater = new LongAdder(),
            sunk = new LongAdder(), plainLakes = new LongAdder(), berms = new LongAdder(), ramped = new LongAdder(),
            lakeStraits = new LongAdder(), lakeApart = new LongAdder(), lakeDams = new LongAdder(), lakeTunnels = new LongAdder(), steered = new LongAdder(),
            cascaded = new LongAdder(), dryWayLengths = new LongAdder(), dryPonds = new LongAdder();
    /** RIVER_FALLS: falls laid at the top of a steep reach, steep runs seen, and runs dropping too little to be one. */
    final LongAdder riverFalls = new LongAdder(), fallRuns = new LongAdder(), fallsShort = new LongAdder();
    /** RIVER_FALLS: steep runs whose end was taken down to the water of the river they join. */
    final LongAdder fallEnds = new LongAdder();
    /**
     * FALL_BREAKS: falls laid where the ground breaks, the cascade's steps laid on steep runs with no break, and steps
     * left at a join for the drop a cascade could not take ({@link FallBreaks}'s counts 4, 5 and 6).
     */
    final LongAdder fallBreaksLaid = new LongAdder(), fallSteps = new LongAdder(), fallSeams = new LongAdder();

    RiverPieces(DrainageLattice lat, DrainageLattice.Ground ground, double horizontal, int areaMin) {
        this.lat = lat;
        this.ground = ground;
        this.h = horizontal;
        this.shapes = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_SHAPES);
        this.throughGorges = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.THROUGH_GORGES);
        this.heldOnly = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.JOIN_BACKWATER);
        this.entries = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.ENTRY_ANGLES);
        this.slantJoins = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SLANT_JOINS);
        this.easyEntries = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.EASY_ENTRIES);
        this.smooth = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SMOOTH_WAYS);
        this.seaBeds = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEA_BEDS);
        this.bends = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SMOOTH_BENDS);
        this.wide = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.WIDE_BENDS);
        this.round = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.ROUND_BENDS);
        this.outlets = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_OUTLETS);
        // The relief world's lakes alone: settle has nothing to do with the others'.
        this.joinedLakes = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.JOINED_LAKES);
        this.levelMouths = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LEVEL_MOUTHS);
        this.shortStraits = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SHORT_STRAITS);
        this.crossDimples = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CROSSED_DIMPLES);
        this.dryLakeWays = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.DRY_LAKE_WAYS);
        this.waysHeld = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_WAYS_HELD);
        this.lips = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_LIPS);
        this.seats = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.OUTLET_SEATS);
        this.valleyMeets = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VALLEY_MEETS);
        // Not where every river is bent (LOOSE_RIVERS): the base line is the one the ground gives.
        this.swings = !(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LOOSE_RIVERS)
                && !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.trunksOnly()) && com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEA_MOUTHS);
        this.bays = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FILL_EDGES);
        this.rims = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.HELD_SHORES);
        this.loose = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LOOSE_RIVERS)
                && !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.trunksOnly();
        this.lowBeds = this.loose && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LEVEL_BEDS);
        this.ways = loose ? new RiverWays(this, lat) : null;
        this.riverHolds = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_HOLDS);
        this.waysOut = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_JOINS);
        this.falls = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_FALLS);
        this.fallBreaks = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FALL_BREAKS);
        this.creeks = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CREEK_MOUTHS);
        this.wideMouths = creeks && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.WIDE_MOUTHS);
        this.areaMin = areaMin;
        // Eight grid steps to a cell. Every grid point is a read of the ground, and a finer grid made the rivers cost
        // several times what the lattice did; the ground itself is no finer than this in either world.
        this.grid = Math.max(3, (int) Math.round(4.0 * horizontal));
        this.seed = lat.seed();
        // Every bigger river has the smaller share, so one size tells them apart.
        this.controlled = leastArea(a -> controlShare(a) < 1.0);
    }

    static final RiverNetwork.Point[] NONE = new RiverNetwork.Point[0];

    /** Whatever this node draws: its length of river, the rivers it takes in, a lake's ways in and out, or nothing. */
    RiverNetwork.Point[] of(long u) {
        RiverNetwork.Point[] hit = made.get(u);
        return hit != null ? hit : of(u, 0, null);
    }

    /**
     * The same, for a thread that has nothing to do but wait for a square another thread is drawing: it draws some of
     * what that one will want, going up the rivers by other branches ({@code turn}) and leaving alone what someone is
     * drawing already, until {@code enough} says the square is there. What it leaves is only its own to leave, and what
     * it makes is what any other thread would have made.
     */
    void ahead(long u, int turn, java.util.function.BooleanSupplier enough) {
        if (made.get(u) == null) of(u, turn, enough);
    }

    /** What is being drawn just now, for the threads that help ({@link #ahead}) to leave alone. */
    private final java.util.Set<Long> drawing = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private RiverNetwork.Point[] of(long u, int turn, java.util.function.BooleanSupplier enough) {
        // Every river above this one is worked out first, highest first, without recursion: the water at the top of
        // a length is the water at the bottom of the ones that run into it.
        Long2ObjectOpenHashMap<RiverNetwork.Point[]> local = new Long2ObjectOpenHashMap<>();
        LongArrayList stack = new LongArrayList();
        stack.add(u);
        while (!stack.isEmpty()) {
            if (enough != null && enough.getAsBoolean()) return null;
            if (stack.size() > 1 << 20) throw new IllegalStateException("river runs in a loop above " + u);
            long v = stack.getLong(stack.size() - 1);
            if (local.containsKey(v) || made.get(v) != null) {
                stack.removeLong(stack.size() - 1);
                continue;
            }
            long pending = Long.MIN_VALUE;
            if (takesRivers(v)) {
                long[] ds = lat.donors(v);
                for (int i = 0; i < ds.length; i++) {
                    long d = ds[(i + turn) % ds.length];
                    if (!isRiver(d)) continue;
                    if (!local.containsKey(d) && made.get(d) == null) {
                        pending = d;
                        break;
                    }
                }
            }
            if (pending != Long.MIN_VALUE) {
                stack.add(pending);
                continue;
            }
            boolean mine = drawing.add(v);
            if (!mine && enough != null) return null;
            RiverNetwork.Point[] ps;
            try {
                ps = build(v, local);
                made.put(v, ps);
            } finally {
                if (mine) drawing.remove(v);
            }
            local.put(v, ps);
            stack.removeLong(stack.size() - 1);
        }
        RiverNetwork.Point[] out = local.get(u);
        return out != null ? out : made.get(u);
    }

    /** A node that carries a river of its own. */
    boolean isRiver(long v) {
        return !lat.isSea(v) && !underLake(v) && lat.areaUpTo(v, areaMin) >= areaMin && !ground.barred(lat.x(v), lat.z(v));
    }

    /** A node that rivers can end in: a river, the sea, or a lake. */
    private boolean takesRivers(long v) {
        return lat.isSea(v) || underLake(v) || isRiver(v);
    }

    private RiverNetwork.Point[] build(long v, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        if (lat.isSea(v)) return sea(v, local);
        if (underLake(v)) return lake(v, local);
        if (lat.areaUpTo(v, areaMin) < areaMin || ground.barred(lat.x(v), lat.z(v))) return NONE;
        return channel(v, local);
    }

    private RiverNetwork.Point[] get(long d, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        RiverNetwork.Point[] p = local.get(d);
        return p != null ? p : of(d);
    }

    // === Lakes ==============================================================

    /**
     * Whether a lake is deep enough to be one: its level over the lowest ground under it.
     *
     * <p>Nor is a hollow floored with ground lifted out of the sea line. Its floor is a stand-in for a plain standing
     * a few blocks out of the water, and its water, laid over the offset the plain was read from, flooded the whole
     * plain: a lake of hundreds of thousands of blocks a few deep over the grass, cut into cliffs where its shore met
     * the plain's real height. The river cuts through the low rim instead, as a river crossing a coastal plain
     * does.</p>
     */
    boolean deep(DrainageLattice.Lake lake) {
        Boolean hit = deep.get(lake.owner);
        if (hit != null) return hit;
        double floor = Double.MAX_VALUE;
        boolean lifted = false;
        for (long m : lake.members) {
            floor = Math.min(floor, lat.g(m));
            lifted |= lat.lifted(m);
        }
        double least = held(lake) ? HELD_MIN_DEPTH : LAKE_MIN_DEPTH;
        boolean yes = lake.level - floor >= least && !lifted;
        if (lifted && lake.level - floor >= least) plainLakes.increment();
        deep.put(lake.owner, yes);
        return yes;
    }

    /** Whether a node lies under a lake drawn as one: under water, and the hollow deep enough to hold it. */
    boolean underLake(long v) {
        if (!lat.flooded(v)) return false;
        DrainageLattice.Lake lake = lat.lakeOf(v);
        // A lake not drawn is no lake to the rivers either (CROSSED_DIMPLES): a stream ran into a dimple drawn as dry
        // ground and stopped dead, and the river out of it rose full width from nothing.
        return lake != null && deep(lake) && (!crossDimples || drawn(lake)) && !laidBare(lake, v);
    }

    /**
     * JOINED_LAKES: whether a node the lattice floods with a drawn lake carries a river over ground that lake leaves dry.
     * It is asked about every node near a river, and told by the ground round the node alone: told by the lake's whole
     * water, a river that ran past the edge of a lake kilometres off had all of that lake worked out, for a yes or a no
     * about one node. {@link #settle} makes the lake's water agree with it.
     */
    private boolean laidBare(DrainageLattice.Lake lake, long v) {
        if (!mayLieBare(lake, v)) return false;
        Boolean hit = bareTold.get(v);
        if (hit != null) return hit;
        boolean bare = !byWater(lake, v) && !backToSame(lake, v);
        bareTold.put(v, bare);
        return bare;
    }

    /**
     * Whether the river over a member that lies by no water would only leave a water of its lake and come back to the same
     * one, or run to a river that water already leaves by, with no river from outside coming to it on the way: it is not
     * drawn then.
     */
    private boolean backToSame(DrainageLattice.Lake lake, long v) {
        LongArrayList up = new LongArrayList(), waters = new LongArrayList();
        up.add(v);
        for (int i = 0; i < up.size(); i++) {
            long u = up.getLong(i);
            if (riverDonors(u, lake).length > 0) return false;
            for (long d : lake.members) {
                if (lake.next.get(d) != u || lat.areaUpTo(d, areaMin) < areaMin) continue;
                if (dry(lake, d) || wetPoint(lake, d) == Long.MIN_VALUE) up.add(d);
                else waters.add(d);
            }
        }
        if (waters.isEmpty()) return false;
        long on = v;
        while (Arrays.binarySearch(lake.members, on) >= 0 && dry(lake, on)) {
            long last = on;
            on = lake.next.get(on);
            if (Arrays.binarySearch(lake.members, on) < 0) return false;
            if (!dry(lake, on)) break;
            for (long d : lake.members) {
                if (d == last || lake.next.get(d) != on || lat.areaUpTo(d, areaMin) < areaMin) continue;
                boolean greater = lat.area(d) != lat.area(last) ? lat.area(d) > lat.area(last) : d < last;
                if (greater && leavesBy(lake, d, waters)) return true;
            }
        }
        return same(lake, on, waters);
    }

    /**
     * Whether a river runs from the lake member {@code d} into {@code u}: not from one that lies by no water and carries
     * no river itself, and into a bare member not a second one from a water that already runs into it by a greater
     * member. {@link #settle} draws the way out of the water at {@code d} by the same rule, so that neither half of a
     * river is drawn without the other.
     */
    private boolean spills(long d, long u) {
        if (!joinedLakes || !bareOf(u)) return true;
        DrainageLattice.Lake lake = lat.lakeOf(u);
        if (Arrays.binarySearch(lake.members, d) < 0) return true;
        Boolean hit = spills.get(d);
        if (hit != null) return hit;
        boolean yes = !dry(lake, d) && !secondWay(lake, d, u);
        spills.put(d, yes);
        return yes;
    }

    /** Whether the water that would run from member {@code d} into the bare member {@code u} comes to it by a greater one already. */
    private boolean secondWay(DrainageLattice.Lake lake, long d, long u) {
        LongArrayList up = new LongArrayList();
        up.add(u);
        for (int i = 0; i < up.size(); i++) {
            for (long m : lat.donors(up.getLong(i))) {
                if (m == d || Arrays.binarySearch(lake.members, m) < 0 || lat.areaUpTo(m, areaMin) < areaMin) continue;
                if (laidBare(lake, m)) up.add(m);
                else if (!dry(lake, m) && (lat.area(m) != lat.area(d) ? lat.area(m) > lat.area(d) : m < d) && oneWater(lake, m, d)) return true;
            }
        }
        return false;
    }

    /** Whether a member may be bare and lies by no water. */
    private boolean dry(DrainageLattice.Lake lake, long v) {
        return mayLieBare(lake, v) && !byWater(lake, v);
    }

    /** Whether the way that comes by {@code d} comes from the same water as all of {@code waters}, as far as a few members up it. */
    private boolean leavesBy(DrainageLattice.Lake lake, long d, LongArrayList waters) {
        LongArrayList up = new LongArrayList();
        up.add(d);
        for (int i = 0; i < up.size() && i < WAY_MEMBERS; i++) {
            long u = up.getLong(i);
            if (!dry(lake, u) && same(lake, u, waters)) return true;
            for (long m : lake.members) if (lake.next.get(m) == u && lat.areaUpTo(m, areaMin) >= areaMin) up.add(m);
        }
        return false;
    }

    /** Whether the water member {@code v} lies by is the one all of these members lie by. */
    private boolean same(DrainageLattice.Lake lake, long v, LongArrayList waters) {
        for (int i = 0; i < waters.size(); i++) if (!oneWater(lake, waters.getLong(i), v)) return false;
        return true;
    }

    /**
     * Whether two members lie by one water: straight from the one to the other, or from member to member through those that
     * lie under the lake. Between two that lie well under it the water is taken to run by the lattice, so that a great
     * lake's ground is read only at the two ends and where the way between them is shallow.
     */
    private boolean oneWater(DrainageLattice.Lake lake, long a, long b) {
        double water = lake.level - 1.0;
        long pa = wetPoint(lake, a), pb = wetPoint(lake, b);
        if (pa == Long.MIN_VALUE || pb == Long.MIN_VALUE) return false;
        if (pa == pb || oneWater(pa, pb, water)) return true;
        LongOpenHashSet shut = new LongOpenHashSet();
        for (int turn = 0; turn < SAME_WAYS; turn++) {
            // Backwards from the end, so that the way is read from its start; through deep members before shallow ones.
            it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap next = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
            Long2FloatOpenHashMap cost = new Long2FloatOpenHashMap();
            cost.defaultReturnValue(Float.MAX_VALUE);
            DrainageLattice.Heap open = new DrainageLattice.Heap();
            open.push(0, b);
            cost.put(b, 0);
            while (!open.isEmpty()) {
                double at = open.topLevel();
                long u = open.pop();
                if (u == a) break;
                if (at > cost.get(u)) continue;
                for (int side = 0; side < 9; side++) {
                    long n = ColumnCache.key((int) u + side % 3 - 1, (int) (u >>> 32) + side / 3 - 1);
                    if (n == u || Arrays.binarySearch(lake.members, n) < 0 || shut.contains(hop(n, u))) continue;
                    double deep = water - lat.g(n);
                    if (n != a && deep < -1.0) continue;
                    float all = (float) (at + (deep > PART_DEEP ? 0.1 : deep > PART_FILM ? 1.0 : 3.0));
                    if (all >= cost.get(n)) continue;
                    cost.put(n, all);
                    next.put(n, u);
                    open.push(all, n);
                }
            }
            if (!next.containsKey(a)) return false;
            boolean through = true;
            for (long u = a; u != b && through; u = next.get(u)) {
                long n = next.get(u);
                if (water - Math.max(lat.g(u), lat.g(n)) > PART_DEEP) continue;
                through = oneWater(wetPoint(lake, u), wetPoint(lake, n), water);
                if (!through) shut.add(hop(u, n));
            }
            if (through) return true;
        }
        return false;
    }

    /** One number for the step between two members beside each other. */
    private static long hop(long u, long n) {
        return Math.min(u, n) * 31 + Math.max(u, n);
    }

    /** How many ways from member to member are tried between two waters of a lake. */
    private static final int SAME_WAYS = 8;

    /** How many members up a way the water it comes from is looked for. */
    private static final int WAY_MEMBERS = 24;

    /** A grid point of the water a member lies by: at or beside its place, or the deepest of its cell. MIN_VALUE for none. */
    private long wetPoint(DrainageLattice.Lake lake, long v) {
        double top = lake.level - 1.0 - PART_FILM;
        int gi = (int) Math.round(lat.x(v) / grid), gk = (int) Math.round(lat.z(v) / grid);
        for (int side = 0; side < 5; side++) {
            int x = gi + (side == 1 ? 1 : side == 2 ? -1 : 0), z = gk + (side == 3 ? 1 : side == 4 ? -1 : 0);
            if (height(x, z) < top) return ColumnCache.key(x, z);
        }
        Cell c = cell(v);
        int low = -1;
        for (int i = 0; i < c.in.length; i++) if (c.in[i] && c.hgt[i] < top && (low < 0 || c.hgt[i] < c.hgt[low])) low = i;
        return low < 0 ? Long.MIN_VALUE : ColumnCache.key(c.gi(low), c.gk(low));
    }

    /** Whether water runs from one grid point to another, looked for straight towards it and only a little way round. */
    private boolean oneWater(long from, long to, double water) {
        if (from == Long.MIN_VALUE || to == Long.MIN_VALUE) return false;
        int ti = (int) to, tk = (int) (to >>> 32);
        LongOpenHashSet seen = new LongOpenHashSet();
        DrainageLattice.Heap open = new DrainageLattice.Heap();
        open.push(0, from);
        seen.add(from);
        double far = Math.hypot((int) from - ti, (int) (from >>> 32) - tk);
        for (int n = 0; far < SAME_FAR && n < 40 + 3 * far && !open.isEmpty(); n++) {
            long k = open.pop();
            if (k == to) return true;
            int x = (int) k, z = (int) (k >>> 32);
            for (int side = 0; side < 4; side++) {
                int nx = x + (side == 0 ? 1 : side == 1 ? -1 : 0), nz = z + (side == 2 ? 1 : side == 3 ? -1 : 0);
                long nk = ColumnCache.key(nx, nz);
                if (seen.add(nk) && height(nx, nz) < water) open.push(Math.hypot(nx - ti, nz - tk), nk);
            }
        }
        return false;
    }

    /** How far apart two points of a lake are still asked for whether they lie in one water ({@link #oneWater}), in grid steps. */
    private static final int SAME_FAR = 40;

    /** How many grid points of a water are looked at for whether it is kept ({@link #follow}). */
    private static final int FOLLOW_MOST = 1000;

    /** What following a water from one of its points tells ({@link #follow}): too little to stay, a small deep pool, or kept. */
    private static final byte FILM = 0, POOL = 1, KEPT = 2;

    /**
     * JOINED_LAKES: whether a member lies by water of its lake that stays, with the lake at the lattice's level: each water at
     * or beside its place, or in its cell, is followed until it is deep or large enough to be kept, or to its whole shore.
     */
    private boolean byWater(DrainageLattice.Lake lake, long v) {
        Boolean hit = byWater.get(v);
        if (hit != null) return hit;
        boolean by = liesByWater(lake, v);
        byWater.put(v, by);
        return by;
    }

    private boolean liesByWater(DrainageLattice.Lake lake, long v) {
        double water = lake.level - 1.0, top = water - PART_FILM;
        Cell c = cell(v);
        int gi = (int) Math.round(lat.x(v) / grid), gk = (int) Math.round(lat.z(v) / grid);
        LongOpenHashSet seen = new LongOpenHashSet();
        boolean first = true;
        for (int side = 0; side < 5; side++) {
            int x = gi + (side == 1 ? 1 : side == 2 ? -1 : 0), z = gk + (side == 3 ? 1 : side == 4 ? -1 : 0);
            if (height(x, z) >= top || seen.contains(ColumnCache.key(x, z))) continue;
            if (follow(x, z, water, seen, first) != FILM) return true;
            first = false;
        }
        int all = 0, under = 0;
        for (int i = 0; i < c.in.length; i++) {
            if (!c.in[i]) continue;
            all++;
            if (c.hgt[i] < top) under++;
        }
        // Water in no more than a corner of its cell is not what it lies by, whatever becomes of that water.
        if (under == 0 || first && under < PART_SHARE * all) return false;
        int before = seenIn(c, seen);
        for (int i = 0; i < c.in.length; i++) {
            if (!c.in[i] || c.hgt[i] >= top || seen.contains(ColumnCache.key(c.gi(i), c.gk(i)))) continue;
            byte kept = follow(c.gi(i), c.gk(i), water, seen, false);
            if (kept == KEPT) return true;
            int now = seenIn(c, seen);
            // A small pool is kept for a member only where it is more than a corner of its cell.
            if (kept == POOL && now - before >= PART_SHARE * all) return true;
            before = now;
        }
        return false;
    }

    /** How many of a cell's points are among those followed so far. */
    private static int seenIn(Cell c, LongOpenHashSet seen) {
        int n = 0;
        for (int i = 0; i < c.in.length; i++) if (c.in[i] && seen.contains(ColumnCache.key(c.gi(i), c.gk(i)))) n++;
        return n;
    }

    /**
     * JOINED_LAKES: whether a member that lies by its lake's water at the lattice's level ({@link #byWater}) has none by it
     * with the lake standing as low as {@code depth} has it, or has no river because the waters on both sides of it are
     * one at that level ({@link #backToSame}): standing lower they may be two.
     */
    private boolean strandsMember(DrainageLattice.Lake lake, Long2FloatOpenHashMap depth) {
        if (!joinedLakes) return false;
        for (long m : lake.members) {
            if (!mayLieBare(lake, m)) continue;
            if (!byWater(lake, m)) {
                if (backToSame(lake, m)) return true;
                continue;
            }
            int gi = (int) Math.round(lat.x(m) / grid), gk = (int) Math.round(lat.z(m) / grid);
            boolean wet = false;
            for (int side = 0; side < 5 && !wet; side++) {
                wet = depth.get(ColumnCache.key(gi + (side == 1 ? 1 : side == 2 ? -1 : 0), gk + (side == 3 ? 1 : side == 4 ? -1 : 0))) > PART_FILM;
            }
            Cell c = cell(m);
            for (int i = 0; i < c.in.length && !wet; i++) wet = c.in[i] && depth.get(ColumnCache.key(c.gi(i), c.gk(i))) > PART_FILM;
            if (!wet) return true;
        }
        return false;
    }

    /**
     * Follows a water from one of its points: kept once it is as large as a part has to be and deep enough for its size, or
     * deep where {@code own} says that it is the member's own; a film or a pool where its whole shore is reached before. A
     * water as wide as FOLLOW_MOST is kept however shallow it is, and is followed no further.
     */
    private byte follow(int gi, int gk, double water, LongOpenHashSet seen, boolean own) {
        int most = (int) Math.ceil(PART_LEAST / ((double) grid * grid));
        double top = water - PART_FILM, deepest = 0;
        LongArrayList open = new LongArrayList();
        open.add(ColumnCache.key(gi, gk));
        seen.add(ColumnCache.key(gi, gk));
        for (int q = 0; q < open.size(); q++) {
            int x = (int) open.getLong(q), z = (int) (open.getLong(q) >>> 32);
            deepest = Math.max(deepest, water - height(x, z));
            if (deepest >= PART_WATER && open.size() >= most || own && deepest > PART_DEEP || q >= FOLLOW_MOST) return KEPT;
            for (int side = 0; side < 4; side++) {
                int nx = x + (side == 0 ? 1 : side == 1 ? -1 : 0), nz = z + (side == 2 ? 1 : side == 3 ? -1 : 0);
                long k = ColumnCache.key(nx, nz);
                if (!seen.contains(k) && height(nx, nz) < top) {
                    seen.add(k);
                    open.add(k);
                }
            }
        }
        return deepest > PART_DEEP ? POOL : FILM;
    }

    /** JOINED_LAKES: whether a member of a drawn lake may be bare at all: one a river comes to, not well under the water. */
    private boolean mayLieBare(DrainageLattice.Lake lake, long v) {
        return joinedLakes && lake.members.length > 1 && !lake.closed() && !held(lake) && lake.level - 1.0 - lat.g(v) <= PART_DEEP + SEATED_LOWER
                && lat.areaUpTo(v, areaMin) >= areaMin && !ground.barred(lat.x(v), lat.z(v));
    }

    /** JOINED_LAKES: whether a node lies in a drawn lake's hollow but on the ground that lake leaves dry. */
    private boolean bareOf(long v) {
        if (!joinedLakes || !lat.flooded(v)) return false;
        DrainageLattice.Lake lake = lat.lakeOf(v);
        return lake != null && deep(lake) && drawn(lake) && laidBare(lake, v);
    }

    /**
     * The level the water is drawn at over a node: a lake's level under a lake, the sea's over the sea, and
     * everywhere else -- a shallow hollow the river cuts through included -- the node's own ground.
     */
    double level(long v) {
        if (lat.isSea(v)) return lat.sea;
        return underLake(v) || bareOf(v) ? lat.fill(v) : lat.g(v);
    }

    /**
     * The level a river's way into node {@code r} comes down to where it crosses in at {@code at}: the node's, or
     * under a lake the water's level there, a raised part's where the point lies in or by one (LAKE_CASCADES). Brought
     * down to the lake's own level, a river came into a raised part two blocks under its water.
     */
    private double levelInto(long r, double[] at) {
        if (!underLake(r)) return level(r);
        LakeMask mask = maskOf(r);
        return mask == null ? level(r) : mask.highestNear(at[0], at[1], 2) + 1.0;
    }

    /**
     * Whether a lake is drawn: only one that a river leaves, so a dimple on a hillside stays a dimple, or one held under
     * its brim with no way out that a river runs into, an arid basin's lake.
     */
    boolean drawn(DrainageLattice.Lake lake) {
        Boolean hit = drawn.get(lake.owner);
        if (hit != null) return hit;
        boolean yes = false;
        boolean closed = held(lake);
        for (long m : lake.members) {
            if (closed ? lat.areaUpTo(m, LAKE_MIN) >= LAKE_MIN : outlet(lake, m) != Long.MIN_VALUE) {
                yes = true;
                break;
            }
        }
        drawn.put(lake.owner, yes);
        return yes;
    }

    /** Where a river leaves a lake from this member, or {@link Long#MIN_VALUE}. */
    private long outlet(DrainageLattice.Lake lake, long m) {
        long out = lake.next.get(m);
        if (out == Long.MIN_VALUE || Arrays.binarySearch(lake.members, out) >= 0 || lat.areaUpTo(m, LAKE_MIN) < LAKE_MIN) {
            return Long.MIN_VALUE;
        }
        return out;
    }

    /** JOINED_LAKES: the lake over whose dry ground a node carries a river, or null. */
    DrainageLattice.Lake bareIn(long v) {
        return bareOf(v) ? lat.lakeOf(v) : null;
    }

    /** JOINED_LAKES: whether a node is a member of {@code lake}. */
    boolean memberOf(DrainageLattice.Lake lake, long q) {
        return Arrays.binarySearch(lake.members, q) >= 0;
    }

    /**
     * JOINED_LAKES: whether a place lies in a drawn lake's water, or hardly over it. By the ground alone, not by the lake's
     * worked out water: a river's bends are asked for far from where they are drawn, and a great lake is dear.
     */
    boolean inWater(DrainageLattice.Lake lake, double x, double z) {
        return read(x, z) < lake.level - 1.0 + PART_FILM;
    }

    /**
     * Where a drawn way leaves the water at this member by: out of the lake ({@link #outlet}), or since JOINED_LAKES also
     * over the dry ground between two of its waters, to the next member on the way; MIN_VALUE for none.
     */
    private long wayOut(DrainageLattice.Lake lake, LakeMask mask, long m) {
        long n = outlet(lake, m);
        if (n != Long.MIN_VALUE || mask.links == null || !mask.links.contains(m)) return n;
        return lake.next.get(m);
    }

    /** The rivers that come into a lake's member: from outside it, and since JOINED_LAKES from its other waters. */
    private long[] donorsInto(DrainageLattice.Lake lake, LakeMask mask, long m) {
        if (mask.links == null) return riverDonors(m, lake);
        LongArrayList in = new LongArrayList(riverDonors(m, lake));
        for (long d : lat.donors(m)) {
            if (Arrays.binarySearch(lake.members, d) >= 0 && (mask.links.contains(d) || mask.bare.contains(d))) in.add(d);
        }
        Long[] boxed = in.toArray(new Long[0]);
        Arrays.sort(boxed, (a, b) -> lat.area(a) != lat.area(b) ? Integer.compare(lat.area(b), lat.area(a)) : Long.compare(a, b));
        long[] out = new long[boxed.length];
        for (int i = 0; i < out.length; i++) out[i] = boxed[i];
        return out;
    }

    /**
     * Whether a node lies under a lake that is drawn: whether {@link #maskOf} has a water for it, without working that water
     * out. Which rivers come into a node was asked by the water itself, and one look at a river's way over some thirty cells
     * laid every lake beside it, point by point, for a yes or a no.
     */
    private boolean underDrawn(long v) {
        if (!underLake(v)) return false;
        return crossDimples || drawn(lat.lakeOf(v));
    }

    /** The water a drawn lake stands in, for the index; null for a node under no drawn lake. */
    LakeMask maskOf(long v) {
        if (!lat.flooded(v)) return null;
        DrainageLattice.Lake lake = lat.lakeOf(v);
        if (lake == null || !deep(lake) || !drawn(lake)) return null;
        return mask(lake);
    }

    /** A lake member's share of the drawing: the river out of the lake, if it leaves here, and the rivers into it. */
    private RiverNetwork.Point[] lake(long m, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        DrainageLattice.Lake lake = lat.lakeOf(m);
        if (lake == null || !deep(lake) || !drawn(lake)) return NONE;
        LakeMask mask = mask(lake);
        Cell c = cell(m);
        // The water, and where the cell has none -- a node the lattice put under the lake whose own ground stands a
        // little over the water -- the points beside it, so a river still has somewhere to come in and go out.
        boolean[] wet = new boolean[c.in.length];
        boolean any = false;
        for (int i = 0; i < wet.length; i++) {
            wet[i] = c.in[i] && mask.wet(c.gi(i), c.gk(i)) && mask.ownWater(m, c.gi(i), c.gk(i));
            any |= wet[i];
        }
        if (!any) {
            for (int i = 0; i < wet.length; i++) {
                wet[i] = c.in[i] && mask.besideWater(c.gi(i), c.gk(i));
                any |= wet[i];
            }
        }
        // A node whose whole cell stands over the water, the lake's shallow edge: the points of the cell nearest the
        // water, and from there a last short step over the lake's own shore into it.
        boolean hop = false;
        if (!any) {
            double[] far = new double[c.in.length];
            double least = Double.MAX_VALUE;
            for (int i = 0; i < far.length; i++) {
                far[i] = c.in[i] ? mask.distanceToWater(c.x(i), c.z(i), lat.cell) : Double.MAX_VALUE;
                least = Math.min(least, far[i]);
            }
            if (least < Double.MAX_VALUE) {
                hop = true;
                for (int i = 0; i < far.length; i++) wet[i] = far[i] <= least + grid;
            }
        }
        List<RiverNetwork.Point> out = new ArrayList<>();
        List<double[]> segs = new ArrayList<>();
        long n = wayOut(lake, mask, m);
        if (n != Long.MIN_VALUE) {
            // The way out: from the water to where it crosses into the next cell, at the lake's own level.
            double[] on = joinedLakes ? outward(m, n) : null;
            List<double[]> path = on == null ? null : aimed(handoff(m, n), -on[0], -on[1], halfFor(lat.area(m)), m, mask);
            if (path == null) path = route(c, handoff(m, n), null, wet);
            if (path == null) {
                dryJoins.increment();
            } else {
                if (hop) {
                    double[] last = path.get(path.size() - 1);
                    double[] water = mask.nearestWater(last[0], last[1], lat.cell);
                    if (water != null) path.add(water);
                }
                // The way out starts a block deep in the lake, not on its shore.
                intoLake(path, mask);
                java.util.Collections.reverse(path);
                double w = mask.water;
                // Held at the lake's level by the lake's own water beside it (LAKE_WAYS_HELD): the banks of its first
                // points are places in the lake, and read as the lake's bed they let the way down to the bed at the
                // lake's edge, under the river that takes it on at the lake's level.
                double half = halfFor(lat.area(m));
                path = swayed(fit(c, path, null, on, half), half, mask, on, true);
                List<RiverNetwork.Point> pts = tag(lay(path, w, w, w, FROM_LAKE,
                        halfFor(lat.area(m)), JOIN, w, w, 0, null, false, waysHeld ? mask : null, w, true, null, null, null,
                        creek(halfFor(lat.area(m)), null, Long.MIN_VALUE)), m);
                if (joinedLakes) pts = funnel(pts, path, mask, Double.NEGATIVE_INFINITY);
                out.addAll(pts);
                segments(pts, segs);
                joins.increment();
            }
        }
        DryWays ways = dryLakeWays ? dryWays(lake) : null;
        if (ways != null && ways.on.containsKey(m) && segs.isEmpty()) {
            carry(c, m, lake, ways, mask, segs, out, local);
        } else {
            boolean[] broad = ways == null || joinedLakes ? wet : broadWater(c, wet, mask, ways, segs);
            for (long d : donorsInto(lake, mask, m)) {
                join(c, d, m, segs, out, local, ways != null && halfFor(lat.area(d)) >= WAY_HALF ? broad : wet, mask.water, mask, hop, 0, 0, Long.MIN_VALUE);
            }
            if (ways != null) for (long d : ways.into(m)) join(c, d, m, segs, out, local, broad, mask.water, mask, hop, 0, 0, Long.MIN_VALUE);
        }
        // A raised part's cascade over the ridge down to the main part (LAKE_CASCADES), or its cave under it in karst.
        for (Cascade k : mask.cascadesOf(m)) {
            List<double[]> down = joinedLakes && !k.sunk() ? toRiver(evened(k.path(), 5), mask) : k.path();
            if (down == null) continue;
            List<RiverNetwork.Point> pts = tag(lay(down, k.top(), k.end(), k.top(), FROM_LAKE, CASCADE_HALF, JOIN,
                    k.end(), k.end(), 0, null, false, null, k.end(), true, null, null, null,
                    creek(CASCADE_HALF, null, Long.MIN_VALUE)), m);
            if (k.sunk()) {
                List<RiverNetwork.Point> under = new ArrayList<>(pts.size());
                for (RiverNetwork.Point p : pts) under.add(p.withUnder((byte) 1));
                pts = under;
            }
            out.addAll(pts);
            segments(pts, segs);
            cascaded.increment();
        }
        return out.toArray(NONE);
    }

    // === A lake's dry cells (DRY_LAKE_WAYS) ==================================

    /** The fewest grid points a part of a lake's water has for a river to be led to it past its dry cells. */
    private static final int WAY_PART = 100;
    /** The half width from which a river is not ended in a smaller part of a lake than that, blocks: it would stop as blunt. */
    private static final double WAY_HALF = 4.0;
    /** How near a raised part of a lake, in grid points, a member's cell leaves no room for a way (LAKE_CASCADES). */
    private static final int WAY_CLEAR = 2;

    /**
     * The ways over one lake's dry cells: for each member a way runs through, the member it runs on to, the node out of
     * the lake where it leaves by a dry outlet, or the member itself where it ends in a pond; what the rivers it carries
     * drain; the biggest of them, whose river it is drawn as; and the members whose ways run into each.
     */
    private static final class DryWays {
        final long owner;
        final Long2LongOpenHashMap on = new Long2LongOpenHashMap(), root = new Long2LongOpenHashMap();
        final Long2IntOpenHashMap area = new Long2IntOpenHashMap();
        private final Long2ObjectOpenHashMap<LongArrayList> in = new Long2ObjectOpenHashMap<>();
        /** The lake's parts big enough to lead a river to, as {@link LakeMask#bigParts} gives them; null where none comes in. */
        boolean[] big;

        DryWays(long owner) {
            this.owner = owner;
            root.defaultReturnValue(Long.MIN_VALUE);
        }

        long[] into(long m) {
            LongArrayList l = in.get(m);
            return l == null ? new long[0] : l.toLongArray();
        }
    }

    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<DryWays>> dryWaysBuilding =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The ways a lake's rivers take over its dry cells. A lake's members are the nodes the lattice floods at its level, but
     * the water is drawn a block under that and only over ground that lies under it, and on a flat plain that one block
     * takes the shore back hundreds of blocks: a river coming to a member with no water in reach had nothing to end in, and
     * stopped at its full width. It runs on from member to member, a cell at a time, by the fewest cells to the nearest
     * part of the water big enough to take it or to the lake's way out. A river of some width runs on past a part of the
     * water that is no wider than itself as well: a pond of a few columns at its end was no end to it. A way stands at the
     * lake's own level, so it keeps off the parts raised over that: run through one or into one, it was a river between
     * walls of still water; a river by a raised part ends in it as it always did, the part's level having been held down
     * for it. Worked out once for
     * the lake, the other threads asking waiting; it asks only for the masks of this lake and those above it, as the mask does.
     */
    private DryWays dryWays(DrainageLattice.Lake lake) {
        DryWays hit = dryWayCache.get(lake.owner);
        if (hit != null && hit.owner == lake.owner) return hit;
        return DrainageLattice.once(dryWaysBuilding, lake.owner, dryWayCache, () -> buildDryWays(lake));
    }

    private DryWays buildDryWays(DrainageLattice.Lake lake) {
        DryWays ways = new DryWays(lake.owner);
        LakeMask mask = mask(lake);
        LongArrayList starts = new LongArrayList();
        boolean[] big = null;
        for (long m : lake.members) {
            long[] ds = riverDonors(m, lake);
            if (ds.length == 0) continue;
            if (big == null) big = mask.bigParts(WAY_PART);
            if (joinedLakes && (mask.partOf(m) >= 0 || mask.bare != null && mask.bare.contains(m))) continue;
            if (nearRaised(mask, m)) continue;
            if (dryCell(mask, m) || halfFor(lat.area(ds[0])) >= WAY_HALF && !holdsPart(mask, big, m)) starts.add(m);
        }
        ways.big = big;
        if (starts.isEmpty()) return ways;
        // Back from the water and the ways out, a cell at a time; a member's own ring, in one order on every thread.
        Long2LongOpenHashMap toward = new Long2LongOpenHashMap();
        toward.defaultReturnValue(Long.MIN_VALUE);
        LongArrayList queue = new LongArrayList();
        LongOpenHashSet shut = new LongOpenHashSet();
        for (long m : lake.members) {
            boolean raised = nearRaised(mask, m) || mask.bare != null && mask.bare.contains(m);
            if (raised) shut.add(m);
            if (outlet(lake, m) != Long.MIN_VALUE || !raised && holdsPart(mask, big, m)) {
                toward.put(m, m);
                queue.add(m);
            }
        }
        for (int q = 0; q < queue.size(); q++) {
            long u = queue.getLong(q);
            for (int s : ring(u)) {
                long v = DrainageLattice.step(u, s);
                if (toward.containsKey(v) || shut.contains(v) || Arrays.binarySearch(lake.members, v) < 0) continue;
                toward.put(v, u);
                queue.add(v);
            }
        }
        // The ways themselves: down from each member a river stops at, as far as a way already found.
        LongArrayList carried = new LongArrayList();
        for (int k = 0; k < starts.size(); k++) {
            long v = starts.getLong(k);
            while (!ways.on.containsKey(v)) {
                long t = toward.get(v);
                if (t == Long.MIN_VALUE) {
                    ways.on.put(v, v);
                    carried.add(v);
                    break;
                }
                if (t == v) {
                    // A way out with no water by it: the river runs on through it, by the crossing the river below starts at.
                    if (dryCell(mask, v)) {
                        ways.on.put(v, outlet(lake, v));
                        carried.add(v);
                    }
                    break;
                }
                ways.on.put(v, t);
                carried.add(v);
                ways.in.computeIfAbsent(t, x -> new LongArrayList()).add(v);
                v = t;
            }
        }
        // What each way carries: whatever comes in along it, and whose river the biggest of that is.
        Long2IntOpenHashMap biggest = new Long2IntOpenHashMap();
        for (int k = 0; k < carried.size(); k++) {
            long m = carried.getLong(k);
            long[] ds = riverDonors(m, lake);
            if (ds.length == 0) continue;
            int sum = 0;
            for (long d : ds) sum += lat.area(d);
            int most = lat.area(ds[0]);
            for (long v = m; ; ) {
                ways.area.addTo(v, sum);
                if (most > biggest.get(v)) {
                    biggest.put(v, most);
                    ways.root.put(v, ds[0]);
                }
                if (!ways.on.containsKey(v)) break;
                long t = ways.on.get(v);
                if (t == v || Arrays.binarySearch(lake.members, t) < 0) break;
                v = t;
            }
        }
        return ways;
    }

    /** Whether a member's cell lies within {@link #WAY_CLEAR} grid points of a part of the lake raised over its level. */
    private boolean nearRaised(LakeMask mask, long m) {
        if (!mask.raised()) return false;
        Cell c = cell(m);
        for (int i = 0; i < c.in.length; i++) {
            if (c.in[i] && mask.highestNear(c.x(i), c.z(i), WAY_CLEAR) > mask.water) return true;
        }
        return false;
    }

    /** Whether a member's own cell holds some of the parts of the water {@code big} marks. */
    private boolean holdsPart(LakeMask mask, boolean[] big, long m) {
        Cell c = cell(m);
        for (int i = 0; i < c.in.length; i++) if (c.in[i] && mask.inParts(big, c.gi(i), c.gk(i))) return true;
        return false;
    }

    /**
     * The points a way of some width ends on in this cell: those of {@code wet} in the parts big enough for it, or where
     * the cell holds none of those, the way out already drawn here; failing that, what there is.
     */
    private boolean[] broadWater(Cell c, boolean[] wet, LakeMask mask, DryWays ways, List<double[]> segs) {
        if (ways.big == null) return wet;
        boolean[] out = new boolean[wet.length];
        boolean any = false;
        for (int i = 0; i < wet.length; i++) {
            out[i] = wet[i] && mask.inParts(ways.big, c.gi(i), c.gk(i));
            any |= out[i];
        }
        return any || !segs.isEmpty() ? out : wet;
    }

    /**
     * Whether a member's cell has no water in reach: on its grid points, beside them, or within a cell of them. What
     * {@link #lake} looks for, in that order, before it gives a river nothing to end in.
     */
    private boolean dryCell(LakeMask mask, long m) {
        Cell c = cell(m);
        for (int i = 0; i < c.in.length; i++) if (c.in[i] && mask.besideWater(c.gi(i), c.gk(i))) return false;
        for (int i = 0; i < c.in.length; i++) {
            if (c.in[i] && mask.distanceToWater(c.x(i), c.z(i), lat.cell) < Double.MAX_VALUE) return false;
        }
        return true;
    }

    /**
     * The rivers a member's way carries, through its cell: the biggest from where it crosses in to where the way crosses
     * on, the rest joining that, as rivers do in a river's own cell. At the lake's water, a block under the ground on a
     * plain; where a dry cell's ground rises it is cut down to that as a valley. Drawn as the river that comes in: the lake's own way out is the
     * one length a member draws as itself. Where no cell leads on to water, it ends in a pond of its own.
     */
    private void carry(Cell c, long m, DrainageLattice.Lake lake, DryWays ways, LakeMask mask, List<double[]> segs,
                       List<RiverNetwork.Point> out, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        long on = ways.on.get(m);
        boolean pond = on == m;
        double half = halfFor(ways.area.get(m));
        double[] middle = {lat.x(m), lat.z(m)};
        double[] e = pond ? middle : handoff(m, on);
        LongArrayList in = new LongArrayList(riverDonors(m, lake));
        in.addElements(in.size(), ways.into(m));
        Long[] boxed = in.toArray(new Long[0]);
        Arrays.sort(boxed, (a, b) -> {
            int aa = ways.area.containsKey(a) ? ways.area.get(a.longValue()) : lat.area(a);
            int ab = ways.area.containsKey(b) ? ways.area.get(b.longValue()) : lat.area(b);
            return aa != ab ? Integer.compare(ab, aa) : Long.compare(a, b);
        });
        for (long d : boxed) {
            if (!segs.isEmpty()) {
                join(c, d, m, segs, out, local, null, 0, null, false, 0, 0, Long.MIN_VALUE);
                continue;
            }
            End from = end(d, local);
            if (from == null) continue;
            double[] s = handoff(d, m);
            List<double[]> path = route(c, s, e, null);
            if (path == null) {
                fallbacks.increment();
                path = new ArrayList<>(List.of(s, middle, e));
            } else {
                path = fit(c, path, across(d, m), pond ? null : across(m, on), half);
            }
            double w = Math.min(from.water(), mask.water);
            List<RiverNetwork.Point> pts = tag(lay(path, from.water(), w, from.water(), from.length(), half, JOIN, w, w, 0, null, false, mask), whose(d, m));
            out.addAll(pts);
            if (pond) {
                dryPonds.increment();
                float ux = (float) middle[0], uz = (float) middle[1], fw = (float) w, bed = (float) (w - LAKE_BED * h);
                out.add(new RiverNetwork.Point(ux, uz, ux, uz, fw, fw, bed, bed, (float) (SINK_HALF * lat.cell), FROM_LAKE,
                        0f, 0f, LAKE, (byte) 0, m));
            }
            segments(pts, segs);
            joins.increment();
            dryWayLengths.increment();
        }
    }

    /** The node a way coming into {@code owner} from {@code d} is drawn as: the river it carries, on a lake's dry way. */
    private long whose(long d, long owner) {
        if (!dryLakeWays || !underLake(d) || !underLake(owner) || lat.lakeOf(d).owner != lat.lakeOf(owner).owner) return d;
        long r = dryWays(lat.lakeOf(d)).root.get(d);
        return r == Long.MIN_VALUE ? d : r;
    }

    /**
     * The rivers a length drawn as {@code root} in lake member {@code m} brings: past a merge on a dry way, every river
     * that comes into the way above it, a way being as wide as the sum of them; {@code root} alone anywhere else.
     */
    long[] riversOf(long m, long root) {
        if (!dryLakeWays || !underLake(m)) return new long[] {root};
        DrainageLattice.Lake lake = lat.lakeOf(m);
        DryWays ways = dryWays(lake);
        LongArrayList out = new LongArrayList();
        for (long d : ways.into(m)) if (whose(d, m) == root) riversInto(d, lake, ways, out);
        return out.isEmpty() ? new long[] {root} : out.toLongArray();
    }

    private void riversInto(long v, DrainageLattice.Lake lake, DryWays ways, LongArrayList out) {
        for (long d : riverDonors(v, lake)) out.add(d);
        for (long u : ways.into(v)) riversInto(u, lake, ways, out);
    }

    /** The members a dry way runs on through past member {@code m}, in order; none where it carries no way. */
    long[] wayOn(long m) {
        if (m == Long.MIN_VALUE || !onWay(m)) return new long[0];
        DrainageLattice.Lake lake = lat.lakeOf(m);
        DryWays ways = dryWays(lake);
        LongArrayList out = new LongArrayList();
        for (long v = m; ways.on.containsKey(v); ) {
            long t = ways.on.get(v);
            if (t == v || Arrays.binarySearch(lake.members, t) < 0) break;
            out.add(t);
            v = t;
        }
        return out.toLongArray();
    }

    private boolean onWay(long d) {
        return dryLakeWays && underLake(d) && dryWays(lat.lakeOf(d)).on.containsKey(d);
    }

    /** Whether a lake's member carries a river on over its dry cell (DRY_LAKE_WAYS). */
    boolean runsOn(long m) {
        return dryLakeWays && underLake(m) && dryWays(lat.lakeOf(m)).on.containsKey(m);
    }

    /** Whether a river that ends at this lake's member has no water to end in there and is carried no further. */
    boolean endsDry(long m) {
        if (!underLake(m) || runsOn(m)) return false;
        LakeMask mask = maskOf(m);
        return mask != null && dryCell(mask, m) && !outletDrawn(m);
    }

    private boolean outletDrawn(long m) {
        for (RiverNetwork.Point p : of(m)) if (p.kind() == JOIN) return true;
        return false;
    }

    // === A basin's few lakes (JOINED_LAKES) ==================================

    /** The least water, in blocks squared, that makes a part of a lake one of its own wherever it lies. */
    private static final double PART_LEAST = 15000.0;
    /** How deep a part that large has to be somewhere, and how deep a smaller one that a river comes to, blocks. */
    private static final double PART_WATER = 1.5, PART_DEEP = 2.0;
    /** How much lower than the lattice's level a lake is taken to stand at the most, where its water is not worked out yet, blocks. */
    private static final double SEATED_LOWER = 2.0;
    /** Water no deeper than this between two parts is a film over a rise and not a narrows, blocks. */
    private static final double PART_FILM = 0.35;
    /** The share of a member's cell that has to be water for the member to lie by it, where its own place is dry. */
    private static final double PART_SHARE = 0.15;
    /** How much wider than itself a river is where it meets a lake, as a share of its width, and over how many of its half widths. */
    private static final double FUNNEL = 0.4, FUNNEL_LONG = 3.5;
    /** The radius its edge comes round into the shore with, as a share of its half width. */
    private static final double MOUTH_ROUND = 0.6;

    /**
     * Makes of a lake's water the few lakes it really is. The lattice floods every node of a hollow at one level, and
     * the ground read between the nodes stands over that level here and there, so the water came out in scraps: deep
     * pools, and beside them films a hand deep over a flat, with dry ground between. A river ended in whichever scrap its
     * cell held, the river out of the lake began in whichever scrap its own cell held, and nothing said that the two were
     * one water: a lake stood shut with a river coming in, while the river out of it ran from a film beside it.
     *
     * <p>A part is what hangs together from side to side with more than {@link #PART_FILM} of water. The greatest stays,
     * every large one that is no film, and every one deeper than {@link #PART_DEEP} that a river comes to; the rest is
     * ground. A member that a river comes to and that lies by none of these is a river's node like any other
     * ({@link #laidBare}), at the lake's level, with the bends, bed and banks of a river. Where the way from one part to
     * the next crosses from member to member, or over such nodes, it is drawn once: the parts it joins are one water from
     * then on, and a second way between them would run in a ring.</p>
     */
    private void settle(DrainageLattice.Lake lake, LakeMask mask) {
        if (lake.members.length < 2 || lake.closed() || held(lake)) return;
        int[] part = mask.parts(PART_FILM);
        int parts = 0;
        for (int p : part) parts = Math.max(parts, p + 1);
        if (parts == 0) return;
        int[] size = new int[parts];
        float[] deepest = new float[parts];
        for (int i = 0; i < part.length; i++) {
            if (part[i] < 0) continue;
            size[part[i]]++;
            deepest[part[i]] = Math.max(deepest[part[i]], mask.depth[i]);
        }
        int main = 0;
        for (int p = 1; p < parts; p++) if (size[p] > size[main]) main = p;
        Long2IntOpenHashMap by = new Long2IntOpenHashMap();
        by.defaultReturnValue(-1);
        boolean[] keep = new boolean[parts];
        LongArrayList net = new LongArrayList();
        for (long m : lake.members) {
            if (lat.areaUpTo(m, areaMin) < areaMin) continue;
            net.add(m);
            int p = partBy(m, mask, part, null);
            if (p >= 0 && deepest[p] > PART_DEEP) keep[p] = true;
            if (!mayLieBare(lake, m) || !byWater(lake, m)) continue;
            if (p < 0) p = partIn(m, mask, part, null, 0.0);
            if (p >= 0) keep[p] = true;
        }
        double point = (double) grid * grid;
        for (int p = 0; p < parts; p++) if (p == main || size[p] * point >= PART_LEAST && deepest[p] >= PART_WATER) keep[p] = true;
        mask.dry(part, keep);
        // Parts that touch over no more than a film are one water: nothing is drawn between them.
        int[] one = new int[parts];
        for (int p = 0; p < parts; p++) one[p] = p;
        mask.touching(part, one);
        LongOpenHashSet bare = new LongOpenHashSet(), links = new LongOpenHashSet();
        for (int i = 0; i < net.size(); i++) {
            long m = net.getLong(i);
            if (laidBare(lake, m)) {
                bare.add(m);
                continue;
            }
            int p = partBy(m, mask, part, keep);
            if (p < 0 && mayLieBare(lake, m)) p = partIn(m, mask, part, keep, 0.0);
            if (p >= 0) by.put(m, p);
        }
        Long[] order = net.toArray(new Long[0]);
        Arrays.sort(order, (a, b) -> lat.area(a) != lat.area(b) ? Integer.compare(lat.area(b), lat.area(a)) : Long.compare(a, b));
        // The nodes a way already runs over, and the water it came from.
        Long2IntOpenHashMap used = new Long2IntOpenHashMap();
        for (long m : order) {
            int p = by.get(m);
            if (p < 0) continue;
            long n = lake.next.get(m);
            LongArrayList over = new LongArrayList();
            while (bare.contains(n)) {
                over.add(n);
                n = lake.next.get(n);
            }
            // Water runs on into a bare member as the river there is told, without this lake's water: a second way of the same
            // water into it is none.
            if (!over.isEmpty()) {
                if (!spills(m, over.getLong(0))) continue;
                links.add(m);
            }
            boolean inside = Arrays.binarySearch(lake.members, n) >= 0;
            int q = inside ? by.get(n) : -1;
            // Where the way runs into another water's, the two run out as one from there, and need no second way to it.
            for (int i = 0; i < over.size(); i++) {
                long o = over.getLong(i);
                if (used.containsKey(o)) one[root(one, p)] = root(one, used.get(o));
                else used.put(o, p);
            }
            // On to a member with no water that carries no river either, or straight to water it is one with already.
            if (inside && (q < 0 || over.isEmpty() && root(one, p) == root(one, q))) continue;
            if (inside) {
                one[root(one, p)] = root(one, q);
                links.add(m);
            }
        }
        mask.settled(part, by, bare, links);
    }

    static int root(int[] of, int i) {
        while (of[i] != i) i = of[i];
        return i;
    }

    /**
     * The part of the water a member lies by, among those {@code keep} marks where it is given: the one its own place is in
     * or beside, or the one that covers most of its cell, if that is no mere corner of it. None under 0.
     */
    private int partBy(long m, LakeMask mask, int[] part, boolean[] keep) {
        int gi = (int) Math.round(lat.x(m) / grid), gk = (int) Math.round(lat.z(m) / grid);
        int[] ring = {0, 0, 1, 0, -1, 0, 0, 1, 0, -1};
        for (int i = 0; i < ring.length; i += 2) {
            int p = mask.at(part, gi + ring[i], gk + ring[i + 1]);
            if (p >= 0 && (keep == null || keep[p])) return p;
        }
        // A member well under the water by the lattice's own ground is the lake's whatever its cell holds.
        return partIn(m, mask, part, keep, mayLieBareAt(m, mask) ? PART_SHARE : 0.0);
    }

    /** The part that covers most of a member's cell, if that is {@code share} of it at the least; under 0 for none. */
    private int partIn(long m, LakeMask mask, int[] part, boolean[] keep, double share) {
        Cell c = cell(m);
        Long2IntOpenHashMap count = new Long2IntOpenHashMap();
        int all = 0, best = -1, most = 0;
        for (int i = 0; i < c.in.length; i++) {
            if (!c.in[i]) continue;
            all++;
            int p = mask.at(part, c.gi(i), c.gk(i));
            if (p < 0 || keep != null && !keep[p]) continue;
            int n = count.addTo(p, 1) + 1;
            if (n > most || n == most && p < best) {
                most = n;
                best = p;
            }
        }
        return most >= share * all ? best : -1;
    }

    private boolean mayLieBareAt(long m, LakeMask mask) {
        return mask.water - lat.g(m) <= PART_DEEP;
    }

    /** The way the water sets out from a lake's member {@code m} into {@code n}: as the river there takes it on. */
    private double[] outward(long m, long n) {
        if (loose && isRiver(n) && lat.receiver(n) != Long.MIN_VALUE) {
            RiverWays.Way w = ways.way(n);
            if (!w.gone && w.size() >= 3) return unit(new double[]{w.x[0], w.z[0]}, new double[]{w.x[2], w.z[2]});
        }
        return across(m, n);
    }

    /**
     * JOINED_LAKES: a raised part's cascade as far as the first river it comes to on ground its lake leaves dry, or as far as
     * the lake's water. It was led to the greatest part's water as that stood before the scraps went dry: it ran on across
     * the river, and ended as a canal in a flat. As far as the first other water of its lake, too, that stands at the lake's
     * own level: it ran on along that water's shore. Null where it comes to neither.
     */
    private List<double[]> toRiver(List<double[]> path, LakeMask mask) {
        if (path.size() < 2) return path;
        double[] end = path.get(path.size() - 1);
        boolean wet = mask.nearestWater(end[0], end[1], 2.0 * grid) != null;
        if (mask.bare == null || !loose) return wet ? path : null;
        List<double[]> way = spaced(path, 5.0);
        for (int i = 1; i < way.size(); i++) {
            double[] q = way.get(i);
            double[] met = i < way.size() - 6 ? mask.levelWater(q[0], q[1]) : null;
            if (met != null) {
                List<double[]> to = new ArrayList<>(way.subList(0, i + 1));
                to.add(met);
                return to;
            }
            for (LongIterator it = mask.bare.iterator(); it.hasNext(); ) {
                long b = it.nextLong();
                if (Math.hypot(lat.x(b) - q[0], lat.z(b) - q[1]) > 2.0 * lat.cell || !isRiver(b)) continue;
                RiverWays.Way w = ways.way(b);
                if (w.gone) continue;
                double near = Math.max(6.0, halfFor(lat.area(b)));
                for (int j = 0; j < w.size(); j++) {
                    if (Math.hypot(w.x[j] - q[0], w.z[j] - q[1]) > near) continue;
                    List<double[]> to = new ArrayList<>(way.subList(0, i + 1));
                    to.add(new double[]{w.x[j], w.z[j]});
                    return to;
                }
            }
        }
        return wet ? path : null;
    }

    /** How far from its crossing a river looks for the water ahead of it, in cells, how much further the water to its side counts. */
    private static final double AIM_FAR = 1.3, AIM_SIDE = 1.2;
    /** How high the ground on the way there may stand over the water, blocks. */
    private static final double AIM_RISE = 4.0;

    /**
     * JOINED_LAKES: the way from a crossing to the water member {@code m} lies by, for a river that comes to it the way of the
     * unit vector given (the way out read backwards): to the water that lies ahead, and only for want of that to water at its
     * side. The lowest ground led to the nearest point of the shore instead, and a wide river that ran along the shore to its
     * crossing turned into the lake at a right angle. Null where there is none ahead that the ground lets it come to.
     */
    private List<double[]> aimed(double[] at, double dx, double dz, double half, long m, LakeMask lake) {
        if (lake.partOf(m) < 0) return null;
        int r = (int) Math.ceil(AIM_FAR * lat.cell / grid), ci = (int) Math.round(at[0] / grid), ck = (int) Math.round(at[1] / grid);
        double best = Double.MAX_VALUE, near = Math.max(0.8 * grid, half);
        double[] to = null;
        for (int gk = ck - r; gk <= ck + r; gk++) {
            for (int gi = ci - r; gi <= ci + r; gi++) {
                if (!lake.wet(gi, gk) || !lake.ownWater(m, gi, gk)) continue;
                double x = gi * (double) grid - at[0], z = gk * (double) grid - at[1], l = Math.hypot(x, z);
                if (l < near || l > AIM_FAR * lat.cell) continue;
                double ahead = (x * dx + z * dz) / l, score = l * (1.0 + AIM_SIDE * (1.0 - ahead));
                if (ahead < 0.25 || score >= best) continue;
                boolean clear = true;
                for (double t = grid; t < l && clear; t += grid) clear = read(at[0] + x * t / l, at[1] + z * t / l) <= lake.water + AIM_RISE;
                if (!clear) continue;
                best = score;
                to = new double[]{at[0] + x, at[1] + z};
            }
        }
        return to == null ? null : new ArrayList<>(List.of(at, new double[]{(at[0] + to[0]) * 0.5, (at[1] + to[1]) * 0.5}, to));
    }

    /** A way shorter than this over dry ground keeps its line; how far a longer one swings, as a share of it, and at most in half widths. */
    private static final double SWAY_FROM = 40.0, SWAY_SHARE = 0.13, SWAY_HALVES = 2.2;
    /** The least blocks from one bend of such a way to the next, and in half widths; how high the ground there may stand over the water. */
    private static final double SWAY_BEND = 38.0, SWAY_BEND_HALVES = 9.0, SWAY_RISE = 5.0;
    /** A way that lies this much off the river's own line, as the cosine, has its bend already. */
    private static final double SWAY_AHEAD = 0.8;

    /**
     * JOINED_LAKES: a way between a river and a lake laid in bends where it runs any distance over dry ground. It crosses a
     * single cell, so the lattice gives it no bend, and it is no river's own stretch, so {@link RiverWays} gives it none
     * either: sixty blocks and more of it came out as a canal. The swing comes to nothing at both its ends, so it still
     * takes the river on, and comes into the water, the way it did; where the ground beside it is high it swings less.
     */
    private List<double[]> swayed(List<double[]> path, double half, LakeMask lake, double[] way, boolean atEnd) {
        if (!joinedLakes || path.size() < 3) return path;
        path = turned(evened(spaced(path, 5.0), 3), half, way, atEnd);
        int n = path.size();
        double[] run = new double[n];
        int from = n, to = -1;
        for (int i = 0; i < n; i++) {
            double[] q = path.get(i);
            if (i > 0) run[i] = run[i - 1] + Math.hypot(q[0] - path.get(i - 1)[0], q[1] - path.get(i - 1)[1]);
            if (lake.depthAt(q[0], q[1]) > 0) continue;
            from = Math.min(from, i);
            to = i;
        }
        if (to <= from || run[to] - run[from] < SWAY_FROM) return path;
        double len = run[to] - run[from], swing = Math.min(SWAY_SHARE * len, SWAY_HALVES * half + 7.0);
        int bends = (int) Math.max(1, Math.min(6, Math.round(len / Math.max(SWAY_BEND, SWAY_BEND_HALVES * half))));
        double[] a = path.get(from), b = path.get(to), ab = unit(a, b);
        // One that turns off the river's line is a bend as it is, and a swing the other way made a corner of it.
        if (way != null && ab != null && ab[0] * way[0] + ab[1] * way[1] < SWAY_AHEAD) return path;
        if (SeedHash.rand01(SeedHash.hash(seed, (int) Math.round(a[0] + b[0]), (int) Math.round(a[1] + b[1]), 0x5AA1L)) < 0.5) swing = -swing;
        for (int go = 0; go < 4; go++, swing *= go == 1 ? -1.0 : 0.5) {
            List<double[]> out = new ArrayList<>(n);
            boolean clear = true;
            for (int i = 0; i < n && clear; i++) {
                double[] q = path.get(i);
                if (i <= from || i >= to) {
                    out.add(q);
                    continue;
                }
                double t = (run[i] - run[from]) / len, end = Math.min(1.0, Math.min(t, 1.0 - t) / 0.25);
                double by = swing * Math.sin(Math.PI * bends * t) * end * end * (3.0 - 2.0 * end);
                double[] u = unit(path.get(i - 1), path.get(i + 1));
                if (u == null) {
                    out.add(q);
                    continue;
                }
                double[] moved = {q[0] - u[1] * by, q[1] + u[0] * by};
                clear = read(moved[0], moved[1]) <= Math.max(lake.water + SWAY_RISE, read(q[0], q[1]) + 1.0);
                out.add(moved);
            }
            if (clear) return out;
        }
        return path;
    }

    /** The cosine under which a way sets out nearly back the way the river came. */
    private static final double TURN_BACK = -0.6;

    /**
     * A way brought to the line {@code way} the river runs on at one of its ends, its last where {@code atEnd}: over some two
     * widths it turns from its own line to that one, where it met the river at a corner. As it was where no line is given.
     */
    static List<double[]> turned(List<double[]> path, double half, double[] way, boolean atEnd) {
        int n = path.size();
        if (way == null || n < 3) return path;
        List<double[]> p = new ArrayList<>(path);
        double sx = way[0], sz = way[1];
        if (atEnd) {
            java.util.Collections.reverse(p);
            sx = -sx;
            sz = -sz;
        }
        double run = 0, want = Math.max(32.0, 5.5 * half);
        int k = 0;
        while (k < n - 1 && run < want) {
            run += Math.hypot(p.get(k + 1)[0] - p.get(k)[0], p.get(k + 1)[1] - p.get(k)[1]);
            k++;
        }
        double[] a = p.get(0), b = p.get(k), u = unit(p.get(k - 1), p.get(Math.min(n - 1, k + 1)));
        double l = Math.hypot(b[0] - a[0], b[1] - a[1]);
        if (u == null || l < 5.0) return path;
        // The further it has to turn, the longer it keeps the river's line first: the turn is a bend and no corner.
        double ahead = ((b[0] - a[0]) * sx + (b[1] - a[1]) * sz) / l;
        List<double[]> out = new ArrayList<>();
        if (ahead < TURN_BACK) {
            // Nearly back the way it came: round on a bend first, or the way out and the way back lie on each other.
            double side = (b[1] - a[1]) * sx - (b[0] - a[0]) * sz < 0 ? -1.0 : 1.0, round = Math.max(8.0, 1.6 * half);
            double[] q = a;
            for (int i = 0; i <= 7; i++) {
                double w = Math.toRadians(20.0 * i), along = round * Math.sin(w), off = side * round * (1.0 - Math.cos(w));
                q = i == 0 ? a : new double[]{a[0] + sx * along - sz * off, a[1] + sz * along + sx * off};
                if (i < 7) out.add(q);
            }
            double w = Math.toRadians(140.0), tx = sx * Math.cos(w) - sz * side * Math.sin(w), tz = sz * Math.cos(w) + sx * side * Math.sin(w);
            a = q;
            sx = tx;
            sz = tz;
            l = Math.max(5.0, Math.hypot(b[0] - a[0], b[1] - a[1]));
            ahead = ((b[0] - a[0]) * sx + (b[1] - a[1]) * sz) / l;
        }
        double keep = l * (1.3 - 0.5 * ahead) + Math.max(0.0, -ahead) * 3.0 * Math.max(6.0, half);
        int steps = (int) Math.max(2, Math.ceil(l / 4.0));
        for (int i = 0; i < steps; i++) {
            double t = (double) i / steps, t2 = t * t, t3 = t2 * t;
            double h0 = 2 * t3 - 3 * t2 + 1, h1 = (t3 - 2 * t2 + t) * keep, h2 = -2 * t3 + 3 * t2, h3 = (t3 - t2) * l;
            out.add(i == 0 ? a : new double[]{h0 * a[0] + h1 * sx + h2 * b[0] + h3 * u[0], h0 * a[1] + h1 * sz + h2 * b[1] + h3 * u[1]});
        }
        for (int i = k; i < n; i++) out.add(p.get(i));
        if (atEnd) java.util.Collections.reverse(out);
        return out;
    }

    /** A way in even steps of about {@code step} blocks, its ends where they were. */
    static List<double[]> spaced(List<double[]> path, double step) {
        double len = 0;
        for (int i = 1; i < path.size(); i++) len += Math.hypot(path.get(i)[0] - path.get(i - 1)[0], path.get(i)[1] - path.get(i - 1)[1]);
        int n = (int) Math.max(1, Math.round(len / step));
        List<double[]> out = new ArrayList<>(n + 1);
        out.add(path.get(0));
        double run = 0;
        int i = 1;
        for (int k = 1; k < n; k++) {
            double want = len * k / n;
            double side = Math.hypot(path.get(i)[0] - path.get(i - 1)[0], path.get(i)[1] - path.get(i - 1)[1]);
            while (i < path.size() - 1 && run + side < want) {
                run += side;
                i++;
                side = Math.hypot(path.get(i)[0] - path.get(i - 1)[0], path.get(i)[1] - path.get(i - 1)[1]);
            }
            double t = side < 1e-9 ? 0.0 : Math.min(1.0, (want - run) / side);
            double[] a = path.get(i - 1), b = path.get(i);
            out.add(new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t});
        }
        out.add(path.get(path.size() - 1));
        return out;
    }

    /**
     * A way with its corners evened out, {@code goes} times over, its ends where they were: a cascade's (LAKE_CASCADES) came
     * down along the grid in right angles.
     */
    static List<double[]> evened(List<double[]> path, int goes) {
        List<double[]> p = path;
        for (int go = 0; go < goes && p.size() > 2; go++) {
            List<double[]> out = new ArrayList<>(p.size());
            out.add(p.get(0));
            for (int i = 1; i < p.size() - 1; i++) {
                double[] a = p.get(i - 1), q = p.get(i), b = p.get(i + 1);
                out.add(new double[]{(a[0] + 2.0 * q[0] + b[0]) * 0.25, (a[1] + 2.0 * q[1] + b[1]) * 0.25});
            }
            out.add(p.get(p.size() - 1));
            p = out;
        }
        return p;
    }

    /**
     * A way's lengths laid shorter, along the line it was worked out on: a length is some eighteen blocks long, and a bend
     * of a narrow river laid in two of them was a corner.
     */
    static List<RiverNetwork.Point> along(List<RiverNetwork.Point> way, List<double[]> line) {
        List<RiverNetwork.Point> pts = new ArrayList<>(way.size() * 4);
        int n = line.size();
        double[] run = new double[n];
        for (int i = 1; i < n; i++) run[i] = run[i - 1] + Math.hypot(line.get(i)[0] - line.get(i - 1)[0], line.get(i)[1] - line.get(i - 1)[1]);
        double from = 0;
        for (RiverNetwork.Point p : way) {
            double len = Math.hypot(p.ex() - p.x(), p.ez() - p.z());
            int parts = (int) Math.min(12, Math.ceil(len / Math.max(MOUTH_STEP, 0.35 * p.halfWidth())));
            // Where on the line the length ends: the first place from its start on that its end lies on.
            double to = Double.NaN;
            for (int i = 1; i < n && Double.isNaN(to); i++) {
                if (run[i] < from) continue;
                double[] a = line.get(i - 1), b = line.get(i);
                double l = run[i] - run[i - 1], t = l < 1e-9 ? 0 : ((p.ex() - a[0]) * (b[0] - a[0]) + (p.ez() - a[1]) * (b[1] - a[1])) / (l * l);
                t = Math.max(0.0, Math.min(1.0, t));
                if (Math.hypot(a[0] + (b[0] - a[0]) * t - p.ex(), a[1] + (b[1] - a[1]) * t - p.ez()) < 0.3 && run[i - 1] + t * l > from) to = run[i - 1] + t * l;
            }
            if (parts < 2) {
                pts.add(p);
            } else {
                float x = p.x(), z = p.z();
                for (int k = 1; k <= parts; k++) {
                    float t = (float) k / parts, ex = p.x() + (p.ex() - p.x()) * t, ez = p.z() + (p.ez() - p.z()) * t;
                    if (k == parts) {
                        ex = p.ex();
                        ez = p.ez();
                    } else if (!Double.isNaN(to)) {
                        double at = from + (to - from) * t;
                        int i = 1;
                        while (i < n - 1 && run[i] < at) i++;
                        double[] a = line.get(i - 1), b = line.get(i);
                        double f = run[i] - run[i - 1] < 1e-9 ? 0 : (at - run[i - 1]) / (run[i] - run[i - 1]);
                        ex = (float) (a[0] + (b[0] - a[0]) * f);
                        ez = (float) (a[1] + (b[1] - a[1]) * f);
                    }
                    pts.add(p.part((float) (k - 1) / parts, t, x, z, ex, ez));
                    x = ex;
                    z = ez;
                }
            }
            from = Double.isNaN(to) ? from + len : to;
        }
        return pts;
    }

    /**
     * A way between a river and a lake opened toward the water: wider toward the shore, its edges coming round into the
     * shore's own line there ({@link #mouth}). A short way between two waters is open at both and as wide as itself half
     * way, not one width from end to end. It is laid in short lengths by the shore, since a length has one width. A way
     * into the lake falls no lower than {@code level}, the lake's, there: where its last length ran past the shore by a
     * hollow the lake leaves dry, it was let down into that, and stood as a pit of water blocks under the lake beside it.
     */
    private List<RiverNetwork.Point> funnel(List<RiverNetwork.Point> way, List<double[]> line, LakeMask lake, double level) {
        List<RiverNetwork.Point> pts = along(way, line);
        List<RiverNetwork.Point> out = new ArrayList<>(pts.size());
        int n = pts.size();
        double[] off = new double[n], in = new double[n], room = new double[n];
        // How far along the way each length lies from the shore, out over the ground and in under the water, and how long
        // the ground is between the water behind it and the water ahead.
        for (int side = 0; side < 2; side++) {
            double out1 = FAR_OFF, in1 = FAR_OFF;
            for (int k = 0; k < n; k++) {
                int i = side == 0 ? k : n - 1 - k;
                RiverNetwork.Point p = pts.get(i);
                double len = Math.hypot(p.ex() - p.x(), p.ez() - p.z());
                boolean wet = lake.depthAt((p.x() + p.ex()) * 0.5, (p.z() + p.ez()) * 0.5) > 0;
                double at = out1 + 0.5 * len;
                out1 = wet ? 0.0 : out1 + len;
                in1 = wet ? in1 + len : 0.0;
                if (wet) at = 0.0;
                off[i] = side == 0 ? at : Math.min(off[i], at);
                room[i] += at;
                in[i] = side == 0 ? in1 : Math.min(in[i], in1);
            }
        }
        // LEVEL_MOUTHS: where the river still falls close by the lake, the way opens only below its last fall.
        double open = Double.MAX_VALUE;
        if (levelMouths && level > Double.NEGATIVE_INFINITY) {
            for (int i = 0; i < n; i++) if (off[i] > 0 && pts.get(i).water() > lake.highest() + 0.5) open = Math.min(open, off[i]);
        }
        for (int i = 0; i < n; i++) {
            RiverNetwork.Point p = pts.get(i);
            if (off[i] < 2.0 * grid) p = p.withLeast((float) level);
            double half = Math.max(3.0, p.halfWidth());
            // Under the lake the way is drawn in again: along a shore its width would eat into the ground beside.
            // Water laid out by design (Yellowstone's canyon) keeps the width it has there.
            boolean designed = !Double.isNaN(ground.designedWater((p.x() + p.ex()) * 0.5, (p.z() + p.ez()) * 0.5));
            double wide = (designed ? 1.0 : mouth(off[i], half, Math.min(room[i], 2.0 * open))) * (1.0 - 0.7 * Math.min(1.0, in[i] >= FAR_OFF ? 0.0 : in[i] / (1.5 * half)));
            out.add(wide == 1.0 ? p : p.withHalf((float) (p.halfWidth() * wide)));
        }
        return out;
    }

    /** The shortest length a way is laid in where it opens to a lake, blocks; farther than any way is long. */
    private static final double MOUTH_STEP = 3.0, FAR_OFF = 1e6;

    /**
     * How many times its width a way of half width {@code half} is {@code off} blocks from a lake's shore, with
     * {@code room} blocks of ground between the waters it joins: {@link #FUNNEL} more at the shore and none
     * {@link #FUNNEL_LONG} half widths away or half way over; and in the last blocks a quarter circle more, so that its
     * edge turns into the shore instead of meeting it in a corner.
     */
    static double mouth(double off, double half, double room) {
        double reach = Math.min(FUNNEL_LONG * half, 0.5 * room), round = Math.min(MOUTH_ROUND * half, 0.5 * room);
        double t = reach <= 0 ? 0.0 : Math.max(0.0, 1.0 - off / reach), r = round <= 0 ? 0.0 : Math.max(0.0, 1.0 - off / round);
        return 1.0 + FUNNEL * t * t + round / half * (1.0 - Math.sqrt(1.0 - r * r));
    }

    /** A cascade's half width, blocks: a stream, whatever the lake. */
    private static final double CASCADE_HALF = 1.75;
    /** How far under a river's level the part of a lake it comes into may be raised to, blocks (LAKE_CASCADES). */
    private static final double ENTRY_DROP = 0.5;

    /**
     * The lake's water: flooded outwards from the deepest point of each of its nodes' cells over every grid point
     * whose ground lies under the water, through the lake's own cells and no more than a few steps past them. A
     * rim the ground holds stops it; a rim the lattice's sill only assumed -- half way along an edge, eight blocks
     * under the ground -- does too, because the ground is read, so the water never runs out over an outlet onto
     * the hillside below.
     */
    private LakeMask mask(DrainageLattice.Lake lake) {
        LakeMask hit = masks.get(lake.owner);
        if (hit != null && hit.owner == lake.owner) return hit;
        // Once, the other threads asking for it waiting and reading ground for it meanwhile (round 185): a big lake's mask took every thread that reached
        // the lake through its joining, each for a minute.
        return lat.sharedOver(masksBuilding, lake.owner, () -> masks.get(lake.owner), m -> masks.put(lake.owner, m), () -> buildMask(lake));
    }

    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<LakeMask>> masksBuilding =
            new java.util.concurrent.ConcurrentHashMap<>();

    private LakeMask buildMask(DrainageLattice.Lake lake) {
        double water = lake.level - 1.0;
        LongOpenHashSet own = new LongOpenHashSet();
        LongArrayList seeds = new LongArrayList();
        // Idle workers read the lake's cells from its far end, and find nothing left to do once this has been over them.
        var shift = com.jeladastudios.ftsgeology.util.IdleHands.from(lake.members.length, 8, i -> cell(lake.members[i]));
        for (long m : lake.members) {
            Cell c = cell(m);
            int low = -1;
            for (int i = 0; i < c.in.length; i++) {
                if (!c.in[i]) continue;
                own.add(ColumnCache.key(c.gi(i), c.gk(i)));
                if (low < 0 || c.hgt[i] < c.hgt[low]) low = i;
            }
            if (low >= 0 && c.hgt[low] < water) seeds.add(ColumnCache.key(c.gi(low), c.gk(low)));
        }
        shift.close();
        // The relief world's ground is real ground's texture cut by its own valleys, finer than the lattice: a lake's
        // hollow there can be open past the reach (a valley through its rim) or broken in two by a ridge.
        boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        LongOpenHashSet leaks = new LongOpenHashSet();
        Long2FloatOpenHashMap depth = new Long2FloatOpenHashMap();
        Long2FloatOpenHashMap shore = new Long2FloatOpenHashMap();
        Long2IntOpenHashMap outside = new Long2IntOpenHashMap();
        spread(water, seeds, own, relief, depth, shore, outside, leaks);
        // OUTLET_SEATS: where the water ran out past the lake's reach down the valley its river leaves by, the lake
        // stands no higher than the lip it ran over, and the parts of it that were only that valley's slope are dry.
        boolean seated = false;
        if (seats && relief && !leaks.isEmpty() && !depth.isEmpty()) {
            LongArrayList kept = new LongArrayList();
            double low = seat(lake, water, seeds, depth, leaks, kept);
            if (low == low) {
                water = low;
                depth.clear();
                shore.clear();
                outside.clear();
                leaks.clear();
                spread(water, kept, own, relief, depth, shore, outside, leaks);
                seated = !strandsMember(lake, depth);
                if (!seated) {
                    // A river told to run in the lake by the ground at its own level (lies) would end short of the lower water.
                    water = lake.level - 1.0;
                    depth.clear();
                    shore.clear();
                    outside.clear();
                    leaks.clear();
                    spread(water, seeds, own, relief, depth, shore, outside, leaks);
                }
            }
        }
        LongOpenHashSet straits = new LongOpenHashSet();
        LongOpenHashSet dams = new LongOpenHashSet();
        LongOpenHashSet tunnels = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_TUNNELS) ? new LongOpenHashSet() : null;
        List<Cascade> cascades = new ArrayList<>();
        Long2FloatOpenHashMap lift = new Long2FloatOpenHashMap();
        if (relief && !depth.isEmpty()) {
            rounded(lake, water, depth, shore, leaks);
            try (Lows mins = new Lows()) {
                joinParts(lake, water, depth, shore, own, outside, straits, tunnels, cascades, lift, mins);
            }
            damLeaks(lake, leaks, depth, dams);
        }
        if (tunnels == null) tunnels = new LongOpenHashSet();
        if (!depth.isEmpty()) {
            for (Long2FloatOpenHashMap.Entry e : shore.long2FloatEntrySet()) depth.putIfAbsent(e.getLongKey(), e.getFloatValue());
        }
        int gi0 = Integer.MAX_VALUE, gk0 = Integer.MAX_VALUE, gi1 = Integer.MIN_VALUE, gk1 = Integer.MIN_VALUE;
        for (long k : depth.keySet()) {
            int gi = (int) k, gk = (int) (k >>> 32);
            gi0 = Math.min(gi0, gi);
            gk0 = Math.min(gk0, gk);
            gi1 = Math.max(gi1, gi);
            gk1 = Math.max(gk1, gk);
        }
        LakeMask made;
        if (depth.isEmpty()) {
            made = new LakeMask(lake.owner, water, water - LAKE_BED * h, grid, 0, 0, 0, 0, new float[0]);
        } else {
            int wi = gi1 - gi0 + 1, wk = gk1 - gk0 + 1;
            float[] d = new float[wi * wk];
            Arrays.fill(d, Float.NaN);
            for (Long2FloatOpenHashMap.Entry e : depth.long2FloatEntrySet()) {
                long k = e.getLongKey();
                d[((int) k - gi0) + wi * ((int) (k >>> 32) - gk0)] = e.getFloatValue();
            }
            made = new LakeMask(lake.owner, water, water - LAKE_BED * h, grid, gi0, gk0, wi, wk, d);
            if (!lift.isEmpty()) {
                float[] lf = new float[wi * wk];
                for (Long2FloatOpenHashMap.Entry e : lift.long2FloatEntrySet()) {
                    long k = e.getLongKey();
                    int a = (int) k - gi0, b = (int) (k >>> 32) - gk0;
                    if (a >= 0 && b >= 0 && a < wi && b < wk) lf[a + wi * b] = e.getFloatValue();
                }
                made.lift(lf);
            }
            if (!cascades.isEmpty()) {
                // Each cascade drawn by the member whose node is nearest its head, once.
                Long2ObjectOpenHashMap<List<Cascade>> byNode = new Long2ObjectOpenHashMap<>();
                for (Cascade k : cascades) {
                    double[] s = k.path().get(0);
                    long best = lake.members[0];
                    double bd = Double.MAX_VALUE;
                    for (long m : lake.members) {
                        double dd = Math.hypot(lat.x(m) - s[0], lat.z(m) - s[1]);
                        if (dd < bd) {
                            bd = dd;
                            best = m;
                        }
                    }
                    byNode.computeIfAbsent(best, kk -> new ArrayList<>()).add(k);
                }
                made.cascades(byNode);
            }
            if (!straits.isEmpty() || !dams.isEmpty() || !tunnels.isEmpty()) {
                byte[] f = new byte[wi * wk];
                for (long k : straits) f[((int) k - gi0) + wi * ((int) (k >>> 32) - gk0)] = LakeMask.STRAIT;
                for (long k : dams) f[((int) k - gi0) + wi * ((int) (k >>> 32) - gk0)] = LakeMask.DAM;
                for (long k : tunnels) f[((int) k - gi0) + wi * ((int) (k >>> 32) - gk0)] = LakeMask.TUNNEL;
                made.marks(f, dams.size());
                lakeStraits.add(straits.size());
                lakeDams.add(dams.size());
                lakeTunnels.add(tunnels.size());
            }
        }
        made.seated = seated;
        if (joinedLakes && relief && !depth.isEmpty()) settle(lake, made);
        lakeMasks.increment();
        return made;
    }

    /**
     * Whether a point beside a lake is dry only on the ground the drainage was worked out on, and stands under the water on
     * the ground as it is built: a bay worn into the edge of a filled plain (FILL_EDGES). The lake's own cells were told on
     * the first of the two, so such a bay lies outside them, and going into it is no step away from the lake.
     */
    private boolean worn(int gi, int gk, double water) {
        return bays && height(gi, gk) < water
                && com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.straightAt(gi * grid, gk * grid) >= water;
    }

    /**
     * A lake's water spread from its seeds over the grid at one level: how deep it stands over every point it reaches,
     * the shore beside those, how many steps outside the lake's own cells each point lies, and the points past the
     * reach where the ground still lies under the water.
     */
    private void spread(double water, LongArrayList seeds, LongOpenHashSet own, boolean relief, Long2FloatOpenHashMap depth,
                        Long2FloatOpenHashMap shore, Long2IntOpenHashMap outside, LongOpenHashSet leaks) {
        LongArrayList queue = new LongArrayList();
        // How many steps from the lake's own cells a point in a bay lies: a square further off does not ask for the lake.
        Long2IntOpenHashMap bay = new Long2IntOpenHashMap();
        int bayMost = (int) (BAY_REACH / grid);
        for (int i = 0; i < seeds.size(); i++) {
            long k = seeds.getLong(i);
            if (depth.containsKey(k)) continue;
            int gi = (int) k, gk = (int) (k >>> 32);
            depth.put(k, (float) (water - height(gi, gk)));
            outside.put(k, 0);
            queue.add(k);
        }
        for (int q = 0; q < queue.size(); q++) {
            long k = queue.getLong(q);
            int gi = (int) k, gk = (int) (k >>> 32), steps = outside.get(k);
            for (int di = -1; di <= 1; di++) {
                for (int dk = -1; dk <= 1; dk++) {
                    if (di == 0 && dk == 0) continue;
                    long nk = ColumnCache.key(gi + di, gk + dk);
                    if (depth.containsKey(nk)) continue;
                    int st = own.contains(nk) ? 0 : worn(gi + di, gk + dk, water) ? steps : steps + 1;
                    int off = bays && !own.contains(nk) ? bay.get(k) + 1 : 0;
                    if (off > bayMost) st = LAKE_REACH + 1;
                    // The shore is kept too, as how far the ground stands over the water, so the edge of the water is
                    // read off the ground between a wet point and a dry one instead of stopping short at the wet one.
                    if (st > LAKE_REACH) {
                        shore.putIfAbsent(nk, -1.0f);
                        // Ground still under the water past the reach: the water stood there as a wall over it.
                        if (relief && height(gi + di, gk + dk) < water - 0.5) leaks.add(nk);
                        continue;
                    }
                    double gh = height(gi + di, gk + dk);
                    if (gh >= water) {
                        shore.putIfAbsent(nk, (float) (water - gh));
                        continue;
                    }
                    depth.put(nk, (float) (water - gh));
                    outside.put(nk, st);
                    if (off > 0) bay.put(nk, off);
                    queue.add(nk);
                }
            }
        }
    }

    /**
     * OUTLET_SEATS. How far under the lip its river leaves over a seated lake's water stands, blocks: the lip is its
     * shore, and the river's channel is what is cut through it.
     */
    static final double SEAT_UNDER = 0.25;
    /** How deep a hollow has to hold its water under the lip it would run out over for that lip to be a lake's, blocks. */
    static final double SEAT_DEPTH = 2.0;
    /** The least share of the points its water covered that a lake has to keep to be seated: under it, it is left as it was laid. */
    static final double SEAT_KEEP = 0.35;

    /**
     * OUTLET_SEATS: the level a lake is seated at, or NaN to leave it as it is. The lake's water at {@code water}
     * reached points past its reach where its river leaves ({@code leaks} beside an outlet's line): from every point the
     * lowest way to one of those is found, and the highest ground on it is that point's lip ({@link #sills}). The lip
     * of each seed that holds {@link #SEAT_DEPTH} of water under it is a level the lake may stand at; the one that
     * keeps the most of the lake is taken ({@link #bestLip}), and the seeds that cannot run out under it are handed
     * back in {@code kept}. At that level, {@link #SEAT_UNDER} under the lip, no water spread from them reaches the way
     * out; a hollow further down the valley, with a lower lip of its own, is left dry.
     */
    private double seat(DrainageLattice.Lake lake, double water, LongArrayList seeds, Long2FloatOpenHashMap depth,
                        LongOpenHashSet leaks, LongArrayList kept) {
        it.unimi.dsi.fastutil.doubles.DoubleArrayList out = outletLines(lake);
        LongOpenHashSet outs = new LongOpenHashSet();
        for (long k : leaks) {
            if (!depth.containsKey(k) && byOutlet(k, out)) outs.add(k);
        }
        if (outs.isEmpty()) return Double.NaN;
        Long2FloatOpenHashMap lipOf = sills(depth, water, outs);
        float[] lips = new float[seeds.size()];
        int n = 0;
        for (int i = 0; i < seeds.size(); i++) {
            long k = seeds.getLong(i);
            if (!depth.containsKey(k)) continue;
            float lip = lipOf.get(k);
            // A seed with no way out over the water's own points is a part of the lake that stands apart, behind
            // ground the water does not stand over: its lip is that ground, read as infinity, and where it is the
            // lip that keeps the most water the lake is that part, at the level it was laid at, and the water on
            // the river's side of the ground is the valley's and left dry. (Lowered to a lip inside that valley
            // instead, four big lakes of the test world came down two blocks for a pocket a tenth their size or less.)
            // One whose ground lies just under its lip is the valley's slope and no hollow.
            if (lip != Float.POSITIVE_INFINITY && lip - (water - depth.get(k)) < SEAT_DEPTH) continue;
            lips[n++] = lip;
        }
        int[] keeps = new int[1];
        float lip = n == 0 ? Float.NaN : bestLip(depth, water, lipOf, Arrays.copyOf(lips, n), keeps);
        if (n == 0 || keeps[0] < SEAT_KEEP * depth.size()) {
            (n == 0 ? lakeSeatNone : lakeSeatLost).increment();
            return Double.NaN;
        }
        double low = Math.min(water, lip - SEAT_UNDER);
        for (int i = 0; i < seeds.size(); i++) {
            long k = seeds.getLong(i);
            if (depth.containsKey(k) && lipOf.get(k) >= lip && water - depth.get(k) < low) kept.add(k);
        }
        if (kept.isEmpty()) {
            lakeSeatNone.increment();
            return Double.NaN;
        }
        lakeSeats.increment();
        lakeSeatDrop.add(Math.round((water - low) * 10.0));
        return low;
    }

    /**
     * OUTLET_SEATS: of the lips a lake might stand at, the one under which it keeps the most of its water: the points
     * that cannot run out under that lip and whose ground lies under the water it would hold, {@link #SEAT_UNDER}
     * under the lip and no higher than {@code water}. Of two that keep as much, the higher. {@code keeps} is given the
     * count of those points.
     */
    static float bestLip(Long2FloatOpenHashMap depth, double water, Long2FloatOpenHashMap lipOf, float[] lips, int[] keeps) {
        float[] sorted = lips.clone();
        Arrays.sort(sorted);
        float best = Float.NaN;
        int most = -1;
        for (int c = 0; c < sorted.length; c++) {
            if (c > 0 && sorted[c] == sorted[c - 1]) continue;
            float lip = sorted[c];
            double level = Math.min(water, lip - SEAT_UNDER);
            int count = 0;
            for (Long2FloatOpenHashMap.Entry e : depth.long2FloatEntrySet()) {
                if (lipOf.get(e.getLongKey()) >= lip && water - e.getFloatValue() < level) count++;
            }
            if (count >= most) {
                most = count;
                best = lip;
            }
        }
        keeps[0] = Math.max(most, 0);
        return best;
    }

    /**
     * OUTLET_SEATS: for every point a lake's water covers, the highest ground on the lowest way from it over the
     * water's points to one beside {@code outs}: the level the water has to stand over to run out from there. A point
     * with no such way is left out, and reads as infinity.
     *
     * @param depth how deep the water at {@code water} stands over each point it covers
     */
    static Long2FloatOpenHashMap sills(Long2FloatOpenHashMap depth, double water, LongOpenHashSet outs) {
        Long2FloatOpenHashMap lip = new Long2FloatOpenHashMap();
        lip.defaultReturnValue(Float.POSITIVE_INFINITY);
        java.util.PriorityQueue<long[]> open = new java.util.PriorityQueue<>((a, b) -> {
            int c = Float.compare(Float.intBitsToFloat((int) a[0]), Float.intBitsToFloat((int) b[0]));
            return c != 0 ? c : Long.compare(a[1], b[1]);
        });
        for (Long2FloatOpenHashMap.Entry e : depth.long2FloatEntrySet()) {
            long k = e.getLongKey();
            int gi = (int) k, gk = (int) (k >>> 32);
            boolean beside = false;
            for (int di = -1; di <= 1 && !beside; di++) {
                for (int dk = -1; dk <= 1 && !beside; dk++) {
                    beside = (di != 0 || dk != 0) && outs.contains(ColumnCache.key(gi + di, gk + dk));
                }
            }
            if (!beside) continue;
            float g = (float) (water - e.getFloatValue());
            lip.put(k, g);
            open.add(new long[]{Float.floatToIntBits(g), k});
        }
        while (!open.isEmpty()) {
            long[] top = open.poll();
            float c = Float.intBitsToFloat((int) top[0]);
            long k = top[1];
            if (c > lip.get(k)) continue;
            int gi = (int) k, gk = (int) (k >>> 32);
            for (int di = -1; di <= 1; di++) {
                for (int dk = -1; dk <= 1; dk++) {
                    if (di == 0 && dk == 0) continue;
                    long nk = ColumnCache.key(gi + di, gk + dk);
                    if (!depth.containsKey(nk)) continue;
                    float over = Math.max(c, (float) (water - depth.get(nk)));
                    if (over >= lip.get(nk)) continue;
                    lip.put(nk, over);
                    open.add(new long[]{Float.floatToIntBits(over), nk});
                }
            }
        }
        return lip;
    }

    /** OUTLET_SEATS: lakes brought down to their lip; lakes left for want of a hollow of their own, or because little of them would be left. */
    final LongAdder lakeSeats = new LongAdder(), lakeSeatNone = new LongAdder(), lakeSeatLost = new LongAdder(),
            lakeSeatDrop = new LongAdder();

    /**
     * How far over the water a ridge between two parts of one lake may stand and still be cut through, in blocks: a low
     * neck only. Fifteen blocks were allowed, and the narrows ran through hills between straight walls, plainly cut;
     * two parts with a hill between are left two lakes.
     */
    private static final double STRAIT_MAX = 2.0;
    /** How deep the water stands in a cut joining two parts of a lake, in blocks. */
    private static final double STRAIT_DEPTH = 1.5;
    /** The most grid points a search for the way between two parts of a lake looks at. */
    private static final int STRAIT_POPS = 6000;
    /**
     * The longest cut through dry ground a narrows between a lake's parts may be, in blocks (SHORT_STRAITS); a longer
     * one, laid four ways along the grid, read as a canal.
     */
    private static final double STRAIT_LONG = 24.0;

    /**
     * Joins the parts of one lake that a ridge finer than the lattice parts (relief world). The lattice floods its nodes
     * to one level; the ground between them can stand over it, and the lake was drawn as two waters at one level with
     * dry ground between -- a river that ran into the lake ended in a pond short of it. Each part is joined to the
     * deepest over the lowest way between them, cut a little under the water (a narrows), if that way stands no higher
     * over the water than a ridge a river could have cut through.
     */
    private void joinParts(DrainageLattice.Lake lake, double water, Long2FloatOpenHashMap depth, Long2FloatOpenHashMap shore,
                           LongOpenHashSet own, Long2IntOpenHashMap outside, LongOpenHashSet straits, LongOpenHashSet tunnels,
                           List<Cascade> cascades, Long2FloatOpenHashMap lift, Lows mins) {
        boolean cascading = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_CASCADES);
        long[] keys = depth.keySet().toLongArray();
        Arrays.sort(keys);
        Long2IntOpenHashMap part = new Long2IntOpenHashMap();
        part.defaultReturnValue(-1);
        int parts = 0, main = -1;
        double deepest = Double.NEGATIVE_INFINITY;
        LongArrayList q = new LongArrayList();
        for (long k0 : keys) {
            if (part.get(k0) >= 0) continue;
            int id = parts++;
            q.clear();
            q.add(k0);
            part.put(k0, id);
            for (int i = 0; i < q.size(); i++) {
                long k = q.getLong(i);
                if (depth.get(k) > deepest) {
                    deepest = depth.get(k);
                    main = id;
                }
                int gi = (int) k, gk = (int) (k >>> 32);
                for (int di = -1; di <= 1; di++) {
                    for (int dk = -1; dk <= 1; dk++) {
                        long nk = ColumnCache.key(gi + di, gk + dk);
                        if (depth.containsKey(nk) && part.get(nk) < 0) {
                            part.put(nk, id);
                            q.add(nk);
                        }
                    }
                }
            }
        }
        if (parts < 2) return;
        // The points of each part, in the keys' order: a part only ever joins the main one, in its own turn. A big lake in
        // hundreds of parts went through all its tens of thousands of points for each of them.
        LongArrayList[] ofPart = new LongArrayList[parts];
        for (int i = 0; i < parts; i++) ofPart[i] = new LongArrayList();
        for (long k : keys) ofPart[part.get(k)].add(k);
        long[][] inflows = null;
        for (int c = 0; c < parts; c++) {
            if (c == main) continue;
            boolean joined = false;
            // First a narrows over a low neck; failing that, the part at its own level with a cascade over the ridge
            // (LAKE_CASCADES), or before that a tunnel under it (LAKE_TUNNELS).
            int passes = tunnels != null || cascading ? 2 : 1;
            double furthest = passes == 1 ? STRAIT_MAX : TUNNEL_MAX;
            // The lowest way out of this part to the main one: each step costs the highest ground on the way so far. Looked for
            // once: a way over a low neck is found before anything over it is looked at, and over the same points, so a
            // search for the neck alone would find it too or end at the same place.
            Long2FloatOpenHashMap best = new Long2FloatOpenHashMap();
            best.defaultReturnValue(Float.MAX_VALUE);
            it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap from = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
            DrainageLattice.Heap open = new DrainageLattice.Heap();
            // Every cost a float, as the map holds them: a cost held rounded up read as higher than the same cost
            // found again, and two points of one cost took each other for parent, a ring the way back ran round
            // for ever.
            float w = (float) water;
            for (int i = 0; i < ofPart[c].size(); i++) {
                long k = ofPart[c].getLong(i);
                best.put(k, w);
                open.push(w, k);
                if (cascading) mins.ahead((int) k, (int) (k >>> 32), part, own, shore);
            }
            long reached = Long.MIN_VALUE;
            double over = 0;
            boolean neck = false;
            int pops = 0;
            while (!open.isEmpty() && pops++ < STRAIT_POPS) {
                double level = open.topLevel();
                long k = open.pop();
                if (level > best.get(k)) continue;
                if (part.get(k) == main) {
                    reached = k;
                    over = level - water;
                    neck = (float) level - w <= STRAIT_MAX;
                    break;
                }
                int gi = (int) k, gk = (int) (k >>> 32);
                // Four ways only: a narrows laid corner to corner came out a string of ponds, the water between two of
                // its points read off two dry corners.
                for (int s = 0; s < 4; s++) {
                    int di = s == 0 ? 1 : s == 1 ? -1 : 0, dk = s == 2 ? 1 : s == 3 ? -1 : 0;
                    {
                        long nk = ColumnCache.key(gi + di, gk + dk);
                        if (!own.contains(nk) && !depth.containsKey(nk) && !shore.containsKey(nk)) continue;
                        int np = part.get(nk);
                        if (np >= 0 && np != main && np != c) continue;
                        float lv = (float) Math.max(level, np >= 0 ? w : cascading ? lowest(gi + di, gk + dk, mins) : height(gi + di, gk + dk));
                        if (lv - w > furthest) continue;
                        if (lv < best.get(nk)) {
                            best.put(nk, lv);
                            from.put(nk, k);
                            open.push(lv, nk);
                            if (cascading) mins.ahead(gi + di, gk + dk, part, own, shore);
                        }
                    }
                }
            }
            for (int pass = 0; pass < passes && !joined; pass++) {
            if (reached == Long.MIN_VALUE || pass == 0 && !neck || over > (pass == 0 ? STRAIT_MAX : TUNNEL_MAX)) continue;
            if (pass == 0 && shortStraits) {
                // How long a cut through dry ground the narrows would be; a long one leaves the part apart.
                int cut = 0, guard = 0;
                for (long k = reached; from.containsKey(k) && guard++ < STRAIT_POPS; k = from.get(k)) {
                    if (part.get(k) >= 0) continue;
                    double low = cascading ? lowest((int) k, (int) (k >>> 32), mins) : Double.MAX_VALUE;
                    if (low >= water) cut++;
                }
                if (cut * (double) grid > STRAIT_LONG) {
                    lakeApart.increment();
                    joined = true;
                    continue;
                }
            }
            if (pass == 0) {
                int guard = 0;
                for (long k = reached; from.containsKey(k) && guard++ < STRAIT_POPS; k = from.get(k)) {
                    if (part.get(k) >= 0) continue;
                    shore.remove(k);
                    part.put(k, main);
                    // Ground the grid's one sample read over the water but that lies under it somewhere in its cell
                    // is open water already: no cut.
                    double low = cascading ? lowest((int) k, (int) (k >>> 32), mins) : Double.MAX_VALUE;
                    if (low < water) {
                        depth.put(k, (float) (water - low));
                        continue;
                    }
                    depth.put(k, (float) STRAIT_DEPTH);
                    straits.add(k);
                }
                for (int i = 0; i < ofPart[c].size(); i++) part.put(ofPart[c].getLong(i), main);
            } else if (cascading) {
                if (inflows == null) inflows = inflows(lake);
                if (!cascade(lake, c, main, water, over, reached, from, best, part, keys, depth, shore, own, outside, cascades, lift, mins,
                        inflows)) continue;
            } else {
                // The way under the ridge, at the lake's level: the ground over it stays, the parts stay two waters.
                int guard = 0;
                for (long k = reached; from.containsKey(k) && guard++ < STRAIT_POPS; k = from.get(k)) {
                    if (part.get(k) >= 0) continue;
                    tunnels.add(k);
                }
            }
            joined = true;
            }
        }
        if (!cascades.isEmpty() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.WHOLE_WATERS)) {
            endAtRaised(cascades, water, part, lift, mins);
        }
    }

    /**
     * The rivers that come into each of a lake's nodes, in the order of its members, asked for once per lake. Each part
     * raised over a ridge asked them again of every node nearer it than the main part, and a big lake broken into many
     * parts held a chunk for a minute (round 182).
     */
    private long[][] inflows(DrainageLattice.Lake lake) {
        long[][] out = new long[lake.members.length][];
        for (int i = 0; i < out.length; i++) out[i] = riverDonors(lake.members[i], lake);
        return out;
    }

    /**
     * A cascade from a raised part of a lake over the ridge to its main part: its way, the part's water, whether it runs
     * underground, the water it ends at, and which part it comes from.
     */
    record Cascade(List<double[]> path, double top, boolean sunk, double end, int part) {}

    /**
     * Ends the cascades at the first raised part they come to (WHOLE_WATERS). Each part's way was looked for to the main
     * part past all the others, while those still lay at the lake's own level; one raised afterwards came to stand over
     * the way that ran along its shore, and the stream, or the cave it runs in through soluble rock, lay open two blocks
     * under the water beside it for the whole length of that shore. A part that stands no higher than the cascade's head
     * takes the cascade in at its own level, and spills over on to the main part by its own; past one that stands higher
     * there is no way, and the lower part keeps its water with no way out.
     */
    private void endAtRaised(List<Cascade> cascades, double water, Long2IntOpenHashMap part, Long2FloatOpenHashMap lift, Lows mins) {
        // The part each part's water now runs into, where that is not the main one.
        Long2IntOpenHashMap into = new Long2IntOpenHashMap();
        into.defaultReturnValue(-1);
        for (int n = cascades.size() - 1; n >= 0; n--) {
            Cascade k = cascades.get(n);
            for (int j = 0; j < k.path().size(); j++) {
                double[] at = k.path().get(j);
                long met = raisedBeside((int) Math.round(at[0] / grid), (int) Math.round(at[1] / grid), k.part(), part, lift);
                if (met == Long.MIN_VALUE) continue;
                int other = part.get(met);
                // Two parts at one level each on the other's way: the second keeps its own way out.
                int on = other;
                while (on != k.part() && on >= 0) on = into.get(on);
                if (on == k.part()) continue;
                double level = water + lift.get(met);
                if (level > k.top() + 1e-3) {
                    cascades.remove(n);
                    break;
                }
                List<double[]> path = new ArrayList<>(k.path().subList(0, j + 1));
                double saddle = Double.NEGATIVE_INFINITY;
                boolean sunk = false;
                for (double[] p : path) {
                    int gi = (int) Math.round(p[0] / grid), gk = (int) Math.round(p[1] / grid);
                    double gh = part.get(ColumnCache.key(gi, gk)) >= 0 ? water : lowest(gi, gk, mins);
                    if (gh <= saddle) continue;
                    saddle = gh;
                    sunk = Karst.soluble(gi * grid, gk * grid, gh);
                }
                double[] shore = {(int) met * (double) grid, (int) (met >>> 32) * (double) grid};
                // A cave comes out on the shore, as the main part's do; a way of one point alone is no way.
                if (!sunk || path.size() < 2) path.add(shore);
                into.put(k.part(), other);
                cascades.set(n, new Cascade(path, k.top(), sunk, level, k.part()));
                break;
            }
        }
    }

    /** The grid point at a place, or beside it, of a part raised over the lake's level other than {@code own}; MIN_VALUE for none. */
    static long raisedBeside(int gi, int gk, int own, Long2IntOpenHashMap part, Long2FloatOpenHashMap lift) {
        for (int s = 0; s < 9; s++) {
            // The place itself first, then the four beside it, then the corners.
            int di = BESIDE[s][0], dk = BESIDE[s][1];
            long nk = ColumnCache.key(gi + di, gk + dk);
            int p = part.get(nk);
            if (p >= 0 && p != own && lift.get(nk) > 0) return nk;
        }
        return Long.MIN_VALUE;
    }

    private static final int[][] BESIDE = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /**
     * The lowest ground in the cell round a grid point, read at block resolution (LAKE_CASCADES). The ways between
     * two parts of a lake were found over the grid's one sample at each point: a ridge stood where the sample hit a
     * bump on ground that lay under the water round it, so a part was raised over a ridge that was not there, and its
     * water stood as a wall six blocks high against the main part's. Cached over one lake's joining.
     */
    private float lowest(int gi, int gk, Lows mins) {
        // Mixed one to one: a key's own hash is the same for every point along a diagonal.
        long key = ColumnCache.key(gi, gk) * 0x9E3779B97F4A7C15L;
        Float known = mins.known.get(key);
        if (known != null) return known;
        float f = lowestOf(gi, gk);
        mins.known.put(key, f);
        return f;
    }

    /**
     * What {@link #lowest} has read for one lake's joining, and what idle workers read ahead of it: a big lake in many
     * parts asks for tens of thousands of points, one after another, while a new country's first chunk waits for it.
     * The points are given out in squares of {@link #WIDE} by {@link #WIDE} round the front of the search. Every value is
     * the ground's own, so it is the same whoever reads it.
     */
    private final class Lows implements com.jeladastudios.ftsgeology.util.IdleHands.Shared, AutoCloseable {
        /** Points along a square's side, the most idle workers at it, and how many squares have to wait for one more of them. */
        private static final int WIDE = 4, HANDS = 10, WORTH = 2;
        final java.util.concurrent.ConcurrentHashMap<Long, Float> known = new java.util.concurrent.ConcurrentHashMap<>();
        private final LongOpenHashSet asked = new LongOpenHashSet();
        private final java.util.concurrent.ConcurrentLinkedDeque<long[]> wanted = new java.util.concurrent.ConcurrentLinkedDeque<>();
        private final java.util.concurrent.atomic.AtomicInteger waiting = new java.util.concurrent.atomic.AtomicInteger(),
                hands = new java.util.concurrent.atomic.AtomicInteger();

        private Lows() {
            com.jeladastudios.ftsgeology.util.IdleHands.share(this);
        }

        /**
         * The search has reached a point: leaves the squares round it to the helpers, each square once, and of a square
         * only the points the search can ever ask for. Called by the lake's own thread alone.
         */
        void ahead(int gi, int gk, Long2IntOpenHashMap part, LongOpenHashSet own, Long2FloatOpenHashMap shore) {
            int ti = Math.floorDiv(gi, WIDE), tk = Math.floorDiv(gk, WIDE);
            for (int t = 0; t < 9; t++) {
                // The point's own square first.
                int i = ti + (t + 1) % 3 - 1, k = tk + (t / 3 + 1) % 3 - 1;
                if (!asked.add(ColumnCache.key(i, k))) continue;
                long[] points = new long[WIDE * WIDE];
                int n = 0;
                for (int j = 0; j < WIDE * WIDE; j++) {
                    long p = ColumnCache.key(i * WIDE + j % WIDE, k * WIDE + j / WIDE);
                    if (part.get(p) < 0 && (own.contains(p) || shore.containsKey(p))) points[n++] = p;
                }
                if (n == 0) continue;
                wanted.add(java.util.Arrays.copyOf(points, n));
                if (waiting.incrementAndGet() < WORTH * (hands.get() + 1) || hands.get() >= HANDS) continue;
                hands.incrementAndGet();
                if (com.jeladastudios.ftsgeology.util.IdleHands.call(1, this::helper) == 0) hands.decrementAndGet();
            }
        }

        private void helper() {
            try {
                help();
            } finally {
                hands.decrementAndGet();
            }
        }

        @Override
        public int depth() {
            return com.jeladastudios.ftsgeology.util.IdleHands.GROUND;
        }

        @Override
        public boolean open() {
            return !wanted.isEmpty();
        }

        /** Also taken by those that wait for the lake's water: where a country is new, that is every worker there is. */
        @Override
        public void help() {
            for (long[] some; (some = wanted.pollLast()) != null; ) {
                waiting.decrementAndGet();
                for (long p : some) lowest((int) p, (int) (p >>> 32), this);
            }
        }

        /** The joining is done: whoever still helps goes after the square in hand. */
        @Override
        public void close() {
            com.jeladastudios.ftsgeology.util.IdleHands.done(this);
            wanted.clear();
        }
    }

    private float lowestOf(int gi, int gk) {
        int half = grid / 2, step = Math.max(1, grid / 5);
        double low = Double.MAX_VALUE;
        for (int dx = -half; dx < grid - half; dx += step) {
            for (int dz = -half; dz < grid - half; dz += step) {
                low = Math.min(low, read(gi * (double) grid + dx, gk * (double) grid + dz));
            }
        }
        return (float) low;
    }

    /**
     * Whether a place, in blocks, lies nearer the points of part {@code c} than those of the other part in
     * {@code sides} (points by their grid cell, {@code box} the cells' least and greatest i and k): read ring by ring
     * of cells out from the place's own, until no ring further out could hold a point nearer than the nearest found.
     * The same answer as measuring to every point, which in a lake of tens of thousands of them, asked for every node
     * of the lake, held a chunk's generation for minutes.
     */
    static boolean nearerTo(Long2IntOpenHashMap sides, int c, double x, double z, int grid, int[] box) {
        if (sides.isEmpty()) return false;
        int ci = (int) Math.round(x / grid), ck = (int) Math.round(z / grid);
        int reach = Math.max(Math.max(Math.abs(ci - box[0]), Math.abs(ci - box[1])),
                Math.max(Math.abs(ck - box[2]), Math.abs(ck - box[3])));
        double toC = Double.MAX_VALUE, toOther = Double.MAX_VALUE;
        for (int r = 0; r <= reach; r++) {
            // Every point on this ring and past it is at least this far from the place.
            if (grid * (r - 0.5) > Math.min(toC, toOther)) break;
            for (int gi = ci - r; gi <= ci + r; gi++) {
                if (gi < box[0] || gi > box[1]) continue;
                boolean edge = gi == ci - r || gi == ci + r;
                for (int gk = ck - r; gk <= ck + r; gk += edge || r == 0 ? 1 : 2 * r) {
                    if (gk < box[2] || gk > box[3]) continue;
                    int pk = sides.get(ColumnCache.key(gi, gk));
                    if (pk < 0) continue;
                    double dd = Math.hypot(gi * (double) grid - x, gk * (double) grid - z);
                    if (pk == c) toC = Math.min(toC, dd);
                    else toOther = Math.min(toOther, dd);
                }
            }
        }
        return toC < toOther;
    }

    /**
     * The upper of two parts of a lake a ridge keeps apart given its own level (LAKE_CASCADES): the ridge's lowest
     * point, which it fills to and spills over, down a cascade cut through the ridge to the main part; in soluble
     * rock through a swallow hole and a cave to a spring on the main part's shore instead. A tunnel at the lake's level
     * joined the two before, and read as a cut made with a tool. The part's water is raised over every point it reaches
     * under the new level on its own side of the ridge; where it would reach past the lake's cells and their margin
     * over ground still under it, it is left as it was. False where it is left.
     */
    private boolean cascade(DrainageLattice.Lake lake, int c, int main, double water, double over, long reached,
                            it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap from, Long2FloatOpenHashMap best,
                            Long2IntOpenHashMap part, long[] keys, Long2FloatOpenHashMap depth, Long2FloatOpenHashMap shore,
                            LongOpenHashSet own, Long2IntOpenHashMap outside, List<Cascade> cascades, Long2FloatOpenHashMap lift,
                            Lows mins, long[][] inflows) {
        // No higher than the rivers that come into the part: their levels were set from the lake's, and a river
        // brought in at its own level under a part raised over it ended six blocks under the part's water, the
        // wall at a lake's entry again. A part a river comes into is raised to just under the river's level, and
        // where that leaves no fall worth a cascade it is left as it was.
        double cap = Double.MAX_VALUE;
        // The two parts' points by cell, and the box round them, for asking which part each of the lake's nodes lies
        // nearer (see nearerTo).
        Long2IntOpenHashMap sides = new Long2IntOpenHashMap();
        sides.defaultReturnValue(-1);
        int[] box = {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
        for (long k : keys) {
            int pk = part.get(k);
            if (pk != c && pk != main) continue;
            sides.put(k, pk);
            int gi = (int) k, gk = (int) (k >>> 32);
            box[0] = Math.min(box[0], gi);
            box[1] = Math.max(box[1], gi);
            box[2] = Math.min(box[2], gk);
            box[3] = Math.max(box[3], gk);
        }
        for (int i = 0; i < lake.members.length; i++) {
            if (inflows[i].length == 0) continue;
            long m = lake.members[i];
            if (!nearerTo(sides, c, lat.x(m), lat.z(m), grid, box)) continue;
            for (long d : inflows[i]) {
                // The river's water where it crosses in can stand no higher than a block under the lowest ground round
                // the crossing, whatever its node's level: held higher than its banks, it came in a block under the part.
                double[] hp = handoff(d, m);
                double bank = lowest((int) Math.round(hp[0] / grid), (int) Math.round(hp[1] / grid), mins) - 1.0;
                cap = Math.min(cap, Math.min(level(d) - ENTRY_DROP, bank - ENTRY_DROP));
            }
        }
        over = Math.min(over, cap - water);
        if (rims && over >= 1.0) over = Math.min(over, rim(best, part, water + over, (i, k) -> lowest(i, k, mins)) - RIM_UNDER - water);
        double level = water + over;
        if (over < 1.0) return false;
        // The part's water raised: every point under the new level reached from the part on its own side of the ridge
        // (a way to it that never climbs to the ridge's lowest point).
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayList q = new LongArrayList(), grown = new LongArrayList();
        for (long k : keys) {
            if (part.get(k) != c) continue;
            q.add(k);
            seen.add(k);
        }
        for (int i = 0; i < q.size(); i++) {
            long k = q.getLong(i);
            int gi = (int) k, gk = (int) (k >>> 32), steps = outside.get(k);
            for (int di = -1; di <= 1; di++) {
                for (int dk = -1; dk <= 1; dk++) {
                    if (di == 0 && dk == 0) continue;
                    long nk = ColumnCache.key(gi + di, gk + dk);
                    if (seen.contains(nk)) continue;
                    int np = part.get(nk);
                    if (np >= 0 && np != c) continue;
                    if (!best.containsKey(nk) || best.get(nk) >= level - 1e-3) continue;
                    double gh = height(gi + di, gk + dk);
                    if (gh >= level) continue;
                    int st = own.contains(nk) ? 0 : worn(gi + di, gk + dk, level) ? steps : steps + 1;
                    if (st > LAKE_REACH) return false;
                    seen.add(nk);
                    q.add(nk);
                    if (np < 0) {
                        grown.add(nk);
                        outside.put(nk, st);
                    }
                }
            }
        }
        // No lower part right beside the raised one (LAKE_WALLS): the river's bed ran on through the ridge into the
        // part, its points the main part's, and the raised water stood four blocks over it on both sides of it.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_WALLS)) {
            for (int i = 0; i < q.size(); i++) {
                long k = q.getLong(i);
                int gi = (int) k, gk = (int) (k >>> 32);
                for (int di = -1; di <= 1; di++) {
                    for (int dk = -1; dk <= 1; dk++) {
                        long nk = ColumnCache.key(gi + di, gk + dk);
                        if (seen.contains(nk)) continue;
                        int np = part.get(nk);
                        if (np < 0 || np == c) continue;
                        if (level - (water + lift.get(nk)) >= 1.0) return false;
                    }
                }
            }
        }
        float up = (float) (level - water);
        for (long k : keys) {
            if (part.get(k) != c) continue;
            depth.put(k, depth.get(k) + up);
            lift.put(k, up);
        }
        for (int i = 0; i < grown.size(); i++) {
            long k = grown.getLong(i);
            depth.put(k, (float) (level - height((int) k, (int) (k >>> 32))));
            shore.remove(k);
            lift.put(k, up);
            part.put(k, c);
        }
        // The shore round the raised part, as how far the ground stands over its water. Only on the part's own side
        // of the ridge: a point over the ridge under the raised level, read as under water, would have hung the
        // raised water over the main part's shore.
        for (int i = 0; i < q.size(); i++) {
            long k = q.getLong(i);
            int gi = (int) k, gk = (int) (k >>> 32);
            for (int di = -1; di <= 1; di++) {
                for (int dk = -1; dk <= 1; dk++) {
                    long nk = ColumnCache.key(gi + di, gk + dk);
                    if (seen.contains(nk) || depth.containsKey(nk)) continue;
                    float v = (float) (level - height(gi + di, gk + dk));
                    if (v > 0 && !(best.containsKey(nk) && best.get(nk) < level - 1e-3)) continue;
                    shore.put(nk, v);
                    lift.put(nk, up);
                }
            }
        }
        // The cascade's way: from the raised part's edge over the ridge's lowest point down to the main part.
        LongArrayList chain = new LongArrayList();
        for (long k = reached; ; k = from.get(k)) {
            chain.add(k);
            if (part.get(k) == c || !from.containsKey(k)) break;
            if (chain.size() > STRAIT_POPS) return false;
        }
        if (chain.size() < 2) return false;
        List<double[]> path = new ArrayList<>();
        double saddle = Double.NEGATIVE_INFINITY;
        int saddleX = 0, saddleZ = 0;
        for (int i = chain.size() - 1; i >= 0; i--) {
            long k = chain.getLong(i);
            int gi = (int) k, gk = (int) (k >>> 32);
            path.add(new double[] {gi * (double) grid, gk * (double) grid});
            double gh = part.get(k) >= 0 ? water : lowest(gi, gk, mins);
            if (gh > saddle) {
                saddle = gh;
                saddleX = gi * grid;
                saddleZ = gk * grid;
            }
        }
        boolean sunk = Karst.soluble(saddleX, saddleZ, saddle);
        // The cave comes out on the main part's shore, not under its water: its spring ran into the lake's floor and
        // on into any cave the carvers had cut there.
        if (sunk && path.size() > 2) path.remove(path.size() - 1);
        cascades.add(new Cascade(path, level, sunk, water, c));
        return true;
    }

    /** The lowest ground in the cell round a grid point. */
    interface LowGround {
        float at(int gi, int gk);
    }

    /** How far under the lowest place in its rim a raised part of a lake stands, blocks (HELD_SHORES). */
    private static final double RIM_UNDER = 0.5;

    /**
     * The lowest place in the rim of a part of a lake that is to be raised to {@code level}, or more than that where the rim
     * holds it all round (HELD_SHORES). The way out of the part was looked for over the lake's own points and their shore
     * only, so the lowest point of the ridge towards the rest of the lake was taken for the lowest of its whole rim; where
     * the land on another side lay lower, the water was raised over it and stood there behind a wall a block thick. Here
     * every point the search did not look at, beside one it reached under the level, is a way out too: over the highest
     * ground on the way to it, or over its own.
     */
    static double rim(Long2FloatOpenHashMap best, Long2IntOpenHashMap part, double level, LowGround lowest) {
        double low = Double.MAX_VALUE;
        for (Long2FloatOpenHashMap.Entry e : best.long2FloatEntrySet()) {
            float way = e.getFloatValue();
            if (way >= Math.min(level, low)) continue;
            int gi = (int) e.getLongKey(), gk = (int) (e.getLongKey() >>> 32);
            for (int s = 0; s < 4; s++) {
                int ni = gi + (s == 0 ? 1 : s == 1 ? -1 : 0), nk = gk + (s == 2 ? 1 : s == 3 ? -1 : 0);
                long n = ColumnCache.key(ni, nk);
                if (best.containsKey(n) || part.get(n) >= 0) continue;
                low = Math.min(low, Math.max(way, lowest.at(ni, nk)));
            }
        }
        return low;
    }

    /**
     * How high over the water a ridge between two parts of one lake may stand for the parts to be joined under it, in
     * blocks: a tunnel at the lake's level through the ridge, its mouths open on both waters (LAKE_TUNNELS). Two
     * parts a ridge too high for a narrows kept apart were two ponds at one level with a river running into the upper
     * one and nothing running out of it; a lake does drain through its floor into the next, as Prespa drains into
     * Ohrid through the limestone between them.
     */
    private static final double TUNNEL_MAX = 14.0;

    /**
     * How far round a point the dammed side of a lake beside a volcano is evened out, grid steps, how far it is asked for,
     * and the most of a lake's water that may cost.
     */
    private static final double ROUND_WIDE = 2.0;
    private static final int ROUND_DAM = 5;
    private static final double ROUND_MOST = 0.2;

    /**
     * Rounds off the side of a lake that a dam holds, by a large volcano's foot (CONE_RIVERS). The water ends there where
     * the lake's own squares of the drainage end, a few steps on, and the dam was laid along that: a shore cut to a ruler,
     * with square corners and stairs a grid step long. The shore there is laid instead where the water, evened out over
     * the points round, makes up a half of them or a little more, by a wandering amount, so it bends in and out as a shore
     * does; the points beside it are given how far they lie from it, so it runs on smoothly between them. Water is only
     * ever taken off, and what is taken off is dammed with the rest. Where the ground itself holds the lake the shore
     * stays the ground's.
     */
    private void rounded(DrainageLattice.Lake lake, double water, Long2FloatOpenHashMap depth, Long2FloatOpenHashMap shore, LongOpenHashSet leaks) {
        if (leaks.isEmpty()) return;
        it.unimi.dsi.fastutil.doubles.DoubleArrayList out = outletLines(lake);
        // The points of the water near the dammed side, and those of the dam beside it.
        LongOpenHashSet near = new LongOpenHashSet();
        for (long k : leaks) {
            int gi = (int) k, gk = (int) (k >>> 32);
            if (depth.containsKey(k) || !ground.besideFoot(gi * (double) grid, gk * (double) grid) || byOutlet(k, out)) continue;
            near.add(k);
            for (int di = -ROUND_DAM; di <= ROUND_DAM; di++) {
                for (int dk = -ROUND_DAM; dk <= ROUND_DAM; dk++) {
                    long n = ColumnCache.key(gi + di, gk + dk);
                    if (di * di + dk * dk <= ROUND_DAM * ROUND_DAM && depth.containsKey(n)) near.add(n);
                }
            }
        }
        if (near.isEmpty()) return;
        // The share of water round each, counting only ground that would lie under it: a rim of the ground's own is no side.
        it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap open = new it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap();
        Long2FloatOpenHashMap share = new Long2FloatOpenHashMap();
        for (long k : near) {
            int gi = (int) k, gk = (int) (k >>> 32);
            double all = 0, wet = 0;
            for (int di = -ROUND_DAM; di <= ROUND_DAM; di++) {
                for (int dk = -ROUND_DAM; dk <= ROUND_DAM; dk++) {
                    int far = di * di + dk * dk;
                    if (far > ROUND_DAM * ROUND_DAM) continue;
                    long n = ColumnCache.key(gi + di, gk + dk);
                    byte what = open.get(n);
                    if (what == 0) {
                        what = (byte) (depth.containsKey(n) ? 1 : leaks.contains(n) || height(gi + di, gk + dk) < water - 0.5 ? 2 : 3);
                        open.put(n, what);
                    }
                    if (what == 3) continue;
                    double weight = Math.exp(-far / (2.0 * ROUND_WIDE * ROUND_WIDE));
                    all += weight;
                    if (what == 1) wet += weight;
                }
            }
            share.put(k, (float) (wet / all));
        }
        // How far each point lies in from the shore, blocks; the wander left out where it would cost a small lake too much.
        for (double wander = 1.0; wander >= 0.0; wander--) {
            Long2FloatOpenHashMap in = new Long2FloatOpenHashMap();
            int dry = 0;
            for (Long2FloatOpenHashMap.Entry e : share.long2FloatEntrySet()) {
                long k = e.getLongKey();
                int x = (int) k * grid, z = (int) (k >>> 32) * grid;
                double least = 0.52 + wander * 0.17 * (1.0 + 0.6 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x, z, 75.0)
                        + 0.4 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 331, z - 331, 31.0));
                float v = (float) ((e.getFloatValue() - least) * 2.5 * ROUND_WIDE * grid);
                in.put(k, v);
                if (v <= 0 && depth.containsKey(k) && !byOutlet(k, out)) dry++;
            }
            if (dry > ROUND_MOST * depth.size()) continue;
            for (Long2FloatOpenHashMap.Entry e : in.long2FloatEntrySet()) {
                long k = e.getLongKey();
                if (byOutlet(k, out)) continue;
                float v = e.getFloatValue();
                boolean was = depth.containsKey(k);
                if (was && v > 0) {
                    depth.put(k, Math.min(depth.get(k), Math.max(0.25f, v)));
                } else {
                    depth.remove(k);
                    shore.put(k, Math.max(-grid, Math.min(-0.25f, v)));
                    leaks.add(k);
                }
            }
            return;
        }
    }

    /**
     * Marks for a dam the points past a lake's reach where the ground still lies under its water (relief world): there
     * the lake's water stood as a wall over the low ground beyond, a valley the lattice's coarse ground did not see. A
     * dam of ground closes the gap, as a moraine or a landslide closes a valley lake. Never where the lake runs out.
     */
    private void damLeaks(DrainageLattice.Lake lake, LongOpenHashSet leaks, Long2FloatOpenHashMap depth, LongOpenHashSet dams) {
        if (leaks.isEmpty()) return;
        it.unimi.dsi.fastutil.doubles.DoubleArrayList out = outletLines(lake);
        long[] keys = leaks.toLongArray();
        Arrays.sort(keys);
        for (long k : keys) {
            if (depth.containsKey(k)) continue;
            if (!byOutlet(k, out)) dams.add(k);
        }
    }

    /** The line from each member a lake's river leaves by to the node it runs on to: x, z, x, z for each. */
    private it.unimi.dsi.fastutil.doubles.DoubleArrayList outletLines(DrainageLattice.Lake lake) {
        it.unimi.dsi.fastutil.doubles.DoubleArrayList out = new it.unimi.dsi.fastutil.doubles.DoubleArrayList();
        for (long m : lake.members) {
            long r = lat.receiver(m);
            if (r == Long.MIN_VALUE || Arrays.binarySearch(lake.members, r) >= 0) continue;
            out.add(lat.x(m));
            out.add(lat.z(m));
            out.add(lat.x(r));
            out.add(lat.z(r));
        }
        return out;
    }

    /** Whether a grid point lies along one of a lake's {@link #outletLines}. */
    private boolean byOutlet(long k, it.unimi.dsi.fastutil.doubles.DoubleArrayList out) {
        double x = (int) k * (double) grid, z = (int) (k >>> 32) * (double) grid;
        for (int i = 0; i < out.size(); i += 4) {
            double ax = out.getDouble(i), az = out.getDouble(i + 1), bx = out.getDouble(i + 2), bz = out.getDouble(i + 3);
            // The water follows the outlet's valley out to the reach: points along the way out are the outlet's.
            if (toSegment(x, z, ax, az, bx, bz) <= 2.5 * grid) return true;
        }
        return false;
    }

    private static double toSegment(double x, double z, double ax, double az, double bx, double bz) {
        double dx = bx - ax, dz = bz - az, len2 = dx * dx + dz * dz;
        double t = len2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - ax) * dx + (z - az) * dz) / len2));
        return Math.hypot(ax + dx * t - x, az + dz * t - z);
    }

    /**
     * A drawn lake's water on the grid: how deep it stands over each point it covers. Between the points the depth is
     * read off the four round the column, so the shore follows the ground between them.
     */
    static final class LakeMask {
        final long owner;
        final double water, bed;
        final int grid, gi0, gk0, wi, wk;
        private final float[] depth;
        /**
         * JOINED_LAKES: which part of the water each point is in, the part each member a river comes to lies by, the
         * members that carry a river over the ground between, and those a way leaves the water by to cross that ground.
         */
        private int[] part;
        private Long2IntOpenHashMap by;
        LongOpenHashSet bare, links;

        LakeMask(long owner, double water, double bed, int grid, int gi0, int gk0, int wi, int wk, float[] depth) {
            this.owner = owner;
            this.water = water;
            this.bed = bed;
            this.grid = grid;
            this.gi0 = gi0;
            this.gk0 = gk0;
            this.wi = wi;
            this.wk = wk;
            this.depth = depth;
        }

        boolean covers(double x0, double z0, double x1, double z1) {
            if (wi == 0) return false;
            return (gi0 - 1.0) * grid < x1 && (gi0 + wi) * (double) grid > x0
                    && (gk0 - 1.0) * grid < z1 && (gk0 + wk) * (double) grid > z0;
        }

        boolean wet(int gi, int gk) {
            return raw(gi, gk) > 0;
        }

        /**
         * The lake's water surface, blocks squared: every column under its water, as {@link #depthAt} reads it -- the
         * columns a question about the rivers calls this lake's. Worked out once.
         */
        double area() {
            double a = area;
            if (a < 0) {
                long n = 0;
                if (wi > 0) {
                    int x0 = (gi0 - 1) * grid, x1 = (gi0 + wi) * grid, z0 = (gk0 - 1) * grid, z1 = (gk0 + wk) * grid;
                    for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) if (depthAt(x, z) > 0) n++;
                }
                a = n;
                area = a;
            }
            return a;
        }

        private volatile double area = -1;

        /** The least x and z and the greatest x and z of the lake's water, to a grid step; worked out once. */
        int[] box() {
            int[] b = box;
            if (b != null) return b;
            int a0 = wi, b0 = wk, a1 = -1, b1 = -1;
            for (int k = 0; k < wk; k++) {
                for (int i = 0; i < wi; i++) {
                    if (!(depth[i + wi * k] > 0)) continue;
                    a0 = Math.min(a0, i);
                    a1 = Math.max(a1, i);
                    b0 = Math.min(b0, k);
                    b1 = Math.max(b1, k);
                }
            }
            b = new int[]{(gi0 + a0 - 1) * grid, (gk0 + b0 - 1) * grid, (gi0 + a1 + 1) * grid, (gk0 + b1 + 1) * grid};
            box = b;
            return b;
        }

        private volatile int[] box;

        /**
         * The lake as the biomes see it (LAKE_BIOMES), worked out once: its grid points under the water, each standing
         * for a grid step squared of the surface, and the one of them nearest their middle, so the middle lies in the
         * water even in a lake bent round a ridge. Read off the grid alone, never a column of the lake: a lake ten
         * kilometres across is a few hundred thousand points, and the block-by-block {@link #area} of it millions.
         */
        RiverNetwork.LakeView view(RiverPieces pieces) {
            RiverNetwork.LakeView v = view;
            if (v != null) return v;
            long n = 0;
            double sa = 0, sb = 0;
            for (int b = 0; b < wk; b++) {
                for (int a = 0; a < wi; a++) {
                    if (!(depth[a + wi * b] > 0)) continue;
                    n++;
                    sa += a;
                    sb += b;
                }
            }
            int mx = 0, mz = 0;
            if (n > 0) {
                double ca = sa / n, cb = sb / n, best = Double.MAX_VALUE;
                for (int b = 0; b < wk; b++) {
                    for (int a = 0; a < wi; a++) {
                        if (!(depth[a + wi * b] > 0)) continue;
                        double d = (a - ca) * (a - ca) + (b - cb) * (b - cb);
                        // Nearest first, and of two as near the first in the grid's own order: the same whoever asks.
                        if (d < best) {
                            best = d;
                            mx = (gi0 + a) * grid;
                            mz = (gk0 + b) * grid;
                        }
                    }
                }
            }
            v = new RiverNetwork.LakeView(owner, water, n * (double) grid * grid, mx, mz, pieces.held(this));
            view = v;
            return v;
        }

        private volatile RiverNetwork.LakeView view;

        /** How far the nearest water is from here, looking no further than {@code reach}; MAX_VALUE where none is. */
        double distanceToWater(double x, double z, double reach) {
            double[] w = nearestWater(x, z, reach);
            return w == null ? Double.MAX_VALUE : Math.hypot(w[0] - x, w[1] - z);
        }

        /** The nearest grid point under the water, no further than {@code reach}, or null. */
        double[] nearestWater(double x, double z, double reach) {
            int r = (int) Math.ceil(reach / grid);
            int ci = (int) Math.round(x / grid), ck = (int) Math.round(z / grid);
            // A lake that lies further off than that whole: nothing of its grid is looked at.
            if (ci + r < gi0 || ck + r < gk0 || ci - r >= gi0 + wi || ck - r >= gk0 + wk) return null;
            double best = Double.MAX_VALUE;
            double[] out = null;
            for (int gk = ck - r; gk <= ck + r; gk++) {
                for (int gi = ci - r; gi <= ci + r; gi++) {
                    if (!wet(gi, gk)) continue;
                    double d = Math.hypot(gi * (double) grid - x, gk * (double) grid - z);
                    if (d < best) {
                        best = d;
                        out = new double[]{gi * (double) grid, gk * (double) grid};
                    }
                }
            }
            return best <= reach ? out : null;
        }

        /**
         * The grid points of the parts of this water at the lake's own level of at least {@code least} points, or of its
         * biggest such part where none is that big: a part is what is joined from point to point, corners counting
         * (DRY_LAKE_WAYS). A part raised over the level (LAKE_CASCADES) is no water for a way at that level.
         */
        boolean[] bigParts(int least) {
            boolean[] out = new boolean[wi * wk];
            if (wi == 0) return out;
            boolean[] seen = new boolean[wi * wk];
            int[] queue = new int[wi * wk];
            int largest = 0, largestStart = -1;
            boolean any = false;
            for (int start = 0; start < seen.length; start++) {
                if (seen[start] || !atLevel(start)) continue;
                int n = flood(start, seen, queue);
                if (n > largest) {
                    largest = n;
                    largestStart = start;
                }
                if (n >= least) {
                    any = true;
                    for (int q = 0; q < n; q++) out[queue[q]] = true;
                }
            }
            if (!any && largestStart >= 0) {
                java.util.Arrays.fill(seen, false);
                int n = flood(largestStart, seen, queue);
                for (int q = 0; q < n; q++) out[queue[q]] = true;
            }
            return out;
        }

        private int flood(int start, boolean[] seen, int[] queue) {
            int n = 0;
            queue[n++] = start;
            seen[start] = true;
            for (int q = 0; q < n; q++) {
                int a = queue[q] % wi, b = queue[q] / wi;
                for (int da = -1; da <= 1; da++) {
                    for (int db = -1; db <= 1; db++) {
                        int na = a + da, nb = b + db;
                        if (na < 0 || nb < 0 || na >= wi || nb >= wk) continue;
                        int i = na + wi * nb;
                        if (seen[i] || !atLevel(i)) continue;
                        seen[i] = true;
                        queue[n++] = i;
                    }
                }
            }
            return n;
        }

        private boolean atLevel(int i) {
            return raw(gi0 + i % wi, gk0 + i / wi) > 0 && (lift == null || lift[i] <= 0f);
        }

        /** Whether a part of this water stands raised over the lake's level. */
        boolean raised() {
            return lift != null;
        }

        /** Whether a grid point is one of those {@link #bigParts} gave. */
        boolean inParts(boolean[] parts, int gi, int gk) {
            int a = gi - gi0, b = gk - gk0;
            return a >= 0 && b >= 0 && a < wi && b < wk && parts[a + wi * b];
        }

        /**
         * JOINED_LAKES: the parts of the water at the lake's own level, numbered; under 0 where there is none. A part hangs
         * together from side to side, corners not counting, by more than {@code film} of water; shallower water belongs to the part
         * it is nearest to, or to one of its own where it touches none.
         */
        int[] parts(double film) {
            int[] out = new int[wi * wk];
            Arrays.fill(out, -1);
            int[] queue = new int[out.length];
            int n = 0, made = 0;
            for (int pass = 0; pass < 2; pass++) {
                for (int start = 0; start < out.length; start++) {
                    if (out[start] >= 0 || !atLevel(start) || pass == 0 && depth[start] <= film) continue;
                    int from = n;
                    queue[n++] = start;
                    out[start] = made++;
                    for (int q = from; q < n; q++) n = spreadPart(queue[q], out, queue, n, pass == 0 ? film : 0.0);
                }
                // Then the films, from every part at once.
                if (pass == 0) for (int q = 0; q < n; q++) n = spreadPart(queue[q], out, queue, n, 0.0);
            }
            return out;
        }

        private int spreadPart(int i, int[] out, int[] queue, int n, double over) {
            int a = i % wi, b = i / wi;
            for (int s = 0; s < 4; s++) {
                int na = a + (s == 0 ? 1 : s == 1 ? -1 : 0), nb = b + (s == 2 ? 1 : s == 3 ? -1 : 0);
                if (na < 0 || nb < 0 || na >= wi || nb >= wk) continue;
                int j = na + wi * nb;
                if (out[j] >= 0 || !atLevel(j) || depth[j] <= over) continue;
                out[j] = out[i];
                queue[n++] = j;
            }
            return n;
        }

        int at(int[] part, int gi, int gk) {
            int a = gi - gi0, b = gk - gk0;
            return a < 0 || b < 0 || a >= wi || b >= wk ? -1 : part[a + wi * b];
        }

        /** The grid point of the water at the lake's own level that a place lies in or beside, or null. */
        double[] levelWater(double x, double z) {
            if (part == null) return null;
            int gi = (int) Math.round(x / grid), gk = (int) Math.round(z / grid);
            for (int i = 0; i < 5; i++) {
                int a = gi + BESIDE[i][0], b = gk + BESIDE[i][1];
                if (at(part, a, b) >= 0) return new double[]{a * (double) grid, b * (double) grid};
            }
            return null;
        }

        /** Takes the water off every part {@code keep} does not mark, and the dams that held only that. */
        void dry(int[] part, boolean[] keep) {
            for (int i = 0; i < part.length; i++) {
                if (part[i] < 0 || keep[part[i]]) continue;
                depth[i] = -1f;
                if (marks != null && marks[i] == STRAIT) marks[i] = 0;
                part[i] = -1;
            }
            if (dams == 0) return;
            for (int i = 0; i < marks.length; i++) {
                if (marks[i] != DAM || besideWater(gi0 + i % wi, gk0 + i / wi)) continue;
                marks[i] = 0;
                dams--;
            }
        }

        /** Makes one of the parts that lie side by side. */
        void touching(int[] part, int[] one) {
            for (int i = 0; i < part.length; i++) {
                if (part[i] < 0) continue;
                if (i % wi + 1 < wi && part[i + 1] >= 0) one[root(one, part[i])] = root(one, part[i + 1]);
                if (i + wi < part.length && part[i + wi] >= 0) one[root(one, part[i])] = root(one, part[i + wi]);
            }
        }

        void settled(int[] part, Long2IntOpenHashMap by, LongOpenHashSet bare, LongOpenHashSet links) {
            this.part = part;
            this.by = by;
            this.bare = bare;
            this.links = links;
        }

        /** The part of the water a member lies by, or under 0: none, or a lake that was not settled. */
        int partOf(long m) {
            return by == null ? -1 : by.get(m);
        }

        /** Whether a point's water is that a member lies by; any water where the lake was not settled. */
        boolean ownWater(long m, int gi, int gk) {
            int p = partOf(m);
            return p < 0 || at(part, gi, gk) == p;
        }

        /** Water on this grid point or on one of the eight round it. */
        boolean besideWater(int gi, int gk) {
            for (int di = -1; di <= 1; di++) {
                for (int dk = -1; dk <= 1; dk++) if (wet(gi + di, gk + dk)) return true;
            }
            return false;
        }

        private double raw(int gi, int gk) {
            int a = gi - gi0, b = gk - gk0;
            if (a < 0 || b < 0 || a >= wi || b >= wk) return -grid;
            float v = depth[a + wi * b];
            return Float.isNaN(v) ? -grid : v;
        }

        /**
         * Marks on the grid: a narrows cut between two parts of the lake, a dam across a gap in its rim, a tunnel
         * under a ridge between two parts.
         */
        static final byte STRAIT = 1, DAM = 2, TUNNEL = 3;
        private byte[] marks;
        private int dams;
        /** OUTLET_SEATS: the lake was brought down to the lip its river leaves over; that river is laid finely. */
        boolean seated;
        /** How far over the lake's water a raised part's stands at each point (LAKE_CASCADES); null where no part is raised. */
        private float[] lift;
        private Long2ObjectOpenHashMap<List<Cascade>> cascades;

        void marks(byte[] f, int damCount) {
            marks = f;
            dams = damCount;
        }

        void lift(float[] l) {
            lift = l;
        }

        void cascades(Long2ObjectOpenHashMap<List<Cascade>> c) {
            cascades = c;
        }

        /** The cascades the member {@code node} draws. */
        List<Cascade> cascadesOf(long node) {
            return cascades == null ? List.of() : cascades.getOrDefault(node, List.of());
        }

        /** The water's level at a column: the lake's, or a raised part's where the column is one of its. */
        double waterAt(double x, double z) {
            if (lift == null) return water;
            int a = (int) Math.round(x / grid) - gi0, b = (int) Math.round(z / grid) - gk0;
            if (a < 0 || b < 0 || a >= wi || b >= wk) return water;
            return water + lift[a + wi * b];
        }

        /** The highest water within {@code steps} grid points of a column: a raised part's where one lies near. */
        double highestNear(double x, double z, int steps) {
            if (lift == null) return water;
            int ci = (int) Math.round(x / grid) - gi0, ck = (int) Math.round(z / grid) - gk0;
            float most = 0f;
            for (int b = ck - steps; b <= ck + steps; b++) {
                for (int a = ci - steps; a <= ci + steps; a++) {
                    if (a < 0 || b < 0 || a >= wi || b >= wk) continue;
                    most = Math.max(most, lift[a + wi * b]);
                }
            }
            return water + most;
        }

        boolean hasDams() {
            return dams > 0;
        }

        private byte mark(int gi, int gk) {
            int a = gi - gi0, b = gk - gk0;
            if (marks == null || a < 0 || b < 0 || a >= wi || b >= wk) return 0;
            return marks[a + wi * b];
        }

        /** Whether a column lies in a narrows cut between two parts of the lake: its ground is taken down to the bed. */
        boolean strait(double x, double z) {
            return marked(x, z, STRAIT);
        }

        /** Whether a column lies on a tunnel between two parts of the lake: a cave at the water's level under its ground. */
        boolean tunnel(double x, double z) {
            return marked(x, z, TUNNEL);
        }

        private boolean marked(double x, double z, byte what) {
            if (marks == null) return false;
            int i0 = (int) Math.floor(x / grid), k0 = (int) Math.floor(z / grid);
            for (int di = 0; di <= 1; di++) {
                for (int dk = 0; dk <= 1; dk++) if (mark(i0 + di, k0 + dk) == what) return true;
            }
            return false;
        }

        /**
         * How high a dam across a gap in the rim holds the ground here, in blocks: a block over the water within
         * {@code core} of its points, falling away at {@code slope} beyond; NaN past {@code reach}.
         */
        double damTop(double x, double z, double core, double slope, double reach) {
            double off = damFrom(x, z, reach);
            return Double.isNaN(off) ? off : water + 1.0 - slope * Math.max(0.0, off - core);
        }

        /** How far a column lies from the nearest point of a dam, blocks; NaN past {@code reach}. */
        double damFrom(double x, double z, double reach) {
            if (dams == 0) return Double.NaN;
            int r = (int) Math.ceil(reach / grid) + 1;
            int ci = (int) Math.round(x / grid), ck = (int) Math.round(z / grid);
            double best = Double.MAX_VALUE;
            for (int gk = ck - r; gk <= ck + r; gk++) {
                for (int gi = ci - r; gi <= ci + r; gi++) {
                    if (mark(gi, gk) != DAM) continue;
                    best = Math.min(best, Math.hypot(gi * (double) grid - x, gk * (double) grid - z));
                }
            }
            return best > reach ? Double.NaN : best;
        }

        /** The distance to the shore over the grid and a ring round it ({@link LakeShelf#distances}); worked out once. */
        private volatile float[] shore;

        /**
         * How far a column lies from the lake's shore, blocks: over 0 in from it under the water, under 0 out on dry
         * ground (LAKE_SHELVES). Read between the grid's points as the depth is.
         */
        double shoreAt(double x, double z) {
            if (wi == 0) return -grid;
            return LakeShelf.read(shores(), wi + 2, wk + 2, x / grid - (gi0 - 1), z / grid - (gk0 - 1), -grid);
        }

        /** The distances to the shore, worked out when first asked for. */
        private float[] shores() {
            float[] s = shore;
            if (s == null) {
                // Two threads may each work it out: both get the same answer.
                s = LakeShelf.distances(depth, lift, wi, wk, grid);
                shore = s;
            }
            return s;
        }

        /**
         * How far outside the lake's shore a dry column lies, blocks, also off the grid the shore is kept on
         * ({@link LakeShelf#outside}); {@link Double#MAX_VALUE} past any bank.
         */
        double shoreOut(double x, double z) {
            if (wi == 0) return Double.MAX_VALUE;
            double fx = x / grid - (gi0 - 1), fz = z / grid - (gk0 - 1), far = RiverNetwork.SHORE_OUT / grid;
            // Further off the grid than any bank reaches: nothing of the lake is looked at.
            if (fx <= -far || fz <= -far || fx >= wi + 1 + far || fz >= wk + 1 + far) return Double.MAX_VALUE;
            return LakeShelf.outside(shores(), wi + 2, wk + 2, fx, fz, grid);
        }

        /**
         * The bank a column {@code out} blocks outside this lake's shore belongs to (HELD_SHORES): its height, or with
         * {@code cap} the height no other lake's bank may stand over there, {@code ground} then being the bank asked about; NaN
         * with no water near or nothing to say. Where parts of the lake stand at different levels each has its own bank, and
         * the lower keeps the higher's off its water.
         */
        double shoreTop(double x, double z, double out, double ground, boolean cap) {
            // A lake of one level that holds no bank lower than the one asked about has no say.
            if (cap && lift == null && RiverNetwork.bankCap(RiverNetwork.lakeTop(water), out) >= ground) return Double.NaN;
            double[] by = nearestWater(x, z, out + 2.0 * grid);
            if (by == null) return Double.NaN;
            int level = RiverNetwork.lakeTop(waterAt(by[0], by[1]));
            double top = RiverNetwork.bankTop(level, out, ground), most = RiverNetwork.bankCap(level, out);
            if (lift == null) return cap ? most : top;
            double near = Math.hypot(by[0] - x, by[1] - z), reach = near + RiverNetwork.SHORE_OUT - Math.max(0.0, out);
            int r = (int) Math.ceil(reach / grid), ci = (int) Math.round(x / grid), ck = (int) Math.round(z / grid);
            for (int gk = ck - r; gk <= ck + r; gk++) {
                for (int gi = ci - r; gi <= ci + r; gi++) {
                    if (!wet(gi, gk)) continue;
                    int other = RiverNetwork.lakeTop(waterAt(gi * (double) grid, gk * (double) grid));
                    if (other == level) continue;
                    double way = out + Math.hypot(gi * (double) grid - x, gk * (double) grid - z) - near;
                    top = Math.max(top, RiverNetwork.bankTop(other, way, ground));
                    most = Math.min(most, RiverNetwork.bankCap(other, way));
                }
            }
            return cap ? most : Math.min(top, most);
        }

        /** The highest any part of this lake's water stands. */
        double highest() {
            double t = highest;
            if (Double.isNaN(t)) {
                float most = 0f;
                if (lift != null) for (float v : lift) most = Math.max(most, v);
                highest = t = water + most;
            }
            return t;
        }

        private volatile double highest = Double.NaN;

        /**
         * The level of the water nearest a dry column {@code out} blocks outside the shore: the lake's, or of the raised part
         * that lies there (MEETING_BEDS). NaN where no point of the grid under water is that near.
         */
        double levelNear(double x, double z, double out) {
            if (lift == null) return water;
            double[] by = nearestWater(x, z, Math.max(0.0, out) + 2.0 * grid);
            return by == null ? Double.NaN : waterAt(by[0], by[1]);
        }

        /** How deep the water stands here, from the four grid points round the column; at or under 0 it is dry. */
        double depthAt(double x, double z) {
            if (wi == 0) return -grid;
            double fx = x / grid, fz = z / grid;
            int i0 = (int) Math.floor(fx), k0 = (int) Math.floor(fz);
            if (i0 < gi0 - 1 || k0 < gk0 - 1 || i0 >= gi0 + wi || k0 >= gk0 + wk) return -grid;
            double tx = fx - i0, tz = fz - k0;
            double a = raw(i0, k0), b = raw(i0 + 1, k0), c = raw(i0, k0 + 1), d = raw(i0 + 1, k0 + 1);
            double top = a + (b - a) * tx, bottom = c + (d - c) * tx;
            return top + (bottom - top) * tz;
        }

        /** A fingerprint of the water, for the determinism check. */
        long hash(long h) {
            h = (h ^ Double.doubleToLongBits(water)) * 0x100000001b3L;
            h = (h ^ gi0) * 0x100000001b3L;
            h = (h ^ gk0) * 0x100000001b3L;
            for (float v : depth) h = (h ^ Float.floatToIntBits(v)) * 0x100000001b3L;
            if (marks != null) for (byte v : marks) h = (h ^ v) * 0x100000001b3L;
            return h;
        }
    }

    // === The sea ============================================================

    /** A sea node's share: every river that reaches it, carried on to where its ground goes under the sea. */
    private RiverNetwork.Point[] sea(long s, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        long[] ds = riverDonors(s, null);
        if (ds.length == 0) return NONE;
        Cell c = cell(s);
        boolean[] wet = new boolean[c.in.length];
        boolean any = false;
        // Out to where the raw ground lies deeper under the sea in the tall world: its noise lifts a shore two and a
        // half times as far over the raw ground, and a river that stopped where the raw ground first went under the sea
        // still had a bank of sand, and a drowned ruin on it, between its end and the waves.
        double deep = lat.sea - MOUTH_DEEPER * Math.max(0.0, h - 1.0);
        for (int i = 0; i < wet.length; i++) {
            wet[i] = c.in[i] && c.hgt[i] <= deep;
            any |= wet[i];
        }
        if (!any) {
            for (int i = 0; i < wet.length; i++) {
                wet[i] = c.in[i] && c.hgt[i] <= lat.sea;
                any |= wet[i];
            }
        }
        // A sea node on a shore that stands a little over the water everywhere in its cell: its lowest ground, then.
        if (!any) {
            for (int i = 0; i < wet.length; i++) wet[i] = c.in[i] && c.hgt[i] <= c.low + 1.0;
        }
        List<RiverNetwork.Point> out = new ArrayList<>();
        List<double[]> segs = new ArrayList<>();
        for (long d : ds) {
            int before = out.size();
            join(c, d, s, segs, out, local, wet, lat.sea, null, false, 0, 0, Long.MIN_VALUE);
            mouths.increment();
            if (out.size() > before) {
                List<RiverNetwork.Point> cut = inlet(out.get(out.size() - 1));
                out.addAll(cut);
                segments(cut, segs);
                if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                        com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.MOUTH_BERMS)) {
                    List<RiverNetwork.Point> through = berm(out.get(out.size() - 1));
                    out.addAll(through);
                    segments(through, segs);
                }
                if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                        com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.MOUTH_RAMPS)) {
                    ramp(out, before, false);
                }
            }
        }
        return out.toArray(NONE);
    }

    /**
     * How far back from where its ground goes under the sea a river's bed comes up to the sea's floor, in blocks at the
     * normal world's layout (MOUTH_RAMPS).
     */
    static final double MOUTH_RAMP = 16.0;

    /**
     * A river's last lengths brought up to the sea's floor (MOUTH_RAMPS). Laid at its own depth to the end, a channel
     * reached the shore several blocks under the sea's floor in the tall world, with the plunge pool at the foot of
     * its last fall deeper still, and the water fill dug the shallow floor off the shore down to it: a trench out from
     * the mouth that stopped where the sea floor fell away out of the fill's reach, so the bed dropped into a pit at
     * the mouth and rose again a little way out. Now, from the shore back, the river runs no deeper than a ramp from
     * the sea's floor at the shore up to its own depth, and past the shore its floor is the sea's. Beds are only ever
     * raised, never under the water by less than a rill's depth.
     */
    private void ramp(List<RiverNetwork.Point> out, int from, boolean onlyAtShore) {
        int n = out.size() - from;
        if (n <= 0) return;
        // Raw ground under this is the sea's floor: the line the channel's cut stops at (RiverDensity's SEA_FLOOR).
        double floorLine = lat.sea + 1.0;
        double[] start = new double[n], end = new double[n];
        double run = 0, shore = Double.NaN, shoreFloor = Double.NaN;
        for (int i = 0; i < n; i++) {
            RiverNetwork.Point p = out.get(from + i);
            double len = Math.hypot(p.ex() - p.x(), p.ez() - p.z());
            start[i] = run;
            if (Double.isNaN(shore)) {
                int steps = Math.max(1, (int) Math.ceil(len));
                for (int k = 0; k <= steps; k++) {
                    double t = (double) k / steps;
                    double sx = p.x() + (p.ex() - p.x()) * t, sz = p.z() + (p.ez() - p.z()) * t;
                    double g = read(sx, sz);
                    if (g < floorLine && (!shapes || ground.wet((int) Math.floor(sx), (int) Math.floor(sz)))) {
                        shore = run + len * t;
                        shoreFloor = seaBeds ? Math.floor(seaFloor(sx, sz, g)) + 1.0 : seaFloor(sx, sz, g) - 1.0;
                        break;
                    }
                }
            }
            run += len;
            end[i] = run;
        }
        if (Double.isNaN(shore) && onlyAtShore && seaBeds) {
            // The shore a little past these lengths, in the sea's cell: ramped only there, a river that crossed into
            // the sea's cell at the shore had no room and came up to the sea's floor in a step of three.
            RiverNetwork.Point last = out.get(out.size() - 1);
            RiverNetwork.Point prev = out.size() > 1 ? out.get(out.size() - 2) : last;
            // Along the way the river was going, read over its last two lengths, and failing that straight out any
            // way: the sea lies past the end whichever way the last length happened to turn.
            double dx = last.ex() - prev.x(), dz = last.ez() - prev.z(), len = Math.hypot(dx, dz);
            double[][] ways = len > 1e-6 ? new double[][] {{dx / len, dz / len}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}
                    : new double[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            int steps = (int) Math.ceil(MOUTH_RAMP * h);
            for (double[] way : ways) {
                for (int k = 1; k <= steps; k++) {
                    double px = last.ex() + way[0] * k, pz = last.ez() + way[1] * k;
                    double g = read(px, pz);
                    if (g < floorLine && (!shapes || ground.wet((int) Math.floor(px), (int) Math.floor(pz)))) {
                        if (Double.isNaN(shore) || run + k < shore) {
                            shore = run + k;
                            shoreFloor = Math.floor(seaFloor(px, pz, g)) + 1.0;
                        }
                        break;
                    }
                }
            }
        }
        if (Double.isNaN(shore)) {
            if (onlyAtShore) return;
            RiverNetwork.Point last = out.get(out.size() - 1);
            shore = run;
            double g = read(last.ex(), last.ez());
            shoreFloor = seaBeds ? Math.floor(seaFloor(last.ex(), last.ez(), g)) + 1.0 : seaFloor(last.ex(), last.ez(), g) - 1.0;
        }
        // A shore near the top of these lengths ramps over what is left, so the bed meets the river above it level.
        double reach = Math.max(1.0, Math.min(MOUTH_RAMP * h, shore));
        for (int i = 0; i < n; i++) {
            RiverNetwork.Point p = out.get(from + i);
            double bedS = rampBed(p.bed(), p.water(), p.halfWidth(), p.x(), p.z(), shore - start[i], reach, shoreFloor);
            double bedE = rampBed(p.bedEnd(), p.waterEnd(), p.halfWidth(), p.ex(), p.ez(), shore - end[i], reach, shoreFloor);
            if (bedS == p.bed() && bedE == p.bedEnd()) continue;
            out.set(from + i, new RiverNetwork.Point(p.x(), p.z(), p.ex(), p.ez(), p.water(), p.waterEnd(), (float) bedS,
                    (float) bedE, p.halfWidth(), p.fromHead(), p.cut(), p.cutEnd(), p.kind(), p.under(), p.node()));
            ramped.increment();
        }
    }

    /**
     * The sea's floor at a point off a mouth: the raw ground, or (RIVER_SHAPES) the ground as the generator builds it
     * where that is known and higher. Off a shallow coast the raw ground lay two or three blocks under the floor the
     * world got, the river's bed was brought down to it, and the channel ran on as a trench through the shallows, its
     * floor rising three or four blocks at once where the trench stopped. The shore is likewise where the built
     * ground holds the sea's water, not where the raw ground dips under it: a river through low land at the sea's level
     * keeps its own depth to the coast.
     */
    private double seaFloor(double x, double z, double raw) {
        if (!shapes) return raw;
        double built = ground.floor((int) Math.floor(x), (int) Math.floor(z));
        return Double.isNaN(built) ? raw : Math.max(raw, built);
    }

    /**
     * The bed at a point {@code before} blocks up from the shore (under 0: past it), for {@link #ramp}. {@code shoreFloor}
     * is the floor drawn at the shore: the top face of the sea's floor there (SEA_BEDS), before that a block under it.
     *
     * <p>A mouth's drawn floor used to lie a block under the sea's floor past the shore, the river drawn no shallower
     * than a rill under its own water, which the network carries down under the sea's level; the channel's cut, which
     * scours the sea's floor by a block wherever the drawn floor lies under it, dug a groove out from every mouth
     * through the shallows that ended in a step up where the cut stopped. Now past the shore the drawn floor is the
     * top face of the sea's floor itself, so nothing is cut and the fill lays the bed on the floor the sea has (the
     * fill reads the depth under the sea's surface there), and the ramp comes down to that floor at the shore. Over
     * raw ground that stands dry past the shore, a bar or the strip a berm is cut through, the bed is as before.</p>
     */
    private double rampBed(double bed, double water, double half, double x, double z, double before, double reach,
                           double shoreFloor) {
        if (seaBeds) {
            if (before <= 0) {
                double g = seaFloor(x, z, read(x, z));
                if (g < lat.sea + 1.0) return Math.max(bed, Math.floor(g) + 1.0);
                return Math.max(bed, Math.min(water - DEPTH_LEAST, g - 1.0));
            }
            if (before >= reach) return bed;
            double full = depthFor(half), atShore = water - shoreFloor;
            if (atShore >= full) return bed;
            double t = before / reach, s = t * t * (3.0 - 2.0 * t);
            return Math.max(bed, water - (atShore + (full - atShore) * s));
        }
        double most = water - DEPTH_LEAST;
        if (before <= 0) return Math.max(bed, Math.min(most, seaFloor(x, z, read(x, z)) - 1.0));
        if (before >= reach) return bed;
        double full = depthFor(half), atShore = Math.max(DEPTH_LEAST, water - shoreFloor);
        if (atShore >= full) return bed;
        double t = before / reach, s = t * t * (3.0 - 2.0 * t);
        return Math.max(bed, water - (atShore + (full - atShore) * s));
    }

    /**
     * How far on a river that ends on dry ground looks for the sea, and how far over the sea the ground in between may
     * stand, in blocks at the normal world's layout; the turns either side of its way it looks along, in degrees.
     */
    static final double BERM_REACH = 24.0, BERM_RISE = 3.0;
    private static final double[] BERM_TURNS = {0.0, 20.0, -20.0, 40.0, -40.0};

    /**
     * Where a river came out on the shore short of the water: the lattice reads the raw ground, which lies under the sea
     * there, but the ground once built stands a block or two over it in a strip of sand between the river's end and the
     * waves, and the river ended in a pond short of the sea. On the way it ran, or a little to either side, over ground
     * no more than a few blocks over the sea, to the first water: a way cut through the strip at the sea's level. Nothing
     * where its end is in water already, or no water lies near.
     */
    private List<RiverNetwork.Point> berm(RiverNetwork.Point last) {
        double ex = last.ex(), ez = last.ez();
        if (ground.wet((int) Math.floor(ex), (int) Math.floor(ez))) return List.of();
        double dx = ex - last.x(), dz = ez - last.z(), len = Math.hypot(dx, dz);
        if (len < 1e-6) return List.of();
        dx /= len;
        dz /= len;
        double reach = BERM_REACH * h, rise = lat.sea + BERM_RISE;
        for (double turn : BERM_TURNS) {
            double a = Math.toRadians(turn);
            double wx = dx * Math.cos(a) - dz * Math.sin(a), wz = dx * Math.sin(a) + dz * Math.cos(a);
            for (double t = 2.0; t <= reach; t += 2.0) {
                double px = ex + wx * t, pz = ez + wz * t;
                if (read(px, pz) > rise) break;          // a hill on the way, not a strip of sand
                if (!ground.wet((int) Math.floor(px), (int) Math.floor(pz))) continue;
                // A little way into the water, so the cut opens on it.
                List<double[]> way = new ArrayList<>();
                way.add(new double[]{ex, ez});
                way.add(new double[]{ex + wx * (t + 2.0), ez + wz * (t + 2.0)});
                berms.increment();
                // At the river's own last level or the sea's, whichever is lower, as through a lagoon's bar.
                double w = Math.min(lat.sea, last.waterEnd());
                return tag(lay(way, w, w, w, last.fromHead(), last.halfWidth(), JOIN, w, 0), last.node());
            }
        }
        return List.of();
    }

    /**
     * Where a river has come out into water cut off from the sea by a narrow bar -- a lagoon behind a spit, the drowned
     * end of its own valley behind a beach -- a way on through the bar into the open water beyond. The lattice sees
     * the ground a cell at a time, and a bar a few blocks wide between two waters that both lie under sea level is
     * lost in it: the river ran into the lagoon and the lagoon stood shut off from the sea by a strip of sand.
     *
     * <p>The water the river came out into is flooded outwards over the raw ground, a few blocks at a time. If it
     * runs on past the reach of the search it is the open sea, or near enough, and nothing is cut. If it closes, it is
     * a lagoon: its shore is searched for the narrowest dry crossing into water outside it, and the river is carried
     * through the lagoon along the flood's own way and cut through there, at the sea's level.</p>
     */
    private List<RiverNetwork.Point> inlet(RiverNetwork.Point last) {
        double ex = last.ex(), ez = last.ez();
        double s = INLET_STEP, reach = INLET_REACH * h, bar = INLET_BAR * h;
        int r = (int) Math.ceil(reach / s);
        if (read(ex, ez) > lat.sea) return List.of();
        Long2IntOpenHashMap from = new Long2IntOpenHashMap();
        from.defaultReturnValue(Integer.MIN_VALUE);
        LongArrayList queue = new LongArrayList();
        long start = ColumnCache.key(0, 0);
        from.put(start, -1);
        queue.add(start);
        int[][] four = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int head = 0; head < queue.size(); head++) {
            long k = queue.getLong(head);
            int i = (int) k, j = (int) (k >>> 32);
            for (int[] d : four) {
                int ni = i + d[0], nj = j + d[1];
                long nk = ColumnCache.key(ni, nj);
                if (from.containsKey(nk)) continue;
                if (read(ex + ni * s, ez + nj * s) > lat.sea) continue;
                // Out past the reach, or more water than a lagoon holds: this is the sea.
                if (ni * ni + nj * nj > r * r) { inletOpen.increment(); return List.of(); }
                if (queue.size() >= INLET_BUDGET) { inletBig.increment(); return List.of(); }
                from.put(nk, head);
                queue.add(nk);
            }
        }
        // A closed water: the narrowest way out of it over dry ground, into water it does not hold.
        double bestDry = Double.MAX_VALUE, bestD = Double.MAX_VALUE;
        int bestCell = -1;
        double bdx = 0, bdz = 0, bLen = 0;
        double diag = Math.sqrt(0.5);
        double[][] eight = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {diag, diag}, {diag, -diag}, {-diag, diag}, {-diag, -diag}};
        for (int c = 0; c < queue.size(); c++) {
            long k = queue.getLong(c);
            int i = (int) k, j = (int) (k >>> 32);
            boolean shore = false;
            for (int[] d : four) if (!from.containsKey(ColumnCache.key(i + d[0], j + d[1]))) { shore = true; break; }
            if (!shore) continue;
            double cx = ex + i * s, cz = ez + j * s;
            for (double[] d : eight) {
                double dryFrom = -1;
                for (double t = 1.0; t <= bar + s; t += 1.0) {
                    double px = cx + d[0] * t, pz = cz + d[1] * t;
                    boolean wet = read(px, pz) <= lat.sea;
                    if (!wet) {
                        if (dryFrom < 0) dryFrom = t;
                        if (t - dryFrom > bar) break;
                        continue;
                    }
                    if (dryFrom < 0) continue;
                    long pk = ColumnCache.key((int) Math.round((px - ex) / s), (int) Math.round((pz - ez) / s));
                    if (from.containsKey(pk)) break;
                    double dry = t - dryFrom;
                    double dist = Math.hypot(cx - ex, cz - ez);
                    if (dry < bestDry - 1e-6 || (dry < bestDry + 1e-6 && dist < bestD)) {
                        bestDry = dry;
                        bestD = dist;
                        bestCell = c;
                        bdx = d[0];
                        bdz = d[1];
                        // On into the water past the bar, but no further than the water goes.
                        bLen = t;
                        for (double u = t + 1.0; u <= t + 3.0 * s; u += 1.0) {
                            if (read(cx + d[0] * u, cz + d[1] * u) > lat.sea) break;
                            bLen = u;
                        }
                    }
                    break;
                }
            }
        }
        if (bestCell < 0) { inletShut.increment(); return List.of(); }
        // The flood's own way from the river's end to the crossing, then across.
        List<double[]> path = new ArrayList<>();
        for (int c = bestCell; c >= 0; c = from.get(queue.getLong(c))) {
            long k = queue.getLong(c);
            path.add(new double[]{ex + (int) k * s, ez + (int) (k >>> 32) * s});
        }
        java.util.Collections.reverse(path);
        path.set(0, new double[]{ex, ez});
        double[] edge = path.get(path.size() - 1);
        path.add(new double[]{edge[0] + bdx * bLen, edge[1] + bdz * bLen});
        boolean[] keep = new boolean[path.size()];
        keep[0] = true;
        keep[path.size() - 1] = true;
        keep[Math.max(0, path.size() - 2)] = true;
        simplify(path, 0, path.size() - 1, s, keep);
        List<double[]> way = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) if (keep[i]) way.add(path.get(i));
        inlets.increment();
        // At the river's own last level or the sea's, whichever is lower: water never rises on its way out.
        double w = Math.min(lat.sea, last.waterEnd());
        return tag(lay(way, w, w, w, last.fromHead(), last.halfWidth(), JOIN, w, 0), last.node());
    }

    // === Channels ===========================================================

    /** The rivers that come into a node, biggest first: rivers of their own, and lakes that spill into it. */
    long[] riverDonors(long u, DrainageLattice.Lake ownLake) {
        LongArrayList out = new LongArrayList();
        for (long d : lat.donors(u)) {
            if (lat.areaUpTo(d, areaMin) < areaMin) continue;
            if (ownLake != null && Arrays.binarySearch(ownLake.members, d) >= 0) continue;
            if (isRiver(d) || underDrawn(d) && (ownLake != null || spills(d, u))) out.add(d);
        }
        long[] ds = out.toLongArray();
        // Biggest first, and the lower key first between two the same size: every thread draws them in one order.
        Long[] boxed = new Long[ds.length];
        for (int i = 0; i < ds.length; i++) boxed[i] = ds[i];
        Arrays.sort(boxed, (a, b) -> lat.area(a) != lat.area(b) ? Integer.compare(lat.area(b), lat.area(a)) : Long.compare(a, b));
        for (int i = 0; i < ds.length; i++) ds[i] = boxed[i];
        return ds;
    }

    /**
     * The first of {@link #riverDonors} (without a lake of its own): the biggest river that comes into a node, or MIN_VALUE.
     * Counted side by side only as far as it takes to tell them apart: beside a big river's own way a brook's end is told
     * from a few dozen nodes, not from the whole of the big river's country.
     */
    long mainDonor(long u) {
        Long known = mains.get(u);
        if (known != null) return known;
        long[] ds = lat.donors(u);
        int n = 0;
        for (long d : ds) {
            if (lat.areaUpTo(d, areaMin) >= areaMin && (isRiver(d) || underDrawn(d) && spills(d, u))) ds[n++] = d;
        }
        long best = n == 0 ? Long.MIN_VALUE : ds[0];
        for (int limit = 4 * areaMin; n > 1; limit = Math.min(lat.areaCap, limit * 4)) {
            int most = -1, level = 0;
            for (int i = 0; i < n; i++) {
                int a = lat.areaUpTo(ds[i], limit);
                if (a > most) level = 0;
                if (a >= most) level++;
                if (a > most || a == most && ds[i] < best) best = ds[i];
                most = Math.max(most, a);
            }
            // Told apart, or counted to the end: then the lower key goes first, as in riverDonors.
            if (level == 1 || most < limit || limit >= lat.areaCap) break;
        }
        mains.put(u, best);
        return best;
    }

    private final SetCache<Long> mains = new SetCache<>(12);

    /** The least area whose river has {@code yes}, for something every bigger river has too; one past the cap for none. */
    int leastArea(java.util.function.IntPredicate yes) {
        int from = 1, to = lat.areaCap + 1;
        while (from < to) {
            int mid = (from + to) >>> 1;
            if (yes.test(mid)) to = mid;
            else from = mid + 1;
        }
        return from;
    }

    /** Where a river that comes in ends: its water, its width and how far down its river it is. */
    private record End(double water, double half, double length) {}

    /** The ends of the courses of the nodes whose joins are being brought in on this thread (SLANT_JOINS): see slantOn. */
    private final ThreadLocal<Long2ObjectOpenHashMap<End>> building = ThreadLocal.withInitial(Long2ObjectOpenHashMap::new);
    /**
     * More cells a way being fitted may lie in: the node's a join runs on into, and a riverless cell whose corner lies
     * between (SLANT_JOINS). Filled by {@link #slantOn}, emptied by {@link #join} once the way is fitted.
     */
    private final ThreadLocal<List<Cell>> alsoIn = ThreadLocal.withInitial(ArrayList::new);

    private static boolean inAny(List<Cell> cells, double x, double z) {
        for (Cell c : cells) if (c.contains(x, z)) return true;
        return false;
    }

    /** Where a course ends, as {@link #end} reads it off a node's lengths. */
    private static End endOf(List<RiverNetwork.Point> pts) {
        RiverNetwork.Point last = null;
        for (RiverNetwork.Point p : pts) if (p.kind() == CHANNEL) last = p;
        if (last == null) return null;
        return new End(last.waterEnd(), last.halfWidth(),
                last.fromHead() + Math.hypot(last.ex() - last.x(), last.ez() - last.z()));
    }

    private End end(long d, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        End known = building.get().get(d);
        if (known != null) return known;
        if (underLake(d)) {
            LakeMask mask = maskOf(d);
            if (mask == null) return null;
            // A way over the lake's dry cells is as wide as the rivers it carries (DRY_LAKE_WAYS).
            int area = lat.area(d);
            if (dryLakeWays) {
                DryWays ways = dryWays(lat.lakeOf(d));
                if (ways.on.containsKey(d)) area = ways.area.get(d);
            }
            return new End(mask.water, halfFor(area), FROM_LAKE);
        }
        RiverNetwork.Point[] ps = get(d, local);
        RiverNetwork.Point last = null;
        for (RiverNetwork.Point p : ps) if (p.kind() == CHANNEL) last = p;
        if (last == null) return null;
        return new End(last.waterEnd(), last.halfWidth(),
                last.fromHead() + Math.hypot(last.ex() - last.x(), last.ez() - last.z()));
    }

    /**
     * A river node's own course through its cell, from where its main river comes in to where it runs on: the lengths
     * before any other river is brought in to them. {@code mainOf} is given the river it takes its start from, or
     * MIN_VALUE at a source. Apart from the rest of {@link #channel} so that a river joining at the very end of one
     * node's course can be shown the course of the node after (SLANT_JOINS).
     */
    private List<RiverNetwork.Point> course(long u, long r, long[] ds, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local,
                                            long[] mainOf) {
        double fu = level(u);
        // LOOSE_RIVERS: the river's bent line through here, and the river it ends in on the way, if it does.
        RiverWays.Way way = loose && r != Long.MIN_VALUE ? ways.way(u) : null;
        long into = way != null && way.ends ? way.onto : r;
        // Where the water comes in: the biggest of the rivers above, and the lowest water any of them brings.
        long main = Long.MIN_VALUE;
        double wIn = fu - 1.0, lenIn = 0;
        for (long d : ds) {
            End e = end(d, local);
            if (e == null) continue;
            if (main == Long.MIN_VALUE) {
                main = d;
                lenIn = e.length();
                wIn = e.water();
            } else if (!bends(d, u)) {
                wIn = Math.min(wIn, e.water());
            }
        }
        Cell c = cell(u);
        double[] s = main == Long.MIN_VALUE ? new double[]{lat.x(u), lat.z(u)} : handoff(main, u);
        double tS = main == Long.MIN_VALUE ? fu - 1.0 : (level(main) + fu) * 0.5 - 1.0;
        double[] e;
        double tE, lr = Double.NaN;
        if (r != Long.MIN_VALUE) {
            e = handoff(u, r);
            lr = levelInto(r, e);
            tE = (fu + lr) * 0.5 - 1.0;
            if (way != null && way.ends) {
                tE = laidAt(into, way.onAt);
                lr = tE + 1.0;
            }
        } else {
            e = new double[]{lat.x(u), lat.z(u)};
            tE = fu - 1.0;
        }
        List<double[]> path = way != null ? way.path(0, way.ends ? way.split : way.size() - 1)
                : main == Long.MIN_VALUE || r == Long.MIN_VALUE ? null : widePath(c, u, main, r, s, e, halfFor(lat.area(u)));
        if (path == null) {
            path = route(c, s, e, null);
            if (path == null) {
                fallbacks.increment();
                path = new ArrayList<>(List.of(s, new double[]{lat.x(u), lat.z(u)}, e));
            } else {
                path = fit(c, path, main == Long.MIN_VALUE ? null : heading(main, u),
                        r == Long.MIN_VALUE ? null : heading(u, r), halfFor(lat.area(u)));
            }
        }
        double least = r == Long.MIN_VALUE ? Double.NEGATIVE_INFINITY : lr - 1.0;
        // The lake this river runs out of, here or a river or two up (LAKE_OUTLETS), and whether the river on from
        // here carries the lake's level on.
        int[] on = {0};
        LakeMask outOf = outlets && main != Long.MIN_VALUE ? outletLake(main, on) : null;
        boolean carry = outOf != null && on[0] < OUTLET_CARRY && r != Long.MIN_VALUE && isRiver(r);
        mainOf[0] = main;
        // RIVER_HOLDS: into a hollow the lattice floods but no lake is drawn in, held up as far as the hollow's water.
        // Out of a lake, no higher than the water it comes in at: a seated lake stands under the level the lattice fills
        // it to, and so may the hollow below it.
        boolean hollow = intoHollow(riverHolds, r != Long.MIN_VALUE && isRiver(r), r != Long.MIN_VALUE && lat.flooded(into));
        double cap = holdCap(least, hollow ? lat.fill(into) : Double.NaN, hollow, outOf != null, wIn);
        // RIVER_FALLS: the water of the river this one runs into, where it comes in, asked for only where a steep run ends
        // at the junction (joinWater).
        java.util.function.DoubleSupplier joinTo = way == null && falls && r != Long.MIN_VALUE && isRiver(r)
                ? () -> joinWater(u, r, local) : null;
        List<RiverNetwork.Point> pts = lay(path, tS, tE, wIn, lenIn, halfFor(lat.area(u)), CHANNEL, least,
                heldOnly && r != Long.MIN_VALUE && isRiver(r) ? heldBelow(into) : least,
                main != Long.MIN_VALUE && underLake(main) ? LAKE_HOLD : 0, outOf, carry, null, cap, true, null, joinTo,
                way == null ? null : metAt(u, way, local),
                creek(halfFor(lat.area(u)), r != Long.MIN_VALUE && underLake(r) ? r : null, u), mouthOf(u));
        return tag(way == null ? pts : bent(pts, way, 0, path.size() - 1, lenIn, r != Long.MIN_VALUE && lat.isSea(r)), u);
    }

    /** LOOSE_RIVERS: whether the river from {@code d} into {@code u} is a bent line, whose end {@link RiverWays} has the say of. */
    private boolean bends(long d, long u) {
        return loose && isRiver(d) && isRiver(u) && lat.receiver(u) != Long.MIN_VALUE;
    }

    /** LOOSE_RIVERS: the water a river's cell aims at {@code f} of the way through it, before its banks have their say. */
    private double laidAt(long v, double f) {
        double fv = level(v);
        long m = ways.main(v), r = lat.receiver(v);
        double from = m == Long.MIN_VALUE ? fv - 1.0 : (level(m) + fv) * 0.5 - 1.0, to = fv - 1.0;
        RiverWays.Way w = r == Long.MIN_VALUE ? null : ways.way(v);
        if (w != null && w.ends) to = laidAt(w.onto, w.onAt);
        else if (r != Long.MIN_VALUE) to = (fv + levelInto(r, handoff(v, r))) * 0.5 - 1.0;
        return from + (to - from) * f;
    }

    /**
     * LOOSE_RIVERS: the rivers that end in this cell's own line, each as how far along the line it comes in, blocks, and
     * the water it comes at: from there on the line's water stands no higher.
     */
    private List<double[]> metAt(long u, RiverWays.Way way, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        List<double[]> out = new ArrayList<>();
        for (long e : ways.met(u)) {
            End from = end(e, local);
            if (from == null) continue;
            double at = ways.way(e).onAt * (way.size() - 1.0), run = 0;
            if (way.ends && at > way.split) continue;
            for (int k = 0; k < way.size() - 1 && k < at; k++) {
                run += Math.hypot(way.x[k + 1] - way.x[k], way.z[k + 1] - way.z[k]) * Math.min(1.0, at - k);
            }
            out.add(new double[]{run, from.water()});
        }
        return out;
    }

    /** How far a length's chord may lie off the bent line it stands for, and how long it may be, blocks. */
    private static final double CHORD_OFF = 0.35;

    /**
     * LOOSE_RIVERS: lengths laid evenly along a bent line's places {@code from} to {@code to}, drawn along the line
     * itself: each split wherever its chord would leave it, the water, the bed and the cut read off the length it came
     * from. How the river turns and falls goes with them, for its bed. {@code toSea} says the line ends at the sea.
     */
    private List<RiverNetwork.Point> bent(List<RiverNetwork.Point> pts, RiverWays.Way way, int from, int to, double lenIn,
                                          boolean toSea) {
        int m = to - from + 1;
        double[] cum = new double[m];
        for (int k = 1; k < m; k++) cum[k] = cum[k - 1] + Math.hypot(way.x[from + k] - way.x[from + k - 1], way.z[from + k] - way.z[from + k - 1]);
        List<RiverNetwork.Point> out = new ArrayList<>(pts.size() * 2);
        // No longer than what hangs on a place of the line needs to follow it: the width's own waves, islets, bars.
        double longest = Math.min(STEP * h, Math.max(8.0, RiverSwing.ruler(way.half[from]))) + 1e-6;
        RiverBed.Bed last = null;
        int seg = 0;
        double s0 = 0;
        for (int i = 0; i < pts.size(); i++) {
            RiverNetwork.Point p = pts.get(i);
            double s1 = i + 1 < pts.size() ? Math.max(s0, Math.min(cum[m - 1], pts.get(i + 1).fromHead() - lenIn)) : cum[m - 1];
            double a = s0, span = Math.max(1e-6, s1 - s0);
            while (a < s1 - 1e-6 || a == s0) {
                while (seg < m - 2 && cum[seg + 1] <= a + 1e-6) seg++;
                double[] pa = way.at(from + seg + part(cum, seg, a));
                // As far as the chord keeps to the line.
                double b = Math.min(s1, cum[Math.min(m - 1, seg + 1)]);
                int e = seg;
                for (int k = seg + 2; k < m; k++) {
                    double next = Math.min(s1, cum[k]);
                    if (next <= b || next - a > longest) break;
                    double[] pb = way.at(from + k - 1 + part(cum, k - 1, next));
                    boolean off = false;
                    for (int q = seg + 1; q < k && !off; q++) off = offLine(pa, pb, way.x[from + q], way.z[from + q]) > CHORD_OFF;
                    if (off) break;
                    b = next;
                    e = k - 1;
                }
                if (s1 - b < 1.0) b = s1;
                while (e < m - 2 && cum[e + 1] < b - 1e-6) e++;
                double[] pb = way.at(from + e + part(cum, e, b));
                float f0 = (float) ((a - s0) / span), f1 = (float) Math.min(1.0, (b - s0) / span);
                out.add(new RiverNetwork.Point((float) pa[0], (float) pa[1], (float) pb[0], (float) pb[1],
                        lerp(p.water(), p.waterEnd(), f0), lerp(p.water(), p.waterEnd(), f1),
                        lerp(p.bed(), p.bedEnd(), f0), lerp(p.bed(), p.bedEnd(), f1), p.halfWidth(), (float) (lenIn + a),
                        lerp(p.cut(), p.cutEnd(), f0), lerp(p.cut(), p.cutEnd(), f1), p.kind(), p.under(), p.node(),
                        new RiverNetwork.Shape(last != null ? last : bedAt(pa, p.halfWidth(), lerp(p.water(), p.waterEnd(), f0), toSea ? cum[m - 1] - a : Double.MAX_VALUE, cum[m - 1]),
                                last = bedAt(pb, p.halfWidth(), lerp(p.water(), p.waterEnd(), f1), toSea ? cum[m - 1] - b : Double.MAX_VALUE, cum[m - 1]))));
                if (b >= s1 - 1e-6) break;
                a = b;
            }
            s0 = s1;
        }
        return out;
    }

    /**
     * The channel at a place of a bent line, for a river laid {@code half} blocks either side there, {@code toSea} blocks
     * up from where the line, {@code room} blocks long, ends at the sea (MAX_VALUE for one that does not).
     */
    private RiverBed.Bed bedAt(double[] at, double half, double water, double toSea, double room) {
        RiverBed.Bed b = RiverBed.at(seed, at[0], at[1], half, at[2], at[3], at[4]);
        if (!lowBeds || water > RiverNetwork.SEA + BedProfile.LOW_TO) return b;
        return b.low(RiverBed.pools(seed, at[0], at[1], half), RiverBed.swing(seed, at[0], at[1], half), inland(toSea, room));
    }

    /** LEVEL_BEDS: over how many blocks up from the sea a low river's own bed comes in, at the normal world's layout. */
    private static final double INLAND_OVER = 22.0;

    /**
     * LEVEL_BEDS: how much of a low river's own bed there is {@code toSea} blocks up from where the mouth begins, 0 there
     * to 1 inland: the mouth's bed comes up or down to the sea's floor by rules of its own ({@link #ramp}). It is all there
     * within {@code room} blocks, where the cell's own lengths begin: the ones above them know nothing of the sea.
     */
    private double inland(double toSea, double room) {
        return toSea == Double.MAX_VALUE ? 1.0 : BedProfile.smooth(toSea / Math.max(1.0, Math.min(INLAND_OVER * h, room)));
    }

    /**
     * LEVEL_BEDS: a river's lengths whose last ones were brought up to the sea's floor ({@link #ramp}), which have no bed
     * of a low river, with that bed eased off toward the first of them.
     */
    private void easeToRamp(List<RiverNetwork.Point> pts) {
        int first = 0;
        while (first < pts.size() && pts.get(first).shape() != null) first++;
        if (first == pts.size()) return;
        double run = 0, room = 0;
        for (int i = 0; i < first; i++) room += Math.hypot(pts.get(i).ex() - pts.get(i).x(), pts.get(i).ez() - pts.get(i).z());
        for (int i = first - 1; i >= 0 && run < INLAND_OVER * h; i--) {
            RiverNetwork.Point p = pts.get(i);
            double end = inland(run, room);
            run += Math.hypot(p.ex() - p.x(), p.ez() - p.z());
            RiverBed.Bed a = p.shape().from(), b = p.shape().to();
            pts.set(i, new RiverNetwork.Point(p.x(), p.z(), p.ex(), p.ez(), p.water(), p.waterEnd(), p.bed(), p.bedEnd(), p.halfWidth(),
                    p.fromHead(), p.cut(), p.cutEnd(), p.kind(), p.under(), p.node(), new RiverNetwork.Shape(
                    a.low(a.pool(), a.swing(), Math.min(a.inland(), inland(run, room))), b.low(b.pool(), b.swing(), Math.min(b.inland(), end)))));
        }
    }

    private static float lerp(float a, float b, float f) {
        return f <= 0f ? a : f >= 1f ? b : a + (b - a) * f;
    }

    /** How far through segment {@code k} the place {@code s} along the line lies, 0 to 1. */
    private static double part(double[] cum, int k, double s) {
        double d = cum[k + 1] - cum[k];
        return d < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, (s - cum[k]) / d));
    }

    private static double offLine(double[] a, double[] b, double x, double z) {
        double ux = b[0] - a[0], uz = b[1] - a[1], l = ux * ux + uz * uz;
        double t = l < 1e-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - a[0]) * ux + (z - a[1]) * uz) / l));
        return Math.hypot(a[0] + ux * t - x, a[1] + uz * t - z);
    }

    /**
     * LOOSE_RIVERS: the last stretch of a river, from its own last water into the river it ends in at that one's level.
     * Drawn by the first cell both run on to ({@link RiverWays#hang}).
     */
    private void drawEnd(long owner, long e, List<RiverNetwork.Point> out, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        RiverWays.Way w = ways.way(e);
        End from = end(e, local);
        int n = w.size();
        RiverNetwork.Point on = null;
        double best = Double.MAX_VALUE, at = 0;
        if (w.ends && from != null) {
            List<RiverNetwork.Point> there = new ArrayList<>(w.onto == owner ? out : Arrays.asList(get(w.onto, local)));
            long last = ways.way(w.onto).ends ? ways.lastOf(w.onto) : Long.MIN_VALUE;
            long by = last == Long.MIN_VALUE ? owner : ways.hang(last);
            if (last != Long.MIN_VALUE) there.addAll(by == owner ? out : Arrays.asList(get(by, local)));
            for (RiverNetwork.Point p : there) {
                if (p.lake() || p.node() != w.onto) continue;
                double ux = p.ex() - p.x(), uz = p.ez() - p.z(), l = ux * ux + uz * uz;
                double t = l < 1e-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((w.x[n - 1] - p.x()) * ux + (w.z[n - 1] - p.z()) * uz) / l));
                double d = Math.hypot(p.x() + ux * t - w.x[n - 1], p.z() + uz * t - w.z[n - 1]);
                if (d < best) {
                    best = d;
                    on = p;
                    at = t;
                }
            }
        }
        if (on == null) {
            dryJoins.increment();
            return;
        }
        double level = on.water() + (on.waterEnd() - on.water()) * at, most = Math.min(from.water(), level);
        // LEVEL_MOUTHS: by a lake the last stretch comes down as the river's course before it does.
        List<RiverNetwork.Point> pts = lay(w.path(w.split, n - 1), from.water(), most, from.water(), from.length(), from.half(), JOIN, level, level, 0,
                null, false, null, level, true, null, null, null, null, mouthOf(e));
        pts = tag(bent(pts, w, w.split, n - 1, from.length(), false), e);
        if (on.sunk()) for (int i = 0; i < pts.size(); i++) pts.set(i, pts.get(i).withUnder((byte) 1));
        out.addAll(pts);
        joins.increment();
    }

    /**
     * LOOSE_RIVERS: the end of the river whose last own water is in {@code e}, wherever it is drawn; empty where it runs
     * into no other river. The network asks for it by the river's own cell: the cell that draws it may lie a long way off.
     */
    RiverNetwork.Point[] endOf(long e) {
        long last = ways.lastOf(e);
        if (last == Long.MIN_VALUE || !ways.way(e).ends) return NONE;
        List<RiverNetwork.Point> out = new ArrayList<>();
        for (RiverNetwork.Point p : of(ways.hang(last))) if (p.kind() == JOIN && p.node() == e) out.add(p);
        return out.toArray(NONE);
    }

    /** LOOSE_RIVERS: whether a join of the river {@code node} among what {@code owner} draws is {@link #endOf} that river. */
    boolean drawnFor(long owner, long node) {
        return node != Long.MIN_VALUE && bends(node, owner);
    }

    /**
     * LOOSE_RIVERS: whether what a river's cell draws may lie {@code off} blocks from its own cell, of which {@code near}
     * any river's may: as far again as its own bends or those of the river it runs into go ({@link RiverSwing#REACH}
     * rulers). Asked for every cell round a square, so the rivers are only counted as far as the answer takes.
     */
    boolean strays(long v, double off, double near) {
        int least = leastArea(a -> !(off > near + RiverSwing.REACH * RiverSwing.ruler(halfFor(a))));
        if (least > lat.areaCap || !isRiver(v)) return false;
        if (lat.areaUpTo(v, least) >= least) return true;
        long last = ways.lastOf(v);
        return last != Long.MIN_VALUE && lat.areaUpTo(lat.receiver(last), least) >= least;
    }

    /**
     * RIVER_FALLS: the water river {@code r} comes in at, as far as it is not {@code u}'s to set: the lowest any other
     * river or lake coming into it brings ({@link #course} starts a river at the lowest of them). Only the rivers after
     * {@code u} in {@link #riverDonors}' order are asked, the smaller ones: two rivers falling into one junction asked
     * after each other, and each was worked out inside the other without end. NaN where none comes after {@code u}: the
     * river on from {@code u} may start at {@code u}'s own end, and taking that down would take it down too. Taking
     * {@code u}'s end down to this never moves {@code r}'s start.
     */
    private double joinWater(long u, long r, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        double lowest = Double.POSITIVE_INFINITY;
        boolean after = false;
        for (long d : riverDonors(r, null)) {
            if (d == u) {
                after = true;
                continue;
            }
            if (!after) continue;
            End e = end(d, local);
            if (e != null) lowest = Math.min(lowest, e.water());
        }
        return lowest == Double.POSITIVE_INFINITY ? Double.NaN : lowest;
    }

    /**
     * RIVER_HOLDS: the most a river may be held up at from its end, before its banks have their say: a block under the
     * level it runs into ({@code least}), or, where it runs into a hollow the lattice floods to {@code fill} but no lake
     * is drawn in ({@code hollow}), a block under that hollow's water. The river in such a hollow runs on at its own
     * ground and is held up from the lake or the sea below like any other; the river into it, held no higher than a
     * block under the hollow's floor, was not, and the water came down into the hollow and went up again at the next
     * node, by as much as two blocks. Never under {@code least}.
     */
    static double holdCap(double least, double fill, boolean hollow) {
        return hollow ? Math.max(least, fill - 1.0) : least;
    }

    /**
     * As above, for a river that runs out of a lake ({@code outOfLake}), here or a river or two up, and comes in at
     * {@code wIn}: held up no higher than that water, where the hollow would have it higher. A seated lake stands under
     * the level the lattice fills it to, by as much as several blocks, and a hollow below it may be filled over the
     * lake's own water; held up to the hollow's water, the river out of the lake stood over the lake it left, a wall of
     * water facing it at the outlet. Never under {@code least}, as it was before RIVER_HOLDS.
     */
    static double holdCap(double least, double fill, boolean hollow, boolean outOfLake, double wIn) {
        double cap = holdCap(least, fill, hollow);
        return outOfLake ? Math.min(cap, Math.max(least, wIn)) : cap;
    }

    /**
     * RIVER_HOLDS: whether the river runs into a hollow the lattice floods but no lake is drawn in -- a node that carries
     * a river of its own ({@code river}: no lake drawn over it) and lies under the lattice's water ({@code flooded}).
     * Before RIVER_HOLDS ({@code holds} false) no node is.
     */
    static boolean intoHollow(boolean holds, boolean river, boolean flooded) {
        return holds && river && flooded;
    }

    private RiverNetwork.Point[] channel(long u, Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        channels.increment();
        long r = lat.receiver(u);
        long[] ds = riverDonors(u, null);
        long[] mainOf = new long[1];
        // LOOSE_RIVERS: a river that met the one it joins before this cell has no water here.
        List<RiverNetwork.Point> pts = loose && r != Long.MIN_VALUE && ways.way(u).gone ? new ArrayList<>() : course(u, r, ds, local, mainOf);
        long main = mainOf[0];
        Cell c = cell(u);
        boolean gone = loose && r != Long.MIN_VALUE && ways.way(u).gone;
        if (main == Long.MIN_VALUE && !gone) eye(pts);
        // A river whose own length reaches the shore before it runs into the sea's node comes up to the sea floor in it
        // (MOUTH_RAMPS); one whose shore lies further on is brought up in the sea's node (see sea).
        if (r != Long.MIN_VALUE && lat.isSea(r) && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.MOUTH_RAMPS)) {
            ramp(pts, 0, true);
            if (lowBeds) easeToRamp(pts);
        }
        if (r == Long.MIN_VALUE) {
            // A river the ground closes round: it ends in a pond of its own.
            sinks.increment();
            RiverNetwork.Point last = pts.get(pts.size() - 1);
            float w = last.waterEnd();
            float bed = (float) (w - LAKE_BED * h);
            float ux = (float) lat.x(u), uz = (float) lat.z(u);
            pts.add(new RiverNetwork.Point(ux, uz, ux, uz, w, w, bed, bed, (float) (SINK_HALF * lat.cell), FROM_LAKE,
                    0f, 0f, LAKE, (byte) 0, u));
        }
        // The other rivers that come in, biggest first, each carried to the nearest water already drawn in this cell.
        List<double[]> segs = new ArrayList<>();
        segments(pts, segs);
        // The river's own course among the water drawn here, and how wide it runs: a join leans into that (SLANT_JOINS).
        int course = segs.size();
        double courseHalf = 0;
        for (RiverNetwork.Point p : pts) if (p.kind() == CHANNEL) courseHalf = Math.max(courseHalf, p.halfWidth());
        // While the others are brought in, this node's own end is known to whoever asks (see slantOn).
        long onTo = !loose && slantJoins && r != Long.MIN_VALUE && isRiver(r)
                && !(lat.soluble(r) && lat.area(r) <= Karst.SINK_AREA_MAX)
                && !(lat.soluble(u) && lat.area(u) <= Karst.SINK_AREA_MAX) ? r : Long.MIN_VALUE;
        Long2ObjectOpenHashMap<End> known = building.get();
        if (slantJoins) known.put(u, endOf(pts));
        try {
            for (long d : ds) {
                if (d == main || bends(d, u)) continue;
                join(c, d, u, segs, pts, local, null, 0, null, false, course, courseHalf, onTo);
            }
        } finally {
            if (slantJoins) known.remove(u);
        }
        // Through soluble rock the river may sink here and run on in a cave to the end of the cell.
        if (!loose || r == Long.MIN_VALUE || !gone && !ways.way(u).ends) tunnel(u, r, main, ds, pts, local);
        if (loose && r != Long.MIN_VALUE) for (long e : ways.hung(u)) drawEnd(u, e, pts, local);
        return pts.toArray(NONE);
    }

    /**
     * Whether a river sinks through this cell ({@link RiverNetwork.Point#sunk}): where it crosses into soluble rock it
     * falls into a swallow hole, runs on in a cave under its valley and comes out where it leaves the cell, into the
     * river it feeds at that river's own level. Only a modest river, only where it falls far enough across the cell for
     * the cave to have a roof -- the cave slopes down with it and can go no lower than where it comes out --
     * only where none of the rivers coming in is underground already, and only where it runs on into another river:
     * never into a lake or the sea, never at its source; and of those, only {@link Karst#SINK_SHARE} of them, by a roll
     * of the cell. The rivers that join it in the cell sink with it, each at a
     * swallow hole of its own, their caves meeting its cave at its water.
     *
     * <p>A cave run on under the river's bed to the cell's end came up again the height of the shaft under the river it
     * fed, and the river was seen to climb out of its cave.</p>
     */
    private void tunnel(long u, long r, long main, long[] donors, List<RiverNetwork.Point> pts,
                        Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        if (main == Long.MIN_VALUE || r == Long.MIN_VALUE || underLake(main) || lat.isSea(r) || underLake(r)) return;
        if (lat.area(u) > Karst.SINK_AREA_MAX || !lat.soluble(u)) return;
        long roll = SeedHash.hash(seed, DrainageLattice.ki(u), DrainageLattice.kj(u), 0x5B1CL);
        if (SeedHash.rand01(roll) >= Karst.SINK_SHARE) return;
        double first = Double.NaN, last = Double.NaN;
        int lengths = 0;
        for (RiverNetwork.Point p : pts) {
            if (p.lake()) return;
            if (p.kind() != CHANNEL) continue;
            if (lengths++ == 0) first = p.water();
            last = p.waterEnd();
        }
        if (lengths < Karst.TUNNEL_MIN || first - last < Karst.CAVE_DROP * h) return;
        for (long d : donors) {
            if (underLake(d)) continue;
            for (RiverNetwork.Point p : get(d, local)) if (p.sunk()) return;
        }
        sunk.increment();
        for (int i = 0; i < pts.size(); i++) pts.set(i, pts.get(i).withUnder((byte) 1));
    }

    /**
     * One more river brought into this cell's water, from where it crosses into the cell to the nearest water drawn
     * here or, where {@code wet} is given, to any of those points. It is a way through the cell like any other, so it
     * follows the ground; and it ends at the first point beside water already drawn, so it cannot cross any.
     */
    private void join(Cell c, long d, long owner, List<double[]> segs, List<RiverNetwork.Point> out,
                      Long2ObjectOpenHashMap<RiverNetwork.Point[]> local, boolean[] wet, double wetWater,
                      LakeMask lake, boolean hop, int course, double courseHalf, long onTo) {
        End from = end(d, local);
        if (from == null) return;
        double[] s = handoff(d, owner);
        boolean[] target = new boolean[c.in.length];
        boolean any = false;
        for (int i = 0; i < target.length; i++) {
            if (!c.in[i]) continue;
            target[i] = (wet != null && wet[i]) || nearSegs(segs, c.x(i), c.z(i), grid);
            any |= target[i];
        }
        double[] line = joinedLakes && lake != null ? bends(d, d) ? ways.way(d).heading() : across(d, owner) : null;
        List<double[]> path = line == null ? null : aimed(s, line[0], line[1], from.half(), owner, lake);
        boolean aimed = path != null;
        if (any && !aimed) {
            // The river's own banks are dear ground for the way in (ENTRY_ANGLES): routed down the ground alone, a
            // tributary ran beside its river along the lowest ground for a kilometre or two before it met it, and a
            // quarter of them came in at under 20 degrees. Made to pay for every step along the bank, the way crosses
            // it where it first reaches it, straight in.
            double[] dear = null;
            if (entries) {
                dear = new double[c.in.length];
                double wide = BANK_WIDE * grid;
                for (int i = 0; i < dear.length; i++) {
                    dear[i] = 1.0;
                    if (!c.in[i] || target[i]) continue;
                    double off = distToSegs(segs, c.x(i), c.z(i));
                    if (off < wide) dear[i] = 1.0 + BANK_COST * (1.0 - off / wide);
                }
            }
            path = route(c, s, null, target, dear);
        }
        if (path == null) {
            // A wide river's curve may run past the cell's own grid (WIDE_BENDS), where no grid point lies near the
            // water: then the way in goes straight to the nearest water drawn. Left out, the river coming in ended in
            // the air at the crossing, taken on by nothing.
            // However far: the water drawn lies within a cell and a half of the node, and so then does the way in.
            double[] snap = wide && !segs.isEmpty() ? nearestOnSegs(segs, s[0], s[1]) : null;
            if (snap == null) {
                dryJoins.increment();
                return;
            }
            path = new ArrayList<>(List.of(s));
        }
        double[] last = path.get(path.size() - 1);
        double endWater = wetWater;
        double[] snap = nearestOnSegs(segs, last[0], last[1]);
        boolean ontoWater = aimed || wet != null && c.in.length > 0 && isWetPoint(c, wet, last);
        // Into a raised part of the lake, at that part's level (LAKE_CASCADES).
        if (ontoWater && lake != null) endWater = lake.waterAt(last[0], last[1]);
        if (!ontoWater && snap != null) {
            path.add(new double[]{snap[0], snap[1]});
            endWater = snap[2];
        } else if (ontoWater && hop && lake != null) {
            // Over the lake's dry edge into its water.
            double[] w = lake.nearestWater(last[0], last[1], lat.cell);
            if (w != null) path.add(w);
        }
        if (ontoWater && lake != null) intoLake(path, lake);
        // Into a river's own course, leaning downstream (SLANT_JOINS); where the way is not moved, as it was.
        double[] lean = !ontoWater && snap != null && slantJoins && course > 0
                ? slant(c, path, segs, course, courseHalf, from.half(), from.water()) : null;
        // Where this cell's course gives no place for it, on the course of the node the river runs on to.
        if (lean == null && !ontoWater && snap != null && slantJoins && course > 0 && onTo != Long.MIN_VALUE) {
            lean = slantOn(c, path, segs, course, courseHalf, from.half(), from.water(), d, owner, onTo, local);
        }
        if (lean != null) endWater = lean[2];
        if (!ontoWater && entries && lean == null) steer(c, path, segs);
        // The way it leaves the crossing is the way its own channel reached it (EASY_ENTRIES). Its channel in its own
        // cell ends on the heading shared along the river's chord (heading); the way on from there set out along the
        // lattice's step (across), and where the two differed the river turned a corner on the crossing itself, half a
        // right angle and more on a river that ran beside the one it joins before turning in to it.
        try {
            path = fit(c, path, bends(d, d) ? ways.way(d).heading() : easyEntries ? heading(d, owner) : across(d, owner),
                    lean == null ? null : new double[]{lean[0], lean[1]}, from.half());
        } finally {
            alsoIn.get().clear();
        }
        if (ontoWater && lake != null) path = swayed(path, from.half(), lake, line, false);
        double most = Math.min(from.water(), endWater);
        // A way over a lake's dry cells is held by the lake's water (DRY_LAKE_WAYS), and so is a way into the lake
        // (RIVER_HOLDS), as a way out of it is (LAKE_WAYS_HELD): its last points are carried into the lake (intoLake),
        // and read as the lake's bed their banks let the way down under the lake's water before it came up to it. A way
        // in is laid on the points it was, a seated lake's or not: the fine points are for a river coming down past a
        // lip, and a way in ends at the water it is held at.
        boolean dry = onWay(d);
        LakeMask holds = wayHolds(dry, riverHolds, ontoWater, lake);
        // RIVER_JOINS: out of a lake, the lake's own water holds the way's first points at their banks.
        LakeMask outOf = wayOutOf(waysOut, underLake(d)) ? maskOf(d) : null;
        // CREEK_MOUTHS: a creek by the width of its own river, not by the foot of the fall its last length may end in.
        List<RiverNetwork.Point> pts = tag(lay(path, from.water(), most, from.water(), from.length(), from.half(), JOIN, endWater,
                endWater, 0, null, false, holds, endWater, dry, outOf, null, null,
                creek(underLake(d) ? from.half() : halfFor(lat.area(d)), ontoWater && lake != null ? owner : null, d),
                mouthOf(d)), whose(d, owner));
        // LEVEL_MOUTHS: held in the mouth at the height the river was brought to, not at the lake's own fraction over it.
        double low = levelMouths ? Math.min(most, LevelMouths.level(endWater)) : most;
        if (joinedLakes && lake != null) pts = ontoWater ? funnel(pts, path, lake, low) : along(pts, path);
        out.addAll(pts);
        segments(pts, segs);
        joins.increment();
    }

    /**
     * The lake whose water holds a river's way in to its join, or null: the lake the way runs over the dry cells of
     * ({@code dry}, DRY_LAKE_WAYS), or since RIVER_HOLDS ({@code holds}) the lake the way ends in the water of
     * ({@code ontoWater}). Only the first lays the way on a seated lake's fine points (see {@link #fineFor}).
     */
    static LakeMask wayHolds(boolean dry, boolean holds, boolean ontoWater, LakeMask lake) {
        return dry || (holds && ontoWater && lake != null) ? lake : null;
    }

    /**
     * RIVER_JOINS: whether a way's banks are read against the lake it leaves: a donor under a drawn lake
     * ({@code donorUnderLake}), since the change ({@code flag}).
     */
    static boolean wayOutOf(boolean flag, boolean donorUnderLake) {
        return flag && donorUnderLake;
    }

    /**
     * The angle a river comes into the river it joins at, degrees, leaning downstream; under what angle it is swung
     * round to that; how far back from the join the swing starts, in grid steps, and over how far back the way in is
     * read.
     */
    private static final double ENTRY = 62.0, ENTRY_MIN = 35.0, ENTRY_BACK = 2.0, ENTRY_READ = 4.0;
    /** How far from a river its banks are dear ground for a way in, in grid steps, and how much dearer at its side. */
    private static final double BANK_WIDE = 6.0, BANK_COST = 2.5;

    private static double distToSegs(List<double[]> segs, double x, double z) {
        double best = Double.MAX_VALUE;
        for (double[] s : segs) best = Math.min(best, distToSeg(s, x, z));
        return best;
    }

    /**
     * SLANT_JOINS: over what angle to the flow a way in is moved (one at this or less already leans); the angle it is
     * moved to meet its river at; and the most it may still meet it at where the cell gives no better.
     */
    static final double SLANT_OVER = 60.0, SLANT_TO = 45.0, SLANT_MOST = 55.0;
    /** How far over its own water the ground on the moved way may stand, blocks at the normal world's layout. */
    private static final double SLANT_RISE = 6.0;
    private final LongAdder slanted = new LongAdder(), slantedOn = new LongAdder();

    /**
     * Moves the end of a river's way in so that it meets the river it joins leaning downstream (SLANT_JOINS). The way
     * was laid to the nearest of that river's water, and came in square to it or against its flow wherever the river's
     * length in this cell starts beside the crossing the lesser river comes by: a river that had run beside the one it
     * joins turned across to it, sixty blocks back from where the two would have met. The way now runs from its
     * crossing straight to a place further down the river's course, the first that it meets at SLANT_TO degrees or
     * less, or the best the course in this cell gives.
     *
     * <p>Only into the cell's own course (a way that ends on another join's water is left), only where the moved way
     * stays in the cell, clear of the river's water for its first half and across none of it, and not where the ground along it stands
     * well over its water: there a spur lies between the two valleys, and the way round it is the one the ground left.</p>
     *
     * @return the heading it comes in on and the water at the meeting, or null where the way is left as it was
     */
    private double[] slant(Cell c, List<double[]> path, List<double[]> segs, int course, double courseHalf, double half,
                           double water) {
        if (path.size() < 2) return null;
        double[] s = path.get(0), e = path.get(path.size() - 1);
        int at = nearestSeg(segs, segs.size(), e[0], e[1]);
        // Its nearest water is another join's: it meets that, as before.
        if (at < 0 || at >= course) return null;
        // The way in as it is, read back from the meeting as steer reads it.
        double[] p = path.get(path.size() - 2);
        for (int i = path.size() - 2; i >= 0; i--) {
            p = path.get(i);
            if (Math.hypot(p[0] - e[0], p[1] - e[1]) >= ENTRY_READ * grid) break;
        }
        double[] sg = segs.get(at);
        double sx = sg[2] - sg[0], sz = sg[3] - sg[1], sl2 = sx * sx + sz * sz;
        if (sl2 < 1e-9) return null;
        if (angle(e[0] - p[0], e[1] - p[1], sx, sz) <= SLANT_OVER) return null;
        double t = Math.max(0, Math.min(1, ((e[0] - sg[0]) * sx + (e[1] - sg[1]) * sz) / sl2));
        double[] foot = slantFoot(s[0], s[1], segs, course, at, t, grid, Math.max(2.0 * grid, courseHalf), 3.0 * grid);
        if (foot == null) return null;
        double len = Math.hypot(foot[0] - s[0], foot[1] - s[1]);
        int n = Math.max(2, (int) Math.ceil(len / grid));
        double top = water + SLANT_RISE * h, clear = courseHalf + half;
        // Across no water drawn here, a join laid before it or a bend of the course, anywhere short of where it comes in.
        if (crossesWater(segs, s[0], s[1], foot[0], foot[1], clear)) return null;
        for (int k = 1; k < n; k++) {
            double qx = s[0] + (foot[0] - s[0]) * k / n, qz = s[1] + (foot[1] - s[1]) * k / n;
            if (!c.contains(qx, qz)) return null;
            if (read(qx, qz) > top) return null;
            if (2 * k < n && distToSegs(segs, qx, qz) < clear) return null;
        }
        path.clear();
        path.add(s);
        path.add(new double[]{foot[0], foot[1]});
        slanted.increment();
        // In along the line it came by and the river's own, half and half: the curve bends into the flow at the end.
        double ox = (foot[0] - s[0]) / len + foot[3], oz = (foot[1] - s[1]) / len + foot[4], ol = Math.hypot(ox, oz);
        return new double[]{ox / ol, oz / ol, foot[2]};
    }

    /**
     * As {@link #slant}, for a way in that meets the cell's course at its very end: the place it is moved to lies on
     * the course of the node the river runs on to. A lesser river that comes into a cell by the corner the greater one
     * leaves it by has none of that river's course left in the cell to lean into, and turned square across to its last
     * point: the commonest of the right-angled joins that were left. The course of the node after is worked out here
     * as that node will work it out (the ends of the nodes being built are known to it, see {@code building}), and the
     * way runs from its crossing over the cells' edge to a place on that course.
     *
     * <p>Only where the way would not have been moved in its own cell; only on to a river's node of open ground (no
     * lake or sea, nor a modest river over soluble rock, which may sink, nor a node another river joins); the way in the two cells and clear of both courses for
     * its first half, the ground along it no higher over its water than in {@link #slant}. The node after is a
     * neighbour, so what is drawn stays within the two lattice cells of this node a river's lengths are looked for in.</p>
     */
    private double[] slantOn(Cell c, List<double[]> path, List<double[]> segs, int course, double courseHalf, double half,
                             double water, long d, long owner, long onTo,
                             Long2ObjectOpenHashMap<RiverNetwork.Point[]> local) {
        if (path.size() < 2 || course < 1) return null;
        double[] s = path.get(0), e = path.get(path.size() - 1);
        int at = nearestSeg(segs, segs.size(), e[0], e[1]);
        if (at < 0 || at >= course) return null;
        double[] p = path.get(path.size() - 2);
        for (int i = path.size() - 2; i >= 0; i--) {
            p = path.get(i);
            if (Math.hypot(p[0] - e[0], p[1] - e[1]) >= ENTRY_READ * grid) break;
        }
        double[] sg = segs.get(at);
        double sx = sg[2] - sg[0], sz = sg[3] - sg[1], sl2 = sx * sx + sz * sz;
        if (sl2 < 1e-9) return null;
        if (angle(e[0] - p[0], e[1] - p[1], sx, sz) <= SLANT_OVER) return null;
        double t = Math.max(0, Math.min(1, ((e[0] - sg[0]) * sx + (e[1] - sg[1]) * sz) / sl2));
        // The course of the node after, as it will be laid, joined on to this one's.
        // Only on to a node this river alone runs into: another's way in is laid by that node, which knows nothing of
        // a way laid into its cell from here, and the two might cross.
        long[] into = riverDonors(onTo, null);
        if (into.length != 1 || into[0] != owner) return null;
        List<RiverNetwork.Point> next = course(onTo, lat.receiver(onTo), into, local, new long[1]);
        List<double[]> on = new ArrayList<>(segs.subList(0, course));
        double nextHalf = courseHalf;
        for (RiverNetwork.Point q : next) {
            if (q.kind() != CHANNEL) continue;
            on.add(new double[]{q.x(), q.z(), q.ex(), q.ez(), q.water(), q.waterEnd()});
            nextHalf = Math.max(nextHalf, q.halfWidth());
        }
        if (on.size() == course) return null;
        double[] foot = slantFoot(s[0], s[1], on, on.size(), at, t, grid, Math.max(2.0 * grid, nextHalf), 3.0 * grid);
        if (foot == null) return null;
        // The cells the way may lie in beside this one: the node's it runs on into, and, found only when a place on the
        // way lies in neither, the cells that touch both whose corner may lie between: the lesser river's own, or one
        // with no river, lake or sea in it for the way to cross.
        List<Cell> also = alsoIn.get();
        also.clear();
        also.add(cell(onTo));
        boolean looked = false;
        double len = Math.hypot(foot[0] - s[0], foot[1] - s[1]);
        int n = Math.max(2, (int) Math.ceil(len / grid));
        double top = water + SLANT_RISE * h, clear = nextHalf + half;
        boolean good = !crossesWater(on, s[0], s[1], foot[0], foot[1], clear)
                && !crossesWater(segs, s[0], s[1], foot[0], foot[1], clear);
        for (int k = 1; k < n && good; k++) {
            double qx = s[0] + (foot[0] - s[0]) * k / n, qz = s[1] + (foot[1] - s[1]) * k / n;
            if (!c.contains(qx, qz) && !inAny(also, qx, qz)) {
                if (!looked) {
                    looked = true;
                    for (int slot = 0; slot < 8; slot++) {
                        long v = DrainageLattice.step(owner, slot);
                        if (v == onTo || Math.abs(DrainageLattice.ki(v) - DrainageLattice.ki(onTo)) > 1
                                || Math.abs(DrainageLattice.kj(v) - DrainageLattice.kj(onTo)) > 1) continue;
                        if (v == d || !takesRivers(v)) also.add(cell(v));
                    }
                }
                if (!inAny(also, qx, qz)) good = false;
            }
            if (good && read(qx, qz) > top) good = false;
            if (good && 2 * k < n && (distToSegs(on, qx, qz) < clear || distToSegs(segs, qx, qz) < clear)) good = false;
        }
        if (!good) {
            also.clear();
            return null;
        }
        path.clear();
        path.add(s);
        path.add(new double[]{foot[0], foot[1]});
        slantedOn.increment();
        double ox = (foot[0] - s[0]) / len + foot[3], oz = (foot[1] - s[1]) / len + foot[4], ol = Math.hypot(ox, oz);
        return new double[]{ox / ol, oz / ol, foot[2]};
    }

    /**
     * Whether the straight way from one place to another crosses any of the water drawn (SLANT_JOINS), its last
     * {@code spare} blocks left out: there it comes up to the water it joins.
     */
    static boolean crossesWater(List<double[]> segs, double ax, double az, double bx, double bz, double spare) {
        double len = Math.hypot(bx - ax, bz - az);
        if (len <= spare) return false;
        double f = (len - spare) / len, cx = ax + (bx - ax) * f, cz = az + (bz - az) * f;
        for (double[] s : segs) {
            double d1 = sideOf(s[0], s[1], s[2], s[3], ax, az), d2 = sideOf(s[0], s[1], s[2], s[3], cx, cz);
            double d3 = sideOf(ax, az, cx, cz, s[0], s[1]), d4 = sideOf(ax, az, cx, cz, s[2], s[3]);
            if ((d1 > 0) != (d2 > 0) && (d3 > 0) != (d4 > 0)) return true;
        }
        return false;
    }

    /** Which side of the line from a to b a place lies on: over zero to its left. */
    private static double sideOf(double ax, double az, double bx, double bz, double px, double pz) {
        return (bx - ax) * (pz - az) - (bz - az) * (px - ax);
    }

    /** The angle between two directions, degrees, 0 to 180. */
    static double angle(double ax, double az, double bx, double bz) {
        double l = Math.hypot(ax, az) * Math.hypot(bx, bz);
        if (l < 1e-12) return 0;
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, (ax * bx + az * bz) / l))));
    }

    /** The nearest of the first {@code count} segments to a point, or -1. */
    static int nearestSeg(List<double[]> segs, int count, double x, double z) {
        double best = Double.MAX_VALUE;
        int at = -1;
        for (int i = 0; i < count && i < segs.size(); i++) {
            double d = distToSeg(segs.get(i), x, z);
            if (d < best) {
                best = d;
                at = i;
            }
        }
        return at;
    }

    /**
     * The place down a course a way from ({@code sx}, {@code sz}) is moved to (SLANT_JOINS): from the point a share
     * {@code t} along segment {@code from}, every {@code step} blocks down the first {@code course} segments, the first
     * place the straight way to it meets the course at SLANT_TO degrees or less; where none does before {@code keep}
     * blocks short of the course's end, the place of the least angle, if that is SLANT_MOST or less. Places nearer the
     * way's start than {@code least} are passed over. As the place, the water there, the course's direction there and
     * the angle; null where the course gives none.
     */
    static double[] slantFoot(double sx, double sz, List<double[]> segs, int course, int from, double t, double step,
                              double keep, double least) {
        double room = 0;
        for (int i = from; i < course && i < segs.size(); i++) {
            double[] g = segs.get(i);
            room += Math.hypot(g[2] - g[0], g[3] - g[1]) * (i == from ? 1.0 - t : 1.0);
        }
        double[] best = null;
        for (double along = step; along <= room - keep; along += step) {
            double[] at = walkDown(segs, course, from, t, along);
            if (at == null) break;
            double wx = at[0] - sx, wz = at[1] - sz;
            if (Math.hypot(wx, wz) < least) continue;
            double a = angle(wx, wz, at[3], at[4]);
            if (best == null || a < best[5]) best = new double[]{at[0], at[1], at[2], at[3], at[4], a};
            if (a <= SLANT_TO + 1e-6) return best;
        }
        return best != null && best[5] <= SLANT_MOST ? best : null;
    }

    /**
     * The place {@code along} blocks down a course from the point a share {@code t} of the way along its segment
     * {@code from}: the place, the water there and the course's direction there, on through the segments that follow,
     * each starting where the last ends, as far as the {@code course}-th. Null where the course ends or breaks first.
     */
    static double[] walkDown(List<double[]> segs, int course, int from, double t, double along) {
        double left = along;
        for (int i = from; i < course && i < segs.size(); i++) {
            double[] s = segs.get(i);
            double len = Math.hypot(s[2] - s[0], s[3] - s[1]);
            double start = i == from ? t : 0.0;
            double room = len * (1.0 - start);
            if (left <= room && len > 1e-9) {
                double u = start + left / len;
                return new double[]{s[0] + (s[2] - s[0]) * u, s[1] + (s[3] - s[1]) * u, s[4] + (s[5] - s[4]) * u,
                        (s[2] - s[0]) / len, (s[3] - s[1]) / len};
            }
            left -= room;
            // A course whose next length does not start where this one ends has been broken off: no further.
            if (i + 1 < course && i + 1 < segs.size()) {
                double[] n = segs.get(i + 1);
                if (Math.hypot(n[0] - s[2], n[1] - s[3]) > 1e-3) return null;
            }
        }
        return null;
    }

    /**
     * Bends the end of a river's way so that it comes into the river it joins at an angle, not alongside it
     * (ENTRY_ANGLES). Real rivers meet the river they join at 50 to 90 degrees (HydroRIVERS and DEM3 drainage, round
     * 168: medians 51 to 82 degrees, one in eight under 20); routed down the ground alone a quarter of ours came in
     * under 20 degrees, running beside their river for a last length before they met it. The last steps are swung round
     * to come in at ENTRY, leaning downstream as a tributary does, from the side it comes from.
     */
    private void steer(Cell c, List<double[]> path, List<double[]> segs) {
        if (path.size() < 3) return;
        double[] e = path.get(path.size() - 1);
        double[] m = directionOnSegs(segs, e[0], e[1]);
        if (m == null) return;
        // The way in, read back from the join: the last step alone is the snap onto the river, square to it.
        double read = ENTRY_READ * grid;
        double[] p = path.get(path.size() - 2);
        for (int i = path.size() - 2; i > 0; i--) {
            p = path.get(i);
            if (Math.hypot(p[0] - e[0], p[1] - e[1]) >= read) break;
        }
        double vx = e[0] - p[0], vz = e[1] - p[1], vl = Math.hypot(vx, vz);
        if (vl < 1e-6) return;
        double cos = Math.abs(vx * m[0] + vz * m[1]) / vl;
        if (Math.toDegrees(Math.acos(Math.min(1.0, cos))) >= ENTRY_MIN) return;
        // Across the river's line towards it from the side the way comes from.
        double nx = -m[1], nz = m[0];
        if (nx * (p[0] - e[0]) + nz * (p[1] - e[1]) > 0) {
            nx = -nx;
            nz = -nz;
        }
        double a = Math.toRadians(ENTRY);
        double ax = Math.cos(a) * m[0] + Math.sin(a) * nx, az = Math.cos(a) * m[1] + Math.sin(a) * nz;
        double len = ENTRY_BACK * grid;
        double[] q = {e[0] - ax * len, e[1] - az * len};
        if (!c.contains(q[0], q[1])) return;
        // The steps the swing replaces: those within its reach of the join, the way's start never.
        while (path.size() > 2 && Math.hypot(path.get(path.size() - 2)[0] - e[0], path.get(path.size() - 2)[1] - e[1]) < len * 1.5) {
            path.remove(path.size() - 2);
        }
        path.add(path.size() - 1, q);
        steered.increment();
    }

    /** The way the water runs on the nearest of these segments to a point, as a unit vector, or null. */
    private static double[] directionOnSegs(List<double[]> segs, double x, double z) {
        double best = Double.MAX_VALUE;
        double[] out = null;
        for (double[] s : segs) {
            double d = distToSeg(s, x, z);
            if (d >= best) continue;
            double ax = s[2] - s[0], az = s[3] - s[1], l = Math.hypot(ax, az);
            if (l < 1e-6) continue;
            best = d;
            out = new double[]{ax / l, az / l};
        }
        return out;
    }

    /**
     * Carries a way that ends at a lake on until it is a block deep in the lake's water. It used to stop at the first
     * grid point the lake reached, which lies at the lake's very edge: a stream ended there with the last block or
     * two of shore still standing between it and the lake.
     */
    private void intoLake(List<double[]> path, LakeMask lake) {
        double[] end = path.get(path.size() - 1);
        if (lake.depthAt(end[0], end[1]) >= 1.0) return;
        double[] water = lake.nearestWater(end[0], end[1], 3.0 * lat.cell);
        if (water == null) return;
        double dx = water[0] - end[0], dz = water[1] - end[1], l = Math.hypot(dx, dz);
        if (l < 1e-6) {
            // On the edge's grid point already: on towards the lake's deeper water, where the next grid point is wetter.
            double best = lake.depthAt(end[0], end[1]);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                double v = lake.depthAt(end[0] + d[0] * grid, end[1] + d[1] * grid);
                if (v > best) { best = v; dx = d[0]; dz = d[1]; }
            }
            l = Math.hypot(dx, dz);
            if (l < 1e-6) return;
        }
        dx /= l;
        dz /= l;
        // A block deep, or where a shallow lake is deepest along the way: never out the other side onto its shore.
        double bestDepth = lake.depthAt(end[0], end[1]), bestT = 0.0;
        for (double t = 1.0; t <= l + 2.0 * grid; t += 1.0) {
            double v = lake.depthAt(end[0] + dx * t, end[1] + dz * t);
            if (v > bestDepth) {
                bestDepth = v;
                bestT = t;
            }
            if (v >= 1.0) break;
        }
        if (bestT > 0 && bestDepth > 0) path.add(new double[]{end[0] + dx * bestT, end[1] + dz * bestT});
    }

    private boolean isWetPoint(Cell c, boolean[] wet, double[] p) {
        int i = c.index((int) Math.round(p[0] / grid), (int) Math.round(p[1] / grid));
        return i >= 0 && wet[i] && Math.abs(c.x(i) - p[0]) < 1e-6 && Math.abs(c.z(i) - p[1]) < 1e-6;
    }

    /** The lengths as segments with their water, for joins to find. */
    private static void segments(List<RiverNetwork.Point> pts, List<double[]> segs) {
        for (RiverNetwork.Point p : pts) {
            if (p.kind() == LAKE) continue;
            segs.add(new double[]{p.x(), p.z(), p.ex(), p.ez(), p.water(), p.waterEnd()});
        }
    }

    private static boolean nearSegs(List<double[]> segs, double x, double z, double reach) {
        for (double[] s : segs) {
            if (distToSeg(s, x, z) <= reach) return true;
        }
        return false;
    }

    /** The nearest point on the segments and the water there, or null. */
    private static double[] nearestOnSegs(List<double[]> segs, double x, double z) {
        double best = Double.MAX_VALUE;
        double[] out = null;
        for (double[] s : segs) {
            double ax = s[2] - s[0], az = s[3] - s[1], len2 = ax * ax + az * az;
            double t = len2 < 1e-12 ? 0 : Math.max(0, Math.min(1, ((x - s[0]) * ax + (z - s[1]) * az) / len2));
            double px = s[0] + ax * t, pz = s[1] + az * t, d = Math.hypot(px - x, pz - z);
            if (d < best) {
                best = d;
                out = new double[]{px, pz, s[4] + (s[5] - s[4]) * t};
            }
        }
        return out;
    }

    private static double distToSeg(double[] s, double x, double z) {
        double ax = s[2] - s[0], az = s[3] - s[1], len2 = ax * ax + az * az;
        double t = len2 < 1e-12 ? 0 : Math.max(0, Math.min(1, ((x - s[0]) * ax + (z - s[1]) * az) / len2));
        return Math.hypot(s[0] + ax * t - x, s[1] + az * t - z);
    }

    /**
     * Half width from the ground a river drains: a rill a block or two across where it rises, whatever the layout,
     * and a grown river at the cap. It stays narrow a good way down, as a stream does until it has gathered a valley's
     * worth of water.
     */
    double halfFor(int area) {
        // On the ruler of the old smallest river (AREA_MIN), so a world drawing smaller streams (SMALL_STREAMS) gives
        // every river it had the width it had, and the new streams the narrowest.
        double from = RiverNetwork.AREA_MIN;
        double t = (Math.sqrt(area / from) - 1.0) / (Math.sqrt(lat.areaCap / from) - 1.0);
        t = Math.max(0.0, Math.min(1.0, t));
        return HALF_MIN + (HALF_GROWN * h - HALF_MIN) * Math.pow(t, WIDEN);
    }

    /**
     * Whether the river a length carries is a trunk: laid as wide as a river the biome is painted on, before a steep
     * stretch narrows it, so a trunk is a trunk all the way down and does not stop where it runs down a slope.
     */
    boolean trunk(long node) {
        return node == Long.MIN_VALUE || halfFor(lat.area(node)) >= RiverNetwork.RIVER_BIOME_HALF;
    }

    /**
     * How deep a channel this wide runs: a rill a block, a grown river the full depth. The full depth grew with the
     * layout, and in the tall world a river ran seven and eight blocks deep and a mountain torrent's pools eleven and
     * twelve; a river two hundred metres across is a few metres deep. In worlds made since (RIVER_SHAPES) a grown river
     * runs four blocks deep in the tall world and three in the normal one.
     */
    private double depthFor(double half) {
        double full = shapes ? DEPTH + (h > 1.0 ? 1.0 : 0.0) : DEPTH * h;
        return Math.max(DEPTH_LEAST, Math.min(full, DEPTH_BASE + DEPTH_PER_HALF * half));
    }

    /**
     * The width of a river kept steady (RIVER_SHAPES). A steep length narrowed it to seven tenths and a plunge pool
     * widened it to nearly twice, one after the other on a mountain river, so it went from fifteen blocks to five and
     * back within a few dozen. Its width now keeps within a fifth either way of its own, and changes by no more than a
     * block across every sixteen blocks down it.
     */
    private double steepNarrow() {
        return shapes ? STEEP_NARROW_SHAPED : STEEP_NARROW;
    }

    private double poolWide() {
        return shapes ? POOL_WIDE_SHAPED : POOL_WIDE;
    }

    /** Half widths along a length, held to a change of half a block every sixteen blocks, up and down. */
    private static void steady(double[] hws, double step) {
        double most = WIDTH_PER_16 * 0.5 * step / 16.0;
        for (int q = 1; q < hws.length; q++) hws[q] = Math.max(hws[q], hws[q - 1] - most);
        for (int q = hws.length - 2; q >= 0; q--) hws[q] = Math.max(hws[q], hws[q + 1] - most);
        for (int q = 1; q < hws.length; q++) hws[q] = Math.min(hws[q], hws[q - 1] + most);
        for (int q = hws.length - 2; q >= 0; q--) hws[q] = Math.min(hws[q], hws[q + 1] + most);
    }

    /**
     * The points of one length along a path, every STEP blocks: the water at each, held under the target and a block
     * under the lower bank, and never higher than just upstream.
     */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, int hold) {
        return lay(path, tS, tE, wIn, lenIn, half, kind, least, least, hold);
    }

    /** How many rivers up from a lake or the sea the water they are held at is looked for. */
    private static final int HELD_REACH = 8;

    /**
     * The water a river is held up at where it runs into another river: none, unless that river is held up itself,
     * all the way down to a lake or the sea a few rivers on. A river's own ground is only where its water is meant to be;
     * the water runs lower wherever its banks do not hold it, and the river above held up to that ground stood over the
     * rivers that joined it: water climbing up into the confluence (JOIN_BACKWATER).
     */
    private double heldBelow(long r) {
        long v = r;
        for (int i = 0; i < HELD_REACH; i++) {
            long down = lat.receiver(v);
            if (down == Long.MIN_VALUE) return Double.NEGATIVE_INFINITY;
            if (seats && underLake(down)) {
                // OUTLET_SEATS: a seated lake holds a river up at the water it stands at, under the level it filled to.
                LakeMask seat = maskOf(down);
                if (seat != null && seat.seated) return seat.water;
            }
            if (lat.isSea(down) || underLake(down)) return level(down) - 1.0;
            if (!isRiver(down)) return Double.NEGATIVE_INFINITY;
            v = down;
        }
        return Double.NEGATIVE_INFINITY;
    }

    /**
     * As above, with the water the river is held up at from its end given apart from the floor it may not fall under:
     * {@code held}, at most {@code least}.
     */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, double held, int hold) {
        return lay(path, tS, tE, wIn, lenIn, half, kind, least, held, hold, null, false);
    }

    /**
     * The ground a bank is read off: beside its lake (LAKE_OUTLETS), where the bank's sample falls in the lake's own
     * water the lake holds the river at its level there; read as the hollow's floor, it clamped a river along the shore
     * under the lake it was meant to keep level with.
     */
    private double bank(LakeMask lake, boolean beside, double x, double z) {
        double g = read(x, z);
        return lake != null && beside && lake.depthAt(x, z) > 0 ? Math.max(g, lake.water + 1.0) : g;
    }

    /**
     * As above, and since RIVER_JOINS held at the water of the lake {@code outOf} the way leaves, where the sample falls
     * in it.
     */
    private double bank(LakeMask lake, boolean beside, LakeMask outOf, double x, double z) {
        double g = bank(lake, beside, x, z);
        return outOf == null ? g : heldBy(g, outOf.depthAt(x, z), outOf.water);
    }

    /** A bank's sample {@code g} in a lake's water ({@code depth} over 0) read as standing a block over that water. */
    static double heldBy(double g, double depth, double water) {
        return depth > 0 ? Math.max(g, water + 1.0) : g;
    }

    /**
     * RIVER_JOINS: the most a way out of a lake whose banks fell in that lake's water ({@code lake}, see {@link #heldBy})
     * is held up at from its end: {@code held}, the water of the river it joins, but never more than a block over the
     * lake, so it stands at most a block over the lake beside it. Where the river it joins stands higher, the way comes
     * to its end under it.
     */
    static double wayOutHeld(double held, double lake) {
        return Math.min(held, lake + 1.0);
    }

    /** How many rivers on from a lake's own outflow still keep its level where they run beside it (LAKE_OUTLETS). */
    static final int OUTLET_CARRY = 2;

    /**
     * The lake a river runs out of, itself or up to {@code depth} rivers up its main stem, with how many rivers on
     * from the lake's own outflow it is; null where its main inflow is no lake's that near.
     */
    private LakeMask outletLake(long main, int[] on) {
        long v = main;
        for (int k = 0; k <= OUTLET_CARRY; k++) {
            if (v == Long.MIN_VALUE) return null;
            if (underLake(v)) {
                on[0] = k;
                return maskOf(v);
            }
            if (!isRiver(v)) return null;
            long[] ds = riverDonors(v, null);
            if (ds.length == 0) return null;
            v = ds[0];
        }
        return null;
    }

    /** How near a lake's water, past its own half width, a river out of the lake still keeps the lake's level (LAKE_OUTLETS). */
    static final double OUTLET_NEAR = 16.0;
    /** The biggest fall from the held level outside the lake's water left where it is (LAKE_OUTLETS). */
    static final double OUTLET_FALL = 4.0;
    /** OUTLET_SEATS: how many points a river out of a seated lake is laid on for each one of any other river's. */
    static final int SEAT_FINE = 4;

    /**
     * As above, for the river out of {@code lake} when given (LAKE_OUTLETS): it keeps the lake's level, {@code wIn},
     * for as long as it runs within its half width and {@link #OUTLET_NEAR} blocks of the lake's water, and comes down
     * from there to the end it runs to. Held for its first {@code hold} points only, a river that ran on along the shore
     * stood under the lake the whole way: the lake a table over the valley, and between the gorge it cut through the
     * lake's rim and the lake, fins of rock.
     */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, double held, int hold, LakeMask lake,
                                         boolean carry) {
        return lay(path, tS, tE, wIn, lenIn, half, kind, least, held, hold, lake, carry, null);
    }

    /**
     * As above, for a way over a lake's dry cells (DRY_LAKE_WAYS): {@code holds} the lake, whose own water holds the way
     * at its level wherever a bank's sample falls in it. Read as the hollow's floor, the way came down blocks under the
     * lake past the first pond it ran by, and stood under the lake's water from there on.
     */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, double held, int hold, LakeMask lake,
                                         boolean carry, LakeMask holds) {
        return lay(path, tS, tE, wIn, lenIn, half, kind, least, held, hold, lake, carry, holds, least, true);
    }

    /**
     * How many points a length is laid on for each one of an ordinary river's (OUTLET_SEATS): {@link #SEAT_FINE} out of
     * a seated lake ({@code lake}), or over a seated lake's dry cells ({@code holds} with {@code fineHolds}); one
     * anywhere else, a way into a seated lake's water included.
     */
    static int fineFor(LakeMask lake, LakeMask holds, boolean fineHolds) {
        return (lake != null && lake.seated) || (holds != null && holds.seated && fineHolds) ? SEAT_FINE : 1;
    }

    /**
     * A point's water as {@code lay} works it out, the water before it {@code w}, the floor it is held up to
     * {@code floorW}, where it would come down to {@code target} and its banks {@code rim}: held up to the floor only
     * as far as a bank can be built up to hold it ({@link #BANK_HOLD} over a block under them); past that the water
     * steps down, never over the water before it.
     */
    static double stepWater(double w, double floorW, double target, double rim) {
        return Math.min(w, Math.max(Math.min(floorW, rim - 1.0 + BANK_HOLD), Math.min(target, rim - 1.0)));
    }

    /**
     * The backwater on a length's points: from its end up, each point's water {@code qw} under {@code held} is raised to
     * it, until a point already at it or one whose banks {@code qr} cannot be built up to hold it ({@link #BANK_HOLD}
     * over a block under them). Nothing caps it at the water the length comes in at: that is for {@code held} to be.
     * Gives how many points were raised.
     */
    static int holdBack(double[] qw, double[] qr, int n, double held) {
        int raised = 0;
        for (int q = n; q >= 0; q--) {
            if (qw[q] >= held) break;
            if (qr[q] - 1.0 + BANK_HOLD < held) break;
            qw[q] = held;
            raised++;
        }
        return raised;
    }

    /**
     * As above, with the most the water may be held up at from its end given apart from the floor (RIVER_HOLDS):
     * {@code held}, at most {@code cap} (see {@link #holdCap}), where it was at most {@code least}; and with whether a
     * seated lake given as {@code holds} lays the length on its fine points ({@code fineHolds}): a way over its dry
     * cells is, a way into it is not.
     */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, double held, int hold, LakeMask lake,
                                         boolean carry, LakeMask holds, double cap, boolean fineHolds) {
        return lay(path, tS, tE, wIn, lenIn, half, kind, least, held, hold, lake, carry, holds, cap, fineHolds, null);
    }

    /**
     * As above, with the lake a way out of it leaves given ({@code outOf}, RIVER_JOINS): where a bank's sample falls in
     * that lake's water it is read as standing a block over it (see {@link #heldBy}); null as before.
     */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, double held, int hold, LakeMask lake,
                                         boolean carry, LakeMask holds, double cap, boolean fineHolds, LakeMask outOf) {
        return lay(path, tS, tE, wIn, lenIn, half, kind, least, held, hold, lake, carry, holds, cap, fineHolds, outOf, null, null, null);
    }

    /**
     * As above, with the water of the river this length runs into where it comes in, asked for only where a steep run
     * comes to the length's end (RIVER_FALLS, {@link FallPlan}): null where it runs into no river, or before. And with the
     * rivers that end in it on the way, {@code met} (LOOSE_RIVERS, {@link #metAt}): null before. And with what a creek is
     * laid by, {@code creek} (CREEK_MOUTHS, {@link #creek}): null for any wider river that comes into no lake
     * (WIDE_MOUTHS), and before.
     */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, double held, int hold, LakeMask lake,
                                         boolean carry, LakeMask holds, double cap, boolean fineHolds, LakeMask outOf,
                                         java.util.function.DoubleSupplier joinWater, List<double[]> met, Creek creek) {
        return lay(path, tS, tE, wIn, lenIn, half, kind, least, held, hold, lake, carry, holds, cap, fineHolds, outOf, joinWater, met,
                creek, null);
    }

    /** As above, let down to the lake it comes into (LEVEL_MOUTHS, {@code mouth}, {@link #mouthOf}); null as before. */
    private List<RiverNetwork.Point> lay(List<double[]> path, double tS, double tE, double wIn, double lenIn,
                                         double half, byte kind, double least, double held, int hold, LakeMask lake,
                                         boolean carry, LakeMask holds, double cap, boolean fineHolds, LakeMask outOf,
                                         java.util.function.DoubleSupplier joinWater, List<double[]> met, Creek creek, Mouth mouth) {
        // Never under the water this length runs into, and never over where it started: the floor is only a floor.
        double floorW = Math.min(least, wIn);
        int m = path.size();
        double[] cum = new double[m];
        for (int k = 1; k < m; k++) {
            cum[k] = cum[k - 1] + Math.hypot(path.get(k)[0] - path.get(k - 1)[0], path.get(k)[1] - path.get(k - 1)[1]);
        }
        double len = cum[m - 1];
        // OUTLET_SEATS: out of a lake seated at its lip the points lie a quarter as far apart. Past the lip the ground
        // falls as it will, and the water is held a block under the banks at every point: on points a length apart it
        // either hung over a drop that came between two of them or was taken down a length too soon.
        int fine = fineFor(lake, holds, fineHolds);
        int n =Math.max(1, (int) Math.ceil(len * fine / (STEP * h)));
        hold *= fine;
        double[] qx = new double[n + 1], qz = new double[n + 1], qw = new double[n + 1], qg = new double[n + 1];
        double[] qr = new double[n + 1];
        int seg = 0;
        double w = wIn;
        // LEVEL_MOUTHS: the water as it is let down to the lake ahead, beside the water it would have had (w).
        double let = wIn;
        // How far each point is let down: a bank that was a hillside's by the river's own water is no gorge's wall for it.
        double[] letDown = mouth == null ? null : new double[n + 1];
        // RIVER_JOINS: whether any bank sample fell in the water of the lake the way leaves (outOf).
        boolean besideOutOf = false;
        // Beside its lake until the first point further from the lake's water than the river's half width and
        // OUTLET_NEAR; from there on, never beside it again, however the river turns.
        boolean beside = lake != null;
        int from = hold;
        double reach = half + OUTLET_NEAR;
        // RIVER_FALLS: whether any point was laid at a designed water (Yellowstone's falls are its own).
        boolean designedAny = false;
        for (int q = 0; q <= n; q++) {
            double want = len * q / n;
            while (seg < m - 2 && cum[seg + 1] < want) seg++;
            int nextSeg = Math.min(m - 1, seg + 1);
            double span = cum[nextSeg] - cum[seg];
            double f = span < 1e-9 ? 0 : (want - cum[seg]) / span;
            double[] a = path.get(seg), b = path.get(nextSeg);
            double x = a[0] + (b[0] - a[0]) * f, z = a[1] + (b[1] - a[1]) * f;
            // Out of a lake the river keeps the lake's level for its first few points, so the drop comes where the
            // river leaves the water behind, not at the lake's edge.
            double target;
            // Left behind too where the ground under the river falls away from the lake's level: a lake on a shelf
            // spills over its edge there, and held level the river stood as a wall of water over the valley below.
            if (beside && lake.distanceToWater(x, z, reach + lake.grid) > reach) {
                beside = false;
                from = Math.max(hold, q);
            }
            // Beside the lake to the end: the next river on keeps the level where it is still beside the lake
            // (carry), or this one comes down in its last length.
            if (beside) from = carry ? q + 1 : Math.min(q + 1, n);
            if (from <= hold && !(lips && lake != null)) {
                // Away from the lake within its first points: as before. (Not since LAKE_LIPS: half way down to the next
                // node at once was a sharp drop just out of the lake; the river comes down evenly from the lake's level.)
                target = q < hold ? wIn : tS + (tE - tS) * q / n;
            } else {
                // Level beside the lake, then down evenly from the lake's level to the end.
                target = q < from ? wIn : wIn + (tE - wIn) * (q - from + 1) / (double) (n - from + 1);
            }
            // Where the world lays the river's water out by design (Yellowstone's canyon and its falls), that is the
            // water, under whatever has come before it.
            double designed = ground.designedWater(x, z);
            if (!Double.isNaN(designed)) {
                target = designed;
                designedPoints.increment();
                designedAny = true;
            }
            // The banks: the lowest ground either side, just past where the cut wall stops. How wide the channel is
            // drawn depends on how fast the water falls, which is what is being worked out, so both the narrowest
            // and the widest it can be drawn are read.
            double tx = b[0] - a[0], tz = b[1] - a[1], tl = Math.hypot(tx, tz);
            double dx = tl < 1e-9 ? 0 : -tz / tl, dz = tl < 1e-9 ? 0 : tx / tl;
            double narrowest = Math.max(HALF_MIN, half * steepNarrow()), widest = half * poolWide();
            double in = narrowest + BANK_RISE * h + 1.0, out = widest + BANK_RISE * h + 1.0;
            LakeMask bl = holds != null ? holds : lake;
            boolean bb = beside || holds != null;
            double rim;
            if (outOf == null) {
                rim = Math.min(Math.min(bank(bl, bb, x + dx * out, z + dz * out), bank(bl, bb, x - dx * out, z - dz * out)),
                        Math.min(bank(bl, bb, x + dx * in, z + dz * in), bank(bl, bb, x - dx * in, z - dz * in)));
            } else {
                double ox0 = x + dx * out, oz0 = z + dz * out, ox1 = x - dx * out, oz1 = z - dz * out;
                double ix0 = x + dx * in, iz0 = z + dz * in, ix1 = x - dx * in, iz1 = z - dz * in;
                if (outOf.depthAt(ox0, oz0) > 0 || outOf.depthAt(ox1, oz1) > 0
                        || outOf.depthAt(ix0, iz0) > 0 || outOf.depthAt(ix1, iz1) > 0) besideOutOf = true;
                rim = Math.min(Math.min(bank(bl, bb, outOf, ox0, oz0), bank(bl, bb, outOf, ox1, oz1)),
                        Math.min(bank(bl, bb, outOf, ix0, iz0), bank(bl, bb, outOf, ix1, iz1)));
            }
            // CREEK_MOUTHS: where the creek's way comes into its lake, the lake's water holds it at its banks; and so
            // any wider river's (WIDE_MOUTHS).
            if (creek != null && creek.lake() != null && holds == null) {
                rim = creekRim(creek.lake(), rim, x, z, dx, dz, in, out);
            }
            // Held up to the floor only as far as a bank can be built up to hold it; past that the water steps down.
            double lw = stepWater(w, floorW, target, rim);
            // LOOSE_RIVERS: past the place another river comes in at, never over that one's water.
            if (met != null) for (double[] v : met) if (want >= v[0] - 1e-6) lw = Math.min(lw, v[1]);
            if (rim - 1.0 < Math.min(w, target)) bankClamps.increment();
            w = lw;
            qx[q] = x;
            qz[q] = z;
            qw[q] = w;
            if (mouth != null) {
                // Out of a lake of its own the river keeps that lake's level first, and is let down little by little: by how
                // far it is from that lake's water, the same in the next river's cell.
                double allowed = LevelMouths.MOST;
                if (lake != null) {
                    double gone = lake.distanceToWater(x, z, reach + LevelMouths.MOST * LevelMouths.OUTLET);
                    allowed = Math.max(0.0, Math.min(allowed, (gone - reach) / LevelMouths.OUTLET));
                }
                // What it may be let down from is the place's own water, never the water above, which is let down already.
                double own = Math.max(Math.min(floorW, rim - 1.0 + BANK_HOLD), Math.min(target, rim - 1.0));
                qw[q] = let = Math.min(let, w <= mouth.level() || !Double.isNaN(designed) ? w : LevelMouths.water(w, own, mouth.level(),
                        mouth.flat(), mouth.lake().distanceToWater(x, z, LevelMouths.reach(w, mouth.level(), mouth.flat())), allowed));
                // Let down in the cell above it comes in at the lake's level already, and nothing here says from where.
                letDown[q] = Math.abs(let - mouth.level()) < 1e-3 ? LevelMouths.MOST : Math.min(LevelMouths.MOST, Math.max(0.0, Math.max(w, own) - let));
            }
            qg[q] = read(x, z);
            qr[q] = rim;
        }
        // A fall out of the held level outside the lake's water (LAKE_OUTLETS): taken back into the lake. The water
        // between two points is read along the line between them, and held at the lake's level up to a point whose banks
        // then fell away, the river came down that length as a slope of water hung over the valley below (a lake on a
        // shelf); the lake's own fall at its edge comes down instead. (Not out of a seated lake, OUTLET_SEATS: its water
        // ends at its lip, and finely laid the river is under its banks all the way down from there.)
        if (lake != null && fine == 1) {
            for (int q = n - 1; q >= 0; q--) {
                // LAKE_LIPS: held is also a point still on its even way down from the lake's level (the banks have not
                // taken it lower): the fall after it is as much the lake's shelf giving out.
                double level = !lips || q < from ? wIn : wIn + (tE - wIn) * (q - from + 1) / (double) (n - from + 1);
                if (qw[q] < level - 1e-6 || qw[q] - qw[q + 1] <= OUTLET_FALL) continue;
                if (lake.depthAt(qx[q + 1], qz[q + 1]) > 0) continue;
                if (lips) {
                    // LAKE_LIPS: where the fall would be taken back from, the last point in the lake's water (or the
                    // river's first); with a length or more of the lake's shelf between it and the fall, the river
                    // comes down that shelf as a ramp, cut into it, and the lake keeps its level at its edge.
                    int k0 = q;
                    while (k0 > 0 && lake.depthAt(qx[k0], qz[k0]) <= 0) k0--;
                    if (k0 < q) {
                        rampDown(qw, k0, q, qw[q + 1]);
                        sillRamps.increment();
                        q = k0;
                        continue;
                    }
                }
                for (int k = q; k >= 0; k--) {
                    qw[k] = qw[q + 1];
                    if (lake.depthAt(qx[k], qz[k]) > 0) break;
                }
            }
        }
        // Backwater. A river whose water comes to its end lower than the water it runs into -- a lake filled to its
        // spill level, a river standing higher at the join -- does not step up into it: the lake reaches back up the
        // channel, level, as far as the channel's banks hold that level and the river's own water is under it. Left
        // as it was, the river ended a few blocks under the lake with falling water hung from the lake's edge down to
        // it, drawn running the way the river runs: water climbing a waterfall.
        // Only where the floor is the water run into: a length out of a lake passes its own start as the floor, and
        // raising that would lift a lake's outflow back up to the lake. The banks may be built up as far as the water
        // may be held over them anywhere else. Into a hollow no lake is drawn in, the floor is the hollow's floor and the
        // water may be held up as far as the hollow's own water (RIVER_HOLDS): the cap, elsewhere the floor.
        held = Math.min(held, cap);
        // LEVEL_MOUTHS: and to the lake it comes into, however little it stands under it.
        double under = 0.5;
        if (mouth != null) {
            // The same block of water, told at the height the rule brings the river to: held at the lake's own fraction of
            // it the reach was lifted back up. Only a river's own course is held up to a lake further on: a way into other
            // water ends at that water.
            boolean same = Math.floor(held) == Math.floor(mouth.level());
            if (same) held = mouth.level();
            else if (lake == null && kind == CHANNEL) held = Math.max(held, mouth.level());
            if (same || lake == null) under = 1e-4;
        }
        // RIVER_JOINS: a way out of a lake that runs beside it is held at most a block over that lake (wayOutHeld):
        // its banks there are the lake's water read a block over it, and the backwater, which holds water up to a block
        // over the banks, stood it two blocks over the lake beside it where the river it joins stood that high.
        if (besideOutOf) held = wayOutHeld(held, outOf.water);
        if ((kind == CHANNEL || least != wIn || mouth != null) && held > qw[n] + under) backwater.add(holdBack(qw, qr, n, held));
        double step = len / n;
        if (met != null) {
            for (double[] v : met) for (int q = Math.min(n, (int) Math.ceil(v[0] / step - 1e-6)); q <= n; q++) qw[q] = Math.min(qw[q], v[1]);
        }
        // RIVER_FALLS: a steep reach of a river's own course comes down as a fall at its top (FallPlan), the water below
        // it lowered to the reach's end, never raised. Not beside or held at a lake (the points before from), not where
        // the world lays the water out by design, not on a seated lake's finely laid way out.
        double[] lipT = null;
        // RIVER_FALLS: per length with a fall, the water over its lip and under it (the length runs down to the one, falls
        // to the other and runs on down to its end).
        double[] lipUp = null, lipDown = null;
        if (falls && kind == CHANNEL && fine == 1 && !designedAny
                && FallPlan.anySteep(qw, n, step, lake == null ? 0 : from, FALL_SLOPE)) {
            lipUp = new double[n];
            lipDown = new double[n];
            // FALL_BREAKS: room for FallBreaks' own counts after FallPlan's four (breaks, cascade steps, steps at a join).
            int[] counts = new int[fallBreaks ? FALL_COUNTS : 4];
            // Where the length's last stretch is steep, the run may end where it joins another river: at that river's
            // water, asked for only then.
            double endTo = joinWater != null && n >= 1 && FallPlan.steep(qw, n - 1, step, FALL_SLOPE)
                    ? joinWater.getAsDouble() : Double.NaN;
            // The falls' dice, from the world and where the length starts, so the same falls come out whichever chunk
            // asks for the river first; the rock at each point read off the lithology, never off the world's blocks.
            long dice = com.jeladastudios.ftsgeology.util.SeedHash.hash(seed, (int) Math.floor(qx[0]), (int) Math.floor(qz[0]),
                    0x46414C4C53L);
            if (fallBreaks) {
                // FALL_BREAKS: a fall only where the ground the river is laid over breaks, read along the length off a
                // memo of its own (GroundAlong); a cascade of low steps down a steep run that does not.
                lipT = FallBreaks.lay(qw, n, step, lake == null ? 0 : from, FALL_SLOPE, FALL_LEAST, FALL_MAX, floorW,
                        lowestWater(qg, n, half), endTo, counts, dice, new GroundAlong(qx, qz, qg, n, step), lipUp, lipDown);
                fallBreaksLaid.add(counts[4]);
                fallSteps.add(counts[5]);
                fallSeams.add(counts[6]);
            } else {
                lipT = FallPlan.lay(qw, n, step, lake == null ? 0 : from, FALL_SLOPE, FALL_LEAST, FALL_MAX,
                        FALL_BELOW, Math.min(0.5, FALL_LIP_IN * h / Math.max(step, 1e-6)), floorW, lowestWater(qg, n, half),
                        endTo, counts, 2.0 * half, dice, rockHardness(qx, qz, qw, qg), lipUp, lipDown);
            }
            fallRuns.add(counts[0]);
            fallsShort.add(counts[1]);
            fallEnds.add(counts[3]);
        }
        List<RiverNetwork.Point> pts = new ArrayList<>(n);
        double[] wide = new double[n + 1], deeper = new double[n + 1];
        Arrays.fill(wide, 1.0);
        // RIVER_FALLS: the plunge pool under each river fall, dug first, out of the fall's height; the points it is dug
        // at get no second pool from the loop after.
        boolean[] fallPooled = null;
        if (lipT != null) {
            fallPooled = new boolean[n + 1];
            for (int q = 0; q < n; q++) {
                if (Double.isNaN(lipT[q])) continue;
                double dig = shallow(creek) ? 0.0 : Math.min(FALL_POOL * (lipUp[q] - lipDown[q]), FALL_POOL_MAX * h);
                // FALL_BREAKS: a cascade's step gets its small pool dug (under a block deep), but the river is not
                // widened for it; only a fall's pool is.
                boolean stepOnly = cascadeStep(lipUp, lipDown, q);
                for (int i = 1; i <= FALL_POOL_RUN && q + i <= n; i++) {
                    if (!stepOnly) wide[q + i] = poolWide();
                    deeper[q + i] = Math.max(deeper[q + i], dig * (1.0 - i / (double) (FALL_POOL_RUN + 1)));
                }
                for (int i = 1; i <= 2 && q + i <= n; i++) fallPooled[q + i] = true;
            }
        }
        // A plunge pool at the foot of every fall: where the water has come down far in the last two points' length
        // and runs on about level, the bed is scoured deeper for a few points. Counted over two points, because a fall
        // no longer has to land inside one length; the water's own level is the pool's, only the floor goes down.
        int pooled = -1 << 20;
        for (int q = 1; q <= n; q++) {
            double fall = qw[Math.max(0, q - 2 * fine)] - qw[q];
            if (fall < POOL_FALL * h) continue;
            if (fallPooled != null && fallPooled[q]) continue;
            if (q < n && qw[q] - qw[Math.min(n, q + fine)] > fall * 0.5) continue;
            // Finely laid (OUTLET_SEATS), a fall is seen from every point of the two lengths after it: one pool to it.
            if (fine > 1 && q - pooled < 2 * fine) continue;
            pooled = q;
            double dig = Math.min(POOL_DIG * fall, shapes ? POOL_DIG_SHAPED : POOL_DIG_MAX * h);
            // Under a designed fall (Yellowstone's), a plunge pool half as deep as the fall is high.
            if (!Double.isNaN(ground.designedWater(qx[q], qz[q]))) dig = Math.min(DESIGNED_POOL * fall, DESIGNED_POOL_MAX);
            // CREEK_MOUTHS: a creek has not the water to dig one.
            else if (shallow(creek)) dig = 0.0;
            pools.increment();
            for (int k = q; k <= Math.min(n, q + POOL_RUN * fine - 1); k++) {
                wide[k] = poolWide();
                deeper[k] = Math.max(deeper[k], dig);
            }
        }
        double[] hws = new double[n];
        for (int q = 0; q < n; q++) {
            double fall = (qw[q] - qw[q + 1]) / Math.max(step, 1e-6);
            double t = Math.max(0.0, Math.min(1.0, 1.0 - (fall - STEEP_FROM) / STEEP_OVER));
            double gentle = t * t * (3.0 - 2.0 * t);
            double narrow = steepNarrow() + (1.0 - steepNarrow()) * gentle;
            hws[q] = Math.max(HALF_MIN, half * narrow) * Math.max(wide[q], wide[q + 1]);
        }
        // No point narrower than its neighbours allow: a width comes down and goes back up gradually.
        double widthStep = fine == 1 ? WIDTH_STEP : Math.pow(WIDTH_STEP, 1.0 / fine);
        for (int q = 1; q < n; q++) hws[q] = Math.max(hws[q], hws[q - 1] / widthStep);
        for (int q = n - 2; q >= 0; q--) hws[q] = Math.max(hws[q], hws[q + 1] / widthStep);
        if (shapes) steady(hws, step);
        for (int q = 0; q < n; q++) {
            double hw = hws[q];
            double depth = creekDepth(creek, creek != null && creek.lake() != null, depthFor(hw));
            double bedS = qw[q] - depth - deeper[q], bedE = qw[q + 1] - depth - deeper[q + 1];
            double cutS = gorge(qg[q], letDown == null ? qw[q] : qw[q] + letDown[q], bedS, hw);
            double cutE = gorge(qg[q + 1], letDown == null ? qw[q + 1] : qw[q + 1] + letDown[q + 1], bedE, hw);
            if (cutS > 0) gorges.increment();
            // LEVEL_MOUTHS: no gorge there, but the river's wall climbs on as far as the river was let down
            // (RiverNetwork.floorAt): that much told as a gorge under nought.
            if (letDown != null) {
                if (cutS <= 0) cutS = -letDown[q];
                if (cutE <= 0) cutE = -letDown[q + 1];
            }
            // A designed fall inside this length: the water held level to the lip and dropped there at once, so it comes
            // down as a fall and not as a slope of water the length long. Two lengths meeting at the lip, the upper at
            // the upper water, the lower at the lower: a length between them falling across a block was the nearest to
            // the columns beside the lip, which took a level part way down from it, a step of water hung beside the fall.
            double lip = fallAt(qx[q], qz[q], qx[q + 1], qz[q + 1], qw[q], qw[q + 1]);
            if (Double.isNaN(lip) && lipT != null && !Double.isNaN(lipT[q])) {
                // RIVER_FALLS: the river's own fall, split at its lip as a designed fall is. The upper piece, as narrow as a
                // steep length is drawn, runs level at the lip's water on its rock bed; the lower lies level at the pool's
                // water, as wide as a pool and dug as deep as the pool is under the fall. Marked, so the network keeps the
                // step sharp and the banks beside the lip stand at the upper water. Narrower than the pool, the upper water
                // comes to the lip inside the pool's width, and none of it stands over the pool's wall.
                lip = lipT[q];
                double ux = qx[q + 1] - qx[q], uz = qz[q + 1] - qz[q];
                float ax = (float) (qx[q] + ux * lip), az = (float) (qz[q] + uz * lip);
                float head = (float) (lenIn + step * q);
                double hwLow, hwTop;
                boolean stepOnly = cascadeStep(lipUp, lipDown, q);
                if (fallBreaks) {
                    // FALL_BREAKS: a cascade's step no wider than the river, its upper water LIP_INSIDE inside the
                    // lower's either side (the lower widened for it on a narrow stream); a fall's curtain a little wider
                    // than the river over the lip (a chute two blocks wide hung from a stream five wide before), and its
                    // pool one and three quarter times that river, no wider than the banks were read for the water
                    // (FallBreaks.pieceWidths).
                    double[] two = FallBreaks.pieceWidths(stepOnly, hw, q > 0 ? hws[q - 1] : hw, half * poolWide(),
                            HALF_MIN, LIP_INSIDE, half * poolWide() + BANK_RISE * h);
                    hwTop = two[0];
                    hwLow = two[1];
                } else {
                    hwLow = Math.max(hw, half * poolWide());
                    // The lip's width drawn for each fall (round 316): a narrow chute here, as wide as a steep length there, never
                    // under the narrowest stream, and LIP_INSIDE inside the pool's either side, so the curtain under the lip
                    // hangs with the pool's water beside it and never over the pool's bank.
                    double lipWide = 0.6 + 0.2 * com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                            com.jeladastudios.ftsgeology.util.SeedHash.hash(seed, (int) Math.floor(ax), (int) Math.floor(az), 0x4C4950L));
                    hwTop = Math.min(Math.min(hw, hwLow - LIP_INSIDE),
                            Math.max(HALF_MIN, half * steepNarrow() * lipWide / 0.8));
                    hwTop = Math.max(HALF_MIN, hwTop);
                }
                // Round 316: the water runs down to the lip in rapids (up), falls, and runs on down from the pool (down).
                double up = lipUp[q], down = lipDown[q];
                double dig = shallow(creek) ? 0.0 : Math.min(FALL_POOL * (up - down), FALL_POOL_MAX * h);
                double lowDepth = creekDepth(creek, true, depthFor(hwLow));
                double bedTop = qw[q] - depthFor(hwTop), bedTopE = up - depthFor(hwTop);
                double bedLow = down - lowDepth - dig, bedLowE = qw[q + 1] - lowDepth - dig;
                // The gorge at the lip is cut from the ground there, which stands about the upper water: the pool's
                // piece cut only as deep as the ground at its far end left the lip's ground standing across the pool.
                double gLip = read(ax, az);
                double cutTop = gorge(qg[q], qw[q], bedTop, hwTop), cutTopE = gorge(gLip, up, bedTopE, hwTop);
                double cutLow = gorge(gLip, down, bedLow, hwLow), cutLowE = gorge(qg[q + 1], qw[q + 1], bedLowE, hwLow);
                pts.add(new RiverNetwork.Point((float) qx[q], (float) qz[q], ax, az, (float) qw[q], (float) up,
                        (float) bedTop, (float) bedTopE, (float) hwTop, head, (float) cutTop, (float) cutTopE, kind, FALL_TOP,
                        Long.MIN_VALUE));
                pts.add(new RiverNetwork.Point(ax, az, (float) qx[q + 1], (float) qz[q + 1], (float) down,
                        (float) qw[q + 1], (float) bedLow, (float) bedLowE, (float) hwLow, (float) (head + step * lip),
                        (float) cutLow, (float) cutLowE, kind, FALL_FOOT, Long.MIN_VALUE));
                // FALL_BREAKS: a cascade's steps are counted apart (fallSteps), not as falls.
                if (!stepOnly) riverFalls.increment();
                continue;
            }
            if (!Double.isNaN(lip)) {
                double ux = qx[q + 1] - qx[q], uz = qz[q + 1] - qz[q];
                float ax = (float) (qx[q] + ux * lip), az = (float) (qz[q] + uz * lip);
                float hwf = (float) hw, head = (float) (lenIn + step * q);
                pts.add(new RiverNetwork.Point((float) qx[q], (float) qz[q], ax, az, (float) qw[q], (float) qw[q],
                        (float) bedS, (float) bedS, hwf, head, (float) cutS, (float) cutS, kind, (byte) 0, Long.MIN_VALUE));
                pts.add(new RiverNetwork.Point(ax, az, (float) qx[q + 1], (float) qz[q + 1], (float) qw[q + 1],
                        (float) qw[q + 1], (float) bedE, (float) bedE, hwf, (float) (head + step * lip), (float) cutE,
                        (float) cutE, kind, (byte) 0, Long.MIN_VALUE));
                designedFalls.increment();
                continue;
            }
            pts.add(new RiverNetwork.Point((float) qx[q], (float) qz[q], (float) qx[q + 1], (float) qz[q + 1],
                    (float) qw[q], (float) qw[q + 1], (float) bedS, (float) bedE,
                    (float) hw, (float) (lenIn + step * q), (float) cutS, (float) cutE, kind, (byte) 0, Long.MIN_VALUE));
        }
        return pts;
    }

    /**
     * CREEK_MOUTHS: what a creek, a river no wider than {@link #CREEK_HALF} either side, is laid by: the drawn lake it
     * comes into along the way being laid, or null where it comes into none. {@code wide} is a wider river (WIDE_MOUTHS):
     * the lake holds it as it holds a creek, but it keeps its own depth and its pools.
     */
    record Creek(LakeMask lake, boolean wide) {
        Creek(LakeMask lake) {
            this(lake, false);
        }
    }

    /** Whether what a river is laid by is a creek's, so it runs shallow and digs no pools; not for a wider river. */
    private static boolean shallow(Creek creek) {
        return creek != null && !creek.wide();
    }

    /**
     * What a river {@code own} wide either side is laid by as a creek, coming into the drawn lake over node {@code into}
     * (null for none). A wider river, drawn as {@code node}, is laid by the lake it comes into itself or a river or two
     * further on (WIDE_MOUTHS, {@link #lakeOn}): its banks fall in that lake's water before its own course ends, and so do
     * those of a river that joins it by the shore. Null for a wider river that comes into none, and in every world made
     * before CREEK_MOUTHS.
     */
    private Creek creek(double own, Long into, long node) {
        if (creeks && own <= CREEK_HALF) return new Creek(into == null ? null : maskOf(into));
        if (!wideMouths) return null;
        long on = into != null ? into : lakeOn(node);
        LakeMask lake = on == Long.MIN_VALUE ? null : maskOf(on);
        return lake == null ? null : new Creek(lake, true);
    }

    /** How many nodes on from a river the lake it comes into is looked for ({@link #lakeOn}). */
    private static final int INTO_REACH = 3;

    /**
     * WIDE_MOUTHS: the lake's node the river drawn as {@code node} comes into, itself or as one that joins such a river
     * just before it; MIN_VALUE where none is that near, and for a way or a river's start under a lake.
     */
    private long lakeOn(long node) {
        if (node == Long.MIN_VALUE || underLake(node)) return Long.MIN_VALUE;
        long v = node;
        for (int k = 0; k < INTO_REACH; k++) {
            v = lat.receiver(v);
            if (v == Long.MIN_VALUE || underLake(v)) return v;
        }
        return Long.MIN_VALUE;
    }

    /**
     * LEVEL_MOUTHS: the lake a river comes down to, the level of its water where the river comes in, and how far up from
     * that water the river stands at it.
     */
    record Mouth(LakeMask lake, double level, double flat) {}

    /**
     * LEVEL_MOUTHS: the mouth the river drawn as {@code node} comes down to, itself or a river or two further on
     * ({@link #lakeOn}); null where there is none that near, and in every world made before. The level and the width are the
     * river's that comes into the lake, whichever river asks, so all that meet on the way are held to one water.
     */
    private Mouth mouthOf(long node) {
        if (!levelMouths || node == Long.MIN_VALUE || underLake(node)) return null;
        long v = node;
        for (int k = 0; k < INTO_REACH; k++) {
            long r = lat.receiver(v);
            if (r == Long.MIN_VALUE) return null;
            if (underLake(r)) {
                LakeMask lake = maskOf(r);
                if (lake == null) return null;
                double[] at = handoff(v, r), by = lake.nearestWater(at[0], at[1], lat.cell);
                return new Mouth(lake, LevelMouths.level(by == null ? lake.water : lake.waterAt(by[0], by[1])), LevelMouths.flat(halfFor(lat.area(v)), FUNNEL_LONG, STEP * h));
            }
            v = r;
        }
        return null;
    }

    /** Whether the river drawn as {@code node} comes into {@code lake} ({@link #lakeOn}): not a river or a way out of it. */
    boolean comesInto(long node, LakeMask lake) {
        long on = lakeOn(node);
        if (on == Long.MIN_VALUE) return false;
        DrainageLattice.Lake l = lat.lakeOf(on);
        return l != null && l.owner == lake.owner;
    }

    /**
     * WIDE_MOUTHS: how far under a lake's water a river's bed lies in the lake where its own lies {@code depth} under it:
     * no deeper than {@link #MOUTH_DEEP} at the shore, {@code across} (0 in the river's middle, 1 at its edge) shallower
     * to a block at its edges, and a block less for every {@link #MOUTH_TREAD} blocks {@code shore} out from the shore,
     * so the bed comes up to meet the lake's floor and ends in no pit.
     */
    static double mouthDepth(double depth, double across, double shore) {
        double d = Math.min(depth, MOUTH_DEEP);
        if (d > 1.0) d = 1.0 + (d - 1.0) * (1.0 - across * across);
        return d - Math.max(0.0, shore) / MOUTH_TREAD;
    }

    /**
     * How far a creek's bed lies under its water where a river as wide would lie {@code plain}: no more than
     * {@link #CREEK_DEEP} at a fall's foot and on the way into a lake ({@code held}).
     */
    static double creekDepth(Creek creek, boolean held, double plain) {
        return shallow(creek) && held ? Math.min(plain, CREEK_DEEP) : plain;
    }

    /**
     * CREEK_MOUTHS: the lower bank {@code rim} of a creek at a place by the lake it comes into, its samples that fall in
     * the lake's water read as standing a block over that water ({@link #heldBy}). A creek's own course ends at the edge of
     * the lake's cells, often well out in the lake: its last banks were read as the lake's floor, the water was let down to
     * that floor, ten blocks and more under the lake, and stood in a pit beside it; and the lake's edge over the pit was
     * built up as a wall between the two (RiverWater's rims).
     */
    private double creekRim(LakeMask lake, double rim, double x, double z, double dx, double dz, double in, double out) {
        boolean any = false;
        double r = Double.MAX_VALUE;
        for (int k = 0; k < 4; k++) {
            double off = k < 2 ? out : in, side = (k & 1) == 0 ? off : -off, sx = x + dx * side, sz = z + dz * side;
            double depth = lake.depthAt(sx, sz);
            any |= depth > 0;
            r = Math.min(r, depth > 0 ? heldBy(read(sx, sz), depth, lake.waterAt(sx, sz)) : read(sx, sz));
        }
        return any ? r : rim;
    }

    /**
     * LAKE_LIPS: the water of the points after {@code from} up to {@code to} brought down evenly from the water at
     * {@code from} to {@code low} at {@code to}, where it stood higher.
     */
    static void rampDown(double[] water, int from, int to, double low) {
        double top = water[from];
        // Never raised: a point already lower (its banks, a designed water) stays where it is.
        for (int k = from + 1; k <= to; k++) water[k] = Math.min(water[k], top + (low - top) * (k - from) / (double) (to - from));
    }

    /**
     * RIVER_FALLS (round 316): how hard the rock is under a length's points' water, 0 soft to 1 hard, for the falls to sit
     * on hard rock ({@link FallPlan#rockWeight}); read off the lithology for the point's column, never off the world's
     * blocks, and only for the points a steep run asks about, once each.
     */
    private static java.util.function.IntToDoubleFunction rockHardness(double[] qx, double[] qz, double[] qw, double[] qg) {
        double[] seen = new double[qx.length];
        Arrays.fill(seen, Double.NaN);
        // The column's setting is worked out once for the length, at the first point asked about: a length is a few dozen
        // blocks long, and the setting changes over hundreds; the rock itself is read at each point's own place and depth.
        com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Column[] col = new com.jeladastudios.ftsgeology.worldgen
                .lithology.Lithology.Column[1];
        return q -> {
            if (!Double.isNaN(seen[q])) return seen[q];
            long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
            int x = (int) Math.floor(qx[q]), z = (int) Math.floor(qz[q]);
            int surface = (int) Math.floor(qg[q]);
            int y = Math.min(surface - 1, (int) Math.floor(qw[q]) - 1);
            if (col[0] == null) col[0] = com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.column(seed,
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), x, z);
            double v = hardness(com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.rockBeforeContacts(seed, col[0], x, y, z, surface));
            seen[q] = v;
            return v;
        };
    }

    /** How hard a rock stands against a stream cutting down through it, 0 soft to 1 hard (round 316). */
    static double hardness(com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock r) {
        return switch (r) {
            case GRANITE, DIORITE, GABBRO, BASALT, SMOOTH_BASALT, QUARTZITE, GNEISS, ANDESITE, RHYOLITE, CHERT,
                    PERIDOTITE, BLACKSTONE -> 1.0;
            case SANDSTONE, SHALE, RED_BEDS, TUFF, ALTERED_RHYOLITE, CALCITE -> 0.2;
            default -> 0.6;
        };
    }

    /** LAKE_LIPS: falls out of a lake's held level laid as a ramp through its shelf. */
    final java.util.concurrent.atomic.LongAdder sillRamps = new java.util.concurrent.atomic.LongAdder();

    /** Lengths split at a designed fall, and points laid at a designed water. */
    final java.util.concurrent.atomic.LongAdder designedFalls = new java.util.concurrent.atomic.LongAdder(),
            designedPoints = new java.util.concurrent.atomic.LongAdder();

    /**
     * Where along a length from a to b (0 to 1) a designed fall's lip lies: where the world's designed water there
     * passes half way down from the water at a to the water at b. NaN where the water falls less than
     * {@link #DESIGNED_FALL} blocks over the length, or where the world designs no water at either end.
     */
    private double fallAt(double ax, double az, double bx, double bz, double wa, double wb) {
        if (wa - wb < DESIGNED_FALL) return Double.NaN;
        double da = ground.designedWater(ax, az), db = ground.designedWater(bx, bz);
        if (Double.isNaN(da) || Double.isNaN(db) || da - db < DESIGNED_FALL) return Double.NaN;
        double mid = (wa + wb) / 2, lo = 0, hi = 1;
        for (int k = 0; k < 12; k++) {
            double t = (lo + hi) / 2;
            double d = ground.designedWater(ax + (bx - ax) * t, az + (bz - az) * t);
            if (Double.isNaN(d) || d > mid) lo = t;
            else hi = t;
        }
        return (lo + hi) / 2;
    }

    /**
     * RIVER_FALLS: the lowest each point's water {@code qw} may be taken to under a fall without the gorge it is cut in
     * going deeper than {@link #gorge} allows (and a dam where it would): the raw ground {@code qg} over the deepest bed a
     * pool as wide as a plunge pool's, dug the most a fall's is, would lie at.
     */
    private double[] lowestWater(double[] qg, int n, double half) {
        double hw = half * poolWide();
        double reach = Math.max(HALF_GROWN * POOL_WIDE * h, SINK_HALF * lat.cell) + RiverNetwork.CAVE_REACH * h + 4.0 * h;
        double allowed = Math.min(CUT_MAX * h, WALL * (reach - 3.0 - hw));
        if (throughGorges) allowed = Math.max(allowed, 3.0 * CUT_MAX * h);
        double under = depthFor(hw) + FALL_POOL_MAX * h;
        double[] low = new double[n + 1];
        for (int q = 0; q <= n; q++) low[q] = qg[q] + 1.0 + under - allowed;
        return low;
    }

    /**
     * FALL_BREAKS: whether the lip in length {@code q} is a cascade's low step rather than a fall: no higher than
     * {@link FallBreaks#STEP_HIGH}. A fall over a break is six blocks or more but at the very end of a run, where one as
     * low as a step is drawn as a step. Never under an older revision.
     */
    private boolean cascadeStep(double[] lipUp, double[] lipDown, int q) {
        return fallBreaks && lipUp[q] - lipDown[q] <= FallBreaks.STEP_HIGH + 1e-9;
    }

    /** The least drop over one length that is laid as a fall at its lip rather than as a slope, blocks. */
    private static final double DESIGNED_FALL = 2.0;
    /** A designed fall's plunge pool: this share of the fall deep, at most this many blocks. */
    private static final double DESIGNED_POOL = 0.5, DESIGNED_POOL_MAX = 6.0;

    /** The lengths laid, marked with the node whose river they carry. */
    private static List<RiverNetwork.Point> tag(List<RiverNetwork.Point> pts, long node) {
        for (int i = 0; i < pts.size(); i++) pts.set(i, pts.get(i).withNode(node));
        return pts;
    }

    /**
     * A spring's eye: at some of the places a river rises, a small round pool a little way up the valley from where the
     * stream sets off, cut back into the slope. The water is seen to well up out of the hillside and run off, rather
     * than to begin as a thread in the grass. It is a length of no length, so a column is measured against it as a
     * disc, and it stands at the stream's own water or not at all: where the ground round it would not hold the pool,
     * there is no eye.
     */
    private void eye(List<RiverNetwork.Point> pts) {
        if (pts.isEmpty()) return;
        RiverNetwork.Point p = pts.get(0);
        double dx = p.ex() - p.x(), dz = p.ez() - p.z(), l = Math.hypot(dx, dz);
        if (l < 1e-6) return;
        long hash = SeedHash.hash(seed, (int) Math.floor(p.x()), (int) Math.floor(p.z()), 0xE7E1L);
        if (SeedHash.rand01(hash) >= EYE_SHARE) return;
        double half = EYE_HALF * h;
        double cx = p.x() - dx / l * half * 0.8, cz = p.z() - dz / l * half * 0.8;
        double out = half + BANK_RISE * h + 1.0;
        double rim = Math.min(Math.min(read(cx + out, cz), read(cx - out, cz)), Math.min(read(cx, cz + out), read(cx, cz - out)));
        double w = p.water();
        if (rim - 1.0 < w) return;
        float bed = (float) (w - depthFor(half));
        pts.add(0, new RiverNetwork.Point((float) cx, (float) cz, (float) cx, (float) cz, (float) w, (float) w,
                bed, bed, (float) half, 0f, 0f, 0f, CHANNEL, (byte) 0, p.node()));
        eyes.increment();
    }

    /**
     * How far under its raw ground the channel may go at a sample, where the way the water has to take runs through
     * a hill: down to its bed, so the hill is cut through as a gorge rather than left standing across the river with
     * the river going on behind it. 0 where the ordinary shave already reaches the bed.
     *
     * <p>Two things hold it back. A gorge deeper than {@link #CUT_MAX} is not cut: that is a mountain, not a hill.
     * And its walls, stepping up at the channel wall's slope, have to finish inside the reach a column looks for a
     * channel over, or the gorge would end in a face at the edge of that reach.</p>
     */
    private double gorge(double groundHere, double water, double bed, double hw) {
        if (groundHere <= water + MAX_SHAVE) return 0;
        double need = groundHere - bed + 1.0;
        double reach = Math.max(HALF_GROWN * POOL_WIDE * h, SINK_HALF * lat.cell) + RiverNetwork.CAVE_REACH * h + 4.0 * h;
        double allowed = Math.min(CUT_MAX * h, WALL * (reach - 3.0 - hw));
        // THROUGH_GORGES: the way runs through here, so the river cuts through; only a gorge past three times the old
        // allowance is still too deep to be a river's.
        if (throughGorges && need > allowed) allowed = Math.max(allowed, Math.min(need, 3.0 * CUT_MAX * h));
        if (need > allowed) dams.increment();
        return Math.max(0.0, Math.min(need, allowed));
    }

    private double read(double x, double z) {
        return ground.heightAt((int) Math.floor(x), (int) Math.floor(z));
    }

    /**
     * FALL_BREAKS: the ground the river is laid over (the same {@link #read} its points took), as a function of how far
     * along the length a place lies, in blocks from its first point, for {@link FallBreaks} to find where the ground
     * breaks. Between the points the ground is read every {@link #BREAK_SAMPLE} blocks at most, only where it is asked
     * for, and kept: a node is read once however often it is asked, and a place between two nodes lies on the straight
     * line between their heights. The points' own heights are the ones already read. Past either end of the length the
     * ground is read at {@link #BREAK_PAST} and twice that along the end's own direction (the line through its last two
     * points), two reads at each end at most, and runs on from the further of them at the slope between the two. One
     * of these to every lay() call and thrown away after it: its memo is its own arrays, never a shared map, and every
     * read is made on the thread laying the length, inside FallBreaks.lay, in the order it asks; what is read at a
     * node does not depend on that order, so neither does anything laid from it.
     */
    private final class GroundAlong implements java.util.function.DoubleUnaryOperator {
        private final double[] qx, qz;
        private final int n, per, nodes;
        private final double gap, len;
        /** The ground at every node along the length, NaN until read; the points' own at every per-th node. */
        private final double[] memo;
        /** The ground past the start [0] and the end [1], BREAK_PAST [.][0] and twice that [.][1] out; NaN until read. */
        private final double[][] past = {{Double.NaN, Double.NaN}, {Double.NaN, Double.NaN}};
        /** The unit direction the length leaves its start backwards [0] and its end forwards [1] in, x and z. */
        private final double[][] out = new double[2][2];

        GroundAlong(double[] qx, double[] qz, double[] qg, int n, double step) {
            this.qx = qx;
            this.qz = qz;
            this.n = n;
            this.per = Math.max(1, (int) Math.ceil(step / BREAK_SAMPLE - 1e-9));
            this.nodes = n * per;
            this.gap = step / per;
            this.len = step * n;
            this.memo = new double[nodes + 1];
            Arrays.fill(memo, Double.NaN);
            for (int q = 0; q <= n; q++) memo[q * per] = qg[q];
            direction(0, qx[0] - qx[1], qz[0] - qz[1]);
            direction(1, qx[n] - qx[n - 1], qz[n] - qz[n - 1]);
        }

        private void direction(int end, double dx, double dz) {
            double l = Math.hypot(dx, dz);
            // Two points on one column: no direction, and the ground past that end is read at the end itself.
            out[end][0] = l < 1e-9 ? 0.0 : dx / l;
            out[end][1] = l < 1e-9 ? 0.0 : dz / l;
        }

        @Override
        public double applyAsDouble(double arc) {
            if (Double.isNaN(arc)) return Double.NaN;
            if (arc < 0) return beyond(0, -arc);
            if (arc > len) return beyond(1, arc - len);
            double u = arc / gap;
            int k = Math.min(nodes - 1, (int) Math.floor(u));
            double f = u - k;
            double a = node(k);
            return f <= 0 ? a : a + (node(k + 1) - a) * f;
        }

        /** The ground at node {@code k}, read the first time it is asked for. */
        private double node(int k) {
            double g = memo[k];
            if (Double.isNaN(g)) {
                int q = k / per;
                double t = (k - q * per) / (double) per;
                g = read(qx[q] + (qx[q + 1] - qx[q]) * t, qz[q] + (qz[q + 1] - qz[q]) * t);
                memo[k] = g;
            }
            return g;
        }

        /** The ground {@code d} blocks past the start (end 0) or the end (end 1) of the length. */
        private double beyond(int end, double d) {
            double at = end == 0 ? memo[0] : memo[nodes];
            double one = outer(end, 0);
            if (d <= BREAK_PAST) return at + (one - at) * (d / BREAK_PAST);
            double two = outer(end, 1);
            return one + (two - one) * ((d - BREAK_PAST) / BREAK_PAST);
        }

        private double outer(int end, int i) {
            double g = past[end][i];
            if (Double.isNaN(g)) {
                double d = BREAK_PAST * (i + 1);
                int q = end == 0 ? 0 : n;
                g = read(qx[q] + out[end][0] * d, qz[q] + out[end][1] * d);
                past[end][i] = g;
            }
            return g;
        }
    }

    // === Cells ==============================================================

    /** The node's neighbour slots in turn round it; each two in a row make one of its triangles. */
    private int[] ring(long u) {
        int[] out = new int[8];
        int n = 0;
        for (int s : RING) if (lat.has(u, s)) out[n++] = s;
        return Arrays.copyOf(out, n);
    }

    private Cell cell(long u) {
        Cell hit = cells.get(u);
        if (hit != null && hit.u == u) return hit;
        Cell c = new Cell(u);
        cells.put(u, c);
        return c;
    }

    /** A node's cell and the grid points inside it, with the ground at each. */
    final class Cell {
        final long u;
        final double ux, uz;
        final double[] ax, az;
        final int gi0, gk0, wi, wk;
        final boolean[] in;
        final float[] hgt;
        final float low;

        Cell(long u) {
            this.u = u;
            ux = lat.x(u);
            uz = lat.z(u);
            int[] slots = ring(u);
            int n = slots.length;
            ax = new double[n];
            az = new double[n];
            double minx = ux, maxx = ux, minz = uz, maxz = uz;
            for (int i = 0; i < n; i++) {
                long a = DrainageLattice.step(u, slots[i]);
                ax[i] = lat.x(a);
                az[i] = lat.z(a);
            }
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                double mx = (ux + ax[i]) * 0.5, mz = (uz + az[i]) * 0.5;
                double cx = (ux + ax[i] + ax[j]) / 3.0, cz = (uz + az[i] + az[j]) / 3.0;
                minx = Math.min(minx, Math.min(mx, cx));
                maxx = Math.max(maxx, Math.max(mx, cx));
                minz = Math.min(minz, Math.min(mz, cz));
                maxz = Math.max(maxz, Math.max(mz, cz));
            }
            gi0 = (int) Math.ceil(minx / grid);
            gk0 = (int) Math.ceil(minz / grid);
            wi = Math.max(0, (int) Math.floor(maxx / grid) - gi0 + 1);
            wk = Math.max(0, (int) Math.floor(maxz / grid) - gk0 + 1);
            in = new boolean[wi * wk];
            hgt = new float[wi * wk];
            float lo = Float.MAX_VALUE;
            for (int i = 0; i < in.length; i++) {
                in[i] = contains(x(i), z(i));
                hgt[i] = in[i] ? height(gi(i), gk(i)) : Float.NaN;
                if (in[i]) lo = Math.min(lo, hgt[i]);
            }
            low = lo;
        }

        int gi(int i) {
            return gi0 + i % wi;
        }

        int gk(int i) {
            return gk0 + i / wi;
        }

        double x(int i) {
            return gi(i) * (double) grid;
        }

        double z(int i) {
            return gk(i) * (double) grid;
        }

        int index(int gi, int gk) {
            int a = gi - gi0, b = gk - gk0;
            return a < 0 || b < 0 || a >= wi || b >= wk ? -1 : a + wi * b;
        }

        /** Whether a point lies in this node's cell: in one of its triangles, and nearer to it than to the other two. */
        boolean contains(double x, double z) {
            int n = ax.length;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                double det = (ax[i] - ux) * (az[j] - uz) - (ax[j] - ux) * (az[i] - uz);
                if (Math.abs(det) < 1e-9) continue;
                double la = ((x - ux) * (az[j] - uz) - (ax[j] - ux) * (z - uz)) / det;
                double lb = ((ax[i] - ux) * (z - uz) - (x - ux) * (az[i] - uz)) / det;
                double lu = 1.0 - la - lb;
                if (la < -1e-9 || lb < -1e-9 || lu < -1e-9) continue;
                return lu > la + 1e-9 && lu > lb + 1e-9;
            }
            return false;
        }
    }

    /** The ground's height near a place, off the grid the ways are looked for on: cheap, and even between its points. */
    double near(double x, double z) {
        double gx = x / grid, gz = z / grid;
        int i = (int) Math.floor(gx), k = (int) Math.floor(gz);
        double fx = gx - i, fz = gz - k;
        return (height(i, k) * (1.0 - fx) + height(i + 1, k) * fx) * (1.0 - fz)
                + (height(i, k + 1) * (1.0 - fx) + height(i + 1, k + 1) * fx) * fz;
    }

    private float height(int gi, int gk) {
        int ti = Math.floorDiv(gi, TILE), tk = Math.floorDiv(gk, TILE);
        long key = ColumnCache.key(ti, tk);
        float[] t = heights.get(key);
        if (t == null || t.length != TILE * TILE + 2 || t[TILE * TILE] != ti || t[TILE * TILE + 1] != tk) {
            t = new float[TILE * TILE + 2];
            for (int b = 0; b < TILE; b++) {
                for (int a = 0; a < TILE; a++) {
                    t[a + TILE * b] = (float) ground.heightAt((ti * TILE + a) * grid, (tk * TILE + b) * grid);
                }
            }
            t[TILE * TILE] = ti;
            t[TILE * TILE + 1] = tk;
            gridReads.add(TILE * TILE);
            heights.put(key, t);
        }
        return t[Math.floorMod(gi, TILE) + TILE * Math.floorMod(gk, TILE)];
    }

    // === Where water crosses between cells ==================================

    private record Handoff(long lo, long hi, double x, double z) {}

    /**
     * Where water crosses from one node's cell into its neighbour's: the lowest ground on the line between the two
     * cells, which runs from the middle of their edge to the middle of each triangle either side. Both nodes work it
     * out alike -- from the lower key, in one order -- so a river leaves one cell exactly where it enters the next.
     */
    double[] handoff(long a, long b) {
        long lo = Math.min(a, b), hi = Math.max(a, b);
        long key = SeedHash.mix(lo * 0x9E3779B97F4A7C15L + hi);
        Handoff hit = handoffs.get(key);
        if (hit != null && hit.lo == lo && hit.hi == hi) return new double[]{hit.x, hit.z};
        double mx = (lat.x(lo) + lat.x(hi)) * 0.5, mz = (lat.z(lo) + lat.z(hi)) * 0.5;
        double bx = mx, bz = mz;
        int[] slots = ring(lo);
        int at = -1;
        for (int i = 0; i < slots.length; i++) {
            if (DrainageLattice.step(lo, slots[i]) == hi) {
                at = i;
                break;
            }
        }
        if (at >= 0) {
            int n = slots.length;
            double[] c1 = centroid(lo, hi, DrainageLattice.step(lo, slots[(at - 1 + n) % n]));
            double[] c2 = centroid(lo, hi, DrainageLattice.step(lo, slots[(at + 1) % n]));
            double best = Double.MAX_VALUE;
            for (int k = -HANDOFF_SAMPLES; k <= HANDOFF_SAMPLES; k++) {
                double f = Math.abs(k) / (double) HANDOFF_SAMPLES * HANDOFF_SPAN;
                double[] c = k < 0 ? c1 : c2;
                double x = mx + (c[0] - mx) * f, z = mz + (c[1] - mz) * f;
                double score = read(x, z) + HANDOFF_WANDER * wiggle(x / grid, z / grid) + 1e-3 * Math.abs(k);
                if (score < best) {
                    best = score;
                    bx = x;
                    bz = z;
                }
            }
        }
        handoffs.put(key, new Handoff(lo, hi, bx, bz));
        return new double[]{bx, bz};
    }

    /** A triangle's middle, summed in the order of its keys so every node that asks gets the same number. */
    private double[] centroid(long a, long b, long c) {
        long[] k = {a, b, c};
        Arrays.sort(k);
        return new double[]{(lat.x(k[0]) + lat.x(k[1]) + lat.x(k[2])) / 3.0,
                (lat.z(k[0]) + lat.z(k[1]) + lat.z(k[2])) / 3.0};
    }

    // === Ways through a cell ================================================

    /**
     * The cheapest way through a cell over its grid, from a point on its edge (or the node) to a point on its edge, or,
     * with {@code target}, to the first grid point it marks. The points are the start, the grid points on the way and
     * the end; null where the cell gives no way.
     */
    private List<double[]> route(Cell c, double[] s, double[] e, boolean[] target) {
        return route(c, s, e, target, null);
    }

    /** As above, with each grid point's own cost multiplied by {@code dear} where that is given. */
    private List<double[]> route(Cell c, double[] s, double[] e, boolean[] target, double[] dear) {
        int n = c.in.length;
        if (n == 0) return null;
        boolean[] end = target;
        if (end == null) {
            end = near(c, e[0], e[1]);
            if (end == null) return null;
        }
        boolean[] start = near(c, s[0], s[1]);
        if (start == null) return null;
        double base = e != null ? Math.min(read(s[0], s[1]), read(e[0], e[1])) : c.low;
        double[] dist = new double[n];
        int[] prev = new int[n];
        Arrays.fill(dist, Double.MAX_VALUE);
        Arrays.fill(prev, -1);
        Heap heap = new Heap(n);
        for (int i = 0; i < n; i++) {
            if (!start[i]) continue;
            dist[i] = Math.hypot(c.x(i) - s[0], c.z(i) - s[1]) * factor(c, i, base);
            heap.push(dist[i], i);
        }
        int hit = -1;
        while (!heap.empty()) {
            double d = heap.topKey();
            int i = heap.pop();
            if (d > dist[i]) continue;
            if (end[i]) {
                hit = i;
                break;
            }
            int gi = c.gi(i), gk = c.gk(i);
            for (int di = -1; di <= 1; di++) {
                for (int dk = -1; dk <= 1; dk++) {
                    if (di == 0 && dk == 0) continue;
                    int j = c.index(gi + di, gk + dk);
                    if (j < 0 || !c.in[j]) continue;
                    double len = (di != 0 && dk != 0) ? grid * Math.sqrt(2.0) : grid;
                    double nd = d + len * factor(c, j, base) * (dear == null ? 1.0 : dear[j]) + UPHILL * Math.max(0.0, c.hgt[j] - c.hgt[i]);
                    if (nd < dist[j]) {
                        dist[j] = nd;
                        prev[j] = i;
                        heap.push(nd, j);
                    }
                }
            }
        }
        if (hit < 0) return null;
        List<double[]> path = new ArrayList<>();
        for (int i = hit; i >= 0; i = prev[i]) path.add(new double[]{c.x(i), c.z(i)});
        path.add(s);
        java.util.Collections.reverse(path);
        if (e != null) path.add(e);
        return path;
    }

    /** What a step onto a grid point costs, per block. */
    private double factor(Cell c, int i, double base) {
        double valley = 1.0 + Math.max(0.0, c.hgt[i] - base) / (VALLEY * h);
        return valley * (1.0 + WIGGLE * wiggle(c.gi(i), c.gk(i)));
    }

    /** A slow noise over the grid, 0 to 1, for a way across flat ground to wander by. */
    private double wiggle(double gi, double gk) {
        double fx = gi / WIGGLE_WAVE, fz = gk / WIGGLE_WAVE;
        int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
        double tx = fx - x0, tz = fz - z0;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = SeedHash.rand01(SeedHash.hash(seed, x0, z0, 0x61A7L)), b = SeedHash.rand01(SeedHash.hash(seed, x0 + 1, z0, 0x61A7L));
        double cc = SeedHash.rand01(SeedHash.hash(seed, x0, z0 + 1, 0x61A7L)), d = SeedHash.rand01(SeedHash.hash(seed, x0 + 1, z0 + 1, 0x61A7L));
        double top = a + (b - a) * tx, bottom = cc + (d - cc) * tx;
        return top + (bottom - top) * tz;
    }

    /** The grid points of the cell near a point on its edge, where a way can start or end. Null where there are none. */
    private boolean[] near(Cell c, double x, double z) {
        for (double reach : new double[]{1.6 * grid, 3.2 * grid}) {
            boolean[] out = new boolean[c.in.length];
            boolean any = false;
            int i0 = (int) Math.floor((x - reach) / grid), i1 = (int) Math.ceil((x + reach) / grid);
            int k0 = (int) Math.floor((z - reach) / grid), k1 = (int) Math.ceil((z + reach) / grid);
            for (int gk = k0; gk <= k1; gk++) {
                for (int gi = i0; gi <= i1; gi++) {
                    int i = c.index(gi, gk);
                    if (i < 0 || !c.in[i]) continue;
                    if (Math.hypot(c.x(i) - x, c.z(i) - z) > reach) continue;
                    out[i] = true;
                    any = true;
                }
            }
            if (any) return out;
        }
        return null;
    }

    /**
     * A way made fit to draw, from the grid's way and the directions it leaves and enters the cell by ({@code in},
     * {@code out}, null where there is nothing to match): one smooth curve where the world has them
     * ({@link #curve}), else a lead along each crossing's line and the corners cut ({@link #lead}, {@link #tidy}).
     */
    private List<double[]> fit(Cell c, List<double[]> path, double[] in, double[] out, double half) {
        if (smooth) {
            List<double[]> curved = curve(c, path, in, out, half);
            if (curved != null) {
                this.curved.increment();
                return curved;
            }
            cornered.increment();
        }
        return tidy(c, lead(c, path, in, out), half);
    }

    /**
     * A way drawn as one smooth curve (SMOOTH_WAYS): the grid's way straightened as in {@link #tidy}, and a cubic curve
     * run through what is left, from the crossing in to the crossing out, leaving and entering along the crossings'
     * lines. Both cells at a crossing take the same line there, so one cell's way runs on into the next without a
     * corner, and the bend from one cell's heading to the next is taken over the length of the cell. A straight lead
     * from the crossing and a corner cut at a quarter of each side left a street corner where the lead met the way,
     * and where the cells stepped, a staircase: turns of forty-five and ninety degrees every cell. Null where the
     * curve strays more than a grid step out of the cell, for the old way.
     */
    private List<double[]> curve(Cell c, List<double[]> path, double[] in, double[] out, double half) {
        if (path.size() < 2) return null;
        boolean[] keep = new boolean[path.size()];
        keep[0] = true;
        keep[path.size() - 1] = true;
        simplify(path, 0, path.size() - 1, Math.max(0.5 * grid, STRAIGHTEN * half), keep);
        List<double[]> p = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) if (keep[i]) p.add(path.get(i));
        double[] s = p.get(0), e = p.get(p.size() - 1);
        // No point near a crossing: the bend from the crossing's line to the way's own heading is then taken over
        // CURVE_CLEAR blocks, or over the river's own width, not in the first few steps. Kept close, the points turned
        // the curve back against the crossing's line, and a cell's share of a right-angle turn was still a corner.
        double len = Math.max(CURVE_CLEAR * grid, 2.0 * half);
        for (int i = 1; i < p.size() - 1; ) {
            double[] q = p.get(i);
            if (in != null && Math.hypot(q[0] - s[0], q[1] - s[1]) < len
                    || out != null && Math.hypot(q[0] - e[0], q[1] - e[1]) < len) p.remove(i);
            else i++;
        }
        int m = p.size();
        if (m < 2) return null;
        // The tangent at each point: along the crossing's line at the ends, as long as the first and last sides; between,
        // along the line from the point before to the point after, at half its length (Catmull-Rom).
        double[][] t = new double[m][];
        for (int i = 0; i < m; i++) {
            double[] a = p.get(Math.max(0, i - 1)), b = p.get(Math.min(m - 1, i + 1));
            t[i] = new double[]{(b[0] - a[0]) * (i == 0 || i == m - 1 ? 1.0 : 0.5), (b[1] - a[1]) * (i == 0 || i == m - 1 ? 1.0 : 0.5)};
        }
        if (in != null) {
            double d = Math.hypot(p.get(1)[0] - s[0], p.get(1)[1] - s[1]);
            t[0] = new double[]{in[0] * d, in[1] * d};
        }
        if (out != null) {
            double d = Math.hypot(e[0] - p.get(m - 2)[0], e[1] - p.get(m - 2)[1]);
            t[m - 1] = new double[]{out[0] * d, out[1] * d};
        }
        List<double[]> curve = new ArrayList<>();
        curve.add(s);
        double step = Math.max(1.0, 0.5 * grid);
        // A wide river's curve may swing out of the cell as far as its bend is long, over the valley's floor only
        // (WIDE_BENDS): ground no higher than the crossings' by WIDE_RISE. Kept to a grid step out, a river sixty wide
        // could not take a turn on the radius its heading asked for, and the old way, a corner, was drawn.
        double escape = wide ? Math.max(grid, Math.min(FILLET * half, lat.cell)) : grid;
        double floor = wide && escape > grid ? Math.max(read(s[0], s[1]), read(e[0], e[1])) + WIDE_RISE : Double.NaN;
        for (int i = 0; i < m - 1; i++) {
            double[] a = p.get(i), b = p.get(i + 1), ta = t[i], tb = t[i + 1];
            double[] chord = {a[0], a[1], b[0], b[1]};
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / step));
            for (int k = 1; k <= steps; k++) {
                double u = (double) k / steps, u2 = u * u, u3 = u2 * u;
                double h00 = 2 * u3 - 3 * u2 + 1, h10 = u3 - 2 * u2 + u, h01 = -2 * u3 + 3 * u2, h11 = u3 - u2;
                double x = h00 * a[0] + h10 * ta[0] + h01 * b[0] + h11 * tb[0];
                double z = h00 * a[1] + h10 * ta[1] + h01 * b[1] + h11 * tb[1];
                if (!c.contains(x, z) && !inAny(alsoIn.get(), x, z)) {
                    double off = distToSeg(chord, x, z);
                    if (off > escape) return null;
                    if (off > grid && read(x, z) > floor) return null;
                }
                curve.add(new double[]{x, z});
            }
        }
        return curve;
    }

    /**
     * The controls gathered up and down a wide river past its crossings, two: the one the curve runs to and the one
     * that sets its heading there; and the most cells walked for them, far more than two controls ever take, so the
     * two cells at a crossing gather the same controls and draw the same curve. Stopped short at a count of cells,
     * the cell further up found a control the other had not, and the pieces met with a jog.
     */
    private static final int WIDE_WALK = 48, WIDE_CONTROLS = 2;

    /**
     * How far apart a wide river's control points lie along it, in lengths of its bend ({@link #FILLET} half widths): a
     * curve through points this far apart rounds a right angle of the lattice between them on about a third of their
     * spacing, a bend of a few widths.
     */
    private static final double WIDE_SPAN = 3.0;

    /**
     * The share of a river's crossings that are control points, by its width at a node: the cell over the spacing the
     * bend asks for, 1 for a river narrow enough that the cell itself is wider than that, which keeps its old ways.
     */
    private double controlShare(long node) {
        return controlShare(lat.area(node));
    }

    private double controlShare(int area) {
        double span = WIDE_SPAN * FILLET * halfFor(area);
        return span <= lat.cell ? 1.0 : lat.cell / span;
    }

    /** The least area of a river some of whose crossings are no control points ({@link #controlShare} under 1). */
    private final int controlled;

    /** Whether a crossing is a control whatever the dice say, and the river passes exactly through it: see {@link #control}. */
    private boolean fixed(long a, long b) {
        if (lat.areaUpTo(b, controlled) < controlled || lat.areaUpTo(a, controlled) < controlled
                || !isRiver(a) || !isRiver(b) || lat.isSea(b) || underLake(a) || underLake(b)) return true;
        // A river joining a bigger one ends at the crossing, where the join picks it up: exactly there.
        return mainDonor(b) != a;
    }

    /** How far over the sea line a node's ground may lie for a wide river to swing there, blocks: none at the first, all of it at the second. */
    private static final double SWING_NONE = 12.0, SWING_FULL = 7.0;
    /** How far a wide river swings to a side, and how far from a place it has to pass exactly it is let go, in its own half widths. */
    private static final double SWING = 3.4, SWING_FREE = 7.0;
    /** Over what length it swings back, blocks: one for every river, since a length that grew with the river would slide the swings along it. */
    private static final double SWING_WAVE = 420.0;

    /**
     * One control of a wide river's curve as {@link #swung} takes it: how much of a swing its ground lets the river have,
     * whether the river passes exactly there, and half its width there.
     */
    private record Swing(double share, boolean fixed, double half) {}

    /** The {@link Swing} of the crossing from {@code a} into {@code b}. */
    private Swing swing(long a, long b) {
        if (!swings) return still(b);
        double over = Math.max(lat.g(a), lat.g(b)) - lat.sea;
        return new Swing(Math.max(0.0, Math.min(1.0, (SWING_NONE - over) / (SWING_NONE - SWING_FULL))), fixed(a, b), halfFor(lat.area(b)));
    }

    /** The {@link Swing} of a curve's end that is no crossing: a river's head, or the lake or the sea it runs into. */
    private Swing still(long node) {
        return new Swing(0.0, true, halfFor(lat.area(node)));
    }

    /**
     * A point of a wide river's curve, {@code t} of the way along a segment {@code length} long between two controls,
     * moved to one side over the flat ground by the sea (SEA_MOUTHS). There the lattice has no valley to follow and leads
     * straight to the water, and a big river ran its last half thousand blocks as straight as a canal. The move is a
     * function of the point's place and its place on the segment, which the cells on both sides of a crossing read alike,
     * so their pieces still meet; it comes to nothing at a control the river has to pass exactly ({@link #fixed}).
     */
    private double[] swung(double[] p, Swing from, Swing to, double t, double length) {
        double far = from.share + (to.share - from.share) * t;
        if (far <= 0.0) return p;
        double half = from.half + (to.half - from.half) * t, free = SWING_FREE * half;
        if (from.fixed) far *= eased(t * length / free);
        if (to.fixed) far *= eased((1.0 - t) * length / free);
        far *= SWING * half;
        return new double[]{p[0] + far * com.jeladastudios.ftsgeology.worldgen.relief.Simplex.noise(seed ^ 0x7DEL, p[0], p[1], SWING_WAVE),
                p[1] + far * com.jeladastudios.ftsgeology.worldgen.relief.Simplex.noise(seed ^ 0x7DFL, p[0], p[1], SWING_WAVE)};
    }

    /** 0 to 1 with no edge at either end. */
    private static double eased(double t) {
        double u = Math.max(0.0, Math.min(1.0, t));
        return u * u * (3.0 - 2.0 * u);
    }

    /**
     * Whether the crossing from {@code a} into {@code b} is one of the control points a wide river's curve runs through
     * (WIDE_BENDS, see {@link #widePath}): every crossing where either cell is narrow, or where the river begins, ends,
     * joins a bigger one or meets a lake or the sea, so the old ways and the new meet exactly there; otherwise the
     * river's share of them by the hash of the pair, read alike from both cells.
     */
    private boolean control(long a, long b) {
        if (fixed(a, b)) return true;
        double share = controlShare(b);
        long lo = Math.min(a, b), hi = Math.max(a, b);
        return SeedHash.rand01(SeedHash.mix(seed ^ (lo * 0x9E3779B97F4A7C15L) ^ (hi * 0xC2B2AE3D27D4EB4FL))) < share;
    }

    /**
     * A wide river's way through a cell as its piece of one curve run along the river (WIDE_BENDS): a Catmull-Rom curve
     * through the control points among the crossings up and down the river, which the river passes through, the other
     * crossings only near. The cell draws the curve from the point of it that stands for its crossing in to the one for
     * its crossing out, each the curve's point at the crossing's own share of the way between the controls either side,
     * read alike from both cells, so the pieces meet. A river drawn through every crossing turned a right angle of the
     * lattice inside one cell whatever the heading there: a radius under a cell, a width and a half on a river sixty
     * wide, where a real one bends on three to five widths. Null for a narrow river, a head or a sink. Where the curve
     * leaves the valley's floor (ground over the crossings' by WIDE_RISE) or strays a cell and a half from the node,
     * the old way is drawn, but between the curve's own crossing points, so the pieces still meet.
     */
    private List<double[]> widePath(Cell c, long u, long main, long r, double[] s, double[] e, double half) {
        Wide w = wideCurve(u, main, r, s, e);
        if (w == null) return null;
        List<double[]> out = w.out();
        if (w.clean()) {
            curved.increment();
            return out;
        }
        cornered.increment();
        double[] s2 = out.get(0), e2 = out.get(out.size() - 1);
        // VALLEY_MEETS: where the cell at a crossing that is no control leaves the curve too, the two old ways meet at
        // the crossing itself, on the line the cells share there (heading); the curve's point for it lies wherever the
        // curve ran, and both ways went out of the valley to it and back.
        // Only where the curve's point stands near the crossing and up the valley's side from it: further off, or no
        // higher, the old ways run by the curve's point as well as by the crossing, and moved to a crossing a long way
        // from where they ran they were drawn straight across to it.
        boolean sAt = valleyMeets && !w.sControl() && upTheSide(s2, s) && !keepsCurve(main);
        boolean eAt = valleyMeets && !w.eControl() && upTheSide(e2, e) && !keepsCurve(r);
        if (sAt) s2 = s;
        if (eAt) e2 = e;
        List<double[]> old = route(c, s2, e2, null);
        if (old == null) return new ArrayList<>(List.of(s2, e2));
        if (!round) return fit(c, old, null, null, half);
        // The old way leaves and meets the crossings along the curve, as the next cell's piece of it does: left free, it
        // set off towards its first point on the grid, back the way the river had come, and the two cells' pieces made
        // a hairpin at the crossing.
        return fit(c, old, sAt ? heading(main, u) : unit(out.get(0), out.get(1)),
                eAt ? heading(u, r) : unit(out.get(out.size() - 2), out.get(out.size() - 1)), half);
    }

    /** VALLEY_MEETS: how near its crossing a curve's point has to stand, grid steps, and how far over it, blocks. */
    private static final double MEET_NEAR = 4.0, MEET_OVER = 3.0;

    /** Whether a curve's point for a crossing stands near the crossing and over it: up the side of the valley the crossing lies in. */
    private boolean upTheSide(double[] point, double[] crossing) {
        return Math.hypot(point[0] - crossing[0], point[1] - crossing[1]) <= MEET_NEAR * grid
                && read(point[0], point[1]) - read(crossing[0], crossing[1]) >= MEET_OVER;
    }

    /** A wide river's curve through one cell as {@link #widePath} samples it, and whether it keeps to the floor and the cell. */
    private record Wide(List<double[]> out, boolean clean, boolean sControl, boolean eControl) {}

    /**
     * Whether a river's node draws the wide curve through its own cell (VALLEY_MEETS): worked out as that node works it
     * out, from the crossings it comes in and goes on by. False where it has no curve or leaves it for the old way.
     */
    private boolean keepsCurve(long v) {
        if (!isRiver(v)) return false;
        long[] ds = riverDonors(v, null);
        long r = lat.receiver(v);
        if (ds.length == 0 || r == Long.MIN_VALUE) return false;
        Wide w = wideCurve(v, ds[0], r, handoff(ds[0], v), handoff(v, r));
        return w != null && w.clean();
    }

    /** The curve of {@link #widePath} from a node's crossing in to its crossing out; null where it has none. */
    private Wide wideCurve(long u, long main, long r, double[] s, double[] e) {
        if (!wide || controlShare(u) >= 1.0) return null;
        // The controls in flow order: up the biggest donors from the crossing in, the crossings in and out where they
        // are controls, then down the receivers from the crossing out.
        List<double[]> up = new ArrayList<>();
        List<Swing> upSwing = new ArrayList<>();
        long cur = main;
        for (int i = 0; i < WIDE_WALK && up.size() < WIDE_CONTROLS; i++) {
            long[] ds = riverDonors(cur, null);
            if (ds.length == 0 || underLake(cur)) {
                up.add(new double[]{lat.x(cur), lat.z(cur)});
                upSwing.add(still(cur));
                break;
            }
            long d = ds[0];
            if (control(d, cur)) {
                up.add(handoff(d, cur));
                upSwing.add(swing(d, cur));
            }
            cur = d;
        }
        if (up.isEmpty()) return null;
        List<double[]> pts = new ArrayList<>();
        List<Swing> swing = new ArrayList<>();
        for (int i = up.size() - 1; i >= 0; i--) {
            pts.add(up.get(i));
            swing.add(upSwing.get(i));
        }
        boolean sControl = control(main, u), eControl = control(u, r);
        int is = pts.size() - 1;
        if (sControl) {
            pts.add(s);
            swing.add(swing(main, u));
            is = pts.size() - 1;
        }
        int ie = pts.size() - 1;
        if (eControl) {
            pts.add(e);
            swing.add(swing(u, r));
            ie = pts.size() - 1;
        }
        cur = r;
        int found = 0;
        for (int i = 0; i < WIDE_WALK && found < WIDE_CONTROLS; i++) {
            long rr = lat.receiver(cur);
            if (rr == Long.MIN_VALUE || underLake(cur) || lat.isSea(cur)) {
                pts.add(new double[]{lat.x(cur), lat.z(cur)});
                swing.add(still(cur));
                found++;
                break;
            }
            if (control(cur, rr)) {
                pts.add(handoff(cur, rr));
                swing.add(swing(cur, rr));
                found++;
            }
            cur = rr;
        }
        if (ie + 1 >= pts.size() || is + 1 >= pts.size()) return null;
        double gs = is + (sControl ? 0.0 : along(main, u));
        double ge = ie + (eControl ? 0.0 : along(u, r));
        if (ge <= gs + 1e-6) return null;
        // The curve sampled from gs to ge, segment by segment, and looked at against the floor and the cell.
        double floor = Math.max(read(s[0], s[1]), read(e[0], e[1])) + WIDE_RISE;
        double step = Math.max(1.0, 0.5 * grid), far = 1.6 * lat.cell;
        List<double[]> out = new ArrayList<>();
        boolean clean = true;
        for (int i = (int) Math.floor(gs); i < Math.ceil(ge); i++) {
            double t0 = Math.max(0.0, gs - i), t1 = Math.min(1.0, ge - i);
            if (t1 <= t0) continue;
            double[] a = pts.get(i), b = pts.get(i + 1);
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) * (t1 - t0) / step));
            for (int k = out.isEmpty() ? 0 : 1; k <= steps; k++) {
                double t = t0 + (t1 - t0) * k / steps;
                double[] p = round ? centripetal(pts, i, t) : spline(pts, i, t);
                if (swings) p = swung(p, swing.get(i), swing.get(i + 1), t, Math.hypot(b[0] - a[0], b[1] - a[1]));
                if (clean && (Math.hypot(p[0] - lat.x(u), p[1] - lat.z(u)) > far || read(p[0], p[1]) > floor)) clean = false;
                out.add(p);
            }
        }
        if (out.size() < 2) return null;
        return new Wide(out, clean, sControl, eControl);
    }

    /**
     * LOOSE_RIVERS: the way through a cell before it is moved into bends, from its crossing in to its crossing out: a wide
     * river's piece of its curve ({@link #widePath}), and a narrow one's of a curve through its crossings, or where the
     * ground does not let it, down the lowest ground from the one to the other. Worked out from the lattice alone.
     */
    List<double[]> baseWay(long u, long main, long r) {
        Cell c = cell(u);
        double half = halfFor(lat.area(u));
        double[] s = main == Long.MIN_VALUE ? new double[]{lat.x(u), lat.z(u)} : handoff(main, u), e = handoff(u, r);
        List<double[]> path = main == Long.MIN_VALUE ? null : widePath(c, u, main, r, s, e, half);
        if (path != null) return path;
        List<double[]> pts = new ArrayList<>();
        if (main != Long.MIN_VALUE) {
            long[] ds = underLake(main) ? new long[0] : riverDonors(main, null);
            pts.add(ds.length == 0 ? new double[]{lat.x(main), lat.z(main)} : handoff(ds[0], main));
        }
        int i = pts.size();
        pts.add(s);
        pts.add(e);
        long rr = lat.isSea(r) || underLake(r) ? Long.MIN_VALUE : lat.receiver(r);
        pts.add(rr == Long.MIN_VALUE ? new double[]{lat.x(r), lat.z(r)} : handoff(r, rr));
        double floor = Math.max(near(s[0], s[1]), near(e[0], e[1])) + WIDE_RISE;
        int steps = Math.max(2, (int) Math.ceil(Math.hypot(e[0] - s[0], e[1] - s[1]) / RiverSwing.STEP));
        List<double[]> out = new ArrayList<>(steps + 1);
        boolean clean = true;
        for (int k = 0; k <= steps && clean; k++) {
            double[] p = centripetal(pts, i, k / (double) steps);
            clean = Math.hypot(p[0] - lat.x(u), p[1] - lat.z(u)) <= 1.6 * lat.cell && near(p[0], p[1]) <= floor;
            out.add(p);
        }
        if (clean) {
            curved.increment();
            return out;
        }
        cornered.increment();
        path = route(c, s, e, null);
        if (path == null) {
            fallbacks.increment();
            return new ArrayList<>(List.of(s, new double[]{lat.x(u), lat.z(u)}, e));
        }
        return fit(c, path, main == Long.MIN_VALUE ? null : heading(main, u), heading(u, r), half);
    }

    /** The direction from {@code a} to {@code b}; null where they are the same point. */
    private static double[] unit(double[] a, double[] b) {
        double dx = b[0] - a[0], dz = b[1] - a[1], l = Math.hypot(dx, dz);
        return l < 1e-9 ? null : new double[]{dx / l, dz / l};
    }

    /**
     * How far along the curve's segment the crossing from {@code a} into {@code b}, not a control itself, stands: its
     * share of the lattice's own way from the control before it to the control after, by length from crossing to
     * crossing, read alike from both cells. Projected on the chord between the controls, two crossings of a way that
     * doubled back came out of order, and the cell between them, finding nothing to draw, fell back to the old way
     * while its neighbours kept to the curve: the pieces met with a jog.
     */
    private double along(long a, long b) {
        double[] p = handoff(a, b);
        double up = 0.0, down = 0.0;
        long cur = a;
        for (int i = 0; i < WIDE_WALK; i++) {
            long[] ds = riverDonors(cur, null);
            if (ds.length == 0 || underLake(cur)) {
                up += Math.hypot(lat.x(cur) - p[0], lat.z(cur) - p[1]);
                break;
            }
            long d = ds[0];
            double[] q = handoff(d, cur);
            up += Math.hypot(q[0] - p[0], q[1] - p[1]);
            p = q;
            if (control(d, cur)) break;
            cur = d;
        }
        p = handoff(a, b);
        cur = b;
        for (int i = 0; i < WIDE_WALK; i++) {
            long rr = lat.receiver(cur);
            if (rr == Long.MIN_VALUE || underLake(cur) || lat.isSea(cur)) {
                down += Math.hypot(lat.x(cur) - p[0], lat.z(cur) - p[1]);
                break;
            }
            double[] q = handoff(cur, rr);
            down += Math.hypot(q[0] - p[0], q[1] - p[1]);
            p = q;
            if (control(cur, rr)) break;
            cur = rr;
        }
        double len = up + down;
        return len < 1e-9 ? 0.5 : Math.max(0.01, Math.min(0.99, up / len));
    }

    /**
     * The point {@code t} of the way along segment {@code i} of the centripetal Catmull-Rom curve through {@code pts}
     * (ROUND_BENDS): the curve's pace between two points set by the square root of how far apart they are, which keeps
     * it from looping or turning to a point inside a segment. Spaced evenly ({@link #spline}), a short segment between
     * long ones overshot its ends and came back on itself. At the ends of the run the missing point is the next one's
     * mirror, so the curve leaves the end towards the next point as before.
     */
    static double[] centripetal(List<double[]> pts, int i, double t) {
        int n = pts.size();
        double[] p1 = pts.get(i), p2 = pts.get(i + 1);
        double[] p0 = i > 0 ? pts.get(i - 1) : null, p3 = i + 2 < n ? pts.get(i + 2) : null;
        if (p0 == null || Math.hypot(p1[0] - p0[0], p1[1] - p0[1]) < 1e-6) p0 = new double[]{2 * p1[0] - p2[0], 2 * p1[1] - p2[1]};
        if (p3 == null || Math.hypot(p3[0] - p2[0], p3[1] - p2[1]) < 1e-6) p3 = new double[]{2 * p2[0] - p1[0], 2 * p2[1] - p1[1]};
        double k1 = knot(p0, p1), k2 = k1 + knot(p1, p2), k3 = k2 + knot(p2, p3);
        if (k2 - k1 < 1e-9) return new double[]{p1[0], p1[1]};
        double u = k1 + (k2 - k1) * t;
        double[] a1 = mix(p0, p1, 0.0, k1, u), a2 = mix(p1, p2, k1, k2, u), a3 = mix(p2, p3, k2, k3, u);
        double[] b1 = mix(a1, a2, 0.0, k2, u), b2 = mix(a2, a3, k1, k3, u);
        return mix(b1, b2, k1, k2, u);
    }

    /** The centripetal spacing of two points: the square root of the distance between them. */
    private static double knot(double[] a, double[] b) {
        return Math.max(1e-3, Math.sqrt(Math.hypot(b[0] - a[0], b[1] - a[1])));
    }

    /** The point between {@code a} at knot {@code ka} and {@code b} at {@code kb}, at knot {@code u}. */
    private static double[] mix(double[] a, double[] b, double ka, double kb, double u) {
        double w = (u - ka) / (kb - ka);
        return new double[]{a[0] + (b[0] - a[0]) * w, a[1] + (b[1] - a[1]) * w};
    }

    /** The point {@code t} of the way along segment {@code i} of the Catmull-Rom curve through {@code pts}. */
    private static double[] spline(List<double[]> pts, int i, double t) {
        double[] p0 = pts.get(Math.max(0, i - 1)), p1 = pts.get(i), p2 = pts.get(i + 1), p3 = pts.get(Math.min(pts.size() - 1, i + 2));
        double m1x = (p2[0] - p0[0]) * 0.5, m1z = (p2[1] - p0[1]) * 0.5, m2x = (p3[0] - p1[0]) * 0.5, m2z = (p3[1] - p1[1]) * 0.5;
        double t2 = t * t, t3 = t2 * t;
        double h00 = 2 * t3 - 3 * t2 + 1, h10 = t3 - 2 * t2 + t, h01 = -2 * t3 + 3 * t2, h11 = t3 - t2;
        return new double[]{h00 * p1[0] + h10 * m1x + h01 * p2[0] + h11 * m2x, h00 * p1[1] + h10 * m1z + h01 * p2[1] + h11 * m2z};
    }

    /**
     * A way made fit to draw: the grid's zigzags straightened where they stray less than half a step from a straight
     * line, then the corners cut, three times over. A corner is only cut where both new points stay in the cell. The
     * leads along the cell edge are kept through the straightening, so the water still sets off the way the next cell
     * takes it on.
     */
    private List<double[]> tidy(Cell c, Led way, double half) {
        List<double[]> path = way.path();
        if (path.size() <= 2) return path;
        boolean[] keep = new boolean[path.size()];
        keep[0] = true;
        keep[path.size() - 1] = true;
        if (way.in()) keep[1] = true;
        if (way.out()) keep[path.size() - 2] = true;
        simplify(path, 0, path.size() - 1, Math.max(0.5 * grid, STRAIGHTEN * half), keep);
        List<double[]> p = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) if (keep[i]) p.add(path.get(i));
        p = fillet(c, p, FILLET * Math.max(half, grid));
        for (int pass = 0; pass < SMOOTH_PASSES && p.size() > 2; pass++) {
            List<double[]> out = new ArrayList<>();
            out.add(p.get(0));
            for (int i = 1; i < p.size() - 1; i++) {
                double[] a = p.get(i - 1), b = p.get(i), d = p.get(i + 1);
                double[] q = {b[0] + (a[0] - b[0]) * 0.25, b[1] + (a[1] - b[1]) * 0.25};
                double[] r = {b[0] + (d[0] - b[0]) * 0.25, b[1] + (d[1] - b[1]) * 0.25};
                if (c.contains(q[0], q[1]) && c.contains(r[0], r[1])) {
                    out.add(q);
                    out.add(r);
                } else {
                    out.add(b);
                }
            }
            out.add(p.get(p.size() - 1));
            p = out;
        }
        return p;
    }

    /**
     * Every corner of a way rounded on a circle of radius {@code radius}, where the two sides are long enough for it
     * and the arc stays in the cell; otherwise on the largest circle they leave room for. A river bends on a curve
     * a few times as wide as itself; cut once at a quarter of each side, a corner between two long straight reaches
     * of a wide river was still a street corner.
     */
    private List<double[]> fillet(Cell c, List<double[]> p, double radius) {
        if (p.size() <= 2) return p;
        List<double[]> out = new ArrayList<>();
        out.add(p.get(0));
        for (int i = 1; i < p.size() - 1; i++) {
            double[] a = p.get(i - 1), b = p.get(i), d = p.get(i + 1);
            double l1 = Math.hypot(b[0] - a[0], b[1] - a[1]), l2 = Math.hypot(d[0] - b[0], d[1] - b[1]);
            if (l1 < 1e-6 || l2 < 1e-6) { out.add(b); continue; }
            double ux = (b[0] - a[0]) / l1, uz = (b[1] - a[1]) / l1, vx = (d[0] - b[0]) / l2, vz = (d[1] - b[1]) / l2;
            double turn = Math.acos(Math.max(-1.0, Math.min(1.0, ux * vx + uz * vz)));
            if (turn < 0.05 || turn > 3.0) { out.add(b); continue; }
            double side = Math.signum(ux * vz - uz * vx);
            double tan = Math.tan(turn * 0.5);
            double t = Math.min(radius * tan, 0.45 * Math.min(l1, l2));
            List<double[]> arc = null;
            for (int tries = 0; tries < 3 && arc == null; tries++, t *= 0.5) {
                double r = t / tan;
                double sx = b[0] - ux * t, sz = b[1] - uz * t;
                double cx = sx - uz * side * r, cz = sz + ux * side * r;
                double ax = sx - cx, az = sz - cz;
                int steps = Math.max(2, (int) Math.ceil(turn * r / Math.max(1.0, 0.5 * grid)));
                List<double[]> pts = new ArrayList<>(steps + 1);
                boolean fits = true;
                for (int k = 0; k <= steps && fits; k++) {
                    double ang = side * turn * k / steps, cs = Math.cos(ang), sn = Math.sin(ang);
                    double px = cx + ax * cs - az * sn, pz = cz + ax * sn + az * cs;
                    if (!c.contains(px, pz)) fits = false;
                    pts.add(new double[]{px, pz});
                }
                if (fits) arc = pts;
            }
            if (arc == null) out.add(b);
            else out.addAll(arc);
        }
        out.add(p.get(p.size() - 1));
        return out;
    }

    /** A way through a cell, and whether it was given a lead along the cell edge at its start and at its end. */
    private record Led(List<double[]> path, boolean in, boolean out) {}

    /**
     * Which way water crosses from one node's cell into the next, worked out alike from both: half way between the
     * way in from the first node to the crossing and the way on from the crossing to the second. Along the straight
     * line between the two nodes the crossing, which sits at the lowest point of the edge rather than its middle, was
     * met at a slant, and the turn it forced went inside the cell instead.
     */
    private double[] across(long from, long to) {
        double[] hh = handoff(from, to);
        double ax = hh[0] - lat.x(from), az = hh[1] - lat.z(from), al = Math.hypot(ax, az);
        double cx = lat.x(to) - hh[0], cz = lat.z(to) - hh[1], cl = Math.hypot(cx, cz);
        if (al < 1e-9 || cl < 1e-9) return null;
        double tx = ax / al + cx / cl, tz = az / al + cz / cl, tl = Math.hypot(tx, tz);
        return tl < 1e-9 ? null : new double[]{tx / tl, tz / tl};
    }

    /**
     * The heading a river crosses from {@code from}'s cell into {@code to}'s with (SMOOTH_BENDS): along the chord
     * from the crossing it came in by to the crossing it goes on by, read alike from both cells. Crossing along the
     * lattice's own step, a river that stepped from east to south turned the whole right angle inside one cell, a
     * turn of a width and a half on a wide river; along the chord the turn is shared between the two cells, as a
     * Catmull-Rom curve shares it. {@link #across} where there is no crossing before or after, or the world is older.
     */
    private double[] heading(long from, long to) {
        if (!bends) return across(from, to);
        double[] before = crossingInto(from, 1), after = crossingOutOf(to, 1);
        if (before == null || after == null) return across(from, to);
        double tx = after[0] - before[0], tz = after[1] - before[1], tl = Math.hypot(tx, tz);
        if (tl < 1e-9) return across(from, to);
        double[] here = across(from, to);
        // Never turned back against the crossing's own line: the curve would loop.
        if (here != null && (tx * here[0] + tz * here[1]) / tl < 0.2) return here;
        return new double[]{tx / tl, tz / tl};
    }

    /**
     * Where the river came into the cell {@code k} cells up its biggest donors from {@code u}: that cell's crossing in,
     * or the node itself at a head, or the last crossing found where the river is shorter than that.
     */
    private double[] crossingInto(long u, int k) {
        long cur = u;
        double[] at = null;
        for (int i = 0; i < k; i++) {
            long[] ds = riverDonors(cur, null);
            if (ds.length == 0) return at != null ? at : new double[]{lat.x(cur), lat.z(cur)};
            at = handoff(ds[0], cur);
            cur = ds[0];
        }
        return at;
    }

    /** Where the river goes on out of the cell {@code k} cells down its receivers from {@code u}; the node itself at a sink. */
    private double[] crossingOutOf(long u, int k) {
        long cur = u;
        double[] at = null;
        for (int i = 0; i < k; i++) {
            long r = lat.receiver(cur);
            if (r == Long.MIN_VALUE) return at != null ? at : new double[]{lat.x(cur), lat.z(cur)};
            at = handoff(cur, r);
            cur = r;
        }
        return at;
    }

    /**
     * A way through a cell made to leave and enter along the line between the two cells, so that where one cell's
     * way ends and the next one's begins the river runs straight on. Each cell used to reach the crossing from
     * wherever its own grid led, and the two came in at an angle: the sharp turns were all at the cell edges.
     * {@code in} and {@code out} are the directions at the start and the end, null where there is nothing to match.
     */
    private Led lead(Cell c, List<double[]> path, double[] in, double[] out) {
        double len = LEAD * grid;
        List<double[]> p = new ArrayList<>(path);
        boolean led = false, ledOut = false;
        if (in != null && p.size() >= 2) {
            double[] s = p.get(0);
            double[] q = {s[0] + in[0] * len, s[1] + in[1] * len};
            if (c.contains(q[0], q[1])) {
                // Grid points short of the lead would make the way double back on itself.
                while (p.size() > 2 && Math.hypot(p.get(1)[0] - s[0], p.get(1)[1] - s[1]) < len * 1.25) p.remove(1);
                p.add(1, q);
                led = true;
            }
        }
        if (out != null && p.size() >= 2) {
            double[] e = p.get(p.size() - 1);
            double[] q = {e[0] - out[0] * len, e[1] - out[1] * len};
            if (c.contains(q[0], q[1])) {
                // Never the lead just put in at the start.
                int keepFrom = led ? 2 : 1;
                while (p.size() - 2 >= keepFrom
                        && Math.hypot(p.get(p.size() - 2)[0] - e[0], p.get(p.size() - 2)[1] - e[1]) < len * 1.25) {
                    p.remove(p.size() - 2);
                }
                p.add(p.size() - 1, q);
                ledOut = true;
            }
        }
        // Too short a way for both leads: the one at the end would sit on the one at the start.
        if (led && ledOut && p.size() < 4) ledOut = false;
        return new Led(p, led, ledOut);
    }

    private static void simplify(List<double[]> p, int a, int b, double tol, boolean[] keep) {
        if (b - a < 2) return;
        double[] s = {p.get(a)[0], p.get(a)[1], p.get(b)[0], p.get(b)[1]};
        double worst = -1;
        int at = -1;
        for (int i = a + 1; i < b; i++) {
            double d = distToSeg(s, p.get(i)[0], p.get(i)[1]);
            if (d > worst) {
                worst = d;
                at = i;
            }
        }
        if (worst <= tol) return;
        keep[at] = true;
        simplify(p, a, at, tol, keep);
        simplify(p, at, b, tol, keep);
    }

    /** A plain binary heap of grid points by cost. */
    private static final class Heap {
        private double[] key;
        private int[] val;
        private int size;

        Heap(int n) {
            key = new double[Math.max(16, n)];
            val = new int[Math.max(16, n)];
        }

        boolean empty() {
            return size == 0;
        }

        double topKey() {
            return key[0];
        }

        void push(double k, int v) {
            if (size == key.length) {
                key = Arrays.copyOf(key, size * 2);
                val = Arrays.copyOf(val, size * 2);
            }
            int i = size++;
            while (i > 0) {
                int p = (i - 1) / 2;
                if (key[p] <= k) break;
                key[i] = key[p];
                val[i] = val[p];
                i = p;
            }
            key[i] = k;
            val[i] = v;
        }

        int pop() {
            int top = val[0];
            double k = key[--size];
            int v = val[size];
            int i = 0;
            while (true) {
                int l = 2 * i + 1;
                if (l >= size) break;
                int m = l + 1 < size && key[l + 1] < key[l] ? l + 1 : l;
                if (key[m] >= k) break;
                key[i] = key[m];
                val[i] = val[m];
                i = m;
            }
            key[i] = k;
            val[i] = v;
            return top;
        }
    }
}
