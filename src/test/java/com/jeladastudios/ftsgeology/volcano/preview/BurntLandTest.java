// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is kept of burnt land turning green ({@link BurntLand}). */
class BurntLandTest {

    @Test
    void aColumnsTwoBits() {
        long[] a = new long[BurntLand.WORDS];
        BurntLand.set(a, 200);
        BurntLand.set(a, 256 + 255);
        assertTrue(BurntLand.bit(a, 200) && BurntLand.bit(a, 511));
        assertFalse(BurntLand.bit(a, 201) || BurntLand.bit(a, 456) || BurntLand.bit(a, 255));
    }

    @Test
    void keptWithTheWorldAndAbsentInAnOldOne() {
        CalderaAftermath.Kept k = new CalderaAftermath.Kept(new BlockPos(1, 2, 3), 5, 100, 0, 0, 1, 0);
        k.greenFrom = 777;
        long[] a = new long[BurntLand.WORDS], b = new long[BurntLand.WORDS];
        BurntLand.set(a, 3);
        BurntLand.set(b, 400);
        k.green.put(CalderaAftermath.key(4, -5), a);
        k.green.put(CalderaAftermath.key(-6, 7), b);
        k.wash.put(CalderaAftermath.key(4, -5), new long[]{12000, 18000L << 8 | 77});
        CompoundTag e = new CompoundTag();
        CalderaAftermath.saveGreen(e, k);
        CalderaAftermath.Kept back = new CalderaAftermath.Kept(new BlockPos(1, 2, 3), 5, 100, 0, 0, 1, 0);
        CalderaAftermath.loadGreen(e, back);
        assertEquals(777, back.greenFrom);
        assertArrayEquals(new long[]{12000, 18000L << 8 | 77}, back.wash.get(CalderaAftermath.key(4, -5)));
        assertArrayEquals(a, back.green.get(CalderaAftermath.key(4, -5)));
        assertArrayEquals(b, back.green.get(CalderaAftermath.key(-6, 7)));
        // From a jar that washed the burnt columns alone: begun again, the rest kept.
        e.remove("WashFall");
        CalderaAftermath.Kept before = new CalderaAftermath.Kept(new BlockPos(1, 2, 3), 5, 100, 0, 0, 1, 0);
        CalderaAftermath.loadGreen(e, before);
        assertTrue(before.wash.isEmpty() && before.green.size() == 2 && before.greenFrom == 777);
        CalderaAftermath.Kept old = new CalderaAftermath.Kept(new BlockPos(1, 2, 3), 5, 100, 0, 0, 1, 0);
        CalderaAftermath.loadGreen(new CompoundTag(), old);
        assertEquals(0, old.greenFrom);
        assertTrue(old.green.isEmpty() && old.wash.isEmpty());
    }
}
