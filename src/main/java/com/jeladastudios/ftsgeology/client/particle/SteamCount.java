// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import java.util.Arrays;

/**
 * How many lava steam billows are alive on this client (round 395), for their cap, pure. A billow is counted from its
 * birth to the game tick it is due to die, in a ring of 512 ticks (a billow lives under that; 128 before round 399's
 * longer-lived puffs), so the count heals
 * itself: a billow the particle engine dropped early, or one lost with the level, is gone from the count once its
 * time is up, and a jump in game time (another level, a time command) clears it. A small step back is none (round 406):
 * the server's time packet sets the client's clock back by a tick or a few every second, and each cleared the count, so
 * the cap held nothing.
 */
public final class SteamCount {

    /** Ticks the ring holds; a billow's life must be shorter. */
    public static final int RING = 512;

    /** A step back in game time shorter than this is the server's correction: waited out, not a jump. */
    public static final int BACK = 100;

    private final int[] dying = new int[RING];
    private long seen = Long.MIN_VALUE;
    private int live;

    /** Counts a billow born at {@code now} that lives {@code lifetime} ticks (1 to {@link #RING} - 1). */
    public void add(long now, int lifetime) {
        advance(now);
        int life = Math.max(1, Math.min(RING - 1, lifetime));
        // From the newest tick seen: a place already passed would come round again a whole ring later.
        dying[(int) ((Math.max(now, seen) + life) & (RING - 1))]++;
        live++;
    }

    /** The billows alive at {@code now}. */
    public int live(long now) {
        advance(now);
        return live;
    }

    private void advance(long now) {
        if (seen != Long.MIN_VALUE && now < seen && seen - now < BACK) return;
        if (seen == Long.MIN_VALUE || now < seen || now - seen >= RING) {
            Arrays.fill(dying, 0);
            live = 0;
            seen = now;
            return;
        }
        while (seen < now) {
            seen++;
            int i = (int) (seen & (RING - 1));
            live -= dying[i];
            dying[i] = 0;
        }
    }
}
