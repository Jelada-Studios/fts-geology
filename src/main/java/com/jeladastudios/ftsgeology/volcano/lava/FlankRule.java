// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.VolcanoType;

/**
 * The rules of a flank eruption (round 418, the owner's J3), with nothing of the game in it, so that the tests can ask
 * it: how often a volcano's lava breaks out of a crack low on its side instead of rising in its crater, on which
 * volcanoes there is room for it, how far down it opens, and how its row of fountains runs its course.
 *
 * <p>A shield's magma stands in a wide, weak mountain and finds its way out through the flanks about as often as
 * through the top: Kilauea's rift eruptions, Mauna Loa's of 1984, Etna's many on its lower slopes. A stratovolcano's
 * conduit is the easier way and its flanks open seldom. On both the eruption starts as a curtain of fountains along a
 * crack that points down the slope, and within hours only one or two vents of it are left, which build a rampart of
 * cinders open on the downhill side, where the lava leaves (recalled; no paper read this round).</p>
 */
public final class FlankRule {

    private FlankRule() {}

    /** A stratovolcano's flank eruptions against a shield's: a fifth as often, a tenth of them at the usual half. */
    public static final double STRATO_SHARE = 0.2;
    /** The least a mountain must stand over its foot, and its flank reach out from the crater, for there to be room. */
    public static final int LEAST_HEIGHT = 14, LEAST_WIDTH = 44;
    /** How far down the mountain the crack opens, as a share of the way from its top to its foot. */
    public static final double LEAST_DOWN = 0.35, MOST_DOWN = 0.75;
    /** The fewest and the most fountains of the row, and the blocks between two of them on a small flank and a wide one. */
    public static final int FEWEST = 3, MOST = 6, SPACE_LEAST = 4, SPACE_MOST = 7;
    /** Ticks between two vents of the row opening, the crack unzipping up the slope from its lowest. */
    public static final int UNZIP = 60;
    /** The shares of the eruption at which the row begins to close and at which one vent is left. */
    public static final double CLOSES_FROM = 0.2, ONE_FROM = 0.42;
    /** The share of the eruption over which the lone vent heaps its cone up. */
    public static final double CONE_FROM = 0.3;
    /** How far out a cone's flank runs for each block it stands, and the radius of its open mouth. */
    public static final double CONE_RUN = 1.5, MOUTH = 2.2;
    /** Half the opening a cone keeps on its downhill side, radians: the way its lava leaves. */
    public static final double BREACH = 0.6;

    /** The share of a volcano's eruptions that open on its flank, {@code share} the setting for a shield (0 none, 1 all). */
    public static double chance(VolcanoType type, double share) {
        if (type == null || !(share > 0)) return 0.0;
        double s = Math.min(1.0, share);
        return switch (type) {
            case SHIELD -> s;
            case STRATOVOLCANO -> s * STRATO_SHARE;
            // A caldera's floor and a fissure have no flank to open.
            default -> 0.0;
        };
    }

    /** Whether a volcano has a flank wide and high enough: {@code height} over its foot, {@code width} from crater to foot. */
    public static boolean roomy(VolcanoType type, double height, double width) {
        return (type == VolcanoType.SHIELD || type == VolcanoType.STRATOVOLCANO) && height >= LEAST_HEIGHT && width >= LEAST_WIDTH;
    }

    /** How far down the way a column at height {@code y} is, 0 at the top and 1 at the foot. */
    public static double down(double y, double topY, double footY) {
        return topY <= footY ? 0.0 : (topY - y) / (topY - footY);
    }

    /**
     * How far out from the crater's edge, as a share of the way to the foot, a flank stands this far down: a shield's
     * is near straight, a stratovolcano's steep at the top and flat at its foot (the builder's own profiles).
     */
    public static double outAt(VolcanoType type, double down) {
        double d = Math.max(0.0, Math.min(1.0, down));
        return type == VolcanoType.STRATOVOLCANO ? 1.0 - Math.pow(1.0 - d, 1.0 / 1.8) : d;
    }

    /** The fountains of a row on a flank this wide. */
    public static int vents(double width, double roll) {
        double most = FEWEST + (MOST - FEWEST) * Math.max(0.0, Math.min(1.0, (width - LEAST_WIDTH) / 120.0));
        return (int) Math.max(FEWEST, Math.min(MOST, Math.round(FEWEST + (most - FEWEST) * (0.5 + 0.5 * roll))));
    }

    /** The blocks between two fountains of a row on a flank this wide. */
    public static int spacing(double width) {
        return (int) Math.round(SPACE_LEAST + (SPACE_MOST - SPACE_LEAST)
                * Math.max(0.0, Math.min(1.0, (width - LEAST_WIDTH) / 120.0)));
    }

    /**
     * How many of {@code n} vents are open {@code at} ticks into an eruption of {@code of} ticks: the crack unzips up
     * the slope, plays whole for a while, then closes from its upper end until its lowest vent is left alone.
     */
    public static int open(int n, long at, long of) {
        if (n <= 1) return n;
        double done = of <= 0 ? 1.0 : at / (double) of;
        int unzipped = (int) Math.min(n, 1 + Math.max(0L, at) / UNZIP);
        if (done >= ONE_FROM) return 1;
        if (done <= CLOSES_FROM) return unzipped;
        int left = 1 + (int) Math.ceil((n - 1) * (ONE_FROM - done) / (ONE_FROM - CLOSES_FROM));
        return Math.max(1, Math.min(unzipped, Math.min(n, left)));
    }

    /**
     * How high the fountain of vent {@code i} of {@code open} plays, blocks: lower while the gas is shared out over the
     * row than from the one vent left, and dying down over the eruption's last tenth.
     */
    public static double fountain(int magnitude, int i, int open, double done) {
        double full = 11.0 + 9.0 * Math.max(0.0, Math.min(1.0, magnitude / 25.0));
        double shared = open <= 1 ? 1.0 : 0.5 + 0.12 * ((i * 7 + 3) % 4);
        double dying = done < 0.9 ? 1.0 : Math.max(0.25, 1.0 - 7.5 * (done - 0.9));
        return full * shared * dying;
    }

    /** How high the cone at the vent stands when the eruption is over, blocks. */
    public static double coneHeight(int magnitude) {
        return 3.0 + 3.0 * Math.max(0.0, Math.min(1.0, magnitude / 28.0));
    }

    /** How high the cone stands now, {@code done} of the eruption gone by: fast at first and slower as it widens. */
    public static double coneNow(double full, double done) {
        if (done <= CONE_FROM) return 0.0;
        return full * Math.sqrt(Math.min(1.0, (done - CONE_FROM) / (0.97 - CONE_FROM)));
    }

    /**
     * How high the cone's surface stands over its vent {@code dx, dz} blocks from it, for a cone {@code height} blocks
     * high whose lava leaves by the bearing {@code way} (radians); 0 or less where it has none: in its mouth, past its
     * foot, and in the gap on the downhill side.
     */
    public static double coneAt(double dx, double dz, double height, double way) {
        double d = Math.hypot(dx, dz);
        if (d < MOUTH || height <= 0) return 0.0;
        double off = Math.abs(Math.IEEEremainder(Math.atan2(dz, dx) - way, 2.0 * Math.PI));
        if (off < BREACH) return 0.0;
        // The lip rises over a block from the mouth, and is lower beside the gap than on the uphill side.
        double lip = height * (0.7 + 0.3 * Math.min(1.0, (off - BREACH) / 1.2));
        return lip - Math.max(0.0, d - MOUTH - 1.0) / CONE_RUN;
    }

    /** How far the crater's lake sinks while the lava runs out below it, blocks. */
    public static int sink(double done, boolean over) {
        if (over) return 0;
        return done < 0.04 ? 0 : done < 0.3 ? 1 : 2;
    }

    /**
     * What a flank eruption pours. A shield's is the flow it would have sent over its rim. A stratovolcano's crater
     * eruptions pour next to nothing outside the crater (a dome, a lake); one that breaks out lower down drains the
     * conduit as a flow of common basalt, some 5 to 14 m3/s for four to six game minutes, as Etna's flank eruptions do.
     */
    public static EruptionLava.Plan plan(VolcanoType type, int magnitude, long seed) {
        if (type == VolcanoType.SHIELD) {
            return EruptionLava.plan(type, magnitude, com.jeladastudios.ftsgeology.volcano.EruptionStyle.HAWAIIAN, seed);
        }
        double m = Math.max(0.0, Math.min(1.0, (magnitude - 4) / 36.0));
        double middle = 5.0 + 9.0 * m;
        double q = middle * Math.exp(0.35 * EruptionLava.normal(EruptionLava.unit(seed, 2), EruptionLava.unit(seed, 3)));
        q = Math.max(0.5 * middle, Math.min(2.0 * middle, q));
        return new EruptionLava.Plan(EruptionLava.Kind.NORMAL, q, 4.0 + 2.0 * EruptionLava.unit(seed, 4), EruptionLava.Crater.FLOW);
    }
}
