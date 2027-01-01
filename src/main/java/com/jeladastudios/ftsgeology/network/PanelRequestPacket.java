// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * The client telling the server its player has opened the live data panel on a tab, moved to another tab, or closed
 * it ({@code panel.LivePanel.CLOSED}). The server sends a tab's numbers only to players who have it open, and nothing
 * at all while nobody has.
 */
public record PanelRequestPacket(int tab) {

    public static void encode(PanelRequestPacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.tab);
    }

    public static PanelRequestPacket decode(FriendlyByteBuf buf) {
        return new PanelRequestPacket(buf.readByte());
    }

    public static void handle(PanelRequestPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) com.jeladastudios.ftsgeology.panel.LivePanel.request(player, p.tab);
        });
        ctx.get().setPacketHandled(true);
    }
}
