// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The ragged crater a Plinian eruption leaves: broken down on one side, its lake held all round. */
class BlastCraterTest {

    private static final int TOP = 400, X = 8557, Z = 2048;

    private static int cut(long seed, int dx, int dz) {
        return BlastCrater.cut(TOP, SummitBlast.depthOf(seed), seed, X + dx, Z + dz, dx, dz);
    }

    /** A large cone's old ground: flat for {@code flat} blocks round its summit, then falling {@code fall} a block. */
    private static double flank(double r, double flat, double fall) {
        return TOP - fall * Math.max(0, r - flat);
    }

    /** How far out the cut meets that flank, along a bearing. */
    private static int edge(long seed, double a, double flat, double fall) {
        for (int r = BlastCrater.REACH; r > 0; r--) {
            int dx = (int) Math.round(r * Math.cos(a)), dz = (int) Math.round(r * Math.sin(a));
            int g = cut(seed, dx, dz);
            if (g != Integer.MAX_VALUE && g < flank(Math.hypot(dx, dz), flat, fall)) return r;
        }
        return 0;
    }

    /** Measured on a real one (seed 12345, 4657 3160): flat to 45 blocks, then 0.62 a block. */
    @Test
    void itIsNoCircleAndItsValleyRunsOut() {
        for (long seed = 1; seed <= 60; seed++) {
            int[] e = new int[72];
            for (int i = 0; i < 72; i++) e[i] = edge(seed, i * Math.PI / 36, 45, 0.62);
            int[] s = e.clone();
            java.util.Arrays.sort(s);
            assertTrue(s[0] >= 40 && s[71] < BlastCrater.REACH, seed + ": " + s[0] + " to " + s[71]);
            assertTrue(s[71] >= 100, seed + ": the breach ends at " + s[71]);
            assertTrue(s[54] - s[4] >= 9, seed + " is round: " + s[4] + " to " + s[54]);
        }
    }

    /** At the end of its reach the cut stands over any large cone's flank: no wall of rock where it stops. */
    @Test
    void itStopsAtNoWall() {
        for (long seed = 1; seed <= 60; seed++) {
            for (double flat : new double[]{30, 45, 55}) {
                for (double fall : new double[]{0.5, 0.62, 0.8}) {
                    for (int i = 0; i < 180; i++) {
                        double a = i * Math.PI / 90;
                        int dx = (int) ((BlastCrater.REACH - 1) * Math.cos(a)), dz = (int) ((BlastCrater.REACH - 1) * Math.sin(a));
                        double under = flank(Math.hypot(dx, dz), flat, fall) - cut(seed, dx, dz);
                        assertTrue(under <= 1, seed + " " + flat + " " + fall + " at " + dx + "," + dz + ": " + under);
                    }
                }
            }
        }
    }

    @Test
    void theLakeIsHeldAndSummitBlastCanLayIt() {
        for (long seed = 1; seed <= 200; seed++) {
            int depth = SummitBlast.depthOf(seed), line = BlastCrater.line(TOP, depth, seed, X, Z);
            List<int[]> lake = BlastCrater.lake(TOP, depth, seed, X, Z);
            assertTrue(lake.size() >= 100 && lake.size() <= 900, seed + ": " + lake.size());
            Set<Long> in = new HashSet<>();
            for (int[] c : lake) in.add((long) c[0] << 32 | (c[1] & 0xFFFFFFFFL));
            assertTrue(in.contains((long) X << 32 | (Z & 0xFFFFFFFFL)), "the vent is in it");
            for (int[] c : lake) {
                assertTrue(c[2] < line && c[2] >= line - 7, seed + ": deep " + (line - c[2]));
                // The ground that has to be loaded before it is laid.
                assertTrue(Math.hypot(c[0] - X, c[1] - Z) <= SummitBlast.LAKE_REACH, seed + ": far " + (c[0] - X) + "," + (c[1] - Z));
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int nx = c[0] + d[0], nz = c[1] + d[1];
                    if (!in.contains((long) nx << 32 | (nz & 0xFFFFFFFFL))) assertTrue(cut(seed, nx - X, nz - Z) >= line);
                }
            }
        }
    }

    /** No lake runs on to the edge of the square it is looked for in: there it would end at a straight dam. */
    @Test
    void noLakeEndsAtTheEdgeOfItsSquare() {
        int cut = 0, most = 0;
        for (long seed = 1; seed <= 4000; seed++) {
            int x = (int) (seed * 7919 % 60_000) - 30_000, z = (int) (seed * 104_729 % 60_000) - 30_000;
            int far = 0;
            for (int[] c : BlastCrater.lake(TOP, SummitBlast.depthOf(seed), seed, x, z)) {
                far = Math.max(far, Math.max(Math.abs(c[0] - x), Math.abs(c[1] - z)));
            }
            most = Math.max(most, far);
            if (far >= SummitBlast.LAKE_REACH - 1) cut++;
        }
        assertEquals(0, cut, "of 4000, the widest " + most);
    }

    /** A summit an older version blew is cut again to the round bowl it has; one blown now is not. */
    @Test
    void anOlderSummitKeepsItsShape() {
        SummitBlast.Store s = new SummitBlast.Store();
        SummitBlast.Blown b = new SummitBlast.Blown();
        b.ragged = true;
        s.all.add(b);
        net.minecraft.nbt.CompoundTag tag = s.save(new net.minecraft.nbt.CompoundTag());
        assertTrue(SummitBlast.Store.load(tag).all.get(0).ragged);
        tag.getList("Summits", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("Ragged");
        assertFalse(SummitBlast.Store.load(tag).all.get(0).ragged);
    }
}
