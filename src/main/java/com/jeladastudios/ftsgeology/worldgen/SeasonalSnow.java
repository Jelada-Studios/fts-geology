package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.SereneSeasons;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.concurrent.atomic.LongAdder;

/**
 * The mountains' snow line through the year, where Serene Seasons keeps the seasons (round 171). The snow the world is
 * made with lies above the summer's line, the line of the warmest months, and stays; vanilla's own snowfall comes and
 * goes with the biome's temperature, which the seasons turn, but it lies the same on a shoulder at the line and a
 * summit far over it. On a real mountain the line comes down through the autumn and the winter, by some hundreds of
 * metres in a continental range, and climbs back through the spring and summer; the snow lies deeper the higher the
 * ground and the deeper the winter.
 *
 * <p>So round the players, in the mod's own worlds, every column of gentle natural ground between the summer's line
 * and the day's line takes layers of snow, one at the day's line and more above it and more at the depth of winter,
 * and as the line climbs back past it the layers go, one at a look. Only between the winter's line and the summer's:
 * the snow of the country below, vanilla's, is left alone, as is the world's own snow above. A few chunks a look,
 * within the mod's tick budget.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SeasonalSnow {

    private SeasonalSnow() {}

    /** Ticks between looks and the chunks looked at round each player. */
    private static final int EVERY = 400, REACH = 4;
    /** Blocks over the day's line a layer more of snow lies, at the normal world's layout, and the most layers laid. */
    private static final int DEEPER = 24, LAYERS_MAX = 4;
    /** Where in the year the warmth peaks, 0 to 1 from the start of early spring: the middle of summer. */
    private static final double WARMEST = 0.375;
    /** The most a column may differ from a neighbour and still take snow, as the world's own snow is laid. */
    private static final int GENTLE = 1;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Chunks still to be looked at from the last round, a few each tick within the mod's budget. */
    private static final LongArrayFIFOQueue PENDING = new LongArrayFIFOQueue();

    /** Columns given a layer, columns that lost one, and columns looked at, since the server started. */
    static final LongAdder LAID = new LongAdder(), MELTED = new LongAdder(), LOOKED = new LongAdder();

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        ServerLevel level = event.getServer().overworld();
        if (level == null || !GeyserConfig.SEASONAL_SNOW.get() || !SereneSeasons.active() || !GeologyWorld.isOwn(level)) return;
        long now = level.getGameTime();
        if (now % EVERY == 0 && PENDING.isEmpty()) {
            LongOpenHashSet seen = new LongOpenHashSet();
            for (ServerPlayer p : level.players()) {
                ChunkPos at = p.chunkPosition();
                for (int dx = -REACH; dx <= REACH; dx++) {
                    for (int dz = -REACH; dz <= REACH; dz++) {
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
        com.jeladastudios.ftsgeology.util.TickBudget.open(event.getServer().getTickCount());
        long deadline = System.nanoTime() + com.jeladastudios.ftsgeology.util.TickBudget.slice(0.1);
        do {
            long k = PENDING.dequeueLong();
            look(level, ChunkPos.getX(k), ChunkPos.getZ(k), phase);
        } while (!PENDING.isEmpty() && System.nanoTime() < deadline);
    }

    /**
     * Queues the chunks within {@code reach} of a chunk for the next looks, as the players' surroundings are queued
     * every {@link #EVERY} ticks: for a command, so a test or a player need not wait for the round. The number queued.
     */
    public static int lookAround(int cx, int cz, int reach) {
        int n = 0;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                PENDING.enqueue(ChunkPos.asLong(cx + dx, cz + dz));
                n++;
            }
        }
        return n;
    }

    /**
     * How far through its swing the year's temperature stands at a phase of it, -1 at the depth of winter to 1 at the
     * height of summer: a cosine round the year, warmest in the middle of summer.
     */
    static double warmth(double phase) {
        return Math.cos(2.0 * Math.PI * (phase - WARMEST));
    }

    private static void look(ServerLevel level, int cx, int cz, double phase) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) return;
        int x0 = cx << 4, z0 = cz << 4, sea = level.getSeaLevel();
        double warmth = warmth(phase);
        double h = TerrainContext.params().horizontal();
        int deeper = Math.max(1, (int) Math.round(DEEPER * h));
        ColumnClimate.At[] corners = ColumnClimate.corners(level, x0, z0);
        // The ground under any snow layer, so a layer laid before is not ground to lay on.
        int[][] ground = new int[16][16];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz);
                while (y > level.getMinBuildHeight() && chunk.getBlockState(at.set(x0 + dx, y, z0 + dz)).is(Blocks.SNOW)) y--;
                ground[dx][dz] = y;
            }
        }
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = x0 + dx, z = z0 + dz, g = ground[dx][dz];
                ColumnClimate.At c = ColumnClimate.blend(corners, dx, dz);
                double year = c.yearAtSea(), swing = c.swing();
                int summer = c.snowLineAt(year + swing, x, z, sea);
                if (g + 1 >= summer) continue;                  // the world's own snow lies here, or will
                int winter = c.snowLineAt(year - swing, x, z, sea);
                if (g + 1 < winter) continue;                   // below the line's lowest: the country's own snow
                LOOKED.increment();
                int today = c.snowLineAt(year + swing * warmth, x, z, sea);
                BlockState top = chunk.getBlockState(at.set(x, g + 1, z));
                if (g + 1 >= today) {
                    // Over the day's line: a layer, more the higher and the deeper the winter.
                    BlockState soil = chunk.getBlockState(at.set(x, g, z));
                    if (!natural(soil) || steep(ground, dx, dz, g)) continue;
                    int want = Math.min(LAYERS_MAX, 1 + (g + 1 - today) / deeper + (warmth < -0.5 ? 1 : 0));
                    int has = top.is(Blocks.SNOW) ? top.getValue(BlockStateProperties.LAYERS) : top.isAir() ? 0 : -1;
                    if (has < 0 || has >= want) continue;
                    at.set(x, g + 1, z);
                    if (has == 0 && !Blocks.SNOW.defaultBlockState().canSurvive(level, at)) continue;
                    level.setBlock(at, Blocks.SNOW.defaultBlockState().setValue(BlockStateProperties.LAYERS, has + 1), FLAGS);
                    if (has == 0 && soil.hasProperty(BlockStateProperties.SNOWY)) {
                        level.setBlock(at.set(x, g, z), soil.setValue(BlockStateProperties.SNOWY, true), FLAGS);
                    }
                    LAID.increment();
                } else if (top.is(Blocks.SNOW)) {
                    // Under the day's line: the layers go, one at a look, where the biome no longer snows.
                    at.set(x, g + 1, z);
                    if (level.getBiome(at).value().coldEnoughToSnow(at)) continue;
                    int has = top.getValue(BlockStateProperties.LAYERS);
                    if (has > 1) {
                        level.setBlock(at, top.setValue(BlockStateProperties.LAYERS, has - 1), FLAGS);
                    } else {
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                        BlockState soil = chunk.getBlockState(at.set(x, g, z));
                        if (soil.hasProperty(BlockStateProperties.SNOWY)) {
                            level.setBlock(at, soil.setValue(BlockStateProperties.SNOWY, false), FLAGS);
                        }
                    }
                    MELTED.increment();
                }
            }
        }
    }

    /** Whether a column's ground stands more than a block from a neighbour's: a slope snow does not lie on. */
    private static boolean steep(int[][] ground, int dx, int dz, int g) {
        int rise = 0;
        rise = Math.max(rise, Math.abs(g - ground[dx > 0 ? dx - 1 : dx + 1][dz]));
        rise = Math.max(rise, Math.abs(g - ground[dx < 15 ? dx + 1 : dx - 1][dz]));
        rise = Math.max(rise, Math.abs(g - ground[dx][dz > 0 ? dz - 1 : dz + 1]));
        rise = Math.max(rise, Math.abs(g - ground[dx][dz < 15 ? dz + 1 : dz - 1]));
        return rise > GENTLE;
    }

    /** Ground the season's snow may lie on: rock, soil and gravel the world made, not water, ice, wood or anything built. */
    private static boolean natural(BlockState s) {
        if (EruptionHandler.isPlayerPlaced(s)) return false;
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.SNOW_BLOCK);
    }

    /** For a test to read: columns in the seasonal band looked at, given a layer and relieved of one. */
    public static String summary() {
        return String.format(java.util.Locale.ROOT, "seasonal snow: %d columns in the band, %d layers laid, %d melted",
                LOOKED.sum(), LAID.sum(), MELTED.sum());
    }
}
