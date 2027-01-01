// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.SereneSeasons;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.network.VolcanicWinterPacket;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;

/**
 * The volcanic winter after Yellowstone's eruption: for some game years (volcanicWinterYears) the haze it left high in
 * the air keeps the world colder, worst round the caldera and a good third of that everywhere ({@link WinterClimate}).
 * Kept with the overworld: where the caldera is, when the main blast was, how old the winter is and how long it lasts.
 *
 * <p>What the cold does:</p>
 * <ul>
 *   <li>the mod's thermometers, terminals and forecasts read colder by it (Meteorology);</li>
 *   <li>the weather's own temperature is colder by it ({@link WinterGate}): where that brings it under freezing, rain is
 *   drawn as snow, the snow settles and water freezes too. Where Serene Seasons keeps the seasons its own thaw takes
 *   them away again as the cold goes; with no Serene Seasons the mod's own does ({@link WinterThaw}). Where Serene
 *   Seasons is there but lays or melts no snow by its settings, none is laid;</li>
 *   <li>crops grow slower, by volcanicWinterCropSlowdown of their pace a degree;</li>
 *   <li>the clients' sky is a little hazy (ClientAshSky).</li>
 * </ul>
 * It costs a distance and an exponential where the server reads a temperature or a crop is about to grow; nothing is
 * scanned. {@code /geology winter} shows it, and starts, ends and ages one for a test.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class VolcanicWinter {

    private VolcanicWinter() {}

    static final class Store extends SavedData {
        boolean active, told;
        int x, z;
        /** The game tick of the main blast; ticks the winter has aged since it (the day's, where the day ran ahead). */
        long start, age;
        /** The day time and the game time at the last count, the winter's whole length and one year of it, ticks. */
        long lastDay, lastGame, length, year;
        float strength;
        /** The game tick until which the mod's own thaw goes on after the winter (WinterThaw); 0 for none. */
        long thawUntil;

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putBoolean("Active", active);
            tag.putBoolean("Told", told);
            tag.putInt("X", x);
            tag.putInt("Z", z);
            tag.putLong("Start", start);
            tag.putLong("Age", age);
            tag.putLong("LastDay", lastDay);
            tag.putLong("LastGame", lastGame);
            tag.putLong("Length", length);
            tag.putLong("Year", year);
            tag.putFloat("Strength", strength);
            tag.putLong("ThawUntil", thawUntil);
            return tag;
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            s.active = tag.getBoolean("Active");
            s.told = tag.getBoolean("Told");
            s.x = tag.getInt("X");
            s.z = tag.getInt("Z");
            s.start = tag.getLong("Start");
            s.age = tag.getLong("Age");
            s.lastDay = tag.getLong("LastDay");
            s.lastGame = tag.getLong("LastGame");
            s.length = tag.getLong("Length");
            s.year = Math.max(1, tag.getLong("Year"));
            s.strength = tag.contains("Strength") ? tag.getFloat("Strength") : 1f;
            s.thawUntil = tag.getLong("ThawUntil");
            return s;
        }
    }

    /** Crops the winter was asked about since the server started, and those it held back: for the status. */
    private static long cropsSeen, cropsRefused, cropsSheltered;

    private static Store store(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_volcanic_winter");
    }

    /** One game year in ticks: Serene Seasons' where it keeps the seasons here, the config's days otherwise. */
    private static long yearTicks(ServerLevel overworld) {
        long y = SereneSeasons.yearTicks(overworld);
        return y > 0 ? y : (long) GeyserConfig.VOLCANIC_WINTER_DAYS_PER_YEAR.get() * AshSky.DAY;
    }

    /**
     * A winter from the caldera at {@code origin}, its main blast at game tick {@code blast} (it may still be to come),
     * at {@code strength} (1 for a super-eruption), volcanicWinterYears long; one already running gives way to it.
     * The overworld only; with the years set to 0, none.
     */
    public static void begin(ServerLevel level, BlockPos origin, long blast, float strength) {
        begin(level, origin, blast, strength, GeyserConfig.VOLCANIC_WINTER_YEARS.get());
    }

    /** A stratovolcano's Plinian eruption against a super-eruption: how strong its winter is, and how long. */
    static final float PLINIAN_STRENGTH = 0.3f;
    static final double PLINIAN_YEARS = 1.0 / 3.0;

    /**
     * The lesser winter of a large stratovolcano's Plinian eruption at {@code origin}, its main blast at {@code blast}:
     * a third as cold as Yellowstone's and a third as long (a year of the default three), as Pinatubo's and Tambora's
     * were against a super-eruption's. Never in place of a greater winter still running.
     */
    public static void beginPlinian(ServerLevel level, BlockPos origin, long blast) {
        if (level.dimension() != Level.OVERWORLD) return;
        Store s = store(level);
        if (s.active && s.strength > PLINIAN_STRENGTH) return;
        begin(level, origin, blast, PLINIAN_STRENGTH, GeyserConfig.VOLCANIC_WINTER_YEARS.get() * PLINIAN_YEARS);
    }

    private static void begin(ServerLevel level, BlockPos origin, long blast, float strength, double years) {
        if (level.dimension() != Level.OVERWORLD || years <= 0) return;
        Store s = store(level);
        long now = level.getGameTime();
        s.active = true;
        s.told = false;
        s.x = origin.getX();
        s.z = origin.getZ();
        s.start = blast;
        s.age = now - blast;
        s.lastDay = level.getDayTime();
        s.lastGame = now;
        s.year = Math.max(1, yearTicks(level));
        s.length = Math.max(1, Math.round(years * s.year));
        s.strength = strength;
        s.setDirty();
        refresh(level, s);
        broadcast(level);
    }

    /** The winter of the eruption whose main blast is at {@code blast}, called off with its scene. */
    public static void cancel(ServerLevel level, long blast) {
        if (level.dimension() != Level.OVERWORLD) return;
        Store s = store(level);
        if (s.active && s.start == blast) end(level, s, false);
    }

    private static void end(ServerLevel level, Store s, boolean natural) {
        boolean told = s.told;
        s.active = false;
        s.told = false;
        // What it laid is cleared over the time after it, where the mod does the clearing.
        s.thawUntil = level.getGameTime() + WinterThaw.after(s.length);
        s.setDirty();
        WinterGate.server = null;
        broadcast(level);
        if (natural && told) tell(level, Component.translatable("message.fts_geology.volcanic_winter.ends"));
    }

    /** Degrees colder at a place in the overworld now; 0 elsewhere and with no winter. For the thermometers. */
    public static double cooling(ServerLevel level, BlockPos pos) {
        WinterGate.Snap s = WinterGate.server;
        if (s == null || level.dimension() != Level.OVERWORLD) return 0;
        return s.cooling(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    /** The running winter as the game's threads read it, worked out again from the store. */
    private static void refresh(ServerLevel level, Store s) {
        double near = !s.active ? 0 : s.strength * WinterClimate.timeFactor(s.age, s.length) * GeyserConfig.VOLCANIC_WINTER_COOLING.get();
        if (near <= 0) {
            WinterGate.server = null;
            return;
        }
        // Snow and ice are laid only where Serene Seasons keeps the seasons in this world: its thaw is what clears them
        // (volcanicWinterSnowSettles off where a pack has that thaw off).
        // Only where Serene Seasons will clear it again: its snow and ice on, the overworld one of its dimensions, and
        // some season of its year melting (read from its own settings).
        boolean settles = GeyserConfig.VOLCANIC_WINTER_SNOW_SETTLES.get() && (ownThaw()
                || !Double.isNaN(SereneSeasons.phase(level)) && SereneSeasons.keepsSnow(level));
        WinterGate.server = new WinterGate.Snap(s.x + 0.5, s.z + 0.5, near,
                WinterClimate.farOf(near, GeyserConfig.VOLCANIC_WINTER_COOLING.get()),
                GeyserConfig.VOLCANIC_WINTER_CROP_SLOWDOWN.get(), settles);
    }

    /**
     * Whether the winter's snow and ice are the mod's own to clear: the setting on and no Serene Seasons in the game
     * (where it is there, its settings say whether snow lies and melts at all, and they are kept).
     */
    static boolean ownThaw() {
        return GeyserConfig.VOLCANIC_WINTER_SNOW_SETTLES.get() && !SereneSeasons.active();
    }

    private static VolcanicWinterPacket packet(ServerLevel level) {
        WinterGate.Snap s = WinterGate.server;
        if (s == null || level.dimension() != Level.OVERWORLD) return VolcanicWinterPacket.none(level.dimension().location());
        return new VolcanicWinterPacket(level.dimension().location(), true, (int) Math.floor(s.x()), (int) Math.floor(s.z()),
                (float) s.near(), (float) s.far());
    }

    private static void broadcast(ServerLevel level) {
        VolcanicWinterPacket p = packet(level);
        for (ServerPlayer player : level.players()) ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), p);
    }

    private static void sync(ServerPlayer player) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet(player.serverLevel()));
    }

    private static void tell(ServerLevel level, Component message) {
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) p.sendSystemMessage(message);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    /** The overworld opened: the winter kept with it is taken up, and the biomes Serene Seasons leaves alone are read. */
    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        Set<Biome> skip = Collections.newSetFromMap(new IdentityHashMap<>());
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        TagKey<Biome> left = TagKey.create(Registries.BIOME, new ResourceLocation("sereneseasons", "blacklisted_biomes"));
        for (Holder<Biome> h : biomes.getTagOrEmpty(left)) skip.add(h.value());
        WinterGate.skip = skip;
        Store s = store(level);
        if (s.active) refresh(level, s);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WinterGate.server = null;
        WinterGate.serverThread = null;
        WinterGate.overworldTick = false;
        WinterGate.building(false);
        WinterGate.probing = false;
        WinterGate.skip = Collections.emptySet();
        WinterThaw.forget();
        cropsSeen = cropsRefused = cropsSheltered = 0;
    }

    /** Ahead of everything in a level's tick: whether the server's thread is in the overworld's, for {@link WinterGate}. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLevelTickStart(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !(event.level instanceof ServerLevel level)) return;
        WinterGate.serverThread = Thread.currentThread();
        WinterGate.overworldTick = level.dimension() == Level.OVERWORLD;
    }

    /** After everything in it: once a second the winter ages; once a minute the players are told how cold it is. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLevelTickEnd(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        WinterGate.overworldTick = false;
        if (level.dimension() != Level.OVERWORLD) return;
        long now = level.getGameTime();
        if (now % 20 != 0) return;
        Store s = store(level);
        // The mod's own thaw, while a winter runs and for some days after it.
        if ((s.active || now < s.thawUntil) && ownThaw()) WinterThaw.pass(level);
        if (!s.active) return;
        long day = level.getDayTime();
        s.age += WinterClimate.ageStep(now - s.lastGame, day - s.lastDay);
        s.lastGame = now;
        s.lastDay = day;
        s.setDirty();
        if (s.age >= s.length || GeyserConfig.VOLCANIC_WINTER_YEARS.get() <= 0) {
            end(level, s, true);
            return;
        }
        refresh(level, s);
        if (!s.told && WinterClimate.timeFactor(s.age, s.length) >= 0.5) {
            s.told = true;
            tell(level, Component.translatable("message.fts_geology.volcanic_winter.begins"));
            broadcast(level);
        } else if (now % 1200 == 0) {
            broadcast(level);
        }
    }

    /**
     * A crop about to grow under the winter: held back the more the colder it is here. After the soil's own say
     * (VolcanicSoil, SoilWater), so the two multiply; a crop already refused is left refused. Every plant the rich
     * soils reach is slowed so (VolcanicSoil.fertile: the game's crops and stems, and the plants of the
     * fts_geology:volcanic_fertile tag).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCropGrow(BlockEvent.CropGrowEvent.Pre event) {
        WinterGate.Snap s = WinterGate.server;
        if (s == null || event.getResult() == Event.Result.DENY) return;
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        if (!com.jeladastudios.ftsgeology.hydrology.VolcanicSoil.fertile(event.getState())) return;
        BlockPos pos = event.getPos();
        double pace = paceAt(s, pos);
        cropsSeen++;
        // Under glass, or on ground a hot spring keeps warm, the cold does not reach the crop.
        if (pace < 1 && sheltered(level, pos)) {
            cropsSheltered++;
            return;
        }
        if (pace < 1 && level.random.nextDouble() >= pace) {
            event.setResult(Event.Result.DENY);
            cropsRefused++;
        }
    }

    /**
     * The share of its growths a plant at {@code pos} keeps under the winter, 0 to 1: 1 with no winter or outside the
     * overworld, and 1 for a plant sheltered under glass or by a hot spring; else as onCropGrow holds a crop back.
     * For a plant that grows without asking the crop event. Server thread.
     */
    public static double cropPace(ServerLevel level, BlockPos pos) {
        WinterGate.Snap s = WinterGate.server;
        if (s == null || level.dimension() != Level.OVERWORLD) return 1.0;
        double pace = paceAt(s, pos);
        return pace < 1 && sheltered(level, pos) ? 1.0 : pace;
    }

    /** The winter's crop pace at a place, before any shelter. */
    private static double paceAt(WinterGate.Snap s, BlockPos pos) {
        return WinterClimate.cropPace(WinterClimate.cropCooling(Math.hypot(pos.getX() + 0.5 - s.x(), pos.getZ() + 0.5 - s.z()),
                s.near(), GeyserConfig.VOLCANIC_WINTER_COOLING.get()), s.perDegree());
    }

    /** How far over a crop a pane of glass still makes a greenhouse of its bed (as Serene Seasons counts it). */
    private static final int GLASS_ABOVE = 16;
    private static final net.minecraft.tags.TagKey<Block> GREENHOUSE_GLASS = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.BLOCK, new net.minecraft.resources.ResourceLocation("sereneseasons", "greenhouse_glass"));

    /**
     * Whether a crop is kept from a volcanic winter's cold: under glass within sixteen blocks over it (Serene Seasons'
     * greenhouse glass, or any glass), as its own winter spares such a crop, or within a hot spring's warmth
     * (WinterGreenhouse). Asked only for a crop about to be slowed.
     */
    private static boolean sheltered(ServerLevel level, BlockPos pos) {
        if (com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse.warms(level, pos)) return true;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = 1; dy <= GLASS_ABOVE; dy++) {
            net.minecraft.world.level.block.state.BlockState over = level.getBlockState(m.set(pos.getX(), pos.getY() + dy, pos.getZ()));
            if (over.isAir()) continue;
            if (over.is(GREENHOUSE_GLASS) || over.is(net.minecraftforge.common.Tags.Blocks.GLASS)) return true;
        }
        return false;
    }

    /** {@code /geology winter}: the overworld's volcanic winter; {@code start}, {@code stop} and {@code skip} for a test. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("winter")
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("start").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                        .executes(ctx -> start(ctx.getSource(), GeyserConfig.VOLCANIC_WINTER_YEARS.get()))
                        .then(Commands.argument("years", DoubleArgumentType.doubleArg(0.05, 10))
                                .executes(ctx -> start(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "years"))))
                        // The lesser winter of a large volcano's Plinian eruption, as that begins it.
                        .then(Commands.literal("plinian").executes(ctx -> {
                            ServerLevel level = ctx.getSource().getServer().overworld();
                            beginPlinian(level, BlockPos.containing(ctx.getSource().getPosition()), level.getGameTime());
                            return status(ctx.getSource());
                        })))
                .then(Commands.literal("stop").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op).executes(ctx -> {
                    ServerLevel level = ctx.getSource().getServer().overworld();
                    Store s = store(level);
                    if (s.active) end(level, s, false);
                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.volcanic_winter.stop"), false);
                    return 1;
                }))
                .then(Commands.literal("skip").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                        .then(Commands.argument("days", IntegerArgumentType.integer(0, 10000)).executes(ctx -> {
                            ServerLevel level = ctx.getSource().getServer().overworld();
                            Store s = store(level);
                            if (!s.active) return status(ctx.getSource());
                            int days = IntegerArgumentType.getInteger(ctx, "days");
                            s.age += (long) days * AshSky.DAY;
                            s.setDirty();
                            if (s.age >= s.length) {
                                end(level, s, true);
                                return status(ctx.getSource());
                            }
                            refresh(level, s);
                            broadcast(level);
                            String year = String.format(Locale.ROOT, "%.2f", s.age / (double) s.year);
                            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.volcanic_winter.skip", days, year), false);
                            return 1;
                        })));
    }

    private static int start(CommandSourceStack source, double years) {
        ServerLevel level = source.getServer().overworld();
        if (years <= 0) {
            source.sendFailure(Component.translatable("command.fts_geology.volcanic_winter.none"));
            return 0;
        }
        begin(level, BlockPos.containing(source.getPosition()), level.getGameTime(), 1f, years);
        String y = String.format(Locale.ROOT, "%.2f", years);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.volcanic_winter.start", y), false);
        return 1;
    }

    /** Where the winter's caldera is, how far through it is, how cold it is here, and what that does here. */
    private static int status(CommandSourceStack source) {
        ServerLevel level = source.getServer().overworld();
        Store s = store(level);
        if (!s.active) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.volcanic_winter.none"), false);
            return 0;
        }
        refresh(level, s);
        WinterGate.Snap snap = WinterGate.server;
        boolean overworld = source.getLevel().dimension() == Level.OVERWORLD;
        BlockPos here = BlockPos.containing(source.getPosition());
        double cold = snap == null || !overworld ? 0 : snap.cooling(here.getX() + 0.5, here.getZ() + 0.5);
        double worst = snap == null ? 0 : snap.near();
        // Whether rain would fall as snow here by the cold alone, before whatever the season adds.
        boolean snow = false;
        if (overworld) {
            Thread was = WinterGate.serverThread;
            WinterGate.serverThread = Thread.currentThread();
            WinterGate.probing = true;
            try {
                snow = level.getBiome(here).value().coldEnoughToSnow(here);
            } finally {
                WinterGate.probing = false;
                WinterGate.serverThread = was;
            }
        }
        // Crops by the winter's old measure (WinterClimate.cropCooling), however cold it is set at the caldera.
        double pace = WinterClimate.cropPace(snap == null ? 0 : WinterClimate.cropCooling(
                        Math.hypot(here.getX() + 0.5 - snap.x(), here.getZ() + 0.5 - snap.z()), snap.near(),
                        GeyserConfig.VOLCANIC_WINTER_COOLING.get()),
                GeyserConfig.VOLCANIC_WINTER_CROP_SLOWDOWN.get());
        String year = String.format(Locale.ROOT, "%.2f", Math.max(0, s.age) / (double) s.year);
        String of = String.format(Locale.ROOT, "%.2f", s.length / (double) s.year);
        String c = String.format(Locale.ROOT, "%.1f", cold), w = String.format(Locale.ROOT, "%.1f", worst);
        String p = String.format(Locale.ROOT, "%.0f", 100 * pace);
        Component fall = Component.translatable(snow ? "command.fts_geology.volcanic_winter.snow.yes" : "command.fts_geology.volcanic_winter.snow.no");
        source.sendSuccess(() -> Component.translatable("command.fts_geology.volcanic_winter.status", s.x, s.z, year, of, c, w, fall, p), false);
        // While the cold is still building: how cold it gets here and when, and what falls then. A winter begun by a
        // command a moment ago is next to no colder yet, and "falls as rain" alone read as the winter doing nothing.
        double build = Math.min(WinterClimate.BUILD_MOST, s.length / 12.0);
        if (overworld && s.age < build) {
            double full = s.strength * GeyserConfig.VOLCANIC_WINTER_COOLING.get();
            WinterGate.Snap whole = new WinterGate.Snap(s.x + 0.5, s.z + 0.5, full,
                    WinterClimate.farOf(full, GeyserConfig.VOLCANIC_WINTER_COOLING.get()),
                    GeyserConfig.VOLCANIC_WINTER_CROP_SLOWDOWN.get(), snap != null && snap.settles());
            double then = whole.cooling(here.getX() + 0.5, here.getZ() + 0.5);
            boolean snowThen = false;
            WinterGate.Snap now = WinterGate.server;
            Thread was = WinterGate.serverThread;
            WinterGate.server = whole;
            WinterGate.serverThread = Thread.currentThread();
            WinterGate.probing = true;
            try {
                snowThen = level.getBiome(here).value().coldEnoughToSnow(here);
            } finally {
                WinterGate.probing = false;
                WinterGate.serverThread = was;
                WinterGate.server = now;
            }
            String days = String.format(Locale.ROOT, "%.1f", (build - Math.max(0, s.age)) / (double) AshSky.DAY);
            String t = String.format(Locale.ROOT, "%.1f", then);
            Component fallThen = Component.translatable(snowThen ? "command.fts_geology.volcanic_winter.snow.yes" : "command.fts_geology.volcanic_winter.snow.no");
            source.sendSuccess(() -> Component.translatable("command.fts_geology.volcanic_winter.building", days, t, fallThen), false);
        }
        long seen = cropsSeen, refused = cropsRefused, kept = cropsSheltered;
        source.sendSuccess(() -> Component.translatable("command.fts_geology.volcanic_winter.crops", seen, refused, kept), false);
        return 1;
    }
}
