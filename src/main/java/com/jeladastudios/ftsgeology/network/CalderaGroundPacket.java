package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * The ground round a caldera preview, coarse (CalderaGround): a square of heights, a row at a time from the north-west,
 * for the client to hide the bombs' smoke behind hills with. Each height is sent as its step from the one before, so a
 * square of smooth country goes in about a byte a height. A height not worked out yet is CalderaGround.UNKNOWN; a
 * square is sent again once more of it is known.
 *
 * <p>The same square is sent for a small eruption's summit ({@link #SUMMIT}, volcano.SummitGround): the ground round
 * the erupting mountain, out past where its bombs come down, so a hill out there past the chunks a player holds hides
 * a bomb's trail behind it as the caldera's ground hides the great eruptions' bombs.</p>
 *
 * @param seed    the scene's seed, so the client knows which preview it belongs to; a summit's square, its key
 * @param layer   which of the squares: 0 the near one, 1 the far one, {@link #SUMMIT} a small eruption's summit's
 * @param originX the vent's x, the square's middle
 * @param originZ the vent's z
 * @param cells   heights a side
 * @param cell    blocks between heights
 * @param heights the ground's top at each, as a heightmap has it, row by row (z), x within a row
 */
public record CalderaGroundPacket(long seed, int layer, int originX, int originZ, int cells, int cell, short[] heights) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {

    public static final Type<CalderaGroundPacket> TYPE = new Type<>(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.jeladastudios.ftsgeology.GeysersMod.MODID, "caldera_ground"));
    public static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, CalderaGroundPacket> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, p) -> encode(p, buf), CalderaGroundPacket::decode);

    @Override
    public Type<CalderaGroundPacket> type() {
        return TYPE;
    }

    /** The most heights a side a packet is read with: no client makes room for more. */
    public static final int MOST_CELLS = 256;
    /** The layer of a small eruption's summit's square. */
    public static final int SUMMIT = 2;

    public static void encode(CalderaGroundPacket p, FriendlyByteBuf buf) {
        buf.writeLong(p.seed);
        buf.writeByte(p.layer);
        buf.writeInt(p.originX);
        buf.writeInt(p.originZ);
        buf.writeVarInt(p.cells);
        buf.writeVarInt(p.cell);
        int before = 0;
        for (int i = 0; i < p.cells * p.cells; i++) {
            int step = p.heights[i] - before;
            // Zig-zag, so a small step down is as short as a small step up.
            buf.writeVarInt((step << 1) ^ (step >> 31));
            before = p.heights[i];
        }
    }

    public static CalderaGroundPacket decode(FriendlyByteBuf buf) {
        long seed = buf.readLong();
        int layer = buf.readByte();
        int ox = buf.readInt(), oz = buf.readInt();
        int cells = buf.readVarInt(), cell = buf.readVarInt();
        if (cells < 1 || cells > MOST_CELLS || cell < 1 || layer < 0 || layer > SUMMIT) throw new IllegalArgumentException("caldera ground " + cells);
        short[] heights = new short[cells * cells];
        int before = 0;
        for (int i = 0; i < heights.length; i++) {
            int z = buf.readVarInt();
            before += (z >>> 1) ^ -(z & 1);
            heights[i] = (short) before;
        }
        return new CalderaGroundPacket(seed, layer, ox, oz, cells, cell, heights);
    }

    public static void handle(CalderaGroundPacket packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.jeladastudios.ftsgeology.util.Sides.client(
                () -> com.jeladastudios.ftsgeology.client.ClientCalderaGround.receive(packet)));
    }
}
