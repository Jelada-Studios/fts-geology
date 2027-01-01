// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SavedChunksTest {

    private static void region(Path dir, int rx, int rz, int... chunks) throws Exception {
        ByteBuffer b = ByteBuffer.allocate(8192);
        for (int i = 0; i < chunks.length; i += 2) b.putInt(((chunks[i] & 31) + (chunks[i + 1] & 31) * 32) * 4, 0x201);
        Files.write(dir.resolve("r." + rx + "." + rz + ".mca"), b.array());
    }

    @Test
    void namesTheSavedChunksOfASquare(@TempDir Path dir) throws Exception {
        region(dir, -1, 0, -4, 5, -1, 7);
        boolean[] want = new boolean[16];
        want[1] = true;
        want[3 * 4 + 3] = true;
        assertArrayEquals(want, SavedChunks.of(dir, -4, 4, 4));
        assertNull(SavedChunks.of(dir, -8, 4, 4));
    }

    @Test
    void readsAcrossRegionsAndWithoutFiles(@TempDir Path dir) throws Exception {
        assertNull(SavedChunks.of(dir, 0, 0, 4));
        region(dir, 0, 0, 31, 0);
        region(dir, 1, 0, 32, 1);
        assertArrayEquals(new boolean[]{true, false, false, true}, SavedChunks.of(dir, 31, 0, 2));
        Files.write(dir.resolve("r.2.0.mca"), new byte[0]);
        assertNull(SavedChunks.of(dir, 64, 0, 4));
    }

    /** What was drawn for two blocks a side or more is told from a chunk's own columns. */
    @Test
    void tellsColumnsDrawnByTwos() {
        Integer[][] coarse = new Integer[16][16], real = new Integer[16][16];
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                coarse[x][z] = x / 4 * 7 + z / 4;
                real[x][z] = coarse[x][z];
            }
        }
        real[9][14]++;
        org.junit.jupiter.api.Assertions.assertTrue(SavedChunks.byTwos(coarse, Integer::equals));
        org.junit.jupiter.api.Assertions.assertFalse(SavedChunks.byTwos(real, Integer::equals));
    }
}
