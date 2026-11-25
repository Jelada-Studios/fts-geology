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
 * something on instead: 256 holds a strong stroke of lightning in the column, to see what it lights. Three are the
 * bombs' smoke's: 512 draws it without the per-pixel depth under a shader pack (as it was), 1024 without its haze with
 * distance, and 2048 switches a view on that colours each puff by the side of the vent it is on (green nearer than the
 * vent, red beyond it, yellow a bomb's head).
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class AshDebug {

    private AshDebug() {}

    /**
     * As the command last set it. A game begins with the number in config/fts_geology-ashdebug.txt, where that file
     * is (or with -Dfts_geology.ashdebug=N): for pictures taken with nobody at the keyboard.
     */
    private static volatile int mask = atStart();

    private static int atStart() {
        try {
            java.nio.file.Path file = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("fts_geology-ashdebug.txt");
            int set = java.nio.file.Files.isRegularFile(file)
                    ? Integer.parseInt(java.nio.file.Files.readString(file).trim()) : 0;
            set = Integer.getInteger("fts_geology.ashdebug", set) & 4095;
            if (set != 0) GeysersMod.LOGGER.info("Eruption sky layers switched off at the start: {}", set);
            return set;
        } catch (Exception e) {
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
                        .then(Commands.argument("mask", IntegerArgumentType.integer(0, 4095))
                                .executes(ctx -> {
                                    mask = IntegerArgumentType.getInteger(ctx, "mask");
                                    int set = mask;
                                    GeysersMod.LOGGER.info("Eruption sky layers switched off: {}", set);
                                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.ashdebug", set), false);
                                    return 1;
                                }))));
    }
}
