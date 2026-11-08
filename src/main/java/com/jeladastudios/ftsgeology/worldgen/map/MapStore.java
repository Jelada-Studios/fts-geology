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

    MapStore(Path dir) {
        this.dir = dir;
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
                n.writeInt(MAGIC);
                n.write(new byte[HEADER - 4]);
            }
        }
        f = new RandomAccessFile(p.toFile(), "rw");
        if (f.length() < HEADER || f.readInt() != MAGIC) {
            f.close();
            return null;
        }
        open.put(key, f);
        if (open.size() > 48) {
            var it = open.entrySet().iterator();
            it.next().getValue().close();
            it.remove();
        }
        return f;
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
        try {
            RandomAccessFile f = region(Math.floorDiv(tx, TILES), Math.floorDiv(tz, TILES), false);
            if (f == null) return null;
            f.seek(4 + slot(tx, tz) * 8L);
            long at = f.readInt() & 0xFFFFFFFFL;
            int len = f.readInt();
            if (at == 0 || len <= 0) return null;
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
        for (RandomAccessFile f : open.values()) {
            try {
                f.close();
            } catch (IOException ignored) {
            }
        }
        open.clear();
    }
}
