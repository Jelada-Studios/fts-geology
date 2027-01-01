// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.compat.dh.QuakeFarView;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.volcano.IslandLava;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The land an island's lava makes where it runs into the sea (round 420). Lava that meets the sea is chilled, bursts and
 * rolls down the slope under water as pillows and black rubble; it comes to rest there at some thirty degrees, the heap
 * grows from its foot up, and only when it stands level with the sea can the next lava run out over it. So:
 *
 * <ul>
 *   <li><b>A toe</b> is one column of the sea with molten lava beside it. The heap that would carry it is worked out
 *       from the sea floor as it lies ({@link DeltaRule}): the toe level with the sea, everything round it as far down
 *       as its slope leaves it. What the floor lacks of that is laid block by block, the lowest first.</li>
 *   <li><b>Every block is paid for</b> with lava taken out of the columns at the shore ({@link IslandLava#broken}): the
 *       delta grows as fast as lava reaches the sea and no faster, and stops with it.</li>
 *   <li><b>Over a deep drop</b> the heap has no foot within reach: such a toe is let be, and the shore stands there.</li>
 *   <li><b>Its coast is ragged</b>: in places the sea keeps its water until land stands round it on three sides.</li>
 * </ul>
 *
 * <p>Once the lava has stopped, the chinks and pools it closed round are filled, and the land lies as high as the lava
 * left it, brought up to the older land where that stands a little higher ({@link DeltaRule#lie}); black sand gathers in
 * the corners of its coast ({@link #settle}). The waves take it from there ({@link IslandAge}).</p>
 */
final class IslandDelta {

    /** Toes worked at once, and the shore columns turned into one a tick at the most: each reads its bit of sea floor. */
    private static final int TOES = 36, NEW_A_TICK = 1;
    /** Blocks laid a tick at the island's own pace, at the most, and the time they may take. */
    private static final int LAY = 5, LAY_MOST = 24;
    private static final long NANOS = 900_000L;
    /** Lava that goes into a block of the heap, blocks: rubble lies loose, and two fifths of it are gaps. */
    static final double PRICE = 0.6;
    /** A toe whose lava has gone is let go after so long, ticks; one that cannot be built is asked again after so long. */
    private static final int DRIED = 500, AGAIN = 1200;
    /** Two places where lava comes into the sea are two entries when they lie so far apart, blocks. */
    private static final int ENTRY = 22;

    private final SeaIsland island;
    private final List<Toe> toes = new ArrayList<>();
    private final Long2LongOpenHashMap refused = new Long2LongOpenHashMap();
    /** The columns raised to the sea's face, packed; and the places the lava came in at. */
    private final IntOpenHashSet land = new IntOpenHashSet();
    /** Those of them the eruption that runs, or is not settled yet, has made: only they are given their shape afterwards. */
    private final IntOpenHashSet fresh = new IntOpenHashSet();
    private final IntArrayList entries = new IntArrayList();
    private double bank;
    private int turn, taken;
    long laid, deep, held;

    /** One column of the sea the lava stands against, and the blocks its heap lacks, the lowest first. */
    private static final class Toe {
        final int x, z;
        final int[] todo;
        int at;
        long fed;

        Toe(int x, int z, int[] todo, long now) {
            this.x = x;
            this.z = z;
            this.todo = todo;
            this.fed = now;
        }
    }

    IslandDelta(SeaIsland island) {
        this.island = island;
    }

    // ------------------------------------------------------------------ places, packed in the island's own square

    private int pack(int x, int z) {
        return (x - island.plan.x() + 512 & 1023) << 10 | (z - island.plan.z() + 512 & 1023);
    }

    private int x(int c) {
        return (c >> 10 & 1023) - 512 + island.plan.x();
    }

    private int z(int c) {
        return (c & 1023) - 512 + island.plan.z();
    }

    private boolean inReach(int x, int z) {
        return Math.abs(x - island.plan.x()) < 500 && Math.abs(z - island.plan.z()) < 500;
    }

    void save(CompoundTag c) {
        if (!land.isEmpty()) c.putIntArray("delta", land.toIntArray());
        if (!entries.isEmpty()) c.putIntArray("entries", entries.toIntArray());
        if (plan != null && done < plan.length) c.putIntArray("lies", Arrays.copyOfRange(plan, done, plan.length));
        c.putBoolean("settled", settled);
        c.putDouble("cooled", cooled);
        if (!fresh.isEmpty() && fresh.size() != land.size()) c.putIntArray("fresh", fresh.toIntArray());
        else c.putBoolean("allFresh", !fresh.isEmpty());
    }

    void load(CompoundTag c, boolean young) {
        for (int v : c.getIntArray("delta")) land.add(v);
        for (int v : c.getIntArray("entries")) entries.add(v);
        // An island of an earlier version whose lava has not settled yet: all of its land is its birth's.
        if (c.contains("fresh")) for (int v : c.getIntArray("fresh")) fresh.add(v);
        else if (!c.contains("allFresh") || c.getBoolean("allFresh")) fresh.addAll(land);
        // One an earlier version worked out (under another name) is let go: it lifted the coast and set stacks on it.
        if (c.contains("lies")) plan = c.getIntArray("lies");
        // An island of an earlier version has nothing of this and stays as it is, unless its lava is still to come.
        settled = c.contains("settled") ? c.getBoolean("settled") : !young;
        cooled = c.contains("cooled") ? c.getDouble("cooled") : young ? 0 : 1;
    }

    // ------------------------------------------------------------------ while the lava runs

    /** One tick at the shore: new toes where lava stands against the sea, and the blocks the lava pays for laid. */
    void tick(ServerLevel level, IslandRocks rocks, BlockPos.MutableBlockPos m, int pace) {
        long now = level.getGameTime();
        int vx = island.plan.x(), vz = island.plan.z();
        taken = 0;
        IslandLava.shore(level, vx, vz, (x, z) -> offer(level, m, x, z, now));
        for (int i = toes.size() - 1; i >= 0 && now % 20 == 0; i--) {
            Toe t = toes.get(i);
            if (hot(level, t.x, t.z)) t.fed = now;
            else if (now - t.fed > DRIED) toes.remove(i);
        }
        int most = toes.isEmpty() ? 0 : Math.min(LAY_MOST, LAY * pace);
        // No more is taken than can be laid soon: what the sea has not broken up runs on as lava.
        bank += IslandLava.broken(level, vx, vz, shores(level, now), Math.max(0, 2 * PRICE * most - bank));
        long end = System.nanoTime() + NANOS;
        rocks.rubble(true);
        for (int n = 0; n < most && bank >= PRICE && !toes.isEmpty() && System.nanoTime() < end; n++) {
            turn = (turn + 1) % toes.size();
            Toe t = toes.get(turn);
            lay(level, rocks, m, t);
            if (t.at >= t.todo.length) {
                toes.remove(turn);
                finished(level, m, t, now);
            }
        }
        rocks.rubble(false);
    }

    private boolean hot(ServerLevel level, int x, int z) {
        for (int d = 0; d < 4; d++) {
            if (IslandLava.molten(level, island.plan.x(), island.plan.z(), x + DeltaRule.DX[d], z + DeltaRule.DZ[d])) return true;
        }
        return false;
    }

    /** How far behind the shore the lava still slides into the sea, blocks. */
    private static final int BEHIND = 3;
    private int[] shores = new int[0];

    /** The molten columns beside the toes and a few blocks behind them, x and z one after the other; asked twice a second. */
    private int[] shores(ServerLevel level, long now) {
        if (now % 10 != 0) return shores;
        IntArrayList out = new IntArrayList(), open = new IntArrayList();
        IntOpenHashSet seen = new IntOpenHashSet();
        for (Toe t : toes) open.add(pack(t.x, t.z));
        for (int ring = 0, from = 0; ring < BEHIND; ring++) {
            int to = open.size();
            for (; from < to; from++) {
                int c = open.getInt(from);
                for (int d = 0; d < 4; d++) {
                    int x = x(c) + DeltaRule.DX[d], z = z(c) + DeltaRule.DZ[d];
                    if (!seen.add(pack(x, z)) || !IslandLava.molten(level, island.plan.x(), island.plan.z(), x, z)) continue;
                    open.add(pack(x, z));
                    out.add(x);
                    out.add(z);
                }
            }
        }
        return shores = out.toIntArray();
    }

    /** Whether no lava has come to the sea for a while. */
    boolean dried(long now) {
        return now - lastLaid > DRIED;
    }

    private long lastLaid;

    /** A column of the sea beside molten lava: a new toe, if there is room for one and the heap has a foot to stand on. */
    private void offer(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z, long now) {
        if (taken >= NEW_A_TICK || toes.size() >= TOES || !inReach(x, z)) return;
        long k = BlockPos.asLong(x, 0, z);
        if (refused.containsKey(k)) {
            if (now < refused.get(k)) return;
            refused.remove(k);
        }
        for (Toe t : toes) if (t.x == x && t.z == z) return;
        int sea = level.getSeaLevel(), h = floor(level, m, x, z, sea);
        if (h == DeltaRule.NONE || h > 0 || !clear(level, x, z, h, 0)) {
            refused.put(k, now + AGAIN);
            return;
        }
        if (DeltaRule.bay(island.plan.noise(), x, z)) {
            int dry = 0;
            for (int d = 0; d < 4; d++) {
                int v = floor(level, m, x + DeltaRule.DX[d], z + DeltaRule.DZ[d], sea);
                if (v == DeltaRule.NONE || v >= 0) dry++;
            }
            // Asked again soon: land may have come up round it.
            if (dry < 3) {
                refused.put(k, now + 60);
                return;
            }
        }
        taken++;
        int[] todo = DeltaRule.heap(island.plan.noise(), x, z, (a, b) -> floor(level, m, a, b, sea));
        if (todo == null) {
            deep++;
            refused.put(k, now + 20L * AGAIN);
            return;
        }
        toes.add(new Toe(x, z, todo, now));
        entry(x, z);
    }

    /** Whole blocks over the sea a column's ground stands, {@link DeltaRule#NONE} where that cannot be told or built on. */
    private int floor(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z, int sea) {
        LevelChunk chunk = inReach(x, z) ? level.getChunkSource().getChunkNow(x >> 4, z >> 4) : null;
        if (chunk == null) return DeltaRule.NONE;
        int h = SeaColumn.height(level, chunk, m, x, z, sea);
        return h == SeaColumn.NONE ? DeltaRule.NONE : Math.floorDiv(h, SeaColumn.WHOLE);
    }

    /** Lays the next block of a toe's heap, if the ground has not come up there by itself and nothing is in its way. */
    private void lay(ServerLevel level, IslandRocks rocks, BlockPos.MutableBlockPos m, Toe t) {
        int sea = level.getSeaLevel();
        while (t.at < t.todo.length) {
            int c = t.todo[t.at++], x = t.x + DeltaRule.dx(c), z = t.z + DeltaRule.dz(c), to = DeltaRule.level(c);
            int has = floor(level, m, x, z, sea);
            if (has == DeltaRule.NONE || has >= to) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null || !Loaded.near(level, x, z, 2) || !clear(level, x, z, has, to)) {
                held++;
                continue;
            }
            // From the column's own top always: one passed over while a boat lay on it makes up what it lacks.
            int put = SeaColumn.raise(level, chunk, m, x, z, sea, to * SeaColumn.WHOLE, true, rocks);
            if (put <= 0) {
                held++;
                continue;
            }
            laid += put;
            lastLaid = level.getGameTime();
            island.laid += put;
            bank -= PRICE * put;
            QuakeFarView.markChunk(level, x >> 4, z >> 4);
            if (level.random.nextInt(3) == 0) {
                level.sendParticles(ParticleTypes.BUBBLE_COLUMN_UP, x + 0.5, sea + to, z + 0.5, 2, 0.3, 0.3, 0.3, 0.02);
            }
            return;
        }
    }

    /** A toe's heap is all laid: where the toe stands level with the sea now, the lava may run out over it. */
    private void finished(ServerLevel level, BlockPos.MutableBlockPos m, Toe t, long now) {
        int h = floor(level, m, t.x, t.z, level.getSeaLevel());
        if (h == DeltaRule.NONE || h < 0) {
            refused.put(BlockPos.asLong(t.x, 0, t.z), now + AGAIN);
            return;
        }
        land.add(pack(t.x, t.z));
        fresh.add(pack(t.x, t.z));
        island.shelf++;
        IslandLava.filled(level, island.plan.x(), island.plan.z(), t.x, t.z);
    }

    /** Notes a place where lava comes into the sea from the island itself, not from land it made. */
    private void entry(int x, int z) {
        for (int i = 0; i < entries.size(); i++) {
            if (Math.hypot(x(entries.getInt(i)) - x, z(entries.getInt(i)) - z) < ENTRY) return;
        }
        for (int d = 0; d < 4; d++) if (land.contains(pack(x + DeltaRule.DX[d], z + DeltaRule.DZ[d]))) return;
        if (entries.size() < 64) entries.add(pack(x, z));
    }

    /** Whether a column may be raised: nothing a player built beside it, and nobody and no boat in the water over it. */
    private boolean clear(ServerLevel level, int x, int z, int has, int to) {
        return island.freeUnder(level, x, z, has, to);
    }

    /** Whether a column is land the lava made: its coves have a floor of black sand, but the sea meets rock there. */
    boolean has(int x, int z) {
        return inReach(x, z) && land.contains(pack(x, z));
    }

    /** Whether a column is land of the last eruption's. */
    boolean young(int x, int z) {
        return inReach(x, z) && fresh.contains(pack(x, z));
    }

    /** A later eruption's lava is about to come (round 423): what it makes settles as the birth's did, and the older land stays as it is. */
    void begins() {
        fresh.clear();
        entries.clear();
        toes.clear();
        refused.clear();
        bank = 0;
        plan = null;
        gaps = null;
        done = 0;
        settled = false;
        cooled = 0;
        embers = null;
        embersOut = false;
        coolLand = null;
        lastLaid = 0;
    }

    /** Such an eruption is over and its coast is known to the waves. */
    void ended() {
        fresh.clear();
    }

    int toes() {
        return toes.size();
    }

    int columns() {
        return land.size();
    }

    // ------------------------------------------------------------------ once the lava has stopped

    /** What is still to be done to the land, the columns nearest the entries first: place, height in eighths, kind. */
    private int[] plan;
    private int done;
    boolean settled;
    /** How far the crust has gone cold, 0 to 1. */
    double cooled;
    /** Columns looked at a tick, at the island's own pace and at the most; and all of them after a command let time pass. */
    private static final int SETTLE = 2, SETTLE_MOST = 12, SETTLE_HURRIED = 160;
    /** A day of the game, in which the crust goes cold; the share of it that glows on until its first winter. */
    private static final double COLD = 24000, EMBERS = 0.04;
    /** How far it has when the lava under it sets for good: a sheet some blocks thick would glow for weeks by its own sums. */
    private static final double SETS = 0.35;
    /** The share of that day the lava then takes to go cold, its edges first and the vent last (round 422). */
    private static final double SETS_OVER = 0.45;
    private static final int COOL_LOOKS = 60;
    /** The lava a closed world left molten, while it goes cold (round 422), and whether none is left; the least of the day it has. */
    private IslandEmbers embers;
    private boolean embersOut;
    private static final double LEAST = 0.08;

    /** The water still to be filled at once as the lava stops, x and z packed ({@link DeltaRule#at}), and how far that is. */
    private long[] gaps;
    private int filled;

    /**
     * One tick of the new land's settling: the gaps in it filled, its skin gone cold, its height evened to the older
     * land's. Returns whether all of it is done. {@code hurry}: at once, days are about to pass over it.
     */
    boolean settle(ServerLevel level, IslandRocks rocks, BlockPos.MutableBlockPos m, int pace, boolean hurry) {
        if (settled) return true;
        if (island.pours <= 0 && !island.again.active()) return settled = true;
        toes.clear();
        if (!fill(level, rocks, m, pace, hurry)) return false;
        if (hurry) {
            if (!IslandLava.ended(level, island.plan.x(), island.plan.z())) return false;
        } else if (cooled > SETS) {
            IslandLava.goCold(level, island.plan.x(), island.plan.z(), (long) (SETS_OVER * COLD));
        }
        // With the flow gone, what a world closed in the midst of it left molten.
        if (!embersOut && !IslandLava.busy(level, island.plan.x(), island.plan.z())) {
            if (embers == null) embers = new IslandEmbers();
            embersOut = embers.tick(level, island, m, pace, Math.max(LEAST, SETS + SETS_OVER - cooled) * COLD, hurry);
            if (embersOut) embers = null;
        }
        int sea = level.getSeaLevel();
        if (cooled < 1) {
            cooled = Math.min(1, cooled + (hurry ? 0.02 : pace / COLD));
            cool(level, m, sea);
        }
        // How high it lies is only known once the lava on it lies still and is rock.
        if (!embersOut) return false;
        if (plan == null) {
            plan = plan(level, m);
            done = 0;
            if (plan == null) return false;
        }
        long end = System.nanoTime() + (hurry ? 4_000_000L : 500_000L);
        for (int n = hurry ? SETTLE_HURRIED : Math.min(SETTLE_MOST, SETTLE * pace); n > 0 && done < plan.length && System.nanoTime() < end; n--) {
            int c = plan[done];
            int x = x(c), z = z(c);
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) return false;
            if (!hurry && IslandLava.molten(level, island.plan.x(), island.plan.z(), x, z)) {
                // Still molten there: it takes its turn again later.
                int other = done + level.random.nextInt(plan.length - done);
                plan[done] = plan[other];
                plan[other] = c;
                continue;
            }
            done++;
            shape(level, chunk, rocks, m, x, z, sea, c >> 20 & 63, c >>> 26 & 3);
        }
        if (done >= plan.length && cooled >= 1 && embersOut) {
            settled = true;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} new land settled: {} columns, {} entries", island.id, land.size(), entries.size());
        }
        return settled;
    }

    /** The new land's columns as {@link DeltaRule#at} packs them. */
    private LongOpenHashSet freshLand() {
        LongOpenHashSet out = new LongOpenHashSet(fresh.size());
        for (int c : fresh) out.add(DeltaRule.at(x(c), z(c)));
        return out;
    }

    /** Whether a column is water the land may be closed over; one that cannot be told counts as the sea. */
    private boolean wet(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z, int sea) {
        int h = floor(level, m, x, z, sea);
        return h == DeltaRule.NONE || h < 0;
    }

    /**
     * As the lava stops, the water it closed round and the slots it left are filled to the sea's face, from their floors
     * up, so that what lava still runs may lie over them (round 428). A toe turned down once was never asked again when the
     * front had gone by, and stood as a column of water in the rock. Returns whether that is done.
     */
    private boolean fill(ServerLevel level, IslandRocks rocks, BlockPos.MutableBlockPos m, int pace, boolean hurry) {
        int sea = level.getSeaLevel();
        if (gaps == null) {
            for (int c : fresh) if (level.getChunkSource().getChunkNow(x(c) >> 4, z(c) >> 4) == null) return false;
            gaps = DeltaRule.fills(freshLand(), (x, z) -> wet(level, m, x, z, sea), (x, z) -> SeaIsland.playersBy(level, x, z, sea)).toLongArray();
            filled = 0;
            if (gaps.length > 0) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} {} columns of water closed in by the new land", island.id, gaps.length);
        }
        rocks.rubble(true);
        for (int n = hurry ? SETTLE_HURRIED : Math.min(SETTLE_MOST, SETTLE * pace); n > 0 && filled < gaps.length; n--) {
            int x = DeltaRule.atX(gaps[filled]), z = DeltaRule.atZ(gaps[filled++]), has = floor(level, m, x, z, sea);
            if (has == DeltaRule.NONE || has >= 0 || has < -DeltaRule.DEEPEST || !clear(level, x, z, has, 0)) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            int put = SeaColumn.raise(level, chunk, m, x, z, sea, 0, true, rocks);
            if (put <= 0) continue;
            laid += put;
            island.laid += put;
            land.add(pack(x, z));
            fresh.add(pack(x, z));
            IslandLava.filled(level, island.plan.x(), island.plan.z(), x, z);
            QuakeFarView.markChunk(level, x >> 4, z >> 4);
        }
        rocks.rubble(false);
        return filled >= gaps.length;
    }

    /** What becomes of each column of the new land; null while some of it is not in memory. */
    private int[] plan(ServerLevel level, BlockPos.MutableBlockPos m) {
        int sea = level.getSeaLevel(), seed = island.plan.noise();
        if (fresh.isEmpty()) return new int[0];
        LongOpenHashSet gap = DeltaRule.fills(freshLand(), (x, z) -> wet(level, m, x, z, sea), (x, z) -> SeaIsland.playersBy(level, x, z, sea));
        int x0 = Integer.MAX_VALUE, z0 = x0, x1 = Integer.MIN_VALUE, z1 = x1;
        for (int c : fresh) {
            x0 = Math.min(x0, x(c));
            x1 = Math.max(x1, x(c));
            z0 = Math.min(z0, z(c));
            z1 = Math.max(z1, z(c));
        }
        int rim = DeltaRule.COVE + 1, w = x1 - x0 + 1 + 2 * rim, h = z1 - z0 + 1 + 2 * rim;
        x0 -= rim;
        z0 -= rim;
        int[] has = new int[w * h];
        byte[] what = new byte[w * h];
        for (int c : fresh) {
            for (int dx = -rim; dx <= rim; dx++) {
                for (int dz = -rim; dz <= rim; dz++) {
                    int x = x(c) + dx, z = z(c) + dz, i = (x - x0) * h + z - z0;
                    if (what[i] != DeltaRule.UNKNOWN || Math.abs(dx) + Math.abs(dz) > rim) continue;
                    LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                    if (chunk == null) return null;
                    int v = SeaColumn.height(level, chunk, m, x, z, sea);
                    if (v == SeaColumn.NONE) continue;
                    has[i] = v;
                    what[i] = gap.contains(DeltaRule.at(x, z)) ? DeltaRule.GAP : v < 0 ? DeltaRule.SEA
                            : inReach(x, z) && fresh.contains(pack(x, z)) ? DeltaRule.NEW : DeltaRule.OLDER;
                }
            }
        }
        int[] lies = DeltaRule.lie(w, h, has, what), coast = DeltaRule.coast(w, h, what);
        IntArrayList all = new IntArrayList();
        for (int i = 0; i < what.length; i++) {
            int x = x0 + i / h, z = z0 + i % h;
            if (!inReach(x, z)) continue;
            if (what[i] == DeltaRule.GAP) {
                all.add(DeltaRule.FILL << 26 | Math.max(1, Math.min(63, lies[i])) << 20 | pack(x, z));
            } else if (what[i] == DeltaRule.NEW) {
                boolean sand = has[i] <= 2 * SeaColumn.WHOLE && DeltaRule.sand(seed, x, z, coast[i]);
                if (lies[i] <= 63 && (sand || Math.abs(lies[i] - has[i]) >= 2)) {
                    all.add((sand ? DeltaRule.SAND : DeltaRule.ROCK) << 26 | Math.max(0, lies[i]) << 20 | pack(x, z));
                }
            }
        }
        // Those nearest the places the lava came in at first.
        long[] order = new long[all.size()];
        for (int i = 0; i < order.length; i++) {
            int c = all.getInt(i), x = x(c), z = z(c);
            double from = 1e9;
            for (int j = 0; j < entries.size(); j++) from = Math.min(from, Math.hypot(x - x(entries.getInt(j)), z - z(entries.getInt(j))));
            double dice = SeedHash.rand01(SeedHash.hash(island.plan.seed(), x, z, 0xDE17A));
            order[i] = (long) ((from > 1e8 ? 0 : from) * 16 + 40 * dice) << 32 | c & 0xFFFFFFFFL;
        }
        Arrays.sort(order);
        int[] out = new int[order.length];
        for (int i = 0; i < out.length; i++) out[i] = (int) order[i];
        return out;
    }

    /** Gives one column of the new land its height, eighths over the sea, and its skin. */
    private void shape(ServerLevel level, LevelChunk chunk, IslandRocks rocks, BlockPos.MutableBlockPos m, int x, int z, int sea, int high, int kind) {
        int has = SeaColumn.height(level, chunk, m, x, z, sea);
        if (has == SeaColumn.NONE || has < 0 && kind != DeltaRule.FILL || has < -DeltaRule.DEEPEST * SeaColumn.WHOLE) return;
        int h = Math.floorDiv(has, SeaColumn.WHOLE);
        if (!island.freeUnder(level, x, z, h, Math.floorDiv(high, SeaColumn.WHOLE) + 1)) return;
        boolean sand = kind == DeltaRule.SAND;
        int put = 0, to = Math.floorDiv(high, SeaColumn.WHOLE);
        if (has < 0) {
            // Rubble under water, its last block over it as the land round it has.
            rocks.rubble(true);
            put += Math.max(0, SeaColumn.raise(level, chunk, m, x, z, sea, 0, true, rocks));
            rocks.rubble(false);
            land.add(pack(x, z));
            fresh.add(pack(x, z));
        }
        if (sand) rocks.sand(true);
        else rocks.crust(true);
        // Down to the whole block first where it is to lie lower, or in sand; then the sheet on top.
        if (high < has || sand) {
            int n = SeaColumn.lower(level, chunk, m, x, z, sea, Math.min(to, h) - (sand ? 1 : 0), true, rocks);
            if (n >= 0) put += n;
        }
        put += Math.max(0, SeaColumn.raise(level, chunk, m, x, z, sea, high, true, rocks));
        rocks.sand(false);
        rocks.crust(false);
        if (put > 0) {
            island.laid += put;
            QuakeFarView.markChunk(level, x >> 4, z >> 4);
        }
    }

    /**
     * Turns the crust that still glows on the island's lava to cold rock, here and there and more as the day goes by. The
     * brown of a crust is no rock's: left to go cold on its own it lay over the new land as one brown sheet for days.
     */
    private void cool(ServerLevel level, BlockPos.MutableBlockPos m, int sea) {
        int half = (int) Math.min(island.foot(), 2.1 * island.plan.r()), wide = 2 * half + 1;
        int[] all = coolLand;
        if (all == null || all.length != land.size()) all = coolLand = land.toIntArray();
        for (int i = 0; i < COOL_LOOKS; i++) {
            int x, z;
            if (all.length > 0 && (i & 1) == 0) {
                int c = all[level.random.nextInt(all.length)];
                x = x(c);
                z = z(c);
            } else {
                x = island.plan.x() - half + level.random.nextInt(wide);
                z = island.plan.z() - half + level.random.nextInt(wide);
            }
            double dice = SeedHash.rand01(SeedHash.hash(island.plan.seed(), x, z, 0xC01D));
            if (dice < EMBERS || dice > cooled + EMBERS) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int y = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15);
            for (int k = 0; k < 4; k++, y--) {
                BlockState s = chunk.getBlockState(m.set(x, y, z));
                if (!s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || PlayerBuilt.contains(level, m)) continue;
                BlockPos p = m.immutable();
                level.setBlock(p, TfcCompat.translate(level, p, island.rocks().skin(x, y - sea + 1, z)), 2);
            }
        }
    }

    private int[] coolLand;

    /** One line for the log: what the check and the tests read. */
    String line() {
        return String.format(java.util.Locale.ROOT, "land=%d toes=%d laid=%d held=%d deep=%d entries=%d bank=%.1f cooled=%.2f settled=%b left=%d",
                land.size(), toes.size(), laid, held, deep, entries.size(), bank, cooled, settled, plan == null ? 0 : plan.length - done);
    }

    /**
     * The steepest slope under water over the heap as it lies in the world, degrees, over {@code run} blocks; and how many
     * places of it are steeper than {@code limit} degrees. The heap is what lies within its foot's reach of the new land.
     */
    double[] slopes(ServerLevel level, int run, double limit) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int sea = level.getSeaLevel(), over = 0, looked = 0;
        double worst = 0;
        IntOpenHashSet seen = new IntOpenHashSet();
        for (int c : land) {
            for (int d = 0; d < 8; d++) {
                int x = x(c), z = z(c);
                int hx = x + DeltaRule.DX[d], hz = z + DeltaRule.DZ[d];
                if (land.contains(pack(hx, hz)) || !seen.add(pack(x, z) ^ d << 20)) continue;
                for (int k = 0; k < 8; k++) {
                    int a = floor(level, m, x + k * DeltaRule.DX[d], z + k * DeltaRule.DZ[d], sea);
                    int b = floor(level, m, x + (k + run) * DeltaRule.DX[d], z + (k + run) * DeltaRule.DZ[d], sea);
                    if (a == DeltaRule.NONE || b == DeltaRule.NONE || a > 0 || a <= b) continue;
                    double s = Math.toDegrees(Math.atan((a - b) / (run * (d < 4 ? 1 : Math.sqrt(2)))));
                    looked++;
                    if (s > limit) over++;
                    worst = Math.max(worst, s);
                }
            }
        }
        return new double[]{worst, over, looked};
    }
}
