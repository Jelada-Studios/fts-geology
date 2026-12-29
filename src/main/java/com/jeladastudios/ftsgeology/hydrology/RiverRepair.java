package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Keeps the rivers and lakes the generator laid where they belong. Their water never moves, so whatever takes it away
 * -- a quake dropping the ground under a channel, a cave roof falling in under a lake, another mod's water running off
 * into the hole, a player's bucket -- left a dry channel for good. The river network knows where every river runs and
 * the level of its water at every column, so the water can be laid again.
 *
 * <ul>
 *   <li><b>After the ground moves.</b> When a quake's ground has settled, the rivers and lakes of the chunks it moved
 *   are laid again at the network's level, as far as their banks hold them: the water stands no higher than the lowest
 *   bank beside it, and a bank a block or two low is built up, as the generator does. A channel the ground rose into is
 *   cut through again, the way a river keeps its course across a rising fold; a chunk unloaded before its turn is laid
 *   again in full when next looked over.</li>
 *   <li><b>A little at a time.</b> In the chunks round players, water missing from a channel comes back from the water
 *   beside it, a column a visit, so a drained stretch fills from its ends over a minute or so. A stretch walled off
 *   from the river stays dry.</li>
 * </ul>
 *
 * <p>The network is asked on a worker thread, once a chunk, and remembered; the water is laid on the server thread
 * within the tick's budget, without neighbour updates, so no other mod's water is set moving by it.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class RiverRepair {

    private RiverRepair() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS;
    /**
     * How far a channel the ground rose into is cut down again, at most, in blocks over its water: as far as a quake lifts
     * the ground (its core uplift tops out at fourteen). At four, a magnitude 7 lifting a river by five left it dry
     * across the lifted ground, its bed of gravel standing over the water on either side (round 190).
     */
    private static final int RECUT = 15;
    /** How low a bank may be built up to hold the water, in blocks. */
    private static final int BANK_FILL = 2;
    /** The same where a quake let the ground down (MOVES): the pool behind a fault's step is held. */
    private static final int BANK_FILL_DROPPED = 4;
    /** How often the chunks round players are looked over, and how far round them, in chunks. */
    private static final int KEEP_EVERY = 200, KEEP_REACH = 4;
    /** The most chunks remembered. */
    private static final int REMEMBERED = 4096;

    /**
     * What the network says of a chunk's columns and the ring round it, 18 by 18: the water level, or
     * {@link Integer#MIN_VALUE} where no river or lake is; which way it runs; whether it is a lake; whether it is a column
     * of a crack that takes what falls from a stream beside it.
     */
    private record Plan(int[] water, byte[] flow, boolean[] lake, boolean[] narrow, int[] reclaim, boolean[] fall) {
        static int index(int lx, int lz) {
            return (lx + 1) * 18 + (lz + 1);
        }

        int waterAt(int lx, int lz) {
            return water[index(lx, lz)];
        }
    }

    /** A chunk with no river or lake anywhere near it. */
    private static final Plan DRY = new Plan(new int[0], new byte[0], new boolean[0], new boolean[0], new int[0], new boolean[0]);

    private static final Map<Long, Plan> PLANS = java.util.Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, Plan> e) {
                    return size() > REMEMBERED;
                }
            });
    private static final Map<Long, Boolean> ASKED = new ConcurrentHashMap<>();

    /** Chunks to lay again in full after the ground moved, and chunks to look over, in order. */
    private static final LongLinkedOpenHashSet MOVED = new LongLinkedOpenHashSet(), KEEP = new LongLinkedOpenHashSet();

    /**
     * Chunks a quake moved whose rivers are not laid again yet, kept with the world. One unloaded before its turn came
     * was dropped from the queue and only looked over after, which does not cut through ground lifted into a channel;
     * the river stayed dry across it for good. Such a chunk is laid again in full when next looked over.
     */
    static final class Pending extends SavedData {
        final LongOpenHashSet chunks = new LongOpenHashSet();

        static Pending load(CompoundTag tag) {
            Pending p = new Pending();
            for (long k : tag.getLongArray("Chunks")) p.chunks.add(k);
            return p;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("Chunks", chunks.toLongArray());
            return tag;
        }
    }

    private static Pending pending(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Pending::load, Pending::new, "fts_geology_river_recut");
    }

    private static void done(ServerLevel level, long key) {
        Pending p = pending(level);
        if (p.chunks.remove(key)) p.setDirty();
    }

    private static final LongAdder LAID = new LongAdder(), RECUT_COLUMNS = new LongAdder(), BANKS = new LongAdder(),
            CHUNKS = new LongAdder(), DRIED_COLUMNS = new LongAdder(), RECEDED = new LongAdder(), CLEARED = new LongAdder();

    /** Columns of small streams a well's cone has dried, until the water comes back under a block; and the drawdowns. */
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet DRIED = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static final double DRY_AT = 2.0, WET_AT = 1.0;

    private static boolean enabled(ServerLevel level) {
        return GeyserConfig.RIVERS.get() && com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater() && GeyserConfig.RIVERS_REFILL.get() && !TfcCompat.active()
                && Level.OVERWORLD.equals(level.dimension()) && GeologyWorld.isOwn(level) && RiverNetwork.ready()
                && !HydraulicsHooks.active(level);
    }

    /** The ground that moved under a quake: the columns it touched, as the settling keeps them ({@code x << 32 | z}). */
    public static void afterQuake(ServerLevel level, long[] columns) {
        if (!enabled(level)) return;
        Pending p = pending(level);
        for (long c : columns) {
            int x = (int) (c >> 32), z = (int) c;
            long k = ChunkPos.asLong(x >> 4, z >> 4);
            MOVED.add(k);
            p.chunks.add(k);
        }
        p.setDirty();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        long t0 = System.nanoTime();
        try {
            tick(event);
        } finally {
            com.jeladastudios.ftsgeology.util.ServerReport.add(com.jeladastudios.ftsgeology.util.ServerReport.Part.RIVERS, t0);
        }
    }

    private static void tick(TickEvent.ServerTickEvent event) {

        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        if (level == null || !enabled(level)) return;
        if (server.getTickCount() % KEEP_EVERY == 0) {
            for (ServerPlayer p : level.players()) {
                if (p.isSpectator()) continue;
                ChunkPos at = p.chunkPosition();
                for (int dx = -KEEP_REACH; dx <= KEEP_REACH; dx++) {
                    for (int dz = -KEEP_REACH; dz <= KEEP_REACH; dz++) KEEP.add(ChunkPos.asLong(at.x + dx, at.z + dz));
                }
            }
            // A chunk a quake moved that is loaded now, with the chunks beside it, is laid again wherever the players
            // are: one at the edge of the loaded ground waited for a player to come within a few chunks, its river dry
            // in plain sight meanwhile.
            for (long k : pending(level).chunks) {
                if (sidesLoaded(level, ChunkPos.getX(k), ChunkPos.getZ(k))) MOVED.add(k);
            }
        }
        if (MOVED.isEmpty() && KEEP.isEmpty()) return;
        com.jeladastudios.ftsgeology.util.TickBudget.open(server.getTickCount());
        long deadline = System.nanoTime() + com.jeladastudios.ftsgeology.util.TickBudget.slice(0.1);
        // Not where the ground is still moving: the settling would drop the water again. Asked per chunk (round 267): a
        // parked chunk of a rupture taken up again anywhere used to hold every river in the world.
        boolean had = !MOVED.isEmpty();
        drain(level, MOVED, true, deadline);
        if (had && MOVED.isEmpty()) com.jeladastudios.ftsgeology.util.Diagnostics.info("{}", summary());
        drain(level, KEEP, false, deadline);
    }

    private static void drain(ServerLevel level, LongLinkedOpenHashSet queue, boolean moved, long deadline) {
        int tries = queue.size();
        LongOpenHashSet left = pending(level).chunks;
        while (!queue.isEmpty() && tries-- > 0 && System.nanoTime() < deadline) {
            long key = queue.removeFirstLong();
            int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
            LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null) continue;                              // gone: it is laid again when next looked over
            // A chunk a quake moved that was gone before its turn is laid again in full now.
            boolean full = moved || left.contains(key);
            // Only with the ground beside it there: a bank in a chunk not loaded holds nothing, and the column would be
            // passed over for good. It waits in the record till they are.
            if (full && !sidesLoaded(level, cx, cz)) continue;
            if (com.jeladastudios.ftsgeology.quake.Earthquake.movingNear(level, cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15)) {
                if (moved) queue.add(key);                            // the ground here is still moving
                continue;
            }
            // Settling round it is waited on, but only so long (quakeRepairWaitSeconds): a corridor's slopes may go on
            // shedding for minutes, and the river stood cut all that time.
            if (full && (com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(level, cx * 16 + 8, cz * 16 + 8)
                    || (com.jeladastudios.ftsgeology.quake.Weathering.pendingNear(level, cx * 16 + 8, cz * 16 + 8, 24)
                    && waitedLess(level, key)))) {
                // Its plan asked for meanwhile, so the river is laid as soon as the wait is up.
                if (PLANS.get(key) == null) ask(key, cx, cz, level.getSeaLevel());
                if (moved) queue.add(key);                            // the settling is not done here yet
                continue;
            }
            Plan plan = PLANS.get(key);
            // Round a player, a chunk with none of the rivers' water in it or beside it has nothing to keep: the network
            // is not asked about it. A drained stretch still fills, from its ends inwards.
            if (plan == null && !full && !riverNear(level, chunk)) continue;
            if (plan == null) {
                ask(key, cx, cz, level.getSeaLevel());
                if (moved) queue.add(key);                            // back when the network has answered
                continue;
            }
            if (full) {
                done(level, key);
                WAIT_SINCE.remove(key);
            }
            if (plan == DRY) continue;
            lay(level, chunk, plan, full);
            CHUNKS.increment();
            if (full) com.jeladastudios.ftsgeology.compat.dh.QuakeFarView.markChunk(level, cx, cz);
        }
    }

    /** Per chunk waiting on settling round it after a quake, the tick it first waited (server ticks). */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap WAIT_SINCE = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();

    /** Whether a chunk has waited on the settling round it for less than quakeRepairWaitSeconds. */
    private static boolean waitedLess(ServerLevel level, long key) {
        long now = level.getGameTime();
        if (!WAIT_SINCE.containsKey(key)) {
            if (WAIT_SINCE.size() > REMEMBERED) WAIT_SINCE.clear();
            WAIT_SINCE.put(key, now);
        }
        return now - WAIT_SINCE.get(key) < GeyserConfig.QUAKE_REPAIR_WAIT_SECONDS.get() * 20L;
    }

    /**
     * How far the last quakes moved the ground under each column ({@code x << 32 | z}), kept while their rivers are laid
     * again: a river crossing a fault is laid over the moved ground on a smooth slope, not at its old level in steps,
     * with a pillar of water where the ground dropped. In memory only: after a restart a river is laid as before.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap MOVES = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    /** The most columns kept: past it the older quakes' moves are forgotten and their rivers laid as before. */
    private static final int MOVES_MOST = 400_000;
    /** Counts the quakes kept, so a plan worked out while one settled is not kept with the old levels. */
    private static volatile int movesSeen;
    /** How far round a column the ground's drop is averaged, and how far down the river the water looks ahead (blocks). */
    static final int SMOOTH = 12, AHEAD = 32, STEP = 4;

    /** Keeps a quake's moves for the rivers laid again over them, and forgets the plans of the chunks they lie in. */
    public static void quakeMoves(ServerLevel level, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap moves) {
        if (moves == null || moves.isEmpty() || !enabled(level)) return;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet chunks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        boolean forgot = false;
        // The water looks this far round and ahead of a column, so the chunks that far from a moved one change too.
        int ring = (SMOOTH + AHEAD + 15) >> 4;
        synchronized (MOVES) {
            if (MOVES.size() + moves.size() > MOVES_MOST) {
                MOVES.clear();
                forgot = true;
            }
            for (var e : moves.long2IntEntrySet()) {
                long k = e.getLongKey();
                MOVES.put(k, MOVES.get(k) + e.getIntValue());
                int cx = ((int) (k >> 32)) >> 4, cz = ((int) k) >> 4;
                for (int dx = -ring; dx <= ring; dx++) {
                    for (int dz = -ring; dz <= ring; dz++) chunks.add(ChunkPos.asLong(cx + dx, cz + dz));
                }
            }
            movesSeen++;
        }
        // Plans worked out before the quake have the old levels: asked again (all of them, where older moves were forgotten).
        if (forgot) PLANS.clear();
        else for (long ck : chunks) PLANS.remove(ck);
    }

    /** The ground's drop round a column, averaged over a square {@link #SMOOTH} out, 0 where it rose or did not move. */
    static double drop(int x, int z) {
        double sum = 0;
        int n = 0;
        synchronized (MOVES) {
            if (MOVES.isEmpty()) return 0.0;
            for (int dx = -SMOOTH; dx <= SMOOTH; dx += STEP) {
                for (int dz = -SMOOTH; dz <= SMOOTH; dz += STEP) {
                    sum += MOVES.get(((long) (x + dx) << 32) | ((z + dz) & 0xFFFFFFFFL));
                    n++;
                }
            }
        }
        return Math.min(0.0, sum / n);
    }

    /**
     * How far a river's water is let down at a column after a quake, blocks (0 or less): as far as the ground dropped
     * round it, but never further than at any point {@link #AHEAD} blocks down the river, so the water falls along its
     * course on a slope over a fault and never climbs. Where the ground dropped upstream of a fault the water stays at
     * its level there, as a pool behind the step.
     */
    static int letDown(int x, int z, double fx, double fz) {
        double len = Math.hypot(fx, fz);
        if (len < 1e-6) return (int) Math.round(drop(x, z));
        double ux = fx / len, uz = fz / len;
        double most = Double.NEGATIVE_INFINITY;
        for (int k = 0; k <= AHEAD; k += STEP) {
            most = Math.max(most, drop((int) Math.round(x + ux * k), (int) Math.round(z + uz * k)));
        }
        return (int) Math.round(most);
    }

    /** Whether a chunk and the four beside it are loaded. */
    private static boolean sidesLoaded(ServerLevel level, int cx, int cz) {
        if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
        for (int[] d : SIDES) {
            if (level.getChunkSource().getChunkNow(cx + d[0], cz + d[1]) == null) return false;
        }
        return true;
    }

    /** Whether a chunk, or a loaded one beside it, holds any of the rivers' water. */
    private static boolean riverNear(ServerLevel level, LevelChunk chunk) {
        if (holdsRiver(chunk)) return true;
        ChunkPos p = chunk.getPos();
        for (int[] d : SIDES) {
            LevelChunk c = level.getChunkSource().getChunkNow(p.x + d[0], p.z + d[1]);
            if (c != null && holdsRiver(c)) return true;
        }
        return false;
    }

    /** Whether any of a chunk's sections has river water in its palette: a look at a few entries a section. */
    private static boolean holdsRiver(LevelChunk chunk) {
        net.minecraft.world.level.block.Block river = ModBlocks.RIVER_WATER.get();
        for (net.minecraft.world.level.chunk.LevelChunkSection s : chunk.getSections()) {
            if (s.hasOnlyAir()) continue;
            if (s.getStates().maybeHas(b -> b.getBlock() == river)) return true;
        }
        return false;
    }

    /** Asks the network about a chunk on a worker thread; the answer is remembered. */
    private static void ask(long key, int cx, int cz, int sea) {
        if (ASKED.putIfAbsent(key, Boolean.TRUE) != null) return;
        CompletableFuture.runAsync(() -> {
            try {
                int seen = movesSeen;
                Plan p = plan(cx, cz, sea);
                // A quake settled while it was worked out: asked again with the moved ground.
                if (seen == movesSeen) PLANS.put(key, p);
            } finally {
                ASKED.remove(key);
            }
        }, net.minecraft.Util.backgroundExecutor());
    }

    private static Plan plan(int cx, int cz, int sea) {
        int[] water = new int[18 * 18];
        byte[] flow = new byte[18 * 18];
        boolean[] lake = new boolean[18 * 18];
        boolean[] narrow = new boolean[18 * 18];
        int[] reclaim = new int[18 * 18];
        boolean[] fall = new boolean[18 * 18];
        boolean any = false;
        for (int lx = -1; lx <= 16; lx++) {
            for (int lz = -1; lz <= 16; lz++) {
                int i = Plan.index(lx, lz);
                water[i] = Integer.MIN_VALUE;
                reclaim[i] = Integer.MIN_VALUE;
                RiverNetwork.At a = RiverNetwork.at(cx * 16 + lx, cz * 16 + lz);
                if (a.distance() == Double.MAX_VALUE || a.sunk()) continue;
                fall[i] = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackFall(cx * 16 + lx, cz * 16 + lz, a);
                if (fall[i] && lx >= 0 && lx < 16 && lz >= 0 && lz < 16) any = true;
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(cx * 16 + lx, cz * 16 + lz, a)) continue;
                int w = (int) Math.floor(a.water());
                // As the generator fills them: the channel's floor under its water, and above the sea.
                // A channel at the sea's level cut through land is not filled here, only taken back from another mod's
                // water, and so are the strips of water at its sides.
                if (w <= sea && !a.lake()
                        && (a.floor() <= w - 0.5 || com.jeladastudios.ftsgeology.worldgen.RiverWater.edge(a, w, sea))
                        && !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.wet(cx * 16 + lx, cz * 16 + lz)) {
                    reclaim[i] = sea - 1;
                    flow[i] = (byte) RiverWaterFluid.wayOf(a.fx(), a.fz());
                    if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) any = true;
                    continue;
                }
                if (a.floor() > w - 0.5 || w <= sea) continue;
                // Over ground a quake let down, the water goes down with it, on a slope along its course.
                // A lake's surface stays level: it is laid as one water, not stepped across the moved ground.
                int down = a.lake() ? 0 : letDown(cx * 16 + lx, cz * 16 + lz, a.fx(), a.fz());
                if (down < 0) w = Math.max(sea + 1, w + down);
                water[i] = w;
                fall[i] = false;
                flow[i] = (byte) RiverWaterFluid.wayOf(a.fx(), a.fz());
                lake[i] = a.lake();
                // By the width the network laid (trendHalf): a stream whose width wanders (RIVER_REACHES) dries all along
                // or not at all, not in patches.
                narrow[i] = !a.lake() && a.trendHalf() <= 2.5;
                if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) any = true;
            }
        }
        return any ? new Plan(water, flow, lake, narrow, reclaim, fall) : DRY;
    }

    /**
     * Lays one chunk's river and lake water again. After a quake every column is laid; otherwise only one that has
     * water beside it at its level, so a drained stretch fills from its ends, a column a visit.
     */
    private static void lay(ServerLevel level, LevelChunk chunk, Plan plan, boolean moved) {
        ChunkPos cp = chunk.getPos();
        LongSet placed = PlayerBuilt.inChunk(level, cp.x, cp.z);
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // The rivers here in their dry season (read once for the chunk).
        boolean seasonLow = SeasonalRivers.low(level, cp.getMiddleBlockX(), cp.getMiddleBlockZ());
        // Round a caldera that has erupted, the water was boiled off: none is laid there again.
        boolean boiledNear = com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level, cp.getMiddleBlockX(),
                cp.getMiddleBlockZ()) || com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level,
                cp.getMinBlockX(), cp.getMinBlockZ()) || com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level,
                cp.getMaxBlockX(), cp.getMaxBlockZ()) || com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level,
                cp.getMinBlockX(), cp.getMaxBlockZ()) || com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level,
                cp.getMaxBlockX(), cp.getMinBlockZ());
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                if (boiledNear && com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level,
                        cp.getMinBlockX() + lx, cp.getMinBlockZ() + lz)) continue;
                int w = plan.waterAt(lx, lz);
                int r = plan.reclaim()[Plan.index(lx, lz)];
                if (r != Integer.MIN_VALUE) {
                    int rx = cp.getMinBlockX() + lx, rz = cp.getMinBlockZ() + lz;
                    int rg = ground(chunk, rx, rz, m);
                    if (rg != Integer.MIN_VALUE) reclaim(level, chunk, rx, rz, rg, r,
                            water.setValue(RiverWaterFluid.FLOW, (int) plan.flow()[Plan.index(lx, lz)]), m);
                    continue;
                }
                if (w == Integer.MIN_VALUE) {
                    if (plan.fall()[Plan.index(lx, lz)]) keepFall(level, chunk, plan, cp.getMinBlockX() + lx, cp.getMinBlockZ() + lz, lx, lz, seasonLow, water, m);
                    else if (moved) edge(level, chunk, plan, lx, lz, water, m);
                    continue;
                }
                int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                if (Reservoirs.heldBack(x, z)) continue;       // a reservoir filling upstream takes this water
                // The falling water hung down this column's step from the higher river beside it: kept, and laid again
                // where it is gone (not in the dry season, when the rivers are down a block).
                int fallFrom = seasonLow ? -1 : curtainSide(plan, lx, lz, w);
                int fallTop = fallFrom < 0 ? Integer.MIN_VALUE
                        : Math.min(w + CURTAIN_MOST, plan.waterAt(lx + SIDES[fallFrom][0], lz + SIDES[fallFrom][1]));
                clearOver(level, chunk, x, z, w, fallTop, m);
                if (fallFrom >= 0) keepCurtain(level, chunk, x, z, w, fallTop, SIDES[fallFrom], water, m);
                // Another mod's decoration lying on the river's water (Burnt's sulphur, laid after the chunk was made),
                // never what a player put there.
                BlockState over = chunk.getBlockState(m.set(x, w + 1, z));
                if (com.jeladastudios.ftsgeology.worldgen.RiverWater.laidOver(over) && !placed.contains(m.asLong())
                        && chunk.getBlockState(m.set(x, w, z)).is(ModBlocks.RIVER_WATER.get())) {
                    level.setBlock(m.set(x, w + 1, z), Blocks.AIR.defaultBlockState(), FLAGS);
                    CLEARED.increment();
                }
                int g = ground(chunk, x, z, m);
                if (g == Integer.MIN_VALUE) continue;
                reclaim(level, chunk, x, z, g, w, water.setValue(RiverWaterFluid.FLOW, (int) plan.flow()[Plan.index(lx, lz)]), m);
                boolean lake = plan.lake()[Plan.index(lx, lz)];
                // A lake in a long drought, and the rivers in their dry season, are down a block: the top water goes as the
                // column is visited, and is not laid again till the rains or the season come back, when it fills from the
                // water still in it.
                if (seasonLow || lake && low(level, x, z)) {
                    BlockState at = chunk.getBlockState(m.set(x, w, z));
                    if ((at.is(ModBlocks.RIVER_WATER.get()) || at.is(Blocks.ICE)) && chunk.getBlockState(m.set(x, w + 1, z)).getFluidState().isEmpty()) {
                        level.setBlock(m.set(x, w, z), Blocks.AIR.defaultBlockState(), FLAGS);
                        RECEDED.increment();
                    }
                    w--;
                }
                if (dryStream(level, chunk, plan, x, z, lx, lz, g, w, m)) continue;
                if (g >= w) {
                    // Ground the quake lifted into a river's channel is cut through again; a lake's shore is its shore.
                    // A lid of rock that lava left on the water, where a flow ran out over it, goes whenever the river is
                    // looked over.
                    boolean cut = moved ? !lake && g - w < RECUT : lavaLid(chunk, x, z, g, w, m);
                    if (!cut || !recut(chunk, x, z, g, w, placed, m)) continue;
                    g = w - 1;
                    RECUT_COLUMNS.increment();
                }
                // The water stands no higher than the lowest bank that is not the river's own; a bank a block or two
                // low is built up to hold it, after a quake.
                int top = w;
                for (int[] d : SIDES) {
                    int nx = lx + d[0], nz = lz + d[1];
                    if (plan.waterAt(nx, nz) != Integer.MIN_VALUE) continue;
                    int bx = x + d[0], bz = z + d[1];
                    LevelChunk nc = (bx >> 4) == cp.x && (bz >> 4) == cp.z ? chunk
                            : level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
                    if (nc == null) continue;
                    int bank = ground(nc, bx, bz, m);
                    if (bank == Integer.MIN_VALUE) continue;
                    int fillUp = moved && drop(x, z) <= -1.0 ? BANK_FILL_DROPPED : BANK_FILL;
                    if (bank < w && moved && w - bank <= fillUp && buildBank(level, nc, bx, bz, bank, w, m)) bank = w;
                    top = Math.min(top, bank);
                }
                if (top <= g || top - g > DEEPEST) continue;
                if (!moved && !besideWater(level, chunk, x, z, top, m)) continue;
                if (!held(level, chunk, plan, x, z, lx, lz, g, top, m)) continue;
                BlockState run = water.setValue(RiverWaterFluid.FLOW, (int) plan.flow()[Plan.index(lx, lz)]);
                int here = fill(level, chunk, x, z, g, top, run, placed, m);
                if (here == 0) continue;
                LAID.add(here);
                // A lake where it snows is frozen over, as the generator left it.
                if (lake && top == w && chunk.getBlockState(m.set(x, w, z)).is(ModBlocks.RIVER_WATER.get())
                        && level.getBiome(m).value().coldEnoughToSnow(m)) {
                    level.setBlock(m, Blocks.ICE.defaultBlockState(), FLAGS);
                }
            }
        }
    }

    /** The tallest sheet of water a crack's column takes, blocks: as the generator lays it. */
    private static final int FALL_MOST = 48;

    /**
     * A stream's fall into a crack as the stream beside it now stands (CRACK_FALLS). The stream down a block in its dry
     * season takes the sheet's top with it, and a stream run dry takes the sheet: it was left falling from nothing. What is
     * gone while the stream's water stands beside it, a quake's work, is laid again, from the top to whatever lies under it.
     */
    private static void keepFall(ServerLevel level, LevelChunk chunk, Plan plan, int x, int z, int lx, int lz, boolean seasonLow,
                                 BlockState water, BlockPos.MutableBlockPos m) {
        int high = Integer.MIN_VALUE, want = Integer.MIN_VALUE;
        int[] from = null;
        for (int[] d : SIDES) {
            int n = plan.waterAt(lx + d[0], lz + d[1]);
            if (n == Integer.MIN_VALUE) continue;
            high = Math.max(high, n);
            if (DRIED.contains(ChunkPos.asLong(x + d[0], z + d[1]))) continue;
            if (seasonLow) n--;
            if (n > want) {
                want = n;
                from = d;
            }
        }
        if (high == Integer.MIN_VALUE) return;
        for (int y = high, stop = Math.max(want, high - FALL_MOST); y > stop; y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.is(ModBlocks.RIVER_WATER.get()) && !s.getFluidState().isSource()) level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
            else if (!s.isAir()) break;
        }
        if (from == null || !besideWater(level, chunk, x, z, want, m)) return;
        BlockState fall = water.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 8)
                .setValue(RiverWaterFluid.FLOW, RiverWaterFluid.wayOf(-from[0], -from[1]));
        for (int y = want; y > want - FALL_MOST; y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.isAir()) level.setBlock(m, fall, FLAGS);
            else if (!s.is(ModBlocks.RIVER_WATER.get()) || s.getFluidState().isSource()) break;
        }
    }

    /**
     * Fills a column with the river's water from over its ground {@code g} to {@code top}, through what is open; the
     * number of blocks laid.
     */
    private static int fill(ServerLevel level, LevelChunk chunk, int x, int z, int g, int top, BlockState run, LongSet placed,
                            BlockPos.MutableBlockPos m) {
        int here = 0;
        for (int y = g + 1; y <= top; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            // A block of the river's water left running (another mod moved it) is laid again as the still water it is.
            if (s.is(ModBlocks.RIVER_WATER.get()) && s.getFluidState().isSource()) continue;
            if (placed.contains(m.asLong())) break;
            // Ordinary water standing in the channel above the sea (a bucket emptied into it, or a hole a broken
            // block left, which before 0.11.3's fix filled with it and ran without end) is taken into the river.
            boolean open = s.isAir() || TerrainProbe.isVegetation(s) && !s.is(Blocks.SNOW)
                    || s.getFluidState().is(FluidTags.WATER) && !s.getFluidState().isSource()
                    || s.is(Blocks.WATER) && y > level.getSeaLevel();
            if (!open) {
                if (s.getFluidState().isSource()) continue;         // the sea's water, or a lake's own
                break;                                               // something standing in the channel
            }
            level.setBlock(m, run, FLAGS);
            here++;
        }
        return here;
    }

    /**
     * How far under the river's level ground beside it may lie and still be flooded from it after a quake, how far out
     * from the channel the flooded ground may reach, and over how many columns at most.
     */
    private static final int EDGE_DEEPEST = 8, EDGE_REACH = 4, EDGE_MOST = 24;

    /**
     * Ground at a river's edge, beside its channel but not in it, that a quake let down under the river's level: the
     * river floods it to its own level where higher ground closes it round, a few columns out at most. The generator's
     * water reached the edge from the channel; let down along the fault, a strip of it two columns wide lay dry beside
     * the refilled river, too wide for one column's banks to hold.
     */
    private static void edge(ServerLevel level, LevelChunk chunk, Plan plan, int lx, int lz, BlockState water,
                             BlockPos.MutableBlockPos m) {
        if (plan.reclaim()[Plan.index(lx, lz)] != Integer.MIN_VALUE) return;
        int w = Integer.MIN_VALUE, way = 0;
        for (int[] d : SIDES) {
            int i = Plan.index(lx + d[0], lz + d[1]);
            if (plan.water()[i] > w && !plan.lake()[i]) {
                w = plan.water()[i];
                way = plan.flow()[i];
            }
        }
        if (w == Integer.MIN_VALUE) return;
        ChunkPos cp = chunk.getPos();
        // The let-down ground from here, column by column, while it lies under the river's level.
        boolean[] seen = new boolean[18 * 18];
        int[] cols = new int[EDGE_MOST], grounds = new int[EDGE_MOST];
        int n = 0;
        int[] queue = new int[18 * 18];
        int head = 0, tail = 0;
        queue[tail++] = Plan.index(lx, lz);
        seen[Plan.index(lx, lz)] = true;
        while (head < tail) {
            int i = queue[head++];
            int cx = i / 18 - 1, cz = i % 18 - 1;
            if (Math.abs(cx - lx) + Math.abs(cz - lz) > EDGE_REACH) return;           // runs on: not closed in
            int x = cp.getMinBlockX() + cx, z = cp.getMinBlockZ() + cz;
            LevelChunk nc = (x >> 4) == cp.x && (z >> 4) == cp.z ? chunk : level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (nc == null) return;
            int g = ground(nc, x, z, m);
            if (g == Integer.MIN_VALUE || w - g > EDGE_DEEPEST || Reservoirs.heldBack(x, z)) return;
            if (g >= w) continue;                                                      // the higher ground round it
            if (n == EDGE_MOST) return;
            cols[n] = i;
            grounds[n++] = g;
            for (int[] d : SIDES) {
                int nx = cx + d[0], nz = cz + d[1];
                if (nx < -1 || nx > 16 || nz < -1 || nz > 16) return;
                int j = Plan.index(nx, nz);
                if (seen[j]) continue;
                if (plan.water()[j] != Integer.MIN_VALUE) continue;                   // the river itself
                if (plan.reclaim()[j] != Integer.MIN_VALUE) return;
                seen[j] = true;
                queue[tail++] = j;
            }
        }
        // Ground a block under the river at its edge is a bank as the generator left it; only ground let down further floods.
        boolean down = false;
        for (int k = 0; k < n; k++) down |= grounds[k] <= w - 2;
        if (!down) return;
        BlockState run = water.setValue(RiverWaterFluid.FLOW, way);
        for (int k = 0; k < n; k++) {
            int cx = cols[k] / 18 - 1, cz = cols[k] % 18 - 1;
            int x = cp.getMinBlockX() + cx, z = cp.getMinBlockZ() + cz;
            LevelChunk nc = (x >> 4) == cp.x && (z >> 4) == cp.z ? chunk : level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (nc == null) continue;
            int here = fill(level, nc, x, z, grounds[k], w, run, PlayerBuilt.inChunk(level, x >> 4, z >> 4), m);
            if (here > 0) {
                LAID.add(here);
                EDGES.increment();
            }
        }
    }

    private static final LongAdder EDGES = new LongAdder();

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /**
     * Another mod's water in a channel, under the river's level, taken back as the river's own: in a world generated
     * before the channels were taken back at generation, Streams Reflowing's water lay in the lower half of the rivers
     * (see {@code RiverWater.reclaim}).
     */
    private static void reclaim(ServerLevel level, LevelChunk chunk, int x, int z, int g, int w, BlockState run,
                                BlockPos.MutableBlockPos m) {
        for (int y = g + 1; y <= w; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!(s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)
                    || !RiverWaterFluid.foreignWater(s.getFluidState())) continue;
            level.setBlock(m, run, FLAGS);
            RECLAIMED.increment();
        }
    }

    private static final LongAdder RECLAIMED = new LongAdder();

    /** How far over a river's level water that does not belong there is looked for. */
    private static final int STRAY_REACH = 3;

    /**
     * Water over a river's level that does not belong there, taken away without waking anything round it: a block of
     * the river's own water standing alone above the river (pushed up out of the channel on top of a block put into
     * it, as Flowing Fluids did), and ordinary water lying on the river's surface, which does not mix with it.
     * The river's own water raised whole -- a flood, the spring's high water, a reservoir -- has more of it beside it
     * and stays.
     */
    private static void clearOver(ServerLevel level, LevelChunk chunk, int x, int z, int w, int fallTop,
                                  BlockPos.MutableBlockPos m) {
        for (int y = w + 1; y <= w + STRAY_REACH; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.getFluidState().isEmpty() || !(s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) return;
            boolean stray;
            if (s.is(ModBlocks.RIVER_WATER.get())) {
                // The curtain hung down this column's step belongs here, however narrow the stream.
                if (y <= fallTop) continue;
                // Water a river let out through a bank, running over or falling into this one (RiverSpill), runs as
                // vanilla's water does and goes when its river no longer reaches it; it is not taken away here.
                if (com.jeladastudios.ftsgeology.fluid.RiverWaterFluid.running(s.getFluidState())) continue;
                stray = !RiverSpill.inRiver(level, m);
            } else {
                stray = s.getFluidState().is(FluidTags.WATER)
                        && !chunk.getBlockState(m.set(x, y - 1, z)).getFluidState().isEmpty();
                m.set(x, y, z);
            }
            if (!stray) continue;
            level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
            CLEARED.increment();
        }
    }

    /** The tallest curtain kept, blocks: as tall as the generator hangs one. */
    private static final int CURTAIN_MOST = RiverSpill.CURTAIN_MOST;

    /**
     * The side of a river column whose river stands higher than its own water {@code w}: the step the generator hung a
     * curtain of falling water down (RiverWater's curtains), from the highest such river beside it; -1 where none does.
     * Lakes are left out: a lake's edge over a river gets its fall only where the generator judged it one.
     */
    static int curtainSide(Plan plan, int lx, int lz, int w) {
        int best = -1, top = w;
        for (int i = 0; i < SIDES.length; i++) {
            int nx = lx + SIDES[i][0], nz = lz + SIDES[i][1];
            int n = plan.waterAt(nx, nz);
            if (n == Integer.MIN_VALUE || plan.lake()[Plan.index(nx, nz)] || n <= top) continue;
            top = n;
            best = i;
        }
        return best;
    }

    /**
     * Keeps the curtain of falling water hung down a river's step or fall, from over this column's water {@code w} up
     * to {@code top}, the water of the river beside it at side {@code d}: whatever of it is gone -- a block a player put
     * into it and took out, the curtain under it run off -- is laid again, as long as the river's water stands at the
     * top beside it and at the foot here. Anything else standing in the curtain (a player's block, rock) is left, and the
     * curtain over it with it.
     */
    private static void keepCurtain(ServerLevel level, LevelChunk chunk, int x, int z, int w, int top, int[] d,
                                    BlockState water, BlockPos.MutableBlockPos m) {
        if (!chunk.getBlockState(m.set(x, w, z)).is(ModBlocks.RIVER_WATER.get())) return;
        int bx = x + d[0], bz = z + d[1];
        LevelChunk nc = (bx >> 4) == (x >> 4) && (bz >> 4) == (z >> 4) ? chunk
                : level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (nc == null || !nc.getBlockState(m.set(bx, top, bz)).is(ModBlocks.RIVER_WATER.get())) return;
        BlockState fall = water.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 8)
                .setValue(RiverWaterFluid.FLOW, RiverWaterFluid.wayOf(-d[0], -d[1]));
        int laid = 0;
        for (int y = w + 1; y <= top; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.is(ModBlocks.RIVER_WATER.get())) continue;
            if (!s.isAir()) break;
            level.setBlock(m, fall, FLAGS);
            laid++;
        }
        if (laid > 0) CURTAINS_KEPT.add(laid);
    }

    private static final LongAdder CURTAINS_KEPT = new LongAdder();

    /** How dry a region's spell is for its lakes to go down a block (see Storms#spell). */
    private static final double DROUGHT = 0.2;

    /** Whether the lakes round a place are down a block: the region is in a long drought. */
    static boolean low(ServerLevel level, int x, int z) {
        return GeyserConfig.LAKE_LEVELS.get() && com.jeladastudios.ftsgeology.weather.Storms.spell(level, x, z) < DROUGHT;
    }

    /** The ground of a column, under its water, plants and trees; read straight from its chunk. */
    private static int ground(LevelChunk chunk, int x, int z, BlockPos.MutableBlockPos m) {
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        int floor = Math.max(chunk.getMinBuildHeight(), top - 128);
        for (int y = top; y > floor; y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty() || TerrainProbe.isVegetation(s) || TerrainProbe.isTreePart(s)
                    || s.is(Blocks.ICE)) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    /** The deepest a column is filled: a hole deeper than that under a channel is a cave's, not the river's. */
    private static final int DEEPEST = 24;

    /**
     * Whether every block of water to be laid in a column has something on each side of it: rock, water, or a column of
     * the river that takes water too. A cave opening off the side of a fallen-in channel would have water standing in
     * the open in it.
     */
    private static boolean held(ServerLevel level, LevelChunk chunk, Plan plan, int x, int z, int lx, int lz, int g,
                                int top, BlockPos.MutableBlockPos m) {
        for (int[] d : SIDES) {
            if (plan.waterAt(lx + d[0], lz + d[1]) != Integer.MIN_VALUE) continue;
            int bx = x + d[0], bz = z + d[1];
            LevelChunk nc = (bx >> 4) == (x >> 4) && (bz >> 4) == (z >> 4) ? chunk
                    : level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
            if (nc == null) return false;
            for (int y = g + 1; y <= top; y++) {
                BlockState s = nc.getBlockState(m.set(bx, y, bz));
                if (s.isAir() || TerrainProbe.isVegetation(s) && s.getFluidState().isEmpty()) return false;
            }
        }
        return true;
    }

    /** Whether water stands beside a column at or just under the level it is to take. */
    private static boolean besideWater(ServerLevel level, LevelChunk chunk, int x, int z, int top,
                                       BlockPos.MutableBlockPos m) {
        for (int[] d : SIDES) {
            int bx = x + d[0], bz = z + d[1];
            LevelChunk nc = (bx >> 4) == (x >> 4) && (bz >> 4) == (z >> 4) ? chunk
                    : level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
            if (nc == null) continue;
            for (int y = top; y >= top - 1; y--) {
                if (nc.getBlockState(m.set(bx, y, bz)).getFluidState().is(FluidTags.WATER)) return true;
            }
        }
        return false;
    }

    /** Cuts a channel the ground rose into down to its water, taking only the world's own ground. */
    private static boolean recut(LevelChunk chunk, int x, int z, int g, int w, LongSet placed, BlockPos.MutableBlockPos m) {
        for (int y = w; y <= g; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (placed.contains(m.asLong()) || EruptionHandler.isPlayerPlaced(s) || s.hasBlockEntity()) return false;
        }
        ServerLevel level = (ServerLevel) chunk.getLevel();
        for (int y = g + 2; y >= w; y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!s.isAir()) level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        return true;
    }

    /** How thick a lid of lava's rock on a river's water may be and still be taken off it. */
    private static final int LID = 2;

    /**
     * Whether the top of a column is a thin lid of the rock lava leaves where it meets water, lying on the river's own
     * water: lava run out over a river (a fissure's or a volcano's, carried on by another mod's counted fluids) set on
     * it as a skin of stone that nothing took off again.
     */
    private static boolean lavaLid(LevelChunk chunk, int x, int z, int g, int w, BlockPos.MutableBlockPos m) {
        if (g - w < 1 || g - w > LID || !chunk.getBlockState(m.set(x, w, z)).is(ModBlocks.RIVER_WATER.get())) return false;
        for (int y = w + 1; y <= g; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!(s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.OBSIDIAN) || s.is(Blocks.BASALT)
                    || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.MAGMA_BLOCK)
                    || s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || s.is(ModBlocks.BASALT_LAYER.get()))) return false;
        }
        return true;
    }

    /** Builds a bank up to the water beside it, from what the bank is made of: its top over the soil under it. */
    private static boolean buildBank(ServerLevel level, LevelChunk chunk, int x, int z, int bank, int w,
                                     BlockPos.MutableBlockPos m) {
        BlockState top = chunk.getBlockState(m.set(x, bank, z));
        if (EruptionHandler.isPlayerPlaced(top) || top.hasBlockEntity() || !top.getFluidState().isEmpty()) return false;
        if (PlayerBuilt.contains(level, m)) return false;
        for (int y = bank + 1; y <= w; y++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!s.isAir() && !TerrainProbe.isVegetation(s)) return false;
        }
        BlockState under = top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.PODZOL) || top.is(Blocks.MYCELIUM)
                ? Blocks.DIRT.defaultBlockState() : top;
        level.setBlock(m.set(x, bank, z), under, FLAGS);
        for (int y = bank + 1; y <= w; y++) level.setBlock(m.set(x, y, z), y == w ? top : under, FLAGS);
        BANKS.increment();
        return true;
    }

    /**
     * A small stream over ground the wells round it have drawn down two blocks and more runs dry there: its water goes,
     * and stays gone until the drawdown is back under a block, when the column fills from its ends as any drained
     * stretch does. A river or a lake holds. True while the column is dry.
     */
    private static boolean dryStream(ServerLevel level, LevelChunk chunk, Plan plan, int x, int z, int lx, int lz, int g, int w,
                                     BlockPos.MutableBlockPos m) {
        if (!GeyserConfig.STREAMS_DRY_UP.get() || !plan.narrow()[Plan.index(lx, lz)]) return false;
        long col = ChunkPos.asLong(x, z);
        double drawn = Aquifer.drawdown(level, x + 0.5, z + 0.5);
        boolean dry = DRIED.contains(col) ? drawn >= WET_AT : drawn >= DRY_AT;
        if (!dry) {
            DRIED.remove(col);
            return false;
        }
        if (DRIED.add(col)) DRIED_COLUMNS.increment();
        for (int y = w; y > g; y--) {
            if (chunk.getBlockState(m.set(x, y, z)).is(ModBlocks.RIVER_WATER.get())) level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        return true;
    }

    public static String summary() {
        return String.format(java.util.Locale.ROOT,
                "river repair: %d chunks laid again, %d blocks of water, %d channels cut through, %d edge columns let down filled, %d banks built up, %d stream columns run dry, %d lake columns down a block in a drought, %d blocks of stray water cleared off the rivers, %d of another mod's water taken back, %d blocks of falling water laid again",
                CHUNKS.sum(), LAID.sum(), RECUT_COLUMNS.sum(), EDGES.sum(), BANKS.sum(), DRIED_COLUMNS.sum(), RECEDED.sum(), CLEARED.sum(), RECLAIMED.sum(), CURTAINS_KEPT.sum());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PLANS.clear();
        MOVED.clear();
        KEEP.clear();
        DRIED.clear();
        WAIT_SINCE.clear();
        synchronized (MOVES) {
            MOVES.clear();
        }
    }
}
