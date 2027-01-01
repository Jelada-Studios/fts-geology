// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * What the weather does to one column of a set lava flow (round 385, LAV_GORUNUS finding 5): the pure rule behind
 * {@code LavaWeathering}, kept apart so it can be tested without a world.
 *
 * <p>In nature a Hawaiian flow grows ferns in five to twenty years, and the thin sheet at its edge goes first: it breaks
 * up over the soil it ran onto, roots and rain work into the cracks, and the ground round it creeps back in. Here the
 * years are a few in-game days a stage, and the front moves in from the flow's edge a column a day:
 * <ol>
 *   <li>a thin basalt layer (one or two eighths) lying on natural ground, next to open ground, breaks up and is
 *       gone;</li>
 *   <li>later a thicker layer or a single block of rock lying on soil at the edge turns to coarse dirt, and coarse dirt
 *       next to grass loosens to dirt, so vanilla grass spreads over it;</li>
 *   <li>a thick flow keeps its rock, and after longer its top takes a speckle of moss and tuff.</li>
 * </ol>
 * Each stage is a number of whole in-game days since the flow set; the column's neighbours decide the edge.
 */
public final class WeatherRule {

    private WeatherRule() {}

    /** Eighths a basalt layer may hold and still count as thin: it breaks up first. */
    public static final int THIN_EIGHTHS = 2;
    /** Share of rock tops that take moss once the flow is old enough. */
    public static final double MOSS_SHARE = 0.06;
    /** Share of rock tops that take tuff (the next slice of the hash after moss). */
    public static final double TUFF_SHARE = 0.04;
    /** Share of columns turned to soil that grow a plant. */
    public static final double PLANT_SHARE = 0.05;

    /** What lies on top of a column, for the rule. */
    public enum Top { THIN_LAYER, LAYER, ROCK, COARSE, OTHER }

    /** What the weather does to the column. */
    public enum Act {
        /** Nothing yet. */
        NONE,
        /** The thin basalt layer is gone; the soil under it shows. */
        REMOVE_LAYER,
        /** The basalt layer is gone and the soil under it turns to coarse dirt. */
        LAYER_TO_SOIL,
        /** The block of rock turns to coarse dirt. */
        ROCK_TO_SOIL,
        /** Coarse dirt loosens to dirt, for grass to spread over. */
        LOOSEN,
        /** The rock top turns to moss. */
        MOSS,
        /** The rock top turns to tuff. */
        TUFF
    }

    /** The stage lengths, in whole in-game days since the flow set. */
    public record Stages(int breakDays, int soilDays, int mossDays) {}

    /** Days past the last of its stages after which a flow is forgotten. */
    public static final int KEEP_DAYS = 60;

    /** Whether a flow that set {@code age} days ago has nothing more to come: every stage begun, and {@link #KEEP_DAYS} gone. */
    public static boolean forgotten(long age, Stages st) {
        return age > (long) Math.max(st.breakDays(), Math.max(st.soilDays(), st.mossDays())) + KEEP_DAYS;
    }

    /** The top's kind from a basalt layer's eighths (8 is a full block: rock). */
    public static Top layerTop(int eighths) {
        if (eighths <= 0) return Top.OTHER;
        if (eighths <= THIN_EIGHTHS) return Top.THIN_LAYER;
        return eighths < 8 ? Top.LAYER : Top.ROCK;
    }

    /**
     * What happens to a column now.
     *
     * @param age       whole days since the flow set
     * @param top       what lies on top
     * @param belowGround whether the block under the top is natural ground, not the flow's rock (a thin layer on it
     *                    breaks up)
     * @param belowSoil whether the block under the top is soil (the flow is that one block or layer thick)
     * @param edgeOpen  whether a neighbour column's top is natural ground, not the flow's rock: the edge the front
     *                  moves in from
     * @param grassNear whether a neighbour column's top is grass
     * @param hash      a value in [0, 1) fixed for the column
     */
    public static Act step(int age, Top top, boolean belowGround, boolean belowSoil, boolean edgeOpen, boolean grassNear,
            double hash,
            Stages st) {
        switch (top) {
            case THIN_LAYER:
                return age >= st.breakDays() && belowGround && edgeOpen ? Act.REMOVE_LAYER : Act.NONE;
            case LAYER:
                return age >= st.soilDays() && belowSoil && edgeOpen ? Act.LAYER_TO_SOIL : Act.NONE;
            case ROCK:
                if (age >= st.soilDays() && belowSoil && edgeOpen) return Act.ROCK_TO_SOIL;
                if (age >= st.mossDays()) {
                    if (hash < MOSS_SHARE) return Act.MOSS;
                    if (hash < MOSS_SHARE + TUFF_SHARE) return Act.TUFF;
                }
                return Act.NONE;
            case COARSE:
                return age >= st.soilDays() && grassNear ? Act.LOOSEN : Act.NONE;
            default:
                return Act.NONE;
        }
    }

    /** Whether the front moves in a ring: the acts that make new open soil for the next column in. */
    public static boolean opensSoil(Act a) {
        return a == Act.REMOVE_LAYER || a == Act.LAYER_TO_SOIL || a == Act.ROCK_TO_SOIL;
    }

    /**
     * How many rings the front moves in on this pass: one a day since the last pass, counted only from the day thin
     * layers may break, and at most {@code most} (a chunk that stayed unloaded long catches up in steps).
     */
    public static int rings(long today, long lastPass, long setDay, int breakDays, int most) {
        long from = Math.max(lastPass, setDay + breakDays - 1L);
        long n = today - from;
        if (n <= 0) return 0;
        return (int) Math.min(most, n);
    }

    /** A value in [0, 1) fixed for a column and a salt. */
    public static double hash(int x, int z, long salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
