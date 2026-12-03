package com.jeladastudios.ftsgeology.weather;

import com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat;
import com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherMath;
import com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherReadings;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.List;

/**
 * What a weather station reads, and what it can tell of the days ahead.
 *
 * <p>The readings are the air's own (see {@link Atmosphere} and {@link Storms}): the pressure at the instrument, less
 * with height as a barometer's is, and brought to sea level as a forecaster brings it; the wind, stronger high up and
 * none out of it, in knots; the air's temperature and humidity; the rain falling into a gauge open to the sky.</p>
 *
 * <p>The forecast is the weather's own future, as far as it is set: the highs and lows drift where they will be and
 * deepen or fill as they will, and the storms out now move along their paths; what new storms will form is not known,
 * only how likely rain is in the air coming, so it is given as a chance, and the further ahead, the more it is only the
 * season's odds. A station with fewer instruments sees less far.</p>
 *
 * <p>Where this mod's weather has stepped aside for PMWeather, the readings are of PMWeather's air instead
 * ({@link PmWeatherReadings}): its pressure, its temperature, its humidity and dew point, and its wind as strong as it
 * blows. Where that cannot be read they are this mod's own again.</p>
 */
public final class Meteorology {

    private Meteorology() {}

    // === Readings =========================================================

    /**
     * PMWeather's air at an instrument now, where this mod's weather has stepped aside for it and it can be read, or
     * null: then the reading is this mod's own. Without PMWeather nothing of the reading's code is touched.
     */
    private static PmWeatherReadings.Air pmAir(ServerLevel level, BlockPos pos) {
        return PmWeatherCompat.serverYields() ? PmWeatherReadings.now(level, pos) : null;
    }

    /** The pressure brought to sea level, hectopascals: what a forecaster compares. PMWeather's own where it keeps the weather. */
    public static double seaLevelPressure(ServerLevel level, BlockPos pos) {
        PmWeatherReadings.Air pm = pmAir(level, pos);
        if (pm != null) return pm.seaPressure();
        return Atmosphere.pressure(level, pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    /**
     * The pressure the instrument itself feels, hectopascals: less the higher it stands. Where PMWeather keeps the
     * weather it is its pressure at the instrument as it gives it, a block a metre as it counts height, not this mod's
     * scale.
     */
    public static double stationPressure(ServerLevel level, BlockPos pos) {
        PmWeatherReadings.Air pm = pmAir(level, pos);
        if (pm != null) return pm.stationPressure();
        return seaLevelPressure(level, pos) * Math.exp(-altitude(level, pos) / 8434.0);
    }

    /**
     * A place's height over the sea as an instrument reads it, metres: the world's own scale in the mod's own worlds,
     * where Everest stands 820 blocks over the sea and reads 8200, and sixteen a block in another's, whose peaks near
     * y 250 are some three thousand metres.
     */
    public static double altitude(ServerLevel level, BlockPos pos) {
        double own = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.ownMetresPerBlock();
        return (pos.getY() - level.getSeaLevel()) * (own > 0 ? own : 16.0);
    }

    /**
     * The height the air's warmth is worked out from (see {@link Atmosphere#temperatureAt}), which what the air does
     * goes on, dew and fog among it: twelve a block in the tall world, sixteen in the others. Not what an instrument
     * reads.
     */
    public static double climateAltitude(ServerLevel level, BlockPos pos) {
        return (pos.getY() - level.getSeaLevel()) * (com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.tall() ? 12.0 : 16.0);
    }

    /** What a thermometer makes of the air's warmth {@code air} at a place: the same fall a kilometre, over the height it reads. */
    private static double readTemperature(ServerLevel level, BlockPos pos, double air) {
        return air + 6.5 * (Math.max(0, climateAltitude(level, pos)) - Math.max(0, altitude(level, pos))) / 1000.0;
    }

    /**
     * The wind at an instrument, metres a second and the bearing it blows from (degrees, 0 north, 90 east): stronger
     * the higher it stands over the ground round it, and none where it is walled in.
     *
     * <p>Where PMWeather keeps the weather it is its wind at the instrument itself, its storms' and tornadoes' in it
     * and held to no most, so a tornado passing reads what it blows; its own gain with height is in it, so this mod's
     * is left out, and the shelter of a roof is this mod's as ever. A wind pinned over the place still wins.</p>
     */
    public static double[] wind(ServerLevel level, BlockPos pos) {
        PmWeatherReadings.Air pm = Atmosphere.pinned(pos.getX() + 0.5, pos.getZ() + 0.5, level.getGameTime()) ? null : pmAir(level, pos);
        if (pm != null) return new double[]{level.canSeeSky(pos.above()) ? pm.windSpeed() : pm.windSpeed() * 0.15, pm.windFrom()};
        double[] w = Atmosphere.wind(level, pos.getX() + 0.5, pos.getZ() + 0.5);
        double speed = Math.hypot(w[0], w[1]) * 20;
        if (!level.canSeeSky(pos.above())) speed *= 0.15;
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        speed *= 1 + Mth.clamp((pos.getY() - ground) / 40.0, 0, 1.5);
        // Blowing towards +x, +z; it comes from the other way. North is -z.
        double from = Math.toDegrees(Math.atan2(-w[0], w[1]));
        return new double[]{speed, Mth.positiveModulo(from, 360.0)};
    }

    public static double knots(double metresPerSecond) {
        return metresPerSecond * 1.94384;
    }

    /**
     * The temperature as a thermometer reads it. A machine that works by the air goes on {@link Atmosphere#temperature}.
     * Where PMWeather keeps the weather it is its air's temperature at the instrument, less the cold of a caldera's ash
     * veil or volcanic winter as on this mod's own (see {@link #cooling}): PMWeather's air does not feel those.
     */
    public static double temperature(ServerLevel level, BlockPos pos) {
        PmWeatherReadings.Air pm = pmAir(level, pos);
        if (pm != null) return pm.temperature() - cooling(level, pos, 0);
        return temperatureAt(level, pos, 0, Storms.intensityAt(level, pos.getX(), pos.getZ()));
    }

    /**
     * The same {@code ahead} ticks from now, with {@code rain} falling then. In the mod's own worlds it is the climate
     * the world's snow line and belts are drawn from, on the same day of the year, so a day's mean reads half a degree
     * at the snow line whatever the biome; in another's it is the biome's. What the air does goes on neither: see
     * {@link Atmosphere#temperatureAt}.
     *
     * <p>Under a caldera's ash veil it reads a few degrees colder, the sun kept off, and through the volcanic winter
     * after it colder by that winter's cold (the larger of the two; VolcanicWinter): the veil's on the thermometers and
     * their forecasts only, the winter's in the weather's own temperature too, so rain turns to snow by it and crops
     * slow. The air's own water goes on as it was. The thermoelectric generator, which reads the air here too, sees
     * its cold side colder by as much.</p>
     */
    private static double temperatureAt(ServerLevel level, BlockPos pos, long ahead, double rain) {
        double winter = cooling(level, pos, ahead);
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) {
            return readTemperature(level, pos, Atmosphere.temperatureAt(level, pos, ahead, rain)) - winter;
        }
        double today = com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.today(level, pos,
                com.jeladastudios.ftsgeology.worldgen.SeasonLine.warmthToday());
        return Atmosphere.withWeather(level, pos, ahead, rain, today) - winter;
    }

    /**
     * How many degrees colder a thermometer reads under a caldera's ash veil {@code ahead} ticks from now or through
     * the volcanic winter after it, the larger of the two.
     */
    private static double cooling(ServerLevel level, BlockPos pos, long ahead) {
        return Math.max(com.jeladastudios.ftsgeology.volcano.preview.AshVeil.cooling(level, pos, ahead),
                com.jeladastudios.ftsgeology.volcano.preview.VolcanicWinter.cooling(level, pos));
    }

    /**
     * The air's relative humidity, 0 to 1. Where PMWeather keeps the weather it is worked out from its air's
     * temperature and dew point.
     */
    public static double humidity(ServerLevel level, BlockPos pos) {
        PmWeatherReadings.Air pm = pmAir(level, pos);
        if (pm != null) return pm.humidity();
        return Atmosphere.humidity(level, pos);
    }

    /**
     * The dew point at a hygrometer, degrees C, where PMWeather keeps the weather and gives one; no number otherwise:
     * this mod's own hygrometer shows the humidity alone.
     */
    public static double dewPoint(ServerLevel level, BlockPos pos) {
        PmWeatherReadings.Air pm = pmAir(level, pos);
        return pm != null ? pm.dewPoint() : Double.NaN;
    }

    /** Rain falling into a gauge open to the sky, millimetres an hour; snow counts as the water it melts into. */
    public static double rainRate(ServerLevel level, BlockPos pos) {
        if (!level.canSeeSky(pos.above())) return 0;
        if (com.jeladastudios.ftsgeology.util.Loaded.biome(level, pos).value().getPrecipitationAt(pos) == Biome.Precipitation.NONE) return 0;
        float i = Storms.intensityAt(level, pos.getX(), pos.getZ());
        return i < Storms.WET ? 0 : rateOf(i);
    }

    /** Millimetres an hour for a rain's strength: a drizzle under one, a steady rain a few, a downpour tens. */
    public static double rateOf(double i) {
        return 40 * i * i;
    }

    // === The forecast =====================================================

    /**
     * A stretch of the days ahead: from which hour, the chances of rain, of a downpour and of thunder, the air; and
     * whether it is PMWeather's (see {@link #forecast}), whose wind ahead is the wind now with its storms' moved on.
     */
    public record Period(int fromHour, float rain, float heavy, float thunder, float coldest, float warmest, float windKnots,
                         float pressure, boolean pmWeather) {}

    /**
     * The days ahead at a station, in stretches of {@code hours} game hours, {@code count} of them. {@code sight}, 0 to
     * 1, is how much of the weather the station sees: with a barometer alone it knows the pressure and little else, and
     * past its first stretches gives the season's odds; with the wind, the humidity and the temperature as well, it sees
     * the systems' course.
     */
    public static List<Period> forecast(ServerLevel level, BlockPos pos, int count, int hours, double sight) {
        if (PmWeatherCompat.serverYields() && PmWeatherReadings.reads(level)) {
            List<Period> pm = pmForecast(level, pos, count, hours);
            if (pm != null) return pm;
        }
        List<Period> out = new ArrayList<>();
        long now = level.getGameTime();
        double x = pos.getX() + 0.5, z = pos.getZ() + 0.5;
        List<Storms.Storm> storms = Storms.storms(level);
        double climate = Storms.wantedAt(level, pos, now);
        for (int p = 0; p < count; p++) {
            int from = p * hours;
            double dry = 1, noHeavy = 1, noThunder = 1, air = 0, windMax = 0, pressure = 0;
            double coldest = Double.MAX_VALUE, warmest = -Double.MAX_VALUE, warmestAir = -Double.MAX_VALUE;
            int samples = 3;
            for (int k = 0; k < samples; k++) {
                long ahead = (long) ((from + (k + 0.5) * hours / samples) * 1000L);
                long when = now + ahead;
                // The storms out now, where their paths take them.
                double rain = 0;
                for (Storms.Storm s : storms) {
                    if (when >= s.dies) continue;
                    double dt = when - now;
                    double v = s.at(x - s.vx * dt, z - s.vz * dt, when);
                    if (v < Storms.WET) continue;
                    rain = 1 - (1 - rain) * (1 - v);
                    if (v >= Storms.HEAVY) noHeavy *= 0.4;
                    if (s.thunder && v >= 0.3) noThunder *= 0.5;
                }
                dry *= 1 - Math.min(0.95, rain * 1.4);
                // New storms, as likely as the air then makes them, and less in the first hours: they take time to form.
                double want = Storms.wantedAt(level, pos, when);
                double gather = Math.min(1.0, ahead / 6000.0);
                dry *= Math.pow(1 - Math.min(0.9, want), 0.9 * gather);
                air += want / samples;
                double[] w = Atmosphere.windAt(level, x, z, when);
                windMax = Math.max(windMax, Math.hypot(w[0], w[1]) * 20);
                double pr = Atmosphere.pressure(level, x, z, when);
                pressure += pr / samples;
                double t = temperatureAt(level, pos, ahead, rain);
                coldest = Math.min(coldest, t);
                warmest = Math.max(warmest, t);
                warmestAir = Math.max(warmestAir, Atmosphere.temperatureAt(level, pos, ahead, rain));
            }
            double rainChance = 1 - dry;
            double heavyChance = Math.max(1 - noHeavy, rainChance * Math.min(1, air * 1.2) * 0.35);
            // Storms form by the air's warmth, not by what the thermometer shows.
            double thunderChance = Math.max(1 - noThunder, rainChance * (pressure < 1000 ? 0.3 : 0.12) * (warmestAir > 15 ? 1 : 0.4));
            // Further ahead, and the less the station sees, the more it is only the season's odds.
            double doubt = Mth.clamp(from / 72.0 * (1.6 - sight), 0, 0.85);
            double odds = 1 - Math.pow(1 - Math.min(0.9, climate), 1.8);
            rainChance = Mth.lerp(doubt, rainChance, odds);
            heavyChance = Mth.lerp(doubt, heavyChance, odds * 0.3);
            thunderChance = Mth.lerp(doubt, thunderChance, odds * 0.12);
            out.add(new Period(from, (float) rainChance, (float) heavyChance, (float) thunderChance, (float) coldest, (float) warmest,
                    (float) knots(windMax), (float) pressure, false));
        }
        return out;
    }

    /**
     * The days ahead where PMWeather keeps the weather, in the same stretches as this mod's own, or null where any of
     * it cannot be read: then this mod's own forecast is given.
     *
     * <p>PMWeather's background weather is set by the time alone, so its rain and cloud, its air's temperature and its
     * pressure are read for each sample hour as they will be, exactly. Its storms are not: the ones out now are moved on
     * along the straight line they are moving in (see {@link PmWeatherReadings#stormsAt}), and trusted less the further
     * ahead, not at all from {@link PmWeatherMath#STORM_HORIZON} on, for they turn and die and new ones form. What a
     * storm will grow into is not looked at. Its wind's own future cannot be asked for, so the wind ahead is the
     * background's wind now with the storms' moved on added; the screen marks it as the wind now.</p>
     *
     * <p>A downpour is a sample whose rain reaches {@link Storms#HEAVY} or with hail in it; thunder a storm of a stage
     * that throws lightning passing within half PMWeather's storm size, or its thundercloud overhead. The season's odds
     * are not mixed in: the background is known, not guessed. The thermometers read a caldera's ash veil and a volcanic
     * winter colder, as on this mod's own weather.</p>
     */
    private static List<Period> pmForecast(ServerLevel level, BlockPos pos, int count, int hours) {
        double[] calm = PmWeatherReadings.calmWind(level, pos);
        if (calm == null) return null;
        List<PmWeatherReadings.StormSeen> seen = PmWeatherReadings.storms(level);
        double size = PmWeatherReadings.stormSize(level);
        double lightning = Double.isNaN(size) ? 0 : size / 2;
        double px = pos.getX() + 0.5, pz = pos.getZ() + 0.5;
        List<Period> out = new ArrayList<>();
        for (int p = 0; p < count; p++) {
            int from = p * hours;
            double dry = 1, noHeavy = 1, noThunder = 1, windMax = 0, pressure = 0;
            double coldest = Double.MAX_VALUE, warmest = -Double.MAX_VALUE;
            int samples = 3;
            for (int k = 0; k < samples; k++) {
                long ahead = (long) ((from + (k + 0.5) * hours / samples) * 1000L);
                PmWeatherReadings.Air air = PmWeatherReadings.at(level, pos, (int) ahead);
                PmWeatherReadings.StormsAhead storms = PmWeatherReadings.stormsAt(level, pos, ahead);
                if (air == null || storms == null) return null;
                double weight = PmWeatherMath.stormWeight(ahead);
                double wet = PmWeatherMath.either(PmWeatherMath.wetChance(air.rain(), Storms.WET),
                        weight * PmWeatherMath.wetChance(storms.rain(), Storms.WET));
                dry *= 1 - Math.min(0.95, wet);
                double heavy = Math.max(air.rain() >= Storms.HEAVY ? 0.95 : 0,
                        weight * (storms.rain() >= Storms.HEAVY || storms.hail() > 0 ? 0.9 : 0));
                noHeavy *= 1 - heavy;
                double thunder = PmWeatherMath.thunderChance(air.thunderCloud());
                for (PmWeatherReadings.StormSeen s : seen) {
                    if (s.stage() < 1) continue;
                    if (Math.hypot(s.x() + s.vx() * ahead - px, s.z() + s.vz() * ahead - pz) <= lightning) {
                        thunder = PmWeatherMath.either(thunder, weight * 0.9);
                    }
                }
                noThunder *= 1 - thunder;
                double wind = Math.hypot(calm[0] + weight * storms.windX(), calm[1] + weight * storms.windZ());
                windMax = Math.max(windMax, PmWeatherMath.mphToKnots(wind));
                pressure += air.seaPressure() / samples;
                double t = air.temperature() - cooling(level, pos, ahead);
                coldest = Math.min(coldest, t);
                warmest = Math.max(warmest, t);
            }
            out.add(new Period(from, (float) (1 - dry), (float) (1 - noHeavy), (float) (1 - noThunder), (float) coldest, (float) warmest,
                    (float) windMax, (float) pressure, true));
        }
        return out;
    }

    /**
     * How the sea-level pressure has changed at a station over the last three hours, hectopascals: the barometer's own
     * word. Where PMWeather keeps the weather, its pressure now less its pressure three hours back, which its
     * background weather gives for any hour.
     */
    public static double tendency(ServerLevel level, BlockPos pos) {
        PmWeatherReadings.Air pm = pmAir(level, pos);
        if (pm != null) {
            PmWeatherReadings.Air before = PmWeatherReadings.at(level, pos, -3000);
            if (before != null) return pm.seaPressure() - before.seaPressure();
        }
        long now = level.getGameTime();
        return Atmosphere.pressure(level, pos.getX() + 0.5, pos.getZ() + 0.5, now)
                - Atmosphere.pressure(level, pos.getX() + 0.5, pos.getZ() + 0.5, now - 3000);
    }
}
