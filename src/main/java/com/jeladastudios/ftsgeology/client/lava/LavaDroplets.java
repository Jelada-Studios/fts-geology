// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The plain arithmetic of the drops a lava fountain throws up (round 385), with nothing of the game in it, so that it
 * can be tested on its own.
 *
 * <p>The fountains used to throw a spatter drawn to be seen from hundreds of blocks: pieces one to two blocks across
 * with vanilla's lava sprite stretched over them, which read near by as big orange squares. A fountain close up is a
 * spray of small drops and a few clots, yellow-orange as they leave the vent, red as they turn over and dark as they
 * come down. So the drops here are a tenth of a block across near the player, a few clots a quarter, and grow gently
 * with distance from the camera so that the fountain still reads as a spray from a hundred and fifty blocks; each
 * lives about as long as its flight up and back down. Since round 407 every fountain of the mod is made of them, the
 * eruptions' as well as the lava flows' ({@link VentFountain}).</p>
 */
public final class LavaDroplets {

    private LavaDroplets() {}

    /** Half-widths of a drop near the player, blocks: least, and the most more a random share adds; a clot's. */
    public static final float LEAST = 0.05f, SPREAD = 0.06f, CLOT = 0.17f;
    /** The share of drops that are clots. */
    public static final float CLOTS = 0.08f;
    /** How much a drop's half-width grows a block of distance from the camera, and the most it grows. */
    public static final double GROWTH = 0.0027, MOST_GROWTH = 0.45;
    /** Gravity of a drop, blocks a tick squared (vanilla's 0.04 times 0.8), and its friction a tick. */
    public static final double G = 0.032, FRICTION = 0.99;
    /** The shortest and the longest a drop lives, ticks. */
    public static final int SHORTEST = 12, LONGEST = 110;
    /** The most drops alive on this client at once, all fountains together. */
    public static final int MOST_ALIVE = 4500;

    /** A drop's half-width from its own {@code base} and its distance from the camera, blocks. */
    public static float size(float base, double distance) {
        return (float) (base + Math.min(MOST_GROWTH, GROWTH * Math.max(0.0, distance)));
    }

    /** A drop's own half-width from two random shares in [0, 1): one picks a clot, the other the size. */
    public static float base(float pick, float share) {
        return pick < CLOTS ? CLOT : LEAST + SPREAD * share;
    }

    /**
     * Ticks a drop thrown up at {@code vy} blocks a tick takes to come back down to the height it left, within
     * {@link #SHORTEST} and {@link #LONGEST}.
     */
    public static int lifetime(double vy) {
        return Math.max(SHORTEST, Math.min(LONGEST, FountainJets.flight(vy, 0)));
    }

    /** The spread of a drop's sideways throw, blocks a tick, for one thrown up at {@code up}: a higher jet opens wider. */
    public static double sideSpread(double up) {
        return 0.014 + 0.04 * Math.max(0.0, up);
    }

    /**
     * How large a drop is at this share of its flight, of its own size: half as large again as it leaves the vent, where
     * the jet is still a sheet of lava torn in pieces, and smaller as it breaks up and cools.
     */
    public static float swell(float t) {
        float k = Math.max(0.0f, Math.min(1.0f, t));
        return k < 0.3f ? 1.5f - 0.5f * k / 0.3f : 1.0f - 0.3f * (k - 0.3f) / 0.7f;
    }

    /** Half the length of the streak a drop of half-width {@code size} is drawn as, going {@code pace} blocks a tick. */
    public static double streak(double size, double pace) {
        return Math.min(size * 3.2, size + 0.24 * Math.max(0.0, pace));
    }

    /** How many drops a tick a standing fountain {@code height} blocks high plays near by: denser the higher. */
    public static double perTick(double height) {
        return Math.min(46.0, 6.0 + 1.35 * Math.max(0.0, height));
    }

    /** The colour of lava as it cools, by share of its flight: red, green and blue at each of {@link #AT}. */
    private static final float[] AT = {0.0f, 0.18f, 0.45f, 0.72f, 1.0f};
    private static final float[][] HEAT = {
            {1.0f, 0.90f, 0.46f}, {1.0f, 0.72f, 0.20f}, {1.0f, 0.42f, 0.07f}, {0.80f, 0.17f, 0.04f}, {0.30f, 0.06f, 0.04f}};

    /**
     * The colour of a drop that has cooled by {@code cooled}, 0 as it leaves the vent to 1 as it is down: yellow-orange,
     * orange, red, and dark at the end. {@code channel} 0 is red, 1 green, 2 blue.
     */
    public static float colour(float cooled, int channel) {
        float t = Math.max(0.0f, Math.min(1.0f, cooled));
        int i = 1;
        while (i < AT.length - 1 && t > AT[i]) i++;
        float k = (t - AT[i - 1]) / (AT[i] - AT[i - 1]);
        return HEAT[i - 1][channel] + (HEAT[i][channel] - HEAT[i - 1][channel]) * k;
    }
}
