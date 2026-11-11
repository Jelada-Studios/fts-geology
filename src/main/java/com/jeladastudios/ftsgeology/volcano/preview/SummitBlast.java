package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.util.SeedHash;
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
 * lower rim ({@link #DEPTH} under the old top, more by the eruption's seed), a wide bowl inside it with a glowing vent
 * in the middle, the cut running out over the flanks until it meets them; what is left at the top is tuff, the rock
 * the blast's own ash welds into.
 *
 * <p>Each column's cut is worked out from the place alone (the summit, its depth, the seed), so it does not matter in
 * what order or when the summit's chunks are cut: those loaded at the main blast are cut over the next ticks, to a time
 * budget, the land round each loaded first ({@code ringLoaded}); those not loaded are cut when they are. The record is
 * kept with the world, and a blown summit is never raised again: not after a quake (VolcanoCoreBlockEntity), and where
 * a large volcano's summit is finished after the blast (VolcanoBuilder.finishFieldVolcano), its cut is done again
 * after that.</p>
 */
public final class SummitBlast {
    /** How far under the old top the new rim lies, at the least, and how much more at the most, blocks. */
    static final int DEPTH = 30, MORE = 10;
    /** The new crater's radius, and how deep its bowl goes under the rim, blocks. */
    static final double CRATER = 42, BOWL = 18;
    /** How steeply the cut rises outward from the rim, over the flanks (blocks up a block out). */
    static final double SLOPE = 0.55;
    /** How far out from the summit anything is cut, at most, blocks. */
    static final int REACH = 96;
    /** Nanoseconds a tick the cutting may take. */
    private static final long BUDGET = 2_000_000L;

    private SummitBlast() {}

    /** One summit blown: where, its old top, how deep the rim goes, the seed of its roughness, when (game tick). */
    static final class Blown {
        int x, z, top, depth;
        long seed, at;
        final LongSet done = new LongOpenHashSet();
        boolean complete;
    }

    /** The new top of a column {@code dx, dz} blocks from the summit, or Integer.MAX_VALUE where nothing is cut. */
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
        Store s = Store.of(level);
        if (blown(level, x, z)) return;
        Blown b = new Blown();
        b.x = x;
        b.z = z;
        b.top = top;
        b.seed = seed;
        b.depth = DEPTH + (int) Math.floor(SeedHash.rand01(SeedHash.hash(seed, 0, 0, 0x5B1A58L)) * (MORE + 1));
        b.at = at;
        s.all.add(b);
        s.setDirty();
        GeysersMod.LOGGER.info("Summit at {}, {} (top {}) to be blown {} blocks down at tick {}", x, z, top, b.depth, at);
    }

    /** Whether a summit within a crater's width of x, z has been blown (or is to be): it is not raised again. */
    public static boolean blown(ServerLevel level, int x, int z) {
        for (Blown b : Store.of(level).all) {
            if (Math.hypot(b.x - x, b.z - z) < CRATER) return true;
        }
        return false;
    }

    /** A summit finished after it was blown (a large volcano's, built when its land loaded): cut again. */
    public static void redo(ServerLevel level, int x, int z) {
        Store s = Store.of(level);
        for (Blown b : s.all) {
            if (Math.hypot(b.x - x, b.z - z) >= CRATER) continue;
            b.done.clear();
            b.complete = false;
            s.setDirty();
        }
    }

    /** Cuts what is due and loaded, to the tick's budget. */
    static void tick(ServerLevel level) {
        Store s = Store.of(level);
        if (s.all.isEmpty()) return;
        long now = level.getGameTime(), began = System.nanoTime();
        for (Blown b : s.all) {
            if (b.complete || now < b.at) continue;
            int c0x = (b.x - REACH) >> 4, c1x = (b.x + REACH) >> 4, c0z = (b.z - REACH) >> 4, c1z = (b.z + REACH) >> 4;
            boolean left = false;
            for (int cx = c0x; cx <= c1x; cx++) {
                for (int cz = c0z; cz <= c1z; cz++) {
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    if (b.done.contains(key)) continue;
                    if (!touches(b, cx, cz)) {
                        b.done.add(key);
                        continue;
                    }
                    left = true;
                    if (System.nanoTime() - began > BUDGET) return;
                    if (!level.hasChunk(cx, cz) || !CalderaAftermath.ringLoaded(level, cx, cz)) continue;
                    cutChunk(level, b, cx, cz);
                    b.done.add(key);
                    s.setDirty();
                }
            }
            if (!left) {
                b.complete = true;
                s.setDirty();
                GeysersMod.LOGGER.info("Summit at {}, {} blown: {} blocks down", b.x, b.z, b.depth);
            }
        }
    }

    /** Whether any column of the chunk is within reach of the summit. */
    private static boolean touches(Blown b, int cx, int cz) {
        double nx = Math.max(cx * 16, Math.min(b.x, cx * 16 + 15)), nz = Math.max(cz * 16, Math.min(b.z, cz * 16 + 15));
        return Math.hypot(nx - b.x, nz - b.z) <= REACH;
    }

    /** Cuts a chunk's columns down to the new summit's surface. */
    private static void cutChunk(ServerLevel level, Blown b, int cx, int cz) {
        LongSet built = com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState(), tuff = Blocks.TUFF.defaultBlockState();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                int g = cut(b.top, b.depth, b.seed, x, z, x - b.x, z - b.z);
                if (g == Integer.MAX_VALUE) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                if (top <= g) continue;
                boolean player = false;
                for (int y = g + 1; y <= top && !player; y++) player = built.contains(BlockPos.asLong(x, y, z));
                if (player) continue;
                for (int y = top; y > g; y--) {
                    BlockState here = level.getBlockState(m.set(x, y, z));
                    if (here.isAir() || here.is(Blocks.BEDROCK)) continue;
                    set(level, chunk, m, air);
                }
                // The new ground: tuff, the vent glowing in the middle of the bowl.
                BlockState floor = level.getBlockState(m.set(x, g, z));
                if (!floor.isAir() && floor.getFluidState().isEmpty() && !floor.is(Blocks.BEDROCK)) {
                    double r = Math.hypot(x - b.x, z - b.z);
                    set(level, chunk, m, r < 5 ? Blocks.MAGMA_BLOCK.defaultBlockState() : tuff);
                }
            }
        }
    }

    /** A block written into the chunk itself, as the collapse writes it (CalderaCollapse.move). */
    private static void set(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, BlockPos.MutableBlockPos at,
                            BlockState to) {
        BlockState here = level.getBlockState(at);
        if (here.hasBlockEntity() || net.minecraft.world.entity.ai.village.poi.PoiTypes.forState(here).isPresent()) {
            level.setBlock(at, to, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            return;
        }
        if (chunk.setBlockState(at, to, true) != null) level.getChunkSource().blockChanged(at);
    }

    static final class Store extends SavedData {
        final List<Blown> all = new ArrayList<>();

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
                for (long k : c.getLongArray("Done")) b.done.add(k);
                s.all.add(b);
            }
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
                // Once complete its chunks are not needed: only that it was blown.
                if (!b.complete) c.put("Done", new LongArrayTag(b.done.toLongArray()));
                list.add(c);
            }
            tag.put("Summits", list);
            return tag;
        }
    }
}
