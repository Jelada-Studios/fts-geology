// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A large stratovolcano that has lost a flank (SECTOR_COLLAPSE), as Mount St Helens did in 1980, Bezymianny in 1956 and
 * Shiveluch in 1964: in place of the round summit crater a horseshoe-shaped amphitheatre open down one side, its
 * headwall standing tens of blocks over its floor and its walls falling away down the flank; in it, on a live cone and
 * on most sleeping ones, a young lava dome with the vent in it; and beyond its mouth the deposit of the debris avalanche,
 * a lobe of hummocky ground, the hummocks carried blocks of the old cone lined up along the flow.
 *
 * <p>All of it is worked out from the site's seed and the column alone: no block of a neighbouring chunk is read, every
 * chunk, every thread and the far view agree, and the volcano's footprint is its unbroken one (the avalanche is
 * shortened to end inside the apron's reach, as a real one of its size would run on for kilometres). The breach only
 * ever builds less cone, never digs into the country under it: its floor keeps to the column's own ground and the seam.
 * Proportions after St Helens: the amphitheatre some 0.3 to 0.45 of the cone's radius across, its floor about 0.55 of
 * the cone's height under the old summit, the headwall's crest some 15 to 25 blocks under it.</p>
 *
 * <p>New worlds only: without the revision no plan has a breach and every branch is passed by before any dice fall.</p>
 */
public final class SectorCollapse {

    private SectorCollapse() {}

    /**
     * One breach: its bearing (down the open side) and its cosine and sine, the back wall's radius round the vent, where
     * the opening is measured and its half width there, the foot along its axis, the floor's level at the vent and at
     * the foot, its dome (radius and height, 0 for none), where the deposit begins and ends, a salt for its noise.
     */
    public record Breach(double bearing, double cos, double sin, double headR, double midDist, double midHalf, double footU,
                  double floorY0, double floorYf, double domeR, double domeH, double lobeStartU, double lobeEndR,
                  int salt) {}

    /** The share of live and of sleeping large stratovolcanoes on land that have lost a flank; a dead one never. */
    static final double BREACH_ACTIVE = 0.20, BREACH_DORMANT = 0.25;
    /** How many sleeping breached cones have a dome. */
    static final double DOME_DORMANT = 0.6;
    /** The opening, full angle seen from the summit at {@link #MID} of the base radius, degrees. */
    static final double OPEN_MIN = 30, OPEN_MAX = 45;
    /** Where the opening is measured, as a share of the base radius; how far the walls flare past it, degrees a side. */
    static final double MID = 0.45, FLARE_PAST = 5;
    /** The back wall's radius round the vent, as a share of the crater's: the whole old crater lies in the breach. */
    static final double HEAD_R = 1.5;
    /** The floor under the old summit at the vent, as a share of the cone's height; its curve down the axis. */
    static final double DEPTH_MIN = 0.50, DEPTH_MAX = 0.62, FLOOR_POWER = 0.7;
    /** Wall: blocks up per block out (about 65 degrees); the talus fan at its foot, high and wide (times the scale). */
    static final double WALL_SLOPE = 1.2, TALUS_H = 5, TALUS_W = 9;
    /** Gullies down the walls: how far their notches cut in, blocks (times the scale), and how far apart they lie. */
    static final double GULLY = 3.5, GULLY_SCALE = 11.0;
    /** How softly the walls meet the flank at their brink, and how much the wall's line wanders, blocks. */
    static final double BRINK = 4.0, WALL_ROUGH = 2.5;
    /**
     * How far the walls' line wanders over tens of blocks (times the scale), with the scale of its bays and spurs, and
     * how much the floor rolls: a cut along a straight line hundreds of blocks long read as built, not fallen.
     */
    static final double WALL_WANDER = 8.0, WANDER_SCALE = 45.0, FLOOR_ROLL = 2.0;
    /** The dome's radius (share of the back wall's) and its height (share of its radius); its talus skirt (share). */
    static final double DOME_R = 0.6, DOME_H = 0.8, DOME_SKIRT = 1.3;
    /** Where the deposit begins (share of the foot along the axis), how far its sides spread past the mouth (degrees). */
    static final double LOBE_START = 0.55, LOBE_SPREAD = 12;
    /** The lobe's lobate toe and sides, and the fade at its edges (times the scale). */
    static final double TOE_WOBBLE = 14, MARGIN_WOBBLE = 10, EDGE_FADE = 8;
    /** The sheet of the deposit, thickest on the axis, and the raised rim inside its toe (times the scale). */
    static final double SHEET = 6, LEVEE = 2, LEVEE_W = 5;
    /** Hummocks: the grid's cell, the share of cells holding one, their heights (times the scale). */
    static final double HUMMOCK_CELL = 20, HUMMOCK_FILL = 0.75, HUMMOCK_MIN = 2, HUMMOCK_MAX = 10;

    /** The breach of a plan's volcano, or null: from the site's seed alone, never from the plan's random source. */
    static Breach plan(Ctx c, long seed) {
        if (!WorldgenRevision.has(WorldgenRevision.SECTOR_COLLAPSE) || c.type != VolcanoType.STRATOVOLCANO
                || c.size != VolcanoSize.LARGE || c.isle != null || c.rift || c.coneHeight <= 0) return null;
        double share = c.activity == VolcanoActivity.ACTIVE ? BREACH_ACTIVE
                : c.activity == VolcanoActivity.DORMANT ? BREACH_DORMANT : 0.0;
        if (share <= 0 || roll(seed, c, 0) >= share) return null;
        double s = c.scale;
        double bearing = roll(seed, c, 1) * Math.PI * 2;
        double open = Math.toRadians(OPEN_MIN + (OPEN_MAX - OPEN_MIN) * Math.pow(roll(seed, c, 2), 1.3));
        double headR = HEAD_R * c.craterR;
        double midDist = MID * c.coneBaseR;
        double midHalf = Math.max(headR, midDist * Math.tan(open / 2));
        double footU = VolcanoEdifice.coneRadius(c, bearing);
        double depth = (DEPTH_MIN + (DEPTH_MAX - DEPTH_MIN) * roll(seed, c, 3)) * c.coneHeight;
        double floorY0 = c.summitY - depth;
        double floorYf = c.baseY + VolcanoEdifice.seamHeight(c);
        boolean dome = c.activity == VolcanoActivity.ACTIVE || roll(seed, c, 4) < DOME_DORMANT;
        double domeR = dome ? DOME_R * headR : 0.0;
        double domeH = dome ? Mth.clamp(DOME_H * domeR, 8.0 * s, 0.45 * depth) : 0.0;
        double lobeEndR = c.apronReach - 3 - TOE_WOBBLE * s;
        return new Breach(bearing, Math.cos(bearing), Math.sin(bearing), headR, midDist, midHalf, footU, floorY0,
                floorYf, domeR, domeH, LOBE_START * footU, lobeEndR, (int) (roll(seed, c, 5) * 8192));
    }

    private static double roll(long seed, Ctx c, int slot) {
        return SeedHash.rand01(SeedHash.hash(seed, c.x + slot * 7919, c.z - slot * 104729, 0x5EC7C011L));
    }

    /** The amphitheatre's half width at a distance {@code u} down its axis (the back is a half circle round the vent). */
    static double half(Breach b, double u) {
        if (u <= b.midDist) return b.headR + (b.midHalf - b.headR) * Math.max(0.0, u) / b.midDist;
        return b.midHalf + (u - b.midDist) * Math.tan(Math.toRadians(FLARE_PAST));
    }

    /** The amphitheatre's floor at a distance {@code u} down its axis: level at the back, falling to the seam at the foot. */
    static double floor(Breach b, double u) {
        double s = Mth.clamp(u / b.footU, 0.0, 1.0);
        return b.floorY0 - (b.floorY0 - b.floorYf) * Math.pow(s, FLOOR_POWER);
    }

    /** How far inside the amphitheatre's edge a point lies, blocks: positive inside, negative outside. */
    static double inside(Breach b, double u, double v) {
        if (u < 0) return b.headR - Math.hypot(u, v);
        return half(b, u) - Math.abs(v);
    }

    /** {@link #inside}, with the walls' line wandering in bays and spurs: what the skin and the gorge go by too. */
    static double edge(Ctx c, Breach b, double gx, double gz, double u, double v) {
        int x = (int) Math.floor(gx), z = (int) Math.floor(gz);
        // Bays and spurs over tens of blocks, and gullies cut down the face a dozen blocks apart.
        return inside(b, u, v) + WALL_WANDER * c.scale * ValueNoise.noise(x + b.salt * 5, z - b.salt * 5, WANDER_SCALE * c.scale)
                + GULLY * c.scale * Math.abs(ValueNoise.noise(x - b.salt * 7, z + b.salt * 3, GULLY_SCALE * c.scale));
    }

    /**
     * The dome's height over the floor at a point, 0 off it: a steep-sided, flat-topped lobe of stiff lava, its outline
     * lobed, a few spines standing out of its top and a shallow pit in its middle where the vent is, and round it the
     * talus it sheds at the angle of repose (about 35 degrees). Not a smooth cylinder: St Helens' dome was a heap of
     * lobes and blocks.
     */
    static double dome(Breach b, double u, double v) {
        if (b.domeR <= 0) return 0.0;
        double r = Math.hypot(u, v), a = Math.atan2(v, u);
        double lobe = 1.0 + 0.22 * Math.sin(3 * a + b.salt) + 0.12 * Math.sin(5 * a + b.salt * 0.7);
        double ra = b.domeR * lobe;
        double talus = DOME_TALUS_H * b.domeH - DOME_REPOSE * (r - DOME_TALUS_AT * ra);
        double h = Math.max(0.0, Math.min(DOME_TALUS_H * b.domeH, talus));
        double q = r / ra;
        if (q < 1.0) h = Math.max(h, b.domeH * Math.sqrt(1.0 - q * q * q));
        if (h <= 0) return 0.0;
        // The pit the vent sits in.
        double pit = DOME_PIT * ra;
        if (r < pit) {
            double t = r / pit;
            h -= DOME_PIT_DEPTH * b.domeH * (1.0 - t * t);
        }
        // Spines of solid lava pushed up through its top.
        for (int k = 0; k < 3; k++) {
            double sa = b.salt * 0.37 + k * 2.1, sr = (0.35 + 0.15 * k) * ra;
            double d = Math.hypot(u - Math.cos(sa) * sr, v - Math.sin(sa) * sr);
            if (d < DOME_SPINE_R) h = Math.max(h, b.domeH + DOME_SPINE_H * (1.0 - d / DOME_SPINE_R) * (1.0 - 0.3 * k));
        }
        return h;
    }

    /** The dome's talus: how high on it (share of its height), from how far in (share of its radius), at what rise. */
    static final double DOME_TALUS_H = 0.45, DOME_TALUS_AT = 0.85, DOME_REPOSE = 0.7;
    /** The vent's pit: its radius (share of the dome's) and depth (share of its height); the spines' radius and height. */
    static final double DOME_PIT = 0.28, DOME_PIT_DEPTH = 0.3, DOME_SPINE_R = 3.0, DOME_SPINE_H = 6.0;

    /**
     * The top of a cone column with the breach cut into it and the avalanche's deposit laid on its lower floor, given
     * the unbroken mountain's top {@code profile} and the column's ground: never over the profile outside the deposit,
     * never under the column's ground and the seam.
     */
    static int top(Ctx c, int gx, int gz, double localGround, int profile) {
        Breach b = c.breach;
        double dx = gx - c.x, dz = gz - c.z;
        double u = dx * b.cos + dz * b.sin, v = -dx * b.sin + dz * b.cos;
        // Cheap reject: behind the back wall and far to the side the profile stands. As far out as the highest wall can
        // reach before it meets the flank, scaled with the mountain: a fixed margin left a cliff behind the headwall of a
        // scaled cone.
        double s = c.scale;
        double out = (DEPTH_MAX * c.coneHeight + TALUS_H * s) / WALL_SLOPE + (WALL_WANDER + WALL_ROUGH + TALUS_W + GULLY) * s + BRINK + 2;
        if (u < -(b.headR + out) || Math.abs(v) > half(b, Math.max(u, 0)) + out + MARGIN_WOBBLE * s) return profile;
        double e = edge(c, b, gx, gz, u, v) + WALL_ROUGH * VolcanoEdifice.surfaceNoise(c, gx + 733, gz - 733);
        double f = floor(b, u) + FLOOR_ROLL * s * ValueNoise.noise(gx - b.salt, gz + b.salt * 3, 23.0 * s);
        double wall = e > 0 ? f + TALUS_H * s * Math.max(0.0, 1.0 - e / (TALUS_W * s))
                : f + TALUS_H * s + WALL_SLOPE * (-e);
        double domeV = dome(b, u, v);
        if (domeV > 0) domeV += 2.0 * ValueNoise.noise(gx + 71 + b.salt, gz - 71, 4.0);
        double cut = smoothMin(profile, wall + domeV, BRINK);
        cut = Math.max(cut, localGround + VolcanoEdifice.seamHeight(c));
        // The deposit on the amphitheatre's lower floor, inside its walls only (none on their faces): lobe() fades it at
        // the walls' line the same way for the cone and the apron beyond its foot.
        if (u >= b.lobeStartU) {
            double[] lobe = lobe(c, gx, gz);
            if (lobe != null) cut += lobe[1];
        }
        return (int) Math.round(cut);
    }

    /** The breach as {@link VolcanoEdifice#coneSmoothY} sees it: walls and floor without their roughness, dome or deposit. */
    static double smoothTop(Ctx c, double px, double pz, double profile, double localGround) {
        Breach b = c.breach;
        double dx = px - c.x, dz = pz - c.z;
        double u = dx * b.cos + dz * b.sin, v = -dx * b.sin + dz * b.cos;
        double e = edge(c, b, px, pz, u, v), f = floor(b, u);
        double wall = e > 0 ? f + TALUS_H * c.scale * Math.max(0.0, 1.0 - e / (TALUS_W * c.scale))
                : f + TALUS_H * c.scale + WALL_SLOPE * (-e);
        return Math.max(smoothMin(profile, wall, BRINK), localGround + VolcanoEdifice.seamHeight(c));
    }

    /** A rounded minimum: the walls' brink meets the flank in a curve, not an edge (as VolcanoGorge's). */
    static double smoothMin(double a, double b, double k) {
        double h = Mth.clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
        return Mth.lerp(h, b, a) - k * h * (1.0 - h);
    }

    /** Whether a column lies in the amphitheatre (its floor, its walls' foot or its dome). */
    static boolean inBand(Ctx c, int gx, int gz) {
        Breach b = c.breach;
        if (b == null) return false;
        double dx = gx - c.x, dz = gz - c.z;
        double u = dx * b.cos + dz * b.sin, v = -dx * b.sin + dz * b.cos;
        return u <= b.footU && edge(c, b, gx, gz, u, v) > -2;
    }

    /**
     * The avalanche's deposit over a column: {@code {weight, blocks}}, the weight 0..1 fading at the lobe's edges and the
     * blocks of sheet and hummock laid there; null off the lobe.
     */
    static double[] lobe(Ctx c, int gx, int gz) {
        double[] l = lobeLevel(c, gx, gz);
        if (l != null) l[1] = Math.round(l[1]);
        return l;
    }

    /** {@link #lobe} with the deposit's height to a fraction of a block. */
    static double[] lobeLevel(Ctx c, int gx, int gz) {
        Breach b = c.breach;
        if (b == null) return null;
        double s = c.scale;
        double dx = gx - c.x, dz = gz - c.z;
        double u = dx * b.cos + dz * b.sin, v = -dx * b.sin + dz * b.cos;
        if (u < b.lobeStartU) return null;
        double r = Math.hypot(dx, dz);
        // By the bearing from the lobe's own axis, which never wraps (the lobe lies ahead of the vent).
        double rel = Math.atan2(v, u);
        double toe = b.lobeEndR + TOE_WOBBLE * s * ValueNoise.noise((int) Math.round(rel * 160) + b.salt, 0, 9.0);
        if (r > toe) return null;
        double width = (u < b.footU ? half(b, u) : half(b, b.footU) + (u - b.footU) * Math.tan(Math.toRadians(LOBE_SPREAD)))
                + MARGIN_WOBBLE * s * ValueNoise.noise((int) Math.round(u) + b.salt * 3, 17, 11.0);
        double side = width - Math.abs(v);
        if (side <= 0) return null;
        double fade = EDGE_FADE * s;
        double w = smooth(side / fade) * smooth((toe - r) / fade) * smooth((u - b.lobeStartU) / (20.0 * s));
        if (w <= 0) return null;
        double sheet = SHEET * s * w * (0.6 + 0.4 * (1.0 - Math.abs(v) / width));
        double rim = toe - r;
        if (rim < LEVEE_W * s) sheet += LEVEE * w * Math.sin(Math.PI * rim / (LEVEE_W * s));
        double down = Mth.clamp((u - b.lobeStartU) / Math.max(1.0, b.lobeEndR - b.lobeStartU), 0.0, 1.0);
        double hum = hummock(c, b, gx, gz, down);
        // On the cone and just past its foot, held inside the amphitheatre's walls (none on their faces), easing out to
        // the lobe's own width past the foot: the cone's and the apron's columns lay it by the same edge.
        double hold = smooth((u - b.footU) / (20.0 * s));
        double inWalls = Mth.clamp(edge(c, b, gx, gz, u, v) / (TALUS_W * s), 0.0, 1.0);
        double lateral = Mth.lerp(hold, inWalls, 1.0);
        if (lateral <= 0) return null;
        return new double[]{w * lateral, (sheet + w * hum) * lateral};
    }

    private static double smooth(double t) {
        t = Mth.clamp(t, 0.0, 1.0);
        return t * t * (3 - 2 * t);
    }

    /**
     * The highest hummock over a column, blocks: a jittered grid of carried blocks of the old cone, each a long mound
     * lined up with the flow out from the summit, bigger near the source and many of them small. The highest over the
     * nine cells round the column, not their sum, so low ground stays between them.
     */
    static double hummock(Ctx c, Breach b, int gx, int gz, double down) {
        double cell = HUMMOCK_CELL * c.scale;
        int cx = (int) Math.floor(gx / cell), cz = (int) Math.floor(gz / cell);
        double best = 0.0;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                long h = SeedHash.hash(b.salt, cx + i, cz + j, 0x40CCL);
                if (SeedHash.rand01(h) >= HUMMOCK_FILL) continue;
                double hx = (cx + i + 0.5 + (SeedHash.rand01(SeedHash.mix(h + 1)) - 0.5) * 0.6) * cell;
                double hz = (cz + j + 0.5 + (SeedHash.rand01(SeedHash.mix(h + 2)) - 0.5) * 0.6) * cell;
                double size = Math.pow(SeedHash.rand01(SeedHash.mix(h + 3)), 1.8);
                double height = (HUMMOCK_MIN + (HUMMOCK_MAX * c.scale - HUMMOCK_MIN) * size) * (1.0 - 0.6 * down);
                double aspect = 1.2 + 0.6 * SeedHash.rand01(SeedHash.mix(h + 4));
                double len = Math.min(1.8 * height + 2, 0.9 * cell), wid = len / aspect;
                double ax = hx - c.x, az = hz - c.z, al = Math.max(1e-6, Math.hypot(ax, az));
                double ox = ax / al, oz = az / al;
                double px = gx - hx, pz = gz - hz;
                double along = (px * ox + pz * oz) / len, across = (-px * oz + pz * ox) / wid;
                double q = along * along + across * across;
                if (q >= 1.0) continue;
                double v = height * (1.0 - q) * (1.0 - q);
                if (v > best) best = v;
            }
        }
        return best;
    }

    /** Whether the breach or a live cone's fresh deposit is bare ground. */
    static boolean bare(Ctx c, int gx, int gz) {
        if (c.breach == null) return false;
        if (inBand(c, gx, gz)) return true;
        return c.activity == VolcanoActivity.ACTIVE && lobe(c, gx, gz) != null;
    }

    /**
     * The top block of a column of the breach: bare rock showing the cone's beds on its walls, talus at their foot, a
     * pumice plain on its floor (grassing over in patches on a sleeping cone), blackstone and basalt on the dome; null
     * where the column is not in it.
     */
    static BlockState skin(Ctx c, int gx, int gz, int y, int profile) {
        Breach b = c.breach;
        if (b == null) return null;
        double dx = gx - c.x, dz = gz - c.z;
        double u = dx * b.cos + dz * b.sin, v = -dx * b.sin + dz * b.cos;
        if (u > b.footU) return null;
        double e = edge(c, b, gx, gz, u, v);
        if (e < -2 && y >= profile - 2) return null;
        double n = ValueNoise.noise(gx + b.salt, gz - b.salt, 4.0);
        double domeV = dome(b, u, v);
        if (domeV > 1) {
            if (c.activity == VolcanoActivity.ACTIVE && n > 0.75) return Blocks.MAGMA_BLOCK.defaultBlockState();
            return (n > 0.1 ? Blocks.BLACKSTONE : n > -0.35 ? Blocks.BASALT : n > -0.6 ? Blocks.SMOOTH_BASALT : Blocks.TUFF)
                    .defaultBlockState();
        }
        if (e < 0) return wallRock(gx, y, gz);
        if (e < TALUS_W * c.scale) {
            return (n > 0.2 ? Blocks.GRAVEL : n > -0.2 ? Blocks.ANDESITE : n > -0.6 ? Blocks.TUFF : Blocks.COARSE_DIRT)
                    .defaultBlockState();
        }
        if (c.activity == VolcanoActivity.DORMANT && n < -0.45) return Blocks.GRASS_BLOCK.defaultBlockState();
        if (c.activity == VolcanoActivity.DORMANT && n < -0.2) return Blocks.COARSE_DIRT.defaultBlockState();
        return (n > 0.3 ? Blocks.TUFF : n > -0.1 ? Blocks.GRAVEL : Blocks.BLACKSTONE).defaultBlockState();
    }

    /** The cone's beds in a wall: andesite, tuff and basalt in courses, as a gorge's walls show them. */
    static BlockState wallRock(int gx, int y, int gz) {
        double n = ValueNoise.noise3D(gx, y, gz, 30.0, 3.0);
        return (n > 0.35 ? Blocks.TUFF : n > -0.15 ? Blocks.ANDESITE : n > -0.5 ? Blocks.BASALT : Blocks.STONE)
                .defaultBlockState();
    }

    /** The rock of the deposit at a column and height: each hummock mostly one carried rock of the old cone. */
    static BlockState depositRock(Ctx c, int gx, int y, int gz) {
        double cell = HUMMOCK_CELL * c.scale;
        long h = SeedHash.hash(c.breach.salt, (int) Math.floor(gx / cell), (int) Math.floor(gz / cell), 0x70EEL);
        double r = SeedHash.rand01(h);
        double n = ValueNoise.noise3D(gx, y, gz, 6.0, 4.0);
        if (n > 0.6) return Blocks.GRAVEL.defaultBlockState();
        return (r < 0.35 ? Blocks.ANDESITE : r < 0.60 ? Blocks.TUFF : r < 0.75 ? Blocks.BASALT : r < 0.85 ? Blocks.STONE
                : n > 0.0 ? Blocks.TUFF : Blocks.ANDESITE).defaultBlockState();
    }

    /** The deposit's top: gravel, coarse dirt and tuff on a live cone's; on a sleeping one about half grassed over. */
    static BlockState depositSkin(Ctx c, int gx, int gz) {
        double n = ValueNoise.noise(gx - c.breach.salt, gz + c.breach.salt, 5.0);
        if (c.activity == VolcanoActivity.DORMANT && n < 0.0) {
            return (n < -0.6 ? Blocks.PODZOL : Blocks.GRASS_BLOCK).defaultBlockState();
        }
        return (n > 0.45 ? Blocks.TUFF : n > 0.0 ? Blocks.GRAVEL : Blocks.COARSE_DIRT).defaultBlockState();
    }

    /**
     * Seats a breached cone's vent (the summit job): a small lava pool one block into its dome's top, or on the floor of
     * an amphitheatre with no dome, in a ring of blackstone two courses high, filled down to the ground so its lava
     * cannot run out down the dome; natural blocks over it cleared. Its crater for the core is the pool.
     */
    static void seatVent(net.minecraft.server.level.ServerLevel level, Ctx c) {
        // The pool lies in the dome's pit (or on the amphitheatre's floor): at the lowest ground of its own cells, its
        // outline wandering, the ground round it only built up where it stands lower than the pool, never raised over it.
        int r0 = 4;
        int[][] ground = new int[2 * r0 + 1][2 * r0 + 1];
        int level0 = Integer.MAX_VALUE;
        for (int dx = -r0; dx <= r0; dx++) {
            for (int dz = -r0; dz <= r0; dz++) {
                int g = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, c.x + dx, c.z + dz);
                ground[dx + r0][dz + r0] = g;
                if (g != Integer.MIN_VALUE && poolAt(c, dx, dz)) level0 = Math.min(level0, g);
            }
        }
        if (level0 == Integer.MAX_VALUE) level0 = (int) Math.round(c.breach.floorY0());
        int L = level0;
        for (int dx = -r0; dx <= r0; dx++) {
            for (int dz = -r0; dz <= r0; dz++) {
                int x = c.x + dx, z = c.z + dz;
                int g = ground[dx + r0][dz + r0];
                if (g == Integer.MIN_VALUE) g = L - 1;
                boolean pool = poolAt(c, dx, dz);
                boolean rim = !pool && (poolAt(c, dx + 1, dz) || poolAt(c, dx - 1, dz) || poolAt(c, dx, dz + 1) || poolAt(c, dx, dz - 1));
                if (!pool && !rim) continue;
                // Solid under the pool and its rim down to the ground, so no lava runs out under them.
                for (int y = Math.max(g - 2, L - 6); y < L; y++) {
                    net.minecraft.core.BlockPos q = new net.minecraft.core.BlockPos(x, y, z);
                    if (!level.getBlockState(q).isSolid()) VolcanoSummit.setRock(level, q, Blocks.BASALT.defaultBlockState());
                }
                net.minecraft.core.BlockPos p = new net.minecraft.core.BlockPos(x, L, z);
                if (pool) {
                    VolcanoSummit.setRock(level, p.below(), Blocks.BASALT.defaultBlockState());
                    VolcanoSummit.setRock(level, p, Blocks.LAVA.defaultBlockState());
                    c.molten.add(p);
                    for (int y = L + 1; y <= Math.max(L + 3, g); y++) VolcanoSummit.clearNatural(level, new net.minecraft.core.BlockPos(x, y, z));
                } else if (g < L) {
                    // A rim cell lower than the pool: built up to the pool's level and no higher.
                    for (int y = g + 1; y <= L; y++) VolcanoSummit.setRock(level, new net.minecraft.core.BlockPos(x, y, z), Blocks.BLACKSTONE.defaultBlockState());
                }
            }
        }
        // The ground round a pool of lava is too warm to keep snow: bare rock a few blocks out.
        for (int dx = -WARM_R; dx <= WARM_R; dx++) {
            for (int dz = -WARM_R; dz <= WARM_R; dz++) {
                if (dx * dx + dz * dz > WARM_R * WARM_R || poolAt(c, dx, dz)) continue;
                int g = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, c.x + dx, c.z + dz);
                if (g == Integer.MIN_VALUE) continue;
                for (int y = g; y <= g + 2; y++) {
                    net.minecraft.core.BlockPos q = new net.minecraft.core.BlockPos(c.x + dx, y, c.z + dz);
                    net.minecraft.world.level.block.state.BlockState s = level.getBlockState(q);
                    if (s.is(Blocks.SNOW)) level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
                    else if (s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW)) VolcanoSummit.setRock(level, q, Blocks.BLACKSTONE.defaultBlockState());
                }
            }
        }
        c.vent = new net.minecraft.core.BlockPos(c.x, L, c.z);
        c.coreCraterR = 2;
    }

    /** How far round the vent the ground is too warm for snow, blocks. */
    static final int WARM_R = 7;

    /** Whether a cell round the vent is the pool's: an outline wandering between one and three blocks out. */
    static boolean poolAt(Ctx c, int dx, int dz) {
        double r = Math.hypot(dx, dz), a = Math.atan2(dz, dx);
        double edge = 2.2 + 0.7 * Math.sin(2 * a + c.breach.salt()) + 0.4 * Math.sin(3 * a - c.breach.salt() * 0.3);
        return r <= edge;
    }

    /** For the cone survey and the core: the breach's bearing in degrees east of north-ish (atan2 of z, x), or NaN. */
    static float bearingDegrees(Ctx c) {
        return c.breach == null ? Float.NaN : (float) Math.toDegrees(c.breach.bearing());
    }
}
