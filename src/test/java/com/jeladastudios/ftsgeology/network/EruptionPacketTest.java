// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A volcano's heartbeat carries its waking's signs (round 242): how far it has woken, its kind, its steam blasts. */
class EruptionPacketTest {

    @Test
    void theWakingsSignsSurviveTheWire() {
        EruptionPacket p = new EruptionPacket(new BlockPos(4610, 513, 2343), new BlockPos(4598, 511, 2350), (byte) 3, 27f, 0.4f, -0.2f, true,
                new long[]{new BlockPos(4600, 500, 2340).asLong()}, 0, 0, true, 0.62f, true, 5,
                (byte) com.jeladastudios.ftsgeology.volcano.EruptionStyle.STROMBOLIAN.ordinal(),
                new long[]{new BlockPos(4700, 420, 2340).asLong(), new BlockPos(4694, 424, 2340).asLong()});
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        EruptionPacket.encode(p, buf);
        EruptionPacket q = EruptionPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(p.summit(), q.summit());
        assertEquals(p.vent(), q.vent());
        assertEquals(p.phase(), q.phase());
        assertArrayEquals(p.fumaroles(), q.fumaroles());
        assertArrayEquals(p.row(), q.row());
        assertTrue(q.onFlank());
        assertEquals(0.62f, q.unrest(), 0f);
        assertTrue(q.plinian());
        assertEquals(5, q.blasts());
        assertTrue(q.explosive());
        assertEquals(com.jeladastudios.ftsgeology.volcano.EruptionStyle.STROMBOLIAN, q.eruptionStyle());
    }
}
