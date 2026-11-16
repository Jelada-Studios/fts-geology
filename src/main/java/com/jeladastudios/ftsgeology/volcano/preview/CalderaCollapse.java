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
 * built on it is left standing ({@link #holds}, {@link #rootFor}); one with a player's mine or cellar deep under its
 * ground is let down above it only, the room below left as it was.
 *
 * <p>A column held so is kept with the world, by chunk, with the jolts it has had (CalderaAftermath's held columns),
 * and looked at again later, when its chunk is next loaded and once the last jolt is in round the players
 * ({@link #settle}): a build taken down since, or a mark that no longer has a build under it, and the column goes down
 * the rest of the way it missed. Before this every mark a player ever left in a column, a torch in a mine forty blocks
 * down, a block burnt or blown away without a break, held it for good, and the sunken floor stood full of single
 * pillars of the old ground; {@code /geology yellowstone fixpillars} lets those of a world that has them down
 * ({@link #fixPillars}).</p>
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
        /**
         * The chunks with held columns, to be looked at again once the last jolt is in round the players (null till
         * then): taken from the kept record once, then one every other tick, while nothing else waits.
         */
        it.unimi.dsi.fastutil.longs.LongArrayList pass;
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
        if (level.getGameTime() % 2 != 0) return;
        if (state.queue.isEmpty()) {
            settleNext(level, scene, state, ox, oz);
            return;
        }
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
        // The columns held at an earlier jolt are let down from where they stood, if nothing holds them now.
        int[] held = lower(level, cx, cz, ox, oz, had, state.jolt, scene.ringScale(), scene.turn(),
                CalderaAftermath.heldColumns(level, scene, cx, cz));
        state.done.put(key, state.jolt);
        CalderaAftermath.jolted(level, scene, cx, cz, state.jolt);
        if (state.jolt == JOLTS) {
            floor(level, cx, cz, ox, oz, scene.seed(), scene.ringScale(), scene.turn());
            CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.COLLAPSE);
        }
        CalderaAftermath.holdColumns(level, scene, cx, cz, held);
    }

    /**
     * Once the last jolt is in round the players and nothing waits in line: the chunks with held columns looked at
     * again, one every other tick, each once (a build taken down while the floor went down, a mark burnt off by the
     * current). A chunk not loaded now is looked at when it is (CalderaAftermath).
     */
    private static void settleNext(ServerLevel level, CalderaPreviewPacket scene, State state, double ox, double oz) {
        if (state.jolt < JOLTS) return;
        if (state.pass == null) state.pass = CalderaAftermath.heldChunks(level, scene);
        if (state.pass.isEmpty()) return;
        long key = state.pass.removeLong(state.pass.size() - 1);
        int cx = (int) (key >> 32), cz = (int) key;
        if (!level.hasChunk(cx, cz) || !CalderaAftermath.ringLoaded(level, cx, cz)) return;
        int[] held = CalderaAftermath.heldColumns(level, scene, cx, cz);
        if (held.length == 0) return;
        held = settle(level, cx, cz, ox, oz, scene.seed(), scene.ringScale(), scene.turn(),
                CalderaAftermath.jolts(level, scene, cx, cz),
                CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.COLLAPSE), held);
        CalderaAftermath.holdColumns(level, scene, cx, cz, held);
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
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                floorColumn(level, built, cx * 16 + dx, cz * 16 + dz, ox, oz, seed, scale, turn, rng, m);
            }
        }
    }

    /**
     * One column of the sunken floor ({@link #floor}): what stood on it taken off, then lava in a vent, or the hot ash
     * and pumice over the rest. Left as it is where a player's block holds it ({@link #holds}); a mark with no build
     * under it any more (its block burnt, blown off, now ash) is dropped and the column floored as any other.
     */
    private static void floorColumn(ServerLevel level, LongSet built, int x, int z, double ox, double oz, long seed,
                                    double scale, double turn, net.minecraft.util.RandomSource rng, BlockPos.MutableBlockPos m) {
        double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
        if (ring >= 0.96) return;
        BlockState tuff = Blocks.TUFF.defaultBlockState(), crust = com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        // Off with what stood on it: trees, plants, snow.
        int y = top;
        for (; y > top - 40; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (built.contains(m.asLong())) {
                if (holds(s)) return;
                PlayerBuilt.unmark(level, m);
                built.remove(m.asLong());
            }
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            if (com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isTreePart(s) || s.canBeReplaced()) {
                level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                continue;
            }
            break;
        }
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
                for (int d = 1; d <= THROAT_DEPTH && !own; d++) {
                    own = built.contains(BlockPos.asLong(x, y - d, z)) && holds(level.getBlockState(m.set(x, y - d, z)));
                }
                // Down through solid rock only: it stops at a cave or a room (open space), at anything with
                // contents, in a box an addon keeps from the quakes, and never where a player has built under it.
                for (int d = 1; d <= THROAT_DEPTH && !own; d++) {
                    BlockState s = level.getBlockState(m.set(x, y - d, z));
                    if (s.is(Blocks.LAVA) || s.is(Blocks.BEDROCK) || s.isAir() || s.hasBlockEntity()
                            || !s.getFluidState().isEmpty()
                            || com.jeladastudios.ftsgeology.quake.QuakeShelters.covers(level, m)) break;
                    level.setBlock(m, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                return;
            }
            level.setBlock(m.set(x, y - 1, z), Blocks.MAGMA_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            return;
        }
        // Hot ash and pumice over the broken floor.
        BlockState cover = vent < pool + 30 || rng.nextFloat() < 0.06f ? crust
                : rng.nextFloat() < 0.5f ? tuff : com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get().defaultBlockState();
        level.setBlock(m.set(x, y, z), cover.hasProperty(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS)
                ? tuff : cover, Block.UPDATE_CLIENTS);
        if (rng.nextFloat() < 0.5f) com.jeladastudios.ftsgeology.volcano.VolcanoEruption.layAsh(level, x, y, z, 1 + rng.nextInt(4));
    }

    /**
     * A chunk sunk the rest of the way and floored at once, as the collapse left it: for land loaded after the eruption,
     * {@code from} the jolts it had while the eruption ran, each column held before from where it stood. The columns
     * still held after it ({@link #lower}).
     */
    static int[] sinkWhole(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn,
                           int from, int[] held) {
        int[] still = lower(level, cx, cz, ox, oz, Math.max(0, Math.min(JOLTS, from)), JOLTS, scale, turn, held);
        floor(level, cx, cz, ox, oz, seed, scale, turn);
        return still;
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

    /**
     * Lets each column of a chunk down from where {@code from} jolts had left it to where {@code to} put it; a column
     * of {@code held} (held at an earlier jolt, packed by {@link #pack}) from where it stood. The columns held now, with
     * the jolts each has had, for the kept record (CalderaAftermath.holdColumns): looked at again later.
     */
    private static int[] lower(ServerLevel level, int cx, int cz, double ox, double oz, int from, int to, double scale,
                               double turn, int[] held) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        int floor = level.getMinBuildHeight() + 2;
        byte[] own = new byte[256];
        java.util.Arrays.fill(own, (byte) -1);
        for (int e : held) own[colOf(e)] = (byte) hadOf(e);
        it.unimi.dsi.fastutil.ints.IntArrayList still = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int col = dx << 4 | dz;
                int had = own[col] >= 0 ? Math.min(own[col], from) : from;
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
                double rough = rough(x, z);
                int k = sunk(ring, to, rough) - sunk(ring, had, rough);
                if (k <= 0) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                int root = rootOf(level, built, x, z, Math.max(floor, top - ROOT), top, k, s);
                if (root == HELD) {
                    still.add(pack(col, had));
                    continue;
                }
                lowerColumn(level, chunk, x, z, root, top, k, m, s);
            }
        }
        return still.toIntArray();
    }

    /** One column let down {@code k} blocks: everything from {@code root} to {@code top} takes what stood k over it. */
    private static void lowerColumn(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, int x, int z,
                                    int root, int top, int k, BlockPos.MutableBlockPos m, BlockPos.MutableBlockPos s) {
        for (int y = root; y <= top; y++) {
            BlockState above = level.getBlockState(s.set(x, y + k, z));
            BlockState here = level.getBlockState(m.set(x, y, z));
            if (here == above || here.is(Blocks.BEDROCK)) continue;
            move(level, chunk, m, here, above);
        }
        // The players' marks over the slab taken out go down with their blocks, lowest first so none lands on another
        // not yet moved.
        LongSet built = com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, x >> 4, z >> 4);
        if (built != null && !built.isEmpty()) {
            for (int y = root + k; y <= top + k; y++) {
                long at = BlockPos.asLong(x, y, z);
                if (built.contains(at)) com.jeladastudios.ftsgeology.quake.PlayerBuilt.move(level, at, new BlockPos(x, y - k, z));
            }
        }
    }

    // === Columns players have built in ================================================================================

    /** {@link #rootFor}'s answer for a column a player's build holds where it stands. */
    static final int HELD = Integer.MIN_VALUE;
    /** Blocks of ground left over a player's mine or cellar when the column above it is let down. */
    static final int UNDER = 4;

    /**
     * Whether a block a player's mark is on is still a build of theirs, one that holds its column up: PlayerBuilt keeps
     * places, not blocks, and a mark outlives its block where the block went without a break (burnt, blown up, fallen,
     * washed away, set by an addon or a fake player). Not air or a plant's or snow's place (what a block can be put
     * into), not water or lava standing there, not fire, and not what the eruption itself laid: its ash, its hot crust.
     */
    static boolean holds(BlockState s) {
        if (s.isAir() || s.canBeReplaced()) return false;
        Block b = s.getBlock();
        if (b instanceof net.minecraft.world.level.block.LiquidBlock || b instanceof net.minecraft.world.level.block.BaseFireBlock
                || b == Blocks.BUBBLE_COLUMN) return false;
        // A fluid with no block of its own round it (not a waterlogged stair or slab, which is a build).
        if (!s.getFluidState().isEmpty()
                && !s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) return false;
        return b != com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get()
                && b != com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get();
    }

    /**
     * Where a column is let down from, given the heights of the players' blocks in it that hold ({@link #holds}):
     * {@code root} where there are none between root and {@code top}; {@link #HELD} where one stands over the column's
     * ground (a house, a path, a fence: left standing); and where the highest is under the ground (a mine, a cellar, a
     * ladder down a shaft roofed over), {@link #UNDER} blocks over it, so the room is left as it was and the land over
     * it still goes down, held only if that leaves fewer than {@code k} blocks to take out over it.
     *
     * @param ground the column's ground: its highest block that is not air, water, a plant, a tree, nor a player's
     */
    static int rootFor(int root, int ground, int top, int k, int[] marks, int n) {
        int below = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            int y = marks[i];
            if (y < root || y > top) continue;
            if (y > ground) return HELD;
            below = Math.max(below, y);
        }
        if (below == Integer.MIN_VALUE) return root;
        // Under the ground a build goes down with the land round it, as the ground sinks whole: the slab taken out is
        // the column's lowest, under the mine or the cellar, which keeps its shape, its marks carried down with it
        // (lowerColumn). Held only where a mark is in that lowest slab itself (round 260 owner: a mine's torch kept
        // the whole column standing as a pillar over the sunk floor).
        int lowest = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) if (marks[i] >= root && marks[i] <= ground) lowest = Math.min(lowest, marks[i]);
        return lowest >= root + k ? root : HELD;
    }

    /**
     * {@link #rootFor} in the world: the marks between root and top read, those with no build under them any more
     * dropped (here, from the copy, and from PlayerBuilt, so the chunk saves without them), the ground found under
     * whatever stands on it.
     */
    private static int rootOf(ServerLevel level, LongSet built, int x, int z, int root, int top, int k, BlockPos.MutableBlockPos s) {
        if (built.isEmpty()) return root;
        int[] marks = null;
        int n = 0;
        for (int y = root; y <= top; y++) {
            long at = BlockPos.asLong(x, y, z);
            if (!built.contains(at)) continue;
            if (!holds(level.getBlockState(s.set(x, y, z)))) {
                PlayerBuilt.unmark(level, s);
                built.remove(at);
                continue;
            }
            if (marks == null) marks = new int[8];
            else if (n == marks.length) marks = java.util.Arrays.copyOf(marks, 2 * n);
            marks[n++] = y;
        }
        if (n == 0) return root;
        return rootFor(root, groundOf(level, built, x, z, root, top, s), top, k, marks, n);
    }

    /**
     * A column's ground for {@link #rootFor}: down from its top past air, water, plants, trees, fire, ash and the
     * players' own blocks, the first block left; under {@code root} if there is none down to it.
     */
    private static int groundOf(ServerLevel level, LongSet built, int x, int z, int root, int top, BlockPos.MutableBlockPos s) {
        for (int y = top - 1; y >= root; y--) {
            if (built.contains(BlockPos.asLong(x, y, z))) continue;
            if (cover(level.getBlockState(s.set(x, y, z)))) continue;
            return y;
        }
        return root - 1;
    }

    /** What lies on a column's ground rather than being it: air, fluids, plants, trees, fire, the eruption's ash. */
    private static boolean cover(BlockState s) {
        return s.isAir() || !s.getFluidState().isEmpty() || s.canBeReplaced()
                || com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isTreePart(s)
                || s.getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get());
    }

    /** A held column as kept: its place in the chunk ({@code dx << 4 | dz}) and the jolts it has had. */
    static int pack(int col, int had) {
        return (col & 0xFF) | (Math.max(0, Math.min(JOLTS, had)) << 8);
    }

    static int colOf(int packed) {
        return packed & 0xFF;
    }

    static int hadOf(int packed) {
        return (packed >> 8) & 0x3;
    }

    /**
     * The completion pass: a chunk's held columns ({@link #lower}) looked at again, each let down from where it stood
     * to where {@code to} jolts put the chunk round it, where nothing holds it now, and floored if the chunk was
     * ({@code floored}) and the column is not already. The columns still held.
     */
    static int[] settle(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn,
                        int to, boolean floored, int[] held) {
        if (held.length == 0) return held;
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        net.minecraft.util.RandomSource rng = level.getRandom();
        int floor = level.getMinBuildHeight() + 2;
        it.unimi.dsi.fastutil.ints.IntArrayList still = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int e : held) {
            int col = colOf(e), had = hadOf(e);
            if (had >= to) continue;
            int x = cx * 16 + (col >> 4), z = cz * 16 + (col & 15);
            double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
            double rough = rough(x, z);
            int k = sunk(ring, to, rough) - sunk(ring, had, rough);
            if (k <= 0) continue;
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            int root = rootOf(level, built, x, z, Math.max(floor, top - ROOT), top, k, s);
            if (root == HELD) {
                still.add(e);
                continue;
            }
            lowerColumn(level, chunk, x, z, root, top, k, m, s);
            if (floored && !floored(level, x, z, m)) floorColumn(level, built, x, z, ox, oz, seed, scale, turn, rng, m);
        }
        return still.toIntArray();
    }

    /**
     * Whether a column wears the sunken floor's cover already (its ground tuff, hot crust, lava or the magma under a
     * vent's lava): a column the floor was laid on before it was held only because of a mine under it.
     */
    private static boolean floored(ServerLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        for (int y = top; y > top - 8; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.is(Blocks.LAVA)) return true;
            if (cover(s)) continue;
            return flooredBy(s);
        }
        return false;
    }

    /** The blocks the sunken floor lays as its ground ({@link #floorColumn}). */
    private static boolean flooredBy(BlockState s) {
        return s.is(Blocks.TUFF) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.LAVA)
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get());
    }

    // === Pillars left standing by an older jar ========================================================================

    /** The least a column must stand over its neighbours to be a pillar left standing, blocks; and the least sinking. */
    static final int PILLAR_LEAST = 3, PILLAR_SUNK = 4;
    /** A column standing this far over the floor's depth above its neighbours is not one the collapse left: a spire. */
    static final int PILLAR_MOST = DEPTH + 16;

    /**
     * How far a column stands over the median of its eight neighbours' ground, if it is a pillar the collapse left
     * standing ({@code /geology yellowstone fixpillars}): at least seven tenths of how far the floor sank there
     * ({@code sunk}), and never less than {@link #PILLAR_LEAST}; 0 if it is not one, or a ground round it is not known
     * ({@code Integer.MIN_VALUE}). Two pillars side by side are each still found (the median is of the eight: five of
     * them lower); a block of three by three is found from its corners inwards, a round at a time.
     *
     * @param grid ground heights, {@code w} a row, the column at {@code i, j} with a ring of neighbours round it
     */
    static int pillarDrop(int[] grid, int w, int i, int j, int sunk) {
        if (sunk < PILLAR_SUNK) return 0;
        int g = grid[i * w + j];
        if (g == Integer.MIN_VALUE) return 0;
        int[] n = new int[8];
        int c = 0;
        for (int di = -1; di <= 1; di++) {
            for (int dj = -1; dj <= 1; dj++) {
                if (di == 0 && dj == 0) continue;
                int v = grid[(i + di) * w + j + dj];
                if (v == Integer.MIN_VALUE) return 0;
                n[c++] = v;
            }
        }
        java.util.Arrays.sort(n);
        int rise = g - Math.floorDiv(n[3] + n[4], 2);
        if (rise > PILLAR_MOST) return 0;
        return rise >= Math.max(PILLAR_LEAST, Math.ceil(0.7 * sunk)) ? rise : 0;
    }

    /** A column's ground for the pillars: down from its top past air, water, plants, trees and ash (not players' blocks). */
    private static int surface(ServerLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, least = level.getMinBuildHeight();
        for (int y = top; y > Math.max(least, top - 64); y--) {
            if (cover(level.getBlockState(m.set(x, y, z)))) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    /**
     * {@code /geology yellowstone fixpillars}, one chunk of a sunken floor (its ring loaded): each column standing as a
     * pillar over the ground round it ({@link #pillarDrop}), its top not the floor's own cover, and not held by a
     * player's build ({@link #rootFor}), let down to its neighbours' median ground the way a jolt lets it down, and
     * floored. Reads the ground of the chunks round it (loaded) for its edge columns.
     *
     * @return {columns let down, columns left standing on a player's build}
     */
    static int[] fixPillars(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn) {
        final int w = 18;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        int[] grid = new int[w * w];
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < w; j++) grid[i * w + j] = surface(level, cx * 16 - 1 + i, cz * 16 - 1 + j, m);
        }
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        net.minecraft.util.RandomSource rng = level.getRandom();
        int floor = level.getMinBuildHeight() + 2;
        int lowered = 0, held = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
                if (ring >= 0.96) continue;
                int i = dx + 1, j = dz + 1;
                int k = pillarDrop(grid, w, i, j, sunk(ring, JOLTS, rough(x, z)));
                if (k <= 0) continue;
                // Its ground the floor's own: it went down with the rest (a crag, a cliff's corner), not a pillar.
                if (flooredBy(level.getBlockState(m.set(x, grid[i * w + j], z)))) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                int root = rootOf(level, built, x, z, Math.max(floor, top - ROOT), top, k, s);
                if (root == HELD) {
                    held++;
                    continue;
                }
                lowerColumn(level, chunk, x, z, root, top, k, m, s);
                floorColumn(level, built, x, z, ox, oz, seed, scale, turn, rng, m);
                grid[i * w + j] = surface(level, x, z, m);
                lowered++;
            }
        }
        return new int[]{lowered, held};
    }
}
