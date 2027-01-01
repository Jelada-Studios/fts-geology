// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Extra random ticks for the plants that never ask the crop event.
 *
 * <p>The rich soils (VolcanicSoil, AlluvialSoil) speed a plant by letting it grow besides its own roll when its random
 * tick asks the game's crop event. Some other mods' plants grow in a random tick of their own and never ask it:
 * Vinery's grape bushes, Farm &amp; Charm's lettuce, onions and tomatoes. The soil cannot let those grow besides, so
 * instead they are given a few more random ticks, as many on average as the soil's rate asks: a plant on soil that
 * doubles growth gets one more random tick for each the game gives it. The tick goes through the block's own
 * {@code randomTick}, so the mod's own rules still decide whether it grows, and so do Serene Seasons' seasons (its
 * mixin sits on the same method, BlockStateBase.randomTick, and holds back or cancels our tick as it does the game's).
 * A winter's cold and a dry or salt field take their share of the extra ticks, as they take theirs of the event's
 * growths (VolcanicWinter.cropPace, SoilWater.letThrough).</p>
 *
 * <p>A plant that asks the crop event is left to it and never given both. The plants seen asking it are learned as the
 * game's own random ticks fire the event (and Farmer's Delight's and Farmer's Respite's, CropRolls, are known from the
 * start); a plant first met inside a tick given here that asks it is refused that growth ({@link #guard}, the first
 * listener of all) and learned, so each kind gets at most one such tick in a server's run.</p>
 *
 * <p>Where: round each player who is not a spectator, in the chunks whose middle is within the game's own 128 blocks
 * for random ticks, and only while the soil is rich somewhere round them. Each such chunk is visited once a second (the
 * chunks spread over the second by {@link #phase}); a visit tries {@link #draws} columns at random, looks for a tagged
 * plant on the top of each (the heightmap that sees through leaves) rooted in soil as the event path asks
 * (VolcanicSoil.rooted), and gives each block of it its tick with the chance {@link #accept}, so that over many visits
 * each plant gets just {@code m - 1} extra random ticks for each of the game's, for every rate {@code m} up to the
 * highest the settings allow ({@link #bound}). Two gates keep the cost down where there is nothing to do: a player's,
 * the soil read on a 5 x 5 grid round them every five seconds (points in chunks not loaded are left out, so no biome
 * is worked out on the server's thread), and a chunk's, the soil read at its middle and corners every half a minute or
 * so.</p>
 *
 * <p>What it cannot reach: a plant under a solid roof is under the heightmap and is not found (the event's plants are
 * not touched by that: the game ticks them anywhere). A glass roof is looked through, up to {@link #UNDER_GLASS}
 * blocks of glass and air, so a glasshouse's plants are found. With randomTickSpeed above about 100 every
 * column is already tried once a visit and the bonus falls short. All on the server's thread, in the overworld's tick;
 * no chunk is loaded and no block outside the column's own chunk is read here (the plant's own random tick reads round
 * it as it would in the game's).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class FertileTicks {

    private FertileTicks() {}

    /** Ticks between two visits of a chunk; chunks are spread over them by phase(). */
    static final int PERIOD = 20;
    /** How far out from a player it looks, chunks. */
    static final int REACH = 8;
    /** The game's own reach for random ticks round a player, blocks to a chunk's middle. */
    static final int BLOCKS = 128;
    /** The player's gate: a grid of points this far apart, GRID_HALF each way round them, asked every GATE_EVERY ticks. */
    static final int GRID = 64, GRID_HALF = 2, GATE_EVERY = 100;
    /** How long a chunk's gate is kept, ticks, and its spread (so chunks are not all asked again on one tick). */
    static final int CHUNK_GATE = 600, CHUNK_GATE_SPREAD = 100;
    /** Ticks between two trims of the gates gone stale; sooner once there are more than MOST_GATES. */
    static final int TRIM_EVERY = 1200, MOST_GATES = 16_384;
    /** Most passes one {@code /geology fertile run} makes (each a second's worth on every chunk near). */
    static final int RUN_MOST = 200;
    /** A chunk's columns where its gate reads the soil: the middle and the four corners, x and z by turns. */
    private static final int[] SPOTS = {8, 8, 0, 0, 15, 0, 0, 15, 15, 15};

    /** Plants seen asking the crop event (in any crop event in the world, and CropRolls' list): never ticked here. */
    private static final Set<Block> FIRES_EVENT = ConcurrentHashMap.newKeySet();
    /** Plants whose random tick threw when given by this: never given another. */
    private static final Set<Block> BROKEN = ConcurrentHashMap.newKeySet();
    /** True while this gives a random tick (server thread only): a crop event inside it is refused. */
    private static boolean ticking;
    /** Set by guard when it refused a crop event inside the tick being given. */
    private static boolean refusedInTick;
    /** Whether CropRolls' plants have been put among FIRES_EVENT. */
    private static volatile boolean seeded;
    /** Chunk to gate(until, open); player to the same. Server thread. */
    private static final Long2LongOpenHashMap CHUNK_GATES = new Long2LongOpenHashMap();
    private static final Map<UUID, Long> PLAYER_GATES = new HashMap<>();
    private static long nextTrim, lastTrim;

    static {
        CHUNK_GATES.defaultReturnValue(-1L);
    }

    /**
     * Counts of the work: columns tried, plants found, plant blocks left to the crop event, ticks given, ticks the plant
     * changed in, crop events refused inside a tick; and the passes made and the time they took.
     */
    static final class Counts {
        long sampled, plants, event, ticked, grew, refused, passes, nanos;
    }

    /** Totals since the server started. Server thread. */
    private static final Counts TOTAL = new Counts();

    // ---- The game's events -------------------------------------------------------------------------------------------

    /** Learns which plants ask the crop event, and refuses one asked inside a tick given here (HIGHEST, before all). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void guard(BlockEvent.CropGrowEvent.Pre e) {
        Block b = e.getState().getBlock();
        if (!FIRES_EVENT.contains(b)) FIRES_EVENT.add(b);
        if (ticking && e.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
            e.setResult(Event.Result.DENY);
            refusedInTick = true;
        }
    }

    /** Every tick at the end of the overworld's: the chunks whose turn it is round each player. */
    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.level instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        pass(level, level.getGameTime());
    }

    // ---- The pass ----------------------------------------------------------------------------------------------------

    /** The game's random tick speed here when extra ticks are to be given, else 0. */
    private static int speedIfOn(ServerLevel level) {
        if (!GeyserConfig.VOLCANIC_SOIL_EXTRA_TICKS.get() || level.dimension() != Level.OVERWORLD || bound() <= 1.0) return 0;
        return Math.max(0, level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING));
    }

    /** Puts the plants CropRolls knows among those that ask the crop event (they all do), once. */
    private static void seed() {
        if (seeded) return;
        FIRES_EVENT.addAll(CropRolls.blocks().keySet());
        seeded = true;
    }

    static void pass(ServerLevel level, long now) {
        int speed = speedIfOn(level);
        if (speed <= 0) return;
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return;
        long t0 = System.nanoTime();
        seed();
        double bound = bound();
        int turn = (int) Math.floorMod(now, (long) PERIOD);
        LongOpenHashSet seen = players.size() > 1 ? new LongOpenHashSet() : null;
        for (ServerPlayer p : players) {
            if (p.isSpectator() || !playerOpen(level, p, now)) continue;
            int pcx = p.getBlockX() >> 4, pcz = p.getBlockZ() >> 4;
            double px = p.getX(), pz = p.getZ();
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dz = -REACH; dz <= REACH; dz++) {
                    int cx = pcx + dx, cz = pcz + dz;
                    if (phase(cx, cz) != turn) continue;
                    double mx = cx * 16 + 8 - px, mz = cz * 16 + 8 - pz;
                    if (mx * mx + mz * mz >= (double) BLOCKS * BLOCKS) continue;
                    long key = ChunkPos.asLong(cx, cz);
                    if (seen != null && !seen.add(key)) continue;
                    // The game's own two tests before it ticks a chunk's blocks.
                    if (!level.shouldTickBlocksAt(key) || !level.isNaturalSpawningAllowed(new ChunkPos(cx, cz))) continue;
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null || !chunkOpen(level, chunk, now)) continue;
                    chunk(level, chunk, bound, speed, TOTAL);
                }
            }
        }
        if (now >= nextTrim || CHUNK_GATES.size() > MOST_GATES && now >= lastTrim + GATE_EVERY) trim(now);
        TOTAL.passes++;
        TOTAL.nanos += System.nanoTime() - t0;
    }

    /** Drops the gates gone stale, and with them those of players gone and chunks no longer visited. */
    private static void trim(long now) {
        CHUNK_GATES.long2LongEntrySet().removeIf(g -> stale(g.getLongValue(), now));
        PLAYER_GATES.values().removeIf(g -> stale(g, now));
        lastTrim = now;
        nextTrim = now + TRIM_EVERY;
    }

    /**
     * Whether the soil is rich anywhere round a player: read on a grid of points round them, every GATE_EVERY ticks.
     * A point in a chunk not loaded is left out (the game does not tick its blocks, and its biome would be worked out
     * here on the server's thread).
     */
    static boolean playerOpen(ServerLevel level, ServerPlayer p, long now) {
        Long g = PLAYER_GATES.get(p.getUUID());
        if (g != null && !stale(g, now)) return open(g);
        boolean open = false;
        int px = p.getBlockX(), pz = p.getBlockZ();
        for (int i = -GRID_HALF; i <= GRID_HALF && !open; i++) {
            for (int j = -GRID_HALF; j <= GRID_HALF; j++) {
                int x = px + i * GRID, z = pz + j * GRID;
                if (!Loaded.at(level, x, z)) continue;
                // At the ground, not the player's own height: biomes are three-dimensional, and a player mining under
                // a volcanic vineyard would read a cave biome there and shut the gate for the plants above.
                int gy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (VolcanicSoil.rate(level, new BlockPos(x, gy, z)) > 1.0) {
                    open = true;
                    break;
                }
            }
        }
        PLAYER_GATES.put(p.getUUID(), gate(now + GATE_EVERY, open));
        return open;
    }

    /**
     * Whether the soil is rich anywhere in a chunk: read at its middle and four corners on the ground, kept for about
     * half a minute. Fresh ash shuts it; ash turning two days old opens it again within that time.
     */
    static boolean chunkOpen(ServerLevel level, LevelChunk chunk, long now) {
        long key = chunk.getPos().toLong();
        long g = CHUNK_GATES.get(key);
        if (g >= 0 && !stale(g, now)) return open(g);
        boolean open = false;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        for (int k = 0; k < SPOTS.length && !open; k += 2) {
            int lx = SPOTS[k], lz = SPOTS[k + 1];
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz) + 1;
            open = VolcanicSoil.rate(level, new BlockPos(x0 + lx, y, z0 + lz)) > 1.0;
        }
        CHUNK_GATES.put(key, gate(now + CHUNK_GATE + level.random.nextInt(CHUNK_GATE_SPREAD + 1), open));
        return open;
    }

    /**
     * One visit of a chunk: tries {@link #draws} columns at random and gives the tagged plants on top of them their
     * extra random ticks. The column never leaves the chunk.
     */
    static void chunk(ServerLevel level, LevelChunk chunk, double bound, int speed, Counts c) {
        RandomSource rng = level.random;
        int n = count(draws(bound, speed, PERIOD), rng.nextDouble());
        if (n <= 0) return;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        int minY = level.getMinBuildHeight(), maxY = level.getMaxBuildHeight() - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < n; i++) {
            int lx = rng.nextInt(16), lz = rng.nextInt(16);
            int x = x0 + lx, z = z0 + lz;
            c.sampled++;
            // The top block that stops movement, leaves left out: a plant without a box stands on it, or is it.
            int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz);
            if (top < minY || top >= maxY) continue;
            top = underGlass(chunk, m, x, z, top, minY);
            int y = top + 1;
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!VolcanicSoil.fertile(s)) {
                y = top;
                s = chunk.getBlockState(m.set(x, y, z));
                if (!VolcanicSoil.fertile(s)) continue;
            }
            int foot = y;
            while (foot - 1 > minY && y - foot < VolcanicSoil.STACK - 1
                    && VolcanicSoil.fertile(chunk.getBlockState(m.set(x, foot - 1, z)))) {
                foot--;
            }
            if (!VolcanicSoil.soil(chunk.getBlockState(m.set(x, foot - 1, z)))) continue;
            int head = y;
            while (head < maxY && head - foot < VolcanicSoil.STACK - 1
                    && VolcanicSoil.fertile(chunk.getBlockState(m.set(x, head + 1, z)))) {
                head++;
            }
            double rate = Double.NaN;
            for (int yy = foot; yy <= head; yy++) {
                // Each block of the plant is its own random tick, as in the game's.
                BlockState p = chunk.getBlockState(m.set(x, yy, z));
                if (!p.isRandomlyTicking() || !VolcanicSoil.fertile(p)) continue;
                Block b = p.getBlock();
                if (FIRES_EVENT.contains(b) || BROKEN.contains(b)) {
                    c.event++;
                    continue;
                }
                c.plants++;
                if (Double.isNaN(rate)) rate = effective(level, new BlockPos(x, foot, z));
                if (rate <= 1.0 || rng.nextDouble() >= accept(rate, bound)) continue;
                BlockPos pos = new BlockPos(x, yy, z);
                refusedInTick = false;
                ticking = true;
                try {
                    p.randomTick(level, pos, level.random);
                } catch (RuntimeException ex) {
                    if (BROKEN.add(b)) {
                        GeysersMod.LOGGER.warn("Extra random tick of {} at {} failed; it gets no more: {}",
                                BuiltInRegistries.BLOCK.getKey(b), pos.toShortString(), ex.toString());
                    }
                } finally {
                    ticking = false;
                }
                c.ticked++;
                if (refusedInTick) c.refused++;
                if (chunk.getBlockState(pos) != p) c.grew++;
            }
        }
    }

    /** How many blocks of glass roof and the air under it the column search looks through to a glasshouse's beds. */
    static final int UNDER_GLASS = 16;

    /** In a class of its own so the pure helpers above load (and test) without the game's registries. */
    private static final class Glass {
        static final net.minecraft.tags.TagKey<Block> GREENHOUSE = net.minecraft.tags.TagKey.create(
                net.minecraft.core.registries.Registries.BLOCK, new net.minecraft.resources.ResourceLocation("sereneseasons", "greenhouse_glass"));
    }

    private static boolean glass(BlockState s) {
        return s.is(net.minecraftforge.common.Tags.Blocks.GLASS) || s.is(net.minecraftforge.common.Tags.Blocks.GLASS_PANES)
                || s.is(Glass.GREENHOUSE);
    }

    /**
     * The top block under a glass roof: where the column's top is glass, down through glass and air (at most
     * {@link #UNDER_GLASS} blocks) to the first block that is neither, which the search then treats as the top. Any
     * other top is given back as it is. Reads only the column's own chunk.
     */
    static int underGlass(LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int top, int minY) {
        if (!glass(chunk.getBlockState(m.set(x, top, z)))) return top;
        int y = top - 1;
        for (int k = 0; k < UNDER_GLASS && y > minY; k++, y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!s.isAir() && !glass(s)) return y;
        }
        return top;
    }

    /**
     * A plant's rate with what would refuse its growth: the soil's, the volcanic winter's pace, a dry or salt field.
     * {@code foot} is the plant's lowest block, as the event asks at the crop's own place and the field is under it.
     */
    static double effective(ServerLevel level, BlockPos foot) {
        double soil = VolcanicSoil.rate(level, foot);
        if (soil <= 1.0) return soil;
        return combine(soil,
                com.jeladastudios.ftsgeology.volcano.preview.VolcanicWinter.cropPace(level, foot),
                SoilWater.letThrough(level, foot));
    }

    /**
     * The highest rate any place can have now: the floodplain's setting, the volcano's with warm ground, at most
     * VolcanicSoil.MOST; 1 when both are off.
     */
    static double bound() {
        return bound(GeyserConfig.ALLUVIAL_CROP_GROWTH.get(), GeyserConfig.VOLCANIC_CROP_GROWTH.get());
    }

    // ---- Pure, unit-tested -------------------------------------------------------------------------------------------

    /** The highest rate for the two settings: see {@link #bound()}. */
    static double bound(double alluvial, double volcanic) {
        double a = alluvial > 1.0 ? alluvial : 1.0;
        double v = volcanic > 1.0 ? Math.min(VolcanicSoil.MOST, volcanic * VolcanicSoil.WARM) : 1.0;
        return Math.max(a, v);
    }

    /**
     * Columns of a chunk to try per visit so that bound - 1 extra ticks fall on each column for each of the game's
     * random ticks: the game gives a block speed / 4096 random ticks a tick, so speed * period / 4096 a visit. Held to
     * {@link #MOST_DRAWS} a visit: at a raised randomTickSpeed the game's own ticks already grow plants fast, and the
     * bonus falling short there costs less than thousands of columns a tick round every player.
     */
    static double draws(double bound, int speed, int period) {
        return Math.min(MOST_DRAWS, 256.0 * Math.max(0.0, bound - 1.0) * speed * period / 4096.0);
    }

    /** The most columns of a chunk tried in one visit; the default randomTickSpeed needs under ten. */
    static final double MOST_DRAWS = 64.0;

    /** A whole count with the expectation given: the whole part, and one more with the fraction's chance. */
    static int count(double expected, double roll) {
        int n = (int) expected;
        return roll < expected - n ? n + 1 : n;
    }

    /** The chance a plant found is given its tick, so that it gets m - 1 extra ticks for each of the game's. */
    static double accept(double m, double bound) {
        if (bound <= 1.0) return 0.0;
        return Math.max(0.0, Math.min(1.0, (m - 1.0) / (bound - 1.0)));
    }

    /** A chunk's turn among PERIOD ticks; 3 and 7 are prime to 20, so a player's chunks spread evenly. */
    static int phase(int cx, int cz) {
        return Math.floorMod(3 * cx + 7 * cz, PERIOD);
    }

    /** The rate left once a winter's pace and a field's share let through are taken: soil * pace * through. */
    static double combine(double soil, double pace, double through) {
        return soil * pace * through;
    }

    /** A gate as kept: the tick it is good until, and whether it is open. */
    static long gate(long until, boolean open) {
        return until << 1 | (open ? 1L : 0L);
    }

    static boolean open(long gate) {
        return (gate & 1L) != 0;
    }

    /** Whether a gate is no longer good at {@code now}. */
    static boolean stale(long gate, long now) {
        return (gate >> 1) <= now;
    }

    // ---- Reports -----------------------------------------------------------------------------------------------------

    public static String summary() {
        Counts t = TOTAL;
        return String.format(Locale.ROOT, "fertile ticks: %d columns, %d plants, %d left to the crop event, %d ticks given,"
                        + " %d grew, %d refused; %.1f us a tick over %d ticks; broken %s",
                t.sampled, t.plants, t.event, t.ticked, t.grew, t.refused, micros(t), t.passes, brokenIds());
    }

    public static boolean any() {
        return TOTAL.sampled + TOTAL.refused > 0;
    }

    /** Clears the counts and the gates; the plants learned stay, being the game's blocks. */
    public static void clear() {
        Counts t = TOTAL;
        t.sampled = t.plants = t.event = t.ticked = t.grew = t.refused = t.passes = t.nanos = 0;
        CHUNK_GATES.clear();
        PLAYER_GATES.clear();
        nextTrim = lastTrim = 0;
        ticking = false;
    }

    private static double micros(Counts c) {
        return c.passes <= 0 ? 0.0 : c.nanos / 1000.0 / c.passes;
    }

    private static String brokenIds() {
        Set<String> ids = new TreeSet<>();
        for (Block b : BROKEN) ids.add(String.valueOf(BuiltInRegistries.BLOCK.getKey(b)));
        return ids.isEmpty() ? "none" : String.join(", ", ids);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    /**
     * {@code /geology fertile}: whether extra ticks are given, the totals and the plants that failed;
     * {@code /geology fertile run <passes>} for a test without players: that many passes (a second's worth each) over
     * every loaded chunk whose middle is within 128 blocks, with the chunk's gate but no player's and no turn.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("fertile")
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("run")
                        .then(Commands.argument("passes", IntegerArgumentType.integer(1, RUN_MOST))
                                .executes(ctx -> run(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "passes")))));
    }

    private static int status(CommandSourceStack src) {
        ServerLevel level = src.getServer().overworld();
        int speed = speedIfOn(level);
        if (speed > 0) {
            seed();
            double bound = bound();
            String times = VolcanicSoil.times(bound), cols = fmt(draws(bound, speed, PERIOD));
            String kinds = String.valueOf(FIRES_EVENT.size());
            src.sendSuccess(() -> Component.translatable("command.fts_geology.fertile.on", times, cols, kinds), false);
        } else {
            src.sendSuccess(() -> Component.translatable("command.fts_geology.fertile.off"), false);
        }
        Counts t = TOTAL;
        Object[] args = {t.sampled, t.plants, t.event, t.ticked, t.grew, t.refused,
                fmt(t.nanos / 1e6), t.passes, fmt(micros(t))};
        src.sendSuccess(() -> Component.translatable("command.fts_geology.fertile.counts", strings(args)), false);
        if (!BROKEN.isEmpty()) {
            String ids = brokenIds();
            src.sendSuccess(() -> Component.translatable("command.fts_geology.fertile.broken", ids), false);
        }
        return 1;
    }

    private static int run(CommandSourceStack src, int passes) {
        ServerLevel level = src.getLevel();
        int speed = speedIfOn(level);
        if (speed <= 0) {
            src.sendFailure(Component.translatable("command.fts_geology.fertile.off"));
            return 0;
        }
        seed();
        double bound = bound();
        long now = level.getGameTime();
        Vec3 at = src.getPosition();
        int pcx = ((int) Math.floor(at.x)) >> 4, pcz = ((int) Math.floor(at.z)) >> 4;
        List<LevelChunk> chunks = new ArrayList<>();
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                int cx = pcx + dx, cz = pcz + dz;
                double mx = cx * 16 + 8 - at.x, mz = cz * 16 + 8 - at.z;
                if (mx * mx + mz * mz >= (double) BLOCKS * BLOCKS) continue;
                if (!level.shouldTickBlocksAt(ChunkPos.asLong(cx, cz))) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null && chunkOpen(level, chunk, now)) chunks.add(chunk);
            }
        }
        Counts c = new Counts();
        long t0 = System.nanoTime();
        for (int i = 0; i < passes; i++) {
            for (LevelChunk chunk : chunks) chunk(level, chunk, bound, speed, c);
        }
        c.nanos = System.nanoTime() - t0;
        c.passes = passes;
        Object[] args = {passes, chunks.size(), c.sampled, c.plants, c.event, c.ticked, c.grew, c.refused, fmt(c.nanos / 1e6)};
        src.sendSuccess(() -> Component.translatable("command.fts_geology.fertile.run", strings(args)), false);
        return (int) Math.min(Integer.MAX_VALUE, c.ticked);
    }

    /** Arguments as plain strings, as the lang templates take only %s. */
    private static Object[] strings(Object[] args) {
        Object[] out = new Object[args.length];
        for (int i = 0; i < args.length; i++) out[i] = String.valueOf(args[i]);
        return out;
    }
}
