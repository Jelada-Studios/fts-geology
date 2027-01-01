// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * A lava flow's field for the client's smooth surface (round 306, client-smooth design section 2.3): one snapshot's
 * delta, or one part of a keyframe. The bytes are {@link com.jeladastudios.ftsgeology.volcano.lava.LavaField}'s own,
 * written once on the server and sent as they are to every player watching, so the packet itself only carries them;
 * the format and its tests live there, away from the game.
 *
 * @param data the message, as {@code LavaField.encode} made it
 */
public record LavaFieldPacket(byte[] data) {

    /** The most a message may hold; a keyframe is split far below this (32 KB a part). */
    private static final int MOST = 1 << 20;

    public static void encode(LavaFieldPacket p, FriendlyByteBuf buf) {
        buf.writeByteArray(p.data);
    }

    public static LavaFieldPacket decode(FriendlyByteBuf buf) {
        return new LavaFieldPacket(buf.readByteArray(MOST));
    }

    public static void handle(LavaFieldPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> com.jeladastudios.ftsgeology.client.lava.ClientLavaFlows.receive(p.data)));
        ctx.get().setPacketHandled(true);
    }
}
