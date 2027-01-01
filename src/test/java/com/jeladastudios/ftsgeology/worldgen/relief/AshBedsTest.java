// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The buried ash beds' thickness, depth and reach (ASH_BEDS). */
class AshBedsTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    private static AshBeds.Eruption huckleberry() {
        return AshBeds.YELLOWSTONE[0];
    }

    @Test
    void aBedThinsOutwardsAndThickIsNearTheRim() {
        for (AshBeds.Eruption e : AshBeds.YELLOWSTONE) {
            double last = Double.MAX_VALUE;
            for (int r = 0; r <= 12_000; r += 250) {
                double t = e.thickness(r);
                assertTrue(t < last, e.name() + " grows at " + r);
                last = t;
            }
            assertTrue(e.thickness(0) >= 1.9, e.name() + " thin at the rim: " + e.thickness(0));
        }
        // Three blocks of the first by the rim, about one two kilometres out, under half at four.
        assertTrue(huckleberry().thickness(0) > 3.0);
        assertEquals(1.0, huckleberry().thickness(2_000), 0.25);
        assertTrue(huckleberry().thickness(4_000) < 0.5);
    }

    @Test
    void theBiggestReachesFurthestAndThousandsOfBlocks() {
        double hr = AshBeds.YELLOWSTONE[0].reach(), mf = AshBeds.YELLOWSTONE[1].reach(), lc = AshBeds.YELLOWSTONE[2].reach();
        assertTrue(hr > lc && lc > mf, hr + " " + lc + " " + mf);
        assertTrue(mf > 1_500, "Mesa Falls " + mf);
        assertTrue(hr > 6_000 && hr < 9_000, "Huckleberry Ridge " + hr);
        assertEquals(AshBeds.THINNEST, huckleberry().thickness(hr), 1e-6);
    }

    @Test
    void theOlderLieDeeperAndNeverMeet() {
        int[] d = new int[AshBeds.YELLOWSTONE.length];
        for (int k = 0; k < d.length; k++) d[k] = AshBeds.depth(AshBeds.YELLOWSTONE[k].age(), AshBeds.YELLOWSTONE_TOP);
        assertEquals(40, d[0]);
        assertEquals(29, d[1]);
        assertEquals(18, d[2]);
        // A bed's foot to the next younger's foot leaves room for the thickest bed and a gap.
        assertTrue(d[0] - d[1] > AshBeds.THICKEST + 2);
        assertTrue(d[1] - d[2] > AshBeds.THICKEST + 2);
        // The youngest still under the soil and a few blocks of rock, even where the wave lifts it.
        assertTrue(d[2] - AshBeds.WAVE >= 14);
    }

    @Test
    void wholeBlocksAverageTheMeanAndStopAtTheThinnest() {
        assertEquals(0, AshBeds.blocks(AshBeds.THINNEST - 0.01, 0.99));
        assertEquals(AshBeds.THICKEST, AshBeds.blocks(5.0, 0.0));
        for (double t = 0.2; t <= 2.6; t += 0.2) {
            double sum = 0;
            int n = 1000;
            for (int i = 0; i < n; i++) sum += AshBeds.blocks(t, (i + 0.5) / n);
            assertEquals(t, sum / n, 0.01, "mean at " + t);
        }
    }

    @Test
    void downwindReachesFurtherThanUpwind() {
        double s = AshBeds.YELLOWSTONE_STRETCH;
        assertEquals(1000 / (1 + s), AshBeds.effective(1000, 1, s), 1e-9);
        assertEquals(1000 / (1 - s), AshBeds.effective(1000, -1, s), 1e-9);
        assertEquals(1000, AshBeds.effective(1000, 0, s), 1e-9);
    }

    private static AshBeds.Source yellowstone() {
        int[] depths = new int[AshBeds.YELLOWSTONE.length];
        for (int k = 0; k < depths.length; k++) depths[k] = AshBeds.depth(AshBeds.YELLOWSTONE[k].age(), AshBeds.YELLOWSTONE_TOP);
        return new AshBeds.Source("Yellowstone", 0, 0, 1, 0, AshBeds.YELLOWSTONE_STRETCH, 0, 0, true,
                AshBeds.YELLOWSTONE, depths, 12345L);
    }

    /** Mean blocks of bed a column holds along a line out from the caldera, over a stretch of it. */
    private static double meanBlocks(AshBeds.Source s, double dirX, double dirZ, int from, int to) {
        List<AshBeds.Bed> beds = new ArrayList<>();
        long sum = 0;
        int n = 0;
        for (int r = from; r <= to; r += 3) {
            for (int side = -60; side <= 60; side += 20) {
                int x = (int) Math.round(dirX * r - dirZ * side), z = (int) Math.round(dirZ * r + dirX * side);
                beds.clear();
                AshBeds.bedsAt(List.of(s), x, z, beds);
                for (AshBeds.Bed b : beds) sum += b.blocks();
                n++;
            }
        }
        return sum / (double) n;
    }

    @Test
    void noBedInsideTheRingAndMoreEastThanWest() {
        AshBeds.Source s = yellowstone();
        List<AshBeds.Bed> beds = new ArrayList<>();
        AshBeds.bedsAt(List.of(s), 0, 0, beds);
        assertTrue(beds.isEmpty());
        AshBeds.bedsAt(List.of(s), 300, 200, beds);
        assertTrue(beds.isEmpty());
        // Out past the ring, every bed near the rim; the oldest deepest.
        AshBeds.bedsAt(List.of(s), 0, (int) (ReliefYellowstone.HALF_ACROSS * 1.3), beds);
        assertEquals(3, beds.size());
        assertTrue(beds.get(0).under() > beds.get(1).under() && beds.get(1).under() > beds.get(2).under());
        double east = meanBlocks(s, 1, 0, 4_000, 4_600), west = meanBlocks(s, -1, 0, 4_000, 4_600);
        assertTrue(east > 2 * west + 0.05, "east " + east + " west " + west);
        // And far less far out than near.
        double near = meanBlocks(s, 0, 1, 1_000, 1_300), far = meanBlocks(s, 0, 1, 4_000, 4_300);
        assertTrue(near > 3 * far, near + " " + far);
    }

    @Test
    void aVolcanosBedsAreYoungerShallowerAndShorter() {
        AshBeds.Eruption[] es = AshBeds.volcanoEruptions(300, false, 777L);
        assertEquals(2, es.length);
        assertEquals(3, AshBeds.volcanoEruptions(300, true, 777L).length);
        for (int k = 0; k < es.length; k++) {
            assertTrue(es[k].age() < AshBeds.YELLOWSTONE[2].age() + 0.3);
            assertTrue(es[k].reach() < 1_000, "reach " + es[k].reach());
            assertTrue(es[k].reach() > 300, "reach " + es[k].reach());
        }
        int d0 = AshBeds.depth(es[0].age(), AshBeds.VOLCANO_TOP), d1 = AshBeds.depth(es[1].age(), AshBeds.VOLCANO_TOP);
        assertTrue(d1 - d0 > AshBeds.THICKEST, d0 + " " + d1);
        assertTrue(d0 >= 9);
        for (long seed = 0; seed < 200; seed++) {
            AshBeds.Eruption[] c = AshBeds.volcanoEruptions(300, true, seed);
            for (int k = 1; k < c.length; k++) {
                int a = AshBeds.depth(c[k - 1].age(), AshBeds.VOLCANO_TOP), b = AshBeds.depth(c[k].age(), AshBeds.VOLCANO_TOP);
                assertTrue(b - a > AshBeds.THICKEST, "seed " + seed + ": " + a + " " + b);
            }
        }
    }

    @Test
    void bedsLeaveRocksOtherWorkLaysOnPurpose() {
        // Geode shells, lava tube linings, ore halos and ruined portals use these; a bed never cuts them.
        for (com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock r : new com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock[]{
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.CALCITE,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.BASALT,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.SMOOTH_BASALT,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.BLACKSTONE,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.ALTERED_RHYOLITE}) {
            assertTrue(AshBeds.KEPT.contains(r), r.name());
        }
        // The plain country rock is turned.
        for (com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock r : new com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock[]{
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.STONE,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.RHYOLITE,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.ANDESITE,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.SHALE,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.TUFF,
                com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.GRANITE}) {
            assertTrue(!AshBeds.KEPT.contains(r), r.name());
        }
    }

    @Test
    void thickBedsNearYellowstoneAreWeldedBelowTheirTop() {
        // By the rim: a bed of three is two welded blocks under one of ash, a bed of two one under one.
        assertEquals(2, AshBeds.welded(true, 0, 3));
        assertEquals(1, AshBeds.welded(true, 1_500, 2));
        // A single block never welds; nor a thick bed past the reach; nor another volcano's.
        assertEquals(0, AshBeds.welded(true, 500, 1));
        assertEquals(0, AshBeds.welded(true, AshBeds.WELDED_REACH + 1, 3));
        assertEquals(0, AshBeds.welded(false, 0, 3));
        // The top block of a welded bed is always ash.
        for (int n = 0; n <= AshBeds.THICKEST; n++) {
            assertTrue(AshBeds.welded(true, 100, n) < Math.max(1, n), "bed of " + n);
        }
    }

    @Test
    void weldedTuffLiesOnlyInTheCalderaCountry() {
        // Near the rim the beds are thick enough to weld somewhere; out where every bed is thin, none is.
        // Along the bed's own count, so the welded blocks are those bedsAt gives; each bed keeps an ash top.
        AshBeds.Source s = yellowstone();
        List<AshBeds.Bed> beds = new ArrayList<>();
        int near = 0, far = 0;
        int rim = (int) (ReliefYellowstone.HALF_ACROSS * 1.15);
        for (int z = rim; z < rim + 600; z += 5) {
            beds.clear();
            AshBeds.bedsAt(List.of(s), 13, z, beds);
            for (AshBeds.Bed b : beds) {
                near += b.welded();
                assertTrue(b.welded() < b.blocks());
            }
        }
        for (int x = 4_000; x < 12_000; x += 11) {
            beds.clear();
            AshBeds.bedsAt(List.of(s), x, 37, beds);
            for (AshBeds.Bed b : beds) far += b.welded();
        }
        assertTrue(near > 50, "near " + near);
        assertEquals(0, far);
    }
}
