// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The inside of a sleeping crater (CRATER_DOMES): what stands on its crust and how its wall is roughened. */
class CraterFloorTest {

    /** Many craters of one size, spread over a world. */
    private static CraterFloor.Shape crater(int i, int poolR, int depth) {
        return CraterFloor.of(4610 + i * 977, 2343 - i * 1319, poolR, depth);
    }

    @Test
    void theSameCraterIsTheSameEveryTime() {
        CraterFloor.Shape a = crater(3, 12, 14), b = crater(3, 12, 14);
        assertEquals(a, b);
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                assertEquals(CraterFloor.rise(a, dx, dz), CraterFloor.rise(b, dx, dz));
                assertEquals(CraterFloor.kind(a, dx, dz), CraterFloor.kind(b, dx, dz));
                assertEquals(CraterFloor.rough(a, dx, dz, 26), CraterFloor.rough(b, dx, dz, 26));
            }
        }
    }

    @Test
    void nothingStandsPastTheShoreOrOverTheRim() {
        for (int i = 0; i < 60; i++) {
            int poolR = 2 + i % 15, depth = 3 + i % 12;
            CraterFloor.Shape s = crater(i, poolR, depth);
            for (int dx = -poolR - 4; dx <= poolR + 4; dx++) {
                for (int dz = -poolR - 4; dz <= poolR + 4; dz++) {
                    int rise = CraterFloor.rise(s, dx, dz);
                    assertTrue(rise >= 0 && rise <= Math.max(1, depth - CraterFloor.RIM_CLEAR), "rise " + rise + " in a funnel " + depth + " deep");
                    assertTrue(rise <= s.highest(), "over the height the core clears");
                    if (!CraterFloor.inLake(s, dx, dz)) assertEquals(0, rise);
                    if (rise == 0) assertEquals(CraterFloor.FLOOR, CraterFloor.kind(s, dx, dz));
                }
            }
        }
    }

    @Test
    void theFloorLiesInRisesAndFlats() {
        // The complaint it answers: a floor level from wall to wall. And the one after it: no single mound of rock in
        // its middle. Over many craters a good part of the floor is bare, a good part raised, at several heights, and
        // the raised ground is low.
        long bare = 0, raised = 0;
        int[] heights = new int[10];
        for (int i = 0; i < 80; i++) {
            CraterFloor.Shape s = crater(i, 8 + i % 26, 10 + i % 9);
            int own = 0;
            for (int dx = -s.poolR(); dx <= s.poolR(); dx++) {
                for (int dz = -s.poolR(); dz <= s.poolR(); dz++) {
                    if (dx * dx + dz * dz > s.poolR() * s.poolR()) continue;
                    int r = CraterFloor.rise(s, dx, dz);
                    assertTrue(r <= s.highest(), "a rise " + r + " high");
                    if (CraterFloor.kind(s, dx, dz) == CraterFloor.RISE) assertTrue(r <= CraterFloor.RISE_TALLEST, "a rise " + r + " high");
                    heights[r]++;
                    if (r == 0) {
                        bare++;
                        own++;
                    } else raised++;
                }
            }
            assertTrue(own >= 6, "no bare crust left for a fumarole: " + own);
            // Every crater of any size has both: none all flat, none raised whole.
            int cells = 0, up = 0;
            for (int dx = -s.poolR(); dx <= s.poolR(); dx++) {
                for (int dz = -s.poolR(); dz <= s.poolR(); dz++) {
                    if (dx * dx + dz * dz > s.poolR() * s.poolR()) continue;
                    cells++;
                    if (CraterFloor.rise(s, dx, dz) >= 2) up++;
                }
            }
            if (s.poolR() >= 12) {
                assertTrue(up >= cells * 0.06, "crater " + i + " all but flat: " + up + " of " + cells);
                assertTrue(own >= cells * 0.2, "crater " + i + " all but raised: " + own + " bare of " + cells);
            }
        }
        double share = bare / (double) (bare + raised);
        assertTrue(share > 0.3 && share < 0.75, "bare share " + share);
        assertTrue(heights[1] > 0 && heights[2] > 0 && heights[3] > 0, "the floor at one height only");
    }

    @Test
    void nothingIsStackedPastTheWallsFootOrOverTheRim() {
        int most = 0;
        for (int i = 0; i < 4000; i++) {
            // A sleeping shield's lobed floor, looked over in a square as DormantCrater.shapeRow does.
            int r = 8 + i % 40, depth = 4 + i % 4;
            CraterFloor.Shape s = CraterFloor.lobed(i * 977 - 34524, i * 631 - 11250, r, 0.1, i * 0.7, 0.05, i * 1.3, depth);
            int reach = (int) Math.ceil(s.reach()) + 2;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int up = CraterFloor.apron(s, dx, dz);
                    assertTrue(up <= depth, "over the rim: " + up + " of " + depth);
                    if (Math.hypot(dx, dz) > s.edgeAt(dx, dz) + 4.0) assertEquals(0, up);
                    most = Math.max(most, up);
                }
            }
        }
        assertTrue(most > 0);
    }

    @Test
    void theWallClimbsFromTheLakeAsASlope() {
        // The complaint it answers: the descent into the crater too sharp, a sheer face round the lake. One block out
        // the wall may stand a few blocks over the crust and no more; it climbs with the distance on every bearing;
        // and over most of the way round it is gentler than one block up a block out.
        int gentle = 0, steep = 0;
        for (int i = 0; i < 40; i++) {
            CraterFloor.Shape s = crater(i, 10 + i % 24, 12 + i % 8);
            for (int a = 0; a < 72; a++) {
                double ang = a * Math.PI / 36;
                int last = 0;
                for (int out = 1; out <= 14; out++) {
                    double d = s.poolR() + 1.0 + out;
                    int cap = CraterFloor.cap(s, (int) Math.round(Math.cos(ang) * d), (int) Math.round(Math.sin(ang) * d));
                    assertTrue(cap >= 1 && cap < 60, "cap " + cap);
                    // Noise and rounding may take a block or two back, never the climb.
                    assertTrue(cap >= last - 3, "the slope falls away from " + last + " to " + cap);
                    last = Math.max(last, cap);
                    if (out == 1) assertTrue(cap <= CraterFloor.TALUS_TALLEST + 6, "a face " + cap + " high at the shore");
                    if (out == 10) {
                        if (cap <= CraterFloor.TALUS_TALLEST + 12) gentle++;
                        else steep++;
                    }
                }
            }
            // The lake itself has no wall to cut.
            assertEquals(Integer.MAX_VALUE, CraterFloor.cap(s, 0, 0));
            // Fallen rock banked against the wall outside the lake: none on the lake, always under the slope's line.
            assertEquals(0, CraterFloor.apron(s, 0, 0));
            assertEquals(0, CraterFloor.apron(s, s.poolR(), 0));
            for (int out = 3; out <= 9; out++) {
                int ap = CraterFloor.apron(s, s.poolR() + out, 0);
                assertTrue(ap >= 0 && ap < CraterFloor.cap(s, s.poolR() + out, 0), "apron " + ap);
            }
            assertEquals(Integer.MAX_VALUE, CraterFloor.cap(s, s.poolR() / 2, 0));
            // Where the funnel's wall wanders inside the lake's circle it is held to the height of the slope's foot.
            int shore = CraterFloor.cap(s, s.poolR(), 0);
            assertTrue(shore >= 1 && shore <= CraterFloor.TALUS_TALLEST + 4, "a wall " + shore + " high inside the shore");
        }
        assertTrue(gentle > 4 * steep, gentle + " gentle, " + steep + " steep");
    }

    @Test
    void aRoundFloorIsTheOneItAlwaysWas() {
        // CRATER_LAKES gave the floor an outline of its own; a stratovolcano's stays the circle it was, to the block.
        for (int i = 0; i < 30; i++) {
            int poolR = 2 + i % 20;
            CraterFloor.Shape s = crater(i, poolR, 6 + i % 9);
            assertTrue(!s.lobed());
            assertEquals(poolR + 1.0, s.edge(1.234));
            for (int dx = -poolR - 3; dx <= poolR + 3; dx++) {
                for (int dz = -poolR - 3; dz <= poolR + 3; dz++) {
                    assertEquals(dx * dx + dz * dz <= (poolR + 1) * (poolR + 1), CraterFloor.inLake(s, dx, dz));
                }
            }
        }
    }

    @Test
    void aSleepingShieldsOrCalderasPitIsThreeToSixDeep() {
        int[] seen = new int[CraterFloor.PIT_DEEPEST + 1];
        for (int i = 0; i < 400; i++) {
            int d = CraterFloor.pitDepth(1000 + i * 7919, -4000 + i * 104729);
            assertTrue(d >= CraterFloor.PIT_SHALLOWEST && d <= CraterFloor.PIT_DEEPEST, "a pit " + d + " deep");
            assertEquals(d, CraterFloor.pitDepth(1000 + i * 7919, -4000 + i * 104729));
            seen[d]++;
        }
        for (int d = CraterFloor.PIT_SHALLOWEST; d <= CraterFloor.PIT_DEEPEST; d++) assertTrue(seen[d] > 40, "depth " + d + " seen " + seen[d]);
    }

    @Test
    void aShieldsPitFollowsItsLakesLobes() {
        for (int i = 0; i < 30; i++) {
            int radius = 8 + i % 25, depth = CraterFloor.PIT_SHALLOWEST + 1 + i % 4;
            double p2 = i * 0.71, p5 = i * 1.93;
            CraterFloor.Shape s = CraterFloor.lobed(5000 + i * 331, 700 - i * 977, radius, 0.38, p2, 0.20, p5, depth);
            int reach = (int) Math.ceil(s.reach()) + 3;
            assertTrue(s.reach() >= radius * 1.57);
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    double ang = Math.atan2(dz, dx), d = Math.hypot(dx, dz);
                    // The lake's own outline, as VolcanoSummit.carveLavaLake cuts it.
                    double rr = radius * (1.0 + 0.38 * Math.sin(2 * ang + p2) + 0.20 * Math.sin(5 * ang + p5));
                    if (d <= rr - 1e-6) assertTrue(CraterFloor.inLake(s, dx, dz), "a cell of the lake off its floor");
                    if (d > rr + 1e-6) assertTrue(!CraterFloor.inLake(s, dx, dz), "a cell of the wall on the floor");
                    int rise = CraterFloor.rise(s, dx, dz);
                    assertTrue(rise >= 0 && rise <= Math.max(1, depth - CraterFloor.RIM_CLEAR), "rise " + rise + " in a pit " + depth + " deep");
                    if (!CraterFloor.inLake(s, dx, dz)) assertEquals(0, rise);
                    int cap = CraterFloor.cap(s, dx, dz);
                    assertTrue(cap >= 1, "the wall cut to the floor");
                    if (d < 0.75 * s.edge(ang)) assertEquals(Integer.MAX_VALUE, cap);
                }
            }
        }
    }

    @Test
    void aCalderasPitCoversItsPool() {
        for (int i = 0; i < 30; i++) {
            double lakeR = 3.2 + i * 0.37;
            CraterFloor.Shape s = CraterFloor.ring(-900 + i * 613, 300 + i * 271, lakeR, 5);
            int r = (int) Math.ceil(lakeR) + 3;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    double d = Math.hypot(dx, dz);
                    if (d <= lakeR + 1.0) assertTrue(CraterFloor.inLake(s, dx, dz), "the pool off its pit's floor at " + d);
                    else assertTrue(!CraterFloor.inLake(s, dx, dz));
                }
            }
        }
    }

    @Test
    void theWallIsRoughenedAndTheLakeAndTheFlankAreNot() {
        int up = 0, down = 0;
        for (int i = 0; i < 20; i++) {
            CraterFloor.Shape s = crater(i, 16, 14);
            double rimR = 30 * 1.18;
            for (int dx = -45; dx <= 45; dx++) {
                for (int dz = -45; dz <= 45; dz++) {
                    int by = CraterFloor.rough(s, dx, dz, rimR);
                    double d = Math.hypot(dx, dz);
                    assertTrue(Math.abs(by) <= CraterFloor.ROUGH);
                    if (d <= s.poolR() + 2 || d >= rimR + 3) assertEquals(0, by, "moved at " + d);
                    if (by > 0) up++;
                    if (by < 0) down++;
                }
            }
        }
        // Both ways, in about equal measure: a roughening, not a lift or a cut.
        assertTrue(up > 2000 && down > 2000, up + " up, " + down + " down");
        assertTrue(Math.abs(up - down) < 0.35 * (up + down));
    }
}
