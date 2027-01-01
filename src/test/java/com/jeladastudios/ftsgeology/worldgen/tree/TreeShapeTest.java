// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Age;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the generator, the lava, the quakes and Dynamic Trees count on in a big tree, whatever its seed. */
class TreeShapeTest {

    private static final int[][] SIX = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private static long key(int x, int y, int z) {
        return (x + 64L) << 32 | (y + 64L) << 16 | z + 64L;
    }

    private static void each(int seeds, Consumer<TreeShape> check) {
        for (Species s : Species.values()) {
            for (Age a : Age.values()) {
                for (int i = 0; i < TreeShape.VARIANTS; i++) check.accept(TreeShape.ready(s, a, i));
                for (int i = 0; i < seeds; i++) check.accept(TreeShape.of(s, a, i * 104729L - 7));
                if (s != Species.LARCH) continue;
                for (int i = 0; i < TreeShape.VARIANTS; i++) check.accept(TreeShape.ready(s, a, i, true));
                for (int i = 0; i < seeds; i++) check.accept(TreeShape.of(s, a, i * 104729L - 7, true));
            }
        }
    }

    @Test
    void staysWithinTheLimits() {
        each(200, t -> {
            String who = t.species + " " + t.age;
            assertTrue(t.height <= TreeShape.MOST_HEIGHT, who + " height " + t.height);
            assertTrue(t.reach <= TreeShape.MOST_REACH, who + " reach " + t.reach);
            assertTrue(t.wood <= TreeShape.MOST_WOOD, who + " wood " + t.wood);
            assertTrue(t.leaves <= TreeShape.MOST_LEAVES, who + " leaves " + t.leaves);
            assertTrue(t.leaves >= 30, who + " leaves " + t.leaves);
            for (int y : t.y) assertTrue(y >= 0);
            for (int i = 0; i < t.rootX.length; i++) {
                assertTrue(Math.abs(t.rootX[i]) <= 6 && Math.abs(t.rootZ[i]) <= 6, who);
                assertTrue(t.rootFrom[i] < i, who);
            }
        });
    }

    @Test
    void sameSeedSameTree() {
        for (Species s : Species.values()) {
            TreeShape a = TreeShape.of(s, Age.OLD, 77), b = TreeShape.of(s, Age.OLD, 77), c = TreeShape.of(s, Age.OLD, 78);
            assertArrayEquals(a.x, b.x);
            assertArrayEquals(a.y, b.y);
            assertArrayEquals(a.z, b.z);
            assertArrayEquals(a.part, b.part);
            assertTrue(a.x.length != c.x.length || !java.util.Arrays.equals(a.x, c.x), s + " takes no notice of its seed");
        }
    }

    /** The game's own count from every log gives each leaf the distance written on it, and none past six. */
    @Test
    void leavesNeverRot() {
        each(20, t -> {
            Map<Long, Integer> at = new HashMap<>();
            Map<Long, Integer> far = new HashMap<>();
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            for (int i = 0; i < t.x.length; i++) {
                at.put(key(t.x[i], t.y[i], t.z[i]), i);
                if (!TreeShape.isWood(t.part[i])) continue;
                far.put(key(t.x[i], t.y[i], t.z[i]), 0);
                queue.add(new int[]{t.x[i], t.y[i], t.z[i]});
            }
            while (!queue.isEmpty()) {
                int[] p = queue.poll();
                int d = far.get(key(p[0], p[1], p[2]));
                for (int[] f : SIX) {
                    long n = key(p[0] + f[0], p[1] + f[1], p[2] + f[2]);
                    Integer i = at.get(n);
                    if (i == null || far.containsKey(n)) continue;
                    far.put(n, d + 1);
                    queue.add(new int[]{p[0] + f[0], p[1] + f[1], p[2] + f[2]});
                }
            }
            for (int i = 0; i < t.x.length; i++) {
                Integer d = far.get(key(t.x[i], t.y[i], t.z[i]));
                assertTrue(d != null && d <= TreeShape.LEAF_STEPS, t.species + " leaf " + d);
                assertEquals(d.intValue(), t.distance[i]);
            }
        });
    }

    /** All the wood hangs together, corners counted, as the lava and the quakes follow it. */
    @Test
    void woodIsOnePiece() {
        each(20, t -> {
            Set<Long> wood = new HashSet<>();
            for (int i = 0; i < t.x.length; i++) if (TreeShape.isWood(t.part[i])) wood.add(key(t.x[i], t.y[i], t.z[i]));
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            queue.add(new int[]{0, 0, 0});
            assertTrue(wood.remove(key(0, 0, 0)));
            while (!queue.isEmpty()) {
                int[] p = queue.poll();
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    if (wood.remove(key(p[0] + dx, p[1] + dy, p[2] + dz))) queue.add(new int[]{p[0] + dx, p[1] + dy, p[2] + dz});
                }
            }
            assertTrue(wood.isEmpty(), t.species + " " + t.age + " has " + wood.size() + " loose logs");
        });
    }

    @Test
    void skeletonIsATree() {
        each(20, t -> {
            Set<Long> seen = new HashSet<>();
            for (int i = 0; i < t.nodeX.length; i++) {
                assertTrue(seen.add(key(t.nodeX[i], t.nodeY[i], t.nodeZ[i])));
                int p = t.parent[i];
                assertTrue(i == 0 ? p == -1 : p >= 0 && p < i);
                if (i > 0) assertEquals(1, Math.abs(t.nodeX[i] - t.nodeX[p]) + Math.abs(t.nodeY[i] - t.nodeY[p]) + Math.abs(t.nodeZ[i] - t.nodeZ[p]));
            }
        });
    }

    /** Dynamic Trees: no two kept cells touch unless one bears the other, and the way from the foot is bounded. */
    @Test
    void bareTreeHasNoLoops() {
        each(5, t -> {
            int[] up = t.bareTree(32);
            Map<Long, Integer> at = new HashMap<>();
            for (int i = 0; i < up.length; i++) {
                if (up[i] != TreeShape.LEFT_OUT) at.put(key(t.nodeX[i], t.nodeY[i], t.nodeZ[i]), i);
            }
            assertTrue(at.size() * 3 >= Math.min(90, up.length), t.species + " " + t.age + " keeps " + at.size() + " of " + up.length);
            for (int i : at.values()) {
                int far = 0;
                for (int k = i; k >= 0; k = up[k]) far++;
                assertTrue(far <= 32);
                for (int[] f : SIX) {
                    Integer j = at.get(key(t.nodeX[i] + f[0], t.nodeY[i] + f[1], t.nodeZ[i] + f[2]));
                    if (j != null) assertTrue(up[i] == j || up[j] == i);
                }
            }
        });
    }

    /** On a slope no root block hangs over nothing and none is inside the ground. */
    @Test
    void rootsLieOnTheGround() {
        TreeShape.Ground slope = (dx, dz) -> Math.floorDiv(dx + dz, 3);
        each(5, t -> {
            Set<Long> put = new HashSet<>();
            t.layRoots(slope, (x, y, z) -> assertTrue(put.add(key(x, y, z)), "written twice"));
            t.layRoots(slope, (x, y, z) -> {
                assertTrue(y >= slope.top(x, z));
                assertTrue(y == slope.top(x, z) || put.contains(key(x, y - 1, z)), t.species + " hangs");
            });
        });
    }

    @Test
    void turningKeepsTheShape() {
        for (int turn = 0; turn < 4; turn++) {
            Set<Long> seen = new HashSet<>();
            for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
                int a = TreeShape.turnX(x, z, turn), b = TreeShape.turnZ(x, z, turn);
                assertEquals(x * x + z * z, a * a + b * b);
                assertTrue(seen.add(key(a, 0, b)));
            }
        }
        assertEquals(TreeShape.WOOD_Z, TreeShape.turnPart(TreeShape.WOOD_X, 1));
        assertEquals(TreeShape.WOOD_X, TreeShape.turnPart(TreeShape.WOOD_X, 2));
    }

    /** The ready shapes are part of every world that has them: a change of this number needs a revision. */
    @Test
    void readyShapesAreFrozen() {
        assertEquals(FROZEN, hash(false));
        assertEquals(FROZEN_AUTUMN, hash(true));
    }

    private static long hash(boolean autumn) {
        long h = 0;
        for (Species s : Species.values()) if (s.autumn() == autumn) for (Age a : Age.values()) for (int i = 0; i < TreeShape.VARIANTS; i++) {
            TreeShape t = TreeShape.ready(s, a, i);
            for (int k = 0; k < t.x.length; k++) h = h * 31 + key(t.x[k], t.y[k], t.z[k]) * 17 + t.part[k];
            for (int k = 0; k < t.rootX.length; k++) h = h * 31 + key(t.rootX[k], t.rootHigh[k], t.rootZ[k]);
        }
        return h;
    }

    private static final long FROZEN = -8345528703980030099L, FROZEN_AUTUMN = 5871890262033685238L;

    /** A tree's code for Dynamic Trees walks its whole bare skeleton and nothing else, and comes back from every bough. */
    @Test
    void codesWalkTheSkeleton() {
        String letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        int[][] go = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
        for (Species s : Species.values()) for (Age a : Age.values()) for (int v = 0; v < TreeShape.VARIANTS; v++) {
            TreeShape t = TreeShape.of(s, a, v);
            int kept = 0;
            for (int p : t.bareTree(48)) if (p != TreeShape.LEFT_OUT) kept++;
            String code = TreeCode.of(t, v & 3, 48);
            java.util.Set<String> seen = new java.util.HashSet<>();
            java.util.ArrayDeque<int[]> back = new java.util.ArrayDeque<>();
            int[] at = {0, -1, 0};
            boolean end = false;
            for (int i = 0; i < code.length() * 2; i++) {
                int c = letters.indexOf(code.charAt(i / 2)) >> (i % 2 == 0 ? 3 : 0) & 7;
                if (c == 6) back.push(at.clone());
                else if (c == 7) {
                    if (back.isEmpty()) end = true;
                    else at = back.pop();
                } else {
                    assertTrue(!end);
                    for (int k = 0; k < 3; k++) at[k] += go[c][k];
                    assertTrue(seen.add(java.util.Arrays.toString(at)));
                }
            }
            assertEquals(kept, seen.size(), s + " " + a + " " + v);
        }
    }

    /** A leaning larch's stem steps aside, and both its blocks of that row stand in needles. */
    @Test
    void noBareStemInALarchCrown() {
        for (Age a : Age.values()) {
            for (int i = 0; i < 300; i++) {
                TreeShape t = i < TreeShape.VARIANTS ? TreeShape.ready(Species.LARCH, a, i, true) : TreeShape.of(Species.LARCH, a, i * 7919L, true);
                Set<Long> all = new HashSet<>();
                for (int k = 0; k < t.x.length; k++) all.add(key(t.x[k], t.y[k], t.z[k]));
                // The stem's own cells come first, each on the one before it.
                for (int k = 0; k < t.nodeX.length && (k == 0 || t.parent[k] == k - 1); k++) {
                    if (t.nodeY[k] < t.height - 9) continue;
                    for (int[] d : SIX) {
                        assertTrue(all.contains(key(t.nodeX[k] + d[0], t.nodeY[k] + d[1], t.nodeZ[k] + d[2])),
                                a + " " + i + " open at " + t.nodeX[k] + "," + t.nodeY[k] + "," + t.nodeZ[k]);
                    }
                }
            }
        }
    }
}
