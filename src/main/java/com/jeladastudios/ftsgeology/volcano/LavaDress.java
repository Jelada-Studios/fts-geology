// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.block.BasaltLayerBlock;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The last of a fissure's cooling: the set flow is given the surface of one thing that ran and stopped. Lava that set
 * where it lay, moved about by a mod that lets it flow as finite volumes, left plateaus beside thin sheets, straight lines
 * an eighth of a block high, and walls round whatever it went by; and it stopped dead against the grass. Here the thickness
 * is evened out over a few blocks, no column stands more than a block over the one beside it, the edge thins away to
 * nothing, and the ground just past it is scorched. Rock comes off, none goes further out.
 *
 * <p>Read and written over as many ticks as it takes; worked out in one go, in memory.</p>
 */
public final class LavaDress {

    /** The most columns gone over, how far past what the flow's own record holds they are followed. */
    private static final int MOST = 24000, BEYOND = 6;
    /** The most a column may stand over one beside it, and over the ground past its edge, in eighths of a block. */
    private static final int STEP = 8, EDGE = 3;
    /** How much the evening-out may change a column, in eighths; how far it reaches; how many passes the limit takes. */
    private static final int EVEN_BY = 4, EVEN_REACH = 2, PASSES = 8;
    /** How far down a column's set lava is looked for. */
    private static final int THICK = 8;
    /** How far past the edge the ground is scorched, at the most. */

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final LongArrayFIFOQueue open = new LongArrayFIFOQueue();
    private final LongOpenHashSet seen = new LongOpenHashSet();
    private final LongSet flow, cones;
    private final boolean scorchOnly;
    /** How far each column gone over is from one of the flow's own. */
    private final Long2IntOpenHashMap gap = new Long2IntOpenHashMap();
    /** In eighths of a block: the top of each column of the flow, its underside, and the ground beside it. */
    private final Long2IntOpenHashMap top = new Long2IntOpenHashMap(), base = new Long2IntOpenHashMap(), out = new Long2IntOpenHashMap();
    private long[] writing;
    private int[] wanted;
    private int writeAt;
    private long[] scorching;
    private int scorchAt;
    private boolean worked;

    int lowered, raised, scorched;

    LavaDress(LongSet flow, LongSet cones) {
        this(flow, cones, false);
    }

    /**
     * With {@code scorchOnly}, the flow's own columns are taken as exactly the set given and left as they are: only the
     * ground just past their edge is scorched. For the lava flow model (round 306), which knows every column it covered
     * and has already laid each one's rock to its eighth; the evening-out is for a set flow read back from the world,
     * and on a basalt flank it took the country rock within six columns for flow and laid layers over its steps.
     */
    LavaDress(LongSet flow, LongSet cones, boolean scorchOnly) {
        this.flow = flow;
        this.cones = cones;
        this.scorchOnly = scorchOnly;
        for (long c : flow) {
            open.enqueue(c);
            seen.add(c);
        }
    }

    private static long col(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static int x(long c) {
        return (int) (c >> 32);
    }

    private static int z(long c) {
        return (int) c;
    }

    private static boolean rock(BlockState s) {
        return s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.MAGMA_BLOCK)
                || s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || s.is(ModBlocks.BASALT_LAYER.get());
    }

    /** The column's first solid block from the top, under plants and snow; MIN where water stands on it. */
    static int surface(ServerLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        for (int i = 0; i < 40; i++, y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (!s.getFluidState().isEmpty()) return Integer.MIN_VALUE;
            if (s.isAir() || s.is(Blocks.SNOW) || TerrainProbe.isTreePart(s) || TerrainProbe.isVegetation(s)) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    private static int eighths(BlockState s, int y) {
        return s.is(ModBlocks.BASALT_LAYER.get()) ? y * 8 + s.getValue(BasaltLayerBlock.LAYERS) : (y + 1) * 8;
    }

    /** Goes on with the work until {@code deadline}; true when there is no more. */
    boolean step(ServerLevel level, long deadline) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        while (!open.isEmpty()) {
            if (System.nanoTime() >= deadline) return false;
            long c = open.dequeueLong();
            int cx = x(c), cz = z(c);
            if (!Loaded.at(level, cx, cz) || top.size() >= MOST) continue;
            int y = surface(level, cx, cz, m);
            if (y == Integer.MIN_VALUE) continue;
            BlockState s = level.getBlockState(m.set(cx, y, cz));
            if (PlayerBuilt.contains(level, m) || cones.contains(c)) continue;
            int far = flow.contains(c) ? 0 : gap.get(c);
            if (!rock(s) || far > BEYOND || scorchOnly && far > 0) {
                // Rock past that is the country's own, and stands as ground does.
                if (!flow.contains(c)) out.put(c, eighths(s, y));
                continue;
            }
            top.put(c, eighths(s, y));
            if (scorchOnly) {
                base.put(c, top.get(c));
                for (int[] d : SIDES) {
                    long n = col(cx + d[0], cz + d[1]);
                    if (seen.add(n)) {
                        gap.put(n, 1);
                        open.enqueue(n);
                    }
                }
                continue;
            }
            int under = y;
            while (y - under < THICK && rock(level.getBlockState(m.set(cx, under - 1, cz))) && !PlayerBuilt.contains(level, m)) under--;
            base.put(c, under * 8);
            for (int[] d : SIDES) {
                long n = col(cx + d[0], cz + d[1]);
                if (seen.add(n)) {
                    gap.put(n, far + 1);
                    open.enqueue(n);
                }
            }
        }
        if (!worked) {
            work();
            worked = true;
        }
        while (writeAt < writing.length) {
            if (System.nanoTime() >= deadline) return false;
            write(level, writing[writeAt], wanted[writeAt], m);
            writeAt++;
        }
        while (scorchAt < scorching.length) {
            if (System.nanoTime() >= deadline) return false;
            scorch(level, scorching[scorchAt++], m);
        }
        return true;
    }

    /** Works out where each column's top should be. */
    private void work() {
        if (scorchOnly) {
            writing = new long[0];
            wanted = new int[0];
            ring();
            return;
        }
        Long2IntOpenHashMap even = new Long2IntOpenHashMap(top.size());
        for (Long2IntOpenHashMap.Entry e : top.long2IntEntrySet()) {
            long c = e.getLongKey();
            int sum = 0, n = 0;
            boolean inner = true;
            for (int dx = -EVEN_REACH; dx <= EVEN_REACH && inner; dx++) {
                for (int dz = -EVEN_REACH; dz <= EVEN_REACH; dz++) {
                    long k = col(x(c) + dx, z(c) + dz);
                    if (!top.containsKey(k)) {
                        inner = false;
                        break;
                    }
                    sum += top.get(k);
                    n++;
                }
            }
            int h = e.getIntValue();
            even.put(c, inner ? Math.max(h - EVEN_BY, Math.min(h + EVEN_BY, Math.round(sum / (float) n))) : h);
        }
        for (int pass = 0; pass < PASSES; pass++) {
            for (Long2IntOpenHashMap.Entry e : even.long2IntEntrySet()) {
                long c = e.getLongKey();
                int h = e.getIntValue();
                for (int[] d : SIDES) {
                    long n = col(x(c) + d[0], z(c) + d[1]);
                    if (even.containsKey(n)) h = Math.min(h, even.get(n) + STEP);
                    else if (out.containsKey(n)) h = Math.min(h, out.get(n) + EDGE);
                }
                h = Math.max(h, base.get(c));
                if (h != e.getIntValue()) e.setValue(h);
            }
        }
        LongArrayList at = new LongArrayList();
        it.unimi.dsi.fastutil.ints.IntArrayList want = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (Long2IntOpenHashMap.Entry e : even.long2IntEntrySet()) {
            if (e.getIntValue() == top.get(e.getLongKey())) continue;
            at.add(e.getLongKey());
            want.add(e.getIntValue());
        }
        writing = at.toLongArray();
        wanted = want.toIntArray();
        ring();
    }

    /** The ground just past the edge to scorch: a ring of a seeded one to three columns round the flow. */
    private void ring() {
        LongOpenHashSet ring = new LongOpenHashSet();
        for (long c : out.keySet()) {
            int reach = com.jeladastudios.ftsgeology.volcano.lava.ScorchRule.reach(x(c), z(c));
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if (dx * dx + dz * dz > reach * reach) continue;
                    long k = col(x(c) + dx, z(c) + dz);
                    if (!top.containsKey(k)) ring.add(k);
                }
            }
        }
        scorching = ring.toLongArray();
    }

    private void write(ServerLevel level, long c, int h, BlockPos.MutableBlockPos m) {
        int x = x(c), z = z(c), was = top.get(c);
        // A block set at a chunk's edge updates the next chunk: that must be in too, or the server waits for it.
        if (!Loaded.near(level, x, z, 8)) return;
        int full = Math.floorDiv(h, 8), rest = Math.floorMod(h, 8);
        int wasTop = Math.floorDiv(was - 1, 8);
        for (int y = wasTop; y > full || y == full && rest == 0; y--) {
            if (y < full) break;
            level.setBlock(m.set(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        if (rest > 0) {
            level.setBlock(m.set(x, full, z), ModBlocks.BASALT_LAYER.get().defaultBlockState().setValue(BasaltLayerBlock.LAYERS, rest), Block.UPDATE_CLIENTS);
        }
        // What it stands on is whole, or the sheet over it floats a part of a block up.
        if (h > base.get(c)) {
            BlockState under = level.getBlockState(m.set(x, full - 1, z));
            if (under.is(ModBlocks.BASALT_LAYER.get())) {
                level.setBlock(m, TfcCompat.translate(level, m, Blocks.BASALT.defaultBlockState()), Block.UPDATE_CLIENTS);
            }
        }
        if (h < was) lowered++;
        else raised++;
    }

    /** A block's id, as the slab soil rule asks it. */
    static String id(BlockState s) {
        net.minecraft.resources.ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock());
        return k == null ? "" : k.toString();
    }

    /**
     * The slab of the given id in place of a slab, with its half and its water kept (round 402); null where the id is
     * null, the block is no slab, or no such slab is in the game.
     */
    static BlockState slabForm(BlockState was, String toId) {
        if (toId == null || !(was.getBlock() instanceof net.minecraft.world.level.block.SlabBlock)) return null;
        Block to = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation(toId));
        if (!(to instanceof net.minecraft.world.level.block.SlabBlock)) return null;
        return to.defaultBlockState()
                .setValue(net.minecraft.world.level.block.SlabBlock.TYPE, was.getValue(net.minecraft.world.level.block.SlabBlock.TYPE))
                .setValue(net.minecraft.world.level.block.SlabBlock.WATERLOGGED, was.getValue(net.minecraft.world.level.block.SlabBlock.WATERLOGGED));
    }

    /** The coarse dirt slab a grass or dirt half step scorches or withers to, of the same half; null for anything else. */
    public static BlockState scorchedSlab(BlockState s) {
        if (!(s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock)) return null;
        return slabForm(s, com.jeladastudios.ftsgeology.volcano.lava.SlabSoil.scorched(id(s)));
    }

    private void scorch(ServerLevel level, long c, BlockPos.MutableBlockPos m) {
        int x = x(c), z = z(c);
        if (!Loaded.near(level, x, z, 8)) return;
        int y = surface(level, x, z, m);
        if (y == Integer.MIN_VALUE) return;
        if (scorchAt(level, x, y, z, m) != null) scorched++;
    }

    /**
     * The ground at a column scorched, {@code y} its top (round 406, for the flow model's rim too): grass and dirt to
     * coarse dirt, a grass or dirt half step to its coarse dirt slab, the plant on it gone. The block set, or null where
     * the ground is none that scorches.
     */
    static BlockState scorchAt(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos m) {
        BlockState s = level.getBlockState(m.set(x, y, z));
        // A grass or dirt half step scorches to a coarse dirt slab, of the same half (round 402, SlabSoil).
        BlockState slab = scorchedSlab(s);
        if (slab == null && (!s.is(BlockTags.DIRT) || s.is(Blocks.COARSE_DIRT))) return null;
        BlockState to = slab != null ? slab : TfcCompat.translate(level, m, Blocks.COARSE_DIRT.defaultBlockState());
        level.setBlock(m, to, Block.UPDATE_CLIENTS);
        com.jeladastudios.ftsgeology.volcano.preview.ScorchedLand.scorched(level, x, z);
        BlockState over = level.getBlockState(m.set(x, y + 1, z));
        if (TerrainProbe.isVegetation(over) && !TerrainProbe.isTreePart(over) && !over.is(Blocks.SNOW)) {
            level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        return to;
    }
}
