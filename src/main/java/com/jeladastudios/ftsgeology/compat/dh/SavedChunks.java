// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Which chunks of a square are saved in the world's region files, read from the files' headers alone: a region file
 * begins with a table of thirty two by thirty two entries of four bytes, nought where the chunk was never saved. Opens
 * at most one file for a square inside one region, and none where the region has no file, so it can be asked for every
 * square Distant Horizons wants at its finest detail.
 */
final class SavedChunks {

    /** Chunks along a region file's side, and the bytes of its table. */
    private static final int SIDE = 32, TABLE = SIDE * SIDE * 4;

    private SavedChunks() {}

    /** The chunks saved of the {@code n} by {@code n} from {@code cx0, cz0}, x first; null where none is. */
    static boolean[] of(Path regions, int cx0, int cz0, int n) {
        boolean[] out = null;
        for (int rx = cx0 >> 5; rx <= (cx0 + n - 1) >> 5; rx++) {
            for (int rz = cz0 >> 5; rz <= (cz0 + n - 1) >> 5; rz++) {
                ByteBuffer table = table(regions.resolve("r." + rx + "." + rz + ".mca"));
                if (table == null) continue;
                for (int i = 0; i < n; i++) {
                    for (int j = 0; j < n; j++) {
                        int cx = cx0 + i, cz = cz0 + j;
                        if (cx >> 5 != rx || cz >> 5 != rz) continue;
                        int at = ((cx & SIDE - 1) + (cz & SIDE - 1) * SIDE) * 4;
                        if (at + 4 > table.limit() || table.getInt(at) == 0) continue;
                        if (out == null) out = new boolean[n * n];
                        out[i * n + j] = true;
                    }
                }
            }
        }
        return out;
    }

    /** Whether each two by two of a square's columns, from its corner on, are the same. */
    static <C> boolean byTwos(C[][] columns, java.util.function.BiPredicate<C, C> same) {
        for (C[] row : columns) if (row == null || row.length != columns[0].length) return false;
        for (int x = 0; x + 1 < columns.length; x += 2) {
            for (int z = 0; z + 1 < columns[x].length; z += 2) {
                C a = columns[x][z];
                if (!same.test(a, columns[x + 1][z]) || !same.test(a, columns[x][z + 1]) || !same.test(a, columns[x + 1][z + 1])) return false;
            }
        }
        return true;
    }

    /** A region file's table; null without the file, or where it cannot be read. */
    private static ByteBuffer table(Path file) {
        if (!Files.exists(file)) return null;
        ByteBuffer out = ByteBuffer.allocate(TABLE);
        try (FileChannel in = FileChannel.open(file, StandardOpenOption.READ)) {
            while (out.hasRemaining() && in.read(out) >= 0) {
                // Read on until the table is whole or the file ends.
            }
        } catch (IOException e) {
            return null;
        }
        out.flip();
        return out;
    }
}
