package com.jeladastudios.ftsgeology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/**
 * A visual-only eruption snapshot. Stop packets use the same dimension and no live scene. {@code ringScale} and
 * {@code ringTurn} lay its ring fracture: 1 and no turn (NaN) the preview's own, as wide as CalderaScene.RING and lying
 * east-west; Yellowstone's its own caldera's size and lie.
 */
public record CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                   float windX, float windZ, boolean active, float ringScale, float ringTurn,
                                   float bombAmount)
        implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<CalderaPreviewPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "caldera_preview"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, CalderaPreviewPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), CalderaPreviewPacket::decode);

    @Override
    public Type<CalderaPreviewPacket> type() {
        return TYPE;
    }

    /** The preview's own ring. */
    public CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                float windX, float windZ, boolean active) {
        this(dimension, origin, startTick, seed, windX, windZ, active, 1f, Float.NaN, 1f);
    }

    /** With the eruption's own number of bombs. */
    public CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                float windX, float windZ, boolean active, float ringScale, float ringTurn) {
        this(dimension, origin, startTick, seed, windX, windZ, active, ringScale, ringTurn, 1f);
    }

    /** How the ring lies, radians (0 for the preview's own). */
    public double turn() {
        return Float.isNaN(ringTurn) ? 0 : ringTurn;
    }

    public static void encode(CalderaPreviewPacket packet, FriendlyByteBuf buf) {
        buf.writeResourceLocation(packet.dimension);
        buf.writeBlockPos(packet.origin);
        buf.writeLong(packet.startTick);
        buf.writeLong(packet.seed);
        buf.writeFloat(packet.windX);
        buf.writeFloat(packet.windZ);
        buf.writeBoolean(packet.active);
        buf.writeFloat(packet.ringScale);
        buf.writeFloat(packet.ringTurn);
        buf.writeFloat(packet.bombAmount);
    }

    public static CalderaPreviewPacket decode(FriendlyByteBuf buf) {
        return new CalderaPreviewPacket(buf.readResourceLocation(), buf.readBlockPos(), buf.readLong(),
                buf.readLong(), buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public static void handle(CalderaPreviewPacket packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientCalderaPreview.receive(packet)));
    }
}
