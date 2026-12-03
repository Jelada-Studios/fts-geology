package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * One of PMWeather's own lightning bolts, drawn as a stroke from the cloud to the ground, for an eruption's strong
 * stroke, where PMWeather is installed. The glowing strokes inside the column and the flash of the sky stay this mod's
 * as they are; this is one more thing to see, on the client alone. For a great column (a caldera's or a Plinian
 * summit's scene) the stroke comes down somewhere under the umbrella, a few hundred blocks round the vent; for a small
 * eruption's column at the stroke's own place across the ground. PMWeather draws a bolt from high over its clouds down
 * to its foot, and nothing for a foot above its cloud layer, so the foot is put on the ground and left out where that
 * ground is too high.
 *
 * <p>Only the drawing is PMWeather's: the bolt is put straight into the list its client draws from, so no thunder of
 * PMWeather's is played (this mod's thunder is, ThunderVoice), nothing is burnt or hurt and nothing is sent to the
 * server. The way through PMWeather's own queue of strokes to come was not taken, as that plays PMWeather's thunder as
 * well and the stroke would roll twice.</p>
 *
 * <p>PMWeather is all rights reserved: three public things of its client are reached by reflection and never bound to,
 * the weather of the world the client is in ({@code GameBusClientEvents.weatherHandler}), its list of bolts being drawn
 * ({@code WeatherHandlerClient.lightnings}) and the bolt's constructor ({@code ClientLightning(Vec3, Level, float)}).
 * They are looked up once, the first time a bolt is wanted, and only for PMWeather's 0.17 line, whose names these
 * are; any failure is said in the log once and no bolt is tried again. Asked only from the client's tick, never while
 * a frame is drawn, as PMWeather walks the same list as it draws. Without PMWeather it returns at once on a field.</p>
 */
public final class PmWeatherBolts {

    private PmWeatherBolts() {}

    /** Whether PMWeather of the 0.17 line is installed: the mod list does not change once the game is up, so asked once. */
    private static final boolean FITS = PmWeatherCompat.active() && PmWeatherBoltMath.versionFits(version());

    /** Whether the handles were looked up, and whether that or a bolt failed once (then never again). */
    private static boolean looked, broken;
    private static java.lang.reflect.Field weatherHandler, lightnings;
    private static java.lang.reflect.Constructor<?> bolt;
    private static Class<?> clientHandler;

    /** The game tick the last bolt was added at, and in which world. */
    private static long lastTick = Long.MIN_VALUE;
    private static Level lastLevel;

    private static String version() {
        try {
            return ModList.get().getModContainerById("pmweather")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * A strong stroke of a great column: one of PMWeather's bolts comes down to the ground at a place round the vent
     * {@code ventX, ventZ}, drawn from {@code seed} (the scene's and the stroke's, so all who watch see it at one place),
     * no farther than {@link PmWeatherBoltMath#reach} for a scene {@code space} times the caldera's.
     */
    public static void underUmbrella(double ventX, double ventZ, double space, long seed) {
        if (!wanted()) return;
        double[] off = PmWeatherBoltMath.place(seed, PmWeatherBoltMath.reach(space));
        strike(ventX + off[0], ventZ + off[1]);
    }

    /** A strong stroke of a small eruption's column: one of PMWeather's bolts comes down to the ground under it. */
    public static void under(double x, double z) {
        if (!wanted()) return;
        strike(x, z);
    }

    /** Whether a bolt is to be tried at all: PMWeather of the 0.17 line, the setting on, nothing failed. */
    private static boolean wanted() {
        return FITS && !broken && ClientConfig.PMWEATHER_LIGHTNING.get();
    }

    /**
     * The bolt put on the ground at {@code x, z}: left out where that ground's chunk is not held by the client (its
     * height would be the world's floor), where the ground is higher than PMWeather draws, where it is farther from
     * the camera than the client draws, or where a bolt was added less than {@link PmWeatherBoltMath#MIN_GAP} ticks ago.
     */
    private static void strike(double x, double z) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        long now = level.getGameTime();
        if (level == lastLevel && !PmWeatherBoltMath.due(now, lastTick)) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        double sight = mc.options.getEffectiveRenderDistance() * 16.0;
        if (!PmWeatherBoltMath.within(x - eye.x, z - eye.z, sight)) return;
        int bx = net.minecraft.util.Mth.floor(x), bz = net.minecraft.util.Mth.floor(z);
        // The client stands an empty chunk in for one it does not hold, whose heights are the world's floor.
        var chunk = level.getChunkSource().getChunk(bx >> 4, bz >> 4, false);
        if (chunk == null || chunk instanceof net.minecraft.world.level.chunk.EmptyLevelChunk) return;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
        if (!PmWeatherBoltMath.footFits(ground)) return;
        if (!handles()) return;
        try {
            Object handler = weatherHandler.get(null);
            // None between worlds, and a client's weather is always the client's kind.
            if (!clientHandler.isInstance(handler)) return;
            @SuppressWarnings("unchecked")
            java.util.List<Object> list = (java.util.List<Object>) lightnings.get(handler);
            Vec3 foot = new Vec3(bx + 0.5, ground, bz + 0.5);
            list.add(bolt.newInstance(foot, level, PmWeatherBoltMath.STRENGTH));
            lastTick = now;
            lastLevel = level;
            GeysersMod.LOGGER.debug("FT's Geology added a PMWeather bolt for an eruption's stroke at {} {} {}",
                    foot.x, foot.y, foot.z);
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Looks PMWeather's three handles up once, each by its exact name and types. */
    private static boolean handles() {
        if (looked) return !broken;
        looked = true;
        try {
            weatherHandler = Class.forName("dev.protomanly.pmweather.event.GameBusClientEvents").getField("weatherHandler");
            clientHandler = Class.forName("dev.protomanly.pmweather.weather.WeatherHandlerClient");
            lightnings = clientHandler.getField("lightnings");
            bolt = Class.forName("dev.protomanly.pmweather.weather.effects.ClientLightning")
                    .getConstructor(Vec3.class, Level.class, float.class);
            if (!java.util.List.class.isAssignableFrom(lightnings.getType())) {
                throw new NoSuchFieldException("lightnings is a " + lightnings.getType().getName());
            }
        } catch (Throwable t) {
            fail(t);
        }
        return !broken;
    }

    private static void fail(Throwable t) {
        if (broken) return;
        broken = true;
        GeysersMod.LOGGER.warn("FT's Geology could not add PMWeather's lightning bolts ({}); its own strokes only", t.toString());
    }
}
