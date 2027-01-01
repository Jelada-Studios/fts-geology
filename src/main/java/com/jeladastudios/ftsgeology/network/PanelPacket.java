// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * One tab of the live data panel, from the server, to a player who has the panel open on it
 * ({@code panel.LivePanel}): the numbers only, a few dozen of them; the client puts the names, units and formulas to
 * them in the player's language.
 *
 * @param tab  which tab the numbers are for ({@code LivePanel.RISK}, {@code LivePanel.QUAKE})
 * @param data the numbers, by name
 */
public record PanelPacket(int tab, CompoundTag data) {

    public static void encode(PanelPacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.tab);
        buf.writeNbt(p.data);
    }

    public static PanelPacket decode(FriendlyByteBuf buf) {
        int tab = buf.readByte();
        CompoundTag data = buf.readNbt();
        return new PanelPacket(tab, data == null ? new CompoundTag() : data);
    }

    public static void handle(PanelPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> com.jeladastudios.ftsgeology.client.ClientLivePanel.receive(p.tab, p.data)));
        ctx.get().setPacketHandled(true);
    }
}
