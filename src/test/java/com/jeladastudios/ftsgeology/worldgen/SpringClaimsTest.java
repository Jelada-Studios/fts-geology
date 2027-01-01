// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
        assertEquals(17, SpringClaims.minGap(2));
        assertEquals(33, SpringClaims.minGap(3));
        assertEquals(49, SpringClaims.minGap(4));
        assertEquals(SpringClaims.gap(2, 4), SpringClaims.gap(4, 2));
        for (int s = 1; s <= HotSpringShape.MAX_STAGE; s++) {
            assertEquals(2 * (HotSpringSites.crackClearance(s) + SpringForm.apronReach(s)) + SpringClaims.MARGIN, SpringClaims.minGap(s));
        }
    }

    @Test
    void theScanReachesPastTheWidestGap() {
        // Two sites SCAN + 1 chunks apart are at least this far apart, so no neighbour further off can touch.
        int nearest = (SpringClaims.SCAN + 1) * 16 - (SpringClaims.SITE_SPAN - 1);
        assertTrue(nearest > SpringClaims.minGap(HotSpringShape.MAX_STAGE), "nearest " + nearest);
        // A site SCAN + 1 chunks from a pool's chunk, wherever the pool stands in it: past the widest system and a pool.
        int widest = SpringClaims.MAX_SYSTEM + SpringClaims.reach(HotSpringShape.MAX_STAGE) + SpringClaims.MARGIN;
        int fromPool = (SpringClaims.SCAN + 1) * 16 + SpringClaims.SITE_FROM - 15;
        assertTrue(fromPool >= widest, "from a pool " + fromPool + ", widest " + widest);
    }

    @Test
    void aSystemsReachKeepsToTheMostAndCoversItsTerraces() {
        // Every site, every stage, with chains: never past the most, never under its own pool's reach.
        for (int cx = -20; cx <= 20; cx++) {
            for (int cz = -20; cz <= 20; cz++) {
                int[] s = SpringClaims.site(SEED, cx, cz);
                for (int stage = 2; stage <= HotSpringShape.MAX_STAGE; stage++) {
                    int r = HotSpringSites.systemReach(SEED, cx, cz, s, stage, true);
                    assertTrue(r <= SpringClaims.MAX_SYSTEM, "reach " + r);
                    assertTrue(r >= SpringClaims.reach(stage));
                    // Unclamped: the farthest terrace's reach fits under the most, so no terrace the held ground lets
                    // stand is cut by the cap.
                    int box = SpringClaims.boxReach(s[0], s[1], cx * 16 - 8, cx * 16 + 23, cz * 16 - 8, cz * 16 + 23);
                    assertTrue(box + SpringClaims.reach(Math.min(3, stage)) <= SpringClaims.MAX_SYSTEM, "box " + box);
                    assertTrue(HotSpringSites.systemReach(SEED, cx, cz, s, stage, false) <= r);
                }
            }
        }
        // A twin's middle is the twin gap off, rounded to a block: inside the reach kept for it.
        int twin = HotSpringSites.twinGap(HotSpringSites.TWIN_STAGE);
        assertEquals(22, twin);
        assertEquals(30, SpringClaims.boxReach(2, 2, -8, 23, -8, 23));
        assertEquals(0, SpringClaims.boxReach(5, 5, 5, 5, 5, 5));
    }

    @Test
    void withNoMoreThanItsPoolTheSystemsClaimIsTheOldOne() {
        // The plain dice keep a system to its pool: the claims come out as they did with the pools alone.
        SpringClaims.Chunks c = SpringClaims.seeded(SEED);
        for (int cx = -15; cx <= 15; cx++) {
            for (int cz = -15; cz <= 15; cz++) {
                assertEquals(SpringClaims.reach(c.stage(cx, cz)), c.systemReach(cx, cz));
                int[] s = c.site(cx, cz);
                assertEquals(SpringClaims.touch(c, cx + 1, cz, cx, cz),
                        SpringClaims.keepsOff(c, cx + 1, cz, s[0], s[1], SpringClaims.reach(c.stage(cx, cz))));
            }
        }
    }

    /** The seed's dice with every system given room for terraces, as outside the basins. */
    private static SpringClaims.Chunks withChains(long seed) {
        SpringClaims.Chunks plain = SpringClaims.seeded(seed);
        return new SpringClaims.Chunks() {
            @Override public double roll(int cx, int cz) { return plain.roll(cx, cz); }
            @Override public long prio(int cx, int cz) { return plain.prio(cx, cz); }
            @Override public int[] site(int cx, int cz) { return plain.site(cx, cz); }
            @Override public int stage(int cx, int cz) { return plain.stage(cx, cz); }
            @Override public int systemReach(int cx, int cz) {
                return HotSpringSites.systemReach(seed, cx, cz, site(cx, cz), stage(cx, cz), true);
            }
        };
    }

    @Test
    void noTerraceOfOneSystemTouchesAPoolOfAnotherWhateverTheOrder() {
        SpringClaims.Chunks c = withChains(SEED);
        int half = 24;
        java.util.function.BiFunction<Integer, Integer, Double> chance = (cx, cz) ->
                0.05 + 0.6 * com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                        com.jeladastudios.ftsgeology.util.SeedHash.hash(SEED, cx, cz, 0xC4A9CEL));
        // Each claimed chunk's pools: its first at the site, then up to three terraces on the held ground, each kept
        // if the claim allows it (a chain ends at the first it does not), drawn from dice of the chunk's own.
        Map<Long, java.util.List<int[]>> pools = new HashMap<>();
        for (int cx = -half; cx <= half; cx++) {
            for (int cz = -half; cz <= half; cz++) {
                if (!SpringClaims.claims(cx, cz, chance.apply(cx, cz), c)) continue;
                java.util.List<int[]> mine = new java.util.ArrayList<>();
                int stage = c.stage(cx, cz);
                mine.add(new int[]{c.site(cx, cz)[0], c.site(cx, cz)[1], stage});
                int chain = Math.min(3, stage);
                for (int i = 1; i <= 3; i++) {
                    long h = com.jeladastudios.ftsgeology.util.SeedHash.hash(SEED, cx, cz, 0x7E44ACEL + i);
                    int px = cx * 16 - 8 + (int) ((h >>> 8) % 32), pz = cz * 16 - 8 + (int) ((h >>> 24) % 32);
                    if (!SpringClaims.allows(c, cx, cz, px, pz, SpringClaims.reach(chain))) break;
                    mine.add(new int[]{px, pz, chain});
                }
                pools.put(Given.key(cx, cz), mine);
            }
        }
        assertTrue(pools.size() > 20, "systems " + pools.size());
        int terraces = 0;
        for (var a : pools.entrySet()) {
            terraces += a.getValue().size() - 1;
            for (var b : pools.entrySet()) {
                if (a.getKey() >= b.getKey()) continue;
                for (int[] p : a.getValue()) {
                    for (int[] q : b.getValue()) {
                        long dx = p[0] - q[0], dz = p[1] - q[1];
                        long g = SpringClaims.reach(p[2]) + SpringClaims.reach(q[2]) + SpringClaims.MARGIN;
                        assertTrue(dx * dx + dz * dz >= g * g, "pools at " + p[0] + "," + p[1] + " and " + q[0] + "," + q[1]);
                    }
                }
            }
        }
        // Some terraces still stand: the rule settles them, it does not forbid them.
        assertTrue(terraces > 10, "terraces " + terraces);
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
