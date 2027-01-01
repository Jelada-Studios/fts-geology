// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

import java.util.Locale;

/**
 * How the live data panel writes its numbers: a point for the decimals whatever the language (a table copied off the
 * screen into a spreadsheet should read the same in Turkish and English), a dash for a number that is not known, and a
 * very large number as a power of ten. Pure.
 */
public final class PanelFormat {

    private PanelFormat() {}

    /** What is shown for a number that is not known. */
    public static final String UNKNOWN = "-";

    /** The multiplication sign. */
    private static final char TIMES = (char) 0xD7;

    /** The superscript digits 0 to 9, and the superscript minus. */
    private static final char[] SUPERSCRIPT = {(char) 0x2070, (char) 0xB9, (char) 0xB2, (char) 0xB3, (char) 0x2074,
            (char) 0x2075, (char) 0x2076, (char) 0x2077, (char) 0x2078, (char) 0x2079};
    private static final char SUPERSCRIPT_MINUS = (char) 0x207B;

    /** {@code v} with {@code places} decimals; a dash where it is not a number. Never "-0". */
    public static String fixed(double v, int places) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return UNKNOWN;
        String s = String.format(Locale.ROOT, "%." + Math.max(0, places) + "f", v);
        return isNegativeZero(s) ? s.substring(1) : s;
    }

    /** As {@link #fixed}, with a plus sign in front of a number above zero: a term added on. */
    public static String signed(double v, int places) {
        String s = fixed(v, places);
        if (s.equals(UNKNOWN) || s.startsWith("-")) return s;
        return isZero(s) ? s : "+" + s;
    }

    /**
     * {@code v} as a number between 1 and 10 with {@code places} decimals times a power of ten, the power written raised:
     * 4.0 x 10 to the 19th. Numbers between 0.01 and 10 000 are written plainly; a dash where it is not a number.
     */
    public static String scientific(double v, int places) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return UNKNOWN;
        double a = Math.abs(v);
        if (a == 0.0 || (a >= 0.01 && a < 10_000.0)) return fixed(v, places);
        int power = (int) Math.floor(Math.log10(a));
        double mantissa = v / Math.pow(10.0, power);
        // Rounding can carry the mantissa up to ten: 9.96 with one decimal is 10.0.
        if (Math.abs(Double.parseDouble(fixed(mantissa, places))) >= 10.0) {
            power++;
            mantissa = v / Math.pow(10.0, power);
        }
        return fixed(mantissa, places) + TIMES + "10" + superscript(power);
    }

    /** A whole number written raised. */
    static String superscript(int n) {
        StringBuilder out = new StringBuilder();
        String digits = Integer.toString(Math.abs(n));
        if (n < 0) out.append(SUPERSCRIPT_MINUS);
        for (int i = 0; i < digits.length(); i++) out.append(SUPERSCRIPT[digits.charAt(i) - '0']);
        return out.toString();
    }

    private static boolean isNegativeZero(String s) {
        return s.startsWith("-") && isZero(s.substring(1));
    }

    private static boolean isZero(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '0' && c != '.') return false;
        }
        return true;
    }
}
