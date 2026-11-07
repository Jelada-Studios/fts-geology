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
 * <p><b>The current.</b> Where the pyroclastic current has run, a chunk at a time as its front reaches it: what grows
 * burns (trees and leaves catch fire or are gone, grass is scorched, plants swept off) and a bed of hot ash a few layers
 * deep is laid over it. Anything alive inside the current is set alight and badly hurt: nothing survives one. What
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
        final LongSet swept = new LongOpenHashSet();
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    }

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
            double drift = Math.min(age, 4_000);
            double ux = ox + scene.windX() * drift * 0.55, uz = oz + scene.windZ() * drift * 0.55;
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
                }
            }
        }

        // The current: chunks round the players its front has reached.
        if (frame.front() <= 0 || frame.currentLeft() <= 0) return;
        int view = Math.min(12, level.getServer().getPlayerList().getViewDistance());
        for (ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    if (inCurrent(cx * 16 + 8 - ox, cz * 16 + 8 - oz, frame.front()) > 1) continue;
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    if (state.swept.add(key)) state.queue.enqueue(key);
                }
            }
            // Whoever is inside it now.
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(view * 16))) {
                if (inCurrent(e.getX() - ox, e.getZ() - oz, frame.front()) > 1) continue;
                int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, e.getBlockX(), e.getBlockZ());
                if (e.getY() > g + CURRENT_HEIGHT * frame.currentLeft()) continue;
                e.setSecondsOnFire(8);
                if (level.getGameTime() % 10 == 0) e.hurt(e.damageSources().inFire(), 4f);
            }
        }
        for (int n = 0; n < CHUNKS_PER_TICK && !state.queue.isEmpty(); n++) {
            long key = state.queue.dequeueLong();
            int cx = (int) (key >> 32), cz = (int) key;
            if (level.hasChunk(cx, cz)) sweep(level, cx, cz, ox, oz, rng);
        }
    }

    /** One chunk the current has run over: burnt, stripped, and bedded in hot ash. */
    private static void sweep(ServerLevel level, int cx, int cz, double ox, double oz, RandomSource rng) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                int ground = Integer.MIN_VALUE;
                for (int y = top; y > top - 40 && y > level.getMinBuildHeight(); y--) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (s.isAir()) continue;
                    if (built.contains(m.asLong())) break;
                    if (s.is(BlockTags.LEAVES)) {
                        level.setBlock(m, rng.nextFloat() < 0.35f ? Blocks.FIRE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        continue;
                    }
                    if (TerrainProbe.isTreePart(s)) {
                        // Trunks burn where they stand: a few are left as charred stumps, the rest gone.
                        level.setBlock(m, rng.nextFloat() < 0.15f ? Blocks.FIRE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        continue;
                    }
                    if (s.canBeReplaced() && s.getFluidState().isEmpty()) {
                        level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        continue;
                    }
                    if (!s.getFluidState().isEmpty()) break;
                    if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM)) {
                        level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                    ground = y;
                    break;
                }
                if (ground == Integer.MIN_VALUE) continue;
                // A bed of ash, thicker nearer the vent.
                double d = Math.hypot(x - ox, z - oz);
                int layers = 1 + (int) Math.round(4 * Math.exp(-d / 1_500)) + (rng.nextInt(3) == 0 ? 1 : 0);
                VolcanoEruption.layAsh(level, x, ground, z, layers);
            }
        }
    }
}
