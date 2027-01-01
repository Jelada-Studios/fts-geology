// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.WaterWake;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * A stratovolcano's summit blown off in its Plinian eruption, for good: in the main blast the top of the cone goes up
 * as ash and the crater opens wide (Mount St Helens lost some 400 metres of its summit in 1980, Pinatubo some 260 in
 * 1991; at the relief scale's ten metres a block, thirty to forty blocks). The summit's land is cut down to a new,
 * lower rim ({@link #DEPTH} under the old top, more by the eruption's seed), a wide ragged crater inside it, broken
 * down on one side ({@link BlastCrater}), with a glowing vent, the cut running out over the flanks until it meets them; what is left at the top is tuff, the rock
 * the blast's own ash welds into.
 *
 * <p>Each column's cut is worked out from the place alone (the summit, its depth, the seed), so it does not matter in
 * what order or when the summit's chunks are cut: those loaded at the main blast are cut over the next ticks, to a time
 * budget, the land round each loaded first ({@code ringLoaded}); those not loaded are cut when they are. The record is
 * kept with the world, and a blown summit is never raised again: not after a quake (VolcanoCoreBlockEntity), and where
 * a large volcano's summit is finished after the blast (VolcanoBuilder.finishFieldVolcano), its cut is done again
 * after that.</p>
 *
 * <p>The blocks are written straight into their chunks, and the water beside each is told to run ({@link WaterWake}): a
 * summit with a lake in its crater is cut a chunk at a time, the lake ran down into the part already cut, and once the
 * rest of it was cut away that water stood in the air over the new bowl in walls as high as the old summit, straight
 * along the chunks' edges. A summit an older version blew is looked over for such water once ({@link #settle}).</p>
 */
public final class SummitBlast {
    /** How far under the old top the new rim lies, at the least, and how much more at the most, blocks. */
    static final int DEPTH = 30, MORE = 10;
    /** The new crater's radius, and how deep its bowl goes under the rim, blocks. */
    static final double CRATER = 42, BOWL = 18;
    /** How steeply the cut rises outward from the rim, over the flanks (blocks up a block out). */
    static final double SLOPE = 0.55;
    /** How far out from the summit anything is cut, at most, blocks. */
    public static final int REACH = 96;
    /** Nanoseconds a tick the cutting may take. */
    private static final long BUDGET = 2_000_000L;

    private SummitBlast() {}

    /** One summit blown: where, its old top, how deep the rim goes, the seed of its roughness, when (game tick). */
    static final class Blown {
        int x, z, top, depth;
        long seed, at;
        final LongSet done = new LongOpenHashSet();
        boolean complete;
        /** Whether the new crater has been given its lava lake ({@link #layLake}). */
        boolean lake;
        /** Blown by /geology plinian, not by the volcano itself: not counted in the gap between a volcano's own. */
        boolean commanded;
        /** The chunk being cut and the next row of it (not saved: a row cut again only reads what is already down). */
        long cursorKey = Long.MIN_VALUE;
        int cursorRow;
        /** Its chunks, the nearest the summit first (worked out once; not saved). */
        long[] order;
        /**
         * Cut to the ragged crater ({@link BlastCrater}). A summit an older version blew keeps the round bowl it was cut
         * to: cut again after a quake or a rebuild it must come out as it stands.
         */
        boolean ragged;
        /** Whether no water can hang over its bowl: cut by a version that wakes it, or looked over since. */
        boolean settled = true;
        /** The chunks looked over so far where it was not (not saved: water woken twice only looks round itself twice). */
        final LongSet looked = new LongOpenHashSet();
    }

    /** A summit's chunks in reach, the nearest first: the bowl round the vent is down before the flanks. */
    private static long[] order(Blown b) {
        java.util.List<long[]> keys = new java.util.ArrayList<>();
        for (int cx = (b.x - reach(b)) >> 4; cx <= (b.x + reach(b)) >> 4; cx++) {
            for (int cz = (b.z - reach(b)) >> 4; cz <= (b.z + reach(b)) >> 4; cz++) {
                long d = (long) (cx * 16 + 8 - b.x) * (cx * 16 + 8 - b.x) + (long) (cz * 16 + 8 - b.z) * (cz * 16 + 8 - b.z);
                keys.add(new long[]{(long) cx << 32 | (cz & 0xFFFFFFFFL), d});
            }
        }
        keys.sort(java.util.Comparator.comparingLong(k -> k[1]));
        long[] out = new long[keys.size()];
        for (int i = 0; i < out.length; i++) out[i] = keys.get(i)[0];
        return out;
    }

    /** How far out a blown summit is cut: the ragged ones have a valley running out of them. */
    private static int reach(Blown b) {
        return b.ragged ? BlastCrater.REACH : REACH;
    }

    /** The new top of a column of a blown summit by the shape that summit has, or Integer.MAX_VALUE where nothing is cut. */
    private static int cut(Blown b, int x, int z) {
        return b.ragged ? BlastCrater.cut(b.top, b.depth, b.seed, x, z, x - b.x, z - b.z)
                : cut(b.top, b.depth, b.seed, x, z, x - b.x, z - b.z);
    }

    /**
     * The round bowl of the summits older versions blew: the new top of a column {@code dx, dz} blocks from the summit, or
     * Integer.MAX_VALUE where nothing is cut.
     */
    static int cut(int top, int depth, long seed, int x, int z, int dx, int dz) {
        double r = Math.sqrt((double) dx * dx + (double) dz * dz);
        if (r > REACH) return Integer.MAX_VALUE;
        double rim = top - depth;
        double g = r <= CRATER ? rim - BOWL * (1 - (r / CRATER) * (r / CRATER)) : rim + (r - CRATER) * SLOPE;
        // A rough cut, not a turned one: a few blocks up and down over some eight-block cells.
        g += 4 * (rough(seed, x, z) - 0.5);
        return (int) Math.floor(g);
    }

    /** Smooth noise 0 to 1 over cells eight blocks across. */
    static double rough(long seed, int x, int z) {
        double fx = x / 8.0, fz = z / 8.0;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double tx = fx - ix, tz = fz - iz;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = SeedHash.rand01(SeedHash.hash(seed, ix, iz, 0x5B1A57L));
        double b = SeedHash.rand01(SeedHash.hash(seed, ix + 1, iz, 0x5B1A57L));
        double c = SeedHash.rand01(SeedHash.hash(seed, ix, iz + 1, 0x5B1A57L));
        double d = SeedHash.rand01(SeedHash.hash(seed, ix + 1, iz + 1, 0x5B1A57L));
        return (a + (b - a) * tx) * (1 - tz) + (c + (d - c) * tx) * tz;
    }

    /**
     * A summit to blow at game tick {@code at} (the eruption's main blast): its old top {@code top} at x, z. Once a
     * world, per summit: one already blown keeps its first cut.
     */
    public static void plan(ServerLevel level, int x, int z, int top, long seed, long at) {
        plan(level, x, z, top, seed, at, false);
    }

    /** The same, {@code commanded} for one /geology plinian blows (not counted in {@link #gapPassed}). */
    public static void plan(ServerLevel level, int x, int z, int top, long seed, long at, boolean commanded) {
        Store s = Store.of(level);
        if (blown(level, x, z)) return;
        Blown b = new Blown();
        b.x = x;
        b.z = z;
        b.top = top;
        b.seed = seed;
        b.depth = depthOf(seed);
        b.at = at;
        b.commanded = commanded;
        b.ragged = true;
        s.all.add(b);
        s.setDirty();
        GeysersMod.LOGGER.info("Summit at {}, {} (top {}) to be blown {} blocks down at tick {}", x, z, top, b.depth, at);
    }

    /**
     * The summit's top round its vent: the highest ground within a crater's width where it is loaded (the rim, over a
     * vent down in its crater), else {@code fallback}. The cut is measured down from it.
     */
    public static int topAround(ServerLevel level, int x, int z, int fallback) {
        int top = Integer.MIN_VALUE;
        for (int dx = -36; dx <= 36; dx += 4) {
            for (int dz = -36; dz <= 36; dz += 4) {
                if (dx * dx + dz * dz > 36 * 36) continue;
                // A chunk loaded whole only: one still loading is not waited for.
                var chunk = level.getChunkSource().getChunkNow((x + dx) >> 4, (z + dz) >> 4);
                if (chunk == null) continue;
                top = Math.max(top, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (x + dx) & 15, (z + dz) & 15));
            }
        }
        return top == Integer.MIN_VALUE ? fallback : Math.max(top, fallback);
    }

    /**
     * Whether no volcano in the level has drawn or blown a Plinian eruption of its own for {@code ticks} (the gap
     * between them); the ones /geology plinian started do not count, so players starting them by hand do not keep the
     * mountains from theirs.
     */
    public static boolean gapPassed(ServerLevel level, long ticks) {
        Store s = Store.of(level);
        return gapPassed(level.getGameTime(), s.reserved, s.all, ticks);
    }

    static boolean gapPassed(long now, long reserved, List<Blown> all, long ticks) {
        if (reserved != Long.MIN_VALUE && now - reserved < ticks) return false;
        for (Blown b : all) {
            if (!b.commanded && now - b.at < ticks) return false;
        }
        return true;
    }

    /**
     * Whether a world that has run {@code gameTime} ticks (its own clock, which /time set does not move) has run
     * {@code minDays} game days of 24,000 ticks: before then no volcano draws a Plinian eruption of its own.
     */
    public static boolean worldOldEnough(long gameTime, double minDays) {
        return minDays <= 0 || gameTime >= (long) (minDays * 24_000);
    }

    /** A Plinian eruption drawn now (a volcano waking for one): the gap to the next is counted from here. */
    public static void reserve(ServerLevel level) {
        Store s = Store.of(level);
        s.reserved = level.getGameTime();
        s.setDirty();
    }

    /** How far under its old top a summit's new rim lies, blocks, for the eruption's seed. */
    public static int depthOf(long seed) {
        return DEPTH + (int) Math.floor(SeedHash.rand01(SeedHash.hash(seed, 0, 0, 0x5B1A58L)) * (MORE + 1));
    }

    /** The new crater's floor in the middle of the bowl, under a summit whose old top was {@code top}. */
    public static int bowlFloor(int top, long seed, int x, int z) {
        return BlastCrater.floor(top, depthOf(seed), seed, x, z);
    }

    /**
     * How deep the lava stands over the new crater's lowest floor, how far from the vent its lake is looked for, blocks,
     * and how long after the blast it wells up, ticks.
     */
    static final int LAKE_DEPTH = 2, LAKE_REACH = 26, LAKE_AFTER = 2400;

    /**
     * The columns of the lava lake a blown summit's crater gets, {x, z, floor} each: from the vent out over every
     * column of the bowl whose floor lies under the lake's line ({@link #LAKE_DEPTH} over the floor at the vent), as
     * far as they join. The bowl rises from its middle, so the lake is held by the ground all round it.
     */
    static List<int[]> lakeColumns(int top, int depth, long seed, int x, int z) {
        int line = cut(top, depth, seed, x, z, 0, 0) + LAKE_DEPTH;
        List<int[]> out = new ArrayList<>();
        LongSet seen = new LongOpenHashSet();
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        queue.add(new int[]{0, 0});
        seen.add(0L);
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            int g = cut(top, depth, seed, x + c[0], z + c[1], c[0], c[1]);
            if (g >= line) continue;
            out.add(new int[]{x + c[0], z + c[1], g});
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = c[0] + d[0], nz = c[1] + d[1];
                if (nx * nx + nz * nz > LAKE_REACH * LAKE_REACH) continue;
                if (seen.add((long) nx << 32 | (nz & 0xFFFFFFFFL))) queue.add(new int[]{nx, nz});
            }
        }
        return out;
    }

    /**
     * The lava lake of a blown summit's new crater. The blast took the old crater and its lake with it and left the
     * vent a single block of lava in the middle of a bare bowl of tuff, for good; a volcano that has blown its top
     * off fills the bottom of the new crater with lava again as it settles. Laid once, {@link #LAKE_AFTER} after the
     * blast, when the bowl is cut and its land loaded; only where a volcano's core stands under it, which keeps the
     * lake's cells as its own lava from then on (they are filled again after a quake and not cooled with the rest).
     *
     * @return whether it is done with (laid, or nothing to lay); false to try again later
     */
    private static boolean layLake(ServerLevel level, Blown b) {
        for (int cx = (b.x - LAKE_REACH) >> 4; cx <= (b.x + LAKE_REACH) >> 4; cx++) {
            for (int cz = (b.z - LAKE_REACH) >> 4; cz <= (b.z + LAKE_REACH) >> 4; cz++) {
                if (!b.complete && !b.done.contains((long) cx << 32 | (cz & 0xFFFFFFFFL))) return false;
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        int floor = cut(b, b.x, b.z);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        net.minecraft.world.level.block.entity.BlockEntity core = null;
        for (int y = floor; y > floor - 96 && y > level.getMinBuildHeight() && core == null; y--) {
            var be = level.getBlockEntity(m.set(b.x, y, b.z));
            if (be instanceof com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity) core = be;
        }
        // An eruption set off where no volcano stands leaves a bare bowl.
        if (core == null) return true;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet cells = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        BlockState lava = Blocks.LAVA.defaultBlockState();
        List<int[]> columns = b.ragged ? BlastCrater.lake(b.top, b.depth, b.seed, b.x, b.z)
                : lakeColumns(b.top, b.depth, b.seed, b.x, b.z);
        int line = b.ragged ? BlastCrater.line(b.top, b.depth, b.seed, b.x, b.z) : floor + LAKE_DEPTH;
        // The lake's bed and shore as the world has them, not as the cut reckons them: a hollow the cut opened under
        // the bowl, or ground that already lay lower than the cut at the lake's edge, is closed with tuff first, or
        // the lava would run out of the crater.
        LongSet in = new LongOpenHashSet();
        for (int[] c : columns) in.add((long) c[0] << 32 | (c[1] & 0xFFFFFFFFL));
        for (int[] c : columns) {
            plug(level, m.set(c[0], c[2], c[1]));
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = c[0] + d[0], nz = c[1] + d[1];
                if (in.contains((long) nx << 32 | (nz & 0xFFFFFFFFL))) continue;
                for (int y = c[2] + 1; y <= line; y++) plug(level, m.set(nx, y, nz));
            }
        }
        for (int[] c : columns) {
            for (int y = c[2] + 1; y <= line; y++) {
                BlockState here = level.getBlockState(m.set(c[0], y, c[1]));
                if (!here.isAir() && !here.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) continue;
                level.setBlock(m, lava, Block.UPDATE_CLIENTS);
                cells.add(m.asLong());
            }
        }
        CompoundTag kept = core.saveWithoutMetadata();
        for (long c : kept.getLongArray("MoltenCells")) cells.add(c);
        kept.putLongArray("MoltenCells", cells.toLongArray());
        core.load(kept);
        core.setChanged();
        GeysersMod.LOGGER.info("Summit at {}, {}: its new crater's lava lake, {} cells at {}", b.x, b.z, cells.size(), line);
        return true;
    }

    /** Closes an empty place in the lava lake's bed or shore with tuff: air, or what gives way to a block (not lava). */
    private static void plug(ServerLevel level, BlockPos p) {
        BlockState here = level.getBlockState(p);
        if (here.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) || !(here.isAir() || here.canBeReplaced())) return;
        level.setBlock(p, Blocks.TUFF.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Whether a summit within a crater's width of x, z has been blown (or is to be): it is not raised again. */
    public static boolean blown(ServerLevel level, int x, int z) {
        for (Blown b : Store.of(level).all) {
            if (Math.hypot(b.x - x, b.z - z) < CRATER) return true;
        }
        return false;
    }

    /**
     * A summit whose eruption was stopped or cut off before its main blast: not blown after all. One already due is
     * left as it is (its cut may be under way).
     */
    public static void cancel(ServerLevel level, int x, int z) {
        Store s = Store.of(level);
        long now = level.getGameTime();
        if (s.all.removeIf(b -> now < b.at && Math.hypot(b.x - x, b.z - z) < CRATER)) {
            s.setDirty();
            GeysersMod.LOGGER.info("Summit at {}, {} not blown: its eruption stopped before the blast", x, z);
        }
    }

    /** A summit finished after it was blown (a large volcano's, built when its land loaded): cut again. */
    public static void redo(ServerLevel level, int x, int z) {
        Store s = Store.of(level);
        for (Blown b : s.all) {
            if (Math.hypot(b.x - x, b.z - z) >= CRATER) continue;
            b.done.clear();
            b.complete = false;
            // Cut again, its lake goes with the cut: laid again after.
            b.lake = false;
            s.setDirty();
        }
    }

    /** Cuts what is due and loaded, to the tick's budget. */
    static void tick(ServerLevel level) {
        Store s = Store.of(level);
        if (s.all.isEmpty()) return;
        long now = level.getGameTime(), began = System.nanoTime();
        for (Blown b : s.all) {
            if (!b.lake && now >= b.at + LAKE_AFTER && now % 20 == 0 && layLake(level, b)) {
                b.lake = true;
                s.setDirty();
            }
            if (b.complete && !b.settled && now % 20 == 0) settle(level, s, b);
            if (b.complete || now < b.at) continue;
            if (b.order == null) b.order = order(b);
            boolean left = false;
            for (long key : b.order) {
                {
                    int cx = (int) (key >> 32), cz = (int) key;
                    if (b.done.contains(key)) continue;
                    if (!touches(b, cx, cz)) {
                        b.done.add(key);
                        continue;
                    }
                    left = true;
                    if (System.nanoTime() - began > BUDGET) return;
                    if (!level.hasChunk(cx, cz) || !CalderaAftermath.ringLoaded(level, cx, cz)) continue;
                    // A row of the chunk at a time, to the tick's budget: one chunk cut whole held a tick up.
                    if (b.cursorKey != key) {
                        b.cursorKey = key;
                        b.cursorRow = 0;
                    }
                    if (!cutChunk(level, b, cx, cz, began)) return;
                    b.cursorKey = Long.MIN_VALUE;
                    b.done.add(key);
                    s.setDirty();
                    // The far view draws the mountain without its summit too, not whole until somebody walks up it.
                    com.jeladastudios.ftsgeology.compat.dh.DhRefreshQueue.add(level, cx, cz);
                }
            }
            if (!left) {
                b.complete = true;
                s.setDirty();
                GeysersMod.LOGGER.info("Summit at {}, {} blown: {} blocks down", b.x, b.z, b.depth);
            }
        }
    }

    /** How far under the cut's own surface water beside it is woken too: a lake cut through at the cut's edge. */
    private static final int UNDER_CUT = 4;

    /**
     * Wakes what water stands over the bowl of a summit an older version blew, a chunk a second as they are in memory: that
     * version left the water of a crater's lake hanging in the air. Done once for a summit, when all its chunks have been
     * looked over.
     */
    private static void settle(ServerLevel level, Store s, Blown b) {
        if (b.order == null) b.order = order(b);
        boolean left = false;
        for (long key : b.order) {
            int cx = (int) (key >> 32), cz = (int) key;
            if (b.looked.contains(key)) continue;
            if (!touches(b, cx, cz)) {
                b.looked.add(key);
                continue;
            }
            left = true;
            if (!level.hasChunk(cx, cz) || !CalderaAftermath.ringLoaded(level, cx, cz)) continue;
            b.looked.add(key);
            net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (int c = 0; c < 256; c++) {
                int x = cx * 16 + (c >> 4), z = cz * 16 + (c & 15);
                int g = cut(b, x, z);
                if (g == Integer.MAX_VALUE) continue;
                for (int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15); y > g - UNDER_CUT; y--) {
                    WaterWake.wake(level, m.set(x, y, z), chunk.getFluidState(m));
                }
            }
            return;
        }
        if (left) return;
        b.settled = true;
        b.looked.clear();
        s.setDirty();
    }

    /** Whether any column of the chunk is within reach of the summit. */
    private static boolean touches(Blown b, int cx, int cz) {
        double nx = Math.max(cx * 16, Math.min(b.x, cx * 16 + 15)), nz = Math.max(cz * 16, Math.min(b.z, cz * 16 + 15));
        return Math.hypot(nx - b.x, nz - b.z) <= reach(b);
    }

    /**
     * Cuts a chunk's columns down to the new summit's surface, from the row its cursor is at, a row at a time to the
     * tick's budget from {@code began}.
     *
     * @return whether the whole chunk is cut
     */
    private static boolean cutChunk(ServerLevel level, Blown b, int cx, int cz, long began) {
        LongSet built = com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState(), tuff = Blocks.TUFF.defaultBlockState();
        for (int dx = b.cursorRow; dx < 16; dx++) {
            if (dx > b.cursorRow && System.nanoTime() - began > BUDGET) {
                b.cursorRow = dx;
                return false;
            }
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                int g = cut(b, x, z);
                if (g == Integer.MAX_VALUE) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                // The summit's middle: a volcano's core left under the new floor keeps only what the cut left of its
                // crater and vents.
                if (x == b.x && z == b.z) fixCoreBelow(level, b, g);
                if (top <= g) continue;
                boolean player = false;
                for (int y = g; y <= top && !player; y++) player = built.contains(BlockPos.asLong(x, y, z));
                if (player) continue;
                BlockPos core = null;
                for (int y = top; y > g; y--) {
                    BlockState here = level.getBlockState(m.set(x, y, z));
                    if (here.isAir() || here.is(Blocks.BEDROCK)) continue;
                    // The volcano's own core, in the way of the cut: moved down under the new crater's floor, its vent
                    // over it, so the mountain stays alive (VolcanoCoreBlockEntity reads its summit as the block above).
                    if (core == null && level.getBlockEntity(m) instanceof com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity) {
                        core = m.immutable();
                        continue;
                    }
                    set(level, chunk, m, air);
                }
                if (core != null) moveCore(level, b, core, new BlockPos(x, g - 1, z));
                // The new ground: tuff, the vent glowing in the middle of the bowl.
                BlockState floor = level.getBlockState(m.set(x, g, z));
                if (!floor.isAir() && floor.getFluidState().isEmpty() && !floor.is(Blocks.BEDROCK) && !floor.hasBlockEntity()) {
                    double r = Math.hypot(x - b.x, z - b.z);
                    set(level, chunk, m, r < 5 ? Blocks.MAGMA_BLOCK.defaultBlockState() : tuff);
                }
            }
        }
        return true;
    }

    /** A volcano's core in the summit's middle under the new floor (not in the cut's way): its cells put right. */
    private static void fixCoreBelow(ServerLevel level, Blown b, int g) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = g; y > g - 96 && y > level.getMinBuildHeight(); y--) {
            var be = level.getBlockEntity(m.set(b.x, y, b.z));
            if (be instanceof com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity) {
                CompoundTag kept = be.saveWithoutMetadata();
                if (keepCut(b, kept, null)) {
                    be.load(kept);
                    be.setChanged();
                }
                return;
            }
        }
    }

    /**
     * A core's record of its crater lake, vents, fumaroles and seal, cut to what the blast left: cells now in the air
     * over the new ground dropped (an eruption laid lava back on them, hanging over the bowl), the new vent
     * ({@code vent}, if moved) its lake.
     *
     * @return whether anything changed
     */
    static boolean keepCut(Blown b, CompoundTag tag, BlockPos vent) {
        boolean changed = false;
        boolean lidLost = false;
        for (String key : new String[]{"MoltenCells", "SurfaceVents", "Fumaroles", "SealCells", "CrustCells"}) {
            long[] cells = tag.getLongArray(key);
            it.unimi.dsi.fastutil.longs.LongArrayList kept = new it.unimi.dsi.fastutil.longs.LongArrayList();
            for (long c : cells) {
                BlockPos p = BlockPos.of(c);
                int g = cut(b, p.getX(), p.getZ());
                if (g == Integer.MAX_VALUE || p.getY() <= g) kept.add(c);
            }
            if (key.equals("MoltenCells") && vent != null) kept.add(vent.asLong());
            if (kept.size() != cells.length || vent != null && key.equals("MoltenCells")) {
                tag.putLongArray(key, kept.toLongArray());
                changed = true;
                lidLost |= key.equals("CrustCells");
            }
        }
        // The crust over the old lake went with it: the new lake's quiet is counted from now.
        if ((lidLost || vent != null) && tag.getInt("QuietTicks") > 0) {
            tag.putInt("QuietTicks", 0);
            changed = true;
        }
        // A seal with nothing left to seal: the crater open.
        if (tag.getBoolean("Sealed") && tag.getLongArray("SealCells").length == 0) {
            tag.putBoolean("Sealed", false);
            changed = true;
        }
        return changed;
    }

    /**
     * A volcano's core moved, with all it keeps, to {@code to}; lava over it for its vent, its crater and vents cut to
     * what is left ({@link #keepCut}).
     */
    private static void moveCore(ServerLevel level, Blown b, BlockPos from, BlockPos to) {
        var be = level.getBlockEntity(from);
        if (be == null) return;
        CompoundTag kept = be.saveWithoutMetadata();
        keepCut(b, kept, to.above());
        BlockState state = level.getBlockState(from);
        level.removeBlockEntity(from);
        level.setBlock(from, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(to, state, Block.UPDATE_ALL);
        var moved = level.getBlockEntity(to);
        if (moved != null) {
            moved.load(kept);
            moved.setChanged();
        }
        level.setBlock(to.above(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
        GeysersMod.LOGGER.info("Volcano core moved from {} to {} under its blown summit", from, to);
    }

    /** A block written into the chunk itself, as the collapse writes it (CalderaCollapse.move), the water beside it woken. */
    private static void set(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, BlockPos.MutableBlockPos at,
                            BlockState to) {
        BlockState here = level.getBlockState(at);
        if (here.hasBlockEntity() || net.minecraft.world.entity.ai.village.poi.PoiTypes.forState(here).isPresent()) {
            level.setBlock(at, to, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        } else if (chunk.setBlockState(at, to, true) != null) {
            level.getChunkSource().blockChanged(at);
        }
        WaterWake.after(level, at, to);
    }

    static final class Store extends SavedData {
        final List<Blown> all = new ArrayList<>();
        /** When a Plinian eruption was last drawn (a volcano waking for one), game tick; MIN_VALUE none. */
        long reserved = Long.MIN_VALUE;

        static Store of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_blown_summits");
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            for (Tag t : tag.getList("Summits", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) t;
                Blown b = new Blown();
                b.x = c.getInt("X");
                b.z = c.getInt("Z");
                b.top = c.getInt("Top");
                b.depth = c.getInt("Depth");
                b.seed = c.getLong("Seed");
                b.at = c.getLong("At");
                b.complete = c.getBoolean("Complete");
                b.lake = c.getBoolean("Lake");
                b.settled = c.getBoolean("Settled");
                b.ragged = c.getBoolean("Ragged");
                // One kept before this was known counts as a volcano's own: the gap is kept, not lost.
                b.commanded = c.getBoolean("Commanded");
                for (long k : c.getLongArray("Done")) b.done.add(k);
                s.all.add(b);
            }
            if (tag.contains("Reserved")) s.reserved = tag.getLong("Reserved");
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Blown b : all) {
                CompoundTag c = new CompoundTag();
                c.putInt("X", b.x);
                c.putInt("Z", b.z);
                c.putInt("Top", b.top);
                c.putInt("Depth", b.depth);
                c.putLong("Seed", b.seed);
                c.putLong("At", b.at);
                c.putBoolean("Complete", b.complete);
                c.putBoolean("Lake", b.lake);
                c.putBoolean("Settled", b.settled);
                c.putBoolean("Ragged", b.ragged);
                if (b.commanded) c.putBoolean("Commanded", true);
                // Once complete its chunks are not needed: only that it was blown.
                if (!b.complete) c.put("Done", new LongArrayTag(b.done.toLongArray()));
                list.add(c);
            }
            tag.put("Summits", list);
            if (reserved != Long.MIN_VALUE) tag.putLong("Reserved", reserved);
            return tag;
        }
    }
}
