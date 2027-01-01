// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

/**
 * How the foam lies on the pool under a high fall, pure: {@link com.jeladastudios.ftsgeology.client.WaterfallMist} finds
 * the falls, {@link com.jeladastudios.ftsgeology.client.RiverFoamMesh} draws the foam.
 *
 * <p>A step of a block or two has its band of foam at its foot and five blocks of it down the river. A fall of ten
 * blocks churns its whole pool, so its foam goes further, and is seen from further off, as the fall itself is.</p>
 */
public final class FallFoamRules {

    private FallFoamRules() {
    }

    /** Falls lower than this, blocks, have the foam every step of a river has and no more. */
    public static final int LEAST_FALL = 5;
    /** The furthest any fall's foam goes down its river, blocks. */
    public static final int MOST = 12;
    /** How far from the player the foam of a high fall is drawn, blocks. */
    public static final double REACH = 64.0;
    /** What the water a block to the side of a fall's run has of its foam. */
    public static final float SIDE = 0.7f;
    /** How thick the foam is down a reach after a step, block by block from its foot, the foot itself first. */
    private static final float[] AFTER_FALL = {1.0f, 0.85f, 0.65f, 0.45f, 0.3f, 0.18f};

    /** How thick the foam is {@code k} blocks down the river from the foot of a step, 0 past the last. */
    public static float after(int k) {
        return k < AFTER_FALL.length ? AFTER_FALL[k] : 0f;
    }

    /** The blocks down the river a step's foam goes. */
    public static int afterMost() {
        return AFTER_FALL.length - 1;
    }

    /** The blocks down the river the foam of a fall this high goes, 0 under {@link #LEAST_FALL}. */
    public static int reach(int height) {
        if (height < LEAST_FALL) return 0;
        return Math.min(MOST, afterMost() + Math.round(0.6f * (height - LEAST_FALL + 1)));
    }

    /** How thick the foam of a fall this high is {@code k} blocks from its foot: a step's, drawn out to {@link #reach}. */
    public static float amount(int height, int k) {
        int reach = reach(height);
        if (reach == 0 || k > reach) return 0f;
        float at = k * afterMost() / (float) reach;
        int i = Math.min(afterMost() - 1, (int) at);
        return AFTER_FALL[i] + (AFTER_FALL[i + 1] - AFTER_FALL[i]) * (at - i);
    }

    /** Whether water falls into the block so far east and south of the one asked about, at its height. */
    public interface Falls {
        boolean at(int east, int south);
    }

    /**
     * The way of the foam on still water by a fall: out from the falling water, slower the further off. East and south,
     * 1 long at the full speed of a river's foam; null where no fall stands within three blocks, or falls all round it.
     */
    public static double[] outward(Falls falls) {
        double east = 0, south = 0, nearest = 99;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx == 0 && dz == 0 || !falls.at(dx, dz)) continue;
                double d = Math.sqrt(dx * dx + dz * dz);
                nearest = Math.min(nearest, d);
                east -= dx / (d * d * d);
                south -= dz / (d * d * d);
            }
        }
        double all = Math.sqrt(east * east + south * south);
        if (all < 1e-3) return null;
        double fast = Math.min(1, 1.05 - 0.15 * nearest) / all;
        return new double[] {east * fast, south * fast};
    }

    /** Pixels to a side of the foam's own pixels {@code distance} blocks off: coarser as the game's textures are drawn. */
    public static int step(double distance, double fine) {
        return distance <= fine ? 1 : distance <= 32.0 ? 2 : 4;
    }
}
