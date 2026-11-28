package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/**
 * A dimension's volcanic winter as it is now (see VolcanicWinter): where its caldera is, and how many degrees colder
 * the air is at it and far off. Sent when one starts, ends or is moved on, once a minute while it runs, and to a
 * player logging in or coming into the dimension; the client works the cold where it stands out from these, for the
 * weather it draws and the haze in its sky. With {@code active} false, there is none in that dimension.
 */
public record VolcanicWinterPacket(ResourceLocation dimension, boolean active, int x, int z, float near, float far) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<VolcanicWinterPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "volcanic_winter"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, VolcanicWinterPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), VolcanicWinterPacket::decode);

    @Override
    public Type<VolcanicWinterPacket> type() {
        return TYPE;
    }

    public static VolcanicWinterPacket none(ResourceLocation dimension) {
        return new VolcanicWinterPacket(dimension, false, 0, 0, 0f, 0f);
    }

    public static void encode(VolcanicWinterPacket packet, FriendlyByteBuf buf) {
        buf.writeResourceLocation(packet.dimension);
        buf.writeBoolean(packet.active);
        buf.writeInt(packet.x);
        buf.writeInt(packet.z);
        buf.writeFloat(packet.near);
        buf.writeFloat(packet.far);
    }

    public static VolcanicWinterPacket decode(FriendlyByteBuf buf) {
        return new VolcanicWinterPacket(buf.readResourceLocation(), buf.readBoolean(), buf.readInt(), buf.readInt(),
                buf.readFloat(), buf.readFloat());
    }

    public static void handle(VolcanicWinterPacket packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientAshSky.receiveWinter(packet)));
    }
}
