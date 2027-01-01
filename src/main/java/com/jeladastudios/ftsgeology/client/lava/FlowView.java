// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.mojang.blaze3d.vertex.VertexBuffer;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * What the client knows of one lava flow: its columns, in tiles of sixteen by sixteen, as the last two snapshots of the
 * flow gave them, and what the client has worked out from them -- which blocks the edge has crossed, and which pixels
 * of those it has reached (client-smooth design section 3.1).
 *
 * <p>A column's values are kept as the packet will carry them: its surface height in sixteenths of a block over the
 * flow's {@link #baseY}, its thickness, crust state and way of running, and its arrival as ticks after the flow's
 * {@link #epoch}. A column that holds {@link #ABSENT} as its top is not part of the flow at all. The server's flows
 * fill them from its field packets ({@link ClientLavaFlows#receive}); the made-up flow ({@link FakeLavaFlow}) as the
 * server would.</p>
 *
 * <p>Three snapshots are kept, not two: heights are drawn {@code nextIn + 2} ticks in the past (design 3.2), and at
 * that lag the moment drawn lies between the two snapshots before the newest for most of each gap. With two, the
 * heights would sit on the older one until the newest came and then run, a stop and go every snapshot.</p>
 */
public final class FlowView {

    /** A column's top when the column is not part of the flow. */
    public static final short ABSENT = Short.MIN_VALUE;
    /** A column's arrival when lava is not expected there. */
    public static final int NOT_EXPECTED = Integer.MAX_VALUE;

    public final int flowId;
    /** The tick the arrivals are counted from. */
    public final long epoch;
    /** The vent, its fountain's height in blocks and the wind over it in tenths of a block a second (round 375). */
    public int ventX, ventZ, ventY, fountain, windX, windZ;
    /** The height the columns' tops are counted from, in blocks. */
    public final int baseY;
    /** The most the noise on the arrival delays a pixel, in ticks: the size of the lobes on the edge. */
    public double noiseAmp;
    /** The ticks of the last three snapshots, oldest first, and how many ticks the next is due after the last. */
    public long olderTick, prevTick, nextTick;
    public int nextIn = 5;
    /** The tick of the last snapshot heard, for the grace a flow keeps without one. */
    public long heardAt;
    /** A flow the client made up itself: never dropped for want of packets. */
    public final boolean fake;
    /** The lava's material, as the packet's header has it: 0 pahoehoe, 1 aa, 2 blocky andesite, 3 under water. */
    public int material;

    public final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();
    /** The seq of the last delta heard, -1 before any; deltas found missing. */
    public int seq = -1;
    public int gaps;

    public FlowView(int flowId, long epoch, int baseY, boolean fake) {
        this.flowId = flowId;
        this.epoch = epoch;
        this.baseY = baseY;
        this.fake = fake;
        this.olderTick = this.prevTick = this.nextTick = this.heardAt = epoch;
    }

    public static long key(int tx, int tz) {
        return ((long) tx << 32) | (tz & 0xFFFFFFFFL);
    }

    /** The tile holding block {@code (x, z)}, made when {@code make} and it is not there yet; else null. */
    public Tile tile(int x, int z, boolean make) {
        int tx = x >> 4, tz = z >> 4;
        long k = key(tx, tz);
        Tile t = tiles.get(k);
        if (t == null && make) {
            t = new Tile(tx, tz);
            tiles.put(k, t);
        }
        return t;
    }

    /** A column's arrival as ticks from now's reckoning ({@link #epoch} counted in), {@link LavaContour#NEVER} where none. */
    public double arrive(int x, int z) {
        Tile t = tile(x, z, false);
        if (t == null) return LavaContour.NEVER;
        int i = (z & 15) << 4 | (x & 15);
        int a = t.next.arrive[i];
        return t.next.top[i] == ABSENT || a == NOT_EXPECTED ? LavaContour.NEVER : a;
    }

    /**
     * Starts a snapshot at {@code tick}: the last one becomes the one before it, and the new one starts as a copy of
     * it, for the snapshot's writer to change the columns that changed. {@link #endSnapshot} after writing.
     */
    public void beginSnapshot(long tick, int nextIn) {
        for (Tile t : tiles.values()) {
            Snapshot old = t.older;
            t.older = t.prev;
            t.prev = t.next;
            t.next = old;
            t.next.copyFrom(t.prev);
        }
        this.olderTick = this.prevTick;
        this.prevTick = this.nextTick;
        this.nextTick = tick;
        this.nextIn = nextIn;
        this.heardAt = tick;
    }

    /**
     * Ends a snapshot: for every block, the least and the most of the nine arrivals its pixels lie between, so that a
     * tick's look at the edge passes over the blocks far ahead of it and far behind it without reading their neighbours.
     * The whole flow over; a message that changed only some tiles uses {@link #endSnapshot(LongSet)}.
     */
    public void endSnapshot() {
        double[] a = new double[9];
        for (Tile t : tiles.values()) refresh(t, a);
    }

    /**
     * Ends a snapshot that changed only the tiles listed (set, made or let go): just they and the tiles round them are
     * worked out again. A block's figures depend only on the newest arrivals of it and its eight neighbours, and
     * {@link #beginSnapshot} carries every other tile's arrivals over as they were, so the rest stay right. This keeps
     * the cost of a message to what it carried, not to the size of the whole flow.
     */
    public void endSnapshot(LongSet touched) {
        double[] a = new double[9];
        LongIterator it = around(touched).iterator();
        while (it.hasNext()) {
            Tile t = tiles.get(it.nextLong());
            if (t != null) refresh(t, a);
        }
    }

    /** The tiles listed and the eight round each, by key. */
    static LongOpenHashSet around(LongSet touched) {
        LongOpenHashSet near = new LongOpenHashSet(touched.size() * 4 + 9);
        LongIterator it = touched.iterator();
        while (it.hasNext()) {
            long k = it.nextLong();
            int tx = (int) (k >> 32), tz = (int) k;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) near.add(key(tx + dx, tz + dz));
            }
        }
        return near;
    }

    /** Works out one tile's least, most and last arrivals round each block afresh ({@code a} is scratch, nine long). */
    private void refresh(Tile t, double[] a) {
        for (int i = 0; i < 256; i++) {
            int x = (t.tx << 4) + (i & 15), z = (t.tz << 4) + (i >> 4);
            if (t.next.top[i] == ABSENT) {
                t.lo[i] = t.hi[i] = t.last[i] = LavaContour.NEVER;
                continue;
            }
            nine(x, z, a);
            double lo = a[0], hi = a[0], last = -LavaContour.NEVER;
            for (int k = 0; k < 9; k++) {
                lo = Math.min(lo, a[k]);
                hi = Math.max(hi, a[k]);
                if (a[k] < LavaContour.NEVER) last = Math.max(last, a[k]);
            }
            t.lo[i] = lo;
            t.hi[i] = hi;
            t.last[i] = last;
        }
    }

    /**
     * Lets go of a tile that holds nothing of the flow any more (the server dropped it, or every column of it left),
     * with its graphics card's buffers, and has the meshes round it built again. On the render thread.
     */
    public void drop(long k) {
        Tile t = tiles.remove(k);
        if (t == null) return;
        t.close();
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Tile n = tiles.get(key(t.tx + dx, t.tz + dz));
                if (n != null) n.meshDirty = true;
            }
        }
    }

    /**
     * The arrivals of block {@code (x, z)} and its eight neighbours, {@code a[(dz + 1) * 3 + dx + 1]}; a neighbour lava
     * will never reach given one past the block's own, so the edge runs on to the block's face
     * ({@link LavaContour#reach}, round 385).
     */
    public void nine(int x, int z, double[] a) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) a[(dz + 1) * 3 + dx + 1] = arrive(x + dx, z + dz);
        }
        LavaContour.reach(a);
    }

    /** Lets go of the graphics card's buffers. On the render thread. */
    public void close() {
        for (Tile t : tiles.values()) t.close();
        tiles.clear();
    }

    /** One snapshot of a tile's 256 columns, index {@code (z & 15) << 4 | (x & 15)}. */
    public static final class Snapshot {
        public final short[] top = new short[256];
        public final byte[] thick = new byte[256];
        public final byte[] crust = new byte[256];
        /** High four bits the way the lava runs (sixteenths of a turn from east), low four its speed class, 0 still. */
        public final byte[] vel = new byte[256];
        public final int[] arrive = new int[256];
        public final byte[] bits = new byte[256];

        Snapshot() {
            clear();
        }

        /** Every column out of the flow. */
        void clear() {
            java.util.Arrays.fill(top, ABSENT);
            java.util.Arrays.fill(thick, (byte) 0);
            java.util.Arrays.fill(crust, (byte) 0);
            java.util.Arrays.fill(vel, (byte) 0);
            java.util.Arrays.fill(arrive, NOT_EXPECTED);
            java.util.Arrays.fill(bits, (byte) 0);
        }

        /** Sets a column. */
        void set(int i, short top, int thick, int crust, int vel, int arrive, int bits) {
            this.top[i] = top;
            this.thick[i] = (byte) thick;
            this.crust[i] = (byte) crust;
            this.vel[i] = (byte) vel;
            this.arrive[i] = arrive;
            this.bits[i] = (byte) bits;
        }

        void copyFrom(Snapshot o) {
            System.arraycopy(o.top, 0, top, 0, 256);
            System.arraycopy(o.thick, 0, thick, 0, 256);
            System.arraycopy(o.crust, 0, crust, 0, 256);
            System.arraycopy(o.vel, 0, vel, 0, 256);
            System.arraycopy(o.arrive, 0, arrive, 0, 256);
            System.arraycopy(o.bits, 0, bits, 0, 256);
        }
    }

    /** Sixteen by sixteen columns of a flow, what the edge has done in them, and their mesh. */
    public static final class Tile {
        public final int tx, tz;
        public Snapshot older = new Snapshot(), prev = new Snapshot(), next = new Snapshot();
        /** Each block against the edge: {@link LavaContour#OUTSIDE}, {@code CROSSING} or {@code INSIDE}. */
        public final byte[] state = new byte[256];
        /** For a block the edge crosses, the pixels already inside, 256 bits; null otherwise. */
        public final long[][] latch = new long[256][];
        /** For a block the edge crosses, the noise of its pixels, made once when the edge first comes to it. */
        public final float[][] noise = new float[256][];
        /** The least and the most arrival round each block (see {@link FlowView#endSnapshot}). */
        public final double[] lo = new double[256], hi = new double[256];
        /**
         * The latest of the nine arrivals that are expected at all: once now is past it and the noise, no pixel of the
         * block can come in any more (the front stopped short of it), and it is not looked at again.
         */
        public final double[] last = new double[256];
        /** Whether a pixel or a sixteenth of height has changed since the mesh was built. */
        public boolean meshDirty = true;
        /** The drawn tops in sixteenths at the last build, to tell when a height has stepped. */
        public final short[] builtTop = new short[256];
        /**
         * The sides (bit {@code 1 << side}, {@link LavaSheet#WEST} to {@link LavaSheet#SOUTH}) over which each column
         * has poured down a step as a lava fall (round 375): kept while the tile lives, so that the face of the fall
         * stays as a drape that crusts over once the lava has stopped running.
         */
        public final byte[] poured = new byte[256];
        /**
         * What the last build found of each column's top molten block ({@link BlockAgree}, round 385): a packed block,
         * {@link BlockAgree#NONE} or {@link BlockAgree#UNKNOWN}; and whether a molten block has ever been found there
         * while the tile has been held.
         */
        public final int[] blockCode = new int[256];
        public final boolean[] blockSeen = new boolean[256];
        /** Each column's glow level ({@link LavaGlow#level}) at the last build, to tell when its colour has stepped. */
        public final byte[] builtTint = new byte[256];
        /** Which band of detail the mesh was built for: 0 every pixel, 1 quarter blocks, 2 half blocks; -1 not built. */
        public int band = -1;
        /** The mesh, its quads, and the height its vertices are counted from. */
        public VertexBuffer buffer;
        public int quads;
        /** The crust's mesh and its quads (client-smooth design 3.3, layer 2). */
        public VertexBuffer crustBuffer;
        public int crustQuads;
        /** The crust frame and the channel's moved picture of each column at the last build, -1 none. */
        public final byte[] builtFrame = new byte[256];
        public final short[] builtShift = new short[256];
        /**
         * How each column's crust picture moved at the last build: -1 not at all, else the key of its moving cell
         * ({@link CrustScroll#key}), with {@link CrustScroll#NO_CELL} set where it got none and was moved in its texture
         * coordinates instead.
         */
        public final short[] builtKey = new short[256];
        /** The moving cells the built crust draws from, each once, and how many: held while the crust is. */
        public int[] cells = new int[8];
        public int cellCount;
        /**
         * The crust's shape as the last full build left it, for building the crust alone while the sheet stands; null
         * before the first build and once the meshes are let go.
         */
        public CrustCache crustCache;
        public float meshY;
        public float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;

        Tile(int tx, int tz) {
            this.tx = tx;
            this.tz = tz;
            java.util.Arrays.fill(builtTop, ABSENT);
            java.util.Arrays.fill(builtFrame, (byte) -1);
            java.util.Arrays.fill(builtKey, (short) -1);
            java.util.Arrays.fill(blockCode, BlockAgree.UNKNOWN);
            java.util.Arrays.fill(lo, LavaContour.NEVER);
            java.util.Arrays.fill(hi, LavaContour.NEVER);
            java.util.Arrays.fill(last, LavaContour.NEVER);
        }

        /** Whether no column of the tile is in the flow as the newest snapshot has it. */
        public boolean empty() {
            for (int i = 0; i < 256; i++) if (next.top[i] != ABSENT) return false;
            return true;
        }

        public void close() {
            if (buffer != null) buffer.close();
            buffer = null;
            quads = 0;
            if (crustBuffer != null) crustBuffer.close();
            crustBuffer = null;
            crustQuads = 0;
            crustCache = null;
            cellCount = 0;
        }
    }
}
