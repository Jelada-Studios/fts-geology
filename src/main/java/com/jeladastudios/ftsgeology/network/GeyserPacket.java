// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * A core geyser's heartbeat: what it is doing, rather than its water and steam.
 *
 * <h2>Why the server stopped sending the column</h2>
 * An erupting geyser used to send its column a particle at a time: six launched mist particles, a splash and a puff of
 * smoke every tick, each its own packet, to everyone within thirty-two blocks -- a hundred and sixty packets a second a
 * player, and nothing at all for anyone further off, so an Old Faithful was invisible from the next hill.
 *
 * <p>Now the core says what it is doing every two seconds while there is something to see, and once more when it stops,
 * to everyone within its class's sight; the client draws the column at its own frame rate, out to sixty-four blocks for a
 * small geyser, ninety-six for a middling one and a hundred and sixty for an Old Faithful. If the heartbeat stops -- the
 * chunk fell out of the range blocks tick in -- the client plays out the time it was told was left.</p>
 *
 * @param mouth  the vent's mouth: the column rises from the top of this cell
 * @param stage  {@link #OFF}, {@link #PREPLAY}, {@link #WATER} or {@link #STEAM}
 * @param size   the geyser's class (GeyserClass): 0 small, 1 middling, 2 large
 * @param height how high the water goes, blocks: the class's column, or as far as the air goes over the mouth
 * @param age    ticks the water has played, so the column's first burst is drawn only at the start
 * @param left   ticks the stage has still to run
 */
public record GeyserPacket(BlockPos mouth, byte stage, byte size, byte height, int age, int left) {

    public static final byte OFF = 0, PREPLAY = 1, WATER = 2, STEAM = 3;

    public static void encode(GeyserPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.mouth);
        buf.writeByte(p.stage);
        buf.writeByte(p.size);
        buf.writeByte(p.height);
        buf.writeVarInt(p.age);
        buf.writeVarInt(p.left);
    }

    public static GeyserPacket decode(FriendlyByteBuf buf) {
        return new GeyserPacket(buf.readBlockPos(), buf.readByte(), buf.readByte(), buf.readByte(), buf.readVarInt(),
                buf.readVarInt());
    }

    public static void handle(GeyserPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                // Guarded for the same reason as ShakePacket: the class it reaches is client-only.
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> com.jeladastudios.ftsgeology.client.ClientGeysers.update(p)));
        ctx.get().setPacketHandled(true);
    }
}
