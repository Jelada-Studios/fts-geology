// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import com.jeladastudios.ftsgeology.eruption.GeyserClock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Yellowstone's unrest window for the small block geysers' clocks (GeyserClock): when it began, when it ends, and
 * where the caldera lies. Sent when it changes and to a player joining; the geysers on the caldera then run ahead of
 * the game's time on every client alike, with nothing else sent. {@code active} false: none.
 *
 * <p>With it the caldera's middle and its four basins' middles on the ground ({@code points}, GeyserClock.Window), for
 * the steam and ash a client draws over them in the unrest's last stretch (PrecursorPlume): a few numbers more, sent
 * as seldom as the window is.</p>
 */
public record GeyserUnrestPacket(boolean active, long from, long end, int x, int z, float turn, List<BlockPos> points) {

    /** Never more points than this in one packet: the middle and the four basins. */
    private static final int MOST_POINTS = 8;

    public static GeyserUnrestPacket of(GeyserClock.Window w) {
        return w == null ? new GeyserUnrestPacket(false, 0, 0, 0, 0, 0, List.of())
                : new GeyserUnrestPacket(true, w.from(), w.end(), w.x(), w.z(), w.turn(), w.points());
    }

    public static void encode(GeyserUnrestPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.active);
        if (!p.active) return;
        buf.writeLong(p.from);
        buf.writeLong(p.end);
        buf.writeInt(p.x);
        buf.writeInt(p.z);
        buf.writeFloat(p.turn);
        int n = Math.min(MOST_POINTS, p.points.size());
        buf.writeVarInt(n);
        for (int k = 0; k < n; k++) buf.writeBlockPos(p.points.get(k));
    }

    public static GeyserUnrestPacket decode(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) return new GeyserUnrestPacket(false, 0, 0, 0, 0, 0, List.of());
        long from = buf.readLong(), end = buf.readLong();
        int x = buf.readInt(), z = buf.readInt();
        float turn = buf.readFloat();
        int n = Math.min(MOST_POINTS, buf.readVarInt());
        List<BlockPos> points = new ArrayList<>(n);
        for (int k = 0; k < n; k++) points.add(buf.readBlockPos());
        return new GeyserUnrestPacket(true, from, end, x, z, turn, points);
    }

    public static void handle(GeyserUnrestPacket p, Supplier<NetworkEvent.Context> ctx) {
        // Plain data for a common class, no client class reached: safe to run on either side.
        ctx.get().enqueueWork(() -> GeyserClock.window(p.active
                ? new GeyserClock.Window(p.from, p.end, p.x, p.z, p.turn, p.points) : null));
        ctx.get().setPacketHandled(true);
    }
}
