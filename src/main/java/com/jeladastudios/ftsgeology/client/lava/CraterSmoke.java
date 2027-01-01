// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.client.ClientEruptions;
import com.jeladastudios.ftsgeology.client.particle.CraterSmokeParticle;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The thin dark smoke over the lava of a live crater (round 416, the owner's wish): off the whole face of its lake, now
 * here and now there, slow, leaning with the wind the lava's steam goes with.
 *
 * <p>It rises in threads: for some seconds one puff follows another out of the same place, as over a campfire, and then
 * from another place. Single puffs scattered over the lake read as spots on the lava.</p>
 *
 * <p>All of it is this client's: the land it holds round the viewer is looked over for lakes a few rows at a time, one
 * column in every four each way, the whole of it once in {@link #ROUND} ticks. A column is of a lake where the lava goes on
 * at the same height for four blocks to nearly every side, so that a flow's tongue on the flank and the small pools of
 * the plains give none, and a lake closed under a lid of hot crust gives none either. Few puffs are alive at a time,
 * never more than {@link #most} says by the lava steam setting ({@code lavaSteam}); off, there is none.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class CraterSmoke {

    private CraterSmoke() {}

    /** Blocks between two columns looked at, how many of them each way from the viewer, and the row of them that makes. */
    private static final int STEP = 4, OUT = 24, ROW = 2 * OUT + 1;
    /** Ticks in which the whole square is looked over once. */
    static final int ROUND = 40;
    /** How far over or under the viewer a lake's face may lie, blocks. */
    private static final int HEIGHT = 72;
    /** Columns of a lake for each thread of smoke over it, of one too small to reach the cap. */
    private static final double COLUMNS = 90;
    /** Ticks between two puffs of a thread; how long a thread goes on, ticks, at least and at most more. */
    private static final int EVERY = 7, THREAD_LEAST = 160, THREAD_MORE = 240;
    /** Places looked at for a new thread. */
    private static final int PLACES = 8;
    /** Ticks in which the threads that are wanting begin. */
    private static final double BEGIN = 60;
    /** About how many puffs of a thread are alive. */
    static final double THREAD_PUFFS = CraterSmokeParticle.LIFE / EVERY;
    private static final int NONE = Integer.MIN_VALUE;

    /** The heights of the lava found by the look going on, and the corner of its square. */
    private static final int[] face = new int[ROW * ROW];
    private static int cornerX, cornerZ, row = ROW;
    /** The lakes' columns the last whole look found: x, z of each. */
    private static int[] lake = new int[0];
    private static ClientLevel of;

    /** A thread of smoke: where it leaves the lava, until when, which tick of each {@link #EVERY} is its own, how thick. */
    private record Wisp(double x, double z, long until, int beat, float strength) {}

    private static final java.util.List<Wisp> WISPS = new java.util.ArrayList<>();

    /** The most puffs alive at once for a lava steam setting. */
    static int most(ClientConfig.LavaSteam steam) {
        return switch (steam) {
            case OFF -> 0;
            case LOW -> 130;
            case NORMAL -> 400;
            case HIGH -> 700;
        };
    }

    /** How many threads should rise over lakes of {@code columns} columns in sight, by the setting and the game's own. */
    static double wanted(ClientConfig.LavaSteam steam, int columns, double particles) {
        return Math.min(most(steam) / THREAD_PUFFS, columns / COLUMNS) * particles;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != of) {
            of = level;
            lake = new int[0];
            row = ROW;
            WISPS.clear();
        }
        // With the log of the lava's rise on, the lakes are looked for with the smoke off too: it tells of its frame rate.
        if (level == null || mc.isPaused() || most(ClientConfig.LAVA_STEAM.get()) == 0 && !ClientConfig.LAVA_RISE_LOG.get()) return;
        look(level, mc.gameRenderer.getMainCamera().getPosition());
        int found = lake.length / 2;
        if (found == 0) {
            WISPS.clear();
            return;
        }
        double wanted = wanted(ClientConfig.LAVA_STEAM.get(), found * STEP * STEP, ClientEruptions.particleSetting(mc));
        RandomSource rng = level.random;
        long now = level.getGameTime();
        WISPS.removeIf(t -> now >= t.until || t.until - now > THREAD_LEAST + THREAD_MORE);
        // As many begin as end: a thread now and then, and not all at once as the lake comes into sight.
        if (WISPS.size() < Math.ceil(wanted) && rng.nextDouble() < Math.max(wanted - WISPS.size(), 0.5 * wanted) / BEGIN) {
            int at = 2 * rng.nextInt(found);
            // Of a few places the one farthest from the threads there are: by chance alone they stood in bunches, and
            // half the lake had none.
            for (int k = 1; k < PLACES; k++) {
                int other = 2 * rng.nextInt(found);
                if (alone(lake[other], lake[other + 1]) > alone(lake[at], lake[at + 1])) at = other;
            }
            WISPS.add(new Wisp(lake[at] + rng.nextDouble() * STEP, lake[at + 1] + rng.nextDouble() * STEP,
                    now + THREAD_LEAST + rng.nextInt(THREAD_MORE), rng.nextInt(EVERY), rng.nextFloat()));
        }
        int most = most(ClientConfig.LAVA_STEAM.get());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Wisp t : WISPS) {
            if (Math.floorMod(now, EVERY) != t.beat || CraterSmokeParticle.alive(level) >= most) continue;
            // None while a plate of thick crust goes over the place, or the lava has gone from it.
            int y = face(level, m, (int) Math.floor(t.x), (int) Math.floor(t.z));
            if (y == NONE) continue;
            CraterSmokeParticle.puff(level, t.x + (rng.nextDouble() - 0.5) * 0.8, y + 0.2, t.z + (rng.nextDouble() - 0.5) * 0.8,
                    LocalWeather.windX() / 20.0, LocalWeather.windZ() / 20.0, t.strength);
        }
    }

    /** How far a place is from the nearest thread, squared. */
    private static double alone(double x, double z) {
        double least = Double.MAX_VALUE;
        for (Wisp t : WISPS) least = Math.min(least, (t.x - x) * (t.x - x) + (t.z - z) * (t.z - z));
        return least;
    }

    /** A tick's share of the look round the viewer; the last of it puts what was found in the last one's place. */
    private static void look(ClientLevel level, Vec3 eye) {
        if (row >= ROW) {
            row = 0;
            cornerX = (Math.floorDiv((int) Math.floor(eye.x), STEP) - OUT) * STEP;
            cornerZ = (Math.floorDiv((int) Math.floor(eye.z), STEP) - OUT) * STEP;
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int k = 0; k < (ROW + ROUND - 1) / ROUND && row < ROW; k++, row++) {
            for (int j = 0; j < ROW; j++) {
                int y = face(level, m, cornerX + row * STEP, cornerZ + j * STEP);
                face[row * ROW + j] = y != NONE && Math.abs(y - eye.y) <= HEIGHT ? y : NONE;
            }
        }
        if (row < ROW) return;
        it.unimi.dsi.fastutil.ints.IntArrayList out = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int i = 1; i < ROW - 1; i++) {
            for (int j = 1; j < ROW - 1; j++) {
                if (!ofLake(face, ROW, i, j)) continue;
                out.add(cornerX + i * STEP);
                out.add(cornerZ + j * STEP);
            }
        }
        lake = out.toIntArray();
    }

    /** Whether lava lies at a place of the square and at three at least of the four beside it, all much at one height. */
    static boolean ofLake(int[] face, int row, int i, int j) {
        int y = face[i * row + j];
        if (y == NONE) return false;
        int with = 0;
        for (int k = 0; k < 4; k++) {
            int o = face[(i + (k == 0 ? 1 : k == 1 ? -1 : 0)) * row + j + (k == 2 ? 1 : k == 3 ? -1 : 0)];
            if (o != NONE && Math.abs(o - y) <= 1) with++;
        }
        return with >= 3;
    }

    /** The open height over a column whose highest block is lava not under a thick crust; else {@link #NONE}. */
    private static int face(ClientLevel level, BlockPos.MutableBlockPos m, int x, int z) {
        int h = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        if (h <= level.getMinBuildHeight()) return NONE;
        BlockState s = level.getBlockState(m.set(x, h - 1, z));
        if (!MoltenLavaBlock.melt(s)) return NONE;
        return s.getBlock() instanceof MoltenLavaBlock && s.getValue(MoltenLavaBlock.STAGE) == MoltenLavaBlock.HOT_CRUST ? NONE : h;
    }

    /** For the debug screen (F3): puffs alive, their cap, and the lakes' columns found. */
    static String status(ClientLevel level) {
        return CraterSmokeParticle.alive(level) + " puffs alive, cap " + most(ClientConfig.LAVA_STEAM.get()) + ", over " + lake.length / 2 * STEP * STEP
                + " blocks of lake";
    }

    /** Whether any lake is in reach (the debug screen's line). */
    static boolean near() {
        return lake.length > 0;
    }
}
