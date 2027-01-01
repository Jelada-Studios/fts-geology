// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class RequestPaletteTest {
    @Test void repeatedColumnsKeepTheSameValuesAndResolveOnlyOnce() {
        AtomicInteger calls = new AtomicInteger();
        RequestPalette<String> palette = new RequestPalette<>(id -> { calls.incrementAndGet(); return "wrapper:" + id; });
        for (String id : new String[]{"air", "stone", "air", "water", "stone"}) assertEquals("wrapper:" + id, palette.get(id));
        assertEquals(3, calls.get());
        RequestPalette<String> otherWorld = new RequestPalette<>(id -> "other:" + id);
        assertEquals("other:air", otherWorld.get("air"));
    }
    @Test void areaCountsRequestedResolutionWithoutIntegerOverflow() {
        assertEquals(4096, DhGenerationStats.coveredArea(4096, 0));
        assertEquals(68719476736L, DhGenerationStats.coveredArea(4096, 12));
    }
}
