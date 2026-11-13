package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * {@code /ftsdebug ash <mask>}, on the client only: switches off the layers an eruption lays over the sky and the view,
 * one bit each, to find which of them a shader pack or Distant Horizons draws wrong (a black half of the screen, a
 * see-through current): 1 the ash sky's veil pass, 2 the sky's colour, 4 the clouds' colour and the stars, 8 the fog,
 * 16 the eruption's cloud and current, 32 the bombs, 64 Distant Horizons' fog and clouds, 128 the game's clouds left
 * out under the ash. 0 puts them all back. Not kept: a new game starts with all of them on. One bit switches
 * something on instead: 256 holds a strong stroke of lightning in the column, to see what it lights.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class AshDebug {

    private AshDebug() {}

    /**
     * As the command last set it. A game started with -Dfts_geology.ashdebug=N, or with FTS_GEOLOGY_ASHDEBUG=N in its
     * environment, begins with N: for pictures taken with nobody at the keyboard.
     */
    private static volatile int mask = atStart();

    private static int atStart() {
        try {
            String env = System.getenv("FTS_GEOLOGY_ASHDEBUG");
            return Integer.getInteger("fts_geology.ashdebug", env == null ? 0 : Integer.parseInt(env.trim())) & 511;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Whether a layer is switched off. */
    public static boolean off(int bit) {
        return (mask & bit) != 0;
    }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ftsdebug")
                .then(Commands.literal("ash")
                        .then(Commands.argument("mask", IntegerArgumentType.integer(0, 511))
                                .executes(ctx -> {
                                    mask = IntegerArgumentType.getInteger(ctx, "mask");
                                    int set = mask;
                                    GeysersMod.LOGGER.info("Eruption sky layers switched off: {}", set);
                                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.ashdebug", set), false);
                                    return 1;
                                }))));
    }
}
