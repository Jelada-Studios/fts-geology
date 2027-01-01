// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.compat.dh.QuakeFarView;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.util.Loaded;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * A great burst of an island's birth blows out its crater (round 423): the pit is some blocks wider and deeper within a
 * few seconds and the crest of the ring lower, and what comes down after it builds both up again. The ground goes back to
 * the island's own shape by the way it always grows, since every column that stands lower than it should is raised.
 *
 * <p>Nothing of it is kept over a restart: a pit half blown out is filled like one blown out.</p>
 */
final class IslandBlowout {

    /** By how many blocks the pit gets wider, for the usual size; columns lowered in a tick, and the time it may take. */
    private static final double WIDER = 3.2;
    private static final int COLUMNS = 90;
    private static final long NANOS = 1_200_000L;

    private int[] todo;
    private int at;
    private double crest, open;

    /** Whether one is under way. */
    boolean runs() {
        return todo != null;
    }

    /** Begins one with the island's crest as it stands. */
    void begin(SeaIsland island) {
        crest = island.state.crest;
        open = island.state.open;
        int half = (int) Math.ceil(1.35 * IslandShape.crater(island.plan, crest) + wider(island)) + 2, n = 2 * half + 1;
        IntArrayList l = new IntArrayList();
        // The middle first, and outwards from it.
        for (int i = 0; i < n * n; i++) {
            int dx = i / n - half, dz = i % n - half, d = (int) Math.round(Math.hypot(dx, dz));
            if (d <= half) l.add(d << 20 | dx + 512 << 10 | dz + 512);
        }
        todo = l.toIntArray();
        java.util.Arrays.sort(todo);
        at = 0;
    }

    private static double wider(SeaIsland island) {
        return WIDER * island.plan.k();
    }

    /** One tick of it. Returns the blocks it took. */
    int tick(ServerLevel level, SeaIsland island, IslandRocks rocks, BlockPos.MutableBlockPos m) {
        int sea = level.getSeaLevel(), took = 0;
        long end = System.nanoTime() + NANOS;
        IslandShape.Plan p = island.plan;
        for (int n = 0; n < COLUMNS && at < todo.length && System.nanoTime() < end; n++, at++) {
            int x = p.x() + (todo[at] >> 10 & 1023) - 512, z = p.z() + (todo[at] & 1023) - 512;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null || !Loaded.near(level, x, z, 2)) continue;
            double bed = island.bed.at(x, z), t = IslandShape.blown(p, bed, x, z, crest, open, wider(island));
            int has = SeaColumn.height(level, chunk, m, x, z, sea), to = (int) Math.max(Math.round(t), Math.ceil(bed) + 1);
            if (has == SeaColumn.NONE || has <= (to + 1) * SeaColumn.WHOLE) continue;
            rocks.slope(1);
            int put = SeaColumn.lower(level, chunk, m, x, z, sea, to, PlayerBuilt.anyIn(level, x >> 4, z >> 4), rocks);
            if (put <= 0) continue;
            took += has / SeaColumn.WHOLE - to;
            QuakeFarView.markChunk(level, x >> 4, z >> 4);
        }
        if (at >= todo.length) todo = null;
        return took;
    }
}
