package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReliefYellowstoneTest {

    @Test
    void ringIsOneAtTheWall() {
        for (int k = 0; k < 64; k++) {
            double a = Math.PI * 2 * k / 64;
            double u = Math.cos(a) * ReliefYellowstone.HALF_LONG, v = Math.sin(a) * ReliefYellowstone.HALF_ACROSS;
            double e = ReliefYellowstone.ring(u, v);
            assertTrue(e > 0.93 && e < 1.07, "ring " + e + " at " + k);
            assertTrue(ReliefYellowstone.ring(u * 0.5, v * 0.5) < 0.55);
        }
    }

    @Test
    void wallIsHighNorthEastAndLowSouthWest() {
        double ne = ReliefYellowstone.wall(Math.toRadians(-55)), sw = ReliefYellowstone.wall(Math.toRadians(125));
        assertTrue(ne > 400 && sw < 160, ne + " " + sw);
        for (int k = 0; k < 360; k++) assertTrue(ReliefYellowstone.wall(Math.toRadians(k)) > 60);
    }

    @Test
    void theRiverReachesTheWallsFootPastTheLake() {
        double along = ReliefYellowstone.wallAlong();
        assertTrue(along > 600 && along < 1_400, "wall at " + along);
        assertTrue(ReliefYellowstone.lake(290, 500) < 0.1);
        assertTrue(ReliefYellowstone.outline(290, 170) > -3 && ReliefYellowstone.outline(290, 170) < 3, "outlet on the shore");
        assertTrue(ReliefYellowstone.lake(0, 0) > 1.5);
    }
}
