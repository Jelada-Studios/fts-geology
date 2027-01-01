// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.concurrent.atomic.LongAdder;

/**
 * The sinter a core geyser builds round its mouth: a short cone for a small one, a three or four block cone for a
 * middling one, and for an Old Faithful a wide low hill of sinter with a cone in the middle.
 *
 * <h2>Two ways it comes about</h2>
 * In worlds made since {@code WorldgenRevision.GEYSER_CONE} the whole of it is laid when the geyser is made, on the flat
 * of {@link com.jeladastudios.ftsgeology.worldgen.GeyserPlatform}, with an open throat down the middle: the vent opens at
 * the top of the throat. In every world, a geyser whose water has come out in the open adds a course at the end of
 * each eruption, one block on a column at the most, never over its own mouth, so an old world's geysers grow theirs
 * slowly and a new world's mend theirs after a quake.
 *
 * <h2>What it never does</h2>
 * Lay a block in water, on a build or over one, on something with a block entity, or higher than the mouth's own
 * level; nor on a column more than a few blocks below where its course should go (a bank, not the cone's ground).
 */
public final class GeyserCone {

    private GeyserCone() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** How far under the cone's ground a column may stand and still take sinter: deeper is a bank, and it would be a pillar. */
    static final int DEEPEST = 3;

    private static final LongAdder BUILT = new LongAdder(), GROWN = new LongAdder(), COURSES = new LongAdder();

    /** For the cost readout: cones laid at generation, cones grown at eruptions, and blocks they took. */
    public static String summary() {
        return "geyser cones: " + BUILT.sum() + " built, " + GROWN.sum() + " grown, " + COURSES.sum() + " blocks";
    }

    /** How high the cone's rim stands over its ground, blocks: the four columns beside the mouth. */
    public static int rimHeight(int magnitude) {
        int cls = GeyserClass.of(magnitude);
        return cls == GeyserClass.SMALL ? 2 : cls == GeyserClass.MEDIUM ? (magnitude >= 11 ? 4 : 3) : 4;
    }

    /** How far out the cone reaches, blocks. */
    public static int reach(int magnitude) {
        int cls = GeyserClass.of(magnitude);
        return cls == GeyserClass.SMALL ? 3 : cls == GeyserClass.MEDIUM ? 5 : 12;
    }

    /**
     * How high the cone stands over its ground at this distance from the mouth's axis, blocks, as a real number: the
     * whole part is full blocks, a half or more over it a slab.
     */
    public static double profile(int magnitude, double d) {
        int rim = rimHeight(magnitude);
        if (d <= 1.5) return rim;
        int cls = GeyserClass.of(magnitude);
        if (cls == GeyserClass.SMALL) return d <= 2.5 ? 1.0 : 0.0;
        if (cls == GeyserClass.MEDIUM) return Math.max(0.0, rim - (d - 1.5) * 0.9 * rim / 3.0);
        // An Old Faithful: a low wide hill, the cone in the middle of it.
        return Math.max(0.0, Math.min(rim - 1.0, 3.4 * (1.0 - Math.pow(d / 12.5, 1.6))));
    }

    /** How much further than its reach a cone drawn out downhill may go, as a share of the reach (CONE_SHAPES). */
    static final double REACH_PAST = 0.6;

    /** The cone's plan in a world made with CONE_SHAPES; null for a round one. */
    private static com.jeladastudios.ftsgeology.worldgen.GeyserShape shape(ServerLevel level, int x, int z) {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CONE_SHAPES)
                ? com.jeladastudios.ftsgeology.worldgen.GeyserShape.at(level, x, z) : null;
    }

    /** How far out a cone of this strength may be drawn at the most, blocks. */
    public static double furthest(int magnitude) {
        return reach(magnitude) * (1.0 + REACH_PAST);
    }

    /** The furthest any cone is drawn out, and how far a small block geyser's own reaches from its nozzle, blocks. */
    private static final int WIDEST = 20, SMALL_REACH = 6;

    /**
     * Whether a half step of sinter is a geyser's own cone, a cored one's or a small block geyser's. Asked only as ash comes
     * down on one: the geysers of the chunks round it are looked over, then the few blocks about it for a nozzle. Reads
     * loaded land only.
     */
    public static boolean holds(ServerLevel level, BlockPos p, BlockState slab) {
        if (!slab.is(ModBlocks.SINTER_SLAB.get())) return false;
        for (int cx = p.getX() - WIDEST >> 4; cx <= p.getX() + WIDEST >> 4; cx++) {
            for (int cz = p.getZ() - WIDEST >> 4; cz <= p.getZ() + WIDEST >> 4; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (net.minecraft.world.level.block.entity.BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity g && g.coneHolds(p)) return true;
                }
            }
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -SMALL_REACH; dx <= SMALL_REACH; dx++) {
            for (int dz = -SMALL_REACH; dz <= SMALL_REACH; dz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p.getX() + dx, p.getZ() + dz)) continue;
                for (int dy = -1; dy <= 2; dy++) {
                    if (level.getBlockState(m.set(p.getX() + dx, p.getY() + dy, p.getZ() + dz)).is(ModBlocks.GEYSER_NOZZLE.get())) return true;
                }
            }
        }
        return false;
    }

    /** How far out the loops go: the reach, or with a plan as far as it is drawn out, held to REACH_PAST more. */
    private static int span(int magnitude, com.jeladastudios.ftsgeology.worldgen.GeyserShape shape) {
        int r = reach(magnitude);
        return shape == null ? r : (int) Math.ceil(r * (1.0 + REACH_PAST));
    }

    /** A place's distance from the mouth, on a circle or in the plan; past the span's circle it is out of the cone. */
    private static double distance(com.jeladastudios.ftsgeology.worldgen.GeyserShape shape, int span, int dx, int dz) {
        if (shape == null) return Math.sqrt(dx * dx + dz * dz);
        if (dx * dx + dz * dz > span * span) return Double.MAX_VALUE;
        return shape.distance(dx, dz);
    }

    /**
     * Lays the whole cone round the column at x, z on the ground {@code base}, at generation (GEYSER_CONE).
     *
     * @return the Y of the cell at the top of its open throat, where the vent opens; MIN_VALUE when none was laid
     */
    public static int build(ServerLevel level, int x, int z, int base, int magnitude, boolean allowPackedMud) {
        if (base == Integer.MIN_VALUE || base <= level.getSeaLevel()) return Integer.MIN_VALUE;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return Integer.MIN_VALUE;
        int rim = rimHeight(magnitude);
        // The rim must close round the throat, or the water would run out of its side: all four beside it on ground.
        for (int[] o : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int g = StepClear.bare(level, x + o[0], z + o[1]);
            if (g == Integer.MIN_VALUE || g > base + rim || g < base - DEEPEST
                    || TerrainProbe.hasFluidAbove(level, x + o[0], z + o[1])) return Integer.MIN_VALUE;
        }
        com.jeladastudios.ftsgeology.worldgen.GeyserShape shape = shape(level, x, z);
        int r = span(magnitude, shape);
        int laid = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx == 0 && dz == 0) continue;
                double h = profile(magnitude, distance(shape, r, dx, dz));
                if (h < 0.5) continue;
                if (shape != null && !com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) continue;
                laid += raise(level, x + dx, z + dz, base, h, Integer.MAX_VALUE, Integer.MAX_VALUE, false, allowPackedMud);
            }
        }
        // The throat: open from the ground to the rim's top, whatever grew in it.
        for (int y = base + 1; y <= base + rim; y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            if (!s.isAir() && s.getFluidState().isEmpty() && (TerrainProbe.isVegetation(s) || s.is(Blocks.SNOW))) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
            }
        }
        BUILT.increment();
        COURSES.add(laid);
        return base + rim;
    }

    /**
     * One course more at the end of an eruption whose water came out in the open: each column of the cone a block
     * nearer its height, none over the mouth's level.
     *
     * @return how many blocks were laid
     */
    public static int grow(ServerLevel level, int x, int z, int base, int mouthY, int magnitude) {
        if (base == Integer.MIN_VALUE || mouthY == Integer.MIN_VALUE) return 0;
        com.jeladastudios.ftsgeology.worldgen.GeyserShape shape = shape(level, x, z);
        int r = span(magnitude, shape);
        int laid = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx == 0 && dz == 0) continue;
                double h = profile(magnitude, distance(shape, r, dx, dz));
                if (h < 0.5) continue;
                if (shape != null && !com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) continue;
                laid += raise(level, x + dx, z + dz, base, h, mouthY, 1, true, true);
            }
        }
        if (laid > 0) {
            GROWN.increment();
            COURSES.add(laid);
        }
        return laid;
    }

    /**
     * Raises one column towards {@code base + h}, no higher than {@code top}, at most {@code most} blocks. At generation a
     * column may stand up to {@link #DEEPEST} under the cone's ground; growing, up to that under its own course, so a cone
     * on a slope never builds a wall down the slope's side over the years.
     *
     * @return how many blocks were laid
     */
    private static int raise(ServerLevel level, int x, int z, int base, double h, int top, int most, boolean growing, boolean allowPackedMud) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) return 0;
        int full = (int) Math.floor(h);
        boolean slab = h - full >= 0.5;
        int target = Math.min(base + full, top);
        if (target >= top) slab = false;
        // The ground under a half step of the land's own, which stays until something is laid in its place; the cone's own
        // last one is sinter, and is met below.
        int g = StepClear.bareUnderCone(level, x, z);
        if (g == Integer.MIN_VALUE) return 0;
        if (g < (growing ? target : base) - DEEPEST) return 0;
        if (TerrainProbe.hasFluidAbove(level, x, z)) return 0;
        BlockPos groundPos = new BlockPos(x, g, z);
        BlockState ground = level.getBlockState(groundPos);
        // A slab already on top is this cone's own last half step.
        if (ground.is(ModBlocks.SINTER_SLAB.get())) {
            if (ground.getValue(SlabBlock.TYPE) != SlabType.BOTTOM || g >= target) return 0;
            if (!fillable(level.getBlockState(new BlockPos(x, g + 1, z)))) return 0;
            level.setBlock(new BlockPos(x, g, z), ModBlocks.SINTER.get().defaultBlockState(), FLAGS);
            return 1;
        }
        if (EruptionHandler.isGeyserGroundProtected(level, groundPos, ground, allowPackedMud)
                || ground.hasBlockEntity() || ground.is(Blocks.BEDROCK)) return 0;
        if (!ground.isFaceSturdy(level, groundPos, net.minecraft.core.Direction.UP)) return 0;
        // As high as it should be: nothing to lay, and a step of the land's own on it keeps its place.
        if (g + 1 > target && !(slab && g == target)) return 0;
        StepClear.off(level, x, g, z);
        int laid = 0;
        int y = g + 1;
        for (; y <= target && laid < most; y++) {
            BlockPos p = new BlockPos(x, y, z);
            if (!fillable(level.getBlockState(p))) return laid;
            lay(level, p, TfcCompat.translate(level, p, ModBlocks.SINTER.get().defaultBlockState()));
            laid++;
        }
        if (slab && laid < most && y == target + 1) {
            BlockPos p = new BlockPos(x, y, z);
            if (fillable(level.getBlockState(p))) {
                lay(level, p, ModBlocks.SINTER_SLAB.get().defaultBlockState());
                laid++;
            }
        }
        return laid;
    }

    /**
     * Lays one block of the cone. Written without shape updates, a tall plant whose foot it takes would keep its top
     * hanging over the course -- tall grass, a sunflower, a cane -- so the rest of that plant goes with it.
     */
    private static void lay(ServerLevel level, BlockPos p, BlockState state) {
        BlockState was = level.getBlockState(p);
        // Over water, laid as the water's own keeper would: a finite-water mod is not to push the water up (airFlags).
        level.setBlock(p, state, com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(was));
        if (!(was.getBlock() instanceof net.minecraft.world.level.block.DoublePlantBlock) && !was.is(Blocks.SUGAR_CANE)
                && !was.is(Blocks.BAMBOO) && !was.is(Blocks.CACTUS)) return;
        BlockPos.MutableBlockPos up = p.mutable();
        for (int i = 0; i < 24; i++) {
            up.move(net.minecraft.core.Direction.UP);
            if (!level.getBlockState(up).is(was.getBlock())) break;
            level.setBlock(up, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }

    /** A cell a course may go in: open, or only plants or snow; never water or anything else. */
    private static boolean fillable(BlockState s) {
        if (!s.getFluidState().isEmpty()) return false;
        return s.isAir() || TerrainProbe.isVegetation(s) || s.is(Blocks.SNOW);
    }

    /**
     * The ground a cone stands on, for a geyser that had none recorded: the middle of the eight columns two out from its
     * mouth, outside the sinter tube its eruptions wall it with. MIN_VALUE where too few of them have ground.
     */
    public static int groundRound(ServerLevel level, int x, int z) {
        int[] g = new int[8];
        int n = 0;
        for (int dx = -2; dx <= 2; dx += 2) {
            for (int dz = -2; dz <= 2; dz += 2) {
                if (dx == 0 && dz == 0) continue;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) continue;
                int y = StepClear.bareY(level, x + dx, z + dz);
                if (y != Integer.MIN_VALUE) g[n++] = y;
            }
        }
        if (n < 5) return Integer.MIN_VALUE;
        java.util.Arrays.sort(g, 0, n);
        return g[n / 2];
    }
}
