package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.AshVeilPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Locale;

/**
 * The ash veil a caldera eruption leaves in the sky of its dimension (see {@link AshSky} for its thickness at a place
 * and time), kept with the world: where the caldera is, the game tick of the main blast, how strong, and how long it is
 * thick and thin (the server's ashVeilThickDays and ashVeilThinDays when it started). One a dimension; a new eruption
 * takes the old one's place.
 *
 * <p>It is the sky only. Nothing here makes rain or changes the weather; the clients darken their own sky, fog and
 * daylight by it, and the mod's thermometers read the air a few degrees colder under it. It starts with the scene's
 * main blast, is sent to the players when it starts and is cleared, to each player logging in or coming into the
 * dimension, and is let go once it has cleared or with {@code /geology caldera_preview stop} or
 * {@code /geology ashveil clear}.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class AshVeil {

    private AshVeil() {}

    static final class Store extends SavedData {
        boolean active;
        int x, z;
        long start;
        float strength;
        long thickTicks, thinTicks;

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putBoolean("Active", active);
            tag.putInt("X", x);
            tag.putInt("Z", z);
            tag.putLong("Start", start);
            tag.putFloat("Strength", strength);
            tag.putLong("Thick", thickTicks);
            tag.putLong("Thin", thinTicks);
            return tag;
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            s.active = tag.getBoolean("Active");
            s.x = tag.getInt("X");
            s.z = tag.getInt("Z");
            s.start = tag.getLong("Start");
            s.strength = tag.getFloat("Strength");
            s.thickTicks = tag.getLong("Thick");
            s.thinTicks = tag.getLong("Thin");
            return s;
        }

        /** Whether it has cleared by game tick {@code now}. */
        boolean over(long now) {
            return now - start >= thickTicks + thinTicks;
        }
    }

    static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_ash_veil");
    }

    /**
     * A veil from the caldera at {@code origin}, its main blast at game tick {@code blast} (it may still be to come),
     * at {@code strength} (1 for a super-eruption). Nothing, with both its times set to 0.
     */
    public static void begin(ServerLevel level, BlockPos origin, long blast, float strength) {
        long thick = (long) GeyserConfig.ASH_VEIL_THICK_DAYS.get() * AshSky.DAY;
        long thin = (long) GeyserConfig.ASH_VEIL_THIN_DAYS.get() * AshSky.DAY;
        if (thick + thin <= 0) return;
        Store s = store(level);
        s.active = true;
        s.x = origin.getX();
        s.z = origin.getZ();
        s.start = blast;
        s.strength = strength;
        s.thickTicks = thick;
        s.thinTicks = thin;
        s.setDirty();
        broadcast(level, packet(level, s));
    }

    /** No veil left in the dimension; the players are told. */
    public static void clear(ServerLevel level) {
        Store s = store(level);
        if (s.active) {
            s.active = false;
            s.setDirty();
        }
        broadcast(level, AshVeilPacket.none(level.dimension().location()));
    }

    /**
     * How thick the veil is at a place {@code ahead} ticks from now, 0 to 1 (the veil's strength in it): for the
     * thermometers' volcanic winter.
     */
    public static double at(ServerLevel level, double x, double z, long ahead) {
        Store s = store(level);
        if (!s.active) return 0;
        double age = level.getGameTime() + ahead - s.start;
        return s.strength * AshSky.veil(age, Math.hypot(x - s.x - 0.5, z - s.z - 0.5), s.thickTicks, s.thinTicks);
    }

    /** Degrees the air is cooler at a place under the veil, {@code ahead} ticks from now. */
    public static double cooling(ServerLevel level, BlockPos pos, long ahead) {
        return AshSky.cooling(at(level, pos.getX() + 0.5, pos.getZ() + 0.5, ahead));
    }

    private static AshVeilPacket packet(ServerLevel level, Store s) {
        if (!s.active) return AshVeilPacket.none(level.dimension().location());
        return new AshVeilPacket(level.dimension().location(), true, s.x, s.z, s.start, s.strength, s.thickTicks, s.thinTicks);
    }

    private static void broadcast(ServerLevel level, AshVeilPacket packet) {
        for (ServerPlayer player : level.players()) send(player, packet);
    }

    private static void send(ServerPlayer player, AshVeilPacket packet) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    private static void sync(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        send(player, packet(level, store(level)));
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

    /** Once in ten seconds: a veil that has cleared is let go, and the players are told. */
    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (level.getGameTime() % 200 != 0) return;
        Store s = store(level);
        if (s.active && s.over(level.getGameTime())) clear(level);
    }

    /** {@code /geology ashveil}: the veil over this dimension, if any; {@code clear} ends it. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("ashveil")
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("clear").executes(ctx -> {
                    clear(ctx.getSource().getLevel());
                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.ashveil.clear"), true);
                    return 1;
                }));
    }

    private static int status(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Store s = store(level);
        if (!s.active || s.over(level.getGameTime())) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.ashveil.none"), false);
            return 0;
        }
        double age = level.getGameTime() - s.start;
        double here = at(level, source.getPosition().x, source.getPosition().z, 0);
        String days = String.format(Locale.ROOT, "%.1f", age / AshSky.DAY);
        String thick = String.format(Locale.ROOT, "%.0f", 100 * here);
        String reach = String.format(Locale.ROOT, "%.0f", Math.max(0, AshSky.SPREAD_PER_DAY * age / AshSky.DAY));
        long thickDays = s.thickTicks / AshSky.DAY, thinDays = s.thinTicks / AshSky.DAY;
        source.sendSuccess(() -> Component.translatable("command.fts_geology.ashveil.status", s.x, s.z, days, reach, thick,
                thickDays, thinDays), false);
        return 1;
    }
}
