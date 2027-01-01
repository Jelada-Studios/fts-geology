// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * Where an island's coast stands as a cliff (round 436), pure: on one or two headlands the swells beat on, with high ground
 * behind. The waves cut the foot away there faster than the slope over it comes down, so the ground keeps the height it has
 * and falls off to the sea at once, some rubble at its foot. The rest of the coast settles back as before
 * ({@link WaveField#bluff}). The waves take neither more nor less of it for that.
 */
final class SeaCliff {

    private SeaCliff() {}

    /** How high a cliff stands at the most, blocks over the sea, and how fast the ground may rise behind its edge. */
    static final double MOST = 11, BEHIND = 1.4;
    /** The least height of the land behind it, blocks. */
    private static final double HIGH = 8;
    /** The bearings of cliff an island has in all, and how many more it takes to go over into the soft coast. */
    private static final double WIDE = 18, HEM = 3;

    /** By bearing how much of a cliff the coast is, 0 to 1; {@code coast}, {@code tall}: how far out it lies and how high the land behind stands. */
    static float[] heads(IslandShape.Plan p, float[] coast, float[] tall) {
        int n = tall.length;
        float[] out = new float[n];
        int want = SeedHash.rand01(SeedHash.hash(p.seed(), 1, 0, 0xC11F)) < 0.35 ? 1 : 2, first = -1;
        double wide = WIDE / want / 2;
        for (int k = 0; k < want; k++) {
            int best = -1;
            double most = 0;
            for (int i = 0; i < n; i++) {
                if (first >= 0 && Math.abs(Math.floorMod(i - first + n / 2, n) - n / 2) < 2 * wide + 8) continue;
                double least = 99, sum = 0, round = 0;
                int in = (int) wide, off = 2 * in;
                for (int a = -off; a <= off; a++) {
                    int j = Math.floorMod(i + a, n);
                    round += coast[j];
                    if (Math.abs(a) > in) continue;
                    if (coast[j] <= 0) least = 0;
                    least = Math.min(least, tall[j]);
                    sum += tall[j];
                }
                double swell = WaveField.swell(p, i * 2 * Math.PI / n);
                if (swell < 0.84 || least < 0.6 * HIGH || sum / (2 * in + 1) < HIGH) continue;
                double good = swell + 0.055 * Math.min(16, sum / (2 * in + 1)) + 0.02 * Math.max(-8, Math.min(8, coast[i] - round / (2 * off + 1)))
                        + 0.15 * SeedHash.rand01(SeedHash.hash(p.seed(), i, k, 0xC120));
                if (good <= most) continue;
                most = good;
                best = i;
            }
            if (best < 0) break;
            for (int a = -n / 2; a < n / 2; a++) {
                double s = Math.max(0, Math.min(1, (wide + HEM - Math.abs(a)) / HEM));
                int j = Math.floorMod(best + a, n);
                out[j] = Math.max(out[j], (float) (s * s * (3 - 2 * s)));
            }
            first = best;
        }
        return out;
    }

    /** How high ground may stand {@code near} blocks from what the sea has taken, where the coast is so much of a cliff. */
    static double top(IslandShape.Plan p, int x, int z, double near, double soft, double cliff) {
        if (cliff <= 0) return soft;
        double high = MOST + BEHIND * Math.max(0, near - 2) + 1.2 * ValueNoise.noise(x + p.noise(), z + p.noise(), 6);
        // Its ends come down in a few steps, not along a line drawn from the vent.
        double c = Math.max(0, Math.min(1, cliff + 0.5 * cliff * (1 - cliff) * 4 * ValueNoise.noise(x, z + p.noise(), 5)));
        return soft + c * Math.max(0, high - soft);
    }

    /** The rubble at a cliff's foot: how high a taken column stands, blocks over the sea, minus a great deal where none lies. */
    static double rubble(IslandShape.Plan p, int x, int z, int beside, int about, double cliff) {
        if (cliff < 0.4 || beside + about == 0) return -99;
        double n = ValueNoise.noise(x - p.noise(), z + p.noise(), 3.2);
        // A corner between two walls fills up: left open it would be a pool.
        if (beside >= 2) return n > 0.2 ? 1 : 0;
        if (beside == 1) return n > 0.2 ? 1 : n > -0.3 ? 0 : -99;
        return n > 0 ? -1 : -99;
    }
}
