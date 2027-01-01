// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * The relief world's Yellowstone read as the hotspot it stands for. Its caldera sits on a swell the hot spot raised
 * ({@link ReliefYellowstone}), but it is laid out by its own search and is no cell of the plume grid
 * ({@link HotspotMap}), so the commands and maps that tell a player where the hotspots are knew nothing of it.
 *
 * <p>This is for those readers only: {@code /geology find hotspot}, {@code /geology plate}, the plate maps in chat and
 * on a map item, and the public API's plume strength. The generator goes on reading {@link HotspotMap} as before, so a
 * world opened with this makes the same ground: nothing here is asked while a chunk is built.</p>
 *
 * <p>Its strength is a dome over the swell, 1 at the caldera's middle falling to 0 at the swell's edge
 * ({@link ReliefYellowstone#SWELL}), as a plume's is over {@code hotspotRadius}; it counts whatever the
 * {@code hotspotsEnabled} setting says, since the caldera stands in the world either way.</p>
 */
public final class YellowstoneHotspot {

    private YellowstoneHotspot() {}

    /** How far from the caldera's middle the hotspot reaches, blocks: the swell it raised. */
    public static final double RADIUS = ReliefYellowstone.SWELL;

    /** The caldera's middle in this level, {x, z}; null where there is none (not a relief world, not the overworld). */
    public static int[] centre(ServerLevel level) {
        if (!Level.OVERWORLD.equals(level.dimension())) return null;
        ReliefYellowstone.Site s = ReliefYellowstone.site();
        return s == null ? null : new int[]{s.x(), s.z()};
    }

    /** How strong Yellowstone's hotspot is under a column, 0 off its swell to 1 at the caldera's middle. */
    public static double strength(ServerLevel level, int x, int z) {
        int[] c = centre(level);
        return c == null ? 0.0 : dome(Math.hypot(x - c[0], z - c[1]), RADIUS);
    }

    /**
     * The hotspot reading of a column with Yellowstone counted: {@link HotspotMap#sample} where a plume of the grid is
     * the stronger, Yellowstone's dome where it is.
     */
    public static HotspotMap.Hotspot sample(ServerLevel level, int x, int z) {
        HotspotMap.Hotspot plume = HotspotMap.sample(level, x, z);
        int[] c = centre(level);
        if (c == null) return plume;
        double d = Math.hypot(x - c[0], z - c[1]);
        return merge(plume, dome(d, RADIUS), d);
    }

    /** Whether Yellowstone is the hotspot a column reads, the plume grid's being weaker there. */
    public static boolean named(ServerLevel level, int x, int z) {
        int[] c = centre(level);
        if (c == null) return false;
        double ys = dome(Math.hypot(x - c[0], z - c[1]), RADIUS);
        return ys > 0 && ys >= HotspotMap.sample(level, x, z).strength();
    }

    /** A dome of strength: 1 at its middle, falling evenly to 0 at {@code radius} and nothing past it. */
    static double dome(double distance, double radius) {
        if (radius <= 0 || distance >= radius) return 0.0;
        return 1.0 - Math.max(0.0, distance) / radius;
    }

    /**
     * The stronger of a plume grid reading and Yellowstone's dome {@code ys} at {@code distance} blocks from its middle:
     * Yellowstone read as a live plume, not on a trail, when it is the stronger; the plume's reading untouched otherwise.
     */
    static HotspotMap.Hotspot merge(HotspotMap.Hotspot plume, double ys, double distance) {
        if (ys <= 0 || ys <= plume.strength()) return plume;
        return new HotspotMap.Hotspot(ys, distance, 0.0, false);
    }
}
