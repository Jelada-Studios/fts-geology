package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.neoforged.fml.ModList;

/**
 * The weather stepping aside for PMWeather (mod id {@code pmweather}), where it is installed. PMWeather keeps a weather
 * of its own: its own storms, its own rain and snow drawn as its own particles, its own clouds and sky, and it answers
 * the game's questions about the rain itself. Two weathers in one world fight: our storms said where it rained on the
 * server while its rain fell somewhere else, our sky darkened under clouds that were never drawn, our rain fog closed in
 * under a sky it had cleared. So with it installed, and the setting left on, this mod's own weather is not run at all:
 * no regional rain or storms of ours, no storm lightning, the rain left to PMWeather's answers, none of our storm clouds,
 * their darkening or the rain's fog. What is the ground's and not the weather's stays: the ash in the sky and its fog, a
 * volcanic winter, an eruption's lightning and thunder, the geysers and the earthquakes.
 *
 * <p>Of PMWeather (it is all rights reserved) only two public things are read, by reflection and never bound to: its
 * wind ({@code WindEngine.getWind}) for this mod's wind, and its rain at a place ({@code WeatherHandler.getPrecipitation}
 * through {@code GameBusEvents.MANAGERS}) for this mod's questions of where it rains. Any failure leaves this mod on
 * its own weather's answers, said in the log once. Whether it is loaded is asked once. The
 * server's setting ({@link GeyserConfig#PMWEATHER_YIELD}) stops our weather being made; the client's
 * ({@link ClientConfig#PMWEATHER_YIELD}) stops it being drawn, for a server that kept it on.</p>
 */
public final class PmWeatherCompat {

    private PmWeatherCompat() {}

    /** Whether PMWeather is installed: the mod list does not change once the game is up, so asked once. */
    private static final boolean LOADED = ModList.get() != null && ModList.get().isLoaded("pmweather");

    /** Whether the server's side has said it steps aside, so it is said in the log once. */
    private static boolean told;

    /** Whether PMWeather is installed. */
    public static boolean active() {
        return LOADED;
    }

    /**
     * Whether this mod's weather is not made on the server: PMWeather installed and the server's setting on. Asked
     * often (every block that asks whether it rains), so cheap: a field and a cached config value.
     */
    public static boolean serverYields() {
        if (!LOADED || !GeyserConfig.PMWEATHER_YIELD.get()) return false;
        if (!told) {
            told = true;
            GeysersMod.LOGGER.info("FT's Geology weather yields to PMWeather: no regional rain, storms or storm clouds of ours");
        }
        return true;
    }

    /**
     * Whether this client draws none of this mod's weather: PMWeather installed and the client's setting on. Asked from
     * client code only; the client's config is not loaded on a dedicated server.
     */
    public static boolean clientYields() {
        return LOADED && ClientConfig.PMWEATHER_YIELD.get();
    }

    // === PMWeather's wind and rain, read by reflection ======================

    /** Metres a second (blocks a second) in a mile an hour: PMWeather's wind is in miles an hour. */
    static final double MPS_PER_MPH = 0.44704;

    /** The strongest wind handed on, blocks a second: a tornado's core would fling ash and steam out of the world. */
    static final double MAX_WIND = 15.0;

    /**
     * How far over the place asked about PMWeather's wind is told the ground lies, blocks: from sixteen under the ground
     * up it reads its wildfires from the nine chunks round the place, and loads them for that.
     */
    static final int GROUND_OVER = 16;

    /** Ticks a value read from PMWeather is kept for its patch of ground before it is read again. */
    private static final long KEEP = 20;

    /** Whether the reflective handles were looked up, and whether reading through them failed once (then never again). */
    private static boolean looked, broken;
    private static java.lang.reflect.Method getWind, getPrecipitation;
    private static java.util.Map<?, ?> managers;

    /** Read values by chunk, kept a second: every steam puff and farmland block may ask. */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<double[]> WIND = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap RAIN = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap();
    private static long windTick = Long.MIN_VALUE, rainTick = Long.MIN_VALUE;
    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> windDim, rainDim;

    /** Looks PMWeather's wind and rain up once; any failure leaves this mod on its own weather's answers. */
    private static boolean handles() {
        if (looked) return !broken;
        looked = true;
        try {
            Class<?> engine = Class.forName("dev.protomanly.pmweather.weather.WindEngine");
            // The form that is told the ground's height: the shorter ones read it from the world's heightmap, which on a
            // server loads the chunk asked about.
            getWind = engine.getMethod("getWind", net.minecraft.world.phys.Vec3.class, net.minecraft.world.level.Level.class,
                    boolean.class, boolean.class, boolean.class, boolean.class, boolean.class, int.class);
            Class<?> handler = Class.forName("dev.protomanly.pmweather.weather.WeatherHandler");
            getPrecipitation = handler.getMethod("getPrecipitation", net.minecraft.world.phys.Vec3.class);
            Object m = Class.forName("dev.protomanly.pmweather.event.GameBusEvents").getField("MANAGERS").get(null);
            managers = (java.util.Map<?, ?>) m;
        } catch (Throwable t) {
            fail(t);
        }
        return !broken;
    }

    private static void fail(Throwable t) {
        if (broken) return;
        broken = true;
        GeysersMod.LOGGER.warn("FT's Geology could not read PMWeather's wind and rain ({}); using its own", t.toString());
    }

    /** Whether PMWeather's wind and rain are to be read here: yielding, on the server's own thread, the handles found. */
    private static boolean readable(net.minecraft.server.level.ServerLevel level) {
        return serverYields() && !broken && level.getServer().isSameThread() && handles();
    }

    /**
     * PMWeather's wind at a place, blocks a tick towards +x and +z, as {@link com.jeladastudios.ftsgeology.weather.Atmosphere#wind}
     * gives this mod's own, or null where it is not to be read or the reading failed. Its storms and tornadoes in, a
     * chunk at a time, and kept a second.
     *
     * <p>No chunk is read or loaded for it, far from any player as well (a caldera's middle, an addon asking through the
     * API): its check of open sky is left out, and it is told a ground {@link #GROUND_OVER} blocks over the place asked
     * about instead of reading the heightmap. A place that far under the ground it is told of is given neither its
     * boost for height over the ground nor the draught of its wildfires, which it reads from the chunks round the
     * place; the wind of its storms and tornadoes is worked out from their own places and is all there.</p>
     */
    public static double[] wind(net.minecraft.server.level.ServerLevel level, double x, double z) {
        if (!readable(level)) return null;
        long now = level.getGameTime();
        if (now - windTick >= KEEP || now < windTick || level.dimension() != windDim) {
            WIND.clear();
            windTick = now;
            windDim = level.dimension();
        }
        int cx = net.minecraft.util.Mth.floor(x) >> 4, cz = net.minecraft.util.Mth.floor(z) >> 4;
        long k = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
        double[] w = WIND.get(k);
        if (w != null) return w;
        // Only where PMWeather keeps a weather of its own, as for its rain: elsewhere (the Nether, the End) this mod's
        // wind is kept, as when PMWeather is not there.
        if (managers.get(level.dimension()) == null) return null;
        try {
            // A whole number of blocks up, so that the place lies a full sixteen under the ground it is told of.
            int y = level.getSeaLevel() + 16;
            net.minecraft.world.phys.Vec3 v = (net.minecraft.world.phys.Vec3) getWind.invoke(null,
                    new net.minecraft.world.phys.Vec3(cx * 16 + 8, y, cz * 16 + 8), level,
                    false, false, false, true, false, y + GROUND_OVER);
            w = blocksPerTick(v.x, v.z);
        } catch (Throwable t) {
            fail(t);
            return null;
        }
        WIND.put(k, w);
        return w;
    }

    /** A wind in miles an hour as blocks a tick, held to {@link #MAX_WIND}; a reading that is no number is still air. */
    static double[] blocksPerTick(double mphX, double mphZ) {
        double wx = mphX * MPS_PER_MPH, wz = mphZ * MPS_PER_MPH;
        if (!Double.isFinite(wx) || !Double.isFinite(wz)) return new double[]{0, 0};
        double speed = Math.hypot(wx, wz);
        if (speed > MAX_WIND) {
            wx *= MAX_WIND / speed;
            wz *= MAX_WIND / speed;
        }
        return new double[]{wx / 20.0, wz / 20.0};
    }

    /**
     * Whether PMWeather, where this mod's weather has stepped aside for it, has any rain over a block's chunk; false
     * where the weather is not PMWeather's. For the roofs other mods keep over a place (RainRoofs): the world's own
     * rain is never on where PMWeather runs a server's weather, so its rain says whether a roof is worth asking. The reading
     * is {@link #rain}'s, kept a second a chunk, so an entity asking every tick costs a look-up; where it cannot be
     * read it counts as raining, so that a roof is still asked.
     */
    public static boolean rainsOver(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos) {
        return serverYields() && rain(level, pos.getX(), pos.getZ(), 1f) > 0f;
    }

    /**
     * How hard PMWeather has it raining (or snowing) at a place, 0 to 1, or {@code fallback} where it is not to be read,
     * the level has no weather of PMWeather's or the reading failed. A chunk at a time, kept a second.
     */
    public static float rain(net.minecraft.server.level.ServerLevel level, int x, int z, float fallback) {
        if (!readable(level)) return fallback;
        long now = level.getGameTime();
        if (now - rainTick >= KEEP || now < rainTick || level.dimension() != rainDim) {
            RAIN.clear();
            rainTick = now;
            rainDim = level.dimension();
        }
        long k = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
        if (RAIN.containsKey(k)) return RAIN.get(k);
        float r;
        try {
            Object h = managers.get(level.dimension());
            if (h == null) return fallback;
            Object p = getPrecipitation.invoke(h, new net.minecraft.world.phys.Vec3((x >> 4) * 16 + 8, level.getSeaLevel(), (z >> 4) * 16 + 8));
            r = p instanceof Float f && Float.isFinite(f) ? net.minecraft.util.Mth.clamp(f, 0f, 1f) : fallback;
        } catch (Throwable t) {
            fail(t);
            return fallback;
        }
        RAIN.put(k, r);
        return r;
    }
}
