package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Map;

/**
 * What the caldera preview's ash and its pyroclastic current do to the ground round the players, a little each tick.
 *
 * <p><b>Ash fall.</b> Under the umbrella, ash settles out: the mod's own volcanic ash, layer by layer, deeper the nearer
 * the vent (a block and more within a couple of kilometres over the half hour, a layer or two at the umbrella's
 * edge), on the ground and on roofs, which may give way under it as under any eruption's ash (AshLoad).</p>
 *
 * <p><b>The current.</b> Column by column as its front reaches them: where its wall touches, what grows catches fire
 * (leaves and crowns burn, plants go up, grass is scorched); some way behind the wall the fires are out, the trees
 * mostly gone, and a bed of hot ash a few layers deep is laid over it. Anything alive inside the current is set alight and badly hurt: nothing survives one. What
 * players built is not touched by the sweep, though a fire it starts may reach it.</p>
 */
public final class CalderaFallout {

    /** Columns an ash sample looks at round each player each tick, and how far from the player. */
    private static final int ASH_SAMPLES = 30, ASH_RANGE = 160;
    /** Chunks the current is swept over in a tick, at most. */
    private static final int CHUNKS_PER_TICK = 2;
    /** The current's height over the ground, blocks: inside it nothing lives. */
    private static final double CURRENT_HEIGHT = 220;

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    private static final class State {
        /**
         * Columns already burnt (the first 256 bits of a chunk) and already bedded in ash (the next 256), per chunk.
         */
        final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet> swept =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        /** Chunks the current is over and not yet all swept, worked round in turn. */
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        final LongSet queued = new LongOpenHashSet();
    }

    /**
     * How far inside the current's ellipse the ground burns, and how far it is bedded in ash. It burns where the wall
     * the clients see touches it (its rim slopes off from about 0.82 of the way out to the ellipse), and the ash
     * settles some way behind, once the wall has gone by: the cloud first, the fire with it, the ash after.
     */
    public static final double BURN = 0.97, BEHIND = 0.75;
    /** Bits of a chunk's swept set: its 256 columns burnt, then its 256 columns bedded in ash. */
    private static final int ALL = 512, ASHED = 256;

    private CalderaFallout() {}

    static void forget(CalderaPreviewPacket scene) {
        STATES.remove(scene);
    }

    /**
     * Ash per sample at a distance from the umbrella's middle, 0 to 1: one near the vent, falling off to a tenth at the
     * umbrella's edge, none past it.
     */
    public static double ashRate(double distance, double umbrella) {
        if (umbrella <= 0 || distance >= umbrella) return 0;
        return 0.1 + 0.9 * Math.exp(-distance / 1_800);
    }

    /** Where a point stands in the current's ellipse: under 1 inside it. */
    public static double inCurrent(double dx, double dz, double front) {
        if (front <= 0) return Double.MAX_VALUE;
        double ax = CalderaTimeline.FRONT_X * front, az = CalderaTimeline.FRONT_Z * front;
        return Math.sqrt(dx * dx / (ax * ax) + dz * dz / (az * az));
    }

    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        double age = level.getGameTime() - scene.startTick();
        CalderaTimeline.Frame frame = CalderaTimeline.at(age);
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        RandomSource rng = level.getRandom();
        State state = STATES.computeIfAbsent(scene, s -> new State());

        // Ash under the umbrella, its middle carried downwind as the clients draw it.
        double umbrella = CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella();
        if (umbrella > 0 && GeyserConfig.VOLCANIC_ASHFALL.get()) {
            double[] middle = AshSky.umbrellaMiddle(ox, oz, scene.windX(), scene.windZ(), age);
            double ux = middle[0], uz = middle[1];
            for (ServerPlayer player : level.players()) {
                for (int k = 0; k < ASH_SAMPLES; k++) {
                    int x = player.blockPosition().getX() + rng.nextInt(ASH_RANGE * 2 + 1) - ASH_RANGE;
                    int z = player.blockPosition().getZ() + rng.nextInt(ASH_RANGE * 2 + 1) - ASH_RANGE;
                    double rate = ashRate(Math.hypot(x - ux, z - uz), umbrella);
                    if (rate <= 0 || rng.nextDouble() > rate) continue;
                    if (!level.hasChunk(x >> 4, z >> 4) || TerrainProbe.hasFluidAbove(level, x, z)) continue;
                    int g = TerrainProbe.groundY(level, x, z);
                    if (g == Integer.MIN_VALUE) continue;
                    VolcanoEruption.layAsh(level, x, g, z, 1);
                    CalderaAftermath.mark(level, scene, x >> 4, z >> 4, CalderaAftermath.ASH);
                }
            }
        }

        // The current: chunks round the players its front has reached.
        if (frame.front() <= 0 || frame.currentLeft() <= 0) return;
        boolean builds = GeyserConfig.CALDERA_SHOCK_BREAKS_BUILDS.get();
        int view = Math.min(12, level.getServer().getPlayerList().getViewDistance());
        for (ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    // The chunk's nearest corner to the vent behind the wall.
                    double nx = Math.max(cx * 16 - ox, Math.min(0, cx * 16 + 15 - ox));
                    double nz = Math.max(cz * 16 - oz, Math.min(0, cz * 16 + 15 - oz));
                    if (inCurrent(nx, nz, frame.front()) > BURN) continue;
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    java.util.BitSet done = state.swept.get(key);
                    if (done != null && done.cardinality() == ALL) continue;
                    if (state.queued.add(key)) state.queue.enqueue(key);
                }
            }
            // Whoever is inside it now.
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(view * 16))) {
                if (inCurrent(e.getX() - ox, e.getZ() - oz, frame.front()) > BURN) continue;
                int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, e.getBlockX(), e.getBlockZ());
                if (e.getY() > g + CURRENT_HEIGHT * frame.currentLeft()) continue;
                // Six hundred degrees of ash and gas: nothing caught in it lives.
                e.setSecondsOnFire(15);
                if (level.getGameTime() % 5 == 0) e.hurt(e.damageSources().inFire(), 10f);
            }
        }
        // A few chunks in turn: each its columns now behind the wall; one not finished goes round again.
        int turns = Math.min(state.queue.size(), CHUNKS_PER_TICK);
        for (int n = 0; n < turns; n++) {
            long key = state.queue.dequeueLong();
            int cx = (int) (key >> 32), cz = (int) key;
            // Not loaded, or (kept with the world) swept whole before a restart.
            if (!level.hasChunk(cx, cz) || CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.CURRENT)) {
                state.queued.remove(key);
                continue;
            }
            java.util.BitSet done = state.swept.computeIfAbsent(key, k -> new java.util.BitSet(ALL));
            sweep(level, cx, cz, ox, oz, frame.front(), done, builds, rng);
            if (done.cardinality() == ALL) CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.CURRENT);
            if (done.cardinality() < ALL && inCurrent(cx * 16 + 8 - ox, cz * 16 + 8 - oz, frame.front()) < 1.6) {
                state.queue.enqueue(key);
            } else {
                state.queued.remove(key);
            }
        }
    }

    /** A whole chunk as the current left it at its fullest reach: for land loaded after the eruption (CalderaAftermath). */
    static void sweepAll(ServerLevel level, int cx, int cz, double ox, double oz, double front, RandomSource rng) {
        sweepRest(level, cx, cz, ox, oz, front, null, rng);
    }

    /** The same, past the columns already swept while the eruption ran ({@code swept}, or none). */
    static void sweepRest(ServerLevel level, int cx, int cz, double ox, double oz, double front, java.util.BitSet swept,
                          RandomSource rng) {
        sweep(level, cx, cz, ox, oz, front, swept != null ? swept : new java.util.BitSet(ALL),
                GeyserConfig.CALDERA_SHOCK_BREAKS_BUILDS.get(), rng);
    }

    /** As the eruption ends: the chunks the current had swept only some columns of, with those columns. */
    static it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet> partly(CalderaPreviewPacket scene) {
        State state = STATES.get(scene);
        var out = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet>();
        if (state == null) return out;
        for (var e : state.swept.long2ObjectEntrySet()) {
            if (e.getValue().cardinality() < ALL) out.put(e.getLongKey(), e.getValue());
        }
        return out;
    }

    /**
     * The columns of a chunk the current has reached. Where its wall touches ({@link #BURN}) what grows catches fire:
     * leaves and the crowns of trees burn, plants go up, grass is scorched. Once the wall has gone by ({@link #BEHIND})
     * the fires are out under it and the ground is bedded in hot ash, the trees mostly gone, a few stumps left. What
     * players built catches fire where the wall touches it, with calderaShockBreaksBuilds; otherwise it is left alone.
     */
    private static void sweep(ServerLevel level, int cx, int cz, double ox, double oz, double front, java.util.BitSet done,
                              boolean builds, RandomSource rng) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        boolean fires = GeyserConfig.ERUPTIONS_START_FIRES.get();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int bit = dx * 16 + dz;
                if (done.get(bit) && done.get(ASHED + bit)) continue;
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double e = inCurrent(x + 0.5 - ox, z + 0.5 - oz, front);
                if (e > BURN) continue;
                if (!done.get(bit)) {
                    done.set(bit);
                    burn(level, x, z, built, builds, fires, rng, m);
                }
                if (e <= BEHIND && !done.get(ASHED + bit)) {
                    done.set(ASHED + bit);
                    bury(level, x, z, ox, oz, built, rng, m);
                }
            }
        }
    }

    /** The wall's touch on a column: what grows on it set alight (or gone, with eruptionsStartFires off). */
    private static void burn(ServerLevel level, int x, int z, LongSet built, boolean builds, boolean fires, RandomSource rng,
                             BlockPos.MutableBlockPos m) {
        BlockState fire = Blocks.FIRE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        for (int y = top; y > top - 40 && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (built.contains(m.asLong())) {
                if (builds && fires && s.isFlammable(level, m, net.minecraft.core.Direction.UP)
                        && level.getBlockState(m.above()).isAir()) {
                    level.setBlock(m.above(), fire, Block.UPDATE_ALL);
                }
                return;
            }
            if (s.is(BlockTags.LEAVES)) {
                level.setBlock(m, fires && rng.nextFloat() < 0.55f ? fire : air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (TerrainProbe.isTreePart(s)) {
                // The trunk stands and burns: flames on it where the crown was.
                if (fires && rng.nextFloat() < 0.3f && level.getBlockState(m.above()).isAir()) {
                    level.setBlock(m.above(), fire, Block.UPDATE_CLIENTS);
                }
                continue;
            }
            if (!s.getFluidState().isEmpty()) return;
            if (s.canBeReplaced()) {
                level.setBlock(m, fires && rng.nextFloat() < 0.3f && s.isFlammable(level, m, net.minecraft.core.Direction.UP)
                        ? fire : air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM)) {
                level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            return;
        }
    }

    /**
     * The ground once the wall has gone by: the fires on it out, what is left of the trees down but for a stump here
     * and there, and a bed of ash, thicker nearer the vent.
     */
    private static void bury(ServerLevel level, int x, int z, double ox, double oz, LongSet built, RandomSource rng,
                             BlockPos.MutableBlockPos m) {
        BlockState air = Blocks.AIR.defaultBlockState();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int ground = Integer.MIN_VALUE;
        for (int y = top; y > top - 40 && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (built.contains(m.asLong())) return;
            if (s.is(BlockTags.LEAVES)) {
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (TerrainProbe.isTreePart(s)) {
                BlockState below = level.getBlockState(m.below());
                boolean base = !below.isAir() && !TerrainProbe.isTreePart(below) && below.getFluidState().isEmpty();
                if (base && rng.nextFloat() < 0.12f) {
                    ground = y;
                    break;
                }
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (!s.getFluidState().isEmpty()) return;
            if (s.canBeReplaced()) {
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM)) {
                level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            ground = y;
            break;
        }
        if (ground == Integer.MIN_VALUE) return;
        double d = Math.hypot(x - ox, z - oz);
        int layers = 1 + (int) Math.round(4 * Math.exp(-d / 1_500)) + (rng.nextInt(3) == 0 ? 1 : 0);
        VolcanoEruption.layAsh(level, x, ground, z, layers);
    }
}
