// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import java.util.Comparator;
import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * A bounded set ordered by signed row and then column. A run advances a cursor rather than removing
 * failed entries, so missing ground can be tried by the next run without spinning on it this time.
 * Packed keys use the same layout as ChunkPos, without needing Minecraft for the queue's tests.
 */
final class SurfaceQueue {
    static final int LIMIT = 262144;
    private final int limit;
    private final NavigableSet<Long> keys = new TreeSet<>(Comparator
            .comparingInt((Long key) -> (int) (key >> 32)).thenComparingInt(Long::intValue));

    SurfaceQueue() { this(LIMIT); }
    SurfaceQueue(int limit) { this.limit = Math.max(0, limit); }
    boolean add(long key) { return keys.size() < limit && keys.add(key); }
    boolean contains(long key) { return keys.contains(key); }
    boolean remove(long key) { return keys.remove(key); }
    int size() { return keys.size(); }
    Long after(Long cursor) { return cursor == null ? (keys.isEmpty() ? null : keys.first()) : keys.higher(cursor); }
    long[] snapshot() { return keys.stream().mapToLong(Long::longValue).toArray(); }
}
