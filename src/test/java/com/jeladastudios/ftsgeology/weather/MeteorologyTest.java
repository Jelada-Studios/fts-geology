// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.weather;

import net.minecraft.world.level.biome.Biome.Precipitation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The rain gauge against a place's yearly rain, and the thermometer against what falls. */
class MeteorologyTest {

    /**
     * A place's yearly rain (mm) and the mean of the squared rain strength over all time there, from forty years of the
     * storms' rules round one place each: a desert, dry and temperate country, a rain shadow, a coast, a windward
     * slope, a rain forest and the cold north.
     */
    private static final double[][] YEARS = {{120, 0.0054}, {300, 0.0128}, {300, 0.0130}, {600, 0.0435}, {800, 0.0638},
            {1000, 0.0681}, {1500, 0.0765}, {2200, 0.1785}, {3000, 0.0901}, {500, 0.0332}};

    @Test
    void aYearInTheGaugeIsAboutTheYearlyRain() {
        double off = 0, bias = 0;
        for (double[] y : YEARS) {
            double caught = Meteorology.rateOf(Math.sqrt(y[1])) * 24 * Meteorology.YEAR_DAYS, r = Math.log(caught / y[0]);
            assertTrue(Math.abs(r) < Math.log(2), y[0] + " mm: " + caught);
            off += Math.abs(r) / YEARS.length;
            bias += r / YEARS.length;
        }
        assertTrue(off < Math.log(1.5), "off by " + Math.exp(off));
        assertEquals(0, bias, Math.log(1.15));
    }

    @Test
    void aDrizzleDoesNotReadAsNothing() {
        assertEquals("0.0", Meteorology.rateText(0));
        assertEquals("0.02", Meteorology.rateText(Meteorology.rateOf(Storms.WET)));
        assertEquals("2.0", Meteorology.rateText(Meteorology.rateOf(0.5)));
        assertEquals("8.0", Meteorology.rateText(Meteorology.rateOf(1)));
    }

    /** A record saved by the old gauge, of forty for the heaviest rain, and one saved by this one. */
    @Test
    void savedRainComesToTodaysScale() {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        assertEquals(Meteorology.HEAVIEST / 40, Meteorology.sinceScale(tag));
        tag.putDouble("RainScale", Meteorology.HEAVIEST);
        assertEquals(1, Meteorology.sinceScale(tag));
    }

    @Test
    void theThermometerStandsOnTheSideOfFreezingThatFalls() {
        for (double c = -20; c <= 30; c += 0.5) {
            for (double rain : new double[]{Storms.WET, 0.4, 1}) {
                assertTrue(Meteorology.besideFall(c, rain, Precipitation.RAIN) > 0);
                assertTrue(Meteorology.besideFall(c, rain, Precipitation.SNOW) < 1);
                assertEquals(c, Meteorology.besideFall(c, rain, Precipitation.NONE));
            }
            // Dry, as it was; and nothing changed where the two agree already.
            assertEquals(c, Meteorology.besideFall(c, 0, Precipitation.RAIN));
            if (c >= 1) assertEquals(c, Meteorology.besideFall(c, 0.4, Precipitation.RAIN));
            if (c <= 0) assertEquals(c, Meteorology.besideFall(c, 0.4, Precipitation.SNOW));
        }
        // It comes to it as the rain sets in, not at a stroke.
        assertEquals(-2.75, Meteorology.besideFall(-6, Storms.WET / 2, Precipitation.RAIN), 1e-6);
    }
}
