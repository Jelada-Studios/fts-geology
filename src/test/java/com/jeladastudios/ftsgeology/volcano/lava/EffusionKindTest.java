// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The three kinds of lava an eruption pours (round 375): fast fluid basalt, basalt, slow basaltic andesite. */
class EffusionKindTest {

    @Test
    void fluidBasaltRunsThinnerAndAndesiteThickerAtTheVent() {
        double fast = Rheology.of(LavaType.FLUID_BASALT).viscosity(LavaType.FLUID_BASALT.tVent);
        double mid = Rheology.of(LavaType.BASALT).viscosity(LavaType.BASALT.tVent);
        double slow = Rheology.of(LavaType.BASALTIC_ANDESITE).viscosity(LavaType.BASALTIC_ANDESITE.tVent);
        System.out.printf("KIND vent viscosity fast %.0f, normal %.0f, slow %.0f Pa s%n", fast, mid, slow);
        assertTrue(fast < mid && mid < slow);
        double yFast = Rheology.of(LavaType.FLUID_BASALT).yieldStrength(LavaType.FLUID_BASALT.tVent);
        double yMid = Rheology.of(LavaType.BASALT).yieldStrength(LavaType.BASALT.tVent);
        double ySlow = Rheology.of(LavaType.BASALTIC_ANDESITE).yieldStrength(LavaType.BASALTIC_ANDESITE.tVent);
        System.out.printf("KIND vent yield fast %.0f, normal %.0f, slow %.0f Pa%n", yFast, yMid, ySlow);
        assertTrue(yFast < yMid && yMid < ySlow);
    }

    @Test
    void theSlowKindStopsHotterThanTheFastOne() {
        assertTrue(LavaType.BASALTIC_ANDESITE.tStop > LavaType.FLUID_BASALT.tStop);
        assertTrue(LavaType.FLUID_BASALT.tVent > LavaType.BASALTIC_ANDESITE.tVent);
    }
}
