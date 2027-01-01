// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** A narrow stream of lava is shown open from end to end, not in pieces (round 422). */
class StreamShowTest {

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    private static double hash(int x, int z, long s) {
        long q = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ s * 31;
        q ^= q >>> 31;
        q *= 0xBF58476D1CE4E5B9L;
        q ^= q >>> 29;
        return (q & 0xFFFFFF) / (double) 0x1000000;
    }

    private static double noise(int x, int z, int cell, long s) {
        int ix = Math.floorDiv(x, cell), iz = Math.floorDiv(z, cell);
        double tx = (x - ix * cell) / (double) cell, tz = (z - iz * cell) / (double) cell;
        return (hash(ix, iz, s) * (1 - tx) + hash(ix + 1, iz, s) * tx) * (1 - tz)
                + (hash(ix, iz + 1, s) * (1 - tx) + hash(ix + 1, iz + 1, s) * tx) * tz;
    }

    /** A flow down the blocks of an island's flank, gullied: its live cells' bits after half an hour, by column. */
    private static Map<Long, Integer> flank(double q, Map<Long, Integer> ways) {
        LavaGround g = (x, z) -> {
            double r = Math.hypot(x, z);
            return r > 70 ? Double.NaN : 10 * Math.floor(40 - 0.42 * r + 5 * noise(x, z, 14, 5) + 1.5 * noise(x, z, 5, 6));
        };
        LavaGrid m = new LavaGrid(LavaType.BASALT, Rheology.of(LavaType.BASALT), g, new LavaSettings(), 5L);
        m.setEffusion(new EffusionCurve(q, 600, 3 * 3600, 9 * 3600));
        m.addVent(0, 0);
        m.advance(1800);
        Map<Long, Integer> bits = new HashMap<>();
        m.visitLive((x, z, h, solid, crust, b) -> bits.put(key(x, z), b));
        m.visitField((x, z, h, deposit, crust, b, first, out, dir) -> ways.put(key(x, z), dir));
        return bits;
    }

    private static boolean margin(Map<Long, Integer> bits, int x, int z) {
        for (int d = 0; d < 8; d += 2) if (!bits.containsKey(key(x + LavaGrid.DX[d], z + LavaGrid.DZ[d]))) return true;
        return false;
    }

    /** The columns shown open, by the rule as it was ({@code carried} false) or as it is. */
    private static Set<Long> open(Map<Long, Integer> bits, boolean carried) {
        Set<Long> out = new HashSet<>();
        bits.forEach((k, b) -> {
            int x = (int) (k >> 32), z = (int) (long) k;
            boolean edge = margin(bits, x, z), inner = false;
            for (int d = 0; d < 8; d += 2) {
                int nx = x + LavaGrid.DX[d], nz = z + LavaGrid.DZ[d];
                inner |= bits.containsKey(key(nx, nz)) && !margin(bits, nx, nz);
            }
            int by = carried ? ShowRule.OPEN_BITS : LavaGrid.BIT_TORN | LavaGrid.BIT_CHANNEL;
            boolean levee = edge && inner && !(carried && (b & LavaGrid.BIT_CARRIED) != 0);
            boolean asleep = (b & LavaGrid.BIT_ASLEEP) != 0 && !(carried && (b & LavaGrid.BIT_CARRIED) != 0);
            if (ShowRule.live(asleep, (b & by) != 0, edge, levee, 1.0, 0.04, 0.25, -1) == ShowRule.OPEN) out.add(k);
        });
        return out;
    }

    /** How many pieces the open lava lies in, joined side to side, and the columns of the biggest. */
    private static int[] pieces(Set<Long> open) {
        Set<Long> left = new HashSet<>(open);
        int n = 0, most = 0;
        while (!left.isEmpty()) {
            ArrayDeque<Long> line = new ArrayDeque<>();
            long first = left.iterator().next();
            left.remove(first);
            line.add(first);
            int size = 0;
            while (!line.isEmpty()) {
                long k = line.poll();
                size++;
                for (int d = 0; d < 8; d += 2) {
                    long to = key((int) (k >> 32) + LavaGrid.DX[d], (int) k + LavaGrid.DZ[d]);
                    if (left.remove(to)) line.add(to);
                }
            }
            n++;
            most = Math.max(most, size);
        }
        return new int[]{n, most};
    }

    @Test
    void aNarrowStreamIsNotInPieces() {
        for (double q : new double[]{30, 100}) {
            Map<Long, Integer> bits = flank(q, new HashMap<>());
            int[] was = pieces(open(bits, false)), is = pieces(open(bits, true));
            System.out.printf("STREAMS %.0f m3/s: %d pieces, biggest %d; were %d, %d%n", q, is[0], is[1], was[0], was[1]);
            assertTrue(is[0] * 2 <= was[0], is[0] + " pieces against " + was[0]);
            assertTrue(is[1] > was[1], "the biggest " + is[1] + " against " + was[1]);
        }
    }

    @Test
    void openLavaPouringAslantHasAnOpenCorner() {
        Map<Long, Integer> ways = new HashMap<>(), bits = flank(30, ways);
        int torn = LavaGrid.BIT_TORN | LavaGrid.BIT_CHANNEL, pairs = 0;
        for (long k : bits.keySet()) {
            int way = ways.getOrDefault(k, -1), x = (int) (k >> 32), z = (int) k;
            if (way < 0 || (way & 1) == 0 || (bits.get(k) & torn) == 0) continue;
            int bx = x + LavaGrid.DX[way], bz = z + LavaGrid.DZ[way];
            if ((bits.getOrDefault(key(bx, bz), 0) & torn) == 0) continue;
            Integer one = bits.get(key(bx, z)), other = bits.get(key(x, bz));
            if (one == null && other == null) continue;
            pairs++;
            assertTrue((((one == null ? 0 : one) | (other == null ? 0 : other)) & ShowRule.OPEN_BITS) != 0,
                    "no corner between " + x + "," + z + " and " + bx + "," + bz);
        }
        assertTrue(pairs > 20, "pairs aslant: " + pairs);
    }

    @Test
    void aWideSheetKeepsItsCrustedEdge() {
        // Down an even slope: every column at the edge of the sheet that has an inner one beside it, and is not the
        // stream's head or foot, is crusted now as it was.
        LavaGrid m = new LavaGrid(LavaType.BASALT, Rheology.of(LavaType.BASALT), (x, z) -> -3.0 * x, new LavaSettings(), 5L);
        m.setEffusion(new EffusionCurve(400, 600, 3 * 3600, 9 * 3600));
        for (int z = -6; z <= 6; z++) m.addVent(0, z);
        m.advance(5400);
        Map<Long, Integer> bits = new HashMap<>();
        m.visitLive((x, z, h, solid, crust, b) -> bits.put(key(x, z), b));
        Set<Long> was = open(bits, false), is = open(bits, true);
        int edge = 0, opened = 0;
        for (long k : bits.keySet()) {
            if (!margin(bits, (int) (k >> 32), (int) k) || was.contains(k)) continue;
            edge++;
            if (is.contains(k)) opened++;
        }
        System.out.printf("SHEET %d live, %d crusted at the edge, %d of them open now%n", bits.size(), edge, opened);
        assertTrue(edge > 50, "a sheet with an edge: " + edge);
        assertTrue(opened * 20 <= edge, opened + " of " + edge + " edge columns opened");
    }

    @Test
    void theRuleKnowsTheBit() {
        assertEquals(0, ShowRule.OPEN_BITS & (LavaGrid.BIT_ASLEEP | LavaGrid.BIT_VENT | LavaGrid.BIT_AA | LavaGrid.BIT_LEVEE));
        assertTrue((ShowRule.OPEN_BITS & LavaGrid.BIT_CARRIED) != 0);
    }
}
