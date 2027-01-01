// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The necks on the terrain map (round 406): the tower and its talus as the chunks lay them, over a flat plain. */
class VolcanicNecksMapTest {

    static final long SEED = 12345L;
    static final double GROUND = 80.3;

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static VolcanicNecks.Site site() {
        for (int i = 0; i < 40; i++) {
            NeckShape.Candidate c = NeckShape.candidate(SEED, i, 0);
            if (c != null) return new VolcanicNecks.Site(c, 80);
        }
        throw new AssertionError("no candidate in forty cells");
    }

    @Test
    void theTowerStandsAtTheChunksOwnHeight() {
        VolcanicNecks.Site s = site();
        for (int d = -4; d <= 4; d++) {
            var m = VolcanicNecks.mapColumn(s, SEED, s.x() + d, s.z(), GROUND);
            assertNotNull(m);
            assertTrue(m.neck());
            int top = 80 + (int) Math.round(NeckShape.neckHeight(s.shape(), s.x() + d, s.z()));
            assertEquals(top, (int) Math.floor(GROUND + m.rise()));
            assertTrue(m.face().is(Blocks.BASALT) || m.face().is(Blocks.POLISHED_BASALT) || m.face().is(Blocks.SMOOTH_BASALT));
        }
    }

    @Test
    void theTalusRunsOutToThePlainsOwnGround() {
        VolcanicNecks.Site s = site();
        boolean loose = false, grown = false;
        int far = s.shape().footReach();
        for (int d = 0; d <= far + 20; d++) {
            var m = VolcanicNecks.mapColumn(s, SEED, s.x() + d, s.z(), GROUND);
            if (d > far) assertNull(m, "past the foot at " + d);
            if (m == null || m.neck()) continue;
            assertTrue(m.rise() >= 0.5);
            if (m.face() == null) grown = true;
            else loose = true;
        }
        assertTrue(loose && grown);
    }

    @Test
    void nothingInTheSea() {
        VolcanicNecks.Site s = site();
        assertNull(VolcanicNecks.mapColumn(s, SEED, s.x(), s.z(), ReliefGround.SEA - 5.0));
    }
}
