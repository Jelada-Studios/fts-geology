// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Seismic isolators (block.SeismicIsolatorBlock): the lead-cored rubber bearings a building is set on so that the
 * ground can shake under it without shaking it. Each isolator carries the ground {@link #REACH} blocks round it, a five
 * by five patch, from its own height {@link #HEIGHT} blocks up; isolators whose patches touch carry one building
 * between them.
 *
 * <p>Over its patch the shaking does a tenth of its harm ({@link #shakingShare}, the config's isolatorShakingShare):
 * the odds of each block being shaken off (ShakingDamage) or brought down with its column (Structural, Collapse) are
 * that much smaller, as real bearings take most of the shaking off a building and not all of it. Within a few blocks
 * of the rupture the bearings help far less (isolatorNearFault, isolatorNearFaultShare): the ground there lurches
 * further than they can travel. The ground under the patch does not sink as it turns to liquid (Liquefaction) or
 * slide away (Landslides), and the rock of a cliff over it does not come off. A rupture through the patch does not tear the building: the ground
 * under the whole of it rises or drops as one, by what the ground under the isolators does, and the building rides on
 * it, chests and all ({@link #lift}). Real isolators are for shaking only, and a fault through a building breaks it
 * whatever it stands on; here the building is lifted whole, a game's kindness for the player who thought ahead.</p>
 *
 * <p>Where the isolators are is kept with the level, by chunk, laid and taken off by the block itself, so a question
 * costs a look into one or two chunks' lists.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class Isolation {

    private Isolation() {}

    /** How far round an isolator, across, the ground it carries reaches: two blocks, a five by five patch. */
    public static final int REACH = 2;
    /** How high over an isolator what it carries reaches. */
    public static final int HEIGHT = 48;
    /** How far apart, across, two isolators may stand and still carry one building: their patches touch. */
    static final int JOIN = 2 * REACH + 1;
    /** How high over an isolator a building is lifted with it at the most; anything over that stays. */
    static final int LIFT_HEIGHT = 96;
    /** The most columns one lifted building may have; a larger one stays where it is, its ground with it. */
    static final int LIFT_COLUMNS = 1024;
    /** Block changes made in moving the blocks: no neighbour updates, no drops, the clients told. */
    private static final int FLAGS = 2 | 16 | 32;

    private static final Map<ResourceKey<Level>, Store> STORES = new ConcurrentHashMap<>();

    static final class Store extends SavedData {
        /** Every isolator by the chunk it stands in. */
        final Map<Long, LongSet> byChunk = new ConcurrentHashMap<>();

        static Store load(CompoundTag tag) {
            Store s = new Store();
            for (long p : tag.getLongArray("at")) s.add(p);
            s.setDirty(false);
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            LongArrayList all = new LongArrayList();
            for (LongSet l : byChunk.values()) synchronized (l) { all.addAll(l); }
            tag.put("at", new LongArrayTag(all.toLongArray()));
            return tag;
        }

        void add(long p) {
            LongSet l = byChunk.computeIfAbsent(chunk(p), k -> new LongOpenHashSet());
            synchronized (l) { if (l.add(p)) setDirty(); }
        }

        void remove(long p) {
            LongSet l = byChunk.get(chunk(p));
            if (l == null) return;
            synchronized (l) { if (l.remove(p)) setDirty(); }
        }

        /** The isolators of one chunk, a copy. */
        long[] in(int cx, int cz) {
            LongSet l = byChunk.get(ChunkPos.asLong(cx, cz));
            if (l == null) return EMPTY;
            synchronized (l) { return l.isEmpty() ? EMPTY : l.toLongArray(); }
        }

        boolean empty() {
            for (LongSet l : byChunk.values()) if (!l.isEmpty()) return false;
            return true;
        }
    }

    private static final long[] EMPTY = new long[0];

    private static long chunk(long p) {
        return ChunkPos.asLong(BlockPos.getX(p) >> 4, BlockPos.getZ(p) >> 4);
    }

    /** An isolator laid (the block's own onPlace, on the server). */
    public static void placed(ServerLevel level, BlockPos p) {
        Store s = STORES.get(level.dimension());
        if (s != null) s.add(p.asLong());
    }

    /** An isolator taken away or moved off. */
    public static void removed(ServerLevel level, BlockPos p) {
        Store s = STORES.get(level.dimension());
        if (s != null) s.remove(p.asLong());
    }

    /** The isolators standing in a chunk. Any thread. */
    public static long[] inChunk(Level level, int cx, int cz) {
        Store s = STORES.get(level.dimension());
        return s == null ? EMPTY : s.in(cx, cz);
    }

    /** Whether an isolator carries this block: over its patch, from its height up. */
    public static boolean covers(Level level, int x, int y, int z) {
        Store s = STORES.get(level.dimension());
        if (s == null) return false;
        for (int cx = (x - REACH) >> 4; cx <= (x + REACH) >> 4; cx++) {
            for (int cz = (z - REACH) >> 4; cz <= (z + REACH) >> 4; cz++) {
                for (long p : s.in(cx, cz)) {
                    if (carries(p, x, y, z)) return true;
                }
            }
        }
        return false;
    }

    public static boolean covers(Level level, BlockPos p) {
        return covers(level, p.getX(), p.getY(), p.getZ());
    }

    /** Whether an isolator stands in this chunk or one beside it: whether {@link #covers} can be true anywhere in it. */
    public static boolean near(Level level, int cx, int cz) {
        Store s = STORES.get(level.dimension());
        if (s == null) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (s.in(cx + dx, cz + dz).length > 0) return true;
            }
        }
        return false;
    }

    /**
     * How much of the shaking's harm reaches a block, as a share of what it would take on bare ground: 1 where no
     * isolator carries it; where one does, the config's isolatorShakingShare, or isolatorNearFaultShare within
     * isolatorNearFault blocks of the rupture the shaking comes from ({@code trace}, its points joined in order). The
     * odds of the block being shaken off or brought down are multiplied by it.
     */
    public static double shakingShare(Level level, int x, int y, int z, List<QuakePlanner.TracePoint> trace) {
        if (!covers(level, x, y, z)) return 1.0;
        return share(true, faultDistance(trace, x, z), com.jeladastudios.ftsgeology.config.GeyserConfig.ISOLATOR_NEAR_FAULT.get(),
                com.jeladastudios.ftsgeology.config.GeyserConfig.ISOLATOR_NEAR_FAULT_SHARE.get(),
                com.jeladastudios.ftsgeology.config.GeyserConfig.ISOLATOR_SHAKING_SHARE.get());
    }

    /**
     * The share of the shaking's harm that reaches a block: all of it unless an isolator carries it; {@code nearShare}
     * within {@code nearFault} blocks of the rupture (none, for {@code nearFault} 0), {@code share} further out. Pure.
     */
    static double share(boolean carried, double faultDistance, double nearFault, double nearShare, double share) {
        if (!carried) return 1.0;
        double s = nearFault > 0 && faultDistance <= nearFault ? nearShare : share;
        return Math.max(0.0, Math.min(1.0, s));
    }

    /**
     * How far across a point is from a rupture, its points joined in order by straight lines: points carried on past
     * the broken ground lie a few dozen blocks apart (FeltShaking#rupture), and a block half way between two is on the
     * fault, not that far from it. As far as can be for no rupture at all. Pure.
     */
    static double faultDistance(List<QuakePlanner.TracePoint> trace, double x, double z) {
        if (trace == null || trace.isEmpty()) return Double.MAX_VALUE;
        QuakePlanner.TracePoint a = trace.get(0);
        double best = (a.x() - x) * (a.x() - x) + (a.z() - z) * (a.z() - z);
        for (int i = 1; i < trace.size(); i++) {
            QuakePlanner.TracePoint b = trace.get(i);
            double ex = b.x() - a.x(), ez = b.z() - a.z(), len = ex * ex + ez * ez;
            double t = len == 0 ? 0 : Math.max(0.0, Math.min(1.0, ((x - a.x()) * ex + (z - a.z()) * ez) / len));
            double px = a.x() + t * ex - x, pz = a.z() + t * ez - z;
            best = Math.min(best, px * px + pz * pz);
            a = b;
        }
        return Math.sqrt(best);
    }

    /** Whether an isolator's patch is over a column, {@code margin} blocks round it included, at any height. */
    public static boolean coversColumn(Level level, int x, int z, int margin) {
        Store s = STORES.get(level.dimension());
        if (s == null) return false;
        int r = REACH + margin;
        for (int cx = (x - r) >> 4; cx <= (x + r) >> 4; cx++) {
            for (int cz = (z - r) >> 4; cz <= (z + r) >> 4; cz++) {
                for (long p : s.in(cx, cz)) {
                    if (Math.abs(BlockPos.getX(p) - x) <= r && Math.abs(BlockPos.getZ(p) - z) <= r) return true;
                }
            }
        }
        return false;
    }

    /**
     * Every isolator of the building these belong to, those in chunks the asker did not look at too: joined as
     * {@link #groups} joins them. Empty where none of them stands any more.
     */
    static long[] building(Level level, long[] some) {
        Store s = STORES.get(level.dimension());
        if (s == null) return EMPTY;
        LongOpenHashSet have = new LongOpenHashSet();
        LongArrayList g = new LongArrayList();
        for (long p : some) {
            for (long q : s.in(BlockPos.getX(p) >> 4, BlockPos.getZ(p) >> 4)) if (q == p && have.add(p)) g.add(p);
        }
        for (int i = 0; i < g.size(); i++) {
            int x = BlockPos.getX(g.getLong(i)), z = BlockPos.getZ(g.getLong(i));
            for (int cx = (x - JOIN) >> 4; cx <= (x + JOIN) >> 4; cx++) {
                for (int cz = (z - JOIN) >> 4; cz <= (z + JOIN) >> 4; cz++) {
                    for (long q : s.in(cx, cz)) {
                        if (Math.abs(BlockPos.getX(q) - x) <= JOIN && Math.abs(BlockPos.getZ(q) - z) <= JOIN && have.add(q)) g.add(q);
                    }
                }
            }
        }
        return g.toLongArray();
    }

    /** The building that stands on these isolators' columns now, whatever height it has been moved to since. */
    static long[] standing(Level level, long[] before) {
        Store s = STORES.get(level.dimension());
        if (s == null) return EMPTY;
        LongOpenHashSet now = new LongOpenHashSet();
        for (long p : before) {
            for (long q : s.in(BlockPos.getX(p) >> 4, BlockPos.getZ(p) >> 4)) {
                if (BlockPos.getX(q) == BlockPos.getX(p) && BlockPos.getZ(q) == BlockPos.getZ(p)) now.add(q);
            }
        }
        return building(level, now.toLongArray());
    }

    /** What a building is known by, wherever it is asked from: its isolators' lowest column. Pure. */
    static long id(long[] isolators) {
        long id = Long.MAX_VALUE;
        for (long p : isolators) id = Math.min(id, ChunkPos.asLong(BlockPos.getX(p), BlockPos.getZ(p)));
        return id;
    }

    /** The chunks a building's patches lie in. Pure. */
    static LongSet chunksOf(long[] isolators) {
        LongOpenHashSet out = new LongOpenHashSet();
        for (long p : isolators) {
            int x = BlockPos.getX(p), z = BlockPos.getZ(p);
            for (int cx = (x - REACH) >> 4; cx <= (x + REACH) >> 4; cx++) {
                for (int cz = (z - REACH) >> 4; cz <= (z + REACH) >> 4; cz++) out.add(ChunkPos.asLong(cx, cz));
            }
        }
        return out;
    }

    /** Whether the isolator at {@code p} carries the block at x, y, z. Pure. */
    static boolean carries(long p, int x, int y, int z) {
        int iy = BlockPos.getY(p);
        return Math.abs(BlockPos.getX(p) - x) <= REACH && Math.abs(BlockPos.getZ(p) - z) <= REACH
                && y >= iy && y <= iy + HEIGHT;
    }

    /**
     * The isolators, put into the buildings they carry together: two are one building when their patches touch, at any
     * height (a terrace's or an upper floor's isolators move with the ones under them, never twice). Pure.
     */
    static List<LongList> groups(long[] isolators) {
        List<LongList> out = new ArrayList<>();
        boolean[] taken = new boolean[isolators.length];
        for (int i = 0; i < isolators.length; i++) {
            if (taken[i]) continue;
            taken[i] = true;
            LongArrayList g = new LongArrayList();
            g.add(isolators[i]);
            for (int k = 0; k < g.size(); k++) {
                long a = g.getLong(k);
                for (int j = 0; j < isolators.length; j++) {
                    if (taken[j]) continue;
                    long b = isolators[j];
                    if (Math.abs(BlockPos.getX(a) - BlockPos.getX(b)) <= JOIN && Math.abs(BlockPos.getZ(a) - BlockPos.getZ(b)) <= JOIN) {
                        taken[j] = true;
                        g.add(b);
                    }
                }
            }
            out.add(g);
        }
        return out;
    }

    /** The columns a building's isolators carry, as snapshot keys (x low, z high). Pure. */
    static LongSet footprint(LongList group) {
        LongOpenHashSet out = new LongOpenHashSet();
        for (int i = 0; i < group.size(); i++) {
            long p = group.getLong(i);
            int x = BlockPos.getX(p), z = BlockPos.getZ(p);
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dz = -REACH; dz <= REACH; dz++) out.add(key(x + dx, z + dz));
            }
        }
        return out;
    }

    static long key(int x, int z) {
        return ((long) x & 0xFFFFFFFFL) | (((long) z & 0xFFFFFFFFL) << 32);
    }

    /** The lowest isolator of a building: everything from its height up moves. Pure. */
    static int base(LongList group) {
        int y = Integer.MAX_VALUE;
        for (int i = 0; i < group.size(); i++) y = Math.min(y, BlockPos.getY(group.getLong(i)));
        return y;
    }

    /** A building on isolators that a rupture lifts or drops whole, by {@code delta} blocks. */
    public record Lift(long[] isolators, int delta) {}

    /**
     * Moves each lifted building with its ground, on the server thread once the rupture has written the rest. The
     * columns of its patch are shifted as one from its lowest isolator up: rising, the ground under it is filled with
     * what it stood on; dropping, it sinks into it. What has contents keeps them, and whoever stands on it moves with
     * it. A building whose chunks are not all loaded stays as it was, its ground with it; so does one taller than
     * {@link #LIFT_HEIGHT} over its lowest isolator or wider than {@link #LIFT_COLUMNS} columns, and one whose
     * isolators have all been taken away since the quake was planned.
     */
    public static void lift(ServerLevel level, List<Lift> lifts) {
        if (lifts == null) return;
        for (Lift l : lifts) {
            try {
                liftOne(level, l);
            } catch (RuntimeException e) {
                GeysersMod.LOGGER.warn("isolated building at {} not moved: {}", BlockPos.of(l.isolators()[0]), e.toString());
            }
        }
    }

    private static void liftOne(ServerLevel level, Lift l) {
        int d = l.delta();
        if (d == 0 || l.isolators().length == 0) return;
        LongArrayList group = new LongArrayList();
        for (long p : l.isolators()) {
            BlockPos at = BlockPos.of(p);
            if (level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) == null) return;
            if (level.getBlockState(at).getBlock() instanceof com.jeladastudios.ftsgeology.block.SeismicIsolatorBlock) group.add(p);
        }
        if (group.isEmpty()) return;
        LongSet cols = footprint(group);
        if (cols.size() > LIFT_COLUMNS) return;
        int base = base(group);
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (long k : cols) {
            int x = (int) k, z = (int) (k >>> 32);
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
        }
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return;
            }
        }
        if (base + d <= level.getMinBuildHeight() + 1 || base + LIFT_HEIGHT + d >= level.getMaxBuildHeight() - 1) return;
        // Too tall to move whole: it stays, rather than be cut through.
        for (long k : cols) {
            int x = (int) k, z = (int) (k >>> 32);
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) > base + LIFT_HEIGHT) return;
        }
        int highest = base;
        BlockPos.MutableBlockPos from = new BlockPos.MutableBlockPos(), to = new BlockPos.MutableBlockPos();
        for (long k : cols) {
            int x = (int) k, z = (int) (k >>> 32);
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            highest = Math.max(highest, top);
            BlockState under = level.getBlockState(from.set(x, base - 1, z));
            if (under.hasBlockEntity() || !under.getFluidState().isEmpty()) under = Blocks.STONE.defaultBlockState();
            // Ground raised under a building is ground, not a stack of lawns.
            else if (under.getBlock() instanceof net.minecraft.world.level.block.SpreadingSnowyDirtBlock
                    || under.is(Blocks.DIRT_PATH) || under.is(Blocks.FARMLAND)) under = Blocks.DIRT.defaultBlockState();
            if (d > 0) {
                for (int y = top; y >= base; y--) move(level, from.set(x, y, z), to.set(x, y + d, z));
                for (int y = base; y < base + d; y++) level.setBlock(to.set(x, y, z), under, FLAGS);
            } else {
                for (int y = base; y <= top; y++) move(level, from.set(x, y, z), to.set(x, y + d, z));
                for (int y = Math.max(base, top + d + 1); y <= top; y++) level.setBlock(to.set(x, y, z), Blocks.AIR.defaultBlockState(), FLAGS);
            }
        }
        // Whoever stands on it rides with it.
        AABB box = new AABB(minX, base - 1, minZ, maxX + 1, highest + 3, maxZ + 1);
        for (Entity e : level.getEntities((Entity) null, box,
                e -> !e.isPassenger() && cols.contains(key(e.getBlockX(), e.getBlockZ())))) {
            if (e instanceof ServerPlayer sp) sp.teleportTo(level, sp.getX(), sp.getY() + d, sp.getZ(), sp.getYRot(), sp.getXRot());
            else e.setPos(e.getX(), e.getY() + d, e.getZ());
        }
        com.jeladastudios.ftsgeology.util.Diagnostics.info("isolated building at {} moved {} blocks, {} columns",
                BlockPos.of(l.isolators()[0]).toShortString(), d, cols.size());
    }

    /** One block moved to another place, what it holds with it. */
    private static void move(ServerLevel level, BlockPos from, BlockPos to) {
        BlockState s = level.getBlockState(from);
        BlockEntity be = s.hasBlockEntity() ? level.getBlockEntity(from) : null;
        CompoundTag tag = be == null ? null : be.saveWithFullMetadata();
        // Taken off first, so that what it holds is not spilt when its place is written over.
        if (be != null) level.removeBlockEntity(from);
        level.setBlock(to, s, FLAGS);
        if (tag != null) {
            tag.putInt("x", to.getX());
            tag.putInt("y", to.getY());
            tag.putInt("z", to.getZ());
            BlockEntity now = level.getBlockEntity(to);
            if (now != null) {
                now.load(tag);
                now.setChanged();
            }
        }
        if (PlayerBuilt.contains(level, from)) PlayerBuilt.move(level, from.asLong(), to.immutable());
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        STORES.put(level.dimension(), level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_isolators"));
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) STORES.remove(level.dimension());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STORES.clear();
    }

    /** How many isolators a level knows, for a command to say. */
    public static int count(Level level) {
        Store s = STORES.get(level.dimension());
        if (s == null) return 0;
        int n = 0;
        for (LongSet l : s.byChunk.values()) synchronized (l) { n += l.size(); }
        return n;
    }
}
