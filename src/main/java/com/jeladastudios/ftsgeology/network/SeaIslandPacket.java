// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * "An island is being born here and stands so far": sent every two seconds to everyone within two kilometres (round
 * 409). The jets, the steam and the bubbles are not sent: the client works them out from the seed and the world's clock
 * as the server does ({@code IslandJets}). Its shape comes the way every block does.
 *
 * @param stage {@code IslandClock.Stage}'s number, or {@link #OVER} for one not to be drawn any more
 * @param crest how high its crest stands, blocks over the sea
 * @param open  how far the breach in its ring stands open, 1 to 0
 * @param ahead whether a command is running it ahead: nothing is drawn of that
 * @param blast the game time of a blast from the lava's vent, just past or soon to come; 0 for none
 * @param vent  how high the lava stands over the sea at that vent, blocks
 * @param power how strong the eruption is just now, by an even growth's 1 ({@code IslandPulse})
 */
public record SeaIslandPacket(int id, long seed, int x, int z, int depth, float r, int sea, byte stage, float crest,
                              float open, boolean ahead, long blast, float vent, float power) {

    public static final byte OVER = -1;

    public static void encode(SeaIslandPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.id);
        buf.writeLong(p.seed);
        buf.writeVarInt(p.x);
        buf.writeVarInt(p.z);
        buf.writeVarInt(p.depth);
        buf.writeFloat(p.r);
        buf.writeVarInt(p.sea);
        buf.writeByte(p.stage);
        buf.writeFloat(p.crest);
        buf.writeFloat(p.open);
        buf.writeBoolean(p.ahead);
        buf.writeLong(p.blast);
        buf.writeFloat(p.vent);
        buf.writeFloat(p.power);
    }

    public static SeaIslandPacket decode(FriendlyByteBuf buf) {
        return new SeaIslandPacket(buf.readVarInt(), buf.readLong(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readFloat(), buf.readVarInt(), buf.readByte(), buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readLong(), buf.readFloat(),
                buf.readFloat());
    }

    public static void handle(SeaIslandPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.jeladastudios.ftsgeology.client.ClientSeaIslands.update(p)));
        ctx.get().setPacketHandled(true);
    }
}
