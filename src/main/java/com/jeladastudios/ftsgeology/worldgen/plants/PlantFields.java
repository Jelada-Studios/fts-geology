// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.plants;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor;

/**
 * Where the open country's plants stand (WILD_PLANTS), worked out from the seed and the place alone, over one chunk.
 *
 * <p>A plain is laid out at four sizes, as real grassland is. Over hundreds of blocks its character changes, one running
 * into the next: a meadow of flowers, a steppe of tall grass, a shrubland, plain grass ({@link #lead}). In that lie drifts
 * of tall grass and fields of flowers fifty to a hundred blocks across, frayed at their edges; in a flower field one kind of
 * flower leads and a second is strewn through it, by a cell of its own ({@link #kind}); and every column throws its own dice.
 * What lies between keeps the biome's own short grass, but for a few grazed clearings, the furthest ground from any drift.
 * Low bushes stand in loose thickets, most of them in the shrubland, and singly along the drifts' edges.</p>
 *
 * <p>Along a river the same is done on a smaller scale in the strip beside the water: clumps ten to twenty blocks long
 * with gaps between them, thickest on the low ground at the water and thinning out up the bank and away from it.</p>
 *
 * <p>Nothing here knows a block, so the chunks can be made in any order and by any thread.</p>
 */
public final class PlantFields {

    /** The open country a column lies in, by its biome and climate. */
    public enum Country {
        /** Mild and green. */
        GREEN(1.0, 1.0, 1.0),
        /** Cool summers: ferns among the grass, fewer flowers. */
        COOL(0.8, 0.6, 0.7),
        /** Savanna and steppe: the grass stands in the hollows, hardly a flower, thorn bushes. */
        DRY(0.75, 0.12, 1.1);

        final double tall, flowers, bushes;

        Country(double tall, double flowers, double bushes) {
            this.tall = tall;
            this.flowers = flowers;
            this.bushes = bushes;
        }
    }

    /** What a stretch of plain some hundreds of blocks across is, by the share of its ground each growth takes. */
    enum Land {
        MEADOW(0.17, 0.3, 0.08, 0.17),
        STEPPE(0.6, 0.04, 0.09, 0.1),
        SHRUBS(0.22, 0.04, 0.46, 0.17),
        GRASS(0.2, 0.07, 0.1, 0.24);

        final double tall, flowers, bushes, clear;

        Land(double tall, double flowers, double bushes, double clear) {
            this.tall = tall;
            this.flowers = flowers;
            this.bushes = bushes;
            this.clear = clear;
        }
    }

    /** How likely a bush stands by itself at a place chosen for one, out on the open plain. */
    private static final double LONE = 0.016;

    /** How wide a drift's edge is, over which its grass thickens. */
    private static final double DRIFT_EDGE = 0.13;

    /** The size the plain's character changes over, blocks. */
    static final int LAND_SIZE = 340;

    /** What a column grows; on bare ground the biome's own short grass goes. */
    public enum Plant {NONE, BARE, GRASS, TALL_GRASS, FERN, LARGE_FERN, FLOWER, OTHER_FLOWER, TALL_FLOWER}

    private static final long TALL_AT = 0x54414C4CL, FLOWER_AT = 0x424C4F4DL, BUSH_AT = 0x42555348L, BANK_AT = 0x42414E4BL,
            LAND_AT = 0x4C414E44L, KIND_AT = 0x4B494E44L, BED_AT = 0x57454544L, BAR_AT = 0x4F534945L,
            PAD_AT = 0x50414453L;

    /** How far from the water's edge a bank's own growth reaches, and how high over the water, in blocks. */
    static final double BANK_WIDE = 12.0;
    static final int BANK_HIGH = 3;
    /** The size of the cells one kind of flower leads in, blocks. */
    static final int KIND_CELL = 88;

    private final long seed;
    private final double share;
    private final ForestFloor.Lattice[] lands = new ForestFloor.Lattice[Land.values().length];
    /** How far the column last asked about by {@link #lead} is each of the lands, adding up to 1. */
    private final double[] lead = new double[lands.length];
    private final ForestFloor.Patch tall, flowers, bushes, bank;

    public PlantFields(long seed, int x0, int z0, double share) {
        this.seed = seed;
        this.share = share;
        for (int i = 0; i < lands.length; i++) lands[i] = new ForestFloor.Lattice(x0, z0, LAND_SIZE, seed ^ LAND_AT + i);
        tall = new ForestFloor.Patch(seed, x0, z0, TALL_AT, 52);
        flowers = new ForestFloor.Patch(seed, x0, z0, FLOWER_AT, 64);
        bushes = new ForestFloor.Patch(seed, x0, z0, BUSH_AT, 44);
        bank = new ForestFloor.Patch(seed, x0, z0, BANK_AT, 15);
    }

    /** 0 at {@code from} and under, 1 at {@code to} and over, eased between. */
    static double ease(double v, double from, double to) {
        double t = Math.max(0, Math.min(1, (v - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    /** How far inside a patch a value lies: 0 at its line and outside it, 1 a little way in. */
    static double inside(double value, double share) {
        return inside(value, share, 0.07);
    }

    /** {@link #inside(double, double)} with an edge as wide as {@code edge} of the field's value. */
    private static double inside(double value, double share, double edge) {
        return share <= 0 ? 0 : Math.max(0, Math.min(1, (value - ForestFloor.line(Math.min(0.85, share))) / edge));
    }

    /**
     * How much of each land a column is: every land has a field of its own, and the highest leads by far, but near the line
     * between two both have their say, so one runs into the next over some tens of blocks.
     */
    double[] lead(int dx, int dz) {
        double all = 0;
        for (int i = 0; i < lands.length; i++) {
            double v = lands[i].at(dx, dz) + 0.05;
            v *= v;
            v *= v;
            all += lead[i] = v * v;
        }
        for (int i = 0; i < lands.length; i++) lead[i] /= all;
        return lead;
    }

    /** The share of the ground under drifts of tall grass; where a country has few flowers, the grass has their ground too. */
    private static double tallShare(double[] lead, Country c) {
        double s = 0;
        for (Land l : LANDS) s += lead[l.ordinal()] * (l.tall + 0.7 * l.flowers * (1 - c.flowers));
        return s * c.tall;
    }

    private static final Land[] LANDS = Land.values();

    /**
     * What a column of open turf grows. {@code lush} is how damp the climate is, 0 to 1; {@code bankNear} how much of a
     * river's bank the column is ({@link #bankNear}), 0 off it; {@code open} 1 in open country, 0 in a wood or beside a
     * village, where only the bank's own growth comes, thinned by it too; {@code h} the column's own hash.
     */
    public Plant at(int dx, int dz, Country c, double lush, double bankNear, double open, boolean plain, long h) {
        if (open <= 0) return Plant.NONE;
        double r = SeedHash.rand01(SeedHash.mix(h + 1)), r2 = SeedHash.rand01(SeedHash.mix(h + 2));
        double much = share * open;
        if (bankNear > 0) {
            double k = inside(bank.at(dx, dz), (0.12 + 0.36 * bankNear) * Math.min(1.5, much) * (0.7 + 0.3 * lush));
            if (k > 0) {
                double high = (0.1 + 0.2 * k) * (0.5 + 0.5 * bankNear) * (c == Country.DRY ? 0.6 : 1);
                if (r < high) return c == Country.COOL && r2 < 0.45 * lush ? Plant.LARGE_FERN : Plant.TALL_GRASS;
                if (r < high + 0.24 + 0.2 * k) return c != Country.DRY && r2 < 0.12 + 0.25 * lush * (c == Country.COOL ? 1 : 0.4) ? Plant.FERN : Plant.GRASS;
                if (c != Country.DRY && r > 0.985) return Plant.OTHER_FLOWER;
                return Plant.NONE;
            }
        }
        if (!plain) return Plant.NONE;
        double[] lead = lead(dx, dz);
        double bloom = 0, clear = 0;
        for (Land l : LANDS) {
            bloom += lead[l.ordinal()] * l.flowers;
            clear += lead[l.ordinal()] * l.clear;
        }
        double f = inside(flowers.at(dx, dz), bloom * c.flowers * much);
        if (f > 0) {
            double full = 0.1 + 0.18 * f;
            if (r < full) return r2 < 0.8 ? Plant.FLOWER : Plant.OTHER_FLOWER;
            if (r < full + 0.012 * f) return c == Country.GREEN ? Plant.TALL_FLOWER : Plant.FLOWER;
            if (r < full + 0.012 * f + 0.2) return Plant.GRASS;
            return Plant.NONE;
        }
        double v = tall.at(dx, dz), t = inside(v, tallShare(lead, c) * (0.7 + 0.3 * lush) * much, DRIFT_EDGE);
        // The biome's own grass stays between the drifts, but for the clearings, which lie furthest from any.
        if (t <= 0) return r < 0.9 * inside(1 - v, clear * Math.min(1, much)) ? Plant.BARE : Plant.NONE;
        double high = 0.03 + 0.45 * t;
        if (r < high) return c == Country.COOL && r2 < 0.3 * lush ? Plant.LARGE_FERN : Plant.TALL_GRASS;
        if (r < high + 0.08 + 0.26 * t) return c == Country.COOL && r2 < 0.35 * lush ? Plant.FERN : Plant.GRASS;
        return Plant.NONE;
    }

    /**
     * How likely a bush stands at a place its cell has chosen for one: in thickets on the plain, a few along the edges of the
     * tall grass, and more of them by a river.
     */
    public double bush(int dx, int dz, Country c, double lush, double bankNear, double open, boolean plain) {
        double much = share * open, on = 0;
        if (plain && much > 0) {
            double[] lead = lead(dx, dz);
            double s = 0;
            for (Land l : LANDS) s += lead[l.ordinal()] * l.bushes;
            // One here and there on any plain, for the eye to measure it by.
            on = Math.max(LONE * Math.min(1.5, much), 0.42 * inside(bushes.at(dx, dz), s * c.bushes * much));
            double t = inside(tall.at(dx, dz), tallShare(lead, c) * (0.7 + 0.3 * lush) * much, DRIFT_EDGE);
            if (t > 0 && t < 0.6) on = Math.max(on, 0.1 * Math.min(1.5, much));
        }
        return bankNear <= 0 ? on : Math.max(on, 0.34 * inside(bank.at(dx, dz), 0.3 * bankNear * Math.min(1.5, much)));
    }

    /** Whether reeds stand at a place level with a quiet river's water: in the bank's own clumps. */
    public boolean reeds(int dx, int dz, double open, long h) {
        return SeedHash.rand01(SeedHash.mix(h + 6)) < 0.55 * inside(bank.at(dx, dz), 0.3 * Math.min(1.5, share * open));
    }

    /**
     * How much of a river's bank a column is, 0 to 1: {@code out} blocks from the water's edge and {@code over} blocks over
     * the water's top block. The low ground at the water is all bank, a step up already less, a cut bank none. {@code side}
     * is the bend's: over nothing on its inner side, where the river lays down soil, under it on the outer, which it eats away.
     */
    public static double bankNear(double out, int over, double side) {
        if (out < 0 || out > BANK_WIDE || over < 0 || over > BANK_HIGH) return 0;
        double low = over <= 1 ? 1 : over == 2 ? 0.7 : 0.35;
        return low * (1 - ease(out, BANK_WIDE * 0.35, BANK_WIDE)) * Math.max(0.45, Math.min(1, 0.85 + 0.6 * side));
    }

    /** Which of {@code kinds} leads round here: the cell of the nearest of a scatter of points, one to a square. */
    public static int kind(long seed, int x, int z, int kinds, boolean second) {
        int cx = Math.floorDiv(x, KIND_CELL), cz = Math.floorDiv(z, KIND_CELL);
        double best = Double.MAX_VALUE;
        long at = 0;
        for (int i = cx - 1; i <= cx + 1; i++) {
            for (int j = cz - 1; j <= cz + 1; j++) {
                long h = SeedHash.hash(seed, i, j, KIND_AT);
                double px = (i + SeedHash.rand01(SeedHash.mix(h + 1))) * KIND_CELL - x, pz = (j + SeedHash.rand01(SeedHash.mix(h + 2))) * KIND_CELL - z;
                double d = px * px + pz * pz;
                if (d < best) {
                    best = d;
                    at = h;
                }
            }
        }
        int lead = (int) (SeedHash.rand01(SeedHash.mix(at + 3)) * kinds);
        if (!second) return lead;
        int other = (int) (SeedHash.rand01(SeedHash.mix(at + 4)) * (kinds - 1));
        return other >= lead ? other + 1 : other;
    }

    // ---------------------------------------------------------------- under the water

    /** The patches the water's plants stand in on a river's or a lake's bed, over one chunk. */
    public static ForestFloor.Patch beds(long seed, int x0, int z0) {
        return new ForestFloor.Patch(seed, x0, z0, BED_AT, 13);
    }

    /** The patches willows and turf have taken a gravel bar in, over one chunk. */
    public static ForestFloor.Patch bars(long seed, int x0, int z0) {
        return new ForestFloor.Patch(seed, x0, z0, BAR_AT, 11);
    }

    /** The patches water lilies lie in on a lake, over one chunk. */
    public static ForestFloor.Patch pads(long seed, int x0, int z0) {
        return new ForestFloor.Patch(seed, x0, z0, PAD_AT, 9);
    }

    /**
     * How much of a bed is under weed, 0 to 1: nothing where the water comes down {@code drop} blocks or more over a dozen,
     * less in a quicker river and on gravel, most in two to five blocks of still water, and thinning out where the light
     * goes. In water a block deep only where the river does not come down at all, and less than further in.
     */
    public static double bedShare(int depth, int drop, double quick, boolean gravel, boolean still) {
        if (depth < 1 || drop >= 2 || quick > 0.45) return 0;
        if (depth == 1) return drop > 0 ? 0 : 0.36 * (still ? 1 : 1 - 1.4 * quick) * (gravel ? 0.85 : 1);
        double light = depth <= 5 ? 1 : Math.max(0, 1 - (depth - 5) / 12.0);
        double calm = still ? 1 : (drop == 1 ? 0.35 : 1) * (1 - 1.4 * quick);
        return 0.4 * light * calm * (gravel ? 0.75 : 1);
    }

    /** How much of a quick gravel river's bed is under weed: only the slack water a bar shelters, and little of that. */
    public static double slackShare(int depth, int drop) {
        return depth < 1 || depth > 3 || drop > 0 ? 0 : 0.24;
    }

    /** The depths the tall weed of a deep lake stands in, blocks; past the deeper it is dark. */
    static final int TALL_WEED = 5, LAKE_DARK = 15;

    /** How likely a plant on a still lake's bed is a tall one, some blocks high, of those a patch grows at this depth. */
    public static double tallWeed(int depth) {
        return depth < TALL_WEED || depth > LAKE_DARK ? 0 : 0.35 * ease(depth, TALL_WEED - 1, TALL_WEED + 3);
    }

    /** How many blocks high a tall weed or a kelp grows: two at least, and two blocks of water left over it. */
    public static int weedHigh(int depth, double roll) {
        return Math.max(1, Math.min(depth - 2, 2 + (int) (roll * Math.min(6, depth * 0.6))));
    }

    /**
     * How much of a frozen sea's floor is under weed, 0 to 1. Little light comes through the ice: a thin growth close to
     * the coast, on a floor three to a dozen blocks down, and none where the ice reaches the ground or in the deep.
     */
    public static double iceShare(int depth) {
        return depth < 3 || depth > 16 ? 0 : 0.21 * (1 - ease(depth, 8, 17));
    }

    /**
     * How far in a green patch of a gravel bar a column lies, 0 to 1; 0 is bare gravel. {@code over} is how many blocks the
     * bar's top stands over the water's: at the water a flood takes everything off it, the higher ground keeps more.
     */
    public static double barGreen(double patch, int over, double share) {
        return over < 0 ? 0 : inside(patch, (over == 0 ? 0.16 : 0.4) * Math.min(1.6, share));
    }

    /** How far in a patch of water lilies a column lies, 0 to 1: on water one to three blocks deep. */
    public static double pad(double patch, int depth, double share) {
        return depth < 1 || depth > 3 ? 0 : inside(patch, (depth == 3 ? 0.1 : 0.2) * Math.min(1.6, share));
    }

    /** The depth of water, in blocks, the sea's plants begin to thin out under for want of light, and the one hardly any stand at. */
    static final int DIM = 28, DARK = 46;

    /**
     * The share of the biome's own plants the sea's floor keeps at a depth: all of them in the light, a rare tuft of
     * seagrass in the dark ({@code weed}), and no kelp and no coral there.
     */
    public static double seaKeeps(int depth, boolean weed) {
        return Math.max(weed ? 0.03 : 0, 1 - ease(depth, DIM, DARK));
    }

    /**
     * How thick weed stands {@code k} of the way into a patch, 0 to 1: loose at its edge and never a closed mat, and on
     * gravel thinner rather than cut off, so a patch does not end in a line where the sand does.
     */
    public static double bedThick(double k, boolean gravel) {
        return (0.14 + 0.36 * k) * (gravel ? 0.65 : 1);
    }

    /** Whether the weed at a column stands two blocks tall: only with a block of the river's own water left over it. */
    public static boolean bedTall(int depth, double roll) {
        return depth >= 3 && roll < Math.min(0.6, 0.18 * (depth - 2));
    }
}
