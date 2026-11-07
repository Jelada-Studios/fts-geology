package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Map;

/**
 * The caldera's collapse: once the eruption has emptied the chamber under it, the ground inside the ring fracture
 * sinks, in three jolts some minutes after the blast, {@link #DEPTH} blocks in all, with a stepped scarp at the ring.
 * Only ground loaded round the players, a chunk every other tick; each column is let down whole, everything from some
 * way under its surface up, so the land keeps its shape and simply stands lower. A column with something a player
 * built in it is left standing.
 */
public final class CalderaCollapse {

    /** How far the floor sinks in all, blocks, and in how many jolts. */
    public static final int DEPTH = 30, JOLTS = 3;
    /** Seconds after the blast the first jolt comes, and between jolts. */
    public static final double FIRST = 360, GAP = 70;
    /** The ring fracture: the caldera's half-widths, blocks (the vents' ring, squashed north-south as it is). */
    public static final double RADIUS_X = CalderaScene.RING, RADIUS_Z = CalderaScene.RING * 0.7;
    /** How deep under a column's surface the ground is let down from, blocks. */
    private static final int ROOT = 48;

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    private static final class State {
        int jolt;
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        final LongSet queued = new LongOpenHashSet();
        /** How many jolts each chunk has had. */
        final Long2IntOpenHashMap done = new Long2IntOpenHashMap();
    }

    private CalderaCollapse() {}

    static void forget(CalderaPreviewPacket scene) {
        STATES.remove(scene);
    }

    /** Where a point stands in the caldera: under 1 inside its ring. */
    public static double inRing(double dx, double dz) {
        return Math.sqrt(dx * dx / (RADIUS_X * RADIUS_X) + dz * dz / (RADIUS_Z * RADIUS_Z));
    }

    /**
     * How far the ground at {@code ring} (see {@link #inRing}) has sunk after {@code jolts} jolts: the floor all the
     * way, the scarp at the ring in steps of a third, two thirds and a seventh of it.
     */
    public static int sunk(double ring, int jolts) {
        double share = ring < 0.88 ? 1 : ring < 0.92 ? 0.67 : ring < 0.96 ? 0.33 : ring < 1 ? 0.14 : 0;
        return (int) Math.round(DEPTH * share * Math.min(jolts, JOLTS) / JOLTS);
    }

    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        double blast = (level.getGameTime() - scene.startTick() - CalderaTimeline.IGNITION_TICK) / 20.0;
        if (blast < FIRST) return;
        State state = STATES.computeIfAbsent(scene, s -> new State());
        int jolt = Math.min(JOLTS, 1 + (int) ((blast - FIRST) / GAP));
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        if (jolt > state.jolt) {
            state.jolt = jolt;
            state.queued.clear();
            // The ground shakes as the floor drops, far round.
            com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level, ox, oz, 6_000, 2.0f, 80);
        }
        int view = Math.min(12, level.getServer().getPlayerList().getViewDistance());
        for (ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    // Any chunk the ring reaches into: its nearest corner to the vent inside the ring.
                    double nx = Math.max(cx * 16 - ox, Math.min(0, cx * 16 + 15 - ox));
                    double nz = Math.max(cz * 16 - oz, Math.min(0, cz * 16 + 15 - oz));
                    if (inRing(nx, nz) >= 1) continue;
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    if (state.done.get(key) >= state.jolt || !state.queued.add(key)) continue;
                    state.queue.enqueue(key);
                }
            }
        }
        if (level.getGameTime() % 2 != 0 || state.queue.isEmpty()) return;
        long key = state.queue.dequeueLong();
        int cx = (int) (key >> 32), cz = (int) key;
        if (!level.hasChunk(cx, cz)) {
            state.queued.remove(key);
            return;
        }
        int had = state.done.get(key);
        lower(level, cx, cz, ox, oz, had, state.jolt);
        state.done.put(key, state.jolt);
    }

    /** Lets each column of a chunk down from where {@code from} jolts had left it to where {@code to} put it. */
    private static void lower(ServerLevel level, int cx, int cz, double ox, double oz, int from, int to) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        int floor = level.getMinBuildHeight() + 2;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double ring = inRing(x + 0.5 - ox, z + 0.5 - oz);
                int k = sunk(ring, to) - sunk(ring, from);
                if (k <= 0) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                int root = Math.max(floor, top - ROOT);
                boolean player = false;
                for (int y = root; y <= top && !player; y++) player = built.contains(BlockPos.asLong(x, y, z));
                if (player) continue;
                for (int y = root; y <= top; y++) {
                    BlockState above = level.getBlockState(s.set(x, y + k, z));
                    BlockState here = level.getBlockState(m.set(x, y, z));
                    if (here == above || here.is(Blocks.BEDROCK)) continue;
                    level.setBlock(m, above, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
    }
}
