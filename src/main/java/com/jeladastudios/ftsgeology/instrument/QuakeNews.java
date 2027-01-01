// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Who learns a quake's size and place. Without an instrument a person feels a quake -- the P wave's jolt, then the S
 * wave's shaking, and how hard -- but cannot tell how big it was or where: that is read off a seismograph. So it is
 * told to a player standing near a seismograph that recorded it, or near a station terminal on the network, which reads
 * every seismograph that did; the others are told only what they felt.
 */
public final class QuakeNews {

    private QuakeNews() {}

    /** How near an instrument a player reads it, in blocks. */
    public static final int READ = 32;

    /**
     * The tick a player learns a quake's size and place -- near a listening seismograph that heard it, or near a
     * terminal on the network when any seismograph did -- its waves having left the rupture at {@code leaves}; never
     * ({@link Long#MAX_VALUE}) where they do not. A seismograph knows of a quake when its P wave reaches it, and its
     * size from the first seconds of that wave, as an early warning system does: nobody is told before the ground has
     * broken, and at the rupture itself the strong shaking comes hard on the news. At once where the config does not
     * ask for an instrument.
     */
    public static long informedAt(ServerLevel level, ServerPlayer p, double x, double z, double magnitude, double depthMetres,
                                  long leaves) {
        if (!GeyserConfig.QUAKE_INFO_NEEDS_INSTRUMENT.get()) return leaves;
        double hears = GeyserConfig.SEISMOGRAPH_RANGE.get();
        BlockPos at = p.blockPosition();
        long near = Long.MAX_VALUE, any = Long.MAX_VALUE;
        for (BlockPos s : SeismicStations.listening(level.dimension())) {
            if (!heardAt(s, x, z, magnitude, depthMetres, hears)) continue;
            double flat = Math.hypot(s.getX() - x, s.getZ() - z);
            long t = leaves + Math.round(SeismicWave.hypocentralMetres(flat, depthMetres) / SeismicWave.VP * 20.0) + SIZING;
            any = Math.min(any, t);
            if (s.distSqr(at) <= (double) READ * READ) near = Math.min(near, t);
        }
        if (near != Long.MAX_VALUE) return near;
        // A terminal on the network reads every seismograph that heard it, the first to.
        return any != Long.MAX_VALUE && StationNetwork.terminalNear(level, at, READ) ? any : Long.MAX_VALUE;
    }

    /** Ticks of the P wave a station reads a quake's size off: two seconds. */
    private static final long SIZING = 40;

    /** Whether a seismograph here draws a quake out of its paper's own noise. */
    static boolean heardAt(BlockPos station, double x, double z, double magnitude, double depthMetres, double hears) {
        double flat = Math.hypot(station.getX() - x, station.getZ() - z);
        if (flat > hears) return false;
        double amp = Math.min(SeismicWave.CLIP_MM, SeismicWave.amplitudeMm(magnitude, SeismicWave.hypocentralMetres(flat, depthMetres)));
        return SeismicWave.detectable(amp);
    }
}
