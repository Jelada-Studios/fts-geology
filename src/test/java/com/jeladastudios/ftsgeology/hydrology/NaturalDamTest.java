// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How long debris dams hold and how they go (round 409). */
class NaturalDamTest {

    @Test
    void halfAreGoneInAFewDaysAndSomeStandForGood() {
        Random r = new Random(5);
        double[] days = new double[20_000];
        int stand = 0;
        for (int i = 0; i < days.length; i++) {
            days[i] = NaturalDam.days(r.nextDouble(), r.nextGaussian());
            if (Double.isInfinite(days[i])) stand++;
            else assertTrue(days[i] >= NaturalDam.SOONEST && days[i] <= NaturalDam.LATEST);
        }
        assertEquals(NaturalDam.STANDS, stand / (double) days.length, 0.02);
        double[] gone = Arrays.stream(days).filter(d -> !Double.isInfinite(d)).sorted().toArray();
        assertEquals(NaturalDam.MEDIAN, gone[gone.length / 2], 1.5);
    }

    @Test
    void theBreachIsSlowAndThenFast() {
        int height = 10, ticks = 0;
        for (int cut = 0; cut < height; cut++) {
            assertEquals(cut >= 6, NaturalDam.fast(cut, height));
            ticks += NaturalDam.ticksToNext(cut, height);
        }
        assertEquals(6 * NaturalDam.SLOW_TICKS + 4 * NaturalDam.FAST_TICKS, ticks);
        assertFalse(NaturalDam.fast(0, 1));
    }

    @Test
    void theGapIsAboutTwiceAsWideAsHigh() {
        assertEquals(3, 2 * NaturalDam.halfWidth(1) + 1);
        assertEquals(9, 2 * NaturalDam.halfWidth(4) + 1);
    }

    /** A stream three blocks wide and two deep falling a block in three towards greater x. */
    private static int surface(int x) {
        return 100 - Math.floorDiv(x, 3);
    }

    private static final NaturalDam.Water STREAM = (x, z, near) ->
            Math.abs(z) <= 1 && Math.abs(x) <= 80 && Math.abs(surface(x) - near) < 24 ? surface(x) : NaturalDam.NONE;

    /** Mud over the stream from x 0 to 19 and from one z to another, {@code deep} blocks over its water. */
    private static Long2IntOpenHashMap mud(int z0, int z1, int deep) {
        Long2IntOpenHashMap m = new Long2IntOpenHashMap();
        for (int x = 0; x < 20; x++) for (int z = z0; z <= z1; z++) m.put(NaturalDam.key(x, z), surface(x) + deep);
        return m;
    }

    private static NaturalDam.Cut find(Long2IntOpenHashMap tops) {
        LongOpenHashSet bed = new LongOpenHashSet();
        for (long k : tops.keySet()) if (Math.abs(NaturalDam.kz(k)) <= 1) bed.add(k);
        return NaturalDam.find(tops, bed, STREAM, 2);
    }

    @Test
    void longMudDownASteepStreamDamsIt() {
        NaturalDam.Cut c = find(mud(-6, 6, 4));
        assertNotNull(c);
        assertEquals(surface(-1), c.base());
        assertEquals(surface(20), c.below());
        // The highest of the mud on the way is at its upper end.
        assertEquals(surface(0) + 4, c.way().crest());
        assertEquals(20, c.way().path().length);
        assertEquals(0, NaturalDam.kx(c.way().path()[0]));
        assertEquals(-1, NaturalDam.kx(c.seed()));
        assertEquals(20 * 13, c.lobe().size());
        assertTrue(c.river().size() >= 100);
    }

    @Test
    void mudOnOneBankOrTooLowDamsNothing() {
        assertNull(find(mud(-6, 0, 4)), "the stream runs on past it");
        assertNull(find(mud(-6, 6, 1)), "the stream runs over it");
    }

    @Test
    void aNotchIsTheWayOver() {
        Long2IntOpenHashMap m = mud(-6, 6, 6);
        for (int x = 0; x < 20; x++) m.put(NaturalDam.key(x, 5), surface(x) + 3);
        NaturalDam.Cut c = find(m);
        assertNotNull(c);
        // A low way at the side does not help: the water has to get up on the mud's edge in the stream first.
        assertEquals(surface(0) + 6, c.way().crest());
        for (int x = 0; x < 20; x++) m.put(NaturalDam.key(x, 0), surface(x) + 3);
        c = find(m);
        assertNotNull(c);
        assertEquals(surface(0) + 3, c.way().crest());
        for (long k : c.way().path()) assertEquals(0, NaturalDam.kz(k));
    }

    @Test
    void onALevelReachTheLakeLiesUpstream() {
        // Level for thirty blocks to each side of the mud, higher water beyond on the one side and lower on the other.
        NaturalDam.Water level = (x, z, near) -> Math.abs(z) > 1 || Math.abs(x) > 80 ? NaturalDam.NONE : x < -30 ? 101 : x > 50 ? 99 : 100;
        Long2IntOpenHashMap m = new Long2IntOpenHashMap();
        LongOpenHashSet bed = new LongOpenHashSet();
        for (int x = 0; x < 20; x++) {
            for (int z = -6; z <= 6; z++) {
                m.put(NaturalDam.key(x, z), 104);
                if (Math.abs(z) <= 1) bed.add(NaturalDam.key(x, z));
            }
        }
        NaturalDam.Cut c = NaturalDam.find(m, bed, level, 2);
        assertNotNull(c);
        assertEquals(-1, NaturalDam.kx(c.seed()));
        assertEquals(104, c.way().crest());
    }
}
