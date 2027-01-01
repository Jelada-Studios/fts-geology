// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The cut a blown summit's land is brought down to. */
class SummitBlastTest {

    private static final int TOP = 300, DEPTH = 35;
    private static final long SEED = 77L;

    private static int cut(int dx, int dz) {
        return SummitBlast.cut(TOP, DEPTH, SEED, 1000 + dx, 2000 + dz, dx, dz);
    }

    @Test
    void theRimIsThirtyToFortyDownAndTheBowlUnderIt() {
        int rim = cut((int) SummitBlast.CRATER, 0);
        assertTrue(Math.abs(rim - (TOP - DEPTH)) <= 3, "rim " + rim);
        int middle = cut(0, 0);
        assertTrue(middle < rim - 10, "bowl " + middle);
        assertTrue(middle >= TOP - DEPTH - SummitBlast.BOWL - 3, "bowl not too deep " + middle);
    }

    @Test
    void itRisesOutwardOverTheFlanksAndEnds() {
        int last = Integer.MIN_VALUE / 2;
        for (int r = (int) SummitBlast.CRATER; r <= SummitBlast.REACH; r += 10) {
            int g = cut(r, 0);
            assertTrue(g > last - 5, "rises outward at " + r);
            last = g;
        }
        assertEquals(Integer.MAX_VALUE, cut(SummitBlast.REACH + 1, 0));
        assertEquals(Integer.MAX_VALUE, cut(70, 70));
    }

    @Test
    void theNewCratersLakeLiesInTheBowlAndIsHeldAllRound() {
        java.util.List<int[]> lake = SummitBlast.lakeColumns(TOP, DEPTH, SEED, 1000, 2000);
        int line = cut(0, 0) + SummitBlast.LAKE_DEPTH;
        assertTrue(lake.size() >= 40, "a lake, not a puddle: " + lake.size());
        java.util.Set<Long> in = new java.util.HashSet<>();
        for (int[] c : lake) {
            assertTrue(c[2] < line, "its floor under the line");
            int dx = c[0] - 1000, dz = c[1] - 2000;
            assertEquals(cut(dx, dz), c[2]);
            // Well inside the reach it is looked for in, and inside the crater: the reach never cut it short.
            assertTrue(dx * dx + dz * dz < (SummitBlast.LAKE_REACH - 2) * (SummitBlast.LAKE_REACH - 2), "at " + dx + "," + dz);
            in.add((long) dx << 32 | (dz & 0xFFFFFFFFL));
        }
        assertTrue(in.contains(0L), "the vent is in it");
        // Every column beside the lake that is not in it stands at the line or over it: the lava has nowhere to run.
        for (int[] c : lake) {
            int dx = c[0] - 1000, dz = c[1] - 2000;
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = dx + d[0], nz = dz + d[1];
                if (in.contains((long) nx << 32 | (nz & 0xFFFFFFFFL))) continue;
                assertTrue(cut(nx, nz) >= line, "held at " + nx + "," + nz);
            }
        }
    }

    @Test
    void theSameColumnTheSameCut() {
        assertEquals(cut(13, -21), cut(13, -21));
        double a = SummitBlast.rough(SEED, 5, 9);
        assertTrue(a >= 0 && a <= 1);
    }

    @Test
    void aMovedCoreKeepsOnlyWhatTheCutLeft() {
        SummitBlast.Blown b = new SummitBlast.Blown();
        b.x = 1000;
        b.z = 2000;
        b.top = TOP;
        b.depth = DEPTH;
        b.seed = SEED;
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        long up = net.minecraft.core.BlockPos.asLong(1003, TOP - 2, 2001);      // the old crater lake, now in the air
        long down = net.minecraft.core.BlockPos.asLong(1003, TOP - 80, 2001);   // deep under the new floor
        long far = net.minecraft.core.BlockPos.asLong(1200, TOP, 2000);         // out of the cut's reach
        tag.putLongArray("MoltenCells", new long[]{up, down});
        tag.putLongArray("SurfaceVents", new long[]{up, far});
        tag.putLongArray("SealCells", new long[]{up});
        tag.putBoolean("Sealed", true);
        net.minecraft.core.BlockPos vent = new net.minecraft.core.BlockPos(1000, TOP - 50, 2000);
        assertTrue(SummitBlast.keepCut(b, tag, vent));
        assertArrayEquals(new long[]{down, vent.asLong()}, tag.getLongArray("MoltenCells"));
        assertArrayEquals(new long[]{far}, tag.getLongArray("SurfaceVents"));
        assertEquals(0, tag.getLongArray("SealCells").length);
        assertFalse(tag.getBoolean("Sealed"));
    }

    @Test
    void theCrustOverTheOldLakeGoesWithIt() {
        SummitBlast.Blown b = new SummitBlast.Blown();
        b.x = 1000;
        b.z = 2000;
        b.top = TOP;
        b.depth = DEPTH;
        b.seed = SEED;
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putLongArray("CrustCells", new long[]{net.minecraft.core.BlockPos.asLong(1003, TOP - 2, 2001)});
        tag.putInt("QuietTicks", 90_000);
        assertTrue(SummitBlast.keepCut(b, tag, null));
        assertEquals(0, tag.getLongArray("CrustCells").length);
        assertEquals(0, tag.getInt("QuietTicks"));
        // Out of the cut's reach the crust stays, and its quiet with it.
        long far = net.minecraft.core.BlockPos.asLong(1200, TOP, 2000);
        tag.putLongArray("CrustCells", new long[]{far});
        tag.putInt("QuietTicks", 90_000);
        assertFalse(SummitBlast.keepCut(b, tag, null));
        assertArrayEquals(new long[]{far}, tag.getLongArray("CrustCells"));
        assertEquals(90_000, tag.getInt("QuietTicks"));
    }

    /** A summit blown by this version leaves no water hanging; one of an older version is looked over once, and that is kept. */
    @Test
    void onlyAnOlderVersionsSummitIsLookedOverForHangingWater() {
        SummitBlast.Store s = new SummitBlast.Store();
        SummitBlast.Blown b = new SummitBlast.Blown();
        b.x = 10;
        b.complete = true;
        s.all.add(b);
        net.minecraft.nbt.CompoundTag tag = s.save(new net.minecraft.nbt.CompoundTag());
        assertTrue(SummitBlast.Store.load(tag).all.get(0).settled);
        tag.getList("Summits", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("Settled");
        SummitBlast.Store old = SummitBlast.Store.load(tag);
        assertFalse(old.all.get(0).settled);
        assertTrue(old.all.get(0).complete, "it is not cut again");
        assertFalse(SummitBlast.Store.load(old.save(new net.minecraft.nbt.CompoundTag())).all.get(0).settled);
    }
}
