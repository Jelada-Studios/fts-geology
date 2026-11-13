package com.jeladastudios.ftsgeology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * A visual-only eruption snapshot. Stop packets use the same dimension and no live scene. {@code ringScale} and
 * {@code ringTurn} lay its ring fracture: 1 and no turn (NaN) the preview's own, as wide as CalderaScene.RING and lying
 * east-west; Yellowstone's its own caldera's size and lie. {@code marks} are the bombs marked by hand
 * ({@code /geology bombs mark}), each thrown from the nearest open vent to come down at its place at its moment.
 */
public record CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                   float windX, float windZ, boolean active, float ringScale, float ringTurn,
                                   float bombAmount, List<Mark> marks,
                                   com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.Kind kind, int ventDrop)
        implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<CalderaPreviewPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "caldera_preview"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, CalderaPreviewPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), CalderaPreviewPacket::decode);

    @Override
    public Type<CalderaPreviewPacket> type() {
        return TYPE;
    }

    /** The most marked bombs one eruption is sent. */
    public static final int MAX_MARKS = 64;

    /**
     * A bomb marked by hand: where it comes down (the block over the ground there, x y z), how big it is (0 to 1, as
     * the eruption's own) and when, seconds after the main blast.
     */
    public record Mark(int x, int y, int z, float size, float seconds) {}

    public CalderaPreviewPacket {
        marks = marks == null ? List.of() : List.copyOf(marks.subList(0, Math.min(MAX_MARKS, marks.size())));
        if (kind == null) kind = com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.Kind.CALDERA;
    }

    /** Its vent where it stands all through (no summit blown from under it). */
    public CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                float windX, float windZ, boolean active, float ringScale, float ringTurn,
                                float bombAmount, List<Mark> marks,
                                com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.Kind kind) {
        this(dimension, origin, startTick, seed, windX, windZ, active, ringScale, ringTurn, bombAmount, marks, kind, 0);
    }

    /**
     * How far under its origin the vent stands at {@code blastSeconds} after the main blast, blocks: none before it,
     * {@link #ventDrop} once the summit is blown from round it (SummitBlast), eased down over the blast's first seconds.
     */
    public double ventDropAt(double blastSeconds) {
        if (ventDrop <= 0 || blastSeconds <= 0) return 0;
        double t = Math.min(1, blastSeconds / 3.0);
        return ventDrop * t * t * (3 - 2 * t);
    }

    /** A caldera-forming eruption's (Yellowstone's, the preview's). */
    public CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                float windX, float windZ, boolean active, float ringScale, float ringTurn,
                                float bombAmount, List<Mark> marks) {
        this(dimension, origin, startTick, seed, windX, windZ, active, ringScale, ringTurn, bombAmount, marks, null);
    }

    /** Which eruption it is, its size and clock (EruptionProfile). */
    public com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile profile() {
        // A summit's own cloud (made on the client, never sent) is sized by its column, kept in the ring's scale.
        if (kind == com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.Kind.SUMMIT) {
            return com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.summit(ringScale);
        }
        return com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.of(kind);
    }

    /** With no bombs marked by hand. */
    public CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                float windX, float windZ, boolean active, float ringScale, float ringTurn,
                                float bombAmount) {
        this(dimension, origin, startTick, seed, windX, windZ, active, ringScale, ringTurn, bombAmount, List.of());
    }

    /** The preview's own ring. */
    public CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                float windX, float windZ, boolean active) {
        this(dimension, origin, startTick, seed, windX, windZ, active, 1f, Float.NaN, 1f);
    }

    /** With the eruption's own number of bombs. */
    public CalderaPreviewPacket(ResourceLocation dimension, BlockPos origin, long startTick, long seed,
                                float windX, float windZ, boolean active, float ringScale, float ringTurn) {
        this(dimension, origin, startTick, seed, windX, windZ, active, ringScale, ringTurn, 1f);
    }

    /** How the ring lies, radians (0 for the preview's own). */
    public double turn() {
        return Float.isNaN(ringTurn) ? 0 : ringTurn;
    }

    public static void encode(CalderaPreviewPacket packet, FriendlyByteBuf buf) {
        buf.writeResourceLocation(packet.dimension);
        buf.writeBlockPos(packet.origin);
        buf.writeLong(packet.startTick);
        buf.writeLong(packet.seed);
        buf.writeFloat(packet.windX);
        buf.writeFloat(packet.windZ);
        buf.writeBoolean(packet.active);
        buf.writeFloat(packet.ringScale);
        buf.writeFloat(packet.ringTurn);
        buf.writeFloat(packet.bombAmount);
        buf.writeEnum(packet.kind);
        buf.writeVarInt(packet.ventDrop);
        buf.writeVarInt(packet.marks.size());
        for (Mark m : packet.marks) {
            buf.writeInt(m.x());
            buf.writeInt(m.y());
            buf.writeInt(m.z());
            buf.writeFloat(m.size());
            buf.writeFloat(m.seconds());
        }
    }

    public static CalderaPreviewPacket decode(FriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        BlockPos origin = buf.readBlockPos();
        long startTick = buf.readLong(), seed = buf.readLong();
        float windX = buf.readFloat(), windZ = buf.readFloat();
        boolean active = buf.readBoolean();
        float ringScale = buf.readFloat(), ringTurn = buf.readFloat(), bombAmount = buf.readFloat();
        var kind = buf.readEnum(com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.Kind.class);
        int ventDrop = buf.readVarInt();
        int n = Math.min(MAX_MARKS, buf.readVarInt());
        java.util.ArrayList<Mark> marks = new java.util.ArrayList<>(n);
        for (int i = 0; i < n; i++) marks.add(new Mark(buf.readInt(), buf.readInt(), buf.readInt(), buf.readFloat(), buf.readFloat()));
        return new CalderaPreviewPacket(dimension, origin, startTick, seed, windX, windZ, active, ringScale, ringTurn,
                bombAmount, marks, kind, ventDrop);
    }

    public static void handle(CalderaPreviewPacket packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientCalderaPreview.receive(packet)));
    }
}
