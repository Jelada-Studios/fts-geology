// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.quake.QuakeQuiet;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * The snow round warm ground (SNOW_BELTS). Hot springs, acid ground and a basin's floor are laid in the running world, on
 * a snowfield as on any other land: their crust took the place of the snow's top block and the layers over it went, and
 * one column further out the snow stood as it had lain, a wall all round nearly a block high. Here the snow comes down to
 * the warm ground by layers over some seven to ten blocks, with a few bare columns of earth of an uneven width between
 * ({@link SnowThinning} works the heights out), and what is left of the snow under the crust is earth and rock.
 *
 * <p>Done once, by the job that lays the ground, from the columns it laid; nothing ticks. Snow a player laid or that lies
 * on a structure is left alone, and so is a column whose chunk is not loaded.</p>
 */
public final class SnowBelt {

    private SnowBelt() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** How far round the warm columns the land is read: the bare fringe and the longest slope of snow beyond it. */
    private static final int PAD = SnowThinning.REACH + 3;
    /** How deep the snow under a warm column is looked for, in blocks. */
    private static final int DEEP = 10;

    private static final LongAdder RUNS = new LongAdder(), LOWERED = new LongAdder(), BARED = new LongAdder(),
            EARTHED = new LongAdder(), NANOS = new LongAdder();

    /** For the cost readout. */
    public static String summary() {
        return "snow round warm ground: " + RUNS.sum() + " places, " + LOWERED.sum() + " columns thinned, " + BARED.sum()
                + " bared, " + EARTHED.sum() + " blocks of snow under warm ground turned to earth, " + NANOS.sum() / 1_000_000 + " ms";
    }

    /** Whether this world's snow gives way to warm ground (SNOW_BELTS). */
    public static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.SNOW_BELTS);
    }

    /**
     * Softens the snow round a chunk's own warm ground, once the surface pass has laid all of it. A chunk without warm
     * ground, which is nearly every one, costs a look at its palettes. The snow may lie in the next chunk only, whose own
     * turn finds no warm ground: so it is asked for all round.
     */
    static void chunk(ServerLevel level, LevelChunk chunk) {
        if (!on() || !WarmGround.inChunk(chunk, WarmGround::mark)) return;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        if (!snowIn(level, x0 - PAD, z0 - PAD, 16 + 2 * PAD, 16 + 2 * PAD)) return;
        LongOpenHashSet warm = new LongOpenHashSet();
        collect(level, x0, z0, x0 + 15, z0 + 15, warm);
        round(level, warm);
    }

    /** Softens the snow round a spring's pool and the crust painted round it. */
    public static void pool(ServerLevel level, List<BlockPos> pool) {
        if (!on() || pool.isEmpty()) return;
        LongOpenHashSet warm = new LongOpenHashSet();
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : pool) {
            warm.add(HotSpringShape.key(p.getX(), p.getZ()));
            minX = Math.min(minX, p.getX());
            maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ());
            maxZ = Math.max(maxZ, p.getZ());
        }
        collect(level, minX - RIM, minZ - RIM, maxX + RIM, maxZ + RIM, warm);
        round(level, warm);
    }

    /** How far round a pool its painted ground is looked for, blocks. */
    private static final int RIM = 12;

    /** The columns of a box whose top is warm ground: the marks themselves, and bleached ground close to one. */
    private static void collect(ServerLevel level, int x0, int z0, int x1, int z1, LongOpenHashSet warm) {
        LongOpenHashSet marks = new LongOpenHashSet(), pale = new LongOpenHashSet();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        LevelChunk chunk = null;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (chunk == null || chunk.getPos().x != x >> 4 || chunk.getPos().z != z >> 4) {
                    chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                }
                if (chunk == null) continue;
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
                BlockState s = chunk.getBlockState(at.set(x, y, z));
                if (WarmGround.mark(s)) marks.add(HotSpringShape.key(x, z));
                else if (WarmGround.pale(s)) pale.add(HotSpringShape.key(x, z));
            }
        }
        if (marks.isEmpty()) return;
        warm.addAll(marks);
        for (LongIterator it = pale.iterator(); it.hasNext(); ) {
            long k = it.nextLong();
            int x = HotSpringShape.unpackX(k), z = (int) k;
            near:
            for (int a = -PALE; a <= PALE; a++) {
                for (int b = -PALE; b <= PALE; b++) {
                    if (!marks.contains(HotSpringShape.key(x + a, z + b))) continue;
                    warm.add(k);
                    break near;
                }
            }
        }
    }

    /** How close bleached ground has to lie to a mark to be warm: calcite and clay lie in cold country too. */
    static final int PALE = 5;

    private static boolean snow(BlockState s) {
        return s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK);
    }

    /**
     * Softens the snow round a set of warm columns ({@link HotSpringShape#key}), which a job has just laid. The land is
     * read once, a border of {@link #PAD} blocks round them with it.
     */
    public static void round(ServerLevel level, LongSet warm) {
        round(level, warm, true);
    }

    /**
     * Softens the snow round columns a warm bed has melted. Their own ground is let be, whatever it is: nothing was laid
     * on it, and it may be a floor somebody built or the ice of a glacier.
     */
    public static void melted(ServerLevel level, LongSet columns) {
        round(level, columns, false);
    }

    private static void round(ServerLevel level, LongSet warm, boolean laid) {
        if (warm.isEmpty() || !on()) return;
        long t0 = System.nanoTime();
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (LongIterator it = warm.iterator(); it.hasNext(); ) {
            long k = it.nextLong();
            int x = HotSpringShape.unpackX(k), z = (int) k;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        int x0 = minX - PAD, z0 = minZ - PAD, w = maxX + PAD - x0 + 1, h = maxZ + PAD - z0 + 1;
        if (!snowIn(level, x0, z0, w, h)) return;
        byte[] kind = new byte[w * h];
        int[] top = new int[w * h], block = new int[w * h], base = new int[w * h];
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) read(level, x0 + i, z0 + j, warm, kind, top, block, base, i * h + j);
        }
        int[] want = SnowThinning.plan(x0, z0, w, h, kind, top, block, base);
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                int c = i * h + j, x = x0 + i, z = z0 + j;
                if (kind[c] == SnowThinning.SNOW) {
                    if (want[c] < top[c] && lower(level, x, z, top[c], want[c], base[c])) LOWERED.increment();
                } else if (kind[c] == SnowThinning.BARE) {
                    if (want[c] < top[c]) lower(level, x, z, top[c], want[c], base[c]);
                    earth(level, x, z, Math.floorDiv(want[c], 8) - 1, true);
                    BARED.increment();
                } else if (kind[c] == SnowThinning.WARM && laid && !SurfaceSlabs.builtAt(level, level.getChunkSource().getChunkNow(x >> 4, z >> 4), x, z)) {
                    earth(level, x, z, Math.floorDiv(top[c] - 1, 8), false);
                }
            }
        }
        RUNS.increment();
        NANOS.add(System.nanoTime() - t0);
    }

    /** Whether any chunk of the box holds snow: palettes only, so a spring in a warm country costs next to nothing. */
    private static boolean snowIn(ServerLevel level, int x0, int z0, int w, int h) {
        for (int cx = x0 >> 4; cx <= x0 + w - 1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z0 + h - 1 >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null && WarmGround.inChunk(chunk, SnowBelt::snow)) return true;
            }
        }
        return false;
    }

    /** One column: what it is, its surface, the block under its layers and the ground under its snow, in eighths of a block. */
    private static void read(ServerLevel level, int x, int z, LongSet warm, byte[] kind, int[] top, int[] block, int[] base, int c) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null || QuakeQuiet.isQuiet(level, x, z)) return;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean hot = warm.contains(HotSpringShape.key(x, z));
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        if (!chunk.getBlockState(at.set(x, y, z)).getFluidState().isEmpty()) {
            // Water: a warm pool's surface is what the snow round it comes down to, any other is let be.
            if (hot) kind[c] = SnowThinning.WARM;
            top[c] = base[c] = (y + 1) * 8;
            return;
        }
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return;
        BlockState ground = chunk.getBlockState(at.set(x, g, z)), over = chunk.getBlockState(at.set(x, g + 1, z));
        boolean half = ground.getBlock() instanceof SlabBlock && ground.getValue(SlabBlock.TYPE) == SlabType.BOTTOM;
        int layers = over.is(Blocks.SNOW) ? over.getValue(SnowLayerBlock.LAYERS) : 0;
        top[c] = (g + 1) * 8 - (half ? 4 : 0) + layers;
        base[c] = block[c] = top[c] - layers;
        if (hot) {
            kind[c] = SnowThinning.WARM;
            return;
        }
        if (layers == 0 && (!ground.is(Blocks.SNOW_BLOCK) || !over.isAir())) return;
        int b = g;
        while (b > g - DEEP && chunk.getBlockState(at.set(x, b, z)).is(Blocks.SNOW_BLOCK)) b--;
        if (b < g) base[c] = (b + 1) * 8;
        if (SurfaceSlabs.builtAt(level, chunk, x, z)) return;
        if (PlayerBuilt.anyIn(level, x >> 4, z >> 4)) {
            for (int k = g + 1; k >= b; k--) if (PlayerBuilt.contains(level, at.set(x, k, z))) return;
        }
        kind[c] = SnowThinning.SNOW;
    }

    /** Takes a column's snow down from one surface to another, both in eighths; false where it cannot lie so. */
    private static boolean lower(ServerLevel level, int x, int z, int from, int to, int base) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int block = Math.floorDiv(to, 8), layers = Math.floorMod(to, 8);
        // Snow lying over a half step: counted from the step's own top.
        boolean half = Math.floorMod(base, 8) != 0;
        if (half) {
            block = Math.floorDiv(base, 8) + 1;
            layers = to - base;
        }
        BlockState snow = Blocks.SNOW.defaultBlockState();
        if (layers > 0 && !snow.canSurvive(level, at.set(x, block, z))) return false;
        for (int y = half ? block : Math.floorDiv(from - 1, 8); y >= block; y--) {
            boolean lies = y == block && layers > 0;
            if (!snow(level.getBlockState(at.set(x, y, z)))) continue;
            level.setBlock(at, lies ? snow.setValue(SnowLayerBlock.LAYERS, layers) : Blocks.AIR.defaultBlockState(), FLAGS);
        }
        if (layers == 0) {
            BlockState under = level.getBlockState(at.set(x, block - 1, z));
            if (under.hasProperty(BlockStateProperties.SNOWY) && under.getValue(BlockStateProperties.SNOWY)) {
                level.setBlock(at, under.setValue(BlockStateProperties.SNOWY, false), FLAGS);
            }
        }
        return true;
    }

    /**
     * Turns the snow blocks of a warm column to earth, from its top block down: the rock found under them, and in a bare
     * column's own top block gravel and coarse dirt in patches between it. A glacier's ice under them stays.
     */
    private static void earth(ServerLevel level, int x, int z, int y, boolean bare) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int b = y;
        // Under a crust or a shallow pool's floor.
        for (int k = 0; k < 3 && !bare && !cold(level.getBlockState(at.set(x, b, z))); k++) b--;
        int first = b;
        while (b > first - DEEP && cold(level.getBlockState(at.set(x, b, z)))) b--;
        if (b == first) return;
        BlockState rock = level.getBlockState(at.set(x, b, z));
        for (int k = 1; k <= DEEP && rock.is(BlockTags.ICE); k++) rock = level.getBlockState(at.set(x, b - k, z));
        if (rock.is(BlockTags.DIRT)) rock = Blocks.DIRT.defaultBlockState();
        else if (!rock.is(BlockTags.BASE_STONE_OVERWORLD) || EruptionHandler.isPlayerPlaced(rock)) rock = Blocks.STONE.defaultBlockState();
        for (int k = b + 1; k <= first; k++) {
            BlockState put = rock;
            if (k == first && bare) {
                double n = ValueNoise.noise(x + 57, z + 3301, 4.0);
                if (n > 0.25) put = Blocks.COARSE_DIRT.defaultBlockState();
                else if (n > -0.15) put = Blocks.GRAVEL.defaultBlockState();
            }
            if (PlayerBuilt.contains(level, at.set(x, k, z))) continue;
            level.setBlock(at, TfcCompat.translate(level, at.immutable(), put), FLAGS);
            EARTHED.increment();
        }
    }

    private static boolean cold(BlockState s) {
        return s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW);
    }
}
