// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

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
 * @param damp    how ready the air is to fog on a still night, 0 to 1, or -1 where that is not worked out: last, and left
 *                 out of a word from a server without it
 */
public record LocalWeatherPacket(float rain, float thunder, float windX, float windZ, float fog, int snowLine, float damp) {

    public static void encode(LocalWeatherPacket p, FriendlyByteBuf buf) {
        buf.writeFloat(p.rain);
        buf.writeFloat(p.thunder);
        buf.writeFloat(p.windX);
        buf.writeFloat(p.windZ);
        buf.writeFloat(p.fog);
        buf.writeInt(p.snowLine);
        buf.writeFloat(p.damp);
    }

    public static LocalWeatherPacket decode(FriendlyByteBuf buf) {
        return new LocalWeatherPacket(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readInt(), buf.isReadable() ? buf.readFloat() : -1f);
    }

    public static void handle(LocalWeatherPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> com.jeladastudios.ftsgeology.client.ClientWeather.set(p)));
        ctx.get().setPacketHandled(true);
    }
}
