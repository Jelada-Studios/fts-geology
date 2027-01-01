// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.util.ValueNoise;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The altitude belts' shift by the ground's faces (BELT_FACES): its pure parts, and that old worlds have none. */
class BeltShiftTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void aFaceTurnedToTheSunIsWarmerAndTheOneBehindItAsMuchColder() {
        // The ground rising a block a block to the north (gz -1) falls to the south: a south face.
        assertEquals(BeltShift.SUN * BeltShift.SUN_Z, BeltShift.sunward(0, -1), 1e-9);
        assertEquals(-BeltShift.SUN * BeltShift.SUN_Z, BeltShift.sunward(0, 1), 1e-9);
        // Rising to the east it falls to the west: a west face, a little to the sun's side.
        assertEquals(BeltShift.SUN * -BeltShift.SUN_X, BeltShift.sunward(1, 0), 1e-9);
        assertTrue(BeltShift.sunward(1, 0) > 0);
        assertEquals(0.0, BeltShift.sunward(0, 0), 0.0);
    }

    @Test
    void theSunwardShiftIsOddAndBounded() {
        Random r = new Random(295);
        for (int i = 0; i < 1000; i++) {
            double gx = r.nextDouble() * 6 - 3, gz = r.nextDouble() * 6 - 3;
            assertEquals(BeltShift.sunward(gx, gz), -BeltShift.sunward(-gx, -gz), 1e-12);
            assertTrue(Math.abs(BeltShift.sunward(gx, gz)) <= BeltShift.SUN * Math.hypot(BeltShift.SUN_X, BeltShift.SUN_Z) + 1e-12);
        }
    }

    @Test
    void aGentleShoulderGetsItsShare() {
        double ten = Math.tan(Math.toRadians(10));
        assertEquals(BeltShift.SUN * BeltShift.SUN_Z * ten / BeltShift.SUN_SLOPE, BeltShift.sunward(0, -ten), 1e-9);
        assertTrue(BeltShift.sunward(0, -ten) < BeltShift.sunward(0, -1));
    }

    @Test
    void flatGroundHasNoShiftAFaceItsFullOneAChuteLosesARibGains() {
        assertEquals(0.0, BeltShift.nodeShift(100, 100, 100, 100, 100), 0.0);
        int s = BeltShift.SPACING;
        // 45 degrees, falling south (north higher) and falling north: opposite and equal.
        double south = BeltShift.nodeShift(300, 300, 300, 300 - s, 300 + s);
        double north = BeltShift.nodeShift(300, 300, 300, 300 + s, 300 - s);
        assertEquals(BeltShift.SUN * BeltShift.SUN_Z, south, 1e-9);
        assertEquals(-south, north, 1e-9);
        // A hollow six blocks deep and a rib six blocks proud, on level ground.
        double chute = BeltShift.nodeShift(100, 106, 106, 106, 106), rib = BeltShift.nodeShift(100, 94, 94, 94, 94);
        assertEquals(-BeltShift.GULLY * Math.tanh(6 / BeltShift.GULLY_DEPTH), chute, 1e-9);
        assertEquals(-chute, rib, 1e-9);
        assertTrue(Math.abs(BeltShift.nodeShift(0, 4000, -4000, 9000, -9000)) <= BeltShift.FACE_MOST);
        assertTrue(Math.abs(BeltShift.nodeShift(0, 500, 500, 500, 500)) <= BeltShift.FACE_MOST);
    }

    @Test
    void roundAConeTheFacesCancel() {
        // A cone 300 high: its south side gains, its north side loses, and a ring round it sums to little (what is left
        // is the cone's own roundness, a rib all the way round: a tenth of a degree).
        int s = BeltShift.SPACING;
        java.util.function.DoubleBinaryOperator h = (x, z) -> Math.max(0, 300 - Math.hypot(x, z));
        java.util.function.DoubleBinaryOperator shift = (x, z) -> BeltShift.nodeShift(h.applyAsDouble(x, z),
                h.applyAsDouble(x + s, z), h.applyAsDouble(x - s, z), h.applyAsDouble(x, z + s), h.applyAsDouble(x, z - s));
        assertTrue(shift.applyAsDouble(0, 96) > 0.5);
        assertTrue(shift.applyAsDouble(0, -96) < -0.5);
        double sum = 0;
        for (int k = 0; k < 64; k++) {
            double a = k * Math.PI * 2 / 64;
            sum += shift.applyAsDouble(160 * Math.cos(a), 160 * Math.sin(a));
        }
        assertTrue(Math.abs(sum) < 0.15 * 64, "sum " + sum);
    }

    @Test
    void theWanderIsCentredSmallAndSmooth() {
        double sum = 0, most = 0, step = 0;
        int n = 0;
        for (int x = -30000; x <= 30000; x += 37) {
            for (int z = -30000; z <= 30000; z += 2311) {
                double w = BeltShift.wander(x, z);
                sum += w;
                most = Math.max(most, Math.abs(w));
                step = Math.max(step, Math.abs(BeltShift.wander(x + 1, z) - w));
                n++;
            }
        }
        assertTrue(Math.abs(sum / n) < 0.05, "mean " + sum / n);
        assertTrue(most <= BeltShift.WANDER_LONG + BeltShift.WANDER_MID + BeltShift.WANDER_SHORT + 1e-9);
        // The line moves less than a block a block from the wander (0.065 degrees a block at ten metres a block).
        assertTrue(step <= 0.065, "step " + step);
    }

    @Test
    void anOldWorldKeepsTheOldWaverToTheLastBit() {
        Random r = new Random(90);
        // A world of the revision before, and one that left this change out of a later one.
        for (int revision : new int[]{WorldgenRevision.BELT_FACES - 1, 60}) {
            WorldgenRevision.setForTests(revision);
            for (int i = 0; i < 1000; i++) {
                int x = r.nextInt(200000) - 100000, z = r.nextInt(200000) - 100000;
                double old = 0.9 * ValueNoise.noise(x + 7919, z - 3571, 56.0) + 0.35 * ValueNoise.noise(x - 211, z + 1009, 14.0);
                assertEquals(0.0, BeltShift.at(x, z), 0.0);
                assertEquals(0.0, BeltShift.faceAt(x, z), 0.0);
                assertTrue(old == AltitudeBelts.waver(x, z), "waver at " + x + " " + z);
            }
        }
    }

    @Test
    void theRevisionIsTheNewestAndAnOlderWorldLacksIt() {
        assertTrue(WorldgenRevision.CURRENT >= WorldgenRevision.BELT_FACES);
        WorldgenRevision.setForTests(WorldgenRevision.BELT_FACES - 1);
        assertTrue(!WorldgenRevision.has(WorldgenRevision.BELT_FACES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.BELT_FACES));
    }
}
