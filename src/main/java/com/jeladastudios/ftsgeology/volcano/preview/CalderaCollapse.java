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
    public static final double FIRST = 60, GAP = 45;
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
        return inRing(dx, dz, 1, 0);
    }

    /** The same for a ring {@code scale} times the preview's own, turned by {@code turn} (CalderaScene.vent). */
    public static double inRing(double dx, double dz, double scale, double turn) {
        double c = Math.cos(turn), n = Math.sin(turn);
        double u = dx * c - dz * n, v = dx * n + dz * c;
        double ax = RADIUS_X * scale, az = RADIUS_Z * scale;
        return Math.sqrt(u * u / (ax * ax) + v * v / (az * az));
    }

    /**
     * Whether any column of a chunk may lie inside the ring (under 1, the outer step included): the ring value at the
     * chunk's middle less the most it can change over the half of a chunk's diagonal, so a turned ring is not missed
     * at a corner. A chunk wrongly let in is no harm: its columns outside the ring are not let down.
     */
    public static boolean reaches(int cx, int cz, double ox, double oz, double scale, double turn) {
        double mid = inRing(cx * 16 + 8 - ox, cz * 16 + 8 - oz, scale, turn);
        return mid - 11.4 / (Math.min(RADIUS_X, RADIUS_Z) * scale) < 1;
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
            // The ground shakes as the floor drops, far round.
            com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level, ox, oz, 6_000, 2.0f, 80);
        }
        int view = Math.min(12, level.getServer().getPlayerList().getViewDistance());
        for (ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    // Any chunk the ring reaches into.
                    if (!reaches(cx, cz, ox, oz, scene.ringScale(), scene.turn())) continue;
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    if (state.done.get(key) >= state.jolt || !state.queued.add(key)) continue;
                    state.queue.enqueue(key);
                }
            }
        }
        if (level.getGameTime() % 2 != 0 || state.queue.isEmpty()) return;
        long key = state.queue.dequeueLong();
        state.queued.remove(key);
        int cx = (int) (key >> 32), cz = (int) key;
        if (!level.hasChunk(cx, cz)) return;
        // The jolts it has had, here or (kept with the world) before a restart.
        int had = Math.max(state.done.get(key), CalderaAftermath.jolts(level, scene, cx, cz));
        state.done.put(key, had);
        if (had >= state.jolt) return;
        lower(level, cx, cz, ox, oz, had, state.jolt, scene.ringScale(), scene.turn());
        state.done.put(key, state.jolt);
        CalderaAftermath.jolted(level, scene, cx, cz, state.jolt);
        if (state.jolt == JOLTS) {
            floor(level, cx, cz, ox, oz, scene.seed(), scene.ringScale(), scene.turn());
            CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.COLLAPSE);
        }
    }

    /**
     * The sunken floor once the last jolt is in, as a caldera's floor is when it has just gone down: no soil and no trees
     * left on it, the broken ground filled with hot ash and pumice (tuff, ash, a few blocks of still-glowing crust), and
     * lava standing in the vents the eruption came out of, along the ring (CalderaScene.vent). Not a lava lake over it
     * all: a caldera fills with the ash it threw out, its lava comes later and in places.
     */
    private static void floor(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.util.RandomSource rng = level.getRandom();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState tuff = Blocks.TUFF.defaultBlockState(), crust = com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
                if (ring >= 0.96) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                // Off with what stood on it: trees, plants, snow.
                int y = top;
                for (; y > top - 40; y--) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (built.contains(m.asLong())) break;
                    if (s.isAir() || !s.getFluidState().isEmpty()) continue;
                    if (com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isTreePart(s) || s.canBeReplaced()) {
                        level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        continue;
                    }
                    break;
                }
                if (built.contains(m.asLong())) continue;
                // Lava in the vents along the ring.
                double vent = Double.MAX_VALUE;
                for (int i = 0; i < CalderaScene.VENTS; i++) {
                    double[] v = CalderaScene.vent(seed, i, scale, turn);
                    vent = Math.min(vent, Math.hypot(x + 0.5 - ox - v[0], z + 0.5 - oz - v[1]));
                }
                double pool = 34 + 10 * Math.sin(Math.atan2(z - oz, x - ox) * 5 + seed);
                if (vent < pool) {
                    level.setBlock(m.set(x, y, z), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
                    level.setBlock(m.set(x, y - 1, z), Blocks.MAGMA_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                    continue;
                }
                // Hot ash and pumice over the broken floor.
                BlockState cover = vent < pool + 30 || rng.nextFloat() < 0.06f ? crust
                        : rng.nextFloat() < 0.5f ? tuff : com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get().defaultBlockState();
                level.setBlock(m.set(x, y, z), cover.hasProperty(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS)
                        ? tuff : cover, Block.UPDATE_CLIENTS);
                if (rng.nextFloat() < 0.5f) com.jeladastudios.ftsgeology.volcano.VolcanoEruption.layAsh(level, x, y, z, 1 + rng.nextInt(4));
            }
        }
    }

    /**
     * A chunk sunk the rest of the way and floored at once, as the collapse left it: for land loaded after the eruption,
     * {@code from} the jolts it had while the eruption ran.
     */
    static void sinkWhole(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn, int from) {
        lower(level, cx, cz, ox, oz, Math.max(0, Math.min(JOLTS, from)), JOLTS, scale, turn);
        floor(level, cx, cz, ox, oz, seed, scale, turn);
    }

    /** Lets each column of a chunk down from where {@code from} jolts had left it to where {@code to} put it. */
    private static void lower(ServerLevel level, int cx, int cz, double ox, double oz, int from, int to, double scale, double turn) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        int floor = level.getMinBuildHeight() + 2;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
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
