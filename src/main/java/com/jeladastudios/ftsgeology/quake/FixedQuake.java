// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.ShownBoundary;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An experiment's quake ({@code /geology quake fixed <Mw> <depthKm> <faultType> [strikeDegrees] [lengthBlocks]}):
 * everything about it given, nothing rolled, so it can be set off again the same way in another world or after the
 * houses are rebuilt.
 *
 * <ul>
 *   <li>The epicentre is where the command is given: it is not moved onto a plate boundary or a rift's axis, as other
 *   quakes are.</li>
 *   <li>The depth is the one given; the fault type is the one given, whatever boundary is near.</li>
 *   <li>The rupture is a straight line through the epicentre along the strike, a compass bearing (90 = east and west).
 *   Where the command gives none, the strike is the local strike of the nearest plate boundary when the epicentre lies
 *   within that boundary's fault zone ({@code faultWidth} either side of the line, where the plate map gives the
 *   boundary's kind rather than plain interior: {@link PlateSample#onFault}), so the quake breaks along the boundary
 *   as a natural one would; outside the zone but within {@link #BELT_REACH} of the line, parallel to it, as the
 *   thrusts and faults of a belt run along it; further out it is 90. The boundary is the one the ground shows
 *   ({@link ShownBoundary}): its direction as its line lies in the world, and a named mountain's fault only on that
 *   mountain's own ground. Which it was is told in the chat and written in the experiment file ({@code strike_source}:
 *   given, boundary, belt, default). The ground is broken along it for the length the planner gives every quake of that size
 *   ({@link QuakePlanner#ruptureLengthBlocks}: log10(L km) = 0.69 Mw - 3.22, held to the world's
 *   {@code quakeMaxRupture}), and the shaking comes from the whole length a rupture of that size really runs, as for
 *   every quake ({@link FeltShaking#rupture}). A length given in the command is the length of both, the ground broken
 *   no further than {@code quakeMaxRupture} all the same.</li>
 *   <li>The plan of the broken ground comes from a seed made of the command's numbers and the world's seed. What the
 *   shaking knocks off a wall is still a roll each time, as in nature: run it three times and take the mean.</li>
 *   <li>No aftershocks, no foreshock, and no volcano set off by it. The chunks of every named house are loaded and kept
 *   so until the shaking and what it brought down are over; then a row for each house in its reach goes to the
 *   quake's own experiment file ({@link Experiments}). A new one is refused while the last one in the level is still
 *   waited for, so the rows of two quakes never mix.</li>
 * </ul>
 */
public final class FixedQuake {

    private FixedQuake() {}

    /**
     * Where a quake's strike came from: given in the command, the nearest plate boundary's with the epicentre in its
     * fault zone, parallel to it with the epicentre in its belt ({@link #BELT_REACH}), or the default 90.
     */
    public static final String STRIKE_GIVEN = "given", STRIKE_BOUNDARY = "boundary", STRIKE_BELT = "belt",
            STRIKE_DEFAULT = "default";
    /**
     * How far from a plate boundary's line, blocks, a quake given no strike still breaks parallel to it: within a
     * collision belt's ranges (they reach some four thousand blocks out from the line) the faults run along the belt.
     * The lessons' reach for the nearest fault ({@code fts_classroom}) is the same.
     */
    public static final double BELT_REACH = 3000.0;
    /** The strike taken where none is given and no fault zone is here: east and west. */
    public static final double DEFAULT_STRIKE = 90.0;

    /**
     * What was set off, for the command to tell: null where nothing was. {@code boundaryDistance} is how far the
     * nearest plate boundary was from the epicentre, blocks, and {@code boundaryType} what it is doing (its
     * {@link FaultType} name), for the line on the strike.
     */
    public record Started(ExperimentHouses.QuakeRecord record, List<QuakePlanner.TracePoint> broken,
                          List<QuakePlanner.TracePoint> felt, int houses, double boundaryDistance, String boundaryType) {}

    /** A strike and where it came from. */
    public record Strike(double degrees, String source) {}

    /**
     * The strike for a quake: the one given (not NaN), or else the boundary's bearing where the epicentre is within the
     * boundary's fault zone, or else {@link #DEFAULT_STRIKE}. {@code alongX, alongZ} is the direction the boundary line
     * runs. Pure.
     */
    public static Strike strike(double given, boolean inFaultZone, double alongX, double alongZ) {
        return strike(given, inFaultZone, false, alongX, alongZ);
    }

    /** As {@link #strike(double, boolean, double, double)}, and parallel to the boundary within its belt. Pure. */
    public static Strike strike(double given, boolean inFaultZone, boolean inBelt, double alongX, double alongZ) {
        if (!Double.isNaN(given)) return new Strike(((given % 360.0) + 360.0) % 360.0, STRIKE_GIVEN);
        if ((inFaultZone || inBelt) && alongX * alongX + alongZ * alongZ > 1e-12) {
            return new Strike(RuptureLine.bearing(alongX, alongZ), inFaultZone ? STRIKE_BOUNDARY : STRIKE_BELT);
        }
        return new Strike(DEFAULT_STRIKE, STRIKE_DEFAULT);
    }

    /** The fault types the command takes, by the names the other quake commands use. */
    public static FaultType fault(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "subduction" -> FaultType.CONVERGENT_SUBDUCTION;
            case "collision" -> FaultType.CONVERGENT_COLLISION;
            case "rift" -> FaultType.DIVERGENT;
            case "transform" -> FaultType.TRANSFORM;
            default -> null;
        };
    }

    /**
     * Sets the quake off. {@code strikeDegrees} NaN to take it from the nearest plate boundary (see the class notes);
     * {@code lengthBlocks} 0 or less for the planner's own length. Null where quakes are off or the level has no
     * plates. Server thread.
     */
    public static Started start(ServerLevel level, BlockPos at, FaultType type, double magnitude, double depthKm,
                                double strikeDegrees, int lengthBlocks) {
        if (!GeyserConfig.QUAKES_ENABLED.get() || !Earthquake.hasPlates(level) || type == null || type == FaultType.INTERIOR) {
            return null;
        }
        ShownBoundary.Reading shown = ShownBoundary.at(level, at.getX(), at.getZ());
        Strike chosen = strike(strikeDegrees, shown.sample().onFault(), shown.distance() <= BELT_REACH, shown.strikeX(),
                shown.strikeZ());
        double strike = chosen.degrees();
        int most = GeyserConfig.QUAKE_MAX_RUPTURE.get();
        int brokenLength = lengthBlocks > 0 ? Math.min(lengthBlocks, most) : QuakePlanner.ruptureLengthBlocks(magnitude);
        List<QuakePlanner.TracePoint> broken = RuptureLine.straight(at.getX(), at.getZ(), strike, brokenLength);
        int feltLength = lengthBlocks > 0 ? lengthBlocks
                : (int) Math.round(Math.max(brokenLength, RuptureLine.length(FeltShaking.rupture(broken, magnitude))));
        List<QuakePlanner.TracePoint> felt = RuptureLine.straight(at.getX(), at.getZ(), strike, feltLength);
        long seed = seed(level.getSeed(), type, magnitude, depthKm, at.getX(), at.getZ(), strike, lengthBlocks);
        // The houses first: loaded now, so the corridor finds them there and the shaking goes through them.
        ExperimentHouses houses = ExperimentHouses.peek(level);
        int n = houses == null ? 0 : houses.all().size();
        // The houses' time terms before the quake moves the clocks and goes into the history: the "before" columns.
        Map<String, DynamicRisk.Reading> before = Experiments.timeBefore(level);
        if (!Earthquake.fixed(level, at, type, magnitude, depthKm * 1000.0, broken, felt, seed)) return null;
        long startAt = level.getGameTime() + GeyserConfig.QUAKE_WARNING_TICKS.get();
        long id = level.getGameTime();
        ExperimentHouses.QuakeRecord record = new ExperimentHouses.QuakeRecord(id, Earthquake.faultName(type),
                magnitude, depthKm, at.getX(), at.getZ(), strike, chosen.source(), feltLength, brokenLength, startAt,
                Experiments.quakeFileName(level, id));
        ExperimentHouses.of(level).last(record);
        Experiments.watch(level, record, before);
        QuakePlanner.TracePoint a = felt.get(0), b = felt.get(felt.size() - 1);
        GeysersMod.LOGGER.info("Fixed quake {}: M{} {} km deep, {} at {} {}, strike {} ({}), ground broken over {} blocks, shaking from {} {} to {} {} ({} blocks), seed {}",
                record.id(), String.format(Locale.ROOT, "%.2f", magnitude), String.format(Locale.ROOT, "%.1f", depthKm),
                record.fault(), at.getX(), at.getZ(), String.format(Locale.ROOT, "%.1f", strike), chosen.source(), brokenLength,
                a.x(), a.z(), b.x(), b.z(), feltLength, seed);
        return new Started(record, broken, felt, n, shown.distance(), shown.type().name());
    }

    /** A seed from the command's numbers: the same command in the same world plans the same broken ground. Pure. */
    static long seed(long worldSeed, FaultType type, double magnitude, double depthKm, int x, int z, double strike, int length) {
        long h = worldSeed ^ 0x9E3779B97F4A7C15L;
        long[] parts = {type.ordinal(), Math.round(magnitude * 100), Math.round(depthKm * 1000), x, z,
                Math.round(strike * 100), length};
        for (long p : parts) {
            h ^= p + 0x9E3779B97F4A7C15L + (h << 6) + (h >>> 2);
            h *= 0xBF58476D1CE4E5B9L;
            h ^= h >>> 31;
        }
        return h;
    }
}
