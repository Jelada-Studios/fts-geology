// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.fluid;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 391: the flow model's lava as a fluid stands at its eighths and flows the way its surface falls. */
class MoltenLavaFluidTest {

    @Test
    void aLevelStandsAtItsEighths() {
        assertEquals(0.125F, MoltenLavaFluid.height(1), 1e-6F);
        assertEquals(0.5F, MoltenLavaFluid.height(4), 1e-6F);
        assertEquals(1.0F, MoltenLavaFluid.height(8), 1e-6F);
        assertEquals(1.0F, MoltenLavaFluid.height(12), 1e-6F);
        assertEquals(0.125F, MoltenLavaFluid.height(0), 1e-6F);
    }

    @Test
    void aLevelSurfaceHasNoFlowAndASlopeOne() {
        assertSame(Vec3.ZERO, MoltenLavaFluid.flowOf(0.0, 0.0));
        assertSame(Vec3.ZERO, MoltenLavaFluid.flowOf(1.0E-4, -1.0E-4));
        Vec3 v = MoltenLavaFluid.flowOf(0.5, 0.0);
        assertEquals(1.0, v.x, 1e-9);
        assertEquals(0.0, v.z, 1e-9);
        Vec3 w = MoltenLavaFluid.flowOf(-0.25, 0.25);
        assertEquals(1.0, w.length(), 1e-9);
        assertTrue(w.x < 0 && w.z > 0);
    }
}
