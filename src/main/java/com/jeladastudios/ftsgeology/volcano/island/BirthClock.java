// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import net.minecraft.nbt.CompoundTag;

/**
 * When an island is born by itself (round 424). Once a minute, while somebody is on, a dice is thrown for a birth; one that
 * comes up stays due, and is kept with the world, until a sea that will do lies within reach of someone: so an island comes
 * when a player gets to such a sea. Due long enough, it takes an ordinary open sea as well, as the odd seamount far from
 * every plate's edge does. After a birth the clock starts anew.
 *
 * <p>While it is due a place is looked for every minute or two; for a player who found none and has not gone far since, the
 * tries come rarer, down to one in eight minutes. Pure arithmetic, but for its own save, for a unit test.</p>
 */
final class BirthClock {

    /** Ticks between two beats, the longest wait between two tries in beats, and how far a player goes to be tried at once. */
    static final int BEAT = 1200, RAREST = 8, MOVED = 500;

    /** Ticks a birth has been due, with somebody on; below 0: none is. */
    private long due = -1;
    private int misses, skip, atX, atZ;

    boolean due() {
        return due >= 0;
    }

    /** Game days it has been due. */
    double days() {
        return Math.max(0, due) / 24000.0;
    }

    /**
     * One beat, with somebody on. {@code dice}: a number from 0 to below 1, a birth falling due below {@code odds}. Returns
     * whether one is due.
     */
    boolean beat(double odds, double dice) {
        if (due >= 0) due += BEAT;
        else if (dice < odds) {
            due = 0;
            misses = skip = 0;
        }
        return due >= 0;
    }

    /** Whether to look for a place round a player here at this beat. */
    boolean tries(int x, int z) {
        if (misses > 0 && Math.hypot(x - atX, z - atZ) < MOVED) {
            if (skip-- > 0) return false;
        } else {
            misses = 0;
        }
        atX = x;
        atZ = z;
        return true;
    }

    /** A look that found no place. */
    void missed() {
        misses = Math.min(misses + 1, 10);
        skip = Math.min(RAREST, 1 << misses) - 1;
    }

    /** Whether no look since it fell due, or since the player went on, has failed. */
    boolean first() {
        return misses == 0;
    }

    /** Whether an ordinary sea will do by now; {@code after}: the days it waits for a volcanic one, 0 for ever. */
    boolean ordinary(double after) {
        return after > 0 && due >= after * 24000;
    }

    /** An island has begun: the clock starts anew. */
    void born() {
        due = -1;
        misses = skip = 0;
    }

    void save(CompoundTag tag) {
        if (due >= 0) tag.putLong("due", due);
    }

    void load(CompoundTag tag) {
        born();
        if (tag.contains("due")) due = Math.max(0, tag.getLong("due"));
    }
}
