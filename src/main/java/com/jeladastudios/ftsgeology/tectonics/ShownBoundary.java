// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import net.minecraft.server.level.ServerLevel;

/**
 * The plate boundary nearest a column as the ground shows it, for everything that reads a fault while the game runs:
 * an experiment's fixed quake ({@code /geology quake fixed}), a lesson's ({@code FtsGeologyApi#nearestBoundary}), nature's
 * own quakes and their clocks (round 363), the risk score, the fault compass, the plate command and the API's plate
 * reading. Nothing here touches the terrain: the generator reads {@link PlateSample} as it always did, and a world
 * generates the same blocks.
 *
 * <p>Two things differ from that reading (measured in round 362, seed 12345, relief world):</p>
 * <ul>
 *   <li><b>The line's direction.</b> The relief world reads its plates on bent coordinates ({@code LargeForm.warpX}),
 *   so the boundary the ground was cut along bends, while the plate model's normal is the straight bisector's on the
 *   bent coordinates. Taken straight, it was 13 to 55 degrees off the line as it lies in the world, more near a bend.
 *   Here the direction comes from how the distance to the line changes across the column itself, a few blocks each
 *   way: the slope of the distance points straight away from the line as it lies, bent or not, and the distance over
 *   that slope is how far the line is.</li>
 *   <li><b>A named mountain's fault off its own ground.</b> Everest's thrust, K2's and the Matterhorn's fault are laid
 *   at their true distance from the summit, kilometres out past the mountain's crop, square to the crop's own bearing,
 *   which is drawn by chance. There the ground is the relief world's own belt, often running another way: at 150, -150
 *   of seed 12345 Everest's thrust crossed the belt nearly square. Here a named mountain's reading is taken only on the
 *   mountain's own ground, where its range is what the ground shows; elsewhere the plates'.</li>
 * </ul>
 */
public final class ShownBoundary {

    private ShownBoundary() {}

    /** Blocks either side of the column the distance to the line is read at, for its slope. */
    static final int SLOPE = 24;
    /** How many steps the walk to the line takes at most, and how near the line it stops. */
    private static final int WALK_STEPS = 8;
    private static final double ON_LINE = 2.0;

    /**
     * The nearest boundary from a column. {@code distance} is blocks to its line, straight across as the line lies;
     * {@code normalX, normalZ} the way to the line (a unit vector), {@code strikeX, strikeZ} the way the line runs;
     * {@code sample} the reading the kind and the plates come from; {@code landmark} whether it is a named mountain's.
     */
    public record Reading(FaultType type, double distance, double normalX, double normalZ, double strikeX, double strikeZ,
                          PlateSample sample, boolean landmark) {

        /**
         * The reading as a plate sample, for the readers written against one: the plates, the kind, the motion and the
         * stress as the reading's own sample has them, the distance and the way across as the line lies. The fault zone
         * ({@code faultType()}) stays the sample's.
         */
        public PlateSample asSample() {
            PlateSample s = sample;
            return new PlateSample(s.plateId(), s.plateKind(), s.plateVelX(), s.plateVelZ(), s.neighbourId(), s.neighbourKind(),
                    s.faultType(), distance, s.convergence(), s.shear(), normalX, normalZ, s.stress(), s.along(), s.beyond());
        }
    }

    /** A point on the nearest boundary's line, how far it lies from where the walk began, and the reading there. */
    public record OnLine(double x, double z, double walked, Reading reading) {}

    /**
     * The reading at a column as a plate sample ({@link Reading#asSample}), for the quakes nature sets off, their
     * clocks, the instruments and the commands that read a fault's direction. Five plate readings a call. Any thread.
     */
    public static PlateSample sample(ServerLevel level, int x, int z) {
        return at(level, x, z).asSample();
    }

    /**
     * The plate reading a column's boundary is read from, with no slope read: a named mountain's on its own ground, the
     * plates' elsewhere. For what needs the kind, the plates and how far the line is but not its direction: one plate
     * reading a call, as {@link LandmarkFaults#sample} was. Any thread.
     */
    public static PlateSample plates(ServerLevel level, int x, int z) {
        return sample(level, x, z, onLandmark(level, x, z));
    }

    /** As {@link #plates}, from the cached plate readings: for maps drawn pixel by pixel. */
    public static PlateSample platesCached(ServerLevel level, int x, int z) {
        return onLandmark(level, x, z) ? LandmarkFaults.sampleCached(level, x, z) : TectonicMap.sampleCached(level, x, z);
    }

    /** The reading at a column. Any thread. */
    public static Reading at(ServerLevel level, int x, int z) {
        boolean landmark = onLandmark(level, x, z);
        PlateSample s = sample(level, x, z, landmark);
        long own = s.plateId();
        double px = signed(level, x + SLOPE, z, own, landmark), mx = signed(level, x - SLOPE, z, own, landmark);
        double pz = signed(level, x, z + SLOPE, own, landmark), mz = signed(level, x, z - SLOPE, own, landmark);
        double[] n = fromSlope(px, mx, pz, mz, SLOPE, s.faultDistance(), -s.faultNormalX(), -s.faultNormalZ());
        // fromSlope gives the way away from the line; the reading gives the way to it, as PlateSample does.
        double nx = -n[0], nz = -n[1];
        return new Reading(s.boundaryType(), n[2], nx, nz, -nz, nx, s, landmark);
    }

    /**
     * Walks from a point to the nearest boundary's line, a few steps, each straight across the line as it lies where the
     * step starts. Null where the walk would go further than {@code reach} blocks. Any thread.
     */
    public static OnLine nearest(ServerLevel level, double x, double z, double reach) {
        double x0 = x, z0 = z;
        Reading r = at(level, (int) Math.floor(x), (int) Math.floor(z));
        for (int i = 0; i < WALK_STEPS && r.distance() > ON_LINE; i++) {
            x += r.normalX() * r.distance();
            z += r.normalZ() * r.distance();
            if (Math.hypot(x - x0, z - z0) > reach * 1.5) return null;
            r = at(level, (int) Math.floor(x), (int) Math.floor(z));
        }
        double walked = Math.hypot(x - x0, z - z0);
        return walked > reach ? null : new OnLine(x, z, walked, r);
    }

    /**
     * The way straight away from a line and how far it is, from the distance to it read either side of a column:
     * {@code px, mx} at {@code h} blocks east and west, {@code pz, mz} south and north, each counted below zero across the
     * line. Returns {x, z, distance}: the unit vector up the slope, and {@code distance} over the slope's steepness (the
     * distance the line truly lies at where the reading's distance is a bent one). Where the slope cannot be read (a
     * junction, flat readings) the {@code fallback} way and the distance as it was. Pure.
     */
    public static double[] fromSlope(double px, double mx, double pz, double mz, double h, double distance,
                                     double fallbackX, double fallbackZ) {
        double gx = (px - mx) / (2.0 * h), gz = (pz - mz) / (2.0 * h);
        double g = Math.hypot(gx, gz);
        // A slope much below or above one is no single line's: two lines meet within the reading, or the warp folds.
        if (!(g > 0.25 && g < 4.0)) {
            double f = Math.hypot(fallbackX, fallbackZ);
            if (f < 1e-9) return new double[]{1.0, 0.0, distance};
            return new double[]{fallbackX / f, fallbackZ / f, distance};
        }
        return new double[]{gx / g, gz / g, Math.max(0.0, distance) / g};
    }

    /** Whether a column stands on a named mountain's own ground, where its reading is the one the ground shows. */
    static boolean onLandmark(ServerLevel level, int x, int z) {
        return DemLibrary.landmarksReady() && GeologyWorld.isOwn(level)
                && LandmarkSites.near(TerrainContext.seed(), TerrainContext.params(), x, z) != null;
    }

    private static PlateSample sample(ServerLevel level, int x, int z, boolean landmark) {
        return landmark ? LandmarkFaults.sample(level, x, z) : TectonicMap.sample(level, x, z);
    }

    /** The distance to the line at a column, below zero where the column is across it from {@code own}'s plate. */
    private static double signed(ServerLevel level, int x, int z, long own, boolean landmark) {
        PlateSample s = sample(level, x, z, landmark);
        return s.plateId() == own ? s.faultDistance() : -s.faultDistance();
    }
}
