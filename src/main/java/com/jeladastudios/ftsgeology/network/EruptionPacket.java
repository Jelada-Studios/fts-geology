// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * "This volcano is doing this": the state its smoke is drawn from, rather than the smoke itself.
 *
 * <h2>Why the server stopped sending smoke</h2>
 * The eruption column used to be particles sent from the server, per player, every other tick: six
 * segments of black smoke and three of pale cloud, each a packet, around ninety a second for anyone
 * within reach - before the throat, the fumaroles and the falling ash. It also meant vanilla's campfire
 * smoke, because a server can only name particles, not decide how they move.
 *
 * <p>Now the core sends what it is doing every two seconds and the client draws the rest at its own
 * frame rate with the mod's own particles. If the heartbeat stops - the player walked away, the
 * volcano went quiet, the chunk unloaded - the smoke simply stops being made.</p>
 *
 * @param summit    the block over the volcano's core: which volcano it is, and round which its crater lies
 * @param vent      where in that crater it erupts (CraterMouth, round 416): the lava lake's highest block at its middle,
 *                  or the open block over a dry crater's floor. Its smoke, its fountain and its bursts rise from there.
 * @param phase     0 over, 1 rumbling, 2 erupting
 * @param windX     the wind over the summit now (VolcanoEruption.windNow): a unit vector in a steady wind, shorter
 *                  in a lighter one
 * @param ashfall   whether ash is falling downwind, so the air can agree with the ground
 * @param fumaroles packed positions of the chimney bases on the flanks
 * @param age       ticks the eruption has been going, so the column can climb
 * @param left      ticks the eruption has still to run, for a viewer who walks out of the range the core ticks in
 * @param explosive a stratovolcano or a caldera: a tall column with a cloud spreading from its top, and lightning
 * @param unrest    how far a restless volcano's waking has gone, 0 as it starts to 1 as it erupts (VolcanoSigns)
 * @param plinian   it wakes for a great Plinian eruption: its signs grow larger and its fumaroles fall quiet at the end
 * @param blasts    how many steam blasts its waking has thrown (phreatic explosions): a new one is drawn as it comes
 * @param row       the vents of a flank eruption (round 418, FlankVent), the blocks over their ground, the one that
 *                  stays longest first: where steam rises while it wakes, where its fountains play once it erupts, its
 *                  crater then only smoking; empty for an eruption from the crater
 */
public record EruptionPacket(BlockPos summit, BlockPos vent, byte phase, float magnitude, float windX, float windZ,
                             boolean ashfall, long[] fumaroles, int age, int left, boolean explosive, float unrest,
                             boolean plinian, int blasts, byte style, long[] row) {

    /** Never more vents than this in one packet; a row has six at most. */
    private static final int MAX_ROW = 8;

    /** Whether it erupts, or is to erupt, from its flank. */
    public boolean onFlank() {
        return row.length > 0;
    }

    /** How it erupts (EruptionStyle), from the byte it is told by. */
    public com.jeladastudios.ftsgeology.volcano.EruptionStyle eruptionStyle() {
        return com.jeladastudios.ftsgeology.volcano.EruptionStyle.byId(style);
    }

    /** How far out ash settles thickly enough to lie, blocks. */
    public static double ashReach(double magnitude) {
        return Math.min(40 + magnitude * 8, 160);
    }

    /** How far out ash still hangs in the air and comes down a flake at a time, blocks. */
    public static double ashHaze(double magnitude) {
        return ashReach(magnitude) * 3;
    }

    /** Never more chimneys than this in one packet; a cone carries about ten. */
    private static final int MAX_FUMAROLES = 32;

    public static void encode(EruptionPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.summit);
        buf.writeBlockPos(p.vent);
        buf.writeByte(p.phase);
        buf.writeFloat(p.magnitude);
        buf.writeFloat(p.windX);
        buf.writeFloat(p.windZ);
        buf.writeBoolean(p.ashfall);
        long[] f = p.fumaroles.length > MAX_FUMAROLES ? java.util.Arrays.copyOf(p.fumaroles, MAX_FUMAROLES) : p.fumaroles;
        buf.writeLongArray(f);
        buf.writeVarInt(p.age);
        buf.writeVarInt(p.left);
        buf.writeBoolean(p.explosive);
        buf.writeFloat(p.unrest);
        buf.writeBoolean(p.plinian);
        buf.writeVarInt(p.blasts);
        buf.writeByte(p.style);
        buf.writeLongArray(p.row.length > MAX_ROW ? java.util.Arrays.copyOf(p.row, MAX_ROW) : p.row);
    }

    public static EruptionPacket decode(FriendlyByteBuf buf) {
        return new EruptionPacket(buf.readBlockPos(), buf.readBlockPos(), buf.readByte(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readBoolean(), buf.readLongArray(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                buf.readFloat(), buf.readBoolean(), buf.readVarInt(), buf.readByte(), buf.readLongArray());
    }

    public static void handle(EruptionPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                // Guarded for the same reason as ShakePacket: the class it reaches is client-only.
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> com.jeladastudios.ftsgeology.client.ClientEruptions.update(p)));
        ctx.get().setPacketHandled(true);
    }
}
