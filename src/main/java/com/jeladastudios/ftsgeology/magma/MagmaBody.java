// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.magma;

/**
 * A magma reservoir. Depths and horizontal half axes are in metres. Volume includes solid rock.
 * Circular plume and volcano bodies retain their original constructor and accessors; Yellowstone
 * adds an across-axis and the caldera's turn, in radians, without changing those callers.
 */
public record MagmaBody(Kind kind, int centreX, int centreZ, double topM, double bottomM, double radiusM,
                        double meltFraction, double temperatureC, double volumeKm3, double overpressureMPa,
                        double radiusAcrossM, double turn) {
    public enum Kind { PLUME, VOLCANO, YELLOWSTONE }

    public MagmaBody(Kind kind, int centreX, int centreZ, double topM, double bottomM, double radiusM,
                     double meltFraction, double temperatureC, double volumeKm3, double overpressureMPa) {
        this(kind, centreX, centreZ, topM, bottomM, radiusM, meltFraction, temperatureC, volumeKm3,
                overpressureMPa, radiusM, 0.0);
    }

    /** Distance in footprint radii, using the same local rotation as ReliefYellowstone. */
    public double footprintDistance(int x, int z, double metresPerBlock) {
        double dx = ((double) x - centreX) * metresPerBlock, dz = ((double) z - centreZ) * metresPerBlock;
        double c = Math.cos(turn), s = Math.sin(turn);
        return Math.hypot((dx * c - dz * s) / radiusM, (dx * s + dz * c) / radiusAcrossM);
    }
}
