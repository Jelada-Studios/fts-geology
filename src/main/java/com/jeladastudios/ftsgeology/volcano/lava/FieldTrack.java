// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * The server's side of a flow's field (client-smooth design section 2.3): what each column of the flow should show the
 * client now, what it was last sent, and the messages that carry the difference. Nothing of the game in it.
 *
 * <p>Each snapshot the driver calls {@link #begin}, {@link #put} for every column of the field (the flow's live
 * columns and the ring ahead of its front), then {@link #delta}: the columns whose values moved by at least a step
 * since they were last sent go out with their new values, and those not put again go out as left. A column is
 * compared with what it was last <i>sent</i>, not with the last snapshot, so a slow drift goes out once it adds up to a
 * step. The same delta goes to every player watching; server cost is per flow, not per player.</p>
 *
 * <p>A keyframe is the sent state of whole tiles, in parts of at most a given size ({@link #keyPart}). Each part is
 * built from the sent state as it is when the part goes, so that parts spread over several ticks agree with the
 * deltas sent between them.</p>
 */
public final class FieldTrack {

    /** Crust steps under which a column is not sent again for its crust alone (4 of 255, the design's step). */
    public static final int CRUST_STEP = 4;

    public final int flowId;
    /** Block coordinates of tile (0, 0), multiples of 16, and the height the tops are counted from. */
    public final int originX, originZ, baseY;
    private final int originTx, originTz;
    private int seq = -1;
    /** Header values the driver keeps up to date. */
    public int material, toeLength, lobe;

    /** Keyed by primitive longs: a snapshot puts every live column (round 340). */
    private final Long2ObjectOpenHashMap<T> tiles = new Long2ObjectOpenHashMap<>();
    /** The tile the last column was put in: a snapshot visits the columns tile by tile. */
    private T lastPut;
    /** Counts for the status line: columns sent in deltas, and bytes of all messages built. */
    public long columnsSent, bytesBuilt;

    private static final class T {
        final int tx, tz;
        final boolean[] cur = new boolean[256], sent = new boolean[256];
        final short[] top = new short[256], sTop = new short[256];
        final byte[] thick = new byte[256], sThick = new byte[256], crust = new byte[256], sCrust = new byte[256],
                vel = new byte[256], sVel = new byte[256], bits = new byte[256], sBits = new byte[256];
        final long[] arrive = new long[256], sArrive = new long[256];
        int nSent;

        T(int tx, int tz) {
            this.tx = tx;
            this.tz = tz;
        }
    }

    public FieldTrack(int flowId, int originX, int originZ, int baseY) {
        this.flowId = flowId;
        this.originX = Math.floorDiv(originX, 16) * 16;
        this.originZ = Math.floorDiv(originZ, 16) * 16;
        this.originTx = this.originX >> 4;
        this.originTz = this.originZ >> 4;
        this.baseY = baseY;
    }

    public static long key(int tx, int tz) {
        return ((long) tx << 32) | (tz & 0xFFFFFFFFL);
    }

    /** Whether a tile lies within the reach of the message's signed byte tile index. */
    public boolean inReach(int x, int z) {
        int dx = (x >> 4) - originTx, dz = (z >> 4) - originTz;
        return dx >= -128 && dx <= 127 && dz >= -128 && dz <= 127;
    }

    /** The seq of the last delta, -1 before the first. */
    public int seq() {
        return seq;
    }

    /** Starts a snapshot: no column is in it until it is put. */
    public void begin() {
        for (T t : tiles.values()) java.util.Arrays.fill(t.cur, false);
        lastPut = null;
    }

    /** A column of the field as it should be shown now; {@code arrive} in absolute ticks. */
    public void put(int x, int z, short top, int thick, int crust, int vel, long arrive, int bits) {
        if (!inReach(x, z)) return;
        int tx = x >> 4, tz = z >> 4;
        long k = key(tx, tz);
        T t = lastPut != null && lastPut.tx == tx && lastPut.tz == tz ? lastPut : tiles.get(k);
        if (t == null) {
            t = new T(tx, tz);
            tiles.put(k, t);
        }
        lastPut = t;
        int i = (z & 15) << 4 | (x & 15);
        t.cur[i] = true;
        t.top[i] = top == LavaField.ABSENT ? (short) (LavaField.ABSENT + 1) : top;
        t.thick[i] = (byte) thick;
        t.crust[i] = (byte) crust;
        t.vel[i] = (byte) vel;
        t.arrive[i] = arrive;
        t.bits[i] = (byte) bits;
    }

    /** The vent, its fountain and the wind over it, as {@link LavaField} carries them (round 375); set by the driver. */
    public int ventX, ventZ, ventY, fountain, windX, windZ;

    private LavaField header(long tick, int nextIn, int flags) {
        LavaField f = new LavaField();
        f.flowId = flowId;
        f.seq = Math.max(0, seq);
        f.tick = tick;
        f.nextIn = Math.max(1, Math.min(255, nextIn));
        f.flags = flags;
        f.material = material;
        f.toeLength = toeLength;
        f.originX = originX;
        f.originZ = originZ;
        f.baseY = baseY;
        f.lobe = Math.max(0, Math.min(0xFFFF, lobe));
        f.ventX = ventX;
        f.ventZ = ventZ;
        f.ventY = ventY;
        f.fountain = Math.max(0, Math.min(255, fountain));
        f.windX = Math.max(-127, Math.min(127, windX));
        f.windZ = Math.max(-127, Math.min(127, windZ));
        return f;
    }

    /**
     * A message for one client only, that the flow is no longer sent to him: it carries the {@link LavaField#DONE}
     * flag and no tiles, so he lets the flow's store go as he would at its end. The sent state is left as it is.
     */
    public LavaField forget(long tick) {
        return header(tick, 1, LavaField.DONE);
    }

    /** Whether a column's value now differs from what was sent by at least a step. */
    private static boolean changed(T t, int i) {
        if (!t.sent[i]) return true;
        if (t.top[i] != t.sTop[i] || t.thick[i] != t.sThick[i] || t.vel[i] != t.sVel[i] || t.bits[i] != t.sBits[i]
                || t.arrive[i] != t.sArrive[i]) return true;
        int c = t.crust[i] & 0xFF, s = t.sCrust[i] & 0xFF;
        if (c == s) return false;
        return Math.abs(c - s) >= CRUST_STEP || c == 0 || c == 255;
    }

    /**
     * Ends a snapshot: the delta against what was last sent (seq one on), and the sent state brought up to it. An
     * empty delta still goes out, as the clock's beat: it tells the client the flow is alive and when the next is due.
     */
    public LavaField delta(long tick, int nextIn, int flags) {
        seq = LavaField.nextSeq(seq);
        LavaField f = header(tick, nextIn, flags & ~LavaField.KEYFRAME);
        java.util.Iterator<T> it = tiles.values().iterator();
        while (it.hasNext()) {
            T t = it.next();
            LavaField.TileRec rec = null;
            int present = 0;
            for (int i = 0; i < 256; i++) {
                if (t.cur[i]) {
                    present++;
                    if (!changed(t, i)) continue;
                    if (rec == null) rec = new LavaField.TileRec(t.tx - originTx, t.tz - originTz, 0);
                    rec.add(i, t.top[i], t.thick[i] & 0xFF, t.crust[i] & 0xFF, t.vel[i] & 0xFF, t.arrive[i], t.bits[i] & 0xFF);
                    if (!t.sent[i]) t.nSent++;
                    t.sent[i] = true;
                    t.sTop[i] = t.top[i];
                    t.sThick[i] = t.thick[i];
                    t.sCrust[i] = t.crust[i];
                    t.sVel[i] = t.vel[i];
                    t.sArrive[i] = t.arrive[i];
                    t.sBits[i] = t.bits[i];
                } else if (t.sent[i]) {
                    if (rec == null) rec = new LavaField.TileRec(t.tx - originTx, t.tz - originTz, 0);
                    rec.add(i, LavaField.ABSENT, 0, 0, 0, LavaField.NOT_EXPECTED, 0);
                    t.sent[i] = false;
                    t.nSent--;
                }
            }
            if (rec != null) {
                f.tiles.add(rec);
                columnsSent += rec.n;
            }
            if (present == 0 && t.nSent == 0) {
                it.remove();
                if (t == lastPut) lastPut = null;
            }
        }
        bytesBuilt += f.headerSize();
        for (LavaField.TileRec r : f.tiles) bytesBuilt += r.size();
        return f;
    }

    /** The tiles holding sent columns now, for a keyframe's stream of parts. */
    public long[] tileKeys() {
        long[] out = new long[tiles.size()];
        int n = 0;
        for (Long2ObjectMap.Entry<T> e : tiles.long2ObjectEntrySet()) if (e.getValue().nSent > 0) out[n++] = e.getLongKey();
        return java.util.Arrays.copyOf(out, n);
    }

    /** A keyframe in the making: the tiles still to go and the part count so far. */
    public static final class KeyStream {
        final long[] keys;
        int at, part;

        public KeyStream(long[] keys) {
            this.keys = keys;
        }

        public boolean done() {
            return at >= keys.length;
        }

        public int left() {
            return keys.length - at;
        }
    }

    /**
     * The next part of a keyframe: whole tiles from the stream, as they were last sent, while the message stays under
     * {@code maxBytes} (one tile at the least). A tile that has left the flow since the stream began goes as removed.
     * The last part has {@code parts = part + 1}; the others 0, for more follow.
     */
    public LavaField keyPart(KeyStream s, long tick, int nextIn, int maxBytes) {
        LavaField f = header(tick, nextIn, LavaField.KEYFRAME);
        f.part = Math.min(255, s.part++);
        f.parts = 0;
        int size = f.headerSize() + 2;
        while (!s.done()) {
            long k = s.keys[s.at];
            T t = tiles.get(k);
            LavaField.TileRec rec;
            int tx = (int) (k >> 32), tz = (int) k;
            if (t == null || t.nSent == 0) {
                rec = new LavaField.TileRec(tx - originTx, tz - originTz, LavaField.TILE_REMOVED);
            } else {
                rec = new LavaField.TileRec(tx - originTx, tz - originTz, LavaField.TILE_WHOLE);
                for (int i = 0; i < 256; i++) {
                    if (!t.sent[i]) continue;
                    rec.add(i, t.sTop[i], t.sThick[i] & 0xFF, t.sCrust[i] & 0xFF, t.sVel[i] & 0xFF, t.sArrive[i], t.sBits[i] & 0xFF);
                }
            }
            int add = rec.size();
            if (!f.tiles.isEmpty() && size + add > maxBytes) break;
            f.tiles.add(rec);
            size += add;
            s.at++;
        }
        if (s.done()) f.parts = Math.min(255, f.part + 1);
        bytesBuilt += size;
        return f;
    }

    /** Columns sent and held now. */
    public int columns() {
        int n = 0;
        for (T t : tiles.values()) n += t.nSent;
        return n;
    }
}
