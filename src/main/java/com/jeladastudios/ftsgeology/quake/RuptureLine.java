// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import java.util.ArrayList;
import java.util.List;

/**
 * A straight rupture for an experiment's quake (see {@link FixedQuake}): laid exactly where it is asked, so the same
 * command breaks the same line every time. Pure.
 *
 * <p>The strike is a compass bearing in degrees: 0 runs north (towards negative Z, as the game's compass has it),
 * 90 east (positive X), 180 south, 270 west. A rupture runs both ways from its epicentre, so 90 and 270 lay the same
 * line.</p>
 */
public final class RuptureLine {

    private RuptureLine() {}

    /** Blocks between the points of a straight trace at most: the planner traces a real fault at the same step. */
    public static final int STEP = 8;

    /**
     * The bearing of a line running along {@code (x, z)}, degrees from 0 up to but not 180: a line has no arrow, so
     * a direction and its reverse give the same bearing (east and west both 90). 90 where the direction is nothing.
     */
    public static double bearing(double x, double z) {
        if (!(x * x + z * z > 1e-18)) return 90.0;
        double deg = Math.toDegrees(Math.atan2(x, -z));
        deg = ((deg % 180.0) + 180.0) % 180.0;
        // A hair under 180 is a line due north, as 0 is.
        return deg > 180.0 - 1e-9 ? 0.0 : deg;
    }

    /** The unit vector along a bearing, {x, z}. */
    public static double[] direction(double strikeDegrees) {
        double r = Math.toRadians(strikeDegrees);
        double x = Math.sin(r), z = -Math.cos(r);
        // Clean zeros for the four main bearings, so a line due east stays on one row of blocks.
        if (Math.abs(x) < 1e-12) x = 0.0;
        if (Math.abs(z) < 1e-12) z = 0.0;
        return new double[]{x, z};
    }

    /**
     * A straight trace {@code length} blocks long centred on {@code cx, cz}, along the bearing: points evenly spaced, no
     * more than {@link #STEP} apart, both ends included. Each point's strike runs along the line; the slip is 1 at the
     * middle and falls to nothing at the ends, as the planner's own traces do. A length under 2 is a single point.
     */
    public static List<QuakePlanner.TracePoint> straight(int cx, int cz, double strikeDegrees, int length) {
        double[] d = direction(strikeDegrees);
        double half = Math.max(0, length) / 2.0;
        List<QuakePlanner.TracePoint> out = new ArrayList<>();
        if (half < 1.0) {
            out.add(new QuakePlanner.TracePoint(cx, cz, d[0], d[1], 1.0));
            return out;
        }
        int n = (int) Math.ceil(2.0 * half / STEP);
        for (int i = 0; i <= n; i++) {
            double t = -half + 2.0 * half * i / n;
            double slip = Math.max(0.0, 1.0 - Math.abs(t) / (half + 1.0));
            out.add(new QuakePlanner.TracePoint((int) Math.round(cx + d[0] * t), (int) Math.round(cz + d[1] * t),
                    d[0], d[1], slip));
        }
        return out;
    }

    /** Horizontal distance from a point to a trace, its points joined in order by straight lines, blocks. */
    public static double distance(List<QuakePlanner.TracePoint> trace, double x, double z) {
        return Isolation.faultDistance(trace, x, z);
    }

    /** A trace's length end to end, blocks. */
    public static double length(List<QuakePlanner.TracePoint> trace) {
        if (trace.size() < 2) return 0.0;
        QuakePlanner.TracePoint a = trace.get(0), b = trace.get(trace.size() - 1);
        return Math.hypot(b.x() - a.x(), b.z() - a.z());
    }
}
