// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The shape, the volume and the clock of an island born out of the sea (round 409). */
class IslandShapeTest {

    private static final long[] SEEDS = {3, 5, 7, 11, 12345, 424242, -9};

    private static IslandBudget.Bed floor(IslandShape.Plan p, int depth) {
        IslandBudget.Bed b = IslandBudget.Bed.empty(p);
        for (int i = 0; i < b.size(); i++) {
            for (int j = 0; j < b.size(); j++) b.set(i, j, -depth + (int) Math.round(1.5 * Math.sin(i * 0.2) + 1.2 * Math.cos(j * 0.17)));
        }
        return b;
    }

    @Test
    void theCraterWidensSlowerThanItsWallIsSteep() {
        for (double h = -40; h < 40; h += 0.25) {
            assertTrue(IslandShape.INN * (IslandShape.crater(h + 0.25) - IslandShape.crater(h)) / 0.25 < 1, "at " + h);
        }
    }

    @Test
    void anIslandIsAsLargeAndHighAsTheBandsAsk() {
        for (long seed : SEEDS) {
            for (int depth : new int[]{14, 24, 34}) {
                IslandShape.Plan p = IslandShape.plan(seed, 100, -50, depth, 75);
                IslandBudget b = new IslandBudget(p, floor(p, depth));
                IslandBudget.Stand s = b.last();
                String at = "seed " + seed + " depth " + depth + ": " + s;
                assertTrue(s.radius() > 66 && s.radius() < 96, at);
                assertTrue(s.peak() >= 23 && s.peak() <= 34, at);
                // Height over half width of real tuff rings and cones: 0.16 to 0.41.
                assertTrue(s.peak() / s.radius() > 0.16 && s.peak() / s.radius() < 0.45, at);
                double million = s.blocks() / 1e6;
                assertTrue(depth == 14 ? million > 0.4 && million < 0.9 : depth == 24 ? million > 0.75 && million < 1.5
                        : million > 1.2 && million < 2.4, at);
                assertTrue(b.foot() < p.reach(), at + " foot " + b.foot() + " reach " + p.reach());
            }
        }
    }

    /** A steady flow: the peak goes as the time to the power 0.6 or a little over, as Surtsey's did (0.62). */
    @Test
    void aSteadyFlowGrowsAsSurtseyDid() {
        double sum = 0;
        for (long seed : SEEDS) {
            IslandShape.Plan p = IslandShape.plan(seed, 0, 0, 24, 75);
            IslandBudget b = new IslandBudget(p, floor(p, 24));
            double v0 = b.blocks(0), sx = 0, sy = 0, sxx = 0, sxy = 0;
            int n = 0;
            for (IslandBudget.Stand s : b.stands()) {
                if (s.crest() < 2) continue;
                double x = Math.log(s.blocks() - v0), y = Math.log(s.peak());
                sx += x;
                sy += y;
                sxx += x * x;
                sxy += x * y;
                n++;
            }
            double power = (n * sxy - sx * sy) / (n * sxx - sx * sx);
            assertTrue(power > 0.5 && power < 0.95, "seed " + seed + ": " + power);
            sum += power;
        }
        assertTrue(sum / SEEDS.length > 0.55 && sum / SEEDS.length < 0.85, "mean " + sum / SEEDS.length);
    }

    @Test
    void blocksAndCrestTurnRoundIntoEachOther() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        IslandBudget b = new IslandBudget(p, floor(p, 24));
        double was = -1;
        for (double c = -20; c <= p.end(); c += 0.5) {
            double v = b.blocks(c);
            assertTrue(v >= was);
            was = v;
            assertEquals(c, b.crest(v), 0.05);
        }
    }

    /** Hardly a column sinks as the crest rises: what does is held up by the builder, and must stay a rarity. */
    @Test
    void hardlyAColumnSinksAsItGrows() {
        for (long seed : SEEDS) {
            IslandShape.Plan p = IslandShape.plan(seed, 0, 0, 24, 75);
            int fell = 0, all = 0;
            for (int x = -100; x <= 100; x += 3) {
                for (int z = -100; z <= 100; z += 3) {
                    double last = -24;
                    for (double c = -20; c <= p.end(); c += 1) {
                        double t = IslandShape.top(p, -24, x, z, c, 1);
                        assertTrue(t >= -24);
                        all++;
                        if (t < last - 1) fell++;
                        last = t;
                    }
                }
            }
            assertTrue(fell < all * 0.012, "seed " + seed + ": " + fell + " of " + all);
        }
    }

    /** The sea runs in through the breach while it stands open, and nowhere once it is shut. */
    @Test
    void theBreachLetsTheSeaInUntilItIsShut() {
        for (long seed : SEEDS) {
            IslandShape.Plan p = IslandShape.plan(seed, 0, 0, 24, 75);
            for (double c = 6; c <= p.end(); c += 4) assertTrue(seaReachesVent(p, c, 1), "seed " + seed + " crest " + c);
            assertFalse(seaReachesVent(p, p.end(), 0), "seed " + seed + " shut");
        }
    }

    private static boolean seaReachesVent(IslandShape.Plan p, double crest, double open) {
        int h = 140, n = 2 * h + 1;
        boolean[] seen = new boolean[n * n];
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        q.add(new int[]{-h, -h});
        while (!q.isEmpty()) {
            int[] a = q.poll();
            if (Math.abs(a[0]) > h || Math.abs(a[1]) > h || seen[(a[0] + h) * n + a[1] + h]) continue;
            seen[(a[0] + h) * n + a[1] + h] = true;
            if (Math.round(IslandShape.top(p, -24, a[0], a[1], crest, open)) >= 0) continue;
            if (Math.hypot(a[0], a[1]) < 7) return true;
            q.add(new int[]{a[0] + 1, a[1]});
            q.add(new int[]{a[0] - 1, a[1]});
            q.add(new int[]{a[0], a[1] + 1});
            q.add(new int[]{a[0], a[1] - 1});
        }
        return false;
    }

    /** No perfect circle and no level crest: the coast's distance and the ring's height differ round the island. */
    @Test
    void theCoastIsNoCircle() {
        for (long seed : SEEDS) {
            IslandShape.Plan p = IslandShape.plan(seed, 0, 0, 24, 75);
            double least = 1e9, most = 0;
            for (int i = 0; i < 48; i++) {
                double a = i * Math.PI / 24;
                int d = 140;
                while (d > 0 && IslandShape.top(p, -24, (int) (Math.cos(a) * d), (int) (Math.sin(a) * d), p.end(), 1) < 0.5) d--;
                least = Math.min(least, d);
                most = Math.max(most, d);
            }
            assertTrue(most > least * 1.35, "seed " + seed + ": " + least + " to " + most);
        }
    }

    @Test
    void aKeptChunkGivesTheSameHeights() {
        IslandShape.Plan p = IslandShape.plan(5, 1000, -777, 24, 75);
        IslandBudget.Bed bed = floor(p, 24);
        IslandField f = new IslandField(p, bed, 150);
        double[] out = new double[256];
        int i = f.index(1000 >> 4, -777 >> 4);
        f.heights(i, 10, 1, out);
        int x0 = f.chunkX(i) << 4, z0 = f.chunkZ(i) << 4;
        for (int k = 0; k < 256; k += 17) {
            int x = x0 + k / 16, z = z0 + k % 16;
            assertEquals(IslandShape.top(p, bed.at(x, z), x, z, 10, 1), out[k], 1e-9);
        }
    }

    @Test
    void aBreachHeldOpenEndsWithoutLava() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        IslandBudget b = new IslandBudget(p, floor(p, 24));
        IslandClock.State s = new IslandClock.State();
        IslandClock.Facts open = new IslandClock.Facts(true, false, -2, false, IslandClock.Fate.ISLE);
        for (long t = 0; t < 2_000_000 && s.stage != IslandClock.Stage.QUIET; t++) {
            IslandClock.tick(s, p, b, 2, 4, open);
            assertTrue(s.stage != IslandClock.Stage.LAVA);
        }
        assertEquals(IslandClock.Stage.QUIET, s.stage);
    }

    @Test
    void theStagesComeInOrderAndTheClockWaitsForTheWriting() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        IslandBudget b = new IslandBudget(p, floor(p, 24));
        IslandClock.State s = new IslandClock.State();
        IslandClock.Facts ok = new IslandClock.Facts(true, false, 4, true, IslandClock.Fate.ISLE);
        IslandClock.Stage was = s.stage;
        long ticks = 0, built = 0;
        double crest = -99;
        while (s.stage != IslandClock.Stage.OLD && ticks < 2_000_000) {
            boolean step = IslandClock.tick(s, p, b, 2, 1, ok);
            assertEquals(step, s.stage != was);
            assertTrue(s.stage.ordinal() == was.ordinal() || s.stage.ordinal() == was.ordinal() + 1);
            was = s.stage;
            ticks++;
            if (s.stage == IslandClock.Stage.CLOSING && built == 0) built = ticks;
            assertTrue(s.crest >= crest);
            crest = s.crest;
        }
        assertEquals(IslandClock.Stage.OLD, s.stage);
        // The tremor, the building (its first part at half the rate) and no more: an hour and a quarter or so.
        assertTrue(built > 74 * 1200 && built < 95 * 1200, "built after " + built / 1200.0 + " minutes");
        IslandClock.State w = new IslandClock.State();
        for (int i = 0; i < 100_000; i++) IslandClock.tick(w, p, b, 2, 1, new IslandClock.Facts(false, false, 0, false, IslandClock.Fate.ISLE));
        assertEquals(IslandClock.Stage.TREMOR, w.stage, "nothing is laid before every chunk is there");
        IslandClock.tick(w, p, b, 2, 1, ok);
        double due = w.due;
        for (int i = 0; i < 1000; i++) IslandClock.tick(w, p, b, 2, 1, new IslandClock.Facts(true, true, 0, false, IslandClock.Fate.ISLE));
        assertEquals(due, w.due, 0, "the clock waits while the writing lies behind");
    }

    @Test
    void anIslandThatFailsStopsBelowItsMark() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        IslandBudget b = new IslandBudget(p, floor(p, 24));
        for (IslandClock.Fate f : new IslandClock.Fate[]{IslandClock.Fate.SHOAL, IslandClock.Fate.ISLET}) {
            IslandClock.State s = new IslandClock.State();
            for (int i = 0; i < 400_000 && s.stage != IslandClock.Stage.QUIET; i++) {
                IslandClock.tick(s, p, b, 2, 1, new IslandClock.Facts(true, false, -99, false, f));
            }
            assertEquals(IslandClock.Stage.QUIET, s.stage);
            assertEquals(f.ends, s.crest, 0.5);
        }
    }

    @Test
    void jetsAreTheSameForAllWhoAskAndReachTheirHeight() {
        for (long slot = 0; slot < 400; slot++) {
            IslandJets.Jet a = IslandJets.jet(77, slot, 5), b = IslandJets.jet(77, slot, 5);
            assertEquals(a.at(), b.at());
            assertEquals(a.fingers().length, b.fingers().length);
            assertTrue(a.at() >= slot * IslandJets.SLOT && a.at() < (slot + 1) * IslandJets.SLOT);
            assertTrue(a.fingers().length >= 5 && a.fingers().length <= IslandJets.FINGERS);
            assertTrue(a.height() >= IslandJets.LEAST && a.height() <= IslandJets.MOST);
            for (IslandJets.Finger f : a.fingers()) assertTrue(f.height() <= a.height() + 1e-9 && f.lean() <= Math.toRadians(35.01));
        }
        assertTrue(IslandJets.jet(77, 5, -8).height() < 12);
        for (double h : new double[]{5, 25, 60, 135}) assertEquals(h, IslandJets.apex(IslandJets.launch(h)), 1.5);
        int rushes = 0;
        for (int i = 0; i < 200; i++) {
            IslandJets.Rush r = IslandJets.rush(77, (long) i * IslandJets.RUSH_SLOT + 7);
            if (r == null) continue;
            rushes++;
            assertTrue(r.until() - r.from() >= 300 && r.until() - r.from() <= 6000);
            assertTrue(r.from() >= (long) i * IslandJets.RUSH_SLOT && r.until() <= (long) (i + 1) * IslandJets.RUSH_SLOT);
        }
        assertTrue(rushes > 140 && rushes < 195, "rushes " + rushes);
    }
}
