// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.block.CoolingCrustBlock;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.quake.QuakePlanner;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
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
 * the ground round a player never stalls the server, and only chunks loaded and whole are touched, never one still
 * loading. It goes chunk by chunk, and what lies past the edge of the loaded land is kept with the scars (how far each
 * chunk is with it) and done when that land is there, across a restart too: dug in the loaded chunks alone, a crater at
 * the edge was cut off along the chunk's line for good. The crater is cut from each column's own ground under its trees, and blows the trees in it away. It leaves
 * what players built, block entities, machinery and bedrock alone, and what the world built as calderaCurrentRazes
 * says; what may go is brought down before by the bomb's own blow (CalderaPreview.wreck). The ball sets no rock into a
 * room under a standing roof. Each scar is kept (bomb_scars), and in time the ground heals
 * (calderaBombScarHealDays): the scorched ring grows grass again first, in patches; the crater's floor and rim later;
 * last, grass and ferns come up in it. The hollow and the ball stay, as a real bomb crater's do for centuries.</p>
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

    /** One bomb's marks still owed to the land: the crater, chunk by chunk, and in each its share of the ball. */
    private static final class Job {
        final BlockPos landing;
        final double size;
        final Shape shape;
        final long seed, born;
        /** The chunks not finished yet, and how far each one is ({@link #columnsOf}'s next); the bomb's own first. */
        final it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap owed = new it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap();
        /** The ball's middle, worked out once the bomb's own chunk is dug; and whether it lies in water. */
        int ballY = NO_BALL;
        boolean ballWet;
        final Map<Long, LongSet> placed = new HashMap<>();
        final Map<Long, List<BoundingBox>> pieces = new HashMap<>();

        Job(BlockPos landing, double size, long seed, long born) {
            this.landing = landing;
            this.size = size;
            this.shape = Shape.of(size);
            this.seed = seed;
            this.born = born;
        }

        /** Forgets what was read of the land for it, so it is read anew when more of it comes. */
        void rest() {
            placed.clear();
            pieces.clear();
        }
    }

    /** A ball whose middle is not known yet. */
    private static final int NO_BALL = Integer.MIN_VALUE;

    /** The chunks a circle of radius r round a column touches, the column's own first. */
    static long[] chunksOf(int x, int z, int r) {
        it.unimi.dsi.fastutil.longs.LongArrayList out = new it.unimi.dsi.fastutil.longs.LongArrayList();
        out.add(net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4));
        for (int cx = (x - r) >> 4; cx <= (x + r) >> 4; cx++) {
            for (int cz = (z - r) >> 4; cz <= (z + r) >> 4; cz++) {
                if (cx == x >> 4 && cz == z >> 4) continue;
                int dx = Math.max(0, Math.max(cx * 16 - x, x - (cx * 16 + 15)));
                int dz = Math.max(0, Math.max(cz * 16 - z, z - (cz * 16 + 15)));
                if (dx * dx + dz * dz <= r * r) out.add(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
            }
        }
        return out.toLongArray();
    }

    /** The columns of a chunk, 0 to 255, then its share of the ball: how far a chunk of a scar is, and when it is done. */
    static final int COLUMNS = 256, WHOLE = 257;

    private static final Map<ServerLevel, ArrayDeque<Job>> JOBS = new HashMap<>();

    /** A bomb has struck here (the column's ground); its marks are made over the next ticks. */
    public static void land(ServerLevel level, BlockPos landing, double size) {
        if (!GeyserConfig.CALDERA_BOMB_SCARS.get()) return;
        long seed = landing.asLong() * 0x2545F4914F6CDD1DL ^ level.getGameTime();
        Job job = new Job(landing.immutable(), size, seed, level.getGameTime());
        for (long chunk : chunksOf(landing.getX(), landing.getZ(), job.shape.burn())) job.owed.put(chunk, 0);
        Store store = Store.of(level);
        store.add(landing, job.shape, level.getGameTime() / DAY);
        store.owe(job);
        JOBS.computeIfAbsent(level, k -> new ArrayDeque<>()).add(job);
    }

    /** Scars still owed to land not loaded that are looked at every {@link #REST_EVERY} ticks, in turn. */
    private static final int REST_EVERY = 10, REST_LOOKS = 64;

    /** How long after it fell a bomb still sets fires and glows, ticks: land that comes later finds it cold. */
    static final int HOT = 6000;

    /** Works the queued craters, a few each tick. */
    public static void tick(ServerLevel level) {
        heal(level);
        ArrayDeque<Job> jobs = JOBS.get(level);
        // What waits for its land: the parts past the edge of the loaded land, and all of them after a restart. Asked of
        // the land itself and never of a chunk's coming, which the game does not always tell (CalderaAftermath). Nothing
        // is loaded for it.
        if (level.getGameTime() % REST_EVERY == 0) {
            Store store = Store.of(level);
            if (!store.owed.isEmpty()) {
                store.letGo(level.getGameTime());
                for (int i = 0, looks = Math.min(REST_LOOKS, store.owed.size()); i < looks; i++) {
                    Job job = store.nextOwed();
                    if (due(level, job) == null) continue;
                    if (jobs == null) JOBS.put(level, jobs = new ArrayDeque<>());
                    if (!jobs.contains(job)) jobs.add(job);
                }
            }
        }
        if (jobs == null || jobs.isEmpty()) return;
        int budget = WRITES_PER_TICK;
        boolean fires = GeyserConfig.ERUPTIONS_START_FIRES.get();
        CalderaFallout.Razes razes = CalderaFallout.razes();
        RandomSource rng = level.getRandom();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Store store = Store.of(level);
        while (budget > 0 && !jobs.isEmpty()) {
            Job job = jobs.peek();
            Long chunk = due(level, job);
            if (chunk == null) {
                // The rest of it when its land is there.
                jobs.poll();
                job.rest();
                if (job.owed.isEmpty()) store.paid(job);
                continue;
            }
            store.setDirty();
            boolean hot = level.getGameTime() - job.born < HOT;
            int cx = net.minecraft.world.level.ChunkPos.getX(chunk), cz = net.minecraft.world.level.ChunkPos.getZ(chunk);
            int next = job.owed.get((long) chunk), burn = job.shape.burn();
            while (budget > 0 && next < COLUMNS) {
                int dx = cx * 16 + (next >> 4) - job.landing.getX(), dz = cz * 16 + (next & 15) - job.landing.getZ();
                next++;
                if (dx * dx + dz * dz <= burn * burn) budget -= column(level, job, dx, dz, fires && hot, razes, rng, m);
            }
            if (next == COLUMNS && budget > 0) {
                if (job.ballY == NO_BALL) settleBall(level, job, m);
                budget -= ball(level, job, cx, cz, hot, razes, m);
                next = WHOLE;
            }
            if (next == WHOLE) job.owed.remove((long) chunk);
            else job.owed.put((long) chunk, next);
        }
    }

    /** The next chunk of a scar that can be worked now, or null: the bomb's own before all others, for the ball's place. */
    private static Long due(ServerLevel level, Job job) {
        for (long chunk : job.owed.keySet()) {
            int cx = net.minecraft.world.level.ChunkPos.getX(chunk), cz = net.minecraft.world.level.ChunkPos.getZ(chunk);
            // The one look first that most of them fail.
            if (level.getChunkSource().getChunkNow(cx, cz) != null && CalderaAftermath.ringLoaded(level, cx, cz)) return chunk;
            if (job.ballY == NO_BALL) return null;
        }
        return null;
    }

    /** Ticks in an in-game day: the scars' ages are counted in the level's own game time, which /time set leaves alone. */
    static final long DAY = 24000L;
    /** Ticks between looks at the scars for healing. */
    static final int HEAL_EVERY = 100;
    /** Scars looked at in one pass, in turn round the whole list. */
    static final int HEAL_LOOKS = 16;
    /** The most columns the healing reads in one pass. */
    static final int HEAL_COLUMNS = 1200;

    /**
     * The healing stage a scar this many days old is due for, with heal days d: 0 none yet, 1 the scorched ring
     * greens in patches (after d days), 2 the rest of the ring with the crater's floor and rim (4d), 3 grass and ferns
     * in it (10d). 0 always when d is 0 or less: the scars never heal.
     */
    public static int stageDue(long ageDays, int d) {
        if (d <= 0 || ageDays < d) return 0;
        if (ageDays < 4L * d) return 1;
        if (ageDays < 10L * d) return 2;
        return 3;
    }

    /** The scorched ring's radius round a crater this wide: {@link Shape#of}'s, read back from the crater alone. */
    public static int burnFor(int crater) {
        double s = Math.max(0, Math.min(1, (crater - 2) / 8.0));
        return (int) Math.round(crater + 2 + 4 * s);
    }

    /**
     * The stage a column of a scar heals at: in the crater and on its rim (r within 1.25 craters) the second; in the
     * ring most columns the first and the rest the second, by the column's own noise pick (0 to 1), so the green comes
     * back in patches and not as a neat ring.
     */
    public static int stageOf(double r, int crater, double pick) {
        if (r < crater * 1.25 + 0.5) return 2;
        return pick < 0.7 ? 1 : 2;
    }

    /** A few scars a pass, each whose ground is loaded and whose next stage is due, healed a stage on. */
    private static void heal(ServerLevel level) {
        int days = GeyserConfig.CALDERA_BOMB_SCAR_HEAL_DAYS.get();
        if (days <= 0 || level.getGameTime() % HEAL_EVERY != 0) return;
        Store store = Store.of(level);
        if (store.scars.isEmpty()) return;
        long today = level.getGameTime() / DAY;
        int budget = HEAL_COLUMNS;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0, looks = Math.min(HEAL_LOOKS, store.scars.size()); i < looks && budget > 0; i++) {
            int[] sc = store.next();
            if (sc[5] == Store.UNKNOWN) {
                // Kept before its day was: counted from today.
                sc[5] = (int) today;
                store.setDirty();
            }
            int due = stageDue(today - sc[5], days);
            if (due <= sc[6]) continue;
            int burn = burnFor(sc[3]);
            // Not before all of it is there: the part past the loaded land would be scorched after the rest is green.
            if (store.owes(sc)) continue;
            if (!allLoaded(level, sc[0], sc[2], burn)) continue;
            int[] covered = {0};
            budget -= healScar(level, sc, burn, due, m, covered);
            // A stage before the last is done whatever lay covered (the next one goes over the same ground again); the
            // last waits for ground under snow or ash and is tried again on later passes until it is bare.
            if (due < 3 || covered[0] == 0) {
                sc[6] = due;
                store.setDirty();
            }
        }
    }

    /**
     * Whether every chunk a scar of this ring reaches is loaded and whole, with the land round it ({@link #loaded}'s
     * test): a scar heals all at once or not yet, none of its columns passed over.
     */
    private static boolean allLoaded(ServerLevel level, int x, int z, int burn) {
        for (int cx = (x - burn) >> 4; cx <= (x + burn) >> 4; cx++) {
            for (int cz = (z - burn) >> 4; cz <= (z + burn) >> 4; cz++) {
                if (!CalderaAftermath.ringLoaded(level, cx, cz)) return false;
            }
        }
        return true;
    }

    /**
     * One scar's columns up to a stage: the scorched coarse dirt and bare dirt open to the sky grow grass again where
     * the biome has rain; at the last stage a little grass and a fern or two on it. Rock, gravel, ash (it weathers away
     * on its own first), what players put there and what is under a roof stay. Returns the columns read.
     */
    private static int healScar(ServerLevel level, int[] sc, int burn, int stage, BlockPos.MutableBlockPos m, int[] covered) {
        int cx = sc[0], cz = sc[2], crater = sc[3];
        long seed = BlockPos.asLong(cx, sc[1], cz) * 0x9E3779B97F4A7C15L;
        Map<Long, LongSet> own = new HashMap<>();
        int read = 0;
        for (int dx = -burn; dx <= burn; dx++) {
            for (int dz = -burn; dz <= burn; dz++) {
                if (dx * dx + dz * dz > burn * burn) continue;
                read++;
                if (stage < stageOf(Math.sqrt(dx * dx + dz * dz), crater, (noise(seed, dx, 3, dz) + 1) / 2)) continue;
                int x = cx + dx, z = cz + dz;
                LevelChunk chunk = loaded(level, x, z);
                if (chunk == null) continue;
                LongSet placed = own.computeIfAbsent(net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4),
                        k -> PlayerBuilt.inChunk(level, x >> 4, z >> 4));
                // A chunk's own heightmap gives the top block itself (the level's gives the air over it).
                int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
                BlockState s = chunk.getBlockState(m.set(x, y, z));
                if (placed.contains(m.asLong())) continue;
                BlockPos above = m.above();
                BlockState over = level.getBlockState(above);
                // Under a layer of snow or ash: not yet, and the stage waits for it.
                if (over.is(Blocks.SNOW) || over.is(ModBlocks.VOLCANIC_ASH.get())
                        || s.is(ModBlocks.VOLCANIC_ASH.get())) {
                    covered[0]++;
                    continue;
                }
                if (!over.isAir()) continue;
                if (level.getBrightness(net.minecraft.world.level.LightLayer.SKY, above) < 8
                        || !level.getBiome(above).value().hasPrecipitation()) continue;
                if (s.is(Blocks.COARSE_DIRT) || s.is(Blocks.DIRT)) {
                    s = TfcCompat.translate(level, m, Blocks.GRASS_BLOCK.defaultBlockState());
                    level.setBlock(m, s, Block.UPDATE_CLIENTS);
                } else if (s.is(ModBlocks.COARSE_DIRT_SLAB.get()) || s.is(ModBlocks.DIRT_SLAB.get())) {
                    // The slope's half steps green with the ground beside them, of the same half.
                    level.setBlock(m, ModBlocks.GRASS_SLAB.get().withPropertiesOf(s), Block.UPDATE_CLIENTS);
                }
                if (stage >= 3 && s.is(Blocks.GRASS_BLOCK)) {
                    double plant = (noise(seed, dx, 5, dz) + 1) / 2;
                    if (plant < 0.15) {
                        level.setBlock(above, (plant < 0.12 ? Blocks.GRASS : Blocks.FERN).defaultBlockState(),
                                Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        return read;
    }

    /**
     * {@code /geology bombscars}: how many scars this level keeps and how far they have healed; {@code age <days>} makes
     * them all that many days older, to see the healing without waiting for it.
     */
    public static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> command() {
        return net.minecraft.commands.Commands.literal("bombscars")
                .executes(ctx -> {
                    Store store = Store.of(ctx.getSource().getLevel());
                    int[] stages = new int[4];
                    for (int[] sc : store.scars) stages[Math.max(0, Math.min(3, sc[6]))]++;
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(String.format(
                            java.util.Locale.ROOT, "%d bomb scars: %d scorched, %d ring healed, %d floor healed, %d grown over; %d wait for the rest of their land",
                            store.scars.size(), stages[0], stages[1], stages[2], stages[3], store.owed.size())), false);
                    return store.scars.size();
                })
                .then(net.minecraft.commands.Commands.literal("age").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                        .then(net.minecraft.commands.Commands.argument("days",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 3650))
                                .executes(ctx -> {
                                    int days = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "days");
                                    Store store = Store.of(ctx.getSource().getLevel());
                                    long today = ctx.getSource().getLevel().getGameTime() / DAY;
                                    for (int[] sc : store.scars) sc[5] = (int) ((sc[5] == Store.UNKNOWN ? today : sc[5]) - days);
                                    store.setDirty();
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                            store.scars.size() + " bomb scars made " + days + " days older"), false);
                                    return store.scars.size();
                                })));
    }

    /** Clears what is queued, for a level that goes. */
    public static void forget(ServerLevel level) {
        JOBS.remove(level);
    }

    /**
     * Whether the crater may take this block: not a block entity, machinery or bedrock; not what a player built; and
     * not what the world built (a village's walls, a lookout tower) unless calderaCurrentRazes lets the eruption take
     * it, as the bomb's own blow does (CalderaPreview.wreck).
     */
    private static boolean takes(ServerLevel level, Job job, BlockState s, BlockPos p, LongSet own,
                                 CalderaFallout.Razes razes) {
        if (s.isAir() || s.hasBlockEntity() || s.getDestroySpeed(level, p) < 0 || s.is(Blocks.BEDROCK)
                || QuakePlanner.machinery(s) || own.contains(p.asLong())) return false;
        List<BoundingBox> boxes = boxes(level, job, p.getX(), p.getZ());
        if (boxes == null) return false;
        return !com.jeladastudios.ftsgeology.quake.Collapse.built(level, s, p, own, boxes, false)
                || CalderaFallout.landStep(level, s, p) || CalderaFallout.takes(level, s, p, own, boxes, razes);
    }

    private static LongSet own(ServerLevel level, Job job, int x, int z) {
        long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
        return job.placed.computeIfAbsent(key, k -> PlayerBuilt.inChunk(level, x >> 4, z >> 4));
    }

    /** The structures' boxes in a column's chunk; null where the chunk is not loaded (it is never waited for). */
    private static List<BoundingBox> boxes(ServerLevel level, Job job, int x, int z) {
        LevelChunk chunk = loaded(level, x, z);
        if (chunk == null) return null;
        long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
        return job.pieces.computeIfAbsent(key, k -> com.jeladastudios.ftsgeology.quake.ShakingDamage
                .structureBoxes(level, chunk, level.getMinBuildHeight()));
    }

    /**
     * The chunk a column lies in when it is loaded and whole, else null. Not hasChunk: a chunk with a ticket that is
     * still loading or being made counts as there for it, and reading it would stall the server until it is ready.
     */
    private static LevelChunk loaded(ServerLevel level, int x, int z) {
        // And the land round it loaded whole too: what is written at a chunk's edge reads the next one.
        if (!CalderaAftermath.ringLoaded(level, x >> 4, z >> 4)) return null;
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4);
    }

    /**
     * The ground a column stands on: its top block under any tree, leaves, plants and snow on it (the heightmap that
     * skips leaves still stops at a trunk). In water, the bed.
     */
    private static int ground(ServerLevel level, LevelChunk chunk, int x, int z, boolean wet, BlockPos.MutableBlockPos m) {
        Heightmap.Types type = wet ? Heightmap.Types.OCEAN_FLOOR : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        int y = chunk.getHeight(type, x & 15, z & 15);
        int floor = Math.max(level.getMinBuildHeight(), y - 48);
        for (; y > floor; y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.isAir() || TerrainProbe.isTreePart(s) || s.getFluidState().isEmpty() && CalderaFallout.plant(s)) continue;
            return y;
        }
        return chunk.getHeight(type, x & 15, z & 15);
    }

    /** One column's share: the crater's bowl, the rim, the scorch. Returns the blocks it changed. */
    private static int column(ServerLevel level, Job job, int dx, int dz, boolean fires, CalderaFallout.Razes razes,
                              RandomSource rng, BlockPos.MutableBlockPos m) {
        int x = job.landing.getX() + dx, z = job.landing.getZ() + dz;
        LevelChunk chunk = loaded(level, x, z);
        if (chunk == null) return 1;
        Shape sh = job.shape;
        double r = Math.sqrt(dx * dx + dz * dz);
        LongSet own = own(level, job, x, z);
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        BlockState topState = chunk.getBlockState(m.set(x, top, z));
        if (com.jeladastudios.ftsgeology.block.MoltenLavaBlock.melt(topState)) return 1;
        boolean wet = topState.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
        int writes = 1;
        int ground = ground(level, chunk, x, z, wet, m);
        if (r < sh.crater()) {
            // In water the pit is half as deep and fills with the water itself.
            double floor = sh.floorAt(r) * (wet ? 0.5 : 1) + 0.75 * noise(job.seed, dx, 0, dz);
            int lowest = ground - (int) Math.floor(floor) + 1;
            // On land the blast clears the air over the bowl too: a tree standing in it goes, trunk and crown.
            int highest = wet ? ground : Math.max(ground + sh.crater() / 3, top);
            BlockState fill = wet ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
            for (int y = lowest; y <= highest; y++) {
                BlockState s = level.getBlockState(m.set(x, y, z));
                if (!s.getFluidState().isEmpty()) continue;
                if (y > ground + sh.crater() / 3 && !TerrainProbe.isTreePart(s) && !CalderaFallout.plant(s)) continue;
                if (!takes(level, job, s, m, own, razes)) continue;
                level.setBlock(m, fill, Block.UPDATE_CLIENTS);
                writes++;
            }
        } else if (!wet && r <= sh.crater() * 1.25 + 0.5) {
            // The rim: what the bomb threw out, a block of it or a few layers of ash on the open ground round the crater.
            BlockState under = level.getBlockState(m.set(x, ground, z));
            boolean bare = ground + 1 >= chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
            List<BoundingBox> boxes = boxes(level, job, x, z);
            if (bare && boxes != null && under.isCollisionShapeFullBlock(level, m)
                    && !com.jeladastudios.ftsgeology.quake.Collapse.built(level, under, m, own, boxes, false)
                    && CalderaFallout.plant(level.getBlockState(m.set(x, ground + 1, z)))) {
                double pick = noise(job.seed, dx, 7, dz);
                if (pick < -0.2) level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
                else if (pick < 0.15) level.setBlock(m, Blocks.GRAVEL.defaultBlockState(), Block.UPDATE_CLIENTS);
                else VolcanoEruption.layAsh(level, x, ground, z, 1 + (int) ((pick + 1) * 1.5));
                writes++;
            }
        }
        if (!wet && rng.nextDouble() < sh.scorchAt(r)) {
            List<BoundingBox> boxes = boxes(level, job, x, z);
            if (boxes != null) {
                CalderaFallout.burn(level, x, z, own, boxes, razes, fires, rng, m);
                writes += 2;
            }
        }
        return writes;
    }

    /** Where the ball lies: a block over the deepest of its crater's floor, once that is dug. None in lava. */
    private static void settleBall(ServerLevel level, Job job, BlockPos.MutableBlockPos m) {
        int x = job.landing.getX(), z = job.landing.getZ();
        LevelChunk chunk = loaded(level, x, z);
        if (chunk == null) return;
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        BlockState topState = chunk.getBlockState(m.set(x, top, z));
        if (com.jeladastudios.ftsgeology.block.MoltenLavaBlock.melt(topState)) {
            job.ballY = LOST_BALL;
            return;
        }
        job.ballWet = topState.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
        // Its middle a block over the floor: a small one sits on it, a big one is sunk in it to about half its height.
        job.ballY = ground(level, chunk, x, z, job.ballWet, m) + 1;
    }

    /** A bomb lost in lava: it leaves no ball. */
    private static final int LOST_BALL = Integer.MIN_VALUE + 1;

    /** The bomb itself, half sunk in the deepest of its crater's floor: its share in one chunk. Returns the blocks it set. */
    private static int ball(ServerLevel level, Job job, int cx, int cz, boolean hot, CalderaFallout.Razes razes,
                            BlockPos.MutableBlockPos m) {
        if (job.ballY == NO_BALL || job.ballY == LOST_BALL) return 1;
        int x = job.landing.getX(), z = job.landing.getZ();
        boolean wet = job.ballWet;
        int c = job.shape.core();
        int cy = job.ballY;
        BlockState crust = ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState().setValue(CoolingCrustBlock.AGES, true);
        BlockState cold = crust.getValue(CoolingCrustBlock.ROCK).state();
        int writes = 0;
        for (int dx = -c - 1; dx <= c + 1; dx++) {
            for (int dz = -c - 1; dz <= c + 1; dz++) {
                if ((x + dx) >> 4 != cx || (z + dz) >> 4 != cz) continue;
                LevelChunk at = loaded(level, x + dx, z + dz);
                if (at == null) continue;
                // Only where the column is open to the sky over the ball: never into a room under a roof that stood.
                int open = at.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (x + dx) & 15, (z + dz) & 15);
                LongSet own = own(level, job, x + dx, z + dz);
                for (int dy = -c - 1; dy <= c + 1; dy++) {
                    if (!inBall(c, dx, dy, dz, job.seed)) continue;
                    m.set(x + dx, cy + dy, z + dz);
                    BlockState s = level.getBlockState(m);
                    boolean empty = s.isAir() || CalderaFallout.plant(s) || s.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
                    if (empty ? m.getY() < open - 1 && !wet : !takes(level, job, s, m, own, razes)) continue;
                    BlockState rock;
                    if (skin(c, dx, dy, dz)) rock = hot ? crust : TfcCompat.translate(level, m, cold);
                    else rock = TfcCompat.translate(level, m, noise(job.seed, dx, dy + 31, dz) < -0.55
                            ? Blocks.OBSIDIAN.defaultBlockState() : ModBlocks.RHYOLITE.get().defaultBlockState());
                    level.setBlock(m, rock, Block.UPDATE_ALL);
                    writes++;
                }
            }
        }
        return Math.max(1, writes);
    }

    /**
     * The scars, kept with the world: where bombs struck, how big, the day they struck and how far they have healed
     * ({x, y, z, crater, core, day, stage}), for the ground to heal and for whatever else reads them one day.
     */
    static final class Store extends SavedData {
        /** The most scars kept; the oldest go first. */
        static final int MOST = 4096;
        /** The ints kept for each scar. */
        static final int WIDTH = 7;
        /** The day of a scar kept before days were (round 234's form); a day itself may be below zero. */
        static final int UNKNOWN = Integer.MIN_VALUE;
        final java.util.ArrayList<int[]> scars = new java.util.ArrayList<>();
        /** The next scar the healing looks at. */
        private int cursor;
        /** The most scars kept with a part still owed, and how long one waits for its land, ticks: a game year. */
        static final int OWED_MOST = 1024;
        static final long OWED_FOR = 365 * DAY;
        /** The scars with a part still to be dug, the oldest first. */
        final java.util.ArrayList<Job> owed = new java.util.ArrayList<>();
        private int owedCursor;

        /** Keeps a scar until all of it is dug; past {@link #OWED_MOST} the oldest stays as it is. */
        void owe(Job job) {
            if (owed.size() >= OWED_MOST) owed.remove(0);
            owed.add(job);
            setDirty();
        }

        void paid(Job job) {
            if (owed.remove(job)) setDirty();
        }

        /** Lets go of those that waited too long. */
        void letGo(long now) {
            if (owed.removeIf(job -> job.owed.isEmpty() || now - job.born > OWED_FOR)) setDirty();
        }

        Job nextOwed() {
            if (owedCursor >= owed.size()) owedCursor = 0;
            return owed.get(owedCursor++);
        }

        /** Whether a scar still waits for some of its land. */
        boolean owes(int[] scar) {
            for (Job job : owed) {
                if (job.landing.getX() == scar[0] && job.landing.getY() == scar[1] && job.landing.getZ() == scar[2]) return true;
            }
            return false;
        }

        /** A scar's owed chunks as they are kept: each chunk, then how far it is. */
        static long[] pack(it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap owed) {
            long[] out = new long[owed.size() * 2];
            int i = 0;
            for (var e : owed.long2IntEntrySet()) {
                out[i++] = e.getLongKey();
                out[i++] = e.getIntValue();
            }
            return out;
        }

        static void unpack(long[] kept, it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap into) {
            for (int i = 0; i + 1 < kept.length; i += 2) {
                if (kept[i + 1] >= 0 && kept[i + 1] < WHOLE) into.put(kept[i], (int) kept[i + 1]);
            }
        }

        static Store of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_bomb_scars");
        }

        void add(BlockPos p, Shape shape, long day) {
            if (scars.size() >= MOST) {
                scars.remove(0);
                if (cursor > 0) cursor--;
            }
            scars.add(new int[]{p.getX(), p.getY(), p.getZ(), shape.crater(), shape.core(), (int) day, 0});
            setDirty();
        }

        /** The scars in turn, round and round. */
        int[] next() {
            if (cursor >= scars.size()) cursor = 0;
            return scars.get(cursor++);
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            for (net.minecraft.nbt.Tag e : tag.getList("Owed", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                CompoundTag o = (CompoundTag) e;
                Job job = new Job(BlockPos.of(o.getLong("At")), o.getDouble("Size"), o.getLong("Seed"), o.getLong("Born"));
                if (o.contains("BallY")) job.ballY = o.getInt("BallY");
                job.ballWet = o.getBoolean("BallWet");
                unpack(o.getLongArray("Chunks"), job.owed);
                if (!job.owed.isEmpty() && s.owed.size() < OWED_MOST) s.owed.add(job);
            }
            if (tag.contains("Scars2")) {
                int[] all = tag.getIntArray("Scars2");
                for (int i = 0; i + WIDTH - 1 < all.length; i += WIDTH) {
                    s.scars.add(java.util.Arrays.copyOfRange(all, i, i + WIDTH));
                }
            } else {
                // Round 234's form, five ints and no day: their days are counted from the first look.
                int[] all = tag.getIntArray("Scars");
                for (int i = 0; i + 4 < all.length; i += 5) {
                    s.scars.add(new int[]{all[i], all[i + 1], all[i + 2], all[i + 3], all[i + 4], UNKNOWN, 0});
                }
            }
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            int[] all = new int[scars.size() * WIDTH];
            int i = 0;
            for (int[] sc : scars) {
                System.arraycopy(sc, 0, all, i, WIDTH);
                i += WIDTH;
            }
            tag.putIntArray("Scars2", all);
            // Round 234's form too, for a jar from before the days were kept.
            int[] old = new int[scars.size() * 5];
            int k = 0;
            for (int[] sc : scars) {
                System.arraycopy(sc, 0, old, k, 5);
                k += 5;
            }
            tag.putIntArray("Scars", old);
            net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            for (Job job : owed) {
                if (job.owed.isEmpty()) continue;
                CompoundTag o = new CompoundTag();
                o.putLong("At", job.landing.asLong());
                o.putDouble("Size", job.size);
                o.putLong("Seed", job.seed);
                o.putLong("Born", job.born);
                if (job.ballY != NO_BALL) o.putInt("BallY", job.ballY);
                o.putBoolean("BallWet", job.ballWet);
                o.putLongArray("Chunks", pack(job.owed));
                list.add(o);
            }
            tag.put("Owed", list);
            return tag;
        }
    }
}
