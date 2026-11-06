package com.jeladastudios.ftsgeology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** A visual-only eruption snapshot. Stop packets use the same dimension and no live scene. */
public record CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                   float windX, float windZ, boolean active)
        implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<CalderaPreviewPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "caldera_preview"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, CalderaPreviewPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), CalderaPreviewPacket::decode);

    @Override
    public Type<CalderaPreviewPacket> type() {
        return TYPE;
    }

    public static void encode(CalderaPreviewPacket packet, FriendlyByteBuf buf) {
        buf.writeResourceLocation(packet.dimension);
        buf.writeBlockPos(packet.origin);
        buf.writeLong(packet.startTick);
        buf.writeLong(packet.seed);
        buf.writeFloat(packet.windX);
        buf.writeFloat(packet.windZ);
        buf.writeBoolean(packet.active);
    }

    public static CalderaPreviewPacket decode(FriendlyByteBuf buf) {
        return new CalderaPreviewPacket(buf.readResourceLocation(), buf.readBlockPos(), buf.readLong(),
                buf.readLong(), buf.readFloat(), buf.readFloat(), buf.readBoolean());
    }

    public static void handle(CalderaPreviewPacket packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientCalderaPreview.receive(packet)));
    }
}
