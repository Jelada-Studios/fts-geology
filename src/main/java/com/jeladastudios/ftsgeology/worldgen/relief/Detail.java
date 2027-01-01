// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

/**
 * The texture each kind of country lays over the large form: the hills, ridges and valleys within a few kilometres.
 * Weighted by how much of each kind a column is, so one kind of country passes into the next over the kilometres the
 * weights take to change.
 */
final class Detail {

    private Detail() {}

    /** How rough each kind of country is: the spread of its texture, in metres. */
    private static final double[] AMPLITUDE = {4, 14, 45, 140, 330};

    static double metres(long seed, int x, int z, double[] classes) {
        double a = 0;
        for (int k = 0; k < ReliefGround.CLASSES; k++) a += classes[k] * AMPLITUDE[k];
        if (a < 0.5) return 0.0;
        double mountain = classes[ReliefGround.MTN] + 0.6 * classes[ReliefGround.LOWMTN];
        double rolling = Simplex.fbm(seed ^ 0xDE7A1L, x, z, 1600, 7, 0.5) * 3.2;
        double ridged = 0;
        if (mountain > 0.01) {
            double r = 1.0 - Math.abs(Simplex.fbm(seed ^ 0x81D6L, x, z, 2400, 6, 0.5) * 2.2);
            ridged = (r * r - 0.45) * 2.6;
        }
        return a * ((1 - mountain) * rolling + mountain * ridged);
    }
}
