// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * The half steps {@link StepClear} takes off while a spring or a geyser is built, written down so that they come back once
 * it stands (round 439). A builder clears its whole footprint first, out past the ring it reads its level from, for a
 * step left in it cut the pool off along its edge; but it then writes on a part of that disc only, and the rest was left
 * a hillside of bare one-block steps in a circle round every spring.
 *
 * <p>When the outermost builder is done, each column a step was taken from is looked at again. One nothing was written on
 * has its step back just as it lay, plant and all. One that was only painted, its ground at the height it had, takes the
 * half step of its new surface: the crust's or the mat's own slab ({@link #SLABS}). One built up or cut down, or
 * beside one that was, takes a step by the rule of flat ground ({@link SurfaceSlabs#lowerStep}): where it is the lower side
 * of a one-block step. None by
 * water, as nowhere on the slopes, and none where the new surface has no slab. What a later stage of the pool writes over
 * is taken off again then, for these are steps of the land to {@link StepClear#stepAt} like any other.</p>
 *
 * <p>Builders nest (a spring grows through its stages, each a build of its own): the inner ones write in the outermost's
 * book, and only that one lays the steps back. On the server's thread alone; anywhere else, and in worlds without half
 * steps, it does nothing.</p>
 */
public final class LiftedSteps implements AutoCloseable {

    /** No neighbour shape updates, as the builders write. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final LongAdder BUILDS = new LongAdder(), BACK = new LongAdder(), PAINTED = new LongAdder(), RAISED = new LongAdder(),
            NANOS = new LongAdder();

    private static LiftedSteps open;
    private static volatile Map<Block, BlockState> slabs;

    /** One step taken: where it lay, what was there from its ground up, and what was left. */
    private record Taken(int x, int y, int z, BlockState[] was, BlockState[] left, boolean placed) {}

    private final ServerLevel level;
    /** Whether this one lays the steps back; an inner builder's does nothing. */
    private final boolean outermost;
    /** Whether ground it builds up takes steps too. A geyser's cone has the half steps of its own shape. */
    private final boolean built;
    private final List<Taken> taken = new ArrayList<>();
    /** The columns looked over before the building: their ground's height and top block then. */
    private final Long2IntOpenHashMap at = new Long2IntOpenHashMap();
    private final List<int[]> columns = new ArrayList<>();
    private final LongOpenHashSet mouths = new LongOpenHashSet();

    private LiftedSteps(ServerLevel level, boolean outermost, boolean built) {
        this.level = level;
        this.outermost = outermost;
        this.built = built;
        at.defaultReturnValue(-1);
    }

    /** Opens the book for one building; close it when all of it stands. {@code built}: ground built up takes steps too. */
    public static LiftedSteps open(ServerLevel level, boolean built) {
        boolean first = open == null && SurfaceSlabs.on() && !TfcCompat.active() && level.getServer().isSameThread();
        LiftedSteps l = new LiftedSteps(level, first, built);
        if (first) open = l;
        return l;
    }

    /** {@link #open} for a geyser with its vent at x, z: nothing is laid back over the vent, which opens after all this. */
    public static LiftedSteps open(ServerLevel level, boolean built, int x, int z) {
        LiftedSteps l = open(level, built), b = book(level);
        if (b != null) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) b.mouths.add(key(x + dx, z + dz));
        }
        return l;
    }

    /** For the cost readout. */
    public static String summary() {
        return "half steps laid back round " + BUILDS.sum() + " builds: " + BACK.sum() + " as they lay, " + PAINTED.sum()
                + " on painted ground, " + RAISED.sum() + " on built ground, in " + NANOS.sum() / 1_000_000 + " ms";
    }

    private static LiftedSteps book(ServerLevel level) {
        LiftedSteps l = open;
        return l != null && l.level == level && level.getServer().isSameThread() ? l : null;
    }

    /** A column of a footprint as it is before anything is built on it, its step off: the ground's height there. */
    static void column(ServerLevel level, int x, int g, int z) {
        LiftedSteps l = book(level);
        if (l == null || g == Integer.MIN_VALUE || l.at.putIfAbsent(key(x, z), l.columns.size()) >= 0) return;
        l.columns.add(new int[]{x, g, z});
    }

    /** Whether a book is open for the steps taken off now. */
    static boolean writing(ServerLevel level) {
        return book(level) != null;
    }

    /** The four blocks from a step's ground up to the head of a tall plant on it. */
    static BlockState[] read(ServerLevel level, int x, int y, int z) {
        BlockState[] s = new BlockState[4];
        for (int i = 0; i < 4; i++) s[i] = level.getBlockState(new BlockPos(x, y - 1 + i, z));
        return s;
    }

    /** A step taken off: {@code was} the four blocks before ({@link #read}); {@code placed}: a player set the plant on it. */
    static void took(ServerLevel level, int x, int y, int z, BlockState[] was, boolean placed) {
        LiftedSteps l = book(level);
        if (l != null) l.taken.add(new Taken(x, y, z, was, read(level, x, y, z), placed));
    }

    private static long key(int x, int z) {
        return BlockPos.asLong(x, 0, z);
    }

    /** The slab of each surface the springs lay that has one, besides those of the slopes ({@link SurfaceSlabs#allSteps}). */
    static Map<Block, BlockState> slabs() {
        Map<Block, BlockState> m = slabs;
        if (m != null) return m;
        m = new HashMap<>();
        m.put(ModBlocks.SINTER.get(), bottom(ModBlocks.SINTER_SLAB.get()));
        m.put(ModBlocks.SINTER_CRUST.get(), bottom(ModBlocks.SINTER_CRUST_SLAB.get()));
        m.put(ModBlocks.TRAVERTINE.get(), bottom(ModBlocks.TRAVERTINE_SLAB.get()));
        m.put(ModBlocks.MICROBIAL_MAT_ORANGE.get(), bottom(ModBlocks.MICROBIAL_MAT_ORANGE_SLAB.get()));
        m.put(ModBlocks.MICROBIAL_MAT_YELLOW.get(), bottom(ModBlocks.MICROBIAL_MAT_YELLOW_SLAB.get()));
        m.put(ModBlocks.MICROBIAL_MAT_BROWN.get(), bottom(ModBlocks.MICROBIAL_MAT_BROWN_SLAB.get()));
        m.put(ModBlocks.MICROBIAL_MAT_GREEN.get(), bottom(ModBlocks.MICROBIAL_MAT_GREEN_SLAB.get()));
        slabs = m;
        return m;
    }

    private static BlockState bottom(Block slab) {
        return slab.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    }

    /** The half block of a spring's crust, for what a builder shapes itself; the crust whole in a world without half steps. */
    public static BlockState half(BlockState crust) {
        BlockState s = SurfaceSlabs.on() && !TfcCompat.active() ? slabs().get(crust.getBlock()) : null;
        return s != null ? s : crust;
    }

    /** Whether a step in this column is a builder's to take away again ({@link StepClear}): not where a structure stands. */
    public static boolean clears(ServerLevel level, BlockPos p) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        return chunk != null && !SurfaceSlabs.builtAt(level, chunk, p.getX(), p.getZ());
    }

    /** Whether a bottom slab lies on the very crust or mat it is cut from. */
    static boolean isStep(BlockState slab, BlockState below) {
        BlockState own = slabs().get(below.getBlock());
        return own != null && own.is(slab.getBlock());
    }

    /**
     * Whether a slab is a spring's or a geyser's own ground, whatever it lies on: its crust and its mats. No recipe makes
     * one, so it is no builder's.
     */
    public static boolean isGround(BlockState s) {
        return s.is(ModBlocks.SINTER_SLAB.get()) || s.is(ModBlocks.SINTER_CRUST_SLAB.get()) || isMat(s);
    }

    /** Whether a slab is a microbial mat's. */
    public static boolean isMat(BlockState s) {
        return s.is(ModBlocks.MICROBIAL_MAT_ORANGE_SLAB.get()) || s.is(ModBlocks.MICROBIAL_MAT_YELLOW_SLAB.get())
                || s.is(ModBlocks.MICROBIAL_MAT_BROWN_SLAB.get()) || s.is(ModBlocks.MICROBIAL_MAT_GREEN_SLAB.get());
    }

    @Override
    public void close() {
        if (!outermost) return;
        open = null;
        if (taken.isEmpty() && columns.isEmpty() || !GeologyWorld.isOwn(level)) return;
        long t0 = System.nanoTime();
        // The heights the building left, before any step is laid on them.
        int[] now = new int[columns.size()];
        for (int i = 0; i < now.length; i++) {
            int[] c = columns.get(i);
            now[i] = StepClear.bareY(level, c[0], c[2]);
        }
        for (Taken t : taken) {
            if (mouths.contains(key(t.x, t.z))) continue;
            int i = at.get(key(t.x, t.z));
            // A column built up over its step goes by its new height.
            if ((i < 0 ? StepClear.bareY(level, t.x, t.z) : now[i]) == t.y - 1) lay(t);
        }
        for (int i = 0; built && i < now.length; i++) {
            int[] c = columns.get(i);
            if (now[i] == Integer.MIN_VALUE || !moved(i, now) && !moved(c[0], c[2], now)) continue;
            raised(c[0], now[i], c[2], now);
        }
        BUILDS.increment();
        NANOS.add(System.nanoTime() - t0);
    }

    private boolean moved(int i, int[] now) {
        return now[i] != columns.get(i)[1];
    }

    /** Whether one of the four columns beside this one stands higher or lower than it did: a new step may start here. */
    private boolean moved(int x, int z, int[] now) {
        for (int[] s : SIDES) {
            int i = at.get(key(x + s[0], z + s[1]));
            if (i >= 0 && moved(i, now)) return true;
        }
        return false;
    }

    /** Lays a step back on a column that stands as high as it did. */
    private void lay(Taken t) {
        BlockState[] is = read(level, t.x, t.y, t.z);
        BlockPos p = new BlockPos(t.x, t.y, t.z);
        boolean same = is[0] == t.left[0], untouched = same && is[1] == t.left[1] && is[2] == t.left[2] && is[3] == t.left[3];
        BlockState step = same ? dry(t.was[1]) : slabOf(is[0]);
        if (step == null || wet(t.x, t.y - 1, t.z)) return;
        if (untouched) {
            boolean moved = t.placed && PlayerBuilt.contains(level, p);
            for (int k = 3; k >= 0; k--) {
                BlockState s = k == 1 ? step : t.was[k];
                if (s != is[k]) level.setBlock(p.above(k - 1), s, FLAGS);
            }
            if (moved) PlayerBuilt.move(level, p.asLong(), p.above());
            BACK.increment();
            return;
        }
        // Its plant went, or the ground under it has another surface now.
        if (!put(p, is[0], is[1], step)) return;
        (same ? BACK : PAINTED).increment();
    }

    /** Lays a step on a column built up or cut down, or beside one, where it is the lower side of a one-block step. */
    private void raised(int x, int g, int z, int[] now) {
        BlockPos p = new BlockPos(x, g + 1, z);
        BlockState over = level.getBlockState(p);
        if (!over.isAir() || PlayerBuilt.contains(level, p.below())) return;
        BlockState ground = level.getBlockState(p.below()), step = slabOf(ground);
        if (step == null) return;
        int[] n = new int[4];
        for (int k = 0; k < 4; k++) {
            int nx = x + SIDES[k][0], nz = z + SIDES[k][1], i = at.get(key(nx, nz));
            n[k] = i >= 0 ? now[i] : Loaded.at(level, nx, nz) ? StepClear.bareY(level, nx, nz) : Integer.MIN_VALUE;
            if (n[k] == Integer.MIN_VALUE) return;
            // A tooth on a pool's rim is no step up.
            if (n[k] == g + 1 && tooth(nx, g + 1, nz)) n[k] = g;
        }
        if (!SurfaceSlabs.lowerStep(g, n[0], n[1], n[2], n[3])
                || !(SurfaceSlabs.slope(n[0], n[1], n[2], n[3]) < SurfaceSlabs.STEEP) || wet(x, g, z)) return;
        if (put(p, ground, over, step)) RAISED.increment();
    }

    private static final int[][] SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    private boolean put(BlockPos p, BlockState ground, BlockState over, BlockState step) {
        if (!over.isAir() || !ground.isFaceSturdy(level, p.below(), Direction.UP)) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        if (chunk == null || SurfaceSlabs.builtAt(level, chunk, p.getX(), p.getZ())) return false;
        // Anything solid beside a cactus breaks it.
        for (Direction d : Direction.Plane.HORIZONTAL) if (level.getBlockState(p.relative(d)).is(Blocks.CACTUS)) return false;
        level.setBlock(p, step, FLAGS);
        if (step.is(ModBlocks.GRASS_SLAB.get()) && (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.PODZOL))) {
            level.setBlock(p.below(), Blocks.DIRT.defaultBlockState(), FLAGS);
        }
        return true;
    }

    /** The half step of a surface, or null where it has none. */
    private static BlockState slabOf(BlockState ground) {
        BlockState s = slabs().get(ground.getBlock());
        return s != null ? s : SurfaceSlabs.allSteps().get(ground.getBlock());
    }

    /** A step the water had filled comes back dry: the water that comes to it again fills it. */
    private static BlockState dry(BlockState slab) {
        return slab.hasProperty(SlabBlock.WATERLOGGED) ? slab.setValue(SlabBlock.WATERLOGGED, false) : slab;
    }

    /** Whether water stands beside a column of ground {@code g}: at its ground, over it, or over the neighbour's own ground. */
    private boolean wet(int x, int g, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int[] s : SIDES) {
            int nx = x + s[0], nz = z + s[1];
            if (!Loaded.at(level, nx, nz)) return true;
            // From two over the ground down to three under it: a pool's or a stream's face lower on the slope is by it too.
            for (int y = g + 1; y >= g - 3; y--) {
                BlockState b = level.getBlockState(m.set(nx, y, nz));
                if (!b.getFluidState().isEmpty()) return true;
                if (!b.isAir() && b.isSolidRender(level, m)) break;
            }
        }
        return false;
    }

    /** Whether the block at {@code y} stands on a pool's rim, the water a block under its top. */
    private boolean tooth(int x, int y, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean under = false;
        for (int[] s : SIDES) {
            if (!level.getFluidState(m.set(x + s[0], y, z + s[1])).isEmpty()) return false;
            under |= !level.getFluidState(m.set(x + s[0], y - 1, z + s[1])).isEmpty();
        }
        return under;
    }
}
