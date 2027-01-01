// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The old lava flows down a volcano's flanks in a world made since {@link WorldgenRevision#OWNER_420}: a few narrow tongues
 * of dark rock, in place of the three kinds of strip before it (the flows from the summit, the tongue out of a cinder
 * cone's breach and a shield's broad tongues), which were twenty to fifty blocks wide, glowed as if they had stopped
 * yesterday and ended on a straight edge.
 *
 * <p>What is drawn is what a single flow leaves: it runs in a channel between levees of its own chilled rock, a block
 * high, where it is wide enough to have any; it bends slowly; every flow is as long as its own eruption made it; and over
 * its last blocks it thins, loses its levees, narrows and stops in rounded toes. Four to seven blocks wide on a
 * stratovolcano, whose lava is stiff and little, up to ten on a shield. All of them are cold: basalt, smooth basalt and
 * blackstone in patches, the edges of the oldest broken down to tuff and coarse earth. Only an eruption while the world is
 * played lays rock that glows.</p>
 *
 * <p>All of it is worked out from the volcano's plan alone, with a hash of its own and never with the plan's random
 * source, so every chunk, every thread and the far view agree and no neighbouring chunk is read. A flow that comes to a
 * river, a lake or the sea stops there in the steep black front {@link StripEnds} gives it, as wide as the flow is. An
 * island at sea keeps its own ({@link OceanColumn}), and an extinct volcano has none left.</p>
 */
public final class OldFlows {

    private OldFlows() {}

    /** Off every flow; on one: its bare edge, its channel or whole width, or a levee standing a block over the ground. */
    static final int NONE = -1, EDGE = 0, CHANNEL = 1, LEVEE = 2;
    private static final int KINDS = 4;

    /** The width from which a flow has levees, blocks: a channel of four with one on either side. */
    static final double LEVEED = 6.0;
    /** The least and most a flow takes to thin out to its end, blocks. */
    static final double TAPER_LEAST = 15.0, TAPER_MOST = 25.0;
    /** The widest a flow may be on a stratovolcano (or a fissure, or out of a cinder cone there) and on a shield, blocks. */
    static final double WIDEST_STEEP = 7.0, WIDEST_SHIELD = 10.0;
    /** How far onto the apron a flow may run at the most, as a share of the apron. */
    private static final double APRON_SHARE = 0.5;
    private static final long SALT = 0x01DF10F5L;

    /**
     * One flow. Out of a cinder cone's breach ({@code cone}) it runs straight down from {@code ox, oz} along {@code ux,
     * uz}; from the summit or a crack high on the flank it follows the bearing {@code aim} out from the volcano's middle.
     *
     * @param from  how far from there it starts, blocks
     * @param len   how long it is
     * @param wide  its full width
     * @param amp   how far it bends to either side at most, over {@code wave} blocks from bend to bend, {@code phase}
     *              where along that it starts
     * @param taper over how many blocks it thins to its end
     * @param side  which side its larger toe lies on
     * @param old   how weathered it is, 0 to 1
     * @param noise an offset for its rock
     * @param split how far down it leaves the flow it is an arm of, turning aside to {@code side}; 0 for a whole flow
     */
    record Flow(boolean cone, double ox, double oz, double ux, double uz, double aim, double from, double len, double wide,
                double amp, double wave, double phase, double taper, int side, double old, int noise, double split) {

        /** How far the flow's middle lies to the side at {@code s} blocks from its start. */
        double bend(double s) {
            double w = s * Math.PI * 2 / wave + phase;
            // Straight out of its vent, bending more as the slope eases.
            double off = amp * Math.min(1.0, s / 70.0) * (Math.sin(w) + 0.3 * Math.sin(w / 0.43 + 1.0)) / 1.3;
            // An arm runs with its flow to the split and then ever further aside.
            double on = s - split;
            return split <= 0 || on <= 0 ? off : off + side * 0.5 * on / (1.0 + on / 90.0);
        }
    }

    static final Flow[] EMPTY = new Flow[0];

    /** Whether a volcano's old lava is drawn as these flows: a land volcano in a world made for them. */
    static boolean on(Ctx c) {
        return c.isle == null && WorldgenRevision.has(WorldgenRevision.OWNER_420);
    }

    /** The flows of a plan's volcano, worked out on first asking and kept with the plan. */
    static Flow[] of(Ctx c) {
        Flow[] k = c.oldFlows;
        if (k == null) {
            k = plan(c);
            c.oldFlows = k;
        }
        return k;
    }

    private static double rand(long h, int slot) {
        return SeedHash.rand01(SeedHash.mix(h ^ (slot * 0x9E3779B97F4A7C15L)));
    }

    /** How many flows a volcano is given, not counting a cinder cone's. */
    private static int count(Ctx c, double roll) {
        return switch (c.type) {
            case SHIELD -> c.size == VolcanoSize.LARGE ? 3 + (int) (roll * 3) : c.size == VolcanoSize.MEDIUM ? 2 + (int) (roll * 2) : 1;
            case STRATOVOLCANO -> c.size == VolcanoSize.LARGE ? 2 + (int) (roll * 2) : 1 + (int) (roll * 2);
            case CALDERA -> 1 + (int) (roll * 2);
            case FISSURE -> 2 + (int) (roll * 2);
        };
    }

    /** A flow's width in blocks, by the kind and size of the volcano. */
    private static double width(Ctx c, double roll) {
        if (c.size == VolcanoSize.SMALL) return 3.0;
        boolean large = c.size == VolcanoSize.LARGE;
        if (c.type == VolcanoType.SHIELD) return Math.round(large ? 6 + roll * (WIDEST_SHIELD - 6) : 5 + 2 * roll);
        return Math.round(large ? 4 + roll * (WIDEST_STEEP - 4) : 3 + 2 * roll);
    }

    static Flow[] plan(Ctx c) {
        if (!on(c) || c.type == null || c.activity == VolcanoActivity.EXTINCT) return EMPTY;
        long h0 = SeedHash.hash(Double.doubleToLongBits(c.phaseA) ^ 31L * Double.doubleToLongBits(c.phaseC), c.x, c.z, SALT);
        int n = count(c, rand(h0, 1));
        java.util.List<Flow> out = new java.util.ArrayList<>(n + 1);
        double spin = rand(h0, 2) * Math.PI * 2;
        double reach = Math.max(10.0, c.coneBaseR);
        int dealt = (int) (rand(h0, 15) * n);
        for (int i = 0; i < n; i++) {
            long h = SeedHash.mix(h0 + (i + 1) * 0x9E3779B97F4A7C15L);
            double aim = spin + (i + 0.8 * (rand(h, 3) - 0.5)) * Math.PI * 2 / n;
            boolean cone = c.coneHeight > 0;
            double foot = cone ? VolcanoEdifice.coneRadius(c, aim) : reach;
            // The first comes over the rim, the others from the rim or out of a crack in the upper flank.
            double from = c.craterR * 0.95;
            if (cone && i > 0 && rand(h, 4) < 0.6) from = c.craterR * 1.5 + (0.05 + 0.25 * rand(h, 5)) * Math.max(0.0, foot - c.craterR);
            // Each its own length, short and long ones mixed: the volcano's own lengths are dealt out in equal shares.
            double share = 0.30 + 0.75 * ((i + dealt) % n + rand(h, 6)) / n;
            double len = share * (foot - from);
            if (!cone) len = share * reach;
            len = Math.min(len, foot + APRON_SHARE * Math.max(0.0, c.apronLen) - from);
            if (len < 8.0) continue;
            Flow f = flow(h, false, 0, 0, 0, 0, aim, from, len, width(c, rand(h, 7)));
            out.add(f);
            // Some of a large mountain's flows split round a rise in the ground, the arm the narrower and the shorter.
            if (c.size == VolcanoSize.LARGE && len > 120.0 && rand(h, 16) < 0.4) {
                double at = len * (0.45 + 0.25 * rand(h, 17));
                out.add(new Flow(false, 0, 0, 0, 0, aim, from, Math.min(len, at + (len - at) * (0.5 + 0.4 * rand(h, 18))),
                        Math.max(3.0, Math.round(f.wide * 0.65)), f.amp, f.wave, f.phase, Math.min(f.taper, 0.45 * (len - at) * 0.5),
                        f.side, f.old, f.noise + 911, at));
            }
        }
        // Out of the youngest cinder cone's breach (FLANK_CONES), as short as its own small eruption.
        FlankCones.Cone[] cones = FlankCones.of(c);
        if (cones.length > 0 && cones[0].tongueLen() > 0) {
            FlankCones.Cone k = cones[0];
            long h = SeedHash.mix(h0 ^ 0x5CA1AB1EL);
            double wide = Math.min(width(c, rand(h, 7)), WIDEST_STEEP);
            out.add(flow(h, true, k.x(), k.z(), k.outX(), k.outZ(), 0, k.rc(), k.tongueLen(), wide));
        }
        return out.toArray(EMPTY);
    }

    private static Flow flow(long h, boolean cone, double ox, double oz, double ux, double uz, double aim, double from,
                             double len, double wide) {
        double taper = Math.min(TAPER_LEAST + (TAPER_MOST - TAPER_LEAST) * rand(h, 8), 0.45 * len);
        // Long bends: from one to the next a hundred blocks and more on a large mountain, less on a small one's flank.
        double wave = Mth.clamp(len * (0.55 + 0.35 * rand(h, 9)), 30.0, 230.0);
        double amp = Math.min(wave * 0.085, 14.0) * (0.7 + 0.5 * rand(h, 10));
        return new Flow(cone, ox, oz, ux, uz, aim, from, len, wide, amp, wave, rand(h, 11) * Math.PI * 2, taper,
                rand(h, 12) < 0.5 ? -1 : 1, rand(h, 13), (int) (rand(h, 14) * 8192), 0.0);
    }

    /** Half a flow's width at {@code s} blocks from its start: rounded off at the start, narrowing and rounded at the end. */
    static double half(Flow f, double s) {
        double left = f.len - s;
        if (s < f.split || left < 0) return -1.0;
        // Wider here, narrower there down its length, never over its full width.
        double full = f.wide / 2.0 * (0.86 + 0.14 * ValueNoise.noise((int) Math.round(s) + f.noise, f.noise, 17.0));
        double t = Math.min(1.0, left / f.taper);
        double h = full * (0.55 + 0.45 * t * t * (3.0 - 2.0 * t));
        double round = Math.min(1.0, left / h);
        h *= Math.sqrt(1.0 - (1.0 - round) * (1.0 - round));
        double start = Math.min(1.0, (s + 1.0) / (full + 1.0));
        return h * Math.sqrt(1.0 - (1.0 - start) * (1.0 - start));
    }

    /**
     * How far inside a flow a column lies, {@code s} blocks down it and {@code across} to the side of its middle, blocks:
     * under nothing outside. A toe bulges out of either side of its last blocks, the larger on its own side, the smaller
     * higher up on the other.
     */
    static double inside(Flow f, double s, double across, int gx, int gz) {
        double left = f.len - s;
        if (s < f.split || left < 0) return -1.0;
        double half = half(f, s);
        // Uneven edges, never past the flow's width.
        double ragged = half < 1.2 ? 0.0 : 0.6 * (0.5 - 0.5 * ValueNoise.noise(gx + f.noise, gz - f.noise, 5.0));
        double in = half - ragged - Math.abs(across);
        if (left < f.taper) {
            in = Math.max(in, toe(f, left, across, 0.42, f.side, 0.30));
            in = Math.max(in, toe(f, left, across, 0.74, -f.side, 0.22));
        }
        return in;
    }

    private static double toe(Flow f, double left, double across, double at, int side, double share) {
        double r = Math.max(1.2, share * f.wide);
        double dl = (left - at * f.taper) / (1.8 * r), da = (across - side * 0.33 * f.wide) / r;
        double d = Math.sqrt(dl * dl + da * da);
        return (1.0 - d) * r;
    }

    /**
     * What of a flow a column carries, whatever the water does: {@link #NONE}, or which flow and which part of it, for
     * {@link #kind} and {@link #rock}. A flow runs round a cinder cone standing in its way, and nothing of any is left
     * where a lost flank took the mountain away.
     */
    static int at(Ctx c, int gx, int gz) {
        Flow[] k = of(c);
        if (k.length == 0) return NONE;
        double dx = gx - c.x, dz = gz - c.z, dist = Math.sqrt(dx * dx + dz * dz), ang = Double.NaN;
        int best = NONE;
        double deepest = 0.0;
        for (int i = 0; i < k.length; i++) {
            Flow f = k[i];
            double s, across;
            if (f.cone) {
                double qx = gx - f.ox, qz = gz - f.oz;
                s = qx * f.ux + qz * f.uz - f.from;
                if (s < 0 || s > f.len) continue;
                across = -qx * f.uz + qz * f.ux;
            } else {
                s = dist - f.from;
                if (s < 0 || s > f.len) continue;
                if (Double.isNaN(ang)) ang = Math.atan2(dz, dx);
                across = Math.atan2(Math.sin(ang - f.aim), Math.cos(ang - f.aim)) * dist;
            }
            across -= f.bend(s);
            if (Math.abs(across) > 2.0 * f.wide) continue;
            // Across the flow itself, not across the way straight down: in a bend it lies slanting.
            double turn = (f.bend(s + 1.0) - f.bend(s - 1.0)) / 2.0;
            across /= Math.sqrt(1.0 + turn * turn);
            double in = inside(f, s, across, gx, gz);
            if (in <= deepest) continue;
            deepest = in;
            int kind = in >= 1.0 ? CHANNEL : EDGE;
            // The levees: whole along the channel, gone where it thins, broken through here and there.
            if (kind == EDGE && f.wide >= LEVEED && f.len - s > f.taper && s > f.wide
                    && ValueNoise.noise(gx - f.noise, gz + f.noise, 7.0) > -0.55) kind = LEVEE;
            best = i * KINDS + kind;
        }
        if (best == NONE) return NONE;
        if (c.breach != null && (SectorCollapse.inBand(c, gx, gz) || SectorCollapse.lobe(c, gx, gz) != null)) return NONE;
        if (FlankCones.of(c).length > 0) {
            int cone = FlankCones.at(c, gx, gz);
            if (cone > 0 || cone == 0 && !k[best / KINDS].cone) return NONE;
        }
        return best;
    }

    /** The part of a flow {@link #at} found: its edge, its channel or a levee; {@link #NONE} off every flow. */
    static int kind(int at) {
        return at < 0 ? NONE : at % KINDS;
    }

    /** How many blocks a column stands over the ground it would have without the flow. */
    static int lift(int at) {
        return kind(at) == LEVEE ? 1 : 0;
    }

    /** {@link #at} with the water reckoned in: nothing of a flow on or past the water it ends at. */
    static int laid(Ctx c, int gx, int gz) {
        int at = at(c, gx, gz);
        return at < 0 || left(c, at, gx, gz) > 0.0 ? at : NONE;
    }

    /** A flow's rock at a column: basalt with blackstone and smooth basalt in patches, an old one's edge crumbled. */
    static BlockState rock(Ctx c, int at, int gx, int gz) {
        Flow f = of(c)[at / KINDS];
        int kind = kind(at);
        if (kind != CHANNEL && f.old > 0.35) {
            double worn = ValueNoise.noise(gx - 3 * f.noise, gz + f.noise, 3.5);
            if (worn > 0.75 - 0.55 * f.old) {
                // Earth only where the edge lies flat: on a levee it stood along the dark flow as a row of brown cubes.
                boolean stone = kind == LEVEE || ValueNoise.noise(gx + f.noise, gz + 3 * f.noise, 6.0) > 0.0;
                return (stone ? Blocks.TUFF : Blocks.COARSE_DIRT).defaultBlockState();
            }
        }
        // Fine enough not to lie across the flow in bars; the chilled levees and edges darker than the channel.
        double v = 0.45 * ValueNoise.noise(gx + f.noise, gz - f.noise, 3.0) + 0.55 * ValueNoise.noise(gx - f.noise, gz + 2 * f.noise, 1.7);
        double dark = kind == LEVEE ? 0.02 : kind == EDGE ? 0.12 : 0.28;
        return (v > dark ? Blocks.BLACKSTONE : v < dark - 0.38 ? Blocks.SMOOTH_BASALT : Blocks.BASALT).defaultBlockState();
    }

    // === Where a flow meets water ===========================================

    /** By volcano, flow and lane (a block apart across the flow): how far down it the lane meets water. */
    private static final ConcurrentHashMap<Long, float[][]> KNOWN = new ConcurrentHashMap<>();

    /** Lanes either side of a flow's middle, its toes with them; and beside a lane whose end holds it too. */
    private static final int LANES = 7, BESIDE = 2;

    /** Forgets them: the server is stopping, and the next world may be another. */
    static void clear() {
        KNOWN.clear();
    }

    /**
     * How far a column of a flow lies from the water the flow ends at, blocks, for {@link StripEnds#front}: infinite where
     * it meets none, under nothing on or past it and off every flow.
     */
    static double left(Ctx c, int gx, int gz) {
        int at = at(c, gx, gz);
        return at < 0 ? -1.0 : left(c, at, gx, gz);
    }

    private static double left(Ctx c, int at, int gx, int gz) {
        int i = at / KINDS;
        Flow f = of(c)[i];
        double s, across;
        if (f.cone) {
            double qx = gx - f.ox, qz = gz - f.oz;
            s = qx * f.ux + qz * f.uz - f.from;
            across = -qx * f.uz + qz * f.ux;
        } else {
            double dx = gx - c.x, dz = gz - c.z, dist = Math.sqrt(dx * dx + dz * dz), ang = Math.atan2(dz, dx);
            s = dist - f.from;
            across = Math.atan2(Math.sin(ang - f.aim), Math.cos(ang - f.aim)) * dist;
        }
        across -= f.bend(s);
        int lane = Mth.clamp((int) Math.round(across) + LANES, 0, 2 * LANES);
        return stops(c)[i][lane] - s;
    }

    private static float[][] stops(Ctx c) {
        long key = SeedHash.hash(Double.doubleToLongBits(c.phaseA) ^ 31L * Double.doubleToLongBits(c.phaseC), c.x, c.z,
                SALT + c.coneBaseR);
        float[][] known = KNOWN.get(key);
        if (known != null) return known;
        float[][][] made = new float[1][][];
        // A small volcano is built on the server's own thread, which else takes a river not worked out yet for none.
        RiverNetwork.mayWait(() -> made[0] = walk(c));
        float[][] other = KNOWN.putIfAbsent(key, made[0]);
        return other != null ? other : made[0];
    }

    /** Walks every lane of every flow down to the first water it meets. */
    private static float[][] walk(Ctx c) {
        Flow[] k = of(c);
        float[][] stop = new float[k.length][2 * LANES + 1];
        for (int i = 0; i < k.length; i++) {
            Flow f = k[i];
            float[] met = new float[2 * LANES + 1];
            int reach = (int) Math.ceil(f.wide / 2.0) + 1;
            for (int lane = 0; lane <= 2 * LANES; lane++) {
                int off = lane - LANES;
                met[lane] = Float.POSITIVE_INFINITY;
                if (Math.abs(off) > reach) continue;
                // Every other block for a river, no brook being narrower with its banks, and every eighth for the sea.
                int n = 0;
                for (double s = 0; s <= f.len + 2.0; s += 2.0, n++) {
                    if (!wet(c, f, off, s, n % 4 == 0)) continue;
                    // Back to the first of it.
                    double first = s;
                    while (first >= 1.0 && first > s - 8.0 && wet(c, f, off, first - 1.0, true)) first -= 1.0;
                    met[lane] = (float) first;
                    break;
                }
            }
            for (int lane = 0; lane <= 2 * LANES; lane++) {
                float least = met[lane];
                for (int b = 1; b <= BESIDE; b++) {
                    if (lane - b >= 0) least = Math.min(least, met[lane - b] + b);
                    if (lane + b <= 2 * LANES) least = Math.min(least, met[lane + b] + b);
                }
                stop[i][lane] = least;
            }
        }
        return stop;
    }

    /** Whether a flow comes to water {@code s} blocks down it, {@code off} blocks beside its middle. */
    private static boolean wet(Ctx c, Flow f, double off, double s, boolean sea) {
        double across = f.bend(s) + off, x, z;
        if (f.cone) {
            double along = s + f.from;
            x = f.ox + along * f.ux - across * f.uz;
            z = f.oz + along * f.uz + across * f.ux;
        } else {
            double d = Math.max(1.0, s + f.from), ang = f.aim + across / d;
            x = c.x + Math.cos(ang) * d;
            z = c.z + Math.sin(ang) * d;
        }
        return StripEnds.water((int) Math.floor(x + 0.5), (int) Math.floor(z + 0.5), sea);
    }
}
