// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jeladastudios.ftsgeology.weather.StoneShelter;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The heated room in Tough As Nails: its steps, its grace, and the line of sight on a made-up grid. */
class RadiatorWarmthTest {

    private static final int ICY = StoneShelter.ICY, COLD = StoneShelter.COLD, NEUTRAL = StoneShelter.NEUTRAL,
            WARM = StoneShelter.WARM, HOT = StoneShelter.HOT;

    /** Closing cells relative to the feet; everything else is open. Counts its reads. */
    private static final class Grid implements RadiatorWarmth.Cells {
        final Set<Long> closed = new HashSet<>();
        int reads;

        static long key(int x, int y, int z) {
            return ((long) (x + 1000) << 40) | ((long) (y + 1000) << 20) | (z + 1000);
        }

        Grid wall(int x, int y, int z) {
            closed.add(key(x, y, z));
            return this;
        }

        @Override
        public boolean closes(int dx, int dy, int dz) {
            reads++;
            return closed.contains(key(dx, dy, dz));
        }
    }

    @Test
    void warmsBelowWarmAndNeverPastIt() {
        assertEquals(COLD, RadiatorWarmth.warm(ICY, 1));
        assertEquals(NEUTRAL, RadiatorWarmth.warm(ICY, 2));
        assertEquals(NEUTRAL, RadiatorWarmth.warm(COLD, 1));
        assertEquals(WARM, RadiatorWarmth.warm(COLD, 2));
        assertEquals(WARM, RadiatorWarmth.warm(NEUTRAL, 1));
        assertEquals(WARM, RadiatorWarmth.warm(NEUTRAL, 2));
        assertEquals(WARM, RadiatorWarmth.warm(WARM, 2));
        assertEquals(HOT, RadiatorWarmth.warm(HOT, 1));
        // No heat, or heat out of range, clamps.
        assertEquals(ICY, RadiatorWarmth.warm(ICY, 0));
        assertEquals(ICY, RadiatorWarmth.warm(ICY, -3));
        assertEquals(NEUTRAL, RadiatorWarmth.warm(ICY, 9));
    }

    /** The stacking table: the stone house first (towards neutral), then the heated room. */
    @Test
    void stacksWithTheStoneHouseUpToThreeSteps() {
        // Icy night, tuff house, ample heat: icy to cold to warm, three steps.
        assertEquals(WARM, RadiatorWarmth.warm(StoneShelter.towardNeutral(ICY), 2));
        // Icy, tuff house, hot only: to neutral.
        assertEquals(NEUTRAL, RadiatorWarmth.warm(StoneShelter.towardNeutral(ICY), 1));
        // Icy, no house, ample: two steps.
        assertEquals(NEUTRAL, RadiatorWarmth.warm(ICY, 2));
        // Cold, tuff house: neutral, and the radiators make the room warm (round 278: they had added nothing).
        assertEquals(WARM, RadiatorWarmth.warm(StoneShelter.towardNeutral(COLD), 1));
        // Warm and hot places: the house cools, the radiators never warm past warm.
        assertEquals(WARM, RadiatorWarmth.warm(StoneShelter.towardNeutral(WARM), 2));
        assertEquals(WARM, RadiatorWarmth.warm(StoneShelter.towardNeutral(HOT), 2));
        for (int level = ICY; level <= HOT; level++) {
            for (int heat = 0; heat <= 2; heat++) {
                int out = RadiatorWarmth.warm(level, heat);
                assertTrue(out >= level, "never colder");
                assertTrue(out <= Math.max(level, WARM), "never hot unless it was");
                assertTrue(out - level <= RadiatorWarmth.MOST);
            }
        }
    }

    @Test
    void keepsTheHeatOneLookOfGrace() {
        int s = 0;
        s = RadiatorWarmth.next(s, 2);
        assertEquals(2, RadiatorWarmth.heat(s));
        s = RadiatorWarmth.next(s, 0);           // through the doorway: kept one look
        assertEquals(2, RadiatorWarmth.heat(s));
        s = RadiatorWarmth.next(s, 0);           // still out: gone
        assertEquals(0, RadiatorWarmth.heat(s));
        s = RadiatorWarmth.next(s, 0);
        assertEquals(0, s);
        s = RadiatorWarmth.next(s, 1);
        assertEquals(1, RadiatorWarmth.heat(s));
        s = RadiatorWarmth.next(s, 0);
        s = RadiatorWarmth.next(s, 2);           // back in, the grace is given again
        assertEquals(2, RadiatorWarmth.heat(s));
        s = RadiatorWarmth.next(s, 0);
        assertEquals(2, RadiatorWarmth.heat(s));
        assertEquals(2, RadiatorWarmth.heat(RadiatorWarmth.next(0, 7)), "found heat clamps");
    }

    @Test
    void roundsAlongTheLine() {
        assertEquals(0, RadiatorWarmth.along(1, 1, 3));
        assertEquals(1, RadiatorWarmth.along(1, 2, 3));
        assertEquals(1, RadiatorWarmth.along(2, 1, 4));
        assertEquals(-1, RadiatorWarmth.along(-2, 1, 3));
        assertEquals(-4, RadiatorWarmth.along(-4, 4, 4));
    }

    @Test
    void seesARadiatorAcrossAnOpenRoom() {
        Grid g = new Grid();
        assertTrue(RadiatorWarmth.sees(g, 4, 0, 2));
        assertTrue(g.reads <= 4, "one line of at most four cells: " + g.reads);
    }

    @Test
    void doesNotSeeThroughAWall() {
        // A radiator in the next room, four blocks east, behind a wall at x 2 from the floor to the ceiling.
        Grid g = new Grid();
        for (int y = -1; y <= 4; y++) for (int z = -3; z <= 3; z++) g.wall(2, y, z);
        assertFalse(RadiatorWarmth.sees(g, 4, 0, 0));
        assertFalse(RadiatorWarmth.sees(g, 4, 1, 1));
        // The radiator set in that wall itself is seen.
        g.closed.remove(Grid.key(2, 0, 0));
        assertTrue(RadiatorWarmth.sees(g, 2, 0, 0));
    }

    @Test
    void seesARadiatorInTheFloorByTheCellOnTop() {
        // A floor at y -1 with the radiator set in it three blocks away: the line to it runs through the floor,
        // the line to the cell on top of it does not.
        Grid g = new Grid();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) g.wall(x, -1, z);
        g.closed.remove(Grid.key(3, -1, 0));
        g.wall(3, -1, 0);   // the radiator is a whole block too
        assertFalse(RadiatorWarmth.clear(g, 0, 0, 0, 3, -1, 0, false));
        assertTrue(RadiatorWarmth.sees(g, 3, -1, 0));
        // Covered by a block on top, and walled from the feet and head: not seen.
        g.wall(3, 0, 0).wall(2, 0, 0).wall(2, 1, 0).wall(1, 0, 0).wall(1, 1, 0);
        assertFalse(RadiatorWarmth.sees(g, 3, -1, 0));
    }

    @Test
    void seesOverATableFromTheHead() {
        // A row of slabs (they close) at the feet between the player and a radiator on the ceiling corner.
        Grid g = new Grid();
        for (int x = 1; x <= 3; x++) g.wall(x, 0, 0);
        assertFalse(RadiatorWarmth.clear(g, 0, 0, 0, 4, 0, 0, false));
        assertTrue(RadiatorWarmth.sees(g, 4, 0, 0) || RadiatorWarmth.sees(g, 4, 2, 0));
        assertTrue(RadiatorWarmth.sees(g, 4, 2, 0));
    }

    @Test
    void neighboursAndTheCellUnderfootAreAlwaysSeen() {
        Grid g = new Grid();
        g.wall(0, -1, 0).wall(1, 0, 0);
        assertTrue(RadiatorWarmth.sees(g, 0, -1, 0));
        assertTrue(RadiatorWarmth.sees(g, 1, 0, 0));
        assertEquals(0, g.reads, "a radiator next to the player needs no read");
    }

    @Test
    void clearWithAndWithoutTheEnd() {
        Grid g = new Grid().wall(2, 0, 0);
        assertTrue(RadiatorWarmth.clear(g, 0, 0, 0, 2, 0, 0, false));
        assertFalse(RadiatorWarmth.clear(g, 0, 0, 0, 2, 0, 0, true));
        assertTrue(RadiatorWarmth.clear(g, 0, 0, 0, 0, 0, 0, false));
        assertTrue(RadiatorWarmth.clear(g, 0, 0, 0, 0, 0, 0, true));
    }

    @Test
    void thermometerShowsWhatThePlayerModifiersGive() {
        assertEquals(0, RadiatorWarmth.pack(false, 0, false));
        // Nothing packed: the place as it is.
        for (int l = ICY; l <= HOT; l++) assertEquals(l, RadiatorWarmth.shown(l, 0));
        // A tuff house on a cold night is neutral, and ample heat then makes the room warm (it had stayed neutral).
        int houseAmple = RadiatorWarmth.pack(true, 2, false);
        assertEquals(WARM, RadiatorWarmth.shown(COLD, houseAmple));
        assertEquals(WARM, RadiatorWarmth.shown(ICY, houseAmple));
        // The house cools a hot place a step; the radiators never add to warm or hot.
        assertEquals(WARM, RadiatorWarmth.shown(HOT, houseAmple));
        // The ground alone: one step, warm at the most.
        int geo = RadiatorWarmth.pack(false, 0, true);
        assertEquals(WARM, RadiatorWarmth.shown(NEUTRAL, geo));
        assertEquals(NEUTRAL, RadiatorWarmth.shown(COLD, geo));
        assertEquals(WARM, RadiatorWarmth.shown(WARM, geo));
        assertEquals(HOT, RadiatorWarmth.shown(HOT, geo));
        // All three never pass warm.
        assertEquals(WARM, RadiatorWarmth.shown(NEUTRAL, RadiatorWarmth.pack(true, 2, true)));
        // Heat out of range packs clamped and fits a byte.
        assertEquals(RadiatorWarmth.pack(false, 2, false), RadiatorWarmth.pack(false, 9, false));
        assertTrue(RadiatorWarmth.pack(true, 2, true) < 256);
    }
}
