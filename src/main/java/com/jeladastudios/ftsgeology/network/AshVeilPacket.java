package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * A dimension's ash veil as the server keeps it (see AshVeil): where the caldera is, the game tick of the main blast it
 * started at, how strong, and its thick and thin times, ticks. Sent when it starts and when it is cleared, and to a
 * player logging in or coming into the dimension; the client works its thickness out from these alone. With
 * {@code active} false, there is none in that dimension.
 */
public record AshVeilPacket(ResourceLocation dimension, boolean active, int x, int z, long start, float strength,
                            long thickTicks, long thinTicks) {

    public static AshVeilPacket none(ResourceLocation dimension) {
        return new AshVeilPacket(dimension, false, 0, 0, 0, 0, 0, 0);
    }

    public static void encode(AshVeilPacket packet, FriendlyByteBuf buf) {
        buf.writeResourceLocation(packet.dimension);
        buf.writeBoolean(packet.active);
        buf.writeInt(packet.x);
        buf.writeInt(packet.z);
        buf.writeLong(packet.start);
        buf.writeFloat(packet.strength);
        buf.writeLong(packet.thickTicks);
        buf.writeLong(packet.thinTicks);
    }

    public static AshVeilPacket decode(FriendlyByteBuf buf) {
        return new AshVeilPacket(buf.readResourceLocation(), buf.readBoolean(), buf.readInt(), buf.readInt(), buf.readLong(),
                buf.readFloat(), buf.readLong(), buf.readLong());
    }

    public static void handle(AshVeilPacket packet, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.jeladastudios.ftsgeology.client.ClientAshSky.receive(packet)));
        context.get().setPacketHandled(true);
    }
}
