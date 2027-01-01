// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

/**
 * A volcanic bomb's flight as the game flies a falling block, a tick at a time: pulled down by {@link #GRAVITY}, moved
 * by what it carries, then slowed by the air to {@link #DRAG} of it on every axis. The server works out its throws by
 * it ({@code VolcanoEruption.throwBomb}), and the client flies a bomb by it where the game has not sent the block
 * itself: past the hundred and sixty blocks a falling block is tracked to, the client was told nothing of it but the
 * forced particles of its trail, and those were drawn through every hill in front of them.
 *
 * <p>Pure numbers. The block's own collisions (a wall it grazes on the way) are not flown here: the server sends where
 * it came down all the same.</p>
 */
public final class BombFlight {

    /** Blocks a tick a falling block gains downwards each tick, and the share of its speed it keeps. */
    public static final double GRAVITY = 0.04, DRAG = 0.98;

    private double x, y, z, vx, vy, vz;
    private int ticks;

    /** A bomb at a place, carrying so much a tick: as a falling block's position and motion stand after its tick. */
    public BombFlight(double x, double y, double z, double vx, double vy, double vz) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.vx = vx;
        this.vy = vy;
        this.vz = vz;
    }

    /** One tick of its flight, in the order a falling block takes it: pulled down, moved, slowed. */
    public void step() {
        vy -= GRAVITY;
        x += vx;
        y += vy;
        z += vz;
        vx *= DRAG;
        vy *= DRAG;
        vz *= DRAG;
        ticks++;
    }

    public double x() { return x; }
    public double y() { return y; }
    public double z() { return z; }
    public double vx() { return vx; }
    public double vy() { return vy; }
    public double vz() { return vz; }

    /** Ticks flown since it was made. */
    public int ticks() {
        return ticks;
    }

    /** Whether it is on its way down and as low as {@code ground} or lower. */
    public boolean down(double ground) {
        return vy < 0 && y <= ground;
    }

    /**
     * Ticks a bomb thrown up at {@code rise} from {@code y} takes to come back down to {@code ground}, or -1 if it never
     * gets that high within {@code most} ticks.
     */
    public static int ticksToGround(double y, double ground, double rise, int most) {
        double v = rise;
        for (int t = 1; t <= most; t++) {
            v -= GRAVITY;
            y += v;
            v *= DRAG;
            if (v < 0 && y <= ground) return t;
        }
        return -1;
    }

    /**
     * How far a bomb thrown out at one block a tick carries along the ground in {@code ticks} ticks, blocks: the sum of
     * what the air leaves of its push each tick. A push of {@code d} over this carries it {@code d} blocks.
     */
    public static double carry(int ticks) {
        return (1 - Math.pow(DRAG, ticks)) / (1 - DRAG);
    }

    /**
     * Whether a bomb thrown up at {@code rise} from {@code y} and out at {@code push} is over {@code rimY} from
     * {@code in} blocks out to {@code out}, within {@code most} ticks.
     */
    public static boolean clears(double y, double rise, double push, double in, double out, int rimY, int most) {
        double v = rise, h = 0;
        for (int t = 1; t <= most && h < out; t++) {
            v -= GRAVITY;
            y += v;
            h += push;
            v *= DRAG;
            push *= DRAG;
            if (h >= in && y < rimY) return false;
        }
        return h >= out;
    }

    /**
     * The stretch of a bomb's way that lies over its crater's rim, blocks from where it is thrown: from where it leaves
     * the circle {@code in} blocks round the crater's middle to where it leaves the one {@code out} blocks round it. The
     * throw starts {@code (offX, offZ)} from that middle and goes {@code (dx, dz)}, a unit vector.
     */
    public static int[] rimBand(double offX, double offZ, double dx, double dz, int in, int out) {
        int from = Math.max(1, (int) Math.round(leaves(offX, offZ, dx, dz, in)));
        return new int[]{from, Math.max(from, (int) Math.round(leaves(offX, offZ, dx, dz, out)))};
    }

    /** How far along a way a circle round the middle is left; 0 where it starts outside it and never crosses it. */
    private static double leaves(double offX, double offZ, double dx, double dz, double radius) {
        double along = offX * dx + offZ * dz, k = along * along - (offX * offX + offZ * offZ - radius * radius);
        return k < 0 ? 0 : Math.max(0, Math.sqrt(k) - along);
    }

    /**
     * How far a spot is from where a bomb came down, for setting one that could not lie there (VolcanoEruption.settle):
     * the nearer to the side the better, and at the same height before one higher, one higher before one lower.
     * Lower is better.
     */
    public static int settleCost(int dx, int dy, int dz) {
        return (dx * dx + dz * dz) * 4 + (dy == 0 ? 0 : dy > 0 ? dy : -3 * dy);
    }
}
