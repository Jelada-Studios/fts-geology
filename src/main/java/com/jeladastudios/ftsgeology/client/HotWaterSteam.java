// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The steam over hot water, over all of it and not only near a warm bed. The client knows the springs' pools already:
 * each spring sends its pool's columns with its chunk, for the water's colour ({@link ClientPoolTint}), and sends none
 * once it is drawn dry. The small pools of acid ground have no spring; they lie on mud pots, so the chunks round the
 * player are looked over one a tick for a mud pot under shallow water, and only a chunk whose palettes hold one is read.
 *
 * <p>What is seen is the water's warmth condensing: more of it in cold air, in rain and at night, and more over a wide
 * pool than a small one, though not in step, as a wide pool would hide itself. Out to {@link #FAR} blocks, thinner with
 * distance, and never more than {@link #MOST} puffs a tick for all the pools together. The game's particle setting is
 * kept to: half of it on "decreased", none on "minimal".</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class HotWaterSteam {

    private HotWaterSteam() {}

    /** How far off a pool still steams, blocks, and how far off it steams in full. */
    static final double FAR = 64.0, FULL = 20.0;
    /** The most puffs a tick, all pools together. A puff lives about five seconds. */
    static final double MOST = 6.0;
    /** Puffs a tick from one column of a small pool in cold air, and the pool's columns past which they grow slower. */
    private static final double EACH = 0.0055, WIDE = 320.0;
    /** The most columns a pool without a spring has; water that goes on past it is a lake or a river over a mud pot. */
    private static final int SHALLOW_MOST = 72;

    /** A pool of the client's: its columns ({@link ClientPoolTint#key}), its water line, and the box round them. */
    record Pool(long[] cells, int y, int minX, int minZ, int maxX, int maxZ) {
        static Pool of(long[] cells, int y) {
            int a = Integer.MAX_VALUE, b = Integer.MAX_VALUE, c = Integer.MIN_VALUE, d = Integer.MIN_VALUE;
            for (long k : cells) {
                int x = (int) (k >> 32), z = (int) k;
                a = Math.min(a, x);
                b = Math.min(b, z);
                c = Math.max(c, x);
                d = Math.max(d, z);
            }
            return new Pool(cells, y, a, b, c, d);
        }

        double distance(double x, double y, double z) {
            double dx = Math.max(0, Math.max(minX - x, x - maxX - 1)), dz = Math.max(0, Math.max(minZ - z, z - maxZ - 1));
            return Math.sqrt(dx * dx + dz * dz + (y - this.y) * (y - this.y));
        }
    }

    /** The acid pools found, by the chunk they were found from. Client thread only. */
    private static final Map<Long, List<Pool>> SHALLOW = new HashMap<>();
    private static ClientLevel seen;
    private static int turn;

    /** How much a pool steams for the air over it: cold, mild or warm country, rain, and the cool of the night. */
    static double air(float temperature, boolean rain, long dayTime) {
        double a = temperature < 0.2f ? 1.0 : temperature < 0.9f ? 0.67 : 0.33;
        if (rain) a *= 1.6;
        long day = Math.floorMod(dayTime, 24000L);
        if (day > 12500L && day < 23500L) a *= 1.4;
        return a;
    }

    /** Puffs a tick from a pool of this many columns: in step with them while it is small, with their root once it is wide. */
    static double puffs(int columns, double air) {
        double n = columns <= WIDE ? columns : Math.sqrt(columns * WIDE);
        return EACH * n * air;
    }

    /** The share of its steam a pool this far off is drawn with: all of it near, half at the farthest, then none. */
    static double seen(double distance) {
        if (distance >= FAR) return 0.0;
        return distance <= FULL ? 1.0 : 1.0 - 0.5 * (distance - FULL) / (FAR - FULL);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != seen) {
            SHALLOW.clear();
            seen = level;
        }
        if (level == null || mc.player == null || mc.isPaused()) return;
        look(level, mc.player.getBlockX() >> 4, mc.player.getBlockZ() >> 4);
        ParticleStatus status = mc.options.particles().get();
        if (status == ParticleStatus.MINIMAL) return;
        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        List<Pool> near = new ArrayList<>();
        for (Pool p : ClientPoolTint.steaming()) if (p.distance(x, y, z) < FAR) near.add(p);
        for (List<Pool> l : SHALLOW.values()) for (Pool p : l) if (p.distance(x, y, z) < FAR) near.add(p);
        if (near.isEmpty()) return;
        double[] rate = new double[near.size()];
        double sum = 0;
        for (int i = 0; i < rate.length; i++) {
            Pool p = near.get(i);
            BlockPos mid = new BlockPos(p.minX + p.maxX >> 1, p.y, p.minZ + p.maxZ >> 1);
            sum += rate[i] = puffs(p.cells.length, air(level.getBiome(mid).value().getBaseTemperature(), level.isRaining(), level.getDayTime()))
                    * seen(p.distance(x, y, z));
        }
        double share = Math.min(1.0, MOST / sum) * (status == ParticleStatus.DECREASED ? 0.5 : 1.0);
        RandomSource r = level.random;
        for (int i = 0; i < rate.length; i++) {
            double n = rate[i] * share;
            int k = (int) n;
            if (r.nextDouble() < n - k) k++;
            for (; k > 0; k--) puff(level, near.get(i), r);
        }
    }

    /**
     * The fastest a puff leaves the water, blocks a tick: hardly at all from a small pool, and up in a low cloud from a
     * wide one, which warms the air over it. So a wide pool's steam stands over its rim and is seen from the side.
     */
    static double lift(int columns) {
        return 0.022 + 0.03 * Math.min(1.0, columns / 600.0);
    }

    /** One puff over a column of the pool picked at random; none where its water froze, was built over or is gone. */
    private static void puff(ClientLevel level, Pool p, RandomSource r) {
        long c = p.cells[r.nextInt(p.cells.length)];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos((int) (c >> 32), p.y, (int) c);
        // The water may stand a block lower in a dry spell.
        if (!level.getFluidState(at).is(FluidTags.WATER) && !level.getFluidState(at.move(0, -1, 0)).is(FluidTags.WATER)) return;
        if (!level.getBlockState(at.move(0, 1, 0)).isAir()) return;
        double x = at.getX() + 0.5 + (r.nextDouble() - 0.5) * 0.9, z = at.getZ() + 0.5 + (r.nextDouble() - 0.5) * 0.9;
        // Past thirty-two blocks the game drops a particle that is not asked for by force.
        level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, at.getY(), z,
                (r.nextDouble() - 0.5) * 0.004, 0.012 + r.nextDouble() * (lift(p.cells.length) - 0.012), (r.nextDouble() - 0.5) * 0.004);
        // The odd bubble breaking at the surface, where the water is being warmed.
        if (r.nextInt(4) == 0) level.addParticle(ParticleTypes.BUBBLE_POP, x, at.getY() - 0.1, z, 0.0, 0.0, 0.0);
    }

    /** Looks over one chunk of those round the player for acid pools, the next one each tick. */
    private static void look(ClientLevel level, int cx, int cz) {
        int r = (int) FAR / 16 + 1, side = 2 * r + 1;
        turn = (turn + 1) % (side * side);
        if (turn == 0) SHALLOW.keySet().removeIf(k -> Math.abs((int) (k >> 32) - cx) > r || Math.abs((int) (long) k - cz) > r);
        int x = cx - r + turn / side, z = cz - r + turn % side;
        LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
        List<Pool> found = chunk == null ? List.of() : shallow(level, chunk);
        if (found.isEmpty()) SHALLOW.remove(ClientPoolTint.key(x, z));
        else SHALLOW.put(ClientPoolTint.key(x, z), found);
    }

    private static List<Pool> shallow(ClientLevel level, LevelChunk chunk) {
        boolean any = false;
        for (LevelChunkSection s : chunk.getSections()) {
            if (!s.hasOnlyAir() && s.getStates().maybeHas(b -> b.is(ModBlocks.MUD_POT.get()))) any = true;
        }
        if (!any) return List.of();
        List<Pool> out = new ArrayList<>();
        Set<Long> done = new HashSet<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        for (int x = x0; x < x0 + 16; x++) {
            for (int z = z0; z < z0 + 16; z++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
                if (!wetPot(level, at, x, y, z) || done.contains(ClientPoolTint.key(x, z)) || ClientPoolTint.has(x, z)) continue;
                long[] cells = flood(level, x, y, z);
                for (long c : cells) done.add(c);
                // A pool over a chunk's edge is told by the chunk that holds its first mud pot, from west to east.
                if (cells.length > 0 && first(level, at, cells, y) == ClientPoolTint.key(x, z)) out.add(Pool.of(cells, y));
            }
        }
        return out;
    }

    private static boolean wetPot(ClientLevel level, BlockPos.MutableBlockPos at, int x, int y, int z) {
        return level.getFluidState(at.set(x, y, z)).is(FluidTags.WATER) && level.getBlockState(at.set(x, y - 1, z)).is(ModBlocks.MUD_POT.get());
    }

    /** The mud pot under a pool that comes first by its place, so that each pool is counted once. */
    private static long first(ClientLevel level, BlockPos.MutableBlockPos at, long[] cells, int y) {
        long best = Long.MAX_VALUE;
        for (long c : cells) {
            int x = (int) (c >> 32), z = (int) c;
            if (!wetPot(level, at, x, y, z)) continue;
            if (best == Long.MAX_VALUE || x < (int) (best >> 32) || x == (int) (best >> 32) && z < (int) best) best = c;
        }
        return best;
    }

    /** The water joined to this column at its height, a block deep; none where it goes on too far to be such a pool. */
    private static long[] flood(ClientLevel level, int x, int y, int z) {
        Set<Long> in = new HashSet<>();
        ArrayDeque<Long> next = new ArrayDeque<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        in.add(ClientPoolTint.key(x, z));
        next.add(ClientPoolTint.key(x, z));
        while (!next.isEmpty()) {
            long c = next.poll();
            for (int[] d : SIDES) {
                int a = (int) (c >> 32) + d[0], b = (int) c + d[1];
                long k = ClientPoolTint.key(a, b);
                if (in.contains(k) || !level.getFluidState(at.set(a, y, b)).is(FluidTags.WATER)) continue;
                if (in.size() >= SHALLOW_MOST) return new long[0];
                in.add(k);
                next.add(k);
            }
        }
        return in.stream().mapToLong(Long::longValue).toArray();
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
}
