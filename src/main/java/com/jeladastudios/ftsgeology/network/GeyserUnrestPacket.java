package com.jeladastudios.ftsgeology.network;

import com.jeladastudios.ftsgeology.eruption.GeyserClock;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Yellowstone's unrest window for the small block geysers' clocks (GeyserClock): when it began, when it ends, and
 * where the caldera lies. Sent when it changes and to a player joining; the geysers on the caldera then run ahead of
 * the game's time on every client alike, with nothing else sent. {@code active} false: none.
 */
public record GeyserUnrestPacket(boolean active, long from, long end, int x, int z, float turn) {

    public static GeyserUnrestPacket of(GeyserClock.Window w) {
        return w == null ? new GeyserUnrestPacket(false, 0, 0, 0, 0, 0)
                : new GeyserUnrestPacket(true, w.from(), w.end(), w.x(), w.z(), w.turn());
    }

    public static void encode(GeyserUnrestPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.active);
        if (!p.active) return;
        buf.writeLong(p.from);
        buf.writeLong(p.end);
        buf.writeInt(p.x);
        buf.writeInt(p.z);
        buf.writeFloat(p.turn);
    }

    public static GeyserUnrestPacket decode(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) return new GeyserUnrestPacket(false, 0, 0, 0, 0, 0);
        return new GeyserUnrestPacket(true, buf.readLong(), buf.readLong(), buf.readInt(), buf.readInt(), buf.readFloat());
    }

    public static void handle(GeyserUnrestPacket p, Supplier<NetworkEvent.Context> ctx) {
        // Plain data for a common class, no client class reached: safe to run on either side.
        ctx.get().enqueueWork(() -> GeyserClock.window(p.active
                ? new GeyserClock.Window(p.from, p.end, p.x, p.z, p.turn) : null));
        ctx.get().setPacketHandled(true);
    }
}
