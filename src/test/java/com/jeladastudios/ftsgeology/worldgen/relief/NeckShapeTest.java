// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The volcanic necks' and dikes' arithmetic (DIKES, round 378). */
class NeckShapeTest {

    private static NeckShape.Candidate some(long seed) {
        for (int i = 0; ; i++) {
            NeckShape.Candidate c = NeckShape.candidate(seed, i, -i);
            if (c != null) return c;
        }
    }

    @Test
    void theColumnIsADomeSteepeningToItsRimJustOverItsTalus() {
        assertEquals(1.0, NeckShape.profile(0.0), 1e-9);
        double last = 1.0, lastStep = 0.0;
        for (double t = 0.02; t < 1.0; t += 0.02) {
            double p = NeckShape.profile(t);
            assertTrue(p <= last, "falls outward");
            assertTrue(last - p >= lastStep - 1e-12, "steepening outward");
            lastStep = last - p;
            last = p;
        }
        assertTrue(NeckShape.profile(0.3) > 0.95, "nearly flat over the middle");
        double rim = NeckShape.profile(0.999);
        assertTrue(rim > NeckShape.TALUS_SHARE && rim < NeckShape.TALUS_SHARE + 0.1, "meets its talus at the rim: " + rim);
        assertEquals(0.0, NeckShape.profile(1.0), 0.0);
        assertEquals(0.0, NeckShape.profile(-0.1), 0.0);
    }

    @Test
    void theTalusIsConcaveAndFlattensIntoThePlain() {
        assertEquals(1.0, NeckShape.talusProfile(0.0), 1e-9);
        assertEquals(0.0, NeckShape.talusProfile(1.0), 0.0);
        double last = 1.0, lastStep = Double.MAX_VALUE;
        for (double u = 0.01; u <= 1.0 + 1e-9; u += 0.01) {
            double p = NeckShape.talusProfile(u);
            assertTrue(p <= last, "falls outward");
            assertTrue(last - p <= lastStep + 1e-12, "flattening outward (concave)");
            lastStep = last - p;
            last = p;
        }
        // In blocks, for the smallest and the tallest necks: steep enough under the column, gentle at its edge.
        for (int height : new int[]{NeckShape.HEIGHT_MIN, NeckShape.HEIGHT_MAX}) {
            double top = NeckShape.TALUS_SHARE * height, run = NeckShape.talusRun(top);
            double steep = top * (NeckShape.talusProfile(0.0) - NeckShape.talusProfile(0.05)) / (0.05 * run);
            double gentle = top * (NeckShape.talusProfile(0.75) - NeckShape.talusProfile(0.8)) / (0.05 * run);
            assertTrue(steep > 0.75 && steep < 1.3, "steepest under the column: " + steep);
            assertTrue(gentle < 0.35, "gentle where it meets the plain: " + gentle);
            assertTrue(run >= 1.7 * top, "a broad apron: " + run + " for " + top);
        }
    }

    @Test
    void theNecksRadialProfileFallsAllTheWayOutAndHasAnApron() {
        for (int i = 0; i < 40; i++) {
            NeckShape.Candidate c = NeckShape.candidate(31337L, i, 3);
            if (c == null) continue;
            double r = c.radius(), top = NeckShape.talusTop(c), run = c.screeReach();
            // The noise-free shape along a ray: the column out to its rim, then the talus to its edge.
            double last = Double.MAX_VALUE;
            for (double d = 0; d <= r + run + 1; d += 0.5) {
                double h = d < r ? c.height() * NeckShape.profile(d / r) : top * NeckShape.talusProfile((d - r) / run);
                assertTrue(h <= last + 1e-9, "never rises outward at " + d);
                last = h;
            }
            assertTrue(c.height() * NeckShape.profile(0.999) - top < 0.1 * c.height(), "no cliff over the talus");
            assertTrue(run > 1.5 * r || run > 30, "the apron flares well past the column: " + run + " " + r);
            assertTrue(c.footReach() <= NeckShape.FOOT_MAX);
        }
    }

    @Test
    void theNeckStandsInsideItsFootAndTheTalusRingsIt() {
        NeckShape.Candidate c = some(12345L);
        double mid = NeckShape.neckHeight(c, c.x(), c.z());
        assertTrue(mid > 0.6 * c.height() && mid <= c.height() + 1e-9, "tall at the middle: " + mid);
        // Inside the column it never dips under its talus.
        for (int dx = -c.radius(); dx <= c.radius(); dx += 3) {
            double h = NeckShape.neckHeight(c, c.x() + dx, c.z());
            if (h > 0) assertTrue(h >= NeckShape.talusTop(c) - 1e-9);
        }
        int far = c.footReach() + 2;
        assertEquals(0.0, NeckShape.neckHeight(c, c.x() + far, c.z()), 0.0);
        assertEquals(0.0, NeckShape.screeHeight(c, c.x() + far, c.z()), 0.0);
        assertEquals(0.0, NeckShape.screeHeight(c, c.x(), c.z()), 0.0, "no talus on the column itself");
        // Just outside the rim, every way round, the talus lies high.
        int piled = 0;
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * 2 * i / 16;
            double r = NeckShape.radiusAt(c, a) + 1.5;
            int x = c.x() + (int) Math.round(Math.cos(a) * r), z = c.z() + (int) Math.round(Math.sin(a) * r);
            if (NeckShape.screeHeight(c, x, z) > 0.25 * c.height()) piled++;
        }
        assertTrue(piled >= 14, "talus all round: " + piled);
    }

    @Test
    void candidatesStayInTheirRangesAndCells() {
        int seen = 0, lows = 0;
        for (int i = -40; i < 40; i++) {
            for (int j = -10; j < 10; j++) {
                NeckShape.Candidate c = NeckShape.candidate(12345L, i, j);
                if (c == null) continue;
                seen++;
                assertTrue(c.radius() >= 10 && c.radius() <= 30, "20 to 60 across");
                assertTrue(c.height() >= 40 && c.height() <= 150);
                assertTrue(c.dikes().length >= 5 && c.dikes().length <= 7, "three large and two to four short");
                assertTrue(Math.floorDiv(c.x(), NeckShape.CELL) == i && Math.floorDiv(c.z(), NeckShape.CELL) == j, "in its cell");
                assertTrue(c.x() - i * NeckShape.CELL >= NeckShape.CELL_MARGIN && c.z() - j * NeckShape.CELL >= NeckShape.CELL_MARGIN);
                double width = 2.0 * c.radius();
                for (int k = 0; k < c.dikes().length; k++) {
                    NeckShape.Dike d = c.dikes()[k];
                    if (k < NeckShape.LARGE) {
                        double lo = NeckShape.LARGE_LENGTH[k][0] * width, hi = NeckShape.LARGE_LENGTH[k][1] * width;
                        assertTrue(d.length() >= lo - 1e-9 && (d.length() <= hi + 1e-9 || d.length() <= c.footReach() + NeckShape.PAST_FOOT + 1e-9),
                                "a large dike five to seventeen widths long: " + d.length() / width);
                        assertTrue(d.length() >= c.footReach() + NeckShape.PAST_FOOT - 1e-9, "runs well past the talus");
                        if (!d.wall()) lows++;
                    } else {
                        assertTrue(d.start() >= 0.7 * c.footReach() - 1e-9, "a short one starts out at the talus's edge");
                        assertTrue(d.length() - d.start() <= NeckShape.SHORT_LENGTH_MAX * width + 1e-9);
                    }
                    assertTrue(d.half() == 0.5 || d.half() == 1.0 || d.half() == 1.5, "1 to 3 blocks thick");
                    if (d.wall()) assertTrue(d.crest() >= NeckShape.WALL_LOWEST && d.crest() <= NeckShape.WALL_HIGHEST);
                    else assertTrue(d.crest() >= NeckShape.LOW_MIN && d.crest() <= NeckShape.LOW_MIN + NeckShape.LOW_SPAN);
                    assertTrue(d.length() + NeckShape.reachAcross(d) <= NeckShape.REACH, "within the reach searched");
                    assertTrue(d.bend() <= (NeckShape.BEND_MIN + NeckShape.BEND_SPAN) * d.length() + 1e-9);
                }
            }
        }
        double share = seen / 1600.0;
        assertTrue(share > 0.25 && share < 0.35, "about three cells in ten hold a candidate: " + share);
        double lowShare = lows / (double) seen;
        assertTrue(lowShare > 0.65 && lowShare < 0.95, "one large dike in three is mostly a low ridge: " + lowShare);
    }

    @Test
    void theSameSeedGivesTheSameCandidate() {
        NeckShape.Candidate a = some(777L), b = some(777L);
        assertNotNull(b);
        assertEquals(a.x(), b.x());
        assertEquals(a.height(), b.height());
        assertEquals(a.dikes().length, b.dikes().length);
        for (int k = 0; k < a.dikes().length; k++) {
            NeckShape.Dike d = a.dikes()[k], e = b.dikes()[k];
            assertEquals(d.angle(), e.angle(), 0.0);
            NeckShape.Profile p = d.profile(), q = e.profile();
            assertEquals(p.size(), q.size());
            for (int i = 0; i < p.size(); i++) {
                assertEquals(p.state(i), q.state(i));
                assertEquals(p.crest(i), q.crest(i), 0.0);
                assertEquals(p.ridge(i), q.ridge(i), 0.0);
                assertEquals(p.shift(i), q.shift(i));
            }
        }
    }

    /** Every dike of the candidates of a band of cells. */
    private static java.util.List<NeckShape.Dike> dikes(long seed) {
        java.util.List<NeckShape.Dike> out = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) {
            for (int j = 0; j < 4; j++) {
                NeckShape.Candidate c = NeckShape.candidate(seed, i, j);
                if (c != null) java.util.Collections.addAll(out, c.dikes());
            }
        }
        return out;
    }

    private static double quantile(java.util.List<Double> values, double q) {
        double[] v = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return v[(int) Math.min(v.length - 1, Math.floor(q * v.length))];
    }

    /** What a dike's line shows at a block along it: the core's top, its heap or its talus, whichever is higher. */
    private static double top(NeckShape.Profile p, int i) {
        return Math.max(p.crest(i), p.ridge(i));
    }

    @Test
    void theStretchesWearAsTheLidarDikesDo() {
        double[] wall = new double[3], low = new double[3];
        java.util.List<Double> gaps = new java.util.ArrayList<>(), ratios = new java.util.ArrayList<>(), spreads = new java.util.ArrayList<>();
        double near = 0, far = 0;
        int walls = 0;
        for (NeckShape.Dike d : dikes(4242L)) {
            NeckShape.Profile p = d.profile();
            int from = (int) Math.ceil(d.start()), run = 0;
            byte prev = -1;
            java.util.List<Double> h = new java.util.ArrayList<>();
            for (int i = from; i < p.size(); i++) {
                byte s = p.state(i);
                if (prev == NeckShape.GAP && s != NeckShape.GAP) gaps.add((double) run);
                run = s == prev ? run + 1 : 1;
                prev = s;
                double share = i / d.length();
                if (share > 0.2 && share < 0.8) {
                    (d.wall() ? wall : low)[s]++;
                    if (d.wall()) h.add(top(p, i));
                }
            }
            if (!d.wall() || h.size() < 60) continue;
            walls++;
            double p90 = quantile(h, 0.9), mean = h.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            double var = h.stream().mapToDouble(v -> (v - mean) * (v - mean)).average().orElse(0);
            ratios.add(quantile(h, 0.5) / p90);
            spreads.add(Math.sqrt(var) / mean);
            // How alike the height is two and eight blocks on: a new height every four to eight blocks.
            double c0 = 0, c2 = 0, c8 = 0;
            for (int i = 0; i + 8 < h.size(); i++) {
                double a = h.get(i) - mean;
                c0 += a * a;
                c2 += a * (h.get(i + 2) - mean);
                c8 += a * (h.get(i + 8) - mean);
            }
            near += c2 / c0;
            far += c8 / c0;
        }
        double tw = wall[0] + wall[1] + wall[2], tl = low[0] + low[1] + low[2];
        assertTrue(walls > 50);
        assertTrue(wall[0] / tw > 0.005 && wall[0] / tw < 0.05, "a wall is seldom gone: " + wall[0] / tw);
        assertTrue(wall[1] / tw > 0.07 && wall[1] / tw < 0.3, "but fallen low here and there: " + wall[1] / tw);
        assertTrue(low[0] / tl > 0.04 && low[0] / tl < 0.33, "a low ridge has many gaps: " + low[0] / tl);
        double g50 = quantile(gaps, 0.5), g90 = quantile(gaps, 0.9);
        assertTrue(g50 >= 1 && g50 <= 3 && g90 >= 5 && g90 <= 14, "gaps of a block or two, a few long: " + g50 + " " + g90);
        double r = quantile(ratios, 0.5), cv = quantile(spreads, 0.5);
        assertTrue(r > 0.38 && r < 0.6, "half of a wall under half its tall height: " + r);
        assertTrue(cv > 0.45 && cv < 0.75, "never even: " + cv);
        assertTrue(near / walls > 0.5, "jagged, not noise: " + near / walls);
        assertTrue(far / walls < 0.35, "a new height within eight blocks: " + far / walls);
    }

    @Test
    void aDikeStartsLowRisesAndFadesOutAlongItsTail() {
        double start = 0, middle = 0, end = 0;
        int n = 0;
        for (NeckShape.Dike d : dikes(99L)) {
            if (!d.wall() || d.start() > 0.1 * d.length()) continue;
            n++;
            assertEquals(0.0, NeckShape.envelope(d, d.start() - 1), 0.0);
            assertEquals(0.0, NeckShape.envelope(d, d.length() + 1), 0.0);
            assertEquals(NeckShape.START_SHARE, NeckShape.envelope(d, d.start()), 1e-9);
            assertEquals(NeckShape.END_SHARE, NeckShape.envelope(d, d.length()), 1e-9);
            assertTrue(d.fadeFrom() >= 0.7 && d.fadeFrom() <= 0.9, "fades over its last tenth to third");
            start += NeckShape.envelope(d, d.start() + 0.02 * (d.length() - d.start()));
            middle += NeckShape.envelope(d, 0.5 * (d.rise() + d.fadeFrom() * d.length()));
            end += NeckShape.envelope(d, 0.97 * d.length());
        }
        assertTrue(n > 20);
        assertTrue(start / n < 0.45 && middle / n > 0.95 && end / n < 0.3, start / n + " " + middle / n + " " + end / n);
    }

    @Test
    void theTalusLiesOnlyAtTheFootOfStandingStretches() {
        int checked = 0;
        for (NeckShape.Dike d : dikes(2024L)) {
            if (!d.wall()) continue;
            NeckShape.Profile p = d.profile();
            double[] out = new double[2];
            for (int i = (int) Math.ceil(d.start()); i < p.size(); i++) {
                boolean standing = false;
                for (int j = Math.max(0, i - NeckShape.FOOT_SPAN); j <= Math.min(p.size() - 1, i + NeckShape.FOOT_SPAN); j++) {
                    if (p.state(j) == NeckShape.STAND) standing = true;
                }
                if (standing) {
                    if (p.state(i) == NeckShape.STAND) assertTrue(p.crest(i) >= p.ridge(i) + 1.0 - 1e-6, "the wall stands proud of its talus");
                    continue;
                }
                checked++;
                if (p.state(i) == NeckShape.GAP) {
                    assertEquals(0.0, p.ridge(i), 0.0, "no talus in a gap away from a standing wall");
                    NeckShape.section(d, i + 0.5, 0.0, 0.5, out);
                    assertEquals(NeckShape.NOTHING, (int) out[1]);
                } else {
                    assertTrue(p.ridge(i) <= NeckShape.HEAP_MIN + NeckShape.HEAP_SPAN + 1e-6, "only a low heap where it fell");
                    NeckShape.section(d, i + 0.5, 6.0 + p.shift(i), 0.5, out);
                    assertTrue(out[0] < 1.0, "the heap is narrow: " + out[0]);
                }
            }
        }
        assertTrue(checked > 200, "worn stretches seen: " + checked);
    }

    @Test
    void aStandingWallIsSheerOverAConcaveTalus() {
        int seen = 0;
        double[] out = new double[2];
        for (NeckShape.Dike d : dikes(31337L)) {
            if (!d.wall()) continue;
            NeckShape.Profile p = d.profile();
            for (int i = (int) Math.ceil(d.start()); i < p.size() && seen < 400; i += 7) {
                if (p.state(i) != NeckShape.STAND || p.crest(i) < 6.0) continue;
                seen++;
                double shift = p.shift(i), half = NeckShape.effectiveHalf(d), ridge = p.ridge(i);
                NeckShape.section(d, i + 0.5, shift, 0.5, out);
                assertEquals(NeckShape.CORE, (int) out[1]);
                assertEquals(p.crest(i), out[0], 1e-6);
                // One block out from the core the ground has dropped to the talus: the wall's face is sheer.
                NeckShape.section(d, i + 0.5, shift + half + 1.0, 0.5, out);
                if (out[1] != NeckShape.CORE) {
                    assertTrue(p.crest(i) - out[0] >= 1.0, "a face at least a block high");
                    assertTrue(out[0] <= ridge + 1e-9);
                }
                // The talus falls away concave, no steeper than its angle of rest, and reaches well out.
                double last = ridge, lastStep = Double.MAX_VALUE, w = NeckShape.flankWidth(d, ridge);
                for (double u = 0.05; u <= 1.0 + 1e-9; u += 0.05) {
                    double f = ridge * NeckShape.flank(d, u), step = (last - f) / (0.05 * w);
                    assertTrue(step <= NeckShape.FOOT_SLOPE + 1e-9, "no steeper than its angle of rest: " + step);
                    assertTrue(step <= lastStep + 1e-9, "concave");
                    lastStep = step;
                    last = f;
                }
                assertTrue(w >= 1.5 * ridge, "a broad talus: " + w + " for " + ridge);
            }
        }
        assertTrue(seen > 100, "standing walls seen: " + seen);
    }

    @Test
    void aLowRidgeLaysNothingInItsGaps() {
        int gaps = 0;
        double[] out = new double[2];
        for (NeckShape.Dike d : dikes(555L)) {
            if (d.wall()) continue;
            NeckShape.Profile p = d.profile();
            for (int i = (int) Math.ceil(d.start()); i < p.size(); i++) {
                if (p.state(i) != NeckShape.GAP) continue;
                gaps++;
                assertEquals(0.0, p.ridge(i), 0.0, "no ridge in a gap");
                for (double across = -3.0; across <= 3.0; across += 1.0) {
                    NeckShape.section(d, i + 0.5, across + p.shift(i), 0.5, out);
                    assertEquals(NeckShape.NOTHING, (int) out[1], "a gap lays nothing");
                }
            }
        }
        assertTrue(gaps > 50, "gaps seen: " + gaps);
    }

    @Test
    void aLowRidgeIsRoundedWithASmallLip() {
        int seen = 0;
        for (NeckShape.Dike d : dikes(555L)) {
            if (d.wall()) continue;
            NeckShape.Profile p = d.profile();
            for (int i = (int) Math.ceil(d.start()); i < p.size(); i += 5) {
                if (p.state(i) != NeckShape.STAND || p.ridge(i) < 1.0) continue;
                seen++;
                double lip = p.crest(i) - p.ridge(i);
                assertEquals(NeckShape.LIP_SHARE * p.ridge(i), lip, 1e-4, "a small lip over the ridge");
                assertTrue(p.crest(i) <= NeckShape.tallest(d) * (1 + NeckShape.LIP_SHARE) + 1e-6);
                double w = NeckShape.flankWidth(d, p.ridge(i));
                assertTrue(p.ridge(i) / w <= 0.3, "gentle flanks");
            }
        }
        assertTrue(seen > 100, "low ridges seen: " + seen);
    }

    @Test
    void theLineRunsInSegmentsSteppingALittleSideways() {
        int joins = 0, stepped = 0;
        double[] out = new double[2];
        for (NeckShape.Dike d : dikes(8L)) {
            NeckShape.Profile p = d.profile();
            for (int i = 1; i < p.size(); i++) {
                assertTrue(Math.abs(p.shift(i)) <= NeckShape.SHIFT_MAX);
                int by = Math.abs(p.shift(i) - p.shift(i - 1));
                assertTrue(by <= 2, "never more than two blocks at a join");
                if (by == 0 || p.state(i) != NeckShape.STAND || p.state(i - 1) != NeckShape.STAND) continue;
                stepped++;
                // Both segments run on past the join: the core at either offset on the blocks either side of it.
                NeckShape.section(d, i - 0.5, p.shift(i), 0.5, out);
                assertEquals(NeckShape.CORE, (int) out[1], "the next segment starts beside the last one's end");
                NeckShape.section(d, i + 0.5, p.shift(i - 1), 0.5, out);
                assertEquals(NeckShape.CORE, (int) out[1], "the last segment runs on beside the next one's start");
            }
            for (int i = (int) Math.ceil(d.start()) + 1; i < p.size(); i++) {
                if (p.state(i) == NeckShape.STAND && p.state(i - 1) == NeckShape.STAND && p.shift(i) == p.shift(i - 1)) continue;
                if (p.state(i) != p.state(i - 1) || p.shift(i) != p.shift(i - 1)) joins++;
            }
        }
        assertTrue(stepped > 50, "segments step inside standing stretches: " + stepped);
        assertTrue(joins > stepped, "joins seen: " + joins);
    }

    @Test
    void aColumnOnTheLineIsInTheCore() {
        NeckShape.Candidate c = some(99L);
        NeckShape.Dike d = c.dikes()[0];
        double[] at = new double[2], out = new double[2];
        for (double along = d.start(); along < d.length(); along += 97) {
            double w = NeckShape.wander(d, along);
            double x = c.x() + d.dirX() * along - d.dirZ() * w, z = c.z() + d.dirZ() * along + d.dirX() * w;
            NeckShape.place(c, d, (int) Math.floor(x), (int) Math.floor(z), at);
            assertEquals(along, at[0], 1.5);
            assertTrue(Math.abs(at[1]) < 1.5, "on the line: " + at[1]);
        }
        // Past the steps and the core, a column is never the core.
        for (int i = (int) Math.ceil(d.start()); i < d.profile().size(); i += 3) {
            NeckShape.section(d, i + 0.5, NeckShape.SHIFT_MAX + NeckShape.effectiveHalf(d) + 0.5, 0.5, out);
            assertTrue(out[1] != NeckShape.CORE);
            NeckShape.section(d, i + 0.5, NeckShape.reachOffLine(d), 0.5, out);
            assertEquals(NeckShape.NOTHING, (int) out[1], "nothing past its reach");
        }
    }

    @Test
    void theLineBowsALittleAndGently() {
        int bent = 0, all = 0;
        for (NeckShape.Dike d : dikes(2024L)) {
            all++;
            double lo = 0, hi = 0, prev = NeckShape.wander(d, 0);
            assertEquals(0.0, prev, 0.0, "leaves the neck's middle");
            for (double a = 1; a <= d.length(); a += 1) {
                double w = NeckShape.wander(d, a);
                assertTrue(Math.abs(w) <= NeckShape.wanderMax(d) + 1e-9);
                assertTrue(Math.abs(w - prev) < 0.45, "gently: " + Math.abs(w - prev));
                prev = w;
                lo = Math.min(lo, w);
                hi = Math.max(hi, w);
            }
            if (hi - lo > 0.01 * d.length()) bent++;
        }
        assertTrue(bent * 2 >= all, "most lines are not ruler straight: " + bent + " of " + all);
    }

    @Test
    void theNeckStandsInsideItsFootAndTheScreeRingsIt() {
        NeckShape.Candidate c = some(12345L);
        double mid = NeckShape.neckHeight(c, c.x(), c.z());
        assertTrue(mid > 0.4 * c.height() && mid <= c.height() + 1e-9, "tall at the middle: " + mid);
        int far = c.footReach() + 2;
        assertEquals(0.0, NeckShape.neckHeight(c, c.x() + far, c.z()), 0.0);
        assertEquals(0.0, NeckShape.screeHeight(c, c.x() + far, c.z()), 0.0);
        assertEquals(0.0, NeckShape.screeHeight(c, c.x(), c.z()), 0.0, "no scree on the neck itself");
        // Just outside the rim, every way round, the scree lies.
        int piled = 0;
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * 2 * i / 16;
            double r = NeckShape.radiusAt(c, a) + 1.5;
            int x = c.x() + (int) Math.round(Math.cos(a) * r), z = c.z() + (int) Math.round(Math.sin(a) * r);
            if (NeckShape.screeHeight(c, x, z) > 2.0) piled++;
        }
        assertTrue(piled >= 14, "scree all round: " + piled);
    }


    @Test
    void theNoisesStayInRange() {
        for (int i = -500; i < 500; i++) {
            double a = NeckShape.noise1(5L, i * 0.173), b = NeckShape.noise2(9L, i * 7, -i * 3, 5.0);
            assertTrue(a >= -1 && a <= 1 && b >= -1 && b <= 1);
            double r = NeckShape.roll(3L, i, i * 2, -i);
            assertTrue(r >= 0 && r < 1);
        }
    }

    @Test
    void findDikeStandsAtTheFootOfAStandingStretchFacingTheWall() {
        int checked = 0;
        double[] at = new double[2], sec = new double[2];
        for (int i = 0; checked < 40 && i < 4000; i++) {
            NeckShape.Candidate c = NeckShape.candidate(4242L + i, i, -i);
            if (c == null || c.dikes().length == 0) continue;
            java.util.List<NeckShape.Foothold> holds = NeckShape.footholds(c, null, 0.0, 12);
            assertTrue(holds.size() <= 12, "at most the number asked");
            for (int h = 0; h < holds.size(); h++) {
                NeckShape.Foothold f = holds.get(h);
                NeckShape.Dike k = f.dike();
                // The core column is the dike's standing core, the wall's top well over the foot beside it.
                NeckShape.place(c, k, f.coreX(), f.coreZ(), at);
                NeckShape.section(k, at[0], at[1], 0.5, sec);
                assertEquals(NeckShape.CORE, (int) sec[1], "on the core");
                assertEquals(NeckShape.STAND, k.profile().state(f.along()), "a standing stretch");
                double top = sec[0];
                assertTrue(top >= NeckShape.FOOT_STANDS, "standing over the ground: " + top);
                NeckShape.place(c, k, f.footX(), f.footZ(), at);
                assertTrue(Math.abs(at[0] - (f.along() + 0.5)) < 2.0, "beside the stretch's middle");
                assertTrue((at[1] - k.profile().shift(f.along())) * f.side() > 0, "on its side");
                NeckShape.section(k, at[0], at[1], 0.5, sec);
                assertTrue(sec[1] != NeckShape.CORE, "off the core");
                assertTrue(top - sec[0] >= NeckShape.FOOT_STANDS, "the wall stands over the foot");
                assertTrue(Math.hypot(f.footX() - f.coreX(), f.footZ() - f.coreZ()) <= 4.5, "at its foot");
                assertTrue(f.run() >= NeckShape.FOOT_RUN, "a stretch worth the trip");
                // Facing the wall: the look's way points from the foot to the core.
                double yaw = Math.toRadians(f.yaw());
                double lx = -Math.sin(yaw), lz = Math.cos(yaw);
                double dx = f.coreX() - f.footX(), dz = f.coreZ() - f.footZ();
                assertTrue(lx * dx + lz * dz > 0.5 * Math.hypot(dx, dz), "facing the wall");
                // The longest stretches first, then the longer dikes.
                if (h > 0) {
                    NeckShape.Foothold e = holds.get(h - 1);
                    assertTrue(e.run() > f.run() || e.run() == f.run() && e.dike().length() >= f.dike().length(), "in order");
                }
            }
            if (!holds.isEmpty()) checked++;
        }
        assertTrue(checked >= 10, "dikes seen: " + checked);
        NeckShape.Candidate bare = new NeckShape.Candidate(0, 0, 20, 30, new double[0], new NeckShape.Dike[0], 1L);
        assertTrue(NeckShape.footholds(bare, null, 0.0, 8).isEmpty(), "no dikes, no foothold");
    }

    @Test
    void findDikeKeepsClearOfTheWaterAndTriesTheNextStretches() {
        int checked = 0;
        for (int i = 0; checked < 20 && i < 4000; i++) {
            NeckShape.Candidate c = NeckShape.candidate(5150L + i, i, i);
            if (c == null || c.dikes().length == 0) continue;
            java.util.List<NeckShape.Foothold> dry = NeckShape.footholds(c, null, 0.0, 1000);
            if (dry.size() < 4) continue;
            // A river along the first foothold's column, the way the generator gives its distance: those near it go.
            NeckShape.Foothold wet = dry.get(0);
            NeckShape.WaterEdge river = (x, z) -> Math.abs(x - wet.footX()) - 2.0;
            double clear = 21.0;
            java.util.List<NeckShape.Foothold> holds = NeckShape.footholds(c, river, clear, 6);
            for (NeckShape.Foothold f : holds) {
                assertTrue(river.at(f.footX(), f.footZ()) >= clear && river.at(f.coreX(), f.coreZ()) >= clear, "dry");
            }
            // The rest keep their order: the dry ones of the full list, the first six of them.
            java.util.List<NeckShape.Foothold> expect = new java.util.ArrayList<>();
            for (NeckShape.Foothold f : dry) {
                if (expect.size() < 6 && river.at(f.footX(), f.footZ()) >= clear && river.at(f.coreX(), f.coreZ()) >= clear) expect.add(f);
            }
            assertEquals(expect.size(), holds.size());
            for (int h = 0; h < holds.size(); h++) {
                assertEquals(expect.get(h).footX(), holds.get(h).footX());
                assertEquals(expect.get(h).footZ(), holds.get(h).footZ());
            }
            assertTrue(holds.isEmpty() || holds.get(0) != wet, "the wet one is passed over");
            // Water everywhere: nothing.
            assertTrue(NeckShape.footholds(c, (x, z) -> 0.0, clear, 6).isEmpty(), "all wet");
            checked++;
        }
        assertTrue(checked >= 5, "necks seen: " + checked);
    }

    @Test
    void theBodyRunsUnderEveryStretchOfTheLineAndNoWiderThanTheCore() {
        int lines = 0;
        for (NeckShape.Dike d : dikes(777L)) {
            NeckShape.Profile p = d.profile();
            double half = NeckShape.effectiveHalf(d);
            for (int i = (int) Math.ceil(d.start()); i < p.size(); i++) {
                double mid = i + 0.5;
                assertTrue(NeckShape.inBody(d, mid, p.shift[i]), "on the line at " + i);
                assertTrue(!NeckShape.inBody(d, mid, p.shift[i] + half + 0.01), "off the core at " + i);
            }
            assertTrue(!NeckShape.inBody(d, d.start() - 0.5, 0.0), "before it begins");
            lines++;
        }
        assertTrue(lines >= 10, "dikes seen: " + lines);
    }

    @Test
    void aDrownedRidgeStaysUnderDeepWaterAndBreaksOutOnlyInShallows() {
        int islets = 0, shallow = 0;
        for (NeckShape.Dike d : dikes(4242L)) {
            for (int a = 0; a < (int) d.length(); a += 3) {
                int deep = NeckShape.drownedTop(d, a, 60, 75);
                assertTrue(deep > 60 && deep < 75, "deep ridge " + deep);
                assertTrue(deep <= 60 + NeckShape.DROWNED_MAX, "deep ridge " + deep);
                int low = NeckShape.drownedTop(d, a, 60, 63);
                assertTrue(low > 60 && low <= 65, "shallow ridge " + low);
                shallow++;
                if (low > 63) islets++;
                assertEquals(60, NeckShape.drownedTop(d, a, 60, 60));
            }
        }
        assertTrue(islets > 0 && islets < shallow, "islets " + islets + " of " + shallow);
    }

    /** The distance to the nearest wet place on a line, both ways, capped past the reach. */
    @Test
    void shoreDistanceBothWays() {
        boolean[] wet = new boolean[12];
        wet[5] = true;
        int[] d = NeckShape.shoreDistance(wet, 3);
        assertEquals(4, d[0]);
        assertEquals(3, d[2]);
        assertEquals(1, d[4]);
        assertEquals(0, d[5]);
        assertEquals(2, d[7]);
        assertEquals(4, d[11]);
        int[] none = NeckShape.shoreDistance(new boolean[6], 5);
        for (int v : none) assertEquals(6, v);
    }

    /** A wall sinks to a block at the shore and rises a block and a half a block back from it, past the tallest. */
    @Test
    void shoreCapRisesFromTheWater() {
        assertEquals(1, Math.round(NeckShape.shoreCap(1)));
        assertTrue(NeckShape.shoreCap(0) == NeckShape.shoreCap(1));
        for (int s = 1; s < VolcanicNecksReach.REACH; s++) {
            double step = NeckShape.shoreCap(s + 1) - NeckShape.shoreCap(s);
            assertEquals(NeckShape.SHORE_SLOPE, step, 1e-9);
        }
        // Past the reach the wall stands uncapped: the cap there must already be over the tallest wall.
        double tallest = NeckShape.WALL_HIGHEST * (1.0 + NeckShape.SWELL) * NeckShape.WALL_JAG[NeckShape.WALL_JAG.length - 1];
        assertTrue(NeckShape.shoreCap(VolcanicNecksReach.REACH) >= tallest,
                "cap " + NeckShape.shoreCap(VolcanicNecksReach.REACH) + " tallest " + tallest);
    }

    /** VolcanicNecks.SHORE_REACH, kept here: that class needs the game's blocks to load. */
    static final class VolcanicNecksReach {
        static final int REACH = 24;
    }
}
