package com.jeladastudios.ftsgeology.network;

import com.jeladastudios.ftsgeology.volcano.preview.AshSky;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/**
 * A dimension's ash veil as the server keeps it (see AshVeil): the newest eruption's veil, and the one it followed if
 * that has not cleared yet (the sky is the thicker of the two, {@link AshSky#veils}). Each is where its caldera is, the
 * game tick of the main blast it started at, how strong, and its thick and thin times, ticks. Sent when one starts and
 * when it is cleared, and to a player logging in or coming into the dimension; the client works its thickness out from
 * these alone. With {@code active} false, there is none in that dimension.
 */
public record AshVeilPacket(ResourceLocation dimension, boolean active, AshSky.Veil veil, AshSky.Veil earlier) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<AshVeilPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "ash_veil"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, AshVeilPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), AshVeilPacket::decode);

    @Override
    public Type<AshVeilPacket> type() {
        return TYPE;
    }

    public static AshVeilPacket none(ResourceLocation dimension) {
        return new AshVeilPacket(dimension, false, AshSky.Veil.NONE, AshSky.Veil.NONE);
    }

    public static void encode(AshVeilPacket packet, FriendlyByteBuf buf) {
        buf.writeResourceLocation(packet.dimension);
        buf.writeBoolean(packet.active);
        write(packet.veil, buf);
        write(packet.earlier, buf);
    }

    public static AshVeilPacket decode(FriendlyByteBuf buf) {
        return new AshVeilPacket(buf.readResourceLocation(), buf.readBoolean(), read(buf), read(buf));
    }

    private static void write(AshSky.Veil veil, FriendlyByteBuf buf) {
        buf.writeInt(veil.x());
        buf.writeInt(veil.z());
        buf.writeLong(veil.start());
        buf.writeFloat(veil.strength());
        buf.writeLong(veil.thickTicks());
        buf.writeLong(veil.thinTicks());
        buf.writeLong(veil.buildTicks());
    }

    private static AshSky.Veil read(FriendlyByteBuf buf) {
        return new AshSky.Veil(buf.readInt(), buf.readInt(), buf.readLong(), buf.readFloat(), buf.readLong(), buf.readLong(),
                buf.readLong());
    }

    public static void handle(AshVeilPacket packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientAshSky.receive(packet)));
    }
}
