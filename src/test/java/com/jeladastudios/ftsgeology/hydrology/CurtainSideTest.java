// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which side of a river column its step's falling water hangs from: water the upkeep must not take for stray. */
class CurtainSideTest {

    private static RiverRepair.Plan plan() {
        int[] water = new int[18 * 18];
        Arrays.fill(water, Integer.MIN_VALUE);
        return new RiverRepair.Plan(water, new byte[18 * 18], new boolean[18 * 18], new boolean[18 * 18], new int[18 * 18],
                new boolean[18 * 18], new byte[18 * 18], new int[0][], new byte[18 * 18], new int[0][]);
    }

    private static void at(RiverRepair.Plan p, int lx, int lz, int w) {
        p.water()[RiverRepair.Plan.index(lx, lz)] = w;
    }

    @Test
    void theHigherRiverBesideIsTheOneItFallsFrom() {
        RiverRepair.Plan p = plan();
        at(p, 5, 5, 70);
        at(p, 6, 5, 70);
        assertEquals(-1, RiverRepair.curtainSide(p.water(), p.lake(), 5, 5, 70));
        at(p, 4, 5, 75);
        assertEquals(1, RiverRepair.curtainSide(p.water(), p.lake(), 5, 5, 70));
        at(p, 5, 4, 78);
        assertEquals(3, RiverRepair.curtainSide(p.water(), p.lake(), 5, 5, 70));
        // From the upper river nothing hangs down onto it.
        assertEquals(-1, RiverRepair.curtainSide(p.water(), p.lake(), 5, 4, 78));
    }

    @Test
    void aLakeAndTheChunkNextDoor() {
        RiverRepair.Plan p = plan();
        at(p, 0, 0, 70);
        at(p, -1, 0, 73);
        assertEquals(1, RiverRepair.curtainSide(p.water(), p.lake(), 0, 0, 70));
        p.lake()[RiverRepair.Plan.index(-1, 0)] = true;
        assertEquals(-1, RiverRepair.curtainSide(p.water(), p.lake(), 0, 0, 70));
    }

    @Test
    void theRiverLevelWithALakeGoesWithTheLake() {
        // The lake's own column, the river level with it, and the river a step above and a step below, going down for the season.
        RiverRepair.Plan p = new RiverRepair.Plan(plan().water(), new byte[18 * 18], new boolean[18 * 18], new boolean[18 * 18],
                new int[18 * 18], new boolean[18 * 18], new byte[18 * 18], new int[][]{{0, 0, 400, 400}},
                new byte[18 * 18], new int[0][]);
        at(p, 4, 5, 71);
        at(p, 5, 5, 70);
        at(p, 6, 5, 70);
        at(p, 7, 5, 69);
        p.lake()[RiverRepair.Plan.index(6, 5)] = true;
        for (int lx = 5; lx <= 6; lx++) p.drawn()[RiverRepair.Plan.index(lx, 5)] = 1;
        int[] full = RiverRepair.now(p, new LakeFall.Level[]{LakeFall.Level.FULL}, new boolean[]{true});
        assertEquals(70, full[RiverRepair.Plan.index(4, 5)]);
        assertEquals(70, full[RiverRepair.Plan.index(5, 5)]);
        assertEquals(70, full[RiverRepair.Plan.index(6, 5)]);
        assertEquals(68, full[RiverRepair.Plan.index(7, 5)]);
        // No fall is left between the river above and the stretch level with the lake.
        assertEquals(71, RiverRepair.fallTop(p.water(), p.lake(), 5, 5, 70));
        assertEquals(Integer.MIN_VALUE, RiverRepair.fallTop(full, p.lake(), 5, 5, 70));
        // In a drought the lake goes down and takes the stretch along; the rest of the river stays.
        int[] drought = RiverRepair.now(p, new LakeFall.Level[]{LakeFall.Level.LOW}, new boolean[]{false});
        assertEquals(71, drought[RiverRepair.Plan.index(4, 5)]);
        assertEquals(69, drought[RiverRepair.Plan.index(5, 5)]);
        assertEquals(69, drought[RiverRepair.Plan.index(6, 5)]);
        assertEquals(69, drought[RiverRepair.Plan.index(7, 5)]);
    }
}
