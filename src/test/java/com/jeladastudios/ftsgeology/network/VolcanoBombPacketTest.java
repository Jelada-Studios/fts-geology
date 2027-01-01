// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A small eruption's bomb is told to the client as its throw and as its end. */
class VolcanoBombPacketTest {

    private static VolcanoBombPacket wire(VolcanoBombPacket p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        VolcanoBombPacket.encode(p, buf);
        VolcanoBombPacket q = VolcanoBombPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        return q;
    }

    @Test
    void aThrowSurvivesTheWire() {
        VolcanoBombPacket p = VolcanoBombPacket.launch(4711, 1_234_567.5, 213.0, -7_654_321.5, 0.31, 1.7, -0.42, 93,
                151.0, 22, com.jeladastudios.ftsgeology.volcano.EruptionStyle.VULCANIAN.ordinal());
        VolcanoBombPacket q = wire(p);
        assertTrue(q.isLaunch());
        assertEquals(4711, q.entityId());
        assertEquals(1_234_567.5, q.x());
        assertEquals(213.0, q.y());
        assertEquals(-7_654_321.5, q.z());
        assertEquals(0.31f, q.vx());
        assertEquals(1.7f, q.vy());
        assertEquals(-0.42f, q.vz());
        assertEquals(93, q.ticks());
        assertEquals(151.0f, q.landY());
        assertEquals(22, q.size());
        assertEquals((byte) com.jeladastudios.ftsgeology.volcano.EruptionStyle.VULCANIAN.ordinal(), q.style());
    }

    @Test
    void anEndIsShortAndSaysHow() {
        VolcanoBombPacket q = wire(VolcanoBombPacket.end(VolcanoBombPacket.MELTED, 9, 1.5, 64.0, -3.5));
        assertFalse(q.isLaunch());
        assertEquals(VolcanoBombPacket.MELTED, q.kind());
        assertEquals(9, q.entityId());
        assertEquals(64.0, q.y());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        VolcanoBombPacket.encode(VolcanoBombPacket.end(VolcanoBombPacket.LANDED, 9, 1.5, 64.0, -3.5), buf);
        assertTrue(buf.readableBytes() <= 26);
    }

    @Test
    void aStyleOfNoneAndAnOutsizeMagnitudeAreKeptInRange() {
        VolcanoBombPacket q = wire(VolcanoBombPacket.launch(1, 0, 0, 0, 0, 0, 0, -5, 0, 400, VolcanoBombPacket.NO_STYLE));
        assertEquals(127, q.size());
        assertEquals(0, q.ticks());
        assertEquals(VolcanoBombPacket.NO_STYLE, q.style());
    }
}
