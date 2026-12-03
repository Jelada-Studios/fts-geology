package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.GeysersMod;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * PMWeather's wind as the client has it, for what only the eye sees of the wind: an anemometer's cups. Where this mod's
 * weather has stepped aside for PMWeather the server tells the client no wind of its own, and the cups stood still in
 * a gale; PMWeather's client works its wind out itself, from the same noise and the storms it was sent, so it is asked
 * here.
 *
 * <p>Client only: it is asked from the client's own tick and reads PMWeather's client-side weather. By reflection,
 * looked up once, and nothing of PMWeather bound to or copied (it is all rights reserved); whatever fails is said in
 * the log once and the cups go by this mod's own wind for good. A chunk's wind is read at most once a second, at the
 * first anemometer in it that asks.</p>
 */
public final class PmWeatherClientWind {

    private PmWeatherClientWind() {}

    /** Ticks a chunk's wind is kept before it is read again. */
    private static final long KEEP = 20;

    private static boolean looked, broken;
    private static Field weatherHandler;
    private static Method getWind;

    private static final Long2FloatOpenHashMap SPEED = new Long2FloatOpenHashMap();
    private static long stamp = Long.MIN_VALUE;
    private static WeakReference<Level> of = new WeakReference<>(null);

    private static boolean handles() {
        if (looked) return !broken;
        looked = true;
        try {
            weatherHandler = Class.forName("dev.protomanly.pmweather.event.GameBusClientEvents").getField("weatherHandler");
            getWind = Class.forName("dev.protomanly.pmweather.weather.WindEngine").getMethod("getWind", Vec3.class, Level.class,
                    boolean.class, boolean.class, boolean.class, boolean.class, boolean.class, int.class);
        } catch (Throwable t) {
            fail(t);
        }
        return !broken;
    }

    private static void fail(Throwable t) {
        if (broken) return;
        broken = true;
        Throwable cause = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        GeysersMod.LOGGER.warn("FT's Geology could not read PMWeather's wind on the client ({}); anemometers turn by its own", cause.toString());
    }

    /**
     * PMWeather's wind over an anemometer on the client, metres a second, its storms and tornadoes in it; or below 0
     * where it is not to be read: no PMWeather, not the client's level, its client weather not up yet (between
     * worlds), or the reading failed. The ground's height is the client's own heightmap at the instrument, whose chunk
     * the client has, and nothing is loaded for it.
     */
    public static float speed(Level level, BlockPos pos) {
        if (!PmWeatherCompat.active() || broken || !level.isClientSide || !handles()) return -1f;
        long now = level.getGameTime();
        if (now - stamp >= KEEP || now < stamp || of.get() != level) {
            SPEED.clear();
            stamp = now;
            of = new WeakReference<>(level);
        }
        long k = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        if (SPEED.containsKey(k)) return SPEED.get(k);
        float speed;
        try {
            if (weatherHandler.get(null) == null) return -1f;
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
            Vec3 w = (Vec3) getWind.invoke(null, new Vec3(pos.getX(), pos.getY() + 1, pos.getZ()), level,
                    false, false, false, true, false, ground);
            double v = PmWeatherMath.mphToMps(Math.hypot(w.x, w.z));
            speed = Double.isFinite(v) ? (float) v : 0f;
        } catch (Throwable t) {
            fail(t);
            return -1f;
        }
        SPEED.put(k, speed);
        return speed;
    }
}
