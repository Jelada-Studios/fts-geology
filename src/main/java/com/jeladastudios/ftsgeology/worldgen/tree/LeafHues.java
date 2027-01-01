// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * The colour of the big trees' leaves: what the grey vanilla leaf textures are tinted with. Pure, with no Minecraft types,
 * so the chunks, the far view and a test get the same colour at the same place.
 *
 * <p>Every tree has a hue of its own on a short scale from the palest to the deepest its kind turns: two noises over the
 * ground give it, one as wide as a crown, so a tree is mostly of one colour and its neighbour of another, and one as wide
 * as a grove, so a hillside drifts from gold to rust. Inside one crown the clumps differ, some a step ahead of the rest and
 * some behind, and the single leaves a little more. The scales are read off photographs of autumn larch, aspen and maple
 * woods. The evergreens' are lighter than the leaves are, since the grey textures under them darken every tint by half; that
 * made mustard and rust of an autumn wood, so the three that turn lie on the cherry's leaves, the one vanilla texture
 * light enough for gold, and its pink is allowed for: a tint's green counts for less there than its red.</p>
 *
 * <p>The evergreens' scales are short: a cedar bluish, a sequoia yellowish, a stone pine a fresh green, each tree a shade
 * off the next.</p>
 */
public final class LeafHues {

    private LeafHues() {}

    /** The leaves that are ours, in the order of their blocks. */
    public enum Leaves { LARCH, ASPEN, MAPLE, CEDAR, SEQUOIA, STONE_PINE }

    /** Four colours of each kind's scale, palest to deepest, in autumn (the evergreens: all year). */
    private static final int[][] SCALE = {
            {0xE4D642, 0xE6BC38, 0xE09C2E, 0xD27C28},
            {0xE0F046, 0xE8E83C, 0xE8D434, 0xE4B830},
            {0xE2AA34, 0xDA822C, 0xCA5A28, 0xAC3E24},
            {0x5C9A80, 0x5E9A70, 0x689C62, 0x769E5E},
            {0x5C8E52, 0x6A9A50, 0x7AA350, 0x88A850},
            {0x5E9A48, 0x6CA648, 0x7CAE4C, 0x90B254}
    };
    /** The three that turn: fresh in spring, full in summer, and what hangs on or shows of the bare twigs in winter. */
    private static final int[] SPRING = {0x86D85A, 0x8CE05C, 0x80D650}, SUMMER = {0x66BC50, 0x70C450, 0x5EB444},
            WINTER = {0x6C7C48, 0x748858, 0x687446};
    /**
     * The same three in a summer that lasts, where the player asks for it in a world without seasons: a scale of greens
     * for each kind round its summer green, so that a tree still stands out from its neighbour.
     */
    private static final int[][] SUMMER_SCALE = {
            {0x82C656, 0x72C052, 0x62B84E, 0x54AC50},
            {0x8CCE58, 0x7CC854, 0x6CC04E, 0x5EB44C},
            {0x78C04A, 0x68B846, 0x58AE42, 0x4CA242}
    };

    /**
     * The tint of a leaf.
     *
     * @param year how far the year is on from the start of early spring, 0 to 1; NaN where there are no seasons, and
     *             then it is always autumn
     */
    public static int color(Leaves kind, int x, int y, int z, double year) {
        int k = kind.ordinal();
        double tree = tree(k, x, z);
        int own = along(SCALE[k], place(k, x, y, z, tree));
        if (!turns(kind) || Double.isNaN(year)) return own;
        // A tree turns up to a twenty-fifth of a year before its neighbour.
        double at = year + (tree - 0.5) * 0.05;
        if (at < 0) at += 1;
        if (at < 0.12) return mix(WINTER[k], SPRING[k], at / 0.06);
        if (at < 0.46) return mix(SPRING[k], SUMMER[k], (at - 0.12) / 0.12);
        if (at < 0.75) return mix(SUMMER[k], own, (at - 0.50) / 0.07);
        return mix(own, WINTER[k], (at - 0.75) / 0.06);
    }

    /** The tint of a leaf in a summer that lasts ({@link #SUMMER_SCALE}); the evergreens' is the one they always have. */
    public static int summer(Leaves kind, int x, int y, int z) {
        int k = kind.ordinal();
        return along(turns(kind) ? SUMMER_SCALE[k] : SCALE[k], place(k, x, y, z, tree(k, x, z)));
    }

    /** Whether a kind turns in autumn. */
    private static boolean turns(Leaves kind) {
        return kind.ordinal() <= Leaves.MAPLE.ordinal();
    }

    /** A tree's own number, 0 to 1. */
    private static double tree(int k, int x, int z) {
        return noise(x, z, 9, 0x7E11L + k);
    }

    /** Where on its kind's scale a leaf lies, 0 to 1. */
    private static double place(int k, int x, int y, int z, double tree) {
        double wood = noise(x, z, 70, 0x3A0BL + k);
        double leaf = SeedHash.rand01(SeedHash.hash(0x1EAFL + (y >> 1), x >> 1, z >> 1, k));
        double t = 0.5 + (tree - 0.5) * 1.05 + (wood - 0.5) * 0.75 + (clump(x, y, z, k) - 0.5) * 0.5 + (leaf - 0.5) * 0.2;
        return Math.max(0, Math.min(1, t));
    }

    /** How far on a clump of a crown is beside the rest of its tree, 0 to 1: a smooth noise as wide and high as a bough's leaves. */
    private static double clump(int x, int y, int z, int k) {
        int slice = Math.floorDiv(y, 3);
        double up = (y - slice * 3) / 3.0, low = noise(x, z, 4, 0xC1F0L + k + slice * 0x9E37L);
        return low + (noise(x, z, 4, 0xC1F0L + k + (slice + 1) * 0x9E37L) - low) * up;
    }

    /** The colour of a leaf in the hand: the middle of its scale. */
    public static int inHand(Leaves kind, boolean summer) {
        if (summer && turns(kind)) return SUMMER[kind.ordinal()];
        return SCALE[kind.ordinal()][kind == Leaves.LARCH ? 2 : 1];
    }

    /** A colour along a scale of four, {@code t} from 0 to 1. */
    private static int along(int[] scale, double t) {
        double at = t * (scale.length - 1);
        int i = Math.min(scale.length - 2, (int) at);
        return mix(scale[i], scale[i + 1], at - i);
    }

    private static int mix(int a, int b, double t) {
        if (t <= 0) return a;
        if (t >= 1) return b;
        int r = (int) ((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t);
        int g = (int) ((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t);
        int c = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
        return r << 16 | g << 8 | c;
    }

    /** A smooth noise over the ground, 0 to 1, its hills {@code size} blocks apart. */
    static double noise(int x, int z, int size, long salt) {
        double fx = x / (double) size, fz = z / (double) size;
        int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
        double u = fx - i, v = fz - j;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        double a = SeedHash.rand01(SeedHash.hash(salt, i, j, 1)), b = SeedHash.rand01(SeedHash.hash(salt, i + 1, j, 1));
        double c = SeedHash.rand01(SeedHash.hash(salt, i, j + 1, 1)), d = SeedHash.rand01(SeedHash.hash(salt, i + 1, j + 1, 1));
        return (a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v;
    }
}
