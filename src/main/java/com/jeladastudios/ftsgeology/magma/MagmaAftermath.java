// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.magma;

import com.jeladastudios.ftsgeology.volcano.preview.CalderaAftermath;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import net.minecraft.server.level.ServerLevel;

/**
 * Whether Yellowstone's caldera has erupted, from the aftermath record the eruption keeps with the world
 * ({@link CalderaAftermath#eruptedFrom}), which can be read from the magma command's background thread without waiting
 * on the server's.
 */
final class MagmaAftermath {
    private MagmaAftermath() {}

    static boolean finishedAt(ServerLevel level, int x, int z) {
        return CalderaAftermath.eruptedFrom(level, x, z);
    }

    /** Only an eruption at this caldera, with its full scene elapsed, depletes its upper reservoir. */
    static boolean matches(int x, int z, int originX, int originZ, long start, long now) {
        return x == originX && z == originZ && now >= start && now - start >= CalderaTimeline.DURATION;
    }
}
