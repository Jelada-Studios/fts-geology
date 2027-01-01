// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Where a rupture's movement dies away towards a river or a lake. Their water keeps the level the network gives it, and
 * a river this flat could not lose eight blocks over any length a player would see: let down with a rift's floor it stood
 * over the dropped ground in a ribbon, with no way on past the far rim. So the ground comes down beside the river in a
 * slope, as if the river had built up its own bed through the valley, and neither the water nor its banks are touched.
 *
 * <p>The network is asked on a worker thread when the quake sets off, on a grid over the corridor, loaded or not; a
 * chunk replayed later reads the same answer.</p>
 */
public final class RiverShield {

    /** The grid asked, in blocks. */
    private static final int CELL = 4;
    /** Ground this near the water does not move, and this much further on it moves in full. */
    private static final double BANK = 2.0, RAMP = 16.0;
    /** A stream this narrow has no middle to stand proud of its banks: it comes down with the ground. */
    private static final double NARROW = 2.5;

    private final CompletableFuture<Long2ByteOpenHashMap> near;

    private RiverShield(CompletableFuture<Long2ByteOpenHashMap> near) {
        this.near = near;
    }

    /** Starts reading the rivers along a rupture. Server thread; the reading is not on it. */
    public static RiverShield survey(ServerLevel level, List<QuakePlanner.TracePoint> trace, FaultType type, double magnitude) {
        if (!Level.OVERWORLD.equals(level.dimension()) || !GeologyWorld.isOwn(level) || !RiverNetwork.ready()) return new RiverShield(CompletableFuture.completedFuture(new Long2ByteOpenHashMap()));
        List<QuakePlanner.TracePoint> points = List.copyOf(trace);
        int band = QuakePlanner.deformationHalfWidth(type, magnitude) + CELL;
        return new RiverShield(CompletableFuture.supplyAsync(() -> read(points, band), net.minecraft.Util.backgroundExecutor())
                .exceptionally(t -> {
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Rivers along a rupture not read: {}", t.toString());
                    return new Long2ByteOpenHashMap();
                }));
    }

    private static Long2ByteOpenHashMap read(List<QuakePlanner.TracePoint> trace, int band) {
        Long2ByteOpenHashMap near = new Long2ByteOpenHashMap();
        LongOpenHashSet asked = new LongOpenHashSet();
        for (QuakePlanner.TracePoint tp : trace) {
            int gx1 = Math.floorDiv(tp.x() - band, CELL), gx2 = Math.floorDiv(tp.x() + band, CELL) + 1;
            int gz1 = Math.floorDiv(tp.z() - band, CELL), gz2 = Math.floorDiv(tp.z() + band, CELL) + 1;
            for (int gx = gx1; gx <= gx2; gx++) {
                for (int gz = gz1; gz <= gz2; gz++) {
                    long k = key(gx, gz);
                    if (!asked.add(k)) continue;
                    double off = RiverNetwork.offWater(gx * CELL, gz * CELL, NARROW);
                    if (off < BANK + RAMP) near.put(k, (byte) off);
                }
            }
        }
        return near;
    }

    private static long key(int gx, int gz) {
        return ((long) gx << 32) ^ (gz & 0xFFFFFFFFL);
    }

    public boolean ready() {
        return near.isDone();
    }

    /** Waits for the reading. Not on the server thread. */
    void await() {
        near.join();
    }

    /** How much of its movement a column takes, 0 to 1. Only once {@link #ready}. */
    double factor(int x, int z) {
        Long2ByteOpenHashMap m = near.getNow(null);
        if (m == null || m.isEmpty()) return 1.0;
        int gx = Math.floorDiv(x, CELL), gz = Math.floorDiv(z, CELL);
        double fx = (x - gx * CELL) / (double) CELL, fz = (z - gz * CELL) / (double) CELL;
        double far = BANK + RAMP;
        double off = Mth.lerp(fz, Mth.lerp(fx, read(m, gx, gz, far), read(m, gx + 1, gz, far)),
                Mth.lerp(fx, read(m, gx, gz + 1, far), read(m, gx + 1, gz + 1, far)));
        double t = Mth.clamp((off - BANK) / RAMP, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double read(Long2ByteOpenHashMap m, int gx, int gz, double far) {
        long k = key(gx, gz);
        return m.containsKey(k) ? m.get(k) : far;
    }
}
