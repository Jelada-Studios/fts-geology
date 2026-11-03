package com.jeladastudios.ftsgeology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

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
public record GeyserPacket(BlockPos mouth, byte stage, byte size, byte height, int age, int left)
        implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<GeyserPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "geyser"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, GeyserPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), GeyserPacket::decode);

    @Override
    public Type<GeyserPacket> type() {
        return TYPE;
    }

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

    public static void handle(GeyserPacket p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() ->
                // Guarded for the same reason as ShakePacket: the class it reaches is client-only.
                com.jeladastudios.ftsgeology.util.Sides.client(() -> com.jeladastudios.ftsgeology.client.ClientGeysers.update(p)));
    }
}
