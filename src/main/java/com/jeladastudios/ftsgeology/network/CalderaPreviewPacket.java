package com.jeladastudios.ftsgeology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** A visual-only eruption snapshot. Stop packets use the same dimension and no live scene. */
public record CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                   float windX, float windZ, boolean active) {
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

    public static void handle(CalderaPreviewPacket packet, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.jeladastudios.ftsgeology.client.ClientCalderaPreview.receive(packet)));
        context.get().setPacketHandled(true);
    }
}
