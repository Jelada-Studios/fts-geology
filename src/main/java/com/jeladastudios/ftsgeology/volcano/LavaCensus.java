// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * A crater's lava counted from its blocks (round 407, a test tool): of the columns in a disc, how many show open
 * molten lava, crusted molten lava, its hot crust, vanilla lava, set lava and anything else, and how high the lava
 * stands. {@code /geology lava census <x y z> <radius> [every ticks] [times]} logs it as {@code LAVA_CENSUS}, once or
 * again and again, so that a new eruption's first seconds can be followed. It reads only what stands in the world and
 * takes no word of a flow's for it. Nothing runs, and nothing is kept, unless an operator asked for one.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
final class LavaCensus {

    private LavaCensus() {}

    /** One count asked for: where, how wide, how often and how many times more. */
    private static final class Job {
        final ServerLevel level;
        final int x, z, r, every;
        int left;
        final long from;

        Job(ServerLevel level, int x, int z, int r, int every, int left) {
            this.level = level;
            this.x = x;
            this.z = z;
            this.r = r;
            this.every = every;
            this.left = left;
            this.from = level.getGameTime();
        }
    }

    private static final List<Job> JOBS = new ArrayList<>();
    /** Counts under way at once, at most. */
    private static final int MOST_JOBS = 8;

    /** Counts now, and {@code times - 1} times more, every {@code every} ticks. Returns the line logged now. */
    static String ask(ServerLevel level, int x, int z, int r, int every, int times) {
        Job j = new Job(level, x, z, r, Math.max(1, every), times - 1);
        String line = count(j);
        if (j.left > 0 && JOBS.size() < MOST_JOBS) JOBS.add(j);
        return line;
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (JOBS.isEmpty() || event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        for (Iterator<Job> it = JOBS.iterator(); it.hasNext(); ) {
            Job j = it.next();
            if (j.level != level || (level.getGameTime() - j.from) % j.every != 0 || level.getGameTime() == j.from) continue;
            count(j);
            if (--j.left <= 0) it.remove();
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        JOBS.clear();
    }

    private static String count(Job j) {
        int open = 0, crusted = 0, hot = 0, vanilla = 0, rock = 0, other = 0, unloaded = 0, topMost = Integer.MIN_VALUE;
        double sum = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dz = -j.r; dz <= j.r; dz++) {
            for (int dx = -j.r; dx <= j.r; dx++) {
                if (dx * dx + dz * dz > j.r * j.r) continue;
                int x = j.x + dx, z = j.z + dz;
                if (!Loaded.chunk(j.level, x >> 4, z >> 4)) {
                    unloaded++;
                    continue;
                }
                int y = j.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockState s = j.level.getBlockState(m.set(x, y, z));
                if (s.is(ModBlocks.MOLTEN_LAVA.get())) {
                    int st = s.getValue(MoltenLavaBlock.STAGE);
                    if (st == MoltenLavaBlock.OPEN) open++;
                    else if (st == MoltenLavaBlock.CRUSTED) crusted++;
                    else hot++;
                    sum += y + s.getValue(MoltenLavaBlock.LAYERS) / 8.0;
                    topMost = Math.max(topMost, y);
                } else if (s.is(Blocks.LAVA)) {
                    vanilla++;
                } else if (LavaFlow.lidRock(s)) {
                    rock++;
                } else {
                    other++;
                }
            }
        }
        int melt = open + crusted + hot;
        String line = String.format(Locale.ROOT, "LAVA_CENSUS %d,%d r=%d t=%d open=%d crusted=%d hot=%d vanilla=%d rock=%d other=%d "
                        + "unloaded=%d level=%.2f top=%d %s", j.x, j.z, j.r, j.level.getGameTime() - j.from, open, crusted, hot,
                vanilla, rock, other, unloaded, melt == 0 ? 0.0 : sum / melt, melt == 0 ? 0 : topMost, LavaFlows.brief(j.level, j.x, j.z, j.r));
        GeysersMod.LOGGER.info(line);
        return line;
    }
}
