// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
 * built on it is left standing ({@link #holds}, {@link #rootFor}); one with a player's mine or cellar under its ground
 * goes down with the land, the mine in it, the slab of ground taken out from under the mine (or, where there is no room
 * for it there, from between its levels or over it). What the blocks moved held goes with them (a chest's contents, a
 * sign's words), and what lives in a mine moved down goes down with it ({@link #carry}).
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
    /**
     * How far over the world's foot the slab taken out of a column may lie at the lowest, blocks: over the bedrock's
     * ragged layer, which a column let down keeps where it is (lowerColumn).
     */
    private static final int OVER_BEDROCK = 5;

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
        /** The broken floor's slabs (null: the smooth floor of an eruption begun by an older jar), once known. */
        CalderaSlabs slabs;
        boolean slabsKnown;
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

    /**
     * The same on the broken floor (round 341, CalderaSlabs): the slab's own depth, tilt and share of the jolts at this
     * point, or its crack's, let down to nothing over the rim as the smooth floor is. {@code spot} null: the smooth
     * floor ({@link #DEPTH} all over), as an eruption begun by an older jar goes on with.
     */
    static int sunk(double ring, int jolts, double rough, CalderaSlabs.Spot spot) {
        if (spot == null) return sunk(ring, jolts, rough);
        if (ring >= 1) return 0;
        return (int) Math.round(rim(ring, rough) * spot.sink * spot.after(Math.min(jolts, JOLTS)));
    }

    /** How much of the floor's depth the ground at {@code ring} goes down: 1 inside the rim, to 0 at the ring. */
    static double rim(double ring, double rough) {
        if (ring >= 1) return 0;
        double t = Math.max(0, Math.min(1, (ring - RIM_FROM) / (1 - RIM_FROM) + 0.07 * rough));
        return 1 - t * t * (3 - 2 * t);
    }

    /**
     * How deep under a column's top the ground is let down from, for a drop of {@code k}: {@link #ROOT}, or more for
     * the deepest drops of the broken floor, so the slab taken out always lies under the column's ground.
     */
    static int reach(int k) {
        return Math.max(ROOT, k + 16);
    }

    /** Where in the ring the rim starts going down. */
    private static final double RIM_FROM = 0.84;
    /** Inside this in the ring a crack of the broken floor is floored with rubble (CalderaSlabs). */
    private static final double RUBBLE_INSIDE = 0.93;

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
        if (!state.slabsKnown) {
            // The broken floor for an eruption begun with this jar; one begun by an older jar keeps the smooth floor.
            state.slabs = CalderaAftermath.slabs(level, scene) ? new CalderaSlabs(scene.seed(), scene.ringScale()) : null;
            state.slabsKnown = true;
        }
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
        int[] held = lower(level, cx, cz, ox, oz, had, state.jolt, scene.ringScale(), scene.turn(), state.slabs,
                CalderaAftermath.heldColumns(level, scene, cx, cz));
        state.done.put(key, state.jolt);
        CalderaAftermath.jolted(level, scene, cx, cz, state.jolt);
        if (state.jolt == JOLTS) {
            floor(level, cx, cz, ox, oz, scene.seed(), scene.ringScale(), scene.turn(), state.slabs);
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
        held = settle(level, cx, cz, ox, oz, scene.seed(), scene.ringScale(), scene.turn(), state.slabs,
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
    private static void floor(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn,
                              CalderaSlabs slabs) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.util.RandomSource rng = level.getRandom();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        CalderaSlabs.Spot spot = new CalderaSlabs.Spot();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                floorColumn(level, built, cx * 16 + dx, cz * 16 + dz, ox, oz, seed, scale, turn, slabs, spot, rng, m);
            }
        }
    }

    /**
     * One column of the sunken floor ({@link #floor}): what stood on it taken off, then lava in a vent, or the hot ash
     * and pumice over the rest. Left as it is where a player's block holds it ({@link #holds}); a mark with no build
     * under it any more (its block burnt, blown off, now ash) is dropped and the column floored as any other. On the
     * broken floor ({@code slabs}, null for the smooth one) a crack between two slabs is floored with loose rubble of
     * the torn ground (gravel, tuff, cobbled deepslate), not with ash.
     */
    private static void floorColumn(ServerLevel level, LongSet built, int x, int z, double ox, double oz, long seed,
                                    double scale, double turn, CalderaSlabs slabs, CalderaSlabs.Spot spot,
                                    net.minecraft.util.RandomSource rng, BlockPos.MutableBlockPos m) {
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
        // Lava in the vents along the ring, all of them (CalderaScene.ring, round 340: the four first ones alone before).
        // The pipe below goes down only at the first four, the vents a magma conduit rises under; the others
        // have their pool over a floor of magma blocks.
        CalderaScene.Ring vents = CalderaScene.ring(seed, scale, turn);
        double[][] at = vents.at();
        double vent = Double.MAX_VALUE, conduit = Double.MAX_VALUE;
        for (double[] v : at) {
            vent = Math.min(vent, Math.hypot(x + 0.5 - ox - v[0], z + 0.5 - oz - v[1]));
        }
        for (int f : vents.first()) {
            conduit = Math.min(conduit, Math.hypot(x + 0.5 - ox - at[f][0], z + 0.5 - oz - at[f][1]));
        }
        double pool = 34 + 10 * Math.sin(Math.atan2(z - oz, x - ox) * 5 + seed);
        if (vent < pool) {
            level.setBlock(m.set(x, y, z), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            // At the vent's throat the lava goes on down: a pipe of it to the conduit the magma rose by
            // (ReliefMagma, under each of the ring's vents in Yellowstone's worlds), met within some fifty blocks.
            if (conduit < THROAT) {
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
        // Loose rubble in a crack between two slabs.
        if (slabs != null && ring < RUBBLE_INSIDE && slabs.at(x + 0.5 - ox, z + 0.5 - oz, spot).crack) {
            level.setBlock(m.set(x, y, z), rubble(rng), Block.UPDATE_CLIENTS);
            if (rng.nextFloat() < 0.4f) level.setBlock(m.set(x, y + 1, z), rubble(rng), Block.UPDATE_CLIENTS);
            return;
        }
        // Hot ash and pumice over the broken floor.
        BlockState cover = vent < pool + 30 || rng.nextFloat() < 0.06f ? crust
                : rng.nextFloat() < 0.5f ? tuff : com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get().defaultBlockState();
        level.setBlock(m.set(x, y, z), cover.hasProperty(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS)
                ? tuff : cover, Block.UPDATE_CLIENTS);
        if (rng.nextFloat() < 0.5f) com.jeladastudios.ftsgeology.volcano.VolcanoEruption.layAsh(level, x, y, z, 1 + rng.nextInt(4));
    }

    /** A block of the rubble in a crack of the broken floor: gravel, tuff or cobbled deepslate. */
    private static BlockState rubble(net.minecraft.util.RandomSource rng) {
        float r = rng.nextFloat();
        return (r < 0.4f ? Blocks.GRAVEL : r < 0.7f ? Blocks.TUFF : Blocks.COBBLED_DEEPSLATE).defaultBlockState();
    }

    /**
     * A chunk sunk the rest of the way and floored at once, as the collapse left it: for land loaded after the eruption,
     * {@code from} the jolts it had while the eruption ran, each column held before from where it stood. The columns
     * still held after it ({@link #lower}).
     */
    static int[] sinkWhole(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn,
                           CalderaSlabs slabs, int from, int[] held) {
        int[] still = lower(level, cx, cz, ox, oz, Math.max(0, Math.min(JOLTS, from)), JOLTS, scale, turn, slabs, held);
        floor(level, cx, cz, ox, oz, seed, scale, turn, slabs);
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
                               double turn, CalderaSlabs slabs, int[] held) {
        CalderaSlabs.Spot spot = new CalderaSlabs.Spot();
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        int floor = level.getMinBuildHeight() + 2, deepest = level.getMinBuildHeight() + OVER_BEDROCK;
        Moved moved = new Moved();
        int[][] marks = columns(built, cx, cz);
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
                if (ring >= 1) continue;
                double rough = rough(x, z);
                CalderaSlabs.Spot at = slabs == null ? null : slabs.at(x + 0.5 - ox, z + 0.5 - oz, spot);
                int k = sunk(ring, to, rough, at) - sunk(ring, had, rough, at);
                if (k <= 0) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                int root = rootOf(level, built, marks[col], x, z, Math.max(floor, top - reach(k)), deepest, top, k, s);
                if (root == HELD) {
                    still.add(pack(col, had));
                    continue;
                }
                lowerColumn(level, chunk, built, x, z, root, top, k, m, s);
                moved.put(col, root, k, top);
            }
        }
        carry(level, cx, cz, moved);
        return still.toIntArray();
    }

    /**
     * One column let down {@code k} blocks: everything from {@code root} to {@code top} takes what stood k over it, the
     * slab {@code root} to {@code root + k} taken out. A block with contents or settings (a chest, a shulker box, a
     * sign, a machine) takes them with it: lifted out of its block entity before its block is written k lower, and laid
     * into the new one there; where that cannot be done, what it held is dropped there (QuakeWrites.lay and spill), as
     * is what a block of the slab taken out held (a dungeon's chest), never left to vanish in the rock. The players'
     * marks over the slab go down with their blocks, in {@code built} (the caller's copy, which it reads on after) and
     * in PlayerBuilt both.
     */
    private static void lowerColumn(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, LongSet built,
                                    int x, int z, int root, int top, int k, BlockPos.MutableBlockPos m,
                                    BlockPos.MutableBlockPos s) {
        for (int y = root; y <= top; y++) {
            BlockState above = level.getBlockState(s.set(x, y + k, z));
            BlockState here = level.getBlockState(m.set(x, y, z));
            if (here.is(Blocks.BEDROCK)) continue;
            // The same block over the same block is no write, unless it has contents: those still go down k.
            if (here == above && !above.hasBlockEntity()) continue;
            // Lowest first: a block over the slab had its contents lifted when it was written k lower, so writing over
            // it drops nothing; one in the slab itself has its own still, and they are given back here.
            net.minecraft.nbt.CompoundTag gone = y < root + k && here.hasBlockEntity()
                    ? com.jeladastudios.ftsgeology.quake.QuakeWrites.lift(level, m) : null;
            net.minecraft.nbt.CompoundTag carried = above.hasBlockEntity()
                    ? com.jeladastudios.ftsgeology.quake.QuakeWrites.lift(level, s) : null;
            move(level, chunk, m, here, above);
            if (gone != null) com.jeladastudios.ftsgeology.quake.QuakeWrites.spill(level, m, here, gone);
            if (carried != null) com.jeladastudios.ftsgeology.quake.QuakeWrites.lay(level, m.immutable(), above, carried);
        }
        // The players' marks over the slab taken out go down with their blocks, lowest first so none lands on another
        // not yet moved.
        if (built.isEmpty()) return;
        for (int y = root + k; y <= top + k; y++) {
            long at = BlockPos.asLong(x, y, z);
            if (!built.remove(at)) continue;
            long down = BlockPos.asLong(x, y - k, z);
            built.add(down);
            PlayerBuilt.move(level, at, BlockPos.of(down));
        }
    }

    /**
     * Where each column of a chunk was let down, for {@link #carry}: the slab's foot ({@code from}), how far
     * ({@code by}, 0 for a column not let down) and the column's top before.
     */
    private static final class Moved {
        final int[] from = new int[256], by = new int[256], top = new int[256];
        boolean any;

        void put(int col, int root, int k, int top) {
            from[col] = root + k;
            by[col] = k;
            this.top[col] = top;
            any = true;
        }
    }

    /**
     * What lives in a chunk's columns let down goes down with the ground it stands in: a player, a villager, a mob in
     * a mine or a cellar, or under a roof, moved down as far as its column went, so it is neither left in the air of a
     * room that went from round it nor shut in the rock that came down over it. Only under the column's top (its head
     * under the highest block): what stands on the open ground falls with it, as it would. One look for the chunk's
     * living things, not one a column.
     */
    private static void carry(ServerLevel level, int cx, int cz, Moved moved) {
        if (!moved.any) return;
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(cx * 16, level.getMinBuildHeight(), cz * 16,
                cx * 16 + 16, level.getMaxBuildHeight(), cz * 16 + 16);
        for (net.minecraft.world.entity.LivingEntity e
                : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box)) {
            if (e.isPassenger() || !e.isAlive()) continue;
            int bx = net.minecraft.util.Mth.floor(e.getX()), bz = net.minecraft.util.Mth.floor(e.getZ());
            if (bx >> 4 != cx || bz >> 4 != cz) continue;
            int col = (bx & 15) << 4 | (bz & 15), by = moved.by[col];
            if (by <= 0 || e.getY() < moved.from[col] || e.getY() + e.getBbHeight() > moved.top[col] - 1) continue;
            double y = e.getY() - by;
            if (e instanceof ServerPlayer p) p.teleportTo(level, e.getX(), y, e.getZ(), p.getYRot(), p.getXRot());
            else e.teleportTo(e.getX(), y, e.getZ());
            e.resetFallDistance();
        }
    }

    // === Columns players have built in ================================================================================

    /** {@link #rootFor}'s answer for a column a player's build holds where it stands. */
    static final int HELD = Integer.MIN_VALUE;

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
     * Where a column is let down from: the foot of the slab of {@code k} blocks taken out of it, everything over the
     * slab going down k (lowerColumn), given the heights of the players' blocks in it that hold ({@link #holds}).
     * {@link #HELD} where one stands over the column's ground (a house, a path, a fence: left standing). Under the
     * ground a build goes down with the land round it, as the ground sinks whole, and keeps its shape; the slab is put
     * where no mark is in it, so no build is cut away, and where the column's surface still goes down the whole k:
     * <ol>
     *   <li>{@code root}, the column's own, where no mark is in the k blocks over it (no build, or one higher up);</li>
     *   <li>else from under the column's mine: the k blocks under the lowest mark of the column's own window
     *   ({@code root} up), or, where another mark is in them (a mine's lower level), under that one, and so on down,
     *   no lower than {@code deepest}, the mine and all over it going down whole;</li>
     *   <li>else from between two marks k or more apart over the window's lowest, the lowest such gap first, or over
     *   the highest mark, the slab wholly in the ground (under {@code ground + 1});</li>
     *   <li>else, where none of those is (a mine at the world's foot, a mark on every few blocks up to the ground),
     *   from over the highest mark, the surface going down less than k; held only where fewer than k blocks stand over
     *   that mark up to the top.</li>
     * </ol>
     * Until round 260 the slab was always the column's lowest, and a mark in it held the whole column: a mine's torch
     * thirty blocks down, in the slab of a jolt's ten, kept the column standing as a pillar over the sunken floor.
     *
     * @param root    the column's own root: {@link #ROOT} under its top, or the lowest a slab is taken from by default
     * @param deepest the lowest the slab may lie (over the bedrock), at or under {@code root}
     * @param ground  the column's ground: its highest block that is not air, water, a plant, a tree, nor a player's
     * @param marks   the heights of the column's holding marks, all of them from {@code deepest} to {@code top}
     */
    static int rootFor(int root, int deepest, int ground, int top, int k, int[] marks, int n) {
        int[] under = new int[n];
        int u = 0;
        for (int i = 0; i < n; i++) {
            int y = marks[i];
            if (y < deepest || y > top) continue;
            if (y > ground) return HELD;
            under[u++] = y;
        }
        if (u == 0) return root;
        java.util.Arrays.sort(under, 0, u);
        if (clear(under, u, root, k)) return root;
        // The lowest mark in the column's own window (there is one: the root's slab holds it).
        int first = 0;
        while (first < u && under[first] < root) first++;
        // Under it, or under the next mark down where that one is in the way: the highest slab under the mine.
        for (int j = first; j >= 0; j--) {
            int r = under[j] - k;
            if (r < deepest) break;
            if (j == 0 || under[j - 1] < r) return r;
        }
        for (int i = first; i < u; i++) {
            int r = under[i] + 1;
            int next = i + 1 < u ? under[i + 1] : ground + 1;
            if (r + k <= next && r + k <= ground + 1) return r;
        }
        int r = under[u - 1] + 1;
        return top - r >= k ? r : HELD;
    }

    /** Whether no mark of {@code marks} lies in the slab {@code from} to {@code from + k}. */
    private static boolean clear(int[] marks, int n, int from, int k) {
        for (int i = 0; i < n; i++) if (marks[i] >= from && marks[i] < from + k) return false;
        return true;
    }

    /**
     * The heights of the players' marks in each column of a chunk, sorted, from the chunk's copy of them ({@code
     * built}): read once for the chunk, not by a look at each block of each column. Null for a column with none.
     */
    private static int[][] columns(LongSet built, int cx, int cz) {
        int[][] out = new int[256][];
        if (built.isEmpty()) return out;
        int[] count = new int[256];
        for (it.unimi.dsi.fastutil.longs.LongIterator it = built.iterator(); it.hasNext(); ) {
            long p = it.nextLong();
            int x = BlockPos.getX(p), z = BlockPos.getZ(p);
            if (x >> 4 == cx && z >> 4 == cz) count[(x & 15) << 4 | (z & 15)]++;
        }
        for (int c = 0; c < 256; c++) {
            if (count[c] > 0) out[c] = new int[count[c]];
            count[c] = 0;
        }
        for (it.unimi.dsi.fastutil.longs.LongIterator it = built.iterator(); it.hasNext(); ) {
            long p = it.nextLong();
            int x = BlockPos.getX(p), z = BlockPos.getZ(p);
            if (x >> 4 != cx || z >> 4 != cz) continue;
            int c = (x & 15) << 4 | (z & 15);
            out[c][count[c]++] = BlockPos.getY(p);
        }
        for (int[] ys : out) if (ys != null) java.util.Arrays.sort(ys);
        return out;
    }

    /**
     * {@link #rootFor} in the world: the column's marks ({@code ys}, from {@link #columns}) from {@code deepest} up to
     * top read, those with no build under them any more dropped (here, from the copy, and from PlayerBuilt, so the
     * chunk saves without them), the ground found under whatever stands on it.
     */
    private static int rootOf(ServerLevel level, LongSet built, int[] ys, int x, int z, int root, int deepest, int top,
                              int k, BlockPos.MutableBlockPos s) {
        if (ys == null) return root;
        deepest = Math.min(deepest, root);
        int[] marks = new int[ys.length];
        int n = 0;
        for (int y : ys) {
            if (y < deepest || y > top) continue;
            long at = BlockPos.asLong(x, y, z);
            // Gone since the chunk's marks were read (the floor's laying dropped it).
            if (!built.contains(at)) continue;
            if (!holds(level.getBlockState(s.set(x, y, z)))) {
                PlayerBuilt.unmark(level, s);
                built.remove(at);
                continue;
            }
            marks[n++] = y;
        }
        if (n == 0) return root;
        return rootFor(root, deepest, groundOf(level, built, x, z, root, top, s), top, k, marks, n);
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
                        CalderaSlabs slabs, int to, boolean floored, int[] held) {
        if (held.length == 0) return held;
        CalderaSlabs.Spot spot = new CalderaSlabs.Spot(), lay = new CalderaSlabs.Spot();
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        net.minecraft.util.RandomSource rng = level.getRandom();
        int floor = level.getMinBuildHeight() + 2, deepest = level.getMinBuildHeight() + OVER_BEDROCK;
        Moved moved = new Moved();
        int[][] marks = columns(built, cx, cz);
        it.unimi.dsi.fastutil.ints.IntArrayList still = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int e : held) {
            int col = colOf(e), had = hadOf(e);
            if (had >= to) continue;
            int x = cx * 16 + (col >> 4), z = cz * 16 + (col & 15);
            double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
            double rough = rough(x, z);
            CalderaSlabs.Spot at = slabs == null || ring >= 1 ? null : slabs.at(x + 0.5 - ox, z + 0.5 - oz, spot);
            int k = sunk(ring, to, rough, at) - sunk(ring, had, rough, at);
            if (k <= 0) continue;
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            int root = rootOf(level, built, marks[col], x, z, Math.max(floor, top - reach(k)), deepest, top, k, s);
            if (root == HELD) {
                still.add(e);
                continue;
            }
            // The marks in built go down with their blocks (lowerColumn), so the floor reads them where they are now.
            lowerColumn(level, chunk, built, x, z, root, top, k, m, s);
            moved.put(col, root, k, top);
            if (floored && !floored(level, x, z, slabs != null, m)) {
                floorColumn(level, built, x, z, ox, oz, seed, scale, turn, slabs, lay, rng, m);
            }
        }
        carry(level, cx, cz, moved);
        return still.toIntArray();
    }

    /**
     * Whether a column wears the sunken floor's cover already (its ground tuff, hot crust, lava or the magma under a
     * vent's lava): a column the floor was laid on before it was held only because of a mine under it. On the broken
     * floor ({@code rubble}) a crack's gravel and cobbled deepslate are the floor's too; on the smooth floor they are not
     * (natural gravel there is ground the floor has not been laid on).
     */
    private static boolean floored(ServerLevel level, int x, int z, boolean rubble, BlockPos.MutableBlockPos m) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        for (int y = top; y > top - 8; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.is(Blocks.LAVA)) return true;
            if (cover(s)) continue;
            return flooredBy(s, rubble);
        }
        return false;
    }

    /** The blocks the sunken floor lays as its ground ({@link #floorColumn}), with a crack's rubble if {@code rubble}. */
    private static boolean flooredBy(BlockState s, boolean rubble) {
        return s.is(Blocks.TUFF) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.LAVA)
                || rubble && (s.is(Blocks.GRAVEL) || s.is(Blocks.COBBLED_DEEPSLATE))
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get());
    }

    // === Pillars left standing by an older jar ========================================================================

    /** The least a column must stand over its neighbours to be a pillar left standing, blocks; and the least sinking. */
    static final int PILLAR_LEAST = 3, PILLAR_SUNK = 4;
    /** A column standing this far over the floor's depth above its neighbours is not one the collapse left: a spire. */
    static final int PILLAR_MOST = DEPTH + 16;
    /**
     * Of a column's eight neighbours, how many at the least wear the sunken floor's cover ({@link #floored}) for it to
     * be a pillar on that floor: the five lower ones round a pillar, or round each of two side by side.
     */
    static final int PILLAR_FLOORED = 5;
    /**
     * How far over the floor's sinking there a column whose own top wears the floor's cover may stand and still be a
     * pillar, blocks. A pillar the older jar held stood where the ground was before, the floor sunk round it, so it
     * stands about as far over its neighbours as the floor sank, give or take the ground's own lie; a crag or a cliff's
     * corner that went down with the floor stands as high as it happens to.
     */
    static final int PILLAR_SLACK = 8;

    /**
     * How far a column stands over the median of its eight neighbours' ground, if it is a pillar the collapse left
     * standing ({@code /geology yellowstone fixpillars}): at least seven tenths of how far the floor sank there
     * ({@code sunk}), and never less than {@link #PILLAR_LEAST}, with at least {@link #PILLAR_FLOORED} of its
     * neighbours floored; 0 if it is not one, or a ground round it is not known ({@code Integer.MIN_VALUE}). Its own top
     * may be the floor's cover too: the floor was laid over the pillars of the older jar as over the rest (held by a
     * torch deep down, the floor's laying never came to the mark). Such a one stands no more than {@link #PILLAR_SLACK}
     * over the floor's sinking ({@code sunk}), one with a top of its own (grass, rock) up to {@link #PILLAR_MOST}. Two
     * pillars side by side are each still found (the median is of the eight: five of them lower); a block of three by
     * three is found from its corners inwards, a round at a time.
     *
     * @param grid    ground heights, {@code w} a row, the column at {@code i, j} with a ring of neighbours round it
     * @param floored whether each of them wears the floor's cover (null: all do)
     */
    static int pillarDrop(int[] grid, boolean[] floored, int w, int i, int j, int sunk) {
        if (sunk < PILLAR_SUNK) return 0;
        int g = grid[i * w + j];
        if (g == Integer.MIN_VALUE) return 0;
        int[] n = new int[8];
        int c = 0, covered = 0;
        for (int di = -1; di <= 1; di++) {
            for (int dj = -1; dj <= 1; dj++) {
                if (di == 0 && dj == 0) continue;
                int at = (i + di) * w + j + dj;
                int v = grid[at];
                if (v == Integer.MIN_VALUE) return 0;
                n[c++] = v;
                if (floored == null || floored[at]) covered++;
            }
        }
        if (covered < PILLAR_FLOORED) return 0;
        java.util.Arrays.sort(n);
        int rise = g - Math.floorDiv(n[3] + n[4], 2);
        boolean capped = floored == null || floored[i * w + j];
        if (rise > (capped ? sunk + PILLAR_SLACK : PILLAR_MOST)) return 0;
        return rise >= Math.max(PILLAR_LEAST, Math.ceil(0.7 * sunk)) ? rise : 0;
    }

    /** A ground height with {@code sink} added back, an unknown one ({@code Integer.MIN_VALUE}) left as it is. */
    static int before(int ground, int sink) {
        return ground == Integer.MIN_VALUE ? ground : ground + sink;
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
     * pillar over the floored ground round it ({@link #pillarDrop}), and not held by a player's build standing over
     * its ground ({@link #rootFor}: a mine or a cellar in it goes down with it), let down to its neighbours' median
     * ground the way a jolt lets it down, and floored. Reads the ground of the chunks round it (loaded) for its edge
     * columns.
     *
     * <p>Until round 260 a column whose top wore the floor's cover was left as a crag that went down with the rest; but
     * the floor was laid over the older jar's pillars too, and those stood on.</p>
     *
     * @return {columns let down, columns left standing on a player's build}
     */
    static int[] fixPillars(ServerLevel level, int cx, int cz, double ox, double oz, long seed, double scale, double turn,
                            CalderaSlabs slabs) {
        CalderaSlabs.Spot spot = new CalderaSlabs.Spot(), lay = new CalderaSlabs.Spot();
        final int w = 18;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), s = new BlockPos.MutableBlockPos();
        int[] grid = new int[w * w];
        boolean[] laid = new boolean[w * w];
        // On the broken floor each column is read as it stood before the collapse, its own slab's sinking added back
        // (unknown ground stays unknown): a slab's corner standing over a deeper slab or a crack is then level with
        // its neighbours, and only a column the collapse left standing rises over them, by its own sinking.
        int[] back = new int[w * w];
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < w; j++) {
                int x = cx * 16 - 1 + i, z = cz * 16 - 1 + j;
                if (slabs != null) {
                    double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
                    back[i * w + j] = sunk(ring, JOLTS, rough(x, z), ring >= 1 ? null : slabs.at(x + 0.5 - ox, z + 0.5 - oz, spot));
                }
                grid[i * w + j] = before(surface(level, x, z, m), back[i * w + j]);
                laid[i * w + j] = floored(level, x, z, slabs != null, m);
            }
        }
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
        net.minecraft.util.RandomSource rng = level.getRandom();
        int floor = level.getMinBuildHeight() + 2, deepest = level.getMinBuildHeight() + OVER_BEDROCK;
        Moved moved = new Moved();
        int[][] marks = columns(built, cx, cz);
        int lowered = 0, held = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double ring = inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn);
                if (ring >= 0.96) continue;
                int i = dx + 1, j = dz + 1;
                CalderaSlabs.Spot at = slabs == null ? null : slabs.at(x + 0.5 - ox, z + 0.5 - oz, spot);
                int k = pillarDrop(grid, laid, w, i, j, sunk(ring, JOLTS, rough(x, z), at));
                if (k <= 0) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                int root = rootOf(level, built, marks[dx << 4 | dz], x, z, Math.max(floor, top - reach(k)), deepest, top, k, s);
                if (root == HELD) {
                    held++;
                    continue;
                }
                // The marks in built go down with their blocks (lowerColumn), so the floor reads them where they are now.
                lowerColumn(level, chunk, built, x, z, root, top, k, m, s);
                moved.put(dx << 4 | dz, root, k, top);
                floorColumn(level, built, x, z, ox, oz, seed, scale, turn, slabs, lay, rng, m);
                grid[i * w + j] = before(surface(level, x, z, m), back[i * w + j]);
                laid[i * w + j] = floored(level, x, z, slabs != null, m);
                lowered++;
            }
        }
        carry(level, cx, cz, moved);
        return new int[]{lowered, held};
    }
}
