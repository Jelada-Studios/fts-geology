// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The resistant building class: where it sits among EMS-98's classes and the intensity it is shaken down at. */
class StructuralClassTest {

    @Test
    void resistantIsADegreePastConcrete() {
        assertEquals(3.0, Structural.shift(Structural.Fabric.RESISTANT));
        double c = Structural.atMercalli(9.4 + Structural.shift(Structural.Fabric.C));
        double r = Structural.atMercalli(9.4 + Structural.shift(Structural.Fabric.RESISTANT));
        double e = Structural.atMercalli(9.4 + Structural.shift(Structural.Fabric.E));
        assertEquals(13.4 / 1.35, r, 1e-9);
        assertEquals(9.926, r, 1e-3);
        assertEquals(9.185, c, 1e-3);
        assertEquals(10.667, e, 1e-3);
        assertTrue(c < r && r < e);
    }

    @Test
    void resistantSitsBetweenConcreteAndTimber() {
        List<Structural.Fabric> all = Arrays.asList(Structural.Fabric.values());
        int r = all.indexOf(Structural.Fabric.RESISTANT);
        assertEquals(all.indexOf(Structural.Fabric.C) + 1, r);
        assertEquals(all.indexOf(Structural.Fabric.D) - 1, r);
    }
}
