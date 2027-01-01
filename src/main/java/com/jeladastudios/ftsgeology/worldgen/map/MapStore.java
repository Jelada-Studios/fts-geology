// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import java.io.*;
import com.jeladastudios.ftsgeology.compat.dh.DhGenerationStats;
import com.jeladastudios.ftsgeology.compat.dh.DhGenerationStats.Metric;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * The terrain map kept beside a world: tiles grouped sixteen by sixteen into region files ({@code r.<x>.<z>.ftm}),
 * each a header of where every tile's compressed bytes start and how long they are, then the tiles one after another.
 * A tile written again goes at the end and its header entry moves; the space it left is not reused, which a map
 * worked out once and read ever after barely spends.
 */
final class MapStore implements Closeable {

    private static final int MAGIC = 0x46544D31, TILES = 16, HEADER = 4 + TILES * TILES * 8;

    private final Path dir;
    /** Open region files, the most recently used last; a few dozen at most stay open. */
    private final Map<Long, RandomAccessFile> open = new LinkedHashMap<>(64, 0.75f, true);

    /** Once closed nothing is read or written: a late tile opened its file again, and the world's folder could not be deleted. */
    private boolean closed;

    MapStore(Path dir) {
        this.dir = dir;
    }

    /** The file in a map's folder that says what its tiles were worked out from ({@link #folder}). */
    static final String MADE_FROM = "made_from.txt";

    /**
     * The folder of a world's map: {@code r<revision>} for what the world was first mapped with, and a folder of its own
     * for each other set of settings and biomes, so tiles of the old ones are not read back as today's. A folder from
     * before this was kept has no note and is taken as made with today's.
     */
    static Path folder(Path map, int revision, String inputs) {
        Path first = map.resolve("r" + revision);
        Path note = first.resolve(MADE_FROM);
        try {
            if (Files.isRegularFile(note)) {
                if (Files.readString(note).equals(inputs)) return first;
                return map.resolve("r" + revision + "-" + Integer.toHexString(inputs.hashCode()));
            }
            Files.createDirectories(first);
            Files.writeString(note, inputs);
        } catch (IOException e) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("terrain map: could not read or write {}: {}", note, e.toString());
        }
        return first;
    }

    private RandomAccessFile region(int rx, int rz, boolean create) throws IOException {
        long key = ((long) rx << 32) ^ (rz & 0xFFFFFFFFL);
        RandomAccessFile f = open.get(key);
        if (f != null) return f;
        Path p = dir.resolve("r." + rx + "." + rz + ".ftm");
        if (!Files.exists(p)) {
            if (!create) return null;
            Files.createDirectories(dir);
            try (RandomAccessFile n = new RandomAccessFile(p.toFile(), "rw")) {
                header(n);
            }
        }
        f = new RandomAccessFile(p.toFile(), "rw");
        if (f.length() < HEADER || f.readInt() != MAGIC) {
            if (!create) {
                f.close();
                return null;
            }
            // Cut short as it was made (a crash, a full disk), or no map at all: begun again, or its tiles were worked
            // out anew at every start.
            f.setLength(0);
            f.seek(0);
            header(f);
        }
        open.put(key, f);
        if (open.size() > 48) {
            var it = open.entrySet().iterator();
            it.next().getValue().close();
            it.remove();
        }
        return f;
    }

    private static void header(RandomAccessFile f) throws IOException {
        f.writeInt(MAGIC);
        f.write(new byte[HEADER - 4]);
    }

    private static int slot(int tx, int tz) {
        return Math.floorMod(tx, TILES) * TILES + Math.floorMod(tz, TILES);
    }

    MapTile read(int tx, int tz) {
        long began = DhGenerationStats.start();
        try { synchronized (this) { return readLocked(tx, tz); } }
        finally { DhGenerationStats.elapsed(Metric.READ_NS, began); }
    }

    private MapTile readLocked(int tx, int tz) {
        if (closed) return null;
        try {
            RandomAccessFile f = region(Math.floorDiv(tx, TILES), Math.floorDiv(tz, TILES), false);
            if (f == null) return null;
            f.seek(4 + slot(tx, tz) * 8L);
            long at = f.readInt() & 0xFFFFFFFFL;
            int len = f.readInt();
            // A damaged entry's length can be anything up to two gigabytes: never more than the file holds.
            if (at < HEADER || len <= 0 || at + len > f.length()) return null;
            byte[] b = new byte[len];
            f.seek(at);
            f.readFully(b);
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(b))))) {
                MapTile t = MapTile.read(in);
                return t != null && t.tx == tx && t.tz == tz ? t : null;
            }
        } catch (IOException e) {
            return null;
        }
    }

    void write(MapTile t) {
        long began = DhGenerationStats.start();
        try { synchronized (this) { writeLocked(t); } }
        finally { DhGenerationStats.elapsed(Metric.WRITE_NS, began); }
    }

    private void writeLocked(MapTile t) {
        if (closed) return;
        try {
            long zip = DhGenerationStats.start();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
            try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(bytes)))) {
                t.write(o);
            }
            byte[] b = bytes.toByteArray();
            DhGenerationStats.elapsed(Metric.COMPRESS_NS, zip);
            RandomAccessFile f = region(Math.floorDiv(t.tx, TILES), Math.floorDiv(t.tz, TILES), true);
            if (f == null) return;
            long at = f.length();
            f.seek(at);
            f.write(b);
            f.seek(4 + slot(t.tx, t.tz) * 8L);
            f.writeInt((int) at);
            f.writeInt(b.length);
        } catch (IOException e) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("terrain map: could not write tile {} {}: {}", t.tx, t.tz, e.toString());
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        for (RandomAccessFile f : open.values()) {
            try {
                f.close();
            } catch (IOException ignored) {
            }
        }
        open.clear();
    }
}
