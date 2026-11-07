package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.CalderaGroundPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

/**
 * The lie of the land round a caldera preview, coarse, for the clients to hide its bombs' smoke behind hills with.
 *
 * <p>The bombs' puffs are drawn after the level, and only the terrain the game itself has drawn hides them: with
 * Distant Horizons the far hills are its own and stand in no depth the puffs are tested against, and a shader pack may
 * hand the late pass a depth of its own, so a trail kilometres off was seen through the ridge in front of it before the
 * eruption itself was. So the client is told the ground, a square of {@link #CELLS} by {@link #CELLS} heights
 * {@link #CELL} blocks apart round the vent (six kilometres across), and tests each puff's line of sight against it
 * (and against the loaded chunks' own heights near by), whatever draws the terrain.</p>
 *
 * <p>The heights are the terrain's own, worked out from the generator without any chunk: in the mod's worlds the
 * ground's broad shape ({@link RawGround#coarseAt}, which leaves out the valleys' cut, so a valley floor reads as the
 * blunt ground over it; in the relief world, where the ground's tile is already built, that tile's own height), in
 * any other the generator's base height, the call the preview's start makes for an unloaded vent. The sea's surface
 * where the ground is under it. They are worked out a few at a time on the server's thread, never more than
 * {@link #BUDGET_NANOS} a tick, and sent to everyone in the dimension once done (and to anyone who comes in after).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class CalderaGround {

    /** Heights a side, and blocks between them. */
    public static final int CELLS = 96, CELL = 64;
    /** The most a tick spends on the heights, nanoseconds: a thirtieth of a tick. */
    private static final long BUDGET_NANOS = 1_500_000L;

    private static final class Job {
        final long seed;
        final int ox, oz;
        final short[] heights = new short[CELLS * CELLS];
        int next;
        boolean sent;

        Job(long seed, BlockPos origin) {
            this.seed = seed;
            this.ox = origin.getX();
            this.oz = origin.getZ();
        }

        boolean done() {
            return next >= heights.length;
        }

        CalderaGroundPacket packet() {
            return new CalderaGroundPacket(seed, ox, oz, CELLS, CELL, heights);
        }
    }

    private static final Map<ServerLevel, Job> JOBS = new HashMap<>();

    private CalderaGround() {}

    /** The x or z of a height's column: {@code origin} the vent's, {@code i} the height's index along that side. */
    public static int column(int origin, int i, int cells, int cell) {
        return origin + (int) Math.round((i - (cells - 1) / 2.0) * cell);
    }

    /** A preview has started at {@code origin}: its ground is worked out, or sent again where it is already known. */
    public static void begin(ServerLevel level, long seed, BlockPos origin) {
        Job job = JOBS.get(level);
        if (job != null && job.seed == seed && job.ox == origin.getX() && job.oz == origin.getZ()) {
            if (job.done()) broadcast(level, job);
            return;
        }
        JOBS.put(level, new Job(seed, origin));
    }

    public static void forget(ServerLevel level) {
        JOBS.remove(level);
    }

    /** A player came into the level while a preview runs: the ground, if it is worked out yet. */
    public static void sync(ServerPlayer player) {
        Job job = JOBS.get(player.serverLevel());
        if (job != null && job.done()) send(player, job);
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        Job job = JOBS.get(level);
        if (job == null || job.sent) return;
        long until = System.nanoTime() + BUDGET_NANOS;
        boolean own = Level.OVERWORLD.equals(level.dimension()) && GeologyWorld.isOwn(level) && RawGround.ready();
        while (!job.done()) {
            int i = job.next % CELLS, j = job.next / CELLS;
            job.heights[job.next++] = (short) Math.max(Short.MIN_VALUE + 1, Math.min(Short.MAX_VALUE,
                    height(level, own, column(job.ox, i, CELLS, CELL), column(job.oz, j, CELLS, CELL))));
            // The clock read every few heights: a coarse one costs some microseconds.
            if ((job.next & 7) == 0 && System.nanoTime() > until) break;
        }
        if (job.done()) broadcast(level, job);
    }

    /** The ground's top at a column, as a heightmap has it (the first block of air over it), or the sea's. */
    private static int height(ServerLevel level, boolean own, int x, int z) {
        double g = Double.NaN;
        if (own) {
            if (RawGround.relief()) g = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundIfTiled(x, z);
            if (Double.isNaN(g)) g = RawGround.coarseAt(x, z);
        }
        int top = Double.isNaN(g)
                ? level.getChunkSource().getGenerator().getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level,
                        level.getChunkSource().randomState())
                : (int) Math.floor(g) + 1;
        return Math.max(top, level.getSeaLevel());
    }

    private static void broadcast(ServerLevel level, Job job) {
        job.sent = true;
        for (ServerPlayer player : level.players()) send(player, job);
    }

    private static void send(ServerPlayer player, Job job) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), job.packet());
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) JOBS.remove(level);
    }
}
