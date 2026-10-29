package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.api.distmarker.Dist;


/**
 * The weather where a player stands (see {@code Storms}): how hard it rains there, 0 to 1, how much of a thunderstorm
 * it is, and the wind. The client draws its sky, its rain and its sound from these instead of the world's one flag.
 *
 * @param rain    0 dry, under 0.5 light rain, 0.5 and over heavy
 * @param thunder 0 none, to 1 a thunderstorm overhead
 * @param windX   the wind towards +x, blocks a second
 * @param windZ   the wind towards +z, blocks a second
 * @param fog     how thick a ground fog lies where the player stands, 0 to 1 (see {@code Moisture})
 * @param snowLine the day's snow line over the player's column, blocks, by the season (see {@code SeasonLine});
 *                 {@code Integer.MIN_VALUE} where the line does not move
 */
public record LocalWeatherPacket(float rain, float thunder, float windX, float windZ, float fog, int snowLine) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<LocalWeatherPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "local_weather"));
    public static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.FriendlyByteBuf, LocalWeatherPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), LocalWeatherPacket::decode);

    @Override
    public Type<LocalWeatherPacket> type() {
        return TYPE;
    }

    public static void encode(LocalWeatherPacket p, FriendlyByteBuf buf) {
        buf.writeFloat(p.rain);
        buf.writeFloat(p.thunder);
        buf.writeFloat(p.windX);
        buf.writeFloat(p.windZ);
        buf.writeFloat(p.fog);
        buf.writeInt(p.snowLine);
    }

    public static LocalWeatherPacket decode(FriendlyByteBuf buf) {
        return new LocalWeatherPacket(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readInt());
    }

    public static void handle(LocalWeatherPacket p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() ->
                com.jeladastudios.ftsgeology.util.Sides.client(() -> com.jeladastudios.ftsgeology.client.ClientWeather.set(p)));
    }
}
