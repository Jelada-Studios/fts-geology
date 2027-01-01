// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The colours of the big trees' leaves: autumn without seasons, a hue of its own for each tree, green in its season. */
class LeafHuesTest {

    private static int r(int c) {
        return c >> 16 & 255;
    }

    private static int g(int c) {
        return c >> 8 & 255;
    }

    private static int b(int c) {
        return c & 255;
    }

    /** What the eye gets of an autumn tree's tint: laid on the middle colour of the cherry's leaves. */
    private static int seen(int c) {
        return r(c) * 229 / 255 << 16 | g(c) * 173 / 255 << 8 | b(c) * 194 / 255;
    }

    @Test
    void autumnWithoutSeasons() {
        for (Leaves k : new Leaves[] {Leaves.LARCH, Leaves.ASPEN, Leaves.MAPLE}) {
            for (int i = 0; i < 4000; i++) {
                int c = seen(LeafHues.color(k, i * 7, 70 + i % 9, i * 3, Double.NaN));
                assertTrue(r(c) > g(c) && g(c) > b(c) && r(c) >= 150, k + " " + Integer.toHexString(c));
            }
        }
        for (Leaves k : new Leaves[] {Leaves.CEDAR, Leaves.SEQUOIA, Leaves.STONE_PINE}) {
            for (int i = 0; i < 4000; i++) {
                int c = LeafHues.color(k, i * 7, 70, i * 3, 0.6);
                assertTrue(g(c) > r(c) && g(c) > b(c), k + " " + Integer.toHexString(c));
            }
        }
    }

    /** Within one crown the colour hardly moves; from one tree to the next it does. */
    @Test
    void eachTreeHasItsOwnHue() {
        double near = 0, far = 0;
        int n = 0;
        for (int i = 0; i < 3000; i++) {
            int x = i * 37, z = i * 91;
            int a = LeafHues.color(Leaves.LARCH, x, 70, z, Double.NaN);
            near += Math.abs(g(a) - g(LeafHues.color(Leaves.LARCH, x + 1, 72, z, Double.NaN)));
            far += Math.abs(g(a) - g(LeafHues.color(Leaves.LARCH, x + 14, 70, z, Double.NaN)));
            n++;
        }
        assertTrue(far / n > 6, "from tree to tree " + far / n);
        assertTrue(near < far * 0.7, near / n + " in a tree, " + far / n + " between");
    }

    /** The player's own summer: green everywhere, a tree still apart from the next, the evergreens as they are. */
    @Test
    void aSummerThatLasts() {
        double far = 0;
        for (Leaves k : Leaves.values()) {
            boolean turns = k.ordinal() <= Leaves.MAPLE.ordinal();
            for (int i = 0; i < 4000; i++) {
                int x = i * 7, y = 70 + i % 9, z = i * 3, c = LeafHues.summer(k, x, y, z);
                if (!turns) {
                    assertEquals(LeafHues.color(k, x, y, z, Double.NaN), c);
                    continue;
                }
                int s = seen(c);
                assertTrue(g(s) > r(s) && g(s) > b(s), k + " " + Integer.toHexString(s));
                far += Math.abs(r(c) - r(LeafHues.summer(k, x + 14, y, z))) / 12000.0;
            }
            assertEquals(LeafHues.inHand(k, false) == LeafHues.inHand(k, true), !turns);
        }
        assertTrue(far > 3, "from tree to tree " + far);
    }

    @Test
    void theYearTurnsThem() {
        for (Leaves k : new Leaves[] {Leaves.LARCH, Leaves.ASPEN, Leaves.MAPLE}) {
            int summer = seen(LeafHues.color(k, 5, 70, 9, 0.38)), autumn = seen(LeafHues.color(k, 5, 70, 9, 0.66)), winter = seen(LeafHues.color(k, 5, 70, 9, 0.9));
            assertTrue(g(summer) > r(summer));
            assertTrue(r(autumn) > g(autumn));
            assertEquals(seen(LeafHues.color(k, 5, 70, 9, Double.NaN)), autumn);
            assertTrue(r(winter) < r(autumn) && g(winter) > b(winter));
            // No jump at the turn of the year.
            int a = LeafHues.color(k, 5, 70, 9, 0.999), b = LeafHues.color(k, 5, 70, 9, 0.001);
            assertTrue(Math.abs(r(a) - r(b)) < 30 && Math.abs(g(a) - g(b)) < 30, k + " " + Integer.toHexString(a) + " " + Integer.toHexString(b));
        }
    }
}
