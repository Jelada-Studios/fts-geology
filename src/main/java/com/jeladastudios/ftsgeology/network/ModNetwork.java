// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * The mod's one channel to the client.
 *
 * <h2>Why there was not one until now</h2>
 * Everything the mod does happens to the world, and the world replicates itself: a quake moves
 * blocks and the client is told about the blocks. That covered every feature for thirty rounds, and
 * it is why there is no networking here and almost no client code either.
 *
 * <p>Camera shake is the first thing that is not a change to the world. The ground moving is a fact
 * about the world; <i>being shaken</i> is a fact about the viewer, and there is nothing for vanilla
 * to replicate. Hence a channel - one packet, one handler.</p>
 *
 * <h2>Why not simply push the player about, as before</h2>
 * {@code Earthquake.shake} already nudges each player's motion vector, and testing described the
 * result exactly right: it feels like standing on soap, not like an earthquake. The reason is that
 * shoving a player moves where they ARE while an earthquake moves what they SEE. Rotating the
 * camera from the client is the honest version, and it also leaves the player's aim alone - a shake
 * that turned your head would fight the mouse rather than the ground.
 */
public final class ModNetwork {

    private ModNetwork() {}

    private static final String VERSION = "35";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(GeysersMod.MODID, "main"),
            () -> VERSION,
            VERSION::equals,
            VERSION::equals);

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(ShakePacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ShakePacket::encode)
                .decoder(ShakePacket::decode)
                .consumerMainThread(ShakePacket::handle)
                .add();
        CHANNEL.messageBuilder(EruptionPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(EruptionPacket::encode)
                .decoder(EruptionPacket::decode)
                .consumerMainThread(EruptionPacket::handle)
                .add();
        CHANNEL.messageBuilder(FlowPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FlowPacket::encode)
                .decoder(FlowPacket::decode)
                .consumerMainThread(FlowPacket::handle)
                .add();
        CHANNEL.messageBuilder(SoilTintPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SoilTintPacket::encode)
                .decoder(SoilTintPacket::decode)
                .consumerMainThread(SoilTintPacket::handle)
                .add();
        CHANNEL.messageBuilder(SoilWetPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SoilWetPacket::encode)
                .decoder(SoilWetPacket::decode)
                .consumerMainThread(SoilWetPacket::handle)
                .add();
        CHANNEL.messageBuilder(LocalWeatherPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LocalWeatherPacket::encode)
                .decoder(LocalWeatherPacket::decode)
                .consumerMainThread(LocalWeatherPacket::handle)
                .add();
        CHANNEL.messageBuilder(SkyPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SkyPacket::encode)
                .decoder(SkyPacket::decode)
                .consumerMainThread(SkyPacket::handle)
                .add();
        CHANNEL.messageBuilder(TerminalPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TerminalPacket::encode)
                .decoder(TerminalPacket::decode)
                .consumerMainThread(TerminalPacket::handle)
                .add();
        CHANNEL.messageBuilder(TerminalRequestPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)
                .encoder(TerminalRequestPacket::encode)
                .decoder(TerminalRequestPacket::decode)
                .consumerMainThread(TerminalRequestPacket::handle)
                .add();
        CHANNEL.messageBuilder(StationRenamePacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)
                .encoder(StationRenamePacket::encode)
                .decoder(StationRenamePacket::decode)
                .consumerMainThread(StationRenamePacket::handle)
                .add();
        CHANNEL.messageBuilder(GasFiredPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GasFiredPacket::encode)
                .decoder(GasFiredPacket::decode)
                .consumerMainThread(GasFiredPacket::handle)
                .add();
        CHANNEL.messageBuilder(GasControlPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)
                .encoder(GasControlPacket::encode)
                .decoder(GasControlPacket::decode)
                .consumerMainThread(GasControlPacket::handle)
                .add();
        CHANNEL.messageBuilder(GeyserPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GeyserPacket::encode)
                .decoder(GeyserPacket::decode)
                .consumerMainThread(GeyserPacket::handle)
                .add();
        CHANNEL.messageBuilder(CalderaPreviewPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CalderaPreviewPacket::encode)
                .decoder(CalderaPreviewPacket::decode)
                .consumerMainThread(CalderaPreviewPacket::handle)
                .add();
        CHANNEL.messageBuilder(CalderaGroundPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CalderaGroundPacket::encode)
                .decoder(CalderaGroundPacket::decode)
                .consumerMainThread(CalderaGroundPacket::handle)
                .add();
        CHANNEL.messageBuilder(AshVeilPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AshVeilPacket::encode)
                .decoder(AshVeilPacket::decode)
                .consumerMainThread(AshVeilPacket::handle)
                .add();
        CHANNEL.messageBuilder(GeyserUnrestPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GeyserUnrestPacket::encode)
                .decoder(GeyserUnrestPacket::decode)
                .consumerMainThread(GeyserUnrestPacket::handle)
                .add();
        CHANNEL.messageBuilder(VolcanicWinterPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(VolcanicWinterPacket::encode)
                .decoder(VolcanicWinterPacket::decode)
                .consumerMainThread(VolcanicWinterPacket::handle)
                .add();
        CHANNEL.messageBuilder(VolcanoBombPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(VolcanoBombPacket::encode)
                .decoder(VolcanoBombPacket::decode)
                .consumerMainThread(VolcanoBombPacket::handle)
                .add();
        CHANNEL.messageBuilder(TanWarmthPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TanWarmthPacket::encode)
                .decoder(TanWarmthPacket::decode)
                .consumerMainThread(TanWarmthPacket::handle)
                .add();
        CHANNEL.messageBuilder(ReportPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ReportPacket::encode)
                .decoder(ReportPacket::decode)
                .consumerMainThread(ReportPacket::handle)
                .add();
        CHANNEL.messageBuilder(ClientReportPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)
                .encoder(ClientReportPacket::encode)
                .decoder(ClientReportPacket::decode)
                .consumerMainThread(ClientReportPacket::handle)
                .add();
        CHANNEL.messageBuilder(PanelPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PanelPacket::encode)
                .decoder(PanelPacket::decode)
                .consumerMainThread(PanelPacket::handle)
                .add();
        CHANNEL.messageBuilder(PanelRequestPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)
                .encoder(PanelRequestPacket::encode)
                .decoder(PanelRequestPacket::decode)
                .consumerMainThread(PanelRequestPacket::handle)
                .add();
        CHANNEL.messageBuilder(LavaFieldPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LavaFieldPacket::encode)
                .decoder(LavaFieldPacket::decode)
                .consumerMainThread(LavaFieldPacket::handle)
                .add();
        CHANNEL.messageBuilder(SeaIslandPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SeaIslandPacket::encode)
                .decoder(SeaIslandPacket::decode)
                .consumerMainThread(SeaIslandPacket::handle)
                .add();
        CHANNEL.messageBuilder(IslandAgainPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(IslandAgainPacket::encode)
                .decoder(IslandAgainPacket::decode)
                .consumerMainThread(IslandAgainPacket::handle)
                .add();
        CHANNEL.messageBuilder(CurrentFieldPacket.class, id++, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CurrentFieldPacket::encode)
                .decoder(CurrentFieldPacket::decode)
                .consumerMainThread(CurrentFieldPacket::handle)
                .add();
    }

    /**
     * Tells a small eruption's bomb to every player within {@code range} of it (blocks, every way) not yet in
     * {@code told}, and adds them there; null {@code told}: to all within range. {@code first}, if not null, is done for
     * each of them just before (the summit's ground sent to one who lacks it). Returns how many were told.
     */
    public static int sendBombNear(ServerLevel level, double x, double y, double z, double range,
                                   java.util.function.Supplier<VolcanoBombPacket> packet,
                                   it.unimi.dsi.fastutil.ints.IntSet told,
                                   java.util.function.Consumer<ServerPlayer> first) {
        double r2 = range * range;
        int n = 0;
        VolcanoBombPacket made = null;
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(x, y, z) > r2) continue;
            if (told != null && !told.add(p.getId())) continue;
            if (made == null) made = packet.get();
            if (first != null) first.accept(p);
            VolcanoBombPacket m = made;
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), m);
            n++;
        }
        return n;
    }

    /** Sends one player one of the channel's packets. */
    public static void sendTo(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    /** How far away an eruption is still worth drawing: a column hundreds of blocks tall, with a cloud off its top. */
    private static final double ERUPTION_RANGE = 1024.0;
    /** How far away a pyroclastic flow is still worth drawing. */
    private static final double FLOW_RANGE = 512.0;

    /** Tells everyone near enough to see it what a volcano is doing. */
    public static void sendEruption(ServerLevel level, EruptionPacket packet) {
        double r2 = ERUPTION_RANGE * ERUPTION_RANGE;
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - packet.summit().getX(), dz = p.getZ() - packet.summit().getZ();
            if (dx * dx + dz * dz > r2) continue;
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), packet);
        }
    }

    /** Heartbeats sent since the server started, for the cost readout. */
    public static final java.util.concurrent.atomic.LongAdder GEYSER_BEATS = new java.util.concurrent.atomic.LongAdder();

    /** Tells everyone near enough to see its column what a core geyser is doing: its class's sight, and a chunk more. */
    public static void sendGeyser(ServerLevel level, GeyserPacket packet) {
        double range = com.jeladastudios.ftsgeology.eruption.GeyserClass.seenFrom(packet.size()) + 16.0;
        double r2 = range * range;
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - packet.mouth().getX(), dz = p.getZ() - packet.mouth().getZ();
            if (dx * dx + dz * dz > r2) continue;
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), packet);
            GEYSER_BEATS.increment();
        }
    }

    /** Tells everyone near enough to see it where a pyroclastic flow's front is. */
    public static void sendFlow(ServerLevel level, FlowPacket packet) {
        double r2 = FLOW_RANGE * FLOW_RANGE;
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - packet.x(), dz = p.getZ() - packet.z();
            if (dx * dx + dz * dz > r2) continue;
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), packet);
        }
    }

    /** Tells one player their view is being shaken this hard for this long. */
    public static void sendShake(ServerPlayer player, float intensity, int ticks) {
        sendShake(player, intensity, ticks, 1.0f);
    }

    /** The same, swaying at {@code speed} times the usual pace: the P wave's quick jolt. */
    public static void sendShake(ServerPlayer player, float intensity, int ticks, float speed) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ShakePacket(intensity, ticks, speed));
    }

    /** Convenience for a source that shakes everyone near it - an eruption, say. */
    public static void shakeNear(ServerLevel level, double x, double z, double radius,
                                 float intensity, int ticks) {
        double r2 = radius * radius;
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - x, dz = p.getZ() - z;
            double d2 = dx * dx + dz * dz;
            if (d2 > r2) continue;
            float falloff = (float) (1.0 - Math.sqrt(d2) / radius);
            sendShake(p, intensity * falloff, ticks);
        }
    }
}
