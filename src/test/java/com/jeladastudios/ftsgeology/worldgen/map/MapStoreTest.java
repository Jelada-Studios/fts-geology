// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The terrain map's files beside a world. */
class MapStoreTest {

    static MapTile tile(int tx, int tz) {
        MapTile t = new MapTile(tx, tz);
        java.util.Arrays.fill(t.ground, 70.5f);
        java.util.Arrays.fill(t.water, Float.NaN);
        t.biomeIndex("minecraft:plains");
        t.block("minecraft:grass_block");
        t.raised[7] = MapTile.ROCK;
        return t;
    }

    @Test
    void aTileComesBackAsWritten(@TempDir Path dir) {
        MapStore s = new MapStore(dir);
        s.write(tile(3, -2));
        MapTile t = s.read(3, -2);
        assertNotNull(t);
        assertEquals(70.5f, t.ground(5));
        assertEquals(MapTile.ROCK, t.raised[7]);
        assertEquals(0, t.raised[8]);
        assertNull(s.read(4, -2));
        s.close();
    }

    @Test
    void aFileCutShortIsBegunAgain(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("r.0.-1.ftm"), new byte[]{1, 2, 3});
        MapStore s = new MapStore(dir);
        assertNull(s.read(3, -2));
        s.write(tile(3, -2));
        assertNotNull(s.read(3, -2));
        s.close();
        s = new MapStore(dir);
        assertNotNull(s.read(3, -2));
        s.close();
    }

    @Test
    void aDamagedLengthIsNoTile(@TempDir Path dir) throws Exception {
        MapStore s = new MapStore(dir);
        s.write(tile(0, 0));
        s.close();
        try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(dir.resolve("r.0.0.ftm").toFile(), "rw")) {
            f.seek(8);
            f.writeInt(Integer.MAX_VALUE);
        }
        s = new MapStore(dir);
        assertNull(s.read(0, 0));
        s.close();
    }

    @Test
    void otherSettingsGetAFolderOfTheirOwn(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("r7"));
        Path old = MapStore.folder(dir, 7, "rivers=true");
        assertEquals(dir.resolve("r7"), old);
        assertEquals(old, MapStore.folder(dir, 7, "rivers=true"));
        Path other = MapStore.folder(dir, 7, "rivers=false");
        assertFalse(other.equals(old));
        assertEquals(other, MapStore.folder(dir, 7, "rivers=false"));
        assertEquals(old, MapStore.folder(dir, 7, "rivers=true"));
    }

    @Test
    void nothingIsWrittenOnceClosed(@TempDir Path dir) throws Exception {
        Path map = dir.resolve("map");
        MapStore s = new MapStore(map);
        s.close();
        s.write(tile(0, 0));
        assertFalse(Files.exists(map));
        assertNull(s.read(0, 0));
    }
}
