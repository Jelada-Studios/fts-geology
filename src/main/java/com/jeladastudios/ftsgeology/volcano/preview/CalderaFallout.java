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
 * mostly gone, and a bed of hot ash a few layers deep is laid over it. Anything alive inside the current is set alight
 * and badly hurt: nothing survives one. What was built in its way burns and is knocked down to rubble, players' builds
 * too unless calderaCurrentRazes says otherwise (see {@link #sweep}).</p>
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
        return inCurrent(dx, dz, front, 0);
    }

    /**
     * Whether any column of a chunk may lie where the current's wall touches ({@link #BURN}): the value at the chunk's
     * middle less the most it changes over half a chunk's diagonal (as CalderaCollapse.reaches), right for a turned
     * ellipse, where a chunk's nearest corner to the vent need not be its nearest point to the wall.
     */
    public static boolean reaches(int cx, int cz, double ox, double oz, double front, double turn) {
        if (front <= 0) return false;
        double mid = inCurrent(cx * 16 + 8 - ox, cz * 16 + 8 - oz, front, turn);
        return mid - 11.4 / (CalderaTimeline.FRONT_Z * front) <= BURN;
    }

    /**
     * The current as saved eruptions of the jars before round 229 had it: 4000 by 2000 blocks, not turned, its
     * aftermath out to where its ash settled ({@link #BEHIND}). Their land is left as their own rules marked it.
     */
    public static boolean legacyReaches(double nx, double nz, double front) {
        if (front <= 0) return false;
        double ax = 4_000 * front, az = 2_000 * front;
        return Math.sqrt(nx * nx / (ax * ax) + nz * nz / (az * az)) <= BEHIND;
    }

    /**
     * The same for a current turned by {@code turn} radians with its caldera (the scene's turn): its long way along the
     * caldera's long way, as the ring's (CalderaCollapse.inRing), the shader's current turned alike.
     */
    public static double inCurrent(double dx, double dz, double front, double turn) {
        if (front <= 0) return Double.MAX_VALUE;
        double c = Math.cos(turn), n = Math.sin(turn);
        double u = dx * c - dz * n, v = dx * n + dz * c;
        double ax = CalderaTimeline.FRONT_X * front, az = CalderaTimeline.FRONT_Z * front;
        return Math.sqrt(u * u / (ax * ax) + v * v / (az * az));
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

        // The current: chunks round the players its front has reached. Once it has settled, the chunks a player comes
        // to behind it are still swept as it left them (with nobody in it to burn).
        if (frame.front() <= 0) return;
        // The whole view round each player, so what is seen burning burns; its living things only nearer.
        int view = Math.min(32, level.getServer().getPlayerList().getViewDistance());
        for (ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    if (!reaches(cx, cz, ox, oz, frame.front(), scene.turn())) continue;
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    java.util.BitSet done = state.swept.get(key);
                    if (done != null && done.cardinality() == ALL) continue;
                    if (state.queued.add(key)) state.queue.enqueue(key);
                }
            }
            // Whoever is inside it now.
            if (frame.currentLeft() <= 0) continue;
            net.minecraft.world.damagesource.DamageSource current = new net.minecraft.world.damagesource.DamageSource(
                    level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                            .getHolderOrThrow(com.jeladastudios.ftsgeology.volcano.PyroclasticFlow.DAMAGE));
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(Math.min(12, view) * 16))) {
                if (inCurrent(e.getX() - ox, e.getZ() - oz, frame.front(), scene.turn()) > BURN) continue;
                int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, e.getBlockX(), e.getBlockZ());
                if (e.getY() > g + CURRENT_HEIGHT * frame.currentLeft()) continue;
                // It runs over the ground: what is in a cave under it is out of its way.
                if (e.getY() < g - 4) continue;
                // Six hundred degrees of ash and gas: nothing caught in it lives.
                e.setSecondsOnFire(15);
                com.jeladastudios.ftsgeology.volcano.AshCasts.caught(e);
                if (level.getGameTime() % 5 == 0) e.hurt(current, 10f);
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
            // What was living there when the wall came is dead, out past the players' near round too, or come to after
            // the current had settled: its creatures are waited for, as they are read in a little after the ground.
            if (!level.areEntitiesLoaded(key(cx, cz))) {
                state.queue.enqueue(key);
                continue;
            }
            java.util.BitSet done = state.swept.computeIfAbsent(key, k -> new java.util.BitSet(ALL));
            sweep(level, cx, cz, ox, oz, frame.front(), scene.turn(), done, rng);
            slay(level, cx, cz, ox, oz, frame.front(), scene.turn());
            if (done.cardinality() == ALL) CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.CURRENT);
            if (done.cardinality() < ALL && inCurrent(cx * 16 + 8 - ox, cz * 16 + 8 - oz, frame.front(), scene.turn()) < 1.6) {
                state.queue.enqueue(key);
            } else {
                state.queued.remove(key);
            }
        }
    }

    /**
     * A loaded chunk the current has gone past while it was not loaded (a player came to it later, after the wall, or
     * after the current had settled): what the wall would have done to it, now, before anything else is done to it.
     * The collapse calls it before letting a chunk down, so the floor does not sink under unburnt meadow. Uses the
     * live record of swept columns, so nothing is done twice.
     */
    static void catchUp(ServerLevel level, CalderaPreviewPacket scene, int cx, int cz, double ox, double oz, double front) {
        if (front <= 0 || CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.CURRENT)) return;
        State state = STATES.computeIfAbsent(scene, s -> new State());
        long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
        java.util.BitSet done = state.swept.computeIfAbsent(key, k -> new java.util.BitSet(ALL));
        sweep(level, cx, cz, ox, oz, front, scene.turn(), done, level.getRandom());
        if (done.cardinality() == ALL) CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.CURRENT);
    }

    private static long key(int cx, int cz) {
        return net.minecraft.world.level.ChunkPos.asLong(cx, cz);
    }

    /**
     * The creatures of a chunk the current went over while it was not loaded: they were there when it came, and nothing
     * caught in it lives. Those on the ground under it die of it now, as they would have then, and leave their casts
     * (AshCasts); what is down a cave under it, and players, who were not there, are left. Returns how many died.
     */
    static int slay(ServerLevel level, int cx, int cz, double ox, double oz, double front, double turn) {
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(cx * 16, level.getMinBuildHeight(), cz * 16,
                cx * 16 + 16, level.getMaxBuildHeight(), cz * 16 + 16);
        java.util.List<LivingEntity> caught = new java.util.ArrayList<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!e.isAlive() || e instanceof net.minecraft.world.entity.player.Player
                    || e instanceof net.minecraft.world.entity.decoration.ArmorStand) continue;
            if (inCurrent(e.getX() - ox, e.getZ() - oz, front, turn) > BURN) continue;
            int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, e.getBlockX(), e.getBlockZ());
            if (e.getY() > g + CURRENT_HEIGHT || e.getY() < g - 4) continue;
            caught.add(e);
        }
        if (caught.isEmpty()) return 0;
        net.minecraft.world.damagesource.DamageSource current = new net.minecraft.world.damagesource.DamageSource(
                level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                        .getHolderOrThrow(com.jeladastudios.ftsgeology.volcano.PyroclasticFlow.DAMAGE));
        int died = 0;
        for (LivingEntity e : caught) {
            com.jeladastudios.ftsgeology.volcano.AshCasts.caught(e);
            e.invulnerableTime = 0;
            e.hurt(current, Math.max(1000f, e.getMaxHealth() * 4));
            if (!e.isAlive()) died++;
        }
        return died;
    }

    /** A whole chunk as the current left it at its fullest reach: for land loaded after the eruption (CalderaAftermath). */
    static void sweepAll(ServerLevel level, int cx, int cz, double ox, double oz, double front, double turn, RandomSource rng) {
        sweepRest(level, cx, cz, ox, oz, front, turn, null, rng);
    }

    /** The same, past the columns already swept while the eruption ran ({@code swept}, or none). */
    static void sweepRest(ServerLevel level, int cx, int cz, double ox, double oz, double front, double turn,
                          java.util.BitSet swept, RandomSource rng) {
        sweep(level, cx, cz, ox, oz, front, turn, swept != null ? swept : new java.util.BitSet(ALL), rng);
        slay(level, cx, cz, ox, oz, front, turn);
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
     * The columns of a chunk the current has reached. Where its wall touches ({@link #BURN}) everything that burns
     * catches fire, down the whole column to the ground: leaves and the crowns of trees, plants, and the timber, roofs
     * and furnishings of what was built there (by calderaCurrentRazes). Once the wall has gone by ({@link #BEHIND}) the
     * fires are out under it: what burnt is gone, what was built and would not burn is down to rubble, the trees mostly
     * gone, and the ground is bedded in hot ash.
     */
    private static void sweep(ServerLevel level, int cx, int cz, double ox, double oz, double front, double turn,
                              java.util.BitSet done, RandomSource rng) {
        Razes razes = razes();
        LongSet placed = PlayerBuilt.inChunk(level, cx, cz);
        java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces = razes == Razes.NONE
                ? java.util.List.of()
                : com.jeladastudios.ftsgeology.quake.ShakingDamage.structureBoxes(level, level.getChunk(cx, cz),
                        level.getMinBuildHeight());
        boolean fires = GeyserConfig.ERUPTIONS_START_FIRES.get();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int bit = dx * 16 + dz;
                if (done.get(bit) && done.get(ASHED + bit)) continue;
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double e = inCurrent(x + 0.5 - ox, z + 0.5 - oz, front, turn);
                if (e > BURN) continue;
                if (!done.get(bit)) {
                    done.set(bit);
                    burn(level, x, z, placed, pieces, razes, fires, rng, m);
                }
                if (e <= BEHIND && !done.get(ASHED + bit)) {
                    done.set(ASHED + bit);
                    bury(level, x, z, ox, oz, placed, pieces, razes, rng, m);
                }
            }
        }
    }

    /** What the current takes of what was built (calderaCurrentRazes). */
    public enum Razes {
        /** Nothing built: it burns and buries the land round it only. */
        NONE,
        /** What the world built (villages and other structures, worked stone and timber), not what players placed. */
        STRUCTURES,
        /** Everything built, players' too. */
        ALL
    }

    static Razes razes() {
        return GeyserConfig.CALDERA_CURRENT_RAZES.get();
    }

    /** The deepest under a column's top the current reads for what it burns and razes, blocks. */
    private static final int COLUMN_DEPTH = 48;

    private static final LongSet EMPTY = new LongOpenHashSet();

    /**
     * Whether the current takes this block as something built: a structure's or worked stone and timber with
     * STRUCTURES and ALL, a player's only with ALL; inside a box an addon asked the quakes to leave alone
     * (QuakeShelters) too, which binds the quakes only. Never machinery.
     */
    static boolean takes(ServerLevel level, BlockState s, BlockPos p, LongSet placed,
                                 java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes) {
        if (razes == Razes.NONE) return false;
        boolean own = placed.contains(p.asLong());
        if (own && razes != Razes.ALL) return false;
        // Fire the wall set, and plants and the like (what a block can be put in place of): the land's, not a building,
        // unless a player placed it.
        if (s.is(Blocks.FIRE) || (!own && s.canBeReplaced())) return false;
        return com.jeladastudios.ftsgeology.quake.Collapse.built(level, s, p, own ? placed : EMPTY, pieces, false);
    }

    /** A player's block the current does not take: it shelters what is under it, as before. */
    private static boolean shields(BlockPos p, LongSet placed, Razes razes) {
        return razes != Razes.ALL && placed.contains(p.asLong());
    }

    /**
     * The wall's touch on a column, top to ground: what grows on it set alight (or gone, with eruptionsStartFires off),
     * and what was built of anything that burns set alight where it lies open to the air.
     */
    static void burn(ServerLevel level, int x, int z, LongSet placed,
                             java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                             boolean fires, RandomSource rng, BlockPos.MutableBlockPos m) {
        BlockState fire = Blocks.FIRE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        for (int y = top; y > top - COLUMN_DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (shields(m, placed, razes)) return;
            if (takes(level, s, m, placed, pieces, razes)) {
                if (fires && s.isFlammable(level, m, net.minecraft.core.Direction.UP) && rng.nextFloat() < 0.5f
                        && level.getBlockState(m.above()).isAir()) {
                    level.setBlock(m.above(), fire, Block.UPDATE_ALL);
                }
                continue;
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
     * The ground once the wall has gone by, top to ground: the fires on it out and what burnt gone; what was built and
     * would not burn knocked down by the current's weight (a density current of ash and gas running at hundreds of
     * kilometres an hour levels a town), a little rubble left at its foot; what is left of the trees down but for a
     * stump here and there; and a bed of ash, thicker nearer the vent.
     */
    private static void bury(ServerLevel level, int x, int z, double ox, double oz, LongSet placed,
                             java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                             RandomSource rng, BlockPos.MutableBlockPos m) {
        BlockState air = Blocks.AIR.defaultBlockState();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int ground = Integer.MIN_VALUE, rubble = 0, timber = 0;
        for (int y = top; y > top - COLUMN_DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (shields(m, placed, razes)) return;
            if (s.is(Blocks.FIRE)) {
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (takes(level, s, m, placed, pieces, razes)) {
                // Only what stood as a block of wall or floor leaves rubble: not a torch, a pane or a carpet.
                if (s.isCollisionShapeFullBlock(level, m)) {
                    if (s.isFlammable(level, m, net.minecraft.core.Direction.UP)) timber++;
                    else rubble++;
                }
                // A container breaks with what is in it (a chest's spill, a shulker box drops whole, as a quake's do);
                // the rest is gone, burnt or broken.
                if (s.hasBlockEntity()) level.destroyBlock(m, true);
                else level.setBlock(m, air, Block.UPDATE_CLIENTS);
                // No longer a player's block: the collapse must let the column down, the quakes not take its rubble
                // and ash for a building.
                if (placed.contains(m.asLong())) PlayerBuilt.unmark(level, m);
                RAZED.increment();
                continue;
            }
            if (s.is(BlockTags.LEAVES) || s.is(Blocks.FIRE)) {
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
        // What would not burn lies where it came down: a block of rubble for every few of a wall's, two at most.
        if (rubble > 0) {
            int heap = Math.min(2, (rubble + 2) / 4 + (rng.nextInt(3) == 0 ? 1 : 0));
            BlockPos.MutableBlockPos r = new BlockPos.MutableBlockPos();
            for (int k = 1; k <= heap; k++) {
                if (!level.getBlockState(r.set(x, ground + 1, z)).isAir()) break;
                level.setBlock(r, rng.nextInt(3) == 0 ? Blocks.GRAVEL.defaultBlockState()
                        : Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                ground++;
            }
        }
        double d = Math.hypot(x - ox, z - oz);
        int layers = 1 + (int) Math.round(4 * Math.exp(-d / 1_500)) + (rng.nextInt(3) == 0 ? 1 : 0) + charred(timber);
        VolcanoEruption.layAsh(level, x, ground, z, layers);
    }

    /**
     * Layers of charred timber and ash a razed column keeps over its ash bed: one for every four full blocks of wood
     * that burnt there, three at most. A timber house or a lookout tower leaves a low black heap, not bare ground.
     */
    static int charred(int timber) {
        return Math.min(3, Math.max(0, timber) / 4);
    }

    /** Blocks of what was built the current has taken, for the log. */
    static final java.util.concurrent.atomic.LongAdder RAZED = new java.util.concurrent.atomic.LongAdder();
}
