// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The plain rules by which the drawn lava surface agrees with the molten blocks under it (round 385), with nothing of
 * the game in it, so that they can be tested on their own.
 *
 * <p>The mesh is built from the flow's field, which the server sends in sixteenths of a block, while the blocks that
 * carry the collision are written in eighths and rewritten only once the level has moved two eighths. The two drifted
 * apart: the crust was drawn up to a quarter of a block over what held the foot, so the player sank into what they
 * saw; and a crust the player broke (open lava under it, or nothing in creative) went on being drawn whole, since the
 * field knew nothing of it. So the mesh now looks at the top molten block of each column it builds (one to three block
 * reads, on the client) and follows it: its surface is drawn no lower than the block's top and at most
 * {@link #GIVE} over it; its look is never more crusted than the block's; and a column whose molten block has gone is
 * not drawn at all.</p>
 *
 * <p>A column the server has not written yet is drawn from the field alone, as before: the drawn front runs ahead of
 * the blocks by design. A column counts as gone only once a molten block has been seen in it, or once the field's lava
 * has stood there for {@link #LATE} ticks, by when the server has long written it.</p>
 */
public final class BlockAgree {

    private BlockAgree() {}

    /** A probe that found no molten block at the column. */
    public static final int NONE = -1;
    /** A probe that could not look: the column's chunk is not in the client's memory. */
    public static final int UNKNOWN = -2;
    /** How far the drawn surface may stand over the block's top, in blocks: a pixel. */
    public static final double GIVE = 1 / 16.0;
    /** Ticks after the field's arrival at a column by which its first molten block is surely written: a minute. */
    public static final double LATE = 1200;
    /** The lowest block height a probe packs: below the deepest a world can go. */
    private static final int Y_FLOOR = -2048;

    /** A molten block found at height {@code y}, with {@code layers} eighths (1 to 8) and stage 0 open to 2 hot crust. */
    public static int pack(int y, int layers, int stage) {
        return (y - Y_FLOOR) << 6 | (layers & 15) << 2 | (stage & 3);
    }

    /** Whether a probe found a molten block. */
    public static boolean found(int code) {
        return code >= 0;
    }

    /** The found block's top, in blocks. */
    public static double top(int code) {
        return (code >> 6) + Y_FLOOR + ((code >> 2) & 15) / 8.0;
    }

    /** The found block's stage: 0 open, 1 crusted, 2 hot crust, numbered as {@link CrustLook}'s looks. */
    public static int stage(int code) {
        return code & 3;
    }

    /**
     * The block heights a probe looks at for a surface drawn at {@code h}, from the top down: from {@code h + 0.4} down
     * to {@code h - 1.1}, which holds the top block wherever the server's eighths, rewritten at two, may stand, and
     * under an open surface run {@link #OPEN_GIVE} ahead of it.
     */
    public static int probeHigh(double h) {
        return (int) Math.floor(h + 0.4);
    }

    public static int probeLow(double h) {
        return (int) Math.floor(h - 1.1);
    }

    /**
     * How far the drawn surface may stand over an open (molten, uncrusted) block's top, in blocks (round 389). The
     * server rewrites a column's block only once its level has moved two eighths, and a chunk section's blocks at most
     * once in two seconds; with the surface held to a pixel over the block, a thickening front was held down and lifted
     * a quarter of a block at each section's write, so on flat ground the front grew in steps two seconds apart. Open
     * lava is liquid: a foot sinks into it anyway, so the drawn surface runs ahead of the block by up to three eighths
     * (the two eighths of the rewrite and the rounding of the last). A crust still holds the foot at a pixel. Round 389
     * (second pass): six eighths, since a sheet fed fast thickens more than three eighths between two writes of its
     * section, and a third to two fifths of the front's growth still came at those writes; the probe looks a block and
     * a tenth down so that it still finds the block under a surface run that far ahead.
     */
    public static final double OPEN_GIVE = 6 / 8.0;

    /**
     * The drawn height {@code h} brought to the found block: no lower than its top, at most {@link #GIVE} over it, or
     * {@link #OPEN_GIVE} over an open block.
     */
    public static double clamp(double h, int code) {
        if (!found(code)) return h;
        double t = top(code);
        return Math.max(t, Math.min(t + (stage(code) == 0 ? OPEN_GIVE : GIVE), h));
    }

    /**
     * Whether a column is not drawn: no molten block is there now, and one has been seen there before ({@code seen}),
     * or the field's lava has stood there {@link #LATE} ticks or more ({@code age}, NaN unknown). Never where the probe
     * could not look.
     */
    public static boolean gone(int code, boolean seen, double age) {
        if (code != NONE) return false;
        return seen || age >= LATE;
    }

    /**
     * The look a column is drawn with: the field's ({@code fieldLook}), but never more crusted than the block found
     * there, so that a crust broken open shows open lava at once, and a crust is not drawn before the block under it
     * holds a foot. With the crust drawn as plates ({@code plates}), whose frames are not looks, only an open block is
     * followed: it shows no crust.
     */
    public static int look(int fieldLook, int code, boolean plates) {
        if (!found(code)) return fieldLook;
        int s = stage(code);
        if (plates) return s == CrustLook.OPEN ? 0 : fieldLook;
        return Math.min(fieldLook, s);
    }
}
