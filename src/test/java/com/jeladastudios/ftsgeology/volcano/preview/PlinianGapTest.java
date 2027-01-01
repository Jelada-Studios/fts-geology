// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlinianGapTest {

    private static final long DAY = 24_000, GAP = 30 * DAY;

    private static SummitBlast.Blown blown(long at, boolean commanded) {
        SummitBlast.Blown b = new SummitBlast.Blown();
        b.at = at;
        b.commanded = commanded;
        return b;
    }

    @Test
    void aWorldWithNoneHasPassedItsGap() {
        assertTrue(SummitBlast.gapPassed(5 * DAY, Long.MIN_VALUE, new ArrayList<>(), GAP));
    }

    @Test
    void aVolcanoDrawingOneHoldsTheOthersOffForTheWholeGap() {
        long drawn = 40 * DAY;
        assertFalse(SummitBlast.gapPassed(drawn + 1, drawn, new ArrayList<>(), GAP));
        assertFalse(SummitBlast.gapPassed(drawn + GAP - 1, drawn, new ArrayList<>(), GAP));
        assertTrue(SummitBlast.gapPassed(drawn + GAP, drawn, new ArrayList<>(), GAP));
    }

    @Test
    void aVolcanosOwnBlownSummitCountsButOneACommandBlewDoesNot() {
        long at = 50 * DAY;
        List<SummitBlast.Blown> own = List.of(blown(at, false));
        List<SummitBlast.Blown> commanded = List.of(blown(at, true));
        assertFalse(SummitBlast.gapPassed(at + DAY, Long.MIN_VALUE, own, GAP));
        assertTrue(SummitBlast.gapPassed(at + DAY, Long.MIN_VALUE, commanded, GAP));
    }

    @Test
    void noneOfItsOwnBeforeTheWorldIsOldEnough() {
        assertTrue(SummitBlast.worldOldEnough(0, 0));
        assertFalse(SummitBlast.worldOldEnough(30 * DAY - 1, 30));
        assertTrue(SummitBlast.worldOldEnough(30 * DAY, 30));
        assertTrue(SummitBlast.worldOldEnough(31 * DAY, 30));
    }

    @Test
    void anOldRecordWithoutTheMarkIsCountedAsAVolcanosOwn() {
        // A Blown made before the flag existed loads with commanded false: the gap is kept, never lost.
        assertFalse(new SummitBlast.Blown().commanded);
    }
}
