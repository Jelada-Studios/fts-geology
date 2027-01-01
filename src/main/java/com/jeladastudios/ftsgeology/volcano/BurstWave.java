// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

/**
 * The air wave of one burst of a small eruption (EruptionStyle), as someone standing off from the crater gets it. The
 * burst is seen at once; its bang comes later, the game holding a far sound back by how far it has to come, and until
 * now that was all of it: a pop out of a mountain a quarter of a mile off, and nothing to say it had been a blast. The
 * wave arrives with the bang: a deep roll under it, and the view rattled lightly, the further off the fainter, a
 * Vulcanian cannon shot much further than a Strombolian burst.
 *
 * <p>Plain sums, so they can be tested; the client plays them (VolcanoSigns).</p>
 */
public final class BurstWave {
    private BurstWave() {}

    /** How fast the wave runs, blocks a second: the pace the game holds a far sound back by, so it comes with the bang. */
    public static final double SPEED = 40.0;

    /** How far off the roll of a burst is heard, blocks. */
    public static double heard(boolean cannon) {
        return cannon ? 900.0 : 300.0;
    }

    /** How far off the wave rattles the view, blocks. */
    public static double felt(boolean cannon) {
        return cannon ? 600.0 : 200.0;
    }

    /** Ticks from the burst until its wave is there. */
    public static int delay(double dist) {
        return (int) (Math.max(0.0, dist) / SPEED * 20.0);
    }

    /** How loud the roll is where it arrives, 0 to 1: nothing past {@link #heard}. */
    public static float loud(double dist, boolean cannon, double size) {
        double reach = heard(cannon);
        if (dist >= reach) return 0.0f;
        double near = 1.0 - Math.max(0.0, dist) / reach;
        return (float) Math.min(1.0, (0.2 + 0.6 * near) * Math.min(1.5, size));
    }

    /**
     * How hard the wave rattles the view where it arrives, degrees: light, about half the burst's own jolt at the
     * crater and less with every block from it, and nothing past {@link #felt}.
     */
    public static float rattle(double dist, boolean cannon, double size) {
        double reach = felt(cannon);
        if (dist >= reach) return 0.0f;
        double near = 1.0 - Math.max(0.0, dist) / reach;
        return (float) ((cannon ? 0.5 : 0.22) * size * near);
    }
}
