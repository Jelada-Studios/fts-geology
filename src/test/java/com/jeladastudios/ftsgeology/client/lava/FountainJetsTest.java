// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The jets of a lava fountain (round 407): spread over the vent, each on its own beat, a throw that lands where told. */
class FountainJetsTest {

    private static List<int[]> disk(int r) {
        List<int[]> out = new ArrayList<>();
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) if (x * x + z * z <= r * r) out.add(new int[]{x, z});
        return out;
    }

    private static double widest(List<FountainJets.Jet> jets) {
        double w = 0;
        for (FountainJets.Jet a : jets) for (FountainJets.Jet b : jets) w = Math.max(w, Math.hypot(a.x() - b.x(), a.z() - b.z()));
        return w;
    }

    @Test
    void jetsStandApartOverTheVentAndWiderOverAWiderOne() {
        for (int seed = 0; seed < 20; seed++) {
            List<FountainJets.Jet> small = FountainJets.over(disk(3), 3, seed), lake = FountainJets.over(disk(12), 12, seed);
            assertTrue(small.size() >= FountainJets.FEWEST && lake.size() > small.size() && lake.size() <= FountainJets.MOST);
            assertTrue(widest(small) > 1.5 && widest(lake) > 6, widest(small) + " " + widest(lake));
            for (FountainJets.Jet j : lake) assertTrue(Math.hypot(j.x(), j.z()) <= FountainJets.reach(12) + 1);
            // The middle one is the highest.
            for (FountainJets.Jet j : lake) assertTrue(j.share() <= lake.get(0).share());
        }
        // Nothing known of the vent: jets all the same.
        assertEquals(FountainJets.FEWEST, FountainJets.over(List.of(), 1.6, 1).size());
    }

    @Test
    void eachJetBreathesOnItsOwn() {
        List<FountainJets.Jet> jets = FountainJets.over(disk(8), 8, 5);
        double least = 2, most = 0, apart = 0;
        for (int t = 0; t < 400; t++) {
            double a = jets.get(0).pulse(t), b = jets.get(1).pulse(t);
            assertTrue(a >= FountainJets.LEAST_PULSE && a <= 1);
            least = Math.min(least, a);
            most = Math.max(most, a);
            apart = Math.max(apart, Math.abs(a - b));
        }
        assertTrue(most - least > 0.4 && apart > 0.25, least + " " + most + " " + apart);
    }

    @Test
    void aDropRisesAsHighAsAsked() {
        for (double h : new double[]{2, 8, 20, 30}) assertEquals(h, FountainJets.rise(FountainJets.speed(h)), 0.1);
        assertEquals(FountainJets.FASTEST, FountainJets.speed(500));
        assertEquals(0, FountainJets.speed(-1));
    }

    @Test
    void aTallFountainKeepsARaggedTop() {
        // Asked for more than a drop can rise, the jets still end at different heights and none is held at the fastest throw.
        double high = FountainJets.drawn(80);
        assertEquals(FountainJets.rise(FountainJets.FASTEST), high, 1e-9);
        assertEquals(20, FountainJets.drawn(20), 1e-9);
        assertTrue(FountainJets.speed(high * 0.9) < FountainJets.speed(high * 0.97));
        assertTrue(FountainJets.speed(high * 0.97) < FountainJets.FASTEST);
    }

    @Test
    void aThrowComesDownWhereItIsAimed() {
        double up = FountainJets.speed(14), over = 6, out = 17;
        int ticks = FountainJets.flight(up, over);
        double vx = FountainJets.sideways(out, ticks), vy = up, x = 0, y = 0;
        for (int t = 0; t < ticks; t++) {
            vy -= LavaDroplets.G;
            x += vx;
            y += vy;
            vx *= LavaDroplets.FRICTION;
            vy *= LavaDroplets.FRICTION;
        }
        assertEquals(out, x, 0.01);
        assertEquals(over, y, 1.0);
        // A rim it cannot reach: back down where it started.
        assertTrue(FountainJets.flight(FountainJets.speed(3), 10) < 40);
    }

    @Test
    void fewerDropsFarOffButNeverNone() {
        assertEquals(1.0, FountainJets.detail(40));
        double was = 1;
        for (int d = 64; d < 1000; d += 20) {
            double now = FountainJets.detail(d);
            assertTrue(now <= was + 1e-9 && now >= 0.25);
            was = now;
        }
        assertTrue(FountainJets.detail(150) > 0.6);
    }
}
