// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * The inside of a sleeping stratovolcano's crater (CRATER_DOMES), as rock on its crusted lake and a roughening of its
 * walls. The lake crusted over was a level disc from wall to wall, and the funnel over it came down in even rings, a
 * step every few blocks all the way round: an amphitheatre, not a crater. A real floor is uneven: low rises of ash and
 * blocks here, flats there, the wall's own rock fallen to its foot in fans; and its walls are slopes of broken rock
 * that no two bearings share.
 *
 * <p>(A lava dome stood in the middle of most at first, a round mound of pale rock: the owner found it a ball of stone
 * set down in the crater, and it is gone.)</p>
 *
 * <p>Pure: how many blocks stand on the crust at a column and what they are, and how far a column of the wall is
 * raised or cut down, from the crater's place and size alone. The crust itself is not moved, since the core opens those
 * cells again when the volcano wakes.</p>
 */
final class CraterFloor {

    private CraterFloor() {}

    /** What stands at a column: the plain floor, a rise of the floor, or fallen rock. */
    static final byte FLOOR = 0, RISE = 1, TALUS = 2;

    /** The highest the floor's rises stand, and a talus fan at the wall; how far under the crater's rim both stay. */
    static final int RISE_TALLEST = 4, TALUS_TALLEST = 5, RIM_CLEAR = 2;
    /** A talus fan's width at its widest, as a share of the lake's radius. */
    static final double TALUS_WIDTH = 0.38;
    /** The share of the floor's noise left flat: the rises stand over it. Of the lake's disc about two fifths stay bare. */
    static final double FLAT = 0.05;
    /** The most a column of the wall is raised or cut down, blocks. */
    static final int ROUGH = 2;
    /**
     * How steeply the wall climbs from the floor, blocks up a block out: this over most of the way round, and up to
     * {@link #STEEPEST} on the few bearings where a crag is left standing.
     */
    static final double GENTLEST = 0.7, STEEPEST = 1.5;

    /**
     * One crater's floor.
     *
     * @param cx,cz   the crater's middle
     * @param poolR   the radius of its crusted lake
     * @param swell   how far across the floor's rises are, blocks
     * @param fans    how many talus fans stand round the wall
     * @param phase   where round the wall the first stands
     * @param tallest the most any column may rise
     * @param edgeR   how far its level floor reaches, the lake and the ring of shore round it: {@code poolR + 1} for a
     *                stratovolcano's round lake; a shield's lobed lake and a caldera's pool have their own (CRATER_LAKES)
     * @param lobe2,phase2,lobe5,phase5 how far that edge lobes out twice and five times round, as shares of it, and
     *                where; nothing for a round one
     */
    record Shape(int cx, int cz, int poolR, double swell, int fans, double phase, int tallest,
                 double edgeR, double lobe2, double phase2, double lobe5, double phase5) {

        /** The most blocks any column of it stands over the crust. */
        int highest() {
            return Math.min(tallest, Math.max(RISE_TALLEST, TALUS_TALLEST) + 1);
        }

        /** Whether its edge lobes round the circle, as a shield's lava lake does. */
        boolean lobed() {
            return lobe2 != 0.0 || lobe5 != 0.0;
        }

        /**
         * How far its level floor reaches on a bearing: the same all the way round for a round one, which is
         * {@code poolR + 1} to the block for a stratovolcano's, so its floor is what it always was.
         */
        double edge(double ang) {
            if (!lobed()) return edgeR;
            return edgeR * (1.0 + lobe2 * Math.sin(2 * ang + phase2) + lobe5 * Math.sin(5 * ang + phase5));
        }

        /** The farthest its edge reaches on any bearing. */
        double reach() {
            return edgeR * (1.0 + Math.abs(lobe2) + Math.abs(lobe5));
        }

        /** How far its edge reaches on the bearing of a column. */
        double edgeAt(int dx, int dz) {
            return lobed() ? edge(Math.atan2(dz, dx)) : edgeR;
        }
    }

    /** A crater's floor from its place, its lake's radius and how deep its funnel is. */
    static Shape of(int cx, int cz, int poolR, int depth) {
        long h = mix(cx * 341873128712L ^ cz * 132897987541L ^ 0x62C0A7E5L);
        // Rises several to a floor, whatever its size: one swell as wide as the lake left some floors all flat and
        // raised others whole. Never so small that they read as speckle.
        double swell = Math.max(5.0, Math.min(11.0, poolR * (0.26 + 0.1 * unit(h))));
        return new Shape(cx, cz, poolR, swell, 2 + (int) Math.floorMod(h >>> 9, 3), unit(h >>> 48) * Math.PI * 2,
                Math.max(1, depth - RIM_CLEAR), poolR + 1.0, 0.0, 0.0, 0.0, 0.0);
    }

    /**
     * A sleeping shield's drained lake (CRATER_LAKES): its floor the lobed outline its lava lake had, {@code radius}
     * lobed out by {@code lobe2} twice round and {@code lobe5} five times round, and {@code depth} blocks from that floor
     * up to the summit round it. The ring of rim the lake had is the floor's shore now.
     */
    static Shape lobed(int cx, int cz, int radius, double lobe2, double phase2, double lobe5, double phase5, int depth) {
        Shape round = of(cx, cz, Math.max(2, radius - 1), depth);
        return new Shape(cx, cz, round.poolR(), round.swell(), round.fans(), round.phase(), round.tallest(),
                Math.max(2.0, radius), lobe2, phase2, lobe5, phase5);
    }

    /**
     * A sleeping caldera's sunken pool (CRATER_LAKES): a round crust of {@code radius}, not a whole number of blocks,
     * with a ring of shore round it, {@code depth} blocks under the caldera's floor.
     */
    static Shape ring(int cx, int cz, double radius, int depth) {
        Shape round = of(cx, cz, Math.max(2, (int) Math.floor(radius)), depth);
        return new Shape(cx, cz, round.poolR(), round.swell(), round.fans(), round.phase(), round.tallest(),
                Math.max(2.0, radius) + 1.0, 0.0, 0.0, 0.0, 0.0);
    }

    /** The least and most a sleeping shield's or caldera's lake has sunk under where it stood (CRATER_LAKES), blocks. */
    static final int PIT_SHALLOWEST = 3, PIT_DEEPEST = 6;

    /**
     * How far a sleeping shield's or caldera's lake has drained down under where it stood, by the place: a pit crater,
     * as on Kilauea and the summit pits of the other Hawaiian shields, where the lava withdrew and the floor sank after
     * it.
     */
    static int pitDepth(int cx, int cz) {
        long h = mix(cx * 0x2545F4914F6CDD1DL ^ cz * 0x9E3779B97F4A7C15L ^ 0x51DE11L);
        return PIT_SHALLOWEST + (int) Math.floorMod(h >>> 17, PIT_DEEPEST - PIT_SHALLOWEST + 1);
    }

    /** How many blocks stand on the crust at a column, {@code dx}, {@code dz} from the crater's middle. */
    static int rise(Shape s, int dx, int dz) {
        return Math.max(floorRise(s, dx, dz), talusRise(s, dx, dz));
    }

    /** What the column's rock is; the plain floor where nothing stands on it. */
    static byte kind(Shape s, int dx, int dz) {
        int floor = floorRise(s, dx, dz), talus = talusRise(s, dx, dz);
        if (talus > 0 && talus >= floor) return TALUS;
        return floor > 0 ? RISE : FLOOR;
    }

    /**
     * The floor's own relief: broad low rises with flats between them, a second, finer unevenness on the rises, and
     * here and there a block or two fallen out on the flat.
     */
    private static int floorRise(Shape s, int dx, int dz) {
        if (!inLake(s, dx, dz)) return 0;
        int x = s.cx + dx, z = s.cz + dz;
        double broad = ValueNoise.noise(x, z, s.swell) - FLAT;
        if (broad <= 0) {
            // The flat: bare crust but for a lone block now and then.
            return ValueNoise.noise(x + 7717, z - 3331, 1.6) > 0.82 ? 1 : 0;
        }
        double h = broad * (RISE_TALLEST + 3.0) + 0.7 * ValueNoise.noise(x - 919, z + 4421, 3.0);
        return (int) Math.max(0, Math.min(Math.min(s.tallest, RISE_TALLEST), Math.round(h)));
    }

    /** How strongly a talus fan stands on a bearing, 0 between the fans to 1 in the middle of one. */
    private static double fan(Shape s, double ang) {
        return Math.max(0.0, Math.sin(s.fans * ang + s.phase));
    }

    private static int talusRise(Shape s, int dx, int dz) {
        if (!inLake(s, dx, dz)) return 0;
        int at = s.cx + dx, az = s.cz + dz;
        double d = Math.hypot(dx, dz), ang = Math.atan2(dz, dx);
        // Fans: tall and wide at some bearings, next to nothing between them.
        double fan = fan(s, ang);
        double width = 1.2 + s.poolR * TALUS_WIDTH * fan, tall = 1.0 + (TALUS_TALLEST - 1) * fan;
        double in = (s.edge(ang) - d) / width;
        double h = in >= 1 ? 0 : tall * Math.pow(1.0 - Math.max(0.0, in), 1.4) + 0.4 * ValueNoise.noise(at, az, 3.0);
        return (int) Math.max(0, Math.min(Math.min(s.tallest, TALUS_TALLEST), Math.round(h)));
    }

    /** The crusted lake and the ring of shore round it: the level ground the funnel's walls stand on. */
    static boolean inLake(Shape s, int dx, int dz) {
        double e = s.edgeAt(dx, dz);
        return dx * dx + dz * dz <= e * e;
    }

    /**
     * How far a column of the crater's wall is raised (over 0) or cut down (under it), blocks: the even rings of the
     * funnel broken into an uneven slope. Nothing on the lake and its shore, coming in over the first blocks of the
     * wall, and fading out past the rim at {@code rimR} so the mountain's flank outside is left as it is.
     */
    static int rough(Shape s, int dx, int dz, double rimR) {
        double d = Math.hypot(dx, dz), from = s.edgeAt(dx, dz) + 1.0;
        if (d <= from || d >= rimR + 3.0) return 0;
        double in = Math.min(1.0, (d - from) / 2.5), out = Math.min(1.0, (rimR + 3.0 - d) / 3.0);
        int x = s.cx + dx, z = s.cz + dz;
        double n = 1.5 * ValueNoise.noise(x + 311, z - 173, 6.0) + 0.9 * ValueNoise.noise(x - 431, z + 977, 2.5);
        return (int) Math.max(-ROUGH, Math.min(ROUGH, Math.round(n * in * out)));
    }

    /**
     * The most a column of the wall may stand over the crust, blocks; {@link Integer#MAX_VALUE} well inside the lake,
     * where the wall never is (the funnel's own outline wanders in and out of the lake's circle by a sixth of its
     * radius, so near the shore a column may be either). The funnel came down to the lake as a pit: its lowest steps are all as wide as the lake, so the
     * last third of the descent and more was one sheer face all the way round. The wall is cut back to a slope that
     * climbs from the talus at its foot, gentle over most bearings and steep on a few, so a crag still stands here
     * and there; where the wall is lower than that already it is left.
     */
    static int cap(Shape s, int dx, int dz) {
        double e = s.edgeAt(dx, dz), d = Math.hypot(dx, dz), out = Math.max(0.0, d - e);
        if (d < 0.75 * e) return Integer.MAX_VALUE;
        double ang = Math.atan2(dz, dx);
        // By the bearing, read round a ring so that it has no seam: mostly gentle, a crag where the noise peaks.
        double n = 0.5 + 0.5 * ValueNoise.noise(s.cx + (int) Math.round(Math.cos(ang) * 37), s.cz + (int) Math.round(Math.sin(ang) * 37), 11.0);
        double slope = GENTLEST + (STEEPEST - GENTLEST) * n * n * n;
        // From the top of the talus at its foot, so a fan runs on up into the wall behind it.
        double foot = 2.0 + Math.min(s.tallest, TALUS_TALLEST - 1) * fan(s, ang);
        double h = foot + slope * out + ValueNoise.noise(s.cx + dx - 2221, s.cz + dz + 1543, 4.0);
        return (int) Math.max(1, Math.round(h));
    }

    /**
     * How high fallen rock lies at the wall's foot outside the lake's circle, blocks over the floor: where the funnel's
     * lowest step lobes out past the shore its floor ran level right up to the wall, a bare strip between the talus on
     * the lake and the wall behind it. Two blocks under the slope the wall is cut to, so the one runs up into the other.
     *
     * <p>Only at the foot of the crater's own wall ({@link #atFoot}) and never over the rim. The slope goes on climbing
     * for as far out as it is asked about, and a shield's lobed floor is asked about in a square as wide as its longest
     * lobe: on the flank outside, where the ground happened to lie level with the floor, the rock was stacked thirty to
     * eighty blocks high, a wall round the summit.</p>
     */
    static int apron(Shape s, int dx, int dz) {
        if (inLake(s, dx, dz) || !atFoot(s, dx, dz)) return 0;
        int cap = cap(s, dx, dz);
        return cap == Integer.MAX_VALUE ? 0 : Math.max(0, Math.min(cap - 2, s.tallest + RIM_CLEAR));
    }

    /** How far past the floor's edge the foot of the crater's own wall is looked for, blocks. */
    static final double FOOT_REACH = 4.0;

    /** Whether a column off the floor is near enough its edge to lie at the foot of the crater's own wall. */
    static boolean atFoot(Shape s, int dx, int dz) {
        return Math.hypot(dx, dz) <= s.edgeAt(dx, dz) + FOOT_REACH;
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double unit(long bits) {
        return (bits & 0xFFF) / 4096.0;
    }
}
