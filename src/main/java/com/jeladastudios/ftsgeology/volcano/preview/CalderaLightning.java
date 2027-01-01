// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * The lightning in an eruption's column: which stroke stands now, where, and how bright. Ash grains charge by rubbing
 * together, and a great column flickers with strokes for as long as it stands. The cloud's shader had chosen its own
 * strokes, so nothing outside it knew when one fell: the ash round a stroke was lit and the land under it was not.
 * Chosen here instead, by the scene's clock and seed alone, and handed to the shader; the eye's side of the game is
 * told of the strong ones, and flashes the sky as a storm's stroke does.
 *
 * <p>Pure: no game classes, the same on every client that draws the same scene.</p>
 */
public final class CalderaLightning {

    private CalderaLightning() {}

    /** Strokes a second of the scene's clock: one may fall each time the clock times this passes a whole number. */
    public static final float RATE = 0.63f;
    /** Seconds after the main blast before the first stroke: the column has to stand first. */
    public static final float AFTER_BLAST = 8f;
    /** The share of the clock's turns that bring a stroke, and of the strokes that are strong ones. */
    static final float STRUCK = 0.7f, STRONG = 0.2f;
    /** How bright a strong stroke is; the others run from {@link #FAINT} to 1. */
    public static final float STRONG_LIGHT = 1.3f, FAINT = 0.75f;

    /**
     * The stroke of one moment.
     *
     * @param burst    which turn of the clock this is
     * @param phase    how far through the turn, 0 to 1: the stroke falls at 0 and is over in a twentieth of it
     * @param strength 0 where this turn brings no stroke; else how bright, {@link #STRONG_LIGHT} for a strong one
     * @param x        the stroke's place from the vent, in the scene's units (as the column's top is given)
     */
    public record Stroke(int burst, float phase, float strength, float x, float y, float z) {

        /** Whether the turn brings a stroke at all. */
        public boolean struck() {
            return strength > 0f;
        }

        /** A strong one: the kind that lights the land for kilometres. */
        public boolean strong() {
            return strength >= STRONG_LIGHT;
        }
    }

    /**
     * The stroke standing at a moment of a scene.
     *
     * @param ageSeconds   the scene's clock
     * @param blastSeconds seconds since its main blast (before it, and for {@link #AFTER_BLAST} after, none falls)
     * @param seed         the scene's seed, any number
     * @param columnTop    the column's top over the vent now, in the scene's units
     */
    public static Stroke at(float ageSeconds, float blastSeconds, int seed, float columnTop) {
        float clock = Math.max(0f, ageSeconds) * RATE;
        int burst = (int) Math.floor(clock);
        float phase = clock - burst;
        boolean struck = blastSeconds > AFTER_BLAST && hash(burst, seed, 19) < STRUCK;
        float strength = 0f;
        if (struck) {
            strength = hash(burst, seed, 23) < STRONG ? STRONG_LIGHT : FAINT + (1f - FAINT) * hash(burst, seed, 29);
        }
        // Somewhere up the column, off its axis by less the lower the column still is.
        float spread = 0.4f + columnTop * 0.3f;
        float x = (hash(burst, seed, 3) - 0.5f) * spread;
        float z = (hash(burst, seed, 8) - 0.5f) * spread;
        float y = (0.4f + 0.5f * hash(burst, seed, 2)) * Math.max(columnTop, 0.5f);
        return new Stroke(burst, phase, strength, x, y, z);
    }

    /** A number from 0 (included) to 1 (not) for a turn of the clock, a seed and what is asked. */
    static float hash(int burst, int seed, int salt) {
        int h = burst * 0x9E3779B1 ^ seed * 0x85EBCA6B ^ salt * 0xC2B2AE35;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        h *= 0x297A2D39;
        h ^= h >>> 15;
        return (h >>> 8) / (float) (1 << 24);
    }
}
