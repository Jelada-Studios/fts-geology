// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

/**
 * What a quake did to a house, from two looks at its box: the one taken before (the snapshot) and the one taken now.
 * Each look is a grid of block kinds, a whole number for each kind of block and 0 for air (or water); the same kind has
 * the same number in both looks. The grid runs a few layers below the house as well ({@code below}), so a house that
 * sank into its ground is found there. Pure: the world is read elsewhere ({@link ExperimentHouses}).
 *
 * <p>The counts, house blocks only (the layers below are looked at but not counted):</p>
 * <ul>
 *   <li><b>blocks</b>: the house's blocks in the snapshot.</li>
 *   <li><b>moved</b>: blocks carried down with their column, still part of the house: every block of a column that
 *   went down (see sunk) and is found again in its own column at its column's drop. A block found anywhere else is
 *   not moved but fallen.</li>
 *   <li><b>gone</b>: blocks no longer where they were and not carried with their column: shaken off, fallen out of the
 *   box, broken, and the fallen ones below. This is the damage.</li>
 *   <li><b>fallen</b>: the gone blocks that are still to be seen in the box or under it, somewhere else: a ceiling or a
 *   wall block that came down and landed on the floor or beside the house. Counted among the gone too; given apart so
 *   it stays in view. A block missing from its place is taken as fallen when a block of its kind turned up somewhere
 *   in the box, or under it, where there was none of that kind before.</li>
 *   <li><b>sunk</b>: how far the house went down into its ground, blocks, the mean over its columns: each column is
 *   moved down a block at a time, as far as {@code below}, and the drop at which most of its blocks are found again is
 *   its own, as long as its foot is found at that drop too, in a cell that did not hold its block before. The foot is
 *   its lowest block, or where it stands on a footing of the same block (concrete on concrete), the footing's lowest
 *   block. A column found best where it was, or whose foot stayed where it was while its top fell in, has sunk 0; so
 *   does one whose foot is at the bottom of the box, where a drop cannot be seen. Sinking is not damage.</li>
 *   <li><b>damage share</b>: gone over blocks. Moved blocks are still part of the house, and are given apart.</li>
 * </ul>
 * The rule is cheap and plain, not exact: two blocks of one kind that swapped places count as not moved, and a block
 * that fell out of the box while one of its kind slid into the box counts as fallen.
 */
public final class HouseCounts {

    private HouseCounts() {}

    /**
     * The counts for one house. {@code columns} is how many columns of the house had any block in the snapshot;
     * {@code fallen} is a part of {@code gone}.
     */
    public record Counts(int blocks, int gone, int moved, int fallen, double sunk, int sunkColumns, int columns) {

        /** The share of the house's blocks gone, 0 to 1; 0 for a house of no blocks. */
        public double damageShare() {
            return blocks == 0 ? 0.0 : (double) gone / blocks;
        }
    }

    /**
     * The counts for a house {@code sx} by {@code sy} by {@code sz} blocks, its grids {@code before} and {@code after}
     * laid out as {@link #index} says, {@code below} layers under the house first.
     */
    public static Counts compare(int sx, int sy, int sz, int below, int[] before, int[] after) {
        int layers = sy + below;
        if (before.length != sx * layers * sz || after.length != before.length) {
            throw new IllegalArgumentException("grids do not match the box");
        }
        int kinds = 1;
        for (int k : before) kinds = Math.max(kinds, k + 1);
        for (int k : after) kinds = Math.max(kinds, k + 1);
        // Blocks of the now grid already matched with a house block, and house blocks already accounted for.
        boolean[] used = new boolean[after.length], done = new boolean[before.length];
        int blocks = 0, moved = 0;
        // First the columns that went down: each block of one found again at its column's drop has moved with it, the
        // only way a block counts as moved.
        int columns = 0, sunkColumns = 0;
        long sunkTotal = 0;
        for (int z = 0; z < sz; z++) {
            for (int x = 0; x < sx; x++) {
                int here = 0, base = -1;
                for (int y = below; y < layers; y++) {
                    if (before[index(sx, sz, x, y, z)] == 0) continue;
                    here++;
                    if (base < 0) base = y;
                }
                if (here == 0) continue;
                columns++;
                blocks += here;
                int drop = 0, most = found(sx, sz, x, z, below, layers, 0, before, after);
                int bottom = before[index(sx, sz, x, base, z)];
                // The column's foot: its lowest block, or the lowest of a footing of the same block straight under it.
                int foot = base;
                while (foot > 0 && before[index(sx, sz, x, foot - 1, z)] == bottom) foot--;
                for (int d = 1; d <= below; d++) {
                    // Sunk means its foot went down too, into a cell that did not hold its block before: a column whose
                    // top fell in on a floor still there has not sunk, nor has a wall that lost its top over a footing
                    // of its own block (found a block lower at every depth of the footing, but only because the
                    // footing is the same block).
                    int t = foot - d;
                    if (t < 0) break;
                    int under = index(sx, sz, x, t, z);
                    if (before[under] == bottom || after[under] != bottom) continue;
                    int f = found(sx, sz, x, z, below, layers, d, before, after);
                    if (f > most) {
                        most = f;
                        drop = d;
                    }
                }
                if (drop == 0) continue;
                sunkColumns++;
                sunkTotal += drop;
                for (int y = below; y < layers; y++) {
                    int i = index(sx, sz, x, y, z), j = index(sx, sz, x, y - drop, z);
                    if (before[i] != 0 && after[j] == before[i]) {
                        done[i] = true;
                        used[j] = true;
                        moved++;
                    }
                }
            }
        }
        // Then block by block: where it still is, it stayed; where it is not, it is missing from its place.
        int[] missing = new int[kinds], came = new int[kinds];
        for (int y = below; y < layers; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    int i = index(sx, sz, x, y, z);
                    int b = before[i];
                    if (b == 0 || done[i]) continue;
                    if (after[i] == b && !used[i]) {
                        used[i] = true;
                        continue;
                    }
                    missing[b]++;
                }
            }
        }
        // Turned up where it was not: a block of the house come down or across into the box, or under it.
        for (int i = 0; i < after.length; i++) {
            int a = after[i];
            if (a != 0 && !used[i] && a != before[i]) came[a]++;
        }
        // Every block missing from its place is gone; those of them seen again elsewhere fell there.
        int lost = 0, fallen = 0;
        for (int k = 1; k < kinds; k++) {
            fallen += Math.min(missing[k], came[k]);
            lost += missing[k];
        }
        return new Counts(blocks, lost, moved, fallen, columns == 0 ? 0.0 : (double) sunkTotal / columns, sunkColumns,
                columns);
    }

    /** How many of a column's house blocks are found again {@code drop} blocks lower. */
    private static int found(int sx, int sz, int x, int z, int below, int layers, int drop, int[] before, int[] after) {
        int n = 0;
        for (int y = below; y < layers; y++) {
            int b = before[index(sx, sz, x, y, z)];
            if (b != 0 && after[index(sx, sz, x, y - drop, z)] == b) n++;
        }
        return n;
    }

    /** Where a block of the box is in a grid: x fastest, then z, then y from the lowest layer up. */
    public static int index(int sx, int sz, int x, int y, int z) {
        return (y * sz + z) * sx + x;
    }
}
