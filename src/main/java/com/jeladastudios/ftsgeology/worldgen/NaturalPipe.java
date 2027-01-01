// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.util.SeedHash;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * The course of a pipe through the rock under a geyser or a hot spring (NATURAL_PIPES), as a pure function of the seed
 * and the place. A real geyser's plumbing is no drilled shaft: the water came up along joints and old fissures, so the
 * conduit wanders a block or two to one side and back, opens here and there into a side chamber (the "bubble trap" of
 * Lone Star's and Old Faithful's plumbing, where steam gathers before a play), and narrows to one block for its last
 * few under the mouth. It leaves the column it starts in and comes back into it at its top, so the mouth stays where it
 * was built.
 *
 * <p>The course is face-connected from bottom to top, and climbs one column across at most per block up and on one
 * axis at a time, so the cell straight up or one across and up is always the next one: what VentPathfinder follows,
 * and water can run all of it. It is held inside the bounds given (its chunk, less a block for the skin round it).</p>
 */
public final class NaturalPipe {

    private NaturalPipe() {}

    /** How far the course may wander from its column, blocks, for a long pipe. */
    static final int WANDER = 2;
    /** Blocks straight at the top, under the mouth, and at the bottom, over the source. */
    static final int STRAIGHT_TOP = 4, STRAIGHT_BOTTOM = 2;
    /** Side chambers along a long pipe, and the length a pipe needs per chamber. */
    static final int MOST_CHAMBERS = 2, CHAMBER_EVERY = 40;

    /**
     * The cells of a pipe from {@code bottom} to {@code top} (both in) under x, z, bottom first.
     *
     * @param chambers whether it opens into side chambers along the way
     */
    public static List<BlockPos> course(long seed, int x, int z, int bottom, int top, boolean chambers,
                                        int minX, int maxX, int minZ, int maxZ) {
        LinkedHashSet<BlockPos> out = new LinkedHashSet<>();
        int len = top - bottom;
        if (len < 1) {
            out.add(new BlockPos(x, bottom, z));
            return new ArrayList<>(out);
        }
        // The bounds always hold the column itself: one at a chunk's edge wanders only inwards.
        minX = Math.min(minX, x);
        maxX = Math.max(maxX, x);
        minZ = Math.min(minZ, z);
        maxZ = Math.max(maxZ, z);
        double amp = Math.min(WANDER, len / 12.0);
        double lx1 = 18 + 14 * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A1L)), lx2 = 8 + 5 * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A2L));
        double lz1 = 18 + 14 * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A3L)), lz2 = 8 + 5 * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A4L));
        double px1 = Mth.TWO_PI * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A5L)), px2 = Mth.TWO_PI * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A6L));
        double pz1 = Mth.TWO_PI * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A7L)), pz2 = Mth.TWO_PI * SeedHash.rand01(SeedHash.hash(seed, x, z, 0x51A8L));
        int cx = x, cz = z;
        out.add(new BlockPos(cx, bottom, cz));
        for (int y = bottom + 1; y <= top; y++) {
            double env = Mth.clamp(Math.min((y - bottom - STRAIGHT_BOTTOM) / 6.0, (top - STRAIGHT_TOP - y) / 6.0), 0.0, 1.0);
            int wx = x + (int) Math.round(amp * env * (0.7 * Math.sin(Mth.TWO_PI * y / lx1 + px1) + 0.3 * Math.sin(Mth.TWO_PI * y / lx2 + px2)));
            int wz = z + (int) Math.round(amp * env * (0.7 * Math.sin(Mth.TWO_PI * y / lz1 + pz1) + 0.3 * Math.sin(Mth.TWO_PI * y / lz2 + pz2)));
            wx = Mth.clamp(wx, minX, maxX);
            wz = Mth.clamp(wz, minZ, maxZ);
            // One block across at most, on one axis: the other waits for the next block up.
            if (wx != cx) {
                out.add(new BlockPos(cx, y, cz));
                cx += Integer.signum(wx - cx);
            } else if (wz != cz) {
                out.add(new BlockPos(cx, y, cz));
                cz += Integer.signum(wz - cz);
            }
            out.add(new BlockPos(cx, y, cz));
        }
        // Back in its own column at the top: the loop's last blocks are straight, but a clamp may have held it off.
        while (cx != x || cz != z) {
            if (cx != x) cx += Integer.signum(x - cx);
            else cz += Integer.signum(z - cz);
            out.add(new BlockPos(cx, top, cz));
        }
        List<BlockPos> cells = new ArrayList<>(out);
        if (chambers) addChambers(seed, x, z, bottom, top, cells, out, minX, maxX, minZ, maxZ);
        return cells;
    }

    /**
     * Side chambers: two blocks high, two or three long, off one side of the course in its lower two thirds, joined to it
     * along a face. One for every {@link #CHAMBER_EVERY} blocks of pipe, at the most {@link #MOST_CHAMBERS}.
     */
    private static void addChambers(long seed, int x, int z, int bottom, int top, List<BlockPos> cells,
                                    LinkedHashSet<BlockPos> in, int minX, int maxX, int minZ, int maxZ) {
        int n = Math.min(MOST_CHAMBERS, (top - bottom) / CHAMBER_EVERY);
        for (int k = 0; k < n; k++) {
            long h = SeedHash.hash(seed, x, z, 0xC4A3L + k);
            int y = bottom + STRAIGHT_BOTTOM + 2 + (int) (SeedHash.rand01(h) * ((top - bottom) * 2 / 3 - STRAIGHT_BOTTOM - 2));
            // Where the course climbs straight for three blocks, so the vent's trace goes on up past the chamber
            // and never turns into it.
            BlockPos at = null;
            for (int t = 0; t < 12 && at == null; t++) {
                int yy = y + (t % 2 == 0 ? t / 2 : -(t / 2 + 1));
                BlockPos a = only(cells, yy), b = only(cells, yy + 1), c = only(cells, yy + 2);
                if (a != null && b != null && c != null && a.getX() == b.getX() && b.getX() == c.getX()
                        && a.getZ() == b.getZ() && b.getZ() == c.getZ()) at = a;
            }
            if (at == null) continue;
            int side = (int) (SeedHash.rand01(h * 31 + 7) * 4);
            int dx = side == 0 ? 1 : side == 1 ? -1 : 0, dz = side == 2 ? 1 : side == 3 ? -1 : 0;
            int length = 2 + (SeedHash.rand01(h * 17 + 3) < 0.5 ? 0 : 1);
            List<BlockPos> room = new ArrayList<>();
            boolean fits = true;
            for (int i = 1; i <= length && fits; i++) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos p = at.offset(dx * i, dy, dz * i);
                    if (p.getX() < minX || p.getX() > maxX || p.getZ() < minZ || p.getZ() > maxZ || p.getY() >= top - STRAIGHT_TOP) fits = false;
                    room.add(p);
                }
            }
            if (!fits) continue;
            for (BlockPos p : room) if (in.add(p)) cells.add(p);
        }
    }

    /** The one cell of the course at this height, or null where it has none or more than one there. */
    private static BlockPos only(List<BlockPos> cells, int y) {
        BlockPos found = null;
        for (BlockPos c : cells) {
            if (c.getY() != y) continue;
            if (found != null) return null;
            found = c;
        }
        return found;
    }

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * Lays a course: every open side round it (a cave, a crack, water) skinned first, then its cells set to water, so it
     * stands closed and Flowing Fluids has nowhere to run it out to. The cell over the top one is left as it is (the
     * pool's floor or the cone's throat). A cell that is bedrock, a block entity or a player's block stops the course
     * there: what is under it is laid, nothing over it. Nor is the bottom cell's floor skinned: the pipe opens into what
     * it rises from (a geyser's chamber, a spring's reservoir).
     *
     * @return the cells set to water
     */
    public static int lay(ServerLevel level, List<BlockPos> cells, BlockState skin) {
        return lay(level, cells, skin, null);
    }

    /** A pipe's way and the deposit it is skinned in. */
    public record Laid(List<BlockPos> cells, BlockState skin) {}

    /**
     * Lays a spring's pipe ({@code cells}, skinned in {@code skin}) together with the pipes of the springs round it
     * ({@code others}, SHARED_PIPES): no skin is set in any of their cells, nor in the column of a chamber under one (the
     * three blocks under its first cell, where it opens into its source's chamber), and each of theirs is laid again, so
     * where this spring's chamber was sealed across one or another's skin closed it, it runs whole again.
     *
     * @return this pipe's cells set to water
     */
    public static int layShared(ServerLevel level, List<BlockPos> cells, BlockState skin, List<Laid> others) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet keep = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        keepAll(keep, cells);
        for (Laid o : others) keepAll(keep, o.cells());
        for (Laid o : others) lay(level, o.cells(), o.skin(), keep);
        return lay(level, cells, skin, keep);
    }

    private static void keepAll(it.unimi.dsi.fastutil.longs.LongOpenHashSet keep, List<BlockPos> cells) {
        if (cells.isEmpty()) return;
        for (BlockPos p : cells) keep.add(p.asLong());
        BlockPos first = cells.get(0);
        for (int dy = 1; dy <= 3; dy++) keep.add(first.below(dy).asLong());
    }

    /** {@link #lay(ServerLevel, List, BlockState)}, setting no skin in a cell of {@code keep} (null for none). */
    static int lay(ServerLevel level, List<BlockPos> cells, BlockState skin, it.unimi.dsi.fastutil.longs.LongOpenHashSet keep) {
        List<BlockPos> laid = new ArrayList<>(cells.size());
        int stopAt = Integer.MAX_VALUE;
        for (BlockPos p : cells) if (!fits(level.getBlockState(p))) stopAt = Math.min(stopAt, p.getY());
        java.util.Set<Long> in = new java.util.HashSet<>();
        for (BlockPos p : cells) {
            if (p.getY() >= stopAt) continue;
            laid.add(p);
            in.add(p.asLong());
        }
        int bottom = Integer.MAX_VALUE;
        for (BlockPos p : laid) bottom = Math.min(bottom, p.getY());
        for (BlockPos p : laid) {
            for (Direction d : Direction.values()) {
                if (d == Direction.UP || d == Direction.DOWN && p.getY() == bottom) continue;
                BlockPos q = p.relative(d);
                if (in.contains(q.asLong()) || keep != null && keep.contains(q.asLong())) continue;
                BlockState s = level.getBlockState(q);
                if (!(s.isAir() || !s.getFluidState().isEmpty() || TerrainProbe.isVegetation(s))) continue;
                if (s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s) && s.getFluidState().isEmpty()) continue;
                if (!s.getFluidState().isEmpty()) level.setBlock(q, Blocks.AIR.defaultBlockState(),
                        com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
                level.setBlock(q, skin, FLAGS);
            }
        }
        BlockState water = Blocks.WATER.defaultBlockState();
        int set = 0;
        for (BlockPos p : laid) {
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.WATER) && s.getFluidState().isSource()) continue;
            if (!s.getFluidState().isEmpty()) level.setBlock(p, Blocks.AIR.defaultBlockState(),
                    com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
            level.setBlock(p, water, FLAGS);
            set++;
        }
        return set;
    }

    /** Whether a pipe may take this block: not bedrock, a block entity or a player's. */
    static boolean fits(BlockState s) {
        return !s.is(Blocks.BEDROCK) && !s.hasBlockEntity() && !(EruptionHandler.isPlayerPlaced(s) && s.getFluidState().isEmpty());
    }
}
