// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

/**
 * The plain arithmetic of a volcano's clock that {@code /geology volcano} reads and sets (plan 332), kept apart from
 * the core so it can be tested without a world. A volcano's core counts its quiet down, then rumbles for
 * volcanoRumbleTicks, then erupts; these say how long each of those comes to.
 */
public final class VolcanoClock {

    private VolcanoClock() {}

    /** Ticks in a minute of the game's clock. */
    public static final int MINUTE = 1200;

    /** The shortest quiet a commanded unrest is given: one of the core's own seconds, so it begins at its next one. */
    static final int SHORTEST = 20;

    /**
     * The quiet a core is given when an operator asks for its eruption {@code askedTicks} from now with its unrest
     * first: the rumble that follows the quiet is taken off, so the eruption itself comes at the asked time. When the
     * rumble alone is longer than that, the quiet is one second and the eruption comes as soon as the rumble is over.
     */
    public static int unrestTimer(int askedTicks, int rumbleTicks) {
        return Math.max(SHORTEST, askedTicks - Math.max(0, rumbleTicks));
    }

    /**
     * Ticks until a core erupts: asleep or restless, the quiet it has left and the rumble after it; rumbling, the
     * rumble it has left; erupting, none. {@code phase} is the core's phase's ordinal: 0 dormant, 1 rumbling,
     * 2 erupting.
     */
    public static int ticksToEruption(int phase, int timer, int rumbleTicks) {
        return switch (phase) {
            case 0 -> Math.max(0, timer) + Math.max(0, rumbleTicks);
            case 1 -> Math.max(0, timer);
            default -> 0;
        };
    }

    /** Ticks told as whole minutes, rounded, and never fewer than one, so nothing reads as "in about 0 minutes". */
    public static int minutes(int ticks) {
        return Math.max(1, (int) Math.round(ticks / (double) MINUTE));
    }

    /** Ticks told as whole seconds, rounded up, so a moment left reads as one second and not none. */
    public static int seconds(int ticks) {
        return Math.max(0, (ticks + 19) / 20);
    }
}
