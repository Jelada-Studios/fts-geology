// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * How a stroke of lightning is heard from a distance: how loud, how low, how late, and of which sounds its thunder is
 * made. The mod's thunder was one sound at nearly one loudness and one pitch wherever the listener stood: over the
 * half to five kilometres an eruption is watched from, the pitch went from 0.94 to 0.82 (less than the game's own
 * random spread) and a strong stroke's loudness from 0.92 to 0.44. Real thunder changes its whole character with
 * distance: beside the stroke a sharp crack and a bright peal, a kilometre off one roll, several kilometres off a
 * low, long, faint rumble in which the single strokes are lost.
 *
 * <p>Here that is told by the slant distance alone, in five bands ({@link Band}), each with its own layers
 * ({@link #layers}). The loudness falls fast over the first kilometres and then slowly ({@link #volume}), the pitch
 * sinks to the lowest the game can play ({@link #pitch}), and of the faint strokes far off only some are heard at all
 * ({@link #hearChance}), so that a far column gives single rolls and not one steady drone.</p>
 *
 * <p>Pure: no game classes. {@link ThunderVoice} plays what is worked out here.</p>
 */
public final class ThunderModel {

    private ThunderModel() {}

    /** How fast sound goes, blocks a second: air's 343 metres, a block a metre. */
    public static final double SOUND_SPEED = 343;
    /** The longest a peal is held back, ticks: past it the flash and its thunder no longer belong together. */
    public static final int LATEST = 800;
    /** How far thunder carries at most, blocks; a caller may give a shorter reach of its own. */
    public static final double REACH = 12_000;
    /** Where each band ends, blocks of slant distance. */
    public static final double CRACK_END = 200, NEAR_END = 600, MID_END = 2_000, FAR_END = 5_000;
    /** From where the faint strokes begin to go unheard, over how many blocks, and the share still heard at the end. */
    static final double THIN_FROM = 2_000, THIN_OVER = 4_000, THIN_LEAST = 0.3;

    /** The five ways a stroke is heard, by how far off it fell. */
    public enum Band {
        /** Under {@link #CRACK_END}: a sharp crack, and the peal right after it. */
        CRACK,
        /** To {@link #NEAR_END}: a bright peal, now and then with a dull crack in it. */
        NEAR,
        /** To {@link #MID_END}: one roll, sometimes a second under it. */
        MID,
        /** To {@link #FAR_END}: two soft rolls, the second low. */
        FAR,
        /** Beyond: two or three faint rolls at the lowest pitch, one over the other. */
        VERY_FAR
    }

    /** The sounds a peal is made of: the mod's three thunder events ({@code sounds.json}). */
    public enum Voice {
        /** The sharp crack of a stroke close by. */
        CRACK,
        /** The body of a near peal: crisp. */
        NEAR,
        /** A roll, for the middle distance and beyond. */
        ROLL
    }

    /**
     * One sound of a peal.
     *
     * @param delay  ticks after the peal's arrival that this one starts
     * @param volume how loud, 0 to 1
     * @param pitch  how high, never under the 0.5 the game can play
     */
    public record Layer(Voice voice, int delay, float volume, float pitch) {}

    /** The band a stroke {@code d} blocks off is heard in. */
    public static Band band(double d) {
        if (d < CRACK_END) return Band.CRACK;
        if (d < NEAR_END) return Band.NEAR;
        if (d < MID_END) return Band.MID;
        if (d < FAR_END) return Band.FAR;
        return Band.VERY_FAR;
    }

    /** Ticks the thunder of a stroke {@code d} blocks off comes after its flash, {@link #LATEST} at most. */
    public static int delay(double d) {
        return (int) Math.min(LATEST, Math.round(Math.max(0, d) / SOUND_SPEED * 20));
    }

    /**
     * How strong a stroke of an eruption column is for its thunder, 0.55 to 1, from how bright it is
     * (CalderaLightning: the faint ones 0.75 to 1, a strong one over that).
     */
    public static float strength(float light) {
        if (light >= 1f) return 1f;
        return (float) (0.55 + 0.45 * Math.max(0, light - 0.75) / 0.25);
    }

    /** {@link #volume(double, float, double)} with the full {@link #REACH}. */
    public static float volume(double d, float s) {
        return volume(d, s, REACH);
    }

    /**
     * How loud a stroke of strength {@code s} is heard {@code d} blocks off: nearly all of it close by, three fifths
     * at a kilometre, a quarter at three, and nothing at {@code reach}.
     */
    public static float volume(double d, float s, double reach) {
        if (reach <= 0 || d >= reach) return 0f;
        d = Math.max(0, d);
        double edge = 1 - (d / reach) * (d / reach);
        return (float) Math.max(0, Math.min(1, s * (0.08 + 0.92 / (1 + Math.pow(d / 1_200, 1.4))) * edge));
    }

    /**
     * How high a stroke {@code d} blocks off sounds before its random spread: a little over the recording's own
     * pitch close by, 0.84 at a kilometre, down towards a half far off (air takes the high notes first).
     */
    public static float pitch(double d) {
        return (float) (0.5 + 0.55 / (1 + Math.pow(Math.max(0, d) / 1_500, 1.2)));
    }

    /**
     * The chance a stroke is heard at all: a strong one always; a faint one always to {@link #THIN_FROM}, then less,
     * down to about one in three. Far strokes blend into one roll, and each of them played made a steady drone.
     */
    public static float hearChance(double d, boolean strong) {
        if (strong || d <= THIN_FROM) return 1f;
        return (float) Math.max(THIN_LEAST, 1 - (d - THIN_FROM) / THIN_OVER);
    }

    /**
     * The sounds of one peal, the first of them at its arrival.
     *
     * @param d     slant distance from the listener to the stroke, blocks
     * @param s     the stroke's strength, 0 to 1 ({@link #strength})
     * @param reach how far this thunder carries, blocks
     * @param rnd   for the spread of pitch, the gaps and the chance layers
     */
    public static List<Layer> layers(double d, float s, double reach, Random rnd) {
        List<Layer> out = new ArrayList<>(3);
        float v = volume(d, s, reach);
        if (v <= 0f) return out;
        float p = pitch(d);
        switch (band(d)) {
            case CRACK -> {
                // The crack as low as the game's own impact sound is played, the peal a few ticks behind it.
                out.add(layer(Voice.CRACK, 0, (float) (s * (1.0 - 0.4 * d / CRACK_END)), 0.5f + 0.2f * rnd.nextFloat()));
                out.add(layer(Voice.NEAR, 2 + rnd.nextInt(5), v, spread(p, 0.05f, rnd)));
            }
            case NEAR -> {
                out.add(layer(Voice.NEAR, 0, v, spread(p, 0.05f, rnd)));
                if (rnd.nextFloat() < 0.3f) out.add(layer(Voice.CRACK, 0, 0.3f * s, 0.5f));
            }
            case MID -> {
                out.add(layer(Voice.ROLL, 0, v, spread(p, 0.05f, rnd)));
                if (rnd.nextFloat() < 0.4f) out.add(layer(Voice.ROLL, 10 + rnd.nextInt(16), 0.5f * v, p - 0.08f));
            }
            case FAR -> {
                out.add(layer(Voice.ROLL, 0, v, spread(p, 0.04f, rnd)));
                out.add(layer(Voice.ROLL, 12 + rnd.nextInt(19), 0.7f * v, 0.5f + 0.08f * rnd.nextFloat()));
            }
            case VERY_FAR -> {
                out.add(layer(Voice.ROLL, 0, v, 0.5f + 0.08f * rnd.nextFloat()));
                out.add(layer(Voice.ROLL, 15 + rnd.nextInt(26), 0.8f * v, 0.5f + 0.08f * rnd.nextFloat()));
                if (rnd.nextBoolean()) {
                    out.add(layer(Voice.ROLL, 30 + rnd.nextInt(31), 0.6f * v, 0.5f + 0.08f * rnd.nextFloat()));
                }
            }
        }
        return out;
    }

    /** A pitch with a random spread of {@code by} either way. */
    private static float spread(float pitch, float by, Random rnd) {
        return pitch + (rnd.nextFloat() * 2 - 1) * by;
    }

    /** A layer within what the game can play: loudness 0 to 1, pitch a half at least. */
    private static Layer layer(Voice voice, int delay, float volume, float pitch) {
        return new Layer(voice, delay, Math.max(0f, Math.min(1f, volume)), Math.max(0.5f, pitch));
    }
}
