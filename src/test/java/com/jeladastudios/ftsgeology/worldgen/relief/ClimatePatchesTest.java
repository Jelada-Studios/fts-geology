// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A relief world's biome size and temperature offset (round 352): today's values change nothing. */
class ClimatePatchesTest {

    @AfterEach
    void back() {
        ReliefClimate.reset();
    }

    @Test
    void todaysSizeReadsEveryBlockWhereItIs() {
        for (int b = -100_003; b <= 100_003; b += 7919) assertEquals(b, ClimatePatches.at(b, 1.0));
        assertTrue(ClimatePatches.today(ClimatePatches.SIZE_DEFAULT, ClimatePatches.OFFSET_DEFAULT));
        assertFalse(ClimatePatches.today(1.0, 0.1));
        assertFalse(ClimatePatches.today(0.5, 0.0));
    }

    @Test
    void biggerPatchesReadTheClimateNearerTheMiddle() {
        assertEquals(50, ClimatePatches.at(100, 2.0));
        assertEquals(50, ClimatePatches.at(101, 2.0));
        assertEquals(-51, ClimatePatches.at(-101, 2.0));
        assertEquals(-1, ClimatePatches.at(-1, 2.0));
        assertEquals(200, ClimatePatches.at(100, 0.5));
        assertEquals(-200, ClimatePatches.at(-100, 0.5));
        assertEquals(0, ClimatePatches.at(0, 3.0));
        // A patch of a given width in today's world is size times as wide: the climate read over 2w blocks at size 2
        // is the one read over w today.
        assertEquals(ClimatePatches.at(4000, 2.0) - ClimatePatches.at(2000, 2.0), 1000);
    }

    @Test
    void valuesAreHeldToTheirRange() {
        assertEquals(0.25, ClimatePatches.size(0.0));
        assertEquals(4.0, ClimatePatches.size(10.0));
        assertEquals(1.0, ClimatePatches.size(Double.NaN));
        assertEquals(-1.0, ClimatePatches.offset(-3.0));
        assertEquals(1.0, ClimatePatches.offset(3.0));
        assertEquals(0.0, ClimatePatches.offset(Double.NaN));
        assertEquals(0.35, ClimatePatches.offset(0.35));
    }

    /** A noise that reads back where it was asked: x thousands and z units. */
    private static final DensityFunction WHERE = new DensityFunction.SimpleFunction() {
        @Override
        public double compute(FunctionContext ctx) {
            return ctx.blockX() * 1000.0 + ctx.blockZ();
        }

        @Override
        public double minValue() {
            return -1e12;
        }

        @Override
        public double maxValue() {
            return 1e12;
        }

        @Override
        public net.minecraft.util.KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException();
        }
    };

    private static double at(DensityFunction f, int x, int z) {
        return f.compute(new DensityFunction.SinglePointContext(x, 64, z));
    }

    @Test
    void theWrappedNoiseIsTheNoiseAtTodaysSettings() {
        ReliefClimate.reset();
        for (ClimateDensity.Field field : ClimateDensity.Field.values()) {
            DensityFunction f = ClimateDensity.of(field, WHERE);
            for (int x = -900; x <= 900; x += 301) {
                for (int z = -700; z <= 700; z += 233) assertEquals(at(WHERE, x, z), at(f, x, z), 0.0);
            }
        }
    }

    @Test
    void theSizeMovesWhereEveryNoiseIsReadAndTheOffsetOnlyTheTemperature() {
        ReliefClimate.setForTests(2.0, 0.5);
        DensityFunction t = ClimateDensity.of(ClimateDensity.Field.TEMPERATURE, WHERE);
        DensityFunction v = ClimateDensity.of(ClimateDensity.Field.VEGETATION, WHERE);
        DensityFunction r = ClimateDensity.of(ClimateDensity.Field.RIDGES, WHERE);
        assertEquals(at(WHERE, 50, -60) + 0.5, at(t, 100, -120), 0.0);
        assertEquals(at(WHERE, 50, -60), at(v, 100, -120), 0.0);
        assertEquals(at(WHERE, 50, -60), at(r, 100, -120), 0.0);
        ReliefClimate.setForTests(1.0, -0.4);
        assertEquals(at(WHERE, 7, 9) - 0.4, at(t, 7, 9), 1e-12);
        assertEquals(at(WHERE, 7, 9), at(v, 7, 9), 0.0);
    }

    @Test
    void theGroundReadsTheNoiseItself() {
        ReliefClimate.setForTests(0.5, -0.7);
        DensityFunction t = ClimateDensity.of(ClimateDensity.Field.TEMPERATURE, WHERE);
        assertSame(WHERE, ClimateDensity.own(t));
        assertSame(WHERE, ClimateDensity.own(WHERE));
    }

    @Test
    void aCacheIsTakenOffOnlyWhereTheClimateIsReadElsewhere() {
        DensityFunction cached = DensityFunctions.flatCache(WHERE);
        DensityFunction f = ClimateDensity.of(ClimateDensity.Field.VEGETATION, cached).mapAll(g -> g);
        ReliefClimate.setForTests(1.0, 0.0);
        assertEquals(at(WHERE, 12, 34), at(f, 12, 34), 0.0);
        assertTrue(ClimateDensity.own(f) instanceof DensityFunctions.MarkerOrMarked);
        ReliefClimate.setForTests(0.5, 0.0);
        assertEquals(at(WHERE, 24, 68), at(f, 12, 34), 0.0);
    }

    /** {@link #WHERE} that counts how often it is worked out. */
    private static final class Counted implements DensityFunction.SimpleFunction {
        int asked;

        @Override
        public double compute(FunctionContext ctx) {
            asked++;
            return WHERE.compute(ctx);
        }

        @Override
        public double minValue() {
            return WHERE.minValue();
        }

        @Override
        public double maxValue() {
            return WHERE.maxValue();
        }

        @Override
        public net.minecraft.util.KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void theMemoWorksAColumnOutOnceAndHandsBackOnlyItsOwnWorldsValues() {
        ReliefClimate.setForTests(2.0, 0.25);
        Counted noise = new Counted();
        Object world = new Object(), other = new Object();
        DensityFunction t = ClimateDensity.of(ClimateDensity.Field.TEMPERATURE, noise, world);
        DensityFunction v = ClimateDensity.of(ClimateDensity.Field.VEGETATION, noise, world);
        // A column of biome cells, as a chunk reads them: one value, worked out once.
        for (int y = -64; y < 320; y += 4) {
            assertEquals(at(WHERE, 50, -60) + 0.25, t.compute(new DensityFunction.SinglePointContext(100, y, -120)), 0.0);
        }
        assertEquals(1, noise.asked);
        // Another field, another world: worked out afresh.
        assertEquals(at(WHERE, 50, -60), at(v, 100, -120), 0.0);
        assertEquals(2, noise.asked);
        DensityFunction t2 = ClimateDensity.of(ClimateDensity.Field.TEMPERATURE, noise, other);
        assertEquals(at(WHERE, 50, -60) + 0.25, at(t2, 100, -120), 0.0);
        assertEquals(3, noise.asked);
        // Every point of a wide square still reads its own value.
        for (int x = -3000; x <= 3000; x += 37) {
            for (int z = -3000; z <= 3000; z += 41) {
                assertEquals(at(WHERE, ClimatePatches.at(x, 2.0), ClimatePatches.at(z, 2.0)) + 0.25, at(t, x, z), 0.0);
            }
        }
    }
}
