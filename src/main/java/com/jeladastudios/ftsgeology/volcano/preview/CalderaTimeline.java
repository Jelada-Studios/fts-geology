package com.jeladastudios.ftsgeology.volcano.preview;

/** The shared visual clock. Values are game ticks and relief-world blocks. */
public final class CalderaTimeline {
    public static final int DURATION = 7_600;
    // Dry air at 20 C (NASA NTRS 20160000818), at the relief scale of 10 metres per block.
    public static final double WAVE_BLOCKS_PER_SECOND = 343.0 / 10.0;
    public static final int IGNITION_TICK = 140;
    public static final double COLUMN_HEIGHT = 4_000;
    public static final double FRONT_X = 4_000;
    public static final double FRONT_Z = 2_000;
    public static final double UMBRELLA_RADIUS = 7_000;
    public static final double SIGHT = 12_000;

    private CalderaTimeline() {}

    public record Frame(double rise, double umbrella, double front, double opacity,
                        double prelude, double flash, double blastSeconds) {}

    public static Frame at(double age) {
        double blast = age - IGNITION_TICK;
        double prelude = ease(age, 0, IGNITION_TICK) * (1 - ease(blast, 0, 24));
        double flash = blast < 0 ? 0 : ease(blast, 0, 4) * Math.exp(-Math.max(0, blast - 4) / 23);
        return new Frame(ease(blast, 0, 1_300), ease(blast, 480, 2_850),
                ease(blast, 0, 2_600), ease(age, 0, 25) * (1 - ease(age, 6_600, DURATION)),
                prelude, flash, blast / 20);
    }

    private static double ease(double age, int start, int end) {
        double t = Math.max(0, Math.min(1, (age - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }
}
