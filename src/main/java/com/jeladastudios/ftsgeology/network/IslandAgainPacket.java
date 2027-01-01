// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * How a later eruption of an island born at sea stands (round 423), every two seconds while someone is near: enough for a
 * client to draw its steam and its blasts, whose times both sides reckon alike ({@code IslandJets}).
 *
 * @param phase the number of {@code IslandAgain.Phase}; 0 for one not to be drawn any more
 * @param part  how far the phase has come, 0 to 1
 * @param size  how large the eruption is, 0 to 1
 * @param vx    the vent it breaks out at now, and how high the ground stands there
 * @param r     half the island's width, blocks
 * @param mouths where its lava comes out, x, height and z of each mouth's middle one after the other; empty before it does
 */
public record IslandAgainPacket(int id, long seed, int x, int z, int sea, byte phase, float part, float size, int vx, float vy,
                                int vz, float r, float[] mouths) {

    /** Blasts come in so many rows, each with times of its own. */
    public static final int STREAMS = 3;

    /** More mouths than an eruption ever has: what a packet may name at the most. */
    private static final int MOST = 8;

    /** The seed the blasts of one row are reckoned by. */
    public static long stream(long seed, int s) {
        return seed + 0x5DEECE66DL * (s + 1);
    }

    public static void encode(IslandAgainPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.id);
        buf.writeLong(p.seed);
        buf.writeVarInt(p.x);
        buf.writeVarInt(p.z);
        buf.writeVarInt(p.sea);
        buf.writeByte(p.phase);
        buf.writeFloat(p.part);
        buf.writeFloat(p.size);
        buf.writeVarInt(p.vx);
        buf.writeFloat(p.vy);
        buf.writeVarInt(p.vz);
        buf.writeFloat(p.r);
        int n = Math.min(MOST, p.mouths.length / 3);
        buf.writeByte(n);
        for (int i = 0; i < 3 * n; i++) buf.writeFloat(p.mouths[i]);
    }

    public static IslandAgainPacket decode(FriendlyByteBuf buf) {
        return new IslandAgainPacket(buf.readVarInt(), buf.readLong(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readByte(),
                buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readFloat(), buf.readVarInt(), buf.readFloat(), mouths(buf));
    }

    private static float[] mouths(FriendlyByteBuf buf) {
        float[] m = new float[3 * Math.min(MOST, buf.readUnsignedByte())];
        for (int i = 0; i < m.length; i++) m[i] = buf.readFloat();
        return m;
    }

    public static void handle(IslandAgainPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.jeladastudios.ftsgeology.client.ClientSeaIslands.update(p)));
        ctx.get().setPacketHandled(true);
    }
}
