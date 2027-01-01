// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import static com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoPlan.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoSummit.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.CalderaEdifice.*;

/** The skirt round an edifice: the apron of its own debris, and a fissure's ramparts and lava ponds. Split from VolcanoEdifice. */
public final class ApronEdifice {

    private ApronEdifice() {}

    /** Skirts the edifice with its own debris, speckled towards the edge so it dissolves into the ground. */
    static void buildApronRow(ServerLevel level, Ctx c, int dx) {
        int reach = c.apronReach;
        for (int dz = -reach; dz <= reach; dz++) {
            apronColumn(level, c, c.x + dx, c.z + dz, SiteDice.of(level), false);
        }
    }

    /** One column of the apron. See {@link #coneColumn}. */
    /** How far from a lake's shore the apron's bank down to it is looked for, blocks (VALLEY_EDGES). */
    static final int LAKE_BANK_REACH = 32;

    static void apronColumn(LevelAccessor level, Ctx c, int gx, int gz, RandomSource rng,
                                    boolean worldgen) {
        apronColumn(level, c, gx, gz, rng, worldgen, Integer.MIN_VALUE);
    }

    static void apronColumn(LevelAccessor level, Ctx c, int gx, int gz, RandomSource rng,
                                    boolean worldgen, int floor) {
        int dx = gx - c.x, dz = gz - c.z;
        int reach = c.apronReach;
        double dist = apronDistance(c, dx, dz);
        if (dist > reach) return;
        double ang = Math.atan2(dz, dx);
        // The apron starts where the edifice ends at this bearing: outside a caldera's scarp, at a
        // fissure's crack, at a cone's lobed foot.
        double localInner = switch (c.type) {
            case CALDERA -> ringRadius(c, ang) + c.rimWidth;
            case FISSURE -> 0;
            default -> coneRadius(c, ang);
        };
        if (dist <= localInner) return;
        double wobble = 0.84 + 0.16 * Math.sin(3 * ang + c.phaseC);
        double edge = c.type == VolcanoType.FISSURE ? reach * wobble : localInner + c.apronLen * wobble;
        // A lost flank's debris avalanche (SECTOR_COLLAPSE) runs on past the apron's own edge.
        double[] lobe = c.breach != null ? SectorCollapse.lobe(c, gx, gz) : null;
        if ((dist > edge || localInner >= edge) && lobe == null) return;

        double t = Math.max(0.0, 1.0 - (dist - localInner) / Math.max(1.0, edge - localInner));
        // Flows carry on across the apron rather than stopping on a contour.
        // One that comes to a river, a lake or the sea ends there in a steep black front (StripEnds).
        int old = OldFlows.on(c) ? OldFlows.laid(c, gx, gz) : OldFlows.NONE;
        double left = OldFlows.on(c) ? old < 0 ? -1.0 : OldFlows.left(c, gx, gz)
                : StripEnds.left(c, ang, Math.sqrt((double) dx * dx + (double) dz * dz));
        boolean flow = left > 0.0;
        int front = StripEnds.front(left);
        double hill = foothillHeight(c, gx, gz, t);

        // A big fissure's crack and ponds stand on their own ground: towards the line the apron thins to
        // a single course of rock, so it neither buries them nor leaves a strip of grass beside them.
        double band = 1.0;
        if (hasRamparts(c)) {
            double along = dx * c.strikeX + dz * c.strikeZ;
            double across = -dx * c.strikeZ + dz * c.strikeX;
            if (Math.abs(along) <= c.fissureHalf) {
                band = Mth.clamp((Math.abs(across - fissureLateral(c, along)) - 4.0) / 8.0, 0.0, 1.0);
            }
        }
        // Starts at the seam height the flank came down to and thins with a 1.5 power.
        double u = 1.0 - t;                       // 0 at the seam, 1 at the outer edge
        // A shield's and a fissure's skirt thin faster, so the long outer edge fades into the ground.
        double fade = c.type == VolcanoType.SHIELD ? 2.5 : c.type == VolcanoType.FISSURE ? 2.2 : 1.5;
        double nativeBand = c.type == VolcanoType.SHIELD ? 0.5 : 0.3;
        int thickness = Math.max(0, (int) Math.round(seamHeight(c) * Math.pow(1.0 - u, fade) * band));
        int lift = (int) Math.round(hill);
        // The deposit lies on the apron's sheet and buries its foothills, which come back at its edge.
        int deposit = 0;
        if (lobe != null) {
            lift = (int) Math.round(hill * (1.0 - lobe[0]));
            deposit = Math.max(0, (int) lobe[1] - lift);
        }
        int top = thickness + lift + deposit;
        // Where nothing is raised any more the apron only picks the ground's material, speckled towards the
        // edge so it dissolves into the land. A raised column is never skipped, or natural ground would be
        // left sunk between its neighbours.
        if (top == 0 && !flow && rng.nextDouble() > Mth.clamp(t * 1.7, 0.0, 1.0)) return;

        // The rivers keep their channels through the old flows (relief world): a river crossing the field ran into the
        // flows' front and stopped, the rock laid over its bed.
        // Under a lake the apron runs on as a skin on its bed (LAKE_APRONS): only where water stands, below. The
        // lake's own columns only: the dry ground round it, whose nearest water is the lake's, keeps the bank's rule.
        boolean lakeBed = false;
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && worldgen) {
            var at = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(gx, gz);
            lakeBed = at.lake() && at.distance() <= at.halfWidth()
                    && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_APRONS);
            if (!lakeBed && at.distance() != Double.MAX_VALUE && !at.sunk()) {
                double off = at.distance() - at.halfWidth() - 3.0;
                if (off <= 0.0 && front == 0) return;
                off = Math.max(0.0, off);
                // A block up for a block out: a bank, not the wall of a slot.
                if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.APRON_BANKS) && top > (int) off) {
                    lift = Math.min(lift, (int) off);
                    thickness = Math.min(thickness, (int) off - lift);
                    deposit = Math.min(deposit, Math.max(0, (int) off - lift - thickness));
                    top = thickness + lift + deposit;
                    if (top == 0 && !flow) return;
                }
            }
        }
        // A bank down to a lake's shore as to a river's (VALLEY_EDGES): the nearest channel of a column on a lake's shore
        // can be a stream further off, and the deposit stood as a wall over the lake's own columns, left as they lay.
        if (!lakeBed && worldgen && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VALLEY_EDGES)) {
            double shore = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeShore(gx, gz, LAKE_BANK_REACH);
            if (shore != Double.MAX_VALUE && top > (int) shore) {
                int off = Math.max(0, (int) shore);
                lift = Math.min(lift, off);
                thickness = Math.min(thickness, off - lift);
                deposit = Math.min(deposit, Math.max(0, off - lift - thickness));
                top = thickness + lift + deposit;
                if (top == 0 && !flow) return;
            }
        }
        int ground = StepClear.bareY(level, gx, gz);
        if (ground == Integer.MIN_VALUE) return;
        // The floor given is the ground (see VolcanoEdifice.coneColumn): not the higher of it and the probe.
        if (floor != Integer.MIN_VALUE) ground = floor;
        // Checked directly: hasFluidAbove would walk the column a second time.
        int water = 0;
        while (water < 8 && !level.getBlockState(new BlockPos(gx, ground + 1 + water, gz)).getFluidState().isEmpty()) {
            water++;
        }
        // Under water the apron only carries on while the chunk generates; a live build stops at the shore.
        if (water > 0 && !worldgen) return;
        // A lake's column that holds no water is its shore: left alone, as every lake's column was.
        if (lakeBed && water == 0) return;

        if (water > 0) {
            // A thin skin down the shore instead of the edifice ending on a step into the water, never
            // built up to the surface, with black sand in the shallows near the mountain.
            int skin = Math.min(thickness, Math.max(0, water - 2));
            if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SHORE_FOOTHILLS)) {
                skin = (int) Math.round(skin * (1.0 - Mth.clamp((level.getSeaLevel() - ground - SKIN_FULL) / (double) SKIN_FADE, 0.0, 1.0)));
            }
            BlockState bed0 = level.getBlockState(new BlockPos(gx, ground, gz));
            for (int h = 0; h <= skin; h++) {
                BlockState rock = apronBody(rng, c, gx, ground + h, gz, t, h == 0 ? bed0 : null, nativeBand);
                setRock(level, new BlockPos(gx, ground + h, gz), h == skin ? seaBed(rng, gx, gz, water - skin, t, rock) : rock);
            }
            return;
        }

        // Low ground by the sea stays low, so the skirt does not end on a step where the shore meets the water.
        int aboveSea = ground - level.getSeaLevel();
        boolean shore = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SHORE_FOOTHILLS);
        // A foothill may stand no higher than half the ground's height over the sea, so it comes down to the shore.
        if (shore) {
            lift = Math.min(lift, Math.max(0, aboveSea) / 2);
            top = thickness + lift + deposit;
        }
        if (aboveSea < 3 && (lift == 0 || shore)) {
            thickness = (int) Math.round(thickness * Mth.clamp(aboveSea / 3.0, 0.0, 1.0));
            top = thickness + lift + deposit;
            if (top == 0 && !flow && rng.nextDouble() > Mth.clamp(t * 1.7, 0.0, 1.0)) return;
        }
        if (!worldgen) StepClear.clear(level, gx, ground, gz, 2);
        BlockState native0 = level.getBlockState(new BlockPos(gx, ground, gz));
        // An old flow's levee stands a block over the apron (OWNER_420), under a front the front's own height does.
        top += front > 0 ? front : OldFlows.lift(old);
        for (int h = 0; h <= top; h++) {
            int y = ground + h;
            BlockState b;
            if (front > 0) b = StripEnds.rock(gx, y, gz);
            else if (flow && h == top) b = old >= 0 ? OldFlows.rock(c, old, gx, gz) : flowRock(c);
            // The avalanche's deposit: carried rock of the old cone, its own skin on top.
            else if (deposit > 0 && h > thickness + lift) b = h == top ? SectorCollapse.depositSkin(c, gx, gz)
                    : SectorCollapse.depositRock(c, gx, y, gz);
            // A foothill is soil over rock, so the vegetation step grows grass and trees on it.
            else if (lift > 0 && h == top) b = Blocks.GRASS_BLOCK.defaultBlockState();
            else if (lift > 0 && h >= top - 2) b = Blocks.DIRT.defaultBlockState();
            else {
                // Only the surface cell may keep the native block; above it the block would float.
                b = apronBody(rng, c, gx, y, gz, t, h == 0 ? native0 : null, nativeBand);
                // The top carries on the flank's own skin, so there is no second ring at the foot, and at the sea
                // the strand.
                if (h == top && b != native0) b = shoreSkin(level, rng, gx, y, gz, apronSurface(rng, c, gx, y, gz, b));
            }
            setRock(level, new BlockPos(gx, y, gz), b);
        }
        // Only plants: a tree beside the apron still stands on real ground.
        if (worldgen) clearPlants(level, gx, ground + top, gz);
    }

    /**
     * How many blocks the apron raises a column over ground {@code ground}, for the far view's map: its debris and a
     * big cone's foothills as {@link #apronColumn} lays them, without the speckled edge, which raises nothing. 0 off the
     * apron, where the map shows water and on a river's channel through the old flows. The map had the cone and not its
     * skirt: the foothills a large cone raises the better part of a kilometre out stood thirty blocks over the far view.
     */
    static int mapRise(Ctx c, int gx, int gz, int ground, int sea) {
        int dx = gx - c.x, dz = gz - c.z;
        double dist = apronDistance(c, dx, dz);
        if (dist > c.apronReach) return 0;
        double ang = Math.atan2(dz, dx);
        double localInner = switch (c.type) {
            case CALDERA -> ringRadius(c, ang) + c.rimWidth;
            case FISSURE -> 0;
            default -> coneRadius(c, ang);
        };
        if (dist <= localInner) return 0;
        double wobble = 0.84 + 0.16 * Math.sin(3 * ang + c.phaseC);
        double edge = c.type == VolcanoType.FISSURE ? c.apronReach * wobble : localInner + c.apronLen * wobble;
        double[] lobe = c.breach != null ? SectorCollapse.lobe(c, gx, gz) : null;
        if ((dist > edge || localInner >= edge) && lobe == null) return 0;
        // Water in the map's own terms (TerrainMap.column): there the apron is a skin on the bed.
        if (ground < sea - 1) return 0;
        double bank = Double.MAX_VALUE;
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            var at = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(gx, gz);
            if (at.distance() != Double.MAX_VALUE && !at.sunk()) {
                bank = at.distance() - at.halfWidth() - 3.0;
                if (bank <= 0.0) return 0;
            }
        }
        double t = Math.max(0.0, 1.0 - (dist - localInner) / Math.max(1.0, edge - localInner));
        double band = 1.0;
        if (hasRamparts(c)) {
            double along = dx * c.strikeX + dz * c.strikeZ;
            double across = -dx * c.strikeZ + dz * c.strikeX;
            if (Math.abs(along) <= c.fissureHalf) {
                band = Mth.clamp((Math.abs(across - fissureLateral(c, along)) - 4.0) / 8.0, 0.0, 1.0);
            }
        }
        double fade = c.type == VolcanoType.SHIELD ? 2.5 : c.type == VolcanoType.FISSURE ? 2.2 : 1.5;
        int thickness = Math.max(0, (int) Math.round(seamHeight(c) * Math.pow(t, fade) * band));
        int lift = (int) Math.round(foothillHeight(c, gx, gz, t));
        // A lost flank's deposit over it (SECTOR_COLLAPSE), as apronColumn lays it.
        int deposit = 0;
        if (lobe != null) {
            lift = (int) Math.round(foothillHeight(c, gx, gz, t) * (1.0 - lobe[0]));
            deposit = Math.max(0, (int) lobe[1] - lift);
        }
        int aboveSea = ground - sea;
        boolean shore = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SHORE_FOOTHILLS);
        if (shore) lift = Math.min(lift, Math.max(0, aboveSea) / 2);
        if (aboveSea < 3 && (lift == 0 || shore)) thickness = (int) Math.round(thickness * Mth.clamp(aboveSea / 3.0, 0.0, 1.0));
        // And to a lake's shore (VALLEY_EDGES), as apronColumn does.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VALLEY_EDGES)) {
            double lakeShore = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeShore(gx, gz, LAKE_BANK_REACH);
            if (lakeShore != Double.MAX_VALUE) bank = Math.min(bank, Math.max(0.0, lakeShore));
            if (bank <= 0.0) return 0;
        }
        // As the ground has it (apronColumn): the far view keeps to the bank too.
        if ((com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.APRON_BANKS)
                || bank != Double.MAX_VALUE && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VALLEY_EDGES)) && thickness + lift + deposit > (int) bank) {
            lift = Math.min(lift, (int) bank);
            thickness = Math.min(thickness, (int) bank - lift);
            deposit = Math.min(deposit, Math.max(0, (int) bank - lift - thickness));
        }
        return thickness + lift + deposit;
    }

    /** How gently a river's bank and a lake's shore climb into the skirt, blocks a block out. */
    private static final double BANK_RISE = 0.6;

    /** How far off its bank a river still holds the skirt down, blocks: inside the distance the network answers for. */
    private static final double RIVER_HOLDS = 40.0;

    /**
     * The most a skirt may rise {@code bank} blocks from a bank or a shore that holds it down for {@code holds} blocks
     * out: at the bank's own slope beside it, and without limit where the hold ends. Held at one slope all the way, a
     * high skirt broke off in a scarp where the river was lost to sight.
     */
    static double bankMost(double bank, double holds) {
        if (bank >= holds) return Double.MAX_VALUE;
        double u = Math.max(0.0, bank) / holds;
        return Math.max(0.0, bank) * BANK_RISE / (1.0 - u * u);
    }
    /** How far up the cone, as a share of its height, a skirt's own skin is taken from at the most: under any tree line. */
    private static final double SKIRT_SKIN = 0.2;
    /** Over what share of the skirt's way in from its outer edge its foothills come in. */
    private static final double HILLS_IN = 0.35;

    /**
     * How far a large cone's skirt (VOLCANO_SKIRTS) stands over the ground {@code ground} at a column, to a fraction of a
     * block: its debris, its foothills and a lost flank's deposit in one sum, thinning softly to nothing at its outer
     * edge, at the rivers' banks, at a lake's shore and at the sea. Rounded each by itself, they ended the skirt in a
     * step of one or two blocks, and the half steps, laid by the whole number, saw no slope in it. 0 where it raises
     * nothing, NaN in a river's channel or a lake, which it leaves alone. The chunks, the half steps and the far view ask
     * this one answer.
     */
    static double skirtRise(Ctx c, int gx, int gz, double ground, int sea) {
        int dx = gx - c.x, dz = gz - c.z;
        double dist = Math.sqrt((double) dx * dx + (double) dz * dz);
        if (dist > c.apronReach) return 0.0;
        double ang = Math.atan2(dz, dx), inner = coneRadius(c, ang);
        if (dist <= inner) return 0.0;
        double edge = inner + c.apronLen * (0.84 + 0.16 * Math.sin(3 * ang + c.phaseC));
        double[] lobe = c.breach != null ? SectorCollapse.lobeLevel(c, gx, gz) : null;
        if ((dist > edge || inner >= edge) && lobe == null) return 0.0;
        double most = Double.MAX_VALUE;
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            var at = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(gx, gz);
            if (at.distance() != Double.MAX_VALUE && !at.sunk()) {
                double bank = at.distance() - at.halfWidth() - 3.0;
                if (bank <= 0.0) return Double.NaN;
                // Never further out than the network looks: a wide river is lost to sight nearer its bank.
                most = bankMost(bank, Math.min(RIVER_HOLDS, com.jeladastudios.ftsgeology.hydrology.RiverNetwork.sees() - at.halfWidth() - 4.0));
            }
            double shore = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeShore(gx, gz, LAKE_BANK_REACH);
            if (shore != Double.MAX_VALUE) most = Math.min(most, bankMost(shore, LAKE_BANK_REACH));
            if (most <= 0.0) return 0.0;
        }
        double t = Math.max(0.0, 1.0 - (dist - inner) / Math.max(1.0, edge - inner));
        return skirtHeight(seamHeight(c), c.type == VolcanoType.SHIELD, t, foothillHeight(c, gx, gz, t),
                lobe == null ? 0.0 : lobe[0], lobe == null ? 0.0 : lobe[1], ground - sea, most);
    }

    /**
     * The sum of a skirt's parts: {@code seam} its height at the cone's foot, {@code t} 1 at the foot and 0 at the outer
     * edge, {@code hill} the foothills there, {@code share} and {@code deposit} a lost flank's lobe, {@code over} the
     * ground's height over the sea and {@code most} what the nearest river's bank or lake's shore allows ({@link #bankMost}).
     */
    static double skirtHeight(double seam, boolean shield, double t, double hill, double share, double deposit, double over, double most) {
        double in = Mth.clamp(t / HILLS_IN, 0.0, 1.0);
        double lift = hill * in * in * (3.0 - 2.0 * in) * (1.0 - share);
        lift = Math.min(lift, Math.max(0.0, over) * 0.5);
        double sheet = seam * Math.pow(t, shield ? 2.5 : 1.5) * Mth.clamp(over / 3.0, 0.0, 1.0);
        double rise = sheet + lift + Math.max(0.0, deposit - lift) * Mth.clamp(over / 3.0, 0.0, 1.0);
        // Up to a line climbing from the bank, and round into it: no brink where the one takes over from the other.
        if (most == Double.MAX_VALUE) return rise;
        return rise <= 0.0 || most <= 0.0 ? 0.0 : rise * most / Math.pow(Math.pow(rise, 4) + Math.pow(most, 4), 0.25);
    }

    /** What a skirt raised {@code rise} blocks wears at its top block {@code y} by the country it lies in; null where its own rules stand. */
    static BlockState skirtCover(Ctx c, int gx, int y, int gz, double rise, int sea) {
        double loose = skirtLoose(rise);
        return SkirtCover.at(c, gx, y, gz, loose, 0.5 * loose);
    }

    /** The same cover for the far view, by name ({@link SkirtCover#shownAt}). */
    static String skirtShown(Ctx c, int gx, int y, int gz, double rise) {
        double loose = skirtLoose(rise);
        return SkirtCover.shownAt(c, gx, y, gz, loose, 0.5 * loose);
    }

    private static double skirtLoose(double rise) {
        return Mth.clamp((rise - 0.5) / 3.0, 0.0, 1.0);
    }

    /**
     * One column of a large cone's skirt while its chunk is generated (VOLCANO_SKIRTS): raised by {@link #skirtRise}, its
     * top the country's own cover on a soil, the mountain's rock under that, and the old surface below turned to rock
     * ({@link SkirtCover#bury}). Where it raises nothing the ground is left as it lies. False where the column lies under
     * water: the skin on a lake's or the sea's bed is laid as ever.
     */
    static boolean skirtColumn(LevelAccessor level, Ctx c, int gx, int gz, RandomSource rng, int floor, double exact) {
        int dx = gx - c.x, dz = gz - c.z;
        double dist = Math.sqrt((double) dx * dx + (double) dz * dz);
        if (dist > c.apronReach) return true;
        double ang = Math.atan2(dz, dx);
        if (dist <= coneRadius(c, ang)) return true;
        int probe = StepClear.bareY(level, gx, gz);
        if (probe == Integer.MIN_VALUE) return true;
        int ground = floor != Integer.MIN_VALUE ? floor : probe;
        if (!level.getBlockState(new BlockPos(gx, ground + 1, gz)).getFluidState().isEmpty()) return false;
        int sea = level.getSeaLevel();
        double at = Double.isNaN(exact) || (int) Math.floor(exact) != ground ? ground + 0.5 : exact;
        double rise = skirtRise(c, gx, gz, at, sea);
        int old = OldFlows.on(c) ? OldFlows.laid(c, gx, gz) : OldFlows.NONE;
        double left = OldFlows.on(c) ? old < 0 ? -1.0 : OldFlows.left(c, gx, gz) : StripEnds.left(c, ang, dist);
        boolean flow = left > 0.0;
        int front = StripEnds.front(left);
        // A river's channel and a lake's own columns keep what they have, but for a flow's front standing into the water.
        if (Double.isNaN(rise)) {
            if (front == 0) return true;
            rise = 0.0;
        }
        int top = (int) Math.floor(at + rise), raised = top - ground;
        if (raised <= 0 && !flow) return true;
        double[] lobe = c.breach != null ? SectorCollapse.lobeLevel(c, gx, gz) : null;
        // How much of the top is a lost flank's deposit: what the lobe adds over the skirt without it.
        int deposit = lobe == null || raised <= 0 ? 0 : (int) Math.round(rise * Mth.clamp(lobe[0], 0.0, 1.0));
        BlockState cover = null;
        if (raised > 0 && !flow) {
            cover = skirtCover(c, gx, top, gz, rise, sea);
            if (deposit > 0) {
                BlockState debris = SectorCollapse.depositSkin(c, gx, gz);
                if (cover == null || !debris.is(net.minecraft.tags.BlockTags.DIRT)) cover = debris;
            } else if (cover == null) {
                // The flank's own skin low on it, however high the country stands the skirt is laid on.
                int low = Math.min(top, c.baseY + (int) (SKIRT_SKIN * c.coneHeight));
                cover = apronSurface(rng, c, gx, low, gz, coneRock(rng, c, gx, top, gz));
            }
            cover = shoreSkin(level, rng, gx, top, gz, cover);
        }
        int crest = top + (front > 0 ? front : flow ? OldFlows.lift(old) : 0);
        for (int y = ground + 1; y <= crest; y++) {
            BlockState b;
            if (front > 0) b = StripEnds.rock(gx, y, gz);
            else if (flow && y == crest) b = old >= 0 ? OldFlows.rock(c, old, gx, gz) : flowRock(c);
            else if (!flow && y == top) b = cover;
            else {
                b = cover == null ? null : SkirtCover.soil(c, cover, gx, y, gz, top - y);
                if (b == null) b = y > top - deposit ? SectorCollapse.depositRock(c, gx, y, gz) : coneRock(rng, c, gx, y, gz);
            }
            setRock(level, new BlockPos(gx, y, gz), b);
        }
        // A flow on ground the skirt does not raise lies in it, as a skin.
        if (crest == ground) setRock(level, new BlockPos(gx, ground, gz), old >= 0 ? OldFlows.rock(c, old, gx, gz) : flowRock(c));
        // By what the skirt raises, to a fraction of a block; a flow's front stands on it in whole ones.
        else SkirtCover.bury(level, gx, at, gz, rise + crest - top);
        clearPlants(level, gx, crest, gz);
        return true;
    }

    /** How deep under the sea the skirt's skin lies whole, in blocks, and over how much further it thins to nothing. */
    private static final int SKIN_FULL = 6, SKIN_FADE = 10;

    /** Apron distance. A big fissure spreads along its crack, so its field is an ellipse three times as long as wide. */
    static double apronDistance(Ctx c, int dx, int dz) {
        if (!hasRamparts(c)) return Math.sqrt((double) dx * dx + (double) dz * dz);
        double along = dx * c.strikeX + dz * c.strikeZ;
        double across = -dx * c.strikeZ + dz * c.strikeX;
        return Math.hypot(along, across * 3.0);
    }

    static boolean hasRamparts(Ctx c) {
        return c.type == VolcanoType.FISSURE && c.size != VolcanoSize.SMALL;
    }

    /**
     * Where the ponds along a big fissure's line begin. Past the eruption's cooling sweep, which reaches
     * 20 + magnitude blocks from the summit and would drain lava resting on rock the volcano laid.
     */
    static final int POND_START = POND_SEGMENT + 16;

    /**
     * Sideways offset of a big fissure's line at a distance along its strike: a slow wander of 12 to 20
     * blocks, plus short en-echelon steps whose lengths come from noise, so no stretch of it repeats.
     */
    static double fissureLateral(Ctx c, double along) {
        int a = (int) Math.round(along);
        int ox = (int) (c.phaseA * 4096), oz = (int) (c.phaseB * 4096);
        double amp = 12.0 + 8.0 * (c.phaseC / (Math.PI * 2));
        double wander = amp * com.jeladastudios.ftsgeology.util.ValueNoise.noise(a + ox, oz, 70.0);
        double step = com.jeladastudios.ftsgeology.util.ValueNoise.noise(a + oz, ox, 13.0) >= 0 ? 1.5 : -1.5;
        return wander + step;
    }

    /** A big fissure's line outside its central ponds: ponds strung along it, a crusted crack between low ramparts. */
    static void fissureRampartColumn(WorldGenLevel level, Ctx c, int gx, int gz, boolean worldgen) {
        int dx = gx - c.x, dz = gz - c.z;
        double along = dx * c.strikeX + dz * c.strikeZ;
        double out = Math.abs(along);
        if (out > c.fissureHalf || out < POND_SEGMENT) return;
        double across = -dx * c.strikeZ + dz * c.strikeX;
        double off = Math.abs(across - fissureLateral(c, along));
        if (off > 6.0) return;
        // Dies away over the last quarter towards each tip.
        double tip = Mth.clamp((1.0 - out / c.fissureHalf) * 4.0, 0.0, 1.0);
        if (tip <= 0.0) return;
        if (pondColumn(level, c, gx, gz, along, across)) return;
        if (off > 3.5) return;

        int ground = StepClear.bareY(level, gx, gz);
        if (ground == Integer.MIN_VALUE) return;
        if (!level.getBlockState(new BlockPos(gx, ground + 1, gz)).getFluidState().isEmpty()) return;
        StepClear.off(level, gx, ground, gz);
        if (off < 0.9) {
            // The crack: its top course gone and freshly skinned lava glowing one block down.
            TerrainProbe.clearVegetation(level, gx, ground, gz, 2);
            clearNatural(level, new BlockPos(gx, ground, gz));
            setRock(level, new BlockPos(gx, ground - 1, gz), flowRock(c));
            return;
        }
        int lift = (int) Math.round((off < 2.25 ? 3.0 : 1.5) * tip);
        if (lift < 1) return;
        if (!worldgen) TerrainProbe.clearVegetation(level, gx, ground, gz, 3);
        for (int h = 1; h <= lift; h++) {
            boolean dark = h == lift && Math.floorMod(gx * 31 + gz, 5) == 0;
            setRock(level, new BlockPos(gx, ground + h, gz),
                    (dark ? Blocks.BLACKSTONE : Blocks.BASALT).defaultBlockState());
        }
        if (worldgen) clearPlants(level, gx, ground + lift, gz);
    }

    /**
     * The plants of the old ground off a column laid during generation. The crown of a tree on the neighbouring chunk's
     * finished ground stays (STANDING_CROWNS), as it does over the cone itself ({@link VolcanoEdifice#clearCover}).
     */
    private static void clearPlants(LevelAccessor level, int gx, int top, int gz) {
        if (WorldgenRevision.has(WorldgenRevision.STANDING_CROWNS)) TerrainProbe.clearGroundCover(level, gx, top, gz, 2);
        else TerrainProbe.clearVegetation(level, gx, top, gz, 2);
    }

    /**
     * One column of a lava pond on a big fissure's line, if it falls in one; the pond then owns the column.
     * Ponds sit 16 to 24 blocks apart along the whole line, and each holds its lava at a level read from
     * the generator's own terrain, so every chunk a pond crosses agrees on it and the lava stays walled in.
     */
    static boolean pondColumn(WorldGenLevel level, Ctx c, int gx, int gz, double along, double across) {
        // A dead fissure's ponds froze long ago; its line is only crack and ramparts.
        if (c.activity == VolcanoActivity.EXTINCT) return false;
        int side = along < 0 ? -1 : 1;
        long key = Double.doubleToLongBits(c.phaseA) * 31 + Double.doubleToLongBits(c.phaseB);
        int k = 0;
        for (double a = POND_START; a <= c.fissureHalf - 12; k++) {
            final double ap = side * a;
            double da = along - ap;
            if (Math.abs(da) <= 4.0) {
                double dl = across - fissureLateral(c, ap);
                if ((da / 4.0) * (da / 4.0) + (dl / 2.8) * (dl / 2.8) <= 1.0) {
                    int h = c.pondLevels.computeIfAbsent((int) Math.round(ap), i -> pondLevel(level, c, ap));
                    if (h == Integer.MIN_VALUE) return false;
                    boolean lava = (da / 2.5) * (da / 2.5) + (dl / 1.3) * (dl / 1.3) <= 1.0;
                    if (lava) {
                        // Recessed into the ground on a basalt floor, open to the sky.
                        setRock(level, new BlockPos(gx, h - 1, gz), Blocks.BASALT.defaultBlockState());
                        setRock(level, new BlockPos(gx, h, gz), Blocks.LAVA.defaultBlockState());
                        for (int y = h + 1; y <= h + 4; y++) clearNatural(level, new BlockPos(gx, y, gz));
                    } else {
                        // The spatter rim: solid from under the lava to one above it, filled down to the
                        // column's own ground so it never floats.
                        int ground = StepClear.bare(level, gx, gz);
                        int from = ground == Integer.MIN_VALUE ? h - 1 : Math.min(h - 1, ground + 1);
                        for (int y = from; y <= h + 1; y++) {
                            setRock(level, new BlockPos(gx, y, gz), Blocks.BASALT.defaultBlockState());
                        }
                    }
                    return true;
                }
            }
            a += 16 + (int) (8 * com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                    com.jeladastudios.ftsgeology.util.SeedHash.hash(key, k, side, 0xF0DL)));
        }
        return false;
    }

    /**
     * The Y a pond at this point of a big fissure's line holds its lava at: the generator's surface there,
     * or {@link Integer#MIN_VALUE} where five probes across the pond are not level, or it would be in water.
     */
    static int pondLevel(WorldGenLevel level, Ctx c, double ap) {
        ServerLevel model = level.getLevel();
        net.minecraft.world.level.chunk.ChunkGenerator gen = model.getChunkSource().getGenerator();
        net.minecraft.world.level.levelgen.RandomState rs = model.getChunkSource().randomState();
        double lp = fissureLateral(c, ap);
        final double[][] probes = { {0, 0}, {4, 0}, {-4, 0}, {0, 3}, {0, -3} };
        int h = Integer.MIN_VALUE;
        for (double[] p : probes) {
            double a = ap + p[0], l = lp + p[1];
            int x = c.x + (int) Math.round(c.strikeX * a - c.strikeZ * l);
            int z = c.z + (int) Math.round(c.strikeZ * a + c.strikeX * l);
            int floor = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, model, rs) - 1;
            int surface = gen.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, model, rs) - 1;
            if (surface > floor) return Integer.MIN_VALUE;
            if (h == Integer.MIN_VALUE) h = floor;
            else if (Math.abs(floor - h) > 1) return Integer.MIN_VALUE;
        }
        return h <= gen.getSeaLevel() + 1 ? Integer.MIN_VALUE : h;
    }

    /**
     * Apron rock: the edifice's own palette, so the skirt carries on from the flank, with native ground
     * mixed in at the very edge so it fades out. A fissure's field keeps its basalt, see {@link #apronRock}.
     *
     * @param t       1 at the apron's inner edge, 0 at its outer edge
     * @param native0    the surface block here, or null above the surface where it must not be reused
     * @param nativeBand the outer share of the apron, by {@code t}, where the native block mixes in
     */
    static BlockState apronBody(RandomSource rng, Ctx c, int gx, int y, int gz, double t,
                                BlockState native0, double nativeBand) {
        if (c.type == VolcanoType.FISSURE) return apronRock(rng, t, native0, nativeBand);
        if (native0 != null && t < nativeBand && rng.nextDouble() > t / nativeBand * 0.7 + 0.3) return native0;
        return coneRock(rng, c, gx, y, gz);
    }

    /** The top of an apron column, continuing the edifice's own skin down past its foot. */
    static BlockState apronSurface(RandomSource rng, Ctx c, int gx, int y, int gz, BlockState rock) {
        return switch (c.type) {
            case STRATOVOLCANO -> stratoSurface(rng, c, gx, y, gz, rock);
            case SHIELD -> shieldSurface(rng, c, gx, y, gz, rock);
            case CALDERA -> calderaSurface(rng, gx, gz, rock);
            case FISSURE -> com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() ? fissureFlows(c, gx, gz, rock) : rock;
        };
    }

    /**
     * A fissure's old flows; under VOLC_FIELDS a small or medium one's grass and moss patches ask {@link ConeSkin}
     * instead, so a live fissure in a dry or hot basin is not ringed with green.
     */
    static BlockState fissureFlows(Ctx c, int gx, int gz, BlockState rock) {
        BlockState b = oldFlows(gx, gz, rock);
        if (c.skinClimate != null && (b.is(Blocks.GRASS_BLOCK) || b.is(Blocks.MOSS_BLOCK))) {
            return ConeSkin.at(c.activity, c.skinClimate, c.skinHot, gx, gz);
        }
        return b;
    }

    /**
     * A fissure's field of old flows (relief world): the lava of eruptions long past, grown over in patches -- moss and
     * grass where soil has gathered in its hollows, ash and cinder between, the rock showing through. Bare from edge to
     * edge, a field a hundred and fifty blocks across read as one sheet of fresh rock. A live eruption's own flows are
     * laid fresh (see flowRock).
     */
    static BlockState oldFlows(int gx, int gz, BlockState rock) {
        double n = com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 3011, gz - 787, 11.0)
                + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - 191, gz + 4403, 4.0);
        if (n > 0.35) return Blocks.GRASS_BLOCK.defaultBlockState();
        if (n > 0.15) return Blocks.MOSS_BLOCK.defaultBlockState();
        if (n > -0.05) return Blocks.COARSE_DIRT.defaultBlockState();
        if (n > -0.25) return Blocks.TUFF.defaultBlockState();
        return rock;
    }

    /** A fissure's apron: basalt more likely near the crack, tephra towards the edge, native ground at the very edge. */
    static BlockState apronRock(RandomSource rng, double t, BlockState native0, double nativeBand) {
        double r = rng.nextDouble();

        // A share of the outermost cells keep the native block.
        if (native0 != null && t < nativeBand && r > t / nativeBand * 0.7 + 0.3) return native0;

        // Basalt dominates near the cone, tephra at the rim; both are present throughout.
        double basalt = Mth.clamp(t * 1.15, 0.0, 1.0);
        if (rng.nextDouble() < basalt) {
            return (rng.nextInt(4) == 0 ? Blocks.SMOOTH_BASALT : Blocks.BASALT)
                    .defaultBlockState();
        }
        return (rng.nextInt(3) == 0 ? Blocks.GRAVEL : Blocks.TUFF).defaultBlockState();
    }
}
