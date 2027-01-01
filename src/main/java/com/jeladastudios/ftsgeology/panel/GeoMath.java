// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

/**
 * The live panel's geyser and ground sums, pure, so they can be checked by hand ({@code GeoMathTest}): the pressure of
 * a water column and the boiling point under it, the ground's warming with depth, when a geyser goes next by what its
 * model knows, where a small block geyser's own clock stands, and the rule wet loose ground liquefies by.
 *
 * <h2>The boiling point at depth</h2>
 * Water deep in a geyser's pipe is held under the weight of the water over it, so it has to be hotter than at the
 * surface before it boils: the hydrostatic boiling curve. The pressure is {@code p = p0 + rho g h}; the boiling point
 * at that pressure is Clausius-Clapeyron's, the latent heat taken as constant, {@code 1/T = 1/T0 - (R/L) ln(p/p0)}.
 * That is a few degrees high by two hundred degrees and good enough to see why a geyser's deep water flashes to steam
 * once the column over it is lifted off. The geyser model itself boils at one set temperature (the config's
 * {@code boilingPointC}); the panel gives the curve beside it, for the lesson, and says which is which.
 */
public final class GeoMath {

    private GeoMath() {}

    /** The air's pressure at the sea, kPa. */
    public static final double P0_KPA = 101.325;
    /** Water's boiling point at {@link #P0_KPA}, kelvin. */
    public static final double T0_K = 373.15;
    /** Water's latent heat of vaporisation at the boil, J/mol, and the gas constant, J/(mol K). */
    public static final double L_J_MOL = 40_660.0, R_J_MOL_K = 8.314;
    /** The water column's density, kg/m3, and gravity, m/s2. */
    public static final double RHO = 1000.0, G = 9.81;
    /**
     * Water's critical point, kPa and degrees C: past this pressure water does not boil at all, it grows hotter and
     * thinner without a change of phase (supercritical), so the boiling curve stops here.
     */
    public static final double CRITICAL_KPA = 22_064.0, CRITICAL_C = 373.946;
    /** The ground's mean temperature at the surface, degrees C, the probe's {@code 15 + gradient} at a kilometre. */
    public static final double SURFACE_C = 15.0;

    /** The pressure under {@code depthM} metres of water, kPa: {@code p0 + rho g h}. */
    public static double hydrostaticKpa(double depthM) {
        return P0_KPA + RHO * G * Math.max(0.0, depthM) / 1000.0;
    }

    /**
     * Water's boiling point at {@code kPa}, degrees C, by Clausius-Clapeyron with a constant latent heat; NaN past the
     * critical point ({@link #supercritical}), where there is none.
     */
    public static double boilingC(double kPa) {
        if (!(kPa > 0) || supercritical(kPa)) return Double.NaN;
        double inv = 1.0 / T0_K - R_J_MOL_K / L_J_MOL * Math.log(kPa / P0_KPA);
        return 1.0 / inv - 273.15;
    }

    /** Whether water at {@code kPa} is past its critical pressure and has no boiling point. */
    public static boolean supercritical(double kPa) {
        return kPa >= CRITICAL_KPA;
    }

    /** Water's boiling point under {@code depthM} metres of water, degrees C. */
    public static double boilingAtDepthC(double depthM) {
        return boilingC(hydrostaticKpa(depthM));
    }

    /**
     * How fast the ground warms with depth, degrees C a kilometre, as the geothermal probe reads it: 25 on a plain
     * continent, more over the setting's heat ({@code hot}, the best of its volcano, geyser and spring suitability, which
     * levels off past 1) and any unrest under it ({@code unrest}, 0 to 1). {@code 25 + 125 f + 100 u}, rounded.
     */
    public static int gradient(double hot, double unrest) {
        double felt = hot <= 1.0 ? hot : 2.0 - 1.0 / hot;
        return (int) Math.round(25 + 125 * felt + 100 * unrest);
    }

    /** The felt share of {@code hot} in {@link #gradient}: itself up to 1, levelling off towards 2 past it. */
    public static double felt(double hot) {
        return hot <= 1.0 ? hot : 2.0 - 1.0 / hot;
    }

    /** The rock's temperature {@code depthM} metres down at a gradient of {@code perKm} degrees a km. */
    public static double rockC(double perKm, double depthM) {
        return SURFACE_C + perKm * Math.max(0.0, depthM) / 1000.0;
    }

    /** A cored geyser's phases, as its block entity names them. */
    public static final String COOLING = "COOLING", HEATING = "HEATING", PRESSURIZING = "PRESSURIZING",
            ERUPTING = "ERUPTING", RECHARGING = "RECHARGING";

    /**
     * Seconds to a cored geyser's next eruption, at the soonest, by what its model knows now; NaN where it does not
     * know: still heating (that hangs on its heat), recharging (until the cold water sets it cooling), or at the boil
     * but short of its pressure. Resting, the wait left, the second it spends heating and its preplay; in its preplay,
     * the preplay still owed once its pressure is up; 0 while it erupts.
     *
     * @param cooldown seconds of rest left
     * @param preplay  the least preplay it plays before it goes, seconds
     * @param warned   seconds of preplay played so far
     */
    public static double nextEruptionSeconds(String phase, int cooldown, int preplay, int warned, double pressure,
                                             double threshold) {
        return switch (phase) {
            case COOLING -> Math.max(0, cooldown) + 1 + Math.max(0, preplay);
            case PRESSURIZING -> pressure >= threshold ? Math.max(0, preplay - warned) : Double.NaN;
            case ERUPTING -> 0.0;
            default -> Double.NaN;
        };
    }

    /** A small block geyser's stages on its clock ({@code GeyserClock}). */
    public static final int LIP_QUIET = 0, LIP_PREPLAY = 1, LIP_WATER = 2, LIP_STEAM = 3;

    /**
     * Ticks to a small block geyser's next water on its own clock: from its stage, the ticks into it and its length,
     * and its quiet and preplay. 0 while the water plays.
     */
    public static int lipNextWater(int stage, int into, int length, int quiet, int preplay) {
        return switch (stage) {
            case LIP_QUIET -> Math.max(0, length - into) + preplay;
            case LIP_PREPLAY -> Math.max(0, length - into);
            case LIP_WATER -> 0;
            default -> Math.max(0, length - into) + quiet + preplay;
        };
    }

    /** Blocks of loose ground among the top {@link #LIQUEFY_DEPTH} that liquefaction needs, and how many it looks at. */
    public static final int LIQUEFY_LOOSE = 3, LIQUEFY_DEPTH = 6;
    /** How near the surface the water table must stand for sand to liquefy on it alone, blocks. */
    public static final int LIQUEFY_WET = 3;
    /** The least intensity that liquefies anything (Mercalli VII). */
    public static final double LIQUEFY_ONSET = 6.0;

    /**
     * Whether ground liquefies when shaken past {@link #LIQUEFY_ONSET}, as {@code Liquefaction} decides it: no rock in its
     * top two blocks, at least {@link #LIQUEFY_LOOSE} loose blocks in the top {@link #LIQUEFY_DEPTH}, and wet: water
     * beside it, or a wet biome (river, beach, swamp, alluvial plain), or, for sand and gravel only, the water table
     * within {@link #LIQUEFY_WET} blocks of the surface or over it ({@code tableDepth} {@link Integer#MIN_VALUE} where it
     * is not known).
     */
    public static boolean liquefies(boolean rockTop, int loose, boolean sandy, boolean waterBeside, boolean wetland,
                                    int tableDepth) {
        if (rockTop || loose < LIQUEFY_LOOSE) return false;
        if (waterBeside || wetland) return true;
        return sandy && tableDepth != Integer.MIN_VALUE && tableDepth <= LIQUEFY_WET;
    }
}
