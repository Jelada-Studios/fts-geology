// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Cinder cones on a big volcano's flanks (FLANK_CONES): Etna carries some three hundred, strung along a few fissures
 * across its flanks; Mauna Kea as many, scattered over its upper slopes after its shield stage ended. A large stratocone
 * or shield, or a medium shield, gets none to four: steep scoria cones of eight to eighteen blocks with a crater, many
 * breached on their downhill side, the youngest of a live volcano with a short lava tongue out of its breach.
 *
 * <p>All of it is worked out from the volcano's plan alone, with a hash of its own phases and place and never with the
 * plan's random source, so every chunk, every thread and the far view (TerrainMap, Distant Horizons) agree, no
 * neighbouring chunk is read, and the plan's other draws are as they were. The cones stand inside the cone's lobed foot,
 * off its summit and, on a large stratocone, out of a Plinian eruption's reach, so the mountain's footprint, its siting
 * and its summit work are untouched. Their shapes follow Wood (1980): a fresh cone stands about 0.18 of its width, its
 * crater some 0.4 of it.</p>
 *
 * <p>The cone's height is set over the flank's own: its crater floor is level, set from the flank's smooth profile at
 * the cone's centre, so on a steep flank the downhill rim falls under it and the cone is breached there, as such cones
 * are. New worlds only: without the revision the plan holds none and the mountain is built to the block as before.</p>
 */
final class FlankCones {

    private FlankCones() {}

    /**
     * One cone: its centre, the way down the flank from the summit, its height, foot and crater radius, crater depth,
     * the level of its crater floor, whether it is breached, whether it is the youngest, its lava tongue's length
     * (0 for none) and wander phase, and a noise offset.
     */
    record Cone(double x, double z, double outX, double outZ, double h, double r, double rc, double dep,
                double floor, boolean breached, boolean young, double tongueLen, double tonguePhase, int noise) {}

    static final Cone[] EMPTY = new Cone[0];

    /** Basal radius over height (Wood 1980: height 0.18 of the width), crater radius over basal radius, depth over height. */
    static final double RADIUS_PER_HEIGHT = 2.75, CRATER_SHARE = 0.40, DEPTH_SHARE = 0.40, DEPTH_LEAST = 3.0;
    /** The largest a cone's foot may be, as a share of the mountain's base radius. */
    static final double RADIUS_CAP = 0.16;
    /** The flank's curve (straight scree, a little concave at the foot) and how far the downhill half is drawn out. */
    static final double FLANK_POWER = 1.2, ELONG = 1.5;
    /** How much of the mountain's foot at a bearing a cone may reach out to. */
    static final double FOOT_KEEP = 0.93;
    /** How far off the summit a cone keeps: a share of the crater's radius, and at least so many blocks past its rim. */
    static final double SUMMIT_KEEP_SHARE = 2.2, SUMMIT_KEEP_LEAST = 24.0;
    /**
     * How far from the summit a large stratocone's cones keep, in blocks, unscaled as the summit blast is: a Plinian
     * eruption's cut meets the flank inside it (SummitBlast.REACH).
     */
    static final double BLAST_KEEP = com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.REACH;
    /** Blocks kept between two cones' feet. */
    static final double SPACING = 6.0;
    /** Half the opening of a breach either side of straight down the flank, radians. */
    static final double BREACH_HALF = Math.toRadians(30);
    /** Tries for a place for each cone. */
    static final int TRIES = 8;
    static final long SALT = 0xF1A4C0E5L;

    /** The cones a plan's volcano carries, worked out on first asking and kept with the plan. */
    static Cone[] of(Ctx c) {
        Cone[] k = c.flankCones;
        if (k == null) {
            k = plan(c);
            c.flankCones = k;
        }
        return k;
    }

    /** How many cones are asked for: the cumulative chances of 0, 1, 2, ... for this kind of volcano. */
    static double[] counts(Ctx c) {
        boolean extinct = c.activity == VolcanoActivity.EXTINCT, active = c.activity == VolcanoActivity.ACTIVE;
        if (c.size == VolcanoSize.LARGE && c.type == VolcanoType.STRATOVOLCANO && c.rift) {
            // A rift's stratovolcano is studded with cinder cones along the rift: Kilimanjaro has some two hundred and fifty.
            return extinct ? new double[]{0, 0, 0.30, 0.70, 1.0} : new double[]{0, 0, 0, 0, 0.25, 0.50, 0.75, 1.0};
        }
        if (c.size == VolcanoSize.LARGE && c.type == VolcanoType.STRATOVOLCANO) {
            return extinct ? new double[]{0.30, 0.70, 1.0} : new double[]{0.10, 0.45, 0.80, 1.0};
        }
        if (c.size == VolcanoSize.LARGE && c.type == VolcanoType.SHIELD) {
            // A live shield's cones stand along its rift zones; a sleeping or dead one is scattered with post-shield cones.
            return active ? new double[]{0.0, 0.30, 0.70, 1.0} : new double[]{0.0, 0.0, 0.30, 0.70, 1.0};
        }
        if (c.size == VolcanoSize.MEDIUM && c.type == VolcanoType.SHIELD) return new double[]{0.30, 0.70, 1.0};
        return new double[]{1.0};
    }

    /** The height range of a fresh cone, before the volcano's scale. */
    static double[] heights(Ctx c) {
        if (c.size == VolcanoSize.MEDIUM) return new double[]{5, 8};
        return c.type == VolcanoType.STRATOVOLCANO && !c.rift ? new double[]{8, 14} : new double[]{8, 16};
    }

    static Cone[] plan(Ctx c) {
        if (c.noFlankCones || !WorldgenRevision.has(WorldgenRevision.FLANK_CONES) || c.isle != null
                || c.coneHeight <= 0 || c.type == null) return EMPTY;
        double[] counts = counts(c);
        long h0 = SeedHash.hash(Double.doubleToLongBits(c.phaseA) ^ 31L * Double.doubleToLongBits(c.phaseB), c.x, c.z, SALT);
        int wanted = 0;
        double roll = SeedHash.rand01(SeedHash.mix(h0));
        while (wanted < counts.length - 1 && roll >= counts[wanted]) wanted++;
        if (wanted == 0) return EMPTY;

        // A rift's stratovolcano carries its cones along the rift, as a live shield its rift zones.
        boolean strato = c.type == VolcanoType.STRATOVOLCANO && !c.rift, extinct = c.activity == VolcanoActivity.EXTINCT;
        double s = c.scale;
        double[] hr = heights(c);
        double summitKeep = Math.max(SUMMIT_KEEP_SHARE * c.craterR, c.craterR + SUMMIT_KEEP_LEAST * s);
        double blastKeep = c.type == VolcanoType.STRATOVOLCANO && c.size == VolcanoSize.LARGE ? BLAST_KEEP : 0.0;

        // The dyke bearings: across a known fault's strike on a stratocone (flank fissures open with the greatest
        // horizontal stress, across an arc), along it on a live shield's rift zones; else the volcano's own.
        double aim = Math.atan2(c.strikeZ, c.strikeX);
        double first = c.strikeKnown
                ? (strato ? aim + Math.PI / 2 : aim) + (rand(h0, 1) < 0.5 ? 0.0 : Math.PI) + (rand(h0, 2) - 0.5) * Math.toRadians(40)
                : rand(h0, 3) * Math.PI * 2;
        double second = c.strikeKnown && !strato ? first + Math.PI + (rand(h0, 4) - 0.5) * Math.toRadians(80)
                : first + Math.toRadians(70) + rand(h0, 4) * Math.toRadians(220);

        Cone[] out = new Cone[wanted];
        int n = 0;
        for (int i = 0; i < wanted; i++) {
            long hi = SeedHash.mix(h0 + (i + 1) * 0x9E3779B97F4A7C15L);
            double h = (hr[0] + rand(hi, 10) * (hr[1] - hr[0])) * s;
            Cone got = null;
            for (int t = 0; t < TRIES && got == null; t++) {
                long ht = SeedHash.mix(hi + t * 0x632BE59BD9B4E019L);
                // Which line and how far down it: on a stratocone the first cone high on the first dyke, later ones
                // further down it in a chain (as Etna's 2001 cones) or on a second; on a live shield along its two
                // rift zones; on a sleeping or dead one anywhere on the upper flank.
                double theta, from, to;
                if (strato) {
                    boolean same = i == 0 || rand(ht, 11) < 0.6;
                    theta = (same ? first : second) + (rand(ht, 12) - 0.5) * Math.toRadians(i == 0 ? 12 : 30);
                    from = i == 0 ? 0.0 : 0.35;
                    to = i == 0 ? 0.5 : 1.0;
                } else if ((c.activity == VolcanoActivity.ACTIVE || c.rift) && c.size == VolcanoSize.LARGE) {
                    theta = (rand(ht, 11) < 0.5 ? first : second) + (rand(ht, 12) - 0.5) * Math.toRadians(16);
                    from = 0.0;
                    to = 1.0;
                } else {
                    theta = rand(ht, 11) * Math.PI * 2;
                    from = 0.0;
                    to = c.size == VolcanoSize.MEDIUM ? 1.0 : 0.6;
                }
                double hh = h * (i == 0 ? 1.0 : 0.85) * (t < 4 ? 1.0 : 0.8);
                double r = RADIUS_PER_HEIGHT * hh;
                if (r > RADIUS_CAP * c.coneBaseR) {
                    r = RADIUS_CAP * c.coneBaseR;
                    hh = r / RADIUS_PER_HEIGHT;
                }
                hh = Math.min(hh, 0.12 * c.coneHeight + 4 * s);
                double rc = CRATER_SHARE * r, dep = Math.max(DEPTH_LEAST, DEPTH_SHARE * hh) * (i == 0 ? 1.0 : 0.7);
                if (extinct) {
                    hh *= 0.70;
                    r *= 1.15;
                    rc *= 0.85;
                    dep = Math.max(1.0, dep * 0.35);
                }
                double lo = Math.max(summitKeep, blastKeep) + r;
                double a = r / Math.max(1.0, lo);
                double foot = Math.min(VolcanoEdifice.coneRadius(c, theta),
                        Math.min(VolcanoEdifice.coneRadius(c, theta - a), VolcanoEdifice.coneRadius(c, theta + a)));
                double hiD = FOOT_KEEP * foot - 4 - ELONG * r;
                if (hiD < lo) continue;
                double d = lo + (from + rand(ht, 13) * (to - from)) * (hiD - lo);
                double cx = c.x + Math.cos(theta) * d, cz = c.z + Math.sin(theta) * d;
                boolean clear = true;
                for (int j = 0; j < n && clear; j++) {
                    clear = Math.hypot(cx - out[j].x, cz - out[j].z) >= ELONG * (r + out[j].r) + SPACING;
                }
                if (!clear) continue;
                double host = VolcanoEdifice.coneSmoothY(c, d, theta, c.baseY);
                if (Double.isNaN(host)) continue;
                boolean young = n == 0;
                // The youngest is breached where its lava left; the others half the time; a dead volcano's worn in.
                boolean breached = !extinct && (young || rand(ht, 14) < 0.5);
                double tongue = 0.0;
                if (young && breached) {
                    double len = r * (2.5 + 2.0 * rand(ht, 15));
                    len = Math.min(len, 0.95 * VolcanoEdifice.coneRadius(c, theta) - d - rc - 2);
                    if (len >= r) tongue = len;
                }
                got = new Cone(cx, cz, Math.cos(theta), Math.sin(theta), hh, r, rc, dep, host + hh - dep,
                        breached, young, tongue, rand(ht, 16) * Math.PI * 2, (int) (rand(ht, 17) * 8192));
            }
            if (got != null) out[n++] = got;
        }
        return n == out.length ? out : java.util.Arrays.copyOf(out, n);
    }

    private static double rand(long h, int slot) {
        return SeedHash.rand01(SeedHash.mix(h ^ (slot * 0x9E3779B97F4A7C15L)));
    }

    /**
     * The top of a column with the cones on it, given the flank's own top {@code host} (blocks, before rounding): the
     * host itself off every cone, and exactly it, so a mountain without cones is built to the block as before.
     */
    static double top(Ctx c, int gx, int gz, double host) {
        Cone[] k = of(c);
        if (k.length == 0) return host;
        double best = host;
        for (Cone n : k) {
            double v = coneTop(n, gx, gz, host);
            if (v > best) best = v;
        }
        // A fresh a'a tongue stands a block over the flank it ran down.
        if (best == host && tongue(c, gx, gz)) best = host + 1;
        return best;
    }

    /** One cone's top over a column whose flank stands at {@code host}; at most {@code host} off it. */
    static double coneTop(Cone n, int gx, int gz, double host) {
        double qx = gx - n.x, qz = gz - n.z;
        double lim = ELONG * n.r + 1;
        if (qx * qx + qz * qz > lim * lim) return host;
        double along = qx * n.outX + qz * n.outZ, across = -qx * n.outZ + qz * n.outX;
        double a = along > 0 ? along / ELONG : along;
        double s = Math.hypot(a, across);
        if (s >= n.r) return host;
        double v;
        if (s > n.rc) {
            double t = (s - n.rc) / (n.r - n.rc);
            double rough = 0.8 * ValueNoise.noise(gx + n.noise, gz - n.noise, 4.0) * Math.min(1.0, (1.0 - t) * 3.0);
            v = host + n.h * Math.pow(1.0 - t, FLANK_POWER) + rough;
        } else {
            // The crater's floor is level, set from the flank at the cone's centre; it rises to the rim.
            double q = s / n.rc;
            q *= q;
            double rim = host + n.h;
            // The floor as planned, but never over the rim this column's own flank gives it: the ridges and the ground
            // under the cone put the real flank blocks off the smooth one the floor was set from.
            double floor = Math.min(n.floor, rim - n.dep);
            v = Math.min(rim, floor + (rim - floor) * q);
        }
        if (n.breached) {
            double phi = Math.atan2(across, along);
            if (Math.abs(phi) < BREACH_HALF && s <= n.rc + 0.6 * (n.r - n.rc)) {
                double level = Math.max(host, Math.min(n.floor, host + n.h - n.dep) - 1);
                double w = phi / BREACH_HALF;
                v = Math.min(v, level + w * w * (v - level));
            }
        }
        return Math.max(v, host);
    }

    /** Which cone stands over a column (its index), or -1. */
    static int at(Ctx c, int gx, int gz) {
        Cone[] k = of(c);
        for (int i = 0; i < k.length; i++) {
            Cone n = k[i];
            double qx = gx - n.x, qz = gz - n.z;
            double along = qx * n.outX + qz * n.outZ, across = -qx * n.outZ + qz * n.outX;
            double a = along > 0 ? along / ELONG : along;
            if (a * a + across * across < n.r * n.r) return i;
        }
        return -1;
    }

    /** Whether a column lies in a cone's crater or on its rim, or in its breach. */
    static boolean inCrater(Ctx c, int gx, int gz) {
        for (Cone n : of(c)) {
            double r = n.rc + 0.4 * (n.r - n.rc);
            if (Math.hypot(gx - n.x, gz - n.z) <= r) return true;
        }
        return false;
    }

    /** Whether a column lies on the youngest cone's lava tongue, down the flank from its breach. */
    static boolean tongue(Ctx c, int gx, int gz) {
        Cone[] k = of(c);
        if (k.length == 0 || k[0].tongueLen <= 0 || c.activity == VolcanoActivity.EXTINCT) return false;
        // Since OWNER_420 it is one of the volcano's old flows, narrow and cold.
        if (OldFlows.on(c)) return false;
        // Nothing of it where a lost flank's amphitheatre and avalanche cut it away (SECTOR_COLLAPSE).
        if (c.breach != null && (SectorCollapse.inBand(c, gx, gz) || SectorCollapse.lobe(c, gx, gz) != null)) return false;
        Cone n = k[0];
        double qx = gx - n.x, qz = gz - n.z;
        double along = qx * n.outX + qz * n.outZ, across = -qx * n.outZ + qz * n.outX;
        if (along < n.rc || along > n.rc + n.tongueLen) return false;
        double run = along - n.rc;
        double amp = 1.5 + Math.min(6.0, 0.06 * run);
        double wave = 40.0 + 20.0 * (n.tonguePhase / (Math.PI * 2));
        double wander = amp * Math.sin(run * Math.PI * 2 / wave + n.tonguePhase);
        double share = run / n.tongueLen;
        double half = Math.max(1.5, 0.12 * n.r) * (0.8 + 1.4 * share * share);
        return Math.abs(across - wander) <= half;
    }

    /** {@link #tongue} by bearing and distance from the summit, as {@link VolcanoEdifice#flowAt} is asked. */
    static boolean tongue(Ctx c, double ang, double dist) {
        if (of(c).length == 0) return false;
        return tongue(c, (int) Math.floor(c.x + Math.cos(ang) * dist + 0.5), (int) Math.floor(c.z + Math.sin(ang) * dist + 0.5));
    }

    /** Whether a column is bare scoria or fresh lava: the youngest cone of a live volcano, a sleeping one's upper part, the tongue. */
    static boolean bare(Ctx c, int gx, int gz) {
        Cone[] k = of(c);
        if (k.length == 0 || c.activity == VolcanoActivity.EXTINCT) return false;
        if (c.breach != null && SectorCollapse.inBand(c, gx, gz)) return false;
        if (tongue(c, gx, gz)) return true;
        Cone n = k[0];
        double lift = coneTop(n, gx, gz, 0.0);
        if (lift <= 0.0) return false;
        return c.activity == VolcanoActivity.ACTIVE || lift > 0.4 * n.h;
    }

    /** The rock a cone is built of: scoria, of blackstone, basalt and tuff in patches. */
    static BlockState body(Cone n, int gx, int y, int gz) {
        double v = ValueNoise.noise(gx + n.noise + y * 7, gz - n.noise, 3.0);
        return (v > 0.15 ? Blocks.BLACKSTONE : v > -0.30 ? Blocks.BASALT : Blocks.TUFF).defaultBlockState();
    }

    /** A cone's skin: scoria patches, ash in its crater. */
    static BlockState scoria(Cone n, int gx, int gz) {
        double v = ValueNoise.noise(gx + n.noise, gz - n.noise, 3.0);
        return (v > 0.25 ? Blocks.BLACKSTONE : v > -0.30 ? Blocks.BASALT : v > -0.60 ? Blocks.TUFF
                : com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_BLACK_SAND.get()).defaultBlockState();
    }

    /**
     * The top block of a column a cone stands over, {@code lift} blocks over the flank, given the flank's own skin at
     * the flank's height: bare scoria above the tree line or on the youngest cone of a live volcano, the flank's soil and
     * forest on an old cone lower down with scoria showing through in patches, ash and gravel in a fresh crater.
     */
    static BlockState skin(Ctx c, int index, int gx, int gz, int lift, BlockState host) {
        Cone n = of(c)[index];
        boolean extinct = c.activity == VolcanoActivity.EXTINCT;
        double qx = gx - n.x, qz = gz - n.z;
        double crater = Math.hypot(qx, qz);
        if (!extinct && crater < 0.8 * n.rc) {
            double v = ValueNoise.noise(gx - n.noise, gz + n.noise, 2.0);
            return (v > 0.0 ? com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_BLACK_SAND.get()
                    : v > -0.6 ? Blocks.GRAVEL : Blocks.BLACKSTONE).defaultBlockState();
        }
        boolean soil = host.is(BlockTags.DIRT);
        if (!soil) return extinct ? host : scoria(n, gx, gz);
        if (!extinct && n.young && (c.activity == VolcanoActivity.ACTIVE || lift > 0.4 * n.h)) return scoria(n, gx, gz);
        double v = ValueNoise.noise(gx + 3 * n.noise, gz + n.noise, 5.0);
        if (!extinct && v > 0.55) return scoria(n, gx, gz);
        if (extinct && lift > 0.8 * n.h && v > 0.7) return (v > 0.85 ? Blocks.TUFF : Blocks.GRAVEL).defaultBlockState();
        return host;
    }
}
