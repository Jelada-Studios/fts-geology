// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

import com.jeladastudios.ftsgeology.quake.Aftershocks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The risk's time terms: Omori's aftershock rate, the fault clock's Rayleigh chance, and the stress passed on. */
class TimeTermsTest {

    private static final double P = Aftershocks.P, C = Aftershocks.C;
    /** Three game days, the default span of a sequence. */
    private static final double SPAN = 3 * TimeTerms.TICKS_PER_DAY;

    /** The normaliser is the integral it stands for, and the rate over the whole span adds up to the sequence. */
    @Test
    void omoriRateAddsUpToTheSequence() {
        double sum = 0, step = 1.0;
        for (double t = 0; t < SPAN; t += step) sum += Math.pow(t + step / 2 + C, -P) * step;
        assertEquals(sum, TimeTerms.omoriIntegral(SPAN, P, C), 1e-6 * sum);
        double n = 0;
        for (double t = 0; t < SPAN; t += step) n += TimeTerms.perTick(t + step / 2, 4, SPAN, P, C) * step;
        assertEquals(4.0, n, 1e-3);
        assertEquals(Math.log((SPAN + C) / C), TimeTerms.omoriIntegral(SPAN, 1.0, C), 1e-12, "p = 1: the logarithm");
    }

    @Test
    void nothingBeforeOrAfterTheSequence() {
        assertEquals(0.0, TimeTerms.perTick(-1, 4, SPAN, P, C), 0.0);
        assertEquals(0.0, TimeTerms.perTick(SPAN + 1, 4, SPAN, P, C), 0.0);
        assertEquals(0.0, TimeTerms.perTick(10, 0, SPAN, P, C), 0.0);
        assertEquals(0.0, TimeTerms.decay(SPAN + 1, SPAN, P, C), 0.0);
        assertEquals(1.0, TimeTerms.decay(0, SPAN, P, C), 0.0);
    }

    /** The share left is the rate now over the rate at the start, (c / (t + c))^p: a half some 0.88 c on. */
    @Test
    void decayIsTheRateOverItsFirstRate() {
        for (double t : new double[]{0, 100, 600, 5000, 40000}) {
            double ratio = TimeTerms.perTick(t, 4, SPAN, P, C) / TimeTerms.perTick(0, 4, SPAN, P, C);
            assertEquals(ratio, TimeTerms.decay(t, SPAN, P, C), 1e-12, "t " + t);
        }
        assertEquals(0.5, TimeTerms.decay(0.878 * C, SPAN, P, C), 0.001);
    }

    /** A day's aftershocks at this moment's rate: the rate a tick times a day, times the share big enough. */
    @Test
    void perDayIsTheRateTimesADay() {
        double t = 2400;
        double perTick = TimeTerms.perTick(t, 4, SPAN, P, C);
        assertEquals(perTick * 24000, TimeTerms.perDay(t, 4, SPAN, P, C, 1.0), 1e-12);
        assertEquals(perTick * 24000 * 0.25, TimeTerms.perDay(t, 4, SPAN, P, C, 0.25), 1e-12);
    }

    /** Gutenberg-Richter with b = 1 between the sequence's smallest and largest. */
    @Test
    void shareAboveFollowsGutenbergRichter() {
        assertEquals(1.0, TimeTerms.shareAbove(4.0, 4.0, 6.0), 0.0);
        assertEquals(1.0, TimeTerms.shareAbove(3.0, 4.0, 6.0), 0.0);
        assertEquals(0.0, TimeTerms.shareAbove(6.0, 4.0, 6.0), 0.0);
        assertEquals((0.1 - 0.01) / (1 - 0.01), TimeTerms.shareAbove(5.0, 4.0, 6.0), 1e-12, "one in ten a magnitude up");
    }

    /** The mod's own sequences: four aftershocks for most quakes, two for a 5.5, half for an aftershock's own. */
    @Test
    void sequenceSizesAreTheModsOwn() {
        assertEquals(2, Aftershocks.sequenceSize(5.5, 1.0, 8, false));
        assertEquals(4, Aftershocks.sequenceSize(6.5, 1.0, 8, false));
        assertEquals(4, Aftershocks.sequenceSize(7.5, 1.0, 8, false));
        assertEquals(2, Aftershocks.sequenceSize(6.5, 1.0, 8, true));
        assertEquals(1, Aftershocks.sequenceSize(6.5, 0.0, 8, false), "at least one");
        assertEquals(8, Aftershocks.sequenceSize(6.5, 10.0, 8, false), "at most aftershockMax");
        assertEquals(4.0, Aftershocks.smallestOf(5.5), 0.0);
        assertEquals(5.2, Aftershocks.smallestOf(7.0), 1e-12);
    }

    /** The clock: the fill is held over mean, the chance Rayleigh's, the held time capped. */
    @Test
    void clockFillAndChance() {
        assertEquals(0.5, TimeTerms.fill(50, 100), 0.0);
        assertEquals(0.0, TimeTerms.fill(-5, 100), 0.0);
        assertTrue(Double.isNaN(TimeTerms.fill(5, 0)));
        assertEquals(1 - Math.exp(-Math.PI / 4), TimeTerms.chanceWithin(0, 100, 100, 2.5), 1e-12);
        double a = Math.PI / 4 / (100.0 * 100.0);
        assertEquals(1 - Math.exp(-a * (130.0 * 130.0 - 100.0 * 100.0)), TimeTerms.chanceWithin(100, 100, 30, 2.5), 1e-12);
        assertEquals(TimeTerms.chanceWithin(250, 100, 30, 2.5), TimeTerms.chanceWithin(10_000, 100, 30, 2.5), 0.0,
                "no more due than the cap");
        assertTrue(TimeTerms.chanceWithin(150, 100, 30, 2.5) > TimeTerms.chanceWithin(50, 100, 30, 2.5),
                "the longer it has held, the likelier");
        assertEquals(0.0, TimeTerms.chanceWithin(50, 100, 0, 2.5), 0.0);
    }

    /** With a third and two stretches it is the push the clocks always gave; it falls in a straight line to nothing. */
    @Test
    void stressPushIsTheOldPushByDefault() {
        double mean = 1.0e7;
        for (double beyond : new double[]{0, 1, 128, 256, 400, 511}) {
            double old = (1.0 - beyond / (256 * 2.0)) * mean / 3.0;
            assertEquals(old, TimeTerms.stressPush(beyond, 2, 1.0 / 3, mean, 256), 1e-6, "beyond " + beyond);
        }
        assertEquals(0.0, TimeTerms.stressPush(512, 2, 1.0 / 3, mean, 256), 0.0);
        assertEquals(0.0, TimeTerms.stressPush(900, 2, 1.0 / 3, mean, 256), 0.0);
        assertEquals(0.0, TimeTerms.stressPush(-1, 2, 1.0 / 3, mean, 256), 0.0, "inside the rupture");
        assertEquals(0.0, TimeTerms.stressPush(10, 0, 1.0 / 3, mean, 256), 0.0, "no reach");
        assertEquals(0.0, TimeTerms.stressPush(10, 2, 0.0, mean, 256), 0.0, "no share");
        assertEquals(0.5 * mean * (1 - 300.0 / 1024), TimeTerms.stressPush(300, 4, 0.5, mean, 256), 1e-6);
    }
}
