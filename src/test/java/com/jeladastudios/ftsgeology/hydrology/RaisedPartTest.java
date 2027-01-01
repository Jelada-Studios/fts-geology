// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ColumnCache;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where a lake part's way down meets another part raised over the lake (WHOLE_WATERS). */
class RaisedPartTest {

    private static final long NONE = Long.MIN_VALUE;

    private static Long2IntOpenHashMap parts() {
        Long2IntOpenHashMap part = new Long2IntOpenHashMap();
        part.defaultReturnValue(-1);
        return part;
    }

    @Test
    void onlyAnotherRaisedPartEndsTheWay() {
        Long2IntOpenHashMap part = parts();
        Long2FloatOpenHashMap lift = new Long2FloatOpenHashMap();
        assertEquals(NONE, RiverPieces.raisedBeside(3, -4, 1, part, lift));
        // The main part, at the lake's own level.
        part.put(ColumnCache.key(4, -4), 0);
        assertEquals(NONE, RiverPieces.raisedBeside(3, -4, 1, part, lift));
        // The part the way comes from.
        part.put(ColumnCache.key(2, -4), 1);
        lift.put(ColumnCache.key(2, -4), 3f);
        assertEquals(NONE, RiverPieces.raisedBeside(3, -4, 1, part, lift));
        // A raised part's dry shore is no water.
        lift.put(ColumnCache.key(3, -3), 2f);
        assertEquals(NONE, RiverPieces.raisedBeside(3, -4, 1, part, lift));
        part.put(ColumnCache.key(3, -3), 2);
        assertEquals(ColumnCache.key(3, -3), RiverPieces.raisedBeside(3, -4, 1, part, lift));
        assertEquals(NONE, RiverPieces.raisedBeside(3, -6, 1, part, lift));
    }

    @Test
    void theNearestPointIsTakenFirst() {
        Long2IntOpenHashMap part = parts();
        Long2FloatOpenHashMap lift = new Long2FloatOpenHashMap();
        for (int[] at : new int[][] {{1, 1}, {0, 1}, {0, 0}}) {
            long k = ColumnCache.key(at[0], at[1]);
            part.put(k, 5);
            lift.put(k, 1f);
            assertEquals(k, RiverPieces.raisedBeside(0, 0, 2, part, lift));
        }
    }
}
