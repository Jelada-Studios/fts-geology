// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import com.jeladastudios.ftsgeology.volcano.preview.CurrentRunout;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Where a great eruption's pyroclastic current runs over the land (volcano.preview.CurrentRunout), for the clients to
 * draw its cloud where the server burns the ground: the field's arrivals, a cell at a time, each sent as its step from
 * the one before (as CalderaGroundPacket's heights are), so the some twenty thousand of them go in about a byte each,
 * far under the most one packet may hold. A field of no cells says the eruption's current keeps to the plain ellipse.
 *
 * @param seed    the scene's seed, so the client knows which scene it belongs to
 * @param originX the vent's middle, x
 * @param originZ the vent's middle, z
 * @param turn    how the grid lies, radians
 * @param full    the current's full reach (the eruption's space)
 * @param nu      cells along the current's long way
 * @param nv      cells across it
 * @param cell    blocks between cells
 * @param arrive  each cell's arrival, in {@link #STEPS}ths of the full reach, u fastest
 */
public record CurrentFieldPacket(long seed, double originX, double originZ, float turn, double full, int nu, int nv,
                                 double cell, short[] arrive) {

    /** Steps the full reach is cut into: under a block on a Plinian eruption's flat ground, some three on a caldera's. */
    public static final int STEPS = 2_048;
    /** The most cells along a side a packet is read with: no client makes room for more. */
    public static final int MOST_CELLS = 512;

    /** The field of a scene's current, or none ({@code field} null: the ellipse). */
    public static CurrentFieldPacket of(long seed, double full, CurrentRunout.Field field) {
        if (field == null) return new CurrentFieldPacket(seed, 0, 0, 0, full, 0, 0, 1, new short[0]);
        short[] a = new short[field.nu * field.nv];
        for (int j = 0; j < field.nv; j++) {
            for (int i = 0; i < field.nu; i++) {
                a[j * field.nu + i] = (short) Math.round(Math.min(CurrentRunout.NEVER, field.arriveAt(i, j)) * STEPS);
            }
        }
        return new CurrentFieldPacket(seed, field.ox, field.oz, (float) field.turn, full, field.nu, field.nv, field.cell, a);
    }

    /** The field as the client reads it: its arrivals only (the ground and the bed are the server's), null for none. */
    public CurrentRunout.Field field() {
        if (nu < 2 || nv < 2) return null;
        float[] a = new float[arrive.length];
        for (int k = 0; k < a.length; k++) a[k] = arrive[k] / (float) STEPS;
        return CurrentRunout.Field.arrivals(nu, nv, cell, originX, originZ, turn, a);
    }

    public static void encode(CurrentFieldPacket p, FriendlyByteBuf buf) {
        buf.writeLong(p.seed);
        buf.writeDouble(p.originX);
        buf.writeDouble(p.originZ);
        buf.writeFloat(p.turn);
        buf.writeDouble(p.full);
        buf.writeVarInt(p.nu);
        buf.writeVarInt(p.nv);
        buf.writeDouble(p.cell);
        int before = 0;
        for (int i = 0; i < p.nu * p.nv; i++) {
            int step = p.arrive[i] - before;
            // Zig-zag, so a small step down is as short as a small step up.
            buf.writeVarInt((step << 1) ^ (step >> 31));
            before = p.arrive[i];
        }
    }

    public static CurrentFieldPacket decode(FriendlyByteBuf buf) {
        long seed = buf.readLong();
        double ox = buf.readDouble(), oz = buf.readDouble();
        float turn = buf.readFloat();
        double full = buf.readDouble();
        int nu = buf.readVarInt(), nv = buf.readVarInt();
        double cell = buf.readDouble();
        if (nu < 0 || nv < 0 || nu > MOST_CELLS || nv > MOST_CELLS || !(cell > 0)) {
            throw new IllegalArgumentException("current field " + nu + " by " + nv);
        }
        short[] arrive = new short[nu * nv];
        int before = 0;
        for (int i = 0; i < arrive.length; i++) {
            int z = buf.readVarInt();
            before += (z >>> 1) ^ -(z & 1);
            arrive[i] = (short) before;
        }
        return new CurrentFieldPacket(seed, ox, oz, turn, full, nu, nv, cell, arrive);
    }

    public static void handle(CurrentFieldPacket packet, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.jeladastudios.ftsgeology.client.ClientCurrentField.receive(packet)));
        context.get().setPacketHandled(true);
    }
}
