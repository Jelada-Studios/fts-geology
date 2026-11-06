package com.jeladastudios.ftsgeology.volcano.preview;

/** The shared visual clock. Values are game ticks and relief-world blocks. */
public final class CalderaTimeline {
    public static final int DURATION = 8_400;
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
                        double prelude, double flash, double terrainGlow, double blastSeconds) {}

    public static Frame at(double age) {
        double blast = age - IGNITION_TICK;
        double prelude = ease(age, 0, IGNITION_TICK) * (1 - ease(blast, 0, 24));
        double flash = blast < 0 ? 0 : ease(blast, 0, 4) * Math.exp(-Math.max(0, blast - 4) / 23);
        // The hot vent and lower ash continue to light the terrain after the brief white flash.
        double terrainGlow = ease(blast, 0, 12) * Math.exp(-Math.max(0, blast - 12) / 600)
                * (1 - ease(blast, 900, 1_800));
        // Open the vent promptly, then spread the bulk of the ash on the longer clock.
        double opening = ease(blast, 0, 240);
        double rise = 0.06 * opening + 0.94 * ease(blast, 0, 2_100);
        double front = 0.04 * opening + 0.96 * ease(blast, 0, 4_100);
        return new Frame(rise, ease(blast, 700, 4_700), front,
                ease(age, 0, 25) * (1 - ease(age, 7_200, DURATION)),
                prelude, flash, terrainGlow, blast / 20);
    }

    private static double ease(double age, int start, int end) {
        double t = Math.max(0, Math.min(1, (age - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }
}
