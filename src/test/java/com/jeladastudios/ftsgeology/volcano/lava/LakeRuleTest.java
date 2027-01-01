// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.VolcanoActivity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 395: a crater's lake goes by its volcano's activity; a dormant lake's lid closes from its shore inwards. */
class LakeRuleTest {

    @Test
    void fateFollowsActivity() {
        assertEquals(LakeRule.MOLTEN, LakeRule.fate(VolcanoActivity.ACTIVE, false));
        assertEquals(LakeRule.LID, LakeRule.fate(VolcanoActivity.DORMANT, true));
        assertEquals(LakeRule.SETS, LakeRule.fate(VolcanoActivity.EXTINCT, true));
        assertEquals(LakeRule.MOLTEN, LakeRule.fate(null, true));
        assertEquals(LakeRule.LID, LakeRule.fate(null, false));
        assertTrue(LakeRule.kept(LakeRule.MOLTEN));
        assertTrue(LakeRule.kept(LakeRule.LID));
        assertFalse(LakeRule.kept(LakeRule.SETS));
    }

    @Test
    void anActiveLakeNeverCrusts() {
        for (long age = 0; age <= 10 * 24000L; age += 6000L) {
            assertEquals(LakeLook.OPEN, LakeRule.look(LakeRule.MOLTEN, LakeLook.OPEN, 5, 7, 6, age, 42L));
        }
    }

    @Test
    void aDormantLidClosesFromTheShoreAndIsWholeAfterItsDays() {
        long seed = 1234L;
        int n = 0, shoreFirst = 0, closedHalf = 0, total = 0;
        for (int x = -10; x <= 10; x++) {
            for (int z = -10; z <= 10; z++) {
                // Shore columns close no later than the middle's at the same spot of the noise.
                for (double share = 0.0; share <= 1.0; share += 0.05) {
                    boolean shore = LakeRule.underLid(x, z, 1, share, seed);
                    boolean middle = LakeRule.underLid(x, z, 6, share, seed);
                    assertTrue(shore || !middle, "middle closed before shore at " + x + "," + z);
                }
                if (LakeRule.underLid(x, z, 1, 0.5, seed)) shoreFirst++;
                if (LakeRule.underLid(x, z, 4, 0.5, seed)) closedHalf++;
                total++;
                assertEquals(LakeLook.HOT, LakeRule.look(LakeRule.LID, LakeLook.OPEN, x, z, 6,
                        (long) (LakeRule.LID_DAYS * 24000), seed));
                assertEquals(LakeLook.OPEN, LakeRule.look(LakeRule.LID, LakeLook.OPEN, x, z, 1, 0, seed));
                n++;
            }
        }
        assertTrue(shoreFirst > closedHalf, shoreFirst + " vs " + closedHalf);
        assertTrue(shoreFirst > total / 2, "half the lid time closes most of the shore: " + shoreFirst + "/" + total);
        assertEquals(0.5, LakeRule.lidShare(LakeRule.LID_DAYS * 12000), 1e-9);
        assertEquals(1.0, LakeRule.lidShare(1e9), 1e-9);
        assertTrue(n > 0);
    }

    @Test
    void aSmallLakeHasANarrowRim() {
        assertEquals(1, LakeLook.rimFor(37));
        assertEquals(1, LakeLook.rimFor(57));
        assertEquals(LakeLook.SHORE_MOST, LakeLook.rimFor(3041));
        // A shore column two in from the shore of a small lake is not rim, whatever the seeded width.
        int hot = 0;
        for (int x = 0; x < 40; x++) {
            if (LakeLook.look(x, 0, 100, 100, 0.0, 1.0, 0.0, 2, 7L, LakeLook.rimFor(37)) == LakeLook.HOT) hot++;
            assertEquals(LakeLook.HOT, LakeLook.look(x, 0, 100, 100, 0.0, 1.0, 0.0, 1, 7L, LakeLook.rimFor(37)));
        }
        assertEquals(0, hot);
    }

    @Test
    void aDomeStartsMostlyUnderItsLid() {
        assertEquals(LakeRule.DOME_SHARE, LakeRule.lidShare(LakeRule.domeAge()), 1e-9);
        int under = 0, all = 0;
        for (int x = 0; x < 20; x++) {
            for (int z = 0; z < 20; z++) {
                int edge = 1 + Math.min(Math.min(x, 19 - x), Math.min(z, 19 - z));
                all++;
                if (LakeRule.underLid(x, z, edge, LakeRule.DOME_SHARE, 99L)) under++;
            }
        }
        assertTrue(under * 10 >= all * 6 && under < all, "under " + under + " of " + all);
    }

    @Test
    void aShoreColumnIsTheLakesByItsOwnDepth() {
        int floor = 423 * 8;
        double spill = 430 * 8;
        assertTrue(LakeRule.pond(floor, 24, spill), "three blocks of lava against the crater's wall");
        assertTrue(!LakeRule.pond(floor, ShowRule.under(24, ShowRule.edgeCap(1, 0)), spill), "by what a flow's edge shows it would be none");
        assertTrue(LakeRule.pond(430 * 8 - 2, 1, spill), "a ledge at the brim");
        assertTrue(!LakeRule.pond(floor, 0, spill), "no lava, no lake");
    }
}
