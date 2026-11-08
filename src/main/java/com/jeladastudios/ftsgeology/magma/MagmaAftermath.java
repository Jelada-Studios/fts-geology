package com.jeladastudios.ftsgeology.magma;

import com.jeladastudios.ftsgeology.volcano.preview.CalderaAftermath;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import net.minecraft.server.level.ServerLevel;

/**
 * Whether Yellowstone's caldera has erupted, from the aftermath record the eruption keeps with the world
 * ({@link CalderaAftermath#eruptedFrom}). The record belongs to the server thread: asked from elsewhere (the magma
 * command works on a background executor), the short read is handed to it.
 */
final class MagmaAftermath {
    private MagmaAftermath() {}

    static boolean finishedAt(ServerLevel level, int x, int z) {
        if (!level.getServer().isSameThread()) {
            return level.getServer().submit(() -> finishedAt(level, x, z)).join();
        }
        return CalderaAftermath.eruptedFrom(level, x, z);
    }

    /** Only an eruption at this caldera, with its full scene elapsed, depletes its upper reservoir. */
    static boolean matches(int x, int z, int originX, int originZ, long start, long now) {
        return x == originX && z == originZ && now >= start && now - start >= CalderaTimeline.DURATION;
    }
}
