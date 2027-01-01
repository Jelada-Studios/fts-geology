// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.SereneSeasons;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

/**
 * The mountains' snow line through the year, where Serene Seasons keeps the seasons (round 172). The mod lays and melts
 * no snow of its own: it only moves the line between rain and snow. In its own worlds a mountain belt biome's
 * temperature at a height is read off the day's line, warm below it and cold above, so vanilla's weather lets snow fall
 * and lie only above the line, a layer at a time as it rains there, and Serene Seasons' own melting takes the snow
 * below the line away as it climbs, a block here and there. The day's line lies between the summer's and the winter's
 * by the cosine of the year, lowest in the middle of winter; the snow the world was made with, above the summer's line,
 * stays cold the year round. Only the belt biomes: the country below keeps vanilla's and Serene Seasons' own reckoning.
 *
 * <p>Round 171 laid every column of a chunk's band at once every twenty seconds and took it back by its own line, and
 * Serene Seasons melted it by the biome's: the snow went block by block and came back all at once.</p>
 *
 * <p>The melting below the line is the mod's own after all: Serene Seasons leaves the belts alone, their base
 * temperature being over its bound for a biome with seasons (nothing of a mountain belt's snow melted in six minutes of
 * midsummer). So the mod tries a few columns of each chunk round a player every second, as Serene Seasons tries its
 * own, and a snow layer found under the line goes, one layer at a time, seldom in spring and oftener in summer.</p>
 *
 * <p>The server reads the line off the terrain's own climate, for any thread; a client reads the line the server told
 * it for the player's column with the local weather, since it has no terrain of its own.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SeasonLine {

    private SeasonLine() {}

    /** Vanilla's threshold between rain and snow, and how fast the reckoned temperature falls per block over the line. */
    private static final float THRESHOLD = 0.15f, LAPSE = 0.0025f;
    /** Where in the year the warmth peaks, 0 to 1 from the start of early spring: the middle of summer. */
    public static final double WARMEST = 0.375;
    /** How finely the year is cut for the lines' cache: a step of it is a few minutes of play. */
    private static final int BUCKETS = 400;
    private static final int SEA = 63;

    /** The belt biomes, by identity, of every registry seen (a client's and its own server's differ). */
    private static volatile Set<Biome> mountains = Collections.emptySet();
    /** The year's phase as the server has it, NaN where there is no line to move. */
    private static volatile double phase = Double.NaN;
    private static volatile int bucket = -1;
    /** The day's line by quart column, for the bucket of the year it was reckoned in. */
    private static final Long2IntOpenHashMap LINES = new Long2IntOpenHashMap();
    /** By quart column, the day's warmth at the sea (BELT_FACES: the line itself is each block's); under LINES' lock. */
    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap SEAS = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();

    static {
        LINES.defaultReturnValue(Integer.MIN_VALUE);
        SEAS.defaultReturnValue(Double.NaN);
    }

    /**
     * The melting: every {@link #MELT_EVERY} ticks, in the chunks within {@link #MELT_REACH} of a player, {@link #MELT_ROLLS}
     * columns are tried, each melting a layer with a chance of {@link #MELT_LEAST} at the turn of spring rising to
     * {@link #MELT_LEAST} + {@link #MELT_MORE} at the height of summer; none while the year is colder than its mean.
     * Serene Seasons' own rolls are one a tick a chunk at a quarter in summer; this is about half of that.
     */
    private static final int MELT_EVERY = 20, MELT_REACH = 4, MELT_ROLLS = 20;
    private static final double MELT_LEAST = 0.03, MELT_MORE = 0.10;
    /** The chance a tried column takes a layer while it rains on it over the line: vanilla's one in sixteen a tick, over 20 rolls a second. */
    private static final float LAY = 0.0625f;
    private static final int FLAGS = net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE;
    /** Layers laid and melted since the server started, for a command. */
    private static final java.util.concurrent.atomic.LongAdder LAID = new java.util.concurrent.atomic.LongAdder(), MELTED = new java.util.concurrent.atomic.LongAdder();

    /** Learns the belt biomes of a registry: the server's on loading its overworld, a client's on joining. */
    public static void bind(RegistryAccess access) {
        Registry<Biome> registry = access.registryOrThrow(Registries.BIOME);
        Set<Biome> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(mountains);
        for (AltitudeBelts.Belt belt : AltitudeBelts.Belt.values()) {
            Biome biome = registry.get(new ResourceLocation(GeysersMod.MODID, belt.key));
            if (biome != null) set.add(biome);
        }
        // A lake under the glaciers lies among the belts, and its shore has their weather.
        Biome lake = registry.get(new ResourceLocation(GeysersMod.MODID,
                com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.Kind.GLACIAL.key));
        if (lake != null) set.add(lake);
        mountains = set;
    }

    /** Whether a biome is one of the mountain belts the line moves through. */
    public static boolean mountain(Biome biome) {
        return mountains.contains(biome);
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        bind(level.registryAccess());
        bucket = -1;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        phase = Double.NaN;
        bucket = -1;
        synchronized (LINES) {
            LINES.clear();
            SEAS.clear();
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        int tick = event.getServer().getTickCount();
        ServerLevel level = event.getServer().overworld();
        if (tick % 100 == 0) {
            double p = level != null && active(level) ? SereneSeasons.phase(level) : Double.NaN;
            phase = p;
            int b = Double.isNaN(p) ? -1 : (int) (p * BUCKETS);
            if (b != bucket) {
                bucket = b;
                synchronized (LINES) {
                    LINES.clear();
                    SEAS.clear();
                }
            }
        }
        if (level != null && tick % MELT_EVERY == 0 && !Double.isNaN(phase)) melt(level);
    }

    /**
     * The snow of the belts round the players, a few columns of each chunk a second: under the day's line a layer melts
     * here and there, seldom in spring and oftener in summer; over it, while it rains on the chunk, a layer settles as
     * vanilla's own weather would lay it (one column in sixteen a tick), up to the game rule's depth. Serene Seasons
     * leaves the belts alone both ways, their base temperature being over its bound for a biome with seasons: its own
     * rolls melt nothing in them, and vanilla's chunk tick, which it stands in for, lays nothing in them.
     */
    private static void melt(ServerLevel level) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        // A volcanic winter's cold counts in the pass as in the overworld's own tick: without it the line stood where
        // the season put it, the winter's snow under it was melted as fast as it could be laid, and none was laid.
        boolean was = com.jeladastudios.ftsgeology.volcano.preview.WinterGate.within(true);
        try {
            for (net.minecraft.server.level.ServerPlayer p : level.players()) {
                net.minecraft.world.level.ChunkPos c = p.chunkPosition();
                pass(level, c.x, c.z, seen, false);
            }
        } finally {
            com.jeladastudios.ftsgeology.volcano.preview.WinterGate.within(was);
        }
    }

    /**
     * The height the land keeps its snow from in summer at a column, the highest the line stands in the year: the snow
     * and ice the world was made with lie over it. {@code Integer.MIN_VALUE} where the land has no line of its own to
     * tell (not the mod's world, the terrain not bound). Whatever the season and whether or not seasons are kept.
     */
    public static int summerLine(int x, int z) {
        Climate.Sampler sampler = RawGround.climate();
        if (sampler == null || !RawGround.relief()) return Integer.MIN_VALUE;
        ColumnClimate.At c = ColumnClimate.at(sampler, x, z);
        return c.snowLineAt(c.yearAtSea() + c.swing(), x, z, SEA);
    }

    /**
     * The summer's warmth at the sea over a column, {@code NaN} where the land has no line of its own to tell: what
     * {@link #summerLine} reads the line from, for a caller that keeps it by quart ({@link #summerLineAt}).
     */
    public static double summerAtSea(int x, int z) {
        Climate.Sampler sampler = RawGround.climate();
        if (sampler == null || !RawGround.relief()) return Double.NaN;
        ColumnClimate.At c = ColumnClimate.at(sampler, x, z);
        return c.yearAtSea() + c.swing();
    }

    /** The summer snow line at a column from its summer's warmth at the sea ({@link #summerAtSea}): the block's own waver. */
    public static int summerLineAt(double seaC, int x, int z) {
        return com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.snowLine(
                seaC + com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.waver(x, z), SEA, ColumnClimate.metres());
    }

    /**
     * The pass of a second run {@code seconds} times over round a point, for a test without a player: with {@code wet}
     * as if it rained on every chunk. The layers laid and melted by it.
     */
    public static String passFor(ServerLevel level, int x, int z, int seconds, boolean wet) {
        if (Double.isNaN(phase)) return "no season here";
        long laid0 = LAID.sum(), melted0 = MELTED.sum();
        boolean was = com.jeladastudios.ftsgeology.volcano.preview.WinterGate.within(true);
        try {
            for (int i = 0; i < seconds; i++) {
                pass(level, x >> 4, z >> 4, new it.unimi.dsi.fastutil.longs.LongOpenHashSet(), wet);
            }
        } finally {
            com.jeladastudios.ftsgeology.volcano.preview.WinterGate.within(was);
        }
        return String.format(Locale.ROOT, "%d passes%s: %d layers laid, %d melted", seconds, wet ? " in the wet" : "",
                LAID.sum() - laid0, MELTED.sum() - melted0);
    }

    /** One second's rolls over the chunks within {@link #MELT_REACH} of a chunk, each chunk once ({@code seen}). */
    private static void pass(ServerLevel level, int cx, int cz, it.unimi.dsi.fastutil.longs.LongOpenHashSet seen, boolean wet) {
        double w = warmth(phase);
        boolean melting = w > 0.0 || phase <= 0.5;      // the year's cold half, the line coming down: nothing melts
        float melt = (float) (MELT_LEAST + MELT_MORE * Math.max(0.0, w));
        int depth = Math.min(8, level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_SNOW_ACCUMULATION_HEIGHT));
        boolean regional = com.jeladastudios.ftsgeology.weather.Storms.on(level);
        net.minecraft.util.RandomSource rng = level.random;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        {
            net.minecraft.world.level.ChunkPos c = new net.minecraft.world.level.ChunkPos(cx, cz);
            for (int dx = -MELT_REACH; dx <= MELT_REACH; dx++) {
                for (int dz = -MELT_REACH; dz <= MELT_REACH; dz++) {
                    if (!seen.add(net.minecraft.world.level.ChunkPos.asLong(c.x + dx, c.z + dz))) continue;
                    LevelChunk chunk = level.getChunkSource().getChunkNow(c.x + dx, c.z + dz);
                    if (chunk == null) continue;
                    int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
                    boolean raining = depth > 0 && (wet || (regional
                            ? com.jeladastudios.ftsgeology.weather.Storms.intensityAt(level, x0 + 8, z0 + 8) >= com.jeladastudios.ftsgeology.weather.Storms.WET
                            : level.isRaining()));
                    for (int i = 0; i < MELT_ROLLS; i++) {
                        float roll = rng.nextFloat();
                        int lx = rng.nextInt(16), lz = rng.nextInt(16);
                        int x = x0 + lx, z = z0 + lz;
                        // The block over the highest that blocks motion: air, or the snow layer lying there, as
                        // vanilla's chunk tick reads it (a layer of snow blocks no motion and is not in the map).
                        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, lx, lz) + 1;
                        BlockState top = chunk.getBlockState(at.set(x, y, z));
                        // Two layers and more do block motion and are in the map: the snow is the block itself then.
                        BlockState below = chunk.getBlockState(at.set(x, y - 1, z));
                        if (top.isAir() && below.is(Blocks.SNOW)) {
                            y--;
                            top = below;
                        }
                        at.set(x, y, z);
                        boolean snow = top.is(Blocks.SNOW);
                        if (!snow && !top.isAir()) continue;
                        Biome biome = level.getBiome(at).value();
                        if (!mountain(biome)) continue;
                        if (biome.coldEnoughToSnow(at)) {
                            if (!raining || roll >= LAY) continue;
                            // None on a cliff (SteepSnow): its rock shows through the winter.
                            if (SteepSnow.bare(level, at)) continue;
                            // None round a hot radiator (round 277): it would only be melted again. A runtime rule,
                            // like the rest of this pass; nothing at generation changes.
                            if (!com.jeladastudios.ftsgeology.heating.RadiatorIndex.isEmpty(level)
                                    && com.jeladastudios.ftsgeology.heating.RadiatorIndex.stopsSnow(level, at)) continue;
                            // Nor by a spring's bed or a geyser, nor on warm ground and deeper than the belt round it (WarmGround):
                            // what falls as weather is refused there too, and this pass would lay what they melt.
                            if (com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse.bedNear(level, at)
                                    || com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity.anyWithin(level, x, z,
                                            com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity.THAW_REACH)
                                    || WarmGround.keepsSnowOff(level, at)) continue;
                            if (snow) {
                                int layers = top.getValue(BlockStateProperties.LAYERS);
                                if (layers >= depth) continue;
                                level.setBlock(at, top.setValue(BlockStateProperties.LAYERS, layers + 1), FLAGS);
                            } else {
                                if (!Blocks.SNOW.defaultBlockState().canSurvive(level, at) || level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, at) >= 10) continue;
                                level.setBlock(at, Blocks.SNOW.defaultBlockState(), FLAGS);
                                BlockState soil = chunk.getBlockState(at.set(x, y - 1, z));
                                if (soil.hasProperty(BlockStateProperties.SNOWY) && !soil.getValue(BlockStateProperties.SNOWY)) {
                                    level.setBlock(at, soil.setValue(BlockStateProperties.SNOWY, true), FLAGS);
                                }
                            }
                            LAID.increment();
                        } else if (snow && melting && roll < melt) {
                            int layers = top.getValue(BlockStateProperties.LAYERS);
                            if (layers > 1) {
                                level.setBlock(at, top.setValue(BlockStateProperties.LAYERS, layers - 1), FLAGS);
                            } else {
                                level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                                BlockState soil = chunk.getBlockState(at.set(x, y - 1, z));
                                if (soil.hasProperty(BlockStateProperties.SNOWY) && soil.getValue(BlockStateProperties.SNOWY)) {
                                    level.setBlock(at, soil.setValue(BlockStateProperties.SNOWY, false), FLAGS);
                                }
                            }
                            MELTED.increment();
                        }
                    }
                }
            }
        }
    }

    /** Whether the line moves in a level: the seasons kept, the setting on, the mod's own world. */
    public static boolean active(ServerLevel level) {
        return GeyserConfig.SEASONAL_SNOW.get() && SereneSeasons.active() && GeologyWorld.isOwn(level);
    }

    /**
     * How far through its swing the year's temperature stands at a phase of it, -1 at the depth of winter to 1 at the
     * height of summer: a cosine round the year, warmest in the middle of summer.
     */
    static double warmth(double phase) {
        return Math.cos(2.0 * Math.PI * (phase - WARMEST));
    }

    /**
     * How far through its swing the year stands today, as the line reckons it: 1 where the line does not move (no
     * seasons, the setting off, not the mod's world), for the line stands at the summer's there and has no other day.
     */
    public static double warmthToday() {
        double p = phase;
        return Double.isNaN(p) ? 1.0 : warmth(p);
    }

    /**
     * The day's snow line over a column, blocks, as the server reckons it: the summer's line at the height of summer,
     * the winter's at its depth, between by the year's cosine. {@code Integer.MIN_VALUE} where the line does not move
     * (no seasons, the setting off, not the mod's world, the terrain not bound). Any thread; cached by quart column.
     */
    public static int lineAt(int x, int z) {
        double p = phase;
        if (Double.isNaN(p)) return Integer.MIN_VALUE;
        Climate.Sampler sampler = RawGround.climate();
        if (sampler == null) return Integer.MIN_VALUE;
        long key = ((long) (x >> 2) << 32) ^ ((z >> 2) & 0xFFFFFFFFL);
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BELT_FACES)) {
            // The lines follow the ground's faces now and differ more from block to block: the quart keeps its climate
            // (the day's warmth at the sea), and each block its own waver, as the snow the world was made with has it.
            // Kept whole by quart, the line was its first asker's, and each summer's thaw cut the snow's edge to steps.
            double seaC;
            synchronized (LINES) {
                seaC = SEAS.get(key);
            }
            if (Double.isNaN(seaC)) {
                ColumnClimate.At at = ColumnClimate.at(sampler, x, z);
                seaC = at.yearAtSea() + at.swing() * warmth(p);
                synchronized (LINES) {
                    SEAS.put(key, seaC);
                }
            }
            return com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.snowLine(
                    seaC + com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.waver(x, z), SEA, ColumnClimate.metres());
        }
        synchronized (LINES) {
            int hit = LINES.get(key);
            if (hit != Integer.MIN_VALUE) return hit;
        }
        ColumnClimate.At c = ColumnClimate.at(sampler, x, z);
        int line = c.snowLineAt(c.yearAtSea() + c.swing() * warmth(p), x, z, SEA);
        synchronized (LINES) {
            LINES.put(key, line);
        }
        return line;
    }

    /**
     * The temperature of a mountain belt at a block for vanilla's rain or snow, by the day's line: NaN where the line
     * has nothing to say (not a belt, or no line here) and the biome's own reckoning stands. On the client the line is
     * the one told for the player's column.
     */
    public static float temperature(Biome biome, BlockPos pos) {
        Set<Biome> m = mountains;
        if (m.isEmpty() || !m.contains(biome)) return Float.NaN;
        int line = Thread.currentThread() == LocalWeather.clientThread() ? LocalWeather.snowLine() : lineAt(pos.getX(), pos.getZ());
        if (line == Integer.MIN_VALUE) return Float.NaN;
        return Mth.clamp(THRESHOLD + (line - pos.getY()) * LAPSE, -0.5f, 2.0f);
    }

    /** The lines over a column, for a command: the summer's, the winter's and the day's, and the year's phase. */
    public static String describe(ServerLevel level, int x, int z) {
        if (!active(level)) return "snow line: fixed (no seasons here)";
        Climate.Sampler sampler = RawGround.climate();
        double p = phase;
        if (sampler == null || Double.isNaN(p)) return "snow line: not reckoned yet";
        ColumnClimate.At c = ColumnClimate.at(sampler, x, z);
        double year = c.yearAtSea(), swing = c.swing();
        int summer = c.snowLineAt(year + swing, x, z, SEA), winter = c.snowLineAt(year - swing, x, z, SEA);
        // What the weather would do at the ground here now, for a test: the pieces vanilla's chunk tick asks.
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos at = new BlockPos(x, top, z);
        var holder = level.getBiome(at);
        Biome biome = holder.value();
        String probe = String.format(Locale.ROOT, "; at %d: biome %s (belt %b, tropical to SS %b), line temperature %.2f, cold %b, shouldSnow %b, "
                        + "rain here %.2f, world raining %b, accumulation %d",
                top, holder.unwrapKey().map(k -> k.location().toString()).orElse("?"), mountain(biome), SereneSeasons.tropical(holder),
                temperature(biome, at), biome.coldEnoughToSnow(at), biome.shouldSnow(level, at),
                com.jeladastudios.ftsgeology.weather.Storms.intensityAt(level, x, z), level.isRaining(),
                level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_SNOW_ACCUMULATION_HEIGHT));
        return String.format(Locale.ROOT, "snow line here: summer %d, winter %d, today %d (year %.3f, warmth %.2f); %d layers laid, %d melted%s",
                summer, winter, lineAt(x, z), p, warmth(p), LAID.sum(), MELTED.sum(), probe);
    }

    /**
     * The snow lying round a point, for a test: in the loaded chunks within {@code half} blocks, the columns topped with
     * a snow layer by 32-block band of height and against the day's line, the layers in all, the snow blocks, and the
     * flowers and other small plants standing, which the snow must not have taken.
     */
    public static String survey(ServerLevel level, int x, int z, int half) {
        int cx0 = (x - half) >> 4, cx1 = (x + half) >> 4, cz0 = (z - half) >> 4, cz1 = (z + half) >> 4;
        TreeMap<Integer, int[]> bands = new TreeMap<>();
        int columns = 0, layered = 0, layers = 0, blocks = 0, flowers = 0, plants = 0, overLine = 0, underLine = 0, chunks = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                chunks++;
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int bx = (cx << 4) + dx, bz = (cz << 4) + dz;
                        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz);
                        BlockState s = chunk.getBlockState(at.set(bx, top, bz));
                        columns++;
                        int band = Math.floorDiv(top, 32) * 32;
                        int[] b = bands.computeIfAbsent(band, k -> new int[2]);
                        b[0]++;
                        if (s.is(Blocks.SNOW)) {
                            layered++;
                            layers += s.getValue(BlockStateProperties.LAYERS);
                            b[1]++;
                            int line = lineAt(bx, bz);
                            if (line != Integer.MIN_VALUE) {
                                if (top >= line) overLine++;
                                else underLine++;
                            }
                        } else if (s.is(Blocks.SNOW_BLOCK)) {
                            blocks++;
                        } else if (s.is(BlockTags.FLOWERS)) {
                            flowers++;
                        } else if (s.getBlock() instanceof BushBlock) {
                            plants++;
                        }
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT,
                "snow survey, %d chunks, %d columns: %d topped with snow layers (%d layers; %d over the day's line, %d under), "
                        + "%d snow blocks on top, %d flowers, %d other small plants; by band:", chunks, columns, layered, layers,
                overLine, underLine, blocks, flowers, plants));
        for (var e : bands.entrySet()) {
            sb.append(String.format(Locale.ROOT, " y%d %d/%d", e.getKey(), e.getValue()[1], e.getValue()[0]));
        }
        return sb.toString();
    }
}
