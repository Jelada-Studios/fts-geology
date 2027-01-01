// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Chunks whose making failed, told in the log with their place where the game itself would not name it, and the last few
 * kept for {@link StallReport}: a chunk that failed is never finished, and neither is any that needs it.
 */
public final class GenerationFailures {

    private GenerationFailures() {}

    /** How many are kept, and how many are told with their stacks: a full heap fails chunk after chunk. */
    private static final int KEPT = 8, WITH_STACK = 20;

    private static final ArrayDeque<String> LAST = new ArrayDeque<>();
    private static int count, helpers;

    /** Tells of a chunk that failed at a step. The caller throws on what it caught. */
    public static void tell(String step, ChunkPos at, Throwable t) {
        int n;
        synchronized (LAST) {
            n = ++count;
            if (LAST.size() >= KEPT) LAST.removeFirst();
            LAST.addLast(step + " at chunk " + at.x + ", " + at.z + ": " + t);
        }
        if (n <= WITH_STACK) {
            GeysersMod.LOGGER.error("Exception generating new chunk {}, {} ({})", at.x, at.z, step, t);
        } else {
            GeysersMod.LOGGER.error("Exception generating new chunk {}, {} ({}): {}", at.x, at.z, step, t.toString());
        }
    }

    /** Tells of an Error a helper of the generator ran into ({@link IdleHands}); the work itself is done without it. */
    static void helper(Throwable t) {
        int n;
        synchronized (LAST) {
            n = ++helpers;
        }
        if (n <= WITH_STACK) GeysersMod.LOGGER.error("A helper of the generator failed", t);
    }

    /** How many helpers ran into an Error. */
    static int helpers() {
        synchronized (LAST) {
            return helpers;
        }
    }

    static int count() {
        synchronized (LAST) {
            return count;
        }
    }

    static List<String> last() {
        synchronized (LAST) {
            return new ArrayList<>(LAST);
        }
    }

    /** A new world starts with none. */
    static void clear() {
        synchronized (LAST) {
            LAST.clear();
            count = helpers = 0;
        }
    }
}
