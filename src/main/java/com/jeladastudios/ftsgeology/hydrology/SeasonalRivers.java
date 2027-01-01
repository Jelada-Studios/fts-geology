// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.SereneSeasons;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.weather.RainClimate;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The rivers' high water of their season, where Serene Seasons keeps the seasons. A river fed by snow runs highest as
 * the snow melts at the end of winter and the start of spring -- five or six times its summer flow -- a Mediterranean one
 * in winter, a monsoon one in summer, a tropical one in the wet season. Within its banks a river mostly deepens as its
 * flow grows (at one place depth goes about as the flow to the 0.4, width only to the 0.26; the square root of the flow
 * is the width from river to river downstream): five times the water is about twice as deep. What widens it is the bed
 * it runs in: in summer it keeps to part of it, between gravel bars and low banks, and the high water fills the whole
 * of it, so a 3-block summer river runs 6-7 blocks across in the spring where the banks let it.
 *
 * <p>The water comes up a block, or two at the height of it, over its banks, by the same way as a flood in a long rain
 * (see {@link Floods}), out to its high-water width and no further: in a canyon it hardly widens. It holds while the
 * season does and goes back down after. Only round the players, a few chunks at a look; a creek of a few blocks rises one
 * block at most.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SeasonalRivers {

    private SeasonalRivers() {}

    /** Ticks between looks, the chunks looked at round each player, and how long a rise holds after it was last renewed. */
    private static final int EVERY = 600, REACH = 3, HOLD = 2400, RECEDE = 600;
    /** The most chunks round a player a look reaches, whatever the server's simulation distance. */
    private static final int MOST_REACH = 10;
    /** Under this half width a river is a creek, which rises a block at most. */
    private static final double CREEK_HALF = 3.0;
    /**
     * How far over a river's ground the winter's snow line may stand and the river still be snow-fed: its country rises
     * over it, and the snow on the slopes round it is what melts into it.
     */
    private static final int SNOW_FED_OVER = 40;

    private static long risen;

    /** How many times its summer width a river may run at a rise of one block, and of two, where its banks are low. */
    private static final double WIDER = 1.5, WIDER_HIGH = 2.25;

    /** A season with less than this share of the year's rain is a dry one, when the rivers are down a block. */
    private static final double LOW = 0.45;

    /** Chunks still to be looked at from the last round, a few each tick within the mod's budget. */
    private static final LongArrayFIFOQueue PENDING = new LongArrayFIFOQueue();

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        ServerLevel level = event.getServer().overworld();
        // The high water is laid only where asked for (seasonalHighWater): laid round the players chunk by chunk, it stood a
        // block or two over the water that had not risen, a wall across the river. What was laid before goes down as its
        // hold runs out (Floods).
        if (level == null || !GeyserConfig.SEASONAL_RIVERS.get() || !GeyserConfig.SEASONAL_HIGH_WATER.get()
                || !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater() || !SereneSeasons.active() || HydraulicsHooks.active(level)) return;
        long now = level.getGameTime();
        if (now % EVERY == 0 && PENDING.isEmpty()) {
            LongOpenHashSet seen = new LongOpenHashSet();
            // As far as the chunks round a player are run, not three: a river risen in the chunks near a player and not
            // in the next ones stood a block or two over itself there, a wall of water across it or a raised strip down
            // one bank where it ran along a chunk's edge (round 190).
            int reach = Math.max(REACH, Math.min(MOST_REACH, event.getServer().getPlayerList().getSimulationDistance()));
            for (ServerPlayer p : level.players()) {
                ChunkPos at = p.chunkPosition();
                for (int dx = -reach; dx <= reach; dx++) {
                    for (int dz = -reach; dz <= reach; dz++) {
                        long k = ChunkPos.asLong(at.x + dx, at.z + dz);
                        if (seen.add(k)) PENDING.enqueue(k);
                    }
                }
            }
        }
        if (PENDING.isEmpty()) return;
        double phase = SereneSeasons.phase(level);
        if (Double.isNaN(phase)) {
            PENDING.clear();
            return;
        }
        // A rise lays a few thousand blocks: one look at least, then only while the tick's budget lasts.
        com.jeladastudios.ftsgeology.util.TickBudget.open(event.getServer().getTickCount());
        long deadline = System.nanoTime() + com.jeladastudios.ftsgeology.util.TickBudget.slice(0.1);
        do {
            long k = PENDING.dequeueLong();
            look(level, ChunkPos.getX(k), ChunkPos.getZ(k), phase);
        } while (!PENDING.isEmpty() && System.nanoTime() < deadline);
    }

    /**
     * Blocks the rivers of a place stand over their summer level at a phase of the year: -1, 0, 1 or 2. Snow-fed rivers
     * (a cold winter) peak with the melt; the others with their regime's wet season, and in its dry season (a
     * Mediterranean summer, a monsoon winter, the tropics' dry months) they are down a block.
     */
    public static int stage(ServerLevel level, int x, int z, double phase) {
        return stage(level, x, z, phase, Integer.MIN_VALUE);
    }

    /** The same with the river's ground given; {@link Integer#MIN_VALUE} for the ground as it stands there. */
    private static int stage(ServerLevel level, int x, int z, double phase, int at) {
        RainClimate.Here h = RainClimate.at(level, x, z);
        boolean snowFed;
        if (com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) {
            // In the mod's world, by its climate: snow-fed where the winter's snow line comes down over the river's
            // country. Read off the biome eight blocks over the sea, which in the relief world lies under the ground
            // here, it came out by whatever cave biome stood there, and one river rose two blocks in a world and not
            // at all in the next made from the same seed (round 190).
            com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.At c =
                    com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.at(level, x, z);
            int winter = c.snowLineAt(c.yearAtSea() - c.swing(), x, z, level.getSeaLevel());
            int ground = at != Integer.MIN_VALUE ? at : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            snowFed = winter < ground + SNOW_FED_OVER && h.regime() != RainClimate.Regime.POLAR;
        } else {
            float t = level.getBiome(new BlockPos(x, level.getSeaLevel() + 8, z)).value().getBaseTemperature();
            snowFed = t < 0.5f && h.regime() != RainClimate.Regime.POLAR;
        }
        double flow;
        if (snowFed) {
            // The melt: late winter into mid spring, the most at the turn of the year.
            flow = 1.0 + 4.5 * bump(phase, 0.0, 0.13);
        } else if (h.regime() == RainClimate.Regime.ARID || h.regime() == RainClimate.Regime.POLAR) {
            flow = 1.0;
        } else {
            double season = RainClimate.season(level, x, z);
            if (season < LOW) return -1;
            flow = 1.0 + 3.0 * Math.max(0.0, season - 1.0);
        }
        // The rise is the river getting deeper, as the flow to the 0.4: four times the water is 1.74 times as deep, two
        // blocks more on a river two or three deep; twice the water 1.31 times, about one.
        return flow >= 4.0 ? 2 : flow >= 1.96 ? 1 : 0;
    }

    /**
     * Whether the rivers round a place are down a block in their dry season. The river upkeep takes the top of their
     * water as it goes by and does not lay it again till the season turns; where they were a block deep the bed shows,
     * bars of gravel and sand along the banks.
     */
    public static boolean low(ServerLevel level, int x, int z) {
        return low(level, x, z, Integer.MIN_VALUE);
    }

    /** Whether the rivers follow the seasons here at all. */
    static boolean on() {
        return GeyserConfig.SEASONAL_RIVERS.get() && com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater() && SereneSeasons.active();
    }

    /** The same for a river whose water stands at {@code at} there, whether that place is loaded or not. */
    static boolean low(ServerLevel level, int x, int z, int at) {
        if (!on()) return false;
        double phase = SereneSeasons.phase(level);
        return !Double.isNaN(phase) && stage(level, x, z, phase, at) < 0;
    }

    /** A smooth bump on the year's circle, 1 at {@code centre}, 0 past {@code half} either side. */
    private static double bump(double phase, double centre, double half) {
        double d = Math.abs(phase - centre);
        d = Math.min(d, 1.0 - d);
        if (d >= half) return 0.0;
        double c = Math.cos(d / half * Math.PI / 2);
        return c * c;
    }

    private static void look(ServerLevel level, int cx, int cz, double phase) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) return;
        int stage = stage(level, cx * 16 + 8, cz * 16 + 8, phase);
        if (stage <= 0) return;
        String key = "season " + cx + "," + cz;
        // Already up: it stays so while the season does.
        if (Floods.extend(level, key, HOLD)) return;
        List<BlockPos> tops = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = cx * 16 + lx, z = cz * 16 + lz;
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
                BlockState s = chunk.getBlockState(m.set(x, y, z));
                if (!s.is(ModBlocks.RIVER_WATER.get()) || s.getValue(RiverWaterFluid.FLOW) == 0) continue;
                tops.add(new BlockPos(x, y, z));
            }
        }
        if (tops.isEmpty()) return;
        // A creek rises a block at most. Told by the river's own width, not by how much of it lies in this chunk: a river
        // crossing a chunk's corner rose a block less there than in the next chunk, and stood a block over itself.
        double half = 0;
        for (int i = 0; i < tops.size(); i += Math.max(1, tops.size() / 8)) {
            half = Math.max(half, RiverNetwork.at(tops.get(i).getX(), tops.get(i).getZ()).halfWidth());
        }
        if (half < CREEK_HALF) stage = Math.min(stage, 1);
        BlockPos middle = new BlockPos(cx * 16 + 8, tops.get(0).getY(), cz * 16 + 8);
        // As wide as the season's flow makes the river, and no wider: on a plain a rise left to spread anywhere covered
        // every flat column in reach, a square pool round the head of a river.
        List<LongOpenHashSet> layers = Floods.spread(level, tops, stage, middle, 24, 3000,
                Floods.besideChannel(stage >= 2 ? WIDER_HIGH : WIDER, 0.5));
        if (layers.isEmpty()) return;
        int laid = Floods.surge(level, layers, HOLD, RECEDE, String.format(Locale.ROOT, "the season's high water at %s, +%d",
                middle.toShortString(), stage), key);
        if (laid > 0) risen++;
    }

    public static String summary() {
        return String.format(Locale.ROOT, "seasonal high water: %d river stretches risen", risen);
    }
}
