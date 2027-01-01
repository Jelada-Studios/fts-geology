// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

/**
 * How much mist hangs at the foot of a river's fall and how a puff of it lives, pure: {@link com.jeladastudios.ftsgeology
 * .client.WaterfallMist} finds the falls and sends the puffs, {@link FallMistParticle} draws them.
 *
 * <p>A fall is counted a column of falling water at a time. Each column that shows a face asks for a number of puffs
 * standing in the air at its foot, more the higher it falls, so a wide fall has more of them than a narrow one with no
 * reckoning of its width. What all the falls near the player ask for together is held to the setting's cap by thinning
 * every one of them alike: sending puffs until the cap was full and then none made the mist come in gusts.</p>
 */
public final class FallMistRules {

    private FallMistRules() {
    }

    /** Falls lower than this, blocks, throw up no mist: the steps of a rapid have their foam and that is enough. */
    public static final int LEAST_FALL = 3;
    /** How far from the player a fall may be, blocks, and from where on its mist thins out towards that. */
    public static final double REACH = 64.0, FULL_WITHIN = 40.0;
    /** A puff's life, ticks: at least this, and up to {@link #LIFE_MORE} more. */
    public static final int LIFE_LEAST = 90, LIFE_MORE = 60;
    /** The mean of a puff's life, for how many to send a tick to keep a number of them in the air. */
    public static final double LIFE_MEAN = LIFE_LEAST + (LIFE_MORE - 1) / 2.0;

    /** The height of a fall at and over which its mist grows no more. */
    private static final int TALLEST = 24;

    /** The puffs a column of a fall this high keeps in the air at its foot, 0 under {@link #LEAST_FALL}. */
    public static double puffs(int height) {
        if (height < LEAST_FALL) return 0.0;
        return 8.0 * Math.min(TALLEST, height) / LEAST_FALL;
    }

    /** What is left of a fall's mist {@code distance} blocks off: whole up to {@link #FULL_WITHIN}, none at {@link #REACH}. */
    public static double near(double distance) {
        return Math.max(0.0, Math.min(1.0, (REACH - distance) / (REACH - FULL_WITHIN)));
    }

    /**
     * Puffs to send a tick, a fraction, where the falls together ask for {@code asked} in the air: as many as die in a
     * tick with that number standing, the number held to {@code cap}.
     */
    public static double perTick(double asked, double share, double cap) {
        return Math.max(0.0, Math.min(asked * share, cap)) / LIFE_MEAN;
    }

    /** Half a puff's width as it leaves the foot of a fall, blocks: bigger under a high one. */
    public static float size(int height, float u) {
        return (0.55f + 0.045f * Math.min(TALLEST, height)) * (0.6f + 0.7f * u);
    }

    /** How many times its first size a puff is at {@code t}, 0 to 1, of its life: it opens fast and then slowly. */
    public static float swell(float t) {
        return 1.0f + 1.3f * (float) Math.sqrt(Math.max(0.0f, Math.min(1.0f, t)));
    }

    /** The most a puff hides of what is behind it: thin, for it is many of them that make a mist. */
    public static final float ALPHA = 0.08f;
    /** Ticks over which a puff comes up. */
    private static final int COMES = 18;

    /** How solid a puff is at {@code age} ticks of its {@code lifetime}, 0 to {@link #ALPHA}: it comes softly and goes slowly. */
    public static float alpha(int age, int lifetime) {
        if (age <= 0 || age >= lifetime) return 0.0f;
        float t = age / (float) lifetime;
        return ALPHA * Math.min(1.0f, age / (float) COMES) * (t < 0.3f ? 1.0f : (float) Math.pow((1.0f - t) / 0.7f, 1.2));
    }

    /**
     * What is left of a puff {@code distance} blocks from the eye: none within a block, whole from five. One right before
     * the eye filled the screen, and cost the graphics card as much.
     */
    public static float eye(double distance) {
        return (float) Math.max(0.0, Math.min(1.0, (distance - 1.0) / 4.0));
    }

    /** What the air's fog leaves of a puff, 1 to 0, from the distances it starts and ends at. */
    public static float fog(double distance, float start, float end) {
        if (distance <= start) return 1.0f;
        return distance >= end ? 0.0f : (float) ((end - distance) / (end - start));
    }

    /**
     * The share of the wind a puff goes with after {@code age} ticks: hardly any at the foot, which lies in the shelter of
     * its rock and has the fall's own draught, and more as it rises out of it.
     */
    public static double wind(int age) {
        double t = Math.max(0.0, Math.min(1.0, age / 90.0));
        return 0.06 + 0.44 * t * t;
    }

    /** How high over the pool a puff may start, blocks: a high fall smokes some way up its foot. */
    public static double startsWithin(int height) {
        return Math.min(5.0, 0.3 * height);
    }

    /**
     * Which column the next puff goes to: the first whose running sum in {@code sums} (rising, {@code n} long) is over
     * {@code u}, 0 to 1, of the whole; -1 where nothing is asked for.
     */
    public static int pick(double[] sums, int n, double u) {
        if (n <= 0 || !(sums[n - 1] > 0)) return -1;
        double at = Math.max(0.0, Math.min(1.0, u)) * sums[n - 1];
        int low = 0, high = n - 1;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (sums[mid] > at) high = mid;
            else low = mid + 1;
        }
        return low;
    }

    /** The chunks within {@code reach} chunks of one's own, two numbers each, nearest first: the order they are read in. */
    public static int[] rings(int reach) {
        int side = 2 * reach + 1;
        Integer[] order = new Integer[side * side];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, java.util.Comparator.comparingInt(i -> {
            int dx = i / side - reach, dz = i % side - reach;
            return dx * dx + dz * dz;
        }));
        int[] out = new int[2 * order.length];
        for (int k = 0; k < order.length; k++) {
            out[2 * k] = order[k] / side - reach;
            out[2 * k + 1] = order[k] % side - reach;
        }
        return out;
    }
}
