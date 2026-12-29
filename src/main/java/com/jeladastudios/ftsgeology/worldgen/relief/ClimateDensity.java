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
 * <p>The continentalness, the erosion and the depth are not wrapped: they are the ground itself (ReliefDensity), and
 * moved they would put the beaches inland and the mountains' biomes on the plains.</p>
 */
public final class ClimateDensity implements DensityFunction {

    public enum Field { TEMPERATURE, VEGETATION, RIDGES }

    public static final MapCodec<ClimateDensity> DATA_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("field").forGetter(f -> f.field.name().toLowerCase(Locale.ROOT)),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument").forGetter(f -> f.argument)
    ).apply(i, (field, argument) -> new ClimateDensity(Field.valueOf(field.toUpperCase(Locale.ROOT)), argument, argument, null)));
    public static final KeyDispatchDataCodec<ClimateDensity> CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    /** The widest a world's offset moves the temperature, for the bounds a reader may ask of it. */
    private static final double REACH = Math.max(-ClimatePatches.OFFSET_MIN, ClimatePatches.OFFSET_MAX);

    private final Field field;
    /** The noise as the router wires it, caches and all: what today's size reads. */
    private final DensityFunction argument;
    /** The same noise with every cache taken off: what another size reads, at a point of its own. */
    private final DensityFunction bare;
    /**
     * The world's noises this one reads, as the first noise its wiring handed it: the same object for every chunk of one
     * world, another for another world or seed. Null before the noise is wired, and then nothing is kept in the memo.
     */
    private final Object noises;

    private ClimateDensity(Field field, DensityFunction argument, DensityFunction bare, Object noises) {
        this.field = field;
        this.argument = argument;
        this.bare = bare;
        this.noises = noises;
    }

    /** For the unit tests: one of the noises wrapped, as the router's JSON wraps it. */
    static ClimateDensity of(Field field, DensityFunction argument) {
        return new ClimateDensity(field, argument, argument, null);
    }

    /** For the unit tests: the same, as read in the world whose noises are {@code noises}. */
    static ClimateDensity of(Field field, DensityFunction argument, Object noises) {
        return new ClimateDensity(field, argument, argument, noises);
    }

    /** The noise under a climate function, as it reads at today's size and offset; anything else as it is. */
    public static DensityFunction own(DensityFunction f) {
        return f instanceof ClimateDensity c ? c.argument : f;
    }

    @Override
    public double compute(FunctionContext ctx) {
        double size = ReliefClimate.size(), offset = field == Field.TEMPERATURE ? ReliefClimate.offset() : 0.0;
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
        return visitor.apply(new ClimateDensity(field, argument.mapAll(visitor), b, seen[0] != null ? seen[0] : noises));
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
        return field == Field.TEMPERATURE ? argument.minValue() - REACH : argument.minValue();
    }

    @Override
    public double maxValue() {
        return field == Field.TEMPERATURE ? argument.maxValue() + REACH : argument.maxValue();
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
