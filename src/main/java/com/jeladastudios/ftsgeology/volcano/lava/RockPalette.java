// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * The rock a set lava flow shows, one palette for the whole flow (round 385, the owner's fifth point), with nothing of
 * the game in it, so that it can be tested on its own.
 *
 * <p>The rock used to be chosen column by column: a partial top as basalt layers (vanilla's basalt top and its striped
 * side), a full top as smooth basalt where the column set as pahoehoe and as basalt where as aa, one aa column in three
 * blackstone by its own hash, and the risers the lava poured down as basalt. Side by side the columns showed three or
 * four textures, and on a stepped slope stripes of dark basalt and lighter smooth basalt along the contours: not one
 * sheet. Now a flow is one rock:</p>
 * <ul>
 * <li><b>{@link #SMOOTH}</b>, a fluid basalt's pahoehoe: black everywhere it shows (round 389; smooth basalt
 *     before, whose light grey vanished on andesite, tuff and stone): its top and risers blackstone, its partial tops
 *     basalt layers drawn with blackstone's textures.</li>
 * <li><b>{@link #ROUGH}</b>, a basaltic andesite's aa and blocky lava: basalt, with blackstone in patches some
 *     {@link #PATCH} blocks across ({@link #blackstone}), as the clinker of an aa flow darkens in fields, not in
 *     single blocks.</li>
 * </ul>
 * <p>Vanilla textures only. The palette is the lava's type: a basalt erupted fluid or at the usual rate runs as
 * pahoehoe sheets, the stiffer andesite as aa (Peterson and Tilling 1980, the viscosity and shear behind the change).</p>
 */
public final class RockPalette {

    private RockPalette() {}

    /** The palettes. */
    public static final byte SMOOTH = 0, ROUGH = 1;
    /** The size of the blackstone patches on an aa flow, blocks, and the share of its top they cover. */
    public static final int PATCH = 8;
    public static final double BLACKSTONE_SHARE = 0.3;

    /** The palette of a flow of lava of type {@code type}. */
    public static byte of(LavaType type) {
        return type == LavaType.BASALTIC_ANDESITE ? ROUGH : SMOOTH;
    }

    /** Whether column {@code (x, z)} of an aa flow seeded {@code seed} shows blackstone on its top. */
    public static boolean blackstone(long seed, int x, int z) {
        return patch(seed, x, z) < BLACKSTONE_SHARE;
    }

    /**
     * Smooth value noise, 0 to 1, in cells of {@link #PATCH} blocks: a seeded value at each cell corner, eased between
     * them. Neighbouring columns differ little, so its low values make patches, not specks.
     */
    public static double patch(long seed, int x, int z) {
        int cx = Math.floorDiv(x, PATCH), cz = Math.floorDiv(z, PATCH);
        double fx = ease((x - cx * PATCH + 0.5) / PATCH), fz = ease((z - cz * PATCH + 0.5) / PATCH);
        double a = corner(seed, cx, cz), b = corner(seed, cx + 1, cz);
        double c = corner(seed, cx, cz + 1), d = corner(seed, cx + 1, cz + 1);
        double top = a + (b - a) * fx, bottom = c + (d - c) * fx;
        return top + (bottom - top) * fz;
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double corner(long seed, int cx, int cz) {
        long k = seed ^ (cx * 0x9E3779B97F4A7C15L) ^ (cz * 0xC2B2AE3D27D4EB4FL);
        k ^= k >>> 33;
        k *= 0xFF51AFD7ED558CCDL;
        k ^= k >>> 33;
        k *= 0xC4CEB9FE1A85EC53L;
        k ^= k >>> 33;
        return (k >>> 11) * 0x1.0p-53;
    }
}
