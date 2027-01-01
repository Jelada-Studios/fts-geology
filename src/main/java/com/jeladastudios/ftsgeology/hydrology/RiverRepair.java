// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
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
    /** The furthest they are looked over where the rivers go down in a dry season, whatever the server's simulation distance. */
    private static final int SEASON_REACH = 10;
    /** The most chunks remembered. */
    private static final int REMEMBERED = 4096;

    /**
     * What the network says of a chunk's columns and the ring round it, 18 by 18: the water level, or
     * {@link Integer#MIN_VALUE} where no river or lake is; which way it runs; whether it is a lake; whether it is a column
     * of a crack that takes what falls from a stream beside it; which drawn lake it is of, from 1, 0 for a pond's, a
     * river's or a pool's in one; and the box round each of the drawn lakes here (LakeFall). A river's column that stands
     * level with a drawn lake it runs into or out of has that lake's number too: it goes down and comes back with the lake.
     * Last, which level stretch of a river a column is of ({@link RiverNetwork#stretch}), from 1, and each stretch's place
     * and level: a stretch goes down whole.
     */
    record Plan(int[] water, byte[] flow, boolean[] lake, boolean[] narrow, int[] reclaim, boolean[] fall, byte[] drawn,
                int[][] lakeBoxes, byte[] stretch, int[][] stretches) {
        static int index(int lx, int lz) {
            return (lx + 1) * 18 + (lz + 1);
        }

        int waterAt(int lx, int lz) {
            return water[index(lx, lz)];
        }
    }

    /** A chunk with no river or lake anywhere near it. */
    private static final Plan DRY = new Plan(new int[0], new byte[0], new boolean[0], new boolean[0], new int[0], new boolean[0], new byte[0], new int[0][],
            new byte[0], new int[0][]);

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
            CHUNKS = new LongAdder(), DRIED_COLUMNS = new LongAdder(), RECEDED = new LongAdder(), CLEARED = new LongAdder(),
            LAKE_DRIED = new LongAdder(), LAKE_WET = new LongAdder();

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
            // Where the rivers have seasons, as far as the chunks round a player are run: gone down four chunks out and no
            // further, a river stood a block over itself in plain sight.
            int reach = !SeasonalRivers.on() ? KEEP_REACH
                    : Math.max(KEEP_REACH, Math.min(SEASON_REACH, server.getPlayerList().getSimulationDistance()));
            for (ServerPlayer p : level.players()) {
                if (p.isSpectator()) continue;
                ChunkPos at = p.chunkPosition();
                java.util.Set<String> whole = new java.util.HashSet<>();
                for (int dx = -reach; dx <= reach; dx++) {
                    for (int dz = -reach; dz <= reach; dz++) {
                        long key = ChunkPos.asLong(at.x + dx, at.z + dz);
                        // The near ones before what is left of the last look: the wide reach of a dry season is five
                        // times as many chunks, and they would wait behind the far ones of every player.
                        if (Math.max(Math.abs(dx), Math.abs(dz)) <= KEEP_REACH) KEEP.addAndMoveToFirst(key);
                        else KEEP.add(key);
                        // A lake that goes up and down whole (LakeFall) is looked over whole, past the reach too.
                        Plan plan = PLANS.get(key);
                        if (plan == null) continue;
                        for (int[] box : plan.lakeBoxes()) {
                            if (!LakeFall.whole(box) || !whole.add(java.util.Arrays.toString(box))) continue;
                            for (int cx = box[0] >> 4; cx <= box[2] >> 4; cx++) {
                                for (int cz = box[1] >> 4; cz <= box[3] >> 4; cz++) KEEP.add(ChunkPos.asLong(cx, cz));
                            }
                        }
                    }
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
     * with a pillar of water where the ground dropped. Kept with the world: a river laid so came back in steps on its
     * old level after a restart.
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
        kept(level).setDirty();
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
        // Taken before it is handed over: a server stopped and another begun before it ran has none of this world's plans.
        int seen = movesSeen;
        CompletableFuture.runAsync(() -> {
            try {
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
        byte[] drawn = new byte[18 * 18];
        java.util.List<RiverPieces.LakeMask> drawnLakes = new java.util.ArrayList<>(2);
        byte[] stretch = new byte[18 * 18];
        java.util.List<RiverNetwork.Stretch> stretches = new java.util.ArrayList<>(4);
        java.util.List<int[]> places = new java.util.ArrayList<>(4);
        Map<RiverNetwork.Level, RiverNetwork.Stretch> found = new java.util.HashMap<>();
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
                RiverNetwork.Stretch run = lake[i] ? null
                        : RiverNetwork.stretch(cx * 16 + lx, cz * 16 + lz, (int) Math.floor(a.water()), found);
                if (run != null) {
                    int of = stretches.indexOf(run);
                    if (of < 0) {
                        of = stretches.size();
                        stretches.add(run);
                        places.add(new int[]{run.x(), run.z(), (int) Math.floor(a.water())});
                    }
                    stretch[i] = (byte) Math.min(Byte.MAX_VALUE, of + 1);
                }
                if (lake[i] || run != null && down == 0) {
                    RiverPieces.LakeMask in = lake[i] ? RiverNetwork.lakeAt(cx * 16 + lx, cz * 16 + lz) : run.lake();
                    if (in != null) {
                        int of = drawnLakes.indexOf(in);
                        if (of < 0) {
                            of = drawnLakes.size();
                            drawnLakes.add(in);
                        }
                        drawn[i] = (byte) Math.min(Byte.MAX_VALUE, of + 1);
                    }
                }
                // By the width the network laid (trendHalf): a stream whose width wanders (RIVER_REACHES) dries all along
                // or not at all, not in patches.
                narrow[i] = !a.lake() && a.trendHalf() <= 2.5;
                if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) any = true;
            }
        }
        return any ? new Plan(water, flow, lake, narrow, reclaim, fall, drawn,
                drawnLakes.stream().map(RiverPieces.LakeMask::box).toArray(int[][]::new),
                stretch, places.toArray(int[][]::new)) : DRY;
    }

    /**
     * Lays one chunk's river and lake water again. After a quake every column is laid; otherwise only one that has
     * water beside it at its level, so a drained stretch fills from its ends, a column a visit.
     */
    private static void lay(ServerLevel level, LevelChunk chunk, Plan plan, boolean moved) {
        ChunkPos cp = chunk.getPos();
        LongSet placed = PlayerBuilt.inChunk(level, cp.x, cp.z);
        // What the lakes' low water left dry (LakeDrying), and whether any of it is here.
        LakeDrying.LeftDry lakeDried = LakeDrying.leftDry(level);
        boolean anyDry = lakeDried.any(cp.x, cp.z);
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // The rivers here in their dry season (read once for the chunk).
        boolean seasonLow = SeasonalRivers.low(level, cp.getMiddleBlockX(), cp.getMiddleBlockZ()), riversLow = seasonLow;
        // Each lake here at its own level: two small ones in one chunk are not one wide one.
        LakeFall.Level[] lakes = new LakeFall.Level[plan.lakeBoxes().length];
        boolean lakesLow = false;
        for (int i = 0; i < lakes.length; i++) {
            lakes[i] = lakeLevel(level, plan.lakeBoxes()[i]);
            lakesLow |= lakes[i] != LakeFall.Level.FULL;
        }
        // Each level stretch of river goes down whole, by the season at one place of it: asked chunk by chunk, where one season
        // ran up against another the river stood a block over itself along the chunks' edge.
        boolean[] low = new boolean[plan.stretches().length + 1];
        low[0] = seasonLow;
        for (int i = 1; i < low.length; i++) {
            int[] at = plan.stretches()[i - 1];
            low[i] = SeasonalRivers.low(level, at[0], at[1], at[2]);
            riversLow |= low[i];
        }
        int[] now = now(plan, lakes, low);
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
                    if (plan.fall()[Plan.index(lx, lz)]) keepFall(level, chunk, plan, cp.getMinBlockX() + lx, cp.getMinBlockZ() + lz, lx, lz, now, water, m);
                    else if (moved) edge(level, chunk, plan, lx, lz, water, m);
                    continue;
                }
                int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                if (Reservoirs.heldBack(x, z)) continue;       // a reservoir filling upstream takes this water
                // A drawn lake goes down whole or not at all (LakeFall), and the river level with it as it does.
                int of = plan.drawn()[Plan.index(lx, lz)];
                boolean drawn = of > 0;
                LakeFall.Level its = drawn ? lakes[of - 1] : LakeFall.Level.FULL;
                if (its == LakeFall.Level.LEAVE && !moved) continue;
                boolean down = now[Plan.index(lx, lz)] < w;
                // The falling water hung down this column's step from the higher river beside it: kept, and laid again
                // where it is gone, from the level the one stands at now to the other's. Where the higher river has gone down,
                // the top of the fall goes with it.
                int kept = now[Plan.index(lx, lz)];
                int fallTop = fallTop(now, plan.lake(), lx, lz, kept);
                trimCurtain(level, chunk, x, z, Math.max(kept, fallTop), fallTop(plan.water(), plan.lake(), lx, lz, w), m);
                clearOver(level, chunk, x, z, w, fallTop, m);
                if (!down) keepCurtain(level, chunk, x, z, w, fallTop, curtainSide(now, plan.lake(), lx, lz, w), false, water, m);
                // Another mod's decoration lying on the river's water (Burnt's sulphur, laid after the chunk was made),
                // never what a player put there.
                BlockState over = chunk.getBlockState(m.set(x, w + 1, z));
                if (com.jeladastudios.ftsgeology.worldgen.RiverWater.laidOver(over) && !LakeDrying.lily(over) && !placed.contains(m.asLong())
                        && chunk.getBlockState(m.set(x, w, z)).is(ModBlocks.RIVER_WATER.get())) {
                    level.setBlock(m.set(x, w + 1, z), Blocks.AIR.defaultBlockState(), FLAGS);
                    CLEARED.increment();
                }
                int g = ground(chunk, x, z, m);
                if (g == Integer.MIN_VALUE) continue;
                reclaim(level, chunk, x, z, g, w, water.setValue(RiverWaterFluid.FLOW, (int) plan.flow()[Plan.index(lx, lz)]), m);
                boolean lake = plan.lake()[Plan.index(lx, lz)];
                // A small lake in a long drought, and the rivers in their dry season, are down a block: the top water goes as
                // the column is visited, and is not laid again till the rains or the season come back, when it fills from
                // the water still in it.
                if (anyDry && lake && !down && LakeDrying.refill(level, chunk, x, z, w, placed, lakeDried, m)) {
                    // The lake back at its level: a block it left dry in its top layer holds water again (LakeDrying).
                    LAKE_WET.increment();
                }
                if (down) {
                    // What held water of its own in a fallen lake's top layer gives it up first (LakeDrying): a
                    // waterlogged fence or slab is left dry, the seagrass and kelp there go, and a lily comes down with the
                    // water. In a river only the plants go.
                    int dried = LakeDrying.column(level, chunk, x, z, w,
                            water.setValue(RiverWaterFluid.FLOW, (int) plan.flow()[Plan.index(lx, lz)]), lake, placed, lakeDried, m);
                    if (dried > 0) LAKE_DRIED.add(dried);
                    BlockState at = chunk.getBlockState(m.set(x, w, z));
                    // A still block goes, under a step's fall too: the fall comes down to the lower water below.
                    BlockState above = chunk.getBlockState(m.set(x, w + 1, z));
                    if ((at.is(ModBlocks.RIVER_WATER.get()) && at.getFluidState().isSource() || at.is(Blocks.ICE))
                            && (above.getFluidState().isEmpty() || hung(above))) {
                        level.setBlock(m.set(x, w, z), hung(above) ? above : Blocks.AIR.defaultBlockState(), FLAGS);
                        RECEDED.increment();
                    }
                    w--;
                    keepCurtain(level, chunk, x, z, Math.max(w, g), fallTop, curtainSide(now, plan.lake(), lx, lz, w),
                            g >= w, water, m);
                }
                if (dryStream(level, chunk, plan, x, z, lx, lz, g, w, plan.waterAt(lx, lz), placed, m)) continue;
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
                // A lake where it snows is frozen over, as the generator left it: a river's biome on it is read as RiverWater does.
                if (lake && top == w && chunk.getBlockState(m.set(x, w, z)).is(ModBlocks.RIVER_WATER.get())
                        && com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.iced(
                                com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.coldOf(level, level.getBiome(m)), m)) {
                    level.setBlock(m, Blocks.ICE.defaultBlockState(), FLAGS);
                }
            }
        }
        // The plants that went with low water grow back, a few at a time, once the water has been back for a while.
        if (!moved && lakeDried.plants.any(cp.x, cp.z)) {
            PLANTS_BACK.add(PlantsBack.regrow(level, chunk, placed, lakeDried,
                    riversLow || lakesLow, DRIED, m));
        }
    }

    private static final LongAdder PLANTS_BACK = new LongAdder();

    /** The tallest sheet of water a crack's column takes, blocks: as the generator lays it. */
    private static final int FALL_MOST = 48;

    /**
     * A stream's fall into a crack as the stream beside it now stands (CRACK_FALLS). The stream down a block in its dry
     * season takes the sheet's top with it, and a stream run dry takes the sheet: it was left falling from nothing. What is
     * gone while the stream's water stands beside it, a quake's work, is laid again, from the top to whatever lies under it.
     */
    private static void keepFall(ServerLevel level, LevelChunk chunk, Plan plan, int x, int z, int lx, int lz, int[] now,
                                 BlockState water, BlockPos.MutableBlockPos m) {
        int high = Integer.MIN_VALUE, want = Integer.MIN_VALUE;
        int[] from = null;
        for (int[] d : SIDES) {
            int n = plan.waterAt(lx + d[0], lz + d[1]);
            if (n == Integer.MIN_VALUE) continue;
            high = Math.max(high, n);
            if (DRIED.contains(ChunkPos.asLong(x + d[0], z + d[1]))) continue;
            n = now[Plan.index(lx + d[0], lz + d[1])];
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
            // A lily gone down with the water comes up with it, onto the water laid where it lay.
            if (y == top && LakeDrying.lily(s) && LakeDrying.bearsLily(chunk.getBlockState(m.set(x, y - 1, z)))) {
                if (!chunk.getBlockState(m.set(x, y + 1, z)).isAir()) break;
                LakeDrying.moveLily(level, new BlockPos(x, y, z), new BlockPos(x, y + 1, z), run, placed);
                here++;
                break;
            }
            m.set(x, y, z);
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
     * and stays, and so does the curtain of a step, up to {@code fallTop}.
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
    static int curtainSide(int[] levels, boolean[] lake, int lx, int lz, int w) {
        int best = -1, top = w;
        for (int i = 0; i < SIDES.length; i++) {
            int nx = lx + SIDES[i][0], nz = lz + SIDES[i][1];
            int n = levels[Plan.index(nx, nz)];
            if (n == Integer.MIN_VALUE || lake[Plan.index(nx, nz)] || n <= top) continue;
            top = n;
            best = i;
        }
        return best;
    }

    /** How high the falling water down a river column's step reaches ({@link #curtainSide}); {@link Integer#MIN_VALUE} for none. */
    static int fallTop(int[] levels, boolean[] lake, int lx, int lz, int w) {
        int side = curtainSide(levels, lake, lx, lz, w);
        return side < 0 ? Integer.MIN_VALUE
                : Math.min(w + CURTAIN_MOST, levels[Plan.index(lx + SIDES[side][0], lz + SIDES[side][1])]);
    }

    /**
     * The level each column of a plan is kept at now: its own, or a block under it where its lake or its stretch of river
     * is down ({@code low}, by the number of the stretch). A lake left as it stands, not all of it loaded, counts as at its own.
     */
    static int[] now(Plan plan, LakeFall.Level[] lakes, boolean[] low) {
        int[] now = plan.water().clone();
        for (int i = 0; i < now.length; i++) {
            if (now[i] == Integer.MIN_VALUE) continue;
            int of = plan.drawn()[i];
            if (of > 0 ? lakes[of - 1] == LakeFall.Level.LOW : low[plan.stretch()[i]]) now[i]--;
        }
        return now;
    }

    /** Whether a block is the falling water hung down a river's step: not still, and not let out through a bank. */
    private static boolean hung(BlockState s) {
        return s.is(ModBlocks.RIVER_WATER.get()) && !s.getFluidState().isSource() && !RiverWaterFluid.running(s.getFluidState());
    }

    /** Takes away the top of a step's falling water, over {@code top} up to {@code was}, once the river it fell from is lower. */
    private static void trimCurtain(ServerLevel level, LevelChunk chunk, int x, int z, int top, int was, BlockPos.MutableBlockPos m) {
        for (int y = was; y > top; y--) {
            if (hung(chunk.getBlockState(m.set(x, y, z)))) level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }

    /**
     * Keeps the curtain of falling water hung down a river's step or fall, from over this column's water {@code w} up
     * to {@code top}, the water of the river beside it at side {@code d}: whatever of it is gone -- a block a player put
     * into it and took out, the curtain under it run off -- is laid again, as long as the river's water stands at the
     * top beside it and at the foot here; onto the bare bed {@code w} where low water has left it dry. Anything else
     * standing in the curtain (a player's block, rock) is left, and the curtain over it with it.
     */
    private static void keepCurtain(ServerLevel level, LevelChunk chunk, int x, int z, int w, int top, int side,
                                    boolean bare, BlockState water, BlockPos.MutableBlockPos m) {
        if (side < 0) return;
        int[] d = SIDES[side];
        BlockState foot = chunk.getBlockState(m.set(x, w, z));
        if (!foot.is(ModBlocks.RIVER_WATER.get()) && !(bare && foot.isSolidRender(level, m))) return;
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

    /**
     * The level the lakes in a box are kept at now (LakeFall), asked at their middle, so that a lake across the edge of two
     * regions' weather is one lake. The chunks of one that is to change are all looked over in the same round.
     */
    private static LakeFall.Level lakeLevel(ServerLevel level, int[] box) {
        if (!LakeFall.whole(box)) return LakeFall.Level.FULL;
        int mx = (box[0] + box[2]) >> 1, mz = (box[1] + box[3]) >> 1;
        boolean loaded = true;
        for (int cx = box[0] >> 4; cx <= box[2] >> 4 && loaded; cx++) {
            for (int cz = box[1] >> 4; cz <= box[3] >> 4 && loaded; cz++) loaded = level.getChunkSource().getChunkNow(cx, cz) != null;
        }
        return LakeFall.level(box, low(level, mx, mz) || SeasonalRivers.low(level, mx, mz), loaded);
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
            if (placed.contains(m.asLong()) || s.hasBlockEntity()
                    || EruptionHandler.isPlayerPlaced(s) && !StepClear.stepAt((ServerLevel) chunk.getLevel(), x, y, z)) return false;
        }
        // What stands on the ground goes with it: grass and snow, not a crop, a chest or a wall somebody put there.
        for (int y = g + 1; y <= g + 2; y++) {
            if (chunk.getBlockState(m.set(x, y, z)).hasBlockEntity() || placed.contains(m.asLong())) return false;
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
        // One of the land's own half steps on the bank goes: the bank is built up from the ground under it.
        if (StepClear.stepAt(level, x, bank, z)) StepClear.off(level, x, --bank, z);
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
     * stretch does. A river or a lake holds. The plants that live under its water go with it, each a block of plain water,
     * and a lily, remembered at the stream's {@code usual} level; what a player put there stays. True while the column is dry.
     */
    private static boolean dryStream(ServerLevel level, LevelChunk chunk, Plan plan, int x, int z, int lx, int lz, int g, int w,
                                     int usual, LongSet placed, BlockPos.MutableBlockPos m) {
        if (!GeyserConfig.STREAMS_DRY_UP.get() || !plan.narrow()[Plan.index(lx, lz)]) return false;
        long col = ChunkPos.asLong(x, z);
        double drawn = Aquifer.drawdown(level, x + 0.5, z + 0.5);
        boolean dry = DRIED.contains(col) ? drawn >= WET_AT : drawn >= DRY_AT;
        if (!dry) {
            DRIED.remove(col);
            return false;
        }
        if (DRIED.add(col)) DRIED_COLUMNS.increment();
        boolean lilyGone = LakeDrying.takeLily(level, chunk, x, w + 1, z, placed, m);
        boolean remember = PlantsBack.on(level);
        if (lilyGone && remember) PlantsBack.remember(LakeDrying.leftDry(level), BlockPos.asLong(x, usual, z), PlantsBack.LILY);
        for (int y = w; y > g; y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.is(ModBlocks.RIVER_WATER.get())) level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
            else if (!placed.contains(m.asLong()) && LakeDrying.lowered(s, false, lilyGone && y == w) != null) {
                if (remember) PlantsBack.remember(LakeDrying.leftDry(level), m.asLong(), PlantsBack.kindOf(s, false));
                // With no word to its other half, which would leave plain water where it stood.
                level.setBlock(m, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
            }
        }
        return true;
    }

    public static String summary() {
        return String.format(java.util.Locale.ROOT,
                "river repair: %d chunks laid again, %d blocks of water, %d channels cut through, %d edge columns let down filled, %d banks built up, %d stream columns run dry, %d lake columns down a block in a drought (%d blocks in them dried, %d wetted again), %d blocks of stray water cleared off the rivers, %d of another mod's water taken back, %d blocks of falling water laid again, %d water plants grown back",
                CHUNKS.sum(), LAID.sum(), RECUT_COLUMNS.sum(), EDGES.sum(), BANKS.sum(), DRIED_COLUMNS.sum(), RECEDED.sum(), LAKE_DRIED.sum(), LAKE_WET.sum(), CLEARED.sum(), RECLAIMED.sum(), CURTAINS_KEPT.sum(), PLANTS_BACK.sum());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        synchronized (MOVES) {
            MOVES.clear();
            movesSeen++;
        }
        PLANS.clear();
        MOVED.clear();
        KEEP.clear();
        DRIED.clear();
        WAIT_SINCE.clear();
    }

    /** The moves kept with the overworld ({@link #MOVES}): the map is the working copy, this writes it out. */
    private static final class Kept extends net.minecraft.world.level.saveddata.SavedData {
        @Override
        public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag) {
            synchronized (MOVES) {
                long[] at = new long[MOVES.size()];
                int[] by = new int[at.length];
                int i = 0;
                for (var e : MOVES.long2IntEntrySet()) {
                    at[i] = e.getLongKey();
                    by[i++] = e.getIntValue();
                }
                tag.putLongArray("at", at);
                tag.putIntArray("by", by);
            }
            return tag;
        }

        static Kept load(net.minecraft.nbt.CompoundTag tag) {
            long[] at = tag.getLongArray("at");
            int[] by = tag.getIntArray("by");
            synchronized (MOVES) {
                for (int i = 0; i < Math.min(at.length, by.length); i++) MOVES.put(at[i], by[i]);
                movesSeen++;
            }
            return new Kept();
        }
    }

    private static Kept kept(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Kept::load, Kept::new, "fts_geology_river_moves");
    }

    /** Read back as the level loads, before any chunk of it asks for its rivers. */
    @SubscribeEvent
    public static void onLevelLoad(net.minecraftforge.event.level.LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())) kept(level);
    }
}
