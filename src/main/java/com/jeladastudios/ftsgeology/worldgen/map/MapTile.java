// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
    public static final int VERSION = 43;

    public final int tx, tz;
    /** The top of the ground, in blocks (fractional: the terrain's own surface). */
    final float[] ground = new float[N * N];
    /** The top of any water over it, in blocks, exclusive; NaN where the ground is dry. */
    final float[] water = new float[N * N];
    /**
     * By a river (not a lake, not the sea), as the network has it at the sample, wet or dry: how far past the edge of its
     * flat bed the sample lies (negative inside it), the bed's height and the top of its water; NaN elsewhere. Read
     * between samples, they say where the water's edge runs between them ({@link LodColumn}, {@link LodRiver}).
     */
    final float[] riverEdge = new float[N * N], riverBed = new float[N * N], riverWater = new float[N * N];
    /**
     * How far off the river's middle a sample by one lies, below zero on its one bank and over it on the other
     * (RiverNetwork.At.offMiddle); NaN elsewhere, and on a dry top in the channel. The way past the bed's edge alone is the
     * same on both banks: read between them, a stream narrower than the samples lie apart had no middle.
     */
    final float[] riverMiddle = new float[N * N];
    /** Indexes into {@link #biomes} and {@link #blocks}; a cover of -1 is none, a surface of {@link #BANDED} the banded clay. */
    final short[] biome = new short[N * N], surface = new short[N * N], soil = new short[N * N],
            cover = new short[N * N], liquid = new short[N * N];
    /**
     * What was raised over the terrain's own ground at a sample: nothing (0), a large volcano's cone or apron or a neck's
     * talus ({@link #RAISED}), a volcanic neck, rock all through ({@link #ROCK}), a large cone's flank or apron whose own
     * height is known to a fraction of a block and which takes half steps ({@link #FLANK}). The half steps, the scree and the
     * boulders are laid by the ground under the others, so none lie there ({@link LodColumn}).
     */
    final byte[] raised = new byte[N * N];
    static final byte RAISED = 1, ROCK = 2, FLANK = 3;
    /**
     * Where one of the big trees stands over a sample (BIG_TREES), the bottom and the top of its crown there, in blocks, the
     * top exclusive; 0 and 0 where none does, and a forest's canopy is drawn at its usual height over the ground.
     */
    final short[] crownFrom = new short[N * N], crownTo = new short[N * N];
    /** Of a crown that is a cone: where its stem stands from the sample and how far it reaches ({@link #cone}); 0 of any other. */
    final short[] crownCone = new short[N * N];
    final List<String> biomes = new ArrayList<>(), blocks = new ArrayList<>();
    /** The surface of a sample in the badlands' banded clay ({@link ClayBands}), its colour by each column's own height. */
    static final short BANDED = -2;
    /** How far the bands are shifted at a sample, and the pile of them as indexes into {@link #blocks}; null where none are banded. */
    final byte[] bandShift = new byte[N * N];
    short[] bands;

    MapTile(int tx, int tz) {
        this.tx = tx;
        this.tz = tz;
        java.util.Arrays.fill(riverEdge, Float.NaN);
        java.util.Arrays.fill(riverBed, Float.NaN);
        java.util.Arrays.fill(riverWater, Float.NaN);
        java.util.Arrays.fill(riverMiddle, Float.NaN);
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

    /**
     * The ground at {@code n} columns of this tile from {@code x, z0} southwards, into {@code out} from {@code off}:
     * each the very value {@link #groundAt} gives, the row's own share of the reckoning done once.
     */
    public void groundRow(int x, int z0, int n, double[] out, int off) {
        double fx = (x - (tx << SHIFT)) / (double) STEP;
        int i = Math.min(N - 2, Math.max(0, (int) Math.floor(fx)));
        double u = fx - i;
        int lz0 = z0 - (tz << SHIFT);
        if (lz0 < 0 || lz0 + n > SIZE || fx < 0 || fx > SIZE / (double) STEP) {
            for (int m = 0; m < n; m++) out[off + m] = groundAt(x, z0 + m);
            return;
        }
        // Cell by cell: the four samples and their weights across the row taken once, the same products summed in
        // the same order as groundAt sums them, so each value is the very same double.
        int m = 0;
        while (m < n) {
            int lz = lz0 + m, j = lz / STEP;
            double a = ground[index(i, j)] * (1 - u), b = ground[index(i + 1, j)] * u;
            double c = ground[index(i, j + 1)] * (1 - u), d = ground[index(i + 1, j + 1)] * u;
            int end = Math.min(n, m + STEP - (lz - j * STEP));
            for (; m < end; m++) {
                double v = (lz0 + m) * (1.0 / STEP) - j;
                out[off + m] = a * (1 - v) + b * (1 - v) + c * v + d * v;
            }
        }
    }

    /** How far past a river's flat bed a column lies, between the four samples round it; NaN unless all four lie by a river. */
    public double riverEdgeAt(int x, int z) {
        return between(riverEdge, x, z);
    }

    /**
     * How far past a river's flat bed a column lies where the river runs between the four samples round it, narrower than
     * they lie apart: by how far each lies off its middle, on whichever bank. NaN where the four lie on one side of it, or
     * where they do not agree on one river: two of them on two banks lie no further from its middle, together, than from
     * each other.
     */
    public double riverCrossingAt(int x, int z) {
        double fx = (x - (tx << SHIFT)) / (double) STEP, fz = (z - (tz << SHIFT)) / (double) STEP;
        int i = Math.min(N - 2, Math.max(0, (int) Math.floor(fx))), j = Math.min(N - 2, Math.max(0, (int) Math.floor(fz)));
        int ka = index(i, j), kb = ka + N, kc = ka + 1, kd = ka + N + 1;
        float a = riverMiddle[ka], b = riverMiddle[kb], c = riverMiddle[kc], d = riverMiddle[kd];
        // A NaN among them makes the least and the most NaN, and every comparison false.
        float least = Math.min(Math.min(a, b), Math.min(c, d)), most = Math.max(Math.max(a, b), Math.max(c, d));
        if (!(least < 0 && most > 0)) return Double.NaN;
        if (!(apart(a, b, STEP) && apart(c, d, STEP) && apart(a, c, STEP) && apart(b, d, STEP)
                && apart(a, d, STEP * 1.4142f) && apart(b, c, STEP * 1.4142f))) return Double.NaN;
        double u = fx - i, v = fz - j, p = (1 - u) * (1 - v), q = u * (1 - v), r = (1 - u) * v, s = u * v;
        double half = (Math.abs(a) - riverEdge[ka]) * p + (Math.abs(b) - riverEdge[kb]) * q
                + (Math.abs(c) - riverEdge[kc]) * r + (Math.abs(d) - riverEdge[kd]) * s;
        return Math.abs(a * p + b * q + c * r + d * s) - half;
    }

    /** Whether two samples {@code gap} blocks apart may lie so far off one river's middle: on two banks no further, together, than that. */
    private static boolean apart(float a, float b, float gap) {
        return a * b >= 0 || Math.abs(a - b) <= gap + 0.75f;
    }

    /** Half the width of a sample's river across its flat bed, or NaN where it is not known. */
    public double riverHalf(int k) {
        return Math.abs(riverMiddle[k]) - riverEdge[k];
    }

    /** A river's bed at a column, between the four samples round it; NaN unless all four lie by a river. */
    public double riverBedAt(int x, int z) {
        return between(riverBed, x, z);
    }

    /** The river's water's top at a column, between the four samples round it; NaN unless all four lie by a river. */
    public double riverWaterAt(int x, int z) {
        return between(riverWater, x, z);
    }

    /** A value read between the four samples round a column, as {@link #groundAt} reads the ground; NaN if any is. */
    private double between(float[] f, int x, int z) {
        double fx = (x - (tx << SHIFT)) / (double) STEP, fz = (z - (tz << SHIFT)) / (double) STEP;
        int i = Math.min(N - 2, Math.max(0, (int) Math.floor(fx))), j = Math.min(N - 2, Math.max(0, (int) Math.floor(fz)));
        double u = fx - i, v = fz - j;
        float a = f[index(i, j)], b = f[index(i + 1, j)], c = f[index(i, j + 1)], d = f[index(i + 1, j + 1)];
        if (Float.isNaN(a) || Float.isNaN(b) || Float.isNaN(c) || Float.isNaN(d)) return Double.NaN;
        return a * (1 - u) * (1 - v) + b * u * (1 - v) + c * (1 - u) * v + d * u * v;
    }

    /** Of the four samples round a column, the dry one that counts most in the blend between them; -1 if all are wet. */
    public int driestAt(int x, int z) {
        double fx = (x - (tx << SHIFT)) / (double) STEP, fz = (z - (tz << SHIFT)) / (double) STEP;
        int i = Math.min(N - 2, Math.max(0, (int) Math.floor(fx))), j = Math.min(N - 2, Math.max(0, (int) Math.floor(fz)));
        double u = fx - i, v = fz - j;
        int best = -1;
        double most = -1.0;
        for (int c = 0; c < 4; c++) {
            int di = c & 1, dj = c >> 1, k = index(i + di, j + dj);
            double weight = (di == 1 ? u : 1 - u) * (dj == 1 ? v : 1 - v);
            if (Float.isNaN(water[k]) && weight > most) {
                most = weight;
                best = k;
            }
        }
        return best;
    }

    /** The nearest dry sample beside a wet one, within two samples either way along the axes; -1 if there is none. */
    int dryBy(int k) {
        int i = k / N, j = k % N;
        for (int d = 1; d <= 2; d++) {
            if (i + d < N && Float.isNaN(water[k + d * N])) return k + d * N;
            if (i - d >= 0 && Float.isNaN(water[k - d * N])) return k - d * N;
            if (j + d < N && Float.isNaN(water[k + d])) return k + d;
            if (j - d >= 0 && Float.isNaN(water[k - d])) return k - d;
        }
        return -1;
    }

    /** The sample at the north-west corner of the four round a column of this tile, as {@link #groundAt} reads them. */
    public int cornerAt(int x, int z) {
        int i = Math.min(N - 2, Math.max(0, (int) Math.floor((x - (tx << SHIFT)) / (double) STEP)));
        int j = Math.min(N - 2, Math.max(0, (int) Math.floor((z - (tz << SHIFT)) / (double) STEP)));
        return index(i, j);
    }

    /** The sample nearest a column of this tile. */
    public int sampleAt(int x, int z) {
        int i = Math.min(N - 1, Math.max(0, Math.round((x - (tx << SHIFT)) / (float) STEP)));
        int j = Math.min(N - 1, Math.max(0, Math.round((z - (tz << SHIFT)) / (float) STEP)));
        return index(i, j);
    }

    /** Whether something stands raised over the terrain's own ground at any of the four samples round a column. */
    public boolean raisedRound(int x, int z) {
        int c = cornerAt(x, z);
        return (raised[c] | raised[c + 1] | raised[c + N] | raised[c + N + 1]) != 0;
    }

    /** Whether all four samples round a column are a large cone's flank or apron that takes half steps (OWNER_420). */
    public boolean flankRound(int x, int z) {
        int c = cornerAt(x, z);
        return raised[c] == FLANK && raised[c + 1] == FLANK && raised[c + N] == FLANK && raised[c + N + 1] == FLANK;
    }

    /** Whether a sample is a volcanic neck's, rock all through. */
    public boolean rock(int k) { return raised[k] == ROCK; }

    public float ground(int k) { return ground[k]; }
    public float water(int k) { return water[k]; }
    public String biome(int k) { return biomes.get(biome[k]); }
    /** The block a sample's surface shows where its top block is {@code y}: the banded clay's colour goes by the height. */
    public String surface(int k, int y) {
        short s = surface[k];
        return blocks.get(s != BANDED ? s : bands[ClayBands.index(y, bandShift[k])]);
    }
    public String surface(int k) { return surface(k, (int) Math.floor(ground[k])); }

    /** Makes a sample's surface the banded clay, its bands shifted by {@code shift}; {@code pile} names the bands. */
    void banded(int k, int shift, String[] pile) {
        if (bands == null) {
            bands = new short[ClayBands.COUNT];
            for (int i = 0; i < bands.length; i++) bands[i] = block(pile[i]);
        }
        surface[k] = BANDED;
        bandShift[k] = (byte) shift;
    }
    public String soil(int k) { return blocks.get(soil[k]); }
    public String liquid(int k) { return blocks.get(liquid[k]); }
    /** Whether the cover over a sample is a big tree's crown, with heights of its own. */
    public boolean crowned(int k) { return crownTo[k] != crownFrom[k]; }
    public int crownFrom(int k) { return crownFrom[k]; }
    public int crownTo(int k) { return crownTo[k]; }

    /** A cone's stem, {@code ox, oz} blocks off its sample (15 at most either way), and its reach, in one short. */
    static short cone(int ox, int oz, double reach) {
        return (short) (Math.max(1, Math.min(31, ox + 16)) << 10 | Math.max(0, Math.min(31, oz + 16)) << 5 | Math.max(1, Math.min(31, (int) Math.round(reach * 4))));
    }

    /**
     * The top of the crown over a column, exclusive: of a cone, lower the further the column lies from its stem, down to
     * its lowest boughs; of any other tree one height over the whole sample, and a slim one far off was a box.
     * {@code step}: how many blocks a side the column stands for.
     */
    int crownTop(int k, int x, int z, int step) {
        int c = crownCone[k];
        if (c == 0) return crownTo[k];
        int sx = (tx << SHIFT) + k / N * STEP, sz = (tz << SHIFT) + k % N * STEP;
        double reach = (c & 31) / 4.0, dx = sx + (c >> 10 & 31) - 16, dz = sz + (c >> 5 & 31) - 16;
        double far = step >= STEP ? Math.hypot(sx - dx, sz - dz) + 0.8 : Math.hypot(x + (step - 1) / 2.0 - dx, z + (step - 1) / 2.0 - dz);
        return (int) Math.round(crownTo[k] - (crownTo[k] - crownFrom[k]) * far / (reach + 0.5));
    }

    /**
     * How high a crown stands over its sample, exclusive: a cone, drawing in from its stem, as high as it is within
     * {@code half} blocks of it; any other crown its own top.
     */
    static int coneTop(short cone, int from, int to, double half) {
        if (cone == 0) return to;
        double far = Math.max(0.0, Math.hypot((cone >> 10 & 31) - 16, (cone >> 5 & 31) - 16) - half);
        return (int) Math.round(to - (to - from) * Math.min(1.0, far / ((cone & 31) / 4.0 + 0.5)));
    }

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
        o.writeBoolean(bands != null);
        if (bands != null) for (short b : bands) o.writeShort(b);
        for (int k = 0; k < N * N; k++) {
            o.writeFloat(ground[k]);
            o.writeFloat(water[k]);
            o.writeShort(biome[k]);
            o.writeShort(surface[k]);
            o.writeShort(soil[k]);
            o.writeShort(cover[k]);
            o.writeShort(liquid[k]);
            o.writeFloat(riverEdge[k]);
            o.writeFloat(riverBed[k]);
            o.writeFloat(riverWater[k]);
            o.writeByte(raised[k]);
            o.writeShort(crownFrom[k]);
            o.writeShort(crownTo[k]);
            o.writeShort(crownCone[k]);
            o.writeFloat(riverMiddle[k]);
            if (bands != null) o.writeByte(bandShift[k]);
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
        if (in.readBoolean()) {
            t.bands = new short[ClayBands.COUNT];
            for (int i = 0; i < t.bands.length; i++) t.bands[i] = in.readShort();
        }
        for (int k = 0; k < N * N; k++) {
            t.ground[k] = in.readFloat();
            t.water[k] = in.readFloat();
            t.biome[k] = in.readShort();
            t.surface[k] = in.readShort();
            t.soil[k] = in.readShort();
            t.cover[k] = in.readShort();
            t.liquid[k] = in.readShort();
            t.riverEdge[k] = in.readFloat();
            t.riverBed[k] = in.readFloat();
            t.riverWater[k] = in.readFloat();
            t.raised[k] = in.readByte();
            t.crownFrom[k] = in.readShort();
            t.crownTo[k] = in.readShort();
            t.crownCone[k] = in.readShort();
            t.riverMiddle[k] = in.readFloat();
            if (t.bands != null) t.bandShift[k] = in.readByte();
        }
        return t;
    }
}
