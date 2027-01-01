// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * Ground that is still moving, and the geothermal machinery that has to leave it alone.
 *
 * <p>While a quake applies and its debris settles, springs and volcanoes do not repair themselves:
 * rebuilding into moving ground only leaves wreckage. The deep plumbing survives, and the surface
 * expression comes back afterwards.</p>
 *
 * <p>A finished zone stays in the list as released, with a sequence number. A feature records the
 * number of the last quake it answered for, so a spring in a chunk that was unloaded at release
 * still gets its turn when the chunk comes back.</p>
 */
public final class QuakeQuiet {

    private QuakeQuiet() {}

    /** Ticks after the ground stops before anything may rebuild: time for talus and fluids to settle. */
    private static final int GRACE_TICKS = 600;

    /** Margin around the rupture, so features just outside the edits are covered too. */
    private static final int MARGIN = 48;

    /**
     * The longest a zone may stay quiet, in ticks. Settling in unloaded chunks is parked and may never
     * resume, so without a ceiling a zone could freeze every spring in it for good; with it, a mistake
     * costs at most a pool rebuilt early.
     */
    private static final int MAX_QUIET_TICKS = 1200;      // one minute

    /**
     * The longest a rupture is taken to go on moving its ground. Far longer than any does: only for one that was taken
     * out of the running without its zone being told, which kept its ground shut until the server stopped.
     */
    private static final long MAX_RUPTURE_TICKS = 72_000L;

    /** How long a released zone is remembered, so features in unloaded chunks still get their turn. */
    private static final long MEMORY_TICKS = 72_000L;   // an hour of game time

    /** Hard ceiling on remembered zones, so a very long-lived world cannot grow this without bound. */
    private static final int MAX_ZONES = 64;

    private enum Phase {
        /** The rupture is still being applied. */
        RUPTURING,
        /** Applied, but the debris is still coming down. */
        SETTLING,
        /** Debris landed; running out the grace period before anything is allowed to build. */
        GRACE,
        /** Quiet over. Features in here may act, once, and stamp this zone's sequence number. */
        RELEASED
    }

    private static final class Zone {
        final long sequence;
        final ResourceKey<Level> dimension;
        final int x;
        final int z;
        final int radius;
        final long radiusSq;
        /** The quake itself, for volcanoes deciding whether it set them off. */
        final double magnitude, ruptureLength;
        /** Whether a volcano may take this quake for one that sets it off: not an experiment's (Experiments). */
        boolean wakes = true;
        /** The rupture's own seed, by which a chunk of it written later knows its zone; 0 where it is not known. */
        long rupture;
        /** Game time it was opened at. */
        long openedAt;
        Phase phase = Phase.RUPTURING;
        /** Game time the grace period ends, and then the time the zone was released. */
        long graceEnds;
        long releasedAt;
        /** Game time this zone must release by, no matter what. See MAX_QUIET_TICKS. */
        long mustReleaseBy = Long.MAX_VALUE;

        Zone(long sequence, ResourceKey<Level> dimension, int x, int z, int radius, double magnitude,
             double ruptureLength) {
            this.sequence = sequence;
            this.dimension = dimension;
            this.x = x;
            this.z = z;
            this.radius = radius;
            this.radiusSq = (long) radius * radius;
            this.magnitude = magnitude;
            this.ruptureLength = ruptureLength;
        }

        boolean covers(ResourceKey<Level> dim, int px, int pz) {
            if (!dimension.equals(dim)) return false;
            long dx = px - x, dz = pz - z;
            return dx * dx + dz * dz <= radiusSq;
        }
    }

    private static final List<Zone> ZONES = new ArrayList<>();
    private static long nextSequence = 1L;

    /**
     * Opens a zone as a quake begins, held until the ground and its debris are both still; with {@code wakes} false no
     * volcano is set off by it. {@code rupture} is the quake's seed. The zone's number, for {@link #settling}.
     */
    public static synchronized long open(ServerLevel level, BlockPos epicentre, double ruptureLength, double magnitude,
                                         boolean wakes, long rupture) {
        int radius = (int) Math.round(ruptureLength / 2.0) + MARGIN;
        // Never under the world's clock: a spring keeps the number it last answered with its world, and numbered from one
        // after a restart the quakes that followed were all taken for ones it had answered.
        nextSequence = Math.max(nextSequence, level.getGameTime());
        Zone zone = new Zone(nextSequence++, level.dimension(),
                epicentre.getX(), epicentre.getZ(), radius, magnitude, ruptureLength);
        zone.wakes = wakes;
        zone.rupture = rupture;
        zone.openedAt = level.getGameTime();
        ZONES.add(zone);
        changed(level);
        return zone.sequence;
    }

    /**
     * A chunk of a rupture was written only now, as it loaded: a volcano or a spring on it answers for the quake as it
     * would have at the time. The rupture's zone where it is still remembered; else one of its own, once, which settles
     * like any other and sets no volcano off.
     */
    public static synchronized void replayed(ServerLevel level, BlockPos epicentre, double ruptureLength, double magnitude,
                                             long rupture) {
        for (Zone z : ZONES) {
            if (z.rupture == rupture && z.dimension.equals(level.dimension())) return;
        }
        settling(level, open(level, epicentre, ruptureLength, magnitude, false, rupture));
    }

    /** A released quake as a volcano sees it: how strong, how far, and how far out it could set one off. */
    public record Trigger(long sequence, double magnitude, double distance, double reach) {}

    /**
     * The newest released quake within reach of setting off a volcano at this column, or null. Reaches well past the
     * quiet zone, twice the rupture's length and more: big quakes wake volcanoes a long way off.
     */
    public static synchronized Trigger trigger(ServerLevel level, int x, int z) {
        Zone best = null;
        double bestD = 0.0;
        for (Zone zone : ZONES) {
            if (zone.phase != Phase.RELEASED || !zone.wakes || !zone.dimension.equals(level.dimension())) continue;
            double d = Math.hypot(x - zone.x, z - zone.z);
            if (d > triggerReach(zone)) continue;
            if (best == null || zone.sequence > best.sequence) {
                best = zone;
                bestD = d;
            }
        }
        return best == null ? null : new Trigger(best.sequence, best.magnitude, bestD, triggerReach(best));
    }

    private static double triggerReach(Zone zone) {
        return zone.ruptureLength * 2.0 + 200.0;
    }

    /** The rupture whose zone {@code sequence} is has finished applying, or was stopped. The zone now waits on the debris. */
    public static synchronized void settling(ServerLevel level, long sequence) {
        for (Zone z : ZONES) {
            if (z.phase == Phase.RUPTURING && z.sequence == sequence) {
                z.phase = Phase.SETTLING;
                // The clock starts when the ground stops, and it is what releases the zone.
                z.mustReleaseBy = level.getGameTime() + MAX_QUIET_TICKS;
                changed(level);
                return;
            }
        }
    }

    /**
     * Releases zones whose own debris has landed, and forgets very old ones. Each zone asks about its
     * own ground, not the server-wide queue.
     */
    public static synchronized void tick(ServerLevel level) {
        long now = level.getGameTime();
        for (Zone z : ZONES) {
            if (!z.dimension.equals(level.dimension())) continue;   // this level's clock only
            switch (z.phase) {
                case RUPTURING -> {
                    if (now - z.openedAt > MAX_RUPTURE_TICKS) settling(level, z.sequence);
                }
                case SETTLING -> {
                    // Queued settling may delay the zone, parked settling may not; the deadline wins.
                    if (now < z.mustReleaseBy
                            && (Weathering.pendingNear(level, z.x, z.z, z.radius)
                                || CaveCollapse.pendingNear(level, z.x, z.z, z.radius))) continue;
                    z.phase = Phase.GRACE;
                    z.graceEnds = now + GRACE_TICKS;
                }
                case GRACE -> {
                    if (now < z.graceEnds) continue;
                    z.phase = Phase.RELEASED;
                    z.releasedAt = now;
                    changed(level);
                }
                default -> { }
            }
        }
        // Forget the oldest once they are well past release.
        ZONES.removeIf(z -> z.phase == Phase.RELEASED
                && z.dimension.equals(level.dimension())
                && now - z.releasedAt > MEMORY_TICKS);
        // Cap the list, only ever dropping a zone already released.
        while (ZONES.size() > MAX_ZONES) {
            int oldest = -1;
            for (int i = 0; i < ZONES.size(); i++) {
                if (ZONES.get(i).phase != Phase.RELEASED) continue;
                if (oldest < 0 || ZONES.get(i).sequence < ZONES.get(oldest).sequence) oldest = i;
            }
            if (oldest < 0) break;      // all still live: keep them all rather than strand one
            ZONES.remove(oldest);
        }
    }

    /** Is this column inside ground still moving or settling? A released zone answers false. */
    public static synchronized boolean isQuiet(ServerLevel level, int x, int z) {
        if (ZONES.isEmpty()) return false;
        for (Zone zone : ZONES) {
            if (zone.phase == Phase.RELEASED) continue;
            if (zone.covers(level.dimension(), x, z)) return true;
        }
        return false;
    }

    public static boolean isQuiet(ServerLevel level, BlockPos pos) {
        return isQuiet(level, pos.getX(), pos.getZ());
    }

    /**
     * The sequence number of the newest released quake over this column, or 0. Running and settling
     * zones are invisible here. Greater than a feature's own stamp means a quake it has not answered
     * for yet; a count rather than a clock, so unloaded chunks catch up later.
     */
    public static synchronized long released(ServerLevel level, int x, int z) {
        long newest = 0L;
        for (Zone zone : ZONES) {
            if (zone.phase != Phase.RELEASED) continue;
            if (!zone.covers(level.dimension(), x, z)) continue;
            newest = Math.max(newest, zone.sequence);
        }
        return newest;
    }

    /**
     * Ticks since the newest released quake over this column was let go, or -1 where none is remembered. For features
     * that wait on the settling a zone was let go with still running, and must stop waiting some time.
     */
    public static synchronized long sinceReleased(ServerLevel level, int x, int z) {
        long newest = Long.MIN_VALUE;
        for (Zone zone : ZONES) {
            if (zone.phase != Phase.RELEASED) continue;
            if (!zone.covers(level.dimension(), x, z)) continue;
            newest = Math.max(newest, zone.releasedAt);
        }
        return newest == Long.MIN_VALUE ? -1L : Math.max(0L, level.getGameTime() - newest);
    }

    /** Drops every zone. For {@code /geology quake cancel}, and for world unload. */
    public static synchronized void clear() {
        ZONES.clear();
    }

    // === Kept with the world ================================================

    /**
     * The zones of a level's quakes, kept with it: a volcano or a spring that had not answered for a quake before the
     * server stopped never did, its lake gone or its pool at the old level for good. One still shut as the server
     * stopped is let go when it starts again: nothing of its quake moves any more but what waits for its chunks.
     */
    private static final class Kept extends net.minecraft.world.level.saveddata.SavedData {
        private final ResourceKey<Level> dimension;

        Kept(ResourceKey<Level> dimension) {
            this.dimension = dimension;
        }

        @Override
        public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag) {
            tag.put("zones", write(dimension));
            return tag;
        }
    }

    private static final String DATA = "fts_geology_quake_zones";

    private static synchronized net.minecraft.nbt.ListTag write(ResourceKey<Level> dimension) {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (Zone z : ZONES) {
            if (!z.dimension.equals(dimension)) continue;
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
            t.putLong("sequence", z.sequence);
            t.putInt("x", z.x);
            t.putInt("z", z.z);
            t.putInt("radius", z.radius);
            t.putDouble("m", z.magnitude);
            t.putDouble("length", z.ruptureLength);
            t.putBoolean("wakes", z.wakes);
            t.putLong("rupture", z.rupture);
            t.putLong("released", z.phase == Phase.RELEASED ? z.releasedAt : -1L);
            list.add(t);
        }
        return list;
    }

    private static synchronized void read(ServerLevel level, net.minecraft.nbt.ListTag list) {
        for (int i = 0; i < list.size(); i++) {
            net.minecraft.nbt.CompoundTag t = list.getCompound(i);
            Zone z = new Zone(t.getLong("sequence"), level.dimension(), t.getInt("x"), t.getInt("z"), t.getInt("radius"),
                    t.getDouble("m"), t.getDouble("length"));
            z.wakes = t.getBoolean("wakes");
            z.rupture = t.getLong("rupture");
            z.phase = Phase.RELEASED;
            z.releasedAt = t.getLong("released") >= 0 ? t.getLong("released") : level.getGameTime();
            ZONES.add(z);
            nextSequence = Math.max(nextSequence, z.sequence + 1);
        }
    }

    private static void changed(ServerLevel level) {
        kept(level).setDirty();
    }

    private static Kept kept(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(t -> {
            read(level, t.getList("zones", net.minecraft.nbt.Tag.TAG_COMPOUND));
            return new Kept(level.dimension());
        }, () -> new Kept(level.dimension()), DATA);
    }

    /** Takes up again what each level kept, as the server starts. */
    public static void restore(net.minecraft.server.MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) kept(level);
    }
}
