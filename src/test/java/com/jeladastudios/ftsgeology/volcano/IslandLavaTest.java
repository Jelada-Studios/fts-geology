// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.volcano.lava.EffusionCurve;
import com.jeladastudios.ftsgeology.volcano.lava.LavaGrid;
import com.jeladastudios.ftsgeology.volcano.lava.LavaSettings;
import com.jeladastudios.ftsgeology.volcano.lava.LavaType;
import com.jeladastudios.ftsgeology.volcano.lava.Rheology;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lava of an island stands low over its vent (round 409): one column that took it all was a pole. */
class IslandLavaTest {

    /** How far the highest column within ten blocks of the vent stands over its highest neighbour, metres, at the worst. */
    private static double pole(boolean wide) {
        LavaGrid g = new LavaGrid(LavaType.BASALT, Rheology.of(LavaType.BASALT), (x, z) -> 40 - 0.4 * Math.hypot(x, z),
                new LavaSettings(), 5L);
        g.addVent(0, 0);
        for (int i = 0; wide && i < IslandLava.WELLS; i++) {
            double way = 0.7 + i * 2.399963, d = IslandLava.WELL_R * Math.sqrt((i + 1.0) / IslandLava.WELLS);
            int x = (int) Math.round(d * Math.cos(way)), z = (int) Math.round(d * Math.sin(way));
            if (x != 0 || z != 0) g.addVent(x, z);
        }
        g.setEffusion(EffusionCurve.constant(1100, 20000));
        double worst = 0;
        for (int step = 0; step < 1600; step++) {
            g.step();
            if (step % 40 != 39) continue;
            for (int x = -10; x <= 10; x++) {
                for (int z = -10; z <= 10; z++) {
                    double round = 0;
                    for (int i = 0; i < 9; i++) if (i != 4) round = Math.max(round, top(g, x + i / 3 - 1, z + i % 3 - 1));
                    worst = Math.max(worst, top(g, x, z) - round);
                }
            }
        }
        return worst;
    }

    private static double top(LavaGrid g, int x, int z) {
        return 40 - 0.4 * Math.hypot(x, z) + g.thickness(x, z);
    }

    @Test
    void noPoleOverTheVent() {
        double one = pole(false), many = pole(true);
        System.out.printf("POLE one column %.1f m, a wide vent %.1f m%n", one, many);
        assertTrue(one > 20, "one column no longer makes a pole: " + one);
        assertTrue(many < 10, "a column stands " + many + " m over the lava round it");
    }
}
