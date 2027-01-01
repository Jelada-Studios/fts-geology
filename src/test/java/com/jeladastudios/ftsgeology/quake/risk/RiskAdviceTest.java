// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Which changes the risk report offers as what would lower the score, with the student's own constants. */
class RiskAdviceTest {

    private static final RiskScore.Params P = RiskScoreTest.STUDENT;
    private static final double E = 1e-9;
    private static final double[] KINDS = {0.0, 0.3, 0.6, 1.0};

    /** A bare place: nothing to build stronger. */
    private static RiskAdvice.Choices bare(double soil) {
        int g = RiskAdvice.firmerGround(soil, KINDS, P);
        return new RiskAdvice.Choices(false, 8, Double.NaN, g < 0 ? Double.NaN : KINDS[g]);
    }

    private static RiskAdvice.Choices building(double soil, double strongerD) {
        int g = RiskAdvice.firmerGround(soil, KINDS, P);
        return new RiskAdvice.Choices(true, 8, strongerD, g < 0 ? Double.NaN : KINDS[g]);
    }

    private static List<RiskAdvice.Kind> kinds(List<RiskAdvice.Option> options) {
        return options.stream().map(RiskAdvice.Option::kind).toList();
    }

    @Test
    void bareSoakedSandFarFromEverythingIsTheGround() {
        RiskScore.Inputs in = new RiskScore.Inputs(3000, Double.NaN, Double.NaN, 1.0, 1.0, 0.0, false);
        List<RiskAdvice.Option> o = RiskAdvice.choose(in, P, bare(1.0), 3);
        assertEquals(List.of(RiskAdvice.Kind.GROUND), kinds(o), "the fault is too far to be worth a line");
        assertEquals(0.0, o.get(0).changed().soil(), E, "rock");
        double expected = 100.0 * (RiskScore.fault(3000, P) + P.ashFloor()) / 3.0;
        assertEquals(expected, o.get(0).score(), 1e-6);
    }

    @Test
    void aBareHouseOfNothingGetsNoBuildingAdvice() {
        RiskScore.Inputs in = new RiskScore.Inputs(50, Double.NaN, Double.NaN, 0.6, 1.0, 0.0, false);
        for (RiskAdvice.Option o : RiskAdvice.choose(in, P, bare(0.6), 6)) {
            assertNotEquals(RiskAdvice.Kind.FOOTING, o.kind());
            assertNotEquals(RiskAdvice.Kind.MATERIAL, o.kind());
            assertNotEquals(RiskAdvice.Kind.ISOLATOR, o.kind());
        }
    }

    @Test
    void theLargestGainsComeFirstAndThreeAtMost() {
        // A brick house (D 6) with no footing, no isolators, on sand above the water table (L = 1), far from the fault.
        RiskScore.Inputs in = new RiskScore.Inputs(3000, Double.NaN, Double.NaN, 0.6, 6.0, 0.0, false);
        List<RiskAdvice.Option> o = RiskAdvice.choose(in, P, building(0.6, 7.0), 3);
        assertEquals(List.of(RiskAdvice.Kind.GROUND, RiskAdvice.Kind.ISOLATOR, RiskAdvice.Kind.FOOTING), kinds(o));
        for (int i = 1; i < o.size(); i++) assertTrue(o.get(i - 1).gain() >= o.get(i).gain());
        assertEquals(8.0, o.get(2).changed().footing(), E, "down to the game's cap, no further");
        // With room for more, the stronger material follows.
        List<RiskAdvice.Option> all = RiskAdvice.choose(in, P, building(0.6, 7.0), 6);
        assertEquals(RiskAdvice.Kind.MATERIAL, all.get(3).kind());
        assertEquals(7.0, all.get(3).changed().durability(), E);
    }

    @Test
    void aFootingAtTheCapIsNotAdvised() {
        RiskScore.Inputs in = new RiskScore.Inputs(3000, Double.NaN, Double.NaN, 0.6, 6.0, 8.0, true);
        assertFalse(kinds(RiskAdvice.choose(in, P, building(0.6, 7.0), 6)).contains(RiskAdvice.Kind.FOOTING));
        assertFalse(kinds(RiskAdvice.choose(in, P, building(0.6, 7.0), 6)).contains(RiskAdvice.Kind.ISOLATOR));
    }

    @Test
    void withOnlySmallGainsThereIsNoAdvice() {
        // Obsidian on rock, deep footing, isolators, far from everything: only the fault is left, and it is tiny.
        RiskScore.Inputs in = new RiskScore.Inputs(3000, Double.NaN, Double.NaN, 0.0, 10.0, 8.0, true);
        assertTrue(RiskAdvice.choose(in, P, building(0.0, Double.NaN), 3).isEmpty());
        // Near the boundary the same move is worth a line.
        RiskScore.Inputs near = new RiskScore.Inputs(20, Double.NaN, Double.NaN, 0.0, 10.0, 8.0, true);
        assertEquals(List.of(RiskAdvice.Kind.FAULT), kinds(RiskAdvice.choose(near, P, building(0.0, Double.NaN), 3)));
    }

    @Test
    void aScoreOfNothingHasNothingToLower() {
        RiskScore.Params none = new RiskScore.Params(P.a(), P.b(), P.c(), P.faultTop(), P.faultOffset(), P.volcanoTop(),
                P.volcanoOffset(), P.ashFloor(), P.soilPeak(), P.soilWidth(), P.footingScale(), 0.0, 0.0,
                P.isolatorNearFault());
        RiskScore.Inputs in = new RiskScore.Inputs(3000, Double.NaN, Double.NaN, 0.6, 6.0, 0.0, true);
        assertTrue(RiskAdvice.choose(in, none, building(0.6, 7.0), 3).isEmpty());
        RiskScore.Inputs some = new RiskScore.Inputs(3000, Double.NaN, Double.NaN, 0.6, 6.0, 0.0, false);
        assertTrue(RiskAdvice.choose(some, P, building(0.6, 7.0), 0).isEmpty());
    }

    @Test
    void insideAVolcanosReachTheAdviceIsToLeaveIt() {
        // 20 blocks from a cone that reaches 33, on rock: V dominates.
        RiskScore.Inputs in = new RiskScore.Inputs(3000, 20, 33, 0.0, 1.0, 0.0, false);
        List<RiskAdvice.Option> o = RiskAdvice.choose(in, P, bare(0.0), 3);
        assertEquals(RiskAdvice.Kind.VOLCANO, o.get(0).kind());
        assertEquals(34.0, o.get(0).changed().volcanoes().get(0).distance(), E, "just past the reach");
        assertEquals(P.ashFloor(), RiskScore.volcano(34.0, 33, P), E);
        // Past the reach, or with the reach unknown, there is no such line.
        RiskScore.Inputs out = new RiskScore.Inputs(3000, 40, 33, 0.0, 1.0, 0.0, false);
        assertFalse(kinds(RiskAdvice.choose(out, P, bare(0.0), 6)).contains(RiskAdvice.Kind.VOLCANO));
        RiskScore.Inputs unknown = new RiskScore.Inputs(3000, 20, Double.NaN, 0.0, 1.0, 0.0, false);
        assertFalse(kinds(RiskAdvice.choose(unknown, P, bare(0.0), 6)).contains(RiskAdvice.Kind.VOLCANO));
    }

    @Test
    void leavingTheVolcanoesLeavesEveryOneThatReaches() {
        RiskScore.Params d = RiskScore.Params.DEFAULT;
        List<RiskScore.Volcano> vs = List.of(new RiskScore.Volcano(100, 500, 1.0), new RiskScore.Volcano(300, 400, 1.0),
                new RiskScore.Volcano(900, 100, 1.0));
        RiskScore.Inputs in = new RiskScore.Inputs(5000, vs, 0.0, 1.0, 0.0, false);
        List<RiskAdvice.Option> o = RiskAdvice.choose(in, d, bare(0.0), 6);
        RiskAdvice.Option leave = o.stream().filter(x -> x.kind() == RiskAdvice.Kind.VOLCANO).findFirst().orElseThrow();
        assertEquals(0, leave.changed().covering(), "out of reach of both");
        assertEquals(d.ashFloor(), RiskScore.score(leave.changed(), d).v(), E);
        assertEquals(900.0, leave.changed().volcanoes().get(2).distance(), E, "one that did not reach is left where it was");
    }

    @Test
    void aTallHouseIsAdvisedToBeLower() {
        RiskScore.Params d = RiskScore.Params.DEFAULT;
        RiskScore.Inputs in = new RiskScore.Inputs(5000, List.of(), 0.0, 10.0, 8.0, true, 21);
        List<RiskAdvice.Option> o = RiskAdvice.choose(in, d, building(0.0, Double.NaN), 6);
        RiskAdvice.Option lower = o.stream().filter(x -> x.kind() == RiskAdvice.Kind.HEIGHT).findFirst().orElseThrow();
        assertEquals(10.0, lower.changed().height(), E, "half, in whole blocks");
        // Not for a bare place, nor with the height term off.
        assertFalse(kinds(RiskAdvice.choose(in, d, bare(0.0), 6)).contains(RiskAdvice.Kind.HEIGHT));
        assertFalse(kinds(RiskAdvice.choose(in, P, building(0.0, Double.NaN), 6)).contains(RiskAdvice.Kind.HEIGHT));
        assertEquals(1.0, RiskAdvice.lower(1.5), E);
    }

    @Test
    void movingAwayFromTheFaultAlsoLetsIsolatorsCountInFull() {
        // On isolators 5 blocks from the boundary: I is the near value; moving away makes it the far one.
        RiskScore.Inputs in = new RiskScore.Inputs(5, Double.NaN, Double.NaN, 0.0, 6.0, 8.0, true);
        List<RiskAdvice.Option> o = RiskAdvice.choose(in, P, building(0.0, 7.0), 3);
        assertEquals(RiskAdvice.Kind.FAULT, o.get(0).kind());
        RiskScore.Result then = RiskScore.score(o.get(0).changed(), P);
        assertEquals(P.isolatorFar(), then.i(), E);
    }

    @Test
    void furtherMakesTheFaultTermTenTimesSmaller() {
        for (double d : new double[]{0, 5, 50, 2000}) {
            double far = RiskAdvice.further(d, P);
            assertTrue(far > d);
            assertEquals(RiskScore.fault(d, P) / RiskAdvice.FAULT_STEP, RiskScore.fault(far, P), 1e-12);
        }
        assertEquals(Math.sqrt(10) * 10 - 10, RiskAdvice.further(0, P), E);
        assertTrue(Double.isNaN(RiskAdvice.further(Double.NaN, P)));
    }

    @Test
    void firmerGroundIsTheKindWithTheLowestL() {
        assertEquals(0, RiskAdvice.firmerGround(1.0, KINDS, P), "soaked sand to rock");
        assertEquals(0, RiskAdvice.firmerGround(0.3, KINDS, P));
        assertEquals(-1, RiskAdvice.firmerGround(0.0, KINDS, P), "rock is already the lowest");
        assertEquals(-1, RiskAdvice.firmerGround(Double.NaN, KINDS, P), "unknown ground counts as L = 0");
        // Two of one L: the smaller s.
        assertEquals(0, RiskAdvice.firmerGround(0.6, new double[]{0.0, 1.2}, P));
        assertEquals(1, RiskAdvice.firmerGround(0.6, new double[]{1.2, 0.0}, P));
        assertEquals(1, RiskAdvice.firmerGround(0.6, new double[]{Double.NaN, 0.3}, P));
    }

    @Test
    void strongerClassIsTheNextUpTheTable() {
        List<String> t = List.of("LOOSE=1", "FRAIL=3", "A=5", "B=6", "C=7", "RESISTANT=8", "D=8", "E=9", "F=10");
        Set<String> skip = Set.of("LOOSE", "FRAIL");
        assertEquals("C", RiskAdvice.strongerClass(6, t, skip), "brick to concrete");
        assertEquals("RESISTANT", RiskAdvice.strongerClass(7, t, skip), "the first of two at D 8");
        assertEquals("E", RiskAdvice.strongerClass(8, t, skip));
        assertNull(RiskAdvice.strongerClass(10, t, skip), "nothing stronger than F");
        assertEquals("A", RiskAdvice.strongerClass(1, t, skip), "loose and frail are not built of");
        assertEquals("FRAIL", RiskAdvice.strongerClass(1, t, Set.of()));
        // The default table: brick (2) to concrete (3), concrete to Roman concrete (4, first of the two at 4).
        List<String> d = RiskScore.DURABILITY_DEFAULT;
        assertEquals("C", RiskAdvice.strongerClass(2, d, skip));
        assertEquals("RESISTANT", RiskAdvice.strongerClass(3, d, skip));
        assertEquals("E", RiskAdvice.strongerClass(4, d, skip));
        assertEquals("B", RiskAdvice.strongerClass(5, List.of("a=5", "b = 6", "bad", "c=x", "=4"), Set.of()));
    }
}
