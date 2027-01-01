// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;

/**
 * {@code /ftsdebug lava}, on the client only, beside {@code /ftsdebug ash}: a made-up lava flow to look at the smooth
 * lava surface before the server sends any ({@link FakeLavaFlow}). {@code start [speed] [radius]} starts one a few blocks
 * before the player, at {@code speed} blocks a second (0.25 if not given: 2.5 m/s at the world's scale) out to
 * {@code radius} blocks (24); {@code stop} takes it away; {@code status} tells what the edges, the meshes and the
 * server's field packets cost a tick; {@code hold <ticks>} holds the server's field packets back that long, then lets
 * them in at once, to see the edge wait at the ring ahead and not jump; {@code crust <0..255>} draws every column's crust
 * at that state, to look at the crust ramp, and {@code crust off} gives the flows their own again. Only in a build made
 * for testers ({@link com.jeladastudios.ftsgeology.util.TestBuild}): a player has no use for a flow that is not there.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class LavaDebug {

    private LavaDebug() {}

    static final double SPEED = 0.25;
    static final int RADIUS = 24;

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        if (com.jeladastudios.ftsgeology.util.TestBuild.name() == null) return;
        event.getDispatcher().register(Commands.literal("ftsdebug")
                .then(Commands.literal("lava")
                        .then(Commands.literal("start")
                                .executes(ctx -> start(ctx, SPEED, RADIUS))
                                .then(Commands.argument("speed", DoubleArgumentType.doubleArg(0.01, 12.5))
                                        .executes(ctx -> start(ctx, DoubleArgumentType.getDouble(ctx, "speed"), RADIUS))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(2, 64))
                                                .executes(ctx -> start(ctx, DoubleArgumentType.getDouble(ctx, "speed"),
                                                        IntegerArgumentType.getInteger(ctx, "radius"))))))
                        .then(Commands.literal("stop").executes(ctx -> {
                            FakeLavaFlow.stop();
                            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.lavadebug.stop"), false);
                            return 1;
                        }))
                        .then(Commands.literal("hold")
                                .then(Commands.argument("ticks", IntegerArgumentType.integer(0, 400)).executes(ctx -> {
                                    int ticks = IntegerArgumentType.getInteger(ctx, "ticks");
                                    ClientLavaFlows.hold(ticks);
                                    GeysersMod.LOGGER.info("Lava field held for {} ticks", ticks);
                                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.lavadebug.hold", ticks), false);
                                    return 1;
                                })))
                        .then(Commands.literal("crust")
                                .then(Commands.literal("off").executes(ctx -> crust(ctx, -1)))
                                .then(Commands.argument("state", IntegerArgumentType.integer(0, 255))
                                        .executes(ctx -> crust(ctx, IntegerArgumentType.getInteger(ctx, "state")))))
                        .then(Commands.literal("status").executes(ctx -> {
                            if (ClientLavaFlows.all().isEmpty()) {
                                ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.lavadebug.none"), false);
                                return 0;
                            }
                            String line = LavaMesh.status();
                            GeysersMod.LOGGER.info("Lava mesh: {}", line);
                            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.lavadebug.status", line), false);
                            return 1;
                        }))));
    }

    /** Draws every column's crust at {@code state} (0 molten to 255 set), or as the flow has it again (-1). */
    private static int crust(CommandContext<CommandSourceStack> ctx, int state) {
        LavaMesh.crustOverride = state;
        String shown = state < 0 ? "off" : Integer.toString(state);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.lavadebug.crust", shown), false);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> ctx, double speed, int radius) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (mc.level == null || p == null) return 0;
        net.minecraft.world.phys.Vec3 look = p.getLookAngle();
        int y = FakeLavaFlow.start(mc.level, p.getX(), p.getZ(), look.x, look.z, speed, radius);
        int x = FakeLavaFlow.sourceX(), z = FakeLavaFlow.sourceZ();
        String sp = String.format(Locale.ROOT, "%.2f", speed);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.lavadebug.start", x, y, z, sp, radius,
                FakeLavaFlow.columns()), false);
        if (!LavaMesh.on()) {
            ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.lavadebug.off"), false);
        }
        return 1;
    }
}
