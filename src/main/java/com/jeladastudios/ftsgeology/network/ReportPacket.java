package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * The server's report (ServerReport), server to client: {@link #wanted} tells a game, as it joins, that the server keeps
 * one, so it says how it draws the eruptions it sees (ClientReportPacket); a part tells it a piece of the report a
 * player asked for with {@code /geology report}, the pieces put together on the client and saved in its game folder
 * (ClientReport).
 *
 * @param id    which report the part belongs to (0 for {@link #wanted})
 * @param index the part's place, from 0
 * @param total how many parts the report has (0 for {@link #wanted})
 * @param text  the part's text; for {@link #wanted}, "1" or "0"
 */
public record ReportPacket(int id, int index, int total, String text) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<ReportPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "report"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, ReportPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), ReportPacket::decode);

    @Override
    public Type<ReportPacket> type() {
        return TYPE;
    }

    /** The most characters a part carries (three bytes each at most, well inside a packet). */
    public static final int PART = 30_000;
    /** The most parts a report is sent in. */
    public static final int MAX_PARTS = 40;

    public static ReportPacket wanted(boolean on) {
        return new ReportPacket(0, 0, 0, on ? "1" : "0");
    }

    public static void encode(ReportPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.id);
        buf.writeVarInt(p.index);
        buf.writeVarInt(p.total);
        buf.writeUtf(p.text, PART);
    }

    public static ReportPacket decode(FriendlyByteBuf buf) {
        return new ReportPacket(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(PART));
    }

    public static void handle(ReportPacket p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientReport.receive(p)));
    }
}
