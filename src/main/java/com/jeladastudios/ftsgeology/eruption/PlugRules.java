// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import java.util.Arrays;
import java.util.function.IntUnaryOperator;

/**
 * The bounded column and launch rules shared by both kinds of geyser. Empty cells carry pressure
 * across a gap but never become falling entities. A protected cell rejects the whole plug before
 * any block is removed. Keeping this arithmetic separate lets the edge cases run without a world.
 */
public final class PlugRules {
    private PlugRules() {}
    public static final int REACH = 3, MOST = 6;
    public static final int EMPTY = 0, LOOSE = 1, PROTECTED = 2;
    public static final double STEAM_FORCE = 0.45, MAX_LIVING_SPEED = 1.3;

    static int kind(boolean air, boolean liquidBlock, boolean protectedBlock) {
        return air || liquidBlock ? EMPTY : protectedBlock ? PROTECTED : LOOSE;
    }

    /** Offsets of a complete throw, or an empty array for no cover or an unsafe column. */
    static int[] column(IntUnaryOperator kindAt) {
        int[] offsets = new int[MOST];
        int count = 0;
        for (int dy = 1; dy <= REACH + MOST; dy++) {
            int kind = kindAt.applyAsInt(dy);
            if (kind == EMPTY) {
                if (dy > REACH) break;
                continue;
            }
            if (count == 0 && dy > REACH) break;
            if (kind == PROTECTED || count == MOST) return new int[0];
            offsets[count++] = dy;
        }
        return Arrays.copyOf(offsets, count);
    }

    /** The water onset's existing ceiling, reduced for the steam and preplay phases. */
    public static double livingSpeed(int magnitude, double configured, double strength) {
        return Math.max(0.0, Math.min(configured * (0.7 + magnitude / 20.0), MAX_LIVING_SPEED))
                * Math.max(0.0, Math.min(1.0, strength));
    }

    public static double force(int stage) {
        return stage == GeyserClock.WATER ? 1.0
                : stage == GeyserClock.STEAM || stage == GeyserClock.PREPLAY ? STEAM_FORCE : 0.0;
    }
}
