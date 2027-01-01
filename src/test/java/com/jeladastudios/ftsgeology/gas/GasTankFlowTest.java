// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.gas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Gas going across from one machine's outlet into the next one's inlet. */
class GasTankFlowTest {

    @Test
    void gasFlowsOneWayUntilThePressuresMeet() {
        GasTank out = new GasTank(1.0, 5.0), in = new GasTank(0.5, 5.0);
        out.gas.add(Gas.METHANE, out.molesAt(3.0));
        double all = out.total();
        for (int i = 0; i < 200; i++) GasTank.flowInto(out, in, 0.35);
        assertEquals(out.pressure(), in.pressure(), 1e-3);
        assertEquals(all, out.total() + in.total(), 1e-6);
        // The other way it stays put.
        double there = in.total();
        out.gas.take(out.total() * 0.9);
        GasTank.flowInto(out, in, 0.35);
        assertEquals(there, in.total(), 1e-9);
    }

    @Test
    void aFullTankTakesNoMore() {
        GasTank out = new GasTank(1.0, 5.0), in = new GasTank(1.0, 1.5);
        out.gas.add(Gas.HYDROGEN, out.molesAt(5.0));
        for (int i = 0; i < 200; i++) GasTank.flowInto(out, in, 0.35);
        assertEquals(1.5, in.pressure(), 1e-6);
    }
}
