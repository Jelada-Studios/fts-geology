// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.DynamicTreesFelling;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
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
 * What the shaking does to buildings. The rupture moves the ground along the fault; the waves go out much further and
 * shake what stands on it. Here a block of a building with a face in the open may be shaken loose and fall, the weaker
 * its material the likelier, the stronger the shaking where it stands the likelier.
 *
 * <p>Buildings only: what players placed ({@link PlayerBuilt}), blocks of worked material, and the blocks of the
 * structures the world made -- villages, temples, outposts -- that are not ground. Never the ground itself, never a
 * tree, never a block with contents. Only from a little under the ground up, which is where people build and where
 * the shaking is felt; a mine is left alone.</p>
 *
 * <p>The chunks within reach of the rupture are gone through a few per tick while the ground shakes, and what is
 * shaken loose falls at a random moment of the shaking, so a wall sheds its blocks over tens of seconds.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ShakingDamage {

    private ShakingDamage() {}

    /**
     * The chance a block of the weakest material with a face in the open is shaken loose at magnitude 5 on the fault.
     * A sand house of two hundred open faces loses about four blocks.
     */
    private static final double BASE = 0.02;
    /** How much likelier per unit of shaking intensity, in powers of ten: half a decade, about three times. */
    private static final double PER_INTENSITY = 0.5;
    /** The most that is ever shaken off: even a great earthquake leaves half of a wall standing. */
    private static final double CAP = 0.5;
    /**
     * How far under the lowest ground of a chunk buildings are shaken: a cellar is, a mine is not. Read off the chunk,
     * not the sea: a flat world says its sea is at 63 with its ground at -61.
     */
    private static final int BELOW_GROUND = 16;
    /** The most blocks one quake shakes off. */
    private static final int MOST = 4000;
    /** How far up a log is followed to find the crown that makes it a tree's. */
    private static final int TRUNK = 24;
    /** The ways a loosened block can come away, sides before the underside. */
    private static final net.minecraft.core.Direction[] AWAY = {net.minecraft.core.Direction.NORTH,
            net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.EAST,
            net.minecraft.core.Direction.DOWN};

    /**
     * How readily an ornament comes down: a lantern, a torch, a flower pot, a candle, a painting, an item frame. Hung or
     * stood rather than built in, and the first things to fall in a real earthquake whatever they are made of.
     */
    private static final double ORNAMENT = 0.7;

    /**
     * How readily a tree of Dynamic Trees comes down, as a weakness: about one in twenty near the fault of a magnitude 6,
     * one in five at 7, half at 8. How far down its crown a trunk is looked for.
     */
    private static final double TREE = 0.8;
    private static final int CROWN = 40;

    private static final LongAdder KNOCKED = new LongAdder(), SHATTERED = new LongAdder(), CHUNKS = new LongAdder(), FLED = new LongAdder(), ROCKS = new LongAdder(),
            OF_STRUCTURES = new LongAdder(), ORNAMENTS = new LongAdder(), TREES = new LongAdder();

    /** A block shaken loose, to come off at its moment if it is still what was there. */
    private record Loose(ResourceKey<Level> dimension, BlockPos pos, BlockState state, long due) {}

    /** A rock to come off a cliff face at its moment, out over the drop. */
    private record Rock(ResourceKey<Level> dimension, BlockPos pos, BlockState state, Direction out, long due) {}

    /** A painting or an item frame shaken off its wall, to come down at its moment. */
    private record LooseHanging(ResourceKey<Level> dimension, java.util.UUID id, long due) {}

    /** One quake's shaking: the chunks still to go through. */
    private static final class Job {
        final ResourceKey<Level> dimension;
        final BlockPos epicentre;
        final List<QuakePlanner.TracePoint> trace;
        final double magnitude, depthMetres;
        final Deque<ChunkPos> chunks;
        int loosened;
        /** When the rupture starts, the waves with it. */
        final long startAt;
        /** Filled per chunk: when its S wave arrives, and how long it shakes. */
        int delay, spread;

        Job(ResourceKey<Level> dimension, BlockPos epicentre, List<QuakePlanner.TracePoint> trace, double magnitude,
            double depthMetres, long startAt, Deque<ChunkPos> chunks) {
            this.dimension = dimension;
            this.startAt = startAt;
            this.epicentre = epicentre;
            this.trace = trace;
            this.magnitude = magnitude;
            this.depthMetres = depthMetres;
            this.chunks = chunks;
        }
    }

    private static final Deque<Job> JOBS = new ArrayDeque<>();
    private static final PriorityQueue<Loose> DUE = new PriorityQueue<>(Comparator.comparingLong(Loose::due));
    private static final PriorityQueue<LooseHanging> HANGING =
            new PriorityQueue<>(Comparator.comparingLong(LooseHanging::due));
    private static final PriorityQueue<Rock> ROCKFALL = new PriorityQueue<>(Comparator.comparingLong(Rock::due));

    /** How hard blocks are shaken loose at an intensity: the chance for the weakest, at the config's scale. */
    static double shakingAt(double intensity) {
        return BASE * GeyserConfig.SHAKING_DAMAGE.get() * Math.pow(10.0, PER_INTENSITY * (intensity - 5.0));
    }

    /** The least intensity that still shakes a block loose now and then. */
    private static final double DAMAGING = 4.0;

    /**
     * How far from the rupture buildings are shaken: as far out as the shaking stays damaging, a few hundred blocks
     * for a magnitude 6 and far more for a great earthquake, up to the config's cap. Only loaded chunks are gone
     * through, so the cost follows where the players are.
     */
    public static double reach(double magnitude) {
        return Math.min(GeyserConfig.QUAKE_DAMAGE_RANGE.get(),
                Math.max(40 + magnitude * 14, FeltShaking.distanceFor(magnitude, DAMAGING)));
    }

    /**
     * The shaking starts: every loaded chunk within reach of the rupture is queued. What comes loose in a chunk comes
     * off while its own shaking lasts, after the S wave reaches it. Server thread.
     */
    public static void start(ServerLevel level, BlockPos epicentre, List<QuakePlanner.TracePoint> trace,
                             double magnitude, double depthMetres, long startAt) {
        if (!(builds() || trees()) || GeyserConfig.SHAKING_DAMAGE.get() <= 0 || trace.isEmpty()) return;
        Deque<ChunkPos> chunks = FeltShaking.loadedWithin(level, trace, reach(magnitude));
        if (!chunks.isEmpty()) JOBS.add(new Job(level.dimension(), epicentre, trace, magnitude, depthMetres, startAt, chunks));
    }

    /** Goes through queued chunks and lets due blocks come off, for at most {@code nanos}. Server thread. */
    public static void drain(MinecraftServer server, long nanos) {
        if (JOBS.isEmpty() && DUE.isEmpty() && HANGING.isEmpty() && ROCKFALL.isEmpty()) return;
        long deadline = System.nanoTime() + nanos;
        // The world's own clock, as the quake's start, the waves felt and the buildings brought down (Collapse) all
        // keep it. On the server's count since it started, the shaking of a world older than the session came that much
        // late, and the buildings it brought down came at whatever time the two clocks' difference made of it.
        long now = server.overworld().getGameTime();
        while (!DUE.isEmpty() && DUE.peek().due() <= now && System.nanoTime() < deadline) {
            Loose l = DUE.poll();
            ServerLevel level = server.getLevel(l.dimension());
            if (level == null || !com.jeladastudios.ftsgeology.util.Loaded.at(level, l.pos())) continue;
            if (level.getBlockState(l.pos()) != l.state()) continue;   // changed meanwhile: left as it now is
            fall(level, l.pos(), l.state());
        }
        while (!ROCKFALL.isEmpty() && ROCKFALL.peek().due() <= now && System.nanoTime() < deadline) {
            Rock r = ROCKFALL.poll();
            ServerLevel level = server.getLevel(r.dimension());
            if (level == null || !com.jeladastudios.ftsgeology.util.Loaded.at(level, r.pos())) continue;
            if (level.getBlockState(r.pos()) != r.state()) continue;
            tumble(level, r);
        }
        while (!HANGING.isEmpty() && HANGING.peek().due() <= now && System.nanoTime() < deadline) {
            LooseHanging l = HANGING.poll();
            ServerLevel level = server.getLevel(l.dimension());
            if (level == null) continue;
            if (level.getEntity(l.id()) instanceof HangingEntity hung && hung.isAlive()) {
                hung.dropItem(null);                 // with its own sound, and what a frame held
                hung.discard();
                ORNAMENTS.increment();
            }
        }
        while (!JOBS.isEmpty() && System.nanoTime() < deadline) {
            Job job = JOBS.peek();
            ChunkPos cp = job.chunks.poll();
            if (cp == null || job.loosened >= MOST) {
                JOBS.poll();
                continue;
            }
            ServerLevel level = server.getLevel(job.dimension);
            if (level != null) shake(level, job, cp, now);
        }
    }

    private static boolean builds() {
        return GeyserConfig.SHAKING_LOOSENS_BUILDS.get();
    }

    private static boolean trees() {
        return GeyserConfig.SHAKING_FELLS_TREES.get() && DynamicTreesFelling.present();
    }

    private static void fall(ServerLevel level, BlockPos pos, BlockState state) {
        if (QuakeShelters.covers(level, pos)) return;   // a box an addon asked the quakes to leave alone
        com.jeladastudios.ftsgeology.util.Falls.shaken(level, pos);
        if (DynamicTreesFelling.isBranch(state)) {
            // Over the way the ground threw it: any side.
            Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(level.random);
            if (DynamicTreesFelling.fell(level, pos, side)) TREES.increment();
            return;
        }
        if (ornament(state)) {
            level.destroyBlock(pos, true);           // comes down as what it drops: a lantern, a pot and its flower
            ORNAMENTS.increment();
            return;
        }
        if (state.getSoundType() == SoundType.GLASS) {
            level.destroyBlock(pos, false);          // glass breaks where it stands, with its own sound
            SHATTERED.increment();
            return;
        }
        // Shoved out through the open side and falling from there. Let fall where it stood, or pushed, a block of a
        // wall touched the one under it at once and was set straight back in its place.
        net.minecraft.core.Direction side = openSide(level, level.getChunkAt(pos), pos);
        if (side == null) return;                    // closed in since it was shaken loose
        level.levelEvent(2001, pos, Block.getId(state));   // the crack and dust of it coming away
        level.setBlock(pos, state.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
        // A player's block that cannot land comes back as an item; a village's is lost in the rubble.
        com.jeladastudios.ftsgeology.util.Falls.fall(level, pos.relative(side), state,
                PlayerBuilt.contains(level, pos));
        Collapse.touched(level, pos);
        KNOCKED.increment();
    }

    /**
     * Whether seismic isolators under a block that the shaking would take keep it this time: rolled against the share
     * of the shaking they let through (Isolation#shakingShare), so its odds are that much smaller. Asked only of the
     * few blocks that have come up already, and only where an isolator stands near.
     */
    private static boolean spared(ServerLevel level, Job job, int x, int y, int z) {
        double share = Isolation.shakingShare(level, x, y, z, job.trace);
        return share < 1.0 && level.random.nextDouble() >= share;
    }

    /** The shaking from which rock comes off cliffs, and how high a face has to stand over the ground beside it. */
    private static final double ROCKFALL_FROM = 6.0;
    private static final int CLIFF = 5, TRIES = 24;

    /**
     * Rock coming off cliffs: in strong shaking a block or a few off the top of a bare rock face that stands over the
     * ground beside it, tumbling down it when the S wave comes. Not off a build, not off soil (that is a landslide's);
     * it lands as rubble or is lost, never as an item.
     */
    private static void rockfall(ServerLevel level, Job job, LevelChunk chunk, double intensity, long now) {
        ChunkPos cp = chunk.getPos();
        double chance = Math.min(0.6, (intensity - ROCKFALL_FROM) / 3.0 + 0.1);
        LongSet placed = PlayerBuilt.inChunk(level, cp.x, cp.z);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int n = 0; n < TRIES; n++) {
            if (level.random.nextDouble() >= chance) continue;
            int lx = level.random.nextInt(16), lz = level.random.nextInt(16);
            int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
            // A chunk's own height is its top block already; the level's, below, is the first free one over it.
            int g = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz);
            if (!bareRock(chunk.getBlockState(m.set(x, g, z))) || placed.contains(m.asLong())) continue;
            // The open side the face looks out over: the lowest neighbour, well below.
            Direction out = null;
            int lowest = g;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int nx = x + d.getStepX(), nz = z + d.getStepZ();
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, nx, nz)) continue;
                int ng = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz) - 1;
                if (ng < lowest) {
                    lowest = ng;
                    out = d;
                }
            }
            if (out == null || g - lowest < CLIFF) continue;
            long at = now + job.delay + level.random.nextInt(job.spread);
            int k = 1 + level.random.nextInt(3);
            for (int j = 0; j < k; j++) {
                m.set(x, g - j, z);
                BlockState s = chunk.getBlockState(m);
                if (!bareRock(s) || placed.contains(m.asLong())) break;
                if (job.loosened++ >= MOST) return;
                // The top first, the ones under it as it goes.
                ROCKFALL.add(new Rock(level.dimension(), m.immutable(), s, out, at + j * 4L));
            }
        }
    }

    /** Rock as the ground has it, not a block anyone worked. */
    private static boolean bareRock(BlockState s) {
        return (com.jeladastudios.ftsgeology.instrument.RockTypes.isSolidRock(s) || s.is(BlockTags.BASE_STONE_OVERWORLD))
                && !s.hasBlockEntity() && !EruptionHandler.isPlayerPlaced(s);
    }

    /** A rock coming away from its face: pushed out over the drop and falling, with what grew on it. */
    private static void tumble(ServerLevel level, Rock r) {
        if (QuakeShelters.coversColumn(level, r.pos().getX(), r.pos().getZ(), 2)
                || Isolation.covers(level, r.pos())) return;
        BlockPos free = r.pos().relative(r.out());
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, free) || !level.getBlockState(free).isAir()) return;
        BlockPos above = r.pos().above();
        if (TerrainProbe.isVegetation(level.getBlockState(above))) level.destroyBlock(above, false);
        level.levelEvent(2001, r.pos(), Block.getId(r.state()));   // the crack and dust of it coming away
        level.setBlock(r.pos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        FallingBlockEntity rock = com.jeladastudios.ftsgeology.util.Falls.fall(level, free, r.state(), false);
        if (rock != null) {
            rock.setDeltaMovement(r.out().getStepX() * 0.25, 0.05, r.out().getStepZ() * 0.25);
            rock.setHurtsEntities(2.0F, 20);
        }
        ROCKS.increment();
    }

    /** The shaking from which animals and villagers in a chunk bolt. */
    private static final double FLEE = 4.5;

    /**
     * Animals and villagers bolt as the ground starts to move, away from where it broke: herds scattering and dogs
     * running are among the first things noticed in a strong quake. A dozen or so blocks, at a run.
     */
    private static void flee(ServerLevel level, LevelChunk chunk, BlockPos from) {
        ChunkPos cp = chunk.getPos();
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(),
                cp.getMaxBlockX() + 1, level.getMaxBuildHeight(), cp.getMaxBlockZ() + 1);
        for (net.minecraft.world.entity.PathfinderMob mob : level.getEntitiesOfClass(net.minecraft.world.entity.PathfinderMob.class, box,
                m -> m instanceof net.minecraft.world.entity.animal.Animal || m instanceof net.minecraft.world.entity.npc.AbstractVillager)) {
            double dx = mob.getX() - from.getX(), dz = mob.getZ() - from.getZ(), d = Math.max(1.0, Math.hypot(dx, dz));
            double run = 10 + level.random.nextInt(8);
            double tx = mob.getX() + dx / d * run + (level.random.nextDouble() - 0.5) * 6;
            double tz = mob.getZ() + dz / d * run + (level.random.nextDouble() - 0.5) * 6;
            mob.getNavigation().moveTo(tx, mob.getY(), tz, 1.6);
            FLED.increment();
        }
    }

    /**
     * The marked experiment houses ({@link ExperimentHouses}) whose boxes reach into a chunk, each with how much its own
     * hilltop term (from the relief its snapshot read, the number the sheet writes as {@code local_relief}) shakes its
     * columns over the chunk middle's {@code chunkHill}, in intensity. Looked up once for each chunk the quake shakes;
     * empty, and nothing read, where no house was ever marked.
     */
    static List<HouseHills.Hill> houseHills(ServerLevel level, ChunkPos cp, double chunkHill) {
        ExperimentHouses marked = ExperimentHouses.peek(level);
        if (marked == null || marked.all().isEmpty()) return List.of();
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ(), x1 = cp.getMaxBlockX(), z1 = cp.getMaxBlockZ();
        List<HouseHills.Hill> out = null;
        for (ExperimentHouses.House h : marked.all()) {
            if (h.maxX < x0 || h.minX > x1 || h.maxZ < z0 || h.minZ > z1) continue;
            ExperimentHouses.Profile p = h.profile();
            double relief = p == null ? Double.NaN : p.relief();
            double own = SiteResponse.topographyMercalli(relief) / ShakingMeasures.MMI_PER_INTENSITY;
            double offset = HouseHills.offset(relief, own, chunkHill);
            if (offset == 0) continue;
            if (out == null) out = new ArrayList<>();
            out.add(new HouseHills.Hill(Math.max(h.minX, x0), Math.max(h.minZ, z0), Math.min(h.maxX, x1), Math.min(h.maxZ, z1), offset));
        }
        return out == null ? List.of() : out;
    }

    private static void shake(ServerLevel level, Job job, ChunkPos cp, long now) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
        if (chunk == null) return;
        CHUNKS.increment();
        double[] far = new double[1];
        QuakePlanner.TracePoint at = FeltShaking.nearest(job.trace, cp.getMiddleBlockX(), cp.getMiddleBlockZ(), far);
        double d = far[0];
        // Soft ground shakes harder than rock, a hilltop harder than the valley, and the ground the rupture ran toward
        // harder than where it began.
        double hill = SiteResponse.topography(level, cp.getMiddleBlockX(), cp.getMiddleBlockZ());
        double intensity = FeltShaking.intensity(job.magnitude, d, job.depthMetres)
                + SiteResponse.ground(level, cp.getMiddleBlockX(), cp.getMiddleBlockZ())
                + hill
                + SiteResponse.directivity(job.epicentre, at, job.trace)
                + nearFault(job.magnitude, d);
        // A marked experiment house in the chunk is shaken by its own hilltop term, not the chunk middle's (HouseHills).
        List<HouseHills.Hill> hills = houseHills(level, cp, hill);
        double up = HouseHills.mostAbove(hills);
        // When the S wave reaches the chunk, from the quake's start, as a player there feels it (FeltShaking); a chunk
        // looked at late, in a long queue, has its share come off in what is left of its shaking, not after it.
        long sAt = job.startAt + FeltShaking.ruptureDelay(job.epicentre, at)
                + FeltShaking.travelTicks(d, job.depthMetres, com.jeladastudios.ftsgeology.instrument.SeismicWave.VS);
        int lasts = Math.max(20, FeltShaking.durationTicks(job.magnitude, d));
        job.delay = (int) Math.max(0L, sAt - now);
        job.spread = (int) Math.max(20L, lasts - Math.max(0L, now - sAt));
        if (intensity >= FLEE) flee(level, chunk, job.epicentre);
        // A geyser's plumbing shifts in the shaking (see GeyserCoreBlockEntity#shaken).
        for (net.minecraft.world.level.block.entity.BlockEntity be : chunk.getBlockEntities().values()) {
            if (be instanceof com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity geyser) geyser.shaken(level, intensity);
        }
        double shaking = shakingAt(intensity);
        if (shaking < 1.0e-4 && shakingAt(intensity + up) < 1.0e-4) return;
        // Whether a seismic isolator stands near enough for any block here to be on one.
        boolean isolators = Isolation.near(level, cp.x, cp.z);

        int floor = Integer.MAX_VALUE;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) floor = Math.min(floor, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, lx, lz));
        }
        floor -= BELOW_GROUND;
        if (trees()) trees(level, job, chunk, cp, shaking, now, isolators);
        if (intensity >= ROCKFALL_FROM) rockfall(level, job, chunk, intensity, now);
        if (!builds()) return;
        LongSet placed = PlayerBuilt.inChunk(level, cp.x, cp.z);
        List<BoundingBox> built = structureBoxes(level, chunk, floor);
        // The chance each kind of wall sheds a block with a face in the open, at this chunk's shaking.
        double[] shed = new double[Structural.Fabric.values().length], most = new double[shed.length];
        for (Structural.Fabric f : Structural.Fabric.values()) {
            shed[f.ordinal()] = shedding(f, intensity, shaking);
            // As shaken as a building standing on loose ground with no footing is (Structural#groundwork): the roll is made
            // against this, and what comes up kept as often as its own column's ground has it shaken.
            double worst = intensity + up + Structural.MOST_WORSE;
            most[f.ordinal()] = shedding(f, worst, shakingAt(worst));
        }
        // Walls of the ground's own stone and earth that no one was seen building are looked for where the shaking can harm
        // a building at all, and only near the top of each column, where houses stand. The chunk is gone through when any
        // column of it may be shaken that hard; each column is then asked at its own shaking below.
        boolean plainWalls = intensity + up >= Structural.ONSET;
        int[] surface = new int[256];
        int lowTop = Integer.MAX_VALUE, highTop = Integer.MIN_VALUE;
        if (plainWalls) {
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    int t = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
                    surface[lx * 16 + lz] = t;
                    lowTop = Math.min(lowTop, t);
                    highTop = Math.max(highTop, t);
                }
            }
        }
        BlockAt read = (bx, by, bz) -> peek(chunk, bx, by, bz);
        // The columns with something built in them the mod did not see placed, for the structural reading after.
        LongSet madeColumns = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        boolean[] placedIn = new boolean[chunk.getSectionsCount()];
        for (long p : placed) {
            int i = chunk.getSectionIndex(BlockPos.getY(p));
            if (i >= 0 && i < placedIn.length) placedIn[i] = true;
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap groundwork = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        // The blocks round the columns as the footing rule reads them, once for this pass and the structural reading after.
        FootingReads reads = new FootingReads(level, chunk, placed, built);
        LevelChunkSection[] sections = chunk.getSections();
        sections:
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            int y0 = chunk.getSectionYFromSectionIndex(i) << 4;
            if (y0 + 15 < floor || section.hasOnlyAir()) continue;
            boolean inBox = false;
            for (BoundingBox b : built) {
                if (b.maxY() >= y0 && b.minY() <= y0 + 15) {
                    inBox = true;
                    break;
                }
            }
            boolean plainHere = plainWalls && y0 + 15 >= lowTop - PLAIN_DEPTH && y0 <= highTop;
            if (!placedIn[i] && !inBox && !plainHere && !section.getStates().maybeHas(ShakingDamage::fitting)) continue;
            for (int ly = 0; ly < 16; ly++) {
                int y = y0 + ly;
                if (y < floor) continue;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState s = section.getBlockState(lx, ly, lz);
                        if (s.isAir()) continue;
                        if (ornament(s)) {
                            // Hung or stood, not built in: no open face needed, and it comes down as what it drops.
                            int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                            double here = hills.isEmpty() ? shaking : shakingAt(intensity + HouseHills.offset(hills, x, z));
                            if (level.random.nextDouble() >= Math.min(CAP, ORNAMENT * here)) continue;
                            m.set(x, y, z);
                            if (!(placed.contains(m.asLong()) || EruptionHandler.isPlayerPlaced(s)
                                    || (inBox && inside(built, x, y, z)))) continue;
                            if (isolators && spared(level, job, x, y, z)) continue;
                            if (job.loosened++ >= MOST) break sections;
                            DUE.add(new Loose(level.dimension(), m.immutable(), s, now + job.delay + level.random.nextInt(job.spread)));
                            continue;
                        }
                        int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                        // A plain wall: the ground's own material standing as a wall of a house does. Each column is
                        // asked at its own shaking, so a marked house on a hill does not open the search for the rest.
                        boolean plain = plainHere && y >= surface[lx * 16 + lz] - PLAIN_DEPTH
                                && intensity + HouseHills.offset(hills, x, z) >= Structural.ONSET && plainWall(read, x, y, z, s);
                        if (plain || worked(s)) madeColumns.add(BlockPos.asLong(x, 0, z));
                        Structural.Fabric fabric = Structural.fabric(s);
                        // The world's own houses are not framed as a player's might be: see Structural#standsTo.
                        if (fabric == Structural.Fabric.D && inBox && inside(built, x, y, z) && !placed.contains(BlockPos.asLong(x, y, z))) {
                            fabric = Structural.Fabric.B;
                        }
                        double chance = most[fabric.ordinal()];
                        if (chance <= 0) continue;
                        // The roll first: it is cheap, and only the few blocks that come up are looked at closely.
                        if (level.random.nextDouble() >= chance) continue;
                        m.set(x, y, z);
                        if (!s.getFluidState().isEmpty() || s.hasBlockEntity() || QuakePlanner.machinery(s)) continue;
                        // Stairs and slabs are the roofs; walls and fences go with what they stand on. Not torches or carpets.
                        if (!s.isCollisionShapeFullBlock(level, m) && !s.is(BlockTags.STAIRS) && !s.is(BlockTags.SLABS)
                                && !s.is(BlockTags.WALLS) && !s.is(BlockTags.FENCES)) continue;
                        // A rift's steps are slabs the world laid, ground and no roof.
                        if (s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock && !placed.contains(m.asLong())
                                && !(inBox && inside(built, x, y, z))
                                && com.jeladastudios.ftsgeology.worldgen.RiftSteps.isStep(s, chunk.getBlockState(new BlockPos(x, y - 1, z)))) continue;
                        boolean byHand = placed.contains(m.asLong()) || worked(s) || plain;
                        boolean made = !byHand && inBox && inside(built, x, y, z) && !ground(s);
                        if (!(byHand || made) || openSide(level, chunk, m) == null) continue;
                        if (s.is(BlockTags.LOGS) && trunk(level, m)) continue;
                        // The work in its ground spares it as the building's own column is spared (Structural#groundwork).
                        long col = BlockPos.asLong(x, 0, z);
                        double work = groundwork.computeIfAbsent(col, k -> {
                            int[] g = QuakePlanner.naturalGround(chunk, x, z, placed, built, new BlockPos.MutableBlockPos());
                            return g == null ? 0.0 : reads.groundwork(chunk, x, z, g[0], new BlockPos.MutableBlockPos());
                        });
                        double extra = work + HouseHills.offset(hills, x, z);
                        double want = extra == 0 ? shed[fabric.ordinal()] : shedding(fabric, intensity + extra, shakingAt(intensity + extra));
                        if (level.random.nextDouble() * chance >= want) continue;
                        if (isolators && spared(level, job, x, y, z)) continue;
                        m.set(x, y, z);
                        if (made) OF_STRUCTURES.increment();
                        if (job.loosened++ >= MOST) break sections;
                        DUE.add(new Loose(level.dimension(), m.immutable(), s, now + job.delay + level.random.nextInt(job.spread)));
                    }
                }
            }
        }
        // Whether the buildings here stand up to it at all: load, overhangs, slender towers.
        Structural.chunk(level, chunk, intensity, placed, built, madeColumns, now + job.delay, job.spread,
                isolators ? job.trace : null, hills, reads);
        // Paintings and item frames: only players and structures hang them, so every one is a building's.
        net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(cp.getMinBlockX(), floor,
                cp.getMinBlockZ(), cp.getMaxBlockX() + 1, level.getMaxBuildHeight(), cp.getMaxBlockZ() + 1);
        for (HangingEntity hung : level.getEntitiesOfClass(HangingEntity.class, area,
                e -> e instanceof net.minecraft.world.entity.decoration.Painting
                        || e instanceof net.minecraft.world.entity.decoration.ItemFrame)) {
            double here = hills.isEmpty() ? shaking : shakingAt(intensity + HouseHills.offset(hills, hung.getBlockX(), hung.getBlockZ()));
            if (level.random.nextDouble() >= Math.min(CAP, ORNAMENT * here)) continue;
            if (isolators && spared(level, job, hung.getBlockX(), hung.getBlockY(), hung.getBlockZ())) continue;
            HANGING.add(new LooseHanging(level.dimension(), hung.getUUID(), now + job.delay + level.random.nextInt(job.spread)));
        }
    }

    /**
     * Rolls for each Dynamic Trees tree in a chunk. A tree is found from its crown down: the first branch under the top
     * of a column, followed down the branch blocks to the rooted soil, is its trunk; a side branch ends in the air.
     */
    private static void trees(ServerLevel level, Job job, LevelChunk chunk, ChunkPos cp, double shaking, long now,
                              boolean isolators) {
        double chance = Math.min(CAP, TREE * shaking);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, lx, lz);
                int x = cp.getMinBlockX() + lx, z = cp.getMinBlockZ() + lz;
                int y = top;
                BlockState s = null;
                for (; y > top - CROWN; y--) {
                    s = chunk.getBlockState(m.set(x, y, z));
                    if (DynamicTreesFelling.isBranch(s) || !(s.isAir() || s.is(BlockTags.LEAVES))) break;
                }
                if (s == null || !DynamicTreesFelling.isBranch(s)) continue;
                BlockState under = chunk.getBlockState(m.set(x, y - 1, z));
                while (DynamicTreesFelling.isBranch(under) && y > top - CROWN) {
                    s = under;
                    under = chunk.getBlockState(m.set(x, --y - 1, z));
                }
                if (!DynamicTreesFelling.isRooty(under)) continue;
                if (level.random.nextDouble() >= chance) continue;
                if (isolators && spared(level, job, x, y, z)) continue;
                DUE.add(new Loose(level.dimension(), new BlockPos(x, y, z), s, now + job.delay + level.random.nextInt(job.spread)));
            }
        }
    }

    /** How far over a player a ceiling is looked for, and how often, one in so many times, it creaks. */
    private static final int CEILING = 8, CREAK = 8;

    /**
     * Dust sifting down from the ceiling over a player indoors while the ground shakes, of what the ceiling is made
     * of, and now and then the creak of it. Called a few times a second for each player the quake shakes.
     */
    public static void ceilingDust(ServerLevel level, net.minecraft.server.level.ServerPlayer player, double falloff) {
        if (!GeyserConfig.SHAKING_LOOSENS_BUILDS.get() || level.getGameTime() % 3L != 0L) return;
        BlockPos head = BlockPos.containing(player.getEyePosition());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int ceiling = Integer.MIN_VALUE;
        for (int dy = 1; dy <= CEILING; dy++) {
            if (!level.getBlockState(m.set(head.getX(), head.getY() + dy, head.getZ())).isAir()) {
                ceiling = head.getY() + dy;
                break;
            }
        }
        if (ceiling == Integer.MIN_VALUE) return;               // under the open sky
        int puffs = 1 + (int) Math.round(falloff * 3);
        for (int i = 0; i < puffs; i++) {
            int x = head.getX() + level.random.nextInt(7) - 3, z = head.getZ() + level.random.nextInt(7) - 3;
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m.set(x, ceiling, z))) continue;
            BlockState s = level.getBlockState(m);
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            level.sendParticles(player, new net.minecraft.core.particles.BlockParticleOption(
                            net.minecraft.core.particles.ParticleTypes.FALLING_DUST, s), false,
                    x + 0.5, ceiling - 0.05, z + 0.5, 2, 0.35, 0.0, 0.35, 0.0);
        }
        if (level.random.nextInt(CREAK) == 0) {
            level.playSound(null, head.getX() + 0.5, ceiling, head.getZ() + 0.5,
                    net.minecraft.sounds.SoundEvents.GRAVEL_FALL, net.minecraft.sounds.SoundSource.BLOCKS,
                    0.35F, 0.55F + level.random.nextFloat() * 0.2F);
        }
    }

    /**
     * What a building has hung or stood about it rather than built into it: lanterns, torches, flower pots, candles.
     * Never a redstone torch.
     */
    private static boolean ornament(BlockState s) {
        Block b = s.getBlock();
        return b instanceof net.minecraft.world.level.block.LanternBlock
                || (b instanceof net.minecraft.world.level.block.TorchBlock
                        && !(b instanceof net.minecraft.world.level.block.RedstoneTorchBlock))   // a circuit is not an ornament
                || b instanceof net.minecraft.world.level.block.FlowerPotBlock
                || b instanceof net.minecraft.world.level.block.CandleBlock;
    }

    /** Anything in a section that can make it worth going through: a worked block or an ornament. */
    private static boolean fitting(BlockState s) {
        return worked(s) || (ornament(s) && EruptionHandler.isPlayerPlaced(s));
    }

    /**
     * How readily a block is shaken off, for what is not a wall of a building class: loose material that falls anyway,
     * glass, then wool and hay by how soft they are; 0 for what never comes off, and a nominal 1 for the building
     * classes, whose odds are {@link #shedding}'s.
     */
    static double weakness(BlockState s) {
        float hard = s.getBlock().defaultDestroyTime();
        return switch (Structural.fabric(s)) {
            case LOOSE -> 1.0;                                   // sand, gravel, concrete powder
            case FRAIL -> s.getSoundType() == SoundType.GLASS ? 0.8 : Math.max(0.0, Math.min(0.9, 1.0 - hard / 3.0));
            case F -> 0.0;
            default -> 1.0;
        };
    }

    /**
     * The most of a wall's open blocks the shaking takes off before the wall comes down whole, the Mercalli degree past
     * its class's start at which half that goes, and how sharply it rises: EMS-98's damage grades read as blocks lost.
     * For rubble (class A) that is a tenth at VII, a quarter at VIII and a third from IX, where a third of its buildings
     * are down besides ({@link Structural#standsTo}); each class after it comes to the same a degree later, Roman
     * concrete a degree after concrete.
     */
    private static final double SHED_MOST = 0.33, SHED_MIDDLE = 7.4, SHED_WIDTH = 0.55;

    /** The chance a block of a wall of this kind with a face in the open is shaken off at this intensity. */
    static double shedding(Structural.Fabric f, double intensity, double shaking) {
        double scale = GeyserConfig.SHAKING_DAMAGE.get();
        return switch (f) {
            case LOOSE -> Math.min(CAP, shaking);
            case FRAIL -> Math.min(CAP, 0.8 * shaking);
            case F -> 0.0;
            default -> {
                double d = 1.35 * intensity - 1.0 - Structural.shift(f);
                yield Math.min(CAP, scale * SHED_MOST / (1.0 + Math.exp(-(d - SHED_MIDDLE) / SHED_WIDTH)));
            }
        };
    }

    /** What a great earthquake adds close to its fault, in intensity: the law's median holds a village on the fault at about IX. */
    private static final double NEAR_FAULT = 0.74, NEAR_FULL_KM = 2.0, NEAR_GONE_KM = 6.0;

    /** The pulse of a large rupture's near field, which the law's median smooths over: its buildings go down as they did not. */
    static double nearFault(double magnitude, double blocks) {
        double size = Math.max(0.0, Math.min(1.0, magnitude - 6.5));
        double km = blocks * com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal() / 1000.0;
        return NEAR_FAULT * size * Math.max(0.0, Math.min(1.0, (NEAR_GONE_KM - km) / (NEAR_GONE_KM - NEAR_FULL_KM)));
    }

    /** Made of something the ground is not: a build, whatever it stands in. */
    static boolean worked(BlockState s) {
        return (kind(s) & WORKED) != 0;
    }

    /** How far under the top of its column a plain wall is looked for: a house's height and its cellar. */
    private static final int PLAIN_DEPTH = 24;

    private static final int WORKED = 1, PLAIN = 2, KNOWN = 4;
    /** What each block is, worked out once: worked, the ground's own material a wall can be built of. Server thread only. */
    private static final java.util.IdentityHashMap<BlockState, Integer> KINDS = new java.util.IdentityHashMap<>();

    private static int kind(BlockState s) {
        Integer k = KINDS.get(s);
        if (k != null) return k;
        int bits = KNOWN;
        if (!s.isAir() && weakness(s) > 0 && EruptionHandler.isWorked(s)) bits |= WORKED;
        Structural.Fabric f = Structural.fabric(s);
        if ((f == Structural.Fabric.A || f == Structural.Fabric.B) && (bits & WORKED) == 0 && !s.hasBlockEntity()
                && s.getFluidState().isEmpty() && EruptionHandler.isNaturalTerrain(s) && !TerrainProbe.isVegetation(s)
                && !TerrainProbe.isTreePart(s) && !s.is(BlockTags.LOGS) && !s.is(BlockTags.SNOW)
                && s.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
            bits |= PLAIN;
        }
        KINDS.put(s, bits);
        return bits;
    }

    /** The tags behind what a block is may change with a data pack reload. */
    @SubscribeEvent
    public static void onTagsUpdated(net.minecraftforge.event.TagsUpdatedEvent event) {
        KINDS.clear();
        com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.tagsChanged();
    }

    /** Stone, earth or rubble the world lays down, that a wall can be built of: what a plain wall is made of. */
    static boolean plainMaterial(BlockState s) {
        return (kind(s) & PLAIN) != 0;
    }

    /** A block at a place, or null where its chunk is not in memory. */
    interface BlockAt {
        BlockState at(int x, int y, int z);
    }

    /** A block at a place, read from a chunk or, past its edge, from the one beside it if that is in memory. */
    static BlockState peek(LevelChunk home, int x, int y, int z) {
        BlockPos p = new BlockPos(x, y, z);
        if (x >> 4 == home.getPos().x && z >> 4 == home.getPos().z) return home.getBlockState(p);
        if (!(home.getLevel() instanceof ServerLevel server)) return null;
        LevelChunk c = server.getChunkSource().getChunkNow(x >> 4, z >> 4);
        return c == null ? null : c.getBlockState(p);
    }

    /** A block at a place in a level, or null where its chunk is not in memory; never loads one. */
    static BlockState peek(ServerLevel level, int x, int y, int z) {
        LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        return c == null ? null : c.getBlockState(new BlockPos(x, y, z));
    }

    /**
     * Whether a block stands as the wall of a house does: one block thick, open on two opposite sides, with more of the
     * wall over or under it. A cobblestone or stone house built before the mod saw who placed what is ground by its blocks;
     * shaken, it stood untouched, and under a rising fault it was lifted with the ground. A thin fin of rock reads the same,
     * and is shaken down as a loose crag would be.
     */
    static boolean wallLike(BlockAt read, int x, int y, int z) {
        BlockState n = read.at(x, y, z - 1), s = read.at(x, y, z + 1), w = read.at(x - 1, y, z), e = read.at(x + 1, y, z);
        BlockState up = read.at(x, y + 1, z), down = read.at(x, y - 1, z);
        if (open(n) && open(s) || open(w) && open(e)) return solid(up) || solid(down);
        // A roof or a floor laid across, one block thick: open over and under, held between two sides. A natural arch or
        // a thin ledge reads the same, and comes down as it would.
        return open(up) && open(down) && (solid(n) && solid(s) || solid(w) && solid(e));
    }

    /**
     * Whether a block of the ground's own material is part of a plain wall: one itself ({@link #wallLike}), or the
     * course laid over one -- the roof's edge and the top of the wall, which have a wall, not air, under them.
     */
    static boolean plainWall(BlockAt read, int x, int y, int z, BlockState s) {
        if (!plainMaterial(s)) return false;
        if (wallLike(read, x, y, z)) return true;
        BlockState under = read.at(x, y - 1, z);
        return under != null && plainMaterial(under) && wallLike(read, x, y - 1, z);
    }

    private static boolean open(BlockState s) {
        return s != null && s.getFluidState().isEmpty()
                && (s.isAir() || !s.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }

    private static boolean solid(BlockState s) {
        return s != null && !s.isAir() && s.getFluidState().isEmpty() && !TerrainProbe.isVegetation(s);
    }

    /**
     * Whether a log is a tree's: its logs run up into leaves. A sapling a player planted is a placed block, and the
     * trunk grown from it stood where it was; a log pillar of a house has a roof over it, not a crown.
     */
    private static boolean trunk(ServerLevel level, BlockPos log) {
        BlockPos.MutableBlockPos up = log.mutable();
        for (int i = 0; i < TRUNK; i++) {
            BlockState s = level.getBlockState(up.move(net.minecraft.core.Direction.UP));
            if (s.is(BlockTags.LEAVES)) return true;
            if (!s.is(BlockTags.LOGS)) return false;
        }
        return false;
    }

    /** The ground a structure is built on and into, which the shaking leaves to the rupture. */
    public static boolean ground(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.FARMLAND)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.SAND) || s.is(Tags.Blocks.GRAVEL)
                || s.is(BlockTags.LEAVES) || s.is(BlockTags.SNOW) || s.is(BlockTags.ICE)
                || s.is(Blocks.CLAY) || s.is(Blocks.MUD) || TerrainProbe.isVegetation(s);
    }

    /**
     * The side a block can come away through: a side or its underside in the open. A block open only on top has
     * nowhere to go -- the one under it holds it up. Never loads a chunk to find out.
     */
    private static net.minecraft.core.Direction openSide(ServerLevel level, LevelChunk chunk, BlockPos p) {
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (net.minecraft.core.Direction dir : AWAY) {
            n.setWithOffset(p, dir);
            LevelChunk c = chunk;
            if ((n.getX() >> 4) != chunk.getPos().x || (n.getZ() >> 4) != chunk.getPos().z) {
                c = level.getChunkSource().getChunkNow(n.getX() >> 4, n.getZ() >> 4);
                if (c == null) continue;
            }
            if (n.getY() < level.getMinBuildHeight() || n.getY() >= level.getMaxBuildHeight()) continue;
            if (c.getBlockState(n).isAir()) return dir;
        }
        return null;
    }

    /** The boxes of the pieces of structures in a chunk that reach up to where buildings are shaken. */
    public static List<BoundingBox> structureBoxes(ServerLevel level, LevelChunk chunk, int floor) {
        List<BoundingBox> out = new ArrayList<>();
        var refs = chunk.getAllReferences();
        if (refs.isEmpty()) return out;
        try {
            ChunkPos cp = chunk.getPos();
            for (var e : refs.entrySet()) {
                for (long home : e.getValue()) {
                    // Read from the chunk the structure starts in only when it is loaded: asking the structure manager
                    // loaded it, or generated it, on the server thread, and a volcano's flow at the edge of the loaded
                    // ground stalled the server for seconds doing so.
                    LevelChunk at = level.getChunkSource().getChunkNow(ChunkPos.getX(home), ChunkPos.getZ(home));
                    if (at == null) continue;
                    StructureStart start = at.getStartForStructure(e.getKey());
                    if (start == null || !start.isValid()) continue;
                    for (StructurePiece piece : start.getPieces()) {
                        BoundingBox b = piece.getBoundingBox();
                        if (b.maxY() < floor || b.maxX() < cp.getMinBlockX() || b.minX() > cp.getMaxBlockX()
                                || b.maxZ() < cp.getMinBlockZ() || b.minZ() > cp.getMaxBlockZ()) continue;
                        out.add(b);
                    }
                }
            }
        } catch (RuntimeException e) {
            // A structure source that cannot answer leaves its buildings standing.
        }
        return out;
    }

    /**
     * Whether a log inside a structure's bounds is part of the building -- a post, a beam -- and not a tree standing in
     * its bounds: a tree has leaves within a couple of blocks of its wood, a village's post has none. Reads only the
     * chunk the log is in, so it never loads the next one.
     */
    static boolean builtLog(net.minecraft.world.level.BlockGetter level, BlockState s, int x, int y, int z) {
        if (!s.is(BlockTags.LOGS) || com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s)) return false;
        // No tree grows stripped wood: a cabin's beams, whatever leaves its builders hung beside them.
        if (stripped(s)) return true;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if ((x + dx) >> 4 != x >> 4 || (z + dz) >> 4 != z >> 4) continue;
                for (int dy = -1; dy <= 3; dy++) {
                    if (level.getBlockState(m.set(x + dx, y + dy, z + dz)).is(BlockTags.LEAVES)) return false;
                }
            }
        }
        return true;
    }

    /** Stripped logs and wood: worked timber, never a tree's. */
    public static boolean stripped(BlockState s) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().startsWith("stripped_");
    }

    static boolean inside(List<BoundingBox> boxes, int x, int y, int z) {
        for (BoundingBox b : boxes) if (b.isInside(x, y, z)) return true;
        return false;
    }

    /** Horizontal distance from a column to the nearest traced point of the rupture. */
    private static double distance(List<QuakePlanner.TracePoint> trace, double x, double z) {
        double best = Double.MAX_VALUE;
        for (QuakePlanner.TracePoint t : trace) {
            double dx = t.x() - x, dz = t.z() - z;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return Math.sqrt(best);
    }

    /** Whether chunks are still to be gone through, or blocks still to come off: an experiment waits for it. */
    public static boolean busy() {
        return !JOBS.isEmpty() || !DUE.isEmpty() || !HANGING.isEmpty() || !ROCKFALL.isEmpty();
    }

    public static String summary() {
        return String.format(java.util.Locale.ROOT, "shaking: %d chunks gone through, %d blocks shaken off, %d panes broken, %d ornaments down, %d loosened in a structure, %d trees felled, %d animals bolted, %d rocks off cliffs",
                CHUNKS.sum(), KNOCKED.sum(), SHATTERED.sum(), ORNAMENTS.sum(), OF_STRUCTURES.sum(), TREES.sum(), FLED.sum(), ROCKS.sum());
    }

    public static void clear() {
        JOBS.clear();
        DUE.clear();
        HANGING.clear();
        ROCKFALL.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }
}
