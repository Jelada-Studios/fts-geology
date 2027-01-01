// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The Plinian column's own look (round 241): the caldera's column unchanged, the Plinian one narrow, on its floor. */
class PlinianColumnTest {

    /** The column as it was before round 241. */
    private static double oldColumn(double x, double y, double z, double top, double linger, double driftX, double driftZ) {
        if (top <= 0 || linger <= 0) return -10;
        double yc = Math.max(0, Math.min(top, y));
        double k = yc / 4.0;
        double cx = driftX * k * k * 0.5, cz = driftZ * k * k * 0.5;
        double r = (0.30 + 0.15 * yc) * linger;
        double dy = (y - yc) * 1.15;
        return r - Math.sqrt((x - cx) * (x - cx) + dy * dy + (z - cz) * (z - cz));
    }

    @Test
    void theCalderasColumnIsUnchanged() {
        for (double[] p : new double[][]{{0, 0, 0}, {0.2, -0.3, 0.1}, {0.5, 1.2, -0.4}, {-1, 3.9, 2}, {0.1, 5, 0}}) {
            assertEquals(oldColumn(p[0], p[1], p[2], 4, 0.9, 0.5, -0.3),
                    CalderaSight.column(p[0], p[1], p[2], 4, 0.9, 0.5, -0.3), 1e-12);
            assertEquals(oldColumn(p[0], p[1], p[2], 4, 0.9, 0.5, -0.3),
                    CalderaSight.column(p[0], p[1], p[2], 4, 0.9, 0.5, -0.3, CalderaSight.Column.CALDERA), 1e-12);
        }
    }

    @Test
    void aPlinianJetIsNarrowAndStandsOnItsFloor() {
        EruptionProfile pl = EruptionProfile.PLINIAN;
        CalderaSight.Column c = new CalderaSight.Column(pl.columnBase(), pl.jetTop(), 0.12);
        // Just over the floor (0.05 up, radius there base * 1.06): inside within it, outside past it.
        assertTrue(CalderaSight.column(0.10, -0.07, 0, 4, 1, 0, 0, c) > 0);
        assertTrue(CalderaSight.column(0.11, -0.07, 0, 4, 1, 0, 0, c) < 0);
        // Under its floor: outside, however near the axis.
        assertTrue(CalderaSight.column(0, -0.2, 0, 4, 1, 0, 0, c) < 0);
        // At the jet's top three fifths wider than at its foot.
        assertEquals(pl.columnBase() * 1.6, CalderaSight.column(0, pl.jetTop() - 0.12, 0, 4, 1, 0, 0, c), 1e-9);
    }

    @Test
    void theVentGoesDownWithTheBlast() {
        CalderaPreviewPacket p = new CalderaPreviewPacket(new ResourceLocation("minecraft", "overworld"), BlockPos.ZERO,
                0, 1, 0, 0, true, 1, Float.NaN, 1, List.of(), EruptionProfile.Kind.PLINIAN, 48);
        assertEquals(0, p.ventDropAt(-5), 1e-9);
        assertEquals(0, p.ventDropAt(0), 1e-9);
        assertEquals(24, p.ventDropAt(1.5), 1e-9);
        assertEquals(48, p.ventDropAt(3), 1e-9);
        assertEquals(48, p.ventDropAt(300), 1e-9);
        CalderaPreviewPacket none = new CalderaPreviewPacket(new ResourceLocation("minecraft", "overworld"), BlockPos.ZERO,
                0, 1, 0, 0, true, 1, Float.NaN, 1, List.of());
        assertEquals(0, none.ventDropAt(100), 1e-9);
    }

    @Test
    void theBowlFloorIsTheCutsMiddle() {
        long seed = 991L;
        int depth = SummitBlast.depthOf(seed);
        assertTrue(depth >= SummitBlast.DEPTH && depth <= SummitBlast.DEPTH + SummitBlast.MORE);
        assertEquals(BlastCrater.cut(520, depth, seed, 300, 400, 0, 0), SummitBlast.bowlFloor(520, seed, 300, 400));
    }
}
