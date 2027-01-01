// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role;

/**
 * The part each column of the relief world plays, read off the relief world's own large form (see
 * {@link com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles} for what the roles are). The old terrain's roles
 * came from the plate model's fields as its own terrain laid them out; this world bends and widens its belts
 * differently, and read the old way a fold belt's role stood beside its mountains and a plain's over them.
 */
public final class ReliefRoles {

    private ReliefRoles() {}

    private static final ThreadLocal<double[][]> SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]});

    /** This thread's arrays for a column's large form and its kinds of country. */
    static double[][] scratch() {
        return SCRATCH.get();
    }

    /** How deep a hollow's fill must be for its plain to be an alluvial one, metres. */
    private static final double FILLED_PLAIN = 25.0;
    /**
     * The heat beside a rift's crack from which the ground is the geothermal basin's: some twenty blocks of a field
     * (round 173; at 0.35 the biome ran forty blocks out over grass).
     */
    private static final double RIFT_BASIN = 0.5;
    /** How far under the sea's level the broad ground of a rift is its country still, in metres. */
    private static final double RIFT_SHORE = -30.0;

    public static Role decide(long seed, GeologyParams p, int x, int z) {
        // The geothermal fields are the basin's biome (THERMAL_FIELDS), over whatever heat they stand; asked first, as the
        // reading of a field's place would write over the numbers read below.
        boolean fields = ThermalFields.on(x, z);
        if (fields && ThermalFields.depth(x, z) >= ThermalFields.BIOME) return Role.GEOTHERMAL_BASIN;
        double[][] s = SCRATCH.get();
        double m = ReliefGround.metresStraight(seed, p, x, z, s[0], s[1]);
        double[] f = s[0], c = s[1];
        // Borders between one kind of ground and the next wander rather than follow a level of a field, at a few scales:
        // the belt's own field falls off evenly away from it, and a border a little off one of its levels ran in
        // straight lines kilometres long, an alluvial plain cut out in straight edges against the next biome.
        double j = 0.13 * Simplex.fbm(seed ^ 0x201EL, x, z, 700, 3, 0.5) + 0.06 * Simplex.fbm(seed ^ 0x6D13L, x, z, 140, 2, 0.5);
        boolean loose = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LOOSE_BORDERS);
        // A rift that runs into the sea is a rift down to the water's edge: the broad ground is under the sea's level there
        // a little before the finished ground is, and a strip of another country's forest ran along the shore.
        boolean shore = loose && m > RIFT_SHORE && f[LargeForm.GRABEN] > 0.45 + j;
        if (m < 0 && !shore) return f[LargeForm.RIDGE] > 0.45 + j ? Role.OCEANIC_RIDGE : Role.NONE;
        double flat = c[ReliefGround.FLAT] + c[ReliefGround.ROLLING];
        double rough = c[ReliefGround.LOWMTN] + c[ReliefGround.MTN];
        if (!fields && f[LargeForm.PLUME] >= 0.55 + j && flat > 0.5) return Role.GEOTHERMAL_BASIN;
        if (loose ? LandEdges.rift(seed, x, z, f[LargeForm.GRABEN] - 0.45 - j) : f[LargeForm.GRABEN] > 0.45 + j) {
            // The heat along a continental rift's fissure (RIFT_FIELDS): the hottest of the band beside the crack, some
            // twenty blocks of it in a field, is the basin's biome too, so what goes with the basin goes with the crack;
            // the altered ground fading out past it is the rift's valley.
            if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FIELDS)
                    && ReliefGround.axisHeat(x, z) >= (loose ? RIFT_BASIN + LandEdges.ragged(seed, x, z, 0.25) : RIFT_BASIN)) {
                return Role.GEOTHERMAL_BASIN;
            }
            return Role.RIFT_VALLEY;
        }
        if (loose ? LandEdges.arc(seed, x, z, f[LargeForm.ARC] - 0.4 - j, rough - 0.35)
                : f[LargeForm.ARC] > 0.4 + j && rough > 0.35) return Role.VOLCANIC_HIGHLAND;
        double belt = Math.max(f[LargeForm.COLLISION], 0.8 * f[LargeForm.WORN]);
        if (belt > 0.3 + j && rough > (loose ? 0.5 + LandEdges.ragged(seed, x, z, 0.3) : 0.5)) return Role.OROGENIC_HIGHLAND;
        // Worlds made since lay the plain by the finished ground, not by these fields' levels.
        if (loose) {
            return Lowland.plain(seed, x, z, belt) ? Role.ALLUVIAL_PLAIN : Role.NONE;
        }
        // The flat ground a belt sheds onto, along its foot.
        if (belt > 0.04 && belt < 0.3 + j && c[ReliefGround.FLAT] > 0.6 + j) return Role.ALLUVIAL_PLAIN;
        // And a broad hollow the rivers have filled with their silt, the plain the fill leaves (ReliefBasins): flat
        // ground tens of metres deep in it, away from the mountains as well. Not a dry basin's, which is a playa.
        if (ReliefGround.raise() > FILLED_PLAIN + 60.0 * j && c[ReliefGround.FLAT] > 0.5 + j
                && Relief.aridity(x, z) < Relief.ARID_FROM) {
            return Role.ALLUVIAL_PLAIN;
        }
        return Role.NONE;
    }
}
