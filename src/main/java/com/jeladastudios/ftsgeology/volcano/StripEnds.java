// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Where the strips of old lava down a volcano come to water (CONE_RIVERS). A strip is a pure function of bearing and
 * distance ({@link VolcanoEdifice#flowAt}) and knew nothing of the rivers: it was left out over a river's bed and went on
 * over the far bank as if the river had not been there. Lava that comes to a river stops in it. So a strip ends at the
 * first river, lake or sea it meets, in a steep black front on the near bank, and nothing of it lies beyond.
 *
 * <p>A strip is walked once down each of its lanes, a block apart across it, from high on the flank to its toe, and each
 * lane is cut off at the first water it meets. What is asked is the river network and the map's own ground, never a block,
 * so a chunk reads nothing of its neighbours and the answer is the same whichever chunk asks first.</p>
 */
final class StripEnds {

    private StripEnds() {}

    /** How far up from the water a strip's front swells to its full height, and how high it stands there, blocks. */
    static final double FRONT_LONG = 14.0, FRONT_HIGH = 3.0;
    /** Lanes either side of a lane whose end holds it too, so a front is one front and not a comb. */
    private static final int BESIDE = 2;
    /** Water so near the side of a lane is met by it, blocks: a strip does not squeeze by along a bank. */
    private static final double SIDE = 1.0;

    /** A volcano's strips: by strip and lane, how far from the volcano's middle the lane ends; none for no water. */
    private record Ends(int half, float[][] stop) {}

    private static final ConcurrentHashMap<Long, Ends> KNOWN = new ConcurrentHashMap<>();

    /** Forgets them: the server is stopping, and the next world may be another. */
    static void clear() {
        KNOWN.clear();
        SHORES.clear();
        OldFlows.clear();
    }

    /** The water round shields: by volcano, how far out the first water lies by bearing; NaN where none has asked yet. */
    private static final ConcurrentHashMap<Long, float[]> SHORES = new ConcurrentHashMap<>();

    /**
     * Whether water lies between a shield and a column of its skirt: a tongue of younger lava down a shield
     * ({@link VolcanoEdifice#shieldTongue}) is only a darker skin, and it too was laid on over a river's far bank. The
     * bearings, a block apart at the skirt's edge, are walked out from the shield's flank as they are asked about.
     */
    static boolean beyondWater(Ctx c, int gx, int gz) {
        if (!ConeGround.on() || c.isle != null) return false;
        double dx = gx - c.x, dz = gz - c.z, dist = Math.sqrt(dx * dx + dz * dz);
        double from = 0.7 * c.coneBaseR, to = Math.max(c.apronReach, c.coneBaseR);
        if (dist <= from) return false;
        long key = com.jeladastudios.ftsgeology.util.SeedHash.hash(Double.doubleToLongBits(c.phaseA),
                c.x ^ Double.hashCode(to), c.z, c.coneBaseR);
        float[] shore = SHORES.computeIfAbsent(key, k -> {
            float[] a = new float[(int) Math.ceil(2.0 * Math.PI * to)];
            java.util.Arrays.fill(a, Float.NaN);
            return a;
        });
        int i = Math.floorMod((int) Math.floor(Math.atan2(dz, dx) / (2.0 * Math.PI) * shore.length), shore.length);
        if (Float.isNaN(shore[i])) {
            double ang = (i + 0.5) / shore.length * 2.0 * Math.PI, cos = Math.cos(ang), sin = Math.sin(ang);
            RiverNetwork.mayWait(() -> {
                float met = Float.POSITIVE_INFINITY;
                int n = 0;
                for (double d = from; d <= to; d += 2.0, n++) {
                    if (!water((int) Math.floor(c.x + cos * d + 0.5), (int) Math.floor(c.z + sin * d + 0.5), n % 4 == 0)) continue;
                    met = (float) d;
                    break;
                }
                shore[i] = met;
            });
        }
        return dist > shore[i];
    }

    /**
     * How far a column of a strip lies from the water its lane ends at, blocks; infinite where the lane meets none.
     * Negative on or past the water, where nothing of the strip lies, and off every strip.
     */
    static double left(Ctx c, double ang, double dist) {
        if (OldFlows.on(c)) {
            return OldFlows.left(c, (int) Math.floor(c.x + Math.cos(ang) * dist + 0.5), (int) Math.floor(c.z + Math.sin(ang) * dist + 0.5));
        }
        if (!VolcanoEdifice.flowAt(c, ang, dist)) return -1.0;
        // Only the large mountain's strips and the small ones' of the world's own; a cinder cone's tongue stays on its flank.
        if (!ConeGround.on() || c.isle != null) return Double.POSITIVE_INFINITY;
        double most = -1.0;
        if (FlankCones.tongue(c, ang, dist)) most = Double.POSITIVE_INFINITY;
        if (c.flows == 0 || dist < c.craterR * 0.9 || dist > c.flowReach) return most;
        Ends e = ends(c);
        for (int i = 0; i < c.flows; i++) {
            double off = across(c, i, ang, dist);
            if (Math.abs(off) > VolcanoEdifice.flowHalf(c, dist)) continue;
            int lane = Math.max(0, Math.min(2 * e.half, (int) Math.round(off) + e.half));
            most = Math.max(most, e.stop[i][lane] - dist);
        }
        return most;
    }

    /** How high a strip's front stands over the ground at a column so far from the water, blocks; 0 away from it. */
    static int front(double left) {
        if (!(left > 0.0) || left >= FRONT_LONG) return 0;
        // Straight up at the water, then falling back up the strip to the skin it is everywhere else.
        double back = Math.max(0.0, (left - 4.0) / (FRONT_LONG - 4.0));
        return (int) Math.round(FRONT_HIGH * (1.0 - back * back) * Math.min(1.0, 0.5 + left * 0.5));
    }

    /** The front's rock: lava chilled black by the water, basalt with blackstone in it. */
    static BlockState rock(int x, int y, int z) {
        double v = ValueNoise.noise(x + 57 + y * 5, z - 83, 3.0);
        return (v > 0.25 ? Blocks.BLACKSTONE : v < -0.45 ? Blocks.SMOOTH_BASALT : Blocks.BASALT).defaultBlockState();
    }

    /** Blocks across strip {@code i} from its middle line. */
    private static double across(Ctx c, int i, double ang, double dist) {
        double turn = Math.atan2(Math.sin(ang - c.flowAim[i]), Math.cos(ang - c.flowAim[i]));
        return turn * dist - VolcanoEdifice.flowWander(c, i, dist);
    }

    private static Ends ends(Ctx c) {
        long key = com.jeladastudios.ftsgeology.util.SeedHash.hash(Double.doubleToLongBits(c.phaseA),
                c.x ^ Double.hashCode(c.flowReach), c.z ^ Double.hashCode(c.flowWidth), c.flows);
        Ends known = KNOWN.get(key);
        if (known != null) return known;
        Ends[] made = new Ends[1];
        // A small volcano is built on the server's own thread, which else takes a river not worked out yet for none.
        RiverNetwork.mayWait(() -> made[0] = walk(c));
        Ends other = KNOWN.putIfAbsent(key, made[0]);
        return other != null ? other : made[0];
    }

    private static Ends walk(Ctx c) {
        int half = (int) Math.ceil(VolcanoEdifice.flowHalf(c, c.flowReach)) + 1;
        float[][] stop = new float[c.flows][2 * half + 1];
        // No river of the network runs under a large mountain, but a lake may touch its foot; by a fissure one may run near.
        double from = c.coneHeight <= 0 ? Math.max(1.0, c.craterR) : Math.max(c.craterR, 0.5 * c.coneBaseR);
        for (int i = 0; i < c.flows; i++) {
            float[] met = new float[2 * half + 1];
            for (int k = 0; k <= 2 * half; k++) {
                double off = k - half;
                met[k] = Float.POSITIVE_INFINITY;
                // Every other block for a river, no brook being narrower with its banks, and every eighth for the sea.
                int n = 0;
                for (double d = from; d <= c.flowReach + 2.0; d += 2.0, n++) {
                    if (Math.abs(off) > VolcanoEdifice.flowHalf(c, d) + 1.0 || !wet(c, i, off, d, n % 4 == 0)) continue;
                    // Back to the first of it.
                    double at = d;
                    while (at - 1.0 >= from && at > d - 8.0 && wet(c, i, off, at - 1.0, true)) at -= 1.0;
                    met[k] = (float) at;
                    break;
                }
            }
            for (int k = 0; k <= 2 * half; k++) {
                float least = met[k];
                for (int s = 1; s <= BESIDE; s++) {
                    if (k - s >= 0) least = Math.min(least, met[k - s] + s);
                    if (k + s <= 2 * half) least = Math.min(least, met[k + s] + s);
                }
                stop[i][k] = least;
            }
        }
        return new Ends(half, stop);
    }

    /** Whether strip {@code i} comes to water {@code off} blocks beside its middle line at a distance from the volcano's middle. */
    private static boolean wet(Ctx c, int i, double off, double d, boolean sea) {
        double ang = c.flowAim[i] + (VolcanoEdifice.flowWander(c, i, d) + off) / d;
        return water((int) Math.floor(c.x + Math.cos(ang) * d + 0.5), (int) Math.floor(c.z + Math.sin(ang) * d + 0.5), sea);
    }

    /** Whether a column holds a river's or a lake's water, or the {@code sea}'s if that is asked too, or lies right beside a river's. */
    static boolean water(int x, int z, boolean sea) {
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() != Double.MAX_VALUE && !a.sunk()
                && (a.within(SIDE) || a.floor() <= Math.floor(a.water()) - 0.5)) return true;
        return sea && RawGround.heightAt(x, z) < 62.0;
    }
}
