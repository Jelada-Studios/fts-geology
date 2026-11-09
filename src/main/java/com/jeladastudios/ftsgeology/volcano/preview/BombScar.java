package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.block.CoolingCrustBlock;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.quake.QuakePlanner;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a volcanic bomb of the caldera's eruption leaves where it strikes loaded ground (calderaBombScars): a crater
 * blown out of the ground, a low rim of what it threw out, the ground round it scorched and what grows there alight,
 * and in the middle the bomb itself, a rough ball of rock half sunk in the crater's floor. A big one is blocks across;
 * its skin is still glowing (cooling_lava_crust, which goes dark and hard in its own time) and its inside is the
 * eruption's own rock: rhyolite with glassy obsidian in it, for a caldera's magma is rhyolite.
 *
 * <p>Sizes, by the bomb's own size s (0.15 to 1): a crater 2 + 8s blocks across its radius, its depth about half
 * that; a scorched ring out to two to six blocks past it; a ball of radius 0 to 3 (a single block for the smallest,
 * which are most of them). A bomb that strikes water leaves its ball on the bed and its pit full of the water; one
 * that strikes lava is lost in it.</p>
 *
 * <p>The work is queued and done a little each tick ({@link #WRITES_PER_TICK} blocks at most), so a heavy fall on
 * the ground round a player never stalls the server. What the crater takes leaves what players built, block
 * entities, machinery and bedrock alone; what was built is brought down before by the bomb's own blow
 * (CalderaPreview.wreck). The scars stay: each is kept (bomb_scars) for the ground to heal one day.</p>
 */
public final class BombScar {

    private BombScar() {}

    /** The most blocks the queued craters change in a tick, all of them together. */
    static final int WRITES_PER_TICK = 1500;

    /** A bomb's marks, worked out from its size alone. */
    public record Shape(int crater, double depth, int burn, int core) {
        public static Shape of(double size) {
            double s = Math.max(0, Math.min(1, size));
            int crater = (int) Math.round(2 + 8 * s);
            double depth = crater * (0.45 + 0.15 * s);
            int burn = (int) Math.round(crater + 2 + 4 * s);
            int core = s < 0.30 ? 0 : s < 0.55 ? 1 : s < 0.80 ? 2 : 3;
            return new Shape(crater, depth, burn, core);
        }

        /** The crater's floor under the ground at a distance r from its middle, blocks (0 past its rim). */
        public double floorAt(double r) {
            return r >= crater ? 0 : depth * Math.cos(r / crater * Math.PI / 2);
        }

        /** The chance a column at a distance r is scorched: all of the crater, thinning out to the ring's edge. */
        public double scorchAt(double r) {
            if (r <= crater) return 1;
            if (r > burn) return 0;
            return 1 - (r - crater) / (burn - crater + 1.0);
        }
    }

    /** A noise of -1 to 1 for a cell, from a hash: the same ball for the same bomb. */
    static double noise(long seed, int dx, int dy, int dz) {
        long h = seed ^ (dx * 0x9E3779B97F4A7C15L) ^ (dy * 0xC2B2AE3D27D4EB4FL) ^ (dz * 0x165667B19E3779F9L);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return ((h >>> 11) * 0x1.0p-53) * 2 - 1;
    }

    /** Whether a cell is part of a ball of radius c: rough, never round, and at least its middle block. */
    public static boolean inBall(int c, int dx, int dy, int dz, long seed) {
        if (dx == 0 && dy == 0 && dz == 0) return true;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return d + 0.35 * noise(seed, dx, dy, dz) <= c + 0.45;
    }

    /** Whether a cell of a ball of radius c is its skin (the crust that still glows) rather than its inside. */
    public static boolean skin(int c, int dx, int dy, int dz) {
        return Math.sqrt(dx * dx + dy * dy + dz * dz) >= c - 0.5;
    }

    private static final class Job {
        final BlockPos landing;
        final Shape shape;
        final long seed;
        final int[] columns;
        int next;
        boolean ballDone;
        final Map<Long, LongSet> placed = new HashMap<>();
        final Map<Long, List<BoundingBox>> pieces = new HashMap<>();

        Job(BlockPos landing, Shape shape, long seed) {
            this.landing = landing;
            this.shape = shape;
            this.seed = seed;
            int b = shape.burn();
            int[] cols = new int[(2 * b + 1) * (2 * b + 1)];
            int n = 0;
            for (int dx = -b; dx <= b; dx++) {
                for (int dz = -b; dz <= b; dz++) {
                    if (dx * dx + dz * dz <= b * b) cols[n++] = (dx + 64) << 8 | (dz + 64);
                }
            }
            this.columns = java.util.Arrays.copyOf(cols, n);
        }
    }

    private static final Map<ServerLevel, ArrayDeque<Job>> JOBS = new HashMap<>();

    /** A bomb has struck here (the column's ground); its marks are made over the next ticks. */
    public static void land(ServerLevel level, BlockPos landing, double size) {
        if (!GeyserConfig.CALDERA_BOMB_SCARS.get()) return;
        long seed = landing.asLong() * 0x2545F4914F6CDD1DL ^ level.getGameTime();
        Shape shape = Shape.of(size);
        JOBS.computeIfAbsent(level, k -> new ArrayDeque<>()).add(new Job(landing, shape, seed));
        Store.of(level).add(landing, shape);
    }

    /** Works the queued craters, a few each tick. */
    public static void tick(ServerLevel level) {
        ArrayDeque<Job> jobs = JOBS.get(level);
        if (jobs == null || jobs.isEmpty()) return;
        int budget = WRITES_PER_TICK;
        boolean fires = GeyserConfig.ERUPTIONS_START_FIRES.get();
        CalderaFallout.Razes razes = CalderaFallout.razes();
        RandomSource rng = level.getRandom();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        while (budget > 0 && !jobs.isEmpty()) {
            Job job = jobs.peek();
            while (budget > 0 && job.next < job.columns.length) {
                int packed = job.columns[job.next++];
                budget -= column(level, job, (packed >> 8) - 64, (packed & 0xFF) - 64, fires, razes, rng, m);
            }
            if (budget <= 0) return;
            if (!job.ballDone) {
                job.ballDone = true;
                budget -= ball(level, job, m);
            }
            jobs.poll();
        }
    }

    /** Clears what is queued, for a level that goes. */
    public static void forget(ServerLevel level) {
        JOBS.remove(level);
    }

    /** Whether the crater may take this block: not what players built, a block entity, machinery or bedrock. */
    private static boolean takes(ServerLevel level, BlockState s, BlockPos p, LongSet own) {
        return !s.isAir() && !s.hasBlockEntity() && s.getDestroySpeed(level, p) >= 0 && !s.is(Blocks.BEDROCK)
                && !QuakePlanner.machinery(s) && !own.contains(p.asLong());
    }

    private static LongSet own(ServerLevel level, Job job, int x, int z) {
        long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
        return job.placed.computeIfAbsent(key, k -> PlayerBuilt.inChunk(level, x >> 4, z >> 4));
    }

    /** One column's share: the crater's bowl, the rim, the scorch. Returns the blocks it changed. */
    private static int column(ServerLevel level, Job job, int dx, int dz, boolean fires, CalderaFallout.Razes razes,
                              RandomSource rng, BlockPos.MutableBlockPos m) {
        int x = job.landing.getX() + dx, z = job.landing.getZ() + dz;
        if (!level.hasChunk(x >> 4, z >> 4)) return 1;
        Shape sh = job.shape;
        double r = Math.sqrt(dx * dx + dz * dz);
        LongSet own = own(level, job, x, z);
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        BlockState topState = level.getBlockState(m.set(x, top, z));
        boolean lava = topState.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
        if (lava) return 1;
        boolean wet = topState.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
        int writes = 1;
        if (r < sh.crater()) {
            int ground = (wet ? level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z)
                    : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)) - 1;
            // In water the pit is half as deep and fills with the water itself.
            double floor = sh.floorAt(r) * (wet ? 0.5 : 1) + 0.75 * noise(job.seed, dx, 0, dz);
            int lowest = ground - (int) Math.floor(floor) + 1;
            int highest = wet ? ground : ground + sh.crater() / 3;
            BlockState fill = wet ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
            for (int y = lowest; y <= highest; y++) {
                BlockState s = level.getBlockState(m.set(x, y, z));
                if (!s.getFluidState().isEmpty() || !takes(level, s, m, own)) continue;
                level.setBlock(m, fill, Block.UPDATE_CLIENTS);
                writes++;
            }
        } else if (!wet && r <= sh.crater() * 1.25 + 0.5) {
            // The rim: what the bomb threw out, a block of it or a few layers of ash on the ground round the crater.
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockState under = level.getBlockState(m.set(x, ground - 1, z));
            if (under.isCollisionShapeFullBlock(level, m) && level.getBlockState(m.set(x, ground, z)).canBeReplaced()) {
                double pick = noise(job.seed, dx, 7, dz);
                if (pick < -0.2) level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
                else if (pick < 0.15) level.setBlock(m, Blocks.GRAVEL.defaultBlockState(), Block.UPDATE_CLIENTS);
                else VolcanoEruption.layAsh(level, x, ground - 1, z, 1 + (int) ((pick + 1) * 1.5));
                writes++;
            }
        }
        if (!wet && rng.nextDouble() < sh.scorchAt(r)) {
            long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
            List<BoundingBox> boxes = job.pieces.computeIfAbsent(key, k -> com.jeladastudios.ftsgeology.quake.ShakingDamage
                    .structureBoxes(level, level.getChunk(x >> 4, z >> 4), level.getMinBuildHeight()));
            CalderaFallout.burn(level, x, z, own, boxes, razes, fires, rng, m);
            writes += 2;
        }
        return writes;
    }

    /** The bomb itself, half sunk in the deepest of its crater's floor. Returns the blocks it set. */
    private static int ball(ServerLevel level, Job job, BlockPos.MutableBlockPos m) {
        int x = job.landing.getX(), z = job.landing.getZ();
        if (!level.hasChunk(x >> 4, z >> 4)) return 1;
        BlockState topState = level.getBlockState(m.set(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z));
        if (topState.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return 1;
        boolean wet = topState.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
        int floor = (wet ? level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z)
                : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)) - 1;
        int c = job.shape.core();
        // Its middle a block over the floor: a small one sits on it, a big one is sunk in it to about half its height.
        int cy = floor + 1;
        BlockState crust = ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState().setValue(CoolingCrustBlock.AGES, true);
        int writes = 0;
        for (int dx = -c - 1; dx <= c + 1; dx++) {
            for (int dy = -c - 1; dy <= c + 1; dy++) {
                for (int dz = -c - 1; dz <= c + 1; dz++) {
                    if (!inBall(c, dx, dy, dz, job.seed)) continue;
                    m.set(x + dx, cy + dy, z + dz);
                    if (!level.hasChunkAt(m)) continue;
                    BlockState s = level.getBlockState(m);
                    boolean open = s.isAir() || s.canBeReplaced() || s.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
                    if (!open && !takes(level, s, m, own(level, job, m.getX(), m.getZ()))) continue;
                    BlockState rock;
                    if (skin(c, dx, dy, dz)) rock = crust;
                    else rock = TfcCompat.translate(level, m, noise(job.seed, dx, dy + 31, dz) < -0.55
                            ? Blocks.OBSIDIAN.defaultBlockState() : ModBlocks.RHYOLITE.get().defaultBlockState());
                    level.setBlock(m, rock, Block.UPDATE_ALL);
                    writes++;
                }
            }
        }
        return Math.max(1, writes);
    }

    /** The scars, kept with the world: where bombs struck and how big, for the ground to heal one day. */
    static final class Store extends SavedData {
        /** The most scars kept; the oldest go first. */
        static final int MOST = 4096;
        final ArrayDeque<int[]> scars = new ArrayDeque<>();

        static Store of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_bomb_scars");
        }

        void add(BlockPos p, Shape shape) {
            if (scars.size() >= MOST) scars.poll();
            scars.add(new int[]{p.getX(), p.getY(), p.getZ(), shape.crater(), shape.core()});
            setDirty();
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            int[] all = tag.getIntArray("Scars");
            for (int i = 0; i + 4 < all.length; i += 5) {
                s.scars.add(new int[]{all[i], all[i + 1], all[i + 2], all[i + 3], all[i + 4]});
            }
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            int[] all = new int[scars.size() * 5];
            int i = 0;
            for (int[] s : scars) {
                System.arraycopy(s, 0, all, i, 5);
                i += 5;
            }
            tag.putIntArray("Scars", all);
            return tag;
        }
    }
}
