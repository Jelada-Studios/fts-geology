// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
 *
 * <p>The rest draw a look of the eruption's cloud the old way (some of them by default, DEFAULT_OLD: there the bit
 * draws the newer way), so the old picture and the new come from one build and
 * can be set side by side: 4096 the ground current's old shape (a smooth ellipse standing as a wall, its rim smooth),
 * 8192 the cloud stopped hard at the terrain it meets, 16384 no ash laid over the game's fogged far terrain, 32768 the
 * far column's old foot without Distant Horizons (cut flat over the haze), 65536 the old view from inside the ash (as
 * thick near the eye as anywhere, the blast's full fire and white-out by day), 131072 the ring vents' old upright
 * columns, 262144 the old shade on the ground under the cloud, 524288 the scene's old start (its column whole and at
 * its full width, a wide head on it, from the first second; EruptionProfile.columnGrow).</p>
 *
 * <p>And the cost levers of round 310, each its old way, so the frames and pictures with and without each come from
 * one build: 1048576 the cloud's picture at half the screen at MEDIUM and laid on the sky smoothed plainly (not two
 * fifths, smoothed sharply), 2097152 the far samples' light in three steps, 4194304 the march going on to the last
 * fiftieth of the light, 8388608 the sky pass marched over the terrain too, 16777216 the bombs' smallest puffs drawn
 * at two pixels (not left out under one).</p>
 *
 * <p>And 67108864 the ash behind glass, water and ice left out, as before round 352 (ClientCalderaPreview
 * .keepBeforeSeeThrough; the bit was the blocky style's, gone); 134217728 the eruption cloud's colours of round 310's first pass (the sky's
 * light bluer on the ash, the column and the umbrella paler, the fire by day as bright as at night and all over); 268435456 the ash laid on a shader pack's finished picture as
 * drawn, not fitted to it (round 313: ClientCalderaPreview.keepSceneKey); 536870912 the ground current drawn as its
 * plain ellipse, not over the land as the server runs it (ClientCurrentField).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class AshDebug {

    private AshDebug() {}

    /** Every bit there is. */
    private static final int ALL = (1 << 30) - 1;

    /**
     * The old looks drawn by default since round 315: the release's (round 309's) ground current's shape (4096), far
     * column foot (32768) and ring vents' columns (131072), its view from inside the ash with the current's fire at its
     * front (65536), its ground shade (262144), its colours (134217728), MEDIUM's picture at
     * half the screen smoothed plainly (1048576), the far light in three steps and the march to the last fiftieth
     * (2097152, 4194304), and the ash laid on a shader pack's picture as drawn (268435456). Round 310's ways were found
     * a worse picture for no frames gained. A bit set by the command or the file turns its look the other way from
     * this default: 0 is the default, and these bits together draw round 310's ways.
     */
    static final int DEFAULT_OLD = 4_096 | 32_768 | 131_072 | 65_536 | 262_144 | 1_048_576
            | 2_097_152 | 4_194_304 | 134_217_728 | 268_435_456;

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
            set = Integer.getInteger("fts_geology.ashdebug", set) & ALL;
            if (set != 0) GeysersMod.LOGGER.info("Eruption sky layers switched off at the start: {}", set);
            return set;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Whether a layer is switched off. */
    public static boolean off(int bit) {
        return ((mask ^ DEFAULT_OLD) & bit) != 0;
    }

    /**
     * The looks of the eruption's cloud to draw the old way, for its shader (caldera_cloud.fsh, OldLook): the bits from
     * 4096 up, the defaults (DEFAULT_OLD) counted in, moved down to 1.
     */
    public static int oldLook() {
        return ((mask ^ DEFAULT_OLD) & ALL) >>> 12;
    }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ftsdebug")
                .then(Commands.literal("ash")
                        .then(Commands.argument("mask", IntegerArgumentType.integer(0, ALL))
                                .executes(ctx -> {
                                    mask = IntegerArgumentType.getInteger(ctx, "mask");
                                    int set = mask;
                                    GeysersMod.LOGGER.info("Eruption sky layers switched off: {}", set);
                                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.ashdebug", set), false);
                                    return 1;
                                }))));
    }
}
