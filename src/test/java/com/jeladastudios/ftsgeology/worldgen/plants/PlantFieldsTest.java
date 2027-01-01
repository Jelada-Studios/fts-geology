// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.plants;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.plants.PlantFields.Country;
import com.jeladastudios.ftsgeology.worldgen.plants.PlantFields.Plant;
import com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The fields the open country's plants stand in (WILD_PLANTS). */
class PlantFieldsTest {

    private static final long SEED = 12345;

    private static double[] shares(Country c, int from, int chunks) {
        double[] n = new double[Plant.values().length];
        for (int cx = 0; cx < chunks; cx++) {
            for (int cz = 0; cz < chunks; cz++) {
                int x0 = from + cx * 16, z0 = cz * 16;
                PlantFields f = new PlantFields(SEED, x0, z0, 1);
                for (int c2 = 0; c2 < 256; c2++) n[f.at(c2 >> 4, c2 & 15, c, 0.5, 0, 1, true, SeedHash.hash(SEED, x0 + (c2 >> 4), z0 + (c2 & 15), 7)).ordinal()]++;
            }
        }
        for (int i = 0; i < n.length; i++) n[i] /= 256.0 * chunks * chunks;
        return n;
    }

    @Test
    void aPlainKeepsMostOfItsOpenGround() {
        double[] n = shares(Country.GREEN, 0, 80);
        assertTrue(n[Plant.NONE.ordinal()] + n[Plant.BARE.ordinal()] > 0.7, "open " + (n[0] + n[1]));
        double tall = n[Plant.TALL_GRASS.ordinal()];
        assertTrue(tall > 0.02 && tall < 0.09, "tall " + tall);
        double flowers = n[Plant.FLOWER.ordinal()] + n[Plant.OTHER_FLOWER.ordinal()] + n[Plant.TALL_FLOWER.ordinal()];
        assertTrue(flowers > 0.003 && flowers < 0.03, "flowers " + flowers);
        assertTrue(shares(Country.DRY, 0, 40)[Plant.FLOWER.ordinal()] < 0.004);
    }

    @Test
    void aPlainChangesOverHundredsOfBlocks() {
        double least = 1, most = 0;
        for (int k = 0; k < 24; k++) {
            double tall = shares(Country.GREEN, k * 400, 12)[Plant.TALL_GRASS.ordinal()];
            least = Math.min(least, tall);
            most = Math.max(most, tall);
        }
        assertTrue(most > 4 * least + 0.01, least + " to " + most);
    }

    @Test
    void fourLandsShareThePlain() {
        int[] leads = new int[PlantFields.Land.values().length];
        double bush = 0, clear = 0;
        int n = 0;
        for (int cx = 0; cx < 160; cx++) {
            for (int cz = 0; cz < 160; cz++) {
                PlantFields f = new PlantFields(SEED, cx * 64, cz * 64, 1);
                double[] lead = f.lead(8, 8);
                double all = 0;
                int best = 0;
                for (int i = 0; i < lead.length; i++) {
                    all += lead[i];
                    if (lead[i] > lead[best]) best = i;
                }
                assertEquals(1, all, 1e-9);
                leads[best]++;
                for (int k = 1; k < 16; k += 7, n++) {
                    bush += f.bush(k, k, Country.GREEN, 0.5, 0, 1, true);
                    if (f.at(k, k, Country.GREEN, 0.5, 0, 1, true, SeedHash.hash(SEED, cx * 64 + k, cz * 64 + k, 7)) == Plant.BARE) clear++;
                }
            }
        }
        for (int l : leads) assertTrue(l > 0.15 * 160 * 160 && l < 0.35 * 160 * 160, "lead " + l);
        // Some three columns to a bush and one place to sixteen columns: a few columns in a thousand.
        assertTrue(bush / n > 0.03 && bush / n < 0.09, "bush " + bush / n);
        assertTrue(clear / n > 0.05 && clear / n < 0.2, "clear " + clear / n);
    }

    @Test
    void theFieldsRunOnOverAChunksEdge() {
        // The same column asked by its own chunk and as the rim of the next one reads the same.
        ForestFloor.Patch a = PlantFields.beds(SEED, 160, 320), b = PlantFields.beds(SEED, 176, 320);
        for (int z = 0; z < 16; z++) assertEquals(a.at(16, z), b.at(0, z), 1e-12);
    }

    @Test
    void nothingGrowsWithTheShareAtNought() {
        PlantFields f = new PlantFields(SEED, 0, 0, 0);
        for (int c = 0; c < 256; c++) {
            assertEquals(Plant.NONE, f.at(c >> 4, c & 15, Country.GREEN, 1, 1, 1, true, c));
            assertEquals(0, f.bush(c >> 4, c & 15, Country.GREEN, 1, 1, 1, true));
        }
    }

    @Test
    void theBankIsTheLowGroundByTheWater() {
        assertEquals(0, PlantFields.bankNear(-1, 0, 0));
        assertEquals(0, PlantFields.bankNear(2, 4, 0));
        assertEquals(0, PlantFields.bankNear(13, 1, 0));
        assertTrue(PlantFields.bankNear(2, 1, 0.8) > PlantFields.bankNear(2, 1, -0.8));
        assertTrue(PlantFields.bankNear(2, 1, 0) > PlantFields.bankNear(2, 3, 0));
        assertTrue(PlantFields.bankNear(2, 1, 0) > PlantFields.bankNear(9, 1, 0));
    }

    @Test
    void weedKeepsOutOfRapids() {
        assertEquals(0, PlantFields.bedShare(0, 0, 0, false, true));
        assertEquals(0, PlantFields.bedShare(1, 1, 0, false, false));
        assertTrue(PlantFields.bedShare(1, 0, 0, false, true) > 0);
        assertTrue(PlantFields.bedShare(1, 0, 0, false, true) < PlantFields.bedShare(2, 0, 0, false, true));
        assertEquals(0, PlantFields.bedShare(4, 2, 0, false, false));
        assertEquals(0, PlantFields.bedShare(4, 0, 0.5, false, false));
        assertTrue(PlantFields.bedShare(3, 0, 0, true, false) < PlantFields.bedShare(3, 0, 0, false, false));
        assertTrue(PlantFields.bedShare(12, 0, 0, false, false) < PlantFields.bedShare(4, 0, 0, false, false));
        assertEquals(0, PlantFields.bedShare(20, 0, 0, false, true));
        assertTrue(PlantFields.bedThick(1, false) <= 0.5 && PlantFields.bedThick(0, true) > 0);
        // A tall one leaves a block of the river's own water over it.
        assertFalse(PlantFields.bedTall(2, 0));
        assertTrue(PlantFields.bedTall(3, 0));
    }

    @Test
    void aQuickRiverGrowsWeedInItsSlackWaterOnly() {
        assertEquals(0, PlantFields.slackShare(4, 0));
        assertEquals(0, PlantFields.slackShare(2, 1));
        assertTrue(PlantFields.slackShare(2, 0) > 0);
    }

    @Test
    void tallWeedLeavesWaterOverIt() {
        assertEquals(0, PlantFields.tallWeed(4));
        assertEquals(0, PlantFields.tallWeed(16));
        for (int d = 5; d <= 15; d++) {
            for (double r = 0; r < 1; r += 0.1) assertTrue(PlantFields.weedHigh(d, r) >= 1 && PlantFields.weedHigh(d, r) <= d - 2);
        }
    }

    @Test
    void aFrozenSeaGrowsLittleAndNearItsCoast() {
        assertEquals(0, PlantFields.iceShare(2));
        assertEquals(0, PlantFields.iceShare(17));
        assertTrue(PlantFields.iceShare(5) > PlantFields.iceShare(12));
        assertTrue(PlantFields.iceShare(5) < PlantFields.bedShare(5, 0, 0, false, true));
    }

    @Test
    void mostOfABarStaysBare() {
        ForestFloor.Patch bars;
        int low = 0, high = 0;
        for (int i = 0; i < 40; i++) {
            bars = PlantFields.bars(SEED, i * 16, i * -48);
            for (int c = 0; c < 256; c++) {
                double p = bars.at(c >> 4, c & 15);
                if (PlantFields.barGreen(p, 0, 1) > 0) low++;
                if (PlantFields.barGreen(p, 2, 1) > 0) high++;
                assertEquals(0, PlantFields.barGreen(p, 2, 0));
                assertEquals(0, PlantFields.pad(p, 4, 1));
            }
        }
        assertTrue(low < high && high < 0.5 * 40 * 256 && low > 0);
    }

    @Test
    void theDeepSeasFloorIsDark() {
        assertEquals(1, PlantFields.seaKeeps(20, false));
        assertEquals(0, PlantFields.seaKeeps(60, false));
        assertTrue(PlantFields.seaKeeps(110, true) > 0 && PlantFields.seaKeeps(110, true) < 0.05);
        assertTrue(PlantFields.seaKeeps(37, false) > 0.3 && PlantFields.seaKeeps(37, false) < 0.7);
    }

    @Test
    void aFieldsFlowersAreOfTwoKinds() {
        for (int i = 0; i < 500; i++) {
            int lead = PlantFields.kind(SEED, i * 37, i * -53, 8, false), other = PlantFields.kind(SEED, i * 37, i * -53, 8, true);
            assertTrue(lead >= 0 && lead < 8 && other >= 0 && other < 8);
            assertNotEquals(lead, other);
        }
    }
}
