// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class KeptOrderTest {

    /** A nearly sorted run (last frame's order, each key moved a little) comes out sorted, its items with their keys. */
    @Test
    void nearlySortedComesOutSorted() {
        Random rng = new Random(3);
        int n = 5000;
        float[] keys = new float[n];
        Object[] items = new Object[n];
        for (int i = 0; i < n; i++) {
            keys[i] = i * 10f + rng.nextFloat() * 25f;
            items[i] = keys[i];
        }
        assertTrue(KeptOrder.insertionSort(keys, items, n, 8L * n + 64));
        for (int i = 1; i < n; i++) assertTrue(keys[i - 1] <= keys[i]);
        for (int i = 0; i < n; i++) assertEquals(keys[i], (Float) items[i]);
    }

    /** Equal keys keep their order, so puffs at one distance do not swap and flicker. */
    @Test
    void equalKeysKeepTheirOrder() {
        float[] keys = {3, 1, 1, 2, 1};
        Object[] items = {"a", "b", "c", "d", "e"};
        assertTrue(KeptOrder.insertionSort(keys, items, 5, 100));
        assertArrayEquals(new Object[]{"b", "c", "e", "d", "a"}, items);
    }

    /** A run turned the wrong way round gives up, the pairs still all there; the ordinary sort then puts it right. */
    @Test
    void reversedGivesUpThenSorts() {
        int n = 2000;
        float[] keys = new float[n];
        Object[] items = new Object[n];
        for (int i = 0; i < n; i++) {
            keys[i] = n - i;
            items[i] = keys[i];
        }
        assertFalse(KeptOrder.insertionSort(keys, items, n, 8L * n + 64));
        for (int i = 0; i < n; i++) assertEquals(keys[i], (Float) items[i]);
        KeptOrder.sort(keys, items, n, new long[n], new float[n], new Object[n]);
        for (int i = 0; i < n; i++) {
            assertEquals(i + 1f, keys[i]);
            assertEquals(keys[i], (Float) items[i]);
        }
    }

    /** Two sorted runs merge into one; at equal keys the first run's come first. */
    @Test
    void mergesTwoRuns() {
        float[] a = {1, 4, 4, 9};
        float[] b = {0, 4, 10};
        Object[] ai = {"a1", "a4", "a4b", "a9"};
        Object[] bi = {"b0", "b4", "b10"};
        float[] out = new float[7];
        Object[] oi = new Object[7];
        assertEquals(7, KeptOrder.merge(a, ai, 4, b, bi, 3, out, oi));
        assertArrayEquals(new float[]{0, 1, 4, 4, 4, 9, 10}, out);
        assertArrayEquals(new Object[]{"b0", "a1", "a4", "a4b", "b4", "a9", "b10"}, oi);
    }

    /** The ordinary sort agrees with a plain sort of the keys, items following. */
    @Test
    void ordinarySortMatchesArraysSort() {
        Random rng = new Random(11);
        int n = 777;
        float[] keys = new float[n];
        Object[] items = new Object[n];
        for (int i = 0; i < n; i++) {
            keys[i] = rng.nextFloat() * 1.0e6f;
            items[i] = keys[i];
        }
        float[] want = keys.clone();
        Arrays.sort(want);
        KeptOrder.sort(keys, items, n, new long[n], new float[n], new Object[n]);
        assertArrayEquals(want, keys);
        for (int i = 0; i < n; i++) assertEquals(keys[i], (Float) items[i]);
    }
}
