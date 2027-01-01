// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.function.DoubleBinaryOperator;

import static org.junit.jupiter.api.Assertions.*;

class CurrentRunoutTest {

    private static final double SEA = 63;

    private static CurrentRunout.Field field(DoubleBinaryOperator ground) {
        return CurrentRunout.build(0, 0, 0, 1, SEA, ground);
    }

    private static int count(float[] a, double edge) {
        int n = 0;
        for (float v : a) if (v <= edge) n++;
        return n;
    }

    @Test
    void onFlatGroundItIsTheEllipse() {
        CurrentRunout.Field f = field((x, z) -> 100);
        double ax = CalderaTimeline.FRONT_X, az = CalderaTimeline.FRONT_Z;
        // Along both ways and a slant, within a few hundredths of the ellipse's place.
        for (double t : new double[] {0.3, 0.6, 0.9}) {
            assertEquals(t, f.arrive(ax * t, 0), 0.06, "long way " + t);
            assertEquals(t, f.arrive(0, -az * t), 0.06, "short way " + t);
            double s = t / Math.sqrt(2);
            assertEquals(t, f.arrive(ax * s, az * s), 0.07, "slant " + t);
        }
        assertTrue(f.arrive(ax * 1.1, 0) > CalderaFallout.BURN);
        // The bed ends where the ellipse's did.
        assertTrue(f.bed(ax * 0.85, 0) < CalderaFallout.BEHIND);
        assertTrue(f.bed(ax * 0.97, 0) > CalderaFallout.BEHIND);
    }

    @Test
    void itCoversAboutAsMuchGroundAsTheEllipse() {
        // Hilly ground: waves a few hundred blocks long.
        CurrentRunout.Field f = field((x, z) -> 120 + 40 * Math.sin(x / 300.0) * Math.cos(z / 230.0));
        int ellipse = 0;
        for (int j = 0; j < f.nv; j++) {
            for (int i = 0; i < f.nu; i++) {
                if (CurrentRunout.ellipse(i, j, f.nu, f.nv, f.cell, CalderaTimeline.FRONT_X, CalderaTimeline.FRONT_Z)
                        <= CalderaFallout.BEHIND) ellipse++;
            }
        }
        int bed = count(f.bed, CalderaFallout.BEHIND);
        assertEquals(ellipse, bed, ellipse * 0.03);
        assertTrue(count(f.arrive, CalderaFallout.BURN) >= bed);
    }

    @Test
    void aValleyCarriesItFurtherThanThePlain() {
        // A plain at 100 with a valley 40 deep and 300 wide running out along +x, sloping down with it.
        CurrentRunout.Field f = field((x, z) -> {
            double v = Math.abs(z) < 150 && x > 200 ? 40 + Math.min(40, x / 100.0) : 0;
            return 100 - v;
        });
        double inValley = f.arrive(4_000, 0);
        double onPlain = f.arrive(0, 4_000 * CalderaTimeline.FRONT_Z / CalderaTimeline.FRONT_X);
        assertTrue(inValley < onPlain - 0.05, inValley + " vs " + onPlain);
    }

    @Test
    void aHighRidgeShelterTheLandBehindItAndALowOneDoesNot() {
        // A wall across the long way at x 1500..1700: high (150 blocks) on +x, low (15 blocks) on -x.
        CurrentRunout.Field f = field((x, z) -> {
            if (x > 1_500 && x < 1_700) return 250;
            if (x < -1_500 && x > -1_700) return 115;
            return 100;
        });
        // In front of either: bedded.
        assertTrue(f.bed(1_200, 0) < CalderaFallout.BEHIND);
        assertTrue(f.bed(-1_200, 0) < CalderaFallout.BEHIND);
        // Behind the high one: only the surge, scorching (it is reached) but no bed.
        double behind = f.bed(2_200, 0);
        assertTrue(behind > CalderaFallout.BEHIND, "bed behind the high ridge " + behind);
        assertTrue(f.arrive(2_200, 0) < CalderaFallout.BURN);
        // Behind the low one the dense base goes on.
        assertTrue(f.bed(-2_200, 0) < CalderaFallout.BEHIND);
    }

    /** A stratovolcano's plain with a round hill on it, well inside the reach. */
    private static CurrentRunout.Field hill(double across, double high) {
        return CurrentRunout.build(0, 0, 0, 0.35, SEA, (x, z) -> 100 + (Math.hypot(x - 1_300, z) < across / 2 ? high : 0));
    }

    @Test
    void aSmallHillInTheBurntLandIsScorchedToo() {
        CurrentRunout.Field f = hill(110, 260);
        double last = CurrentRunout.lastBed(0.35), top = f.arrive(1_300, 0);
        // Burnt on its very back, wherever the rim's tongues run, and after the ground round it.
        assertTrue(top * (1 + CurrentRunout.RIDGE) < CalderaFallout.BURN, "arrive " + top);
        assertTrue(f.bed(1_300, 0) * (1 + CurrentRunout.RIDGE) < CalderaFallout.BURN, "bed " + f.bed(1_300, 0));
        assertEquals(last, f.bed(1_300, 0), 0.02);
        // Its trees stand: it is told apart from the bedded ground round it.
        assertTrue(f.hill(1_300, 0) && !f.hill(1_300, 200));
        assertTrue(top > f.arrive(1_300, 80), top + " before " + f.arrive(1_300, 80));
    }

    @Test
    void aMountainInItStaysGreen() {
        CurrentRunout.Field f = hill(460, 400);
        assertTrue(f.arrive(1_300, 0) > CalderaFallout.BURN, "arrive " + f.arrive(1_300, 0));
        assertTrue(f.arrive(900, 0) < CalderaFallout.BURN);
    }

    @Test
    void theOuterRimIsLeftAsItRan() {
        float[] arrive = new float[81 * 61], bed = new float[81 * 61];
        double[] h = new double[81 * 61];
        for (int j = 0; j < 61; j++) {
            for (int i = 0; i < 81; i++) {
                double e = Math.hypot(i - 40, j - 30) / 20;
                // A bay of green, five cells wide, runs in from the outside.
                if (i > 40 && Math.abs(j - 30) < 3 && e > 0.7) e = 1.5;
                arrive[j * 81 + i] = bed[j * 81 + i] = (float) e;
            }
        }
        float[] a = arrive.clone(), b = bed.clone();
        for (float hill : CurrentRunout.topIslands(h, arrive, bed, 81, 61, 22, 440, 440, 0.35)) assertEquals(0f, hill);
        org.junit.jupiter.api.Assertions.assertArrayEquals(a, arrive);
        org.junit.jupiter.api.Assertions.assertArrayEquals(b, bed);
    }

    @Test
    void risingGroundStopsItSoonerThanFallingGround() {
        // Ground falling away to +x, rising to -x.
        CurrentRunout.Field f = field((x, z) -> 200 - x * 0.03);
        assertTrue(f.arrive(3_000, 0) < f.arrive(-3_000, 0) - 0.1);
    }

    @Test
    void theLowestOverAChunkBoundsItsColumns() {
        CurrentRunout.Field f = field((x, z) -> 120 + 40 * Math.sin(x / 300.0) * Math.cos(z / 230.0));
        for (int cx = -150; cx <= 150; cx += 37) {
            for (int cz = -100; cz <= 100; cz += 29) {
                double low = f.lowest(cx * 16, cz * 16, cx * 16 + 16, cz * 16 + 16);
                for (int k = 0; k < 16; k += 5) {
                    assertTrue(f.arrive(cx * 16 + k + 0.5, cz * 16 + 15 - k + 0.5) >= low - 1e-6);
                }
            }
        }
    }

    @Test
    void aTurnedFieldTurnsWithItsCaldera() {
        double turn = 0.7;
        CurrentRunout.Field f = CurrentRunout.build(1_000, -500, turn, 1, SEA, (x, z) -> 100);
        // The long way turned: u = dx cos - dz sin, so (cos, -sin) times the distance lies along it.
        double d = CalderaTimeline.FRONT_X * 0.5;
        assertEquals(0.5, f.arrive(1_000 + d * Math.cos(turn), -500 - d * Math.sin(turn)), 0.06);
        assertEquals(CalderaFallout.inCurrent(d * Math.cos(turn), -d * Math.sin(turn), 1, turn), 0.5, 1e-9);
    }

    @Test
    void aPlinianFieldIsItsSpaceSmaller() {
        double space = EruptionProfile.PLINIAN.space();
        CurrentRunout.Field f = CurrentRunout.build(0, 0, 0, space, SEA, (x, z) -> 100);
        assertEquals(0.5, f.arrive(CalderaTimeline.FRONT_X * space * 0.5, 0), 0.06);
        assertTrue(f.cell >= CurrentRunout.MIN_CELL);
    }

    @Test
    void theSeaIsFlatUnderIt() {
        CurrentRunout.Field f = field((x, z) -> x > 1_000 ? 20 : 100);
        assertEquals(SEA, f.ground(3_000, 0), 1e-6);
    }

    @Test
    void valleyFloorsAreReachedFurtherAndRidgeBacksLess() {
        assertEquals(1, CurrentRunout.valleyFactor(100, 100), 1e-9);
        assertTrue(CurrentRunout.valleyFactor(70, 100) < CurrentRunout.valleyFactor(90, 100));
        assertEquals(1 - CurrentRunout.VALLEY, CurrentRunout.valleyFactor(0, 100), 1e-9);
        assertTrue(CurrentRunout.valleyFactor(120, 100) > 1);
        assertEquals(1, CurrentRunout.valleyFactor(Double.NaN, 100), 1e-9);
        assertEquals(1, CurrentRunout.hollow(50, 100), 1e-9);
        assertEquals(0, CurrentRunout.hollow(110, 100), 1e-9);
    }

    /** What the cloud's march strides by: no other cell's arrival is further off than the slope to it says. */
    @Test
    void noArrivalChangesFasterThanItsReachSlope() {
        int nu = 41, nv = 27;
        float[] arrive = new float[nu * nv];
        java.util.Random random = new java.util.Random(7);
        for (int j = 0; j < nv; j++) {
            for (int i = 0; i < nu; i++) {
                float a = (float) Math.hypot(i - 20, j - 13) / 20;
                // A ridge the current never climbs, and ground a little rough.
                arrive[j * nu + i] = i > 28 && j > 6 && j < 18 ? CurrentRunout.NEVER : a + 0.05f * random.nextFloat();
            }
        }
        double cell = 24, rim = 1_050;
        CurrentRunout.Field f = CurrentRunout.Field.arrivals(nu, nv, cell, 0, 0, 0, arrive);
        float[] slopes = f.reachSlopes(rim);
        for (int a = 0; a < arrive.length; a++) {
            double tightest = 0;
            for (int b = 0; b < arrive.length; b++) {
                if (a == b) continue;
                double off = Math.hypot(a % nu - b % nu, a / nu - b / nu) * cell;
                double change = Math.abs(Math.min(1.5, arrive[a]) - Math.min(1.5, arrive[b]));
                tightest = Math.max(tightest, change * rim / off);
            }
            assertTrue(slopes[a] >= tightest * 0.9999, "cell " + a);
            assertTrue(slopes[a] <= tightest * 3, "not much too steep either, cell " + a + ": " + slopes[a] + " for " + tightest);
        }
    }

    @Test
    void aSteppedSlopeDoesNotBreakTheRimIntoStripes() {
        // A slope of a block's fall every five blocks along x, its steps read as the lattice reads them.
        int side = (16 + 2 * CurrentRunout.AROUND) / CurrentRunout.LATTICE + 1;
        double[] h = new double[side * side];
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) h[i * side + j] = 100 - Math.floorDiv(i * CurrentRunout.LATTICE, 5);
        }
        float[] cut = CurrentRunout.factors(h, side);
        double most = 0, own = 0;
        for (int x = 0; x < 15; x++) {
            double g = (x + CurrentRunout.AROUND) / (double) CurrentRunout.LATTICE;
            double mid = CurrentRunout.AROUND / (double) CurrentRunout.LATTICE;
            most = Math.max(most, Math.abs(CurrentRunout.between(cut, side, g + 1.0 / CurrentRunout.LATTICE, mid)
                    - CurrentRunout.between(cut, side, g, mid)));
            double plane = 100 - (x + CurrentRunout.AROUND) / 5.0, next = plane - 0.2;
            own = Math.max(own, Math.abs(CurrentRunout.valleyFactor(Math.floor(next), next) - CurrentRunout.valleyFactor(Math.floor(plane), plane)));
        }
        // A Plinian current's place grows by a thousandth a block: the cut must change by less from block to block, or the
        // rim runs back and forth over every step. By the column's own block it changed by several times that.
        assertTrue(most < 0.001, "by the land's shape " + most);
        assertTrue(own > 0.003, "by the column's own block " + own);
    }
}
