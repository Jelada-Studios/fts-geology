// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The later eruptions of an island born at sea (round 423): their list, the heaps they leave, and what is kept of them. */
class AgainRuleTest {

    private static final double WHOLE = Double.NaN;

    private static final long[] SEEDS = {3, 5, 7, 11, 12345, 424242, -9};

    @Test
    void theListIsTheSameEachTimeAndDiffersByIsland() {
        for (long seed : SEEDS) {
            for (int n = 0; n < 12; n++) {
                AgainRule.Event a = AgainRule.event(seed, n), b = AgainRule.event(seed, n), o = AgainRule.event(seed + 1, n);
                assertEquals(a.gap(), b.gap());
                assertEquals(a.size(), b.size());
                assertArrayEquals(a.vents(), b.vents());
                assertNotEquals(a.gap(), o.gap());
            }
        }
    }

    @Test
    void restsGrowLongerAndMostEruptionsAreSmall() {
        double early = 0, late = 0;
        int small = 0, large = 0, crater = 0, two = 0, dry = 0, all = 0;
        for (long seed = 0; seed < 400; seed++) {
            for (int n = 0; n < 12; n++) {
                AgainRule.Event e = AgainRule.event(seed * 7919, n);
                assertTrue(e.gap() >= 0.5 && e.gap() <= 1.5 * AgainRule.SLOWEST);
                assertTrue(e.size() >= 0 && e.size() <= 1);
                double share = 0;
                for (AgainRule.Vent v : e.vents()) {
                    share += v.share();
                }
                assertEquals(1, share, 1e-9);
                assertTrue(n > 0 || !e.ashy());
                if (n < 3) early += e.gap();
                if (n >= 9) late += e.gap();
                if (e.size() < 0.33) small++;
                if (e.size() > 0.67) large++;
                if (e.vents()[0].crater()) crater++;
                if (e.vents().length == 2) two++;
                if (e.ashy()) dry++;
                all++;
            }
        }
        assertTrue(late > early * 1.6);
        assertTrue(small > 1.8 * large, small + " small, " + large + " large");
        assertTrue(crater > 0.4 * all && crater < 0.6 * all);
        assertTrue(two > 0.2 * all && two < 0.6 * all);
        assertTrue(dry > 0.1 * all && dry < 0.3 * all);
    }

    @Test
    void theSteamStandsWhereTheLavaComesOut() {
        AgainRule.Steam cinders = AgainRule.steam(IslandAgain.Phase.CINDERS.ordinal(), 0.5, false), lava = AgainRule.steam(IslandAgain.Phase.LAVA.ordinal(), 1, true);
        assertTrue(cinders.top() > 0.1 && cinders.mouths() == 0);
        assertTrue(lava.mouths() > 5 * lava.top(), "most of it over the lava");
        assertTrue(lava.top() > 0, "a wisp is left at the top");
        AgainRule.Steam cooling = AgainRule.steam(IslandAgain.Phase.COOLING.ordinal(), 1, true);
        assertTrue(cooling.top() + cooling.mouths() < 0.4 * (lava.top() + lava.mouths()));
        assertTrue(AgainRule.steam(IslandAgain.Phase.LAVA.ordinal(), 1, false).top() > 0.1, "never without any steam");
        assertEquals(0, AgainRule.steam(0, 1, true).top());
        for (int n = 1; n <= 4; n++) {
            double all = 0;
            for (int i = 0; i < n; i++) all += AgainRule.mouthShare(i, n);
            assertEquals(1, all, 1e-9);
        }
    }

    @Test
    void aPacketKeepsTheMouthsItNames() {
        net.minecraft.network.FriendlyByteBuf buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        float[] mouths = {-10.5f, 71, 20.5f, -3.5f, 69, 28.5f};
        com.jeladastudios.ftsgeology.network.IslandAgainPacket.encode(new com.jeladastudios.ftsgeology.network.IslandAgainPacket(4, -77L, -5, 6, 63,
                (byte) 3, 1, 0.4f, -12, 80.5f, 13, 90, mouths), buf);
        com.jeladastudios.ftsgeology.network.IslandAgainPacket p = com.jeladastudios.ftsgeology.network.IslandAgainPacket.decode(buf);
        assertArrayEquals(mouths, p.mouths());
        assertEquals(90, p.r());
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void thePulsesBringTheLavaTheyAreGiven() {
        for (int n = 0; n < 40; n++) {
            AgainRule.Event e = AgainRule.event(77, n);
            for (int v = 0; v < e.vents().length; v++) {
                double sum = 0, minutes = 0;
                for (AgainRule.Pulse p : AgainRule.pulses(77, e, v, 5000, m -> 60 * m)) {
                    sum += p.rate() * 60 * p.minutes();
                    minutes += p.minutes() + p.pause();
                    assertTrue(p.minutes() >= 1 && p.pause() >= 0);
                }
                assertEquals(5000, sum, 1e-6);
                assertTrue(minutes < 16);
            }
            assertEquals(0, AgainRule.pulses(77, e, 0, 0, m -> m).length);
        }
    }

    /** A cone in an empty crater, on flat ground five blocks over the sea; and on the outer slope running down into it. */
    private static AgainRule.Ground flat(int h) {
        return (x, z) -> h;
    }

    private static AgainRule.Ground slope() {
        return (x, z) -> Math.max(-24, (int) Math.floor(14 - 0.53 * x));
    }

    private static double solved(AgainRule.Cone c, AgainRule.Ground g, double blocks, double most) {
        return AgainRule.solve(c, g, blocks, most);
    }

    @Test
    void aHeapTakesTheCindersItIsGivenAndNoMore() {
        for (int salt = 0; salt < 1000; salt += 137) {
            for (double blocks : new double[]{1000, 3000, 7500}) {
                AgainRule.Cone c = new AgainRule.Cone(0, 0, 5, 5, true, salt, WHOLE);
                double crest = solved(c, flat(5), blocks, 60);
                assertEquals(blocks, AgainRule.takes(c.at(crest), flat(5), 1), 0.12 * blocks + 60);
                assertTrue(crest > 8 && crest < 24, "crest " + crest);
                AgainRule.Cone s = new AgainRule.Cone(0, 0, 14, 14, false, salt, WHOLE);
                double side = solved(s, slope(), blocks, 60);
                assertTrue(AgainRule.takes(s.at(side), slope(), 1) < 1.12 * blocks + 60);
                assertTrue(side > 14.4 && side < 14 + 14, "side " + side + " over 14");
            }
        }
    }

    @Test
    void aHeapEndsWhereItMayAndNeverSinksAsItGrows() {
        AgainRule.Cone c = new AgainRule.Cone(0, 0, 5, 5, true, 4321, WHOLE);
        assertEquals(12, solved(c, flat(5), 1e7, 12));
        AgainRule.Cone end = c.at(20);
        neverSinks(end);
        for (double way = 0; way < 6; way += 0.7) neverSinks(new AgainRule.Cone(0, 0, 5, 20, true, 4321, way));
    }

    private static void neverSinks(AgainRule.Cone end) {
        for (int x = -50; x <= 50; x += 2) {
            for (int z = -50; z <= 50; z += 2) {
                double was = -1e9;
                for (int i = 0; i <= 50; i++) {
                    double t = AgainRule.top(end.at(AgainRule.crestAt(end, i / 50.0)), x, z);
                    assertTrue(t >= was - 0.35, "sinks at " + x + "," + z + " by " + (was - t));
                    was = Math.max(was, t);
                }
            }
        }
    }

    /** Round 428: lava rising in the pit stands walled in all round but on the one side, and runs down to the ground there. */
    @Test
    void lavaLeavesThePitByItsBreach() {
        for (int salt = 0; salt < 1000; salt += 61) {
            for (double high : new double[]{3, 7, 14}) {
                double way = salt * 0.1;
                AgainRule.Cone c = new AgainRule.Cone(0, 0, 5, 5 + high, true, salt, way);
                assertTrue(c.sill() > AgainRule.top(c, 0, 0) + 0.5, "it stands a little in the pit first");
                for (int d = 1; d < 40; d++) {
                    double t = AgainRule.top(c, (int) Math.round(d * Math.cos(way)), (int) Math.round(d * Math.sin(way)));
                    assertTrue(t <= c.sill() + 0.6, "blocked at " + d + " by " + (t - c.sill()));
                }
                // A horseshoe: the breach takes the near side, the whole far side stands a block or more over it.
                double pit = AgainRule.pit(high), least = 99;
                for (double a = 1.7; a < 2 * Math.PI - 1.7; a += 0.05) {
                    double best = -99;
                    for (double d = 0; d < pit + 4; d += 0.5) best = Math.max(best, AgainRule.top(c, (int) Math.round(d * Math.cos(way + a)), (int) Math.round(d * Math.sin(way + a))));
                    least = Math.min(least, best);
                }
                assertTrue(least > c.sill() + 1.0, "salt " + salt + " high " + high + ": rim " + least + " sill " + c.sill());
            }
        }
    }

    @Test
    void itsFlanksLieAtTheAngleOfRest() {
        for (int salt = 0; salt < 1000; salt += 97) {
            AgainRule.Cone c = new AgainRule.Cone(0, 0, 0, 18, true, salt, WHOLE);
            double sum = 0;
            int n = 0;
            for (int i = 0; i < 64; i++) {
                double a = i * Math.PI / 32;
                double in = AgainRule.top(c, (int) Math.round(12 * Math.cos(a)), (int) Math.round(12 * Math.sin(a)));
                double out = AgainRule.top(c, (int) Math.round(26 * Math.cos(a)), (int) Math.round(26 * Math.sin(a)));
                double deg = Math.toDegrees(Math.atan((in - out) / 14));
                assertTrue(deg > 18 && deg < 42, "steep " + deg);
                sum += deg;
                n++;
            }
            assertTrue(sum / n > 27 && sum / n < 34, "mean " + sum / n);
        }
    }

    /** Twenty eruptions one on the other in the crater: each adds some height, always less, and the last stay under the limit. */
    @Test
    void theCratersConeStopsGrowing() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        int side = 2 * AgainRule.REACH + 1;
        int[] h = new int[side * side];
        double ring = IslandShape.crater(p, p.end());
        for (int i = 0; i < h.length; i++) {
            double d = Math.hypot(i / side - AgainRule.REACH, i % side - AgainRule.REACH);
            h[i] = d < ring ? 5 + (int) Math.max(0, 17 - (ring - d) * 0.65) : (int) (22 - (d - ring) * 0.53);
        }
        AgainRule.Ground g = (x, z) -> h[(x + AgainRule.REACH) * side + z + AgainRule.REACH];
        double was = 5, first = 0;
        for (int n = 0; n < 20; n++) {
            double under = g.at(0, 0);
            AgainRule.Cone c = new AgainRule.Cone(0, 0, under, under, true, p.noise() + 7919 * n & 0xFFFFF, p.notch());
            double crest = solved(c, g, AgainRule.cinders(AgainRule.event(5, n), 1), AgainRule.most(p, true, under));
            assertTrue(crest <= p.end() + AgainRule.OVER_RING + 1e-9);
            for (int i = 0; i < h.length; i++) {
                h[i] = Math.max(h[i], (int) Math.round(AgainRule.top(c.at(crest), i / side - AgainRule.REACH, i % side - AgainRule.REACH)));
            }
            if (n == 0) first = crest - was;
            else assertTrue(crest - was < first, "eruption " + n + " adds " + (crest - was) + ", the first " + first);
            was = Math.max(was, crest);
        }
        assertTrue(first > 5 && was > 18, "first " + first + " last " + was);
    }

    @Test
    void sideVentsKeepOffTheGapAndOffTheSea() {
        for (long seed : SEEDS) {
            IslandShape.Plan p = IslandShape.plan(seed, 0, 0, 24, 75);
            for (int n = 0; n < 10; n++) {
                for (int i = 0; i < AgainRule.TRIES; i++) {
                    double off = Math.IEEEremainder(AgainRule.bearing(p, n, i) - p.notch(), 2 * Math.PI);
                    assertTrue(Math.abs(off) >= Math.toRadians(37.9), "off " + Math.toDegrees(off));
                    double d = AgainRule.out(p, n, i, 80);
                    assertTrue(d > IslandShape.crater(p, p.end()) && d < 72, "out " + d);
                    assertEquals(-1, AgainRule.out(p, n, i, IslandShape.crater(p, p.end()) + 8));
                    assertEquals(-1, AgainRule.out(p, n, i, 130));
                }
            }
        }
    }

    @Test
    void nothingBreaksOutBesideOrUphillOfAHouse() {
        // The vent sixty blocks east of the middle, its lava going east.
        assertTrue(AgainRule.inTheWay(0, 0, 60, 0, 0, 34, 70, 20));
        assertTrue(AgainRule.inTheWay(0, 0, 60, 0, 0, 34, 110, 15));
        assertFalse(AgainRule.inTheWay(0, 0, 60, 0, 0, 34, -40, 0));
        assertFalse(AgainRule.inTheWay(0, 0, 60, 0, 0, 34, 20, 80));
    }

    @Test
    void aLaterCoastIsCutFromItsOwnDay() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        double th = p.notch();
        assertEquals(0, IslandWaves.back(p, th, 90, 6, 1, 3, 3, 1, 0.72));
        assertEquals(IslandWaves.back(p, th, 90, 6, 1, 2, 1, 0.72), IslandWaves.back(p, th, 90, 6, 1, 3, 5, 1, 0.72), 1e-9);
        assertEquals(IslandWaves.back(p, th, 90, 6, 0, 2, 1, 0.72), IslandWaves.back(p, th, 90, 6, 0, 0, 2, 1, 0.72), 1e-9);
    }

    @Test
    void whatIsKeptComesBackAsItWas() {
        SeaIsland i = new SeaIsland(3, IslandShape.plan(5, 100, -50, 24, 75));
        i.state.stage = IslandClock.Stage.OLD;
        i.days = 41.5;
        CompoundTag again = new CompoundTag();
        again.putInt("count", 4);
        again.putDouble("since", 12.25);
        again.putString("phase", "LAVA");
        again.putInt("at", 0);
        again.putDouble("clock", 777.5);
        again.putBoolean("solved", true);
        again.putInt("pulse", 2);
        again.putDouble("ends", 1500);
        again.putDouble("next", 2100);
        again.putDouble("woke", 1.5);
        again.putInt("had", 369);
        again.putInt("wanted", 720);
        again.putInt("added", 1);
        again.putDouble("extra", 2.5);
        again.putDouble("minutes", 8.25);
        CompoundTag heap = new CompoundTag(), place = new CompoundTag();
        heap.putInt("x", 101);
        heap.putInt("z", -52);
        heap.putDouble("ground", 5);
        heap.putDouble("crest", 14.5);
        heap.putBoolean("crater", true);
        heap.putInt("salt", 99);
        heap.putDouble("year", 0.4);
        place.putInt("vent", 0);
        place.putInt("x", 101);
        place.putInt("z", -52);
        place.putDouble("way", 1.25);
        net.minecraft.nbt.ListTag heaps = new net.minecraft.nbt.ListTag(), places = new net.minecraft.nbt.ListTag();
        heaps.add(heap);
        places.add(place);
        again.put("cones", heaps);
        again.put("places", places);
        i.again.load(again);
        assertTrue(i.again.active());
        CompoundTag once = i.save();
        SeaIsland back = SeaIsland.load(once);
        assertEquals(once, back.save());
        assertEquals(again, back.save().getCompound("again"));
        assertEquals(IslandAgain.Phase.LAVA, back.again.phase);
        assertTrue(back.again.fresh(101, -40, 0.5, 1));
        assertFalse(back.again.fresh(101, -40, 2, 1));
    }

    @Test
    void anIslandOfAnEarlierVersionJoinsIn() {
        CompoundTag old = new SeaIsland(3, IslandShape.plan(5, 100, -50, 24, 75)).save();
        old.remove("again");
        old.remove("allFresh");
        old.putString("stage", "OLD");
        old.putDouble("days", 300);
        old.putInt("pours", 6);
        SeaIsland s = SeaIsland.load(old);
        assertFalse(s.again.active());
        assertEquals(0, s.again.count);
        assertEquals(-999, s.again.inCrater(100, -50));
    }

    /** Each eruption is to leave the island a little larger, a few hundredths of what stands dry (the owner's wish). */
    @Test
    void eachAddsAFewHundredthsOfLand() {
        for (long seed = 1; seed < 40; seed++) {
            for (int n = 0; n < 10; n++) {
                AgainRule.Event e = AgainRule.event(seed, n);
                double share = AgainRule.gains(e, 19000) / 19000.0;
                assertTrue(share > 0.023 && share < 0.071, "share " + share);
                assertTrue(AgainRule.lava(e) > 0.15 && AgainRule.lava(e) <= 0.7);
            }
        }
        assertEquals(0, AgainRule.more(95, 100, 6));
        assertEquals(3, AgainRule.more(100, 150, 6), 1e-9);
        assertTrue(AgainRule.more(0, 100, 6) <= 4 && AgainRule.more(89, 100, 6) >= 1);
    }
}
