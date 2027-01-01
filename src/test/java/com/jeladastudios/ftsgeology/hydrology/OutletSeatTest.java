// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ColumnCache;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The lip a lake's water has to stand over to run out by its river's valley (round 252, OUTLET_SEATS). */
class OutletSeatTest {
    private static final double WATER = 100.0;

    private static void ground(Long2FloatOpenHashMap depth, int gi, int gk, double g) {
        depth.put(ColumnCache.key(gi, gk), (float) (WATER - g));
    }

    @Test
    void theLipIsTheHighestGroundOnTheWayOut() {
        // A hollow, a lip of 95 and the valley falling away past it to the leak at 8.
        Long2FloatOpenHashMap depth = new Long2FloatOpenHashMap();
        double[] g = {92, 88, 90, 95, 93, 91, 89, 86};
        for (int i = 0; i < g.length; i++) ground(depth, i, 0, g[i]);
        LongOpenHashSet outs = new LongOpenHashSet();
        outs.add(ColumnCache.key(8, 0));
        Long2FloatOpenHashMap lip = RiverPieces.sills(depth, WATER, outs);
        // From the hollow, over the lip.
        assertEquals(95f, lip.get(ColumnCache.key(1, 0)), 1e-4);
        assertEquals(95f, lip.get(ColumnCache.key(0, 0)), 1e-4);
        assertEquals(95f, lip.get(ColumnCache.key(3, 0)), 1e-4);
        // Past the lip the way is all downhill: a point's own ground.
        assertEquals(93f, lip.get(ColumnCache.key(4, 0)), 1e-4);
        assertEquals(86f, lip.get(ColumnCache.key(7, 0)), 1e-4);
    }

    @Test
    void theLowerOfTwoWaysCounts() {
        // Two rows from the hollow at 0 to the leak beside 4: one over 97, one over 94. A wall of dry ground between.
        Long2FloatOpenHashMap depth = new Long2FloatOpenHashMap();
        ground(depth, 0, 1, 90);
        double[] north = {91, 97, 92, 90}, south = {91, 94, 92, 90};
        for (int i = 0; i < 4; i++) {
            ground(depth, i + 1, 0, north[i]);
            ground(depth, i + 1, 2, south[i]);
        }
        LongOpenHashSet outs = new LongOpenHashSet();
        outs.add(ColumnCache.key(5, 0));
        outs.add(ColumnCache.key(5, 2));
        Long2FloatOpenHashMap lip = RiverPieces.sills(depth, WATER, outs);
        assertEquals(94f, lip.get(ColumnCache.key(0, 1)), 1e-4);
        // On the northern row, short of its own high point, the way back round by the south is the lower.
        assertEquals(94f, lip.get(ColumnCache.key(1, 0)), 1e-4);
    }

    @Test
    void theLakeStandsAtTheLipThatKeepsTheMostOfIt() {
        // A wide hollow behind a lip of 95, and down the valley past it a pit two points wide behind a lip of 90.
        Long2FloatOpenHashMap depth = new Long2FloatOpenHashMap();
        double[] g = {91, 89, 88, 89, 90, 92, 95, 93, 87, 86, 90, 89};
        for (int i = 0; i < g.length; i++) ground(depth, i, 0, g[i]);
        LongOpenHashSet outs = new LongOpenHashSet();
        outs.add(ColumnCache.key(g.length, 0));
        Long2FloatOpenHashMap lip = RiverPieces.sills(depth, WATER, outs);
        assertEquals(95f, lip.get(ColumnCache.key(2, 0)), 1e-4);
        assertEquals(90f, lip.get(ColumnCache.key(9, 0)), 1e-4);
        int[] keeps = new int[1];
        // Under 95 the six points of the hollow stay wet; under 90 only the pit's two and the hollow's three lowest.
        assertEquals(95f, RiverPieces.bestLip(depth, WATER, lip, new float[]{90f, 95f}, keeps), 1e-4);
        assertEquals(6, keeps[0]);
        // With the pit's lip alone to choose from, the lake is what stands under it.
        assertEquals(90f, RiverPieces.bestLip(depth, WATER, lip, new float[]{90f}, keeps), 1e-4);
        assertEquals(5, keeps[0]);
    }

    @Test
    void aPartStandingApartHasNoLip() {
        Long2FloatOpenHashMap depth = new Long2FloatOpenHashMap();
        ground(depth, 0, 0, 90);
        ground(depth, 1, 0, 91);
        ground(depth, 10, 10, 80);
        LongOpenHashSet outs = new LongOpenHashSet();
        outs.add(ColumnCache.key(2, 0));
        Long2FloatOpenHashMap lip = RiverPieces.sills(depth, WATER, outs);
        assertEquals(91f, lip.get(ColumnCache.key(0, 0)), 1e-4);
        assertEquals(Float.POSITIVE_INFINITY, lip.get(ColumnCache.key(10, 10)));
    }
}
