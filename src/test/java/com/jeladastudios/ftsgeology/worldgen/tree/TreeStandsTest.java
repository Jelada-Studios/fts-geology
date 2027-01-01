// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeStands.Stand;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The places of the big trees: every chunk alone finds the same ones, with room between them. */
class TreeStandsTest {

    /** Bands of land, each good for one species. */
    private static final TreeStands.Land BANDS = (s, x, z) ->
            Math.floorMod(Math.floorDiv(x, 700), Species.values().length) == s.ordinal() ? 0.9 : 0;

    @Test
    void chunksAgreeWithTheWhole() {
        for (long seed : new long[]{12345L, -9L}) {
            Set<Stand> whole = new HashSet<>(TreeStands.in(seed, -1024, -512, 1023, 511, BANDS));
            Set<Stand> parts = new HashSet<>();
            for (int x = -1024; x < 1024; x += 16) {
                for (int z = -512; z < 512; z += 16) parts.addAll(TreeStands.in(seed, x, z, x + 15, z + 15, BANDS));
            }
            assertTrue(whole.size() > 50, "only " + whole.size());
            assertEquals(whole, parts);
        }
    }

    /** A chunk that asks for its surroundings gets the trees in one order, whichever chunk it is. */
    @Test
    void orderIsShared() {
        List<Stand> a = TreeStands.in(5, 0, 0, 900, 900, BANDS), b = TreeStands.in(5, 40, 40, 940, 940, BANDS);
        List<Stand> both = a.stream().filter(b::contains).toList(), same = b.stream().filter(a::contains).toList();
        assertTrue(both.size() > 1);
        assertEquals(both, same);
    }

    @Test
    void treesHaveRoom() {
        List<Stand> l = TreeStands.in(77, 0, 0, 5600, 1500, BANDS);
        Set<Species> kinds = new HashSet<>();
        for (int i = 0; i < l.size(); i++) {
            kinds.add(l.get(i).species());
            for (int j = 0; j < i; j++) {
                int dx = l.get(i).x() - l.get(j).x(), dz = l.get(i).z() - l.get(j).z();
                assertTrue(dx != 0 || dz != 0);
                int room = TreeStands.room(l.get(i).species(), l.get(j).species());
                assertTrue(dx * dx + dz * dz >= room * room);
            }
        }
        assertEquals(Species.values().length, kinds.size());
    }

    /** Big trees stay an event: at most this many of a species to a square kilometre even where all the land suits. */
    @Test
    void neverAWallOfGiants() {
        for (Species s : Species.values()) {
            if (s == Species.PLANE) continue;
            int n = TreeStands.in(3, 0, 0, 3999, 3999, (k, x, z) -> k == s ? 1 : 0).size();
            assertTrue(n / 16.0 < (s.autumn() ? 40000 : 220) && n > 100, s + " " + n / 16.0);
        }
    }

    /** Where a wood of the trees that turn is, it is close: hardly a chunk without a trunk, and past its edge no tree at all. */
    @Test
    void aWoodIsClosed() {
        for (Species s : Species.values()) {
            if (!s.autumn()) continue;
            Set<Long> held = new HashSet<>();
            for (Stand t : TreeStands.in(11, -64, -64, 1087, 1087, new TreeStands.Land() {
                @Override
                public double suits(Species k, int x, int z) {
                    return 0;
                }

                @Override
                public double wood(Species k, int x, int z) {
                    return k == s && x >= 0 && z >= 0 && x < 1024 && z < 1024 ? 1 : 0;
                }
            })) held.add((long) (t.x() >> 4) << 32 | t.z() >> 4 & 0xFFFFFFFFL);
            assertTrue(held.size() <= 64 * 64 && held.size() > 64 * 64 * 0.98, s + " " + held.size());
        }
    }

    /** A share of none leaves none of the species, a half fewer, and the trees of a grove kept are the same trees. */
    @Test
    void shareThinsTheGroves() {
        int[] n = new int[3];
        List<Stand> full = null;
        for (int i = 0; i < 3; i++) {
            double share = new double[] {1, 0.5, 0}[i];
            List<Stand> l = TreeStands.in(5, 0, 0, 4999, 4999, new TreeStands.Land() {
                @Override
                public double suits(Species k, int x, int z) {
                    return k == Species.CEDAR ? 1 : 0;
                }

                @Override
                public double share(Species k) {
                    return share;
                }
            });
            n[i] = l.size();
            if (i == 0) full = l;
            else assertTrue(l.stream().filter(full::contains).count() >= l.size() * 0.97);
        }
        assertEquals(0, n[2]);
        assertTrue(n[1] > n[0] * 0.3 && n[1] < n[0] * 0.7, n[1] + " of " + n[0]);
    }
}
