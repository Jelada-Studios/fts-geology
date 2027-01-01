// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.DynamicTreesFelling;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.instrument.SeismicWave;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.LongAdder;

/**
 * Hillsides giving way. The shaking pulls the loose cover off steep ground -- soil, scree, sand, snow -- and it goes
 * down the slope as one mass, trees and all, and heaps up at the foot, leaving a raw scar of rock behind. Most of the
 * deaths in many earthquakes are landslides: Wenchuan in 2008, Gorkha in 2015, the 1970 Huascaran avalanche.
 *
 * <p>Only on natural ground: a slope a player or a village built on is left to {@link ShakingDamage}. Only away from
 * water, so a slide does not dam a river in a way nothing ever clears. The steeper, the harder shaken and the wetter
 * the slope, the likelier; once a slope goes, the ground round it on the same slope goes with it.</p>
 *
 * <p>A slope high on a hill is shaken harder than one at its foot: the shaking each slope is read at has the hilltop
 * term in it ({@link SiteResponse#topography} at the slope itself, from the ground loaded round it, never a chunk loaded
 * for it), so ridges and crests let go first, as they do in real quakes. The soft ground's own term is left out here:
 * a slide is the loose cover giving way, already counted by how wet the slope is, and the sinking of soaked ground is
 * {@link Liquefaction}'s, which has no hilltop term either.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class Landslides {

    private Landslides() {}

    /** The least intensity that brings down a slope: about Mercalli VI. */
    static final double ONSET = 5.5;
    /** How far across the slope is read, and the least drop over it that is steep: forty-five degrees. */
    private static final int SPAN = 3, STEEP = 3;
    /** How far round a box an addon asked the quakes to leave alone (QuakeShelters) no slide starts, in blocks. */
    private static final int SHELTER_CLEAR = 8;
    /** How deep the loose cover is taken, at most. */
    private static final int COVER = 3;
    /** Slides per chunk, and in all, at most; the falling blocks shown in all, at most. */
    private static final int PER_CHUNK = 2, MOST = 40, SHOWN = 400;
    /** How far down the slope a slide's debris runs before it heaps up, at most. */
    private static final int RUNOUT = 24;

    private static final LongAdder SLIDES = new LongAdder(), MOVED = new LongAdder(), TREES = new LongAdder(),
            WET = new LongAdder(), WARNED = new LongAdder(), HELD = new LongAdder(), WALL_LOSS = new LongAdder();

    /** How often the slopes round each player are looked at in rain, ticks; how many columns, and how far. */
    private static final int RAIN_EVERY = 200, RAIN_LOOKS = 8, RAIN_REACH = 96;
    /** The chance that a soaked, steep, loose slope in a downpour gives way, a look, before the config's rate. */
    private static final double RAIN_CHANCE = 0.03;

    /**
     * Slopes giving way in rain, with no quake: where days of rain have soaked the ground through -- the roots full and
     * the deep soil too -- a steep slope's loose cover gets heavy and loses its grip, and in a downpour it goes (the
     * Black Sea coast in every wet autumn; Rize, 2023). First stones roll down it and the ground creaks; the slope comes
     * down some seconds later, the soaked soil as mud, running on further than a dry slide does. Only on natural
     * ground, away from water, in loaded chunks round the players, and seldom.
     */
    static void rain(ServerLevel level) {
        if (!GeyserConfig.RAIN_LANDSLIDES.get() || !Level.OVERWORLD.equals(level.dimension())) return;
        long now = level.getGameTime();
        if (now % RAIN_EVERY != 0 || DUE.size() > 8) return;
        double rate = GeyserConfig.RAIN_LANDSLIDE_RATE.get();
        for (net.minecraft.server.level.ServerPlayer p : level.players()) {
            for (int i = 0; i < RAIN_LOOKS; i++) {
                int x = p.getBlockX() + level.random.nextInt(2 * RAIN_REACH + 1) - RAIN_REACH;
                int z = p.getBlockZ() + level.random.nextInt(2 * RAIN_REACH + 1) - RAIN_REACH;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(x, p.getBlockY(), z))) continue;
                float rain = com.jeladastudios.ftsgeology.weather.Storms.intensityAt(level, x, z);
                if (rain < 0.5f) continue;
                com.jeladastudios.ftsgeology.hydrology.SoilWater.Reading r = com.jeladastudios.ftsgeology.hydrology.SoilWater.at(level, x, z);
                if (r == null || r.rootSat() < 0.9 || r.deepSat() < 0.85) continue;
                int top = TerrainProbe.groundY(level, x, z);
                if (top == Integer.MIN_VALUE) continue;
                Direction down = null;
                int drop = 0;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = new BlockPos(x + d.getStepX() * SPAN, top, z + d.getStepZ() * SPAN);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) continue;
                    int g = TerrainProbe.groundY(level, n.getX(), n.getZ());
                    if (g != Integer.MIN_VALUE && top - g > drop) {
                        drop = top - g;
                        down = d;
                    }
                }
                if (down == null || drop < STEEP) continue;
                if (cover(level, x, top, z) < 2 || nearWater(level, x, top, z)) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null || QuakeShelters.coversColumn(level, x, z, SHELTER_CLEAR) || Isolation.coversColumn(level, x, z, SHELTER_CLEAR) || built(PlayerBuilt.inChunk(level, x >> 4, z >> 4),
                        ShakingDamage.structureBoxes(level, chunk, level.getMinBuildHeight()), x, top, z)) continue;
                double chance = RAIN_CHANCE * rate * rain * Math.min(3.0, drop / (double) STEEP);
                chance *= SlopeSupport.at(level, x, top, z, down, true).left();
                if (level.random.nextDouble() >= chance) continue;
                BlockPos seed = new BlockPos(x, top, z);
                warn(level, seed, down);
                int delay = 200 + level.random.nextInt(400);
                DUE.add(new Slide(level.dimension(), seed, down, 3 + level.random.nextInt(3), now + delay, new int[2], true));
                com.jeladastudios.ftsgeology.util.Diagnostics.info("a soaked slope at {} {} {} is moving: it comes down in {} s",
                        x, top, z, delay / 20);
                return;
            }
        }
    }

    /** A slope about to go: a few stones off it rolling down, and the creak of roots and soil giving. */
    private static void warn(ServerLevel level, BlockPos seed, Direction down) {
        WARNED.increment();
        for (int i = 0; i < 3; i++) {
            int x = seed.getX() + level.random.nextInt(5) - 2, z = seed.getZ() + level.random.nextInt(5) - 2;
            int top = TerrainProbe.groundY(level, x, z);
            if (top == Integer.MIN_VALUE) continue;
            BlockPos p = new BlockPos(x, top, z);
            BlockState s = level.getBlockState(p);
            if (!loose(s) || !level.getBlockState(p.above()).canBeReplaced()) continue;
            FallingBlockEntity f = com.jeladastudios.ftsgeology.util.Falls.fall(level, p,
                    s.is(BlockTags.DIRT) ? Blocks.GRAVEL.defaultBlockState() : s, false);
            if (f != null) {
                f.setDeltaMovement(new Vec3(down.getStepX() * 0.35, 0.15, down.getStepZ() * 0.35));
                f.hurtMarked = true;
            }
        }
        level.playSound(null, seed, net.minecraft.sounds.SoundEvents.GRAVEL_FALL, net.minecraft.sounds.SoundSource.BLOCKS, 2.0f, 0.6f);
        level.playSound(null, seed, net.minecraft.sounds.SoundEvents.WOOD_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 1.2f, 0.5f);
    }

    private record Job(ResourceKey<Level> dimension, BlockPos epicentre, List<QuakePlanner.TracePoint> trace,
                       double magnitude, double depthMetres, long startAt, Deque<ChunkPos> chunks, int[] counts) {}

    /** A slope due to give way: where it starts, which way is down, how big, and when. */
    private record Slide(ResourceKey<Level> dimension, BlockPos seed, Direction down, int radius, long at, int[] counts,
                         boolean wet) {}

    private static final Deque<Job> JOBS = new ArrayDeque<>();
    private static final PriorityQueue<Slide> DUE = new PriorityQueue<>(Comparator.comparingLong(Slide::at));

    /** The ground a slide's debris could reach, handed to the river upkeep when the falling earth has landed. */
    private record Repair(ResourceKey<Level> dimension, long at, long[] columns) {}

    private static final Deque<Repair> REPAIRS = new ArrayDeque<>();
    /** Ticks for the earth thrown down a slope to come to rest. */
    private static final int SETTLE = 100;

    /**
     * How far from the fault slopes are looked over: out to where the shaking, with the most a hilltop can add, still
     * reaches the onset of slides. With {@code topographicAmplification} off the hill adds nothing and the ring is the
     * chunk's own onset distance, as it always was.
     */
    static double reach(double magnitude) {
        return Math.min(GeyserConfig.QUAKE_DAMAGE_RANGE.get(), Math.max(0.0, FeltShaking.distanceFor(magnitude, ONSET - mostHill())));
    }

    /** The most the hilltop term can add to a slope's shaking, in intensity: 0 with {@code topographicAmplification} off. */
    private static double mostHill() {
        return SiteResponse.topographyMercalli(Topography.FULL) / ShakingMeasures.MMI_PER_INTENSITY;
    }

    public static void start(ServerLevel level, BlockPos epicentre, List<QuakePlanner.TracePoint> trace,
                             double magnitude, double depthMetres, long startAt) {
        if (!GeyserConfig.QUAKE_LANDSLIDES.get() || trace.isEmpty()) return;
        double reach = reach(magnitude);
        if (reach < 1) return;
        Deque<ChunkPos> chunks = FeltShaking.loadedWithin(level, trace, reach);
        if (!chunks.isEmpty()) {
            JOBS.add(new Job(level.dimension(), epicentre, trace, magnitude, depthMetres, startAt, chunks, new int[2]));
        }
    }

    /** Whether something happened since the last summary was logged. */
    private static boolean report;

    public static void drain(MinecraftServer server, long nanos) {
        while (!REPAIRS.isEmpty()) {
            Repair r = REPAIRS.peek();
            ServerLevel level = server.getLevel(r.dimension());
            if (level != null && r.at() > level.getGameTime()) break;
            REPAIRS.poll();
            if (level != null) com.jeladastudios.ftsgeology.hydrology.RiverRepair.afterQuake(level, r.columns());
        }
        if (JOBS.isEmpty() && DUE.isEmpty()) {
            if (report) {
                report = false;
                com.jeladastudios.ftsgeology.util.Diagnostics.info("{}", summary());
            }
            return;
        }
        report = true;
        long deadline = System.nanoTime() + nanos;
        scanDeadline = deadline;
        while (!DUE.isEmpty() && System.nanoTime() < deadline) {
            Slide s = DUE.peek();
            ServerLevel level = server.getLevel(s.dimension());
            if (level == null) {
                DUE.poll();
                continue;
            }
            if (s.at() > level.getGameTime()) break;
            DUE.poll();
            if (com.jeladastudios.ftsgeology.util.Loaded.at(level, s.seed())) slide(level, s);
        }
        while (!JOBS.isEmpty() && System.nanoTime() < deadline) {
            Job job = JOBS.peek();
            ChunkPos cp = job.chunks().poll();
            if (cp == null || job.counts()[0] >= MOST) {
                JOBS.poll();
                continue;
            }
            ServerLevel level = server.getLevel(job.dimension());
            if (level != null) chunk(level, job, cp);
        }
    }

    /** Until when this tick's look over the slopes may work out the water table where it is not known yet. */
    private static long scanDeadline = Long.MAX_VALUE;

    /** Looks over a chunk's slopes for the ones the shaking brings down, and when. */
    private static void chunk(ServerLevel level, Job job, ChunkPos cp) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
        if (chunk == null) return;
        double[] far = new double[1];
        QuakePlanner.TracePoint at = FeltShaking.nearest(job.trace(), cp.getMiddleBlockX(), cp.getMiddleBlockZ(), far);
        double intensity = FeltShaking.intensity(job.magnitude(), far[0], job.depthMetres());
        // The most a hill can add: a chunk short of the onset by more than that has no slope that goes.
        double mostHill = mostHill();
        if (strength(intensity, mostHill) < 0) return;
        long now = level.getGameTime();
        long arrives = Math.max(now, job.startAt()) + FeltShaking.ruptureDelay(job.epicentre(), at)
                + FeltShaking.travelTicks(far[0], job.depthMetres(), SeismicWave.VS);
        int lasts = Math.max(20, FeltShaking.durationTicks(job.magnitude(), far[0]));
        LongSet placed = PlayerBuilt.inChunk(level, cp.x, cp.z);
        List<BoundingBox> built = ShakingDamage.structureBoxes(level, chunk, level.getMinBuildHeight());
        int here = 0;
        for (int lx = 1; lx < 16 && here < PER_CHUNK; lx += 2) {
            for (int lz = 1; lz < 16 && here < PER_CHUNK; lz += 2) {
                int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                int top = TerrainProbe.groundY(level, x, z);
                if (top == Integer.MIN_VALUE) continue;
                Direction down = null;
                int drop = 0;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = new BlockPos(x + d.getStepX() * SPAN, top, z + d.getStepZ() * SPAN);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) continue;
                    int g = TerrainProbe.groundY(level, n.getX(), n.getZ());
                    if (g != Integer.MIN_VALUE && top - g > drop) {
                        drop = top - g;
                        down = d;
                    }
                }
                if (down == null || drop < STEEP) continue;
                if (cover(level, x, top, z) == 0 || built(placed, built, x, top, z) || nearWater(level, x, top, z)
                        || QuakeShelters.coversColumn(level, x, z, SHELTER_CLEAR) || Isolation.coversColumn(level, x, z, SHELTER_CLEAR)) continue;
                // The shaking at this slope: the chunk's, and more high on a hill. Read only for the slopes still in
                // the running, so the ground round is read for a few columns of a chunk, not all of them.
                double strength = strength(intensity, mostHill > 0 ? SiteResponse.topography(level, x, z) : 0.0);
                if (strength < 0) continue;
                // Steeper and harder shaken, likelier; a wet slope likelier still.
                double chance = 0.04 * (strength + 0.5) * Math.min(3.0, drop / (double) STEEP);
                int table = com.jeladastudios.ftsgeology.hydrology.WaterTable.tableYBefore(level, x, z, scanDeadline);
                if (table != Integer.MIN_VALUE && top - table <= 4) chance *= 1.5;
                chance = Math.min(0.5, chance) * SlopeSupport.at(level, x, top, z, down, false).left();
                if (level.random.nextDouble() >= chance) continue;
                if (job.counts()[0]++ >= MOST) return;
                here++;
                int radius = Math.min(6, 2 + (int) Math.round(strength * 1.5));
                DUE.add(new Slide(level.dimension(), new BlockPos(x, top, z), down, radius,
                        arrives + level.random.nextInt(lasts), job.counts(), false));
            }
        }
    }

    /**
     * How far past the onset of slides a slope is shaken, in intensity: the chunk's shaking and the hilltop term at the
     * slope ({@link SiteResponse#topography}, 0 on flat ground and in a hollow), less {@link #ONSET}. Below zero, the
     * slope holds.
     */
    static double strength(double intensity, double hilltop) {
        return intensity + Math.max(0.0, hilltop) - ONSET;
    }

    /** How many blocks of loose cover a column has at its top: soil, scree, sand, snow. */
    private static int cover(ServerLevel level, int x, int top, int z) {
        int n = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = top; y > top - COVER; y--) {
            if (!loose(level.getBlockState(m.set(x, y, z)))) break;
            n++;
        }
        return n;
    }

    static boolean loose(BlockState s) {
        return s.is(BlockTags.DIRT) && !DynamicTreesFelling.isRooty(s) || s.is(BlockTags.SAND) || s.is(Tags.Blocks.GRAVEL)
                || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.CLAY) || s.is(Blocks.MUD)
                || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.PACKED_MUD)
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get());
    }

    /** Whether a column is part of something built: a player's, or a structure's. */
    private static boolean built(LongSet placed, List<BoundingBox> boxes, int x, int top, int z) {
        for (int y = top - COVER; y <= top + 12; y++) if (placed.contains(BlockPos.asLong(x, y, z))) return true;
        return !boxes.isEmpty() && ShakingDamage.inside(boxes, x, top, z);
    }

    private static boolean nearWater(ServerLevel level, int x, int top, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -4; dx <= 4; dx += 2) {
            for (int dz = -4; dz <= 4; dz += 2) {
                for (int dy = -4; dy <= 1; dy++) {
                    m.set(x + dx, top + dy, z + dz);
                    if (com.jeladastudios.ftsgeology.util.Loaded.at(level, m) && !level.getFluidState(m).isEmpty()) return true;
                }
            }
        }
        return false;
    }

    /**
     * The slope goes: the loose cover of every steep column round the seed that faces the same way comes off and runs
     * down, as falling blocks thrown down the slope that heap where they land, and past the cap straight onto the
     * ground where the run-out ends. Trees on it come down; what is left hanging settles after.
     */
    private static void slide(ServerLevel level, Slide s) {
        BlockPos seed = s.seed();
        Direction down = s.down();
        // A slide runs over into the chunks round its seed's: what stands there is asked of each chunk.
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<LongSet> placed = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<BoundingBox>> boxes = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        List<QuakePlanner.Edit> emptied = new ArrayList<>();
        int moved = 0;
        it.unimi.dsi.fastutil.longs.LongSet walls = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int dx = -s.radius(); dx <= s.radius(); dx++) {
            for (int dz = -s.radius(); dz <= s.radius(); dz++) {
                if (dx * dx + dz * dz > s.radius() * s.radius() + 1) continue;
                int x = seed.getX() + dx, z = seed.getZ() + dz;
                BlockPos col = new BlockPos(x, seed.getY(), z);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, col)) continue;
                int top = TerrainProbe.groundY(level, x, z);
                if (top == Integer.MIN_VALUE) continue;
                BlockPos below = new BlockPos(x + down.getStepX() * SPAN, top, z + down.getStepZ() * SPAN);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, below)) continue;
                int g = TerrainProbe.groundY(level, below.getX(), below.getZ());
                // Only the same slope: at least half as steep, and falling the same way.
                if (g == Integer.MIN_VALUE || top - g < 2) continue;
                long ck = ChunkPos.asLong(x >> 4, z >> 4);
                if (built(placed.computeIfAbsent(ck, c -> PlayerBuilt.inChunk(level, ChunkPos.getX(c), ChunkPos.getZ(c))),
                        boxes.computeIfAbsent(ck, c -> {
                            LevelChunk in = level.getChunkSource().getChunkNow(ChunkPos.getX(c), ChunkPos.getZ(c));
                            return in == null ? List.of() : ShakingDamage.structureBoxes(level, in, level.getMinBuildHeight());
                        }), x, top, z)) continue;
                int k = cover(level, x, top, z);
                if (k == 0) continue;
                // Ground behind a sound retaining wall is held when the slope round it goes; behind a poor one the
                // slope comes down against the wall and may take its top course with it.
                SlopeSupport.Wall wall = GeyserConfig.SLOPE_SUPPORT.get() ? SlopeSupport.wall(level, x, top, z, down) : null;
                if (wall != null) {
                    if (level.random.nextDouble() < wall.held()) {
                        HELD.increment();
                        continue;
                    }
                    if (walls.add(wall.face().asLong())) WALL_LOSS.add(SlopeSupport.overtop(level, wall, down, 1));
                }
                // A Dynamic Trees tree on it comes down whole, felled down the slope.
                BlockState over = level.getBlockState(new BlockPos(x, top + 1, z));
                if (DynamicTreesFelling.isBranch(over) && DynamicTreesFelling.fell(level, new BlockPos(x, top + 1, z),
                        down.getOpposite())) {
                    TREES.increment();
                }
                // What grows on it goes with it.
                for (int y = top + 1; y <= top + 2; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState plant = level.getBlockState(p);
                    if (TerrainProbe.isVegetation(plant) || plant.is(Blocks.SNOW)) {
                        QuakeWrites.set(level, p, Blocks.AIR.defaultBlockState());
                    }
                }
                for (int i = 0; i < k; i++) {
                    BlockPos p = new BlockPos(x, top - i, z);
                    BlockState block = level.getBlockState(p);
                    // Ash goes down as ash: the half step it lay on stays behind, and is none where it lands.
                    if (block.is(com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get())) {
                        block = block.setValue(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS,
                                        Math.max(1, com.jeladastudios.ftsgeology.block.VolcanicAshBlock.fallen(block)))
                                .setValue(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.STEP, com.jeladastudios.ftsgeology.block.AshStep.NONE);
                    }
                    // Soaked soil goes down as mud, and further: a debris flow.
                    if (s.wet() && block.is(BlockTags.DIRT) && !block.is(Blocks.MUD)) {
                        block = Blocks.MUD.defaultBlockState();
                        level.setBlock(p, block, Block.UPDATE_CLIENTS);
                    }
                    if (s.counts()[1] < SHOWN) {
                        s.counts()[1]++;
                        // Earth that lands on a flower or a fence is lost in the heap, not left lying as an item.
                        FallingBlockEntity f = com.jeladastudios.ftsgeology.util.Falls.fall(level, p, block, false);
                        if (f != null) {
                            double push = (0.25 + level.random.nextDouble() * 0.3) * (s.wet() ? 1.6 : 1.0);
                            f.setDeltaMovement(new Vec3(down.getStepX() * push + (level.random.nextDouble() - 0.5) * 0.1,
                                    0.05 + level.random.nextDouble() * 0.1,
                                    down.getStepZ() * push + (level.random.nextDouble() - 0.5) * 0.1));
                            f.setHurtsEntities(1.0f, 10);
                            f.hurtMarked = true;
                        }
                    } else {
                        QuakeWrites.set(level, p, Blocks.AIR.defaultBlockState());
                        deposit(level, x, z, down, block, s.wet() ? 2 * RUNOUT : RUNOUT);
                    }
                    emptied.add(new QuakePlanner.Edit(p, Blocks.AIR.defaultBlockState()));
                    moved++;
                }
            }
        }
        if (moved == 0) return;
        SLIDES.increment();
        MOVED.add(moved);
        com.jeladastudios.ftsgeology.advancement.GeologyTrigger.awardNear(level, seed.getX(), seed.getZ(), 64, "landslide");
        level.playSound(null, seed, net.minecraft.sounds.SoundEvents.GRAVEL_BREAK, net.minecraft.sounds.SoundSource.BLOCKS,
                3.0f, 0.5f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DIRT.defaultBlockState()),
                seed.getX() + 0.5, seed.getY() + 1.0, seed.getZ() + 0.5, 60, s.radius(), 1.0, s.radius(), 0.1);
        // Trees left standing on air, and cover left hanging at the scar's edge, come down after.
        Weathering.enqueue(level, emptied);
        // Earth thrown down the slope may land in a river at its foot: once it has come to rest, the rivers of the ground
        // it can reach are laid again as after a quake, cut through what fell into them.
        int reach = s.radius() + SPAN + (s.wet() ? 2 * RUNOUT : RUNOUT);
        int x1 = seed.getX() - s.radius() - 2 + Math.min(0, down.getStepX() * reach), x2 = seed.getX() + s.radius() + 2 + Math.max(0, down.getStepX() * reach);
        int z1 = seed.getZ() - s.radius() - 2 + Math.min(0, down.getStepZ() * reach), z2 = seed.getZ() + s.radius() + 2 + Math.max(0, down.getStepZ() * reach);
        it.unimi.dsi.fastutil.longs.LongArrayList reached = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int cx = x1 >> 4; cx <= x2 >> 4; cx++) {
            for (int cz = z1 >> 4; cz <= z2 >> 4; cz++) reached.add(((long) (cx * 16 + 8) << 32) | ((cz * 16 + 8) & 0xFFFFFFFFL));
        }
        REPAIRS.add(new Repair(level.dimension(), level.getGameTime() + SETTLE, reached.toLongArray()));
        if (s.wet()) WET.increment();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("landslide at {} {} {}: {} blocks down the slope to the {}",
                seed.getX(), seed.getY(), seed.getZ(), moved, down.getName());
    }

    /**
     * Where debris that is not shown falling comes to rest: down the slope until it flattens out, or at the water's edge.
     * Run on into a river, it filled the channel and the river was gone from there for good (round 191).
     */
    private static void deposit(ServerLevel level, int x, int z, Direction down, BlockState block, int runout) {
        int y = TerrainProbe.groundY(level, x, z);
        for (int i = 0; i < runout; i++) {
            int nx = x + down.getStepX(), nz = z + down.getStepZ();
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(nx, y, nz))) break;
            int g = TerrainProbe.groundY(level, nx, nz);
            if (g == Integer.MIN_VALUE || g >= y) break;
            if (!level.getFluidState(new BlockPos(nx, g + 1, nz)).isEmpty()) break;
            x = nx;
            z = nz;
            y = g;
        }
        BlockPos at = new BlockPos(x, y + 1, z);
        if (com.jeladastudios.ftsgeology.util.Loaded.around(level, at) && level.getBlockState(at).canBeReplaced()) level.setBlock(at, block, Block.UPDATE_ALL);
    }

    /** Whether a slope is still to be worked out or to come down: an experiment waits for it. */
    public static boolean busy() {
        return !JOBS.isEmpty() || !DUE.isEmpty();
    }

    public static String summary() {
        return String.format(java.util.Locale.ROOT, "landslides: %d (%d of them in rain, %d slopes warned), %d blocks moved, %d trees felled, %d columns held by walls, %d wall blocks lost",
                SLIDES.sum(), WET.sum(), WARNED.sum(), MOVED.sum(), TREES.sum(), HELD.sum(), WALL_LOSS.sum());
    }

    public static void clear() {
        JOBS.clear();
        DUE.clear();
        REPAIRS.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }
}
