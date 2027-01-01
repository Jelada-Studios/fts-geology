// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.worldgen.tree.FloorPlan.Thing;
import com.jeladastudios.ftsgeology.worldgen.tree.FloorPlan.Timber;
import com.jeladastudios.ftsgeology.worldgen.tree.FloorPlan.Wood;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FloorPlanTest {

    /** Rolling hills, up to about one block in three, with a stream every ninety blocks. */
    private static final class Hills implements FloorPlan.Land {
        final Wood wood;
        final double steep;
        final boolean giants;

        Hills(Wood wood, double steep, boolean giants) {
            this.wood = wood;
            this.steep = steep;
            this.giants = giants;
        }

        public int top(int x, int z) {
            return (int) Math.floor(100 + steep * (14 * Math.sin(x / 23.0) + 11 * Math.cos(z / 19.0 + x / 61.0)));
        }

        public Wood wood(int x, int z) {
            return wood;
        }

        public double damp(int x, int z) {
            return 0.8;
        }

        public Timber timber(int x, int z, double roll) {
            return Timber.SPRUCE;
        }

        public boolean giants(int x, int z) {
            return giants;
        }

        public boolean free(int x, int z) {
            return true;
        }

        public boolean open(int x, int z) {
            return Math.floorMod(x, 90) > 4;
        }
    }

    private static final int SIDE = 60;

    private interface Look {
        void at(int cx, int cz, Thing t);
    }

    private static void each(FloorPlan.Land land, double share, Look look) {
        for (int cx = 0; cx < SIDE; cx++) {
            for (int cz = 0; cz < SIDE; cz++) {
                for (Thing t : FloorPlan.cell(12345L, cx, cz, share, land)) look.at(cx, cz, t);
            }
        }
    }

    @Test
    void theSameSquareAlwaysHoldsTheSame() {
        Hills land = new Hills(Wood.DAMP, 1, false);
        for (int c = 0; c < 200; c++) {
            Thing[] a = FloorPlan.cell(7, c, -c, 1, land), b = FloorPlan.cell(7, c, -c, 1, new Hills(Wood.DAMP, 1, false));
            assertEquals(a.length, b.length);
            for (int i = 0; i < a.length; i++) {
                assertArrayEquals(a[i].x, b[i].x);
                assertArrayEquals(a[i].y, b[i].y);
                assertArrayEquals(a[i].z, b[i].z);
                assertArrayEquals(a[i].part, b[i].part);
                assertArrayEquals(a[i].over, b[i].over);
            }
        }
    }

    @Test
    void nothingReachesPastTheNextSquare() {
        for (boolean giants : new boolean[] {false, true}) {
            each(new Hills(Wood.DAMP, 1, giants), 2, (cx, cz, t) -> {
                assertTrue(t.minX >= cx * 16 - FloorPlan.REACH && t.maxX <= cx * 16 + 15 + FloorPlan.REACH, t.minX + " " + t.maxX);
                assertTrue(t.minZ >= cz * 16 - FloorPlan.REACH && t.maxZ <= cz * 16 + 15 + FloorPlan.REACH);
            });
        }
    }

    @Test
    void nothingFloatsAndNothingIsInTheGroundOrTheStream() {
        for (double steep : new double[] {0.3, 1, 1.8}) {
            for (boolean giants : new boolean[] {false, true}) {
                Hills land = new Hills(Wood.DAMP, steep, giants);
                each(land, 2, (cx, cz, t) -> {
                    Set<String> own = new HashSet<>();
                    for (int i = 0; i < t.x.length; i++) assertTrue(own.add(t.x[i] + "," + t.y[i] + "," + t.z[i]), "a block twice");
                    boolean stands = false;
                    for (int i = 0; i < t.x.length; i++) {
                        int g = land.top(t.x[i], t.z[i]);
                        assertEquals(g, t.ground[i]);
                        assertTrue(t.y[i] > g, "in the ground");
                        assertTrue(land.open(t.x[i], t.z[i]), "in the stream");
                        boolean held = t.y[i] == g + 1 || own.contains(t.x[i] + "," + (t.y[i] - 1) + "," + t.z[i]);
                        stands |= held;
                        // A log bridges one block of a dip and no more; a stone and a stump stand on the ground.
                        if (!held) assertTrue(t.y[i] == g + 2 && t.part[i] != FloorPlan.LOG_Y && !t.stones(), "floats at " + t.x[i] + " " + t.z[i]);
                    }
                    assertTrue(stands);
                });
            }
        }
    }

    @Test
    void everyPieceOfALogLiesOnTheGroundSomewhere() {
        Hills land = new Hills(Wood.MIXED, 1.4, false);
        each(land, 2, (cx, cz, t) -> {
            if (t.stones()) return;
            Set<Long> logs = new HashSet<>();
            Map<Long, Integer> at = new HashMap<>();
            for (int i = 0; i < t.x.length; i++) at.put(key(t.x[i], t.y[i], t.z[i]), i);
            for (int i = 0; i < t.x.length; i++) {
                if (!logs.add(key(t.x[i], t.y[i], t.z[i]))) continue;
                // One piece, by its touching faces.
                java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
                todo.add(i);
                boolean held = false;
                while (!todo.isEmpty()) {
                    int k = todo.poll();
                    held |= t.y[k] == t.ground[k] + 1;
                    int[][] by = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                    for (int[] d : by) {
                        long n = key(t.x[k] + d[0], t.y[k] + d[1], t.z[k] + d[2]);
                        Integer j = at.get(n);
                        if (j != null && logs.add(n)) todo.add(j);
                    }
                }
                assertTrue(held, "a piece in the air at " + t.x[i] + " " + t.z[i]);
            }
        });
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0xFFFFFFL) << 40 | ((long) z & 0xFFFFFFL) << 16 | y & 0xFFFFL;
    }

    @Test
    void dampWoodsAreRichAndDryOnesLight() {
        double[] logs = new double[Wood.values().length];
        for (Wood w : Wood.values()) {
            int[] n = new int[2];
            each(new Hills(w, 0.5, false), 1, (cx, cz, t) -> n[t.stones() ? 1 : 0]++);
            logs[w.ordinal()] = n[0] / (double) (SIDE * SIDE);
            // Near what the wood asks for; the ground and a neighbour in the way take some.
            assertTrue(logs[w.ordinal()] < 1.25 * (w.logs + w.stumps) && logs[w.ordinal()] > 0.55 * (w.logs + w.stumps), w + " " + logs[w.ordinal()]);
        }
        assertTrue(logs[Wood.DAMP.ordinal()] > 2 * logs[Wood.DRY.ordinal()]);
        assertTrue(logs[Wood.AUTUMN.ordinal()] > logs[Wood.DRY.ordinal()] && logs[Wood.AUTUMN.ordinal()] < logs[Wood.DAMP.ordinal()]);
    }

    @Test
    void theyLieAnyhow() {
        // Both ways, of many lengths, in heaps and with bare stretches between.
        int[] way = new int[2], sizes = new int[40], squares = new int[SIDE * SIDE];
        each(new Hills(Wood.DAMP, 0.5, false), 1, (cx, cz, t) -> {
            squares[cx * SIDE + cz]++;
            if (t.stones() || t.part[0] == FloorPlan.LOG_Y) return;
            way[t.part[0] == FloorPlan.LOG_X ? 0 : 1]++;
            sizes[Math.min(39, t.x.length)]++;
        });
        assertTrue(way[0] > 0.3 * (way[0] + way[1]) && way[1] > 0.3 * (way[0] + way[1]), Arrays.toString(way));
        assertTrue(Arrays.stream(sizes).filter(n -> n > 40).count() >= 5, Arrays.toString(sizes));
        long none = Arrays.stream(squares).filter(n -> n == 0).count(), many = Arrays.stream(squares).filter(n -> n >= 4).count();
        assertTrue(none > SIDE * SIDE / 6 && many > SIDE * SIDE / 25, none + " " + many);
    }

    @Test
    void aStiffLogRests() {
        assertEquals(11, rest(10, 10, 10, 10));
        // Over a dip of one block, not of two.
        assertEquals(11, rest(10, 9, 9, 10));
        assertEquals(Integer.MIN_VALUE, rest(10, 8, 8, 10));
        // On a step it would tip: it runs into the bank instead.
        assertEquals(10, rest(10, 9, 9, 9, 9));
        // Down a slope it does not lie.
        assertEquals(Integer.MIN_VALUE, rest(13, 12, 11, 10, 9));
    }

    @Test
    void whatLosesItsHoldIsNotLaid() {
        int[] seen = new int[1];
        each(new Hills(Wood.MIXED, 1.4, false), 2, (cx, cz, t) -> {
            boolean[] refused = new boolean[t.x.length];
            boolean bridge = false;
            for (int i = 0; i < refused.length; i++) {
                refused[i] = t.y[i] == t.ground[i] + 1;
                bridge |= !refused[i];
            }
            if (!bridge) return;
            seen[0]++;
            t.drop(refused);
            for (boolean r : refused) assertTrue(r, "left in the air");
        });
        assertTrue(seen[0] > 20);
    }

    @Test
    void aSoftLogFollowsTheSlope() {
        assertArrayEquals(new int[] {14, 14, 13, 13, 13, 12, 12}, FloorPlan.follow(new int[] {13, 13, 12, 12, 12, 11, 11}));
        // Over a hole of one block; not down a stair, nor over a cliff.
        assertArrayEquals(new int[] {11, 11, 11, 11, 12}, FloorPlan.follow(new int[] {10, 10, 9, 10, 11}));
        assertEquals(null, FloorPlan.follow(new int[] {13, 13, 12, 11, 10, 10}));
        assertEquals(null, FloorPlan.follow(new int[] {13, 13, 11, 11, 11}));
    }

    private static int rest(int... tops) {
        return FloorPlan.rest(tops, tops);
    }

    @Test
    void theGroundsSharesAreWhatIsAskedFor() {
        for (double share : new double[] {0.1, 0.24, 0.4}) {
            int over = 0, n = 0;
            for (int x = 0; x < 1200; x++) {
                for (int z = 0; z < 600; z++) {
                    n++;
                    if (ForestFloor.patch(99, x, z, 5, 17) > ForestFloor.line(share)) over++;
                }
            }
            assertEquals(share, over / (double) n, 0.045, "share " + share);
        }
    }

    @Test
    void aChunksPatchesAreTheCountrys() {
        for (int x0 : new int[] {-48, 0, 4592}) {
            for (int size : new int[] {11, 13, 17}) {
                ForestFloor.Patch p = new ForestFloor.Patch(99, x0, -32, 5, size);
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) assertEquals(ForestFloor.patch(99, x0 + dx, dz - 32, 5, size), p.at(dx, dz), 1e-12);
                }
            }
        }
    }

    @Test
    void aDryCountryHasNoDampWood() {
        assertEquals(Wood.DAMP, ForestFloor.wood(Wood.DAMP, 0.3));
        assertEquals(Wood.MIXED, ForestFloor.wood(Wood.DAMP, -0.2));
        assertEquals(Wood.DRY, ForestFloor.wood(Wood.DAMP, -0.6));
        assertEquals(Wood.DRY, ForestFloor.wood(Wood.DRY, 0.6));
        assertTrue(ForestFloor.damp(Wood.DAMP, 0.4) > 0.9 && ForestFloor.damp(Wood.DRY, -0.5) < 0.05);
    }

    @Test
    void aPatchOfThreeBlocksIsNone() {
        int wide = 16 + 2 * ForestFloor.RIM, at = (5 + ForestFloor.RIM) * wide + 5 + ForestFloor.RIM;
        byte[] in = new byte[wide * wide];
        int[] queue = new int[wide * wide];
        in[at] = in[at + 1] = in[at + wide + 2] = 1;
        assertFalse(ForestFloor.wideEnough(in, 5, 5, queue, new int[wide * wide]));
        in[at + 3 * wide + 3] = 1;
        assertFalse(ForestFloor.wideEnough(in, 5, 5, queue, new int[wide * wide]));
        in[at + 2 * wide + 3] = 1;
        assertTrue(ForestFloor.wideEnough(in, 5, 5, queue, new int[wide * wide]));
        // Over the edge of the chunk it goes on.
        in = new byte[wide * wide];
        for (int k = 0; k < 4; k++) in[ForestFloor.RIM * wide + k] = 1;
        assertTrue(ForestFloor.wideEnough(in, 0, 0, queue, new int[wide * wide]));
    }
}
