// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A river's dry bank (RIVER_BANKS): the ground lies back from a lip over the water to the valley floor, never lower. */
class BankProfileTest {

    private static final double EPS = 1e-9;

    @Test
    void theBankBeginsWhereTheWallReachesTheWatersTopBlock() {
        // A river 3 either side, water 70.4 (top block 70), bed 67.4: the wall reaches 70.5 at 3 + 3.1 / 2 out.
        assertEquals(4.55, BankProfile.from(3.0, 67.4, 70, 2.0), EPS);
        assertEquals(71.5, BankProfile.lip(70), EPS);
    }

    @Test
    void aStraightBankSlopesFromTheLipToTheValleyFloor() {
        BankProfile.Bank b = new BankProfile.Bank(71.5, 4.55, 4.0, 0.0, 1.0, 0f);
        double ground = 73.2;
        assertEquals(71.5, BankProfile.height(ground, b, 0.0, 1.0), EPS);
        double last = BankProfile.height(ground, b, 0.0, 1.0);
        for (double out = 0.25; out < 4.0; out += 0.25) {
            double y = BankProfile.height(ground, b, out, 1.0);
            assertTrue(y >= last - EPS, "rises outward at " + out);
            assertTrue(y >= b.lip() - EPS && y <= ground + EPS);
            last = y;
        }
        // Past its width, and before its beginning, the ground as it was.
        assertEquals(ground, BankProfile.height(ground, b, 4.0, 1.0), EPS);
        assertEquals(ground, BankProfile.height(ground, b, -0.1, 1.0), EPS);
        // Its end meets the valley floor without a step: the last block before it is within a few hundredths.
        assertTrue(ground - BankProfile.height(ground, b, 3.99, 1.0) < 0.01);
    }

    @Test
    void theBankNeverRaisesGroundAndNeverWorksInOldWorlds() {
        BankProfile.Bank b = new BankProfile.Bank(71.5, 4.55, 4.0, 0.0, 1.0, 0f);
        // Ground already under the lip is left: the bank only lowers.
        assertEquals(71.0, BankProfile.height(71.0, b, 1.0, 1.0), EPS);
        assertEquals(80.0, BankProfile.height(80.0, null, 1.0, 1.0), EPS);
    }

    @Test
    void aHighValleySideKeepsSomeOfItsStep() {
        BankProfile.Bank b = new BankProfile.Bank(71.5, 4.55, 4.0, 0.0, 1.0, 0f);
        // Ten blocks over the lip: six are taken at the lip, four stand.
        assertEquals(81.5 - BankProfile.DROP_MOST, BankProfile.height(81.5, b, 0.0, 1.0), EPS);
    }

    @Test
    void aBankHalfLaidIsHalfWayBetween() {
        BankProfile.Bank full = new BankProfile.Bank(71.5, 4.55, 4.0, 0.0, 1.0, 0f);
        BankProfile.Bank half = new BankProfile.Bank(71.5, 4.55, 4.0, 0.0, 0.5, 0f);
        double g = 74.0, y = BankProfile.height(g, full, 1.0, 1.0);
        assertEquals((g + y) / 2.0, BankProfile.height(g, half, 1.0, 1.0), EPS);
    }

    @Test
    void widerOnAWideRiverAndAlwaysShortOfTheReach() {
        assertEquals(BankProfile.WIDE_LEAST, BankProfile.width(0.0, 1.0), EPS);
        assertEquals(2.25, BankProfile.width(0.5, 1.0), EPS);
        assertEquals(4.0, BankProfile.width(4.0, 1.0), EPS);
        assertEquals(BankProfile.WIDE_MOST, BankProfile.width(30.0, 1.0), EPS);
        assertEquals(2.0 * BankProfile.WIDE_MOST, BankProfile.width(60.0, 2.0), EPS);
        double room = BankProfile.room(24.6, 18.0, 1.0);
        assertEquals(4.6, room, EPS);
        assertTrue(BankProfile.sideWidth(7.0, 1.0, true, room) <= room);
        assertTrue(BankProfile.widest(7.0, room) <= room);
    }

    @Test
    void theInnerBankIsAWideLowBarAndTheOuterANarrowCutBank() {
        double lip = BankProfile.lip(70);
        // A straight reach has no sides.
        assertEquals(lip, BankProfile.sideLip(lip, 0.0, true), EPS);
        assertEquals(lip, BankProfile.sideLip(lip, 0.0, false), EPS);
        assertEquals(4.0, BankProfile.sideWidth(4.0, 0.0, true, 100), EPS);
        assertEquals(4.0, BankProfile.sideWidth(4.0, 0.0, false, 100), EPS);
        assertEquals(0.0, BankProfile.sideFlat(0.0, true), EPS);
        // A sharp bend: the inner lip is level with the water's top block, the bank wider and flat at first.
        assertEquals(70.5, BankProfile.sideLip(lip, 0.6, true), EPS);
        assertTrue(BankProfile.sideWidth(4.0, 0.6, true, 100) > 7.0);
        assertEquals(0.3, BankProfile.sideFlat(0.6, true), EPS);
        // The outer bank narrower and its lip higher.
        assertTrue(BankProfile.sideWidth(4.0, 0.6, false, 100) < 2.5);
        assertTrue(BankProfile.sideLip(lip, 0.6, false) > lip);
        assertEquals(0.0, BankProfile.sideFlat(0.6, false), EPS);
    }

    @Test
    void theBarsFlatStaysAtItsLip() {
        double wide = BankProfile.sideWidth(4.0, 0.8, true, 100);
        BankProfile.Bank b = new BankProfile.Bank(70.5, 4.55, wide, BankProfile.sideFlat(0.8, true), 1.0, 0.8f);
        assertEquals(70.5, BankProfile.height(73.0, b, 0.3 * wide, 1.0), EPS);
        assertTrue(BankProfile.height(73.0, b, 0.7 * wide, 1.0) > 70.5);
        // The flat is 0.4 of 8.8 blocks: a bar from the water's edge to a block inside its outer end.
        assertTrue(b.bar(4.55));
        assertTrue(b.bar(4.55 + 2.0));
        assertFalse(b.bar(4.55 + 3.0));
        assertFalse(b.bar(4.55 + 0.9 * wide));
        // A gentle bend's inner bank, and any outer bank, is no bar.
        assertFalse(new BankProfile.Bank(71.5, 4.55, 4.0, 0.05, 1.0, 0.1f).bar(4.6));
        assertFalse(new BankProfile.Bank(72.0, 4.55, 2.0, 0.0, 1.0, -0.8f).bar(4.6));
    }

    @Test
    void aBarOnlyWhereItReadsAsOne() {
        // A gentle bend, though its flat is wide: no bar.
        assertFalse(BankProfile.onBar(0.5, 14.0, 0.19, 1.0, 0.38f));
        assertTrue(BankProfile.onBar(0.5, 12.0, 0.3, 1.0, 0.6f));
        // A bank only partly laid stands over the lip: no bar.
        assertFalse(BankProfile.onBar(0.5, 12.0, 0.3, 0.8, 0.6f));
        // A flat too narrow for a run of bar columns: none.
        assertFalse(BankProfile.onBar(0.5, 7.6, 0.3, 1.0, 0.6f));
        // Only the flat's inside, never its outer block.
        assertTrue(BankProfile.onBar(2.4, 10.0, 0.35, 1.0, 0.7f));
        assertFalse(BankProfile.onBar(2.6, 10.0, 0.35, 1.0, 0.7f));
        assertFalse(BankProfile.onBar(-0.1, 10.0, 0.35, 1.0, 0.7f));
    }

    @Test
    void highBarsAreGravel() {
        for (double n = -1.0; n <= 1.0; n += 0.05) assertFalse(BankProfile.barSand(13, n));
        assertTrue(BankProfile.barSand(12, 0.0));
        assertTrue(BankProfile.barSand(3, -0.9));
        assertFalse(BankProfile.barSand(3, 0.6));
    }

    @Test
    void lakesAndOtherRiversFadeTheBank() {
        assertEquals(1.0, BankProfile.lakeFade(Double.MAX_VALUE, 1.0), EPS);
        assertEquals(0.0, BankProfile.lakeFade(BankProfile.LAKE_CLEAR, 1.0), EPS);
        assertEquals(1.0, BankProfile.lakeFade(BankProfile.LAKE_CLEAR + BankProfile.LAKE_OVER, 1.0), EPS);
        assertEquals(1.0, BankProfile.apartFade(Double.MAX_VALUE, 2.0, 4.0), EPS);
        // Half way between two rivers there is no bank.
        assertEquals(0.0, BankProfile.apartFade(3.0, 3.0, 4.0), EPS);
        assertEquals(1.0, BankProfile.apartFade(20.0, 3.0, 4.0), EPS);
        // A gorge keeps its walls.
        assertEquals(1.0, BankProfile.cutFade(0.0, 1.0), EPS);
        assertEquals(0.5, BankProfile.cutFade(BankProfile.CUT_CLEAR / 2.0, 1.0), EPS);
        assertEquals(0.0, BankProfile.cutFade(BankProfile.CUT_CLEAR, 1.0), EPS);
    }

    @Test
    void higherWaterNearHoldsTheLipLevelWithItsTopBlock() {
        // No higher water near: a block over the river's own top block, a bar level with it, a cut bank higher.
        assertEquals(71.5, BankProfile.lip(70, 70, 0.0, false), EPS);
        assertEquals(70.5, BankProfile.lip(70, 70, 0.6, true), EPS);
        assertEquals(72.1, BankProfile.lip(70, 70, 0.6, false), EPS);
        // Water a fraction higher across one block line: the lip stays a block over the river's own water, which is
        // level with the higher water's top block; no two-block step.
        assertEquals(71.5, BankProfile.lip(70, 71, 0.0, false), EPS);
        // A bar beside it is held level with the higher water, never under it.
        assertEquals(71.5, BankProfile.lip(70, 71, 0.6, true), EPS);
        // Water two blocks higher (a fall close by) still holds the bank level with its own top block.
        assertEquals(72.5, BankProfile.lip(70, 72, 0.0, false), EPS);
        for (int g = 70; g <= 75; g++) {
            for (double bend = 0.0; bend <= 1.0; bend += 0.1) {
                assertTrue(Math.floor(BankProfile.lip(70, g, bend, true)) >= g);
                assertTrue(Math.floor(BankProfile.lip(70, g, bend, false)) >= g);
            }
        }
    }

    @Test
    void theGuardReadsASlopingLengthsWaterAhead() {
        // A flat length: its water where the column stands.
        assertEquals(70.4, BankProfile.guardWater(70.4, 70.4, 0.5, 20.0), EPS);
        // A length falling a block over twenty: read two blocks toward its higher end, a tenth of a block up.
        assertEquals(70.6, BankProfile.guardWater(71.0, 70.0, 0.5, 20.0), EPS);
        assertEquals(70.6, BankProfile.guardWater(70.0, 71.0, 0.5, 20.0), EPS);
        // A short length is read no higher than its rise along all of it.
        assertEquals(71.5, BankProfile.guardWater(70.0, 71.0, 0.5, 1.0), EPS);
        // A pond's disc has no length.
        assertEquals(70.4, BankProfile.guardWater(70.4, 70.4, 0.0, 0.0), EPS);
    }

    @Test
    void aFlushLipStillHoldsTheWater() {
        // RIVER_REACHES: level with the water's top block at share 0, a block over it at 1, never under what holds it.
        assertEquals(70.5, BankProfile.lip(70, 0.0), EPS);
        assertEquals(71.5, BankProfile.lip(70, 1.0), EPS);
        assertTrue(BankProfile.lip(70, 70, 0.0, false, 0.0) >= BankProfile.held(70) - EPS);
        for (double share = 0.0; share <= 1.0 + EPS; share += 0.05) {
            assertTrue(Math.floor(BankProfile.lip(70, share)) >= 70);
            for (double bend = 0.0; bend <= 1.0 + EPS; bend += 0.1) {
                assertTrue(Math.floor(BankProfile.lip(70, 70, bend, true, share)) >= 70);
                assertTrue(Math.floor(BankProfile.lip(70, 70, bend, false, share)) >= 70);
                assertTrue(Math.floor(BankProfile.lip(70, 72, bend, false, share)) >= 72);
            }
        }
        // The share by the curb's noise: level low, a block over high, always 0 to 1 and never falling as it rises.
        assertEquals(0.0, BankProfile.curbShare(-1.0), EPS);
        assertEquals(1.0, BankProfile.curbShare(1.0), EPS);
        double last = -1.0;
        for (double n = -1.0; n <= 1.0 + EPS; n += 0.01) {
            double s = BankProfile.curbShare(n);
            assertTrue(s >= 0.0 && s <= 1.0 && s >= last - EPS);
            last = s;
        }
        assertEquals(0.75, BankProfile.wideShare(-1.0), EPS);
        assertEquals(1.25, BankProfile.wideShare(2.0), EPS);
    }

    @Test
    void aCutBankKeepsItsStep() {
        // An outer bend of OUTER_CURB with the curb's share at 0 still has the whole curb and its lift.
        assertTrue(BankProfile.lip(70, 70, 0.3, false, 0.0) >= 71.5 + BankProfile.OUTER_LIFT * 0.3 - EPS);
        assertEquals(BankProfile.lip(70, 70, 0.6, false), BankProfile.lip(70, 70, 0.6, false, 0.0), EPS);
    }

    @Test
    void aPointBarIsAsItWas() {
        // The tightest inner bend: level with the water whatever the curb's share.
        assertEquals(70.5, BankProfile.lip(70, 70, 1.0, true, 0.0), EPS);
        assertEquals(70.5, BankProfile.lip(70, 70, 1.0, true, 1.0), EPS);
        assertEquals(BankProfile.lip(70, 70, 1.0, true), BankProfile.lip(70, 70, 1.0, true, 1.0), EPS);
    }

    @Test
    void theSlopingRampStartsRisingAtTheLip() {
        assertEquals(0.0, BankProfile.ramp(0.0, 0.0, 0.4), EPS);
        assertEquals(1.0, BankProfile.ramp(1.0, 0.0, 0.4), EPS);
        double last = -1.0;
        for (int i = 0; i <= 100; i++) {
            double r = BankProfile.ramp(i / 100.0, 0.0, 0.4);
            assertTrue(r >= last - EPS, "rises at " + i);
            last = r;
        }
        assertTrue(BankProfile.ramp(0.1, 0.0, 0.4) > BankProfile.ramp(0.1, 0.0));
        // With none of it straight, exactly the smooth curve every world made before lays.
        for (double f = 0.0; f <= 0.5 + EPS; f += 0.1) {
            for (double t = 0.0; t <= 1.0 + EPS; t += 0.05) {
                assertEquals(BankProfile.ramp(t, f), BankProfile.ramp(t, f, 0.0), 0.0);
            }
        }
    }

    @Test
    void theBankStillNeverRaisesGround() {
        BankProfile.Bank b = new BankProfile.Bank(70.5, 4.55, 4.0, 0.0, 1.0, 0f, BankProfile.RAMP_LINEAR);
        assertEquals(71.0, BankProfile.height(71.0, new BankProfile.Bank(71.5, 4.55, 4.0, 0.0, 1.0, 0f,
                BankProfile.RAMP_LINEAR), 1.0, 1.0), EPS);
        double ground = 73.2, last = BankProfile.height(ground, b, 0.0, 1.0);
        assertEquals(70.5, last, EPS);
        for (double out = 0.25; out < 4.0; out += 0.25) {
            double y = BankProfile.height(ground, b, out, 1.0);
            assertTrue(y >= last - EPS, "rises outward at " + out);
            assertTrue(y >= b.lip() - EPS && y <= ground + EPS);
            last = y;
        }
        assertEquals(ground, BankProfile.height(ground, b, 4.0, 1.0), EPS);
        assertEquals(ground, BankProfile.height(ground, b, -0.1, 1.0), EPS);
        // The six-number bank is the smooth curve alone.
        assertEquals(0.0, new BankProfile.Bank(71.5, 4.55, 4.0, 0.0, 1.0, 0f).linear(), 0.0);
    }

    @Test
    void onlyTheRiversOwnLengthsAreCutShort() {
        byte c = RiverPieces.CHANNEL, j = RiverPieces.JOIN;
        assertTrue(BankProfile.linkedSkip(true, true, c, c, 0.1, 3.0, 2.5));
        assertFalse(BankProfile.linkedSkip(true, true, j, c, 0.1, 3.0, 2.5));
        assertFalse(BankProfile.linkedSkip(true, true, c, j, 0.1, 3.0, 2.5));
        assertFalse(BankProfile.linkedSkip(true, true, c, c, 0.3, 3.0, 2.5));
        assertFalse(BankProfile.linkedSkip(true, true, c, c, 0.1, 2.0, 2.5));
        assertFalse(BankProfile.linkedSkip(false, true, c, c, 0.1, 3.0, 2.5));
        assertFalse(BankProfile.linkedSkip(true, false, c, c, 0.1, 3.0, 2.5));
        assertFalse(BankProfile.linkedSkip(true, true, RiverPieces.LAKE, c, 0.1, 3.0, 2.5));
    }

    /** The bank's ground as every world made before RIVER_JOINS lays it, word for word. */
    private static double oldHeight(double ground, BankProfile.Bank b, double out, double h) {
        if (b == null || ground <= b.lip() || out < 0.0 || out >= b.wide()) return ground;
        double drop = Math.min(ground - b.lip(), BankProfile.DROP_MOST * h);
        double y = ground - drop * (1.0 - BankProfile.ramp(out / b.wide(), b.flat(), b.linear()));
        return ground - b.amp() * (ground - y);
    }

    @Test
    void withNoSharedBankTheGroundIsTheOldOne() {
        for (double ground = 60.0; ground <= 90.0; ground += 0.7) {
            for (double out = -0.5; out <= 8.0; out += 0.35) {
                for (double amp = 0.0; amp <= 1.0 + EPS; amp += 0.125) {
                    for (double lip = 64.5; lip <= 72.5; lip += 1.0) {
                        for (double linear : new double[]{0.0, BankProfile.RAMP_LINEAR}) {
                            BankProfile.Bank seven = new BankProfile.Bank(lip, 4.2, 5.3, 0.2, amp, 0.3f, linear);
                            BankProfile.Bank eleven = new BankProfile.Bank(lip, 4.2, 5.3, 0.2, amp, 0.3f, linear,
                                    lip - 1.0, 1.5, 4.0, 0.0);
                            double old = oldHeight(ground, seven, out, 1.0);
                            assertEquals(old, BankProfile.height(ground, seven, out, 1.0), 0.0);
                            assertEquals(old, BankProfile.height(ground, eleven, out, 1.0), 0.0);
                        }
                    }
                }
            }
        }
        assertEquals(80.0, BankProfile.height(80.0, null, 1.0, 1.0), 0.0);
    }

    @Test
    void aSharedBankNeverRaisesGroundNorGoesUnderItsLips() {
        java.util.Random r = new java.util.Random(310L);
        for (int i = 0; i < 20000; i++) {
            double ground = 60.0 + 30.0 * r.nextDouble();
            double lip = 60.0 + 20.0 * r.nextDouble(), joinLip = 60.0 + 20.0 * r.nextDouble();
            double own = r.nextDouble(), joined = r.nextDouble() * (1.0 - own);
            double h = r.nextBoolean() ? 1.0 : 2.0;
            BankProfile.Bank b = new BankProfile.Bank(lip, 3.0, 0.5 + 8.0 * r.nextDouble(), 0.5 * r.nextDouble(), own,
                    (float) (r.nextDouble() * 2.0 - 1.0), r.nextBoolean() ? BankProfile.RAMP_LINEAR : 0.0,
                    joinLip, 10.0 * r.nextDouble() - 1.0, 0.5 + 8.0 * r.nextDouble(), joined);
            double out = 10.0 * r.nextDouble() - 1.0;
            double y = BankProfile.height(ground, b, out, h);
            assertTrue(y <= ground + EPS, "raised at case " + i);
            assertTrue(y >= Math.min(ground, Math.min(lip, joinLip)) - EPS, "under both lips at case " + i);
        }
    }

    @Test
    void theSharedShareIsWhatTheRiverFadeTook() {
        assertEquals(0.56, BankProfile.joinedShare(1.0, 0.44, 1.0), EPS);
        // A lake nearer than the river: its fade is the own bank's, nothing to share.
        assertEquals(0.0, BankProfile.joinedShare(1.0, 0.3, 0.3), 0.0);
        assertEquals(0.0, BankProfile.joinedShare(0.5, 1.0, 1.0), 0.0);
        for (double a = 0.0; a <= 1.0 + EPS; a += 0.1) {
            for (double n = 0.0; n <= 1.0 + EPS; n += 0.1) {
                assertTrue(BankProfile.joinedShare(0.7, a, n) >= 0.0);
            }
        }
    }

    @Test
    void joinOutStartsAtTheTopBlock() {
        assertEquals(0.0, BankProfile.joinOut(1.1, 462.3, 464, 2.0), EPS);
        // It grows with the distance past the water's edge alone.
        assertEquals(1.0, BankProfile.joinOut(2.1, 462.3, 464, 2.0) - BankProfile.joinOut(1.1, 462.3, 464, 2.0), EPS);
    }

    @Test
    void theFarBankOfAMouthHasNoStep() {
        // -1723,2483 (seed 12345, rev 93): the creek's mouth into the main river, the far bank opposite it.
        double ground = 467.3, w = 464.3, b = 462.3, hw = 2.6, d = 4.7, open = 2.1, apart = 5.7, wide = 5.7;
        int top = (int) Math.floor(w), guardTop = 465;
        double from = BankProfile.from(hw, b, top, 2.0), out = d - from;
        double a = BankProfile.apartFade(apart, d - hw, wide);
        assertEquals(0.44, a, 0.01);
        double jOut = BankProfile.joinOut(open, b, top, 2.0);
        assertEquals(1.0, jOut, EPS);
        double joined = BankProfile.joinedShare(1.0, a, BankProfile.apartFade(Double.MAX_VALUE, d - hw, wide));
        for (double share : new double[]{0.0, 1.0}) {
            double lip = BankProfile.lip(top, guardTop, 0.0, false, share);
            assertEquals(465.5, lip, EPS);
            BankProfile.Bank before = new BankProfile.Bank(lip, from, wide, 0.0, a, 0f, BankProfile.RAMP_LINEAR);
            double old = BankProfile.height(ground, before, out, 1.0);
            assertTrue(old >= 466.0, "rev 94 stood " + old);
            BankProfile.Bank after = new BankProfile.Bank(lip, from, wide, 0.0, a, 0f, BankProfile.RAMP_LINEAR,
                    lip, jOut, wide, joined);
            double now = BankProfile.height(ground, after, out, 1.0);
            assertTrue(now < 466.0 && now >= 465.5, "rev 95 stands " + now);
        }
    }

    @Test
    void theSharedBankIsTheSameFromEitherRiver() {
        // On the line where the nearest river changes, neither river's own bank is laid: what is left is the shared
        // bank, worked out from what both rivers see alike, whatever each one's own bank would have been.
        double ground = 70.8, joinLip = 66.5, jOut = 1.3, jWide = 3.7, joined = 0.97;
        BankProfile.Bank fromMain = new BankProfile.Bank(67.5, 5.2, 6.1, 0.0, 0.0, -0.2f, BankProfile.RAMP_LINEAR,
                joinLip, jOut, jWide, joined);
        BankProfile.Bank fromCreek = new BankProfile.Bank(66.5, 2.1, 2.6, 0.3, 0.0, 0.6f, BankProfile.RAMP_LINEAR,
                joinLip, jOut, jWide, joined);
        assertEquals(BankProfile.height(ground, fromMain, 0.4, 1.0), BankProfile.height(ground, fromCreek, 3.1, 1.0), 0.0);
        assertTrue(BankProfile.height(ground, fromMain, 0.4, 1.0) < ground);
    }

    @Test
    void theSharedLipIsTheSameWhicheverRiverIsNearest() {
        // A main river falling 0.2 a block, its lengths M_up and M0 meeting where a creek's join T ends, held flat at
        // 464.7. A column 2.0 past M0's edge and 2.5 past T's stands on the line where the nearest river changes.
        double h = 1.0, w0 = 464.7, fall = 0.2;
        byte c = RiverPieces.CHANNEL, j = RiverPieces.JOIN;
        // The guard's candidates: M0 read here, M_up read two blocks ahead up the river, and the creek.
        double[] water = {w0 - 3 * fall + BankProfile.GUARD_AHEAD * fall, w0 + BankProfile.GUARD_AHEAD * fall, w0};
        // Seen from M0, M_up is its own river met end to end and more than a block past its wet edge: let go.
        assertTrue(BankProfile.linkedSkip(true, true, c, c, fall, 2.0, h));
        double fromMain = Math.max(water[0], water[2]);
        // Seen from the creek's join nothing is let go.
        assertFalse(BankProfile.linkedSkip(true, false, c, j, fall, 2.0, h));
        double fromCreek = Math.max(water[0], Math.max(water[1], water[2]));
        int top = (int) Math.floor(w0);
        // Each river's own guard: the shared lip a block apart across the line (464.5 against 465.5 at no curb).
        assertEquals(1.0, BankProfile.joinLip(top, fromCreek, 0.0) - BankProfile.joinLip(top, fromMain, 0.0), EPS);
        // The shared guard lets nothing go: the same lip from either river, never under either one's.
        double shared = BankProfile.joinGuard(water, water.length);
        assertEquals(fromCreek, shared, 0.0);
        for (double share = 0.0; share <= 1.0 + EPS; share += 0.25) {
            double lip = BankProfile.joinLip(top, shared, share);
            assertTrue(lip >= BankProfile.joinLip(top, fromMain, share) - EPS);
            assertEquals(465.5, lip, EPS);
        }
        assertEquals(Double.NEGATIVE_INFINITY, BankProfile.joinGuard(water, 0), 0.0);
    }

    @Test
    void aSharedBankIsAPlainStraightBank() {
        // Never under its lip, the ground past its width and before its beginning, rising outward.
        assertEquals(70.0, BankProfile.profile(70.0, 70.5, 1.0, 4.0, 0.0, BankProfile.RAMP_LINEAR, 1.0), 0.0);
        assertEquals(73.0, BankProfile.profile(73.0, 70.5, 4.0, 4.0, 0.0, BankProfile.RAMP_LINEAR, 1.0), 0.0);
        assertEquals(73.0, BankProfile.profile(73.0, 70.5, -0.1, 4.0, 0.0, BankProfile.RAMP_LINEAR, 1.0), 0.0);
        assertEquals(70.5, BankProfile.profile(73.0, 70.5, 0.0, 4.0, 0.0, BankProfile.RAMP_LINEAR, 1.0), EPS);
        double last = 70.5;
        for (double out = 0.25; out < 4.0; out += 0.25) {
            double y = BankProfile.profile(73.0, 70.5, out, 4.0, 0.0, BankProfile.RAMP_LINEAR, 1.0);
            assertTrue(y >= last - EPS && y <= 73.0 + EPS);
            last = y;
        }
    }

    @Test
    void waterAcrossTheOwnRiverHoldsNoBank() {
        double h = 2.5;
        // The candidate's nearest point on the far side of the river's line from the column, the column well past it.
        assertTrue(BankProfile.shielded(-3.0, 5.0, BankProfile.GUARD_LINKED * h + 0.1, h));
        // On the line itself counts as across.
        assertTrue(BankProfile.shielded(0.0, -5.0, BankProfile.GUARD_LINKED * h + 0.1, h));
        // On the column's own side: it holds the bank as before.
        assertFalse(BankProfile.shielded(2.0, 5.0, 10.0, h));
        // Near its widest wet edge: kept.
        assertFalse(BankProfile.shielded(-3.0, 5.0, BankProfile.GUARD_LINKED * h, h));
        // A column on the river's line: kept.
        assertFalse(BankProfile.shielded(-3.0, 0.0, 10.0, h));
    }

    @Test
    void theWidestWanderIsCapped() {
        assertEquals(0.25 * 2.0 + ReachWidth.EDGE_ROUGH, BankProfile.wanderMost(2.0, 2.5), 1e-12);
        assertEquals(ReachWidth.BLOCKS_MOST * 2.5 + ReachWidth.EDGE_ROUGH, BankProfile.wanderMost(40.0, 2.5), 1e-12);
    }
}
