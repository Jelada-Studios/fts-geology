// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import java.util.Arrays;

/**
 * Sorting things by a key that changes little from one frame to the next (PuffLayer's puffs by their distance from the
 * eye), each with its key in a second array beside it, nearest first.
 *
 * <p>Sorted afresh every frame, eight thousand puffs cost the render thread a good share of a millisecond. Kept in last
 * frame's order they are nearly sorted already, and a sort by insertion puts them right in about one pass. One that
 * has to move things too far (the eye moved a long way: a teleport, a fast flight) gives up part way and the
 * ordinary sort is made instead. New ones are sorted among themselves, a few at a time, and merged in.</p>
 */
final class KeptOrder {

    private KeptOrder() {}

    /**
     * Sorts {@code keys[0..n)} up, the items moving with them, by insertion: equal keys keep their order. Gives up once
     * it has moved things more than {@code budget} places in all, and says so (false): the two arrays then hold the
     * same pairs as before, only partly sorted.
     */
    static boolean insertionSort(float[] keys, Object[] items, int n, long budget) {
        long moved = 0;
        for (int i = 1; i < n; i++) {
            float key = keys[i];
            if (keys[i - 1] <= key) continue;
            Object item = items[i];
            int j = i - 1;
            while (j >= 0 && keys[j] > key) {
                keys[j + 1] = keys[j];
                items[j + 1] = items[j];
                j--;
            }
            keys[j + 1] = key;
            items[j + 1] = item;
            moved += i - 1 - j;
            if (moved > budget) return false;
        }
        return true;
    }

    /**
     * Sorts {@code keys[0..n)} up, the items moving with them, the ordinary way: each key's bits over its place, in
     * one array of longs. Keys must not be negative (a squared distance), so their bits sort as they do.
     *
     * @param packed room for n longs
     * @param spareKeys room for n keys, and {@code spareItems} for n items: the pairs are laid out again through them
     */
    static void sort(float[] keys, Object[] items, int n, long[] packed, float[] spareKeys, Object[] spareItems) {
        for (int i = 0; i < n; i++) packed[i] = (long) Float.floatToIntBits(keys[i]) << 32 | i;
        Arrays.sort(packed, 0, n);
        System.arraycopy(keys, 0, spareKeys, 0, n);
        System.arraycopy(items, 0, spareItems, 0, n);
        for (int i = 0; i < n; i++) {
            int from = (int) packed[i];
            keys[i] = spareKeys[from];
            items[i] = spareItems[from];
        }
        Arrays.fill(spareItems, 0, n, null);
    }

    /**
     * Merges two sorted runs into {@code outKeys}/{@code outItems}, the first run's first where keys are equal; how
     * many it laid out (na + nb).
     */
    static int merge(float[] aKeys, Object[] aItems, int na, float[] bKeys, Object[] bItems, int nb, float[] outKeys,
                     Object[] outItems) {
        int i = 0, j = 0, k = 0;
        while (i < na && j < nb) {
            if (bKeys[j] < aKeys[i]) {
                outKeys[k] = bKeys[j];
                outItems[k++] = bItems[j++];
            } else {
                outKeys[k] = aKeys[i];
                outItems[k++] = aItems[i++];
            }
        }
        while (i < na) {
            outKeys[k] = aKeys[i];
            outItems[k++] = aItems[i++];
        }
        while (j < nb) {
            outKeys[k] = bKeys[j];
            outItems[k++] = bItems[j++];
        }
        return k;
    }
}
