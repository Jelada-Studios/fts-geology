// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

/**
 * How a puff of lava steam ({@link LavaSteamParticle}) lives, pure. Since round 407 it is vanilla's campfire smoke to
 * the number: its size, its life and its fading are those of the game's {@code CampfireSmokeParticle}, and only its
 * colour is ours, and since round 409 how much shows through it. The puffs of rounds 394 to 399 were the geyser's mist drawn two and three times as large and
 * swelling, which read as coarse balls however few of them there were. Of those the server sends only a small share
 * starts a wisp (the client setting's {@code share}, times the game's particle setting's): a thin steam along the shore.
 */
public final class SteamBillow {

    private SteamBillow() {
    }

    /** A puff's life, ticks: at least this, and up to {@link #LIFE_MORE} more. */
    public static final int LIFE_LEAST = 80, LIFE_MORE = 50;
    /** Ticks at the end of its life over which a puff fades out. */
    public static final int FADE_TICKS = 60;
    /** How fast a puff rises, blocks a tick, as the campfire block sends it; ticks between two puffs of one wisp. */
    public static final double RISE = 0.07;
    public static final int EVERY = 3;
    /**
     * How many times a plain particle's size it is, and how solid it starts: the campfire's own smoke starts at nine
     * tenths, and drawn white that hid the shore behind it (round 409).
     */
    public static final float SCALE = 3.0f, ALPHA = 0.7f;
    /**
     * What the campfire smoke's grey is multiplied by to come out white: its sprites' texels lie between (107, 102, 97)
     * and (142, 136, 129) of 255, a little warm, and the lightest of them reach full white with these.
     */
    public static final float WHITEN_RED = 1.80f, WHITEN_GREEN = 1.88f, WHITEN_BLUE = 1.98f;

    /** The share of the wind a puff goes with as it leaves the shore, the most it takes up, and the ticks that takes. */
    private static final double WIND_LOW = 0.12, WIND_HIGH = 0.6;
    private static final int WIND_TICKS = 70;

    /** The share of the wind a puff goes with at {@code age} ticks: little by the ground, more as it rises. */
    public static double wind(int age) {
        return WIND_LOW + (WIND_HIGH - WIND_LOW) * Math.max(0, Math.min(WIND_TICKS, age)) / WIND_TICKS;
    }

    /** Whether a puff was sent with no wind of its own: nothing sideways but a game packet's own small scatter. */
    public static boolean still(double vx, double vz) {
        return vx * vx + vz * vz < STILL * STILL;
    }

    /** Sideways speed under which a puff counts as sent with no wind, blocks a tick. */
    private static final double STILL = 0.03;

    /** What is left of a puff's whiteness at {@code age} ticks of its {@code lifetime}: whole until its last {@link #FADE_TICKS}. */
    public static float fade(int age, int lifetime) {
        int left = lifetime - age;
        if (left >= FADE_TICKS) return 1.0f;
        return Math.max(0.0f, left / (float) FADE_TICKS);
    }

    /** The factor of the game's particle setting: all, decreased, minimal. */
    public static float particleFactor(int status) {
        return status == 0 ? 1.0f : status == 1 ? 0.6f : 0.3f;
    }

    /**
     * Whether a puff the server sent starts a wisp: by {@code u} (a random number in [0, 1)) under the setting's share times
     * the particle factor, and never with {@code live} wisps rising at the {@code cap}.
     */
    public static boolean drawn(float share, float factor, float u, int live, int cap) {
        if (live >= cap) return false;
        return u < share * factor;
    }
}
