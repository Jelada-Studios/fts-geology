package com.jeladastudios.ftsgeology.worldgen.map;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * One square of the terrain map: {@link #SIZE} blocks a side, sampled every {@link #STEP} blocks, the last row and
 * column shared with the next tile so a height between samples can be read without it. What the far view and every
 * question about distant ground needs, worked out once: the ground's height, the water over it, the biome and the
 * blocks its surface shows.
 */
public final class MapTile {

    public static final int SHIFT = 8, SIZE = 1 << SHIFT, STEP = 4, N = SIZE / STEP + 1;
    /** Bumped whenever what a tile holds or how it is worked out changes: tiles of another version are worked out again. */
    public static final int VERSION = 10;

    public final int tx, tz;
    /** The top of the ground, in blocks (fractional: the terrain's own surface). */
    final float[] ground = new float[N * N];
    /** The top of any water over it, in blocks, exclusive; NaN where the ground is dry. */
    final float[] water = new float[N * N];
    /** Indexes into {@link #biomes} and {@link #blocks}; a cover of -1 is none. */
    final short[] biome = new short[N * N], surface = new short[N * N], soil = new short[N * N],
            cover = new short[N * N], liquid = new short[N * N];
    final List<String> biomes = new ArrayList<>(), blocks = new ArrayList<>();

    MapTile(int tx, int tz) {
        this.tx = tx;
        this.tz = tz;
    }

    static int index(int i, int j) {
        return i * N + j;
    }

    /** The tile a block column is in. */
    public static int tileOf(int block) {
        return block >> SHIFT;
    }

    /** The ground at a column of this tile, between the four samples round it. */
    public double groundAt(int x, int z) {
        double fx = (x - (tx << SHIFT)) / (double) STEP, fz = (z - (tz << SHIFT)) / (double) STEP;
        int i = Math.min(N - 2, Math.max(0, (int) Math.floor(fx))), j = Math.min(N - 2, Math.max(0, (int) Math.floor(fz)));
        double u = fx - i, v = fz - j;
        float a = ground[index(i, j)], b = ground[index(i + 1, j)], c = ground[index(i, j + 1)], d = ground[index(i + 1, j + 1)];
        return a * (1 - u) * (1 - v) + b * u * (1 - v) + c * (1 - u) * v + d * u * v;
    }

    /** The sample nearest a column of this tile. */
    public int sampleAt(int x, int z) {
        int i = Math.min(N - 1, Math.max(0, Math.round((x - (tx << SHIFT)) / (float) STEP)));
        int j = Math.min(N - 1, Math.max(0, Math.round((z - (tz << SHIFT)) / (float) STEP)));
        return index(i, j);
    }

    public float ground(int k) { return ground[k]; }
    public float water(int k) { return water[k]; }
    public String biome(int k) { return biomes.get(biome[k]); }
    public String surface(int k) { return blocks.get(surface[k]); }
    public String soil(int k) { return blocks.get(soil[k]); }
    public String liquid(int k) { return blocks.get(liquid[k]); }
    public String cover(int k) { return cover[k] < 0 ? null : blocks.get(cover[k]); }

    short block(String id) {
        int at = blocks.indexOf(id);
        if (at < 0) {
            blocks.add(id);
            at = blocks.size() - 1;
        }
        return (short) at;
    }

    short biomeIndex(String id) {
        int at = biomes.indexOf(id);
        if (at < 0) {
            biomes.add(id);
            at = biomes.size() - 1;
        }
        return (short) at;
    }

    void write(DataOutputStream o) throws IOException {
        o.writeInt(VERSION);
        o.writeInt(tx);
        o.writeInt(tz);
        o.writeShort(biomes.size());
        for (String s : biomes) o.writeUTF(s);
        o.writeShort(blocks.size());
        for (String s : blocks) o.writeUTF(s);
        for (int k = 0; k < N * N; k++) {
            o.writeFloat(ground[k]);
            o.writeFloat(water[k]);
            o.writeShort(biome[k]);
            o.writeShort(surface[k]);
            o.writeShort(soil[k]);
            o.writeShort(cover[k]);
            o.writeShort(liquid[k]);
        }
    }

    /** A tile read back, or null if it was written by another version. */
    static MapTile read(DataInputStream in) throws IOException {
        if (in.readInt() != VERSION) return null;
        MapTile t = new MapTile(in.readInt(), in.readInt());
        int nb = in.readShort();
        for (int i = 0; i < nb; i++) t.biomes.add(in.readUTF());
        int nk = in.readShort();
        for (int i = 0; i < nk; i++) t.blocks.add(in.readUTF());
        for (int k = 0; k < N * N; k++) {
            t.ground[k] = in.readFloat();
            t.water[k] = in.readFloat();
            t.biome[k] = in.readShort();
            t.surface[k] = in.readShort();
            t.soil[k] = in.readShort();
            t.cover[k] = in.readShort();
            t.liquid[k] = in.readShort();
        }
        return t;
    }
}
