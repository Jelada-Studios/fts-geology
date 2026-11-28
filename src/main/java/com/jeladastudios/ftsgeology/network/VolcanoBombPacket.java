package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * A small eruption's bomb, for the client to draw its trail with (ClientVolcanoBombs): once as it is thrown, where it
 * is and what it carries, and once as it is down.
 *
 * <p>The trail was the server's own particles, sent with force to everyone within some hundreds of blocks a few times a
 * tick for every bomb in the air. A particle is hidden only by the terrain the game has drawn: Distant Horizons' far
 * hills, and hills past the chunks the client holds, hid none of it, and at night a glowing trail stood in front of the
 * nearer hill it was behind. Told the throw, the client flies the bomb itself (BombFlight, the falling block's own
 * flight) where the game sends it no block, lays the smoke as puffs of its own and hides each puff behind the ground
 * in front of it, as the great eruptions' bombs are hidden. Two small packets a bomb, against some dozens of particle
 * packets a second.</p>
 *
 * @param kind     {@link #LAUNCH}, or how it ended: {@link #LANDED}, {@link #MELTED} or {@link #LOST}
 * @param entityId the falling block's id, the same on the client where the game tracks it
 * @param x        where it is now (a launch) or where it ended
 * @param vx       blocks a tick it carries, as the block's motion stands after its tick (a launch only)
 * @param ticks    how many more ticks the server expects it to fly (a launch only)
 * @param landY    the height it is expected to come down at (a launch only)
 * @param size     its eruption's magnitude, for the size of its smoke (a launch only)
 * @param style    its eruption's style (EruptionStyle's ordinal), or {@link #NO_STYLE} (a launch only)
 */
public record VolcanoBombPacket(byte kind, int entityId, double x, double y, double z, float vx, float vy, float vz,
                                int ticks, float landY, byte size, byte style) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<VolcanoBombPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "volcano_bomb"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, VolcanoBombPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), VolcanoBombPacket::decode);

    @Override
    public Type<VolcanoBombPacket> type() {
        return TYPE;
    }

    /** A bomb thrown, or one already in the air told to a player come near. */
    public static final byte LAUNCH = 0;
    /** A bomb come down on the ground, sunk in lava, or gone (its chunk unloaded, the block lost some other way). */
    public static final byte LANDED = 1, MELTED = 2, LOST = 3;
    /** The style of a bomb thrown by no eruption of a core (Yellowstone's waking). */
    public static final byte NO_STYLE = -1;

    public static VolcanoBombPacket launch(int entityId, double x, double y, double z, double vx, double vy, double vz,
                                           int ticks, double landY, int size, int style) {
        return new VolcanoBombPacket(LAUNCH, entityId, x, y, z, (float) vx, (float) vy, (float) vz,
                Math.max(0, ticks), (float) landY, (byte) Math.max(0, Math.min(127, size)), (byte) style);
    }

    public static VolcanoBombPacket end(byte kind, int entityId, double x, double y, double z) {
        return new VolcanoBombPacket(kind, entityId, x, y, z, 0, 0, 0, 0, 0, (byte) 0, NO_STYLE);
    }

    public boolean isLaunch() {
        return kind == LAUNCH;
    }

    public static void encode(VolcanoBombPacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.kind);
        buf.writeVarInt(p.entityId);
        buf.writeDouble(p.x);
        buf.writeDouble(p.y);
        buf.writeDouble(p.z);
        if (p.kind != LAUNCH) return;
        buf.writeFloat(p.vx);
        buf.writeFloat(p.vy);
        buf.writeFloat(p.vz);
        buf.writeVarInt(p.ticks);
        buf.writeFloat(p.landY);
        buf.writeByte(p.size);
        buf.writeByte(p.style);
    }

    public static VolcanoBombPacket decode(FriendlyByteBuf buf) {
        byte kind = buf.readByte();
        if (kind < LAUNCH || kind > LOST) throw new IllegalArgumentException("volcano bomb " + kind);
        int id = buf.readVarInt();
        double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
        if (kind != LAUNCH) return end(kind, id, x, y, z);
        float vx = buf.readFloat(), vy = buf.readFloat(), vz = buf.readFloat();
        int ticks = buf.readVarInt();
        float landY = buf.readFloat();
        byte size = buf.readByte(), style = buf.readByte();
        return new VolcanoBombPacket(kind, id, x, y, z, vx, vy, vz, ticks, landY, size, style);
    }

    public static void handle(VolcanoBombPacket packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientVolcanoBombs.receive(packet)));
    }
}
