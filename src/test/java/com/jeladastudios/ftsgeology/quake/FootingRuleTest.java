// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The footing rule on the experiment's own house template and on a few hand-made columns: the floor never counts. */
class FootingRuleTest {

    /** The template's cells for a variant, as the rule reads them (concrete and the isolators are footing, wood is not). */
    private static int cell(ExperimentPlan.Variant v, int dx, int dy, int dz) {
        HouseTemplate.Kind k = HouseTemplate.kind(v, dx, dy, dz);
        return switch (k) {
            case KEEP -> dy <= 0 ? FootingRule.GROUND : FootingRule.OPEN;
            case AIR, WATER -> FootingRule.OPEN;
            case STONE, SAND, MUD -> FootingRule.GROUND;
            case FOOTING -> FootingRule.FOOTING;
            case ISOLATOR -> FootingRule.FOOTING;
            case FLOOR, WALL, CORNER, ROOF -> v.material() == ExperimentPlan.Material.CONCRETE ? FootingRule.FOOTING : FootingRule.BUILT;
        };
    }

    /** The natural ground's top in a column: the highest natural block under the built ones, read from the top. */
    private static int ground(ExperimentPlan.Variant v, int dx, int dz) {
        for (int dy = HouseTemplate.CLEAR_TOP; dy >= -HouseTemplate.SOIL; dy--) {
            if (cell(v, dx, dy, dz) == FootingRule.GROUND) return dy;
        }
        throw new AssertionError("no ground");
    }

    /** The footing under one column of the template house, blocks. */
    private static int depth(ExperimentPlan.Variant v, int x, int z) {
        int g = ground(v, x, z);
        int top = FootingRule.span((dx, y, dz) -> cell(v, x + dx, y, z + dz), g)[1];
        int n = 0;
        for (int y = g + 1; y < top; y++) {
            // As Structural counts them: an isolator is not footing.
            if (cell(v, x, y, z) == FootingRule.FOOTING && HouseTemplate.kind(v, x, y, z) != HouseTemplate.Kind.ISOLATOR) n++;
        }
        return n;
    }

    /** Every column of the house reads the same footing depth. */
    private static void allColumns(ExperimentPlan.Variant v, int want) {
        for (int x = -HouseTemplate.HALF; x <= HouseTemplate.HALF; x++) {
            for (int z = -HouseTemplate.HALF; z <= HouseTemplate.HALF; z++) {
                assertEquals(want, depth(v, x, z), v + " at " + x + "," + z);
            }
        }
    }

    @Test
    void everyFootingReadsItsDepthOnBothGroundsWithAndWithoutIsolators() {
        for (ExperimentPlan.Material mat : ExperimentPlan.Material.values()) {
            for (ExperimentPlan.Soil soil : ExperimentPlan.Soil.values()) {
                for (boolean iso : new boolean[]{false, true}) {
                    for (int f = 0; f <= ExperimentPlan.MOST_FOOTING; f++) {
                        ExperimentPlan.Variant v = new ExperimentPlan.Variant(mat, f, iso, soil);
                        allColumns(v, f);
                        // No block of footing or isolator stands on water: a pocket under the house lies under mud.
                        for (int x = -HouseTemplate.HALF; x <= HouseTemplate.HALF; x++) {
                            for (int z = -HouseTemplate.HALF; z <= HouseTemplate.HALF; z++) {
                                for (int dy = 0; dy > -HouseTemplate.SOIL; dy--) {
                                    HouseTemplate.Kind k = HouseTemplate.kind(v, x, dy, z);
                                    if (k == HouseTemplate.Kind.FOOTING || k == HouseTemplate.Kind.ISOLATOR) {
                                        assertNotEquals(HouseTemplate.Kind.WATER, HouseTemplate.kind(v, x, dy - 1, z),
                                                v + " " + x + "," + dy + "," + z);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void liquefiableGroundKeepsItsPocketsUnderEveryFooting() {
        for (int f = 0; f <= ExperimentPlan.MOST_FOOTING; f++) {
            ExperimentPlan.Variant v = new ExperimentPlan.Variant(ExperimentPlan.Material.CONCRETE, f, false, ExperimentPlan.Soil.LIQUEFIABLE);
            int water = 0;
            for (int x = -HouseTemplate.PATCH; x <= HouseTemplate.PATCH; x++) {
                for (int z = -HouseTemplate.PATCH; z <= HouseTemplate.PATCH; z++) {
                    for (int dy = 0; dy > -HouseTemplate.SOIL; dy--) {
                        if (HouseTemplate.kind(v, x, dy, z) == HouseTemplate.Kind.WATER) {
                            water++;
                            assertEquals(HouseTemplate.Kind.MUD, HouseTemplate.kind(v, x, dy + 1, z));
                        }
                    }
                }
            }
            assertEquals(9, water, "footing " + f);
        }
    }

    /** A column from a string, bottom up: g ground, f footing, b other built, o open; its neighbours from another. */
    private static FootingRule.Cells columns(String own, String side, String far) {
        return (dx, y, dz) -> {
            String s = dx == 0 && dz == 0 ? own : Math.abs(dx) + Math.abs(dz) == 1 ? side : far;
            char c = y < 0 ? 'g' : y < s.length() ? s.charAt(y) : 'o';
            return switch (c) {
                case 'g' -> FootingRule.GROUND;
                case 'f' -> FootingRule.FOOTING;
                case 'b' -> FootingRule.BUILT;
                case 'u' -> FootingRule.UNKNOWN;
                default -> FootingRule.OPEN;
            };
        };
    }

    @Test
    void aSlabLaidFlushIsTheFloor() {
        // A slab in the ground's top layer, open air over it, the ground round it: the floor, not a footing.
        int[] span = FootingRule.span(columns("gf", "gf", "gg"), 0);
        assertEquals(1, span[1], "nothing over the ground counts");
        // A buried pillar under a block of earth: all of it in the ground.
        span = FootingRule.span(columns("gfffg", "ggggg", "ggggg"), 0);
        assertEquals(4, span[1]);
        // Under a wooden floor the whole buried run counts.
        span = FootingRule.span(columns("gfffb", "gfffb", "gfffb"), 0);
        assertEquals(4, span[1]);
        // A block not known beside the run: not shown to stand in the ground.
        span = FootingRule.span(columns("gfff", "gfuf", "gggg"), 0);
        assertEquals(2, span[0]);
        assertEquals(2, span[1]);
    }

    /** A flush concrete raft 15 by 15, three deep, with a stair hole to a cellar in one corner, open air over it. */
    private static int raft(int x, int y, int z) {
        if (y <= 0) return FootingRule.GROUND;
        boolean in = Math.abs(x) <= 7 && Math.abs(z) <= 7;
        boolean hole = (x == 5 || x == 6) && (z == 5 || z == 6);
        if (y <= 3) return in ? (hole ? FootingRule.OPEN : FootingRule.FOOTING) : FootingRule.GROUND;
        return FootingRule.OPEN;
    }

    @Test
    void aStairHoleLeavesTheBuriedLayersCounted() {
        // In the hole's row, not beside it: the top layer is the floor, the two under it are footing.
        int[] span = FootingRule.span((dx, y, dz) -> raft(5 + dx, y, dz), 0);
        assertEquals(3, span[1]);
        span = FootingRule.span((dx, y, dz) -> raft(dx, y, 6 + dz), 0);
        assertEquals(3, span[1]);
        // The middle of the raft, far from every edge: the same.
        span = FootingRule.span((dx, y, dz) -> raft(dx, y, dz), 0);
        assertEquals(3, span[1]);
    }

    /**
     * The rule as it was at 16f48f6c (the floor searched down through every layer, 32 blocks each way along each), for
     * the cost measurement only.
     */
    private static int oldTop(FootingRule.Cells c, int ground) {
        int end = ground + 1;
        for (; end <= ground + FootingRule.REACH; end++) {
            int k = c.at(0, end, 0);
            if ((k != FootingRule.FOOTING && k != FootingRule.BUILT) || !FootingRule.buried(c, end)) break;
        }
        int lowest = Integer.MIN_VALUE;
        for (int y = end; y > ground; y--) {
            int k = c.at(0, y, 0);
            if (k == FootingRule.GROUND || k != FootingRule.OPEN && !oldOutOfGround(c, y)) break;
            lowest = y;
        }
        int top = end;
        if (lowest != Integer.MIN_VALUE) top = c.at(0, lowest, 0) == FootingRule.OPEN ? lowest - 1 : lowest;
        return Math.min(top, end);
    }

    private static boolean oldOutOfGround(FootingRule.Cells c, int y) {
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        boolean ground = false;
        for (int[] d : sides) {
            for (int i = 1; i <= 32; i++) {
                int k = c.at(d[0] * i, y, d[1] * i);
                if (k == FootingRule.OPEN) return true;
                if (k == FootingRule.GROUND) {
                    ground = true;
                    break;
                }
            }
        }
        return !ground;
    }

    /** A 40 by 40 concrete raft three deep laid flush, a stone house on it: the scene of the cost measurement. */
    private static int hall(int x, int y, int z) {
        if (y <= 0) return FootingRule.GROUND;
        boolean in = Math.abs(x) <= 20 && Math.abs(z) <= 20;
        if (y <= 3) return in ? FootingRule.FOOTING : FootingRule.GROUND;
        boolean wall = in && (Math.abs(x) == 20 || Math.abs(z) == 20);
        return wall && y <= 8 ? FootingRule.BUILT : FootingRule.OPEN;
    }

    /**
     * A block read as the server reads one: the state, then whether it is built (the placed set, the structure boxes,
     * the worked and fixture checks), taken here as some four hundred steps of arithmetic, so the timing has weight.
     */
    private static int slowHall(int x, int y, int z) {
        int k = hall(x, y, z);
        long h = x * 31L + y * 17L + z;
        for (int i = 0; i < 400; i++) h = h * 6364136223846793005L + 1442695040888963407L;
        return h == 42 ? -1 : k;
    }

    /** One chunk's footing readings, twice (the shaking, then the structural reading), the old way: reads, nanoseconds. */
    private static long[] oldChunk() {
        long[] reads = new long[1];
        long t0 = System.nanoTime();
        for (int pass = 0; pass < 2; pass++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    int cx = x, cz = z;
                    oldTop((dx, y, dz) -> {
                        reads[0]++;
                        return slowHall(cx + dx, y, cz + dz);
                    }, 0);
                }
            }
        }
        return new long[]{reads[0], System.nanoTime() - t0};
    }

    /** The same now: each block read once for the chunk's pass and kept for both readings. */
    private static long[] newChunk() {
        long[] reads = new long[1];
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap kept = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        kept.defaultReturnValue(-1);
        long t0 = System.nanoTime();
        for (int pass = 0; pass < 2; pass++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    int cx = x, cz = z;
                    int[] span = FootingRule.span((dx, y, dz) -> {
                        long key = net.minecraft.core.BlockPos.asLong(cx + dx, y, cz + dz);
                        int k = kept.get(key);
                        if (k < 0) {
                            reads[0]++;
                            k = slowHall(cx + dx, y, cz + dz);
                            kept.put(key, k);
                        }
                        return k;
                    }, 0);
                    assertEquals(3, span[1]);
                }
            }
        }
        return new long[]{reads[0], System.nanoTime() - t0};
    }

    @Test
    void theRuleReadsEachBlockOncePerChunk() {
        // Warmed up first; the second of each is told.
        oldChunk();
        newChunk();
        long[] before = oldChunk(), after = newChunk();
        System.out.println("FOOTING COST reads per chunk before " + before[0] + " after " + after[0]
                + "; us before " + before[1] / 1000 + " after " + after[1] / 1000);
        assertTrue(after[0] * 10 < before[0], before[0] + " -> " + after[0]);
    }
}
