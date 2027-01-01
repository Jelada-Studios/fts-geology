// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceQueueTest {
    private static long key(int x, int z) { return (x & 0xffffffffL) | ((long) z << 32); }

    @Test void rowsUseSignedCoordinatesAndDoNotRepeatDeferredEntries() {
        SurfaceQueue queue = new SurfaceQueue();
        long[] expected = {key(-2, -1), key(0, -1), key(-1, 0), key(2, 0), key(0, 1)};
        for (int i = expected.length - 1; i >= 0; i--) queue.add(expected[i]);
        assertArrayEquals(expected, queue.snapshot());
        Long cursor = null;
        for (long value : expected) { cursor = queue.after(cursor); assertEquals(value, cursor.longValue()); }
        assertNull(queue.after(cursor));
        assertEquals(expected[0], queue.after(null).longValue());
    }

    @Test void boundDuplicatesRemovalAndReloadKeepPendingWork() {
        SurfaceQueue queue = new SurfaceQueue(2);
        assertTrue(queue.add(1)); assertFalse(queue.add(1)); assertTrue(queue.add(2));
        assertFalse(queue.add(3)); assertEquals(2, queue.size());
        assertTrue(queue.remove(1)); assertTrue(queue.add(3));
        SurfaceQueue restored = new SurfaceQueue(2);
        for (long value : queue.snapshot()) restored.add(value);
        assertArrayEquals(queue.snapshot(), restored.snapshot());
        assertFalse(new SurfaceQueue(0).add(1));
    }
}
