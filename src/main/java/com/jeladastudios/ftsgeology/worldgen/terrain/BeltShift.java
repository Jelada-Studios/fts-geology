// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import net.minecraft.util.Mth;

import java.util.concurrent.atomic.LongAdder;

/**
 * How far a column's altitude belts stand off the lines its climate gives, in degrees of summer warmth at the sea
 * (BELT_FACES): added to {@link AltitudeBelts#waver}, so the tree line, the meadow, the scree and the snow line all
 * move together, some fifteen blocks a degree at ten metres a block.
 *
 * <p>The lines stood at one height over a climate, wavering a few blocks: seen from a kilometre off across a face
 * eight hundred blocks high, the scree began along a ruled line. On a real range they follow the ground. A face
 * turned to the afternoon sun (south and south-west here, the northern hemisphere's way) is warmer at the same
 * height, and holds its trees, its meadow and its bare ground higher; a shaded face keeps its snow and its scree
 * lower; a chute down a face is a cold hollow the snow runs down, and the rib between two chutes stands in the sun
 * and lets the meadow climb. And over a few hundred blocks the lines rise and fall for no reason a map shows.</p>
 *
 * <p>So the shift is two things. The <b>wander</b> is plain noise, three waves long, middling and short, centred on
 * nought. The <b>face</b> is read off the ground's own broad shape: at each chunk corner (a node, {@link #SPACING}
 * blocks apart) the ground's height and its four neighbours' give which way the ground falls and whether the node
 * lies in a hollow or on a rib; between nodes it is blended, eased at the nodes. The ground asked is ReliefGround.coarseAt: the broad
 * shape with its texture and the named mountains, with no valleys cut in it and no tile behind it, a pure function
 * of the place that every thread gets the same answer from; a chunk being made never reads another chunk's blocks
 * for it. A valley's own walls are not in that ground, and a volcano's cone is not: their faces keep the line of
 * the country round them.</p>
 *
 * <p>Both parts are odd about nought (a face and the face opposite it shift by the same and opposite amounts, a
 * hollow as a rib), so the lines stand, taken over a range, where the climate's tables put them. Steepness itself
 * moves nothing here: steep ground going bare is the surface rules' own business, on the real ground.
 * Yellowstone's swell keeps the one climate it was given (ReliefYellowstone.climateWeight): the shift fades out over
 * it. Only the relief world made since BELT_FACES has a shift at all; everywhere else it is exactly nought, and the
 * lines are the old ones to the last bit.</p>
 */
public final class BeltShift {

    private BeltShift() {}

    /** Blocks between the nodes the ground's faces are read at: the chunks' corners. */
    static final int SPACING = 16;
    /** The most a face turned full to the sun gains, degrees; the slope (rise a block) from which it counts in full. */
    static final double SUN = 1.6, SUN_SLOPE = 0.364;
    /** The way a sunny face looks, a unit vector on (x, z): 200 degrees from north, south-south-west (north is -z). */
    static final double SUN_X = -0.342, SUN_Z = 0.940;
    /** The most a chute loses and a rib gains, degrees; the depth of hollow, blocks, at which most of it is reached. */
    static final double GULLY = 0.9, GULLY_DEPTH = 4.0;
    /** A node's shift is held within this, degrees. */
    static final double FACE_MOST = 2.4;
    /** The wander's three waves: how much each adds at most, degrees, and how long it is, blocks. */
    static final double WANDER_LONG = 0.9, WAVE_LONG = 640.0, WANDER_MID = 0.8, WAVE_MID = 192.0,
            WANDER_SHORT = 0.4, WAVE_SHORT = 28.0;

    /** The broad ground at the nodes, and the nodes' shifts, once worked out: by node, not by block. */
    private static final ColumnCache<Double> HEIGHTS = new ColumnCache<>(15), NODES = new ColumnCache<>(15);
    private static final LongAdder MADE = new LongAdder(), NANOS = new LongAdder();

    /**
     * The degrees added to the lines' waver at a column. Exactly 0.0 outside the relief world and in a world made
     * before BELT_FACES. Any thread.
     */
    public static double at(int x, int z) {
        if (!WorldgenRevision.has(WorldgenRevision.BELT_FACES) || !Relief.active()) return 0.0;
        double d = wander(x, z) + face(x, z);
        double swell = ReliefYellowstone.climateWeight(x, z);
        return swell <= 0 ? d : (1.0 - swell) * d;
    }

    /** The part of {@link #at} that is the ground's own faces, with the same fading over Yellowstone: for reports. */
    public static double faceAt(int x, int z) {
        if (!WorldgenRevision.has(WorldgenRevision.BELT_FACES) || !Relief.active()) return 0.0;
        double swell = ReliefYellowstone.climateWeight(x, z);
        return (swell <= 0 ? 1.0 : 1.0 - swell) * face(x, z);
    }

    /** The lines' rise and fall for no reason of the ground's: three waves of noise, centred on nought. Pure. */
    static double wander(int x, int z) {
        return WANDER_LONG * ValueNoise.noise(x + 40503, z - 17389, WAVE_LONG)
                + WANDER_MID * ValueNoise.noise(x - 9157, z + 23011, WAVE_MID)
                + WANDER_SHORT * ValueNoise.noise(x + 3539, z - 271, WAVE_SHORT);
    }

    /** The faces' shift at a column: blended between the four nodes round it. */
    static double face(int x, int z) {
        int i = Math.floorDiv(x, SPACING), j = Math.floorDiv(z, SPACING);
        double fx = (x - SPACING * i) / (double) SPACING, fz = (z - SPACING * j) / (double) SPACING;
        // Eased, as the noise's own weights are: blended straight, the lines kinked along the chunks' edges.
        fx = fx * fx * (3.0 - 2.0 * fx);
        fz = fz * fz * (3.0 - 2.0 * fz);
        return Mth.lerp(fz, Mth.lerp(fx, node(i, j), node(i + 1, j)), Mth.lerp(fx, node(i, j + 1), node(i + 1, j + 1)));
    }

    /**
     * A node's shift, kept once worked out. Not kept while this thread's answers about Yellowstone and the named
     * mountains only stand in for them (ReliefYellowstone.unsure): the ground asked then may lack a mountain.
     */
    private static double node(int i, int j) {
        long key = ColumnCache.key(i, j);
        Double kept = NODES.get(key);
        if (kept != null) return kept;
        long t0 = System.nanoTime();
        double shift = nodeShift(height(i, j), height(i + 1, j), height(i - 1, j), height(i, j + 1), height(i, j - 1));
        if (!ReliefYellowstone.unsure()) NODES.put(key, shift);
        MADE.increment();
        NANOS.add(System.nanoTime() - t0);
        return shift;
    }

    /** The broad ground at a node (ReliefGround.coarseAt), kept as the nodes are. */
    private static double height(int i, int j) {
        long key = ColumnCache.key(i, j);
        Double kept = HEIGHTS.get(key);
        if (kept != null) return kept;
        double h = ReliefGround.coarseAt(SPACING * i, SPACING * j);
        if (!ReliefYellowstone.unsure()) HEIGHTS.put(key, h);
        return h;
    }

    /**
     * A node's shift from its own height and the four round it, blocks: the ground to its east (+x), west, south
     * (+z) and north. The way it faces, and whether it lies in a hollow (the four stand over it: a chute, colder) or on
     * a rib (they stand under it: warmer). Pure.
     */
    static double nodeShift(double here, double east, double west, double south, double north) {
        double gx = (east - west) / (2.0 * SPACING), gz = (south - north) / (2.0 * SPACING);
        double hollow = (east + west + south + north) / 4.0 - here;
        return Mth.clamp(sunward(gx, gz) - GULLY * Math.tanh(hollow / GULLY_DEPTH), -FACE_MOST, FACE_MOST);
    }

    /**
     * The warmth of a face by the way it is turned, degrees: the ground rising {@code gx} a block to the east and
     * {@code gz} a block to the south. A face looks the way its ground falls; turned to the sun it gains {@link #SUN},
     * turned from it it loses as much, side on nothing, and ground gentler than {@link #SUN_SLOPE} in proportion. Pure.
     */
    static double sunward(double gx, double gz) {
        return SUN * -(gx * SUN_X + gz * SUN_Z) / Math.max(Math.hypot(gx, gz), SUN_SLOPE);
    }

    /** How far either way, in nodes, the slope of a whole mountain side is read. */
    private static final int BROAD = 4;
    private static final ColumnCache<Double> SUNNY = new ColumnCache<>(14);

    /**
     * How far a column's mountain side looks to the sun, -1 (away from it) to 1, gentle ground in proportion: the same
     * reading as a face's ({@link #sunward}) off the ground sixty-four blocks either way, so a spur or a chute in the side
     * does not count. Blended between the nodes. For the larch forest, which keeps to the sunny sides.
     */
    public static double sunny(int x, int z) {
        int i = Math.floorDiv(x, SPACING), j = Math.floorDiv(z, SPACING);
        double fx = (x - SPACING * i) / (double) SPACING, fz = (z - SPACING * j) / (double) SPACING;
        return Mth.lerp(fz, Mth.lerp(fx, sunnyNode(i, j), sunnyNode(i + 1, j)), Mth.lerp(fx, sunnyNode(i, j + 1), sunnyNode(i + 1, j + 1)));
    }

    private static double sunnyNode(int i, int j) {
        long key = ColumnCache.key(i, j);
        Double kept = SUNNY.get(key);
        if (kept != null) return kept;
        double reach = 2.0 * BROAD * SPACING;
        double s = sunward((height(i + BROAD, j) - height(i - BROAD, j)) / reach, (height(i, j + BROAD) - height(i, j - BROAD)) / reach) / SUN;
        if (!ReliefYellowstone.unsure()) SUNNY.put(key, s);
        return s;
    }

    /** Another world: nothing kept. */
    public static void clear() {
        HEIGHTS.clear();
        NODES.clear();
        SUNNY.clear();
        MADE.reset();
        NANOS.reset();
    }

    /** For the log: how many nodes were worked out and what one cost. */
    public static String summary() {
        long n = MADE.sum();
        return n == 0 ? "belt faces: no node yet"
                : String.format(java.util.Locale.ROOT, "belt faces: %d nodes, %.1f us each", n, NANOS.sum() / 1000.0 / n);
    }
}
