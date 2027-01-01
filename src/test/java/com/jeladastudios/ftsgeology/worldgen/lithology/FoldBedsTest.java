// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.lithology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The folded beds of a mountain belt: uneven, but still beds, and the same whoever asks and in what order. */
class FoldBedsTest {

    private static final long SEED = -7311937619602995542L, SALT = 0x41L;
    private static final double THICK = 24;

    private static FoldBeds.Place place(int x, int z) {
        return FoldBeds.at(SEED, x, z, 30 * Math.sin(x * 0.06), x, null);
    }

    /** Down a column, up it and a block at a time from a place used for another column: always the same bed. */
    @Test
    void theOrderOfAskingChangesNothing() {
        FoldBeds.Place used = new FoldBeds.Place();
        for (int i = 0; i < 6000; i++) {
            int x = i * 7919 - 700_000, z = i * 104_729 - 9_000_000;
            FoldBeds.Place down = place(x, z);
            long[] bed = new long[256];
            for (int y = 255; y >= 0; y--) bed[y] = FoldBeds.bed(SALT, down, y, THICK);
            FoldBeds.at(SEED, x, z, 30 * Math.sin(x * 0.06), x, used);
            for (int y = 0; y < 256; y++) assertEquals(bed[y], FoldBeds.bed(SALT, used, y, THICK), x + "," + y + "," + z);
            for (int y = 3; y < 256; y = y * 2 + 1) assertEquals(bed[y], FoldBeds.bed(SALT, place(x, z), y, THICK));
        }
    }

    /** Thick beds and thin ones, on the whole as thick as asked. */
    @Test
    void theBedsDifferInThickness() {
        int beds = 0, blocks = 0, thin = 0, thickest = 0;
        for (int i = 0; i < 300; i++) {
            FoldBeds.Place p = place(i * 611, i * 877);
            long was = FoldBeds.bed(SALT, p, 0, THICK);
            int run = 0;
            for (int y = 1; y < 600; y++) {
                long now = FoldBeds.bed(SALT, p, y, THICK);
                run++;
                if (now == was) continue;
                beds++;
                blocks += run;
                if (run <= 8) thin++;
                thickest = Math.max(thickest, run);
                was = now;
                run = 0;
            }
        }
        double mean = blocks / (double) beds;
        assertTrue(mean > 12 && mean < 32, "mean " + mean);
        assertTrue(thin > beds / 20, "thin " + thin + " of " + beds);
        assertTrue(thickest >= 36 && thickest <= 80, "thickest " + thickest);
    }

    /** No block of its own kind among six of others: the edges finger, they do not crumble. */
    @Test
    void noStrayBlocks() {
        int stray = 0, all = 0, n = 48;
        long[][][] b = new long[n][n][n];
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                FoldBeds.Place p = place(x + 5000, z - 3000);
                for (int y = 0; y < n; y++) b[x][y][z] = FoldBeds.bed(SALT, p, y + 60, THICK);
            }
        }
        for (int x = 1; x < n - 1; x++) {
            for (int y = 1; y < n - 1; y++) {
                for (int z = 1; z < n - 1; z++) {
                    long k = b[x][y][z];
                    all++;
                    if (k != b[x - 1][y][z] && k != b[x + 1][y][z] && k != b[x][y - 1][z] && k != b[x][y + 1][z]
                            && k != b[x][y][z - 1] && k != b[x][y][z + 1]) stray++;
                }
            }
        }
        assertTrue(stray < all / 1000, stray + " of " + all);
    }
}
