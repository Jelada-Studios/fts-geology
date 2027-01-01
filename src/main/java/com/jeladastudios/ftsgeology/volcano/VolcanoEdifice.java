// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import static com.jeladastudios.ftsgeology.volcano.CalderaEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.ApronEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoPlan.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoSummit.*;

/** Raises a volcano's body column by column: cone, caldera, apron, flows and fissure ramparts. */
public final class VolcanoEdifice {

    private VolcanoEdifice() {}

    // === The edifice ========================================================

    /** Thickness where the apron meets the cone's foot: the cone bottoms out at it and the apron starts from it. */
    static double seamHeight(Ctx c) {
        return 1.0 + c.magnitude / 8.0;
    }

    /**
     * Height the finished mountain reaches at this column, or {@link Integer#MIN_VALUE} outside it.
     * Measured from the column's own ground, so the cone adds a decreasing amount of rock, and the flank
     * falls to {@link #seamHeight} at the foot rather than to zero, so it meets the apron without a gap.
     */
    /**
     * The cone's flank over a column without its roughness and ridges, for ground {@code localGround}: a smooth height
     * a river's gorge or tunnel is chosen by (VolcanoGorge), the same on both banks; NaN inside the crater or past the foot.
     */
    static double coneSmoothY(Ctx c, double dist, double ang, double localGround) {
        if (c.coneHeight <= 0) return Double.NaN;
        double baseR = coneRadius(c, ang), innerR = craterEdge(c, ang);
        if (dist >= baseR || dist <= innerR) return Double.NaN;
        double t = (dist - innerR) / Math.max(1.0, baseR - innerR);
        double seam = seamHeight(c);
        double span = Math.max(0.0, c.baseY - localGround + c.coneHeight - seam);
        double smooth = localGround + span * flankShare(c, t, c.x + Math.cos(ang) * dist, c.z + Math.sin(ang) * dist) + seam;
        // The gorge chooses gorge or tunnel against the opened flank (SECTOR_COLLAPSE).
        if (c.breach != null) smooth = SectorCollapse.smoothTop(c, c.x + Math.cos(ang) * dist, c.z + Math.sin(ang) * dist, smooth, localGround);
        return smooth;
    }

    /** A rift stratovolcano's profile: the height its shield-like base carries, where its summit cone's foot lies, its curve. */
    static final double RIFT_BASE_SHARE = 0.40, RIFT_SUMMIT_R = 0.55, RIFT_SUMMIT_POWER = 1.3;

    /**
     * How far up the cone a column of its flank stands, 0 at the foot to 1 at the rim, {@code t} the way from rim to
     * foot: the cone's own curve, or for a rift's stratovolcano (RIFT_STRATO) a broad base carrying a steeper summit
     * cone, as Kibo stands on Kilimanjaro's shield, with its second summit standing where it is higher.
     */
    static double flankShare(Ctx c, double t, double px, double pz) {
        if (!c.rift) return Math.pow(1.0 - t, c.flankExponent);
        double f = riftShare(t);
        if (c.twinShare > 0) {
            double d = Math.hypot(px - c.twinX, pz - c.twinZ);
            if (d < c.twinR) f = Math.max(f, c.twinShare * Math.pow(1.0 - d / c.twinR, RIFT_SUMMIT_POWER));
        }
        return f;
    }

    /** The rift stratovolcano's profile without its second summit: 1 at the rim, 0 at the foot, falling all the way. */
    static double riftShare(double t) {
        double base = RIFT_BASE_SHARE * Math.pow(Math.max(0.0, 1.0 - t), 0.9);
        double summit = (1.0 - RIFT_BASE_SHARE) * Math.pow(Math.max(0.0, 1.0 - t / RIFT_SUMMIT_R), RIFT_SUMMIT_POWER);
        return base + summit;
    }

    static int coneTargetY(Ctx c, int gx, int gz, double localGround, double dist, double ang) {
        return coneTargetY(c, gx, gz, localGround, dist, ang, true);
    }

    /** {@link #coneTargetY} without the cinder cones on the flank (FlankCones): the flank's own top. */
    static int coneHostY(Ctx c, int gx, int gz, double localGround, double dist, double ang) {
        return coneTargetY(c, gx, gz, localGround, dist, ang, false);
    }

    private static int coneTargetY(Ctx c, int gx, int gz, double localGround, double dist, double ang, boolean cones) {
        int profile = coneProfileY(c, gx, gz, localGround, dist, ang, cones);
        // A lost flank (SECTOR_COLLAPSE): the amphitheatre cut into the profile, its deposit laid on its lower floor.
        if (c.breach == null || profile == Integer.MIN_VALUE) return profile;
        return SectorCollapse.top(c, gx, gz, localGround, profile);
    }

    /** {@link #coneTargetY} of the unbroken mountain: what a lost flank's amphitheatre is cut from. */
    static int coneUnbrokenY(Ctx c, int gx, int gz, double localGround, double dist, double ang) {
        return coneProfileY(c, gx, gz, localGround, dist, ang, true);
    }

    /**
     * The ground a flank is laid on, for a column whose ground stands at {@code level}, a fraction of a block and all, its
     * top block the floor of it: the height whose nearest whole number is that block. So a flank laid on ground known only
     * to the block, or in an older world, is the same as ever; since SMOOTH_FLANKS one laid on the terrain's own ground
     * climbs with it steadily, where every block the old ground rose came out on the flank as a whole step.
     */
    static double laidOn(double level) {
        return WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS) ? level - 0.5 : Math.floor(level);
    }

    /**
     * The ground's height at a column whose terrain stands at {@code level}, as {@link #coneColumn} finds it: over a channel
     * the rivers cut in it the ground beside the channel, for a cone is laid over its rivers' beds (CONE_OVER_RIVERS).
     */
    static double overRivers(int gx, int gz, double level) {
        if (!WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS) || !WorldgenRevision.has(WorldgenRevision.CONE_OVER_RIVERS)
                || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return level;
        double whole = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(gx, gz);
        return Math.floor(whole) > Math.floor(level) ? whole : level;
    }

    private static int coneProfileY(Ctx c, int gx, int gz, double localGround, double dist, double ang, boolean cones) {
        if (c.coneHeight <= 0) return Integer.MIN_VALUE;
        double baseR = coneRadius(c, ang);
        double innerR = craterEdge(c, ang);
        if (dist >= baseR) return Integer.MIN_VALUE;
        if (dist <= innerR) {
            // An extinct cone's crater has weathered into a bowl; a live one's is carved when its summit is finished.
            if (c.activity != VolcanoActivity.EXTINCT) {
                if (broadSummit(c)) return (int) Math.floor(c.summitY - crown(c, gx, gz, dist, ang) + 0.5);
                return CraterShape.applies(c) ? c.summitY - (int) Math.round(CraterShape.lowered(c, ang, dist, innerR)) : c.summitY;
            }
            double s = dist / Math.max(1.0, innerR);
            int bowl = c.summitY - (int) Math.round(bowlDown(c, gx, gz, s));
            // Its lake shelves at the shore and stands islets, and one in three or so has a cinder cone (CRATER_LAKES).
            if (!WorldgenRevision.has(WorldgenRevision.CRATER_LAKES)) return bowl;
            return CraterLake.top(lakeOf(c), gx, gz, s, bowl);
        }
        double t = (dist - innerR) / Math.max(1.0, baseR - innerR);
        double frac = flankShare(c, t, gx, gz);
        // Roughness fades out at the rim so the edge still meets the apron cleanly.
        double rough = surfaceNoise(c, gx, gz) * Math.min(3.0, 1.0 + c.coneHeight * 0.02) * (1.0 - t);
        // Ridges and gullies down the flank, gone at the rim and at the foot.
        double ridges = c.ridgeHeight > 0 ? c.ridgeHeight * radialRidges(c, ang, dist) * 4.0 * t * (1.0 - t) : 0.0;
        // From this column's own ground, so a volcano on a hill does not become a plateau.
        double seam = seamHeight(c);
        double span = Math.max(0.0, c.baseY - localGround + c.coneHeight - seam);
        // A live crater's rim is lower on one side, and the flank under it (VOLC_FIELDS).
        if (CraterShape.applies(c)) rough -= CraterShape.lowered(c, ang, dist, innerR);
        if (broadSummit(c)) rough = offSummit(c, gx, gz, dist, ang, baseR - innerR, dist - innerR, rough);
        // The cinder cones on the flank (FLANK_CONES) stand on it; without any the sum is rounded as it always was.
        if (cones && FlankCones.of(c).length > 0) {
            return (int) Math.round(FlankCones.top(c, gx, gz, localGround + span * frac + seam + rough + ridges));
        }
        if (localGround != Math.rint(localGround)) return (int) Math.floor(localGround + span * frac + seam + rough + ridges + 0.5);
        return (int) localGround + (int) Math.round(span * frac + seam + rough + ridges);
    }

    /**
     * A large cone's flank at a column to a fraction of a block, for the half steps on it (OWNER_420, SurfaceSlabs): its
     * top block, as {@link #coneProfileY} rounds it, is the floor of this, so the fraction says how far the ground's own
     * height stands over that block's foot, as it does everywhere else. Positive infinity past the cone's foot. NaN where
     * no half step belongs: in the crater and on the ground round it the summit's own work goes over, in a cinder cone's
     * crater, on an old lava flow, and where a flank was lost.
     */
    static double flankLevel(Ctx c, int gx, int gz, double localGround, double dist, double ang) {
        if (c.coneHeight <= 0) return Double.POSITIVE_INFINITY;
        double baseR = coneRadius(c, ang), innerR = craterEdge(c, ang);
        if (dist >= baseR) return Double.POSITIVE_INFINITY;
        boolean stepped = DormantCrater.stepped(c), dead = c.activity == VolcanoActivity.EXTINCT, pit = CraterShape.applies(c);
        if ((dead || pit) && c.size == VolcanoSize.LARGE && c.breach == null && c.isle == null && WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS)) {
            // Nothing goes over a dead crater after it is built, nor over the ground past the rim of a live
            // stratovolcano's pit: the steps run up to the one's rim and on down the other's bowl to its shore.
            if (dist <= innerR) return dead ? bowlLevel(c, gx, gz, dist, innerR) : Double.NaN;
        } else if (stepped) {
            // A shield's steps come up to its lava lake or its drained pit, lobe by lobe, and a dead one's to the edge of
            // its bowl (CRATER_STEPS); between the lake and the rim the summit is level.
            if (dead ? dist <= innerR : DormantCrater.worked(c, gx - c.x, gz - c.z)) return Double.NaN;
            if (dist <= innerR) return broadSummit(c) ? Math.min(c.summitY, c.summitY - crown(c, gx, gz, dist, ang) + 0.5) : c.summitY;
        } else if (dist <= Math.max(innerR, c.craterR) * CRATER_KEEP + 4.0) {
            return Double.NaN;
        }
        if (c.breach != null && (SectorCollapse.inBand(c, gx, gz) || SectorCollapse.lobe(c, gx, gz) != null)) return Double.NaN;
        if (OldFlows.at(c, gx, gz) >= 0) return Double.NaN;
        double t = (dist - innerR) / Math.max(1.0, baseR - innerR);
        double rough = surfaceNoise(c, gx, gz) * Math.min(3.0, 1.0 + c.coneHeight * 0.02) * (1.0 - t);
        double ridges = c.ridgeHeight > 0 ? c.ridgeHeight * radialRidges(c, ang, dist) * 4.0 * t * (1.0 - t) : 0.0;
        double seam = seamHeight(c), span = Math.max(0.0, c.baseY - localGround + c.coneHeight - seam);
        if (CraterShape.applies(c)) rough -= CraterShape.lowered(c, ang, dist, innerR);
        if (broadSummit(c)) rough = offSummit(c, gx, gz, dist, ang, baseR - innerR, dist - innerR, rough);
        double top = localGround + span * flankShare(c, t, gx, gz) + seam + rough + ridges;
        if (FlankCones.of(c).length > 0) {
            if (FlankCones.inCrater(c, gx, gz)) return Double.NaN;
            top = FlankCones.top(c, gx, gz, top);
        }
        // Over its summit the finished crater is swept clean from below: whole blocks there from the start, or a half step
        // would be left hanging where the block under it went first.
        if (stepped && !dead && top + 0.5 >= c.summitY && dist <= VolcanoSummit.sweptR(c)
                || pit && top + 0.5 >= c.summitY && dist <= CraterShape.reach(c) + 1) return Math.floor(top + 0.5);
        return top + 0.5;
    }

    /** How far under the summit a dead crater's bowl lies at a column, {@code s} of the way from its middle to its rim. */
    private static double bowlDown(Ctx c, int gx, int gz, double s) {
        double depth = craterBowlDepth(c);
        // The flank's own roughness carried over the rim and down into the bowl, so the rim has no step and the
        // lake's shore wanders instead of following a contour turned on a lathe, ring under ring. Held back in a
        // shallow bowl, whose middle would otherwise stand out of the lake.
        double rough = surfaceNoise(c, gx, gz)
                * Math.min(Math.min(3.0, 1.0 + c.coneHeight * 0.02), 0.4 * (depth - 4.0));
        return depth * (1.0 - s * s) - rough;
    }

    /** A dead crater's bowl to a fraction of a block, for the half steps on it; NaN at its lake and on what stands in it. */
    private static double bowlLevel(Ctx c, int gx, int gz, double dist, double innerR) {
        double s = dist / Math.max(1.0, innerR), level = c.summitY - bowlDown(c, gx, gz, s) + 0.5;
        int bowl = (int) Math.floor(level);
        return bowl <= craterLakeY(c) + 1 || CraterLake.top(lakeOf(c), gx, gz, s, bowl) != bowl ? Double.NaN : level;
    }

    /** How far out from the crater its half steps begin, as a share of the crater's radius: past the summit's own work (but see CRATER_STEPS). */
    private static final double CRATER_KEEP = 1.35;

    /**
     * How far the crater reaches on this bearing: its rim wanders a tenth either way, and a dead crater's more, in a
     * few broad bays where its walls have slumped and worn back unevenly, so the lake that fills it is not a disc.
     */
    static double craterEdge(Ctx c, double ang) {
        if (CraterShape.applies(c)) return c.craterR * CraterShape.rim(c, ang);
        double edge = 1.0 + 0.10 * Math.sin(2 * ang + c.phaseB);
        if (broadSummit(c)) {
            // A shield's level summit reaches round its lake or its pit wherever that lobes out, the flank falling from its edge.
            return -SectorCollapse.smoothMin(-c.craterR * edge, -VolcanoSummit.lakeEdge(c, ang) - shore(c), SUMMIT_BLEND);
        }
        if (c.activity == VolcanoActivity.EXTINCT) {
            edge += CRATER_BAYS * polarNoise(ang, 0.0, 8.0, (int) (c.phaseC * 4096) + 313, 1.0, 12.0);
        }
        return c.craterR * edge;
    }

    /**
     * Whether a shield's level summit is made broad enough for the lobed lake or pit in it (SMOOTH_FLANKS): a live or a
     * sleeping one's on land. The lobes reach a half as far again as the summit did, and out there the lake had to be
     * held by a wall standing on the falling flank. A dead one has a bowl for a crater and no lake of lava.
     */
    static boolean broadSummit(Ctx c) {
        return c.type != null && c.type.summitStyle() == VolcanoType.SummitStyle.LAVA_LAKE && c.isle == null
                && c.activity != VolcanoActivity.EXTINCT && WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS);
    }

    /** How much level ground lies round a shield's lake before the flank falls, blocks: past a pit's wall and its rough brink. */
    private static double shore(Ctx c) {
        return Math.min(7.5, 2.0 + 0.25 * c.craterR);
    }

    /** How gently the summit's own outline runs into the lake's, blocks. */
    private static final double SUMMIT_BLEND = 10.0;
    /** How far a large shield's summit sags where it lies wide of the lake, over how many blocks from the lake's shore. */
    private static final double CROWN_SAG = 2.6, CROWN_IN = 16.0;
    /** Over how many blocks out from the summit's edge the flank's own roughness comes in. */
    private static final double CROWN_OUT = 30.0;

    /**
     * How far under its height a broad summit lies at a column, blocks: nothing round the lake, so it is held on every
     * side, and past its shore a shallow, uneven sag, so the summit is no table. The tenth keeps level ground off the half
     * block, where a half step would be laid.
     */
    static double crown(Ctx c, int gx, int gz, double dist, double ang) {
        if (c.size != VolcanoSize.LARGE) return 0.0;
        double in = Mth.clamp((dist - VolcanoSummit.lakeEdge(c, ang) - shore(c)) / CROWN_IN, 0.0, 1.0);
        if (in <= 0.0) return 0.1;
        int o = (int) (c.phaseB * 4096);
        double n = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + o, gz - o, 21.0);
        return 0.1 + CROWN_SAG * n * in * in * (3.0 - 2.0 * in);
    }

    /**
     * The flank's roughness {@code rough} by a broad summit's edge, {@code out} blocks past it on a flank {@code wide}
     * blocks long: the summit's own at the edge, the flank's further out, so no step stands where the one meets the other.
     */
    private static double offSummit(Ctx c, int gx, int gz, double dist, double ang, double wide, double out, double rough) {
        double w = Mth.clamp(out / Math.min(CROWN_OUT, Math.max(1.0, 0.3 * wide)), 0.0, 1.0);
        if (w >= 1.0) return rough;
        w = w * w * (3.0 - 2.0 * w);
        return rough * w - crown(c, gx, gz, dist, ang) * (1.0 - w);
    }

    /** How far a dead crater's bays reach in or out, as a share of its radius. */
    private static final double CRATER_BAYS = 0.3;

    /** How deep an extinct cone's weathered crater bowl is at its middle: deep enough to hold a lake. */
    static double craterBowlDepth(Ctx c) {
        return c.type == VolcanoType.STRATOVOLCANO ? Math.max(7.0, c.craterR * 0.5) : 7.0;
    }

    /**
     * Where rain stands in an extinct crater's bowl: four under the summit, below any dip the rim's roughness can make,
     * so the lake is held on every side.
     */
    static int craterLakeY(Ctx c) {
        return c.summitY - 4;
    }

    /** An extinct crater's lake (CRATER_LAKES), worked out once a plan. */
    static CraterLake.Lake lakeOf(Ctx c) {
        CraterLake.Lake l = c.craterLake;
        if (l == null || l.lakeY() != craterLakeY(c)) {
            l = CraterLake.of(c.x, c.z, c.summitY, craterLakeY(c), craterBowlDepth(c), c.craterR, c.type == VolcanoType.STRATOVOLCANO,
                    WorldgenRevision.has(WorldgenRevision.OWNER_420));
            c.craterLake = l;
        }
        return l;
    }

    /**
     * Whether an extinct crater's lake is frozen (CRATER_LAKES): its water at or over the snow line, as the belts' climate
     * draws it at the crater's middle (SnowCover's own line where the world has no climate line), as for a sleeping
     * crater's floor (DormantCrater). Read from the climate alone and once for the whole lake, never from a biome a
     * chunk may or may not have painted yet, so every chunk of it agrees and the far view with them. Only in the mod's
     * own world, where the snow lies by that line; anywhere else the lake freezes as vanilla freezes any water.
     */
    static boolean craterLakeIced(LevelAccessor level, Ctx c) {
        byte known = c.craterIce;
        if (known != 0) return known > 0;
        boolean iced = false;
        if (level instanceof net.minecraft.world.level.WorldGenLevel w) {
            ServerLevel server = w.getLevel();
            if (com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(server)) {
                int line = com.jeladastudios.ftsgeology.worldgen.SnowCover.isClimateLine()
                        ? com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(server, c.x, c.z).snowLine(c.x, c.z, server.getSeaLevel())
                        : com.jeladastudios.ftsgeology.worldgen.SnowCover.line();
                iced = craterLakeY(c) >= line;
            }
        }
        c.craterIce = (byte) (iced ? 1 : -1);
        return iced;
    }

    /**
     * The top of a column of an extinct crater as its lake lays it (CRATER_LAKES): the shelf's gravel and black sand,
     * the strand, a cinder cone's scoria; {@code rock} wherever the lake leaves the cone's own skin.
     */
    static BlockState craterSkin(Ctx c, int gx, int gz, int top, double dist, double ang, BlockState rock) {
        if (c.activity != VolcanoActivity.EXTINCT || dist > craterEdge(c, ang)
                || !WorldgenRevision.has(WorldgenRevision.CRATER_LAKES)) return rock;
        return switch (CraterLake.ground(lakeOf(c), gx, gz, top)) {
            case CraterLake.GRAVEL -> Blocks.GRAVEL.defaultBlockState();
            case CraterLake.BLACK_SAND -> ModBlocks.VOLCANIC_BLACK_SAND.get().defaultBlockState();
            case CraterLake.TUFF -> Blocks.TUFF.defaultBlockState();
            case CraterLake.BLACKSTONE -> Blocks.BLACKSTONE.defaultBlockState();
            case CraterLake.BASALT -> Blocks.BASALT.defaultBlockState();
            default -> rock;
        };
    }

    /** The block a frozen crater lake's top cell is, by {@link CraterLake#ice}. */
    static BlockState lakeIce(byte kind) {
        return switch (kind) {
            case CraterLake.SNOW -> Blocks.SNOW_BLOCK.defaultBlockState();
            case CraterLake.PACKED_ICE -> Blocks.PACKED_ICE.defaultBlockState();
            default -> Blocks.ICE.defaultBlockState();
        };
    }

    /**
     * Ridges and gullies running down a flank, in -1..1: broad and rounded, some 60 blocks across at the
     * foot and converging towards the summit the way real ones do.
     */
    static double radialRidges(Ctx c, double ang, double dist) {
        return polarNoise(ang, dist, c.coneBaseR * 1.5, (int) (c.phaseC * 4096), 1.0, 90.0);
    }

    /**
     * Value noise round the vent, in -1..1: {@code around} noise units per radian across the flank and
     * {@code dist / stretch} along it, so features run downslope and narrow towards the summit. Blended
     * across the bearing where the angle wraps, so there is no seam on the west side.
     */
    static double polarNoise(double ang, double dist, double around, int offset, double stretch, double scale) {
        double u = ang < 0 ? ang + Math.PI * 2 : ang;
        int d = (int) Math.round(dist / stretch);
        double a = com.jeladastudios.ftsgeology.util.ValueNoise.noise((int) Math.round(u * around) + offset, d, scale);
        double wrap = u - (Math.PI * 2 - 0.5);
        if (wrap <= 0) return a;
        double b = com.jeladastudios.ftsgeology.util.ValueNoise.noise(
                (int) Math.round((u - Math.PI * 2) * around) + offset, d, scale);
        return Mth.lerp(wrap / 0.5, a, b);
    }

    /**
     * Old lava tongues on a stratocone's flank, in -1..1: a handful round the mountain, each tens of blocks wide
     * and long down the slope. Few noise cells round the circle, or the flank is combed with thin spokes.
     */
    static double oldLava(Ctx c, int gx, int gz) {
        if (OldFlows.on(c)) {
            // Read sixteen times as finely and at a place pushed about, as a shield's tongues are: a tongue's sides were
            // ruled lines and its ends squares, the bearing rounded to four blocks and the way down to eight. And broken
            // up: dark patches coming through the rest of the slope's rock, not a field of dark rock with an edge.
            int o = (int) (c.phaseB * 4096);
            int wx = gx + (int) Math.round(9.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + o, gz - o, 27.0)
                    + 5.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - o, gz - o, 9.0)) - c.x;
            int wz = gz + (int) Math.round(9.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - o, gz + o, 27.0)
                    + 5.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + o, gz + o, 9.0)) - c.z;
            return polarNoise(Math.atan2(wz, wx), Math.sqrt((double) wx * wx + (double) wz * wz),
                    c.coneBaseR * 4.0, 16 * ((int) (c.phaseA * 4096) + 7919), 4.0 * c.scale / 16.0, 224.0)
                    - 0.45 * (0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 2 * o, gz + 3 * o, 7.0));
        }
        int dx = gx - c.x, dz = gz - c.z;
        return polarNoise(Math.atan2(dz, dx), Math.sqrt((double) dx * dx + (double) dz * dz),
                c.coneBaseR * 0.25, (int) (c.phaseA * 4096) + 7919, 4.0 * c.scale, 14.0);
    }

    /** Radius of the cone's lobed foot at one bearing. The cone and the apron both use it, so they meet. */
    static double coneRadius(Ctx c, double ang) {
        return c.coneBaseR * (1.0 + 0.14 * Math.sin(3 * ang + c.phaseA)
                + 0.07 * Math.sin(5 * ang + c.phaseB));
    }

    /** How far the cone's foot can possibly reach, lobes included. */
    /** From what share of its base a large cone cuts the hills over its profile less and less (VALLEY_EDGES). */
    static final double FOOT_FADE_FROM = 0.8;

    static int coneReach(Ctx c) {
        return (int) Math.ceil(c.coneBaseR * 1.21) + 2;
    }

    /**
     * Roughness in -1..1 added before rounding, so the smooth profile does not show contour terraces.
     * Two octaves of value noise offset per volcano: sine sums repeat, and on a big cone the repeats
     * stood out as rows of identical ridges.
     */
    /**
     * The flank's small roughness at a column ({@link #surfaceNoise}, as the profile adds it), 0 off the flank: a creek's
     * gully is laid from the top without it (VolcanoGorge.gully).
     */
    static double flankRough(Ctx c, int gx, int gz, double dist, double ang) {
        if (c.coneHeight <= 0) return 0.0;
        double baseR = coneRadius(c, ang), innerR = craterEdge(c, ang);
        if (dist >= baseR || dist <= innerR) return 0.0;
        double t = (dist - innerR) / Math.max(1.0, baseR - innerR);
        return surfaceNoise(c, gx, gz) * Math.min(3.0, 1.0 + c.coneHeight * 0.02) * (1.0 - t);
    }

    /**
     * A column's top without the flank's roughness, for a creek's gully (VolcanoGorge.gully): taken off only where the
     * top is the flank's own; a lost flank's amphitheatre or a cinder cone on it has its own, left as it is.
     */
    static double gullySmooth(Ctx c, int gx, int gz, double localGround, double dist, double ang, int target) {
        if (coneProfileY(c, gx, gz, localGround, dist, ang, false) != target) return target;
        return target - flankRough(c, gx, gz, dist, ang);
    }

    static double surfaceNoise(Ctx c, int gx, int gz) {
        int ox = (int) (c.phaseA * 4096), oz = (int) (c.phaseB * 4096);
        return (com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + ox, gz + oz, 13.0 * c.scale)
                + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - oz, gz + ox, 5.0 * c.scale)) / 1.5;
    }

    static void buildConeRow(ServerLevel level, Ctx c, int dx) {
        // The lobed foot reaches a fifth past coneBaseR.
        int reach = coneReach(c);
        for (int dz = -reach; dz <= reach; dz++) {
            coneColumn(level, c, c.x + dx, c.z + dz, SiteDice.of(level), false);
        }
    }

    /**
     * One column of the cone. Every shaping step works a column at a time and reads nothing outside it,
     * so world generation can build a large volcano chunk by chunk, in any order, into one mountain.
     *
     * @param worldgen true while the chunk is being generated: standing water under the cone is filled
     *                 over rather than walled around, and cover left on top of the column is cleared
     */
    static void coneColumn(LevelAccessor level, Ctx c, int gx, int gz, RandomSource rng,
                                   boolean worldgen) {
        coneColumn(level, c, gx, gz, rng, worldgen, Integer.MIN_VALUE);
    }

    /** @param floor the ground to build up from at generation ({@link TerrainProbe#buildGround}), or MIN_VALUE */
    static void coneColumn(LevelAccessor level, Ctx c, int gx, int gz, RandomSource rng,
                                   boolean worldgen, int floor) {
        coneColumn(level, c, gx, gz, rng, worldgen, floor, Double.NaN);
    }

    /**
     * @param exact the height of that ground to a fraction of a block, where the world knows it (the relief world), or
     *              NaN: the flank is laid on it (SMOOTH_FLANKS, {@link #laidOn})
     */
    static void coneColumn(LevelAccessor level, Ctx c, int gx, int gz, RandomSource rng,
                                   boolean worldgen, int floor, double exact) {
        int dx = gx - c.x, dz = gz - c.z;
        double dist = Math.sqrt((double) dx * dx + (double) dz * dz);
        double ang = Math.atan2(dz, dx);

        // A cone built into a live world stands on the ground under the land's own half steps, not on the steps.
        int ground = StepClear.bareY(level, gx, gz);
        // The probe sees no ground over a deep run of a buried river's water: the map still knows it, and the column is
        // roofed with the rest. Left, it stood open down to the water through the flank.
        boolean coneOverRivers = worldgen && WorldgenRevision.has(WorldgenRevision.CONE_OVER_RIVERS)
                && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        if (ground == Integer.MIN_VALUE && !(coneOverRivers && floor != Integer.MIN_VALUE)) return;
        int natural = ground;
        // A hole into a cave is roofed over at its rim, not filled from its floor as a pillar. The floor given is the
        // ground, not a floor under it: taken as the higher of the two, a column the probe read at the top of an ice
        // spike, a tree or a neighbouring chunk's finished flank was built from there, a roof of three courses twenty
        // blocks over the flank round it (forty-six of them on one cone of the user's).
        if (floor != Integer.MIN_VALUE) ground = floor;
        // The ground a column stands on is its own, not its neighbours' raised to meet it: reading the lowest ground
        // four and eight blocks away raised some columns of a trench and not the ones beside them, and stood the
        // difference up as the pillars the rift was full of. A hole into a cave is still roofed over by its rim.
        boolean roofed = ground > natural;
        int water = 0;
        while (water < 32 && !level.getBlockState(new BlockPos(gx, ground + 1 + water, gz)).getFluidState().isEmpty()) {
            water++;
        }

        // A lake whose shore shelves (LAKE_SHELVES) is reckoned with from its hollow's own floor, as every lake was
        // before: the foot is laid so thick over the floor it finds, and over a shelf a block under the water it
        // came out of the lake as land, the shore taken back wherever a cone's foot stood in a lake. The shelf itself
        // is left as it lies wherever the foot stays under the water.
        int base = ground, deep = water;
        if (worldgen && water > 0 && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            var lake = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(gx, gz);
            if (lake.lake() && !Double.isNaN(lake.shelf())) {
                int w = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeTop(lake.water());
                double cut = com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity.cutUnshelved(gx, gz,
                        com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(gx, gz));
                int hollow = cut >= w ? w - com.jeladastudios.ftsgeology.worldgen.RiverWater.LAKE_SHELF : (int) Math.floor(cut);
                if (hollow < ground) {
                    deep += ground - hollow;
                    base = hollow;
                }
            }
        }
        // The ground's own height where it is this ground's: a lake's hollow and a live build's ground are whole blocks.
        double laid = base == Math.floor(exact) ? laidOn(exact) : base;
        int target = coneTargetY(c, gx, gz, laid, dist, ang);
        if (target == Integer.MIN_VALUE) return;
        StepClear.off(level, gx, natural, gz);
        double coneGround = laid;
        // A channel cut in the ground under the cone is under the cone: laid from its cut bed the flank kept its dent, a
        // dry river's course going nowhere.
        if (coneOverRivers) {
            double beside = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(gx, gz);
            int whole = (int) Math.floor(beside);
            if (whole > base) {
                coneGround = laidOn(beside);
                target = coneTargetY(c, gx, gz, coneGround, dist, ang);
                if (target == Integer.MIN_VALUE) return;
            }
        }
        // How far a cinder cone on the flank (FLANK_CONES) raises this column over the flank's own top, and which cone.
        // The mountain unbroken, where a lost flank's amphitheatre is cut (SECTOR_COLLAPSE): its skin is the breach's.
        int unbroken = c.breach != null ? coneUnbrokenY(c, gx, gz, coneGround, dist, ang) : target;
        int coneLift = 0, coneIndex = -1;
        if (FlankCones.of(c).length > 0) {
            coneIndex = FlankCones.at(c, gx, gz);
            if (coneIndex >= 0) coneLift = Math.max(0, target - coneHostY(c, gx, gz, coneGround, dist, ang));
        }
        // A river under the cone keeps its course through the flank in a gorge (GORGES): its channel is not built over,
        // and beside it the flank is held down to the gorge's walls, which show the cone's beds; its floor is gravel.
        int profile = target;
        double[] gorge = worldgen ? VolcanoGorge.shape(c, gx, gz, dist, ang) : null;
        // Every column near the river is sealed, not only those the gorge holds down: their ground water ran out of
        // the wall where the column beside them was cut lower.
        // Since VALLEY_EDGES a valley is asked of every column of a cone with a river near it: only those whose side
        // comes within reach of the flank are the valley's walls, sealed and bedded; the rest is the cone's own rock.
        boolean seal = gorge != null && !(gorge.length == 2 && worldgen && WorldgenRevision.has(WorldgenRevision.VALLEY_EDGES)
                && gorge[0] != VolcanoGorge.CHANNEL && gorge[0] >= target + VolcanoGorge.VALLEY_BRINK);
        // A creek's gully (CREEK_GULLIES) seals its own few blocks, and the valley's beside it only where they come near.
        if (gorge != null && gorge[0] == VolcanoGorge.GULLY) {
            seal = gorge[2] < VolcanoGorge.GULLY_HALF || gorge.length > 3 && !Double.isNaN(gorge[3])
                    && gorge[3] < target + VolcanoGorge.VALLEY_BRINK;
        }
        if (gorge != null) {
            target = gorge[0] == VolcanoGorge.GULLY
                    ? VolcanoGorge.cap(gorge, target, gullySmooth(c, gx, gz, coneGround, dist, ang, target)) : VolcanoGorge.cap(gorge, target);
            if (target == VolcanoGorge.CHANNEL) return;
            if (target == VolcanoGorge.TUNNEL) {
                tunnelColumn(level, c, gx, gz, (int) gorge[1], VolcanoGorge.roof(gorge[2]), profile, rng);
                return;
            }
            // A valley takes off what the cone laid, never the country under it (VALLEY_EDGES): lowered past the ground
            // the column stood on, the cut below dug a trench into the hills, ending in a wall at the cone's foot.
            if ((gorge.length == 2 || gorge[0] == VolcanoGorge.GULLY) && worldgen && WorldgenRevision.has(WorldgenRevision.VALLEY_EDGES)) {
                target = Math.max(target, Math.min(ground, profile));
            }
            if (target >= profile) {
                // A gully that has eased back into the flank here leaves it the cone's own rock, unsealed.
                if (gorge[0] == VolcanoGorge.GULLY) seal = gorge.length > 3 && !Double.isNaN(gorge[3]) && gorge[3] < target + VolcanoGorge.VALLEY_BRINK;
                gorge = null;
            }
        }
        // A hill a large cone cuts down inside its foot is cut less and less towards the foot (VALLEY_EDGES), coming back
        // up to its own height at the foot's edge rather than standing there as a cliff. Before the roof is decided, so a
        // hole's rim faded back up is roofed as any other.
        if (worldgen && ground > target + 2 && c.size == VolcanoSize.LARGE && WorldgenRevision.has(WorldgenRevision.VALLEY_EDGES)) {
            double from = c.coneBaseR * FOOT_FADE_FROM, to = c.coneBaseR * 1.1;
            if (dist > from) {
                double f = Math.min(1.0, (dist - from) / (to - from));
                target += (int) Math.round((ground - target) * f * f * (3.0 - 2.0 * f));
            }
        }
        // Where the mountain cuts the country down to its profile, a hole's rim is cut down with the ground round it and
        // the hole roofed just under the profile. Roofed at the rim, the column stood as a pillar where its neighbours
        // were cut: one block across, up to seventy blocks over a dead cone's flank.
        boolean cutRoof = roofed && worldgen && WorldgenRevision.has(WorldgenRevision.CUT_ROOFS)
                && cutsDown(c, dist, ang, ground, target);
        // A roofed shaft gets its roof whatever the profile adds here: three courses at the rim's level. Near the foot
        // the profile adds nothing, and raising the ground alone left the hole open under a stretch of nothing.
        if (roofed && !cutRoof) {
            ground -= 3;
            if (target < ground + 3) target = ground + 3;
        }
        int surface = ground + water;
        boolean underWater;
        // A large cone buries the pools on the ground it is built over: an aquifer pit the tall world's stretched caves
        // open at the surface stayed as a seventy-block hole in the flank, water at the bottom. The sea is not buried.
        boolean buried = c.size == VolcanoSize.LARGE && dist <= c.coneBaseR * 1.1 && surface > level.getSeaLevel() + 2;
        if (deep >= 4 && worldgen && !buried) {
            // A lake or the sea: the flank carries on under the water on its own profile and turns to land only
            // where the profile rises above the surface, so the shore slopes instead of standing as a wall.
            underWater = target <= surface + 1;
            if (underWater) target = Math.min(target - 1, surface - 1);
        } else {
            // A stream or pond low on the flank keeps its water: its bed is raised to a block under the surface
            // instead of the channel being filled flat with rock. Where the profile is lower still, it is followed:
            // raising every shallow column to the surface laid a flat shelf round a volcano at the sea.
            // A creek's dry gully (CREEK_GULLIES) is laid over its water as it is: its head stands a block over the open
            // creek below, not four, where the bed raised to the water would have run on as a pool.
            boolean dryGully = gorge != null && gorge[0] == VolcanoGorge.GULLY && target > surface;
            underWater = water > 0 && target <= surface + 3 && !dryGully;
            if (underWater) target = Math.min(target, surface - 1);
            // Higher up, a live build stops at the shore rather than walling a lake in; a large one raised live
            // (/geology place ... large) buries the stream on its flank as the world's own do, rather than leaving a shaft.
            else if (water > 0 && !worldgen && !buried) return;
        }
        // An old flow (OWNER_420): a skin of dark rock on the column, its levees a block over it.
        int old = OldFlows.on(c) && !underWater && gorge == null ? OldFlows.laid(c, gx, gz) : OldFlows.NONE;
        // On ground left standing over the profile it lies on that ground; on ground cut down to it, flat on the cut.
        if (old >= 0 && !(worldgen && cutsDown(c, dist, ang, ground, target))) target = Math.max(ground, target) + OldFlows.lift(old);
        if (ground >= target) {
            // A large cone buries the country under it: at generation, ground standing more than a couple of blocks
            // over the profile inside the foot is cut down to it, or the hills it was built over stood out of its
            // flank as crags. A dead crater of any size is cut down to its bowl the same way, to the block: a hill
            // it was built over stood out of its lake with its trees on. Elsewhere ground above the profile is left
            // alone. A live summit's own ground is left to the job that finishes it; a dead one has none, so its
            // rim is cut like its flank.
            if (worldgen && !underWater && cutsDown(c, dist, ang, ground, target)) {
                // A hole's rim is cut from the column's own top: what stands over the rim goes too.
                int from = cutRoof ? Math.max(ground, level.getHeight(Heightmap.Types.WORLD_SURFACE, gx, gz)) : ground;
                for (int y = from; y > target; y--) {
                    level.setBlock(new BlockPos(gx, y, gz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
                }
                BlockState rock = coneRock(rng, c, gx, target, gz);
                if (c.type == VolcanoType.STRATOVOLCANO) rock = stratoSurface(rng, c, gx, target, gz, rock);
                else if (c.type == VolcanoType.SHIELD) rock = shieldSurface(rng, c, gx, target, gz, rock);
                // A dead crater's shelf, strand and cinder cone (CRATER_LAKES), the dice above thrown all the same.
                rock = craterSkin(c, gx, gz, target, dist, ang, rock);
                if (old >= 0) rock = OldFlows.rock(c, old, gx, gz);
                if (gorge != null) rock = VolcanoGorge.top(rng, c, gx, gz, target, profile, (int) gorge[1], rock);
                setRock(level, new BlockPos(gx, target, gz), rock);
                if (seal) VolcanoGorge.seal(level, c, gx, gz, target, profile);
                // The hole under it roofed: three courses under the new surface.
                if (cutRoof) {
                    for (int y = target - 1; y >= target - 3; y--) {
                        BlockPos at = new BlockPos(gx, y, gz);
                        if (level.getBlockState(at).isAir()) setRock(level, at, coneRock(rng, c, gx, y, gz));
                    }
                }
                soilUnder(level, gx, target, gz, rock, target - 3);
                if (SkirtCover.on(c)) {
                    SkirtCover.lay(level, c, gx, target, gz, rock, target - 6);
                    int from1 = target - 1;
                    while (from1 > target - 6 && SkirtCover.soil(c, rock, gx, from1, gz, target - from1) != null) from1--;
                    SkirtCover.bury(level, gx, from1 + 0.5, gz, SkirtCover.RIM + 1.0);
                }
                clearCover(level, gx, target, gz);
                craterLake(level, c, gx, gz, target, dist, ang);
                return;
            }
            if (seal && !underWater) VolcanoGorge.seal(level, c, gx, gz, ground, profile);
            if (old >= 0) {
                setRock(level, new BlockPos(gx, ground, gz), OldFlows.rock(c, old, gx, gz));
                if (worldgen) clearCover(level, gx, ground, gz);
                else TerrainProbe.clearVegetation(level, gx, ground, gz, 3);
            }
            if (worldgen && !underWater) {
                // Ground already at the profile in a dead crater is laid as its lake lays it, as cut ground is.
                if (ground == target && c.activity == VolcanoActivity.EXTINCT) {
                    BlockPos at = new BlockPos(gx, ground, gz);
                    BlockState was = level.getBlockState(at);
                    BlockState skin = craterSkin(c, gx, gz, ground, dist, ang, was);
                    if (skin != was) {
                        setRock(level, at, skin);
                        clearCover(level, gx, ground, gz);
                    }
                }
                craterLake(level, c, gx, gz, ground, dist, ang);
            }
            return;
        }

        if (!worldgen && !underWater) TerrainProbe.clearVegetation(level, gx, ground, gz, 3);
        // A flow is a skin: only the top course is crust.
        // It ends at the first water it meets (StripEnds).
        boolean flow = old >= 0 || !OldFlows.on(c) && !underWater && StripEnds.left(c, ang, dist) > 0.0;
        // A summit flow runs round a flank cone standing over it, not over it; the cone's own tongue is laid.
        if (flow && old < 0 && coneLift > 1 && !FlankCones.tongue(c, gx, gz)) flow = false;
        // The lost summit's flows are gone with it (SECTOR_COLLAPSE).
        if (flow && c.breach != null && (target < unbroken - 1 || SectorCollapse.inBand(c, gx, gz))) flow = false;
        for (int y = ground + 1; y <= target; y++) {
            BlockState rock = coneRock(rng, c, gx, y, gz);
            if (coneLift > 0 && y > target - coneLift) rock = FlankCones.body(FlankCones.of(c)[coneIndex], gx, y, gz);
            if (y == target) {
                if (underWater) rock = seaBed(rng, gx, gz, surface - target, 1.0, rock);
                else if (old >= 0) rock = OldFlows.rock(c, old, gx, gz);
                else if (flow) rock = flowRock(c);
                else if (c.breach != null && (target < unbroken - 1 || SectorCollapse.inBand(c, gx, gz))
                        && SectorCollapse.skin(c, gx, gz, y, unbroken) != null) rock = SectorCollapse.skin(c, gx, gz, y, unbroken);
                else if (coneLift > 0) rock = coneSkin(level, rng, c, gx, y, gz, coneIndex, coneLift, rock);
                else if (c.type == VolcanoType.STRATOVOLCANO) rock = shoreSkin(level, rng, gx, y, gz, stratoSurface(rng, c, gx, y, gz, rock));
                else if (c.type == VolcanoType.SHIELD) rock = shoreSkin(level, rng, gx, y, gz, shieldSurface(rng, c, gx, y, gz, rock));
                if (worldgen && !underWater) rock = craterSkin(c, gx, gz, y, dist, ang, rock);
                if (gorge != null && !underWater) rock = VolcanoGorge.top(rng, c, gx, gz, y, profile, (int) gorge[1], rock);
            } else if (seal) {
                rock = VolcanoGorge.bed(c, gx, gz, y, profile);
            }
            setRock(level, new BlockPos(gx, y, gz), rock);
        }
        if (seal && !underWater) VolcanoGorge.seal(level, c, gx, gz, ground, profile);
        soilUnder(level, gx, target, gz, level.getBlockState(new BlockPos(gx, target, gz)), ground);
        if (worldgen && !underWater && SkirtCover.on(c)) {
            SkirtCover.lay(level, c, gx, target, gz, level.getBlockState(new BlockPos(gx, target, gz)), ground);
            double from = ground == (int) Math.floor(exact) ? exact : ground + 0.5, over = target + 0.5 - from;
            // The flank's own height to a fraction of a block where it is the top.
            double fine = over > SkirtCover.WHOLLY ? Double.NaN : flankLevel(c, gx, gz, coneGround, dist, ang);
            if (Math.floor(fine) == target) over = fine - from;
            SkirtCover.bury(level, gx, from, gz, over);
        }
        if (worldgen && !underWater) {
            clearCover(level, gx, target, gz);
            craterLake(level, c, gx, gz, target, dist, ang);
        }
    }

    /**
     * A column of a river's tunnel under the cone (GORGES, deeper than a gorge is cut): its water and bed left as the
     * river laid them, the air kept clear {@code roof} blocks over the water's top block {@code water}, and the cone's
     * rock from there up to its {@code profile}.
     */
    private static void tunnelColumn(LevelAccessor level, Ctx c, int gx, int gz, int water, int roof, int profile, RandomSource rng) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int top = water + roof;
        for (int y = water + 1; y <= top; y++) {
            if (level.getBlockState(m.set(gx, y, gz)).getFluidState().isEmpty()) {
                level.setBlock(m, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
            }
        }
        for (int y = top + 1; y <= profile; y++) {
            BlockState rock = y < profile ? VolcanoGorge.bed(c, gx, gz, y, profile) : coneRock(rng, c, gx, y, gz);
            if (y == profile && c.type == VolcanoType.STRATOVOLCANO) rock = stratoSurface(rng, c, gx, y, gz, rock);
            else if (y == profile && c.type == VolcanoType.SHIELD) rock = shieldSurface(rng, c, gx, y, gz, rock);
            setRock(level, m.set(gx, y, gz), rock);
        }
        clearCover(level, gx, profile, gz);
    }

    /**
     * Whether ground standing at {@code ground} here is cut down to the profile {@code target} at generation: a large
     * cone's flank more than a couple of blocks over it, and a dead crater anywhere over its bowl.
     */
    private static boolean cutsDown(Ctx c, double dist, double ang, int ground, int target) {
        boolean dead = c.activity == VolcanoActivity.EXTINCT;
        boolean deadCrater = dead && dist <= craterEdge(c, ang);
        double flankFrom = dead ? craterEdge(c, ang) : c.craterR * 1.6;
        boolean largeFlank = c.size == VolcanoSize.LARGE && dist > flankFrom && dist <= c.coneBaseR * 1.1;
        return deadCrater ? ground > target : largeFlank && ground > target + 2;
    }

    /**
     * Rain standing in an extinct cone's crater over this column's top. The bowl deepens steadily to its middle and its
     * rim stands at the summit, so the columns round the lake are at or over its level and hold it in. Over the snow line
     * (CRATER_LAKES) its top freezes as a lake's does, ice and drifted snow and pressure ridges ({@link CraterLake#ice}),
     * and its shallows to their bed; vanilla's freezing then finds no open water on it to lay its one flat plate over.
     */
    private static void craterLake(LevelAccessor level, Ctx c, int gx, int gz, int top, double dist, double ang) {
        if (c.activity != VolcanoActivity.EXTINCT || dist > craterEdge(c, ang) || top >= craterLakeY(c)) return;
        clearCover(level, gx, top, gz, false);
        int lakeY = craterLakeY(c), depth = lakeY - top;
        boolean frozen = WorldgenRevision.has(WorldgenRevision.CRATER_LAKES) && craterLakeIced(level, c);
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState under = frozen && depth <= CraterLake.FROZEN_SOLID ? Blocks.ICE.defaultBlockState() : water;
        for (int y = top + 1; y <= lakeY; y++) {
            BlockState s = !frozen ? water : y == lakeY ? lakeIce(CraterLake.ice(lakeOf(c), gx, gz, ang, depth)) : under;
            setRock(level, new BlockPos(gx, y, gz), s);
        }
    }

    /**
     * The top of a volcano's flank or apron under the sea: black sand in the shallows the waves work, thinning out
     * away from the mountain, and its own rock and shingle deeper down.
     *
     * @param depth water over this top, in blocks
     * @param t     1 at the edifice, falling to 0 at the apron's outer edge
     */
    static BlockState seaBed(RandomSource rng, int gx, int gz, int depth, double t, BlockState rock) {
        double black = depth <= 2 ? 0.25 + 0.6 * t : depth <= 4 ? 0.4 * t : 0.0;
        // In drifts a few blocks across, from noise, rather than a roll per column: rolled, the sand came out as black
        // speckle over the whole shallows, with hard edges where the depth stepped.
        double drift = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 211, gz - 211, 5.0);
        if (drift < black) return ModBlocks.VOLCANIC_BLACK_SAND.get().defaultBlockState();
        double shingle = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - 97, gz + 131, 4.0);
        return shingle > 0.78 ? Blocks.GRAVEL.defaultBlockState() : rock;
    }

    /**
     * The strand where a volcano's flank meets the sea: black sand and shingle at the water, giving way to soil and
     * then the flank's own skin over a few blocks along a ragged line. A real black sand beach is bare where the
     * waves reach and grows over behind, first with dune grass and scrub.
     */
    static BlockState shoreSkin(LevelAccessor level, RandomSource rng, int gx, int y, int gz, BlockState skin) {
        return shoreSkin(level.getSeaLevel(), rng, gx, y, gz, skin, 1.5, 1.5, 3.0);
    }

    /**
     * {@link #shoreSkin} with the strand's height set: bare to {@code lift} blocks over the sea, give or take
     * {@code wobble}, and grown over across the {@code fade} blocks above that. An island's strand runs higher.
     */
    static BlockState shoreSkin(int sea, RandomSource rng, int gx, int y, int gz, BlockState skin,
                                double lift, double wobble, double fade) {
        if (y < sea - 1 || y > sea + lift + wobble + fade) return skin;
        double edge = sea + lift + wobble * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 101, gz - 101, 9.0);
        if (y <= edge) {
            int roll = rng.nextInt(10);
            return (roll < 6 ? ModBlocks.VOLCANIC_BLACK_SAND.get() : roll < 9 ? Blocks.GRAVEL : Blocks.COARSE_DIRT)
                    .defaultBlockState();
        }
        if (rng.nextDouble() < (edge + fade - y) / fade) {
            return (rng.nextBoolean() ? Blocks.COARSE_DIRT : ModBlocks.VOLCANIC_BLACK_SAND.get()).defaultBlockState();
        }
        return skin;
    }

    /**
     * Soil under a grassed top: the two blocks under it dirt, not the cone's rock. Grass laid straight on andesite read
     * as a green skin painted on a stone mountain; a flank that has grown over has a soil on it, the volcanic rock
     * under that. Only down to {@code above}, the ground the column was built up from.
     */
    static void soilUnder(LevelAccessor level, int gx, int top, int gz, BlockState skin, int above) {
        if (!skin.is(BlockTags.DIRT)) return;
        for (int y = top - 1; y >= Math.max(above + 1, top - 2); y--) {
            setRock(level, new BlockPos(gx, y, gz), Blocks.DIRT.defaultBlockState());
        }
    }

    /**
     * Clears the plants left above a column's new top during generation. A chunk grows its trees in the same step it lays
     * its share of the volcano in, so what leans over the edge here is the crown of a tree that stands on the neighbour's
     * finished slope: taken away, it ended in a straight wall along the chunk's edge wherever the neighbour had come first.
     * It is left alone (STANDING_CROWNS), and only what lay on the old ground goes.
     */
    static void clearCover(LevelAccessor level, int x, int fromY, int z) {
        clearCover(level, x, fromY, z, WorldgenRevision.has(WorldgenRevision.STANDING_CROWNS));
    }

    /** The same, the crowns taken as well unless {@code crowns} may stay: over a lake to be filled nothing does. */
    private static void clearCover(LevelAccessor level, int x, int fromY, int z, boolean crowns) {
        int top = Math.min(fromY + 40, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
        boolean crown = false;
        for (int y = fromY + 1; y <= top; y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            if (s.isAir()) {
                crown = false;
                continue;
            }
            // What was laid on the leaves just taken -- a path a village projected onto a tree's crown -- goes with
            // them, or it hangs in the air over the new slope.
            if (!(TerrainProbe.isTreePart(s) || TerrainProbe.isVegetation(s) || crown)) return;
            crown = s.is(BlockTags.LEAVES);
            if (crowns && (TerrainProbe.isTreePart(s) || s.is(net.minecraft.world.level.block.Blocks.VINE))) continue;
            level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2);
        }
    }

    /** The top of a column a flank cone stands over (FLANK_CONES): the cone's skin over the flank's at the flank's height. */
    private static BlockState coneSkin(LevelAccessor level, RandomSource rng, Ctx c, int gx, int y, int gz, int index,
                                       int lift, BlockState rock) {
        double h = (y - lift - c.baseY) / (double) Math.max(1, c.coneHeight);
        BlockState host = c.type == VolcanoType.STRATOVOLCANO ? stratoSkin(rng, c, gx, gz, h, rock)
                : c.type == VolcanoType.SHIELD ? shieldSkin(rng, c, gx, gz, h, rock) : rock;
        return shoreSkin(level, rng, gx, y, gz, FlankCones.skin(c, index, gx, gz, lift, host));
    }

    /**
     * Is this column inside one of the frozen lava flows down the flanks? A pure function of bearing and
     * distance, so it drapes over the cone whatever order the columns are built in. Narrow near the vent
     * and widening at the toe, like an a'a flow.
     */
    static boolean flowAt(Ctx c, double ang, double dist) {
        // The youngest flank cone's tongue, out of its breach (FLANK_CONES).
        if (OldFlows.on(c)) {
            return OldFlows.at(c, (int) Math.floor(c.x + Math.cos(ang) * dist + 0.5), (int) Math.floor(c.z + Math.sin(ang) * dist + 0.5)) >= 0;
        }
        if (FlankCones.tongue(c, ang, dist)) return true;
        if (c.flows == 0) return false;
        // The crater is molten, not crusted; its own lava is placed by the summit step.
        if (dist < c.craterR * 0.9 || dist > c.flowReach) return false;

        double wide = flowHalf(c, dist);
        // The channel winds as it runs downhill. The wander is in blocks, not in angle, so a flow far
        // down the flank bends a few blocks either way instead of swinging round the mountain.
        // Growing with distance, so a flow leaves the vent nearly straight and meanders lower down.
        for (int i = 0; i < c.flows; i++) {
            double wander = flowWander(c, i, dist);
            // Wrapped to -PI..PI so a flow near due west is not cut in two.
            double delta = Math.atan2(Math.sin(ang - c.flowAim[i]), Math.cos(ang - c.flowAim[i]));
            double across = Math.abs(delta * dist - wander);  // blocks measured across the flow
            if (across <= wide) return true;
        }
        return false;
    }

    /** Half a flow's width at a distance from the vent, blocks: narrow at the vent, three times as wide at the toe. */
    static double flowHalf(Ctx c, double dist) {
        double t = dist / c.flowReach;
        return (0.9 + 2.0 * t * t) * c.flowWidth;
    }

    /**
     * How far flow {@code i} has wandered sideways at a distance from the vent, in blocks. Growing with distance, so a
     * flow leaves the vent nearly straight and meanders lower down.
     */
    static double flowWander(Ctx c, int i, double dist) {
        double amp = 2.0 + Math.min(16.0, dist * 0.08);
        double phase = c.flowPhase[i];
        double wave = 60.0 + 30.0 * (phase / (Math.PI * 2));
        // CONE_RIVERS: long bends. At this length a strip as wide as a road turned back on itself every thirty blocks, a
        // bolt of lightning drawn on the slope.
        if (c.isle == null && ConeGround.on()) wave *= 2.7;
        return amp * (Math.sin(dist * Math.PI * 2 / wave + phase)
                + 0.35 * Math.sin(dist * Math.PI * 2 / (wave * 0.43) - phase));
    }

    /** The skin of a flow: dark, and still warm enough to show at night. */
    static BlockState flowRock() {
        return com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get()
                .defaultBlockState();
    }

    /** A flow's skin by how long ago it ran: still warm on a live volcano, cold basalt on a sleeping or dead one. */
    static BlockState flowRock(Ctx c) {
        return c.activity == VolcanoActivity.ACTIVE ? flowRock() : Blocks.BASALT.defaultBlockState();
    }

    /** The edifice rock: andesite and tuff on a stratocone, basalt on a shield, welded tuff in a caldera. */
    static BlockState coneRock(RandomSource rng, Ctx c, int gx, int y, int gz) {
        return switch (c.type) {
            case STRATOVOLCANO -> stratoRock(rng, c, gx, y, gz);
            case SHIELD -> (rng.nextInt(3) == 0 ? Blocks.SMOOTH_BASALT : Blocks.BASALT)
                    .defaultBlockState();
            // Welded ash and the rhyolite it came from, as the Yellowstone plateau is.
            case CALDERA -> (rng.nextInt(3) == 0 ? com.jeladastudios.ftsgeology.registry.ModBlocks.RHYOLITE.get() : Blocks.TUFF)
                    .defaultBlockState();
            case FISSURE -> (rng.nextInt(4) == 0 ? Blocks.SMOOTH_BASALT : Blocks.BASALT)
                    .defaultBlockState();
        };
    }

    /**
     * A stratocone by height: scoria and dark lava near the summit, andesite and tuff down the upper
     * flank, andesite, stone and gravel lower down. Tuff comes in lenses from 3D noise rather than in
     * bands on a contour, which drew stripes round the mountain.
     */
    static BlockState stratoRock(RandomSource rng, Ctx c, int gx, int y, int gz) {
        double h = (y - c.baseY) / (double) Math.max(1, c.coneHeight);
        if (h > 0.85) {
            int r = rng.nextInt(10);
            return (r < 4 ? Blocks.BLACKSTONE : r < 7 ? Blocks.BASALT : Blocks.TUFF).defaultBlockState();
        }
        double lens = com.jeladastudios.ftsgeology.util.ValueNoise.noise3D(gx, y, gz, 14.0, 5.0);
        if (lens > (h > 0.55 ? 0.30 : 0.45)) return Blocks.TUFF.defaultBlockState();
        int r = rng.nextInt(20);
        if (h > 0.55) return (r < 3 ? Blocks.STONE : Blocks.ANDESITE).defaultBlockState();
        return (r < 11 ? Blocks.ANDESITE : r < 17 ? Blocks.STONE : Blocks.GRAVEL).defaultBlockState();
    }

    /**
     * The skin of a stratocone column: grass low on the flank, where world generation's vegetation step
     * then grows trees, thinning through scree above a ragged tree line, bare rock higher up, and on a
     * medium or large cone dark tongues of old lava down the middle and upper flank.
     */
    static BlockState stratoSurface(RandomSource rng, Ctx c, int gx, int y, int gz, BlockState rock) {
        return stratoSkin(rng, c, gx, gz, (y - c.baseY) / (double) Math.max(1, c.coneHeight), rock);
    }

    /** {@link #stratoSurface} at a share {@code h} of the way up the cone: 0 at its foot, 1 at the summit. */
    static BlockState stratoSkin(RandomSource rng, Ctx c, int gx, int gz, double h, BlockState rock) {
        // An extinct cone has grown over far up its flanks, and its old flows have weathered into its soil.
        boolean extinct = c.activity == VolcanoActivity.EXTINCT;
        // A large cone reaches up through the climate: its lower half is the country round it, grown over, and the bare
        // rock only takes over higher up, through a wide ragged band of scree -- not a grey mountain from its foot.
        boolean large = c.size == VolcanoSize.LARGE;
        double line = stratoLine(c, gx, gz);
        double grassFade = large ? 0.22 : 0.14, screeFade = large ? 0.30 : 0.20;
        if (!extinct && h > line && c.size != VolcanoSize.SMALL
                && oldLava(c, gx, gz) > 0.38 - 0.12 * rng.nextDouble()) {
            int r = rng.nextInt(10);
            return (r < 5 ? Blocks.BASALT : r < 8 ? Blocks.BLACKSTONE : Blocks.SMOOTH_BASALT).defaultBlockState();
        }
        // Fine noise rather than a dice roll decides the mix, so grass and scree break up in small patches.
        double jitter = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 57, gz - 57, 4.0);
        double grass = Mth.clamp(1.0 - (h - line + 0.06) / grassFade, 0.0, 1.0);
        if (jitter < grass) {
            if (c.skinClimate != null) return ConeSkin.at(c.activity, c.skinClimate, c.skinHot, gx, gz);
            BlockState country = countryCover(c, gx, gz, h);
            if (country != null) return country;
            return c.highland ? forestFloor(rng) : Blocks.GRASS_BLOCK.defaultBlockState();
        }
        double scree = Mth.clamp(1.0 - (h - line) / screeFade, 0.0, 1.0);
        Block soil = c.highland ? Blocks.TUFF : Blocks.COARSE_DIRT;
        if (jitter < scree) {
            return (rng.nextInt(3) == 0 ? Blocks.GRAVEL : soil).defaultBlockState();
        }
        // Weathered rock and scree to the top of a dead cone, not the bare fresh rock of a live one.
        if (extinct && rng.nextBoolean()) {
            return (rng.nextBoolean() ? Blocks.GRAVEL : soil).defaultBlockState();
        }
        return rock;
    }

    /**
     * The skin of a shield column. Old flows weather to soil long before a shield stops growing, so most of
     * one is green: grass, where the vegetation step grows forest, below a ragged tree line half way up,
     * scree and weathered basalt above it, fresh basalt near the summit, and on a medium or large shield dark
     * tongues of younger lava winding down through the forest.
     */
    static BlockState shieldSurface(RandomSource rng, Ctx c, int gx, int y, int gz, BlockState rock) {
        return shieldSkin(rng, c, gx, gz, (y - c.baseY) / (double) Math.max(1, c.coneHeight), rock);
    }

    /** {@link #shieldSurface} at a share {@code h} of the way up the shield: 0 at its foot, 1 at the summit. */
    static BlockState shieldSkin(RandomSource rng, Ctx c, int gx, int gz, double h, BlockState rock) {
        // An extinct shield is forest nearly to its top, with no young lava left bare.
        boolean extinct = c.activity == VolcanoActivity.EXTINCT;
        // (Since OWNER_420 its younger lava lies in narrow flows, OldFlows, not in broad dark tongues.)
        if (!extinct && c.size != VolcanoSize.SMALL && !OldFlows.on(c) && shieldTongue(c, gx, gz) > 0.55
                && !StripEnds.beyondWater(c, gx, gz)) {
            int r = rng.nextInt(10);
            return (r < 6 ? Blocks.BASALT : r < 9 ? Blocks.SMOOTH_BASALT : Blocks.BLACKSTONE).defaultBlockState();
        }
        double line = shieldLine(c, gx, gz);
        if (h > line + 0.18) {
            int r = rng.nextInt(10);
            return (r < 5 ? Blocks.BASALT : r < 8 ? Blocks.SMOOTH_BASALT : Blocks.BLACKSTONE).defaultBlockState();
        }
        // Fine noise rather than a dice roll decides the mix, so grass and scree break up in small patches.
        double jitter = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - 97, gz + 97, 4.0);
        double grass = Mth.clamp(1.0 - (h - line + 0.06) / 0.14, 0.0, 1.0);
        if (jitter < grass) {
            if (c.skinClimate != null) return ConeSkin.at(c.activity, c.skinClimate, c.skinHot, gx, gz);
            BlockState country = countryCover(c, gx, gz, h);
            if (country != null) return country;
            return !c.highland ? Blocks.GRASS_BLOCK.defaultBlockState() : c.greenFlank ? forestFloor(rng) : highlandSkin(rng);
        }
        double scree = Mth.clamp(1.0 - (h - line) / 0.22, 0.0, 1.0);
        if (jitter < scree) {
            int r = rng.nextInt(10);
            return (r < 4 ? (c.highland ? Blocks.TUFF : Blocks.COARSE_DIRT) : r < 7 ? Blocks.SMOOTH_BASALT
                    : r < 9 ? Blocks.TUFF : Blocks.GRAVEL).defaultBlockState();
        }
        return (rng.nextInt(3) == 0 ? Blocks.SMOOTH_BASALT : Blocks.BASALT).defaultBlockState();
    }

    /**
     * What a large cone's flank wears in place of grass at a share {@code h} of the way up it, by the country it stands in
     * (VOLCANO_SKIRTS, {@link SkirtCover}); null where its own rules stand.
     */
    private static BlockState countryCover(Ctx c, int gx, int gz, double h) {
        if (c.skirt == null || !SkirtCover.on(c)) return null;
        return SkirtCover.at(c, gx, countryY(c, h), gz, 1.0, countryUp(h));
    }

    private static int countryY(Ctx c, double h) {
        return (int) Math.round(c.baseY + h * Math.max(1, c.coneHeight));
    }

    private static double countryUp(double h) {
        return 0.5 + Mth.clamp(h * 2.5, 0.0, 0.5);
    }

    /** The country's cover on a large cone's flank with its top at {@code y}, for the far view: null over its grass or where it has none. */
    static String skinCover(Ctx c, int gx, int y, int gz) {
        double h = (y - c.baseY) / (double) Math.max(1, c.coneHeight);
        return c.skirt != null && SkirtCover.on(c) && grassy(c, gx, gz, h)
                ? SkirtCover.shownAt(c, gx, countryY(c, h), gz, 1.0, countryUp(h)) : null;
    }

    /**
     * The skin of a stratocone's or a shield's flank with its top at {@code y}, for the far view: the chunks' own rule
     * ({@link #stratoSurface}, {@link #shieldSurface}), its patches by the same noise and only its dice others, thrown for
     * the column. Null for a volcano of another type, whose top is its rock.
     */
    static BlockState mapSkin(Ctx c, int gx, int y, int gz) {
        if (c.type != VolcanoType.STRATOVOLCANO && c.type != VolcanoType.SHIELD) return null;
        RandomSource rng = RandomSource.create(com.jeladastudios.ftsgeology.util.SeedHash.columnSeed(0x5F1A, gx, gz));
        BlockState rock = coneRock(rng, c, gx, y, gz);
        return c.type == VolcanoType.STRATOVOLCANO ? stratoSurface(rng, c, gx, y, gz, rock) : shieldSurface(rng, c, gx, y, gz, rock);
    }

    /** Whether a flank's skin would be grass at a share {@code h} of the way up it, as {@link #stratoSkin} and {@link #shieldSkin} have it. */
    static boolean grassy(Ctx c, int gx, int gz, double h) {
        boolean strato = c.type == VolcanoType.STRATOVOLCANO;
        int o = strato ? 57 : -97;
        double jitter = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + o, gz - o, 4.0);
        double line = strato ? stratoLine(c, gx, gz) : shieldLine(c, gx, gz);
        return jitter < Mth.clamp(1.0 - (h - line + 0.06) / (strato ? c.size == VolcanoSize.LARGE ? 0.22 : 0.14 : 0.14), 0.0, 1.0);
    }

    /**
     * A stratocone's tree line, as a share of the way up it: a large cone reaches up through the climate, so its lower
     * half is the country round it, grown over, and the bare rock only takes over higher up; a dead one has grown over
     * far up its flanks.
     */
    static double stratoLine(Ctx c, int gx, int gz) {
        boolean extinct = c.activity == VolcanoActivity.EXTINCT, large = c.size == VolcanoSize.LARGE;
        return (extinct ? 0.55 : large ? 0.45 : 0.24) + 0.10 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx, gz, 40.0);
    }

    /** A shield's tree line, as a share of the way up it: half way, higher on a dead one. */
    static double shieldLine(Ctx c, int gx, int gz) {
        return (c.activity == VolcanoActivity.EXTINCT ? 0.82 : 0.62)
                + 0.1 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 311, gz - 311, 45.0);
    }

    /** An arc stratocone's flank in the volcanic highland, below its tree line: forest floor. */
    static BlockState forestFloor(RandomSource rng) {
        // An arc's stratocone is forested to its tree line, as the Cascades and Kamchatka are: the highland round it is
        // conifer country, and the tuff and ash gravel that stood in for grass here made the whole mountain one grey
        // cone from its foot to its crater.
        int r = rng.nextInt(20);
        return (r < 12 ? Blocks.GRASS_BLOCK : r < 17 ? Blocks.PODZOL : Blocks.COARSE_DIRT).defaultBlockState();
    }

    /**
     * What a flank wears in the volcanic highland where any other volcano would grass over: the tuff, ash gravel
     * and old basalt of the plateau round it, so the mountain reads as part of its country rather than a green
     * hill set down on it.
     */
    static BlockState highlandSkin(RandomSource rng) {
        int r = rng.nextInt(10);
        return (r < 5 ? Blocks.TUFF : r < 8 ? Blocks.GRAVEL : Blocks.BASALT).defaultBlockState();
    }

    /**
     * Younger lava tongues down a shield, in -1..1: three to six round the mountain, each tens of blocks across and
     * long down the slope. Read at a position pushed about by a coarse field, so a tongue winds down the flank
     * instead of running out as a straight spoke; the idea of warping where ridge noise is read comes from
     * Tectonic's mountain ridges. Few noise cells round the circle: with seventy of them the flank was a comb of
     * evenly spaced spokes, whatever the flow count said.
     */
    static double shieldTongue(Ctx c, int gx, int gz) {
        int ox = (int) (c.phaseB * 4096), oz = (int) (c.phaseC * 4096);
        int wx = gx + (int) Math.round(24.0 * c.scale * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + ox, gz - oz, 90.0 * c.scale));
        int wz = gz + (int) Math.round(24.0 * c.scale * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - oz, gz + ox, 90.0 * c.scale));
        if (ConeGround.on()) {
            // The coarse field alone left a tongue's sides straight for hundreds of blocks and stepped where the bearing
            // was rounded: finer bends too, and the same noise read sixteen times as finely (CONE_RIVERS).
            wx += (int) Math.round(16.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + oz, gz + ox, 38.0)
                    + 6.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + oz, gz - ox, 13.0));
            wz += (int) Math.round(16.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - ox, gz - oz, 38.0)
                    + 6.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - ox, gz + oz, 13.0));
            int dx = wx - c.x, dz = wz - c.z;
            return polarNoise(Math.atan2(dz, dx), Math.sqrt((double) dx * dx + (double) dz * dz),
                    c.coneBaseR * 1.6, 16 * ((int) (c.phaseA * 4096) + 4271), 6.0 * c.scale / 16.0, 256.0);
        }
        int dx = wx - c.x, dz = wz - c.z;
        return polarNoise(Math.atan2(dz, dx), Math.sqrt((double) dx * dx + (double) dz * dz),
                c.coneBaseR * 0.1, (int) (c.phaseA * 4096) + 4271, 6.0 * c.scale, 16.0);
    }

    /**
     * Height of the foothills at this point of a big stratocone's apron: low rounded hills that are 0 at
     * both edges of the apron, so the mountain runs out into a range instead of ending on a skirt.
     */
    static double foothillHeight(Ctx c, int gx, int gz, double t) {
        if (c.type != VolcanoType.STRATOVOLCANO || c.size != VolcanoSize.LARGE) return 0.0;
        int ox = (int) (c.phaseB * 4096), oz = (int) (c.phaseC * 4096);
        double n = com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + ox, gz - oz, 60.0 * c.scale)
                + 0.4 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - oz, gz + ox, 23.0 * c.scale);
        return 14.0 * c.scale * Math.max(0.0, n) * 4.0 * t * (1.0 - t);
    }


    // === Clearing the site ================================================

    /**
     * Strips trees and ground cover from the footprint. Past the edifice more and more trees are spared,
     * whole, so the clearing frays into the forest instead of ending on a circle.
     */
    static void clearSiteRow(ServerLevel level, Ctx c, int dx) {
        int radius = c.clearReach;
        for (int dz = -radius; dz <= radius; dz++) {
            if (!stripped(c, dx, dz)) continue;
            int g = TerrainProbe.groundY(level, c.x + dx, c.z + dz);
            if (g == Integer.MIN_VALUE) continue;

            // Walk only as high as something stands in this column; a huge mushroom or a dark oak counts.
            int top = Math.min(g + 40,
                    level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                            c.x + dx, c.z + dz));
            for (int y = g + 1; y <= top; y++) {
                BlockPos p = new BlockPos(c.x + dx, y, c.z + dz);
                BlockState s = level.getBlockState(p);
                if (s.isAir()) continue;
                if (!TerrainProbe.isTreePart(s) && !TerrainProbe.isVegetation(s)) break;
                level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2);
                // A two-by-two trunk goes whole: half a dark oak's trunk left at the edge still held its crown.
                if (s.is(BlockTags.LOGS)) {
                    for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                        BlockPos q = p.relative(d);
                        if (level.getBlockState(q).is(BlockTags.LOGS)) level.setBlock(q, TfcCompat.translate(level, q, Blocks.AIR.defaultBlockState()), 2);
                    }
                }
            }
        }
    }

    /**
     * Whether the site clearing strips this column. Past the edifice more and more is spared, by the surface
     * noise rather than a per-column roll, so a tree is mostly kept or cleared whole.
     */
    static boolean stripped(Ctx c, int dx, int dz) {
        int radius = c.clearReach;
        double dist = Math.sqrt((double) dx * dx + (double) dz * dz);
        if (dist > radius) return false;
        double solid = Math.max(c.coneBaseR, c.craterR) * 0.9;
        if (dist <= solid) return true;
        double out = Mth.clamp((dist - solid) / Math.max(1.0, radius - solid), 0.0, 1.0);
        double spare = (surfaceNoise(c, c.x + dx, c.z + dz) + 1.0) / 2.0;
        return spare >= out;
    }

    /**
     * Takes the crowns the clearing cut from their trunks, in the columns it spared beside ones it stripped and just
     * past its edge. See {@link TerrainProbe#dropLooseCrowns}.
     */
    static void dropLooseCrownsRow(ServerLevel level, Ctx c, int dx) {
        int reach = c.clearReach + TerrainProbe.LEAF_REACH + 2;
        for (int dz = -reach; dz <= reach; dz++) {
            if (dx * dx + dz * dz > reach * reach || stripped(c, dx, dz) || !besideStripped(c, dx, dz)) continue;
            TerrainProbe.dropLooseCrowns(level, c.x + dx, c.z + dz);
        }
    }

    /** True when a column the clearing strips lies within a crown's reach of this one. */
    private static boolean besideStripped(Ctx c, int dx, int dz) {
        int r = TerrainProbe.LEAF_REACH;
        for (int ox = -r; ox <= r; ox++) {
            for (int oz = -r; oz <= r; oz++) {
                if (stripped(c, dx + ox, dz + oz)) return true;
            }
        }
        return false;
    }
}
