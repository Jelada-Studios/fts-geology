package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * What the caldera preview's pressure wave does to the ground it passes, after the shock wave of HBM's Nuclear Tech
 * mini-nuke ({@code ShockwaveGenerator}, by the same authors): zones by distance from the blast, the nearest scorched,
 * farther out stripped, the farthest only shaken.
 *
 * <ul>
 *   <li>within {@link #FELL}: trees are thrown down, leaves blown off, grass stripped to coarse dirt, small plants
 *   and snow swept away. Nothing is set alight: unlike a nuclear blast's, a volcanic blast carries no heat flash; the
 *   fires are the hot current's and the bombs';</li>
 *   <li>within {@link #STRIP}: half the leaves are blown off, small plants are swept away;</li>
 *   <li>within {@link #REACH}: a few leaves and plants go.</li>
 * </ul>
 *
 * <p>Living things the front reaches are thrown outwards and hurt, the nearer the harder. Only loaded ground is touched,
 * a chunk at a time as the front reaches it, four chunks a tick at most; what players built is left alone unless
 * {@code calderaShockBreaksBuilds} says otherwise, and then it loses its glass, doors, fences and torches.</p>
 */
public final class CalderaShock {

    /** Zones' outer edges, blocks from the vent. */
    public static final double FELL = 900, STRIP = 1_600, REACH = 2_500;
    /**
     * Chunks worked over in a tick, at most, and the time they may take of it, nanoseconds: every chunk whose trees go
     * down is drawn anew by the players near, and four a tick at the blast cost their frames as much as the cloud.
     */
    private static final int CHUNKS_PER_TICK = 2;
    private static final long BUDGET = 2_000_000L;
    /** How far down from a column's top the wave reaches, blocks. */
    private static final int DEPTH = 40;
    /** The share of trunks within the felling the blast leaves standing, bare: a few always do. */
    private static final float STANDS = 0.12f;

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    private static final class State {
        final LongSet seen = new LongOpenHashSet();
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        double lastFront;
    }

    private CalderaShock() {}

    static void forget(CalderaPreviewPacket scene) {
        STATES.remove(scene);
    }

    static void forgetAll() {
        STATES.clear();
    }

    /** Strength of the wave at a distance from the vent: 1 at the vent, 0 at {@link #REACH}. */
    public static double strength(double distance) {
        return strength(distance, REACH);
    }

    /** The same for a wave reaching {@code reach} blocks. */
    public static double strength(double distance, double reach) {
        return Math.max(0, 1 - distance / reach);
    }

    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        EruptionProfile p = scene.profile();
        double reach = p.shockReach();
        double blast = (level.getGameTime() - scene.startTick() - p.ignition()) / 20.0;
        if (blast <= 0) return;
        double front = CalderaTimeline.waveFront(blast);
        State state = STATES.computeIfAbsent(scene, s -> new State());
        if (front > reach + 64 && state.queue.isEmpty()) return;
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;

        // The chunks round the players the front has now reached.
        // The whole view round each player, so what is seen burning burns; its living things only nearer.
        int view = Math.min(32, level.getServer().getPlayerList().getViewDistance());
        for (ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    double d = Math.hypot(cx * 16 + 8 - ox, cz * 16 + 8 - oz);
                    if (d > front || d > reach) continue;
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    if (state.seen.add(key)) state.queue.enqueue(key);
                }
            }
        }
        long began = System.nanoTime();
        for (int n = 0; n < CHUNKS_PER_TICK && !state.queue.isEmpty(); n++) {
            if (n > 0 && System.nanoTime() - began > BUDGET) break;
            long key = state.queue.dequeueLong();
            int cx = (int) (key >> 32), cz = (int) key;
            // Not loaded: forgotten, taken again if it comes back into view. At the edge of what is loaded: later.
            if (!level.hasChunk(cx, cz)) {
                state.seen.remove(key);
                continue;
            }
            if (!CalderaAftermath.ringLoaded(level, cx, cz)) {
                state.queue.enqueue(key);
                continue;
            }
            if (!CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.SHOCK)) {
                sweep(level, cx, cz, ox, oz, p);
                CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.SHOCK);
            }
        }

        // Living things the front passed this tick.
        double from = state.lastFront;
        state.lastFront = front;
        if (from >= reach) return;
        double outer = Math.min(front, reach);
        for (ServerPlayer player : level.players()) {
            AABB near = player.getBoundingBox().inflate(Math.min(12, view) * 16);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, near)) {
                double d = Math.hypot(e.getX() - ox, e.getZ() - oz);
                if (d <= from || d > outer) continue;
                double s = strength(d, reach);
                // A weaker wave (a Plinian eruption's) throws and hurts less.
                double push = (0.6 + 2.6 * s * s) * Math.sqrt(p.shockHurt());
                Vec3 out = new Vec3(e.getX() - ox, 0, e.getZ() - oz).normalize();
                e.setDeltaMovement(e.getDeltaMovement().add(out.x * push, 0.25 + 0.6 * s, out.z * push));
                e.hurtMarked = true;
                float damage = (float) (30 * s * s * s * p.shockHurt());
                if (damage >= 0.5f) {
                    // Thrown down by the blast, a body is the current's to bury: an ash cast if it dies of it.
                    com.jeladastudios.ftsgeology.volcano.AshCasts.caught(e);
                    e.hurt(e.damageSources().explosion(null, null), damage);
                }
            }
        }
    }

    static void sweep(ServerLevel level, int cx, int cz, double ox, double oz) {
        sweep(level, cx, cz, ox, oz, EruptionProfile.CALDERA);
    }

    /** The same for a wave of the profile's reach: trees felled within its fell, land stripped within its strip. */
    static void sweep(ServerLevel level, int cx, int cz, double ox, double oz, EruptionProfile p) {
        final double FELL = p.shockFell(), STRIP = p.shockStrip(), REACH = p.shockReach();
        RandomSource rng = level.getRandom();
        boolean builds = GeyserConfig.CALDERA_SHOCK_BREAKS_BUILDS.get();
        boolean fells = GeyserConfig.ERUPTIONS_FELL_TREES.get();
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                double d = Math.hypot(x + 0.5 - ox, z + 0.5 - oz);
                if (d > REACH) continue;
                double s = strength(d, REACH);
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                // One roll a trunk: whether it goes down or is left standing bare.
                int trunk = 0;
                for (int y = top; y > top - DEPTH && y > level.getMinBuildHeight(); y--) {
                    BlockState state = level.getBlockState(m.set(x, y, z));
                    if (state.isAir()) continue;
                    boolean placed = built.contains(m.asLong());
                    if (placed) {
                        if (builds && d < STRIP && fragile(state)) level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        continue;
                    }
                    if (state.is(BlockTags.LEAVES)) {
                        float gone = d < FELL ? 0.85f : d < STRIP ? 0.5f : 0.15f * (float) s;
                        if (rng.nextFloat() < gone) level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        continue;
                    }
                    if (TerrainProbe.isTreePart(state) && !com.jeladastudios.ftsgeology.quake.ShakingDamage.stripped(state)) {
                        // Near the blast the trees go down, trunk and all: laid flat, pointing away from it, where it is
                        // a plain trunk (FelledTrees), and taken away as they always were where it is not.
                        if (d < FELL && fells && com.jeladastudios.ftsgeology.volcano.FelledTrees.standing(state)) {
                            if (trunk == 0) trunk = rng.nextFloat() < STANDS ? -1 : 1;
                            if (trunk < 0) continue;
                            if (com.jeladastudios.ftsgeology.volcano.FelledTrees.fell(level, m.immutable(), ox, oz, rng) > 0) break;
                        }
                        if (d < FELL && rng.nextFloat() < 0.8f) level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        continue;
                    }
                    if (state.canBeReplaced() && state.getFluidState().isEmpty()) {
                        // Grass, flowers, snow: swept away.
                        float gone = d < STRIP ? 1f : 0.4f * (float) s;
                        if (rng.nextFloat() < gone) level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        continue;
                    }
                    // The ground: scorched near the blast, and the wave goes no deeper.
                    if (d < FELL && state.is(Blocks.GRASS_BLOCK) && rng.nextFloat() < 0.7f) {
                        level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                    break;
                }
            }
        }
    }

    /** What a blast's wind takes off a building: glass, panes, doors, fences, torches, lanterns. */
    private static boolean fragile(BlockState s) {
        return s.is(net.neoforged.neoforge.common.Tags.Blocks.GLASS_BLOCKS) || s.is(net.neoforged.neoforge.common.Tags.Blocks.GLASS_PANES)
                || s.is(BlockTags.DOORS) || s.is(BlockTags.FENCES) || s.is(BlockTags.FENCE_GATES)
                || s.is(Blocks.TORCH) || s.is(Blocks.WALL_TORCH) || s.is(Blocks.LANTERN) || s.is(BlockTags.WOOL_CARPETS);
    }
}
