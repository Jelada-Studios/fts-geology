// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import net.minecraft.server.level.ServerLevel;

import java.util.function.DoubleSupplier;

/**
 * Where on the plates an island is born by itself (round 424), by the mod's own plate model: over a live plume (Hawaii,
 * whose old islands down the track are dead), in the band of volcanoes on the plate that rides over at a subduction zone
 * (Tonga, Nishinoshima), and, more rarely, on the axis of a mid-ocean ridge (Surtsey). Quiet sea floor in the middle of a
 * plate, a trench, and a fault where two plates only slide by each other never bear one. An arc mostly stands on land of
 * its own raising, and the sea is too deep for an island a little way off it; so the sea behind the band counts as well,
 * less the farther out, and so does the sea just off a plume.
 *
 * <p>How likely each is goes from 0 to 1 and is only a weight for the draw: places are strewn by chance and one is drawn
 * by its weight, so no birth falls on a grid. The arithmetic is apart from the reading, for a unit test.</p>
 */
public final class IslandSetting {

    private IslandSetting() {}

    /** What bears the island there. */
    public enum Kind { NONE, HOTSPOT, ARC, RIDGE, ORDINARY }

    /** What a place is, and its weight in the draw: 0 with {@link Kind#NONE}, up to 1 elsewhere. */
    public record Reading(Kind kind, double weight) {
        static final Reading NONE = new Reading(Kind.NONE, 0.0);
    }

    /** How likely a ridge's axis is beside an arc's or a plume's middle: most of a ridge never reaches the face. */
    static final double RIDGE_SHARE = 0.35;
    /** The sea behind an arc's band: its likelihood at the band beside the band's middle. */
    static final double FLANK_SHARE = 0.35;
    /** How far out of its dome a plume still counts, times the dome's radius. */
    private static final double PLUME_WIDER = 1.6;
    /** How far behind the relief world's band the flank goes, blocks. */
    private static final double FLANK_RELIEF = 5000;
    /** An ordinary sea floor's weight once it counts at all ({@link BirthClock#ordinary}): a volcanic sea within reach goes first. */
    static final double ORDINARY_SHARE = 0.01;
    /** Less than this is the edge of a band, blended to nothing: no birth. */
    static final double LEAST = 0.05;

    /**
     * The setting from what the model reads at a place, the likeliest where bands lie over each other.
     *
     * @param plume 0 to 1, how strongly the live plume under or beside the place works; 0 well off it
     * @param arc   0 to 1, how far into an arc's band of volcanoes, or how near behind it, it lies
     * @param s     the plate reading there
     * @param width the fault zone's width, blocks
     */
    static Reading of(double plume, double arc, PlateSample s, double width) {
        double motion = 0.4 + 0.6 * Math.min(1.0, Math.max(Math.abs(s.convergence()), s.shear()) / 1.2);
        double h = Math.sqrt(Math.max(0.0, Math.min(1.0, plume)));
        double a = Math.max(0.0, Math.min(1.0, arc)) * motion;
        double r = RIDGE_SHARE * ridge(s, width) * motion;
        double most = Math.max(h, Math.max(a, r));
        if (most < LEAST) return Reading.NONE;
        return new Reading(most == h ? Kind.HOTSPOT : most == a ? Kind.ARC : Kind.RIDGE, most);
    }

    /** How near the axis of a ridge between two ocean plates, 1 on it, 0 from a fault's width out. */
    static double ridge(PlateSample s, double width) {
        if (s.boundaryType() != FaultType.DIVERGENT || !s.plateKind().isOceanic() || !s.neighbourKind().isOceanic()) return 0.0;
        return bump(s.faultDistance() / width);
    }

    /** The band of an arc's volcanoes by the plates alone: a quarter to three quarters of the fault zone in from the trench. */
    static double arc(PlateSample s, double width) {
        return s.overridingSide() ? bump((s.across(width) - 0.5) / 0.35) : 0.0;
    }

    /** The sea behind an arc on the plate that rides over: from {@code from} blocks off the trench, whole to {@code to}, gone {@code out} on. */
    static double flank(PlateSample s, double from, double to, double out) {
        double d = s.faultDistance();
        if (!s.overridingSide() || d < from || d >= to + out) return 0.0;
        return FLANK_SHARE * (d <= to ? 1.0 : 1.0 - (d - to) / out);
    }

    private static double bump(double t) {
        double u = 1.0 - t * t;
        return u <= 0.0 ? 0.0 : u * u;
    }

    /** The setting at a column of a level. Off the server thread, for the numbers it is asked in. */
    static Reading at(ServerLevel level, int x, int z) {
        return at(level.getSeed(), TectonicMap.sample(level, x, z), x, z);
    }

    /** The same by the seed and the plate reading there. */
    static Reading at(long seed, PlateSample s, int x, int z) {
        GeologyParams p = GeologyParams.current();
        double width = p.faultWidth(), arc;
        if (Relief.active()) {
            // The relief world raises its arcs in a band of its own, kilometres behind where the plates alone would have it.
            arc = Math.max(Relief.arc(x, z), flank(s, Relief.arcFrom(), Relief.arcTo(), FLANK_RELIEF));
        } else {
            arc = Math.max(arc(s, width), flank(s, 0.15 * width, 0.85 * width, 0.65 * width));
        }
        GeologyParams wide = new GeologyParams(p.plateScale(), p.plateJitter(), p.faultWidth(), p.oceanShare(), p.hotspots(), p.hotspotScale(),
                p.hotspotDensity(), p.hotspotRadius() * PLUME_WIDER, p.hotspotBasinScale(), p.beltFactor(), p.uplift(), p.demScale(),
                p.horizontal(), p.layers());
        return of(HotspotMap.plumeStrength(seed, x, z, wide), arc, s, width);
    }

    /** This reading, or an ordinary sea's where the plates bear no island and {@code allowed}. */
    static Reading orOrdinary(Reading r, boolean allowed) {
        return allowed && r.kind() == Kind.NONE ? new Reading(Kind.ORDINARY, ORDINARY_SHARE) : r;
    }

    /** The chance that one throw of the dice comes up, thrown every {@code look} ticks, for a birth every {@code days}. */
    static double odds(int look, double days) {
        return Math.min(1.0, look / (days * 24000.0));
    }

    /**
     * The order in which places are tried: drawn one after another by their weights, none twice, those of no weight left
     * out. The first one is drawn exactly by its share of all the weights.
     *
     * @param random a number from 0 to below 1 at each asking
     */
    static int[] drawn(double[] weights, DoubleSupplier random) {
        int n = 0;
        double[] key = new double[weights.length];
        Integer[] at = new Integer[weights.length];
        for (int i = 0; i < weights.length; i++) {
            if (!(weights[i] > 0.0)) continue;
            // The waiting time of an event that comes at the rate of its weight: whichever comes first is drawn first.
            key[i] = -Math.log(1.0 - random.getAsDouble()) / weights[i];
            at[n++] = i;
        }
        java.util.Arrays.sort(at, 0, n, java.util.Comparator.comparingDouble(i -> key[i]));
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = at[i];
        return out;
    }
}
