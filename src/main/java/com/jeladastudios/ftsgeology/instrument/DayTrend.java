// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

/**
 * What a terminal's day of readings comes to, for the small charts beside a reading: the lowest and the highest, the
 * first and the last, and how far it moved between them. The record is a reading every half hour for a day, a blank
 * ({@link Float#NaN}) for each half hour the instrument was not there or its chunk was not loaded; the blanks are passed
 * over. Kept apart from the screen so that it can be checked without a game.
 *
 * @param lo    the lowest reading in the record
 * @param hi    the highest
 * @param first the oldest reading
 * @param last  the newest
 * @param count how many half hours have a reading; with none, the rest are {@link Float#NaN}
 */
public record DayTrend(float lo, float hi, float first, float last, int count) {

    /** The record's readings, blanks passed over. */
    public static DayTrend of(float[] record) {
        float lo = Float.NaN, hi = Float.NaN, first = Float.NaN, last = Float.NaN;
        int count = 0;
        for (float v : record) {
            if (Float.isNaN(v)) continue;
            if (count == 0) {
                lo = hi = first = v;
            } else {
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            last = v;
            count++;
        }
        return new DayTrend(lo, hi, first, last, count);
    }

    /** How far the reading moved over the record, the newest less the oldest; NaN with fewer than two readings. */
    public float change() {
        return count < 2 ? Float.NaN : last - first;
    }

    /**
     * Which way it went over the record: "rising", "falling", or "steady" where it moved less than {@code steady} either
     * way, or had fewer than two readings to tell.
     */
    public String direction(float steady) {
        float c = change();
        if (Float.isNaN(c) || Math.abs(c) < steady) return "steady";
        return c > 0 ? "rising" : "falling";
    }

    /**
     * The bottom and the top of the chart's scale: the record's own, but never narrower than {@code minSpan} (a
     * steady reading is drawn as a flat line in the middle, not its noise blown up to the full height), and from
     * nought where {@code fromZero} (a gas's parts in a million are never below it). Null for no readings.
     */
    public float[] scale(float minSpan, boolean fromZero) {
        if (count == 0) return null;
        float bottom = fromZero ? Math.min(0f, lo) : lo, top = hi;
        if (top - bottom < minSpan) {
            if (fromZero) {
                top = bottom + minSpan;
            } else {
                float mid = (top + bottom) / 2;
                bottom = mid - minSpan / 2;
                top = mid + minSpan / 2;
            }
        }
        return new float[]{bottom, top};
    }

    /**
     * A day's change as text: in the series' own format, but whole numbers from a hundred up, so that it fits the
     * card's foot in every language, and never a minus sign on a change that rounds to nothing.
     */
    public static String changeText(String format, float c) {
        String f = Math.abs(c) >= 100 ? "%+.0f" : format;
        String s = String.format(java.util.Locale.ROOT, f, c);
        return s.matches("[-+]0(\\.0+)?") ? s.substring(1) : s;
    }
}
