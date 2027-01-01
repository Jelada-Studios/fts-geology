// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaAftermathTest {

    @Test
    void eachPartReachesAsFarAsItDidLive() {
        int all = CalderaAftermath.SHOCK | CalderaAftermath.CURRENT | CalderaAftermath.COLLAPSE | CalderaAftermath.ASH
                | CalderaAftermath.BOIL;
        assertEquals(all, CalderaAftermath.parts(0, 0, 8, 8), "at the vent");
        // Two kilometres east: past the ring, inside the wave, the current and the ash.
        int east = CalderaAftermath.parts(125, 0, 8, 8);
        assertEquals(CalderaAftermath.SHOCK | CalderaAftermath.CURRENT | CalderaAftermath.ASH, east);
        // Four kilometres north: the current's ellipse is narrow that way, the wave is spent, the ash still falls.
        assertEquals(CalderaAftermath.ASH, CalderaAftermath.parts(0, -250, 8, 8));
        // Just outside the ring (900 blocks east): no collapse, but its water is boiled off.
        assertTrue((CalderaAftermath.parts(62, 0, 8, 8) & CalderaAftermath.BOIL) != 0);
        assertEquals(0, CalderaAftermath.parts(62, 0, 8, 8) & CalderaAftermath.COLLAPSE);
        // Six kilometres off: nothing.
        assertEquals(0, CalderaAftermath.parts(375, 0, 8, 8));
    }

    @Test
    void aPlinianEruptionsPartsReachItsOwnSize() {
        EruptionProfile p = EruptionProfile.PLINIAN;
        int shock = CalderaAftermath.SHOCK, current = CalderaAftermath.CURRENT, ash = CalderaAftermath.ASH;
        // At the vent: the wave, the current and the ash, and never a collapse or a boiling ring.
        assertEquals(shock | current | ash, CalderaAftermath.parts(0, 0, 8, 8, 1, 0, true, p));
        // The wave out to 350 blocks only.
        assertTrue((CalderaAftermath.parts(21, 0, 8, 8, 1, 0, true, p) & shock) != 0, "330 blocks east");
        assertEquals(0, CalderaAftermath.parts(25, 0, 8, 8, 1, 0, true, p) & shock, "390 blocks east");
        // Its current 1925 blocks out along its long way, 1050 across: 1500 east is in it, 1200 north is not.
        assertEquals(current | ash, CalderaAftermath.parts(93, 0, 8, 8, 1, 0, true, p));
        assertEquals(ash, CalderaAftermath.parts(0, -75, 8, 8, 1, 0, true, p));
        // Two kilometres east: past its current and its ash (1750); a caldera's still reaches there.
        assertEquals(0, CalderaAftermath.parts(125, 0, 8, 8, 1, 0, true, p));
        assertEquals(shock | current | ash, CalderaAftermath.parts(125, 0, 8, 8, 1, 0, true, EruptionProfile.CALDERA));
        // Turned with its scene: the long way north instead.
        assertTrue((CalderaAftermath.parts(0, -93, 8, 8, 1, Math.PI / 2, true, p) & current) != 0);
        assertEquals(0, CalderaAftermath.parts(93, 0, 8, 8, 1, Math.PI / 2, true, p) & current);
    }

    @Test
    void theFinalFrontIsTheEruptionsSpace() {
        assertEquals(1.0, CalderaAftermath.finalFront(EruptionProfile.CALDERA), 1e-9);
        assertEquals(0.35, CalderaAftermath.finalFront(EruptionProfile.PLINIAN), 1e-9);
        double front = CalderaAftermath.finalFront(EruptionProfile.PLINIAN);
        assertTrue(CalderaFallout.inCurrent(1_900, 0, front, 0) < 1);
        assertTrue(CalderaFallout.inCurrent(1_950, 0, front, 0) > 1);
        assertTrue(CalderaFallout.inCurrent(0, 1_040, front, 0) < 1);
        assertTrue(CalderaFallout.inCurrent(0, 1_060, front, 0) > 1);
    }

    @Test
    void onlyACalderaIsTakenUpAgainFromTheAftermath() {
        assertTrue(EruptionProfile.CALDERA.aftermath());
        assertTrue(EruptionProfile.CALDERA.resumesFromAftermath());
        assertTrue(EruptionProfile.PLINIAN.aftermath());
        assertFalse(EruptionProfile.PLINIAN.resumesFromAftermath());
        assertFalse(EruptionProfile.summit(300).aftermath());
    }

    @Test
    void theKindIsKeptWithTheWorld() {
        CalderaAftermath.Store s = new CalderaAftermath.Store();
        CalderaAftermath.Kept caldera = new CalderaAftermath.Kept(new net.minecraft.core.BlockPos(100, 70, -200), 11L, 500L,
                0.5f, -0.5f, 1.2f, 4.07f);
        CalderaAftermath.Kept plinian = new CalderaAftermath.Kept(EruptionProfile.Kind.PLINIAN,
                new net.minecraft.core.BlockPos(-3000, 180, 4000), 22L, 90_000L, 0.1f, 0.2f, 1f, 0f);
        plinian.repair = true;
        plinian.done.put(12345L, (byte) CalderaAftermath.CURRENT);
        s.kept.add(caldera);
        s.kept.add(plinian);
        CalderaAftermath.Store back = CalderaAftermath.Store.load(s.save(new net.minecraft.nbt.CompoundTag()));
        assertEquals(2, back.kept.size());
        assertEquals(EruptionProfile.Kind.CALDERA, back.kept.get(0).kind);
        assertFalse(back.kept.get(0).repair);
        CalderaAftermath.Kept p = back.kept.get(1);
        assertEquals(EruptionProfile.Kind.PLINIAN, p.kind);
        assertTrue(p.repair);
        assertEquals(22L, p.seed);
        assertEquals(90_000L, p.start);
        assertEquals(new net.minecraft.core.BlockPos(-3000, 180, 4000), p.origin);
        assertEquals(CalderaAftermath.CURRENT, p.done.get(12345L));
        assertSame(EruptionProfile.PLINIAN, p.profile());

        // Saved before kinds were kept: a caldera's. A kind never kept, or one this jar does not know: let go.
        net.minecraft.nbt.CompoundTag old = new net.minecraft.nbt.CompoundTag();
        assertEquals(EruptionProfile.Kind.CALDERA, CalderaAftermath.kindOf(old));
        old.putString("Kind", "SUMMIT");
        assertNull(CalderaAftermath.kindOf(old));
        old.putString("Kind", "SOMETHING_NEW");
        assertNull(CalderaAftermath.kindOf(old));
        net.minecraft.nbt.CompoundTag saved = s.save(new net.minecraft.nbt.CompoundTag());
        ((net.minecraft.nbt.CompoundTag) saved.getList("Plinian", net.minecraft.nbt.Tag.TAG_COMPOUND).get(0))
                .putString("Kind", "SOMETHING_NEW");
        assertEquals(1, CalderaAftermath.Store.load(saved).kept.size());
    }

    @Test
    void theAshThatFellIsKeptWithTheWorld() {
        CalderaAftermath.Store s = new CalderaAftermath.Store();
        CalderaAftermath.Kept k = new CalderaAftermath.Kept(net.minecraft.core.BlockPos.ZERO, 11L, 500L, 0, 0, 1, 0);
        k.fell.put(12345L, 900);
        k.fell.put(-7L, 30);
        s.kept.add(k);
        CalderaAftermath.Kept back = CalderaAftermath.Store.load(s.save(new net.minecraft.nbt.CompoundTag())).kept.get(0);
        assertEquals(900, back.fell.get(12345L));
        assertEquals(30, back.fell.get(-7L));
        assertEquals(0, back.fell.get(1L));
    }

    @Test
    void onlyTheAshThatIsMissingIsLaidLater() {
        // Nothing fell there live: all that is due.
        assertEquals(8, CalderaAftermath.missingAsh(8, 0, 256, 1, 1), 1e-9);
        // Half of it did: the other half, so the chunk comes out as deep as its neighbours on either side.
        assertEquals(4, CalderaAftermath.missingAsh(8, 1_024, 256, 1, 1), 1e-9);
        // Just short of its whole fall: next to nothing, as a chunk that has had it gets none.
        assertTrue(CalderaAftermath.missingAsh(8, 2_040, 256, 1, 1) < 0.05);
        assertEquals(0, CalderaAftermath.missingAsh(8, 3_000, 256, 1, 1), 1e-9);
        // A chunk a quarter land, its fall counted on that quarter.
        assertEquals(0, CalderaAftermath.missingAsh(8, 625, 64, 1, 1), 1e-9);
        assertEquals(4, CalderaAftermath.missingAsh(8, 256, 64, 1, 1), 1e-9);
        // The shorter Plinian eruption's whole fall is less.
        double time = EruptionProfile.PLINIAN.time();
        assertEquals(4, CalderaAftermath.missingAsh(8, (int) Math.round(1_024 * time), 256, 1, time), 0.02);
        // All water: nothing to go by, and nothing is laid there anyway.
        assertEquals(8, CalderaAftermath.missingAsh(8, 10, 0, 1, 1), 1e-9);
    }

    @Test
    void aPlinianRecordIsSavedWhereAnOlderJarDoesNotReadIt() {
        CalderaAftermath.Store s = new CalderaAftermath.Store();
        s.kept.add(new CalderaAftermath.Kept(net.minecraft.core.BlockPos.ZERO, 11L, 500L, 0, 0, 1, 0));
        s.kept.add(new CalderaAftermath.Kept(EruptionProfile.Kind.PLINIAN, net.minecraft.core.BlockPos.ZERO, 22L, 900L,
                0, 0, 1, 0));
        net.minecraft.nbt.CompoundTag saved = s.save(new net.minecraft.nbt.CompoundTag());
        // The caldera's alone under the list an older jar reads, every one there taken for a caldera's.
        assertEquals(1, saved.getList("Eruptions", net.minecraft.nbt.Tag.TAG_COMPOUND).size());
        assertEquals(1, saved.getList("Plinian", net.minecraft.nbt.Tag.TAG_COMPOUND).size());
        assertEquals("Eruptions", CalderaAftermath.listOf(EruptionProfile.Kind.CALDERA));
        assertEquals("Plinian", CalderaAftermath.listOf(EruptionProfile.Kind.PLINIAN));

        // Saved by the jar before, its kind inside "Eruptions", and begun before the caldera's: read as a Plinian one,
        // the two in the order begun.
        net.minecraft.nbt.CompoundTag before = saved.copy();
        net.minecraft.nbt.CompoundTag p = (net.minecraft.nbt.CompoundTag) before.getList("Plinian",
                net.minecraft.nbt.Tag.TAG_COMPOUND).get(0);
        p.putLong("Start", 100L);
        before.remove("Plinian");
        before.getList("Eruptions", net.minecraft.nbt.Tag.TAG_COMPOUND).add(p);
        CalderaAftermath.Store back = CalderaAftermath.Store.load(before);
        assertEquals(2, back.kept.size());
        assertEquals(EruptionProfile.Kind.PLINIAN, back.kept.get(0).kind);
        assertEquals(100L, back.kept.get(0).start);
        assertEquals(EruptionProfile.Kind.CALDERA, back.kept.get(1).kind);
        // And saved again, each where it belongs.
        net.minecraft.nbt.CompoundTag again = back.save(new net.minecraft.nbt.CompoundTag());
        assertEquals(1, again.getList("Eruptions", net.minecraft.nbt.Tag.TAG_COMPOUND).size());
        assertEquals(1, again.getList("Plinian", net.minecraft.nbt.Tag.TAG_COMPOUND).size());
    }

    @Test
    void aStoppedEruptionIsRememberedWithTheWorld() {
        CalderaAftermath.Store s = new CalderaAftermath.Store();
        assertFalse(s.save(new net.minecraft.nbt.CompoundTag()).contains("Stopped"));
        s.stopped(22L, 900L);
        s.stopped(22L, 900L);
        assertEquals(2, s.stopped.size());
        CalderaAftermath.Store back = CalderaAftermath.Store.load(s.save(new net.minecraft.nbt.CompoundTag()));
        assertTrue(back.wasStopped(22L, 900L));
        assertFalse(back.wasStopped(22L, 901L));
        assertFalse(back.wasStopped(23L, 900L));
        // The latest few only.
        for (int i = 0; i < CalderaAftermath.STOPPED_KEPT; i++) back.stopped(100L + i, i);
        assertFalse(back.wasStopped(22L, 900L));
        assertTrue(back.wasStopped(100L, 0L));
        assertEquals(2 * CalderaAftermath.STOPPED_KEPT, back.stopped.size());
    }

    @Test
    void heldColumnsAreKeptWithTheWorld() {
        CalderaAftermath.Store s = new CalderaAftermath.Store();
        CalderaAftermath.Kept k = new CalderaAftermath.Kept(new net.minecraft.core.BlockPos(100, 70, -200), 11L, 500L,
                0.5f, -0.5f, 1.2f, 4.07f);
        s.kept.add(k);
        long chunk = (long) -3 << 32 | (7 & 0xFFFFFFFFL);
        int collapsed = CalderaAftermath.COLLAPSE | CalderaAftermath.CURRENT;
        k.done.put(chunk, (byte) collapsed);
        int[] cols = {CalderaCollapse.pack(0, 0), CalderaCollapse.pack(17, 1), CalderaCollapse.pack(255, 2)};
        assertTrue(CalderaAftermath.setHeld(k, -3, 7, cols));
        assertEquals(collapsed | CalderaAftermath.HELD, k.done.get(chunk) & 0xFF);
        // The same again: nothing to save.
        assertFalse(CalderaAftermath.setHeld(k, -3, 7, cols.clone()));

        net.minecraft.nbt.CompoundTag saved = s.save(new net.minecraft.nbt.CompoundTag());
        CalderaAftermath.Store back = CalderaAftermath.Store.load(saved);
        CalderaAftermath.Kept b = back.kept.get(0);
        assertArrayEquals(cols, b.held.get(chunk));
        assertEquals(1, b.held.size());
        assertEquals(collapsed | CalderaAftermath.HELD, b.done.get(chunk) & 0xFF);

        // Saved without the bit (a record mended by hand): given it on load.
        net.minecraft.nbt.CompoundTag e = (net.minecraft.nbt.CompoundTag) saved.getList("Eruptions",
                net.minecraft.nbt.Tag.TAG_COMPOUND).get(0);
        e.putByteArray("Parts", new byte[]{(byte) collapsed});
        assertEquals(collapsed | CalderaAftermath.HELD, CalderaAftermath.Store.load(saved).kept.get(0).done.get(chunk) & 0xFF);

        // All let down: the list and the bit go, the parts stay, and nothing is saved for it.
        assertTrue(CalderaAftermath.setHeld(b, -3, 7, new int[0]));
        assertNull(b.held.get(chunk));
        assertEquals(collapsed, b.done.get(chunk) & 0xFF);
        assertFalse(back.save(new net.minecraft.nbt.CompoundTag()).getList("Eruptions", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .getCompound(0).contains("Held"));
        // An older record with none.
        assertTrue(CalderaAftermath.Store.load(new net.minecraft.nbt.CompoundTag()).kept.isEmpty());
    }

    @Test
    void plinianEruptionsNeverPushACalderaOut() {
        java.util.List<CalderaAftermath.Kept> kept = new java.util.ArrayList<>();
        kept.add(new CalderaAftermath.Kept(net.minecraft.core.BlockPos.ZERO, 1L, 0L, 0, 0, 1, 0));
        for (int i = 0; i < 6; i++) {
            kept.add(new CalderaAftermath.Kept(EruptionProfile.Kind.PLINIAN, net.minecraft.core.BlockPos.ZERO, 10L + i,
                    100L * (i + 1), 0, 0, 1, 0));
            CalderaAftermath.evict(kept, EruptionProfile.Kind.PLINIAN);
        }
        assertEquals(5, kept.size());
        assertEquals(EruptionProfile.Kind.CALDERA, kept.get(0).kind);
        // The oldest Plinian ones let go: those of seeds 10 and 11.
        assertEquals(12L, kept.get(1).seed);
        assertEquals(15L, kept.get(4).seed);
    }

    @Test
    void aChunkMostlyUnderAshIsTakenForDone() {
        assertTrue(CalderaAftermath.mostAshed(16, 9));
        assertFalse(CalderaAftermath.mostAshed(16, 8));
        assertTrue(CalderaAftermath.mostAshed(4, 3));
        // Too little land looked at to tell (a chunk mostly under water): done again.
        assertFalse(CalderaAftermath.mostAshed(3, 3));
        assertFalse(CalderaAftermath.mostAshed(0, 0));
    }

    @Test
    void theCollapseReachesEveryChunkWithAColumnInTheRing() {
        // Turned and scaled as Yellowstone's: any chunk with a column under 1 (the outer step) is let in.
        double scale = 1.2, turn = 4.07;
        for (int cx = -90; cx <= 90; cx++) {
            for (int cz = -90; cz <= 90; cz++) {
                double least = Double.MAX_VALUE;
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        least = Math.min(least, CalderaCollapse.inRing(cx * 16 + dx + 0.5, cz * 16 + dz + 0.5, scale, turn));
                    }
                }
                if (least < 1) {
                    assertTrue(CalderaCollapse.reaches(cx, cz, 0, 0, scale, turn), cx + "," + cz);
                    assertTrue((CalderaAftermath.parts(cx, cz, 0, 0, scale, turn) & CalderaAftermath.COLLAPSE) != 0, cx + "," + cz);
                }
                // And none far outside it.
                if (least > 1.1) assertFalse(CalderaCollapse.reaches(cx, cz, 0, 0, scale, turn), cx + "," + cz);
            }
        }
    }

    @Test
    void theLookRoundAPlayerPassesNoColumnOfTheViewBy() {
        for (int view : new int[]{3, 9, 33}) {
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (long tick = 1_000_003; tick < 1_000_003 + 2L * view + 1; tick++) {
                int column = CalderaAftermath.lookColumn(tick, view);
                assertTrue(column >= -view && column <= view, "column " + column + " of a view of " + view);
                seen.add(column);
            }
            assertEquals(2 * view + 1, seen.size(), "every column once a round");
        }
    }

    @Test
    void aChunkIsOwedWhatItHasNotHad() {
        int current = CalderaAftermath.CURRENT, ash = CalderaAftermath.ASH, held = CalderaAftermath.HELD;
        assertTrue(CalderaAftermath.owes(current | ash, 0, false));
        // Ashed while the eruption ran, but the current passed it by.
        assertTrue(CalderaAftermath.owes(current | ash, ash, false));
        assertFalse(CalderaAftermath.owes(current | ash, current | ash, true));
        assertFalse(CalderaAftermath.owes(0, 0, true));
        // Columns left standing for a build: looked at again as it loads only, not at each look round a player.
        assertTrue(CalderaAftermath.owes(current | ash, (byte) (current | ash | held), true));
        assertFalse(CalderaAftermath.owes(current | ash, (byte) (current | ash | held), false));
    }
}
