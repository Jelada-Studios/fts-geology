// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import com.jeladastudios.ftsgeology.volcano.preview.AshSky;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * A dimension's ash veil as the server keeps it (see AshVeil): the newest eruption's veil, and the one it followed if
 * that has not cleared yet (the sky is the thicker of the two, {@link AshSky#veils}). Each is where its caldera is, the
 * game tick of the main blast it started at, how strong, and its thick and thin times, ticks. Sent when one starts and
 * when it is cleared, and to a player logging in or coming into the dimension; the client works its thickness out from
 * these alone. With {@code active} false, there is none in that dimension.
 */
public record AshVeilPacket(ResourceLocation dimension, boolean active, AshSky.Veil veil, AshSky.Veil earlier) {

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

    public static void handle(AshVeilPacket packet, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.jeladastudios.ftsgeology.client.ClientAshSky.receive(packet)));
        context.get().setPacketHandled(true);
    }
}
