// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * The kind of lava a flow pours, with the numbers its physics needs. Only Hawaiian basalt is here for the prototype
 * (round 306, plan 5.1); andesite, dacite and rhyolite come later with the same shapes and their own offsets.
 *
 * <p>The temperature laws are MAGFLOW's for Etna basalt (Vicari et al. 2007): viscosity after Giordano and Dingwell
 * (2003), {@code log10 mu = -4.643 + 5812.44 / (T - 427.04)}, and yield strength after Ishihara et al. (1990),
 * {@code log10 tauY = 13.00997 - 0.0089 T}, T in kelvin. Etna's hydrous melt is an order of magnitude runnier than
 * Hawaiian lava at the vent (16 Pa s at 1150 C against 10^2 to 10^3 Pa s measured in Makaopuhi lava lake, Shaw et al.
 * 1968), so basalt carries an offset of +1.0 on log10 mu (plan section 2, item 1): about 155 Pa s at the vent. The
 * yield law gets the same +1.0: the plan names no offset for it, but the design shifts each law so the vent value sits
 * in the type's range (server-model 3.1), 10 to 100 Pa for Hawaiian basalt, and the bare law gives 2 Pa there. With
 * the offset it is 22 Pa at the vent, 1660 Pa (Hulme's basalt) at about 1210 K and 3700 Pa at the stop. On a 5 degree
 * plane at 15 m3/s it makes the flow about 40 % thicker and 20 % shorter after 6 model hours than the bare law.
 *
 * <p>Every constant here was recalled from the cited works, not read from the papers this round; the plan asks for
 * them to be checked against the papers before tuning (plan section 8, "Constants recalled").
 */
public enum LavaType {

    /**
     * Hawaiian tholeiitic basalt. Vent 1150 C and stop 900 C (Hawaiian vents 1140 to 1170 C, Shaw et al. 1968;
     * Peterson and Tilling 1980; the stop is MAGFLOW's solidus-like rule). Bulk density 2500 kg/m3 (vesicular lava).
     * Specific heat 1150 J/kg K and emissivity 0.95 as in MAGFLOW and FLOWGO; latent heat of crystallisation
     * 3.5 x 10^5 J/kg (Harris and Rowland 2001), spread over the last 100 K above the stop. Crust surface 700 K, the
     * middle of the 600 to 800 K the design gives for a pahoehoe skin (Keszthelyi and Denlinger 1996, recalled).
     * Ground roughness 1.5 m for lobes (DOWNFLOW used 2 to 3 m on Etna, Favalli et al. 2005). The pahoehoe-to-aa
     * threshold 1.5 x 10^4 Pa is the design's tuned value for Peterson and Tilling's (1980) viscosity times shear rate
     * rule, recalled and not yet checked. In the model viscosity times shear rate is about the basal stress
     * {@code rho g h sin(slope)}, so it needs some 7 m of lava on 5 degrees or 2 m on 20 degrees: the thin sheets of a
     * 15 m3/s flow (under 3000 Pa even on 20 degrees) stay pahoehoe throughout.
     */
    BASALT(2500.0, 1150.0, 3.5e5, 100.0, 1423.15, 1173.15, 1.0, 1.0, 0.95, 700.0, 1.5, 1.5e4),

    /**
     * Hot fluid basalt, the fast kind (round 375): a low-silica melt poured hotter, as at Nyiragongo or in Hawaiian
     * high fountains. Vent 1200 C; the laws' offsets +0.3 and +0.6 give about 16 Pa s and 3 Pa at the vent (Nyiragongo's
     * 1977 and 2002 lavas ran at metres a second, their viscosity estimated at tens of Pa s and under; recalled), so it
     * runs thin and far and fills a crater fast. Stop 900 C as basalt's. The rest as basalt.
     */
    FLUID_BASALT(2500.0, 1150.0, 3.5e5, 100.0, 1473.15, 1173.15, 0.3, 0.6, 0.95, 700.0, 1.5, 2.0e4),

    /**
     * Basaltic andesite, the slow kind (round 375): cooler and richer in silica, as at Etna's slower flows, Paricutin
     * or Arenal. Vent 1100 C, stop 950 C; offsets +2.0 and +1.8 give about 3000 Pa s and 400 Pa at the vent (Etna's
     * yield about 370 Pa, Pinkerton and Sparks 1978; basaltic andesite 10^3 to 10^4 Pa s; recalled) and some 8500 Pa
     * at the stop, so it piles thick and short, turns to aa readily ({@code tauAA} 8000 Pa) and rough (2 m).
     */
    BASALTIC_ANDESITE(2550.0, 1150.0, 3.5e5, 100.0, 1373.15, 1223.15, 2.0, 1.8, 0.95, 700.0, 2.0, 8.0e3);

    /** Bulk density, kg/m3. */
    public final double rho;
    /** Specific heat, J/kg K. */
    public final double cp;
    /** Latent heat of crystallisation, J/kg. */
    public final double latent;
    /** The band above the stop temperature over which the latent heat is given up, K. */
    public final double latentBand;
    /** Temperature at the vent, K. */
    public final double tVent;
    /** Core temperature at which a cell stops and becomes rock, K (stop rule 1). */
    public final double tStop;
    /** Offset added to log10 of the viscosity law, so the vent value sits in this type's range. */
    public final double logMuOffset;
    /** Offset added to log10 of the yield strength law. */
    public final double logTauOffset;
    /** Emissivity of the surface. */
    public final double emissivity;
    /** Temperature of the crusted part of the surface in the two-part radiation, K (Crisp and Baloga 1990). */
    public final double tCrust;
    /** Amplitude of the seeded ground roughness, m (both octaves together). */
    public final double roughness;
    /** Viscosity times shear rate above which the lava turns to aa, Pa (Peterson and Tilling 1980). */
    public final double tauAA;

    LavaType(double rho, double cp, double latent, double latentBand, double tVent, double tStop, double logMuOffset,
             double logTauOffset, double emissivity, double tCrust, double roughness, double tauAA) {
        this.rho = rho;
        this.cp = cp;
        this.latent = latent;
        this.latentBand = latentBand;
        this.tVent = tVent;
        this.tStop = tStop;
        this.logMuOffset = logMuOffset;
        this.logTauOffset = logTauOffset;
        this.emissivity = emissivity;
        this.tCrust = tCrust;
        this.roughness = roughness;
        this.tauAA = tauAA;
    }

    /** Viscosity from the law, Pa s, T in kelvin (Giordano and Dingwell 2003 with this type's offset). */
    public double viscosityLaw(double t) {
        return Math.pow(10.0, -4.643 + 5812.44 / (t - 427.04) + logMuOffset);
    }

    /** Yield strength from the law, Pa, T in kelvin (Ishihara et al. 1990 with this type's offset). */
    public double yieldLaw(double t) {
        return Math.pow(10.0, 13.00997 - 0.0089 * t + logTauOffset);
    }
}
