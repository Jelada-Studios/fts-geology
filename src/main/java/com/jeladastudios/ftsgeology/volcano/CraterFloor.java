package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * The floor of a sleeping stratovolcano's crater, as rock standing on its crusted lake (CRATER_DOMES). The lake crusted
 * over was a level disc from wall to wall, which no crater floor is. A real one holds what has come into it since the
 * last eruption: a lava dome, the stiff last lava squeezed up over the vent as a steep craggy mound; talus, the wall's
 * own rock fallen to its foot in fans; and a floor of ash and blocks that lies in low heaps.
 *
 * <p>Pure: how many blocks stand on the crust at a column, and what they are, from the crater's place and size alone.
 * The crust itself is not moved, since the core opens those cells again when the volcano wakes.</p>
 */
final class CraterFloor {

    private CraterFloor() {}

    /** What stands at a column: the plain floor, fallen rock, or the dome. */
    static final byte FLOOR = 0, TALUS = 1, DOME = 2;

    /** Of every hundred craters, how many hold a dome; and the least lake radius that has room for one. */
    static final int DOME_SHARE = 60, DOME_ROOM = 3;
    /** A dome's radius as a share of the lake's, least and spread; its height as a share of its radius, least and spread. */
    static final double DOME_R = 0.5, DOME_R_SPREAD = 0.2, DOME_H = 0.45, DOME_H_SPREAD = 0.25;
    /** The tallest a dome stands, and how far under the crater's rim it has to stay. */
    static final int DOME_TALLEST = 9, RIM_CLEAR = 2;
    /** How steep a dome's side is: the power its height falls by from the middle out. Two would be a smooth hill. */
    static final double DOME_POWER = 2.6;
    /** The tallest a talus fan stands at the wall, its width at its widest as a share of the lake's radius. */
    static final int TALUS_TALLEST = 3;
    static final double TALUS_WIDTH = 0.38;

    /**
     * One crater's floor.
     *
     * @param cx,cz   the crater's middle
     * @param poolR   the radius of its crusted lake
     * @param dome    whether it holds a dome
     * @param ox,oz   the dome's middle, from the crater's
     * @param domeR   the dome's radius
     * @param domeH   its height at its middle
     * @param fans    how many talus fans stand round the wall
     * @param phase   where round the wall the first stands
     * @param tallest the most any column may rise
     */
    record Shape(int cx, int cz, int poolR, boolean dome, double ox, double oz, double domeR, int domeH, int fans,
                 double phase, int tallest) {

        /** The most blocks any column of it stands over the crust. */
        int highest() {
            return Math.max(dome ? Math.min(tallest, domeH + 1) : 0, Math.min(tallest, TALUS_TALLEST + 1));
        }
    }

    /** A crater's floor from its place, its lake's radius and how deep its funnel is. */
    static Shape of(int cx, int cz, int poolR, int depth) {
        long h = mix(cx * 341873128712L ^ cz * 132897987541L ^ 0x62C0A7E5L);
        double u1 = unit(h), u2 = unit(h >>> 12), u3 = unit(h >>> 24), u4 = unit(h >>> 36), u5 = unit(h >>> 48);
        int tallest = Math.max(1, depth - RIM_CLEAR);
        boolean dome = poolR >= DOME_ROOM && Math.floorMod(h >>> 5, 100) < DOME_SHARE;
        double domeR = Math.max(2.0, poolR * (DOME_R + DOME_R_SPREAD * u1));
        // Off the middle as far as the lake leaves it room, so it does not sit as a bull's eye in every crater.
        double room = Math.max(0.0, poolR - domeR - 1.0) * 0.8 * u3, bearing = u2 * Math.PI * 2;
        int domeH = (int) Math.max(2, Math.min(Math.min(DOME_TALLEST, tallest), Math.round(domeR * (DOME_H + DOME_H_SPREAD * u4))));
        return new Shape(cx, cz, poolR, dome, Math.cos(bearing) * room, Math.sin(bearing) * room, domeR, domeH,
                2 + (int) Math.floorMod(h >>> 9, 3), u5 * Math.PI * 2, tallest);
    }

    /** How many blocks stand on the crust at a column, {@code dx}, {@code dz} from the crater's middle. */
    static int rise(Shape s, int dx, int dz) {
        return Math.max(Math.max(domeRise(s, dx, dz), talusRise(s, dx, dz)), heap(s, dx, dz));
    }

    /** What the column's rock is; the plain floor where nothing stands on it. */
    static byte kind(Shape s, int dx, int dz) {
        int dome = domeRise(s, dx, dz), talus = talusRise(s, dx, dz);
        if (dome > 0 && dome >= talus) return DOME;
        return talus > 0 ? TALUS : FLOOR;
    }

    /** The dome and the ring of blocks fallen from it, which counts as talus. */
    private static int domeRise(Shape s, int dx, int dz) {
        if (!s.dome || !inLake(s, dx, dz)) return 0;
        double d = Math.hypot(dx - s.ox, dz - s.oz);
        if (d >= s.domeR) return 0;
        // Craggy, never a smooth cap: the noise is in whole blocks and as large as the dome's own slope near its top.
        double crag = ValueNoise.noise(s.cx + dx, s.cz + dz, 2.5) * 1.1;
        double h = s.domeH * (1.0 - Math.pow(d / s.domeR, DOME_POWER)) + crag;
        return (int) Math.max(1, Math.min(s.tallest, Math.round(h)));
    }

    private static int talusRise(Shape s, int dx, int dz) {
        if (!inLake(s, dx, dz)) return 0;
        int at = s.cx + dx, az = s.cz + dz;
        double d = Math.hypot(dx, dz), ang = Math.atan2(dz, dx);
        // Fans: tall and wide at some bearings, next to nothing between them.
        double fan = Math.max(0.0, Math.sin(s.fans * ang + s.phase));
        double width = 1.2 + s.poolR * TALUS_WIDTH * fan, tall = 1.0 + (TALUS_TALLEST - 1) * fan;
        double in = (s.poolR + 1.0 - d) / width;
        double h = in >= 1 ? 0 : tall * Math.pow(1.0 - Math.max(0.0, in), 1.4) + 0.4 * ValueNoise.noise(at, az, 3.0);
        // And the blocks fallen off the dome, a ring a block or two wide at its foot.
        if (s.dome) {
            double dd = Math.hypot(dx - s.ox, dz - s.oz);
            if (dd >= s.domeR && dd < s.domeR + 1.8 && ValueNoise.noise(at, az, 2.0) > -0.25) h = Math.max(h, 1.0);
        }
        return (int) Math.max(0, Math.min(s.tallest, Math.round(h)));
    }

    /** The low heaps of the plain floor. */
    private static int heap(Shape s, int dx, int dz) {
        return inLake(s, dx, dz) && ValueNoise.noise(s.cx + dx, s.cz + dz, 5.0) > 0.42 ? 1 : 0;
    }

    /** The crusted lake and the ring of shore round it: the level ground the funnel's walls stand on. */
    static boolean inLake(Shape s, int dx, int dz) {
        return dx * dx + dz * dz <= (s.poolR + 1) * (s.poolR + 1);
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
