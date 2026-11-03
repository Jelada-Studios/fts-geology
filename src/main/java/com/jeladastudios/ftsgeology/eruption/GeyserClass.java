package com.jeladastudios.ftsgeology.eruption;

/**
 * A geyser's size class, and what follows from it: how high its water goes, how long it plays, how long it steams
 * after, how hard it lifts and how far it scalds, and from how far off it is seen.
 *
 * <h2>The three classes</h2>
 * <ul>
 *   <li><b>Small</b> (magnitude 5 to 7, three in four natural cores): Strokkur and the small spouters round Beehive.
 *       Eight to fifteen blocks of water for ten to thirty seconds, a light lift, a scald only at the mouth.</li>
 *   <li><b>Medium</b> (8 to 12, one in five): Castle and Lone Star. Fifteen to twenty-five blocks for half a minute to a
 *       minute, a stronger lift, a scald two blocks out.</li>
 *   <li><b>Large</b> (13 to 20, one in twenty): Old Faithful. Thirty to fifty blocks for one to two minutes, a strong
 *       push, a scald three and a half blocks out, seen from a hundred and sixty blocks.</li>
 * </ul>
 * The steam phase after the water lasts one and a half times the water phase, as at Castle and Lone Star.
 *
 * <p>Pure arithmetic on the magnitude a core is given at generation: every core of every world has its class at once,
 * old ones included, and nothing about a class is stored.</p>
 */
public final class GeyserClass {

    private GeyserClass() {}

    public static final int SMALL = 0, MEDIUM = 1, LARGE = 2;

    /** The class of a core of this magnitude: 5-7 small, 8-12 medium, 13 and over large. */
    public static int of(int magnitude) {
        return magnitude <= 7 ? SMALL : magnitude <= 12 ? MEDIUM : LARGE;
    }

    /** How far up the water column goes, blocks: 8-15, 15-25, 30-50 across each class. */
    public static int columnHeight(int magnitude) {
        int m = clampMagnitude(magnitude);
        return switch (of(m)) {
            case SMALL -> (int) Math.round(8 + (m - 5) * 3.5);
            case MEDIUM -> (int) Math.round(15 + (m - 8) * 2.5);
            default -> (int) Math.round(30 + (m - 13) * 20.0 / 7.0);
        };
    }

    /** How long the water plays once it is out in the open, ticks: 10-30 s, 30-60 s, 60-120 s. */
    public static int waterTicks(int magnitude) {
        int m = clampMagnitude(magnitude);
        return switch (of(m)) {
            case SMALL -> 200 + (m - 5) * 200;
            case MEDIUM -> 600 + (m - 8) * 150;
            default -> 1200 + (int) Math.round((m - 13) * 1200.0 / 7.0);
        };
    }

    /** How long the steam phase after this much water lasts, ticks: one and a half times it. */
    public static int steamTicks(int waterTicks) {
        return Math.max(0, waterTicks) * 3 / 2;
    }

    /** How far out from the column's axis the updraft takes hold, blocks. */
    public static double liftRadius(int cls) {
        return cls == SMALL ? 0.35 : cls == MEDIUM ? 0.8 : 1.4;
    }

    /** How hard the updraft is next to the middling one's. */
    public static double liftScale(int cls) {
        return cls == SMALL ? 0.75 : cls == MEDIUM ? 1.0 : 1.2;
    }

    /** How far from the mouth the falling water scalds while it plays, blocks. */
    public static double scaldRadius(int cls) {
        return cls == SMALL ? 0.5 : cls == MEDIUM ? 2.0 : 3.5;
    }

    /** How much a second of it hurts. */
    public static float scaldDamage(int cls) {
        return cls == SMALL ? 1.0f : cls == MEDIUM ? 2.0f : 3.0f;
    }

    /** How far off the column is drawn, blocks. */
    public static int seenFrom(int cls) {
        return cls == SMALL ? 64 : cls == MEDIUM ? 96 : 160;
    }

    private static int clampMagnitude(int m) {
        return Math.max(5, Math.min(20, m));
    }
}
