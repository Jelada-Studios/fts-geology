// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

/** The automatic worker waits for a full quiet window; manual stops survive world loads. */
final class SurfaceAuto {
    enum Reason { OFF, STOPPED, BUSY, EMPTY, CHUNKY, QUIET, READY }

    static Reason reason(boolean enabled, int left, boolean job, int quietTicks, boolean chunky, boolean stopped) {
        if (!enabled) return Reason.OFF;
        if (stopped) return Reason.STOPPED;
        if (job) return Reason.BUSY;
        if (left <= 0) return Reason.EMPTY;
        if (chunky) return Reason.CHUNKY;
        return quietTicks >= 600 ? Reason.READY : Reason.QUIET;
    }
}
