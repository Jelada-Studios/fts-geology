// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * A dimension's volcanic winter as it is now (see VolcanicWinter): where its caldera is, and how many degrees colder
 * the air is at it and far off. Sent when one starts, ends or is moved on, once a minute while it runs, and to a
 * player logging in or coming into the dimension; the client works the cold where it stands out from these, for the
 * weather it draws and the haze in its sky. With {@code active} false, there is none in that dimension.
 */
public record VolcanicWinterPacket(ResourceLocation dimension, boolean active, int x, int z, float near, float far) {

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

    public static void handle(VolcanicWinterPacket packet, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.jeladastudios.ftsgeology.client.ClientAshSky.receiveWinter(packet)));
        context.get().setPacketHandled(true);
    }
}
