// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrustRampTest {

    @Test
    void eachFrameCoversItsShare() {
        float[] p = CrustRamp.pattern();
        for (int k = 0; k < CrustRamp.FRAMES; k++) {
            int n = 0;
            for (float v : p) if (CrustRamp.covered(v, k)) n++;
            assertEquals(16 * k, n, "frame " + k);
        }
    }

    @Test
    void aCoveredPixelStaysCovered() {
        float[] p = CrustRamp.pattern();
        for (float v : p) {
            for (int k = 1; k < CrustRamp.FRAMES; k++) {
                if (CrustRamp.covered(v, k - 1)) assertTrue(CrustRamp.covered(v, k));
            }
        }
    }

    @Test
    void patternIsFixed() {
        assertSame(CrustRamp.pattern(), CrustRamp.pattern());
        float[] a = CrustRamp.makePattern(0x306C0057L), b = CrustRamp.makePattern(0x306C0057L);
        for (int i = 0; i < 256; i++) assertEquals(a[i], b[i]);
    }

    @Test
    void cracksSkinOverLast() {
        // The pixels still open in the last frame lie on the borders between cells: each has a neighbour (on the
        // torus) that is also among the last third to skin over, and the last pixels are not one lump.
        float[] p = CrustRamp.pattern();
        int open = 0, joined = 0;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (CrustRamp.covered(p[z * 16 + x], 15)) continue;
                open++;
                boolean any = false;
                for (int d = 0; d < 4; d++) {
                    int nx = Math.floorMod(x + (d == 0 ? 1 : d == 1 ? -1 : 0), 16);
                    int nz = Math.floorMod(z + (d == 2 ? 1 : d == 3 ? -1 : 0), 16);
                    if (p[nz * 16 + nx] > 0.6f) any = true;
                }
                if (any) joined++;
            }
        }
        assertEquals(16, open);
        assertTrue(joined >= 12, "open crack pixels next to other late pixels: " + joined);
    }

    @Test
    void stagesRunWarmCrackedCold() {
        float v = 0.1f; // covered from frame 2
        assertEquals(-1, CrustRamp.stage(v, 1));
        assertEquals(CrustRamp.WARM, CrustRamp.stage(v, 2));
        assertEquals(CrustRamp.WARM, CrustRamp.stage(v, 4));
        assertEquals(CrustRamp.CRACKED, CrustRamp.stage(v, 5));
        assertEquals(CrustRamp.CRACKED, CrustRamp.stage(v, 8));
        assertEquals(CrustRamp.COLD, CrustRamp.stage(v, 9));
        assertEquals(CrustRamp.COLD, CrustRamp.stage(v, 15));
    }

    @Test
    void frameFromCrust() {
        assertEquals(0, CrustRamp.frame(0, false, false));
        assertEquals(0, CrustRamp.frame(15, false, false));
        assertEquals(1, CrustRamp.frame(16, false, false));
        assertEquals(15, CrustRamp.frame(255, false, false));
        assertEquals(2, CrustRamp.frame(0, true, false));
        assertEquals(15, CrustRamp.frame(250, true, false));
        assertEquals(CrustRamp.CHANNEL_PLATES, CrustRamp.frame(0, false, true));
        assertEquals(12, CrustRamp.frame(192, false, true));
        assertEquals(0, CrustRamp.frame(-5, false, false));
        assertEquals(15, CrustRamp.frame(999, false, false));
    }

    @Test
    void scrollsOnlyFastChannels() {
        assertFalse(CrustRamp.scrolls(false, 12));
        assertFalse(CrustRamp.scrolls(true, 0));
        assertFalse(CrustRamp.scrolls(true, 7)); // 0.5 block/s = 0.4 px a tick
        assertTrue(CrustRamp.scrolls(true, 8)); // 1 block/s = 0.8 px a tick
        assertEquals(0.8, CrustRamp.pixelsPerTick(8), 1e-9);
    }

    @Test
    void scrollStepsAWholePixelAtATime() {
        double speed = CrustRamp.pixelsPerTick(8);
        int last = CrustRamp.offset(0, speed, 0);
        assertEquals(0, last);
        for (int t = 1; t < 400; t++) {
            for (int part = 0; part < 4; part++) {
                double ticks = t - 1 + part / 4.0;
                int o = CrustRamp.offset(ticks, speed, 0);
                int ox = o & 15, lx = last & 15;
                int step = Math.floorMod(ox - lx, 16);
                assertTrue(step == 0 || step == 1, "east, step " + step + " at " + ticks);
                assertEquals(0, o >> 4);
                last = o;
            }
        }
        // South: z moves, x stays.
        int o = CrustRamp.offset(10, 1.0, Math.PI / 2);
        assertEquals(0, o & 15);
        assertEquals(10, o >> 4);
        // West wraps into the top of the range.
        assertEquals(13, CrustRamp.offset(3, 1.0, Math.PI) & 15);
    }

    @Test
    void splitAtTheWrap() {
        int[] out = new int[6];
        assertEquals(1, CrustRamp.split(0, 16, 0, out));
        assertEquals(0, out[0]);
        assertEquals(16, out[1]);
        assertEquals(0, out[2]);
        assertEquals(2, CrustRamp.split(0, 16, 5, out));
        assertEquals(0, out[0]);
        assertEquals(11, out[1]);
        assertEquals(5, out[2]);
        assertEquals(11, out[3]);
        assertEquals(16, out[4]);
        assertEquals(0, out[5]);
        // A run that does not reach the wrap is one piece.
        assertEquals(1, CrustRamp.split(2, 9, 5, out));
        assertEquals(7, out[2]);
        // Every piece stays inside the picture, and the pieces tile the run.
        for (int off = 0; off < 16; off++) {
            for (int a = 0; a < 16; a++) {
                for (int b = a + 1; b <= 16; b++) {
                    int n = CrustRamp.split(a, b, off, out);
                    int at = a;
                    for (int k = 0; k < n; k++) {
                        assertEquals(at, out[3 * k]);
                        int len = out[3 * k + 1] - out[3 * k];
                        assertTrue(len > 0);
                        assertTrue(out[3 * k + 2] + len <= 16, "off " + off + " run " + a + ".." + b);
                        assertEquals(Math.floorMod(out[3 * k] + off, 16), out[3 * k + 2]);
                        at = out[3 * k + 1];
                    }
                    assertEquals(b, at);
                }
            }
        }
    }

    @Test
    void ownOffsetIsFixedAndVaries() {
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int x = -8; x < 8; x++) {
            for (int z = -8; z < 8; z++) {
                int o = CrustRamp.jitter(x, z);
                assertEquals(o, CrustRamp.jitter(x, z));
                assertTrue(o >= 0 && o < 256);
                seen.add(o);
            }
        }
        assertTrue(seen.size() > 100, "offsets differ from block to block: " + seen.size());
    }

    @Test
    void glowFallsWithCrust() {
        int last = 16;
        for (int k = 0; k < 16; k++) {
            int g = CrustRamp.glow(k);
            assertTrue(g <= last);
            last = g;
        }
        assertEquals(15, CrustRamp.glow(0));
        assertTrue(CrustRamp.glow(15) < 5);
    }
}
