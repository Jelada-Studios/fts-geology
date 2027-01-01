// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** The lava field messages to the client: their bytes, their deltas and keyframes (round 306, client-smooth 2.3). */
class LavaFieldTest {

    // === Bytes =============================================================

    @Test
    void zigzagFoldsSmallSignedNumbersOntoSmallOnes() {
        assertEquals(0, FieldWire.zigzag(0));
        assertEquals(1, FieldWire.zigzag(-1));
        assertEquals(2, FieldWire.zigzag(1));
        assertEquals(3, FieldWire.zigzag(-2));
        for (int v : new int[]{0, 1, -1, 63, -64, 1 << 20, -(1 << 20), Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            assertEquals(v, FieldWire.unzigzag(FieldWire.zigzag(v)));
        }
        for (long v : new long[]{0L, -1L, 1L << 40, -(1L << 40), Long.MAX_VALUE, Long.MIN_VALUE}) {
            assertEquals(v, FieldWire.unzigzag(FieldWire.zigzag(v)));
        }
    }

    @Test
    void varintsAndShortsComeBackAsWritten() {
        FieldWire w = new FieldWire();
        int[] ints = {0, 1, 127, 128, 300, 1 << 21, -1, Integer.MIN_VALUE};
        long[] longs = {0L, 127L, 128L, 24000L * 72000L, -1L, Long.MAX_VALUE};
        for (int v : ints) w.writeVarInt(v);
        for (long v : longs) w.writeVarLong(v);
        w.writeShort(-32768).writeShort(32767).writeShort(-5).writeByte(200);
        FieldWire r = new FieldWire(w.bytes());
        for (int v : ints) assertEquals(v, r.readVarInt());
        for (long v : longs) assertEquals(v, r.readVarLong());
        assertEquals(-32768, r.readShort());
        assertEquals(32767, r.readShort());
        assertEquals(-5, r.readShort());
        assertEquals(200, r.readUByte());
        assertFalse(r.more());
        assertEquals(1, LavaField.varIntSize(127));
        assertEquals(2, LavaField.varIntSize(128));
        assertEquals(5, LavaField.varIntSize(-1));
    }

    @Test
    void aMessageComesBackAsItWasSent() {
        LavaField f = new LavaField();
        f.flowId = 7;
        f.seq = 65535;
        f.tick = 123456789L;
        f.nextIn = 5;
        f.flags = LavaField.KEYFRAME;
        f.material = 1;
        f.toeLength = 80;
        f.originX = -8720;
        f.originZ = 2048;
        f.baseY = -12;
        f.lobe = 35;
        f.part = 3;
        f.parts = 4;
        f.ventX = -8700;
        f.ventZ = 2100;
        f.ventY = 312;
        f.fountain = 36;
        f.windX = -40;
        f.windZ = 127;
        LavaField.TileRec a = new LavaField.TileRec(-3, 127, LavaField.TILE_WHOLE);
        a.add(0, (short) 40, 40, 0, 0x28, f.tick - 600, 1 << 3);
        a.add(255, (short) -300, 255, 255, 0xF1, f.tick + 12, 1 << 4);
        a.add(17, LavaField.ABSENT, 9, 9, 9, 99, 9);
        a.add(18, (short) 1, 0, 0, 0, LavaField.NOT_EXPECTED, 0);
        a.add(19, (short) 1, 0, 0, 0, f.tick - 100000, 0);
        a.add(20, (short) 1, 0, 0, 0, f.tick + 100000, 0);
        LavaField.TileRec b = new LavaField.TileRec(-128, -128, LavaField.TILE_REMOVED);
        f.tiles.add(a);
        f.tiles.add(b);
        byte[] bytes = f.encode();
        int expected = f.headerSize();
        for (LavaField.TileRec r : f.tiles) expected += r.size();
        assertEquals(expected, bytes.length);

        LavaField g = LavaField.decode(bytes);
        assertEquals(7, g.flowId);
        assertEquals(65535, g.seq);
        assertEquals(123456789L, g.tick);
        assertEquals(5, g.nextIn);
        assertTrue(g.keyframe());
        assertEquals(1, g.material);
        assertEquals(80, g.toeLength);
        assertEquals(-8720, g.originX);
        assertEquals(2048, g.originZ);
        assertEquals(-12, g.baseY);
        assertEquals(35, g.lobe);
        assertEquals(-8700, g.ventX);
        assertEquals(2100, g.ventZ);
        assertEquals(312, g.ventY);
        assertEquals(36, g.fountain);
        assertEquals(-40, g.windX);
        assertEquals(127, g.windZ);
        assertEquals(3, g.part);
        assertEquals(4, g.parts);
        assertEquals(2, g.tiles.size());
        LavaField.TileRec c = g.tiles.get(0);
        assertEquals(-3, c.tx);
        assertEquals(127, c.tz);
        assertEquals(LavaField.TILE_WHOLE, c.flags);
        assertEquals(6, c.n);
        assertEquals(0, c.index[0] & 0xFF);
        assertEquals(40, c.top[0]);
        assertEquals(40, c.thick[0] & 0xFF);
        assertEquals(0x28, c.vel[0] & 0xFF);
        assertEquals(f.tick - 600, c.arrive[0]);
        assertEquals(1 << 3, c.bits[0]);
        assertEquals(255, c.index[1] & 0xFF);
        assertEquals(-300, c.top[1]);
        assertEquals(255, c.thick[1] & 0xFF);
        assertEquals(255, c.crust[1] & 0xFF);
        assertEquals(0xF1, c.vel[1] & 0xFF);
        assertEquals(f.tick + 12, c.arrive[1]);
        // A column that left carries nothing more.
        assertEquals(LavaField.ABSENT, c.top[2]);
        assertEquals(LavaField.NOT_EXPECTED, c.arrive[2]);
        assertEquals(LavaField.NOT_EXPECTED, c.arrive[3]);
        // Long ago is as far back as a short goes; far ahead is held short of "not expected".
        assertEquals(f.tick - 32768, c.arrive[4]);
        assertEquals(f.tick + 32766, c.arrive[5]);
        assertEquals(-128, g.tiles.get(1).tx);
        assertEquals(LavaField.TILE_REMOVED, g.tiles.get(1).flags);
        assertEquals(0, g.tiles.get(1).n);
    }

    @Test
    void aCutShortMessageIsRefused() {
        LavaField f = new LavaField();
        LavaField.TileRec a = new LavaField.TileRec(0, 0, 0);
        a.add(1, (short) 5, 5, 5, 5, 5, 5);
        f.tiles.add(a);
        byte[] bytes = f.encode();
        assertThrows(IllegalArgumentException.class, () -> LavaField.decode(java.util.Arrays.copyOf(bytes, bytes.length - 2)));
    }

    @Test
    void seqWrapsAndGapsAreCountedAcrossTheWrap() {
        assertEquals(0, LavaField.nextSeq(65535));
        assertEquals(0, LavaField.missed(65535, 0));
        assertEquals(0, LavaField.missed(10, 11));
        assertEquals(2, LavaField.missed(65534, 1));
        assertTrue(LavaField.missed(5, 5) < 0);
        assertTrue(LavaField.missed(5, 4) < 0);
        assertTrue(LavaField.missed(1, 65535) < 0);
    }

    // === Deltas and keyframes ==============================================

    /** What a client holds: column key to its values, as the messages left them. */
    private static final class Held {
        final Map<Long, long[]> cols = new HashMap<>();

        void apply(LavaField f) {
            int otx = f.originX >> 4, otz = f.originZ >> 4;
            for (LavaField.TileRec r : f.tiles) {
                int tx = otx + r.tx, tz = otz + r.tz;
                if ((r.flags & (LavaField.TILE_WHOLE | LavaField.TILE_REMOVED)) != 0) {
                    cols.keySet().removeIf(k -> ((int) (k >> 32)) >> 4 == tx && ((int) (long) k) >> 4 == tz);
                }
                for (int k = 0; k < r.n; k++) {
                    int i = r.index[k] & 0xFF;
                    int x = (tx << 4) + (i & 15), z = (tz << 4) + (i >> 4);
                    long key = FieldTrack.key(x, z);
                    if (r.top[k] == LavaField.ABSENT) cols.remove(key);
                    else cols.put(key, new long[]{r.top[k], r.thick[k] & 0xFF, r.crust[k] & 0xFF, r.vel[k] & 0xFF, r.arrive[k], r.bits[k] & 0xFF});
                }
            }
        }
    }

    @Test
    void aDeltaCarriesOnlyWhatMovedByAStep() {
        FieldTrack t = new FieldTrack(1, 100, 200, 64);
        t.begin();
        t.put(100, 200, (short) 16, 16, 100, 0x18, 1000, 0);
        t.put(101, 200, (short) 16, 16, 100, 0x18, 1005, 0);
        LavaField d1 = t.delta(1000, 5, 0);
        assertEquals(0, d1.seq);
        assertEquals(2, count(d1));

        // A crust drift of three steps is not sent; a fourth is. Heights go out on any sixteenth.
        t.begin();
        t.put(100, 200, (short) 16, 16, 103, 0x18, 1000, 0);
        t.put(101, 200, (short) 17, 17, 100, 0x18, 1005, 0);
        LavaField d2 = t.delta(1005, 5, 0);
        assertEquals(1, d2.seq);
        assertEquals(1, count(d2));
        t.begin();
        t.put(100, 200, (short) 16, 16, 104, 0x18, 1000, 0);
        t.put(101, 200, (short) 17, 17, 100, 0x18, 1005, 0);
        assertEquals(1, count(t.delta(1010, 5, 0)));
        // Nothing changed: an empty beat, still sent, seq on.
        t.begin();
        t.put(100, 200, (short) 16, 16, 104, 0x18, 1000, 0);
        t.put(101, 200, (short) 17, 17, 100, 0x18, 1005, 0);
        LavaField beat = t.delta(1015, 5, 0);
        assertEquals(0, count(beat));
        assertEquals(3, beat.seq);
        assertTrue(beat.encode().length < 32);
        // A column not put again has left.
        t.begin();
        t.put(100, 200, (short) 16, 16, 104, 0x18, 1000, 0);
        LavaField gone = t.delta(1020, 5, 0);
        assertEquals(1, count(gone));
        assertEquals(LavaField.ABSENT, gone.tiles.get(0).top[0]);
        assertEquals(1, t.columns());
    }

    private static int count(LavaField f) {
        int n = 0;
        for (LavaField.TileRec r : f.tiles) n += r.n;
        return n;
    }

    @Test
    void aBigKeyframeGoesInPartsUnderTheLimitAndAgreesWithTheDeltasBetween() {
        FieldTrack t = new FieldTrack(3, 0, 0, 70);
        Random rnd = new Random(306);
        // 24000 columns, the most LavaDress allows: about 94 tiles.
        int side = 155;
        long tick = 5000;
        t.begin();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                t.put(x, z, (short) rnd.nextInt(400), rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), tick - rnd.nextInt(5000), 0);
            }
        }
        Held old = new Held();
        old.apply(t.delta(tick, 5, 0));

        // A player joins: his keyframe goes one part a tick, while the flow changes and its deltas go to everyone.
        Held fresh = new Held();
        FieldTrack.KeyStream s = new FieldTrack.KeyStream(t.tileKeys());
        int parts = 0, most = 0, total = 0;
        boolean lastSeen = false;
        while (!s.done()) {
            tick++;
            if (tick % 5 == 0) {
                t.begin();
                for (int x = 0; x < side; x++) {
                    for (int z = 0; z < side; z++) {
                        if (x > side - 20 && tick > 5010) continue; // a strip sets and leaves
                        t.put(x, z, (short) (rnd.nextInt(3) == 0 ? rnd.nextInt(400) : 7), 7, 7, 7, 100, 0);
                    }
                }
                LavaField d = t.delta(tick, 5, 0);
                old.apply(d);
                fresh.apply(d);
            }
            LavaField p = t.keyPart(s, tick, 5, 32 * 1024);
            byte[] b = p.encode();
            assertTrue(b.length <= 32 * 1024, "part of " + b.length + " bytes");
            assertEquals(parts, p.part);
            most = Math.max(most, b.length);
            total += b.length;
            parts++;
            lastSeen = p.parts == parts;
            fresh.apply(LavaField.decode(b));
        }
        assertTrue(lastSeen, "the last part says it is the last");
        assertTrue(parts >= 6, "a 216 KB keyframe in " + parts + " parts");
        assertTrue(total > 150_000, "keyframe of " + total + " bytes");
        // Both players hold the same field, the one that joined late as much as the one who saw it all.
        assertEquals(old.cols.size(), fresh.cols.size());
        for (Map.Entry<Long, long[]> e : old.cols.entrySet()) {
            assertArrayEquals(e.getValue(), fresh.cols.get(e.getKey()), "column " + e.getKey());
        }
    }

    @Test
    void columnsFarOutOfTheTileIndexAreLeftOut() {
        FieldTrack t = new FieldTrack(1, 0, 0, 64);
        assertTrue(t.inReach(2047, -2048));
        assertFalse(t.inReach(2048, 0));
        assertFalse(t.inReach(0, -2049));
    }

    /** The message to a player let go for distance: done, no tiles, and the deltas to the rest go on unbroken. */
    @Test
    void aForgetMessageIsDoneAndLeavesTheDeltasAlone() {
        FieldTrack t = new FieldTrack(9, 0, 0, 64);
        t.begin();
        t.put(3, 4, (short) 16, 16, 0, 0, 100, 0);
        LavaField d1 = t.delta(100, 5, 0);
        LavaField g = LavaField.decode(t.forget(103).encode());
        assertEquals(9, g.flowId);
        assertTrue((g.flags & LavaField.DONE) != 0);
        assertFalse(g.keyframe());
        assertEquals(0, g.tiles.size());
        t.begin();
        t.put(3, 4, (short) 17, 17, 0, 0, 100, 0);
        LavaField d2 = t.delta(105, 5, 0);
        assertEquals(0, LavaField.missed(d1.seq, d2.seq));
        assertEquals(1, count(d2));
    }
}
