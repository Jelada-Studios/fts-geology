// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import java.util.List;

/**
 * The hilltop term of each marked experiment house in a chunk the quake shakes, set against the chunk's own.
 *
 * <p>The shaking of a chunk is read at its middle, and the hilltop term with it ({@link SiteResponse#topography}): a
 * chunk is sixteen blocks across, and on a ridge its middle may stand on the crest while one of its corners is well down
 * the side. For most of the world that is near enough. For a student's experiment it is not: two test houses in one
 * chunk, one on the crest and one at its foot, would be shaken as one, and the hilltop term the sheet writes for each
 * ({@code topo_amp}, from the house's own relief) would say nothing about what came down. So within the box of a marked
 * house ({@link ExperimentHouses}) the damage reads that house's relief instead of the chunk middle's, the same number
 * the sheet writes; every other column keeps the chunk's reading.</p>
 *
 * <p>Pure: the houses are looked up once for a chunk by {@link ShakingDamage}, and each column asks {@link #offset}.</p>
 */
public final class HouseHills {

    private HouseHills() {}

    /**
     * A marked house's columns, {@code minX..maxX} by {@code minZ..maxZ}, and how much more (or, below zero, less) its
     * own hilltop term shakes them than the chunk middle's does, in units of intensity.
     */
    public record Hill(int minX, int minZ, int maxX, int maxZ, double offset) {
        public boolean covers(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }

    /**
     * What a column's shaking differs by from the chunk's, in intensity: the offset of the first house whose box covers
     * it, 0 outside every house (and with no houses at all, the usual case, at no cost).
     */
    public static double offset(List<Hill> hills, int x, int z) {
        if (hills.isEmpty()) return 0.0;
        for (Hill h : hills) {
            if (h.covers(x, z)) return h.offset;
        }
        return 0.0;
    }

    /** The most any column is shaken over the chunk's reading, in intensity: 0 with no house shaken harder. */
    public static double mostAbove(List<Hill> hills) {
        double most = 0.0;
        for (Hill h : hills) most = Math.max(most, h.offset);
        return most;
    }

    /**
     * A house's offset: its own hilltop term less the chunk middle's, both in intensity. A house whose relief is not
     * known (NaN: no snapshot, or the ground round it was not loaded then) keeps the chunk's reading.
     */
    public static double offset(double houseRelief, double houseTerm, double chunkTerm) {
        return Double.isNaN(houseRelief) ? 0.0 : houseTerm - chunkTerm;
    }
}
