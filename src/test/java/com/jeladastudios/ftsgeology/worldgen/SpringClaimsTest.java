package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Spaced hot springs (SPRING_SPACING): the seed's sites, rolls and ranks, and the claim that keeps two pools apart. */
class SpringClaimsTest {

    private static final long SEED = 987654321L;

    @Test
    void sitesKeepToTheMiddleTwelveAndRepeat() {
        for (int cx = -40; cx <= 40; cx++) {
            for (int cz = -40; cz <= 40; cz++) {
                int[] s = SpringClaims.site(SEED, cx, cz);
                assertArrayEquals(s, SpringClaims.site(SEED, cx, cz));
                int lx = s[0] - cx * 16, lz = s[1] - cz * 16;
                assertTrue(lx >= 2 && lx <= 13 && lz >= 2 && lz <= 13, cx + "," + cz + ": " + lx + "," + lz);
                for (int i = 1; i <= 6; i++) {
                    int[] c = SpringClaims.candidate(SEED, cx, cz, i);
                    assertTrue(c[0] - cx * 16 >= 2 && c[0] - cx * 16 <= 13 && c[1] - cz * 16 >= 2 && c[1] - cz * 16 <= 13);
                }
            }
        }
        // Another seed, another place.
        int differ = 0;
        for (int cx = 0; cx < 50; cx++) {
            if (!java.util.Arrays.equals(SpringClaims.site(SEED, cx, 3), SpringClaims.site(SEED + 1, cx, 3))) differ++;
        }
        assertTrue(differ > 40, "differ " + differ);
    }

    @Test
    void rollsRanksAndStagesRepeatAndSpread() {
        int n = 0, under = 0, two = 0, three = 0, four = 0, basinThree = 0;
        for (int cx = -100; cx < 100; cx++) {
            for (int cz = -100; cz < 100; cz++) {
                double r = SpringClaims.roll(SEED, cx, cz);
                assertEquals(r, SpringClaims.roll(SEED, cx, cz));
                assertEquals(SpringClaims.prio(SEED, cx, cz), SpringClaims.prio(SEED, cx, cz));
                assertTrue(r >= 0 && r < 1);
                n++;
                if (r < 0.3) under++;
                int s = SpringClaims.stage(SEED, cx, cz);
                if (s == 2) two++;
                else if (s == 3) three++;
                else if (s == 4) four++;
                int b = SpringClaims.basinStage(SEED, cx, cz);
                assertTrue(b == 2 || b == 3);
                if (b == 3) basinThree++;
            }
        }
        assertEquals(0.3, under / (double) n, 0.01);
        assertEquals(n, two + three + four);
        assertEquals(0.3, two / (double) n, 0.01);
        assertEquals(0.4, three / (double) n, 0.01);
        assertEquals(0.3, four / (double) n, 0.01);
        assertEquals(0.2, basinThree / (double) n, 0.01);
        assertNotEquals(SpringClaims.roll(SEED, 5, 5), SpringClaims.roll(SEED, 5, 6));
    }

    @Test
    void gapsAreTheTwoReachesAndAMargin() {
        assertEquals(8, SpringClaims.reach(2));
        assertEquals(16, SpringClaims.reach(3));
        assertEquals(24, SpringClaims.reach(4));
        assertEquals(20, SpringClaims.minGap(2));
        assertEquals(36, SpringClaims.minGap(3));
        assertEquals(52, SpringClaims.minGap(4));
        assertEquals(SpringClaims.gap(2, 4), SpringClaims.gap(4, 2));
        for (int s = 1; s <= HotSpringShape.MAX_STAGE; s++) {
            assertEquals(2 * (HotSpringSites.crackClearance(s) + SpringForm.apronReach(s)) + 4, SpringClaims.minGap(s));
        }
    }

    @Test
    void theScanReachesPastTheWidestGap() {
        // Two sites SCAN + 1 chunks apart are at least this far apart, so no neighbour further off can touch.
        int nearest = (SpringClaims.SCAN + 1) * 16 - (SpringClaims.SITE_SPAN - 1);
        assertTrue(nearest > SpringClaims.minGap(HotSpringShape.MAX_STAGE), "nearest " + nearest);
    }

    @Test
    void aNeighboursWaterIsPastAPoolsOwnReach() {
        // A neighbour kept a gap off has its water no nearer than the gap less its own edge: past what a pool takes for its own.
        for (int s = 1; s <= HotSpringShape.MAX_STAGE; s++) {
            assertTrue(SpringForm.ownReach(s, false) < SpringClaims.minGap(s) - HotSpringSites.crackClearance(s), "stage " + s);
            assertTrue(SpringForm.ownReach(s, true) <= SpringForm.ownReach(s, false));
        }
        // Growing, the water of the stage before is still its own: its widest edge is within the reach.
        for (int s = 2; s <= HotSpringShape.MAX_STAGE; s++) {
            assertTrue(SpringForm.ownReach(s, true) >= HotSpringShape.radiusFor(s - 1) * 1.34);
        }
    }

    /** Chunks of a test's own: rolls and sites given, everything else rolled over the chance. */
    private static final class Given implements SpringClaims.Chunks {
        final Map<Long, Double> rolls = new HashMap<>();
        final Map<Long, int[]> sites = new HashMap<>();
        final int stage;

        Given(int stage) {
            this.stage = stage;
        }

        static long key(int cx, int cz) {
            return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        }

        @Override public double roll(int cx, int cz) { return rolls.getOrDefault(key(cx, cz), 0.99); }
        @Override public long prio(int cx, int cz) { return SpringClaims.prio(SEED, cx, cz); }
        @Override public int[] site(int cx, int cz) {
            int[] s = sites.get(key(cx, cz));
            return s != null ? s : new int[]{cx * 16 + 8, cz * 16 + 8};
        }
        @Override public int stage(int cx, int cz) { return stage; }
    }

    @Test
    void ofTwoThatTouchExactlyOneIsBuilt() {
        Given g = new Given(3);
        g.sites.put(Given.key(0, 0), new int[]{13, 8});
        g.sites.put(Given.key(1, 0), new int[]{18, 8});
        g.rolls.put(Given.key(0, 0), 0.10);
        g.rolls.put(Given.key(1, 0), 0.20);
        assertTrue(SpringClaims.touch(g, 0, 0, 1, 0));
        assertTrue(SpringClaims.claims(0, 0, 0.3, g));
        assertFalse(SpringClaims.claims(1, 0, 0.3, g));
        // The rolls the other way round, the other one.
        g.rolls.put(Given.key(0, 0), 0.20);
        g.rolls.put(Given.key(1, 0), 0.10);
        assertFalse(SpringClaims.claims(0, 0, 0.3, g));
        assertTrue(SpringClaims.claims(1, 0, 0.3, g));
        // Equal rolls: the rank decides, still exactly one.
        g.rolls.put(Given.key(0, 0), 0.15);
        g.rolls.put(Given.key(1, 0), 0.15);
        assertTrue(SpringClaims.claims(0, 0, 0.3, g) ^ SpringClaims.claims(1, 0, 0.3, g));
        // Far enough apart, both.
        g.sites.put(Given.key(1, 0), new int[]{13 + SpringClaims.minGap(3), 8});
        g.rolls.put(Given.key(1, 0), 0.10);
        assertFalse(SpringClaims.touch(g, 0, 0, 1, 0));
        assertTrue(SpringClaims.claims(0, 0, 0.3, g));
        assertTrue(SpringClaims.claims(1, 0, 0.3, g));
    }

    @Test
    void aNeighbourWithALowerChanceStillKeepsTheOtherOff() {
        // The chunk with the lower roll has the lower chance where it stands: of the two, one only, whichever chance each has.
        Given g = new Given(4);
        g.sites.put(Given.key(0, 0), new int[]{13, 8});
        g.sites.put(Given.key(1, 0), new int[]{18, 8});
        g.rolls.put(Given.key(0, 0), 0.05);
        g.rolls.put(Given.key(1, 0), 0.08);
        boolean a = SpringClaims.claims(0, 0, 0.06, g), b = SpringClaims.claims(1, 0, 0.30, g);
        assertTrue(a && !b);
        // And where the first's chance is under its roll it is not built, and the second gives way all the same.
        assertFalse(SpringClaims.claims(0, 0, 0.04, g));
        assertFalse(SpringClaims.claims(1, 0, 0.30, g));
    }

    @Test
    void noTwoBuiltSpringsTouchWhateverTheChancesAndOrder() {
        SpringClaims.Chunks c = SpringClaims.seeded(SEED);
        int half = 30;
        // Chances that change from chunk to chunk, as they do at a basin's edge.
        java.util.function.BiFunction<Integer, Integer, Double> chance = (cx, cz) ->
                0.02 + 0.6 * com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                        com.jeladastudios.ftsgeology.util.SeedHash.hash(SEED, cx, cz, 0xC4A9CEL));
        Set<Long> forward = new HashSet<>(), backward = new HashSet<>();
        for (int cx = -half; cx <= half; cx++) {
            for (int cz = -half; cz <= half; cz++) {
                if (SpringClaims.claims(cx, cz, chance.apply(cx, cz), c)) forward.add(Given.key(cx, cz));
            }
        }
        for (int cx = half; cx >= -half; cx--) {
            for (int cz = half; cz >= -half; cz--) {
                if (SpringClaims.claims(cx, cz, chance.apply(cx, cz), c)) backward.add(Given.key(cx, cz));
            }
        }
        assertEquals(forward, backward);
        assertTrue(forward.size() > 50, "built " + forward.size());
        for (long k : forward) {
            int ax = (int) (k >> 32), az = (int) k;
            for (int dx = -SpringClaims.SCAN; dx <= SpringClaims.SCAN; dx++) {
                for (int dz = -SpringClaims.SCAN; dz <= SpringClaims.SCAN; dz++) {
                    if ((dx != 0 || dz != 0) && forward.contains(Given.key(ax + dx, az + dz))) {
                        assertFalse(SpringClaims.touch(c, ax, az, ax + dx, az + dz), ax + "," + az + " and " + (ax + dx) + "," + (az + dz));
                    }
                }
            }
        }
    }

    @Test
    void ofAnyTwoChunksExactlyOneGoesFirst() {
        SpringClaims.Chunks c = SpringClaims.seeded(SEED);
        for (int i = 0; i < 200; i++) {
            int ax = i % 17 - 8, az = i / 17 - 6, bx = ax + 1 + i % 3, bz = az - i % 2;
            assertTrue(SpringClaims.before(c, ax, az, bx, bz) ^ SpringClaims.before(c, bx, bz, ax, az));
        }
    }
}
