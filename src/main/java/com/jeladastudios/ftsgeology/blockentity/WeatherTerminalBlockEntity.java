package com.jeladastudios.ftsgeology.blockentity;

import com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock;
import com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument;
import com.jeladastudios.ftsgeology.hydrology.SoilWater;
import com.jeladastudios.ftsgeology.instrument.Observatory;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.volcano.VolcanoUnrest;
import com.jeladastudios.ftsgeology.weather.Meteorology;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A weather station's terminal: it reads the instruments set round it (within {@link #REACH} blocks), keeps what they
 * read every half hour for a day, and works out the forecast and the advice for the fields. What it can tell depends on
 * what it has: without a barometer no forecast at all, with a barometer alone a short, rough one, and with the wind,
 * the humidity and the temperature as well the days ahead; the fields' advice wants a soil probe.
 *
 * <p>A volcano observatory's instruments within reach are read too, in the same look round: the nearest tiltmeter, GPS
 * station and gas meter, what they read now and the alert (see {@link Observatory}), and their day's record beside the
 * weather's. They are part of what the terminal shows, so the network keeps them with the rest, and a terminal set on a
 * volcano's flank is watched from any other: live while its chunk is loaded, else as it last read.</p>
 */
public class WeatherTerminalBlockEntity extends BlockEntity {

    /** How far round it, sideways and up or down, a terminal reads its instruments. */
    public static final int REACH = 12, REACH_UP = 12, SLOTS = 48;
    /** Game ticks in half an hour. */
    private static final int HALF_HOUR = 500;

    /**
     * The day's records: the weather's, then the observatory's -- the tilt in microradians, how far the ground has risen
     * under the GPS station in centimetres, and the gas meter's carbon dioxide and sulphur dioxide in parts per million.
     * Each is saved under its name, so a terminal saved before a series was added loads with that one blank.
     */
    public enum Series { PRESSURE, TEMPERATURE, HUMIDITY, WIND, RAIN, TILT, UPLIFT, CO2, SO2 }

    private final float[][] history = new float[Series.values().length][SLOTS];
    private long lastSlot = Long.MIN_VALUE;
    /**
     * The GPS station's plate motion, worked out once for where it stands: the plates do not move in play, and the
     * plate reading is the costly part of it. Not saved; worked out again after a load or when the station is moved.
     */
    private BlockPos driftAt;
    private double[] drift;

    public WeatherTerminalBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.WEATHER_TERMINAL.get(), pos, state);
        for (float[] s : history) java.util.Arrays.fill(s, Float.NaN);
    }

    /** On the network of stations from the moment it is in a loaded world (see {@code StationNetwork}). */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel sl) {
            com.jeladastudios.ftsgeology.instrument.StationNetwork.present(sl, worldPosition,
                    com.jeladastudios.ftsgeology.instrument.StationNetwork.Kind.TERMINAL);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, WeatherTerminalBlockEntity be) {
        if (level.getGameTime() % 20 != 0 || !(level instanceof ServerLevel sl)) return;
        long slot = Math.floorDiv(level.getGameTime(), HALF_HOUR);
        if (slot == be.lastSlot) return;
        // Half hours missed (the chunk unloaded) are left blank.
        long missed = be.lastSlot == Long.MIN_VALUE ? 1 : Math.min(SLOTS, slot - be.lastSlot);
        for (long i = 0; i < missed; i++) {
            for (float[] s : be.history) {
                System.arraycopy(s, 1, s, 0, SLOTS - 1);
                s[SLOTS - 1] = Float.NaN;
            }
        }
        be.lastSlot = slot;
        // One look round for both the record and what the network keeps.
        Map<Instrument, BlockPos> at = be.instruments(sl);
        be.record(sl, at);
        be.setChanged();
        // On the network: what it shows now, for whoever opens it from another terminal while it is not loaded.
        com.jeladastudios.ftsgeology.instrument.StationNetwork.present(sl, pos, com.jeladastudios.ftsgeology.instrument.StationNetwork.Kind.TERMINAL);
        com.jeladastudios.ftsgeology.instrument.StationNetwork.shown(sl, pos, be.data(sl, at));
    }

    /** The instruments within reach, the nearest of each kind. */
    public Map<Instrument, BlockPos> instruments(Level level) {
        Map<Instrument, BlockPos> found = new EnumMap<>(Instrument.class);
        Map<Instrument, Double> near = new EnumMap<>(Instrument.class);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = -REACH_UP; dy <= REACH_UP; dy++) {
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dz = -REACH; dz <= REACH; dz++) {
                    m.set(worldPosition.getX() + dx, worldPosition.getY() + dy, worldPosition.getZ() + dz);
                    if (!(level.getBlockState(m).getBlock() instanceof WeatherInstrumentBlock b)) continue;
                    double d = dx * dx + dy * dy + dz * dz;
                    if (d < near.getOrDefault(b.instrument(), Double.MAX_VALUE)) {
                        near.put(b.instrument(), d);
                        found.put(b.instrument(), m.immutable());
                    }
                }
            }
        }
        return found;
    }

    private void record(ServerLevel level, Map<Instrument, BlockPos> at) {
        BlockPos p;
        if ((p = at.get(Instrument.BAROMETER)) != null) history[Series.PRESSURE.ordinal()][SLOTS - 1] = (float) Meteorology.seaLevelPressure(level, p);
        if ((p = at.get(Instrument.THERMOMETER)) != null) history[Series.TEMPERATURE.ordinal()][SLOTS - 1] = (float) Meteorology.temperature(level, p);
        if ((p = at.get(Instrument.HYGROMETER)) != null) history[Series.HUMIDITY.ordinal()][SLOTS - 1] = (float) (Meteorology.humidity(level, p) * 100);
        if ((p = at.get(Instrument.ANEMOMETER)) != null) history[Series.WIND.ordinal()][SLOTS - 1] = (float) Meteorology.knots(Meteorology.wind(level, p)[0]);
        if ((p = at.get(Instrument.RAIN_GAUGE)) != null) history[Series.RAIN.ordinal()][SLOTS - 1] = (float) (Meteorology.rainRate(level, p) * 0.5);
        if ((p = at.get(Instrument.TILTMETER)) != null) history[Series.TILT.ordinal()][SLOTS - 1] = (float) Observatory.tilt(level, p)[0];
        if ((p = at.get(Instrument.GPS)) != null) history[Series.UPLIFT.ordinal()][SLOTS - 1] = (float) uplift(level, p);
        if ((p = at.get(Instrument.GAS_METER)) != null) {
            double[] g = Observatory.gas(level, p);
            history[Series.CO2.ordinal()][SLOTS - 1] = (float) g[0];
            history[Series.SO2.ordinal()][SLOTS - 1] = (float) g[1];
        }
    }

    /** How far a restless volcano has lifted the ground under the GPS station, in centimetres: as the station reads it. */
    private static double uplift(ServerLevel level, BlockPos p) {
        VolcanoUnrest.Restless r = VolcanoUnrest.nearest(level, p.getX(), p.getZ());
        return r == null ? 0 : VolcanoUnrest.swellCm(r, p.getX(), p.getZ());
    }

    /**
     * The volcano page's readings now, from the observatory's instruments within reach: the tilt and the bearing it
     * rises toward, the plate's motion and its bearing and the ground's rise under the GPS station, the gas meter's CO2
     * and SO2, and the alert where any of them is (read at the first of them, as each reads it at itself). Empty with
     * none of them.
     */
    private CompoundTag volcano(ServerLevel level, Map<Instrument, BlockPos> at) {
        CompoundTag v = new CompoundTag();
        BlockPos p, first = null;
        if ((p = at.get(Instrument.TILTMETER)) != null) {
            double[] t = Observatory.tilt(level, p);
            v.putFloat("Tilt", (float) t[0]);
            v.putFloat("TiltToward", (float) t[1]);
            first = p;
        }
        if ((p = at.get(Instrument.GPS)) != null) {
            if (drift == null || !p.equals(driftAt)) {
                double[] g = Observatory.gps(level, p);
                drift = new double[]{g[0], g[1]};
                driftAt = p;
            }
            v.putFloat("Drift", (float) drift[0]);
            v.putFloat("DriftToward", (float) drift[1]);
            v.putFloat("Uplift", (float) uplift(level, p));
            if (first == null) first = p;
        }
        if ((p = at.get(Instrument.GAS_METER)) != null) {
            double[] g = Observatory.gas(level, p);
            v.putFloat("CO2", (float) g[0]);
            v.putFloat("SO2", (float) g[1]);
            if (first == null) first = p;
        }
        if (first != null) v.putString("Alert", Observatory.alert(level, first).name().toLowerCase(Locale.ROOT));
        return v;
    }

    /**
     * Everything the terminal's screen shows: the instruments it has, their readings now, the day's record, the
     * forecast and the advice for the fields; and under "Volcano" the observatory's readings and alert, their records in
     * "History" with the weather's.
     */
    public CompoundTag data(ServerLevel level) {
        return data(level, instruments(level));
    }

    /** As {@link #data(ServerLevel)}, from the instruments already found round it. */
    private CompoundTag data(ServerLevel level, Map<Instrument, BlockPos> at) {
        CompoundTag t = new CompoundTag();
        int has = 0;
        for (Instrument i : at.keySet()) has |= 1 << i.ordinal();
        t.putInt("Has", has);
        t.putLong("Slot", lastSlot);
        t.putLong("DayTime", level.getDayTime());
        // Whose weather the readings are: PMWeather's where this mod's has stepped aside for it. Left out otherwise, so
        // a screen that does not know the key, and one shown data from before it, read this mod's as ever.
        if (com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.serverYields()
                && com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherReadings.reads(level)) t.putBoolean("PmWeather", true);
        CompoundTag now = new CompoundTag();
        BlockPos p;
        if ((p = at.get(Instrument.BAROMETER)) != null) {
            now.putFloat("Pressure", (float) Meteorology.seaLevelPressure(level, p));
            now.putFloat("Station", (float) Meteorology.stationPressure(level, p));
            now.putFloat("Tendency", (float) Meteorology.tendency(level, p));
        }
        if ((p = at.get(Instrument.THERMOMETER)) != null) now.putFloat("Temperature", (float) Meteorology.temperature(level, p));
        if ((p = at.get(Instrument.HYGROMETER)) != null) {
            now.putFloat("Humidity", (float) (Meteorology.humidity(level, p) * 100));
            // The dew point with it, where PMWeather keeps the weather and gives one.
            double dew = Meteorology.dewPoint(level, p);
            if (!Double.isNaN(dew)) now.putFloat("DewPoint", (float) dew);
        }
        if ((p = at.get(Instrument.ANEMOMETER)) != null) {
            double[] w = Meteorology.wind(level, p);
            now.putFloat("Wind", (float) Meteorology.knots(w[0]));
            now.putFloat("WindFrom", (float) w[1]);
        }
        if ((p = at.get(Instrument.RAIN_GAUGE)) != null) {
            now.putFloat("RainRate", (float) Meteorology.rainRate(level, p));
            if (level.getBlockEntity(p) instanceof InstrumentBlockEntity be) now.putFloat("RainToday", (float) be.rainToday());
        }
        SoilWater.Reading soil = null;
        if ((p = at.get(Instrument.SOIL_PROBE)) != null) {
            soil = SoilWater.at(level, p.getX(), p.getZ());
            if (soil != null) {
                now.putFloat("SoilWater", (float) soil.rootAvailable());
                now.putFloat("SoilSaturation", (float) soil.rootSat());
                now.putString("Soil", soil.soil().name().toLowerCase(Locale.ROOT));
                now.putInt("Table", Math.max(0, soil.depth()));
            }
        }
        t.put("Now", now);
        t.put("Volcano", volcano(level, at));
        CompoundTag hist = new CompoundTag();
        for (Series s : Series.values()) {
            ListTag l = new ListTag();
            for (float v : history[s.ordinal()]) l.add(net.minecraft.nbt.FloatTag.valueOf(v));
            hist.put(s.name(), l);
        }
        t.put("History", hist);
        // The forecast: what the station sees depends on what it has.
        List<Meteorology.Period> fc = List.of();
        if (at.containsKey(Instrument.BAROMETER)) {
            int seen = (at.containsKey(Instrument.ANEMOMETER) ? 1 : 0) + (at.containsKey(Instrument.HYGROMETER) ? 1 : 0)
                    + (at.containsKey(Instrument.THERMOMETER) ? 1 : 0);
            double sight = 0.35 + 0.2 * seen;
            int count = seen == 3 ? 12 : seen >= 1 ? 8 : 4;
            fc = Meteorology.forecast(level, at.get(Instrument.BAROMETER), count, 6, sight);
            ListTag l = new ListTag();
            for (Meteorology.Period q : fc) {
                CompoundTag c = new CompoundTag();
                c.putInt("From", q.fromHour());
                c.putFloat("Rain", q.rain());
                c.putFloat("Heavy", q.heavy());
                c.putFloat("Thunder", q.thunder());
                c.putFloat("Cold", q.coldest());
                c.putFloat("Warm", q.warmest());
                c.putFloat("Wind", q.windKnots());
                c.putFloat("Pressure", q.pressure());
                l.add(c);
            }
            t.put("Forecast", l);
            // PMWeather's storms near or on their way, the worst of them, for the line at the top of the screen.
            if (com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.serverYields()) {
                CompoundTag warning = com.jeladastudios.ftsgeology.compat.pmweather.StormWarning.at(level, at.get(Instrument.BAROMETER));
                if (warning != null) t.put("Warning", warning);
            }
            t.putBoolean("Temps", at.containsKey(Instrument.THERMOMETER));
            t.putBoolean("Winds", at.containsKey(Instrument.ANEMOMETER));
            // PMWeather's wind ahead cannot be asked for: its forecast gives the wind now, and the screen says so.
            if (!fc.isEmpty() && fc.get(0).pmWeather()) t.putBoolean("WindNow", true);
        }
        t.put("Advice", advice(now, fc, soil != null, at.containsKey(Instrument.THERMOMETER)));
        return t;
    }

    /** The fields' advice: to water or to wait, frost and heat, a dry spell, a storm, a dry day for the harvest. */
    private static ListTag advice(CompoundTag now, List<Meteorology.Period> fc, boolean probe, boolean thermometer) {
        ListTag out = new ListTag();
        if (fc.isEmpty()) {
            out.add(StringTag.valueOf("no_barometer"));
            return out;
        }
        double dry24 = 1, dry72 = 1, heavy24 = 0, thunder12 = 0, cold24 = Double.MAX_VALUE, warm24 = -Double.MAX_VALUE;
        for (Meteorology.Period q : fc) {
            if (q.fromHour() < 24) {
                dry24 *= 1 - q.rain();
                heavy24 = Math.max(heavy24, q.heavy());
                cold24 = Math.min(cold24, q.coldest());
                warm24 = Math.max(warm24, q.warmest());
            }
            if (q.fromHour() < 12) thunder12 = Math.max(thunder12, q.thunder());
            dry72 *= 1 - q.rain();
        }
        double rain24 = 1 - dry24, rain72 = 1 - dry72;
        if (thunder12 > 0.4) out.add(StringTag.valueOf("storm"));
        if (probe && now.contains("SoilWater")) {
            double water = now.getFloat("SoilWater");
            if (water < 0.35 && rain24 < 0.4) out.add(StringTag.valueOf("irrigate"));
            else if (water < 0.5 && rain24 >= 0.6) out.add(StringTag.valueOf("wait_for_rain"));
            else if (water > 0.9 && heavy24 > 0.4) out.add(StringTag.valueOf("waterlogged"));
            else out.add(StringTag.valueOf("soil_fine"));
            if (rain72 < 0.2 && water < 0.5) out.add(StringTag.valueOf("drought"));
        } else {
            out.add(StringTag.valueOf("no_probe"));
        }
        if (thermometer && cold24 < 0.5) out.add(StringTag.valueOf("frost"));
        if (thermometer && warm24 > 32) out.add(StringTag.valueOf("heat"));
        if (rain24 < 0.25 && heavy24 < 0.1) out.add(StringTag.valueOf("dry_window"));
        return out;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("Slot", lastSlot);
        for (Series s : Series.values()) {
            int[] bits = new int[SLOTS];
            for (int i = 0; i < SLOTS; i++) bits[i] = Float.floatToIntBits(history[s.ordinal()][i]);
            tag.putIntArray(s.name(), bits);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        lastSlot = tag.contains("Slot") ? tag.getLong("Slot") : Long.MIN_VALUE;
        for (Series s : Series.values()) {
            int[] bits = tag.getIntArray(s.name());
            for (int i = 0; i < SLOTS; i++) history[s.ordinal()][i] = i < bits.length ? Float.intBitsToFloat(bits[i]) : Float.NaN;
        }
    }
}
