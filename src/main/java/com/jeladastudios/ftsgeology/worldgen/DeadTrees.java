// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Bobby-sock trees (DEAD_TREES): where hot water has spread its deposit under a stand of trees, as round the pools of
 * Yellowstone's basins, the trees die; their roots take up the silica and a white collar of it grows round the foot of
 * each trunk. A tree whose trunk stands on a basin's white flat, a pool's apron or its colours, or a fumarole field's
 * crust loses its leaves, its logs left with their bark or bleached to the bare wood, and a block or two of the deposit
 * is laid round its foot.
 *
 * <p>Done in the surface pass on the server thread, where every chunk within four of the one being finished is whole:
 * a tree's crown runs into the next chunk, so at the feature stage only half of it would be there. Whether a tree dies
 * is read from its own trunk's column alone (the block under the trunk). Which leaves are its own is decided by
 * geometry: a leaf goes when no log of another tree is nearer to it than the dead tree's logs are. Logs are never moved,
 * so the answer is the same whichever of two neighbouring trees is done first. A pool built later in the pass runs the
 * same test over the ground it painted.</p>
 */
public final class DeadTrees {

    private DeadTrees() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final long SALT = 0x6B0B5C0C4D3E2F11L;

    /** How far a tree's logs may run out from its trunk, blocks. */
    static final int SPAN = 8;

    /** How high a tree may stand over its foot, blocks. */
    static final int HEIGHT = 40;

    /** More logs than this in one piece is a build, not a tree. */
    static final int MAX_LOGS = 600;

    /** A tree holds at least this many leaves of its own; fewer, it is dead already or no tree at all (a log pillar). */
    static final int MIN_LEAVES = 4;

    /** How far out a leaf may be from its tree's logs, blocks: vanilla's six steps, as a straight line. */
    static final int REACH = 7;

    /** How far past the crown's box another tree's leaves can lose their hold when the crown goes: six steps. */
    static final int LOOSE = 6;

    /** The share of dead trees whose logs are stripped to the bare wood; the rest keep their bark. */
    static final double STRIPPED = 2.0 / 3.0;

    /** The share of dead trees on the deposit that are gone whole (FEWER_SNAGS). */
    static final double SNAGS_GONE = 0.6;

    /** The share of dead trees whose collar is two blocks high; the rest have one. */
    static final double TALL_COLLAR = 0.4;

    static final java.util.concurrent.atomic.LongAdder KILLED = new java.util.concurrent.atomic.LongAdder(),
            LEAVES = new java.util.concurrent.atomic.LongAdder(), COLLAR = new java.util.concurrent.atomic.LongAdder(),
            BARE = new java.util.concurrent.atomic.LongAdder(), SKIPPED = new java.util.concurrent.atomic.LongAdder(),
            LOOSE_LEAVES = new java.util.concurrent.atomic.LongAdder(), NANOS = new java.util.concurrent.atomic.LongAdder(),
            CHUNKS = new java.util.concurrent.atomic.LongAdder(), REMOVED = new java.util.concurrent.atomic.LongAdder();

    public static String summary() {
        return String.format(java.util.Locale.ROOT, "dead trees: %d, taken off acid ground %d, leaves taken %d (and %d left hanging), collar blocks %d; %d trunks with no crown of their own, %d skipped; %d chunks looked over, %.1f ms",
                KILLED.sum(), REMOVED.sum(), LEAVES.sum(), LOOSE_LEAVES.sum(), COLLAR.sum(), BARE.sum(), SKIPPED.sum(), CHUNKS.sum(), NANOS.sum() / 1e6);
    }

    /** Whether the world has its dead trees. */
    public static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.DEAD_TREES);
    }

    /** Every tree of this chunk standing on the deposit: the trunks in its own columns. */
    public static void inChunk(ServerLevel level, LevelChunk chunk) {
        if (!on()) return;
        long t0 = System.nanoTime();
        if (holdsDeposit(chunk)) {
            CHUNKS.increment();
            int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) column(level, x0 + dx, z0 + dz, m, false);
            }
        }
        NANOS.add(System.nanoTime() - t0);
    }

    /** The same over a box of columns, after a pool has painted it. */
    public static void inBox(ServerLevel level, int x0, int z0, int w, int h) {
        inBox(level, x0, z0, w, h, false);
    }

    /** @param acid whether the clay in the box is acid ground's, whatever the basin's own field says of it */
    static void inBox(ServerLevel level, int x0, int z0, int w, int h, boolean acid) {
        if (!on()) return;
        long t0 = System.nanoTime();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = x0; x < x0 + w; x++) {
            for (int z = z0; z < z0 + h; z++) {
                if (com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) column(level, x, z, m, acid);
            }
        }
        NANOS.add(System.nanoTime() - t0);
    }

    /** Whether the chunk has any of the deposit in it at all: read off its sections' palettes, nearly free. */
    private static boolean holdsDeposit(LevelChunk chunk) {
        boolean clay = false;
        for (LevelChunkSection s : chunk.getSections()) {
            if (s == null || s.hasOnlyAir()) continue;
            if (s.maybeHas(DeadTrees::killsTree)) return true;
            if (!clay && s.maybeHas(DeadTrees::acidFoot)) clay = true;
        }
        // Clay is common in river beds: asked only where the slow field lets the ground be acid at all, and only once the
        // palettes have some (the field's grid was worked out for every chunk).
        return clay && acidGround() && GeothermalBasin.acidNear(chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ());
    }

    /**
     * A trunk's foot that kills its tree: what hot water lays down. Not calcite, white terracotta or gravel, which the
     * soil over limestone and granite puts under living trees, nor mud, coarse dirt or clay.
     */
    public static boolean killsTree(BlockState s) {
        return s.is(ModBlocks.SINTER.get()) || s.is(ModBlocks.SINTER_CRUST.get()) || s.is(ModBlocks.TRAVERTINE.get())
                || s.is(ModBlocks.TRAVERTINE_RIM.get()) || s.is(ModBlocks.MUD_POT.get()) || s.is(ModBlocks.NATIVE_SULFUR.get())
                || HotSpringShape.isMatBlock(s);
    }

    /** Whether the world lays acid ground, whose trees are taken off whole (ACID_GROUND). */
    private static boolean acidGround() {
        return WorldgenRevision.has(WorldgenRevision.ACID_GROUND);
    }

    /** The clay acid ground lays under a trunk (GeothermalBasin): a living tree never stands on clay. */
    static boolean acidFoot(BlockState s) {
        return s.is(Blocks.CLAY);
    }

    /** One column: a trunk standing on the deposit dies; one on acid ground is taken off. */
    private static void column(ServerLevel level, int x, int z, BlockPos.MutableBlockPos m, boolean acid) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        if (!isLog(level.getBlockState(m.set(x, top, z)))) return;
        // Down through the tree to the ground: another tree's limb over this trunk is passed by.
        int y = top;
        BlockState foot = null;
        for (; y > top - HEIGHT - 8 && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || TerrainProbe.isTreePart(s) || TerrainProbe.isVegetation(s)) continue;
            foot = s;
            break;
        }
        if (foot == null || !isLog(level.getBlockState(m.set(x, y + 1, z)))) return;
        if (killsTree(foot)) {
            // Most dead trees have fallen and rotted away; some stand on (FEWER_SNAGS).
            boolean gone = WorldgenRevision.has(WorldgenRevision.FEWER_SNAGS)
                    && com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                            com.jeladastudios.ftsgeology.util.SeedHash.hash(level.getSeed(), x, z, SALT + 1)) < SNAGS_GONE;
            kill(level, x, y + 1, z, foot, gone);
        } else if (acidGround() && acidFoot(foot) && (acid || GeothermalBasin.acid(level, x, z))) {
            kill(level, x, y + 1, z, foot, true);
        }
    }

    private static boolean setByHand(ServerLevel level, LongOpenHashSet logs) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (it.unimi.dsi.fastutil.longs.LongIterator it = logs.iterator(); it.hasNext(); ) {
            if (com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, m.set(it.nextLong()))) return true;
        }
        return false;
    }

    private static boolean isLog(BlockState s) {
        return s.is(BlockTags.LOGS) && !com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s);
    }

    /**
     * Kills the tree whose lowest log is here: its leaves off, its logs bare or stripped, its collar laid; or, on acid
     * ground, takes it off whole, its logs too and what hung on them.
     *
     * @return whether it was a tree with a crown of its own
     */
    static boolean kill(ServerLevel level, int x, int base, int z, BlockState foot, boolean remove) {
        // The tree's own logs: one piece through faces, edges and corners, from its foot.
        LongOpenHashSet own = new LongOpenHashSet();
        LongArrayList queue = new LongArrayList();
        long start = BlockPos.asLong(x, base, z);
        own.add(start);
        queue.add(start);
        int minX = x, maxX = x, minY = base, maxY = base, minZ = z, maxZ = z;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < queue.size(); i++) {
            long k = queue.getLong(i);
            int px = BlockPos.getX(k), py = BlockPos.getY(k), pz = BlockPos.getZ(k);
            for (int ox = -1; ox <= 1; ox++) {
                for (int oy = -1; oy <= 1; oy++) {
                    for (int oz = -1; oz <= 1; oz++) {
                        int qx = px + ox, qy = py + oy, qz = pz + oz;
                        if (Math.abs(qx - x) > SPAN || Math.abs(qz - z) > SPAN || qy < base - 2 || qy > base + HEIGHT) continue;
                        long q = BlockPos.asLong(qx, qy, qz);
                        if (own.contains(q)) continue;
                        if (!isLog(level.getBlockState(m.set(qx, qy, qz)))) continue;
                        own.add(q);
                        queue.add(q);
                        if (own.size() > MAX_LOGS) {
                            SKIPPED.increment();
                            return false;
                        }
                        minX = Math.min(minX, qx); maxX = Math.max(maxX, qx);
                        minY = Math.min(minY, qy); maxY = Math.max(maxY, qy);
                        minZ = Math.min(minZ, qz); maxZ = Math.max(maxZ, qz);
                    }
                }
            }
        }
        // A log a player set: a house, or a tree somebody planted.
        if (setByHand(level, own)) {
            SKIPPED.increment();
            return false;
        }
        // Everything read must be there: in the surface pass every chunk within four is, but a pool's ground can run
        // near the edge of what is loaded.
        int r = REACH, r2 = 2 * REACH + 1;
        if (!loaded(level, minX - r2, minZ - r2, maxX + r2, maxZ + r2)) {
            SKIPPED.increment();
            return false;
        }
        // The crown's box, and every other tree's logs near enough to it to own a leaf in it.
        int cx0 = minX - r, cx1 = maxX + r, cz0 = minZ - r, cz1 = maxZ + r, cy0 = Math.max(level.getMinBuildHeight(), base - 1),
                cy1 = Math.min(level.getMaxBuildHeight() - 1, maxY + r);
        LongArrayList others = new LongArrayList();
        int ox0 = cx0 - r, ox1 = cx1 + r, oz0 = cz0 - r, oz1 = cz1 + r, oy0 = Math.max(level.getMinBuildHeight(), cy0 - r),
                oy1 = Math.min(level.getMaxBuildHeight() - 1, cy1 + r);
        LongArrayList crown = new LongArrayList();
        // The crown's own box first: its leaves, and the other logs standing in it.
        for (int px = cx0; px <= cx1; px++) {
            for (int pz = cz0; pz <= cz1; pz++) {
                int hi = Math.min(cy1, level.getHeight(Heightmap.Types.WORLD_SURFACE, px, pz) - 1);
                for (int py = cy0; py <= hi; py++) {
                    BlockState s = level.getBlockState(m.set(px, py, pz));
                    if (s.isAir()) continue;
                    long k = BlockPos.asLong(px, py, pz);
                    if (isLog(s)) {
                        if (!own.contains(k)) others.add(k);
                    } else if (TerrainProbe.isCrown(s) && s.is(BlockTags.LEAVES) || s.is(Blocks.VINE)) {
                        crown.add(k);
                    }
                }
            }
        }
        // A leaf is this tree's when no other log is nearer to it than this tree's nearest; ties go with the dead tree. More
        // logs can only take leaves from it, so with the box's own logs alone the count is the most it can have: under the
        // least, it is a trunk with no crown of its own (a tree already killed: its logs and foot are still there), told
        // without the wider ring read.
        long[] ownLogs = own.toLongArray();
        boolean[] maybe = new boolean[crown.size()];
        int most = 0;
        for (int i = 0; i < crown.size(); i++) {
            long k = crown.getLong(i);
            int px = BlockPos.getX(k), py = BlockPos.getY(k), pz = BlockPos.getZ(k);
            if (!owns(ownLogs, others, px, py, pz)) continue;
            maybe[i] = true;
            if (level.getBlockState(m.set(px, py, pz)).is(BlockTags.LEAVES)) most++;
        }
        if (most < MIN_LEAVES) {
            BARE.increment();
            return false;
        }
        // Then every other tree's logs near enough to own a leaf in it: the ring round the box, and over and under it.
        for (int px = ox0; px <= ox1; px++) {
            for (int pz = oz0; pz <= oz1; pz++) {
                // Nothing to read over the column's top: most columns round a tree are bare ground.
                int hi = Math.min(oy1, level.getHeight(Heightmap.Types.WORLD_SURFACE, px, pz) - 1);
                boolean inBox = px >= cx0 && px <= cx1 && pz >= cz0 && pz <= cz1;
                for (int py = oy0; py <= hi; py++) {
                    if (inBox && py >= cy0 && py <= cy1) continue;            // read above
                    BlockState s = level.getBlockState(m.set(px, py, pz));
                    if (s.isAir() || !isLog(s)) continue;
                    long k = BlockPos.asLong(px, py, pz);
                    if (!own.contains(k)) others.add(k);
                }
            }
        }
        LongArrayList taken = new LongArrayList();
        int leaves = 0;
        for (int i = 0; i < crown.size(); i++) {
            if (!maybe[i]) continue;
            long k = crown.getLong(i);
            int px = BlockPos.getX(k), py = BlockPos.getY(k), pz = BlockPos.getZ(k);
            if (!owns(ownLogs, others, px, py, pz)) continue;
            taken.add(k);
            if (level.getBlockState(m.set(px, py, pz)).is(BlockTags.LEAVES)) leaves++;
        }
        if (leaves < MIN_LEAVES) {
            BARE.increment();
            return false;
        }
        for (int i = 0; i < taken.size(); i++) {
            long k = taken.getLong(i);
            m.set(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k));
            level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        // Snow lying on a leaf goes with it, and any other layer or carpet that stood on one: asked once every leaf is
        // gone, so what one leaf held is not asked while the next still stands.
        for (int i = 0; i < taken.size(); i++) TerrainProbe.dropUnheldAbove(level, BlockPos.of(taken.getLong(i)), FLAGS);
        LEAVES.add(leaves);
        if (remove) {
            for (long k : ownLogs) {
                m.set(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k));
                level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
                // A bee nest or cocoa on the trunk, a vine up it: nothing is left hanging in the air.
                for (Direction d : Direction.values()) {
                    BlockPos q = m.relative(d);
                    BlockState s = level.getBlockState(q);
                    if (s.is(Blocks.BEE_NEST) || s.is(Blocks.COCOA) || s.is(Blocks.VINE)) level.setBlock(q, Blocks.AIR.defaultBlockState(), FLAGS);
                }
            }
            // Snow or a layer lying on a log's top, once the whole trunk is gone.
            for (long k : ownLogs) TerrainProbe.dropUnheldAbove(level, BlockPos.of(k), FLAGS);
        }
        // Leaves of another tree that hung on through this one's crown and now hang on nothing: vanilla's rule, a log within
        // six steps through leaves. Such a leaf is within six steps through leaves of one taken, so only those are asked.
        // Taking an unheld leaf never leaves another unheld, so one sweep is all of it, and the result is the same whichever
        // dead tree is done first.
        LongOpenHashSet near = new LongOpenHashSet();
        LongArrayList front = new LongArrayList(taken);
        if (remove) front.addElements(front.size(), ownLogs);
        for (int step = 0; step < LOOSE && !front.isEmpty(); step++) {
            LongArrayList next = new LongArrayList();
            for (int i = 0; i < front.size(); i++) {
                long k = front.getLong(i);
                for (Direction d : Direction.values()) {
                    int qx = BlockPos.getX(k) + d.getStepX(), qy = BlockPos.getY(k) + d.getStepY(), qz = BlockPos.getZ(k) + d.getStepZ();
                    long q = BlockPos.asLong(qx, qy, qz);
                    if (near.contains(q)) continue;
                    BlockState s = level.getBlockState(m.set(qx, qy, qz));
                    if (!s.is(BlockTags.LEAVES) || !TerrainProbe.isCrown(s)) continue;
                    near.add(q);
                    next.add(q);
                }
            }
            front = next;
        }
        for (long k : near) {
            BlockPos p = BlockPos.of(k);
            BlockState s = level.getBlockState(p);
            if (!s.is(BlockTags.LEAVES) || TerrainProbe.crownHeld(level, p, s)) continue;
            level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
            TerrainProbe.dropUnheldAbove(level, p, FLAGS);
            LOOSE_LEAVES.increment();
        }
        if (remove) {
            REMOVED.increment();
            return true;
        }

        long h = SeedHash.hash(level.getSeed(), x, z, SALT);
        if (SeedHash.rand01(h) < STRIPPED) {
            for (long k : ownLogs) {
                m.set(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k));
                BlockState s = level.getBlockState(m);
                BlockState bare = stripped(s);
                if (bare != s) level.setBlock(m, bare, FLAGS);
            }
        }

        // The collar: the deposit round the foot of the trunk, on the ground beside it, one or two blocks high.
        BlockState collar = (foot.is(ModBlocks.TRAVERTINE.get()) || foot.is(ModBlocks.TRAVERTINE_RIM.get())
                ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
        int high = SeedHash.rand01(SeedHash.mix(h)) < TALL_COLLAR ? 2 : 1;
        int footY = base;
        for (long k : ownLogs) {
            if (BlockPos.getY(k) != footY) continue;
            int px = BlockPos.getX(k), pz = BlockPos.getZ(k);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = px + d.getStepX(), nz = pz + d.getStepZ();
                if (own.contains(BlockPos.asLong(nx, footY, nz))) continue;
                for (int dy = 0; dy < high; dy++) {
                    BlockPos p = new BlockPos(nx, footY + dy, nz);
                    BlockState s = level.getBlockState(p);
                    boolean plant = TerrainProbe.isVegetation(s) && !TerrainProbe.isTreePart(s);
                    if (!s.isAir() && !plant || !s.getFluidState().isEmpty()) break;
                    BlockPos below = p.below();
                    if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) break;
                    if (plant) TerrainProbe.clearVegetation(level, nx, p.getY() - 1, nz, 2);
                    level.setBlock(p, collar, FLAGS);
                    COLLAR.increment();
                }
            }
        }
        KILLED.increment();
        return true;
    }

    /**
     * Whether a leaf at a place is the tree's with these logs: within {@link #REACH} of them, and no log of another tree
     * nearer (a tie goes with this tree). Logs never move, so which of two trees is done first does not change it.
     */
    static boolean owns(long[] own, LongArrayList others, int x, int y, int z) {
        int dOwn = nearest(own, x, y, z, Integer.MAX_VALUE);
        if (dOwn > REACH * REACH) return false;
        return nearest(others, x, y, z, dOwn) >= dOwn;
    }

    /** The least squared distance from a place to any of these blocks, or {@code bound} if none is nearer. */
    private static int nearest(long[] blocks, int x, int y, int z, int bound) {
        int best = bound;
        for (long k : blocks) {
            int dx = BlockPos.getX(k) - x, dy = BlockPos.getY(k) - y, dz = BlockPos.getZ(k) - z;
            int d = dx * dx + dy * dy + dz * dz;
            if (d < best) best = d;
        }
        return best;
    }

    private static int nearest(LongArrayList blocks, int x, int y, int z, int bound) {
        int best = bound;
        for (int i = 0; i < blocks.size(); i++) {
            long k = blocks.getLong(i);
            int dx = BlockPos.getX(k) - x, dy = BlockPos.getY(k) - y, dz = BlockPos.getZ(k) - z;
            int d = dx * dx + dy * dy + dz * dz;
            if (d < best) {
                best = d;
                if (best == 0) break;
            }
        }
        return best;
    }

    private static boolean loaded(ServerLevel level, int x0, int z0, int x1, int z1) {
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx, cz)) return false;
            }
        }
        return true;
    }

    private static final java.util.Map<Block, Block> STRIP = new java.util.concurrent.ConcurrentHashMap<>();

    /** The log stripped to the bare wood, its axis kept; the log itself when its kind has no stripped form. */
    static BlockState stripped(BlockState s) {
        Block to = STRIP.computeIfAbsent(s.getBlock(), DeadTrees::strippedOf);
        if (to == s.getBlock()) return s;
        BlockState t = to.defaultBlockState();
        if (s.hasProperty(RotatedPillarBlock.AXIS) && t.hasProperty(RotatedPillarBlock.AXIS)) {
            t = t.setValue(RotatedPillarBlock.AXIS, s.getValue(RotatedPillarBlock.AXIS));
        }
        return t;
    }

    private static Block strippedOf(Block b) {
        ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(b);
        if (id == null || id.getPath().startsWith("stripped_")) return b;
        ResourceLocation to = new ResourceLocation(id.getNamespace(), "stripped_" + id.getPath());
        if (!net.minecraftforge.registries.ForgeRegistries.BLOCKS.containsKey(to)) return b;
        Block t = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(to);
        return t == null || t == Blocks.AIR ? b : t;
    }
}
