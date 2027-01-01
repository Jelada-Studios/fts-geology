// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The colour of molten lava by its temperature (round 375), as a tint laid on vanilla's own lava sprites, with nothing
 * of the game in it, so that it can be tested on its own. No new texture: the mesh multiplies the sprite by the colour
 * given here, corner by corner.
 *
 * <p><b>Colour and temperature.</b> Glowing rock shows the colour of its temperature, as any hot body does. The scale
 * the U.S. Geological Survey gives for lava (its volcano photo glossary, recalled, not read this round), which follows
 * the old smiths' scale of incandescence (Pouillet's):</p>
 * <pre>
 *   white          about 1150 C
 *   golden yellow  about 1090 C
 *   orange         about  900 C
 *   bright cherry  about  700 C
 *   dull red       about  600 C
 *   lowest red     about  475 C
 * </pre>
 * <p>A Hawaiian vent pours at 1140 to 1170 C (Shaw et al. 1968; the model's basalt starts at 1150 C), and the model
 * stops a cell at 900 C; a crust is some 430 C at its face (the model's 700 K). So lava at the vent is yellow, the
 * channel orange as it cools on its way, and the front and the edges, which have come furthest and lost the most heat,
 * a deep orange red, under a crust that is black but for the glow of its cracks (vanilla's magma, drawn as it is).</p>
 *
 * <p><b>What stands for the temperature.</b> The client is not told a column's temperature. It knows two things that
 * follow it: the column's crust, which grows as its surface loses heat ({@code crust}, 0 to 255, crusted from
 * {@link CrustLook#CRUSTED_FROM}), and how far down the flow's timeline it lies, its arrival over the flow's age
 * ({@code travel}, 0 at the vent, 1 at the front just reached), since lava loses heat the longer and further it
 * travels (about 12 K a kilometre in an open channel, more at the margins). The two are taken together as one heat
 * index from 0, the vent's 1150 C, to 1, the front's 900 C or so, and the colour is read from the scale above, its
 * brightest end the sprite as vanilla draws it (a tint only darkens; vanilla's lava is already the yellow of a vent).</p>
 */
public final class LavaGlow {

    private LavaGlow() {}

    /**
     * The heat index the travel alone gives the front just reached, with no crust (round 389). The two were added as
     * shares before (0.6 crust, 0.4 travel), so open lava at the front stood at 0.4 of the scale, an orange hardly
     * darker than the vent's, and crusting columns past {@link CrustLook#CRUSTED_FROM} take the crust's own look: the
     * whole flow read as one bright orange. Now they combine as losses of heat do, {@code 1 - (1 - c)(1 - k t)}: the
     * vent's open lava stays the sprite's yellow, a channel's far end and the front fall to orange red, and a column
     * whose skin is forming goes deep red before its crust shows. Round 389 widened the range (0.7 and a lighter scale
     * before): a tint only darkens, so the vent reads yellow-white only beside a channel drawn clearly darker, and the
     * front only dull red if the scale reaches it; the open front now stands between cherry and dull red.
     */
    static final double TRAVEL_REACH = 0.85;

    /** Levels a tint is quantised to, so a tile is built again only when a column's colour has stepped. */
    public static final int LEVELS = 16;

    /** The scale, from the vent's heat (index 0) to the coolest open lava (index 1): red, green, blue multipliers. */
    private static final float[][] SCALE = {
            {1.00f, 1.00f, 1.00f},   // about 1150 C: the sprite's own yellow
            {1.00f, 0.80f, 0.60f},   // about 1090 C: golden yellow to orange
            {0.95f, 0.60f, 0.42f},   // about 1000 C: deep orange
            {0.80f, 0.38f, 0.26f},   // about  900 C: cherry red
            {0.55f, 0.18f, 0.12f}};  // under 900 C at a margin: dull red

    /**
     * The heat index of a column, 0 (vent) to 1 (coolest open lava): from its crust state (0 to 255) and its travel
     * (0 to 1; NaN not known, taken as halfway).
     */
    public static double heat(int crust, double travel) {
        double c = Math.max(0, Math.min(1, crust / (double) CrustLook.CRUSTED_FROM));
        double t = Double.isNaN(travel) ? 0.5 : Math.max(0, Math.min(1, travel));
        return 1.0 - (1.0 - c) * (1.0 - TRAVEL_REACH * t);
    }

    /** A column's travel: its arrival over the flow's age, both in ticks from the flow's start; NaN when not known. */
    public static double travel(double arrive, double age) {
        if (!(age > 1) || Double.isNaN(arrive) || arrive >= age * 4) return Double.NaN;
        return Math.max(0, Math.min(1, arrive / age));
    }

    /** The heat index quantised to {@link #LEVELS} levels. */
    public static int level(double heat) {
        return (int) Math.max(0, Math.min(LEVELS - 1, Math.round(heat * (LEVELS - 1))));
    }

    /**
     * The level at a block's corner from the levels of the four columns that share it (round 389), NaN for a column
     * with no lava, which is left out: the sheet's tint is laid corner by corner and blended across each block, so the
     * flow's colour runs smoothly down a channel instead of stepping in block-sized squares. NaN if none has lava.
     */
    public static double cornerLevel(double a, double b, double c, double d) {
        double sum = 0.0;
        int n = 0;
        for (double v : new double[]{a, b, c, d}) {
            if (Double.isNaN(v)) continue;
            sum += v;
            n++;
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    /** The tint of a level that need not be whole (a blend of corners), as packed ARGB, opaque. */
    public static int argb(double level) {
        return argbAt(Math.max(0.0, Math.min(LEVELS - 1, level)));
    }

    /** The tint of a quantised level as packed ARGB, opaque. */
    public static int argb(int level) {
        return argbAt(level);
    }

    private static int argbAt(double level) {
        double x = level / (double) (LEVELS - 1) * (SCALE.length - 1);
        int k = Math.min(SCALE.length - 2, (int) Math.floor(x));
        double f = x - k;
        int r = channel(SCALE[k][0], SCALE[k + 1][0], f);
        int g = channel(SCALE[k][1], SCALE[k + 1][1], f);
        int b = channel(SCALE[k][2], SCALE[k + 1][2], f);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static int channel(float a, float b, double f) {
        return (int) Math.round((a + (b - a) * f) * 255.0);
    }
}
