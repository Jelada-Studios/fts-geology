// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import java.util.ArrayList;
import java.util.List;

/**
 * One message of a lava flow's field to the client (client-smooth design section 2.3, trimmed to what the mesh draws
 * today), as plain values, and its bytes. Nothing of the game is in here: the packet only carries {@link #encode}'s
 * bytes, and both ends and the tests share this one format.
 *
 * <p>A message is a snapshot of the flow at {@link #tick}, either a <b>delta</b> (the columns that changed since the
 * last snapshot, with their whole new values) or one part of a <b>keyframe</b> (whole tiles, each replacing what the
 * client held of it). A column whose top is {@link #ABSENT} has left the flow. Because a delta carries values and not
 * differences, a delta applied to a tile the client has not been sent yet only fills in what it carries; the keyframe
 * part for that tile, built from the server's state when it is sent, puts the rest right.</p>
 *
 * <pre>
 * varint flowId, short seq, varlong tick, byte nextIn, byte flags, byte material, byte toeLength,
 * varint zigzag originX, originZ (multiples of 16), short baseY, short lobe (ticks), byte part, byte parts,
 * varint tileCount, then for each tile:
 *   byte tx, tz (signed tile index from the origin), byte tileFlags, varint columnCount, then for each column:
 *     byte index ((z &amp; 15) &lt;&lt; 4 | (x &amp; 15)), short top (1/16 block over baseY; ABSENT: left, nothing follows),
 *     byte thick (1/16 block, 0..255), byte crust (0 molten .. 255 set), byte vel (direction &lt;&lt; 4 | speed class),
 *     short arrive (ticks after this snapshot; -32768 long ago, 32767 not expected), byte bits
 * </pre>
 *
 * <p>Left out of the design's packet for now: the front points, the events and {@code setIn}; added here: the
 * {@code lobe} (how many ticks the edge's noise may hold a pixel back, from the front's pace) and the part count of a
 * split keyframe.</p>
 */
public final class LavaField {

    /** {@link #flags}: a keyframe part; the flow is done (the client lets it go); far summary; draining. */
    public static final int KEYFRAME = 1, DONE = 2, FAR = 4, DRAIN = 8;
    /** A tile's flags: it has left the flow; it is sent whole (the client clears it first). */
    public static final int TILE_REMOVED = 1, TILE_WHOLE = 2;
    /** A column's top when it has left the flow. */
    public static final short ABSENT = Short.MIN_VALUE;
    /** An arrival lava is not expected at, as an absolute tick. */
    public static final long NOT_EXPECTED = Long.MAX_VALUE;
    /** The relative arrivals that stand for long ago and for not expected. */
    public static final short REL_LONG_AGO = Short.MIN_VALUE, REL_NOT_EXPECTED = Short.MAX_VALUE;
    /** Bytes a column takes in a message, and a column that has left. */
    public static final int COLUMN_BYTES = 9, GONE_BYTES = 3;

    public int flowId;
    /** Wraps at 16 bits; one more for each delta, a keyframe's parts carry the last delta's. */
    public int seq;
    public long tick;
    public int nextIn = 5;
    public int flags;
    public int material;
    public int toeLength;
    public int originX, originZ;
    public int baseY;
    public int lobe;
    public int part, parts = 1;
    /**
     * The vent (round 375): where it is and the top of its lava, the height of its fountain in blocks (0 when it pours
     * no more), and the wind over it in tenths of a block a second, for the client's fountain, soot and steam.
     */
    public int ventX, ventZ, ventY, fountain, windX, windZ;
    public final List<TileRec> tiles = new ArrayList<>();

    /** The columns of one tile in a message. */
    public static final class TileRec {
        public int tx, tz, flags;
        public int n;
        public byte[] index = new byte[16];
        public short[] top = new short[16];
        public byte[] thick = new byte[16], crust = new byte[16], vel = new byte[16], bits = new byte[16];
        /** Absolute ticks, {@link #NOT_EXPECTED} where none is. */
        public long[] arrive = new long[16];

        public TileRec(int tx, int tz, int flags) {
            this.tx = tx;
            this.tz = tz;
            this.flags = flags;
        }

        private void grow() {
            int m = Math.min(256, index.length * 2);
            index = java.util.Arrays.copyOf(index, m);
            top = java.util.Arrays.copyOf(top, m);
            thick = java.util.Arrays.copyOf(thick, m);
            crust = java.util.Arrays.copyOf(crust, m);
            vel = java.util.Arrays.copyOf(vel, m);
            bits = java.util.Arrays.copyOf(bits, m);
            arrive = java.util.Arrays.copyOf(arrive, m);
        }

        /** Adds a column; {@code top == ABSENT} for one that has left (its other values are not sent). */
        public void add(int i, short top, int thick, int crust, int vel, long arrive, int bits) {
            if (n == index.length) grow();
            index[n] = (byte) i;
            this.top[n] = top;
            this.thick[n] = (byte) thick;
            this.crust[n] = (byte) crust;
            this.vel[n] = (byte) vel;
            this.arrive[n] = arrive;
            this.bits[n] = (byte) bits;
            n++;
        }

        /** Bytes this tile takes in a message. */
        public int size() {
            int s = 3 + varIntSize(n);
            for (int k = 0; k < n; k++) s += top[k] == ABSENT ? GONE_BYTES : COLUMN_BYTES;
            return s;
        }
    }

    public boolean keyframe() {
        return (flags & KEYFRAME) != 0;
    }

    /** Bytes the header takes, near enough (the varints at their size now). */
    public int headerSize() {
        return varIntSize(flowId) + 2 + varLongSize(tick) + 4 + varIntSize(FieldWire.zigzag(originX))
                + varIntSize(FieldWire.zigzag(originZ)) + 2 + 2 + 2 + varIntSize(FieldWire.zigzag(ventX))
                + varIntSize(FieldWire.zigzag(ventZ)) + 2 + 3 + varIntSize(tiles.size());
    }

    public static int varIntSize(int v) {
        int n = 1;
        while ((v & ~0x7F) != 0) {
            v >>>= 7;
            n++;
        }
        return n;
    }

    public static int varLongSize(long v) {
        int n = 1;
        while ((v & ~0x7FL) != 0) {
            v >>>= 7;
            n++;
        }
        return n;
    }

    // === Arrivals and seq ==================================================

    /** An absolute arrival as ticks after a snapshot, held to a short. */
    public static short relArrive(long arrive, long tick) {
        if (arrive == NOT_EXPECTED) return REL_NOT_EXPECTED;
        long d = arrive - tick;
        if (d <= REL_LONG_AGO) return REL_LONG_AGO;
        if (d >= REL_NOT_EXPECTED) return REL_NOT_EXPECTED - 1;
        return (short) d;
    }

    /** The absolute arrival a relative one stands for; long ago is the farthest back a short reaches. */
    public static long absArrive(short rel, long tick) {
        if (rel == REL_NOT_EXPECTED) return NOT_EXPECTED;
        return tick + rel;
    }

    /** The seq after {@code s}. */
    public static int nextSeq(int s) {
        return (s + 1) & 0xFFFF;
    }

    /**
     * How many deltas were missed between the last seq heard and this one: 0 when this is the next one, negative when
     * it is the same or an older one (half the circle back counts as old).
     */
    public static int missed(int last, int got) {
        int d = (got - last) & 0xFFFF;
        if (d == 0 || d >= 0x8000) return d == 0 ? -1 : d - 0x10000 - 1;
        return d - 1;
    }

    /** The speed class of the packet's {@code vel}: k for 2^(k - 8) blocks a second, 1..15; 0 still. */
    public static int speedClass(double blocksPerSecond) {
        if (!(blocksPerSecond > 0x1.0p-9)) return 0;
        int k = (int) Math.round(Math.log(blocksPerSecond) / Math.log(2.0)) + 8;
        return Math.max(1, Math.min(15, k));
    }

    // === Bytes =============================================================

    public byte[] encode() {
        FieldWire w = new FieldWire();
        w.writeVarInt(flowId).writeShort(seq).writeVarLong(tick).writeByte(nextIn).writeByte(flags).writeByte(material)
                .writeByte(toeLength).writeVarInt(FieldWire.zigzag(originX)).writeVarInt(FieldWire.zigzag(originZ))
                .writeShort(baseY).writeShort(lobe).writeByte(part).writeByte(parts)
                .writeVarInt(FieldWire.zigzag(ventX)).writeVarInt(FieldWire.zigzag(ventZ)).writeShort(ventY)
                .writeByte(fountain).writeByte(windX).writeByte(windZ).writeVarInt(tiles.size());
        for (TileRec t : tiles) {
            w.writeByte(t.tx).writeByte(t.tz).writeByte(t.flags).writeVarInt(t.n);
            for (int k = 0; k < t.n; k++) {
                w.writeByte(t.index[k]).writeShort(t.top[k]);
                if (t.top[k] == ABSENT) continue;
                w.writeByte(t.thick[k]).writeByte(t.crust[k]).writeByte(t.vel[k]).writeShort(relArrive(t.arrive[k], tick))
                        .writeByte(t.bits[k]);
            }
        }
        return w.bytes();
    }

    public static LavaField decode(byte[] data) {
        FieldWire r = new FieldWire(data);
        LavaField f = new LavaField();
        f.flowId = r.readVarInt();
        f.seq = r.readShort() & 0xFFFF;
        f.tick = r.readVarLong();
        f.nextIn = r.readUByte();
        f.flags = r.readUByte();
        f.material = r.readUByte();
        f.toeLength = r.readUByte();
        f.originX = FieldWire.unzigzag(r.readVarInt());
        f.originZ = FieldWire.unzigzag(r.readVarInt());
        f.baseY = r.readShort();
        f.lobe = r.readShort() & 0xFFFF;
        f.part = r.readUByte();
        f.parts = r.readUByte();
        f.ventX = FieldWire.unzigzag(r.readVarInt());
        f.ventZ = FieldWire.unzigzag(r.readVarInt());
        f.ventY = r.readShort();
        f.fountain = r.readUByte();
        f.windX = r.readByte();
        f.windZ = r.readByte();
        int tiles = r.readVarInt();
        if (tiles < 0 || tiles > 65536) throw new IllegalArgumentException("tile count " + tiles);
        for (int k = 0; k < tiles; k++) {
            TileRec t = new TileRec(r.readByte(), r.readByte(), r.readUByte());
            int n = r.readVarInt();
            if (n < 0 || n > 256) throw new IllegalArgumentException("column count " + n);
            for (int c = 0; c < n; c++) {
                int i = r.readUByte();
                short top = r.readShort();
                if (top == ABSENT) {
                    t.add(i, ABSENT, 0, 0, 0, NOT_EXPECTED, 0);
                    continue;
                }
                int thick = r.readUByte(), crust = r.readUByte(), vel = r.readUByte();
                long arrive = absArrive(r.readShort(), f.tick);
                t.add(i, top, thick, crust, vel, arrive, r.readUByte());
            }
            f.tiles.add(t);
        }
        return f;
    }
}
