// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

import com.jeladastudios.ftsgeology.quake.Topography;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The student's risk formula, term by term, with his own constants unless a test says otherwise. */
class RiskScoreTest {

    /** The numbers the student wrote: F = 100 / (d + 10)^2, V = 10 / sqrt(d + 100). */
    static final RiskScore.Params STUDENT = new RiskScore.Params(1.0 / 3, 1.0 / 3, 1.0 / 3, 100, 10, 10, 100, 0.05,
            0.6, 0.6, 10, 0.1, 0.7, 10);
    private static final RiskScore.Params P = STUDENT;
    private static final double E = 1e-9;

    private static RiskScore.Params weights(double a, double b, double c) {
        return new RiskScore.Params(a, b, c, P.faultTop(), P.faultOffset(), P.volcanoTop(), P.volcanoOffset(),
                P.ashFloor(), P.soilPeak(), P.soilWidth(), P.footingScale(), P.isolatorFar(), P.isolatorNear(),
                P.isolatorNearFault());
    }

    @Test
    void faultTerm() {
        assertEquals(1.0, RiskScore.fault(0, P), E, "100 / 10^2 on the fault");
        assertEquals(100.0 / (60 * 60), RiskScore.fault(50, P), E);
        assertEquals(100.0 / (2010.0 * 2010.0), RiskScore.fault(2000, P), E);
        assertEquals(1.0, RiskScore.fault(-5, P), E, "a distance below zero is zero");
        assertEquals(0.0, RiskScore.fault(Double.NaN, P), E);
    }

    @Test
    void volcanoTermInsideItsReach() {
        assertEquals(1.0, RiskScore.volcano(0, 500, P), E, "10 / sqrt(100) at the vent");
        assertEquals(10.0 / Math.sqrt(500), RiskScore.volcano(400, 500, P), E);
        assertEquals(10.0 / Math.sqrt(600), RiskScore.volcano(500, 500, P), E, "the reach itself still counts");
        assertEquals(10.0 / Math.sqrt(3100), RiskScore.volcano(3000, Double.NaN, P), E, "an unknown reach reaches");
    }

    @Test
    void volcanoTermFallsToTheAshFloorPastItsReach() {
        assertEquals(0.05, RiskScore.volcano(501, 500, P), E);
        assertEquals(0.05, RiskScore.volcano(100_000, 500, P), E);
        assertEquals(0.05, RiskScore.volcano(Double.NaN, Double.NaN, P), E, "no volcano known: the floor");
        assertTrue(RiskScore.volcano(1e9, 10, P) > 0, "never zero");
    }

    @Test
    void groundTerm() {
        assertEquals(0.0, RiskScore.ground(0.0, P), E, "rock");
        assertEquals(0.75, RiskScore.ground(0.3, P), E, "dry soil");
        assertEquals(1.0, RiskScore.ground(0.6, P), E, "sand, the peak");
        assertEquals(1.0 - (0.4 / 0.6) * (0.4 / 0.6), RiskScore.ground(1.0, P), E, "soaked sand");
        assertEquals(0.0, RiskScore.ground(1.5, P), E, "never below zero");
        assertEquals(0.0, RiskScore.ground(Double.NaN, P), E, "unknown ground");
    }

    @Test
    void materialTerm() {
        assertEquals(1.0, RiskScore.material(1), E);
        assertEquals(0.2, RiskScore.material(5), E);
        assertEquals(0.1, RiskScore.material(10), E);
        assertEquals(1.0, RiskScore.material(0), E, "held at 1");
        assertEquals(0.1, RiskScore.material(25), E, "held at 10");
    }

    @Test
    void footingTerm() {
        assertEquals(1.0, RiskScore.footing(0, P), E);
        assertEquals(0.5, RiskScore.footing(10, P), E);
        assertEquals(1.0 / 1.8, RiskScore.footing(8, P), E);
        assertEquals(1.0, RiskScore.footing(-3, P), E, "no footing below zero");
    }

    @Test
    void isolatorCases() {
        assertEquals(1.0, RiskScore.isolator(false, 2, P), E, "no isolator");
        assertEquals(1.0, RiskScore.isolator(false, 5000, P), E);
        assertEquals(0.1, RiskScore.isolator(true, 11, P), E, "isolator, fault further than 10");
        assertEquals(0.1, RiskScore.isolator(true, 5000, P), E);
        assertEquals(0.7, RiskScore.isolator(true, 10, P), E, "isolator, fault at 10");
        assertEquals(0.7, RiskScore.isolator(true, 0, P), E);
    }

    @Test
    void weightsAreScaledToAddUpToOne() {
        assertArrayEquals(new double[]{1.0 / 3, 1.0 / 3, 1.0 / 3}, RiskScore.weights(P), E);
        assertArrayEquals(new double[]{0.25, 0.25, 0.5}, RiskScore.weights(weights(0.5, 0.5, 1.0)), E);
        assertArrayEquals(new double[]{0.2, 0.3, 0.5}, RiskScore.weights(weights(0.2, 0.3, 0.5)), E);
        assertArrayEquals(new double[]{1.0 / 3, 1.0 / 3, 1.0 / 3}, RiskScore.weights(weights(0, 0, 0)), E);
        assertArrayEquals(new double[]{0, 0.5, 0.5}, RiskScore.weights(weights(-1, 1, 1)), E, "a negative weight is 0");
    }

    @Test
    void wholeScoreByHand() {
        // A brick house 2000 blocks from the plate boundary, no volcano, on dry soil, a 2-block footing, no isolators.
        RiskScore.Inputs in = new RiskScore.Inputs(2000, Double.NaN, Double.NaN, 0.3, 6, 2, false);
        RiskScore.Result r = RiskScore.score(in, P);
        double f = 100.0 / (2010.0 * 2010.0), v = 0.05, l = 0.75, m = 1.0 / 6, t = 1.0 / 1.2;
        assertEquals(f, r.f(), E);
        assertEquals(v, r.v(), E);
        assertEquals(l, r.l(), E);
        assertEquals(m, r.m(), E);
        assertEquals(t, r.t(), E);
        assertEquals(1.0, r.i(), E);
        assertEquals(100.0 * (f + v + l) / 3 * m * t, r.score(), E);
    }

    @Test
    void scoreIsHeldBetweenZeroAndHundred() {
        RiskScore.Params big = new RiskScore.Params(1, 1, 1, 1e6, 10, 10, 100, 0.05, 0.6, 0.6, 10, 0.1, 0.7, 10);
        RiskScore.Result top = RiskScore.score(new RiskScore.Inputs(0, 0, 100, 0.6, 1, 0, false), big);
        assertEquals(100.0, top.score(), E);
        RiskScore.Result worst = RiskScore.score(new RiskScore.Inputs(0, 0, 100, 0.6, 1, 0, false), P);
        assertEquals(100.0, worst.score(), E, "on the fault, at the vent, on sand, weakest, no footing: all of it");
        RiskScore.Params negative = new RiskScore.Params(1, 1, 1, -100, 10, -10, 100, -1, 0.6, 0.6, 10, 0.1, 0.7, 10);
        assertEquals(0.0, RiskScore.score(new RiskScore.Inputs(0, 0, 100, 0, 1, 0, false), negative).score(), E);
    }

    @Test
    void isolatorAndFootingCutTheScore() {
        RiskScore.Inputs bare = new RiskScore.Inputs(500, 300, 800, 0.6, 7, 0, false);
        RiskScore.Inputs isolated = new RiskScore.Inputs(500, 300, 800, 0.6, 7, 0, true);
        RiskScore.Inputs footed = new RiskScore.Inputs(500, 300, 800, 0.6, 7, 10, false);
        double s = RiskScore.score(bare, P).score();
        assertEquals(0.1 * s, RiskScore.score(isolated, P).score(), E);
        assertEquals(0.5 * s, RiskScore.score(footed, P).score(), E);
    }

    @Test
    void theDefaultsSpreadTheScore() {
        RiskScore.Params d = RiskScore.Params.DEFAULT;
        assertEquals(1.0, RiskScore.fault(0, d), E, "1 on the boundary");
        assertEquals(0.25, RiskScore.fault(2000, d), E, "a quarter 2000 blocks off");
        assertEquals(1.0, RiskScore.volcano(0, 500, d), E, "1 at the vent");
        assertEquals(0.5, RiskScore.volcano(1200, 5000, d), E);
        List<String> t = RiskScore.DURABILITY_DEFAULT;
        assertEquals(1.2, RiskScore.durability("FRAIL", t, 1), E);
        assertEquals(1.5, RiskScore.durability("A", t, 1), E);
        assertEquals(3, RiskScore.durability("C", t, 1), E);
        assertEquals(4, RiskScore.durability("D", t, 1), E);
        assertEquals(6, RiskScore.durability("E", t, 1), E);
        // A concrete house 300 blocks from the boundary on dry soil, no volcano: well up the scale; the same 2000
        // blocks off, lower; a bare place on the boundary on sand near the top.
        double near = RiskScore.score(new RiskScore.Inputs(300, Double.NaN, Double.NaN, 0.3, 3, 0, false), d).score();
        double far = RiskScore.score(new RiskScore.Inputs(2000, Double.NaN, Double.NaN, 0.3, 3, 0, false), d).score();
        double top = RiskScore.score(new RiskScore.Inputs(0, Double.NaN, Double.NaN, 0.6, 1, 0, false), d).score();
        assertEquals(100.0 * (4e6 / (2300.0 * 2300.0) + 0.05 + 0.75) / 3 / 3, near, 1e-9);
        assertTrue(near > far && far > 5 && top > 65, near + " " + far + " " + top);
    }

    @Test
    void wetSoilIsAKindOfItsOwn() {
        assertEquals("wet_soil", RiskScore.name(RiskScore.Ground.WET_SOIL));
        assertEquals(RiskScore.Ground.WET_SOIL, RiskScore.Ground.valueOf("wet_soil".toUpperCase(java.util.Locale.ROOT)));
        // At its default s of 0.6 it sits at the peak of L, as sand does; dry soil at 0.3 does not.
        assertEquals(1.0, RiskScore.ground(0.6, RiskScore.Params.DEFAULT), E);
        assertEquals(0.75, RiskScore.ground(0.3, RiskScore.Params.DEFAULT), E);
    }

    private static RiskScore.Params mode(RiskScore.VolcanoMode m) {
        RiskScore.Params d = RiskScore.Params.DEFAULT;
        return new RiskScore.Params(d.a(), d.b(), d.c(), d.faultTop(), d.faultOffset(), d.volcanoTop(), d.volcanoOffset(),
                d.ashFloor(), d.soilPeak(), d.soilWidth(), d.footingScale(), d.isolatorFar(), d.isolatorNear(),
                d.isolatorNearFault(), m, d.heightScale());
    }

    @Test
    void theHeightTerm() {
        RiskScore.Params d = RiskScore.Params.DEFAULT;
        assertEquals(1.25, RiskScore.height(5, d), E, "a five-block house");
        assertEquals(2.0, RiskScore.height(20, d), E);
        assertEquals(1.0, RiskScore.height(0, d), E, "a bare place");
        assertEquals(1.0, RiskScore.height(Double.NaN, d), E);
        assertEquals(1.0, RiskScore.height(30, P), E, "the student's formula has no height term");
        RiskScore.Inputs low = new RiskScore.Inputs(2000, List.of(), 0.3, 3, 0, false, 0);
        RiskScore.Inputs tall = low.withHeight(10);
        RiskScore.Result r = RiskScore.score(tall, d);
        assertEquals(1.5, r.h(), E);
        assertEquals(1.5 * RiskScore.score(low, d).score(), r.score(), E);
        // Held at 100 all the same.
        RiskScore.Inputs worst = new RiskScore.Inputs(0, List.of(new RiskScore.Volcano(0, 10, 2)), 0.6, 1, 0, false, 40);
        assertEquals(100.0, RiskScore.score(worst, d).score(), E);
    }

    /** Two volcanoes that reach the place and one whose eruption stops short of it. */
    private static final List<RiskScore.Volcano> THREE = List.of(new RiskScore.Volcano(300, 400, 0.25),
            new RiskScore.Volcano(100, 500, 0.5), new RiskScore.Volcano(900, 100, 3.0));

    @Test
    void theVolcanoesThatReachAreSummedByPower() {
        RiskScore.VolcanoTerm t = RiskScore.volcanoes(THREE, mode(RiskScore.VolcanoMode.SUM));
        assertEquals(0.5 * 20 / Math.sqrt(500) + 0.25 * 20 / Math.sqrt(700), t.v(), E, "the third does not reach");
        assertEquals(2, t.count());
        assertEquals(1, t.named(), "the strongest share is the nearer one's");
        // Enough of them and V stops at 1.
        List<RiskScore.Volcano> many = List.of(new RiskScore.Volcano(0, 50, 2.0), new RiskScore.Volcano(10, 50, 2.0));
        assertEquals(1.0, RiskScore.volcanoes(many, mode(RiskScore.VolcanoMode.SUM)).v(), E);
        // A small cone's share is under the ash floor: V is the floor.
        List<RiskScore.Volcano> cone = List.of(new RiskScore.Volcano(20, 33, 0.03));
        assertEquals(0.05, RiskScore.volcanoes(cone, mode(RiskScore.VolcanoMode.SUM)).v(), E);
        assertEquals(1, RiskScore.volcanoes(cone, mode(RiskScore.VolcanoMode.SUM)).count());
    }

    @Test
    void theStrongestAloneOrTheNearestAlone() {
        RiskScore.VolcanoTerm s = RiskScore.volcanoes(THREE, mode(RiskScore.VolcanoMode.STRONGEST));
        assertEquals(0.5 * 20 / Math.sqrt(500), s.v(), E);
        assertEquals(1, s.count());
        assertEquals(1, s.named());
        RiskScore.VolcanoTerm n = RiskScore.volcanoes(THREE, mode(RiskScore.VolcanoMode.NEAREST_COVERING));
        assertEquals(20 / Math.sqrt(500), n.v(), E, "the student's own: power left out");
        assertEquals(1, n.named());
        // The student's constants, nearest: what the old single-volcano term gave.
        assertEquals(RiskScore.volcano(100, 500, P), RiskScore.volcanoes(THREE, P).v(), E);
    }

    @Test
    void noVolcanoReachingIsTheAshFloor() {
        List<RiskScore.Volcano> far = List.of(new RiskScore.Volcano(900, 100, 3.0), new RiskScore.Volcano(700, 50, 1.0));
        for (RiskScore.VolcanoMode m : RiskScore.VolcanoMode.values()) {
            RiskScore.VolcanoTerm t = RiskScore.volcanoes(far, mode(m));
            assertEquals(0.05, t.v(), E);
            assertEquals(0, t.count());
            assertEquals(1, t.named(), "the nearest of all is named");
            assertEquals(-1, RiskScore.volcanoes(List.of(), mode(m)).named());
        }
        // An unknown power counts 1, an unknown reach reaches.
        RiskScore.Volcano unknown = new RiskScore.Volcano(2000, Double.NaN, Double.NaN);
        assertTrue(unknown.covers());
        assertEquals(1.0, unknown.weight(), E);
    }

    @Test
    void outOfReachMovesOnlyThoseThatReach() {
        List<RiskScore.Volcano> out = RiskScore.outOfReach(THREE);
        assertEquals(401.0, out.get(0).distance(), E);
        assertEquals(501.0, out.get(1).distance(), E);
        assertEquals(900.0, out.get(2).distance(), E);
        for (RiskScore.Volcano v : out) assertFalse(v.covers());
    }

    @Test
    void largestReachTakesTheFarthest() {
        assertEquals(900, RiskScore.largestReach(150, 900, 40), E);
        assertEquals(45, RiskScore.largestReach(30, 0, 45), E);
        assertEquals(0, RiskScore.largestReach(-1, -2, -3), E);
    }

    @Test
    void durabilityTable() {
        List<String> t = List.of("LOOSE=1", "FRAIL=3", "A=5", "B=6", "C=7", "RESISTANT=8", "D=8", "E=9", "F=10");
        assertEquals(7, RiskScore.durability("C", t, 1), E);
        assertEquals(8, RiskScore.durability("d", t, 1), E, "any case");
        assertEquals(10, RiskScore.durability("F", t, 1), E);
        assertEquals(1, RiskScore.durability("LOOSE", t, 2), E);
        assertEquals(2, RiskScore.durability("NOPE", t, 2), E, "not in the table");
        assertEquals(2, RiskScore.durability("", t, 2), E);
        assertEquals(4, RiskScore.durability("B", List.of("bad", "B=x", "B = 4"), 2), E, "the first entry for B is not a number");
    }

    @Test
    void drySoilComparisonChangesOnlyTheGround() {
        RiskScore.Params p = RiskScore.Params.DEFAULT;
        RiskScore.Inputs wet = new RiskScore.Inputs(500, List.of(), 0.6, 3, 1, false, 5);
        RiskScore.Result now = RiskScore.score(wet, p);
        RiskScore.Result dry = RiskScore.onDrySoil(wet, p, 0.3);
        assertEquals(1.0, now.l(), E);
        assertEquals(0.75, dry.l(), E);
        assertEquals(now.f(), dry.f(), E);
        assertEquals(now.m(), dry.m(), E);
        assertEquals(now.h(), dry.h(), E);
        assertTrue(dry.score() < now.score());
    }

    @Test
    void softerGroundKinds() {
        assertTrue(RiskScore.softerThanSoil(RiskScore.Ground.WET_SOIL));
        assertTrue(RiskScore.softerThanSoil(RiskScore.Ground.SAND));
        assertTrue(RiskScore.softerThanSoil(RiskScore.Ground.SATURATED_SAND));
        assertFalse(RiskScore.softerThanSoil(RiskScore.Ground.SOIL));
        assertFalse(RiskScore.softerThanSoil(RiskScore.Ground.ROCK));
        assertFalse(RiskScore.softerThanSoil(null));
        assertEquals(RiskScore.Ground.WET_SOIL, RiskScore.ground("wet_soil"));
        assertEquals(RiskScore.Ground.SATURATED_SAND, RiskScore.ground(RiskScore.name(RiskScore.Ground.SATURATED_SAND)));
        assertNull(RiskScore.ground("mud"));
        assertNull(RiskScore.ground(""));
    }
    private static RiskScore.Params topography(double scale) {
        RiskScore.Params d = RiskScore.Params.DEFAULT;
        return new RiskScore.Params(d.a(), d.b(), d.c(), d.faultTop(), d.faultOffset(), d.volcanoTop(), d.volcanoOffset(),
                d.ashFloor(), d.soilPeak(), d.soilWidth(), d.footingScale(), d.isolatorFar(), d.isolatorNear(),
                d.isolatorNearFault(), d.volcanoMode(), d.heightScale(), scale);
    }

    @Test
    void theTopographyTermIsOffByDefault() {
        assertEquals(0.0, RiskScore.Params.DEFAULT.topographyScale(), E);
        assertEquals(1.0, RiskScore.topography(12, RiskScore.Params.DEFAULT), E);
        RiskScore.Inputs hill = new RiskScore.Inputs(2000, List.of(), 0.3, 3, 0, false, 5, 12);
        RiskScore.Inputs flat = hill.withRelief(0);
        assertEquals(RiskScore.score(flat, RiskScore.Params.DEFAULT).score(), RiskScore.score(hill, RiskScore.Params.DEFAULT).score(), E,
                "off, a hill scores as flat ground");
        assertEquals(1.0, RiskScore.score(hill, RiskScore.Params.DEFAULT).g(), E);
        assertEquals(1.0, RiskScore.score(hill, STUDENT).g(), E, "the student's own formula has no G");
    }

    @Test
    void theTopographyTerm() {
        RiskScore.Params on = topography(10);
        assertEquals(2.0, RiskScore.topography(12, on), E, "a crest 12 blocks over its ring");
        assertEquals(1.5, RiskScore.topography(7, on), E, "halfway up the slope of G");
        assertEquals(1.0, RiskScore.topography(0, on), E, "flat ground");
        assertEquals(1.0, RiskScore.topography(Topography.FLAT, on), E, "still flat at the top of the flat band");
        assertEquals(1.0, RiskScore.topography(-8, on), E, "a hollow is never below 1");
        assertEquals(1.0, RiskScore.topography(Double.NaN, on), E, "an unknown relief");
        assertEquals(2.0, RiskScore.topography(40, on), E, "no more growth past FULL blocks");
        assertEquals(1.25, RiskScore.topography(12, topography(40)), E, "the scale sets the height of the ceiling");
    }

    @Test
    void theTopographyTermHasTheShakingsShape() {
        // G - 1 and the shaking's Mercalli increase are the same curve, only scaled: their ratio is the same at every
        // relief past the flat band, and both are nothing on flat ground and in a hollow.
        RiskScore.Params on = topography(10);
        double most = 0.6;
        double ratio = (Topography.FULL - Topography.FLAT) / 10.0 / most;
        for (double relief = -10; relief <= 30; relief += 0.5) {
            double g = RiskScore.topography(relief, on) - 1.0;
            double shaking = Topography.mercalliIncrease(relief, most);
            assertEquals(shaking * ratio, g, 1e-9, "relief " + relief);
        }
    }

    @Test
    void theTopographyTermMultipliesTheScore() {
        RiskScore.Params on = topography(20);
        RiskScore.Inputs flat = new RiskScore.Inputs(2000, List.of(), 0.3, 3, 0, false, 5, 0);
        RiskScore.Inputs hill = flat.withRelief(12);
        RiskScore.Result r = RiskScore.score(hill, on);
        assertEquals(1.5, r.g(), E);
        assertEquals(1.5 * RiskScore.score(flat, on).score(), r.score(), 1e-9);
        assertEquals(12.0, hill.withHeight(9).withSoil(0.6).relief(), E, "the relief is kept through every change");
        assertTrue(Double.isNaN(new RiskScore.Inputs(2000, List.of(), 0.3, 3, 0, false, 5).relief()), "unknown unless given");
    }

    /**
     * The time terms (TimeTerms.dynamicScore) are off by default: with both weights 0 every score is the formula's own,
     * to the last bit, whatever the aftershock share and the clock's chance; only a weight above 0 moves it.
     */
    @Test
    void timeTermsAtWeightZeroLeaveTheScoreAsItIs() {
        RiskScore.Inputs[] places = {
                new RiskScore.Inputs(0, List.of(), 1.0, 1, 0, false),
                new RiskScore.Inputs(50, 400, 500, 0.6, 3, 2, false),
                new RiskScore.Inputs(2000, List.of(), 0.3, 3, 0, false, 5, 0),
                new RiskScore.Inputs(10, 100, Double.NaN, 0.0, 10, 8, true)};
        for (RiskScore.Params params : new RiskScore.Params[]{P, RiskScore.Params.DEFAULT}) {
            for (RiskScore.Inputs in : places) {
                double score = RiskScore.score(in, params).score();
                for (double share : new double[]{0.0, 0.5, 1.0, Double.NaN}) {
                    for (double chance : new double[]{0.0, 0.3, 1.0, Double.NaN}) {
                        assertEquals(score, TimeTerms.dynamicScore(score, share, chance, 0.0, 0.0), 0.0);
                    }
                }
                if (score > 0 && score < 50) {
                    assertTrue(TimeTerms.dynamicScore(score, 1.0, 0.0, 0.5, 0.0) > score, "a weight above 0 raises it");
                    assertEquals(score, TimeTerms.dynamicScore(score, 0.0, 0.0, 0.5, 0.5), 0.0, "terms of 0 add nothing");
                }
            }
        }
        assertEquals(100.0, TimeTerms.dynamicScore(80, 1.0, 1.0, 1.0, 1.0), 0.0, "never above 100");
    }
}
