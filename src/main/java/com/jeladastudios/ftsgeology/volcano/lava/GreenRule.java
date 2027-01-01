// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * When a column burnt by a great eruption's current turns green again, as a pure rule of its place and its land. Times
 * are shares of the days after which about half of the burnt land is green (burntLandGreenDays): nothing for the first
 * tenth or so, half at one, nearly all of it at three.
 *
 * <p>As on the flanks of Mount St. Helens after 1980: first a few tufts where a hollow or a crack holds some dew and
 * blown soil, then patches that widen and join, from the living edge inwards and along the wet hollows, last the steep
 * and the deeply buried ground. The order comes from a smooth field over the land and not from a die for each block, so
 * the green comes in patches with ragged edges and closes over the bare ground between them.</p>
 */
public final class GreenRule {

    private GreenRule() {}

    /** The first column of a patch, and how much later the last of the ground is than that, by a mild and level land. */
    static final double FIRST = 0.2, SPREAD = 2.8, LATENESS = 1.8;
    /** The latest a column of a mild country greens, however steep or deep; a harsh climate lengthens this too. */
    public static final double LAST = 3.0;
    /** How long after its ground a column's flowers, tall grass and bushes come. */
    public static final double GROWN = 0.45;
    /** A cell that may hold a tuft, blocks; how far a tuft grows, blocks. */
    private static final int CELL = 11;
    private static final double TUFT = 2.7;

    /**
     * What the land is like at a column.
     *
     * @param in      blocks inside the burnt land's edge
     * @param deep    how thick the current ran there, 0 at its edge to 1 at the vent
     * @param wet     how near water or how deep in a hollow it lies, 0 to 1
     * @param steep   how steep the ground is, 0 level to 1 a slope of one in one and more
     * @param climate how much longer its country takes ({@link #climate})
     */
    public record Land(double in, double deep, double wet, double steep, double climate) {}

    /** What a country's burnt ground goes back to. */
    public enum Own { GRASS, PODZOL, MYCELIUM, BARE }

    /** What comes up on a column once its ground has been green for a while. */
    public enum Plant { NONE, SHORT, TALL, WHITE, YELLOW, BLUE, BUSH }

    /**
     * How much longer a country takes than a mild one: cold and dry ones longer, a wet and warm one a little less.
     *
     * @param temperature the biome's own temperature (snow under 0.15, plains 0.8)
     * @param downfall    the biome's own rain, 0 to 1
     */
    public static double climate(double temperature, double downfall, boolean rain) {
        double cold = 1 + 0.7 * clamp((0.5 - temperature) / 0.6), dry = 1 + 0.2 * clamp((0.4 - downfall) / 0.4);
        if (!rain) dry = 1.2;
        return cold * dry * (temperature > 0.5 && downfall > 0.8 ? 0.85 : 1);
    }

    /** The place of a column in the order its patch of land greens in: 0 the first, 1 the last, spread evenly between. */
    static double order(long seed, int x, int z) {
        int a = (int) (seed & 0xFFFF), b = (int) (seed >>> 16 & 0xFFFF);
        double n = 0.60 * ValueNoise.noise(x + a, z - b, 31) + 0.42 * ValueNoise.noise(x - b, z + a, 13)
                + 0.20 * ValueNoise.noise(x + b, z + a, 5) + 0.10 * ValueNoise.noise(x - a, z - b, 2.3);
        // The noise gathers round its middle: drawn out so that each tenth of the order has a tenth of the land.
        return 1 / (1 + Math.exp(-5.2 * n));
    }

    /** When a column's ground turns green, in shares of the days to half. */
    public static double due(long seed, int x, int z, Land l) {
        double p = order(seed, x, z);
        double t = FIRST + SPREAD * Math.pow(p, LATENESS);
        // The living edge sows the ground next to it, a wet hollow keeps what is sown.
        double help = (1 - 0.55 * Math.exp(-Math.max(0, l.in) / 45)) * (1 - 0.45 * clamp(l.wet));
        double harm = (1 + 0.6 * clamp(l.steep)) * (1 + 0.35 * clamp(l.deep));
        t = Math.min(LAST, t * help * harm);
        return Math.min(t, tuft(seed, x, z) * harm) * l.climate;
    }

    /** When the tuft nearest a column has grown over it; endless where there is none. The first plant stands by itself. */
    static double tuft(long seed, int x, int z) {
        double best = Double.POSITIVE_INFINITY;
        int gx = Math.floorDiv(x, CELL), gz = Math.floorDiv(z, CELL);
        for (int cx = gx - 1; cx <= gx + 1; cx++) {
            for (int cz = gz - 1; cz <= gz + 1; cz++) {
                double u = dice(seed, cx, cz, 0x7F1);
                int sx = cx * CELL + (int) (CELL * dice(seed, cx, cz, 0x7F2)), sz = cz * CELL + (int) (CELL * dice(seed, cx, cz, 0x7F3));
                double p = order(seed, sx, sz);
                // Most where a patch is to be soon, hardly any where the ground stays bare longest: never spread evenly.
                if (u > 0.95 - 1.5 * p) continue;
                double lie = Math.PI * dice(seed, cx, cz, 0x7F4), c = Math.cos(lie), s = Math.sin(lie), a = x - sx, b = z - sz;
                double r = Math.hypot(0.8 * (a * c + b * s), 1.3 * (b * c - a * s)) * (1 + 0.4 * ValueNoise.noise(x, z, 1.7));
                if (r > TUFT) continue;
                best = Math.min(best, 0.12 + 0.45 * p + 0.15 * dice(seed, cx, cz, 0x7F5) + 0.22 * r);
            }
        }
        return best;
    }

    /** What stands on a column just turned green: short grass in clumps, open sward between. */
    public static Plant first(long seed, int x, int z) {
        return dice(seed, x, z, 0x61A) < 0.34 + 0.3 * ValueNoise.noise(x, z - (int) (seed & 0xFFF), 6) ? Plant.SHORT : Plant.NONE;
    }

    /** What stands there once the ground has been green for a while: flowers and tall growth in drifts of a kind. */
    public static Plant later(long seed, int x, int z) {
        int o = (int) (seed & 0xFFF);
        double d = dice(seed, x, z, 0x61B), tall = ValueNoise.noise(x + o, z, 7), bloom = ValueNoise.noise(x, z + o, 9);
        if (bloom > 0.35 && d > 0.88) {
            double kind = ValueNoise.noise(x - o, z, 23);
            return kind > 0.2 ? Plant.YELLOW : kind > -0.25 ? Plant.WHITE : Plant.BLUE;
        }
        if (tall > 0.3 && d < 0.18) return d < 0.03 ? Plant.BUSH : Plant.TALL;
        return d < 0.42 + 0.3 * tall ? Plant.SHORT : Plant.NONE;
    }

    /** Whether a wood's or a mushroom land's own dark floor comes back at a column, and not grass: in broad patches. */
    public static boolean floor(long seed, int x, int z) {
        return ValueNoise.noise(x + (int) (seed & 0xFFF), z, 11) > -0.1;
    }

    /** How much faster ash goes from burnt land than a lone layer in the open does ({@code ashWeathering}): bare slopes shed it. */
    static final double SHEDS = 1.5;

    /**
     * When the ash is gone from a column, in days at the rate of a layer a day ({@code ashWeathering} 1): early on steep
     * ground and at the current's edge where its bed is thin, late in a hollow and near the vent, and sooner in one
     * patch of the land than in the next. By the place and not by the column's own layers: a half step under the bed has
     * half as much ash on it as the block beside it, and came out first in stripes along every slope.
     */
    public static double gone(long seed, int x, int z, Land l) {
        return Math.min(8, 3.5 + 6 * clamp(l.deep)) / (SHEDS * pace(seed, x, z, l.steep, l.wet));
    }

    /**
     * How fast ash goes from a column against a lone layer in the open ({@code ashWeathering}): faster on steep ground,
     * slower in a hollow and by water, and faster in one patch of the land than in the next.
     */
    public static double pace(long seed, int x, int z, double steep, double wet) {
        int o = (int) (seed & 0xFFF);
        double patch = 1 + 0.30 * ValueNoise.noise(x + o, z, 19) + 0.14 * ValueNoise.noise(x, z - o, 7) + 0.06 * ValueNoise.noise(x - o, z, 2.5);
        return patch * (1 + 0.6 * clamp(steep)) * (1 - 0.35 * clamp(wet));
    }

    /** When the ash a great eruption rained on a column is gone, {@code layers} of it: thin and far falls long before deep ones. */
    public static double fallGone(double layers, double pace) {
        return Math.max(0.6, Math.min(8, layers)) / pace;
    }

    /**
     * The layers a column has lost of ash whose depth is not known, by the time {@code at} since it fell: one a layer's
     * time, the first a little before or after it. By the time since the fall, so the loss of one long stretch is the sum
     * of its parts.
     */
    public static int lost(double pace, double phase, double at) {
        return (int) Math.max(0, Math.floor(at * pace + phase));
    }

    /** How far a column runs before or behind its patch as its ash thins, -0.5 to 0.5 of a layer. */
    public static double phase(long seed, int x, int z) {
        return 0.6 * ValueNoise.noise(x, z + (int) (seed & 0xFFF), 4.5) / 2 + 0.4 * (dice(seed, x, z, 0x61C) - 0.5);
    }

    /**
     * The most layers of ash left on a column at a time: of {@code most} at first none are gone, and at {@link #gone} the
     * last is. By the time alone, so land that was away has as much left as land that stayed.
     */
    public static int left(double gone, double phase, double at, int most) {
        if (at >= gone) return 0;
        return (int) Math.max(1, Math.min(most, Math.ceil(most * (1 - at / gone) + phase)));
    }

    /** How long a column stays brown once its ash is gone, 0 to 1, much the same as the columns round it. */
    public static double rest(long seed, int x, int z) {
        return 0.55 + 0.45 * ValueNoise.noise(x - (int) (seed & 0xFFF), z, 9);
    }

    private static double dice(long seed, int a, int b, long salt) {
        return SeedHash.rand01(SeedHash.hash(seed, a, b, salt));
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
