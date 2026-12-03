package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2f;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PMWeather's air as a weather station reads it, where this mod's weather has stepped aside for it (see
 * {@link PmWeatherCompat}): with its weather running, this mod's own pressure systems stand still and its storms never
 * come, so an instrument reading them showed a weather that was not there. Here the instruments are given PMWeather's:
 * the air's temperature and dew point, the pressure at the instrument and at sea level, its wind as strong as it
 * blows, its rain and hail, its cloud, and the storms it has out.
 *
 * <p>PMWeather is all rights reserved: nothing of it is bound to or copied. Its public methods and fields are looked up
 * by name once, by reflection, and no type of it is in any signature here. Whatever goes wrong, a class renamed in a
 * new version among it, is said in the log once and the readings are given up for good: every caller is handed null
 * (or no storms) and falls back to this mod's own weather, as without PMWeather. Its wind and rain for the rest of the
 * mod ({@link PmWeatherCompat#wind}, {@link PmWeatherCompat#rain}) are looked up apart and go on.</p>
 *
 * <p>Read only where this mod's weather itself would run and has stepped aside: the overworld, on the server's own
 * thread, at a place whose chunk is loaded. No chunk is loaded for a reading. What is read is kept a second, so a
 * station asked by its terminal, its comparators and a player in the same moment is read once.</p>
 */
public final class PmWeatherReadings {

    private PmWeatherReadings() {}

    /**
     * The air at an instrument: the temperature and the dew point, degrees C; the pressure at the instrument's own
     * height and brought to sea level, hectopascals; the relative humidity, 0 to 1, worked out here from the two
     * temperatures ({@link PmWeatherMath#relativeHumidity}); the wind, metres a second and the bearing it comes from
     * (0 north, 90 east), not held to any most; the rain and the hail, 0 to 1; the cloud over the place and how much of
     * it is thundercloud, 0 to 1. For a time other than now ({@link #at}) the wind is not known and is no number, the
     * rain is the background's alone without the storms, and the hail is none.
     */
    public record Air(double temperature, double dewPoint, double stationPressure, double seaPressure, double humidity,
                      double windSpeed, double windFrom, float rain, float hail, float cloud, float thunderCloud) {}

    /**
     * A storm of PMWeather's as it stands now: its type's id ({@code pmweather:supercell} and the like), its stage,
     * whether it is dying and whether it has a tornado down, where its middle is, how far it moves a tick towards +x
     * and +z, its wind in miles an hour (as PMWeather keeps it, and as the scales in {@link PmWeatherMath} ask) and its
     * width in blocks.
     */
    public record StormSeen(String type, int stage, boolean dying, boolean tornadic, double x, double z, double vx, double vz,
                            int windMph, float width) {}

    /** Ticks a reading is kept before PMWeather is asked again. */
    private static final long KEEP = 20;

    /** Blocks a storm moves in a tick for one of its velocity, as its own stepping has it. */
    private static final double STORM_STEP = 0.1;

    /** How many chunks round an instrument its wind may read for the draught of wildfires. */
    private static final int FIRE_RING = 2;

    private static boolean looked, broken;
    private static Map<?, ?> managers;
    private static Method rainNow, rainAhead, hailNow, getStorms, cloudDensity, samplePoint, pointTemperature, pointDew, pointPressure,
            getWind;
    /**
     * A storm's own methods, found by name and signature alone. Looking one up through {@code Class.getMethod} makes
     * the JVM resolve every public method of the class, and PMWeather's storm has one that takes a client-only particle
     * ({@code pull(Particle, float)}): on a dedicated server that class may not load, and the lookup failed there.
     */
    private static MethodHandle stormTornadic, typeId, stormRain, stormHail, stormBaseWind, stormRawWind, stormAddRain, stormWet;
    private static Field stormPosition, stormVelocity, stormWind, stormStage, stormWidth, stormDying, stormType, stormVisual, stormDead,
            stormSize, rainStrength;

    /** A reading's key: the instrument's place, how far ahead, and whether it is the full reading of now. */
    private record Key(long pos, int advance, boolean now) {}

    private static final Map<Key, Air> AIR = new HashMap<>();
    private static long airTick = Long.MIN_VALUE;
    private static List<StormSeen> seen = List.of();
    private static long seenTick = Long.MIN_VALUE;

    /** Looks everything read of PMWeather up, once; any failure gives the readings up for good. */
    private static boolean handles() {
        if (looked) return !broken;
        looked = true;
        try {
            String base = "dev.protomanly.pmweather.";
            ClassLoader loader = PmWeatherReadings.class.getClassLoader();
            managers = (Map<?, ?>) Class.forName(base + "event.GameBusEvents").getField("MANAGERS").get(null);
            Class<?> handler = Class.forName(base + "weather.WeatherHandler");
            rainNow = handler.getMethod("getPrecipitation", Vec3.class);
            rainAhead = handler.getMethod("getPrecipitation", Vec3.class, int.class);
            hailNow = handler.getMethod("getHail", Vec3.class);
            getStorms = handler.getMethod("getStorms");
            cloudDensity = Class.forName(base + "weather.Clouds").getMethod("getCloudDensity", handler, Vector2f.class,
                    float.class, boolean.class, int.class);
            // Its radar is only named for the signature: none is ever handed over, and the class is not started for it.
            Class<?> radar = Class.forName(base + "block.entity.RadarBlockEntity", false, loader);
            samplePoint = Class.forName(base + "weather.ThermodynamicEngine").getMethod("samplePoint", handler, Vec3.class,
                    Level.class, radar, int.class, Integer.class);
            Class<?> point = samplePoint.getReturnType();
            pointTemperature = point.getMethod("temperature");
            pointDew = point.getMethod("dewpoint");
            pointPressure = point.getMethod("pressure");
            getWind = Class.forName(base + "weather.WindEngine").getMethod("getWind", Vec3.class, Level.class,
                    boolean.class, boolean.class, boolean.class, boolean.class, boolean.class, int.class);
            Class<?> storm = Class.forName(base + "weather.Storm");
            stormPosition = storm.getField("position");
            stormVelocity = storm.getField("velocity");
            stormWind = storm.getField("windspeed");
            stormStage = storm.getField("stage");
            stormWidth = storm.getField("width");
            stormDying = storm.getField("isDying");
            stormType = storm.getField("stormType");
            stormVisual = storm.getField("visualOnly");
            stormDead = storm.getField("dead");
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            stormTornadic = lookup.findVirtual(storm, "isTornadic", MethodType.methodType(boolean.class));
            typeId = lookup.findVirtual(stormType.getType(), "getId", MethodType.methodType(String.class));
            stormRain = lookup.findVirtual(storm, "getPrecipitation", MethodType.methodType(float.class, Vec3.class));
            stormHail = lookup.findVirtual(storm, "getHail", MethodType.methodType(float.class, Vec3.class));
            stormBaseWind = lookup.findVirtual(storm, "getBaseWind", MethodType.methodType(Vec3.class, Vec3.class));
            stormRawWind = lookup.findVirtual(storm, "getRawWind", MethodType.methodType(Vec3.class, Vec3.class));
            stormAddRain = lookup.findVirtual(storm, "addToPrecip", MethodType.methodType(float.class, float.class, float.class));
            stormWet = lookup.findVirtual(storm, "hasPrecipitation", MethodType.methodType(boolean.class));
            Class<?> config = Class.forName(base + "config.ServerConfig");
            stormSize = config.getField("stormSize");
            rainStrength = config.getField("rainStrength");
        } catch (Throwable t) {
            fail(t);
        }
        return !broken;
    }

    private static void fail(Throwable t) {
        if (broken) return;
        broken = true;
        AIR.clear();
        seen = List.of();
        Throwable cause = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        GeysersMod.LOGGER.warn("FT's Geology could not read PMWeather's air for its instruments ({}); they show its own weather", cause.toString());
    }

    /**
     * PMWeather's keeper of the level's weather, or null where the instruments read this mod's own: PMWeather not
     * there or not yielded to, another dimension than the overworld, another thread than the server's, or the readings
     * given up.
     */
    private static Object handler(ServerLevel level) {
        if (!PmWeatherCompat.serverYields() || broken || !Level.OVERWORLD.equals(level.dimension())
                || !level.getServer().isSameThread() || !handles()) return null;
        return managers.get(level.dimension());
    }

    /** Whether the instruments of this level read PMWeather's air now, and its storms are the ones to tell of. */
    public static boolean reads(ServerLevel level) {
        return handler(level) != null;
    }

    /**
     * The air at an instrument now, PMWeather's storms and tornadoes in it, or null where it is not PMWeather's to say
     * (see {@link #reads}), the instrument's chunk is not loaded, or the reading failed: then the caller's own weather
     * answers. Kept a second for the place.
     */
    public static Air now(ServerLevel level, BlockPos pos) {
        return read(level, pos, 0, true);
    }

    /**
     * The air at an instrument {@code advance} ticks from now (or before now, below 0), as far as PMWeather's
     * background weather sets it: the temperature, the dew point, the pressures, the humidity, the background's rain
     * and the cloud. The storms' rain, the hail and the wind are not in it (see {@link Air}). Null as {@link #now}.
     */
    public static Air at(ServerLevel level, BlockPos pos, int advance) {
        return read(level, pos, advance, false);
    }

    private static Air read(ServerLevel level, BlockPos pos, int advance, boolean now) {
        Object h = handler(level);
        if (h == null) return null;
        long tick = level.getGameTime();
        if (PmWeatherMath.stale(tick, airTick, KEEP)) {
            AIR.clear();
            airTick = tick;
        }
        Key k = new Key(pos.asLong(), advance, now);
        Air a = AIR.get(k);
        if (a != null) return a;
        // Its air reads the chunk it is asked about, and loads it for that: only a chunk already here is asked about.
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return null;
        try {
            // Whole numbers of blocks along x and z: it cuts the fraction off towards zero, which west and north of the
            // world's middle is the next column, and at a chunk's edge the next chunk.
            double x = pos.getX(), z = pos.getZ();
            int sea = level.getSeaLevel();
            Object here = samplePoint.invoke(null, h, new Vec3(x, pos.getY() + 0.5, z), level, null, advance, null);
            // The same column with the ground told to lie at the sea: its pressure field itself, nothing taken off for height.
            Object low = samplePoint.invoke(null, h, new Vec3(x, sea, z), level, null, advance, Integer.valueOf(sea));
            double t = number(pointTemperature.invoke(here)), td = number(pointDew.invoke(here));
            double station = number(pointPressure.invoke(here)), seaLevel = number(pointPressure.invoke(low));
            if (!Double.isFinite(t) || !Double.isFinite(td) || !Double.isFinite(station) || !Double.isFinite(seaLevel)) return null;
            Vec3 middle = new Vec3(x + 0.5, pos.getY() + 0.5, z + 0.5);
            double speed = Double.NaN, from = Double.NaN;
            float rain, hail = 0f;
            if (now) {
                Vec3 w = (Vec3) getWind.invoke(null, new Vec3(x, pos.getY() + 1, z), level, false, false, false, true, false,
                        windGround(level, pos));
                speed = PmWeatherMath.mphToMps(Math.hypot(w.x, w.z));
                from = PmWeatherMath.bearingFrom(w.x, w.z);
                if (!Double.isFinite(speed) || !Double.isFinite(from)) speed = from = 0;
                rain = share(rainNow.invoke(h, middle));
                hail = share(hailNow.invoke(h, middle));
            } else {
                rain = share(rainAhead.invoke(h, middle, advance));
            }
            float cloud = share(cloudDensity.invoke(null, h, new Vector2f((float) middle.x, (float) middle.z), 0f, false, advance));
            float thunder = share(cloudDensity.invoke(null, h, new Vector2f((float) middle.x, (float) middle.z), 0f, true, advance));
            a = new Air(t, td, station, seaLevel, PmWeatherMath.relativeHumidity(t, td), speed, from, rain, hail, cloud, thunder);
        } catch (Throwable e) {
            fail(e);
            return null;
        }
        AIR.put(k, a);
        return a;
    }

    /**
     * The ground's height PMWeather's wind is told of at an instrument. With every chunk within {@link #FIRE_RING} of
     * the instrument's loaded, the real one, as its own weather station reads: then its gain with height over the
     * ground and the draught of its wildfires are in the wind, and the chunks it reads the fires from (the nine round
     * a point within a chunk of the instrument) are all here. With any of them missing it is told of a ground sixteen
     * over the place, as {@link PmWeatherCompat#wind} tells it: neither of the two is then in the wind and no chunk is
     * read, its storms' and tornadoes' wind still all there.
     */
    private static int windGround(ServerLevel level, BlockPos pos) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        for (int dx = -FIRE_RING; dx <= FIRE_RING; dx++) {
            for (int dz = -FIRE_RING; dz <= FIRE_RING; dz++) {
                if (level.getChunkSource().getChunkNow(cx + dx, cz + dz) == null) return pos.getY() + 1 + PmWeatherCompat.GROUND_OVER;
            }
        }
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
    }

    /**
     * The storms PMWeather has out in the level, as they stand now, copied at most once a second: the ones that are
     * only drawn and the dead ones left out. Empty where there are none, and where they are not PMWeather's to tell of
     * (ask {@link #reads} to know which). The list is not to be changed.
     */
    public static List<StormSeen> storms(ServerLevel level) {
        Object h = handler(level);
        if (h == null) return List.of();
        long tick = level.getGameTime();
        if (!PmWeatherMath.stale(tick, seenTick, KEEP)) return seen;
        try {
            List<?> live = (List<?>) getStorms.invoke(h);
            List<StormSeen> out = new ArrayList<>(live.size());
            for (Object s : live) {
                if (s == null || stormDead.getBoolean(s) || stormVisual.getBoolean(s)) continue;
                Vec3 p = (Vec3) stormPosition.get(s), v = (Vec3) stormVelocity.get(s);
                if (p == null) continue;
                Object type = stormType.get(s);
                out.add(new StormSeen(type == null ? "" : String.valueOf(typeId.invoke(type)), stormStage.getInt(s),
                        stormDying.getBoolean(s), Boolean.TRUE.equals(stormTornadic.invoke(s)), p.x, p.z,
                        v == null ? 0 : v.x * STORM_STEP, v == null ? 0 : v.z * STORM_STEP, stormWind.getInt(s), stormWidth.getFloat(s)));
            }
            seen = List.copyOf(out);
            seenTick = tick;
        } catch (Throwable t) {
            fail(t);
            return List.of();
        }
        return seen;
    }

    /**
     * What PMWeather's storms out now bring an instrument {@code ahead} ticks from now, should each go on in the straight
     * line it is moving in now: their rain and their hail there, 0 to 1, and the wind they add to the background's,
     * miles an hour towards +x and +z, as its own wind adds them. Each storm is asked about the place that lies as far
     * behind the instrument as it will have moved by then, which is the same as asking it at the instrument once it has
     * moved; nothing of a storm is changed, and what it will grow into is not looked at. Null as {@link #now}.
     */
    public record StormsAhead(float rain, float hail, double windX, double windZ) {}

    /** What the storms out now bring an instrument {@code ahead} ticks from now (see {@link StormsAhead}). */
    public static StormsAhead stormsAt(ServerLevel level, BlockPos pos, long ahead) {
        Object h = handler(level);
        if (h == null) return null;
        try {
            List<?> live = (List<?>) getStorms.invoke(h);
            double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
            float rain = 0f, hail = 0f;
            double wx = 0, wz = 0;
            for (Object s : live) {
                if (s == null || stormDead.getBoolean(s) || stormVisual.getBoolean(s)) continue;
                Vec3 v = (Vec3) stormVelocity.get(s);
                double back = ahead * STORM_STEP;
                Vec3 q = v == null ? new Vec3(x, y, z) : new Vec3(x - v.x * back, y, z - v.z * back);
                if (Boolean.TRUE.equals(stormWet.invoke(s))) {
                    rain = (float) number(stormAddRain.invoke(s, rain, ((Number) stormRain.invoke(s, q)).floatValue()));
                    hail += ((Number) stormHail.invoke(s, q)).floatValue();
                }
                Vec3 b = (Vec3) stormBaseWind.invoke(s, q), r = (Vec3) stormRawWind.invoke(s, q);
                if (b != null) {
                    wx += b.x;
                    wz += b.z;
                }
                if (r != null) {
                    wx += r.x;
                    wz += r.z;
                }
            }
            float strength = (float) rainStrength.getDouble(null);
            float r = Float.isFinite(rain) ? Math.max(0f, Math.min(1f, rain * strength)) : 0f;
            float hl = Float.isFinite(hail) ? Math.max(0f, Math.min(1f, hail)) : 0f;
            if (!Double.isFinite(wx) || !Double.isFinite(wz)) wx = wz = 0;
            return new StormsAhead(r, hl, wx, wz);
        } catch (Throwable t) {
            fail(t);
            return null;
        }
    }

    /**
     * The background's wind at an instrument now, its storms and tornadoes left out, miles an hour towards +x and +z;
     * null as {@link #now}. With the storms left out it reads no chunk.
     */
    public static double[] calmWind(ServerLevel level, BlockPos pos) {
        Object h = handler(level);
        if (h == null) return null;
        try {
            Vec3 w = (Vec3) getWind.invoke(null, new Vec3(pos.getX(), pos.getY() + 1, pos.getZ()), level, true, true, false, true, false,
                    pos.getY() + 1);
            if (w == null || !Double.isFinite(w.x) || !Double.isFinite(w.z)) return new double[]{0, 0};
            return new double[]{w.x, w.z};
        } catch (Throwable t) {
            fail(t);
            return null;
        }
    }

    /**
     * PMWeather's storm size, blocks, as its server is set (its own tornado sensor warns within twice it, and a storm
     * throws its lightning within half of it round its middle); no number where it is not PMWeather's to say.
     */
    public static double stormSize(ServerLevel level) {
        if (handler(level) == null) return Double.NaN;
        try {
            double d = stormSize.getDouble(null);
            return d > 0 && Double.isFinite(d) ? d : Double.NaN;
        } catch (Throwable t) {
            fail(t);
            return Double.NaN;
        }
    }

    /**
     * Lines for {@code /geology weather} where PMWeather keeps the weather: its air as an instrument at {@code pos}
     * would read it, and each of its storms with its type, its stage, how far off it is and when its straight line
     * brings it within twice its storm size (the reach of its own tornado sensor), so that a server can be checked
     * without a client. Empty where it is not PMWeather's to say.
     */
    public static List<String> describe(ServerLevel level, BlockPos pos) {
        List<String> out = new ArrayList<>();
        if (handler(level) == null) return out;
        Air a = now(level, pos);
        if (a == null) {
            out.add("PMWeather readings: none here (chunk not loaded or reading failed)");
        } else {
            out.add(String.format(java.util.Locale.ROOT,
                    "PMWeather readings at %d %d %d: T %.1f C, Td %.1f C, RH %.0f%%, p %.1f hPa (sea %.1f), wind %.1f m/s (%.0f kn) from %.0f deg, rain %.2f, hail %.2f, cloud %.2f, thundercloud %.2f",
                    pos.getX(), pos.getY(), pos.getZ(), a.temperature(), a.dewPoint(), a.humidity() * 100, a.stationPressure(), a.seaPressure(),
                    a.windSpeed(), a.windSpeed() * PmWeatherMath.KNOTS_PER_MPS, a.windFrom(), a.rain(), a.hail(), a.cloud(), a.thunderCloud()));
        }
        double reach = 2 * stormSize(level);
        List<StormSeen> list = storms(level);
        out.add(String.format(java.util.Locale.ROOT, "PMWeather storms: %d, warning reach %.0f blocks", list.size(), reach));
        double px = pos.getX() + 0.5, pz = pos.getZ() + 0.5;
        for (StormSeen s : list) {
            double d = Math.hypot(s.x() - px, s.z() - pz);
            double eta = PmWeatherMath.arrivalTicks(s.x(), s.z(), s.vx(), s.vz(), px, pz, reach);
            String when = Double.isNaN(eta) ? "does not reach here" : eta == 0 ? "within reach now"
                    : String.format(java.util.Locale.ROOT, "reaches here in %.1f h", eta / 1000.0);
            out.add(String.format(java.util.Locale.ROOT,
                    "  %s stage %d%s%s, %.0f blocks off at %.0f %.0f, moving %.2f blocks/tick, wind %d mph, width %.0f; nearest %.0f blocks; %s",
                    s.type(), s.stage(), s.tornadic() ? " tornadic" : "", s.dying() ? " dying" : "", d, s.x(), s.z(),
                    Math.hypot(s.vx(), s.vz()), s.windMph(), s.width(),
                    PmWeatherMath.closestApproachDistance(s.x(), s.z(), s.vx(), s.vz(), px, pz), when));
        }
        return out;
    }

    private static double number(Object o) {
        return ((Number) o).doubleValue();
    }

    /** A share of PMWeather's, 0 to 1; one that is no number is none. */
    private static float share(Object o) {
        float f = ((Number) o).floatValue();
        return Float.isFinite(f) ? Math.max(0f, Math.min(1f, f)) : 0f;
    }
}
