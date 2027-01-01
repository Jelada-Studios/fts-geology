// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * What the waves leave of a young island (round 409), pure: the shelf before the coast, the ness in its lee, the cone at its
 * vent. When each piece of coast goes is told by {@link WaveField} since round 434; the older law, {@link #back}, still says
 * where the ness of an island of an earlier version has its root.
 *
 * <p>That older law: Loose tephra stands up to the sea badly: Surtsey lost
 * half its dry ground in fifty years, most of it on the side of the great swells, and islands without lava on them are
 * gone within one. A cliff of height H cut back at a steady rate of rock a year goes back as the square root of the time,
 * for the higher it gets the more rock falls for each step: {@code D = sqrt(2 k R t / H)}. Lava, and tephra its own warmth
 * has set to palagonite, goes far slower.</p>
 */
public final class IslandWaves {

    private IslandWaves() {}

    /** The bearings the coast is kept in. */
    public static final int WAYS = 128;
    /**
     * Rock a year, square blocks: loose tephra, tephra set to rock, and lava; and the years the setting takes. Lava went
     * twelve times as fast until round 420, when a delta was three times as wide: one of a real size was gone in a year.
     */
    static final double LOOSE = 100, SET = 22, HARD = 1, SETS = 2;
    /** Days in a year of the game. */
    public static final double YEAR = 96;
    /** Under the cut cliff the sea leaves a shelf this deep, going down a block in so many. */
    static final double SHELF = 2.6, SHELF_FALL = 8;
    /** The most a coast goes back, as a share of its distance from the vent. */
    static final double MOST = 0.72, ALL = 1.3;

    /** Which of the {@link #WAYS} a bearing lies in, with its fraction. */
    static double way(double th) {
        double t = th / (2 * Math.PI);
        return (t - Math.floor(t)) * WAYS;
    }

    /** A value kept by bearing, between the two it lies between. */
    static double along(float[] by, double th) {
        double w = way(th);
        int i = (int) w % WAYS, j = (i + 1) % WAYS;
        double f = w - Math.floor(w);
        return by[i] * (1 - f) + by[j] * f;
    }

    /** Each value the mean of those within {@code n} bearings of it. */
    static float[] smooth(float[] by, int n) {
        float[] out = new float[by.length];
        for (int i = 0; i < by.length; i++) {
            for (int j = -n; j <= n; j++) out[i] += by[Math.floorMod(i + j, by.length)] / (2 * n + 1);
        }
        return out;
    }

    /**
     * How far back the waves have cut a coast after {@code years}, blocks. {@code coast}: how far from the vent it was;
     * {@code tall}: how high the land behind it stands; {@code most}: the share of it that may go, {@link #MOST} where the
     * island has a middle that lasts, {@link #ALL} where it has none.
     */
    static double back(IslandShape.Plan p, double th, double coast, double tall, double firm, double years, double strength,
                       double most) {
        return back(p, th, coast, tall, firm, 0, years, strength, most);
    }

    /** The same for a coast that stands there only since the year {@code from}, a later eruption's (round 423). */
    static double back(IslandShape.Plan p, double th, double coast, double tall, double firm, double from, double years, double strength,
                       double most) {
        years -= from;
        if (years <= 0 || strength <= 0 || coast <= 0) return 0;
        // In the first two years it is loose grit all through; then its warmth has set the middle to rock.
        double fresh = Math.min(years, SETS), after = years - fresh;
        double rock = firm * HARD * years + (1 - firm) * (LOOSE * fresh + SET * after);
        double d = Math.sqrt(2 * rock * strength * p.r() / Math.max(6, tall));
        // The swells come in on the side the breach was: the wind's.
        // A low ring that is to go altogether has no lee: every storm runs right over it.
        double calm = most > 1 ? 0.8 : 0.25;
        d *= calm + (1 - calm) * (0.5 + 0.5 * Math.cos(th - p.notch()));
        return Math.min(d, most * coast);
    }

    /** The sea floor the waves leave {@code out} blocks out from the cliff's foot, blocks over the sea. */
    static double shelf(double out) {
        // A beach at the cliff's foot, then the shelf.
        return out < 3 ? 0.4 - 0.5 * out : -1.1 - Math.min(SHELF, (out - 3) * 0.45) - Math.max(0, out - 9) / SHELF_FALL;
    }

    /** How wide the shelf before the coast stays, blocks, and how deep it lies at its outer edge. */
    static final double BROAD = 12, BRINK = 4.4;
    /** The slope the ground goes down at beyond it, and how deep the swells reach for each block of loose coast they took. */
    private static final double DOWN = 0.42, STIRS = 0.9;
    /** How the shelf itself falls towards that edge: what stands higher on its outer part is the old coast's rim. */
    private static final double FALLS = 0.28, INNER = 7;

    /**
     * The least depth of the sea floor {@code off} blocks out from the coast that stands on a day of the island, as a height
     * over the sea; 99 on the shelf's inner part, which {@link #shelf} says all about (round 439). The coast goes back and the shelf with
     * it: what lay before the old coast is worn down to a slope of a third to a half, out to the floor of the sea, first near
     * its top and then deeper and deeper. Without it the island's old outline was left lying round it a few blocks under
     * the sea, its straight edges and all, like a tray.
     */
    static double deep(IslandShape.Plan p, int x, int z, double off, double day) {
        // Neither the brink nor the slope runs on at one distance.
        double out = off + 1.8 * ValueNoise.noise(x + p.noise(), z - p.noise(), 8) - BROAD - 2.5 * ValueNoise.noise(x - p.noise(), z, 29);
        if (out <= -INNER) return 99;
        if (out <= 0) return -BRINK - out * FALLS;
        double slope = DOWN + 0.08 * ValueNoise.noise(x, z + p.noise(), 23);
        return -BRINK - Math.min(out * slope, STIRS * WaveField.work(day, 1));
    }

    /**
     * How high the ness stands at a place, blocks over the sea, minus a great deal where there is none: what the waves cut
     * off the weather side they lay down in the island's lee, a low point of black sand, broad where it leaves the island
     * and drawn out to a tip that the swells from either side bend. {@code from}: how far from the vent the coast stands
     * on the lee bearing now; {@code length}: how far the ness reaches beyond it.
     */
    static double spit(IslandShape.Plan p, double dx, double dz, double from, double length) {
        if (length < 3) return -99;
        double way = p.notch() + Math.PI + 0.25 * Math.sin(p.ph()[1]);
        double a = dx * Math.cos(way) + dz * Math.sin(way), c = -dx * Math.sin(way) + dz * Math.cos(way);
        double t = Math.max(0, (a - from) / length);
        c -= 0.22 * length * Math.sin(p.ph()[2]) * t * t + 3 * ValueNoise.noise((int) a + p.noise(), 0, 17);
        // Hollow sides: wide at its root, running out thin.
        double half = t >= 1 ? 0 : (4 + (0.30 * p.r() - 4) * Math.pow(1 - t, 1.7)) * Math.min(1, 6 * (1 - t));
        half += 2.5 * ValueNoise.noise((int) dx - p.noise(), (int) dz, 12) * Math.min(1, half / 6);
        double ends = Math.max(Math.max(0, t - 1) * length, 0.4 * from - a);
        double out = Math.hypot(Math.max(Math.abs(c) - half, 0), ends);
        double top = 1.7 + 1.3 * ValueNoise.noise((int) dx, (int) dz + p.noise(), 11);
        return out <= 0 ? 0.6 + top * Math.min(1, (half - Math.abs(c)) / 7) : 0.4 - out * 0.42;
    }

    /** How far the ness reaches for the blocks cut off the rest. */
    static double reach(IslandShape.Plan p, double cut) {
        return 0.62 * p.r() * Math.sqrt(Math.min(1, cut / 2 / 45000));
    }

    /** How far from the vent the cone about it reaches, blocks. */
    static final int CONE = 13;

    /**
     * How high the ground may stand over the lava round about, {@code d} blocks from the vent: a low cone of spatter with
     * a pit where the lava went back down. While it is poured the lava heaps up over its vent, and set as it stood that
     * heap was a spire. No limit past {@link #CONE}.
     */
    static double cone(IslandShape.Plan p, int x, int z, double d) {
        if (d > CONE) return 99;
        double n = ValueNoise.noise(x + p.noise(), z + p.noise(), 6);
        return Math.max(1, 5 - 0.75 * Math.abs(d - 5 - 1.2 * n) + 0.8 * n);
    }

    /** By how much a column must stand over most of those round it to be a post, blocks. */
    static final double POST = 3;

    /**
     * What a column of the crater comes down to once the lava has gone: {@code h} itself, unless it stands {@link #POST}
     * blocks and more over at least five of the eight round it; then the middle height of those. Rock that set while the
     * lake stood high is ground to the lake a restarted server pours on with, and stood up as a post a block wide where
     * that lake then sank. A step, a wall or the cone's rim has too many columns of its own height beside it to be one.
     */
    static double post(double h, double[] round) {
        double[] low = java.util.Arrays.stream(round).filter(r -> h - r >= POST).sorted().toArray();
        return low.length < 5 ? h : low[low.length / 2];
    }
}
