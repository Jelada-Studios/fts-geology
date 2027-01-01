// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Lets the ground an earthquake tore up settle afterwards, over a few passes along the corridor.
 *
 * <ul>
 *   <li><b>Spikes fall:</b> a column three or more above all four neighbours loses its top block.</li>
 *   <li><b>What stood on it comes down:</b> a stack left hanging is set back down on the new ground,
 *       blocks and states intact. Plants whose ground fell away are cleared, as on a fresh scarp.</li>
 *   <li><b>Crests shed to their foot:</b> a column four above its lowest neighbour moves its top
 *       block onto that neighbour, so a scarp grows a talus apron.</li>
 * </ul>
 *
 * <p>Only columns the quake edited are visited. {@code unsupportedBlocksFall} turns falling off and
 * {@code fallingIncludesPlayerBlocks} leaves builds where they are. Every write goes without neighbour
 * shape updates ({@link Earthquake#FLAGS}): those cost more than the quake, dropped every plant they
 * undermined as an item, and loaded the chunk next door on the server thread.</p>
 */
public final class Weathering {

    private Weathering() {}

    /**
     * How many passes the corridor gets. The first and the last reseat what was growing on the
     * ground; the one between takes the raw edges off the rock.
     */
    private static final int PASSES = 5;
    /**
     * The pass that brings down what hangs a second time, after the rock has relaxed, and the finishing ones: twice,
     * since taking a column down changes what its neighbours stand over.
     */
    private static final int SECOND_FALL = 2, FINISH = 3;

    /** How far above the new ground to look for the underside of a hanging stack; covers the deepest cut. */
    private static final int GAP_SEARCH = 40;

    /** Tallest hanging stack brought down. Separate from {@link #GAP_SEARCH} so a big tree fits after a deep drop. */
    private static final int STACK_LIMIT = 48;

    /** How far across from a felled trunk its crown is taken: a canopy's reach, and a little of the next tree's. */
    static final int CROWN_REACH = 6, GREAT_REACH = 11;

    /** How far the corridor is widened before settling, so a wide canopy's outer leaves are visited too. */
    private static final int CORRIDOR_DILATION = 12;

    /** Columns examined per tick at most; the wall-clock budget is the real brake. */
    private static final int COLUMNS_PER_TICK = 1000;

    /** Ground must stand at least this far above ALL neighbours before it counts as a spike. */
    private static final int SPIKE = 3;

    /** Ground must stand at least this far above its LOWEST neighbour before the crest sheds. */
    private static final int SCARP = 4;
    /** The same for loose ground, and how many blocks one column may shed in a pass. */
    private static final int LOOSE_SCARP = 3, SHED_MOST = 8;

    /** One rupture corridor relaxing. */
    private static final class Job {
        final ResourceKey<Level> dimension;
        final long[] columns;
        /** Per column, the highest Y the quake turned to air: the anchor {@link #reseat} measures ground from. */
        final Long2IntMap excavated;
        /** Per felled trunk column, the Y its trunk stood on, so the log can count trees. */
        final Long2IntOpenHashMap felledBase = new Long2IntOpenHashMap();
        /** Time spent, and the longest slice, so a slow corridor shows in the log. */
        long nanos, worstNanos;
        int cursor;
        int pass;
        int moved;
        /** Dynamic Trees wood known to belong to a tree that stands, and the loose pieces of it taken down. */
        final LongOpenHashSet woodHeld = new LongOpenHashSet();
        int loose;
        /** Blocks known to be joined to ground, and the loose pieces of buildings brought down. */
        final LongOpenHashSet builtHeld = new LongOpenHashSet();
        int debris;
        /** Ground and wood known to hold, and the pieces of ground and trees left in the air brought down. */
        final LongOpenHashSet groundHeld = new LongOpenHashSet(), treeHeld = new LongOpenHashSet(), crownHeld = new LongOpenHashSet();
        int afloat, trees;
        /** When the last pass may start: the buildings still coming down have landed by then. */
        long lastPassAt;
        /** Only a sweep for pieces of buildings left in the air ({@link #sweep}): the ground is not touched. */
        final boolean sweep;
        /**
         * The columns the quake itself moved, or null where not known (settling parked for a chunk and taken up again): a
         * loose bank slumps to a slope only beside them, so the cliffs the land had of its own stay.
         */
        LongOpenHashSet quaked;

        /** Bounding box, so {@link #pendingNear} does not walk every column each tick. Generous, never early. */
        final int minX, maxX, minZ, maxZ;
        /**
         * The whole rupture this tile of it belongs to, or null for settling queued on its own (a slide, a parked chunk
         * taken up again, a sweep): the corridor's summary is logged when its last tile is done.
         */
        Corridor corridor;
        /** When the last pass first waited on buildings still coming down, so that wait has an end. */
        long collapseHeldSince;

        Job(ResourceKey<Level> dimension, long[] columns, Long2IntMap excavated) {
            this(dimension, columns, excavated, false);
        }

        Job(ResourceKey<Level> dimension, long[] columns, Long2IntMap excavated, boolean sweep) {
            this.sweep = sweep;
            this.dimension = dimension;
            this.columns = columns;
            this.excavated = excavated;
            int lx = Integer.MAX_VALUE, hx = Integer.MIN_VALUE;
            int lz = Integer.MAX_VALUE, hz = Integer.MIN_VALUE;
            for (long c : columns) {
                int x = (int) (c >> 32), z = (int) c;
                if (x < lx) lx = x;
                if (x > hx) hx = x;
                if (z < lz) lz = z;
                if (z > hz) hz = z;
            }
            this.minX = lx; this.maxX = hx; this.minZ = lz; this.maxZ = hz;
        }

        boolean overlaps(int x, int z, int radius) {
            return x + radius >= minX && x - radius <= maxX
                    && z + radius >= minZ && z - radius <= maxZ;
        }
    }

    /**
     * One rupture's settling, cut into tiles: what the tiles did, summed, and how many are still to go. A corridor used
     * to settle as one job, and everything on it waited for the whole of it: a spring by the epicentre and a river cut a
     * few hundred blocks off stood broken for minutes after the ground round them had long been settled.
     */
    private static final class Corridor {
        int tiles, columns, moved, felled, loose, debris, afloat, trees;
        long nanos, worstNanos;
    }

    /** A corridor is settled in squares this many blocks a side (as a shift), the ones nearest the players first. */
    static final int TILE_SHIFT = 6;

    /**
     * The longest a tile's last pass waits on buildings still coming down, in ticks. Collapse is asked as a whole, so a
     * shaken town far off, or an aftershock's, would otherwise hold every tile's last pass.
     */
    private static final int COLLAPSE_WAIT = 600;

    private static final Deque<Job> QUEUE = new ArrayDeque<>();

    /**
     * Columns whose chunk was unloaded when their pass came, parked by chunk and re-queued when it
     * loads. In memory only: a restart loses unfinished settling, not correctness.
     */
    private static final java.util.Map<String, Long2IntOpenHashMap> PARKED = new java.util.HashMap<>();

    private static String parkKey(ResourceKey<Level> dim, int cx, int cz) {
        return dim.location() + "@" + cx + "," + cz;
    }

    /**
     * A server going down with ground still settling: its rivers and lakes, laid again when it had settled, are asked for
     * now. The queue is not kept, and they stood dry and cut for good after a restart in those minutes.
     */
    static void riversOfWaiting(MinecraftServer server) {
        for (Job job : QUEUE) {
            ServerLevel level = job.sweep ? null : server.getLevel(job.dimension);
            if (level != null) com.jeladastudios.ftsgeology.hydrology.RiverRepair.afterQuake(level, job.columns);
        }
    }

    /** Re-queues the settling that was parked for a chunk, now that it is back. */
    public static void onChunkLoaded(ServerLevel level, ChunkPos cp) {
        Long2IntOpenHashMap cols = PARKED.remove(parkKey(level.dimension(), cp.x, cp.z));
        if (cols == null || cols.isEmpty()) return;
        QUEUE.add(new Job(level.dimension(), cols.keySet().toLongArray(), cols));
    }

    /**
     * Queues the corridor of a finished quake. The planned edits are collapsed to unique columns and
     * only the boundary is dilated: dilating every edit took seconds on a large rupture, dilating the
     * perimeter takes milliseconds.
     */
    public static void enqueue(ServerLevel level, List<QuakePlanner.Edit> edits) {
        if (edits.isEmpty()) return;

        // Pass 1: unique columns, each remembering the highest cell the quake turned to air. That
        // hint is what reseat() anchors on; see the note there.
        Long2IntOpenHashMap base = new Long2IntOpenHashMap();
        base.defaultReturnValue(Integer.MIN_VALUE);
        for (QuakePlanner.Edit e : edits) {
            long k = key(e.pos().getX(), e.pos().getZ());
            // What stood on the ground and moved with it was not dug away: its air is not a floor hint.
            int airTop = e.state().isAir() && !e.carried() ? e.pos().getY() : Integer.MIN_VALUE;
            if (airTop > base.get(k)) base.put(k, airTop);
            else if (!base.containsKey(k)) base.put(k, Integer.MIN_VALUE);
        }

        Long2IntOpenHashMap seen = new Long2IntOpenHashMap(base);
        seen.defaultReturnValue(Integer.MIN_VALUE);

        // Pass 2: the boundary - a column with at least one of its four neighbours outside the set.
        long[] cols = base.keySet().toLongArray();
        LongOpenHashSet edge = new LongOpenHashSet();
        for (long k : cols) {
            int x = (int) (k >> 32), z = (int) k;
            if (!base.containsKey(key(x + 1, z)) || !base.containsKey(key(x - 1, z))
                    || !base.containsKey(key(x, z + 1)) || !base.containsKey(key(x, z - 1))) {
                edge.add(k);
            }
        }

        // Pass 3: dilate the boundary only, carrying each edge column's floor hint outward with it.
        for (long k : edge) {
            int x = (int) (k >> 32), z = (int) k;
            int airTop = base.get(k);
            for (int dx = -CORRIDOR_DILATION; dx <= CORRIDOR_DILATION; dx++) {
                for (int dz = -CORRIDOR_DILATION; dz <= CORRIDOR_DILATION; dz++) {
                    long kk = key(x + dx, z + dz);
                    if (airTop > seen.get(kk)) seen.put(kk, airTop);
                    else if (!seen.containsKey(kk)) seen.put(kk, Integer.MIN_VALUE);
                }
            }
        }

        // Pass 4: cut into tiles. They share the floor hints and the set of moved columns; each settles on its own, so
        // the ground round a player is done first and what stands on it is let go as soon as it is.
        LongOpenHashSet quaked = new LongOpenHashSet(base.keySet());
        List<long[]> tiles = tiles(seen.keySet().toLongArray());
        Corridor corridor = new Corridor();
        corridor.tiles = tiles.size();
        for (long[] t : tiles) {
            Job job = new Job(level.dimension(), t, seen);
            job.quaked = quaked;
            job.corridor = corridor;
            QUEUE.add(job);
        }
        com.jeladastudios.ftsgeology.util.Diagnostics.info("weathering queued: {} columns in {} tiles ({} from {} edits, {} on the edge)",
                seen.size(), tiles.size(), base.size(), edits.size(), edge.size());
    }

    /**
     * Columns ({@code x << 32 | z}) sorted into squares of {@code 1 << TILE_SHIFT} blocks, each column in exactly one;
     * the order within a tile is the order given.
     */
    static List<long[]> tiles(long[] columns) {
        it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<it.unimi.dsi.fastutil.longs.LongArrayList> by =
                new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
        for (long c : columns) {
            int x = (int) (c >> 32), z = (int) c;
            long t = ((long) (x >> TILE_SHIFT) << 32) | ((z >> TILE_SHIFT) & 0xFFFFFFFFL);
            by.computeIfAbsent(t, k -> new it.unimi.dsi.fastutil.longs.LongArrayList()).add(c);
        }
        List<long[]> out = new java.util.ArrayList<>(by.size());
        for (it.unimi.dsi.fastutil.longs.LongArrayList l : by.values()) out.add(l.toLongArray());
        return out;
    }

    /** Drops everything still settling; used when a server stops or a command cancels. */
    public static int clear() {
        int n = QUEUE.size();
        QUEUE.clear();
        PARKED.clear();
        return n;
    }

    /**
     * Is settling still outstanding near here? Asked by {@link QuakeQuiet} before springs and volcanoes
     * rebuild. Only queued work counts: parked work waits on chunks nobody may revisit, and counting it
     * would hold a zone shut for ever.
     */
    public static synchronized boolean pendingNear(ServerLevel level, int x, int z, int radius) {
        for (Job job : QUEUE) {
            if (!job.dimension.equals(level.dimension())) continue;
            if (job.overlaps(x, z, radius)) return true;
        }
        return false;
    }

    /**
     * The settling to work on this tick: of what is queued over ground that has stopped moving, the one nearest a player
     * (whoever is watching sees the scarp shed and the river come back first), the oldest where nobody is near.
     */
    private static Job pick(MinecraftServer server) {
        Job best = null;
        double bestD = Double.MAX_VALUE;
        for (Job job : QUEUE) {
            ServerLevel level = server.getLevel(job.dimension);
            if (level == null) return job;                      // taken off the queue by the caller
            // One waiting for what fell to land holds nothing else up: each of the forty slides of a strong quake waited
            // its three seconds in turn, and the corridor behind them minutes.
            if (waitingToLand(level, job)) continue;
            if (Earthquake.movingNear(level, job.minX, job.minZ, job.maxX, job.maxZ)) continue;
            double cx = (job.minX + job.maxX) * 0.5, cz = (job.minZ + job.maxZ) * 0.5;
            double d = Double.MAX_VALUE / 2;
            for (net.minecraft.server.level.ServerPlayer p : level.players()) {
                double dx = p.getX() - cx, dz = p.getZ() - cz;
                d = Math.min(d, dx * dx + dz * dz);
            }
            if (d < bestD) {
                bestD = d;
                best = job;
            }
        }
        return best;
    }

    /** A tile of a corridor is done: its share goes to the corridor's sums, logged with the last tile. */
    private static void finished(ServerLevel level, Job job) {
        Corridor c = job.corridor;
        if (c == null) {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("weathering finished: {} blocks moved over {} columns, {} trees felled, {} loose branches and {} loose pieces of buildings taken down, {} pieces of ground and {} trees left in the air brought down, {} ms, longest tick {} ms",
                    job.moved, job.columns.length, job.felledBase.size(), job.loose, job.debris, job.afloat, job.trees,
                    job.nanos / 1_000_000, job.worstNanos / 1_000_000);
            return;
        }
        c.columns += job.columns.length;
        c.moved += job.moved;
        c.felled += job.felledBase.size();
        c.loose += job.loose;
        c.debris += job.debris;
        c.afloat += job.afloat;
        c.trees += job.trees;
        c.nanos += job.nanos;
        c.worstNanos = Math.max(c.worstNanos, job.worstNanos);
        c.tiles--;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("weathering tile {},{} done: {} columns, {} blocks moved, {} ms; {} tiles to go",
                job.minX >> TILE_SHIFT, job.minZ >> TILE_SHIFT, job.columns.length, job.moved, job.nanos / 1_000_000, c.tiles);
        if (c.tiles > 0) return;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("weathering finished: {} blocks moved over {} columns, {} trees felled, {} loose branches and {} loose pieces of buildings taken down, {} pieces of ground and {} trees left in the air brought down, {} ms, longest tick {} ms",
                c.moved, c.columns, c.felled, c.loose, c.debris, c.afloat, c.trees, c.nanos / 1_000_000, c.worstNanos / 1_000_000);
    }

    /** Settles a slice of the corridor, bounded by a column count and a wall-clock deadline. */
    public static void drain(MinecraftServer server, long budgetNanos) {
        if (QUEUE.isEmpty() || server == null) return;
        long deadline = System.nanoTime() + budgetNanos;

        // The ground settles once it has stopped moving. A landslide's settling run while the rupture was still
        // lifting a forest took a tree half moved for one left hanging and felled it. Only the ground that is moving
        // holds its settling: a parked chunk taken up again far off held every corridor in the world (round 267).
        Job job = pick(server);
        if (job == null) return;
        ServerLevel level = server.getLevel(job.dimension);
        if (level == null) { QUEUE.remove(job); return; }

        int done = 0;
        long started = System.nanoTime();
        try {
        while (done < COLUMNS_PER_TICK && System.nanoTime() < deadline) {
            if (job.cursor >= job.columns.length) {
                job.cursor = 0;
                if (++job.pass >= PASSES) {
                    QUEUE.remove(job);
                    if (job.sweep) {
                        if (job.debris + job.loose + job.felledBase.size() + job.afloat + job.trees > 0) com.jeladastudios.ftsgeology.util.Diagnostics.info("debris swept: {} loose pieces of buildings, {} loose branches and {} trees standing on nothing taken down, {} pieces of ground and {} trees left in the air brought down over {} columns", job.debris, job.loose, job.felledBase.size(), job.afloat, job.trees, job.columns.length);
                        return;
                    }
                    finished(level, job);
                    // The ground has settled: the rivers and lakes on it are laid again, and the far view drawn anew.
                    com.jeladastudios.ftsgeology.hydrology.RiverRepair.afterQuake(level, job.columns);
                    com.jeladastudios.ftsgeology.compat.dh.QuakeFarView.markColumns(level, job.columns);
                    return;
                }
            }
            // The last pass takes down what was left in the air, so it waits for the buildings still coming down.
            if (job.pass == PASSES - 1 && job.cursor == 0 && !lastPassReady(level, job)) return;
            long k = job.columns[job.cursor++];
            done++;
            int cx = (int) (k >> 32), cz = (int) k;

            // Park rather than drop. Never force a load: the settling waits for the next visit,
            // exactly as parked deformation does.
            if (level.getChunkSource().getChunkNow(cx >> 4, cz >> 4) == null) {
                if (job.sweep) continue;
                Long2IntOpenHashMap park = PARKED.computeIfAbsent(
                        parkKey(job.dimension, cx >> 4, cz >> 4),
                        key -> {
                            Long2IntOpenHashMap m = new Long2IntOpenHashMap();
                            m.defaultReturnValue(Integer.MIN_VALUE);
                            return m;
                        });
                park.put(k, job.excavated.get(k));   // the floor hint has to survive the wait too
                continue;
            }
            // The first and the last pass bring down what hangs; the one between relaxes the rock.
            boolean fallPass = (job.pass == 0 || job.pass == SECOND_FALL)
                    && GeyserConfig.UNSUPPORTED_BLOCKS_FALL.get();
            boolean moved;
            if (job.sweep) {
                moved = looseWood(level, cx, cz, job);
                if (GeyserConfig.UNSUPPORTED_BLOCKS_FALL.get()) {
                    moved |= looseDebris(level, cx, cz, job);
                    moved |= afloat(level, cx, cz, job);
                    moved |= treesAfloat(level, cx, cz, job);
                    moved |= leavesAfloat(level, cx, cz, job);
                }
            } else if (job.pass >= FINISH) {
                moved = finish(level, cx, cz, job);
                // Ground left in the air comes down first, and the trees that stood on it are looked at a pass later.
                if (job.pass == FINISH && GeyserConfig.UNSUPPORTED_BLOCKS_FALL.get()) moved |= afloat(level, cx, cz, job);
                if (job.pass == PASSES - 1) {
                    moved |= looseWood(level, cx, cz, job);
                    if (GeyserConfig.UNSUPPORTED_BLOCKS_FALL.get()) {
                        moved |= looseDebris(level, cx, cz, job);
                        moved |= treesAfloat(level, cx, cz, job);
                        moved |= leavesAfloat(level, cx, cz, job);
                    }
                }
            } else if (fallPass) {
                moved = reseat(level, cx, cz, job.excavated.get(k), job);
                // After the rock has relaxed and reseat has run again: spires, hanging water.
                if (job.pass == SECOND_FALL) {
                    moved |= topple(level, cx, cz);
                    moved |= dropUnsupportedWater(level, cx, cz);
                }
            } else if (job.pass == 1) {
                moved = relax(level, cx, cz, k, job);
            } else {
                moved = false;
            }
            if (moved) job.moved++;
        }
        } finally {
            long spent = System.nanoTime() - started;
            job.nanos += spent;
            job.worstNanos = Math.max(job.worstNanos, spent);
        }
    }

    /**
     * Brings down whatever the quake left hanging over this column, as one stack, keeping every block
     * and its state. A tree whose ground went is felled instead, trunk and crown, in {@link #fell}. Ground
     * cover left over air is cleared, since without shape updates nothing else would take it. A gap
     * holding fluid is otherwise left alone so a lake is never drained.
     *
     * <p>Ground is found from {@code excavatedTop}, the highest cell the quake emptied, not from
     * {@link TerrainProbe#groundY}, which takes a floating raft for the ground. Nothing below the
     * excavation is examined, so a cave roof is never mistaken for a raft.</p>
     *
     * @param excavatedTop highest Y the quake emptied here, or {@link Integer#MIN_VALUE} if none
     * @return true if this column changed
     */
    private static boolean reseat(ServerLevel level, int x, int z, int excavatedTop, Job job) {
        // Nothing dug away here, so nothing was left hanging: the air under a crown or a bridge is its own.
        if (excavatedTop == Integer.MIN_VALUE) return false;
        int g = solidAtOrBelow(level, x, excavatedTop, z);
        if (g == Integer.MIN_VALUE) return false;
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(x, g, z))) return false;

        boolean mayMoveBuilds = GeyserConfig.FALLING_INCLUDES_BUILDS.get();

        // The gap: how far the ground fell out from under whatever is up there.
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int roof = level.getMaxBuildHeight() - 1;
        int gapLimit = Math.min(g + 1 + GAP_SEARCH, roof);
        int base = g + 1;
        while (base < gapLimit && level.getBlockState(m.set(x, base, z)).isAir()) base++;
        int drop = base - (g + 1);
        // Only what rested on the dug cells hangs. A stack with air of its own under it, over the highest of them,
        // stood over air before the quake: a crown, a branch, a roof.
        if (base > excavatedTop + 1) return false;
        // A tree left over water, on a bank the quake took into the river, is felled like one over air.
        int over = base;
        while (over < gapLimit && !level.getBlockState(m.set(x, over, z)).getFluidState().isEmpty()) over++;
        if (over > base && over < gapLimit && isTrunk(level.getBlockState(m.set(x, over, z)))) {
            return fell(level, x, over, z, job, true);
        }
        if (drop <= 0 || base >= gapLimit) return false;
        int limit = Math.min(base + STACK_LIMIT, roof);

        // Read the hanging stack. Only fluid stops it: dropping through water would drain a lake.
        int top = base;
        boolean allPlant = true, allCover = true;
        int trunk = Integer.MIN_VALUE;
        while (top < limit) {
            BlockState s = level.getBlockState(m.set(x, top, z));
            if (s.isAir()) break;
            if (!s.getFluidState().isEmpty()) return false;
            // Trees are checked first, so they fall even when builds may not move.
            if (!mayMoveBuilds && !isPlant(s) && EruptionHandler.isPlayerPlaced(s)) return false;
            if (!isPlant(s)) allPlant = false;
            if (!TerrainProbe.isVegetation(s)) allCover = false;
            if (trunk == Integer.MIN_VALUE && isTrunk(s)) trunk = top;
            top++;
        }
        int height = top - base;
        if (height <= 0) return false;
        // A crown or a branch reaching out over this column from a tree that still stands on its ground stood over
        // air before the quake as well: it is held, not hanging. Only a tree standing on nothing, and leaves nothing
        // holds, come down.
        BlockState foot = level.getBlockState(m.set(x, base, z));
        if (isPlant(foot) && !TerrainProbe.isVegetation(foot)) {
            if (trunk != Integer.MIN_VALUE ? grounded(level, x, trunk, z)
                    : foot.is(BlockTags.LEAVES) && TerrainProbe.crownHeld(level, new BlockPos(x, base, z), foot)) {
                return false;
            }
        }
        if (allPlant && trunk == Integer.MIN_VALUE) {
            // Grass, a fern or leaves left in the air: gone, as a shape update would have had them. A crown
            // whose tree was felled went with it; what is still here belongs to nothing.
            for (int y = base; y < top; y++) {
                QuakeWrites.set(level, new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
            return true;
        }
        // The tree goes; whatever it stood on still comes down, unless that is only its own leaves, as under
        // an acacia's branch: those go too, not into a heap on the ground.
        if (trunk != Integer.MIN_VALUE) {
            fell(level, x, trunk, z, job, true);
            height = trunk - base;
            if (height <= 0) return true;
            boolean leavesOnly = true;
            for (int i = 0; i < height && leavesOnly; i++) leavesOnly = isPlant(level.getBlockState(m.set(x, base + i, z)));
            if (leavesOnly) {
                for (int i = 0; i < height; i++) {
                    QuakeWrites.set(level, new BlockPos(x, base + i, z), Blocks.AIR.defaultBlockState());
                }
                return true;
            }
        }

        // The whole stack comes down together, in order, so it lands the same way up, what anything in it holds with it.
        // Whatever was lifted and, for any reason, never laid again -- an error part way, a block that did not land --
        // is dropped where it is, not lost: where the block landed if it did, where it stood if not.
        BlockState[] stack = new BlockState[height];
        net.minecraft.nbt.CompoundTag[] held = new net.minecraft.nbt.CompoundTag[height];
        boolean[] landed = new boolean[height];
        try {
            for (int i = 0; i < height; i++) {
                stack[i] = level.getBlockState(m.set(x, base + i, z));
                if (stack[i].hasBlockEntity()) held[i] = QuakeWrites.lift(level, m.immutable());
            }
            for (int i = 0; i < height; i++) {
                QuakeWrites.set(level, new BlockPos(x, base + i, z), Blocks.AIR.defaultBlockState());
            }
            for (int i = 0; i < height; i++) {
                BlockPos to = new BlockPos(x, g + 1 + i, z);
                landed[i] = QuakeWrites.set(level, to, stack[i]);
                QuakeWrites.lay(level, to, stack[i], held[i]);
                held[i] = null;
            }
        } finally {
            for (int i = 0; i < height; i++) {
                if (held[i] == null) continue;
                try {
                    QuakeWrites.spill(level, new BlockPos(x, landed[i] ? g + 1 + i : base + i, z), stack[i], held[i]);
                } catch (RuntimeException e) {
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Quake: could not drop what a lifted block held: {}", e.toString());
                }
            }
        }
        // A puff of dust where a stack lands, for a drop worth seeing and only sometimes.
        if (drop >= 2 && level.random.nextInt(24) == 0) {
            level.sendParticles(
                    new net.minecraft.core.particles.BlockParticleOption(
                            net.minecraft.core.particles.ParticleTypes.BLOCK, stack[0]),
                    x + 0.5, g + 1.0, z + 0.5,
                    4, 0.35, 0.1, 0.35, 0.03);
        }
        return true;
    }

    /** A column this thin cannot stand this tall in ground a quake has just shaken. */
    private static final int SLENDER_HEIGHT = 4;

    /**
     * Brings down the spires a rupture left standing in its trench: a column of rock standing
     * {@link #SLENDER_HEIGHT} or more above the ground on all four sides. Its blocks are lowered onto the
     * lowest neighbour, top first, and a two-block stump is left, the way a broken spire is. Only on
     * ground the quake moved, so natural hoodoos are never touched.
     */
    private static boolean topple(ServerLevel level, int x, int z) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(x, 0, z))) return false;
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;

        // The ground round it: the spire stands above the highest of the four.
        int around = Integer.MIN_VALUE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(nx, g, nz))) return false;
            int n = TerrainProbe.groundY(level, nx, nz);
            if (n == Integer.MIN_VALUE) return false;
            around = Math.max(around, n);
        }
        int height = g - around;
        if (height < SLENDER_HEIGHT) return false;

        // Rock all the way: a tree, a fluid or bedrock in the stack makes it something else.
        boolean mayMoveBuilds = GeyserConfig.FALLING_INCLUDES_BUILDS.get();
        for (int y = around + 1; y <= g; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty() || s.is(Blocks.BEDROCK) || isPlant(s) || s.hasBlockEntity()) return false;
            if (!mayMoveBuilds && EruptionHandler.isPlayerPlaced(s)) return false;
        }

        // Each block goes to the lowest of the eight neighbours, strictly lower than it was, so it ends.
        boolean moved = false;
        int keep = around + 2;
        for (int y = g; y > keep; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            BlockPos rest = lowestNeighbourTop(level, x, y, z);
            if (rest == null) break;                // nowhere lower to go; the rest stays
            QuakeWrites.set(level, new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            QuakeWrites.set(level, rest, s);
            moved = true;
        }
        return moved;
    }

    /**
     * Where a block falling off a spire comes to rest: on top of the lowest column around it.
     *
     * @return the position to place it, or null if nothing nearby is lower than where it is now
     */
    private static BlockPos lowestNeighbourTop(ServerLevel level, int x, int y, int z) {
        BlockPos best = null;
        int bestY = y;                              // must land BELOW where it started
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                int nx = x + dx, nz = z + dz;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(nx, y, nz))) continue;
                int t = TerrainProbe.groundY(level, nx, nz);
                if (t == Integer.MIN_VALUE) continue;
                if (t + 1 >= bestY) continue;
                if (!level.getBlockState(m.set(nx, t + 1, nz)).isAir()) continue;
                bestY = t + 1;
                best = new BlockPos(nx, t + 1, nz);
            }
        }
        return best;
    }

    /**
     * Fells the tree whose trunk starts at {@code from} in this column: the trunk, the other three columns of a
     * two-by-two trunk standing beside it, and the crown round them all, at once. Taken whole, no leaf is left
     * to rot on its own and drop an item, and no half of a big pine is left standing bare.
     */
    private static boolean fell(ServerLevel level, int x, int from, int z, Job job, boolean withNeighbours) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // A Dynamic Trees tree comes down whole, falling over as a felled one does, by its own mod's way of felling.
        BlockPos base = new BlockPos(x, from, z);
        if (com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isBranch(level.getBlockState(base))
                && com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.fell(level, base,
                        net.minecraft.core.Direction.Plane.HORIZONTAL.getRandomDirection(level.random))) {
            job.felledBase.put(key(x, z), from);
            return true;
        }
        int roof = Math.min(from + STACK_LIMIT, level.getMaxBuildHeight() - 1);
        int top = from;
        while (top <= roof && isPlant(level.getBlockState(m.set(x, top, z)))) {
            QuakeWrites.set(level, new BlockPos(x, top, z), Blocks.AIR.defaultBlockState());
            top++;
        }
        job.felledBase.put(key(x, z), from);
        int reach = CROWN_REACH, beside = 0;
        if (withNeighbours) {
            // The rest of a two-by-two trunk: a log beside this one at its foot, or a block either side of it.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    int nx = x + dx, nz = z + dz;
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(nx, from, nz))) continue;
                    for (int y = from - 1; y <= from + 1; y++) {
                        if (!isTrunk(level.getBlockState(m.set(nx, y, nz)))) continue;
                        // Down to its own foot first, so no stump of it is left standing.
                        int foot = y;
                        while (foot - 1 > level.getMinBuildHeight() && isTrunk(level.getBlockState(m.set(nx, foot - 1, nz)))) foot--;
                        fell(level, nx, foot, nz, job, false);
                        // A big tree's crown spreads further than a single trunk's: a dark oak's outer leaves
                        // sit seven blocks out, and left behind they rot one by one into items.
                        // One of the big trees' (BIG_TREES), a trunk five columns thick or more, farther still.
                        reach = ++beside >= 4 ? GREAT_REACH : CROWN_REACH + 2;
                        break;
                    }
                }
            }
        }
        takeCrown(level, x, from - 1, top + 8, z, reach);
        return true;
    }

    /**
     * Takes the crown round a felled trunk: leaves and mushroom caps within {@code reach} of it, between
     * the trunk's foot and a little over its top. A neighbouring tree may lose a few overlapping leaves;
     * finding each leaf's own trunk cost more than the quake itself.
     */
    static void takeCrown(ServerLevel level, int x, int lo, int hi, int z, int reach) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int floor = Math.max(lo, level.getMinBuildHeight()), roof = Math.min(hi, level.getMaxBuildHeight() - 1);
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int cx = x + dx, cz = z + dz;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(cx, floor, cz))) continue;
                for (int y = floor; y <= roof; y++) {
                    if (!TerrainProbe.isCrown(level.getBlockState(m.set(cx, y, cz)))) continue;
                    QuakeWrites.set(level, new BlockPos(cx, y, cz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /**
     * Drops water the quake left standing in mid-air: every fluid body with air under its lowest cell. Water and what
     * grows in it, and no more: a waterlogged stair, slab or fence of a pier over it is not water left hanging.
     *
     * @return true if this column changed
     */
    private static boolean dropUnsupportedWater(ServerLevel level, int x, int z) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;

        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int roof = Math.min(g + 1 + GAP_SEARCH + STACK_LIMIT, level.getMaxBuildHeight() - 1);
        boolean changed = false;

        // Find the bottom of each fluid body with air under it and take the whole body at once.
        int y = g + 1;
        while (y <= roof) {
            if (!level.getBlockState(m.set(x, y, z)).isAir()) { y++; continue; }
            // Found air. Anything directly above it that is fluid is a hanging body.
            int base = y + 1;
            if (base > roof || !openFluid(level.getBlockState(m.set(x, base, z)))) {
                y++;
                continue;
            }
            int top = base;
            while (top <= roof && openFluid(level.getBlockState(m.set(x, top, z)))) top++;
            for (int c = base; c < top; c++) {
                QuakeWrites.set(level, new BlockPos(x, c, z), Blocks.AIR.defaultBlockState());
            }
            changed = true;
            y = top;
        }
        return changed;
    }

    /** Fluid that is a block of its own, a bubble column, or a plant that lives in water and holds nothing up. */
    static boolean openFluid(BlockState s) {
        return !s.getFluidState().isEmpty() && onlyWater(s);
    }

    /** Whether a block is fluid alone, or a plant that lives in it, by its kind. */
    static boolean onlyWater(BlockState s) {
        return s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock || s.is(Blocks.BUBBLE_COLUMN)
                || s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT);
    }

    /**
     * First real ground at or below {@code top}, by {@link TerrainProbe#groundY}'s idea of ground but
     * started from the quake's excavation, so a floating raft above it is never taken for the ground.
     *
     * @return the Y of the ground, or {@link Integer#MIN_VALUE} if there is none within reach
     */
    private static int solidAtOrBelow(ServerLevel level, int x, int top, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int start = Math.min(top, level.getMaxBuildHeight() - 1);
        int floor = Math.max(level.getMinBuildHeight(), start - (GAP_SEARCH + STACK_LIMIT));
        for (int y = start; y >= floor; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (!s.getFluidState().isEmpty()) continue;
            if (isPlant(s) || s.is(Blocks.MANGROVE_ROOTS)) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    /** How much of a tree is walked looking for where it stands; one bigger than this is taken to stand. */
    private static final int TREE_WALK = 400;

    /**
     * Whether the tree this wood belongs to stands on anything: a block of it, reached through its trunk and branches,
     * with ground under it.
     */
    private static boolean grounded(ServerLevel level, int x, int y, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        BlockPos start = new BlockPos(x, y, z);
        queue.add(start);
        seen.add(start.asLong());
        while (!queue.isEmpty()) {
            if (seen.size() > TREE_WALK) return true;
            BlockPos p = queue.poll();
            BlockState under = level.getBlockState(m.set(p.getX(), p.getY() - 1, p.getZ()));
            if (!under.isAir() && under.getFluidState().isEmpty() && !isPlant(under)) return true;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        m.set(p.getX() + dx, p.getY() + dy, p.getZ() + dz);
                        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m) || seen.contains(m.asLong()) || !isTrunk(level.getBlockState(m))) continue;
                        seen.add(m.asLong());
                        queue.add(m.immutable());
                    }
                }
            }
        }
        return false;
    }

    /** The most wood a loose piece of a Dynamic Trees tree has; a bigger body is taken to be a tree. */
    private static final int LOOSE_MOST = 12;

    /**
     * Takes down the loose pieces of Dynamic Trees wood over a column: a side branch or two a big quake broke off a
     * tree it moved, left in the air when the tree came down or went up without it. A piece is loose when none of its
     * wood reaches the tree's rooted soil or stands on ground, and it is small; anything bigger is left, a tree.
     */
    private static boolean looseWood(ServerLevel level, int x, int z, Job job) {
        if (!com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.present()) return false;
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean took = false;
        int roof = Math.min(g + GAP_SEARCH, level.getMaxBuildHeight() - 1);
        for (int y = g + 1; y <= roof; y++) {
            m.set(x, y, z);
            if (job.woodHeld.contains(m.asLong()) || !isLooseWood(level.getBlockState(m))) continue;
            java.util.List<BlockPos> piece = woodPiece(level, m.immutable(), job.woodHeld);
            if (piece == null) continue;
            if (piece.size() > LOOSE_MOST) {
                // A whole tree whose rooted soil the ground took, standing on nothing: it comes down by Dynamic
                // Trees' own felling, from its lowest wood. Where that cannot be worked out it is left.
                BlockPos base = piece.get(0);
                for (BlockPos p : piece) if (p.getY() < base.getY()) base = p;
                if (com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.fell(level, base,
                        Direction.Plane.HORIZONTAL.getRandomDirection(level.random))) {
                    job.felledBase.put(key(base.getX(), base.getZ()), base.getY());
                    took = true;
                } else {
                    for (BlockPos p : piece) job.woodHeld.add(p.asLong());
                }
                continue;
            }
            for (BlockPos p : piece) QuakeWrites.set(level, p, Blocks.AIR.defaultBlockState());
            job.loose++;
            took = true;
        }
        return took;
    }

    /** Dynamic Trees wood: branch, trunk shell or surface root; its leaves and rooted soil are not. */
    private static boolean isLooseWood(BlockState s) {
        return com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s) && !s.is(BlockTags.LEAVES)
                && !com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isRooty(s);
    }

    /**
     * The wood joined to a place, if it stands on nothing: a loose piece, or a whole tree whose roots are gone (bigger than
     * {@link #LOOSE_MOST}); null where it reaches roots or ground, or wood already known to hold, or is bigger than a
     * tree walk goes. What was walked of a piece that holds is remembered as held: a
     * later walk that meets it holds too, where treating it as already seen and going round it took a block of a
     * standing trunk, whose neighbours had all been walked, for a piece on its own. Wood joins face to face, as Dynamic
     * Trees joins its branches: a branch the quake left touching its tree only at an edge is cut off from it there too,
     * and walked by edges it was held up by the tree beside it.
     */
    private static java.util.List<BlockPos> woodPiece(ServerLevel level, BlockPos start, LongOpenHashSet held) {
        java.util.List<BlockPos> piece = new java.util.ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean holds = false;
        while (!queue.isEmpty() && !holds) {
            BlockPos p = queue.poll();
            piece.add(p);
            // A body bigger than a branch is a tree: walked on, as far as a big tree goes, to find what it stands on.
            if (piece.size() > TREE_WALK) {
                holds = true;
                break;
            }
            BlockState under = level.getBlockState(m.set(p.getX(), p.getY() - 1, p.getZ()));
            if (com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isRooty(under)
                    || !under.isAir() && under.getFluidState().isEmpty() && !isPlant(under)
                    && !com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(under)) {
                holds = true;
                break;
            }
            for (Direction d : Direction.values()) {
                m.setWithOffset(p, d);
                long k = m.asLong();
                if (seen.contains(k)) continue;
                if (held.contains(k) || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) {
                    holds = true;
                    break;
                }
                BlockState s = level.getBlockState(m);
                if (com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isRooty(s)) {
                    holds = true;
                    break;
                }
                if (!isLooseWood(s)) continue;
                seen.add(k);
                queue.add(m.immutable());
            }
        }
        if (!holds) return piece;
        held.addAll(seen);
        return null;
    }

    /**
     * Sweeps columns for pieces of buildings left in the air, and the columns beside them, once what came down there has
     * landed: after the shaking brought blocks down where no rupture moved the ground, and so no settling runs.
     */
    public static void sweep(ServerLevel level, it.unimi.dsi.fastutil.longs.LongSet columns) {
        if (columns.isEmpty()) return;
        LongOpenHashSet around = new LongOpenHashSet();
        for (long k : columns) {
            int x = (int) (k >> 32), z = (int) k;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) around.add(key(x + dx, z + dz));
        }
        Job job = new Job(level.dimension(), around.toLongArray(), new Long2IntOpenHashMap(), true);
        job.pass = PASSES - 1;
        QUEUE.add(job);
    }

    public static long column(int x, int z) {
        return key(x, z);
    }

    /** How long after the last building came down the last pass starts: what fell has landed by then. */
    private static final int LANDED_TICKS = 60;

    /** Whether a job stands at its last pass, waiting on what is still coming down (see {@link #lastPassReady}). */
    private static boolean waitingToLand(ServerLevel level, Job job) {
        if (job.pass != PASSES - 1 || job.cursor != 0) return false;
        long now = level.getGameTime();
        if (job.lastPassAt != 0 && now < job.lastPassAt) return true;
        return Collapse.busy() && job.collapseHeldSince != 0 && now - job.collapseHeldSince < COLLAPSE_WAIT;
    }

    private static boolean lastPassReady(ServerLevel level, Job job) {
        long now = level.getGameTime();
        if (Collapse.busy()) {
            if (job.collapseHeldSince == 0) job.collapseHeldSince = now;
            // Not for ever: Collapse is asked as a whole, and a town shaken far off would hold this ground too.
            if (now - job.collapseHeldSince < COLLAPSE_WAIT) {
                job.lastPassAt = 0;
                return false;
            }
        }
        if (job.lastPassAt == 0) job.lastPassAt = now + LANDED_TICKS;
        return now >= job.lastPassAt;
    }

    /** The most blocks a loose piece of a building has; a bigger piece is left standing, the way a shell stands. */
    private static final int DEBRIS_MOST = 48;
    /**
     * The most a piece hanging just over the ground has, and how far over it that is: a house whose ground the quake took
     * from under it, its walls a few blocks up in the air and nothing under them, comes down whole.
     */
    private static final int DEBRIS_LOW_MOST = 512, LOW_GAP = 12;

    /**
     * Brings down the pieces of buildings the quake left in the air over a column: a village house's beam and the
     * trapdoor on it, whose posts went down with the ground under them. A piece is what touches it, face, edge or corner;
     * it is loose when none of it reaches the ground, a tree's wood or a machine, and it is small, or hangs just over the
     * ground. Leaves neither hold a piece nor go with it: a house's wall against a tree's crown is not held up by it. A
     * piece with a block a player placed is left: a build may hang on purpose.
     */
    private static boolean looseDebris(ServerLevel level, int x, int z, Job job) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // A piece that is the top of its column -- a beam, a lone trapdoor -- is what the probe takes for the ground:
        // the walk goes on down past what was built, and whatever hangs in the air it passed.
        for (int steps = 0; steps < STACK_LIMIT && g > level.getMinBuildHeight(); steps++) {
            BlockState s = level.getBlockState(m.set(x, g, z));
            if (!(s.isAir() || !s.getFluidState().isEmpty() && !EruptionHandler.isWorked(s) || built(s)
                    || TerrainProbe.isVegetation(s))) {
                break;
            }
            g--;
        }
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.longs.LongSet> placed =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        boolean took = false;
        int roof = Math.min(g + STACK_LIMIT, level.getMaxBuildHeight() - 2);
        for (int y = g + 1; y <= roof; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || job.builtHeld.contains(m.asLong())) continue;
            if (!built(s)) continue;
            // A piece hangs from its lowest block: start only where there is nothing under.
            BlockState under = level.getBlockState(m.set(x, y - 1, z));
            if (!under.isAir() && !(under.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) continue;
            BlockPos at = new BlockPos(x, y, z);
            List<BlockPos> piece = lone(level, at, placed) ? new java.util.ArrayList<>(List.of(at))
                    : debrisPiece(level, at, job.builtHeld, placed, y - g <= LOW_GAP ? DEBRIS_LOW_MOST : DEBRIS_MOST);
            if (piece == null) continue;
            Collapse.loose(level, piece);
            job.debris++;
            took = true;
        }
        return took;
    }

    /**
     * Whether a block of a building hangs on nothing but an edge or a corner: no block against any of its faces, and not
     * resting across a gap on the blocks under it at both sides, as a roof's ridge rests on the courses under it. A beam
     * whose house went down round it stood touching only the corner of the post that was left, and the post held it up.
     * A block a player placed, a machine or a tree's wood is not.
     */
    private static boolean lone(ServerLevel level, BlockPos p,
                                it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.longs.LongSet> placed) {
        BlockState s = level.getBlockState(p);
        if (QuakePlanner.machinery(s) || com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s)) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            if (solid(level.getBlockState(m.setWithOffset(p, d)))) return false;
        }
        if (solid(level.getBlockState(m.set(p.getX() - 1, p.getY() - 1, p.getZ())))
                && solid(level.getBlockState(m.set(p.getX() + 1, p.getY() - 1, p.getZ())))) return false;
        if (solid(level.getBlockState(m.set(p.getX(), p.getY() - 1, p.getZ() - 1)))
                && solid(level.getBlockState(m.set(p.getX(), p.getY() - 1, p.getZ() + 1)))) return false;
        LongSet mine = placed.computeIfAbsent(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4),
                c -> PlayerBuilt.inChunk(level, ChunkPos.getX(c), ChunkPos.getZ(c)));
        return !mine.contains(p.asLong());
    }

    /** Something a block can rest on or hang from: not air, not a liquid. */
    private static boolean solid(BlockState s) {
        return !s.isAir() && !(s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock);
    }

    /**
     * What a building's loose piece can hang from: a worked block, a log not of Dynamic Trees, or plain cobble or stone
     * that is not the ground -- a village house's footing, left a block or two up when the ground dropped from under it.
     */
    private static boolean built(BlockState s) {
        return EruptionHandler.isWorked(s)
                || s.is(BlockTags.LOGS) && !com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s)
                || ShakingDamage.plainMaterial(s) && !ShakingDamage.ground(s);
    }

    /** The blocks touching a place, and touching them, if they are a loose piece; null where they hold. */
    private static List<BlockPos> debrisPiece(ServerLevel level, BlockPos start, LongOpenHashSet held,
                                              it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.longs.LongSet> placed,
                                              int most) {
        List<BlockPos> piece = new java.util.ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), under = new BlockPos.MutableBlockPos();
        boolean holds = false;
        while (!queue.isEmpty() && !holds) {
            BlockPos p = queue.poll();
            BlockState s = level.getBlockState(p);
            LongSet mine = placed.computeIfAbsent(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4),
                    c -> PlayerBuilt.inChunk(level, ChunkPos.getX(c), ChunkPos.getZ(c)));
            if (mine.contains(p.asLong()) || QuakePlanner.machinery(s)
                    || com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s)) {
                holds = true;
                break;
            }
            piece.add(p);
            if (piece.size() > most) {
                holds = true;
                break;
            }
            // Edges and corners join as faces do: a gable of logs, or a roof of stairs, meets the course under it only
            // at the edge, and taking its ridge for a piece on its own brought down the roofs of standing houses.
            for (int dx = -1; dx <= 1 && !holds; dx++) {
                for (int dy = -1; dy <= 1 && !holds; dy++) {
                    for (int dz = -1; dz <= 1 && !holds; dz++) {
                        m.set(p.getX() + dx, p.getY() + dy, p.getZ() + dz);
                        long k = m.asLong();
                        if (seen.contains(k)) continue;
                        if (held.contains(k) || m.getY() <= level.getMinBuildHeight() || m.getY() >= level.getMaxBuildHeight()
                                || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) {
                            holds = true;
                            continue;
                        }
                        BlockState n = level.getBlockState(m);
                        if (n.isAir() || n.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock || n.is(BlockTags.LEAVES)) continue;
                        // Ground holds a piece where it stands on ground. A village house's floor of soil, laid over a
                        // cave and left hanging with the house when the ground at its edge dropped, goes down with it.
                        if (ShakingDamage.ground(n) && footed(level, m, under)) {
                            holds = true;
                            continue;
                        }
                        seen.add(k);
                        queue.add(m.immutable());
                    }
                }
            }
        }
        if (!holds) return piece;
        held.addAll(seen);
        return null;
    }

    // === What was left in the air ===========================================

    /** The most blocks a piece of ground left in the air has; a bigger one is taken to be joined to the ground somewhere. */
    private static final int AFLOAT_MOST = 1024;
    /** How far under a column's ground the underside of such a piece is looked for: the overhung edge of a dropped floor. */
    private static final int AFLOAT_BELOW = 16;
    /** How many blocks of ground straight under a block make it ground itself. */
    private static final int FOOTED = 3;
    /** The most wood a tree left in the air has; more is taken to be a tree that stands. */
    private static final int TREE_MOST = 512;
    /** How far out from its wood a tree's leaves are taken with it. */
    private static final int LEAF_REACH = 4;

    /**
     * Brings down the pieces of ground the quake left in the air over a column: turf and soil, rock, sand -- blocks joined
     * face to face, none of which stands on ground. A rift's floor dropped away beside them, or the ground they hung from
     * came down, and the falling passes did not see them because nothing was dug under them. They come down as they hang,
     * and their grass and flowers go. A piece resting on water floats, as a raft of ice does; one with any part of a
     * building in it is left to the buildings' own rule; a tree on one is seen to a pass later.
     */
    private static boolean afloat(ServerLevel level, int x, int z, Job job) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int lo = Math.max(level.getMinBuildHeight() + 1, g - AFLOAT_BELOW);
        boolean took = false;
        for (int y = lo; y <= g; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (!groundPiece(s) || job.groundHeld.contains(m.asLong())) continue;
            if (!level.getBlockState(m.set(x, y - 1, z)).isAir()) continue;
            List<BlockPos> piece = groundAfloat(level, new BlockPos(x, y, z), job.groundHeld);
            if (piece == null) continue;
            List<BlockPos> fall = new java.util.ArrayList<>();
            for (BlockPos p : piece) {
                BlockState ps = level.getBlockState(p);
                if (TerrainProbe.isVegetation(ps)) QuakeWrites.set(level, p, Blocks.AIR.defaultBlockState());
                else fall.add(p);
            }
            Collapse.loose(level, fall);
            job.afloat++;
            took = true;
        }
        return took;
    }

    /** Ground a piece left in the air can be made of: what the world laid down, not a tree, a plant or a building. */
    private static boolean groundPiece(BlockState s) {
        // Dynamic Trees' rooted soil is ground: a tree whose soil hung in the air stood there with it, held by its roots.
        if (com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isRooty(s)) return true;
        return !s.isAir() && s.getFluidState().isEmpty() && !isPlant(s) && !s.is(Blocks.MANGROVE_ROOTS)
                && !com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s) && !EruptionHandler.isPlayerPlaced(s);
    }

    /**
     * The ground joined face to face to a place, with what grows on it, if none of it stands on ground; null where it does,
     * or reaches a building, earth a player laid, a tree's wood, water under it, or more blocks than a piece left in the
     * air has.
     */
    private static List<BlockPos> groundAfloat(ServerLevel level, BlockPos start, LongOpenHashSet held) {
        List<BlockPos> piece = new java.util.ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<LongSet> placed = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        boolean holds = false;
        while (!queue.isEmpty() && !holds) {
            BlockPos p = queue.poll();
            piece.add(p);
            // A roof garden, a bridge of earth: laid there by a player, so nothing the quake left hanging.
            if (piece.size() > AFLOAT_MOST || footed(level, p, m)
                    || placed.computeIfAbsent(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4),
                            c -> PlayerBuilt.inChunk(level, ChunkPos.getX(c), ChunkPos.getZ(c))).contains(p.asLong())) {
                holds = true;
                break;
            }
            for (Direction d : Direction.values()) {
                m.setWithOffset(p, d);
                long k = m.asLong();
                if (seen.contains(k)) continue;
                if (held.contains(k) || m.getY() <= level.getMinBuildHeight() || m.getY() >= level.getMaxBuildHeight()
                        || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) {
                    holds = true;
                    break;
                }
                BlockState n = level.getBlockState(m);
                if (n.isAir()) continue;
                if (!n.getFluidState().isEmpty()) {
                    // Resting on water it floats; water beside it holds nothing up.
                    if (d == Direction.DOWN) {
                        holds = true;
                        break;
                    }
                    continue;
                }
                // What grows on it goes with it; a tree's wood and leaves neither hold it up nor go with it.
                boolean rooty = com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isRooty(n);
                if (!rooty && !TerrainProbe.isVegetation(n) && (isPlant(n) || n.is(Blocks.MANGROVE_ROOTS)
                        || com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(n))) continue;
                if (!rooty && !TerrainProbe.isVegetation(n) && EruptionHandler.isPlayerPlaced(n)) {
                    holds = true;
                    break;
                }
                seen.add(k);
                queue.add(m.immutable());
            }
        }
        if (!holds) return piece;
        held.addAll(seen);
        return null;
    }

    /** Whether ground stands straight under a block: {@link #FOOTED} blocks of it, with no tree, plant or fluid among them. */
    private static boolean footed(ServerLevel level, BlockPos p, BlockPos.MutableBlockPos m) {
        for (int i = 1; i <= FOOTED; i++) {
            BlockState s = level.getBlockState(m.set(p.getX(), p.getY() - i, p.getZ()));
            if (s.isAir() || !s.getFluidState().isEmpty() || isPlant(s)) return false;
        }
        return true;
    }

    /**
     * Takes down the trees the quake left in the air over a column: wood joined edge or corner to edge, none of which stands
     * on ground or runs into it, with the leaves round it. A tree moves with the ground its trunk stands on, and a wide
     * one's far branches over ground that moved otherwise could be left behind; a trunk on ground that came down was left
     * standing on nothing. Dynamic Trees' wood is {@link #looseWood}'s.
     */
    private static boolean treesAfloat(ServerLevel level, int x, int z, Job job) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int lo = Math.max(level.getMinBuildHeight() + 1, g - AFLOAT_BELOW);
        int roof = Math.min(g + GAP_SEARCH + STACK_LIMIT, level.getMaxBuildHeight() - 2);
        boolean took = false;
        for (int y = lo; y <= roof; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (!wood(s) || job.treeHeld.contains(m.asLong())) continue;
            BlockState under = level.getBlockState(m.set(x, y - 1, z));
            if (!(under.isAir() || under.is(BlockTags.LEAVES) || TerrainProbe.isVegetation(under))) continue;
            List<BlockPos> body = treeAfloat(level, new BlockPos(x, y, z), job.treeHeld);
            if (body == null) continue;
            if (!fellBody(level, body)) {
                for (BlockPos p : body) job.treeHeld.add(p.asLong());
                continue;
            }
            job.trees++;
            took = true;
        }
        return took;
    }

    /** A tree's wood, as this pass reads it: vanilla's and other mods' logs, not Dynamic Trees', not a building's. */
    private static boolean wood(BlockState s) {
        return isTrunk(s) && !com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s) && !ShakingDamage.stripped(s);
    }

    /**
     * The wood joined to a place, edge and corner too, if none of it stands on ground or runs into it; null where it does,
     * or reaches a building or more wood than a tree left in the air has.
     */
    private static List<BlockPos> treeAfloat(ServerLevel level, BlockPos start, LongOpenHashSet held) {
        List<BlockPos> body = new java.util.ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.asLong());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean holds = false;
        while (!queue.isEmpty() && !holds) {
            BlockPos p = queue.poll();
            body.add(p);
            if (body.size() > TREE_MOST) {
                holds = true;
                break;
            }
            for (int dx = -1; dx <= 1 && !holds; dx++) {
                for (int dy = -1; dy <= 1 && !holds; dy++) {
                    for (int dz = -1; dz <= 1 && !holds; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        m.set(p.getX() + dx, p.getY() + dy, p.getZ() + dz);
                        long k = m.asLong();
                        if (seen.contains(k)) continue;
                        if (held.contains(k) || m.getY() <= level.getMinBuildHeight() || m.getY() >= level.getMaxBuildHeight()
                                || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) {
                            holds = true;
                            continue;
                        }
                        BlockState n = level.getBlockState(m);
                        if (wood(n)) {
                            seen.add(k);
                            queue.add(m.immutable());
                            continue;
                        }
                        // Ground under the wood, or against it face to face, holds the tree: its foot, a root, a branch
                        // grown into a bank. Leaves, plants, air and water do not.
                        boolean face = Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1;
                        if (face && !n.isAir() && n.getFluidState().isEmpty() && !n.is(BlockTags.LEAVES)
                                && !TerrainProbe.isVegetation(n)) {
                            holds = true;
                        }
                    }
                }
            }
        }
        if (!holds) return body;
        held.addAll(seen);
        return null;
    }

    /**
     * A tree left in the air goes, its wood and the leaves round it that no other wood holds; nothing is dropped. Wood with
     * no leaves on it is no tree but a building's beam, and wood a player placed is theirs: both are left, false.
     */
    private static boolean fellBody(ServerLevel level, List<BlockPos> body) {
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<LongSet> placed = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        for (BlockPos p : body) {
            LongSet mine = placed.computeIfAbsent(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4),
                    c -> PlayerBuilt.inChunk(level, ChunkPos.getX(c), ChunkPos.getZ(c)));
            if (mine.contains(p.asLong())) return false;
        }
        LongOpenHashSet wood = new LongOpenHashSet();
        for (BlockPos p : body) wood.add(p.asLong());
        LongOpenHashSet seen = new LongOpenHashSet(wood);
        ArrayDeque<long[]> queue = new ArrayDeque<>();
        for (BlockPos p : body) queue.add(new long[]{p.asLong(), 0});
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // A tree's wood has leaves on it, its own or a crown it shared: wood with none near is a building's beam.
        boolean leafy = false;
        for (BlockPos p : body) {
            for (Direction d : Direction.values()) {
                if (level.getBlockState(m.setWithOffset(p, d)).is(BlockTags.LEAVES)) {
                    leafy = true;
                    break;
                }
            }
            if (leafy) break;
        }
        if (!leafy) return false;
        List<BlockPos> leaves = new java.util.ArrayList<>();
        while (!queue.isEmpty()) {
            long[] e = queue.poll();
            if (e[1] >= LEAF_REACH) continue;
            BlockPos p = BlockPos.of(e[0]);
            for (Direction d : Direction.values()) {
                m.setWithOffset(p, d);
                long k = m.asLong();
                if (seen.contains(k) || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) continue;
                seen.add(k);
                BlockState n = level.getBlockState(m);
                if (!n.is(BlockTags.LEAVES) || nearOtherWood(level, m, wood)) continue;
                leaves.add(m.immutable());
                queue.add(new long[]{k, e[1] + 1});
            }
        }
        for (BlockPos p : body) QuakeWrites.set(level, p, Blocks.AIR.defaultBlockState());
        for (BlockPos p : leaves) QuakeWrites.set(level, p, Blocks.AIR.defaultBlockState());
        return true;
    }

    /** The most leaves a crown left in the air has; a bigger mass is taken to belong to a tree out of sight. */
    private static final int CROWN_MOST = 1200;

    /**
     * Takes the leaves the quake left in the air over a column with no wood to hold them: the far side of a crown whose
     * tree moved off, or what was left of a tree felled. Leaves joined edge and corner, none of them touching wood or
     * ground, go; nothing is dropped. Left be, they hung on, and rotted into saplings in the air.
     */
    private static boolean leavesAfloat(ServerLevel level, int x, int z, Job job) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int lo = Math.max(level.getMinBuildHeight() + 1, g - AFLOAT_BELOW);
        int roof = Math.min(g + GAP_SEARCH + STACK_LIMIT, level.getMaxBuildHeight() - 2);
        boolean took = false;
        for (int y = lo; y <= roof; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (!s.is(BlockTags.LEAVES) || placedLeaves(s) || job.crownHeld.contains(m.asLong())) continue;
            if (!level.getBlockState(m.set(x, y - 1, z)).isAir()) continue;
            List<BlockPos> crown = new java.util.ArrayList<>();
            LongOpenHashSet seen = new LongOpenHashSet();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            BlockPos start = new BlockPos(x, y, z);
            queue.add(start);
            seen.add(start.asLong());
            boolean holds = false;
            while (!queue.isEmpty() && !holds) {
                BlockPos p = queue.poll();
                crown.add(p);
                if (crown.size() > CROWN_MOST) {
                    holds = true;
                    break;
                }
                for (int dx = -1; dx <= 1 && !holds; dx++) {
                    for (int dy = -1; dy <= 1 && !holds; dy++) {
                        for (int dz = -1; dz <= 1 && !holds; dz++) {
                            if (dx == 0 && dy == 0 && dz == 0) continue;
                            BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos(p.getX() + dx, p.getY() + dy, p.getZ() + dz);
                            long k = q.asLong();
                            if (seen.contains(k)) continue;
                            if (job.crownHeld.contains(k) || !com.jeladastudios.ftsgeology.util.Loaded.at(level, q)) {
                                holds = true;
                                continue;
                            }
                            BlockState n = level.getBlockState(q);
                            if (n.is(BlockTags.LEAVES) && !placedLeaves(n)) {
                                seen.add(k);
                                queue.add(q.immutable());
                                continue;
                            }
                            // Wood holds a crown, and so does ground under or beside it: a bush on a bank.
                            boolean face = Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1;
                            if (isTrunk(n) || com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(n)
                                    || face && !n.isAir() && n.getFluidState().isEmpty() && !TerrainProbe.isVegetation(n)) {
                                holds = true;
                            }
                        }
                    }
                }
            }
            if (holds) {
                job.crownHeld.addAll(seen);
                continue;
            }
            for (BlockPos p : crown) QuakeWrites.set(level, p, Blocks.AIR.defaultBlockState());
            took = true;
        }
        return took;
    }

    /** Leaves a player set, which stay where they are put, a hedge or a hanging garden: never taken as left in the air. */
    private static boolean placedLeaves(BlockState s) {
        return s.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT) && s.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT);
    }

    /** Whether wood not of this tree is within two blocks of a leaf: the leaf is that tree's as much as this one's. */
    private static boolean nearOtherWood(ServerLevel level, BlockPos leaf, LongOpenHashSet wood) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    m.set(leaf.getX() + dx, leaf.getY() + dy, leaf.getZ() + dz);
                    if (wood.contains(m.asLong()) || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) continue;
                    BlockState s = level.getBlockState(m);
                    if (isTrunk(s) || com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s)) return true;
                }
            }
        }
        return false;
    }

    /** What holds a tree or a huge mushroom up. */
    private static boolean isTrunk(BlockState s) {
        return s.is(BlockTags.LOGS) || s.is(Blocks.MUSHROOM_STEM);
    }

    /** Everything a tree or a plant is made of, and nothing else. */
    private static boolean isPlant(BlockState s) {
        return s.is(BlockTags.LOGS)
                || s.is(BlockTags.LEAVES)
                || s.is(BlockTags.WART_BLOCKS)
                || s.is(Blocks.MUSHROOM_STEM)
                || s.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || s.is(Blocks.RED_MUSHROOM_BLOCK)
                || TerrainProbe.isVegetation(s);
    }

    /** How far the lowest loaded ground beside a column lies under {@code g}; 0 where none does. */
    private static int fallBeside(ServerLevel level, int x, int g, int z) {
        int fall = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, nx, nz)) continue;
            int n = StepClear.bareY(level, nx, nz);
            if (n != Integer.MIN_VALUE) fall = Math.max(fall, g - n);
        }
        return fall;
    }

    /** Applies the two rock rules to one column. Returns true if anything moved. */
    private static boolean relax(ServerLevel level, int x, int z, long k, Job job) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(x, g, z))) return false;
        // One of the land's own half steps on the brink of a scarp comes off, and the brink sheds as the rest of it does;
        // read as a build, it held its column up. Away from a brink it stays.
        if (StepClear.stepAt(level, x, g, z) && fallBeside(level, x, g - 1, z) >= LOOSE_SCARP) g = StepClear.bare(level, x, z);

        BlockPos crest = new BlockPos(x, g, z);
        BlockState top = level.getBlockState(crest);
        if (top.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(top)) return false;
        // Ground something stands on holds: a tree's roots, or a wall's footing. Shedding it left the tree hanging.
        BlockState on = level.getBlockState(crest.above());
        if (!on.isAir() && !TerrainProbe.isVegetation(on)) return false;
        if (!top.getFluidState().isEmpty()) return false;

        int highest = Integer.MIN_VALUE;
        int lowest = Integer.MAX_VALUE;
        BlockPos foot = null;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            // A neighbour in a chunk that is not loaded is never read: that would load it here, on the
            // server thread. The column waits for its next pass.
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(nx, g, nz))) return false;
            int n = TerrainProbe.groundY(level, nx, nz);
            // A neighbour with no ground at all is a cliff edge or a cave mouth. Leave the column
            // alone rather than shovelling it into a hole.
            if (n == Integer.MIN_VALUE) return false;
            highest = Math.max(highest, n);
            if (n < lowest) { lowest = n; foot = new BlockPos(nx, n + 1, nz); }
        }
        // A crest with water beside it at its own height is a dam: a pool's rim, a lake's shore. Shed, the water stood open.
        if (dams(level, crest)) return false;

        if (g - highest >= SPIKE) {
            // Nothing holds it up on any side.
            QuakeWrites.set(level, crest, Blocks.AIR.defaultBlockState());
            dug(job, k, g);
            return true;
        }
        // Rock stands as a scarp. Soil, sand and gravel do not stand as a wall: a bank left by ground that rose beside
        // ground that stayed slumps to a slope, block after block, until it is a step or two.
        boolean shed = false;
        boolean slump = loose(top) && beside(job.quaked, x, z);
        for (int i = 0; i < (slump ? SHED_MOST : 1) && foot != null && g - lowest >= (slump ? LOOSE_SCARP : SCARP); i++) {
            // The crest sheds one block onto the foot: talus, not deletion.
            BlockState at = level.getBlockState(foot);
            if (!at.isAir() && !TerrainProbe.isVegetation(at)) break;
            if (EruptionHandler.isPlayerPlaced(at)) break;
            BlockPos over = crest.above();
            // Grass and flowers on the crest come off with it, not left over the new edge.
            if (TerrainProbe.isVegetation(level.getBlockState(over))) QuakeWrites.set(level, over, Blocks.AIR.defaultBlockState());
            if (!at.isAir()) QuakeWrites.set(level, foot, Blocks.AIR.defaultBlockState());
            QuakeWrites.set(level, crest, Blocks.AIR.defaultBlockState());
            QuakeWrites.set(level, foot, top);
            dug(job, k, g);
            shed = true;
            if (!slump || !loose(top)) break;
            // The next block down is the new crest; the foot, one higher, is looked for again round it.
            g--;
            crest = crest.below();
            top = level.getBlockState(crest);
            if (top.isAir() || !top.getFluidState().isEmpty() || top.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(top) || dams(level, crest)) break;
            lowest = Integer.MAX_VALUE;
            foot = null;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                int n = TerrainProbe.groundY(level, nx, nz);
                if (n == Integer.MIN_VALUE) {
                    foot = null;
                    break;
                }
                if (n < lowest) { lowest = n; foot = new BlockPos(nx, n + 1, nz); }
            }
        }
        return shed;
    }

    /** Whether water stands or runs beside a block at its own height. The four columns were checked as loaded. */
    private static boolean dams(ServerLevel level, BlockPos crest) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!level.getBlockState(crest.relative(d)).getFluidState().isEmpty()) return true;
        }
        return false;
    }

    /** Whether a column, or one beside it, is one the quake moved. */
    private static boolean beside(LongOpenHashSet moved, int x, int z) {
        if (moved == null) return false;
        return moved.contains(key(x, z)) || moved.contains(key(x + 1, z)) || moved.contains(key(x - 1, z))
                || moved.contains(key(x, z + 1)) || moved.contains(key(x, z - 1));
    }

    /** Ground that slumps rather than stands: soil of any kind, sand, gravel, snow, clay. */
    private static boolean loose(BlockState s) {
        return s.is(net.minecraft.tags.BlockTags.DIRT) || s.is(net.minecraft.tags.BlockTags.SAND)
                || s.is(net.minecraftforge.common.Tags.Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.MUD)
                || s.is(Blocks.SNOW_BLOCK) || s.is(com.jeladastudios.ftsgeology.hydrology.SoilBlocks.NATURAL_GROUND);
    }

    /** The ground at {@code y} went from this column: what stood on it is brought down by the next falling pass. */
    private static void dug(Job job, long k, int y) {
        if (y > job.excavated.get(k)) job.excavated.put(k, y);
    }

    /**
     * How far a column may stand over or under all four of its neighbours once the ground has been finished: not at
     * all. Real ground has no column standing alone a block proud of all round it, and the moving ground left a grain
     * of them -- rough, pitted slopes where the ground had been smooth.
     */
    private static final int FINISHED_STEP = 1;

    /** The deepest pit under all four neighbours the moving ground is taken to have left. */
    private static final int DEEPEST_PIT = 6;

    /**
     * The last look at the ground a quake left: a column standing on its own over all four neighbours is cut down to
     * the highest of them, a pit sunk under all four is filled from the lowest, and soil laid bare where the ground
     * round it is grown over grows over too, as does ground bare of the snow lying all round it. A real scarp or
     * fissure is a line, and has neighbours along it at its own height, so this leaves it be; what it takes is the
     * odd pillar and hole the moving left.
     */
    private static boolean finish(ServerLevel level, int x, int z, Job job) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(x, g, z))) return false;
        int highest = Integer.MIN_VALUE, lowest = Integer.MAX_VALUE;
        BlockState lowTop = null;
        int grown = 0, snowy = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(nx, g, nz))) return false;
            int n = TerrainProbe.groundY(level, nx, nz);
            if (n == Integer.MIN_VALUE) return false;
            highest = Math.max(highest, n);
            if (n < lowest) {
                lowest = n;
                lowTop = level.getBlockState(m.set(nx, n, nz));
            }
            if (level.getBlockState(m.set(nx, n, nz)).is(Blocks.GRASS_BLOCK)) grown++;
            BlockState over = level.getBlockState(m.set(nx, n + 1, nz));
            if (over.is(Blocks.SNOW) || level.getBlockState(m.set(nx, n, nz)).is(Blocks.SNOW_BLOCK)) snowy++;
        }
        boolean moved = false;
        // Cover left over a gap or on more of itself -- a snow layer a block over its ground, two layers one on the
        // other -- comes down onto the ground. A mountain the quake had been over was left shelved with them.
        BlockState a1 = level.getBlockState(m.set(x, g + 1, z));
        for (int y = g + 2; y <= g + 4; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            boolean cover = s.getFluidState().isEmpty() && TerrainProbe.isVegetation(s) && !isTrunk(s);
            if (cover && (a1.isAir() || a1.is(Blocks.SNOW) && s.is(Blocks.SNOW))) {
                QuakeWrites.set(level, m.immutable(), Blocks.AIR.defaultBlockState());
                BlockPos onGround = new BlockPos(x, g + 1, z);
                if (a1.isAir() && s.canSurvive(level, onGround)) QuakeWrites.set(level, onGround, s);
                moved = true;
            }
            break;
        }
        // A pillar: trimmed down, a block at a time from its top, as long as what comes off is ground. One a tree
        // stands on is a knoll and stays; grass on one goes with the top.
        BlockState on = level.getBlockState(m.set(x, g + 1, z));
        if (g - highest > FINISHED_STEP - 1 && (isTrunk(on) || !on.isAir() && !TerrainProbe.isVegetation(on))) return false;
        if (g - highest > FINISHED_STEP - 1 && TerrainProbe.isVegetation(on)) {
            for (int y = g + 1; y <= g + 2 && TerrainProbe.isVegetation(level.getBlockState(m.set(x, y, z))); y++) {
                QuakeWrites.set(level, m.immutable(), Blocks.AIR.defaultBlockState());
            }
        }
        while (g - highest > FINISHED_STEP - 1) {
            BlockState s = level.getBlockState(m.set(x, g, z));
            if (s.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(s) || !s.getFluidState().isEmpty()) break;
            QuakeWrites.set(level, m.immutable(), Blocks.AIR.defaultBlockState());
            g--;
            moved = true;
        }
        // A pit: filled from what its lowest neighbour is made of, not with copies of an ore. A hole deeper than the
        // moving ground leaves, or one well off the ground that moved, is somebody's own: a mine's shaft was filled.
        if (QuakePlanner.ore(lowTop)) lowTop = QuakePlanner.hostOf(lowTop);
        boolean pit = lowest - g <= DEEPEST_PIT && (job.quaked == null || beside(job.quaked, x, z));
        while (pit &&lowest - g > FINISHED_STEP - 1 && lowTop != null && !EruptionHandler.isPlayerPlaced(lowTop)
                && lowTop.getFluidState().isEmpty() && !TerrainProbe.isVegetation(lowTop)) {
            BlockState over = level.getBlockState(m.set(x, g + 1, z));
            if (!over.isAir() && !TerrainProbe.isVegetation(over)) break;
            QuakeWrites.set(level, m.immutable(), lowTop);
            g++;
            moved = true;
        }
        // Bare soil among grown-over ground grows over.
        BlockState top = level.getBlockState(m.set(x, g, z));
        if (grown >= 2 && (top.is(Blocks.DIRT) || top.is(Blocks.COARSE_DIRT))
                && level.getBlockState(m.set(x, g + 1, z)).isAir()) {
            QuakeWrites.set(level, new BlockPos(x, g, z), Blocks.GRASS_BLOCK.defaultBlockState());
            moved = true;
        }
        // Snow lies on it again where it lies all round, and the column had it before, or the sky still snows on it.
        BlockPos over = new BlockPos(x, g + 1, z);
        if ((snowy >= 2 || on.is(Blocks.SNOW) && moved) && level.getBlockState(over).isAir()
                && Blocks.SNOW.defaultBlockState().canSurvive(level, over)
                && level.getBiome(over).value().coldEnoughToSnow(over)) {
            QuakeWrites.set(level, over, Blocks.SNOW.defaultBlockState());
            moved = true;
        }
        return moved;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
