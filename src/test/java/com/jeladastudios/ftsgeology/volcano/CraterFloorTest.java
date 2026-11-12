package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The floor of a sleeping crater (CRATER_DOMES): what stands on its crust, from its place and size alone. */
class CraterFloorTest {

    /** Many craters of one size, spread over a world. */
    private static CraterFloor.Shape crater(int i, int poolR, int depth) {
        return CraterFloor.of(4610 + i * 977, 2343 - i * 1319, poolR, depth);
    }

    @Test
    void theSameCraterIsTheSameEveryTime() {
        CraterFloor.Shape a = crater(3, 12, 14), b = crater(3, 12, 14);
        assertEquals(a, b);
        for (int dx = -13; dx <= 13; dx++) {
            for (int dz = -13; dz <= 13; dz++) {
                assertEquals(CraterFloor.rise(a, dx, dz), CraterFloor.rise(b, dx, dz));
                assertEquals(CraterFloor.kind(a, dx, dz), CraterFloor.kind(b, dx, dz));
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
    void mostLargeCratersHoldADomeAndSmallOnesNone() {
        int domes = 0;
        for (int i = 0; i < 400; i++) if (crater(i, 12, 14).dome()) domes++;
        assertTrue(domes > 400 * (CraterFloor.DOME_SHARE - 10) / 100 && domes < 400 * (CraterFloor.DOME_SHARE + 10) / 100, domes + " domes of 400");
        for (int i = 0; i < 50; i++) assertFalse(crater(i, CraterFloor.DOME_ROOM - 1, 5).dome());
    }

    @Test
    void aDomeStandsInsideTheLakeAndIsSteep() {
        int seen = 0;
        for (int i = 0; i < 200 && seen < 40; i++) {
            CraterFloor.Shape s = crater(i, 14, 16);
            if (!s.dome()) continue;
            seen++;
            assertTrue(Math.hypot(s.ox(), s.oz()) + s.domeR() <= s.poolR(), "the dome reaches the wall");
            int mx = (int) Math.round(s.ox()), mz = (int) Math.round(s.oz());
            int middle = CraterFloor.rise(s, mx, mz);
            assertTrue(middle >= s.domeH() - 2, "a dome " + middle + " high planned " + s.domeH());
            assertEquals(CraterFloor.DOME, CraterFloor.kind(s, mx, mz));
            // Half way out it still stands at most of its height: a mound with a steep side, not a cone.
            int half = (int) Math.round(s.domeR() * 0.5), sum = 0;
            int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] w : ways) sum += CraterFloor.rise(s, mx + w[0] * half, mz + w[1] * half);
            assertTrue(sum / 4.0 >= s.domeH() * 0.55, "half way out " + sum / 4.0 + " of " + s.domeH());
        }
        assertTrue(seen >= 20);
    }

    @Test
    void theFloorIsNotLevel() {
        // The complaint it answers: a floor level from wall to wall. Every crater has ground at two heights at least,
        // and keeps bare crust for its fumaroles to stand on.
        for (int i = 0; i < 80; i++) {
            CraterFloor.Shape s = crater(i, 6 + i % 11, 8 + i % 8);
            int bare = 0, raised = 0;
            for (int dx = -s.poolR(); dx <= s.poolR(); dx++) {
                for (int dz = -s.poolR(); dz <= s.poolR(); dz++) {
                    if (dx * dx + dz * dz > s.poolR() * s.poolR()) continue;
                    if (CraterFloor.rise(s, dx, dz) == 0) bare++;
                    else raised++;
                }
            }
            assertTrue(raised > 0, "a level floor");
            assertTrue(bare >= 6, "no bare crust left: " + bare);
        }
    }
}
