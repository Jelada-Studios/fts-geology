package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.weather.Atmosphere;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

/** One temporary, operator-started visual preview per dimension, with no world edits or tick task. */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class CalderaPreview {
    private static final Map<ServerLevel, CalderaPreviewPacket> ACTIVE = new HashMap<>();

    private CalderaPreview() {}

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("caldera_preview").executes(ctx -> start(ctx.getSource(), 0))
                .then(Commands.literal("stop").executes(ctx -> stop(ctx.getSource())))
                // From a later moment of the eruption, seconds in: to look at one stage without waiting for it.
                .then(Commands.literal("at").then(Commands.argument("seconds",
                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, CalderaTimeline.DURATION / 20))
                        .executes(ctx -> start(ctx.getSource(),
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds")))));
    }

    private static int start(CommandSourceStack source, int seconds) {
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        // On the ground under where it was asked for, loaded or not: a vent in the air leaves the cloud hanging there.
        int ground = level.hasChunkAt(at)
                ? level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ())
                : level.getChunkSource().getGenerator().getBaseHeight(at.getX(), at.getZ(),
                        net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
        BlockPos origin = new BlockPos(at.getX(), Math.max(level.getSeaLevel(), ground), at.getZ());
        long now = level.getGameTime() - seconds * 20L;
        double[] wind = Atmosphere.wind(level, origin.getX(), origin.getZ());
        long seed = SeedHash.hash(level.getSeed(), origin.getX(), origin.getZ(), 0xCA1DE7AL);
        CalderaPreviewPacket packet = new CalderaPreviewPacket(level.dimension().location(), origin, now, seed,
                (float) wind[0], (float) wind[1], true);
        ACTIVE.put(level, packet);
        broadcast(level, packet);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.caldera_preview.start",
                origin.getX(), origin.getY(), origin.getZ()), false);
        return 1;
    }

    private static int stop(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        CalderaPreviewPacket was = ACTIVE.remove(level);
        if (was != null) {
            STRUCK.remove(was);
            CalderaShock.forget(was);
        }
        broadcast(level, new CalderaPreviewPacket(level.dimension().location(), BlockPos.ZERO, 0, 0, 0, 0, false));
        source.sendSuccess(() -> Component.translatable("command.fts_geology.caldera_preview.stop"), false);
        return 1;
    }

    private static void broadcast(ServerLevel level, CalderaPreviewPacket packet) {
        // Send even outside sight: a player can approach the preview without crossing a loaded event chunk.
        for (ServerPlayer player : level.players()) send(player, packet);
    }

    private static void send(ServerPlayer player, CalderaPreviewPacket packet) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    private static void sync(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        CalderaPreviewPacket packet = ACTIVE.get(level);
        if (packet == null || level.getGameTime() - packet.startTick() >= CalderaTimeline.DURATION) {
            ACTIVE.remove(level);
            packet = new CalderaPreviewPacket(level.dimension().location(), BlockPos.ZERO, 0, 0, 0, 0, false);
        }
        send(player, packet);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    /** Bombs that have struck, per scene. */
    private static final Map<CalderaPreviewPacket, java.util.BitSet> STRUCK = new HashMap<>();

    /**
     * The bombs striking the ground (calderaPreviewImpacts): where a bomb's arc meets the ground in a loaded chunk, an
     * explosion that blows a crater five to ten blocks across and sets fire round it, with its own sound. The same arcs
     * the clients draw (CalderaScene), so the crater opens where the trail ends. Unloaded ground is left alone.
     */
    @SubscribeEvent
    public static void onLevelTick(net.minecraftforge.event.TickEvent.LevelTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        CalderaPreviewPacket scene = ACTIVE.get(level);
        if (scene == null || !com.jeladastudios.ftsgeology.config.GeyserConfig.CALDERA_PREVIEW_IMPACTS.get()) return;
        double seconds = (level.getGameTime() - scene.startTick()) / 20.0;
        if (seconds >= CalderaTimeline.DURATION / 20.0) {
            STRUCK.remove(scene);
            CalderaShock.forget(scene);
            return;
        }
        CalderaShock.tick(level, scene);
        java.util.List<CalderaScene.Bomb> bombs = BOMBS.computeIfAbsent(scene.seed(),
                s -> CalderaScene.bombs(s, CalderaTimeline.IGNITION_TICK / 20.0));
        java.util.BitSet struck = STRUCK.computeIfAbsent(scene, s -> new java.util.BitSet());
        double ox = scene.origin().getX() + 0.5, oy = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        for (int n = 0; n < bombs.size(); n++) {
            CalderaScene.Bomb bomb = bombs.get(n);
            double t = seconds - bomb.start();
            if (t < bomb.flight() * 0.5 || struck.get(n)) continue;
            // Started past this bomb's landing (caldera_preview at): it is not thrown again.
            if (t > bomb.flight() + 2) {
                struck.set(n);
                continue;
            }
            double[] at = bomb.at(Math.min(t, bomb.flight()));
            BlockPos column = BlockPos.containing(ox + at[0], 0, oz + at[2]);
            if (!level.hasChunkAt(column)) {
                if (t > bomb.flight()) struck.set(n);
                continue;
            }
            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    column.getX(), column.getZ());
            if (oy + at[1] > ground && t <= bomb.flight()) continue;
            struck.set(n);
            // A fist-sized bomb a pit two or three blocks across, a house-sized one a crater of ten or more.
            float power = 1.4f + 3.8f * (float) bomb.size();
            level.explode(null, column.getX() + 0.5, ground + 0.5, column.getZ() + 0.5, power, true,
                    net.minecraft.world.level.Level.ExplosionInteraction.BLOCK);
        }
    }

    private static final Map<Long, java.util.List<CalderaScene.Bomb>> BOMBS = new HashMap<>();

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) ACTIVE.remove(level);
    }
}
