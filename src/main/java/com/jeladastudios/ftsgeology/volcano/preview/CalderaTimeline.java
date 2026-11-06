package com.jeladastudios.ftsgeology.volcano.preview;

/** The shared visual clock. Values are game ticks and relief-world blocks. */
public final class CalderaTimeline {
    public static final int DURATION = 3_600;
    public static final double COLUMN_HEIGHT = 4_000;
    public static final double FRONT_X = 4_000;
    public static final double FRONT_Z = 2_000;
    public static final double UMBRELLA_RADIUS = 7_000;
    public static final double SIGHT = 12_000;

    private CalderaTimeline() {}

    public record Frame(double rise, double umbrella, double front, double opacity) {}

    public static Frame at(double age) {
        return new Frame(ease(age, 0, 720), ease(age, 260, 1_850),
                ease(age, 90, 1_600), ease(age, 0, 25) * (1 - ease(age, 2_700, DURATION)));
    }

    private static double ease(double age, int start, int end) {
        double t = Math.max(0, Math.min(1, (age - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }
}
