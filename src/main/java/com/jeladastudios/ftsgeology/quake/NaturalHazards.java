// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

/**
 * Whether nature sets off its own hazards: the faults' quakes, the volcanoes' eruptions and the rifts' fissure
 * eruptions. A lesson holds them back, so nothing breaks out in the middle of a class but what the teacher starts; what
 * might have broken out meanwhile is not made up after. Not kept over a restart.
 */
public final class NaturalHazards {

    private NaturalHazards() {}

    private static volatile boolean held;

    public static void hold(boolean hold) {
        held = hold;
    }

    /** True while a lesson holds nature's own quakes and eruptions back. */
    public static boolean held() {
        return held;
    }
}
