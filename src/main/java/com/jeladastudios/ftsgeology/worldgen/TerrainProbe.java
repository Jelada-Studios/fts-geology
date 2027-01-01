// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Reads the shape of the land before anything is placed on it. {@code Heightmap.WORLD_SURFACE} gives
 * the topmost non-air block, often a flower or a tree canopy; {@link #groundY} walks past that to real
 * soil or rock, and the site checks tell a feature whether the ground is flat and dry enough.
 */
public final class TerrainProbe {

    private TerrainProbe() {}

    /** How far down {@link #groundY} will walk before giving up (tall jungle trees plus slack). */
    private static final int MAX_WALK_DOWN = 64;

    /**
     * Ground cover that is part of the landscape rather than part of a build: grass, flowers, crops,
     * mushrooms, vines, snow layers. Safe to clear, and never to be mistaken for player work.
     *
     * <p>Leaves and logs are not included: skipped when finding ground, but a cabin is made of logs,
     * so they are never cleared as cover.</p>
     */
    public static boolean isVegetation(BlockState s) {
        if (s.isAir()) return false;
        // Water is in replaceable_by_trees since mangroves; it is not cover, and clearing it drained a caldera's lake.
        if (!s.getFluidState().isEmpty()) return false;
        return s.is(BlockTags.FLOWERS)
                || s.is(BlockTags.SAPLINGS)
                || s.is(BlockTags.CROPS)
                || s.is(BlockTags.SMALL_FLOWERS)
                || s.is(BlockTags.TALL_FLOWERS)
                || s.is(BlockTags.REPLACEABLE_BY_TREES)
                || s.is(Blocks.GRASS) || s.is(Blocks.TALL_GRASS)
                || s.is(Blocks.FERN) || s.is(Blocks.LARGE_FERN)
                || s.is(Blocks.DEAD_BUSH) || s.is(Blocks.VINE) || s.is(Blocks.GLOW_LICHEN)
                || s.is(Blocks.MOSS_CARPET) || s.is(Blocks.SNOW)
                || s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM)
                || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.BAMBOO) || s.is(Blocks.CACTUS)
                || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.LILY_PAD)
                || s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.KELP)
                || s.is(Blocks.KELP_PLANT)
                || s.getBlock() instanceof com.jeladastudios.ftsgeology.block.OreFloatBlock
                || modPlant(s);
    }

    /**
     * Another mod's plant, which no vanilla tag names: its wild crops, herbs and flowers are built on the game's own
     * plant block, and a plant is still a plant without the tag. Taken for a build, it stopped a quake moving the ground
     * under it the way it moves cover -- the ground went up round it and it was buried, or copied up with the surface.
     */
    private static boolean modPlant(BlockState s) {
        net.minecraft.world.level.block.Block b = s.getBlock();
        return b instanceof net.minecraft.world.level.block.BushBlock
                || b instanceof net.minecraft.world.level.block.VineBlock
                || b instanceof net.minecraft.world.level.block.GrowingPlantBlock;
    }

    /**
     * Tree material, huge mushrooms and bee nests included: skipped when hunting for ground. Not cleared as
     * cover, since a cabin is made of logs; only a volcano's own site clearing takes it. A mushroom cap read
     * as ground made a step of several blocks.
     */
    public static boolean isTreePart(BlockState s) {
        return s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(Blocks.MANGROVE_ROOTS)
                || s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.BEE_NEST)
                || com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s)
                && !com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isRooty(s);
    }

    /** How far a leaf may be from a log before vanilla would rot it, and a huge mushroom's cap from its stem. */
    public static final int LEAF_REACH = 6, CAP_REACH = 4;

    /**
     * Takes what a clearing cut off its trunk from one column: leaves no log holds and huge mushroom caps no stem
     * holds, by {@link #crownHeld}. Clearing writes without neighbour updates, so the leaves would never rot on
     * their own.
     */
    public static void dropLooseCrowns(ServerLevel level, int x, int z) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, x >> 4, z >> 4)) return;
        int g = groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return;
        int top = Math.min(g + 40, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
        for (int y = g + 1; y <= top; y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            if (!isCrown(s) || crownHeld(level, p, s)) continue;
            int flags = com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(s);
            level.setBlock(p, Blocks.AIR.defaultBlockState(), flags);
            dropUnheldAbove(level, p, flags);
        }
    }

    /** How far from a trunk its boughs may reach, and how many logs one piece of them may count: the big trees' widest. */
    private static final int BOUGH_REACH = 11, BOUGH_MOST = 400;

    /**
     * Takes the boughs a clearing cut off their trunks: a big tree (BIG_TREES) holds wood out many blocks to the side,
     * past the columns that were cleared, and it was left hanging with the leaves on it. A piece of wood goes when none
     * of it touches anything but tree and air; a wall of logs, a log lying on the ground and a tree still standing all
     * touch something. {@code trunks} are the columns wood was cut from, {@code x << 32 | z}. Worlds without the big
     * trees are left as they were.
     */
    public static void dropLooseBoughs(ServerLevel level, it.unimi.dsi.fastutil.longs.LongSet trunks) {
        if (trunks.isEmpty() || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BIG_TREES)) return;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet looked = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(),
                seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (long t : trunks) {
            for (int dx = -BOUGH_REACH; dx <= BOUGH_REACH; dx++) {
                for (int dz = -BOUGH_REACH; dz <= BOUGH_REACH; dz++) {
                    int x = (int) (t >> 32) + dx, z = (int) t + dz;
                    if (!looked.add((long) x << 32 | z & 0xFFFFFFFFL) || !com.jeladastudios.ftsgeology.util.Loaded.chunk(level, x >> 4, z >> 4)) continue;
                    int g = groundY(level, x, z);
                    if (g == Integer.MIN_VALUE) continue;
                    int top = Math.min(g + 50, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
                    for (int y = g + 1; y <= top; y++) {
                        if (level.getBlockState(m.set(x, y, z)).is(BlockTags.LOGS) && !seen.contains(m.asLong())) looseBough(level, m.immutable(), seen);
                    }
                }
            }
        }
    }

    private static void looseBough(ServerLevel level, BlockPos start, it.unimi.dsi.fastutil.longs.LongOpenHashSet seen) {
        java.util.List<BlockPos> piece = new java.util.ArrayList<>();
        piece.add(start);
        seen.add(start.asLong());
        boolean held = false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < piece.size() && piece.size() <= BOUGH_MOST; i++) {
            BlockPos p = piece.get(i);
            for (int n = 0; n < 27; n++) {
                int dx = n % 3 - 1, dy = n / 3 % 3 - 1, dz = n / 9 - 1;
                m.setWithOffset(p, dx, dy, dz);
                if (n == 13 || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) continue;
                BlockState s = level.getBlockState(m);
                if (s.is(BlockTags.LOGS)) {
                    if (seen.add(m.asLong())) piece.add(m.immutable());
                } else if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1 && !s.isAir() && !isTreePart(s) && !isVegetation(s)
                        && !s.is(Blocks.SNOW) && s.getFluidState().isEmpty()) {
                    held = true;
                }
            }
        }
        if (held || piece.size() > BOUGH_MOST) return;
        for (BlockPos p : piece) {
            int flags = com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(level.getBlockState(p));
            level.setBlock(p, Blocks.AIR.defaultBlockState(), flags);
            dropUnheldAbove(level, p, flags);
        }
    }

    /** How many blocks up {@link #dropUnheldAbove} follows a stack that loses its footing: a tall plant, a lamp on a post. */
    static final int UNHELD_STACK = 3;

    /**
     * Takes what stood on a block just cleared and can stand there no longer: snow on a leaf, another mod's sleet or ash
     * layer, a carpet, a flower, and whatever stood on that in turn. The clearing writes with UPDATE_KNOWN_SHAPE, so
     * vanilla never asks the block above whether it still survives, and it was left hanging in the air; a layer of sleet
     * that fell on a crown before the surface pass reached it stayed floating over the deposit. Vines are left to the
     * crown rules, which take them with their tree: a vine holds on by its sides, not by what is under it. A block
     * holding water is left as it is. In a running world (a crater or a spring's site laid into it) a block whose
     * footing is asked of the blocks beside it (a torch on a wall, cocoa, lichen) is asked only where those are in, and
     * a block of a player's (a torch, a lantern, a carpet, a rail) drops as it would when broken.
     */
    public static void dropUnheldAbove(net.minecraft.world.level.LevelAccessor level, BlockPos cleared, int flags) {
        BlockPos.MutableBlockPos m = cleared.mutable();
        for (int i = 0; i < UNHELD_STACK; i++) {
            m.move(net.minecraft.core.Direction.UP);
            if (m.getY() >= level.getMaxBuildHeight()) return;
            BlockState s = level.getBlockState(m);
            if (s.isAir() || !unheld(level, m, s)) return;
            if (level instanceof ServerLevel live && com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(s)) {
                net.minecraft.world.level.block.Block.dropResources(s, live, m.immutable());
            }
            level.setBlock(m, Blocks.AIR.defaultBlockState(), flags);
        }
    }

    private static boolean unheld(LevelReader level, BlockPos p, BlockState s) {
        if (s.is(Blocks.SNOW)) return true;
        if (s.getBlock() instanceof net.minecraft.world.level.block.VineBlock || !s.getFluidState().isEmpty()) return false;
        if (level instanceof ServerLevel && !com.jeladastudios.ftsgeology.util.Loaded.around(level, p)) return false;
        return !s.canSurvive(level, p);
    }

    /** A block of a tree's or a huge mushroom's crown that has to be held up by a trunk: leaves that rot, caps. */
    public static boolean isCrown(BlockState s) {
        if (s.is(BlockTags.LEAVES)) {
            return !(s.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)
                    && s.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT));
        }
        return s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.BROWN_MUSHROOM_BLOCK);
    }

    /**
     * Whether a crown block still hangs from a trunk: a log within {@link #LEAF_REACH} steps through leaves, which is
     * vanilla's own distance rule, or a stem within {@link #CAP_REACH} steps through cap. Any log within reach is not
     * enough: in a dark forest the next tree's trunk is always that close, and a cut crown was left hanging by it.
     */
    public static boolean crownHeld(ServerLevel level, BlockPos start, BlockState state) {
        boolean leaf = state.is(BlockTags.LEAVES);
        int reach = leaf ? LEAF_REACH : CAP_REACH;
        java.util.function.Predicate<BlockState> trunk = leaf ? s -> s.is(BlockTags.LOGS) : s -> s.is(Blocks.MUSHROOM_STEM);
        java.util.function.Predicate<BlockState> crown = leaf ? s -> s.is(BlockTags.LEAVES)
                : s -> s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.BROWN_MUSHROOM_BLOCK);
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        queue.add(start);
        seen.add(start.asLong());
        int floor = level.getMinBuildHeight(), roof = level.getMaxBuildHeight() - 1;
        for (int step = 0; step < reach && !queue.isEmpty(); step++) {
            for (int n = queue.size(); n > 0; n--) {
                BlockPos p = queue.poll();
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                    BlockPos q = p.relative(d);
                    if (q.getY() < floor || q.getY() > roof || !seen.add(q.asLong())) continue;
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, q)) continue;
                    BlockState s = level.getBlockState(q);
                    if (trunk.test(s)) return true;
                    if (crown.test(s)) queue.add(q);
                }
            }
        }
        return false;
    }

    /**
     * Y of the topmost REAL ground block in a column - soil, sand or rock - ignoring plants, trees,
     * snow cover and any fluid above it. Returns {@link Integer#MIN_VALUE} if the column has no
     * ground within reach (all air, or buried under more than {@link #MAX_WALK_DOWN} of cover).
     */
    public static int groundY(LevelReader level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int floor = level.getMinBuildHeight();
        int g = walkDown(level, m, x, y, z, floor);
        if (g != Integer.MIN_VALUE) return g;
        // A tree at a chunk's edge, put there by a neighbour that was finished first, can hang its leaves over a column
        // whose ground is far below: a big cone built the neighbour up sixty blocks and grew a forest on it, and the walk
        // from the leaves gave up before it reached the ground under them. Start again under the leaves.
        int under = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return under < y ? walkDown(level, m, x, under, z, floor) : Integer.MIN_VALUE;
    }

    private static int walkDown(LevelReader level, BlockPos.MutableBlockPos m, int x, int y, int z, int floor) {
        int limit = MAX_WALK_DOWN;
        for (int steps = 0; steps < limit && y > floor; steps++, y--) {
            m.set(x, y, z);
            BlockState s = level.getBlockState(m);
            if (s.isAir()) continue;
            if (!s.getFluidState().isEmpty()) continue;   // water or lava sitting on the ground
            if (isVegetation(s) || isTreePart(s)) continue;
            // Laid on a tree's crown, not on the ground: a village path projected onto the leaves a neighbouring chunk's
            // tree hung over the chunk edge. Read as ground, a volcano built its flank up from it, a pillar forty
            // blocks over the slope round it. The crown can stand well clear of the ground, so the walk goes on further.
            if (level.getBlockState(m.set(x, y - 1, z)).is(BlockTags.LEAVES)) {
                limit = Math.max(limit, steps + 2 * MAX_WALK_DOWN);
                continue;
            }
            return y;                                     // first genuine ground block
        }
        return Integer.MIN_VALUE;
    }

    /** A column this far below the ground on every side of it is a hole into a cave, not the ground. */
    private static final int PIT_DEPTH = 6;
    private static final int PIT_REACH = 4;

    /**
     * The ground a mountain is built on, for each column of a chunk, worked out before any of it is written: the
     * natural ground {@code natural[lx * 16 + lz]}, unless the column is the bottom of a hole. A cell walled in by
     * solid neighbours somewhere above its floor (a hole a block wide, a pocket under a roof) is built from the wall's
     * top; one with ground {@link #PIT_DEPTH} higher within {@link #PIT_REACH} on every side (a wider hole open to
     * the sky) from the rim. A big cave breaks the surface in holes a few blocks wide; a volcano built from the
     * bottom of each stood on the cave floor as a pillar of rock, the surface's tree on top. Only this chunk is
     * read, and before it is touched: a neighbour already raised by the mountain would pass for a wall, and the
     * answer would depend on which chunk came first. The foot of a cliff has low ground on its open side and is
     * left alone; a hole across a chunk line is only half seen.
     */
    public static int[] buildGround(LevelReader level, int minX, int minZ, int[] natural) {
        int[] out = new int[256];
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int[] dxs = {1, -1, 0, 0}, dzs = {0, 0, 1, -1};
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int i = lx * 16 + lz, ground = natural[i];
                out[i] = ground;
                if (ground == Integer.MIN_VALUE) continue;
                int x = minX + lx, z = minZ + lz;
                // Walled in: the highest level over the floor where three of the four neighbours are solid.
                int top = ground;
                for (int d = 0; d < 4; d++) {
                    int nx = lx + dxs[d], nz = lz + dzs[d];
                    if (nx >= 0 && nx < 16 && nz >= 0 && nz < 16 && natural[nx * 16 + nz] > top) top = natural[nx * 16 + nz];
                }
                boolean walled = false;
                for (int y = top; y > ground + 1 && !walled; y--) {
                    int solid = 0;
                    for (int d = 0; d < 4; d++) {
                        int nx = lx + dxs[d], nz = lz + dzs[d];
                        if (nx < 0 || nx >= 16 || nz < 0 || nz >= 16) continue;
                        if (isSolidGround(level.getBlockState(m.set(x + dxs[d], y, z + dzs[d])))) solid++;
                    }
                    if (solid >= 3) { out[i] = y; walled = true; }
                }
                if (walled) continue;
                // A wider hole: higher ground on every side within reach, as far as this chunk shows.
                int rim = Integer.MAX_VALUE, known = 0;
                boolean pit = true;
                for (int dx = -1; dx <= 1 && pit; dx++) {
                    for (int dz = -1; dz <= 1 && pit; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        int high = Integer.MIN_VALUE;
                        for (int r = 1; r <= PIT_REACH; r++) {
                            int nx = lx + dx * r, nz = lz + dz * r;
                            if (nx < 0 || nx >= 16 || nz < 0 || nz >= 16) break;
                            if (natural[nx * 16 + nz] > high) high = natural[nx * 16 + nz];
                        }
                        if (high == Integer.MIN_VALUE) continue;   // this side lies in the next chunk
                        known++;
                        if (high - ground < PIT_DEPTH) pit = false;
                        else if (high < rim) rim = high;
                    }
                }
                // At the chunk's edge only the inner half of the ground round a column is seen, and a hollow in a slope
                // read as a hole on every side it showed: built from that rim, the column stood up to twenty blocks over
                // its neighbours on a cone's flank. There the ground beside it in the chunk has to stand over it too.
                if (pit && known < 8 && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                        com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CUT_ROOFS)) {
                    for (int d = 0; d < 4 && pit; d++) {
                        int nx = lx + dxs[d], nz = lz + dzs[d];
                        if (nx >= 0 && nx < 16 && nz >= 0 && nz < 16 && natural[nx * 16 + nz] - ground < PIT_DEPTH) pit = false;
                    }
                }
                if (pit && known >= 5) out[i] = rim - 1;
            }
        }
        return out;
    }

    /**
     * The ground a mountain is built on in the relief world, for each column of a chunk: the ground the relief lays
     * there, read off the relief's own map and nothing in the chunk. {@link #buildGround} reads a column's
     * neighbours in the chunk, and under another mod's threaded decoration those neighbours could already stand
     * raised by the mountain when the column was read, so it was roofed at the finished flank's level and built from
     * there, a pillar fifty blocks over the flank and hollow to the natural ground. The column's own probed ground
     * is no safer: at a chunk's edge it read the neighbouring chunk's finished flank as its own ground and built the
     * same pillar from it (forty-six of them round one cone on the user's seed after the map was read only for
     * holes). So the map alone: a hole a carver opened is roofed at the surface, a column another mountain raised is
     * built up again from the map, which only lays rock over its rock.
     */
    public static int[] reliefGround(int minX, int minZ, int[] natural) {
        return reliefGround(minX, minZ, natural, null);
    }

    /** The same, each column's height to a fraction of a block left in {@code exact} where that is not null. */
    public static int[] reliefGround(int minX, int minZ, int[] natural, double[] exact) {
        int[] out = new int[256];
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int i = lx * 16 + lz, ground = natural[i];
                out[i] = ground;
                if (ground == Integer.MIN_VALUE && !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CONE_OVER_RIVERS)) continue;
                double level = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.level(minX + lx, minZ + lz);
                int map = (int) Math.floor(level);
                if (map != Integer.MIN_VALUE) out[i] = map;
                if (exact != null) exact[i] = level;
            }
        }
        return out;
    }

    private static boolean isSolidGround(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty() && !isVegetation(s) && !isTreePart(s);
    }

    /** True when the column carries standing fluid above its ground (a lake, sea or lava pool). */
    public static boolean hasFluidAbove(LevelReader level, int x, int z) {
        int g = groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        return !level.getBlockState(new BlockPos(x, g + 1, z)).getFluidState().isEmpty();
    }

    /**
     * Removes plant cover from a column so nothing is left to catch fire or float over a new basin.
     * Only ever clears {@link #isVegetation} blocks, so builds and trees are untouched. Written without
     * neighbour shape updates, which load edge chunks, so the top of a tall plant or cane is taken too.
     */
    public static void clearVegetation(net.minecraft.world.level.LevelAccessor level, int x, int groundY,
                                       int z, int height) {
        for (int dy = 1; dy <= height; dy++) {
            BlockPos p = new BlockPos(x, groundY + dy, z);
            BlockState s = level.getBlockState(p);
            if (s.isAir()) continue;
            if (!isVegetation(s)) return;   // hit something real: stop, do not tunnel upward
            level.setBlock(p, Blocks.AIR.defaultBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                            | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
            if (dy == height && level.getBlockState(p.above()).is(s.getBlock())) height++;
        }
    }

    /**
     * {@link #clearVegetation} for painting the ground under standing trees: stops at a leaf or a log as it stops at
     * a wall, so a tree at the edge of a sinter flat keeps its whole crown instead of losing the rows the paint
     * reached. Leaves count as vegetation elsewhere because a volcano's site clearing wants them gone.
     */
    public static void clearGroundCover(net.minecraft.world.level.LevelAccessor level, int x, int groundY,
                                        int z, int height) {
        for (int dy = 1; dy <= height; dy++) {
            BlockPos p = new BlockPos(x, groundY + dy, z);
            BlockState s = level.getBlockState(p);
            if (s.isAir()) continue;
            if (isTreePart(s) || !isVegetation(s)) return;
            level.setBlock(p, Blocks.AIR.defaultBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS
                            | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
            if (dy == height && level.getBlockState(p.above()).is(s.getBlock())) height++;
        }
    }
}
