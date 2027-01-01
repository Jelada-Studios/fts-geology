// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

/**
 * Where a rift's floor and a volcanic arc end as biomes, by the finished ground (LOOSE_BORDERS).
 *
 * <p>Both are known by the fields the ground is made from: how near the rift's axis lies, how strong the arc is and how
 * mountainous it makes the country. Those are smooth over kilometres, and a level of one is a line drawn with a ruler: the
 * arc's forest ended in the savanna along three kilometres of it, over ridge and valley alike. The field says about where
 * the edge belongs, and within some two hundred blocks of that the land says where it lies: the arc's forest comes down
 * its spurs and draws back up its valleys, as a forest that lives by the height's cool and rain does, and a rift's country
 * is its low ground, up to the foot of the wall and into the mouths of the gorges. Where the land has no say, on even
 * ground, the edge is ragged at a couple of lengths.</p>
 */
public final class LandEdges {

    private LandEdges() {}

    /**
     * How much of its field each edge is spread over either way: about {@code 150} blocks of a rift's flank, twice that
     * of an arc's reach and of its mountains.
     */
    private static final double RIFT = 0.14, ARC = 0.07, MOUNTAINS = 0.25;
    /** What the land has to say against the field's own word, and the ragged noise. */
    private static final double LAND = 0.8, RAGGED = 0.7;
    /** How much higher or lower than the ground round it a column stands to have its full say, in blocks. */
    private static final double RISE = 11.0;

    /** The places round a column its ground is set against, a hundred and thirty blocks off. */
    private static final int[][] SIX = {{130, 0}, {65, 113}, {-65, 113}, {-130, 0}, {-65, -113}, {65, -113}};

    /** Whether a rift's country lies here, {@code over} how far its field is over the edge's level. */
    static boolean rift(long seed, int x, int z, double over) {
        double in = over / RIFT;
        if (Math.abs(in) >= LAND + RAGGED) return in > 0;
        in += ragged(seed, x, z, RAGGED);
        return Math.abs(in) >= LAND ? in > 0 : in > LAND * rise(x, z);
    }

    /** Whether a volcanic arc's country lies here, by how far its strength and its mountains are over their levels. */
    static boolean arc(long seed, int x, int z, double strong, double rough) {
        double in = Math.min(strong / ARC, rough / MOUNTAINS);
        if (Math.abs(in) >= LAND + RAGGED) return in > 0;
        in += ragged(seed, x, z, RAGGED);
        return Math.abs(in) >= LAND ? in > 0 : in > -LAND * rise(x, z);
    }

    /**
     * The damp from which a rift's floor is no savanna, where the climate's list of biomes has its woods begin, and the
     * warmth under which it is none, the list's cold band's; and how far either way of each the two come and go, some
     * sixty blocks of ordinary country.
     */
    private static final double RIFT_WET = -0.1, RIFT_WET_EDGE = 0.07, RIFT_COLD = -0.15, RIFT_COLD_EDGE = 0.05;

    /**
     * Whether a rift's floor has the rift valley's dry savanna, by the climate's warmth and damp (CLIMATE_RIFTS): only where
     * it is dry and not cold. Both climates are smooth over kilometres, so their line is as ragged as the other borders.
     */
    public static boolean dryRift(long seed, int x, int z, double warmth, double wetness) {
        double in = Math.min((RIFT_WET - wetness) / RIFT_WET_EDGE, (warmth - RIFT_COLD) / RIFT_COLD_EDGE);
        if (Math.abs(in) >= 1.0) return in > 0;
        return in + ragged(seed, x, z, 1.0) > 0;
    }

    /**
     * A border's own raggedness, up to {@code most} either way: some hundred and eighty blocks from bay to bay, then sixty,
     * and thirty, which leaves clumps of the one country standing in the other along the edge.
     */
    public static double ragged(long seed, int x, int z, double most) {
        return most * (0.58 * Simplex.noise(seed ^ 0x3B57L, x, z, 190.0) + 0.27 * Simplex.noise(seed ^ 0x3B59L, x, z, 62.0)
                + 0.15 * Simplex.noise(seed ^ 0x3B5BL, x, z, 30.0));
    }

    /**
     * How the ground stands against the ground round it, -1 in a valley to 1 on a spur. 0 on a map drawn from far off, and
     * for a passing question on the server's thread about ground not built yet, which is then not kept.
     */
    private static double rise(int x, int z) {
        if (ServerThreadGround.farMap()) return 0.0;
        boolean passing = ServerThreadGround.passing();
        if (passing && ServerThreadGround.atPoint(x, z)) {
            ServerThreadGround.guessed();
            return 0.0;
        }
        double sum = 0;
        for (int[] w : SIX) sum += height(x + w[0], z + w[1], passing);
        return ReliefGround.clamp((height(x, z, passing) - sum / SIX.length) / RISE, -1.0, 1.0);
    }

    private static double height(int x, int z, boolean passing) {
        return passing ? ServerThreadGround.landHeight(x, z) : ReliefGround.tileAt(x, z).heightAt(x, z);
    }
}
