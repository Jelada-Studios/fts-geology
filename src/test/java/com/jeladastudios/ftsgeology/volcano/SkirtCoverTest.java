// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The skirts of the large volcanoes (VOLCANO_SKIRTS): how high they stand and what they wear, worked out without a world. */
class SkirtCoverTest {
    private static final double FAR = Double.MAX_VALUE;

    @Test
    void theSkirtThinsToNothingWithoutAStep() {
        for (boolean shield : new boolean[]{false, true}) {
            double last = 0.0;
            for (int i = 0; i <= 400; i++) {
                double t = i / 400.0, h = ApronEdifice.skirtHeight(2.0, shield, t, 60.0 * t * (1.0 - t), 0.0, 0.0, 90.0, FAR);
                assertTrue(Math.abs(h - last) < 0.35, "a step of " + (h - last) + " at " + t);
                last = h;
            }
            assertEquals(2.0, last, 1e-9);
        }
        // A twentieth of the way in it stands under half a block, whatever hills it has.
        assertTrue(ApronEdifice.skirtHeight(2.0, false, 0.05, 60.0 * 0.05 * 0.95, 0.0, 0.0, 90.0, FAR) < 0.5);
    }

    @Test
    void theSkirtComesDownToWater() {
        assertEquals(0.0, ApronEdifice.skirtHeight(2.0, false, 0.8, 9.0, 0.0, 0.0, 90.0, 0.0));
        double last = 0.0;
        // The highest skirt is steepest some 25 blocks off the river, where the river lets go of it: a block and a half.
        for (double bank = 0.0; bank < 60.0; bank += 1.0) {
            double most = ApronEdifice.bankMost(bank, 40.0), h = ApronEdifice.skirtHeight(2.0, false, 0.8, 30.0, 0.0, 0.0, 90.0, most);
            assertTrue(h <= most + 1e-9 && h >= last - 1e-9 && h - last <= 1.55, "bank " + bank + " " + last + " to " + h);
            last = h;
        }
        assertEquals(0.0, ApronEdifice.skirtHeight(2.0, false, 0.8, 9.0, 0.0, 5.0, 0.0, FAR));
    }

    @Test
    void aLostFlanksDepositLiesOnTheSkirt() {
        double bare = ApronEdifice.skirtHeight(2.0, false, 0.5, 8.0, 0.0, 0.0, 90.0, FAR);
        double under = ApronEdifice.skirtHeight(2.0, false, 0.5, 8.0, 1.0, 12.4, 90.0, FAR);
        assertTrue(under > bare);
        assertEquals(2.0 * Math.pow(0.5, 1.5) + 12.4, under, 1e-9);
    }

    @Test
    void theCoverFollowsTheCountry() {
        java.util.EnumMap<SkirtCover.Zone, java.util.EnumSet<SkirtCover.Cover>> seen = new java.util.EnumMap<>(SkirtCover.Zone.class);
        for (SkirtCover.Zone z : SkirtCover.Zone.values()) {
            seen.put(z, java.util.EnumSet.noneOf(SkirtCover.Cover.class));
            for (double a = -1.0; a <= 1.0; a += 0.05) {
                for (double b = -1.0; b <= 1.0; b += 0.05) {
                    for (double up = 0.0; up <= 1.0; up += 0.25) {
                        SkirtCover.Cover c = SkirtCover.cover(z, a, b, up);
                        if (c != null) seen.get(z).add(c);
                    }
                }
            }
        }
        assertEquals(SkirtCover.Cover.GRASS, SkirtCover.cover(SkirtCover.Zone.PLAIN, 0.0, 0.0, 1.0));
        assertFalse(seen.get(SkirtCover.Zone.PLAIN).contains(SkirtCover.Cover.TUFF));
        assertFalse(seen.get(SkirtCover.Zone.BADLANDS).contains(SkirtCover.Cover.GRASS));
        assertFalse(seen.get(SkirtCover.Zone.DESERT).contains(SkirtCover.Cover.GRASS));
        assertTrue(seen.get(SkirtCover.Zone.COLD).contains(SkirtCover.Cover.PODZOL));
        assertEquals(SkirtCover.Cover.BANDS, SkirtCover.cover(SkirtCover.Zone.BADLANDS, 0.0, 0.0, 0.0));
        assertEquals(SkirtCover.Cover.SAND, SkirtCover.cover(SkirtCover.Zone.DESERT, 0.0, 0.0, 1.0));
    }

    @Test
    void theContactIsOneToThreeBlocksThick() {
        boolean[] seen = new boolean[4];
        for (int x = 0; x < 200; x++) for (int z = 0; z < 200; z++) seen[SkirtCover.contact(x, z)] = true;
        assertFalse(seen[0]);
        assertTrue(seen[1] && seen[2] && seen[3]);
    }

    @Test
    void theTurnedRockEndsOnOneFace() {
        // A rim thickening a block in eight columns: the face goes down with it, no jump of the old nine blocks.
        double before = SkirtCover.turned(0, 40, 1.0);
        for (int x = 1; x < 80; x++) {
            double now = SkirtCover.turned(x, 40, 1.0 + x / 8.0);
            assertTrue(Math.abs(now - before) < 4.0, "jump at " + x);
            before = now;
        }
        assertTrue(before > 60.0);
        for (int x = 0; x < 200; x++) assertTrue(SkirtCover.turned(x, -x, 1.0) < 1.0);
        assertEquals(0.0, SkirtCover.turned(5, 5, 0.0));
    }

    @Test
    void theFarViewKnowsTheSoilUnderACover() {
        assertEquals("minecraft:terracotta", SkirtCover.soilUnder("minecraft:red_sand"));
        assertEquals("minecraft:terracotta", SkirtCover.soilUnder("minecraft:orange_terracotta"));
        assertEquals("minecraft:sandstone", SkirtCover.soilUnder("minecraft:sand"));
        assertEquals("minecraft:dirt", SkirtCover.soilUnder("minecraft:podzol"));
        assertEquals("minecraft:tuff", SkirtCover.soilUnder("minecraft:basalt"));
    }
}
