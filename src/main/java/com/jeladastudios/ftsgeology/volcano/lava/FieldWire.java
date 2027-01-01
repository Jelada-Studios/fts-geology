// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import java.util.Arrays;

/**
 * The bytes of a lava field message (client-smooth design section 2.3), written and read with nothing of the game in
 * them, so that the format can be tested on its own: bytes, big-endian shorts, and the game's own variable-length
 * integers (seven bits a byte, low bits first, as {@code FriendlyByteBuf.writeVarInt} has them), with zigzag for the
 * signed ones, so that a small negative number takes a byte as a small positive one does.
 */
public final class FieldWire {

    private byte[] buf;
    private int pos;

    /** A writer, empty. */
    public FieldWire() {
        this.buf = new byte[256];
    }

    /** A reader over {@code data}. */
    public FieldWire(byte[] data) {
        this.buf = data;
    }

    public int position() {
        return pos;
    }

    /** What has been written, as its own array. */
    public byte[] bytes() {
        return Arrays.copyOf(buf, pos);
    }

    /** Whether a reader has bytes left. */
    public boolean more() {
        return pos < buf.length;
    }

    private void room(int n) {
        if (pos + n > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, pos + n));
    }

    // === Zigzag ============================================================

    /** A signed number folded onto the unsigned ones: 0, -1, 1, -2, 2 ... become 0, 1, 2, 3, 4 ... */
    public static int zigzag(int v) {
        return (v << 1) ^ (v >> 31);
    }

    public static int unzigzag(int v) {
        return (v >>> 1) ^ -(v & 1);
    }

    public static long zigzag(long v) {
        return (v << 1) ^ (v >> 63);
    }

    public static long unzigzag(long v) {
        return (v >>> 1) ^ -(v & 1);
    }

    // === Writing ===========================================================

    public FieldWire writeByte(int v) {
        room(1);
        buf[pos++] = (byte) v;
        return this;
    }

    public FieldWire writeShort(int v) {
        room(2);
        buf[pos++] = (byte) (v >> 8);
        buf[pos++] = (byte) v;
        return this;
    }

    public FieldWire writeVarInt(int v) {
        room(5);
        while ((v & ~0x7F) != 0) {
            buf[pos++] = (byte) ((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        buf[pos++] = (byte) v;
        return this;
    }

    public FieldWire writeVarLong(long v) {
        room(10);
        while ((v & ~0x7FL) != 0) {
            buf[pos++] = (byte) ((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        buf[pos++] = (byte) v;
        return this;
    }

    // === Reading ===========================================================

    private void need(int n) {
        if (pos + n > buf.length) throw new IllegalArgumentException("lava field message cut short at " + pos);
    }

    public int readByte() {
        need(1);
        return buf[pos++];
    }

    public int readUByte() {
        return readByte() & 0xFF;
    }

    public short readShort() {
        need(2);
        int v = (buf[pos] & 0xFF) << 8 | (buf[pos + 1] & 0xFF);
        pos += 2;
        return (short) v;
    }

    public int readVarInt() {
        int v = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = readByte();
            v |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return v;
        }
        throw new IllegalArgumentException("varint too long");
    }

    public long readVarLong() {
        long v = 0;
        for (int shift = 0; shift < 70; shift += 7) {
            int b = readByte();
            v |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return v;
        }
        throw new IllegalArgumentException("varlong too long");
    }
}
