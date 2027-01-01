// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CalderaSlabsTest {

    /** Yellowstone's ring scale (CalderaPreview.yellowstoneRing: 0.9 * 1200 / 900). */
    private static final double SCALE = 1.2;

    @Test
    void sameSeedSameSlabs() {
        CalderaSlabs a = new CalderaSlabs(12345L, SCALE), b = new CalderaSlabs(12345L, SCALE),
                other = new CalderaSlabs(12346L, SCALE);
        CalderaSlabs.Spot sa = new CalderaSlabs.Spot(), sb = new CalderaSlabs.Spot(), so = new CalderaSlabs.Spot();
        int differ = 0;
        for (int x = -1000; x <= 1000; x += 7) {
            for (int z = -700; z <= 700; z += 11) {
                a.at(x + 0.5, z + 0.5, sa);
                b.at(x + 0.5, z + 0.5, sb);
                assertEquals(sa.slab, sb.slab);
                assertEquals(sa.crack, sb.crack);
                assertEquals(sa.sink, sb.sink, 0.0);
                assertArrayEquals(sa.share, sb.share, 0.0);
                if (Math.abs(other.at(x + 0.5, z + 0.5, so).sink - sa.sink) > 0.5) differ++;
            }
        }
        assertTrue(differ > 1000, "another seed, other slabs: " + differ);
    }

    @Test
    void depthTiltAndJoltsInRange() {
        CalderaSlabs s = new CalderaSlabs(-1189011055909294499L, SCALE);
        CalderaSlabs.Spot p = new CalderaSlabs.Spot(), q = new CalderaSlabs.Spot();
        double least = Double.MAX_VALUE, most = 0, sum = 0;
        int n = 0, cracks = 0;
        for (int x = -1100; x <= 1100; x += 3) {
            for (int z = -800; z <= 800; z += 3) {
                s.at(x + 0.5, z + 0.5, p);
                assertTrue(p.sink >= CalderaSlabs.SHALLOWEST && p.sink <= CalderaSlabs.DEEPEST, x + "," + z + ": " + p.sink);
                if (!p.crack) {
                    assertTrue(p.sink >= CalderaSlabs.LEAST - CalderaSlabs.TILT_REACH
                            && p.sink <= CalderaSlabs.MOST + CalderaSlabs.TILT_REACH, x + "," + z + ": " + p.sink);
                    // A gentle tilt: the next column of the same slab no more than the steepest slope away.
                    s.at(x + 1.5, z + 0.5, q);
                    if (!q.crack && q.slab == p.slab) {
                        assertTrue(Math.abs(q.sink - p.sink) <= CalderaSlabs.TILT_MOST + 1e-9, x + "," + z);
                    }
                    least = Math.min(least, p.sink);
                    most = Math.max(most, p.sink);
                    sum += p.sink;
                    n++;
                } else {
                    cracks++;
                }
                assertEquals(0, p.share[0], 0.0);
                assertEquals(1, p.share[3], 0.0);
                for (int j = 1; j <= 3; j++) assertTrue(p.share[j] > p.share[j - 1]);
                // In the ring: never deeper after fewer jolts, nothing outside it, nothing before the first.
                for (double ring : new double[]{0.2, 0.86, 0.95, 0.999}) {
                    int before = 0;
                    for (int j = 0; j <= 3; j++) {
                        int d = CalderaCollapse.sunk(ring, j, 0.3, p);
                        assertTrue(d >= before && d <= CalderaSlabs.DEEPEST);
                        before = d;
                    }
                    assertEquals(0, CalderaCollapse.sunk(ring, 0, 0.3, p));
                }
                assertEquals(0, CalderaCollapse.sunk(1.0, 3, 0.3, p));
                assertEquals(0, CalderaCollapse.sunk(1.4, 3, -0.3, p));
            }
        }
        double mean = sum / n, share = cracks / (double) (n + cracks);
        assertTrue(mean > 25 && mean < 35, "about the old thirty on the whole: " + mean);
        assertTrue(least < 16 && most > 44, least + " to " + most);
        assertTrue(share > 0.01 && share < 0.08, "cracks " + share);
    }

    @Test
    void yellowstoneHasSixtyToHundredSlabs() {
        CalderaSlabs s = new CalderaSlabs(77L, SCALE);
        CalderaSlabs.Spot p = new CalderaSlabs.Spot();
        Set<Long> slabs = new HashSet<>();
        for (int x = -1100; x <= 1100; x += 8) {
            for (int z = -800; z <= 800; z += 8) {
                if (CalderaCollapse.inRing(x, z, SCALE, 0) < 0.9) slabs.add(s.at(x, z, p).slab);
            }
        }
        assertTrue(slabs.size() >= 50 && slabs.size() <= 110, "slabs " + slabs.size());
    }

    @Test
    void smoothFloorUnchangedWithoutSlabs() {
        for (double ring = 0; ring < 1.2; ring += 0.013) {
            for (int j = 0; j <= 3; j++) {
                assertEquals(CalderaCollapse.sunk(ring, j, 0.4), CalderaCollapse.sunk(ring, j, 0.4, null));
            }
        }
    }

    /**
     * The crack mask runs on across chunk borders: each chunk read on its own (its own instance, in its own order) gives
     * the mask the whole square read in one go gives, cracks cross the borders, and no crack is broken into short
     * pieces: every piece of crack (its columns joined side by side or corner to corner) is long, or runs out of the
     * square.
     */
    @Test
    void cracksContinueAcrossChunkBorders() {
        final int chunks = 24, w = chunks * 16, x0 = -192, z0 = -192;
        boolean[] mask = new boolean[w * w];
        for (int cx = chunks - 1; cx >= 0; cx--) {
            for (int cz = 0; cz < chunks; cz++) {
                CalderaSlabs s = new CalderaSlabs(4242L, SCALE);
                CalderaSlabs.Spot p = new CalderaSlabs.Spot();
                for (int dx = 15; dx >= 0; dx--) {
                    for (int dz = 0; dz < 16; dz++) {
                        int i = cx * 16 + dx, j = cz * 16 + dz;
                        mask[i * w + j] = s.at(x0 + i + 0.5, z0 + j + 0.5, p).crack;
                    }
                }
            }
        }
        CalderaSlabs one = new CalderaSlabs(4242L, SCALE);
        CalderaSlabs.Spot p = new CalderaSlabs.Spot();
        int crossings = 0;
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < w; j++) {
                assertEquals(mask[i * w + j], one.at(x0 + i + 0.5, z0 + j + 0.5, p).crack, i + "," + j);
                if (i % 16 == 0 && i > 0 && mask[i * w + j] && mask[(i - 1) * w + j]) crossings++;
                if (j % 16 == 0 && j > 0 && mask[i * w + j] && mask[i * w + j - 1]) crossings++;
            }
        }
        assertTrue(crossings > 20, "cracks cross borders: " + crossings);
        boolean[] seen = new boolean[w * w];
        int[] q = new int[w * w];
        int pieces = 0;
        for (int start = 0; start < w * w; start++) {
            if (!mask[start] || seen[start]) continue;
            int head = 0, tail = 0, size = 0;
            boolean out = false;
            seen[start] = true;
            q[tail++] = start;
            while (head < tail) {
                int c = q[head++], i = c / w, j = c % w;
                size++;
                if (i == 0 || j == 0 || i == w - 1 || j == w - 1) out = true;
                for (int di = -1; di <= 1; di++) {
                    for (int dj = -1; dj <= 1; dj++) {
                        int a = i + di, b = j + dj;
                        if (a < 0 || b < 0 || a >= w || b >= w || seen[a * w + b] || !mask[a * w + b]) continue;
                        seen[a * w + b] = true;
                        q[tail++] = a * w + b;
                    }
                }
            }
            pieces++;
            assertTrue(out || size > 200, "a short piece of crack at " + start / w + "," + start % w + ": " + size);
        }
        assertTrue(pieces > 0);
    }
}
