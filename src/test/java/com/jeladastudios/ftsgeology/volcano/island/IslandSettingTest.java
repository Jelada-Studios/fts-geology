// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateKind;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.volcano.island.IslandSetting.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where islands are born by themselves, how often, and how a place is drawn. */
class IslandSettingTest {

    private static final double WIDTH = 1000;

    /** A reading {@code far} blocks from its boundary; plate 2 rides over plate 1 of its own kind. */
    private static PlateSample plate(long id, boolean ocean, boolean otherOcean, double far, double closing, double shear) {
        return new PlateSample(id, ocean ? PlateKind.OCEANIC : PlateKind.CONTINENTAL, 0.5, 0, 3 - id,
                otherOcean ? PlateKind.OCEANIC : PlateKind.CONTINENTAL, FaultType.INTERIOR, far, closing, shear, 1, 0, 0.5, 0, 0);
    }

    private static IslandSetting.Reading read(double plume, PlateSample s) {
        return IslandSetting.of(plume, IslandSetting.arc(s, WIDTH), s, WIDTH);
    }

    @Test
    void thePlatesDecide() {
        // The arc stands on the plate that rides over, back from the trench; never on the one going down.
        assertEquals(Kind.ARC, read(0, plate(2, true, true, 500, 1, 0)).kind());
        assertEquals(Kind.ARC, read(0, plate(1, false, true, 500, 1, 0)).kind());
        assertEquals(Kind.NONE, read(0, plate(1, true, true, 500, 1, 0)).kind());
        assertEquals(Kind.NONE, read(0, plate(2, true, false, 500, 1, 0)).kind());
        assertEquals(Kind.NONE, read(0, plate(2, true, true, 20, 1, 0)).kind());
        // A ridge on its axis, between two ocean plates only; two continents parting make a rift.
        assertEquals(Kind.RIDGE, read(0, plate(2, true, true, 100, -1, 0)).kind());
        assertEquals(Kind.NONE, read(0, plate(2, true, true, 1100, -1, 0)).kind());
        assertEquals(Kind.NONE, read(0, plate(2, false, false, 100, -1, 0)).kind());
        // Plates sliding by, two continents closing, and the quiet middle of a plate bear none.
        assertEquals(Kind.NONE, read(0, plate(2, true, true, 100, 0.2, 1)).kind());
        assertEquals(Kind.NONE, read(0, plate(2, false, false, 500, 1, 0)).kind());
        assertEquals(Kind.NONE, read(0, plate(2, true, true, 9000, 1, 0)).kind());
        // A plume works anywhere.
        assertEquals(Kind.HOTSPOT, read(0.5, plate(2, true, true, 9000, 1, 0)).kind());
    }

    @Test
    void weightsAreSharesAndARidgeIsRarer() {
        double arc = read(0, plate(2, true, true, 500, 1, 0)).weight(), ridge = read(0, plate(2, true, true, 0, -1, 0)).weight();
        assertTrue(arc > 0.8 && arc <= 1 && ridge < 0.4 && ridge > 0.2, arc + " " + ridge);
        assertEquals(1.0, read(1, plate(2, true, true, 500, 1, 0)).weight(), 1e-9);
        assertEquals(0.0, read(0, plate(2, true, true, 9000, 1, 0)).weight());
    }

    @Test
    void theSeaBehindAnArcCountsLess() {
        PlateSample over = plate(2, true, true, 5000, 1, 0);
        assertEquals(IslandSetting.FLANK_SHARE, IslandSetting.flank(plate(2, true, true, 3000, 1, 0), 600, 4600, 3000), 1e-9);
        double behind = IslandSetting.flank(over, 600, 4600, 3000);
        assertTrue(behind > 0.2 && behind < IslandSetting.FLANK_SHARE, "" + behind);
        assertEquals(0.0, IslandSetting.flank(plate(2, true, true, 7600, 1, 0), 600, 4600, 3000));
        assertEquals(0.0, IslandSetting.flank(plate(2, true, true, 100, 1, 0), 600, 4600, 3000));
        assertEquals(0.0, IslandSetting.flank(plate(1, true, true, 5000, 1, 0), 600, 4600, 3000));
        assertEquals(0.0, IslandSetting.flank(plate(2, true, true, 5000, -1, 0), 600, 4600, 3000));
    }

    @Test
    void anIslandFromDeepWaterKeepsWithinItsChunks() {
        assertEquals(75, IslandSite.fitting(75, 20));
        for (int depth = IslandSite.SHALLOW; depth <= IslandSite.DEEP; depth++) {
            double r = IslandSite.fitting(82.5, depth);
            assertTrue(r > 50 && IslandShape.plan(1, 0, 0, depth, r).reach() <= 291, depth + " " + r);
        }
    }

    @Test
    void oddsGiveOneBirthInTheDaysSet() {
        assertEquals(1 / 600.0, IslandSetting.odds(1200, 30), 1e-12);
        assertEquals(1 / 20.0, IslandSetting.odds(1200, 1), 1e-12);
        assertEquals(1.0, IslandSetting.odds(1200, 0.001));
        Random r = new Random(5);
        int births = 0;
        for (int i = 0; i < 600 * 400; i++) if (r.nextDouble() < IslandSetting.odds(1200, 30)) births++;
        assertEquals(400, births, 60);
    }

    @Test
    void drawnByWeight() {
        Random r = new Random(7);
        int[] first = new int[4];
        for (int i = 0; i < 20000; i++) {
            int[] order = IslandSetting.drawn(new double[]{1, 0, 3, 0.5}, r::nextDouble);
            assertEquals(3, order.length);
            first[order[0]]++;
        }
        assertEquals(0, first[1]);
        assertEquals(20000 / 4.5, first[0], 300);
        assertEquals(60000 / 4.5, first[2], 300);
        assertArrayEquals(new int[0], IslandSetting.drawn(new double[]{0, 0}, r::nextDouble));
    }

    /** An arc along x from 1000 to 2000 blocks east of the player, the sea of a fit depth north of z 0 only. */
    private static IslandSite.World sea(boolean any) {
        return new IslandSite.World() {
            @Override
            public IslandSetting.Reading setting(int x, int z) {
                return any && x > 1000 && x < 2000 ? new IslandSetting.Reading(Kind.ARC, 1) : IslandSetting.Reading.NONE;
            }

            @Override
            public IslandSite.Answer sea(int x, int z) {
                return new IslandSite.Answer(z < 0 ? IslandSite.Why.FINE : IslandSite.Why.LAND, 20);
            }
        };
    }

    @Test
    void aPlaceIsDrawnInItsSettingOrNotAtAll() {
        Random r = new Random(11);
        java.util.Set<Long> places = new java.util.HashSet<>();
        List<IslandSite.Shun> shun = List.of(new IslandSite.Shun(1500, -1500, 500));
        for (int i = 0; i < 200; i++) {
            IslandSite.Drawn d = IslandSite.draw(sea(true), 0, 0, shun, r::nextDouble, () -> false);
            assertNotNull(d);
            double far = Math.hypot(d.x(), d.z());
            assertTrue(d.x() > 1000 && d.x() < 2000 && d.z() < 0 && far > 898 && far < 4001, d.toString());
            assertTrue(Math.hypot(d.x() - 1500, d.z() + 1500) >= 500, d.toString());
            assertEquals(Kind.ARC, d.kind());
            places.add(d.x() * 100000L + d.z());
        }
        assertTrue(places.size() > 190, "no grid: " + places.size());
        assertNull(IslandSite.draw(sea(false), 0, 0, List.of(), r::nextDouble, () -> false));
        assertNull(IslandSite.draw(sea(true), 0, 0, List.of(), r::nextDouble, () -> true));
    }
}
