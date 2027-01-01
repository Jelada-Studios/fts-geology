// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;

/** When the start map is given up, and what it says it was given up for. */
class ReliefPreviewTest {

    /** Memory that ran out under one of the map's helpers comes wrapped, and is still told apart from any other fault. */
    @Test
    void memoryIsKnownThroughItsWrapping() {
        assertTrue(ReliefPreview.memory(new OutOfMemoryError("Java heap space")));
        assertTrue(ReliefPreview.memory(new CompletionException(new ExecutionException(new OutOfMemoryError()))));
        assertFalse(ReliefPreview.memory(new IllegalStateException(new RuntimeException("something else"))));
        assertFalse(ReliefPreview.memory(null));
    }

    /** A few parts that fail leave the map standing; a map of which nothing comes out is given up. */
    @Test
    void aFewFailuresAreForgiven() {
        assertFalse(ReliefPreview.hopeless(1, 0));
        assertFalse(ReliefPreview.hopeless(40, 500));
        assertTrue(ReliefPreview.hopeless(20, 0));
        assertTrue(ReliefPreview.hopeless(300, 200));
    }
}
