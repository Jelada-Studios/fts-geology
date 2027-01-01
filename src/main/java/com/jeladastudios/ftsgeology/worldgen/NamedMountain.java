// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary;
import com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;

import java.util.concurrent.atomic.LongAdder;

/**
 * A named mountain round a place, and how high up it a column stands: the share of its crop's height the crop's ground
 * reaches there, as its faces' rock is read (worlds since {@link WorldgenRevision#SHARP_LANDMARKS}).
 */
record NamedMountain(int which, double siteX, double siteZ, double c, double s, double mpb, double peak) {

    /** The named mountain whose crop a place may lie in, or null: none near, or a world made before the sharp ones. */
    static NamedMountain near(int x, int z) {
        if (!WorldgenRevision.has(WorldgenRevision.SHARP_LANDMARKS) || !DemLibrary.landmarksReady()) return null;
        long seed = TerrainContext.seed();
        GeologyParams p = TerrainContext.params();
        boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        if (!relief && p.horizontal() < 1.5) return null;
        LandmarkSites.Site site = LandmarkSites.near(seed, p, x, z);
        if (site == null) return null;
        double peak = DemLibrary.landmarkPeak(site.which());
        if (!(peak > 0)) return null;
        double mpb = relief ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.METRES_PER_BLOCK
                : TerrainFields.METRES_PER_BLOCK / p.horizontal();
        return new NamedMountain(site.which(), site.x(), site.z(), Math.cos(site.bearing()), Math.sin(site.bearing()), mpb, peak);
    }

    /** How high up its mountain a column's crop ground stands, 0 at the crop's floor and off it, 1 at its top. */
    double share(int x, int z) {
        double ex = (x - siteX) * mpb, ez = (z - siteZ) * mpb;
        double along = ex * c + ez * s, across = -ex * s + ez * c;
        return DemLibrary.landmark(which, along, across) / peak;
    }

    /** From what share of its height a named mountain's ground is its own body. */
    static final double BODY = 0.25;

    private static final LongAdder KEPT_OFF = new LongAdder();

    /**
     * Whether a column is kept free of hot ground (round 186): a hot spring, a geothermal basin's floor, a fumarole field
     * or a geyser. On Earth the springs round these mountains lie in the valleys, along the faults and low down (the
     * Rhone valley's at Leukerbad and Brigerbad, the Shigar and Hunza valleys' under the Karakoram), and none on the
     * mountains themselves; a geothermal basin on K2's south-western flank laid its sinter over the snow three thousand six
     * hundred metres up. Kept off a named mountain's own body, from a quarter of its height up, and off its snow, which its
     * own biome marks; its valleys keep theirs.
     */
    static boolean keepsHeatOff(LevelReader level, int x, int y, int z) {
        NamedMountain m = near(x, z);
        return m != null && m.heatOff(level, x, y, z);
    }

    /** {@link #keepsHeatOff} for a column of this mountain, its ground at {@code y}. */
    boolean heatOff(LevelReader level, int x, int y, int z) {
        boolean off = share(x, z) >= BODY || BareSummits.named(level.getBiome(new BlockPos(x, y + 1, z)));
        if (off) KEPT_OFF.increment();
        return off;
    }

    /** How many places hot ground was kept off the named mountains, for a test to read. */
    static long keptOff() {
        return KEPT_OFF.sum();
    }
}
