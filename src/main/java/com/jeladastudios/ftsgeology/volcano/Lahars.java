// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.VolcanicAshBlock;
import com.jeladastudios.ftsgeology.compat.SereneSeasons;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.NaturalHazards;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.quake.QuakeQuiet;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.util.TickBudget;
import com.jeladastudios.ftsgeology.volcano.lahar.LaharLaw;
import com.jeladastudios.ftsgeology.weather.Storms;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.context.CommandContext;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * The lahars of a world (round 409): where one starts, how many run, and their keeping over a restart. A lahar itself
 * is {@link Lahar}. Off by default ({@code lahars}); the command starts one either way.
 *
 * <h2>What sets one off</h2>
 * <ul>
 * <li><b>Rain on ash.</b> The slopes round each player are looked at every {@link #RAIN_EVERY} ticks. Where an
 * eruption's ash fell within the last years ({@link AshFall}) and still lies thick, and the rain of the last half hour
 * passes {@link LaharLaw#rainNeeded}, the ash of the slopes over the place goes down as mud and that much is taken off
 * them. A year is the seasons mod's, or {@link #YEAR} ticks without one. The same slopes rest a day before the next.</li>
 * <li><b>An eruption under snow.</b> The hot ash melts the snow of the summit (Nevado del Ruiz, 1985), and it runs down
 * the lowest side ({@link #eruption}).</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class Lahars {

    private Lahars() {}

    /** Most lahars moving at once in a level, by nature and by command. */
    private static final int MOST = 2, MOST_BY_COMMAND = 4;
    private static final int RAIN_EVERY = 200, RAIN_LOOKS = 4, RAIN_REACH = 112;
    /** Side of the squares the rain is kept by, and the ticks slopes rest after a lahar. */
    private static final int RAIN_CELL = 256, REST = 24_000;
    /** A year where no mod keeps the seasons: 24 game days, the seasons mod's own at its least. */
    static final long YEAR = 24L * 24_000L;
    /** The catchment read over a place: so many steps of so many blocks each way. */
    private static final int CATCH_STEPS = 5, CATCH_STEP = 14;
    /** The least ash on the slopes, layers on average, and the least fall of the ground there, for a lahar. */
    private static final double ASH_LEAST = 2.0, SLOPE_LEAST = 0.15;
    /** How far a lahar's warning is told, blocks. */
    private static final double TOLD = 384.0;

    /** The rain on a square: millimetres of the last half hour, and when it was last asked. */
    private record Gauge(double mm, long at) {}

    /** Ash to be thinned on the slopes a lahar came from: squares of {@link #CATCH_STEP}, a share of each column's. */
    private record Thin(ServerLevel level, int x, int z, double share) {}

    private static final Long2ObjectOpenHashMap<Gauge> GAUGES = new Long2ObjectOpenHashMap<>();
    private static final Deque<Thin> THIN = new ArrayDeque<>();

    /** A level's lahars, saved with it. */
    static final class Store extends SavedData {
        final List<Lahar> flows = new ArrayList<>();
        /** When the slopes of a square last let one go. */
        final Long2LongOpenHashMap rested = new Long2LongOpenHashMap();
        int next = 1;

        static Store load(ServerLevel level, CompoundTag tag) {
            Store s = new Store();
            s.next = Math.max(1, tag.getInt("Next"));
            for (net.minecraft.nbt.Tag t : tag.getList("Flows", 10)) {
                try {
                    s.flows.add(Lahar.load(level, (CompoundTag) t));
                } catch (RuntimeException e) {
                    GeysersMod.LOGGER.warn("A saved lahar could not be read and is left as it stands", e);
                }
            }
            long[] cells = tag.getLongArray("Rested"), at = tag.getLongArray("RestedAt");
            for (int i = 0; i < Math.min(cells.length, at.length); i++) s.rested.put(cells[i], at[i]);
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putInt("Next", next);
            ListTag l = new ListTag();
            for (Lahar f : flows) l.add(f.save());
            tag.put("Flows", l);
            tag.putLongArray("Rested", rested.keySet().toLongArray());
            long[] at = new long[rested.size()];
            int i = 0;
            for (long k : rested.keySet()) at[i++] = rested.get(k);
            tag.putLongArray("RestedAt", at);
            return tag;
        }

        int moving() {
            int n = 0;
            for (Lahar f : flows) if (f.phase == Lahar.Phase.RUN) n++;
            return n;
        }
    }

    static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(t -> Store.load(level, t), Store::new, "fts_geology_lahars");
    }

    // ------------------------------------------------------------------ the tick

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        Store s = store(level);
        if (!s.flows.isEmpty()) {
            TickBudget.open(level.getServer().getTickCount());
            long pot = Math.min(TickBudget.slice(0.3), (long) (GeyserConfig.LAHAR_MS_PER_TICK.get() * 1e6));
            int writes = GeyserConfig.LAHAR_WRITES_PER_TICK.get(), left = s.flows.size();
            long from = System.nanoTime();
            for (java.util.Iterator<Lahar> it = s.flows.iterator(); it.hasNext(); left--) {
                Lahar f = it.next();
                // What the one before left of its share goes to the next.
                long now = System.nanoTime(), end = now + Math.max(20_000L, (pot - (now - from)) / left);
                if (!f.tick(end, Math.max(16, writes / s.flows.size()))) {
                    it.remove();
                    com.jeladastudios.ftsgeology.util.Diagnostics.info("lahar {}'s mud has dried", f.id);
                }
            }
            s.setDirty();
        }
        thin(level);
        if (level.getGameTime() % RAIN_EVERY == 0 && GeyserConfig.LAHARS.get()) rain(level, s);
    }

    /** Whether nature may start one here now. */
    private static boolean mayStart(ServerLevel level, Store s, int x, int z) {
        return GeyserConfig.LAHARS.get() && !NaturalHazards.held() && s.moving() < MOST && !QuakeQuiet.isQuiet(level, x, z);
    }

    /** Sends a lahar off from a column; null where no mud can be put down there. */
    static Lahar start(ServerLevel level, int x, int z, double volume, String why) {
        if (!Loaded.near(level, x, z, 8) || !Lahar.groundAt(level, x, z)) return null;
        Store s = store(level);
        Lahar f = new Lahar(level, s.next++, x, z, volume);
        s.flows.add(f);
        s.setDirty();
        int y = TerrainProbe.groundY(level, x, z);
        int[] down = downhill(level, x, y, z);
        Component where = Component.translatable("prospect.fts_geology.dir."
                + com.jeladastudios.ftsgeology.instrument.Prospecting.bearingOf(down[0] * 100, down[1] * 100));
        Component warn = Component.translatable("message.fts_geology.lahar", where).withStyle(ChatFormatting.RED);
        for (ServerPlayer p : level.players()) {
            if (Math.hypot(p.getX() - x, p.getZ() - z) <= TOLD) p.displayClientMessage(warn, true);
        }
        com.jeladastudios.ftsgeology.util.ServerReport.event("lahar", "at", new BlockPos(x, y, z), "volume", Math.round(volume), "from", why);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("lahar {} from {} {} {}: {} m3 over {} s, set off by {}", f.id, x, y, z,
                Math.round(volume), Math.round(f.seconds), why);
        return f;
    }

    /** The way the ground falls round a column, as steps of -1 to 1. */
    private static int[] downhill(ServerLevel level, int x, int y, int z) {
        int[] best = {0, 1};
        int low = Integer.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0 || !Loaded.at(level, x + dx * 12, z + dz * 12)) continue;
                int g = TerrainProbe.groundY(level, x + dx * 12, z + dz * 12);
                if (g == Integer.MIN_VALUE || g >= low) continue;
                low = g;
                best = new int[] {dx, dz};
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ rain on ash

    /** Ticks a year is in this level. */
    static long year(ServerLevel level) {
        long y = SereneSeasons.yearTicks(level);
        return y > 0 ? y : YEAR;
    }

    private static void rain(ServerLevel level, Store s) {
        long now = level.getGameTime();
        for (ServerPlayer p : level.players()) {
            if (s.moving() >= MOST || NaturalHazards.held()) return;
            int px = p.getBlockX(), pz = p.getBlockZ();
            long cell = ChunkPos.asLong(Math.floorDiv(px, RAIN_CELL), Math.floorDiv(pz, RAIN_CELL));
            Gauge g = GAUGES.get(cell);
            if (g != null && g.at() == now) continue;
            // A game hour is a thousand ticks. A square not asked for a while has had its rain forgotten.
            double hours = g == null ? RAIN_EVERY / 1000.0 : Math.min(2.0, (now - g.at()) / 1000.0);
            double mm = LaharLaw.gauge(g == null ? 0.0 : g.mm(), LaharLaw.burst(Storms.intensityAt(level, px, pz)), hours);
            if (GAUGES.size() > 256) GAUGES.clear();
            GAUGES.put(cell, new Gauge(mm, now));
            if (mm < LaharLaw.rainNeeded(0.0)) continue;
            for (int i = 0; i < RAIN_LOOKS; i++) {
                int x = px + level.random.nextInt(2 * RAIN_REACH + 1) - RAIN_REACH;
                int z = pz + level.random.nextInt(2 * RAIN_REACH + 1) - RAIN_REACH;
                if (letGo(level, s, x, z, mm, now)) return;
            }
        }
    }

    /** Lets the ash over a place go as a lahar if there is enough of it, fresh enough for the rain that fell. */
    private static boolean letGo(ServerLevel level, Store s, int x, int z, double mm, long now) {
        if (!Loaded.at(level, x, z)) return false;
        long fell = AshFall.lastFall(level, x, z);
        if (fell == AshFall.NEVER) return false;
        double years = Math.max(0.0, (now - fell) / (double) year(level));
        if (mm < LaharLaw.rainNeeded(years) || !mayStart(level, s, x, z)) return false;
        long square = ChunkPos.asLong(Math.floorDiv(x, RAIN_CELL), Math.floorDiv(z, RAIN_CELL));
        if (s.rested.containsKey(square) && now - s.rested.get(square) < REST) return false;
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return false;
        // Where it falls as snow the ash stays where it is.
        BlockPos at = new BlockPos(x, g + 1, z);
        if (Loaded.biome(level, at).value().getPrecipitationAt(at) != Biome.Precipitation.RAIN) return false;
        // The slopes that drain here: the ground round it that stands higher, by at least the slope mud starts on.
        int side = 2 * CATCH_STEPS + 1, above = 0;
        double ash = 0.0, steep = 0.0;
        List<int[]> from = new ArrayList<>();
        for (int i = 0; i < side * side; i++) {
            int dx = (i % side - CATCH_STEPS) * CATCH_STEP, dz = (i / side - CATCH_STEPS) * CATCH_STEP;
            double away = Math.hypot(dx, dz);
            if (away < 1.0 || !Loaded.at(level, x + dx, z + dz)) continue;
            int up = TerrainProbe.groundY(level, x + dx, z + dz);
            if (up == Integer.MIN_VALUE || (up - g) / away < SLOPE_LEAST) continue;
            int layers = layers(level, x + dx, z + dz);
            if (layers == 0) continue;
            above++;
            ash += layers;
            steep += (up - g) / away;
            from.add(new int[] {x + dx, z + dz});
        }
        if (above < 8 || ash / above < ASH_LEAST) return false;
        double share = LaharLaw.ashTaken(years);
        double volume = LaharLaw.sized(LaharLaw.mudOf(ash / 8.0 * CATCH_STEP * CATCH_STEP * share), GeyserConfig.LAHAR_VOLUME_SCALE.get(),
                GeyserConfig.LAHAR_VOLUME_MOST.get());
        if (volume <= 0.0) return false;
        Lahar f = start(level, x, z, volume, String.format(Locale.ROOT, "rain, %.0f mm on ash %.1f years old, %.1f layers, slope %.2f",
                mm, years, ash / above, steep / above));
        if (f == null) return false;
        s.rested.put(square, now);
        s.rested.long2LongEntrySet().removeIf(e -> now - e.getLongValue() > REST);
        for (int[] c : from) THIN.add(new Thin(level, c[0] - CATCH_STEP / 2, c[1] - CATCH_STEP / 2, share));
        return true;
    }

    /** Layers of an eruption's ash on a column's ground. */
    private static int layers(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        int n = 0;
        for (int i = 0; i < 6; i++, m.move(0, -1, 0)) {
            BlockState s = level.getBlockState(m);
            if (s.is(ModBlocks.VOLCANIC_ASH.get())) n += VolcanicAshBlock.fallen(s);
            else if (!s.isAir() && !s.is(Blocks.SNOW)) break;
        }
        return n;
    }

    /** Takes the ash a lahar carried off, a square of slope a tick: each column its share, by chance to a whole layer. */
    private static void thin(ServerLevel level) {
        Thin t = THIN.peek();
        if (t == null || t.level() != level) return;
        THIN.poll();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < CATCH_STEP; dx++) {
            for (int dz = 0; dz < CATCH_STEP; dz++) {
                int x = t.x() + dx, z = t.z() + dz;
                if (!Loaded.at(level, x, z)) continue;
                int all = layers(level, x, z), take = (int) Math.floor(all * t.share() + level.random.nextDouble());
                if (all == 0 || take == 0) continue;
                m.set(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                for (int i = 0; i < 6 && take > 0; i++, m.move(0, -1, 0)) {
                    BlockState s = level.getBlockState(m);
                    if (!s.is(ModBlocks.VOLCANIC_ASH.get())) continue;
                    // Something lying on it, a player's or the snow: that column is left.
                    if (!level.getBlockState(m.above()).isAir() || PlayerBuilt.contains(level, m)) break;
                    int off = Math.min(VolcanicAshBlock.fallen(s), take);
                    level.setBlock(m, VolcanicAshBlock.less(s, off, level.getBlockState(m.below())),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    take -= off;
                }
            }
        }
    }

    // ------------------------------------------------------------------ an eruption under snow

    /**
     * An eruption has begun: if snow lies on the summit its heat melts it, and the melt runs down the side with the
     * lowest ground as a lahar. As much as a sixth of a block of water off each snowed column, and the ash and earth it
     * takes with it.
     */
    public static void eruption(ServerLevel level, BlockPos summit, int craterR) {
        Store s = store(level);
        if (!mayStart(level, s, summit.getX(), summit.getZ())) return;
        int near = craterR * 3 / 2 + 6, far = near + 72, seen = 0, snowed = 0, bestY = Integer.MAX_VALUE;
        int[] best = null;
        for (int i = 0; i < 24; i++) {
            double a = i * Math.PI / 12;
            int here = 0;
            for (int r = near; r <= far; r += 12) {
                int x = summit.getX() + (int) Math.round(Math.cos(a) * r), z = summit.getZ() + (int) Math.round(Math.sin(a) * r);
                if (!Loaded.at(level, x, z)) continue;
                seen++;
                if (snow(level, x, z)) {
                    snowed++;
                    here++;
                }
            }
            if (here < 3) continue;
            int x = summit.getX() + (int) Math.round(Math.cos(a) * near), z = summit.getZ() + (int) Math.round(Math.sin(a) * near);
            int fx = summit.getX() + (int) Math.round(Math.cos(a) * far), fz = summit.getZ() + (int) Math.round(Math.sin(a) * far);
            int y = TerrainProbe.groundY(level, x, z), foot = TerrainProbe.groundY(level, fx, fz);
            if (y == Integer.MIN_VALUE || foot == Integer.MIN_VALUE || y - foot < (far - near) * SLOPE_LEAST || foot >= bestY) continue;
            bestY = foot;
            best = new int[] {x, z};
        }
        if (best == null || seen < 48 || snowed < seen / 4) return;
        double area = Math.PI * ((double) far * far - (double) craterR * craterR) * snowed / seen;
        double volume = LaharLaw.sized(area / 6.0, GeyserConfig.LAHAR_VOLUME_SCALE.get(), GeyserConfig.LAHAR_VOLUME_MOST.get());
        if (volume > 0.0) start(level, best[0], best[1], volume, "an eruption under snow, " + 100 * snowed / seen + "% of the summit white");
    }

    private static boolean snow(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        BlockState s = level.getBlockState(new BlockPos(x, y, z));
        return s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.BLUE_ICE);
    }

    // ------------------------------------------------------------------ commands

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        com.jeladastudios.ftsgeology.command.CommandAccess.register(event.getDispatcher(), Commands.literal("geology")
                .requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                .then(Commands.literal("lahar")
                        .then(Commands.literal("start")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> start(ctx, 10_000.0))
                                        .then(Commands.argument("volume", DoubleArgumentType.doubleArg(50.0, LaharLaw.VOLUME_MOST))
                                                .executes(ctx -> start(ctx, DoubleArgumentType.getDouble(ctx, "volume"))))))
                        .then(Commands.literal("status").executes(Lahars::status))
                        .then(Commands.literal("dry").executes(Lahars::dryNow))
                        .then(Commands.literal("stop").executes(Lahars::stop))));
    }

    private static Component say(String key, Object... args) {
        return Component.translatable("command.fts_geology.lahar." + key, args);
    }

    private static int start(CommandContext<CommandSourceStack> ctx, double volume) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos p = BlockPosArgument.getBlockPos(ctx, "pos");
        if (!Loaded.near(level, p.getX(), p.getZ(), 8)) {
            ctx.getSource().sendFailure(say("unloaded"));
            return 0;
        }
        if (store(level).moving() >= MOST_BY_COMMAND) {
            ctx.getSource().sendFailure(say("busy", MOST_BY_COMMAND));
            return 0;
        }
        Lahar f = start(level, p.getX(), p.getZ(), volume, "a command");
        if (f == null) {
            ctx.getSource().sendFailure(say("no_ground"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> say("started", f.id, p.getX(), p.getZ(), Math.round(volume), Math.round(f.seconds)), true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        List<Lahar> flows = store(level).flows;
        if (flows.isEmpty()) {
            ctx.getSource().sendSuccess(() -> say("none"), false);
            return 0;
        }
        for (Lahar f : flows) {
            if (f.phase == Lahar.Phase.WET) {
                double days = Math.max(0.0, (f.dryAt - level.getGameTime()) / 24_000.0);
                ctx.getSource().sendSuccess(() -> say("status_wet", f.id, f.x, f.z, f.cols.size(), String.format(Locale.ROOT, "%.1f", days)), false);
            } else {
                ctx.getSource().sendSuccess(() -> say("status", f.id, f.x, f.z, f.age() / 20, Math.round(f.total()), f.columns, f.reach(),
                        f.moving(), f.queued(), String.format(Locale.ROOT, "%.2f", f.meanMs()), String.format(Locale.ROOT, "%.1f", f.worstMs())), false);
            }
        }
        return flows.size();
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) {
        int n = 0;
        for (Lahar f : store(ctx.getSource().getLevel()).flows) {
            if (f.phase != Lahar.Phase.RUN) continue;
            f.settle();
            n++;
        }
        int stopped = n;
        ctx.getSource().sendSuccess(() -> say("stopped", stopped), true);
        return n;
    }

    /** Lets the mud lying now dry at once, instead of after its days: to see the deposit, or in a lesson. */
    private static int dryNow(CommandContext<CommandSourceStack> ctx) {
        int n = 0;
        for (Lahar f : store(ctx.getSource().getLevel()).flows) {
            if (f.phase != Lahar.Phase.WET) continue;
            f.dryAt = 0;
            n++;
        }
        int dried = n;
        ctx.getSource().sendSuccess(() -> say("dried", dried), true);
        return n;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        GAUGES.clear();
        THIN.clear();
    }
}
