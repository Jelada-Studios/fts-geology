// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

import java.util.Locale;

/**
 * One of the relief world's three climate noises as its router hands them to the biomes (round 352): the temperature,
 * the humidity (vegetation) and the weirdness (ridges), each read where the world's biome size puts it
 * ({@link ClimatePatches#at}) and the temperature shifted by the world's offset ({@link ReliefClimate}). With today's
 * size and offset it is the noise itself, asked at the same place: a world made before the settings, or with them at
 * their defaults, gets every biome it had.
 *
 * <p>Read anywhere else (another size), the noise is asked at a single point with the chunk's caches taken off it: a
 * cache holds the value of the chunk's own quart columns, and a column read from elsewhere would have found a
 * neighbour's value there, or none, by chance. Taken off, the climate a place has is the same from the chunk's biomes, a
 * search, a command or the belts. What the caches saved is kept instead in a small memo of each worker thread's own
 * ({@link Memo}): the three noises are flat (their y scale is 0, as vanilla's are), so a chunk's biome cells stacked over
 * one column read one value, and only the first is worked out.</p>
 *
 * <p>In a world made since OWN_CLIMATE the temperature and the humidity are the world's own climate instead
 * ({@link ClimateZones}): its latitude's zones and the wind's rain ({@link WindRain}), with the two noises breaking them
 * up. Each of the two needs both noises, so each is handed the other's as well ({@code other}). The ground goes on
 * asking the noises themselves ({@link #own}): the lakes, the closed basins and the rivers do not move with it.</p>
 *
 * <p>The continentalness, the erosion and the depth are not wrapped: they are the ground itself (ReliefDensity), and
 * moved they would put the beaches inland and the mountains' biomes on the plains.</p>
 */
public final class ClimateDensity implements DensityFunction {

    public enum Field { TEMPERATURE, VEGETATION, RIDGES }

    public static final MapCodec<ClimateDensity> DATA_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("field").forGetter(f -> f.field.name().toLowerCase(Locale.ROOT)),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument").forGetter(f -> f.argument),
            DensityFunction.HOLDER_HELPER_CODEC.optionalFieldOf("other").forGetter(f -> java.util.Optional.ofNullable(f.other))
    ).apply(i, (field, argument, other) -> new ClimateDensity(Field.valueOf(field.toUpperCase(Locale.ROOT)), argument, argument,
            other.orElse(null), partOf(Field.valueOf(field.toUpperCase(Locale.ROOT))), null)));
    public static final KeyDispatchDataCodec<ClimateDensity> CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    /** The widest a world's offset moves the temperature, for the bounds a reader may ask of it. */
    private static final double REACH = Math.max(-ClimatePatches.OFFSET_MIN, ClimatePatches.OFFSET_MAX);
    /** The furthest from nought the world's own climate goes either way (OWN_CLIMATE), with room to spare. */
    private static final double ZONED_REACH = 5.0;

    private final Field field;
    /** The noise as the router wires it, caches and all: what today's size reads. */
    private final DensityFunction argument;
    /** The same noise with every cache taken off: what another size reads, at a point of its own. */
    private final DensityFunction bare;
    /** The humidity's noise for the temperature and the temperature's for the humidity, caches off; null where not given. */
    private final DensityFunction other;
    /** Which value of the world's own climate this is, as {@link Zoned} numbers them (OWN_CLIMATE). */
    private final int part;
    /**
     * The world's noises this one reads, as the first noise its wiring handed it: the same object for every chunk of one
     * world, another for another world or seed. Null before the noise is wired, and then nothing is kept in the memo.
     */
    private final Object noises;

    private ClimateDensity(Field field, DensityFunction argument, DensityFunction bare, DensityFunction other, int part, Object noises) {
        this.field = field;
        this.argument = argument;
        this.bare = bare;
        this.other = other;
        this.part = part;
        this.noises = noises;
    }

    /** For the unit tests: one of the noises wrapped, as the router's JSON wraps it. */
    static ClimateDensity of(Field field, DensityFunction argument) {
        return new ClimateDensity(field, argument, argument, null, partOf(field), null);
    }

    /** For the unit tests: the temperature or the humidity with the other's noise, as the router's JSON wraps the two. */
    static ClimateDensity of(Field field, DensityFunction argument, DensityFunction other) {
        return new ClimateDensity(field, argument, argument, other, partOf(field), null);
    }

    /** For the unit tests: the same, as read in the world whose noises are {@code noises}. */
    static ClimateDensity of(Field field, DensityFunction argument, Object noises) {
        return new ClimateDensity(field, argument, argument, null, partOf(field), noises);
    }

    /**
     * The temperature the seas are chosen by: the climate's warmth, before the rain's say in what grows on land
     * ({@link ClimateZones#temperature}) is laid over it. Asked with the land's, no sea was warm but off a desert, and
     * the coral of the rainy tropics was gone. The function itself where it is not one of these.
     */
    public static DensityFunction sea(DensityFunction temperature) {
        return of(temperature, Zoned.SEA);
    }

    /** The true warmth of a column ({@link #warmth}) as a function of its own; the function itself where it is not one of these. */
    public static DensityFunction warmthOf(DensityFunction temperature) {
        return of(temperature, Zoned.WARMTH);
    }

    private static DensityFunction of(DensityFunction temperature, int part) {
        if (temperature instanceof Lowland.Edge e) return new Lowland.Edge(of(e.field(), part));
        return temperature instanceof ClimateDensity c && c.field == Field.TEMPERATURE && c.other != null
                ? new ClimateDensity(c.field, c.argument, c.bare, c.other, part, c.noises) : temperature;
    }

    /** What the router asks a noise for: the list's own temperature and humidity. */
    private static int partOf(Field field) {
        return field == Field.VEGETATION ? Zoned.HUMIDITY : Zoned.TEMPERATURE;
    }

    /** Whether the running world's climate is its own (OWN_CLIMATE), the relief world's only. */
    public static boolean zones() {
        return Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.OWN_CLIMATE);
    }

    /**
     * How warm a quart column is (OWN_CLIMATE), in the table's units, for whatever turns it into degrees: the belts, the
     * snow and tree lines, the seasons' line, the soils and the thermometers. The list's own temperature is no warmth: a
     * hot country with its rain asks the list with the warm band's, to be given its jungle and not a desert, and read as
     * degrees that made the equator colder than the desert belt. {@code p} is the sampler's own answer for the column,
     * given back as it is in a world without its own climate.
     */
    public static float warmth(net.minecraft.world.level.biome.Climate.Sampler s, net.minecraft.world.level.biome.Climate.TargetPoint p, int qx, int qz) {
        return s.temperature() instanceof ClimateDensity c && c.other != null && zones() ? (float) c.part(qx, qz, Zoned.WARMTH)
                : net.minecraft.world.level.biome.Climate.unquantizeCoord(p.temperature());
    }

    /**
     * How wet a quart column is (OWN_CLIMATE), in the table's units, for the soils, the glaciers and the arcs' green: what
     * the list is asked with is spread over the table's whole width in a desert ({@link ClimateZones#listed}). As
     * {@link #warmth} otherwise.
     */
    public static float wetness(net.minecraft.world.level.biome.Climate.Sampler s, net.minecraft.world.level.biome.Climate.TargetPoint p, int qx, int qz) {
        return s.humidity() instanceof ClimateDensity c && c.other != null && zones() ? (float) c.part(qx, qz, Zoned.WETNESS)
                : net.minecraft.world.level.biome.Climate.unquantizeCoord(p.humidity());
    }

    /**
     * {@link #warmth} for what wants nothing else of the climate there: the ground's own values, its depth under the cut
     * rivers among them, are most of the work of a whole sample.
     */
    public static float warmthAt(net.minecraft.world.level.biome.Climate.Sampler s, int qx, int qz) {
        return s.temperature() instanceof ClimateDensity c && c.other != null && zones() ? (float) c.part(qx, qz, Zoned.WARMTH)
                : listed(s.temperature(), qx, qz);
    }

    /** {@link #wetness} for what wants nothing else of the climate there. */
    public static float wetnessAt(net.minecraft.world.level.biome.Climate.Sampler s, int qx, int qz) {
        return s.humidity() instanceof ClimateDensity c && c.other != null && zones() ? (float) c.part(qx, qz, Zoned.WETNESS)
                : listed(s.humidity(), qx, qz);
    }

    /** One value of a sample, rounded as the sample rounds it. */
    private static float listed(DensityFunction f, int qx, int qz) {
        double v = f.compute(new SinglePointContext(net.minecraft.core.QuartPos.toBlock(qx), 0, net.minecraft.core.QuartPos.toBlock(qz)));
        return net.minecraft.world.level.biome.Climate.unquantizeCoord(net.minecraft.world.level.biome.Climate.quantizeCoord((float) v));
    }

    /** The temperature the seas are chosen by at a quart column ({@link #sea}). As {@link #warmth} otherwise. */
    public static float seaWarmth(net.minecraft.world.level.biome.Climate.Sampler s, net.minecraft.world.level.biome.Climate.TargetPoint p, int qx, int qz) {
        return s.temperature() instanceof ClimateDensity c && c.other != null && zones() ? (float) c.part(qx, qz, Zoned.SEA)
                : net.minecraft.world.level.biome.Climate.unquantizeCoord(p.temperature());
    }

    /** How dry a column is to its biomes (OWN_CLIMATE), {@link ClimateZones#dryness} of its list's temperature and its true wetness. */
    static double drynessAt(DensityFunction temperature, DensityFunction humidity, FunctionContext at) {
        double t = temperature.compute(at);
        return ClimateZones.dryness(t, humidity instanceof ClimateDensity c && c.other != null && zones()
                ? c.zoned(at.blockX(), at.blockZ(), Zoned.WETNESS) : humidity.compute(at));
    }

    private double part(int qx, int qz, int which) {
        return zoned(net.minecraft.core.QuartPos.toBlock(qx), net.minecraft.core.QuartPos.toBlock(qz), which);
    }

    /** The noise under a climate function, as it reads at today's size and offset; anything else as it is. */
    public static DensityFunction own(DensityFunction f) {
        return f instanceof ClimateDensity c ? c.argument : f;
    }

    @Override
    public double compute(FunctionContext ctx) {
        if (other != null && field != Field.RIDGES && zones()) {
            return zoned(ctx.blockX(), ctx.blockZ(), part);
        }
        double size = ReliefClimate.size(), offset = field == Field.TEMPERATURE ? ReliefClimate.offset() : 0.0;
        // The weirdness, which tells a climate's biomes from their variants, a little closer set in the world's own climate.
        if (field == Field.RIDGES && zones()) size *= ClimateZones.VARIANTS;
        if (ClimatePatches.sameSize(size)) return offset == 0.0 ? argument.compute(ctx) : argument.compute(ctx) + offset;
        int x = ClimatePatches.at(ctx.blockX(), size), z = ClimatePatches.at(ctx.blockZ(), size);
        if (noises == null) return bare.compute(new SinglePointContext(x, ctx.blockY(), z)) + offset;
        Memo memo = MEMO.get();
        int slot = Memo.slot(x, z, field.ordinal());
        long key = Memo.key(x, z);
        if (memo.owner[slot] == noises && memo.key[slot] == key && memo.field[slot] == field.ordinal()) {
            return memo.value[slot] + offset;
        }
        double v = bare.compute(new SinglePointContext(x, ctx.blockY(), z));
        memo.owner[slot] = noises;
        memo.key[slot] = key;
        memo.field[slot] = (byte) field.ordinal();
        memo.value[slot] = v;
        return v + offset;
    }

    /** One value of the world's own climate at a column (OWN_CLIMATE), as {@link Zoned} numbers them. */
    private double zoned(int x, int z, int which) {
        Zoned memo = ZONED.get();
        int slot = Memo.slot(x, z, 0);
        long key = Memo.key(x, z);
        if (noises == null || memo.owner[slot] != noises || memo.key[slot] != key) {
            double size = ReliefClimate.size();
            // The noises and the zones are laid out at the world's own biome size; the wind and its rain are the ground's.
            var at = new SinglePointContext(ClimatePatches.at(x, size), 0, ClimatePatches.at(z, size));
            boolean hot = field == Field.TEMPERATURE;
            double tn = (hot ? bare : other).compute(at), hn = (hot ? other : bare).compute(at);
            // The ground reads the noises at the column itself, whatever the size, and its dry country is where it says.
            double dry;
            if (ClimatePatches.sameSize(size)) dry = ClimateZones.dryness(tn, hn);
            else {
                var here = new SinglePointContext(x, 0, z);
                dry = ClimateZones.dryness((hot ? bare : other).compute(here), (hot ? other : bare).compute(here));
            }
            ClimateZones.climate(Relief.seed(), x / size, z / size, tn, hn, dry, WindRain.at(x, z), ReliefClimate.offset(), memo.out);
            if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.WHOLE_WATERS)) {
                memo.out[Zoned.TEMPERATURE] = ClimateZones.snowless(memo.out[Zoned.TEMPERATURE], (dx, dz) -> ClimateZones.warmthAt(
                        Relief.seed(), x / size + dx, z / size + dz,
                        (hot ? bare : other).compute(new SinglePointContext(at.blockX() + dx, 0, at.blockZ() + dz)), ReliefClimate.offset()));
            }
            memo.owner[slot] = noises;
            memo.key[slot] = key;
            for (int i = 0; i < Zoned.PARTS; i++) memo.value[i][slot] = memo.out[i];
        }
        return memo.value[which][slot];
    }

    /**
     * The last columns' own climate a thread worked out (OWN_CLIMATE), its values together: the biomes ask the
     * temperature and the humidity of a column one after the other, and each needs all of it.
     */
    private static final class Zoned {
        /** The values, as {@link ClimateZones#climate} gives them: the list's two, the sea's, and the true warmth and wetness. */
        static final int TEMPERATURE = 0, HUMIDITY = 1, SEA = 2, WARMTH = 3, WETNESS = 4, PARTS = 5;
        final Object[] owner = new Object[Memo.SLOTS];
        final long[] key = new long[Memo.SLOTS];
        final double[][] value = new double[PARTS][Memo.SLOTS];
        final double[] out = new double[PARTS];
    }

    private static final ThreadLocal<Zoned> ZONED = ThreadLocal.withInitial(Zoned::new);

    private static final ThreadLocal<Memo> MEMO = ThreadLocal.withInitial(Memo::new);

    /**
     * The last noise values a thread worked out at another size, one per slot, by the world's noises, the field and the
     * point they were read at. Only a value of that same world, field and point is ever handed back, so the memo changes
     * no value, only how often one is worked out; it holds no more than a chunk's columns at any size.
     */
    static final class Memo {
        static final int SLOTS = 1024;
        final Object[] owner = new Object[SLOTS];
        final long[] key = new long[SLOTS];
        final byte[] field = new byte[SLOTS];
        final double[] value = new double[SLOTS];

        static long key(int x, int z) {
            return ((long) x << 32) | (z & 0xFFFFFFFFL);
        }

        static int slot(int x, int z, int field) {
            int h = x * 0x9E3779B1 + z * 0x85EBCA6B + field * 0x27D4EB2F;
            h ^= h >>> 15;
            return h & (SLOTS - 1);
        }
    }

    @Override
    public void fillArray(double[] out, ContextProvider ctx) {
        ctx.fillAllDirectly(out, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        Object[] seen = new Object[1];
        DensityFunction b = bare.mapAll(uncached(visitor, seen));
        DensityFunction o = other == null ? null : other.mapAll(uncached(visitor, new Object[1]));
        return visitor.apply(new ClimateDensity(field, argument.mapAll(visitor), b, o, part, seen[0] != null ? seen[0] : noises));
    }

    /**
     * The visitor with the caches left out: every marker (flat_cache, cache_2d and the rest) and every cache a chunk put in
     * its place handed back as the function it wraps; the noises wired as the visitor wires them, the first of them
     * noted in {@code seen} as the world's noises.
     */
    private static Visitor uncached(Visitor visitor, Object[] seen) {
        return new Visitor() {
            @Override
            public DensityFunction apply(DensityFunction f) {
                return f instanceof DensityFunctions.MarkerOrMarked m ? m.wrapped() : visitor.apply(f);
            }

            @Override
            public NoiseHolder visitNoise(NoiseHolder noise) {
                NoiseHolder wired = visitor.visitNoise(noise);
                if (seen[0] == null && wired.noise() != null) seen[0] = wired.noise();
                return wired;
            }
        };
    }

    @Override
    public double minValue() {
        double v = field == Field.TEMPERATURE ? argument.minValue() - REACH : argument.minValue();
        return other == null ? v : Math.min(v, -ZONED_REACH);
    }

    @Override
    public double maxValue() {
        double v = field == Field.TEMPERATURE ? argument.maxValue() + REACH : argument.maxValue();
        return other == null ? v : Math.max(v, ZONED_REACH);
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
