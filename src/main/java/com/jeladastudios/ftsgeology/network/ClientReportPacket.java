package com.jeladastudios.ftsgeology.network;

import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client to server, for the server's report (ServerReport, serverReports): how this game drew the eruptions in sight
 * over the last minute or so. Sent only after the server said it keeps a report (ReportPacket.wanted), once a minute
 * at most while an eruption is drawn; the server takes one in 45 seconds a player and checks every value.
 *
 * @param seconds  how many seconds the figures cover
 * @param fpsMean  frames a second, mean over them
 * @param fpsLow   the fewest frames in one of those seconds
 * @param cloudMs  the eruption clouds' GPU time a frame at its most, ms (0 unmeasured: eruptionCloudBudget 0)
 * @param particles the most particles alive at once
 * @param view     the render distance, chunks
 * @param scene    what was drawn: "caldera", "plinian", "small" or a mix
 * @param shader   the shader pack in use, "none" without
 * @param dh       Distant Horizons' state, "none" without it
 */
public record ClientReportPacket(int seconds, float fpsMean, int fpsLow, float cloudMs, int particles, int view,
                                 String scene, String shader, String dh) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<ClientReportPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "client_report"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, ClientReportPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), ClientReportPacket::decode);

    @Override
    public Type<ClientReportPacket> type() {
        return TYPE;
    }

    private static final int TEXT = 96;

    public static void encode(ClientReportPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.seconds);
        buf.writeFloat(p.fpsMean);
        buf.writeVarInt(p.fpsLow);
        buf.writeFloat(p.cloudMs);
        buf.writeVarInt(p.particles);
        buf.writeVarInt(p.view);
        buf.writeUtf(clip(p.scene), TEXT);
        buf.writeUtf(clip(p.shader), TEXT);
        buf.writeUtf(clip(p.dh), TEXT);
    }

    public static ClientReportPacket decode(FriendlyByteBuf buf) {
        return new ClientReportPacket(buf.readVarInt(), buf.readFloat(), buf.readVarInt(), buf.readFloat(), buf.readVarInt(),
                buf.readVarInt(), buf.readUtf(TEXT), buf.readUtf(TEXT), buf.readUtf(TEXT));
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() <= TEXT ? s : s.substring(0, TEXT);
    }

    public static void handle(ClientReportPacket p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) com.jeladastudios.ftsgeology.util.ServerReport.client(player, p.json());
        });
    }

    /** The figures as the report keeps them, each held to a sane range (a game may send anything). */
    JsonObject json() {
        JsonObject o = new JsonObject();
        o.addProperty("seconds", Math.max(0, Math.min(3600, seconds)));
        o.addProperty("fpsMean", finite(fpsMean, 0, 10_000));
        o.addProperty("fpsLow", Math.max(0, Math.min(10_000, fpsLow)));
        o.addProperty("cloudMs", finite(cloudMs, 0, 1_000));
        o.addProperty("particles", Math.max(0, Math.min(10_000_000, particles)));
        o.addProperty("view", Math.max(0, Math.min(128, view)));
        o.addProperty("scene", scene);
        o.addProperty("shader", shader);
        o.addProperty("dh", dh);
        return o;
    }

    private static double finite(float v, double lo, double hi) {
        if (!Float.isFinite(v)) return lo;
        return Math.round(Math.max(lo, Math.min(hi, v)) * 100) / 100.0;
    }
}
