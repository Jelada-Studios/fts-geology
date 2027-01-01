// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

/**
 * The shape of a river's dry bank, from its water's edge out to the valley floor (RIVER_BANKS, round 307). The channel's
 * wall climbs two blocks for every block out and is cut no higher than two blocks over the water; past that the ground is
 * left as the valley laid it. The valley floor stood two or three blocks over the water, so all along a river a step of
 * that height stood about two blocks out from the water, a lip a block wide at the water's level in front of it: the river
 * ran in a trench. A real river's banks are not like that. Seen across one:
 * <ul>
 *   <li>on a straight reach the flood plain slopes down to the water over a few blocks, the bank a block or so over the
 *   river's level;</li>
 *   <li>on a bend's inner side the river drops its load as it slows: a point bar, a wide low tongue of gravel or sand
 *   level with the water, rising gently to the plain behind it;</li>
 *   <li>on a bend's outer side the current undercuts the bank: a cut bank, steep and narrow, standing over the water.</li>
 * </ul>
 * Only dry ground is lowered, and never under the water's top block: the water, the width and every column's being wet
 * or dry stay as the river network laid them (BedProfile shapes the floor under the water). Pure numbers here;
 * {@code RiverNetwork.look} works out where a column stands across its river, how high the water near it stands and
 * how sharply the river bends, and {@code RiverNetwork.bankAt} lays the bank on the ground it is given.
 */
public final class BankProfile {
    private BankProfile() {}

    /**
     * How far past a length's own edge its water still counts for the bank's lip, blocks (times the world's width): a
     * tributary, a pond's disc or the water a length further up a fall standing within this of a column holds its bank
     * up as high as its own water, so no water stands beside the lowered bank with nothing to hold it.
     */
    public static final double GUARD = 4.0;
    /**
     * Blocks along a length its water is read ahead of the column's own place on it, for the guard: the water standing in
     * a column beside this one sits up to a block further along its length, where on a sloping length it may already be
     * over the next block line, so the guard reads it this far on (the higher end's way) to be sure of holding it.
     */
    public static final double GUARD_AHEAD = 2.0;
    /** The lip of a straight reach's bank: this many blocks over the water's top block. */
    static final double LIP = 1.0;
    /**
     * How wide the bank is on a straight reach, blocks out from the lip to the valley floor (times the world's width):
     * WIDE_FROM and WIDE_PER_HALF a block of the river's half width, between WIDE_LEAST and WIDE_MOST.
     */
    static final double WIDE_FROM = 2.0, WIDE_PER_HALF = 0.5, WIDE_LEAST = 2.0, WIDE_MOST = 7.0;
    /**
     * The most the bank takes off the valley floor, blocks (times the world's width): a hillside standing higher over the
     * water than this keeps its step, a little lower.
     */
    static final double DROP_MOST = 6.0;
    /**
     * Blocks the bank's outer end keeps short of the network's reach (times the world's width): past the reach a column
     * knows no river, and a bank still lowering the ground there would end in a cliff.
     */
    static final double END_SPARE = 2.0;
    /** A bank narrower than this is no bank: the wall as it was. It comes in over the next block. */
    static final double LEAST_WIDE = 1.0;
    /**
     * The point bar on a bend's inner side, by how sharply the river bends there (0 straight, 1 the tightest): the bank
     * wider by INNER_WIDEN times the bend, its first INNER_FLAT times the bend of its width flat, its lip let down to the
     * water's top block from a bend of BAR_FROM over BAR_OVER more.
     */
    static final double INNER_WIDEN = 1.5, INNER_FLAT = 0.5, BAR_FROM = BedProfile.BAR_FROM, BAR_OVER = 0.35;
    /**
     * A bar is laid with gravel or sand only where it reads as one (round 307): a bend of BAR_SIDE or sharper; a bank laid
     * BAR_LAID or more in full, so its flat lies at its lip; a flat BAR_LEAST blocks wide or wider, and the column at
     * least BAR_IN blocks inside the flat's outer end. {@code RiverWater} lays it only where the ground and the lip are
     * level with the river's own top block of water, not a block over. A bar laid over the flat and a fifth of the width past it, from a bend of BAR_FROM on, came out a
     * column or two at a time: a fringe of the tongue a block over the water, or a gentle bend's flat a block wide,
     * single gravel or sand blocks showing on the bank's riser through the snow.
     */
    static final double BAR_SIDE = 0.4, BAR_LAID = 0.9, BAR_LEAST = 2.5, BAR_IN = 1.0;
    /** The same in worlds whose rivers run in bends (LOOSE_RIVERS): wider, flatter inner banks, and more of them bar. */
    static final double LOOSE_WIDEN = 1.7, LOOSE_FLAT = 0.6, LOOSE_FROM = 0.3, LOOSE_SIDE = 0.3, LOOSE_LAID = 0.75,
            LOOSE_LEAST = 2.0, LOOSE_IN = 0.5, LOOSE_GRAVEL = 0.75, LOOSE_BACK = 0.45, LOOSE_BACK_OVER = 0.6;
    /** LOOSE_RIVERS, set with the network's other switches as a world opens. */
    static volatile boolean loose;
    /**
     * A dry bar more than this many blocks over the sea is gravel only: sand among it, as the wet bar has in the hills,
     * stood out on a high valley's banks as single tan blocks. Nearer the sea it is sand with gravel in patches, as the
     * wet bar there is.
     */
    static final int BAR_SAND_OVER_SEA = 12;
    /** The cut bank on a bend's outer side: narrower by OUTER_NARROW times the bend, its lip higher by OUTER_LIFT blocks. */
    static final double OUTER_NARROW = 0.8, OUTER_LIFT = 1.0;
    /**
     * A gorge the trace cut through a hill (its cut allowance, blocks, times the world's width) keeps its walls: the bank
     * is laid in full where there is none and gone from CUT_CLEAR on, so it never ends in a step where a gorge begins.
     */
    static final double CUT_CLEAR = 6.0;
    /** A drawn lake keeps its rim: no bank within LAKE_CLEAR blocks of its water, all of it LAKE_OVER further out. */
    static final double LAKE_CLEAR = 4.0, LAKE_OVER = 4.0;
    /**
     * RIVER_REACHES: the lip's share of {@link #LIP} along the river, by noise in humps CURB_SCALE across (times the
     * world's width): level with the water's top block (share 0) where the noise is under CURB_AT less half of
     * CURB_OVER, a block over it (share 1) from CURB_AT and half of CURB_OVER on. Every straight reach had the same
     * curb a block high all along it, a kerb; a real bank stands level with the water on some stretches.
     */
    static final double CURB_SCALE = 12.0, CURB_AT = -0.1, CURB_OVER = 0.3;
    /** RIVER_REACHES: a bend's outer side keeps the whole curb from a bend of OUTER_CURB on: a cut bank stands over the water. */
    static final double OUTER_CURB = 0.3;
    /**
     * RIVER_REACHES: the share of the bank's rise laid straight from the lip, the rest as the smooth curve. The smooth
     * curve alone starts level, so on a low valley floor two or three columns stood at the lip before the rise began,
     * the same shelf all along the river.
     */
    static final double RAMP_LINEAR = 0.4;
    /** RIVER_REACHES: the bank's width wanders along the river by WIDE_SPREAD times the noise, in humps WIDE_SCALE across (times the world's width). */
    static final double WIDE_SPREAD = 0.25, WIDE_SCALE = 12.0;
    /**
     * RIVER_REACHES: a length of the column's own river that meets its nearest length end to end holds the bank up only
     * within GUARD_LINKED (times the world's width) of its own wet edge; one falling more than GUARD_CUT_FALL a block (a
     * fall) as far as {@link #GUARD} always. Read out to GUARD past its edge, the length above a water step held the
     * first bank columns under the step as high as its own water there, two blocks over the lower pool beside them: a
     * corner of wall at every step down a reach.
     */
    static final double GUARD_LINKED = 1.0, GUARD_CUT_FALL = 0.25;

    /**
     * One column's bank, as {@code RiverNetwork.look} works it out: the lip's height in blocks (the lowest the bank lays
     * the ground), how far from the river's middle the bank begins and how wide it is, the share of its width that is
     * flat, how much of the bank is laid (0 none, 1 all), the bend: positive on the inner side, negative on the outer,
     * and the share of its rise laid straight from the lip (0 in every world made before RIVER_REACHES). Since
     * RIVER_JOINS, near another river, the bank both rivers share (see {@link #height}): its lip, how far past its
     * beginning the column stands, how wide it is and how much of it is laid (0 in every world made before, and
     * wherever no other river is near).
     */
    public record Bank(double lip, double from, double wide, double flat, double amp, float side, double linear,
                       double joinLip, double joinOut, double joinWide, double joinAmp) {
        /** A bank whose rise is the smooth curve alone, as every world made before RIVER_REACHES lays it. */
        public Bank(double lip, double from, double wide, double flat, double amp, float side) {
            this(lip, from, wide, flat, amp, side, 0.0);
        }

        /** A bank with no share laid as one both rivers share, as every world made before RIVER_JOINS lays it. */
        public Bank(double lip, double from, double wide, double flat, double amp, float side, double linear) {
            this(lip, from, wide, flat, amp, side, linear, 0.0, 0.0, 0.0, 0.0);
        }

        /**
         * Whether a column this far from the river's middle lies well inside a point bar's flat, for gravel or sand on its
         * top (see {@link #onBar}).
         */
        public boolean bar(double distance) {
            // LOOSE_RIVERS: the gravel lies along the river, no further back than a share of the river's own width.
            return onBar(distance - from, wide, flat, amp, side) && (!loose || distance - from <= LOOSE_BACK * from * smooth((side - LOOSE_SIDE) / LOOSE_BACK_OVER));
        }
    }

    /**
     * Whether a column {@code out} blocks past the bank's beginning lies well inside a point bar's flat: the bank
     * {@code wide} blocks across, {@code flat} of it flat, laid {@code amp} in full, on the side {@code side} of a bend
     * (see {@link #BAR_SIDE}). Worked out from the column's own bank alone, so the columns that pass lie together in a
     * run along the bend's inner side and across its flat, never one at a time.
     */
    static boolean onBar(double out, double wide, double flat, double amp, double side) {
        double tongue = flat * wide;
        return loose ? side >= LOOSE_SIDE && amp >= LOOSE_LAID && tongue >= LOOSE_LEAST && out >= 0.0 && out <= LOOSE_GRAVEL * tongue - LOOSE_IN
                : side >= BAR_SIDE && amp >= BAR_LAID && tongue >= BAR_LEAST && out >= 0.0 && out <= tongue - BAR_IN;
    }

    /**
     * Whether a dry bar's top {@code overSea} blocks over the sea is sand rather than gravel, by the bed's patch noise
     * {@code n} (-1 to 1): near the sea sand with gravel in patches, as the wet bar is; in the hills gravel only.
     */
    public static boolean barSand(int overSea, double n) {
        return overSea <= BAR_SAND_OVER_SEA && n <= 0.5;
    }

    /** The lip's height over a river whose water's top block is {@code top}. */
    static double lip(int top) {
        return top + 0.5 + LIP;
    }

    /**
     * The lowest a bank may lie where the highest water near it has its top block at {@code guardTop}: level with that
     * block. Water runs out sideways only into an open block at its own level; it never climbs. A bank column whose top
     * block stands at the higher water's top block closes that block beside it, and every bank column next to that water
     * stands within {@link #GUARD} of it and so is held as high. A block over it, as the lip of the river's own water
     * has, holds the same water no better: it only left a two-block step along every reach where a length close by
     * stood a fraction higher across a block line.
     */
    static double held(int guardTop) {
        return guardTop + 0.5;
    }

    /**
     * The bank's lip on its side of a bend (see {@link #sideLip}) over the river's own water's top block {@code top},
     * never lower than {@link #held} keeps it for the highest water standing near, whose top block is {@code guardTop}.
     */
    static double lip(int top, int guardTop, double bend, boolean inner) {
        return Math.max(sideLip(lip(top), bend, inner), held(guardTop));
    }

    /**
     * RIVER_REACHES: the lip over a river whose water's top block is {@code top}, {@code share} (0 to 1) of {@link #LIP}
     * over it: level with that block at 0, which still closes it (see {@link #held}).
     */
    static double lip(int top, double share) {
        return top + 0.5 + LIP * share;
    }

    /**
     * RIVER_REACHES: as {@link #lip(int, int, double, boolean)}, the straight reach's lip {@code share} of a block over
     * the water; a bend's outer side keeps the whole of it from {@link #OUTER_CURB} on.
     */
    static double lip(int top, int guardTop, double bend, boolean inner, double share) {
        double s = inner ? share : Math.max(share, smooth(bend / OUTER_CURB));
        return Math.max(sideLip(lip(top, s), bend, inner), held(guardTop));
    }

    /** RIVER_REACHES: the lip's share of {@link #LIP} where the curb's noise is {@code n} (-1 to 1). */
    static double curbShare(double n) {
        return smooth((n - CURB_AT) / CURB_OVER + 0.5);
    }

    /** RIVER_REACHES: what the bank's width is multiplied by where its noise is {@code n} (-1 to 1). */
    static double wideShare(double n) {
        return 1.0 + WIDE_SPREAD * clamp(n, -1.0, 1.0);
    }

    /**
     * RIVER_REACHES: whether a length near a column holds the column's bank up no more. Only a length of the column's
     * own river ({@code same}, as the shaped bed reads it) meeting its nearest length end to end ({@code linked}), both
     * the river's own course, falling {@code fall} a block at most {@link #GUARD_CUT_FALL}, with the column
     * {@code pastWet} blocks past that length's wet edge, more than {@link #GUARD_LINKED} (times {@code h}). A river
     * joining, a pond, a lake's disc and the length over a fall hold the bank up as far as {@link #GUARD} always.
     */
    static boolean linkedSkip(boolean linked, boolean same, byte kind, byte bestKind, double fall, double pastWet, double h) {
        return linked && same && kind == RiverPieces.CHANNEL && bestKind == RiverPieces.CHANNEL
                && fall <= GUARD_CUT_FALL && pastWet > GUARD_LINKED * h;
    }

    /**
     * RIVER_FALLS: whether a length holds the bank up as far as {@link #GUARD} however it meets the column's nearest: the
     * level piece above a river fall's lip ({@code fallTop}), so the banks either side of the fall stand at its upper
     * water, shoulders of rock, and the upper water's corners never stand over the drop; or a length falling more than
     * {@link #GUARD_CUT_FALL} a block, as always.
     */
    static boolean guardsFar(boolean fallTop, double fall) {
        return fallTop || fall > GUARD_CUT_FALL;
    }

    /**
     * RIVER_LIPS: whether a guard candidate's water reaches the column only through the column's own river, and so holds
     * its bank up no more: its nearest point ({@code acrossG}) lies on or past the middle of the column's own river, seen
     * from the column ({@code acrossC}; cross products against that river's line, the same sign the same side), and the
     * column stands more than {@link #GUARD_LINKED} (times {@code h}) past the candidate's widest wet edge
     * ({@code pastWet}). A column on the river's line itself ({@code acrossC} 0) is kept.
     */
    static boolean shielded(double acrossG, double acrossC, double pastWet, double h) {
        if (acrossC == 0.0) return false;
        return acrossG * Math.signum(acrossC) <= 0.0 && pastWet > GUARD_LINKED * h;
    }

    /** RIVER_LIPS: the most RIVER_REACHES may widen a river {@code half} either side, blocks: its cap and edge roughness. */
    static double wanderMost(double half, double h) {
        return Math.min((ReachWidth.WIDE_MOST - 1.0) * half, ReachWidth.BLOCKS_MOST * h) + ReachWidth.EDGE_ROUGH;
    }

    /**
     * The water a length {@code len} blocks long, its water {@code from} at its upper end and {@code to} at its lower,
     * is read at for the guard {@code t} of the way along it: the higher of its water there and {@link #GUARD_AHEAD}
     * further toward its higher end.
     */
    static double guardWater(double from, double to, double t, double len) {
        double here = from + (to - from) * t;
        return len < 1e-6 ? here : here + Math.abs(to - from) * Math.min(1.0, GUARD_AHEAD / len);
    }

    /** How far from the river's middle the bank begins: where the channel's wall reaches the top of the water's top block. */
    static double from(double half, double bed, int top, double wall) {
        return half + (top + 0.5 - bed) / wall;
    }

    /** A straight reach's bank width, blocks, for a river {@code half} blocks either side of its middle. */
    static double width(double half, double h) {
        return h * clamp(WIDE_FROM + WIDE_PER_HALF * half / h, WIDE_LEAST, WIDE_MOST);
    }

    /** The widest the bank may be, blocks, beginning {@code from} out in a network that sees {@code reach} out. */
    static double room(double reach, double from, double h) {
        return reach - from - END_SPARE * h;
    }

    /** The widest any bank can be here, at the tightest bend's inner side: past this no column needs working out. */
    static double widest(double wide, double room) {
        return Math.min(room, wide * (1.0 + (loose ? LOOSE_WIDEN : INNER_WIDEN)));
    }

    /** The bank's width on its side of a bend {@code bend} (0 to 1) sharp, never past the room. */
    static double sideWidth(double wide, double bend, boolean inner, double room) {
        double w = inner ? wide * (1.0 + (loose ? LOOSE_WIDEN : INNER_WIDEN) * bend) : wide * (1.0 - OUTER_NARROW * bend);
        return Math.min(room, w);
    }

    /** The bank's lip on its side of a bend: let down to the water's top block on a point bar, raised on a cut bank. */
    static double sideLip(double lip, double bend, boolean inner) {
        return inner ? lip - LIP * smooth((bend - (loose ? LOOSE_FROM : BAR_FROM)) / BAR_OVER) : lip + OUTER_LIFT * bend;
    }

    /** The share of the bank's width that lies flat at its lip: a point bar's tongue, none on a straight reach or outside. */
    static double sideFlat(double bend, boolean inner) {
        return inner ? (loose ? LOOSE_FLAT : INNER_FLAT) * bend : 0.0;
    }

    /** How much of the bank is laid where the trace allowed a gorge {@code cut} blocks deep. */
    static double cutFade(double cut, double h) {
        return cut <= 0 ? 1.0 : 1.0 - smooth(cut / (CUT_CLEAR * h));
    }

    /** How much of the bank is laid near a drawn lake {@code shore} blocks off (MAX_VALUE for none). */
    static double lakeFade(double shore, double h) {
        return shore == Double.MAX_VALUE ? 1.0 : smooth((shore - LAKE_CLEAR * h) / (LAKE_OVER * h));
    }

    /**
     * How much of the bank is laid with another river or pond {@code apart} blocks past its edge and this column
     * {@code over} blocks past its own river's: none half way between the two, so the two rivers' banks meet without a
     * step, and all of it a bank's width nearer its own.
     */
    static double apartFade(double apart, double over, double wide) {
        return apart == Double.MAX_VALUE ? 1.0 : smooth((apart - over - 1.0) / wide);
    }

    /**
     * RIVER_JOINS: how far a column {@code open} blocks past the nearest open water's edge stands past where the
     * channel's cut wall, climbing {@code wall} blocks a block from a bed at {@code bed}, reaches the top of that water's
     * top block {@code top}: where the bank both rivers share begins. It grows with {@code open} alone, so it runs on
     * without a break where the nearest river changes from one to the other.
     */
    static double joinOut(double open, double bed, int top, double wall) {
        return open - (top + 0.5 - bed) / wall;
    }

    /**
     * RIVER_JOINS: the share of a column laid as the bank both rivers share: what the fade toward another river
     * ({@code apart}, {@link #apartFade}) took from the river's own bank, laid {@code rest} in full by everything else,
     * and not what a lake's disc, a pond, a drawn lake or a river gone underground took ({@code apartNoShare}, the fade
     * toward those alone). Never under nought.
     */
    static double joinedShare(double rest, double apart, double apartNoShare) {
        return rest * Math.max(0.0, apartNoShare - apart);
    }

    /**
     * RIVER_JOINS: the water the bank both rivers share is held up for: the highest of the {@code n} guard candidates'
     * waters {@code water}, none passed over. The river's own bank lets a length of its own river go
     * ({@link #linkedSkip}), and only where its nearest length is its own course: seen from a river joining it, the same
     * length still counts, so the guard, and with it the shared bank's lip, changed by a block on the line where the
     * nearest river changes. Every candidate counted, it is the same whichever river is nearest, as every world made
     * before RIVER_REACHES read the guard. Minus infinity for none.
     */
    static double joinGuard(double[] water, int n) {
        double g = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) g = Math.max(g, water[i]);
        return g;
    }

    /**
     * RIVER_JOINS: the lip of the bank both rivers share, over water whose top block is {@code top}: a straight reach's,
     * {@code share} of a block over it, never under {@link #held} for the shared guard {@code guard} (see
     * {@link #joinGuard}).
     */
    static double joinLip(int top, double guard, double share) {
        return lip(top, (int) Math.floor(guard), 0.0, false, share);
    }

    /** The rise from the lip (0) to the valley floor (1), {@code t} of the way out across a bank {@code flat} of it flat. */
    static double ramp(double t, double flat) {
        return ramp(t, flat, 0.0);
    }

    /**
     * As {@link #ramp(double, double)}, {@code linear} of the rise laid straight from the flat's end and the rest as the
     * smooth curve: with any of it straight the bank begins to rise at once (RIVER_REACHES).
     */
    static double ramp(double t, double flat, double linear) {
        double u = Math.max(0.0, (t - flat) / (1.0 - flat));
        return (1.0 - linear) * smooth(u) + linear * Math.min(1.0, u);
    }

    /**
     * The ground at a column {@code out} blocks past the bank's beginning, on ground standing at {@code ground}: never
     * higher than the ground, never under the lip, the ground itself past the bank's width or where there is no bank.
     */
    static double height(double ground, Bank b, double out, double h) {
        double own = ownHeight(ground, b, out, h);
        if (b == null || b.joinAmp() <= 0) return own;
        // RIVER_JOINS: the share the fade toward another river took, laid as the bank both rivers share. With the own
        // share it is a mix of the ground and two banks, each never under its lip, that never adds to more than the
        // whole: so never over the ground, and never under the lower of the two lips.
        return own - b.joinAmp() * (ground - profile(ground, b.joinLip(), b.joinOut(), b.joinWide(), 0.0, RAMP_LINEAR, h));
    }

    /** The river's own bank on {@code ground}, as {@link #height} laid it in every world made before RIVER_JOINS. */
    private static double ownHeight(double ground, Bank b, double out, double h) {
        if (b == null || ground <= b.lip() || out < 0.0 || out >= b.wide()) return ground;
        double drop = Math.min(ground - b.lip(), DROP_MOST * h);
        double y = ground - drop * (1.0 - ramp(out / b.wide(), b.flat(), b.linear()));
        return ground - b.amp() * (ground - y);
    }

    /**
     * RIVER_JOINS: one bank's ground on {@code ground}, laid in full: {@code out} blocks past its beginning across a bank
     * {@code wide} blocks wide, {@code flat} of it flat, {@code linear} of its rise straight; never over the ground,
     * never under {@code lip}, and the ground itself past its width.
     */
    static double profile(double ground, double lip, double out, double wide, double flat, double linear, double h) {
        if (ground <= lip || out < 0.0 || out >= wide) return ground;
        double drop = Math.min(ground - lip, DROP_MOST * h);
        return ground - drop * (1.0 - ramp(out / wide, flat, linear));
    }

    static double smooth(double t) {
        return BedProfile.smooth(t);
    }

    static double clamp(double v, double lo, double hi) {
        return BedProfile.clamp(v, lo, hi);
    }
}
