// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
 * thick and thin (the server's ashVeilThickDays and ashVeilThinDays when it started). A new eruption's veil takes the
 * old one's place, but the old one is kept behind it until it clears, and the sky is the thicker of the two: an
 * eruption started under a thick veil does not clear the sky while its own main blast is still to come.
 *
 * <p>It is the sky only. Nothing here makes rain or changes the weather; the clients darken their own sky, fog and
 * daylight by it, and the mod's thermometers read the air a few degrees colder under it. It starts with the scene's
 * main blast, is sent to the players when it starts and is cleared, to each player logging in or coming into the
 * dimension, and is let go once it has cleared, with {@code /geology caldera_preview stop} or
 * {@code /geology ashveil clear}, or once both its days are set to 0 in the server config.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class AshVeil {

    private AshVeil() {}

    static final class Store extends SavedData {
        boolean active;
        /** The newest eruption's veil, and the one it followed (none once that has cleared). */
        AshSky.Veil veil = AshSky.Veil.NONE, earlier = AshSky.Veil.NONE;

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putBoolean("Active", active);
            put(tag, "", veil);
            put(tag, "Earlier", earlier);
            return tag;
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            s.active = tag.getBoolean("Active");
            s.veil = get(tag, "");
            s.earlier = get(tag, "Earlier");
            return s;
        }

        private static void put(CompoundTag tag, String prefix, AshSky.Veil v) {
            tag.putInt(prefix + "X", v.x());
            tag.putInt(prefix + "Z", v.z());
            tag.putLong(prefix + "Start", v.start());
            tag.putFloat(prefix + "Strength", v.strength());
            tag.putLong(prefix + "Thick", v.thickTicks());
            tag.putLong(prefix + "Thin", v.thinTicks());
            tag.putLong(prefix + "Build", v.buildTicks());
        }

        /** A veil from its keys; none where they are missing (a world saved before there was an earlier one). */
        private static AshSky.Veil get(CompoundTag tag, String prefix) {
            if (!tag.contains(prefix + "Strength")) return AshSky.Veil.NONE;
            return new AshSky.Veil(tag.getInt(prefix + "X"), tag.getInt(prefix + "Z"), tag.getLong(prefix + "Start"),
                    tag.getFloat(prefix + "Strength"), tag.getLong(prefix + "Thick"), tag.getLong(prefix + "Thin"),
                    tag.contains(prefix + "Build") ? tag.getLong(prefix + "Build") : AshSky.BUILD);
        }

        /** Whether both have cleared by game tick {@code now}. */
        boolean over(long now) {
            return veil.over(now) && earlier.over(now);
        }
    }

    static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_ash_veil");
    }

    /** Whether the server's config has the veils off: both their days set to 0. */
    private static boolean off() {
        return GeyserConfig.ASH_VEIL_THICK_DAYS.get() + GeyserConfig.ASH_VEIL_THIN_DAYS.get() <= 0;
    }

    /**
     * A veil from the caldera at {@code origin}, its main blast at game tick {@code blast} (it may still be to come),
     * at {@code strength} (1 for a super-eruption); the veil already hanging there is kept behind it until it clears.
     * With both its times set to 0, none, and any veil still hanging is cleared.
     */
    public static void begin(ServerLevel level, BlockPos origin, long blast, float strength) {
        begin(level, origin, blast, strength, AshSky.BUILD);
    }

    /** The same for a veil that builds up over {@code buildTicks} from the main blast (its eruption's scene). */
    public static void begin(ServerLevel level, BlockPos origin, long blast, float strength, long buildTicks) {
        if (off()) {
            if (store(level).active) clear(level);
            return;
        }
        long thick = (long) GeyserConfig.ASH_VEIL_THICK_DAYS.get() * AshSky.DAY;
        long thin = (long) GeyserConfig.ASH_VEIL_THIN_DAYS.get() * AshSky.DAY;
        Store s = store(level);
        long now = level.getGameTime();
        s.earlier = s.active ? AshSky.kept(s.veil, s.earlier, origin.getX() + 0.5, origin.getZ() + 0.5, now) : AshSky.Veil.NONE;
        s.active = true;
        s.veil = new AshSky.Veil(origin.getX(), origin.getZ(), blast, strength, thick, thin, buildTicks);
        s.setDirty();
        broadcast(level, packet(level, s));
    }

    /** No veil left in the dimension; the players are told. */
    public static void clear(ServerLevel level) {
        Store s = store(level);
        if (s.active) {
            s.active = false;
            s.veil = s.earlier = AshSky.Veil.NONE;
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
        return AshSky.veils(s.veil, s.earlier, x, z, level.getGameTime() + ahead);
    }

    /** Degrees the air is cooler at a place under the veil, {@code ahead} ticks from now. */
    public static double cooling(ServerLevel level, BlockPos pos, long ahead) {
        return AshSky.cooling(at(level, pos.getX() + 0.5, pos.getZ() + 0.5, ahead));
    }

    private static AshVeilPacket packet(ServerLevel level, Store s) {
        if (!s.active) return AshVeilPacket.none(level.dimension().location());
        return new AshVeilPacket(level.dimension().location(), true, s.veil, s.earlier);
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

    /**
     * Once in ten seconds: a veil that has cleared, or that the config has turned off since, is let go, and the players
     * are told.
     */
    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (level.getGameTime() % 200 != 0) return;
        Store s = store(level);
        if (s.active && (s.over(level.getGameTime()) || off())) clear(level);
    }

    /** {@code /geology ashveil}: the veil over this dimension, if any; {@code clear} ends it. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("ashveil")
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("clear").executes(ctx -> {
                    clear(ctx.getSource().getLevel());
                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.ashveil.clear"), false);
                    return 1;
                }));
    }

    /** The newest veil's caldera, age and reach, and how thick the sky is here with the one it followed. */
    private static int status(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Store s = store(level);
        if (!s.active || s.over(level.getGameTime())) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.ashveil.none"), false);
            return 0;
        }
        AshSky.Veil v = s.veil;
        double age = level.getGameTime() - v.start();
        double here = at(level, source.getPosition().x, source.getPosition().z, 0);
        String days = String.format(Locale.ROOT, "%.1f", age / AshSky.DAY);
        String thick = String.format(Locale.ROOT, "%.0f", 100 * here);
        String reach = String.format(Locale.ROOT, "%.0f", Math.max(0, AshSky.SPREAD_PER_DAY * age / AshSky.DAY));
        long thickDays = v.thickTicks() / AshSky.DAY, thinDays = v.thinTicks() / AshSky.DAY;
        source.sendSuccess(() -> Component.translatable("command.fts_geology.ashveil.status", v.x(), v.z(), days, reach, thick,
                thickDays, thinDays), false);
        return 1;
    }
}
