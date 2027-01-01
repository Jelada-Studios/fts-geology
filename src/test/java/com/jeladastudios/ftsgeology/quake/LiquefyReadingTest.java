// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.panel.GeoMath;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** The shaking's quick reading and the panel's full one give the same answer for every column. */
class LiquefyReadingTest {

    /** A made-up column: its blocks from the top down, water at one offset or none, the biome, the table. */
    private record Column(int[] blocks, int[] water, boolean wetland, int table, int[] tableAsked)
            implements LiquefyReading.Ground {
        @Override
        public int block(int y) {
            int i = -y;
            return i >= 0 && i < blocks.length ? blocks[i] : LiquefyReading.SOLID;
        }

        @Override
        public boolean water(int dx, int y, int dz) {
            return water != null && water[0] == dx && water[1] == y && water[2] == dz;
        }

        @Override
        public boolean wetland(int top) {
            return wetland;
        }

        @Override
        public int tableDepth(int top) {
            tableAsked[0]++;
            return table;
        }
    }

    private static Column random(Random r) {
        int[] blocks = new int[8];
        for (int i = 0; i < blocks.length; i++) blocks[i] = r.nextInt(4);
        int[] water = r.nextInt(3) == 0 ? new int[]{r.nextInt(9) - 4, -r.nextInt(5) + 2, r.nextInt(9) - 4} : null;
        int table = r.nextInt(4) == 0 ? Integer.MIN_VALUE : r.nextInt(10) - 3;
        return new Column(blocks, water, r.nextInt(5) == 0, table, new int[1]);
    }

    @Test
    void theShakingAndThePanelAgree() {
        Random r = new Random(377);
        int yes = 0;
        for (int n = 0; n < 20000; n++) {
            Column c = random(r);
            boolean quick = LiquefyReading.read(c, 0, false).liquefies();
            Liquefaction.Condition full = LiquefyReading.read(c, 0, true);
            assertEquals(full.liquefies(), quick, "column " + n);
            assertEquals(GeoMath.liquefies(full.rockTop(), full.loose(), full.sandy(), full.waterBeside(), full.wetland(),
                    full.tableDepth()), full.liquefies());
            if (quick) yes++;
        }
        assertTrue(yes > 1000 && yes < 19000, "both answers are met: " + yes);
    }

    @Test
    void theQuickReadingAsksTheTableForSandOnly() {
        int[] asked = new int[1];
        Column soil = new Column(new int[]{1, 1, 1, 1, 1, 1}, null, false, 0, asked);
        assertFalse(LiquefyReading.read(soil, 0, false).liquefies(), "soil on a high table alone does not liquefy");
        assertEquals(0, asked[0]);
        Column sand = new Column(new int[]{2, 2, 2, 2, 2, 2}, null, false, 2, asked);
        assertTrue(LiquefyReading.read(sand, 0, false).liquefies(), "sand on a high table does");
        assertEquals(1, asked[0]);
        Column rock = new Column(new int[]{1, 3, 2, 2, 2, 2}, null, true, 0, asked);
        assertFalse(LiquefyReading.read(rock, 0, false).liquefies(), "rock in the top two blocks");
        assertFalse(LiquefyReading.read(rock, 0, true).liquefies());
    }

    @Test
    void wetMatchesTheReading() {
        Random r = new Random(378);
        for (int n = 0; n < 5000; n++) {
            Column c = random(r);
            Liquefaction.Condition full = LiquefyReading.read(c, 0, true);
            if (full.rockTop() || full.loose() < GeoMath.LIQUEFY_LOOSE) continue;
            assertEquals(full.liquefies(), LiquefyReading.wet(c, 0, full.sandy()), "column " + n);
        }
    }
}
