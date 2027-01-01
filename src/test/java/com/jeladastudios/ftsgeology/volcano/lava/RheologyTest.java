// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The two-part radiating surface of round 355 (see the {@link Rheology} class comment). */
class RheologyTest {

    /** Open lava radiates more than aa, aa more than a crusted skin, at every temperature the model uses. */
    @Test
    void regimesRadiateInOrder() {
        Rheology r = Rheology.of(LavaType.BASALT);
        for (double t = LavaType.BASALT.tStop; t <= LavaType.BASALT.tVent; t += 25.0) {
            assertTrue(r.radiation(t, Rheology.OPEN) > r.radiation(t, Rheology.AA), "open > aa at " + t);
            assertTrue(r.radiation(t, Rheology.AA) > r.radiation(t, Rheology.CRUSTED), "aa > crusted at " + t);
        }
    }

    /**
     * A metre-deep open channel at the vent moving a metre a second cools by some kelvin to a few tens of kelvin a
     * kilometre (measured Hawaiian channels; recalled), not the 40 or more the design's f = 0.5 gave.
     */
    @Test
    void openChannelCoolsKelvinsAKilometre() {
        LavaType b = LavaType.BASALT;
        Rheology r = Rheology.of(b);
        double perSecond = r.radiation(b.tVent, Rheology.OPEN) / (b.rho * r.cpEff(b.tVent) * 1.0);
        double perKm = perSecond * 1000.0;
        System.out.printf("COOL open channel 1 m at 1 m/s: %.1f K/km%n", perKm);
        assertTrue(perKm >= 5.0 && perKm <= 25.0, "K/km " + perKm);
    }
}
