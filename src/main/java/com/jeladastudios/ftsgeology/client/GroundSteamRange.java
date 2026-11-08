package com.jeladastudios.ftsgeology.client;

/** Small mouth-local bounds shared by rain steam and the splash emitter. */
final class GroundSteamRange {
    private GroundSteamRange() {}
    static final int REACH = 2;
    static boolean near(int dx, int dy, int dz) {
        return (long) dx * dx + (long) dy * dy + (long) dz * dz <= REACH * REACH;
    }
    static double splashSpread(int size) {
        return 0.3 + 0.2 * Math.max(0, Math.min(2, size));
    }
}
