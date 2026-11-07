package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * The shared visual clock of the caldera preview. Values are game ticks and relief-world blocks (ten metres a block).
 *
 * <p>The order follows what a caldera-forming eruption does, shortened to minutes. First vents open one after another
 * along the ring fracture, each a dark column with fire in it ({@link #IGNITION_TICK} ticks of this, the vents' own
 * times the shader's). Then the main blast: a white flash, the pressure wave running out, and the main column climbing
 * to {@link #COLUMN_HEIGHT}. Once it reaches the height where it is no lighter than the air round it, it spreads out
 * sideways as the umbrella cloud. Some time after, the column can no longer hold itself up and falls back: the
 * pyroclastic current runs out over the ground, an ellipse {@link #FRONT_X} by {@link #FRONT_Z} blocks across at its
 * widest.</p>
 *
 * <p>Then it wanes, but the ash stays: the column thins after some eight minutes, the current settles, and the umbrella
 * hangs on overhead, still spreading, for the half hour of the scene ({@link #DURATION}).</p>
 */
public final class CalderaTimeline {
    public static final int DURATION = 36_000;
    // Dry air at 20 C (NASA NTRS 20160000818), at the relief scale of 10 metres per block.
    public static final double WAVE_BLOCKS_PER_SECOND = 343.0 / 10.0;
    /** The vents along the ring open first; the main blast comes this many ticks in. */
    public static final int IGNITION_TICK = 600;
    public static final double COLUMN_HEIGHT = 4_000;
    public static final double FRONT_X = 4_000;
    public static final double FRONT_Z = 2_000;
    public static final double UMBRELLA_RADIUS = 7_000;
    public static final double SIGHT = 12_000;

    private CalderaTimeline() {}

    /**
     * One moment: the column's share of its height, the umbrella's and the ground current's of their reach, the
     * whole's opacity, the flash, the fire in the column's foot, the glow it casts on the ground, and seconds since the
     * main blast (negative before it) and since the start.
     */
    public record Frame(double rise, double umbrella, double front, double opacity, double flash, double fire,
                        double terrainGlow, double blastSeconds, double ageSeconds, double columnLeft,
                        double currentLeft) {}

    public static Frame at(double age) {
        double blast = age - IGNITION_TICK;
        double flash = blast < 0 ? 0 : ease(blast, 0, 3) * Math.exp(-Math.max(0, blast - 3) / 22);
        // A Plinian column from the main vent before the blast, the eruption's opening; at the blast it opens fast,
        // then climbs on the longer clock.
        double rise = 0.08 * ease(age, 0, IGNITION_TICK) + 0.10 * ease(blast, 0, 100) + 0.82 * ease(blast, 0, 2_000);
        // Full reach in under six minutes, then on spreading slowly for the rest of the half hour.
        double umbrella = ease(blast, 1_100, 6_800) + 0.5 * ease(blast, 6_800, DURATION - IGNITION_TICK);
        // A low surge round the vent from the start; the column falls back about a minute and a half in, and the
        // current runs out from then on.
        double front = 0.1 * ease(blast, 0, 200) + 0.9 * ease(blast, 1_700, 7_000);
        double fire = ease(blast, 0, 20) * (1 - 0.55 * ease(blast, 2_400, 7_600) - 0.3 * ease(blast, 9_000, 20_000));
        double terrainGlow = ease(blast, 0, 12) * (1 - 0.6 * ease(blast, 600, 3_600) - 0.3 * ease(blast, 9_000, 20_000));
        double columnLeft = 1 - 0.65 * ease(blast, 9_000, 20_000);
        double currentLeft = 1 - ease(blast, 8_000, 16_000);
        double opacity = ease(age, 0, 25) * (1 - ease(age, DURATION - 1_200, DURATION));
        return new Frame(rise, umbrella, front, opacity, flash, fire, terrainGlow, blast / 20, age / 20, columnLeft,
                currentLeft);
    }

    private static double ease(double age, int start, int end) {
        double t = Math.max(0, Math.min(1, (age - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }
}
