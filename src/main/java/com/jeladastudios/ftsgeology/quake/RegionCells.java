// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A box of the world as it was, cell by cell, to be put back exactly ({@link ExperimentRun}): each cell keeps the place
 * of its state in a palette, so a box of a few thousand cells with a dozen kinds of block costs an int a cell. What a
 * cell holds is read and written through the two small interfaces below, so the bookkeeping is pure and the world's
 * side is the caller's: for a world, the states are block states (one object for each state, so equality is cheap).
 *
 * <p>Cells are gone through layer by layer from the bottom up, both when the box is taken and when it is put back, so
 * a block that needs one under it (sand, a plant) finds it already there.</p>
 */
public final class RegionCells<T> {

    /** Reads what a cell holds now. */
    public interface Reader<T> {
        T at(int x, int y, int z);
    }

    /** Puts a state in a cell. */
    public interface Writer<T> {
        void put(int x, int y, int z, T state);
    }

    public final int minX, minY, minZ, sizeX, sizeY, sizeZ;
    private final List<T> palette = new ArrayList<>();
    private final int[] cells;

    private RegionCells(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.cells = new int[sizeX * sizeY * sizeZ];
    }

    /** Takes a box, from its lowest corner and its sizes. */
    public static <T> RegionCells<T> capture(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, Reader<T> reader) {
        if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) throw new IllegalArgumentException("empty box");
        RegionCells<T> r = new RegionCells<>(minX, minY, minZ, sizeX, sizeY, sizeZ);
        Map<T, Integer> kinds = new HashMap<>();
        for (int y = 0; y < sizeY; y++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int x = 0; x < sizeX; x++) {
                    T s = reader.at(minX + x, minY + y, minZ + z);
                    Integer k = kinds.get(s);
                    if (k == null) {
                        k = r.palette.size();
                        r.palette.add(s);
                        kinds.put(s, k);
                    }
                    r.cells[r.index(x, y, z)] = k;
                }
            }
        }
        return r;
    }

    /** The place of a cell in the array, from its place in the box. */
    int index(int x, int y, int z) {
        return (y * sizeZ + z) * sizeX + x;
    }

    /** How many cells the box has. */
    public int cells() {
        return cells.length;
    }

    /** How many kinds of state the box held. */
    public int kinds() {
        return palette.size();
    }

    /** Whether a world position lies in the box. */
    public boolean contains(int x, int y, int z) {
        return x >= minX && x < minX + sizeX && y >= minY && y < minY + sizeY && z >= minZ && z < minZ + sizeZ;
    }

    /** What a cell held when the box was taken, by world position. */
    public T at(int x, int y, int z) {
        if (!contains(x, y, z)) throw new IllegalArgumentException("outside the box");
        return palette.get(cells[index(x - minX, y - minY, z - minZ)]);
    }

    /** How many cells hold something else now than when the box was taken. */
    public int diffs(Reader<T> reader) {
        int n = 0;
        for (int y = 0; y < sizeY; y++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int x = 0; x < sizeX; x++) {
                    T was = palette.get(cells[index(x, y, z)]);
                    if (!Objects.equals(was, reader.at(minX + x, minY + y, minZ + z))) n++;
                }
            }
        }
        return n;
    }

    /** Puts back every cell that holds something else now, from the bottom up; how many it put back. */
    public int restore(Reader<T> reader, Writer<T> writer) {
        int n = 0;
        for (int y = 0; y < sizeY; y++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int x = 0; x < sizeX; x++) {
                    T was = palette.get(cells[index(x, y, z)]);
                    int wx = minX + x, wy = minY + y, wz = minZ + z;
                    if (Objects.equals(was, reader.at(wx, wy, wz))) continue;
                    writer.put(wx, wy, wz, was);
                    n++;
                }
            }
        }
        return n;
    }
}
