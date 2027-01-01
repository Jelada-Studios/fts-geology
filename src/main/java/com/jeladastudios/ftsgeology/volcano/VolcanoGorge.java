// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A river the cone was built over runs on through its flank in a gorge of its own (GORGES). The network that lays the
 * rivers knows nothing of the volcanoes, so a large cone stood on a river's course and buried it: the river ran up to
 * the foot and stopped, and came out again on the far side. A river that was there before the mountain cuts down as the
 * mountain grows, and keeps its course through it in a steep valley, as the Columbia does through the Cascades.
 *
 * <p>The gorge follows the river's own course, its bends and its widths, since it is read off the network column by
 * column; its water is the network's, level with the river up and down stream. Its channel is left as the river laid
 * it; a low bank of a couple of blocks runs beside the water, then the wall rises steeply at first and more gently
 * higher up, so a deep gorge is wider at the top than a shallow one, and it meets the flank with a rounded brink, not a
 * hard edge. Its walls show the cone's beds, lava and ash in turn lying parallel to the flank, and its floor is gravel
 * and rock. Only the column's own numbers are read, so every chunk builds its part of it in any order.</p>
 */
final class VolcanoGorge {
    private VolcanoGorge() {}

    /** What {@link #cap} gives for a column in the river's own channel: the cone is not built there at all. */
    static final int CHANNEL = Integer.MIN_VALUE + 1;
    /**
     * What {@link #cap} gives for a column of the channel where the flank stands more than {@link #DEEPEST} over the
     * water: the river runs on under the cone in a tunnel, roofed a few blocks over its water.
     */
    static final int TUNNEL = Integer.MIN_VALUE + 2;
    /**
     * {@link #shape}'s first value for a creek's gully (CREEK_GULLIES): {GULLY, water, out from its edge, the valley's
     * side or NaN, how much of the gully is cut this near the summit (0 to 1)}.
     */
    static final double GULLY = -30001.0;
    /** A creek's dry gully: how deep it is cut in its middle up the flank, blocks; and the farthest out from the creek's edge its sides reach. */
    static final double GULLY_DEPTH = 8.0, GULLY_HALF = 20.0;
    /** A gully's sides, blocks up a block out from its floor: steep, as a ravine down a volcano's flank is. */
    static final double GULLY_SLOPE = 1.4;
    /**
     * How high the flank may stand over a creek's water, smooth, blocks, for its gully to be cut down to the water and
     * the creek to run open in it. Above, the gully is dry, its floor rising from a block over the water at its head to
     * {@link #GULLY_DEPTH} under the flank, half a block a block of the flank's rise.
     */
    static final double GULLY_OPEN = 20.0;
    /** Over how many blocks out from the summit kept round the crater a gully deepens to its full depth. */
    static final double GULLY_TAPER = 48.0;
    /**
     * The deepest a gorge is cut, blocks from the water to the flank. A river passing near a big cone's summit would
     * have needed a slot four hundred blocks deep; there it goes under the mountain instead, as a river does through a
     * lava tube or under a lava dam, and the gorge ends at a headwall over the tunnel's mouth.
     */
    static final int DEEPEST = 128;
    /** The low bank between the water and the wall, blocks out from the channel's edge. */
    static final double BANK = 2.0;
    /** The wall's rise, blocks up a block out: steep in its lower part, gentler above. */
    static final double STEEP = 1.6, GENTLE = 0.9;
    /** How high the steep lower part reaches over the bank, blocks. */
    static final double INNER = 12.0;
    /** How far the brink is rounded where the wall meets the flank, blocks. */
    static final double BRINK = 7.0;
    /** The sea's level the river network lays its rivers down to: a mouth at the sea needs no gorge. */
    private static final int RIVER_SEA = 63;
    /** How near the crater's edge a river is left buried: the summit is its own work. */
    static final double SUMMIT_KEEP = 1.3;

    /**
     * The cone's profile {@code target} at a column held down to the gorge of a river running near it; the profile as
     * it was where none does; {@link #CHANNEL} in the river's own channel.
     */
    static int cap(VolcanoPlan.Ctx c, int gx, int gz, double dist, double ang, int target, double localGround) {
        return cap(shape(c, gx, gz, dist, ang), target, VolcanoEdifice.gullySmooth(c, gx, gz, localGround, dist, ang, target));
    }

    /** The same from the gorge's {@link #shape} at the column (null where there is none). */
    static int cap(double[] g, int target) {
        return cap(g, target, Double.NaN);
    }

    /**
     * The same, {@code smooth} the column's top without the flank's small roughness (VolcanoEdifice.flankRough), or NaN:
     * a creek's gully is laid by it, so the few blocks of roughness neither open and close the creek from one column to
     * the next nor tilt the gully's floor.
     */
    static int cap(double[] g, int target, double smooth) {
        if (g == null) return target;
        if (g[0] == GULLY) return gully(g, target, Double.isNaN(smooth) ? target : smooth);
        // A V valley (GORGE_VALLEYS): its side, met by the flank in a rounded brink; never a tunnel.
        if (g.length == 2) {
            if (g[0] == CHANNEL) return CHANNEL;
            // Rounded against the column's own top, ridges and all, so the side meets the flank without a step.
            return Math.min(target, (int) Math.round(smoothMin(target, g[0], VALLEY_BRINK)));
        }
        boolean deep = (g.length > 3 ? g[3] : target - g[1]) > DEEPEST;
        if (g[0] == CHANNEL) return deep ? TUNNEL : CHANNEL;
        if (deep) return target;
        double wall = g[0], brink = BRINK;
        if (g.length > 2) {
            wall = Math.max(wall, g[1] + reachFloor(target - g[1], g[2]));
            // The brink's rounding gone by the reach's end, so the flank past it carries on level with it.
            brink = BRINK * (1.0 - Math.min(1.0, g[2]));
        }
        if (wall >= target || brink < 0.5) return Math.min(target, (int) Math.round(wall));
        return Math.min(target, (int) Math.round(smoothMin(target, wall, brink)));
    }

    /**
     * A creek's gully (CREEK_GULLIES) at a column whose top is {@code target}, {@code smooth} without its roughness: a
     * floor {@link #GULLY_DEPTH} under the flank's smooth top, sides rising from it at {@link #GULLY_SLOPE} until they
     * meet the flank, gone by {@link #GULLY_HALF} out. Where the floor comes down to the creek's water the creek runs open
     * in it; above, the gully is dry and its floor stands a block or more over the water, the creek rising at its head.
     * Laid from the column's smooth top, not its own: the roughness opened and buried the creek column by column, a
     * channel broken by dams, and a floor taken from each column's top stood under its downhill bank as a bench.
     */
    static int gully(double[] g, int target, double smooth) {
        double w = g[1], over = Math.max(0.0, g[2]), taper = g.length > 4 ? g[4] : 1.0;
        double rise = smooth - w;
        // Open by the flank's own height over the water, the taper aside: near the summit the flank stands far over
        // it, and a taper counted in opened a shaft down to the creek there.
        boolean open = rise <= GULLY_OPEN;
        if (open && g[2] <= 0) return CHANNEL;
        // Deep at its head, a block over the water, and shallower up the flank (GULLY_OPEN).
        double depth = open ? Math.max(0.0, rise) : Math.max(GULLY_DEPTH, GULLY_OPEN - 1.0 - (rise - GULLY_OPEN) * 0.5);
        double base = open ? w : smooth - depth * taper;
        double cut = Math.min(target, base + GULLY_SLOPE * over);
        // Past where its sides meet the flank it eases back into it over a few blocks (a flank rising across the gully
        // meets them further out), and near the summit the whole gully does.
        double meet = depth / GULLY_SLOPE;
        double s = Math.min(1.0, Math.max(0.0, (over - meet) / Math.max(1.0, Math.min(6.0, GULLY_HALF - meet))));
        if (over >= GULLY_HALF) s = 1.0;
        double keep = (1.0 - s * s * (3.0 - 2.0 * s)) * (open ? 1.0 : taper);
        double top = target - (target - cut) * keep;
        // A dry gully's floor stays over the water: it is the creek's water that runs there, not a pool of its own.
        if (!open) top = Math.max(top, Math.min(target, w + 1));
        if (g.length > 3 && !Double.isNaN(g[3])) top = Math.min(top, smoothMin(target, g[3], VALLEY_BRINK));
        return Math.min(target, (int) Math.round(top));
    }

    /**
     * The gorge at a column: {the highest its ground may stand, the water's top block, the share of the way out to the
     * river's reach, the smooth flank's height over the water}, or in its channel {CHANNEL, the water's top block, the
     * share of the way to the channel's edge, the same height}; null
     * where no river runs near enough under the cone to cut one.
     */
    static double[] shape(VolcanoPlan.Ctx c, int gx, int gz, double dist, double ang) {
        if (!WorldgenRevision.has(WorldgenRevision.GORGES) || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || !RiverNetwork.ready()) return null;
        if (WorldgenRevision.has(WorldgenRevision.GORGE_VALLEYS)) return valley(c, gx, gz, dist, ang);
        if (dist <= VolcanoEdifice.craterEdge(c, ang) * SUMMIT_KEEP) return null;
        RiverNetwork.At a = RiverNetwork.at(gx, gz);
        if (a.distance() == Double.MAX_VALUE || a.lake() || a.sunk()) return null;
        int w = (int) Math.floor(a.water());
        if (w <= RIVER_SEA) return null;
        double over = a.distance() - a.halfWidth();
        // How deep the cone stands over the water here, smooth (no roughness, no ridges): whether the river runs in a gorge
        // or under the cone is chosen by it, so neighbouring columns and the two banks agree.
        double smooth = VolcanoEdifice.coneSmoothY(c, dist, ang, w);
        double depth = Double.isNaN(smooth) ? 0.0 : smooth - w;
        if (over <= 0) return new double[]{CHANNEL, w, a.distance() / Math.max(0.5, a.halfWidth()), depth};
        // The river is found only so far from its middle: the wall has met the flank by then, however deep the gorge.
        double most = RiverNetwork.queryReach() - a.halfWidth() - EDGE;
        if (over >= most) return null;
        return new double[]{w + rise(over, wallNoise(c, gx, gz), slopeNoise(c, gx, gz)), w, over / most, depth};
    }

    // === V valleys (GORGE_VALLEYS) =============================================================

    /** A valley side's rise, blocks up a block out (about forty degrees), and how much it leans along the river. */
    static final double VALLEY_SLOPE = 0.85, VALLEY_LEAN = 0.2;
    /** How steep the valley's foot is over its first blocks past the bank, and how high that part reaches. */
    static final double VALLEY_FOOT = 1.3, VALLEY_FOOT_H = 5.0;
    /** Out from a river's edge, the exact side hands over to the course from here to there (CREEK_GULLIES), blocks. */
    static final double EXACT_NEAR = 10.0, EXACT_FAR = 26.0;
    /** Over how many blocks short of the network's reach the exact side hands over to the course, blocks. */
    static final double HAND_OVER = 24.0;
    /** How far the brink is rounded where a valley side meets the flank, blocks. */
    static final double VALLEY_BRINK = 9.0;
    /** How far over the flank's smooth profile a valley side is still given to the column, blocks. */
    static final double VALLEY_OVER = 60.0;
    /** The grid the river's course over a cone is read on, and how far past the cone's foot it is read, blocks. */
    static final int GRID = 12, PAST_FOOT = 160;
    /** The finer grid the course is read on since CREEK_GULLIES, blocks. */
    static final int GRID_FINE = 8;

    /**
     * How much steeper a valley's sides stand near the summit: 1 out from half the cone's reach, rising smoothly to
     * {@code 1 + HEAD_STEEP} (some 68 degrees) at the summit kept round the crater.
     */
    static double headSteep(VolcanoPlan.Ctx c, double dist, double ang) {
        double keep = VolcanoEdifice.craterEdge(c, ang) * SUMMIT_KEEP, head = VolcanoEdifice.coneReach(c) * HEAD_FROM;
        if (head <= keep || dist >= head) return 1.0;
        double t = Math.min(1.0, (head - dist) / (head - keep));
        return 1.0 + HEAD_STEEP * t * t * (3.0 - 2.0 * t);
    }

    /**
     * The narrowest channel that keeps its valley through a cone, half its width in blocks: a headwater creek narrower
     * than this is built over, the cone's own flank its spring, and it comes out again at the foot, as streams do on a
     * volcano. Every hillside of the relief world has one, and each would have opened a valley to the summit.
     */
    static final double CREEK_HALF = 2.0;

    /** How much steeper a valley's sides grow at the summit, and from what share of the cone's reach inwards. */
    static final double HEAD_STEEP = 2.0, HEAD_FROM = 0.5;

    /** How high over the water a valley side stands {@code over} blocks out from the channel's edge (noise in -1..1). */
    static double valleyRise(double over, double rough, double lean) {
        double out = over - BANK;
        if (out <= 0) return 0.0;
        double slope = VALLEY_SLOPE * (1.0 + VALLEY_LEAN * lean);
        double footRun = VALLEY_FOOT_H / VALLEY_FOOT;
        double h = out <= footRun ? out * VALLEY_FOOT : VALLEY_FOOT_H + (out - footRun) * slope;
        return Math.max(0.0, h + rough * Math.min(3.0, 0.08 * h));
    }

    /**
     * The river's course over a cone, read once on a grid ({@link #GRID}) over the cone and {@link #PAST_FOOT} round it:
     * at each grid point the height the valley's side stands to (the nearest channel's water and the rise out from it),
     * and that water. Pure: every thread, chunk and the far view read the same.
     */
    record Course(int x0, int z0, int n, int grid, boolean smooth, float[] side, float[] water) {
        double sideAt(int x, int z) { return smooth ? curve(side, x, z) : lerp(side, x, z); }
        double waterAt(int x, int z) { return lerp(water, x, z); }

        /**
         * Between the grid's points along a smooth curve (Catmull-Rom both ways, CREEK_GULLIES): straight between them,
         * the side's slope broke on every line of the grid. Where a point of the four by four is missing, as before.
         */
        private double curve(float[] f, int x, int z) {
            double fx = (x - x0) / (double) grid, fz = (z - z0) / (double) grid;
            int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
            if (i < 1 || j < 1 || i + 2 >= n || j + 2 >= n) return lerp(f, x, z);
            double u = fx - i, v = fz - j;
            double[] row = new double[4];
            for (int a = 0; a < 4; a++) {
                double p0 = f[(i - 1) * n + j - 1 + a], p1 = f[i * n + j - 1 + a], p2 = f[(i + 1) * n + j - 1 + a], p3 = f[(i + 2) * n + j - 1 + a];
                if (Double.isNaN(p0) || Double.isNaN(p1) || Double.isNaN(p2) || Double.isNaN(p3)) return lerp(f, x, z);
                row[a] = catmull(p0, p1, p2, p3, u);
            }
            return catmull(row[0], row[1], row[2], row[3], v);
        }

        private static double catmull(double p0, double p1, double p2, double p3, double t) {
            return p1 + 0.5 * t * (p2 - p0 + t * (2 * p0 - 5 * p1 + 4 * p2 - p3 + t * (3 * (p1 - p2) + p3 - p0)));
        }

        private double lerp(float[] f, int x, int z) {
            double fx = (x - x0) / (double) grid, fz = (z - z0) / (double) grid;
            int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
            if (i < 0 || j < 0 || i + 1 >= n || j + 1 >= n) return Double.NaN;
            double u = fx - i, v = fz - j;
            double a = f[i * n + j], b = f[(i + 1) * n + j], cc = f[i * n + j + 1], d = f[(i + 1) * n + j + 1];
            if (Float.isNaN((float) a) || Float.isNaN((float) b) || Float.isNaN((float) cc) || Float.isNaN((float) d)) return Double.NaN;
            return (a * (1 - u) + b * u) * (1 - v) + (cc * (1 - u) + d * u) * v;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<Long, Course> COURSES = new java.util.concurrent.ConcurrentHashMap<>();
    /** The courses being read, so a cone's is read once while the other threads that reach it wait for it. */
    private static final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Course>> READING =
            new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * The most courses kept, some 400 KB each for a large cone: a long pregeneration, or Distant Horizons drawing every
     * cone in its far view, kept every one it met until the server stopped. One let go is read again the same.
     */
    static final int COURSES_KEPT = 64;
    /** The courses this thread is reading now: asked for again inside its own reading, it reads it rather than wait on itself. */
    private static final ThreadLocal<java.util.Set<Long>> OWN = ThreadLocal.withInitial(java.util.HashSet::new);
    private static final Course NONE = new Course(0, 0, 0, GRID, false, new float[0], new float[0]);

    /** Forgets the courses read: the server is stopping. */
    static void clear() {
        COURSES.clear();
    }

    /**
     * A cone's river course, read on first asking: by one thread, the others reaching the cone meanwhile waiting for
     * it (worked out, then put: never inside the table). Under C2ME each thread that met a new cone read the whole of it.
     */
    static Course course(VolcanoPlan.Ctx c) {
        long key = ((long) c.x << 32) ^ (c.z & 0xFFFFFFFFL) ^ ((long) c.coneBaseR << 52);
        Course got = COURSES.get(key);
        if (got != null) return got;
        java.util.Set<Long> own = OWN.get();
        if (own.contains(key)) return read(c);
        java.util.concurrent.CompletableFuture<Course> mine = new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.CompletableFuture<Course> other = READING.putIfAbsent(key, mine);
        if (other != null) return other.join();
        own.add(key);
        try {
            got = COURSES.get(key);
            if (got == null) {
                got = read(c);
                // Full: one let go, not all, so the cones being built go on finding theirs.
                if (COURSES.size() >= COURSES_KEPT) {
                    var it = COURSES.keySet().iterator();
                    if (it.hasNext()) {
                        it.next();
                        it.remove();
                    }
                }
                COURSES.put(key, got);
            }
            mine.complete(got);
            return got;
        } catch (Throwable e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            own.remove(key);
            READING.remove(key);
        }
    }

    /** For the stall report: how many are being worked out now. */
    static int pending() {
        return READING.size();
    }

    private static Course read(VolcanoPlan.Ctx c) {
        // Every thread waits for the river squares it reads, so the course kept is every thread's.
        Course[] out = new Course[1];
        RiverNetwork.mayWait(() -> out[0] = readNow(c));
        return out[0];
    }

    /** The most idle workers called to a course. */
    private static final int HANDS = 12;

    private static Course readNow(VolcanoPlan.Ctx c) {
        int reach = VolcanoEdifice.coneReach(c) + PAST_FOOT;
        boolean fine = WorldgenRevision.has(WorldgenRevision.CREEK_GULLIES);
        int grid = fine ? GRID_FINE : GRID;
        int n = 2 * reach / grid + 2;
        int x0 = c.x - reach, z0 = c.z - reach;
        // The channel's points: where the grid point is in a channel, its water and half width.
        it.unimi.dsi.fastutil.floats.FloatArrayList px = new it.unimi.dsi.fastutil.floats.FloatArrayList(),
                pz = new it.unimi.dsi.fastutil.floats.FloatArrayList(), pw = new it.unimi.dsi.fastutil.floats.FloatArrayList(),
                ph = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int x = x0 + i * grid, z = z0 + j * grid;
                RiverNetwork.At a = RiverNetwork.at(x, z);
                // Creek or river by the width the network laid (trendHalf): one whose width wanders across the line
                // (RIVER_REACHES) is the one or the other all along its course.
                if (a.distance() == Double.MAX_VALUE || a.lake() || a.sunk() || a.trendHalf() < CREEK_HALF) continue;
                // The channel's middle, from the point: the way across to it is not known, so the point itself stands
                // for it, off by its distance either way; the exact river is read near the water (valley).
                if (a.distance() > a.halfWidth() + grid * 0.75) continue;
                px.add(x);
                pz.add(z);
                pw.add((float) Math.floor(a.water()));
                // Since CREEK_GULLIES the point's own distance is taken off its half width: a column is never nearer the
                // channel than the point puts it, so the course stands at the side or a little over it. Taken as the
                // middle, a point at the channel's far edge put the column a channel's width too near and the course
                // under the exact side, a trough where the one handed over to the other.
                ph.add((float) (fine ? a.halfWidth() - a.distance() : a.halfWidth()));
            }
        }
        if (px.isEmpty()) return NONE;
        float[] side = new float[n * n], water = new float[n * n];
        java.util.Arrays.fill(side, Float.NaN);
        java.util.Arrays.fill(water, Float.NaN);
        int m = px.size();
        // Every point of the grid against every point of the channel, a second and more over a wide shield: by lines, with
        // the idle workers.
        new com.jeladastudios.ftsgeology.util.SharedLines<Void>(com.jeladastudios.ftsgeology.util.IdleHands.PLATES, n, i -> {
            for (int j = 0; j < n; j++) {
                int x = x0 + i * grid, z = z0 + j * grid;
                double best = Double.MAX_VALUE;
                int at = -1;
                for (int k = 0; k < m; k++) {
                    double dx = x - px.getFloat(k), dz = z - pz.getFloat(k);
                    double over = Math.sqrt(dx * dx + dz * dz) - ph.getFloat(k);
                    // The lowest side over all channels near: a valley is cut by its own river.
                    double h = pw.getFloat(k) + valleyRise(Math.max(0.0, over), 0.0, 0.0);
                    if (h < best) {
                        best = h;
                        at = k;
                    }
                }
                side[i * n + j] = (float) best;
                water[i * n + j] = pw.getFloat(at);
            }
        }).all(HANDS);
        return new Course(x0, z0, n, grid, fine, side, water);
    }

    /**
     * The valley at a column (GORGE_VALLEYS): {the height its side stands to there, the water's top block}, or in the
     * river's channel {CHANNEL, the water's top block}; null where the valley stands over the cone, so the cone is built
     * as it is.
     */
    static double[] valley(VolcanoPlan.Ctx c, int gx, int gz, double dist, double ang) {
        if (dist <= VolcanoEdifice.craterEdge(c, ang) * SUMMIT_KEEP) return null;
        RiverNetwork.At a = RiverNetwork.at(gx, gz);
        double side = Double.NaN, water = Double.NaN, near = Double.NaN;
        // A creek near (CREEK_GULLIES): its gully, with whatever valley of a river stands here too. Creek or river by
        // the width the network laid (trendHalf), as the course reads it; the distance past its edge by its own width.
        double creekWater = Double.NaN, creekOver = Double.NaN;
        if (a.distance() != Double.MAX_VALUE && !a.lake() && !a.sunk() && a.trendHalf() < CREEK_HALF
                && WorldgenRevision.has(WorldgenRevision.CREEK_GULLIES)) {
            double over = a.distance() - a.halfWidth();
            int w = (int) Math.floor(a.water());
            if (over < GULLY_HALF && w > RIVER_SEA) {
                creekWater = w;
                creekOver = over;
            }
        }
        if (a.distance() != Double.MAX_VALUE && !a.lake() && !a.sunk() && a.trendHalf() >= CREEK_HALF) {
            near = a.distance();
            int w = (int) Math.floor(a.water());
            if (w <= RIVER_SEA) return null;
            double over = a.distance() - a.halfWidth();
            if (over <= 0) return new double[]{CHANNEL, w};
            side = w + valleyRise(over, wallNoise(c, gx, gz), slopeNoise(c, gx, gz));
            water = w;
        }
        Course course = course(c);
        if (course.n > 0) {
            double far = course.sideAt(gx, gz);
            if (!Double.isNaN(far)) {
                // Rough like the near side, so the two meet without a seam.
                double farWater = course.waterAt(gx, gz);
                far += wallNoise(c, gx, gz) * Math.min(3.0, 0.08 * Math.max(0.0, far - farWater));
                if (Double.isNaN(side)) {
                    side = far;
                    water = farWater;
                } else {
                    // The exact river near its water, the course out where the network stops finding it, handed over
                    // smoothly before that edge: no step where the exact side ends. Since CREEK_GULLIES by the distance
                    // out from the river itself, a few dozen blocks: where a creek is the nearest water the exact river
                    // is not known, and handed over at the network's reach the side stepped along the line where the
                    // creek became the nearer.
                    double edge = RiverNetwork.queryReach();
                    double t = WorldgenRevision.has(WorldgenRevision.CREEK_GULLIES)
                            ? Math.min(1.0, Math.max(0.0, (near - a.halfWidth() - EXACT_NEAR) / (EXACT_FAR - EXACT_NEAR)))
                            : Math.min(1.0, Math.max(0.0, (near - (edge - HAND_OVER)) / (HAND_OVER - 4.0)));
                    t = t * t * (3.0 - 2.0 * t);
                    side += (far - side) * t;
                    water += (farWater - water) * t;
                }
            }
        }
        // A gully deepens from nothing at the summit kept round the crater, as a valley's side steepens into a headwall.
        double taper = Double.NaN;
        if (!Double.isNaN(creekWater)) {
            double from = VolcanoEdifice.craterEdge(c, ang) * SUMMIT_KEEP;
            double t = Math.min(1.0, Math.max(0.0, (dist - from) / GULLY_TAPER));
            taper = t * t * (3.0 - 2.0 * t);
        }
        if (Double.isNaN(side) || water <= RIVER_SEA) {
            return Double.isNaN(creekWater) ? null : new double[]{GULLY, creekWater, creekOver, Double.NaN, taper};
        }
        // Towards the summit the sides steepen into a headwall, so a valley in the inner flank climbs to the crater's
        // rim instead of leaving a wall where the summit is kept.
        side = water + (side - water) * headSteep(c, dist, ang);
        // Well over the cone's own flank here (by its smooth profile from the water): nothing of the valley shows. The
        // flank's ridges stand over its smooth profile, so the side is kept well past it and met by the column's own top.
        // Since VALLEY_EDGES the column's own top meets the side (cap), wherever it stands: the smooth profile from the
        // water lay far under the real flank of a cone built over high ground, and the valley ended in a step there.
        if (!WorldgenRevision.has(WorldgenRevision.VALLEY_EDGES)) {
            double flank = VolcanoEdifice.coneSmoothY(c, dist, ang, (int) Math.floor(water));
            if (Double.isNaN(flank) || side >= flank + VALLEY_BRINK + VALLEY_OVER) return null;
        }
        if (!Double.isNaN(creekWater)) return new double[]{GULLY, creekWater, creekOver, side, taper};
        return new double[]{side, Math.floor(water)};
    }

    /**
     * How high a tunnel's roof stands over the water's top block at a share {@code across} (0 to 1) of the way from
     * the channel's middle to its edge: an arch, six blocks clear in the middle and three at the sides.
     */
    static int roof(double across) {
        double a = Math.min(1.0, Math.max(0.0, across));
        return (int) Math.round(6.0 - 3.0 * a * a);
    }

    /** How far inside the river's reach the gorge's wall has met the flank, blocks. */
    static final double EDGE = 3.0;

    /**
     * The least the wall stands at a share {@code t} (0 to 1) of the way out to the river's reach, for a flank
     * {@code depth} blocks over the water: rising to the flank itself by the reach's end. Without it a deep gorge ended
     * where the river could no longer be found, sixty blocks out, in a wall fifty blocks high.
     */
    static double reachFloor(double depth, double t) {
        if (depth <= 0) return 0.0;
        double s = Math.min(1.0, Math.max(0.0, t));
        return depth * s * s * (3.0 - 2.0 * s);
    }

    /**
     * How high over the water's top block the ground may stand {@code over} blocks out from the channel's edge: the
     * bank level with the water, then the wall, steep and then gentler; {@code rough} in -1..1 roughens it, {@code lean}
     * in -1..1 makes it a little steeper or gentler along the river.
     */
    static double rise(double over, double rough, double lean) {
        double out = over - BANK;
        if (out <= 0) return 0.0;
        double steep = STEEP * (1.0 + 0.25 * lean), gentle = GENTLE * (1.0 + 0.25 * lean);
        double inner = INNER / steep;
        double h = out <= inner ? out * steep : INNER + (out - inner) * gentle;
        // Rougher up the wall than at its foot, where the river keeps it clean.
        return Math.max(0.0, h + rough * Math.min(2.5, 0.25 * h));
    }

    /**
     * The smaller of two heights with the corner between them rounded over {@code k} blocks: the brink where the
     * gorge's wall meets the flank.
     */
    static double smoothMin(double a, double b, double k) {
        double h = Math.max(k - Math.abs(a - b), 0.0) / k;
        return Math.min(a, b) - h * h * k * 0.25;
    }

    private static double wallNoise(VolcanoPlan.Ctx c, int gx, int gz) {
        return VolcanoEdifice.surfaceNoise(c, gx + 911, gz - 577);
    }

    private static double slopeNoise(VolcanoPlan.Ctx c, int gx, int gz) {
        return com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + (int) (c.phaseB * 4096), gz - 4099, 48.0 * c.scale);
    }

    /**
     * The rock of a gorge's wall at height {@code y}: the cone's beds, lying parallel to its flank ({@code profile},
     * the flank's height over this column), lava (basalt, smooth basalt) and cinders (blackstone) a few blocks thick,
     * ash (tuff) and andesite in beds of two at most between them. The game's springs of water and lava sit only in a
     * rock it knows (stone, andesite, tuff...) with that rock over and under them: thick soft beds in a fresh wall a
     * hundred blocks high drew lava falls down it into the forest, and sheets of water over its foot.
     */
    static BlockState bed(VolcanoPlan.Ctx c, int gx, int gz, int y, int profile) {
        double down = profile - y + 2.5 * VolcanoEdifice.surfaceNoise(c, gx - 233, gz + 419);
        int layer = (int) Math.floor(down / 4.0);
        long h = com.jeladastudios.ftsgeology.util.SeedHash.mix((long) layer * 0x9E3779B97F4A7C15L ^ (long) (c.phaseA * 1.0e6));
        int pick = (int) Math.floorMod(h, 20L);
        boolean upper = down - layer * 4.0 < 2.0;
        if (pick < 6) return Blocks.BASALT.defaultBlockState();
        if (pick < 9) return Blocks.SMOOTH_BASALT.defaultBlockState();
        if (pick < 12) return Blocks.BLACKSTONE.defaultBlockState();
        // A soft bed: its upper half the lava that came down over it.
        if (pick < 17) return (upper ? Blocks.BASALT : Blocks.TUFF).defaultBlockState();
        return (upper ? Blocks.BLACKSTONE : Blocks.ANDESITE).defaultBlockState();
    }

    /**
     * The top block of a column of the gorge at {@code y}, the flank's height over it {@code profile} and the water's top
     * block {@code water}: its floor beside the water, gravel and rock; its wall bare, the cone's beds; its brink, held
     * down little, the flank's own {@code skin}.
     */
    static BlockState top(net.minecraft.util.RandomSource rng, VolcanoPlan.Ctx c, int gx, int gz, int y, int profile, int water,
                          BlockState skin) {
        if (y <= water + 1) return floor(rng);
        if (profile - y >= 3) return bed(c, gx, gz, y, profile);
        return skin;
    }

    /** How far under a gorge column's top the ground's water is sealed with rock, blocks. */
    static final int SEAL = 6;

    /**
     * Water in the ground under a column of the gorge's wall turned to the cone's rock, down {@link #SEAL} blocks from
     * {@code top}: a pocket of the country's ground water the wall was cut down beside ran out of its face and down the
     * wall as a sheet, and lay at its foot as a square of water.
     */
    static void seal(net.minecraft.world.level.LevelAccessor level, VolcanoPlan.Ctx c, int gx, int gz, int top, int profile) {
        net.minecraft.core.BlockPos.MutableBlockPos m = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int y = top - 1; y >= top - SEAL; y--) {
            net.minecraft.world.level.material.FluidState f = level.getBlockState(m.set(gx, y, gz)).getFluidState();
            // The river's own water is left: only the ground's.
            if (f.isEmpty() || f.getType() instanceof com.jeladastudios.ftsgeology.fluid.RiverWaterFluid) continue;
            level.setBlock(m, bed(c, gx, gz, y, profile), 2);
        }
    }

    /** The floor of the gorge beside the water: gravel, with rock showing through. */
    static BlockState floor(net.minecraft.util.RandomSource rng) {
        int r = rng.nextInt(10);
        return (r < 6 ? Blocks.GRAVEL : r < 8 ? Blocks.COBBLESTONE : Blocks.STONE).defaultBlockState();
    }
}
