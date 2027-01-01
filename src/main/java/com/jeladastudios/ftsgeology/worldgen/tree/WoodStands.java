// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.util.SeedHash;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Where the woods that turn in autumn lie (BIG_TREES): the larch forest and the autumn forest, each a biome of its own.
 *
 * <p>In nature neither is strewn over the country in small round groves. Larch covers one mountain side whole, from the
 * tree line down to the foot, and is missing from the next ten; a wood of aspen and maple fills a stretch of hills and
 * then there is none for miles. So a wood here is a rare thing and a wide one: the world is laid out in squares of
 * {@link Kind#cell} blocks, a square may hold one wood, and the wood goes to the place in it that suits it best -- for
 * the larch a sunny mountain side in cold, not too damp country, for the autumn wood the temperate hills -- or nowhere,
 * where no place in the square suits it. From there it spreads along the slope, with an uneven rim, as far as the land
 * goes on suiting it.</p>
 *
 * <p>What comes out is one number for a column, {@link #at}: 1 in the wood, falling to nought over its rim. The biome is
 * laid where it is over {@link #WOOD}, and the trees thin out with it into the forest round the wood, so the wood's edge
 * is a mixed one. The biome source and the trees ask the same number, so they cannot part.</p>
 *
 * <p>Everything is worked out from the seed and what {@link Country} says of a place, which must be functions of the
 * place alone: never a block, never a chunk. Any thread may ask, in any order.</p>
 */
public final class WoodStands {

    /** The two woods. */
    public enum Kind {
        /** Larch over a mountain side. */
        LARCH("larch_forest", 1536, 1, 280, 480, 1.4, 0.9),
        /** Aspen and maple in the hills. */
        AUTUMN("autumn_forest", 1792, 0.5, 210, 390, 1.2, 1.0);

        /** The key a world preset names the biome by, and the biome's own name. */
        public final String key;
        /** Blocks a side of the square one wood at most stands in. */
        final int cell;
        /** The chance that a square with a fit place holds a wood, at the usual share. */
        final double chance;
        /** The least and the most of a wood's half width, in blocks, and how much longer it is along the slope and up it. */
        final double from, to, along, up;

        Kind(String key, int cell, double chance, double from, double to, double along, double up) {
            this.key = key;
            this.cell = cell;
            this.chance = chance;
            this.from = from;
            this.to = to;
            this.along = along;
            this.up = up;
        }
    }

    /** What a place is to a wood, from the seed and the place alone. */
    public interface Country {
        /** How good a middle of a wood a place makes, 0 (none) to 1: its climate, its height, its slope. */
        double middle(Kind kind, int x, int z);

        /** How well the land of a place lets a wood spread over it, 0 to 1. */
        double spreads(Kind kind, int x, int z);

        /** Which way the ground climbs at a place, as an angle on (x, z). */
        double uphill(int x, int z);

        /** Whether the answers may be kept; false while a thread's own ground is not yet the world's. */
        default boolean sure() {
            return true;
        }
    }

    /** One wood: its middle, its half width, the way up its slope, and the turn of its rim. */
    record Stand(int x, int z, double radius, double cos, double sin, double lobe) {}

    private static final Stand NONE = new Stand(0, 0, 0, 1, 0, 0);
    /** Over this {@link #at} is the wood's own biome. */
    public static final double WOOD = 0.5;
    /** A rim's last trees stand at this many half widths from the middle, by its longer side: never farther out. */
    private static final double RIM = 1.28, LOBES = 1.36;
    /** How many places of a square are looked at for its wood, and how good the best must be. */
    private static final int PLACES = 64;
    private static final double GOOD = 0.5;
    /** The part of a square its wood's middle keeps to, so two woods seldom meet. */
    private static final double INNER = 0.76;
    private static final long WHERE = 0x574F4F44L, EDGE = 0x52494DL;

    private final long seed;
    private final double share;
    private final ConcurrentHashMap<Long, Stand>[] known;

    /**
     * @param share what the chance of a wood is multiplied by: 1 as designed, 0 for none anywhere
     */
    @SuppressWarnings("unchecked")
    public WoodStands(long seed, double share) {
        this.seed = seed;
        this.share = share;
        known = new ConcurrentHashMap[] {new ConcurrentHashMap<>(), new ConcurrentHashMap<>()};
    }

    /** The seed and the share this was made for: another world, or another setting, makes another. */
    public boolean of(long seed, double share) {
        return this.seed == seed && this.share == share;
    }

    /** The farthest a wood reaches from its middle, in blocks. */
    private static double most(Kind k, double radius) {
        return radius * Math.max(k.along, k.up) * RIM * LOBES;
    }

    /** Whether any wood of a kind reaches into a box, both ends within it: cheap, for a chunk to ask first. */
    public boolean near(Country c, Kind k, int x0, int z0, int x1, int z1) {
        if (share <= 0) return false;
        int far = (int) most(k, k.to) + 1;
        for (int cz = Math.floorDiv(z0 - far, k.cell); cz <= Math.floorDiv(z1 + far, k.cell); cz++) {
            for (int cx = Math.floorDiv(x0 - far, k.cell); cx <= Math.floorDiv(x1 + far, k.cell); cx++) {
                Stand s = stand(c, k, cx, cz);
                if (s == NONE) continue;
                double r = most(k, s.radius);
                if (s.x + r >= x0 && s.x - r <= x1 && s.z + r >= z0 && s.z - r <= z1) return true;
            }
        }
        return false;
    }

    /** How fully a column is in a wood of a kind, 0 to 1. */
    public double at(Country c, Kind k, int x, int z) {
        if (share <= 0) return 0;
        int far = (int) most(k, k.to) + 1;
        double best = 0;
        for (int cz = Math.floorDiv(z - far, k.cell); cz <= Math.floorDiv(z + far, k.cell); cz++) {
            for (int cx = Math.floorDiv(x - far, k.cell); cx <= Math.floorDiv(x + far, k.cell); cx++) {
                Stand s = stand(c, k, cx, cz);
                if (s != NONE) best = Math.max(best, inside(k, s, x, z));
            }
        }
        // The land last: it is the dear question.
        if (best <= 0) return 0;
        // Well inside, half fit land is enough: a shaded bank or a warm hollow opened a green hole in the middle of a wood.
        return best * Math.min(1, c.spreads(k, x, z) * (1 + 1.5 * best));
    }

    /** How far inside one wood's rim a column lies, 1 well in to 0 past it, whatever the land. */
    private double inside(Kind k, Stand s, int x, int z) {
        double dx = x - s.x, dz = z - s.z, r = most(k, s.radius);
        if (dx * dx + dz * dz > r * r) return 0;
        double up = (dx * s.cos + dz * s.sin) / (s.radius * k.up), along = (-dx * s.sin + dz * s.cos) / (s.radius * k.along);
        double d = Math.hypot(up, along), a = StrictMath.atan2(along, up);
        // The rim: a few broad lobes, bays a crown or ten wide in them, and a frayed line.
        double edge = 1 + 0.13 * StrictMath.sin(2 * a + s.lobe) + 0.07 * StrictMath.sin(5 * a + s.lobe * 3)
                + 0.34 * (LeafHues.noise(x, z, 110, seed ^ EDGE) - 0.5) + 0.2 * (LeafHues.noise(x, z, 34, seed ^ EDGE + 1) - 0.5);
        double t = Math.max(0, Math.min(1, (RIM - d / Math.min(LOBES, edge)) / 0.5));
        return t * t * (3 - 2 * t);
    }

    /** The wood of a square, or {@link #NONE}. */
    private Stand stand(Country c, Kind k, int cx, int cz) {
        long key = (long) cx << 32 | cz & 0xFFFFFFFFL;
        Stand s = known[k.ordinal()].get(key);
        if (s != null) return s;
        s = look(c, k, cx, cz);
        if (c.sure()) known[k.ordinal()].put(key, s);
        return s;
    }

    private Stand look(Country c, Kind k, int cx, int cz) {
        long g = SeedHash.hash(seed, cx, cz, WHERE + k.ordinal());
        if (SeedHash.rand01(SeedHash.mix(g + 1)) >= k.chance * share) return NONE;
        double best = GOOD;
        int bx = 0, bz = 0;
        boolean found = false;
        for (int i = 0; i < PLACES; i++) {
            long p = SeedHash.mix(g + 16 + i);
            int x = cx * k.cell + (int) (k.cell * (0.5 + INNER * (SeedHash.rand01(SeedHash.mix(p + 1)) - 0.5)));
            int z = cz * k.cell + (int) (k.cell * (0.5 + INNER * (SeedHash.rand01(SeedHash.mix(p + 2)) - 0.5)));
            double m = c.middle(k, x, z);
            if (m <= best) continue;
            best = m;
            bx = x;
            bz = z;
            found = true;
        }
        if (!found) return NONE;
        double up = c.uphill(bx, bz);
        return new Stand(bx, bz, k.from + (k.to - k.from) * SeedHash.rand01(SeedHash.mix(g + 2)), StrictMath.cos(up), StrictMath.sin(up),
                SeedHash.rand01(SeedHash.mix(g + 3)) * Math.PI * 2);
    }
}
