// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CompositeSlotsTest {

    @Test
    void slotPointStaysInsideItsCellAwayFromTheEdges() {
        for (long seed : new long[] {12345L, 424242L, -7L}) {
            for (int cx = -6; cx <= 6; cx++) {
                for (int cz = -6; cz <= 6; cz++) {
                    int[] p = CompositeSlots.slot(seed, cx, cz);
                    int lx = p[0] - cx * CompositeSlots.SLOT_CELL, lz = p[1] - cz * CompositeSlots.SLOT_CELL;
                    assertTrue(lx >= CompositeSlots.SLOT_EDGE && lx < CompositeSlots.SLOT_CELL - CompositeSlots.SLOT_EDGE);
                    assertTrue(lz >= CompositeSlots.SLOT_EDGE && lz < CompositeSlots.SLOT_CELL - CompositeSlots.SLOT_EDGE);
                    assertEquals(cx, CompositeSlots.cellOf(p[0]));
                    assertEquals(cz, CompositeSlots.cellOf(p[1]));
                }
            }
        }
    }

    @Test
    void neighbouringSlotsAreNeverCloserThanTwiceTheEdge() {
        long seed = 12345L;
        for (int cx = -8; cx <= 8; cx++) {
            for (int cz = -8; cz <= 8; cz++) {
                int[] p = CompositeSlots.slot(seed, cx, cz);
                int[] q = CompositeSlots.slot(seed, cx + 1, cz);
                int[] r = CompositeSlots.slot(seed, cx, cz + 1);
                assertTrue(Math.hypot(q[0] - p[0], q[1] - p[1]) >= 2 * CompositeSlots.SLOT_EDGE);
                assertTrue(Math.hypot(r[0] - p[0], r[1] - p[1]) >= 2 * CompositeSlots.SLOT_EDGE);
            }
        }
    }

    @Test
    void chanceGrowsWithHeatUpToTheShare() {
        assertEquals(0, CompositeSlots.chance(0), 1e-12);
        assertEquals(0, CompositeSlots.chance(-1), 1e-12);
        assertEquals(0, CompositeSlots.chance(Double.NaN), 1e-12);
        assertEquals(CompositeSlots.SLOT_SHARE * 0.5, CompositeSlots.chance(CompositeSlots.FIT_FULL / 2), 1e-12);
        assertEquals(CompositeSlots.SLOT_SHARE, CompositeSlots.chance(CompositeSlots.FIT_FULL), 1e-12);
        assertEquals(CompositeSlots.SLOT_SHARE, CompositeSlots.chance(1.0), 1e-12);
    }

    @Test
    void coldGroundUsesNoSlot() {
        for (int cx = -5; cx <= 5; cx++) {
            for (int cz = -5; cz <= 5; cz++) {
                assertFalse(CompositeSlots.kept(99L, cx, cz, (x, z) -> 0));
            }
        }
    }

    @Test
    void usedShareMatchesTheChanceOnHotGround() {
        int used = 0, n = 0;
        for (int cx = -60; cx < 60; cx++) {
            for (int cz = -60; cz < 60; cz++) {
                n++;
                if (CompositeSlots.used(777L, cx, cz, (x, z) -> 1.0)) used++;
            }
        }
        assertEquals(CompositeSlots.SLOT_SHARE, used / (double) n, 0.02);
    }

    @Test
    void noBasinHoldsMoreThanTheCap() {
        for (long seed : new long[] {12345L, 424242L, 1L, 2L, 3L}) {
            List<int[]> kept = new ArrayList<>();
            for (int cx = -15; cx <= 15; cx++) {
                for (int cz = -15; cz <= 15; cz++) {
                    if (CompositeSlots.kept(seed, cx, cz, (x, z) -> 1.0)) kept.add(CompositeSlots.slot(seed, cx, cz));
                }
            }
            assertTrue(kept.size() > 100);
            // No four kept cones are all within one basin's span of each other.
            double b = CompositeSlots.BASIN;
            int k = kept.size();
            for (int i = 0; i < k; i++) {
                List<int[]> close = new ArrayList<>();
                for (int j = 0; j < k; j++) {
                    if (j != i && dist(kept.get(i), kept.get(j)) <= b) close.add(kept.get(j));
                }
                for (int a = 0; a < close.size(); a++) {
                    for (int c = a + 1; c < close.size(); c++) {
                        if (dist(close.get(a), close.get(c)) > b) continue;
                        for (int d = c + 1; d < close.size(); d++) {
                            assertFalse(dist(close.get(a), close.get(d)) <= b && dist(close.get(c), close.get(d)) <= b,
                                    "four kept slots in one basin");
                        }
                    }
                }
            }
        }
    }

    @Test
    void sameAnswerEveryTime() {
        for (int cx = -4; cx <= 4; cx++) {
            for (int cz = -4; cz <= 4; cz++) {
                assertEquals(CompositeSlots.kept(5L, cx, cz, (x, z) -> 0.4), CompositeSlots.kept(5L, cx, cz, (x, z) -> 0.4));
            }
        }
    }

    @Test
    void aboutHalfTheSlotsRollQuietAndTheRollIsTheSeeds() {
        int[] count = new int[VolcanoActivity.values().length];
        int n = 0;
        for (int cx = -60; cx < 60; cx++) {
            for (int cz = -60; cz < 60; cz++) {
                VolcanoActivity a = CompositeSlots.activity(12345L, cx, cz);
                assertEquals(a, CompositeSlots.activity(12345L, cx, cz));
                count[a.ordinal()]++;
                n++;
            }
        }
        assertEquals(CompositeSlots.LIVE_SHARE, count[VolcanoActivity.ACTIVE.ordinal()] / (double) n, 0.03);
        assertEquals(CompositeSlots.DORMANT_SHARE, count[VolcanoActivity.DORMANT.ordinal()] / (double) n, 0.03);
        assertEquals(1 - CompositeSlots.LIVE_SHARE - CompositeSlots.DORMANT_SHARE,
                count[VolcanoActivity.EXTINCT.ordinal()] / (double) n, 0.03);
    }

    @Test
    void activityRollIsApartFromTheSlotsOtherDice() {
        // Its own salt: the quiet cones are not the low-priority or the first-used slots.
        int same = 0, n = 0;
        for (int cx = -40; cx < 40; cx++) {
            for (int cz = -40; cz < 40; cz++) {
                boolean quiet = CompositeSlots.activity(99L, cx, cz) != VolcanoActivity.ACTIVE;
                boolean low = CompositeSlots.priority(99L, cx, cz) < 0.5;
                if (quiet == low) same++;
                n++;
            }
        }
        assertEquals(0.5, same / (double) n, 0.05);
    }

    @Test
    void onlyAStratovolcanoKeepsAQuietRoll() {
        for (VolcanoActivity a : VolcanoActivity.values()) {
            assertEquals(a, CompositeSlots.forType(a, VolcanoType.STRATOVOLCANO));
            for (VolcanoType t : VolcanoType.values()) {
                if (t != VolcanoType.STRATOVOLCANO) assertEquals(VolcanoActivity.ACTIVE, CompositeSlots.forType(a, t));
            }
        }
    }

    private static double dist(int[] a, int[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    @Test
    void nearestFindsTheClosestAcceptedSlotPointWithinTheRings() {
        int rings = 4;
        for (long seed : new long[] {12345L, 424242L, -7L}) {
            for (int trial = 0; trial < 30; trial++) {
                int x = (int) ((CompositeSlots.hash01(seed, trial, 1, 99L) - 0.5) * 20000);
                int z = (int) ((CompositeSlots.hash01(seed, trial, 2, 99L) - 0.5) * 20000);
                // About one cell in six accepted, by a die of its own.
                final long s = seed;
                CompositeSlots.CellTest test = (cx, cz) -> CompositeSlots.hash01(s, cx, cz, 7L) < 0.17;
                int[] got = CompositeSlots.nearest(seed, x, z, rings, test);
                // By brute force over every cell of the rings.
                int ci = CompositeSlots.cellOf(x), cj = CompositeSlots.cellOf(z);
                int[] want = null;
                double best = Double.MAX_VALUE;
                for (int i = ci - rings; i <= ci + rings; i++) {
                    for (int j = cj - rings; j <= cj + rings; j++) {
                        if (!test.accept(i, j)) continue;
                        int[] p = CompositeSlots.slot(seed, i, j);
                        double d = Math.hypot(p[0] - x, p[1] - z);
                        if (d < best) {
                            best = d;
                            want = new int[] {i, j};
                        }
                    }
                }
                if (want == null) {
                    assertEquals(null, got);
                } else {
                    assertTrue(got != null, "found");
                    int[] a = CompositeSlots.slot(seed, got[0], got[1]);
                    assertEquals(best, Math.hypot(a[0] - x, a[1] - z), 1e-9, "the nearest point");
                }
            }
        }
    }

    @Test
    void nearestAsksNothingPastTheRingsAndNoneWhenAllRefuse() {
        List<int[]> asked = new ArrayList<>();
        int[] got = CompositeSlots.nearest(5L, 100, -100, 2, (cx, cz) -> {
            asked.add(new int[] {cx, cz});
            return false;
        });
        assertEquals(null, got);
        assertEquals(25, asked.size(), "every cell of two rings once");
        for (int[] c : asked) assertTrue(Math.abs(c[0]) <= 2 && Math.abs(c[1] + 1) <= 2, "inside the rings");
    }

    @Test
    void theActivityFilterTakesItsOwnOrAnyWithoutOne() {
        for (VolcanoActivity have : VolcanoActivity.values()) {
            assertTrue(CompositeSlots.wanted(null, have));
            for (VolcanoActivity want : VolcanoActivity.values()) {
                assertEquals(want == have, CompositeSlots.wanted(want, have));
            }
        }
    }
}
