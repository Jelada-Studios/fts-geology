// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.dh.DhDepth;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

import java.util.Locale;

/**
 * For measuring only, with the Java option {@code -Dfts.cloudDebug=true}: every two seconds a line in the log of the
 * weather over the player against the clouds drawn over them (round 382, rain seen falling from a clear sky): how hard
 * it rains there and what the server says of the storm, the cloud field's cover and the cell over the player as drawn,
 * whether the clouds were drawn lately and from where (the game's cloud call or the mod's own pass), the Clouds option,
 * the clouds' level and the fog they went into in the last frame drawn, and what Distant Horizons is doing. Off, nothing
 * of it runs.
 */
final class CloudDebug {

    private CloudDebug() {}

    static final boolean ON = Boolean.getBoolean("fts.cloudDebug");

    /** What the last frame of clouds drawn came to: the way, the fog round them, the game's fog, cells in the mesh. */
    private static volatile String way = "never";
    private static volatile float fogStart, fogEnd, gameStart, gameEnd, gap;
    private static volatile int cells;
    /** Why the mod's own pass last let a frame go, or what it drew. */
    private static volatile String pass = "not asked";

    static void drawn(boolean own, float start, float end, float gStart, float gEnd, float height, double camY, int meshCells) {
        way = own ? "own pass" : "game call";
        fogStart = start;
        fogEnd = end;
        gameStart = gStart;
        gameEnd = gEnd;
        gap = (float) (height - camY);
        cells = meshCells;
    }

    static void pass(String why) {
        pass = why;
    }

    private static final float[] SAMPLE = new float[4], DECK = new float[2];

    /** One line, every forty ticks of the game running. */
    static void tick(ClientLevel level, LocalPlayer player) {
        if (!ON || level.getGameTime() % 40 != 0) return;
        Minecraft mc = Minecraft.getInstance();
        double x = player.getX(), z = player.getZ();
        String field = "no sky";
        if (ClientSky.ready()) {
            ClientSky.sample(x, z, level.getGameTime(), SAMPLE);
            field = String.format(Locale.ROOT, "cover %.2f dark %.2f rain %.2f", SAMPLE[0], SAMPLE[1], SAMPLE[3]);
        }
        String deck = CloudRenderer.deckAt(level, x, z, 1f, DECK)
                ? String.format(Locale.ROOT, "deck %.0f-%.0f", DECK[0], DECK[1]) : "clear over";
        GeysersMod.LOGGER.info(String.format(Locale.ROOT,
                "Cloud debug at %.0f %.0f %.0f: told %s rain %.3f storm %.3f coming %.3f overhead %.2f; %s; %s; drawn lately %s"
                        + " (%s, %d cells, fog %.0f-%.0f, game fog %.0f-%.0f, gap %.0f); clouds option %s, height %.0f,"
                        + " render distance %d, pack %s, ash hides %s; Distant Horizons %s drawing %s own clouds %s depth '%s'; pass: %s",
                x, player.getEyeY(), z, LocalWeather.active(), LocalWeather.rain(1f), LocalWeather.storm(1f),
                LocalWeather.rainComing(), LocalWeather.overheadNow(1f), field, deck, CloudRenderer.drawnLately(), way, cells,
                fogStart, fogEnd, gameStart, gameEnd, gap, mc.options.getCloudsType(), level.effects().getCloudHeight(),
                mc.options.getEffectiveRenderDistance(), ShaderWater.packInUse(), ClientAshSky.hidesClouds(1f),
                DhDepth.installed(), DhDepth.drawingOn(), DhDepth.farClouds(), DhDepth.state(), pass));
    }
}
