// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import com.jeladastudios.ftsgeology.eruption.GeyserClock;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Yellowstone's unrest window carries the caldera's middle and basins on the ground (round 310), for the plumes over them. */
class GeyserUnrestPacketTest {

    @Test
    void theCalderasPointsSurviveTheWire() {
        List<BlockPos> points = List.of(new BlockPos(7875, 142, 9055), new BlockPos(7400, 150, 9300),
                new BlockPos(7600, 147, 9500), new BlockPos(8100, 139, 9400), new BlockPos(8300, 160, 8700));
        GeyserClock.Window w = new GeyserClock.Window(10_000, 58_000, 7875, 9055, 4.07f, points);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        GeyserUnrestPacket.encode(GeyserUnrestPacket.of(w), buf);
        GeyserUnrestPacket q = GeyserUnrestPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertTrue(q.active());
        GeyserClock.Window back = new GeyserClock.Window(q.from(), q.end(), q.x(), q.z(), q.turn(), q.points());
        // The same record: the server sends it again only when it changes.
        assertEquals(w, back);
    }

    @Test
    void noneIsOneBoolean() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        GeyserUnrestPacket.encode(GeyserUnrestPacket.of(null), buf);
        assertEquals(1, buf.readableBytes());
        assertFalse(GeyserUnrestPacket.decode(buf).active());
    }

    @Test
    void aWindowWithoutPointsIsStillWhatTheClocksRead() {
        GeyserClock.Window a = new GeyserClock.Window(1, 2, 3, 4, 0.5f);
        assertTrue(a.points().isEmpty());
        assertEquals(a, new GeyserClock.Window(1, 2, 3, 4, 0.5f, null));
    }
}
