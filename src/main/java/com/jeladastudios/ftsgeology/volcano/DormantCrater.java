// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.SnowCover;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;

/**
 * How a dormant stratovolcano's crater looks: cold. It was carved as a live one, its walls set with magma, and only the
 * lava was taken away, so it read as an active volcano with its lake gone. Lava now means active and water and green mean
 * extinct; here, dark rock and old oxidised scoria in streaks down the wall, ash or snow on the floor by its height, and
 * bare, sulphur-crusted ground round the fumaroles. The rock goes by noise of the place: a roll per block is the speckle
 * this was written to be rid of.
 */
final class DormantCrater {

    private DormantCrater() {}

    /** How far past the crater's radius it is gone over, how far down each column, and how far round a fumarole is bare. */
    private static final double REACH = 1.3;
    private static final int DOWN = 16, BARE = 3;

    /**
     * Whether a crater is gone over as a cold one: a sleeping stratovolcano's funnel (DORMANT_CRATERS), and since
     * CRATER_LAKES a sleeping large shield's or caldera's drained pit ({@link #pitDepth}), which had only a level disc of
     * crust before.
     */
    static boolean applies(Ctx c) {
        if (c.activity != VolcanoActivity.DORMANT || !WorldgenRevision.has(WorldgenRevision.DORMANT_CRATERS)) return false;
        return funnel(c) || pitDepth(c) > 0;
    }

    /** Whether its inside is shaped as well: rises and talus on the crust, its walls roughened, a field of fumaroles (CRATER_DOMES). */
    static boolean shaped(Ctx c) {
        return applies(c) && WorldgenRevision.has(WorldgenRevision.CRATER_DOMES);
    }

    /** A stratovolcano's funnel, the crater this was first written for. */
    private static boolean funnel(Ctx c) {
        return c.type.summitStyle() == VolcanoType.SummitStyle.FUNNEL_PIT;
    }

    /** A caldera's pool, by its ring fault rather than in the caldera's middle. */
    private static boolean caldera(Ctx c) {
        return c.type.summitStyle() == VolcanoType.SummitStyle.COLLAPSE_FLOOR;
    }

    /**
     * How far a sleeping large shield's lava lake or caldera's pool has drained down into a pit under where it stood
     * (CRATER_LAKES), blocks; 0 for every other crater. Its crust, its vent and the core under that all stand that much
     * lower, so the core's seal is still the crust and opens as it did, and nothing is cut out from under the vent.
     */
    static int pitDepth(Ctx c) {
        // On land only: an island's summit and a flooded caldera are built by the ocean's own steps, the sea round them.
        if (c.activity != VolcanoActivity.DORMANT || c.size != VolcanoSize.LARGE || c.isle != null) return 0;
        VolcanoType.SummitStyle style = c.type.summitStyle();
        boolean pit = style == VolcanoType.SummitStyle.LAVA_LAKE || style == VolcanoType.SummitStyle.COLLAPSE_FLOOR && c.lakeR > 0;
        if (!pit || !WorldgenRevision.has(WorldgenRevision.DORMANT_CRATERS) || !WorldgenRevision.has(WorldgenRevision.CRATER_LAKES)) return 0;
        return CraterFloor.pitDepth(c.x, c.z);
    }

    /**
     * Whether the half steps on a volcano's flank come up to its crater (CRATER_STEPS): a large shield, whose summit's work
     * ends a few blocks out from its lava lake, or from the pit that lake drained into; a dead one has none at all. Its
     * crater's radius says little of that: on a big shield a third of it is a ring some twenty blocks wide.
     */
    static boolean stepped(Ctx c) {
        return c.type.summitStyle() == VolcanoType.SummitStyle.LAVA_LAKE && c.size == VolcanoSize.LARGE && c.breach == null && c.isle == null
                && WorldgenRevision.has(WorldgenRevision.CRATER_STEPS);
    }

    /**
     * Whether a column, from the middle, is one the summit's work goes over on a crater {@link #stepped}: its lake or pit
     * and the wall round it, and past that the columns raised, cut down or cut back to the slope over the lake ({@link #roughRow}).
     */
    static boolean worked(Ctx c, int dx, int dz) {
        // Past the longest lobe of any crater, wall and all: nothing is.
        double far = VolcanoSummit.sweptR(c) + PIT_WALL + 3.0;
        if ((double) dx * dx + (double) dz * dz > far * far) return false;
        CraterFloor.Shape s = shape(c);
        double wall = wallR(c, s, dx, dz);
        if (dx * dx + dz * dz <= wall * wall) return true;
        if (!shaped(c) || Math.max(Math.abs(dx), Math.abs(dz)) > roughReach(c)) return false;
        int cap = CraterFloor.cap(s, dx, dz);
        return CraterFloor.rough(s, dx, dz, wall) != 0 || cap != Integer.MAX_VALUE && cap < rimY(c) + 2 - floorY(c);
    }

    /** The middle of the crater's floor: the volcano's own, or a caldera's pool's. */
    static int centreX(Ctx c) {
        return caldera(c) ? (int) Math.round(c.lakeX) : c.x;
    }

    static int centreZ(Ctx c) {
        return caldera(c) ? (int) Math.round(c.lakeZ) : c.z;
    }

    /** The level of the crust: the funnel's floor, or a pit's. */
    static int floorY(Ctx c) {
        if (funnel(c)) return c.summitY - VolcanoSummit.funnelDepth(c);
        return rimY(c) - 1 - pitDepth(c);
    }

    /** The level the crater opens at: the summit, or a caldera's floor round its pool. */
    static int rimY(Ctx c) {
        return caldera(c) ? c.calderaFloorY : c.summitY;
    }

    static CraterFloor.Shape shape(Ctx c) {
        if (funnel(c)) return CraterFloor.of(c.x, c.z, VolcanoSummit.funnelPoolR(c), VolcanoSummit.funnelDepth(c));
        int depth = pitDepth(c) + 1;
        if (caldera(c)) return CraterFloor.ring(centreX(c), centreZ(c), c.lakeR, depth);
        return CraterFloor.lobed(c.x, c.z, c.craterR, VolcanoSummit.LAKE_LOBE_2, c.phaseA, VolcanoSummit.LAKE_LOBE_5, c.phaseC, depth);
    }

    /** How wide a band round a pit's floor is its wall, gone over with the floor, blocks. */
    static final double PIT_WALL = 4.0;

    /**
     * How far out the crater's wall is reckoned to reach at a column: a funnel's rim, or a pit's floor and its wall's
     * band, following the floor's own lobes.
     */
    private static double wallR(Ctx c, CraterFloor.Shape s, int dx, int dz) {
        return funnel(c) ? c.craterR * 1.18 : s.edgeAt(dx, dz) + PIT_WALL;
    }

    /** A column a tree stands on: left as it is, or its trunk would be left standing on nothing. */
    private static boolean wooded(ServerLevel level, int x, int y, int z) {
        BlockState over = level.getBlockState(new BlockPos(x, y + 1, z));
        return com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isTreePart(over);
    }

    /**
     * One cell of a sleeping caldera's crusted pool sunk into its pit (CRATER_LAKES): cut out from the crust down, and a
     * new crust laid at the pit's floor on basalt. The new cell is the one listed for the seal.
     */
    static BlockPos sink(ServerLevel level, BlockPos crust, int pit) {
        for (int y = crust.getY() + 1; y > crust.getY() - pit; y--) {
            VolcanoSummit.clearNatural(level, new BlockPos(crust.getX(), y, crust.getZ()));
        }
        BlockPos floor = crust.below(pit);
        VolcanoSummit.setRock(level, floor, Blocks.BLACKSTONE.defaultBlockState());
        VolcanoSummit.setRock(level, floor.below(), Blocks.BASALT.defaultBlockState());
        return floor;
    }

    /**
     * The rest of a sleeping caldera's pit (CRATER_LAKES), once its crust is sunk: the ring of shore round the crust cut
     * down level with it, and the wall round that made solid from under the floor to the caldera's own floor, so the
     * lake that comes back when it wakes has rock on every side.
     */
    static void wallPit(ServerLevel level, Ctx c, int pit) {
        int floorY = c.calderaFloorY - 1 - pit, top = c.calderaFloorY;
        int r = (int) Math.ceil(c.lakeR + 2.5);
        int lx = (int) Math.round(c.lakeX), lz = (int) Math.round(c.lakeZ);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int x = lx + dx, z = lz + dz;
                if (CalderaEdifice.inLake(c, x, z)) continue;
                double d = Math.hypot(x - c.lakeX, z - c.lakeZ);
                if (d > c.lakeR + 2.5) continue;
                if (d <= c.lakeR + 1.0) {
                    // The shore: open from the floor up, and what grew on it goes with it.
                    for (int y = top + 12; y > floorY; y--) {
                        BlockState s = level.getBlockState(m.set(x, y, z));
                        if (y > top && !(com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isTreePart(s)
                                || com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isVegetation(s) || s.is(Blocks.SNOW))) continue;
                        VolcanoSummit.clearNatural(level, m.immutable());
                    }
                    VolcanoSummit.setRock(level, new BlockPos(x, floorY, z), Blocks.BASALT.defaultBlockState());
                    if (level.getBlockState(m.set(x, floorY - 1, z)).isAir()) VolcanoSummit.setRock(level, m.immutable(), Blocks.BASALT.defaultBlockState());
                    continue;
                }
                // The wall: nothing open in it between the pit's floor and the caldera's.
                for (int y = floorY - 1; y < top; y++) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (s.isAir() || !s.getFluidState().isEmpty() && !s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) {
                        VolcanoSummit.setRock(level, m.immutable(), Blocks.BASALT.defaultBlockState());
                    }
                }
            }
        }
    }

    /**
     * One row of what stands on the crusted lake, {@code dx} from its middle: laid on the crust, into air only, so the
     * wall's own steps stay where they reach in over the shore. Run after the crater is sealed and before it is gone over.
     */
    static void shapeRow(ServerLevel level, Ctx c, int dx) {
        if (!shaped(c)) return;
        CraterFloor.Shape s = shape(c);
        int r = shapeReach(c), floorY = floorY(c);
        if (Math.abs(dx) > r) return;
        boolean cold = cold(level, c, floorY);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dz = -r; dz <= r; dz++) {
            int x = centreX(c) + dx, z = centreZ(c) + dz;
            if (!CraterFloor.inLake(s, dx, dz)) {
                // Past the foot of the crater's own wall lies the mountain's flank: nothing falls there.
                if (!CraterFloor.atFoot(s, dx, dz)) continue;
                // Where the funnel's lowest step lobes out past the lake's shore it was cut a block under the floor, a
                // moat at the wall's foot: filled level with fallen rock.
                if (level.getBlockState(m.set(x, floorY, z)).isAir() && !level.getBlockState(m.set(x, floorY - 1, z)).isAir()
                        && level.getBlockState(m.set(x, floorY + 1, z)).isAir()) {
                    VolcanoSummit.setRock(level, m.set(x, floorY, z).immutable(), talusRock(m, true, cold));
                }
                // And banked up against the wall behind it (CraterFloor.apron), on the pit's own floor only.
                int apron = CraterFloor.apron(s, dx, dz);
                if (apron > 0 && !level.getBlockState(m.set(x, floorY, z)).isAir()) {
                    for (int k = 1; k <= apron; k++) {
                        if (!level.getBlockState(m.set(x, floorY + k, z)).isAir()) break;
                        VolcanoSummit.setRock(level, m.immutable(), talusRock(m, k == apron, cold));
                    }
                }
                continue;
            }
            int rise = CraterFloor.rise(s, dx, dz);
            if (rise <= 0) continue;
            if (level.getBlockState(m.set(x, floorY, z)).isAir()) continue;
            // Over the vent the plug is the first block already.
            for (int k = dx == 0 && dz == 0 ? 2 : 1; k <= rise; k++) {
                if (!level.getBlockState(m.set(x, floorY + k, z)).isAir()) break;
                VolcanoSummit.setRock(level, m.immutable(), floorState(s, m, dx, dz, k == rise, cold, floorY));
            }
        }
        c.craterRise = s.highest();
    }

    /** How far from the crater's middle its floor is shaped: the lake, its shore, and the lobes of the funnel's lowest step. */
    static int shapeReach(Ctx c) {
        if (!funnel(c)) return (int) Math.ceil(shape(c).reach()) + 2;
        return (int) Math.ceil((VolcanoSummit.funnelPoolR(c) + 1) * 1.18) + 2;
    }

    /** The most fumaroles a crater's field holds, and how near two may stand. */
    private static final int FIELD_MOST = 7, FIELD_APART = 2;

    /**
     * One row of the crater's wall roughened, {@code dx} from its middle: each column raised or cut down a block or two
     * by the place (CraterFloor.rough), so the funnel's even rings come down as a broken slope. Run after the crater is
     * sealed and before its floor is shaped and its rock gone over.
     */
    static void roughRow(ServerLevel level, Ctx c, int dx) {
        if (!shaped(c)) return;
        CraterFloor.Shape s = shape(c);
        int r = roughReach(c), floorY = floorY(c), rimY = rimY(c);
        if (Math.abs(dx) > r) return;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dz = -r; dz <= r; dz++) {
            int by = CraterFloor.rough(s, dx, dz, wallR(c, s, dx, dz)), cap = CraterFloor.cap(s, dx, dz);
            // Nothing asked of a column neither roughened nor near enough the lake to stand over the slope.
            if (by == 0 && (cap == Integer.MAX_VALUE || cap >= rimY + 2 - floorY)) continue;
            int x = centreX(c) + dx, z = centreZ(c) + dz, y = rimY + 2;
            while (y > floorY && level.getBlockState(m.set(x, y, z)).isAir()) y--;
            // A pit's wall is the summit or the caldera's floor, where trees may stand: a column one stands on is left.
            if (!funnel(c) && (com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isTreePart(level.getBlockState(m.set(x, y, z)))
                    || wooded(level, x, y, z))) continue;
            // A layer of snow or a plant on the wall goes with what is done to it.
            if (y > floorY && level.getBlockState(m.set(x, y, z)).canBeReplaced()) {
                VolcanoSummit.clearNatural(level, m.immutable());
                y--;
            }
            // Open down to the floor (the lake's own air), or something that is not the wall's rock: left.
            if (y <= floorY + 1 || !paintable(level.getBlockState(m.set(x, y, z)))) continue;
            // The sheer face over the lake cut back to a slope (CraterFloor.cap), then the slope roughened as the
            // rest of the wall is, never back over it by more than a block.
            if (cap != Integer.MAX_VALUE && y - floorY > cap) {
                while (y - floorY > cap && y > floorY + 1) {
                    if (!paintable(level.getBlockState(m.set(x, y, z)))) break;
                    VolcanoSummit.clearNatural(level, m.immutable());
                    y--;
                }
                by = Math.min(by, 1);
            }
            if (by == 0) continue;
            if (by > 0) {
                for (int k = 1; k <= by && y + k <= rimY + 1; k++) {
                    VolcanoSummit.setRock(level, m.set(x, y + k, z).immutable(), Blocks.BLACKSTONE.defaultBlockState());
                }
            } else {
                for (int k = 0; k < -by && y - k > floorY + 1; k++) VolcanoSummit.clearNatural(level, m.set(x, y - k, z).immutable());
            }
        }
    }

    /** How far from the crater's middle its wall is roughened: its rim and a little of the flank outside it. */
    static int roughReach(Ctx c) {
        if (!funnel(c)) return (int) Math.ceil(shape(c).reach() + PIT_WALL) + 3;
        return (int) Math.ceil(c.craterR * 1.18) + 3;
    }

    /** How far from the crater's middle it is gone over ({@link #dressRow}): a funnel and its rim, or a pit and its wall. */
    static int dressReach(Ctx c) {
        if (!funnel(c)) return (int) Math.ceil(shape(c).reach() + PIT_WALL);
        return (int) Math.ceil(c.craterR * REACH);
    }

    /**
     * The crater's fumaroles, in a field rather than three anywhere on the floor: gathered on one side of it, on bare
     * crust between the rises. Each stands on a cell of the crust itself, as they always have.
     */
    static void vents(ServerLevel level, Ctx c) {
        if (!shaped(c) || c.seal.isEmpty()) return;
        CraterFloor.Shape s = shape(c);
        int floorY = floorY(c), pool = s.poolR();
        boolean pit = !funnel(c);
        net.minecraft.util.RandomSource rng = com.jeladastudios.ftsgeology.util.SiteDice.of(level);
        int wanted = Math.min(FIELD_MOST, 4 + pool / 4), placed = 0;
        // A field a third of the way out, on the side its first talus fan does not stand.
        double fx = Math.cos(s.phase() + Math.PI) * pool * 0.4, fz = Math.sin(s.phase() + Math.PI) * pool * 0.4;
        double spread = Math.max(2.5, pool * 0.3);
        java.util.List<BlockPos> mine = new java.util.ArrayList<>();
        for (int i = 0; i < wanted * 16 && placed < wanted; i++) {
            int dx, dz;
            if (pit) {
                // A pit steams from the foot of its walls, as Halema'uma'u's do: a few blocks in from the floor's edge,
                // round it, so the steam goes up the face. Further in with every try that found no bare crust.
                double a = rng.nextDouble() * Math.PI * 2, in = 1.5 + rng.nextDouble() * 2.5 * (1.0 + i / (double) (wanted * 4));
                double e = s.edge(a) - in;
                if (e < 1.0) continue;
                dx = (int) Math.round(Math.cos(a) * e);
                dz = (int) Math.round(Math.sin(a) * e);
                if (dx == 0 && dz == 0 || !CraterFloor.inLake(s, dx, dz) || CraterFloor.rise(s, dx, dz) != 0) continue;
            } else {
                // Wider with every try that found no bare crust: the field's own place may lie under a rise.
                double a = rng.nextDouble() * Math.PI * 2, d = Math.sqrt(rng.nextDouble()) * spread * (1.0 + i / (double) (wanted * 4));
                dx = (int) Math.round(fx + Math.cos(a) * d);
                dz = (int) Math.round(fz + Math.sin(a) * d);
                if (dx == 0 && dz == 0 || dx * dx + dz * dz > pool * pool || CraterFloor.rise(s, dx, dz) != 0) continue;
            }
            BlockPos floor = new BlockPos(centreX(c) + dx, floorY, centreZ(c) + dz);
            boolean near = false;
            for (BlockPos f : mine) near |= f.distManhattan(floor) < FIELD_APART;
            if (near || !level.getBlockState(floor.above()).isAir() || !paintable(level.getBlockState(floor))) continue;
            com.jeladastudios.ftsgeology.worldgen.HotspotSigns.chimney(level, floor, rng);
            if (!level.getBlockState(floor).is(ModBlocks.STEAM_VENT.get())) continue;
            mine.add(floor);
            c.fumaroles.add(floor);
            com.jeladastudios.ftsgeology.eruption.SulfurDeposits.depositAround(level, floor.above());
            placed++;
        }
        c.craterVents = placed;
    }

    /** One row of the crater gone over, {@code dx} from its middle. Run after the crater is sealed. */
    static void dressRow(ServerLevel level, Ctx c, int dx) {
        if (!applies(c)) return;
        boolean pit = !funnel(c);
        CraterFloor.Shape s = pit ? shape(c) : null;
        double reach = pit ? s.reach() + PIT_WALL : c.craterR * REACH;
        int r = (int) Math.ceil(reach), floorY = floorY(c);
        boolean cold = cold(level, c, floorY);
        for (int dz = -r; dz <= r; dz++) {
            if (pit ? Math.hypot(dx, dz) > s.edgeAt(dx, dz) + PIT_WALL : dx * dx + dz * dz > reach * reach) continue;
            int x = centreX(c) + dx, z = centreZ(c) + dz, exposed = 0;
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            int y = rimY(c) + 1;
            // Down from over the rim to the first solid block, then on down while the blocks have air beside them.
            while (y > floorY && level.getBlockState(m.set(x, y, z)).isAir()) y--;
            if (pit) {
                // A pit's wall is open ground: a plant on it goes, a layer of snow is stepped under, and a column a tree
                // stands on is left.
                BlockState on = level.getBlockState(m.set(x, y, z));
                if (com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isTreePart(on) || wooded(level, x, y, z)) continue;
                if (on.canBeReplaced() && on.getFluidState().isEmpty()) {
                    if (!on.is(Blocks.SNOW)) VolcanoSummit.clearNatural(level, m.immutable());
                    y--;
                }
            }
            for (int d = 0; d < DOWN && y - d >= floorY - 1; d++) {
                m.set(x, y - d, z);
                if (d > 0 && !besideAir(level, m)) {
                    if (++exposed >= 2) break;
                    continue;
                }
                paint(level, c, m.immutable(), d == 0, cold, floorY);
            }
        }
    }

    /** The ground round the fumaroles, a last step. */
    static void dressVents(ServerLevel level, Ctx c) {
        if (!applies(c)) return;
        if (shaped(c)) {
            dressField(level, c);
            return;
        }
        for (BlockPos f : c.fumaroles) {
            for (int dx = -BARE; dx <= BARE; dx++) {
                for (int dz = -BARE; dz <= BARE; dz++) {
                    if (dx == 0 && dz == 0 || dx * dx + dz * dz > BARE * BARE) continue;
                    BlockPos p = new BlockPos(f.getX() + dx, f.getY(), f.getZ() + dz);
                    if (!level.getBlockState(p.above()).isAir() || !paintable(level.getBlockState(p))) continue;
                    double n = ValueNoise.noise(p.getX(), p.getZ(), 3.0);
                    // Sulfur turned off as an ore (disabledOres): the ground there stays as it was.
                    if (n > 0.3 && com.jeladastudios.ftsgeology.worldgen.OreFilter.disabled(ModBlocks.NATIVE_SULFUR.get())) continue;
                    VolcanoSummit.setRock(level, p, (n > 0.3 ? ModBlocks.NATIVE_SULFUR.get() : n < -0.3 ? Blocks.CALCITE : Blocks.TUFF).defaultBlockState());
                }
            }
        }
    }

    /** How far round a fumarole of a shaped crater the ground is bleached, and how far it is so without a break. */
    private static final int FIELD = 4, FIELD_SOLID = 2;

    /**
     * The ground of a shaped crater's fumarole field: rock the gas has bleached, crusted with sulphur and with white
     * salts, whole next to a vent and in patches further out, on whatever stands there within a step up or down.
     */
    private static void dressField(ServerLevel level, Ctx c) {
        for (BlockPos f : c.fumaroles) bleach(level, f, FIELD, FIELD_SOLID);
        c.dressed = c.fumaroles.size();
    }

    /** How far round a fumarole on a volcano's flank the ground is bleached, and how far without a break. */
    private static final int FLANK = 3, FLANK_SOLID = 1;

    /**
     * The ground round the fumaroles on a large volcano's flanks (CRATER_DOMES), sleeping or live: a patch of bleached,
     * sulphur-crusted rock at each, bare of snow and grass, where the chimney stood on the mountain's ordinary rock as if
     * no gas had ever come out of it. Run once the flank's chimneys are cut; the crater's own field is done by then.
     */
    static void dressFlanks(ServerLevel level, Ctx c) {
        if (!WorldgenRevision.has(WorldgenRevision.CRATER_DOMES)) return;
        for (int i = c.dressed; i < c.fumaroles.size(); i++) bleach(level, c.fumaroles.get(i), FLANK, FLANK_SOLID);
        c.dressed = c.fumaroles.size();
    }

    private static void bleach(ServerLevel level, BlockPos f, int reach, int solid) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 == 0 || d2 > reach * reach) continue;
                int x = f.getX() + dx, z = f.getZ() + dz;
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, x >> 4, z >> 4)) continue;
                double n = ValueNoise.noise(x, z, 3.0);
                if (d2 > solid * solid && ValueNoise.noise(x, z, 2.0) < (Math.sqrt(d2) - solid) * 0.35 - 0.3) continue;
                for (int y = f.getY() + 2; y >= f.getY() - 1; y--) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (s.isAir()) continue;
                    // Warm ground keeps no snow and grows nothing: what lies on it goes, and the ground under it is done.
                    if (s.canBeReplaced() && s.getFluidState().isEmpty() && !s.hasBlockEntity()) {
                        level.setBlock(m, air, 2);
                        continue;
                    }
                    if (level.getBlockState(m.set(x, y + 1, z)).isAir() && paintable(s)
                            && !(n > 0.3 && com.jeladastudios.ftsgeology.worldgen.OreFilter.disabled(ModBlocks.NATIVE_SULFUR.get()))) {
                        VolcanoSummit.setRock(level, m.set(x, y, z).immutable(), (n > 0.3 ? ModBlocks.NATIVE_SULFUR.get()
                                : n < -0.45 ? Blocks.CALCITE : ModBlocks.ALTERED_RHYOLITE.get()).defaultBlockState());
                    }
                    break;
                }
            }
        }
    }

    private static boolean cold(ServerLevel level, Ctx c, int y) {
        BlockPos at = new BlockPos(c.x, y, c.z);
        // By the climate, not by a volcanic winter that happens to be running.
        boolean snows;
        com.jeladastudios.ftsgeology.volcano.preview.WinterGate.building(true);
        try {
            snows = level.getBiome(at).value().coldEnoughToSnow(at);
        } finally {
            com.jeladastudios.ftsgeology.volcano.preview.WinterGate.building(false);
        }
        if (!snows) return false;
        int line = SnowCover.isClimateLine()
                ? ColumnClimate.at(level, c.x, c.z).snowLine(c.x, c.z, level.getSeaLevel())
                : SnowCover.line();
        return y >= line;
    }

    private static boolean besideAir(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(p.relative(d)).isAir()) return true;
        }
        return false;
    }

    private static boolean paintable(BlockState s) {
        return !s.isAir() && !s.hasBlockEntity() && s.getFluidState().isEmpty() && !s.is(ModBlocks.STEAM_VENT.get())
                && !s.is(ModBlocks.NATIVE_SULFUR.get()) && !s.is(Blocks.BEDROCK);
    }

    private static void paint(ServerLevel level, Ctx c, BlockPos p, boolean top, boolean cold, int floorY) {
        if (p.getX() == centreX(c) && p.getZ() == centreZ(c) || !paintable(level.getBlockState(p))) return;
        if (shaped(c)) {
            CraterFloor.Shape s = shape(c);
            int dx = p.getX() - centreX(c), dz = p.getZ() - centreZ(c);
            // What stands on the crust is its own rock from top to foot; the wall over it is the wall's.
            if (CraterFloor.inLake(s, dx, dz) && p.getY() > floorY && p.getY() <= floorY + CraterFloor.rise(s, dx, dz)) {
                VolcanoSummit.setRock(level, p, floorState(s, p, dx, dz, top, cold, floorY));
                return;
            }
        }
        boolean floor = top && p.getY() <= floorY + 1;
        VolcanoSummit.setRock(level, p, floor ? floorRock(p, cold) : wallRock(c, p, top, cold));
    }

    /** The rock of a block standing on a shaped crater's crust. */
    private static BlockState floorState(CraterFloor.Shape s, BlockPos p, int dx, int dz, boolean top, boolean cold, int floorY) {
        byte kind = CraterFloor.kind(s, dx, dz);
        if (kind == CraterFloor.TALUS) return talusRock(p, top, cold);
        // A rise of the floor: the floor's own ash and rubble on top, dark rock under it.
        if (top) return floorRock(p, cold);
        return (ValueNoise.noise3D(p.getX(), p.getY(), p.getZ(), 4.0, 3.0) > 0.1 ? Blocks.TUFF : Blocks.BASALT).defaultBlockState();
    }

    /** Fallen rock: the wall's own, broken, with gravel between the blocks; snowed over where the crater is cold. */
    private static BlockState talusRock(BlockPos p, boolean top, boolean cold) {
        double n = ValueNoise.noise(p.getX(), p.getZ(), 2.2);
        if (cold && top && n > -0.2) return Blocks.SNOW_BLOCK.defaultBlockState();
        return (n > 0.25 ? Blocks.GRAVEL : n > -0.2 ? Blocks.TUFF : n > -0.55 ? Blocks.BLACKSTONE : Blocks.BASALT).defaultBlockState();
    }

    private static BlockState floorRock(BlockPos p, boolean cold) {
        double n = ValueNoise.noise(p.getX(), p.getZ(), 7.0);
        if (cold) return (n > -0.45 ? Blocks.SNOW_BLOCK : n > -0.7 ? Blocks.TUFF : Blocks.GRAVEL).defaultBlockState();
        return (n > 0.1 ? Blocks.TUFF : n > -0.3 ? Blocks.GRAVEL : n > -0.6 ? Blocks.BASALT : Blocks.COARSE_DIRT).defaultBlockState();
    }

    private static BlockState wallRock(Ctx c, BlockPos p, boolean top, boolean cold) {
        // Streaks down the wall, drawn out along the way down it rather than round it: bands round it drew rings.
        // Round a caldera's pool by the pool's own size, not the caldera's.
        double ang = Math.atan2(p.getZ() - centreZ(c), p.getX() - centreX(c));
        int along = (int) Math.round(ang * (caldera(c) ? Math.max(2.0, c.lakeR) : c.craterR) * 1.2);
        double streak = ValueNoise.noise(along, p.getY() / 6, 6.0), patch = ValueNoise.noise3D(p.getX(), p.getY(), p.getZ(), 14.0, 5.0);
        if (cold && top && streak > -0.2) return Blocks.SNOW_BLOCK.defaultBlockState();
        if (streak > 0.3) return (patch > 0.35 ? Blocks.RED_TERRACOTTA : Blocks.BROWN_TERRACOTTA).defaultBlockState();
        if (patch > 0.45) return Blocks.SMOOTH_BASALT.defaultBlockState();
        return (streak < -0.25 ? Blocks.BASALT : Blocks.BLACKSTONE).defaultBlockState();
    }
}
