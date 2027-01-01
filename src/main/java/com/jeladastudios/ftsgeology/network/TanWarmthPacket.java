// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * What warms a player in Tough As Nails now, by our hand (round 278): the stone house, the heated room's heat and the
 * geothermal ground, as {@code compat.ToughAsNailsTemperature} packs them. Sent to that player when it changes, so the
 * thermometer in their hand can show it: Tough As Nails' thermometer reads only the temperature of the place, on the
 * client, and never the player modifiers these are.
 *
 * @param bits the packed warmth, 0 for none
 */
public record TanWarmthPacket(int bits) {

    public static void encode(TanWarmthPacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.bits);
    }

    public static TanWarmthPacket decode(FriendlyByteBuf buf) {
        return new TanWarmthPacket(buf.readByte() & 0xFF);
    }

    public static void handle(TanWarmthPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> com.jeladastudios.ftsgeology.client.ClientTanWarmth.set(p.bits())));
        ctx.get().setPacketHandled(true);
    }
}
