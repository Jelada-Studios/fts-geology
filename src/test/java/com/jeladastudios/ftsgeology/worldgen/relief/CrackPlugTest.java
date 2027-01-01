// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The rubble slope of a crack choked under a channel (CRACK_PLUGS). */
class CrackPlugTest {

    @Test
    void slopeIsAScreeUnlessTheRoomIsShort() {
        assertEquals(ReliefGround.PLUG_SLOPE, ReliefGround.plugSlope(10.0, 20.0), 1e-9);
        assertEquals(2.0, ReliefGround.plugSlope(30.0, 15.0), 1e-9);
        // Next to no room: the slope is held to a crack's depth over four blocks, not thrown to a wall.
        assertEquals(7.5, ReliefGround.plugSlope(30.0, 1.0), 1e-9);
    }

    @Test
    void floorIsReachedWithinTheRoom() {
        for (double depth = 1.0; depth <= 30.0; depth += 1.0) {
            for (double room = 4.0; room <= 30.0; room += 0.5) {
                assertTrue(room * ReliefGround.plugSlope(depth, room) >= depth - 1e-9, depth + " in " + room);
                assertTrue(ReliefGround.plugSlope(depth, room) >= ReliefGround.PLUG_SLOPE);
            }
        }
    }
}
