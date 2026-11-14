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
    /**
     * Seconds between jolts; and the least wait after the current has gone past the whole ring before the first. The
     * floor goes down once the current has run out over it, as a caldera's does in the climax of its eruption, not
     * under meadow the current has not yet reached (see {@link #firstJolt}).
     */
    public static final double GAP = 45, AFTER_CURRENT = 10;
    /** The ring fracture: the caldera's half-widths, blocks (the vents' ring, squashed north-south as it is). */
    public static final double RADIUS_X = CalderaScene.RING, RADIUS_Z = CalderaScene.RING * 0.7;
    /** How near a ring vent's middle its throat of lava runs down, and how far down at most, blocks. */
    private static final double THROAT = 3.5;
    private static final int THROAT_DEPTH = 52;
    /** How deep under a column's surface the ground is let down from, blocks. */
    private static final int ROOT = 48;

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    private static final class State {
        int jolt;
        double first = -1;
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        final LongSet queued = new LongOpenHashSet();
        /** How many jolts each chunk has had. */
        final Long2IntOpenHashMap done = new Long2IntOpenHashMap();
    }

    private CalderaCollapse() {}

    static void forget(CalderaPreviewPacket scene) {
        STATES.remove(scene);
    }

    static void forgetAll() {
        STATES.clear();
    }

    /**
     * Seconds after the main blast of the first jolt, for a ring of this scale and turn: {@link #AFTER_CURRENT} after
     * the current's settled ground ({@link CalderaFallout#BEHIND_236}) takes in the whole ring, its outer step included.
     */
    public static double firstJolt(double scale, double turn) {
        double lo = 0, hi = (CalderaTimeline.DURATION - CalderaTimeline.IGNITION_TICK) / 20.0;
        if (!ringCovered(hi * 20, scale, turn)) return hi;
        for (int i = 0; i < 40; i++) {
            double mid = 0.5 * (lo + hi);
            if (ringCovered(mid * 20, scale, turn)) hi = mid; else lo = mid;
        }
        return hi + AFTER_CURRENT;
    }

    /** Whether, this many ticks after the blast, the current's settled ground takes in every point of the ring. */
    static boolean ringCovered(double blastTicks, double scale, double turn) {
        double front = CalderaTimeline.at(blastTicks + CalderaTimeline.IGNITION_TICK).front();
        double c = Math.cos(turn), n = Math.sin(turn);
        double ax = RADIUS_X * scale, az = RADIUS_Z * scale;
        for (int i = 0; i < 72; i++) {
            double a = i * Math.PI / 36;
            double u = ax * Math.cos(a), v = az * Math.sin(a);
            // Back from the ring's own frame (inRing) to the world's.
            double dx = u * c + v * n, dz = -u * n + v * c;
            if (CalderaFallout.inCurrent(dx, dz, front, turn) > CalderaFallout.BEHIND_236) return false;
        }
        return true;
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
     * way, the rim going down to it in one slope over the outer sixth of the ring, steepest half way (round 238: it was
     * three steps of ten blocks, sheer).
     */
    public static int sunk(double ring, int jolts) {
        return sunk(ring, jolts, 0);
    }

    /** The same, the rim's line shifted in and out a little by the place ({@link #rough}, -1 to 1), so it does not run as a drawn line. */
    static int sunk(double ring, int jolts, double rough) {
        double t = Math.max(0, Math.min(1, (ring - RIM_FROM) / (1 - RIM_FROM) + 0.07 * rough));
        double share = 1 - t * t * (3 - 2 * t);
        if (ring >= 1) share = 0;
        return (int) Math.round(DEPTH * share * Math.min(jolts, JOLTS) / JOLTS);
    }

    /** Where in the ring the rim starts going down. */
    private static final double RIM_FROM = 0.84;

    /** A smooth value noise over the ground, -1 to 1, some twenty blocks across a swell: the rim's line wanders. */
    static double rough(int x, int z) {
        final int cell = 20;
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        double fx = (x - cx * cell) / (double) cell, fz = (z - cz * cell) / (double) cell;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = corner(cx, cz), b = corner(cx + 1, cz), c = corner(cx, cz + 1), d = corner(cx + 1, cz + 1);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    private static double corner(int cx, int cz) {
        return 2 * com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.hash(0xCA1DE7L, cx, cz, 0x51DEL)) - 1;
    }

    /** How long after a drop of the floor its jolt is still sent, seconds. */
    static final double JOLT_FELT = 4.0;

    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        double blast = (level.getGameTime() - scene.startTick() - CalderaTimeline.IGNITION_TICK) / 20.0;
        State state = STATES.computeIfAbsent(scene, s -> new State());
        if (state.first < 0) state.first = firstJolt(scene.ringScale(), scene.turn());
        if (blast < state.first) return;
        int jolt = Math.min(JOLTS, 1 + (int) ((blast - state.first) / GAP));
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        if (jolt > state.jolt) {
            // The ground shakes as the floor drops, far round: at the drop, not again when an eruption past it is taken
            // up after a restart (how many drops there have been is kept in memory only) or started part of the way in.
            boolean fresh = blast - (state.first + (jolt - 1) * GAP) < JOLT_FELT;
            state.jolt = jolt;
            if (fresh) com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level, ox, oz, 6_000, 2.0f, 80);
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
        // At the edge of what is loaded: later, when the land round it is (it is put back in line).
        if (!CalderaAftermath.ringLoaded(level, cx, cz)) {
            if (state.queued.add(key)) state.queue.enqueue(key);
            return;
        }
        // The jolts it has had, here or (kept with the world) before a restart.
        int had = Math.max(state.done.get(key), CalderaAftermath.jolts(level, scene, cx, cz));
        state.done.put(key, had);
        if (had >= state.jolt) return;
        // A chunk come to after the current went by (or loaded while it ran elsewhere): burnt and bedded first.
        CalderaFallout.catchUp(level, scene, cx, cz, ox, oz,
                CalderaTimeline.at(level.getGameTime() - scene.startTick()).front());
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
                    // At the vent's throat the lava goes on down: a pipe of it to the conduit the magma rose by
                    // (ReliefMagma, under each of the ring's vents in Yellowstone's worlds), met within some fifty blocks.
                    if (vent < THROAT) {
                        boolean own = false;
                        for (int d = 1; d <= THROAT_DEPTH && !own; d++) own = built.contains(BlockPos.asLong(x, y - d, z));
                        // Down through solid rock only: it stops at a cave or a room (open space), at anything with
                        // contents, in a box an addon keeps from the quakes, and never where a player has built under it.
                        for (int d = 1; d <= THROAT_DEPTH && !own; d++) {
                            BlockState s = level.getBlockState(m.set(x, y - d, z));
                            if (s.is(Blocks.LAVA) || s.is(Blocks.BEDROCK) || s.isAir() || s.hasBlockEntity()
                                    || !s.getFluidState().isEmpty()
                                    || com.jeladastudios.ftsgeology.quake.QuakeShelters.covers(level, m)) break;
                            level.setBlock(m, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
                        }
                        continue;
                    }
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

    /**
     * One block of a column moved down: written into the chunk itself (light and heightmaps kept as the game keeps
     * them) and told to the players, without the game's round of notices to the block's neighbours and the world's
     * points of interest, which cost the collapse half its time. A block with contents or that villagers keep track of
     * (a bed, a work station) goes the game's whole way.
     */
    private static void move(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, BlockPos.MutableBlockPos at,
                             BlockState here, BlockState to) {
        if (here.hasBlockEntity() || to.hasBlockEntity()
                || net.minecraft.world.entity.ai.village.poi.PoiTypes.forState(here).isPresent()
                || net.minecraft.world.entity.ai.village.poi.PoiTypes.forState(to).isPresent()) {
            level.setBlock(at, to, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            return;
        }
        if (chunk.setBlockState(at, to, true) != null) level.getChunkSource().blockChanged(at);
    }

    /** Lets each column of a chunk down from where {@code from} jolts had left it to where {@code to} put it. */
    private static void lower(ServerLevel level, int cx, int cz, double ox, double oz, int from, int to, double scale, double turn) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        int floor = level.getMinBuildHeight() + 2;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
                double rough = rough(x, z);
                int k = sunk(ring, to, rough) - sunk(ring, from, rough);
                if (k <= 0) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                int root = Math.max(floor, top - ROOT);
                boolean player = false;
                // A player's block, if one is still there (a razed one's mark may linger till its chunk is saved).
                for (int y = root; y <= top && !player; y++) {
                    player = built.contains(BlockPos.asLong(x, y, z)) && !level.getBlockState(s.set(x, y, z)).isAir();
                }
                if (player) continue;
                for (int y = root; y <= top; y++) {
                    BlockState above = level.getBlockState(s.set(x, y + k, z));
                    BlockState here = level.getBlockState(m.set(x, y, z));
                    if (here == above || here.is(Blocks.BEDROCK)) continue;
                    move(level, chunk, m, here, above);
                }
            }
        }
    }
}
