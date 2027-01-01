// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * The last quakes that broke the ground in a dimension, kept with the world: when each one's ground moved, where its
 * rupture ran, how large it was and whether it was an aftershock. What the risk panel's time terms are read from
 * ({@link DynamicRisk}): the time since the last quake at a place, and the aftershock rate a large one there still has.
 * The seismographs' own log ({@code SeismicNetwork}) is kept for the session only, and holds the small quakes and the
 * far ones nobody felt too; this holds only the quakes whose ground broke, natural, aftershock or an experiment's fixed
 * one, and outlasts a restart, as an experiment may.
 *
 * <p>Small: {@link #MOST} quakes at most, the oldest let go first. Written once a quake, on the server thread; read by
 * the panel every few seconds at most, a walk through those few.</p>
 */
public final class QuakeHistory extends SavedData {

    /** How many quakes are kept at most. */
    static final int MOST = 64;
    /** How far from its rupture a quake counts as one "here", blocks, at least: a stretch of boundary. */
    static final int NEAR = 256;

    /**
     * One quake: the game time its ground moved (after the warning), its rupture as three points (its two ends and its
     * middle), how far from that line it counts as one here ({@code zone}, blocks), its magnitude, kind and whether it
     * was an aftershock.
     */
    public record Entry(long at, int x1, int z1, int xm, int zm, int x2, int z2, double zone, double magnitude,
                        FaultType type, boolean aftershock) {

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("At", at);
            t.putIntArray("Line", new int[]{x1, z1, xm, zm, x2, z2});
            t.putDouble("Zone", zone);
            t.putDouble("M", magnitude);
            t.putString("Type", type.name());
            t.putBoolean("After", aftershock);
            return t;
        }

        static Entry load(CompoundTag t) {
            int[] l = t.getIntArray("Line");
            if (l.length < 6) l = new int[6];
            FaultType type;
            try {
                type = FaultType.valueOf(t.getString("Type"));
            } catch (IllegalArgumentException e) {
                type = FaultType.TRANSFORM;
            }
            return new Entry(t.getLong("At"), l[0], l[1], l[2], l[3], l[4], l[5], t.getDouble("Zone"), t.getDouble("M"),
                    type, t.getBoolean("After"));
        }

        /** Blocks from a place to the rupture, the two straight pieces from each end to its middle. */
        public double distance(double x, double z) {
            return Math.min(toSegment(x, z, x1, z1, xm, zm), toSegment(x, z, xm, zm, x2, z2));
        }

        /** Whether a place is near enough the rupture for this quake to count as one there. */
        public boolean covers(double x, double z) {
            return distance(x, z) <= zone;
        }
    }

    /** Blocks from a point to a straight piece between two others. */
    static double toSegment(double px, double pz, double ax, double az, double bx, double bz) {
        double dx = bx - ax, dz = bz - az;
        double len2 = dx * dx + dz * dz;
        double t = len2 <= 0 ? 0.0 : Math.max(0.0, Math.min(1.0, ((px - ax) * dx + (pz - az) * dz) / len2));
        return Math.hypot(px - (ax + t * dx), pz - (az + t * dz));
    }

    /** Oldest first. */
    private final List<Entry> entries = new ArrayList<>();

    static QuakeHistory load(CompoundTag tag) {
        QuakeHistory h = new QuakeHistory();
        for (Tag t : tag.getList("Quakes", Tag.TAG_COMPOUND)) h.entries.add(Entry.load((CompoundTag) t));
        return h;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Entry e : entries) list.add(e.save());
        tag.put("Quakes", list);
        return tag;
    }

    private static QuakeHistory of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(QuakeHistory::load, QuakeHistory::new, "fts_geology_quake_history");
    }

    /**
     * A quake has broken the ground along {@code trace}, its ground moving at {@code at}: kept. It counts as one "here"
     * within {@link #NEAR} blocks of its rupture, or as far as its aftershocks are spread to either side of it where that
     * is further ({@code Aftershocks}: the ground the quake moved). Server thread.
     */
    public static void record(ServerLevel level, List<QuakePlanner.TracePoint> trace, FaultType type, double magnitude,
                              long at, boolean aftershock) {
        if (trace.isEmpty()) return;
        QuakePlanner.TracePoint a = trace.get(0), m = trace.get(trace.size() / 2), b = trace.get(trace.size() - 1);
        double zone = Math.max(NEAR, QuakePlanner.deformationHalfWidth(type, magnitude));
        QuakeHistory h = of(level);
        h.entries.add(new Entry(at, a.x(), a.z(), m.x(), m.z(), b.x(), b.z(), zone, magnitude, type, aftershock));
        while (h.entries.size() > MOST) h.entries.remove(0);
        h.setDirty();
    }

    /** The quakes kept in a dimension, oldest first; empty where none has been. Loads nothing. */
    public static List<Entry> all(ServerLevel level) {
        QuakeHistory h = level.getDataStorage().get(QuakeHistory::load, "fts_geology_quake_history");
        return h == null ? List.of() : List.copyOf(h.entries);
    }
}
