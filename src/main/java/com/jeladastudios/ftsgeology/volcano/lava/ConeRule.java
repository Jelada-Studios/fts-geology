// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * How a volcano's cone grows from its eruptions (round 389, roadmap item 7), with nothing of the game in it, so that
 * it can be tested on its own.
 *
 * <p>A cone is built by what falls round its vent and what runs down its flanks. The flows already leave their rock
 * where they set, and a later flow reads it as ground, so flows stack. What was missing is the rest of the cycle: a
 * crater whose lake set into a lid stays full, and with every eruption a strato would end up flat-topped. Here the
 * lid's blast (the explosive start of the next eruption, {@link LidRule}) digs the crater out again down to the floor
 * it had before its lake, and throws the rock it digs out over the cone as tephra; and each eruption that poured from
 * a crater leaves a little of its lava as spatter and scoria round the rim. The tephra lies thickest at the rim and
 * thins outward, {@code exp(-(d - r) / L)} with {@code d} a column's distance from the crater's middle, {@code r} the
 * crater's radius and {@code L} the fall-off length: the near-exponential thinning of fall deposits with distance
 * (Pyle 1989, recalled). The dug rock's volume is shared out over the columns, in eighths of a block, and what a
 * column cannot take is lost, never doubled. The spatter is a share of the eruption's volume laid on top of its lava:
 * the model's lava carries no tephra of its own, so this is the cone's fall deposit, not lava taken from the flow.</p>
 */
public final class ConeRule {

    private ConeRule() {}

    /** The most eighths one column takes from one fall: two blocks. */
    public static final int MOST = 16;
    /** Fall-off lengths the deposit reaches out to: past {@code r + REACH * L} a column takes nothing. */
    public static final double REACH = 3.0;
    /**
     * Share of a crater eruption's lava that falls round the rim as spatter and scoria. Hawaiian fountains put a few
     * per cent of what they erupt into their cones (Head and Wilson 1989, recalled); the rest runs off as lava.
     */
    public static final double SPATTER_SHARE = 0.03;
    /** Fall-off length of the spatter round a rim, blocks: a rampart, not a blanket. */
    public static final double SPATTER_L = 2.0;

    /** The weight of a column {@code d} blocks from the crater's middle, for a crater of radius {@code r}: 0 inside it. */
    public static double weight(double d, double r, double l) {
        if (d <= r || l <= 0.0 || d > r + REACH * l) return 0.0;
        return Math.exp(-(d - r) / l);
    }

    /** The sum of the weights of every column round a crater of radius {@code r}, for sharing out a volume. */
    public static double norm(double r, double l) {
        int reach = (int) Math.ceil(r + REACH * l);
        double sum = 0.0;
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) sum += weight(Math.sqrt(dx * dx + dz * dz), r, l);
        }
        return sum;
    }

    /**
     * The eighths a column {@code d} blocks out takes of {@code total} eighths shared round a crater of radius
     * {@code r} with fall-off {@code l}, whose weights sum to {@code norm}; at most {@link #MOST}.
     */
    public static int eighths(double d, double r, double l, double total, double norm) {
        if (norm <= 0.0 || total <= 0.0) return 0;
        double e = total * weight(d, r, l) / norm;
        // Rounded by a fixed half, so a thin fall far out is not all lost to rounding and not all doubled either.
        return (int) Math.min(MOST, Math.floor(e + 0.5));
    }

    /**
     * The eighths every column of a fall takes, by its index {@code k} in the fall's raster ({@code side * side}
     * columns, {@code side = 2 * reach + 1}, {@code dx = k % side - reach}), with the rounding's remainder carried on
     * from column to column in the scattered order (review of round 389). Rounded column by column, a thin fall spread
     * over many columns (a rim's spatter: 55 eighths over a few hundred columns) laid a seventh of its volume; carried,
     * the whole of it is laid, the remainder of the last column under half an eighth. What a column cannot take past
     * {@link #MOST} is not carried (it would land anywhere in the scatter) and is counted in {@code over[0]}.
     */
    public static int[] share(int reach, double r, double l, double total, double norm, int step, long[] over) {
        int side = 2 * reach + 1, n = side * side;
        int[] out = new int[n];
        if (norm <= 0.0 || total <= 0.0) return out;
        double carry = 0.5;
        long cut = 0;
        for (int i = 0; i < n; i++) {
            int k = scatter(i, n, step);
            int dx = k % side - reach, dz = k / side - reach;
            double w = weight(Math.sqrt(dx * dx + dz * dz), r, l);
            if (w <= 0.0) continue;
            carry += total * w / norm;
            int e = (int) Math.floor(carry);
            carry -= e;
            if (e > MOST) {
                cut += e - MOST;
                e = MOST;
            }
            out[k] = e;
        }
        if (over != null && over.length > 0) over[0] = cut;
        return out;
    }

    /**
     * Whether a block at height {@code y} of a crater column is dug out by a lid's blast: at or over the column's dug
     * floor ({@link #bowlFloor}) and set lava (a lid's rock).
     */
    public static boolean digs(int y, int floorY, boolean lidRock) {
        return lidRock && y >= floorY;
    }

    /**
     * The floor a blast digs a crater column down to, {@code d} blocks from its middle, for a lake of radius
     * {@code rLake} over a floor at {@code floorY} that spilled at {@code spillY}: a bowl, the floor in the middle
     * rising to the spill level at the lake's edge as {@code (d / rLake)^2}. The rock under a lake's edge is the
     * crater's own sloping wall, not lake: the old ground of each column is no longer known once the lake has set, and a
     * cylinder dug to the floor would cut into it; the bowl does not.
     */
    public static int bowlFloor(double d, double rLake, int floorY, int spillY) {
        if (rLake <= 0.0) return spillY;
        double f = Math.min(1.0, d / rLake);
        return floorY + (int) Math.ceil(Math.max(0, spillY - floorY) * f * f);
    }

    // --- A dormant crater waking (round 395, E2) ---------------------------------------------------------------

    /**
     * How explosive a volcano's waking is, 0 to 1, by its kind (round 395, the owner's E2): a basalt shield wakes
     * mostly by fountaining, whose spatter builds its crater's lip up (a spatter rampart); an andesite strato wakes
     * mostly by blasts that throw out part of its crater's inside, so its crater deepens and widens. Kilauea's and
     * Erta Ale's pit craters are rimmed by spatter, Stromboli's and Vulcano's are emptied by their explosions and
     * refilled by their lava (recalled). {@code kind} null (a crater no planned volcano answers for) goes by the lava:
     * andesite blasts more than basalt, fluid basalt least.
     */
    public static double explosivity(com.jeladastudios.ftsgeology.volcano.VolcanoType kind, LavaType lava) {
        if (kind != null) {
            return switch (kind) {
                case STRATOVOLCANO -> 0.75;
                case CALDERA -> 0.85;
                case SHIELD -> 0.2;
                case FISSURE -> 0.15;
            };
        }
        if (lava == LavaType.BASALTIC_ANDESITE) return 0.6;
        return lava == LavaType.FLUID_BASALT ? 0.2 : 0.35;
    }

    /**
     * How strong a waking is, 0 to 1: by the volcano's magnitude ({@code magnitude} 4 to 40, under 0 unknown) or by the
     * lava the eruption is to pour ({@code volumeM3}, 3000 m3 nothing, 300 000 m3 all), whichever is the more.
     */
    public static double strength(int magnitude, double volumeM3) {
        double m = magnitude < 0 ? 0.0 : (magnitude - 4) / 36.0;
        double v = volumeM3 > 0 ? (Math.log10(volumeM3) - 3.5) / 2.0 : 0.0;
        return Math.max(0.0, Math.min(1.0, Math.max(m, v)));
    }

    /** The most blocks a blast deepens a crater by under its old floor, and widens it by past its old lake. */
    public static final int DEEP_MOST = 6, WIDE_MOST = 2;
    /** The most blocks a waking's spatter raises a crater's lip by, over its old spill level. */
    public static final int LIP_MOST = 4;
    /** Width of the lip's rampart, blocks, outside the crater's lake. */
    public static final double LIP_W = 2.5;

    /** The share of the most a waking of strength {@code s} reaches: two fifths for the weakest, all for the strongest. */
    static double reach(double s) {
        return 0.4 + 0.6 * Math.max(0.0, Math.min(1.0, s));
    }

    /** Blocks a waking of explosivity {@code e} and strength {@code s} deepens its crater by, under the old floor. */
    public static int deepen(double e, double s) {
        return (int) Math.round(e * reach(s) * DEEP_MOST);
    }

    /** Blocks it widens its crater's lake by. */
    public static int widen(double e, double s) {
        return (int) Math.round(e * reach(s) * WIDE_MOST);
    }

    /**
     * Blocks its spatter raises the crater's lip by over the old spill level: at least one, so that the lake is held
     * again inside the new lip whatever the kind, the blast's dig apart.
     */
    public static int lip(double e, double s) {
        return Math.max(1, (int) Math.round((1.0 - e) * reach(s) * LIP_MOST));
    }

    /**
     * Eighths a column {@code d} blocks from the crater's middle, its top block at {@code top}, takes of a waking's
     * rampart round a lake of radius {@code rLake} whose new lip stands at {@code lipY}: in the ring {@code rIn < d <=
     * rOut} (from a block inside the lake's edge, where the dug bowl meets the old spill level and leaves the rim a
     * block under it, out to {@link #LIP_W} past the crater's widened edge), the column is raised to the lip, but never
     * by more than {@code lip + 1} blocks (an outer flank lower than the lip gets a ridge, not a wall), and nothing
     * where it stands at or over the lip already.
     */
    public static int rampart(double d, double rIn, double rOut, int top, int lipY, int lip) {
        if (d <= rIn || d > rOut || top >= lipY) return 0;
        return 8 * Math.min(lipY - top, lip + 1);
    }

    /**
     * Whether a block at height {@code y} of a crater column may be dug out by a waking's blast (round 395, E2): at or
     * over the column's new floor ({@code floorY}, a bowl deeper than the old one by {@link #deepen}), set lava (the
     * old lake's lid) or the crater's own rock ({@code craterRock}: the blast throws out part of the crater's inside,
     * not only its lake).
     */
    public static boolean digsWaking(int y, int floorY, boolean lidRock, boolean craterRock) {
        return y >= floorY && (lidRock || craterRock);
    }

    /**
     * A step through {@code 0 .. n-1} that visits every index once when taken {@code n} times from 0 modulo {@code n}
     * (round 389): a fall lays its columns in this scattered order, so the coat grows all over the cone at once as
     * ash does, not as a line sweeping across it row by row. A step coprime with {@code n}, near 0.618 of it.
     */
    public static int scatterStep(int n) {
        if (n <= 2) return 1;
        int k = Math.max(1, (int) Math.round(n * 0.6180339887));
        while (gcd(k, n) != 1) k++;
        return k % n == 0 ? 1 : k;
    }

    /** The {@code i}-th index of the scattered order through {@code 0 .. n-1} with step {@code step}. */
    public static int scatter(long i, int n, int step) {
        return (int) Math.floorMod(i * step, (long) n);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        return a;
    }

    /** How far under a column its neighbours lie for it to stand alone, eighths. */
    static final int ALONE = 8;

    /**
     * Whether a column whose top is at {@code own} eighths stands alone: three or more of its four neighbours lie a
     * block or more under it. Loose tephra falling on such a column rolls off (round 428).
     */
    public static boolean standsAlone(int own, int a, int b, int c, int d) {
        int low = own - ALONE;
        return (a <= low ? 1 : 0) + (b <= low ? 1 : 0) + (c <= low ? 1 : 0) + (d <= low ? 1 : 0) >= 3;
    }
}
