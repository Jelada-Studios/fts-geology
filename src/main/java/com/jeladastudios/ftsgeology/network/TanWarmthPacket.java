package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * What warms a player in Tough As Nails now, by our hand (round 278): the stone house, the heated room's heat and the
 * geothermal ground, as {@code compat.ToughAsNailsTemperature} packs them. Sent to that player when it changes, so the
 * thermometer in their hand can show it: Tough As Nails' thermometer reads only the temperature of the place, on the
 * client, and never the player modifiers these are.
 *
 * @param bits the packed warmth, 0 for none
 */
public record TanWarmthPacket(int bits) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<TanWarmthPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "tan_warmth"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, TanWarmthPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), TanWarmthPacket::decode);

    @Override
    public Type<TanWarmthPacket> type() {
        return TYPE;
    }

    public static void encode(TanWarmthPacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.bits);
    }

    public static TanWarmthPacket decode(FriendlyByteBuf buf) {
        return new TanWarmthPacket(buf.readByte() & 0xFF);
    }

    public static void handle(TanWarmthPacket p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() ->
                com.jeladastudios.ftsgeology.util.Sides.client(
                        () -> com.jeladastudios.ftsgeology.client.ClientTanWarmth.set(p.bits())));
    }
}
