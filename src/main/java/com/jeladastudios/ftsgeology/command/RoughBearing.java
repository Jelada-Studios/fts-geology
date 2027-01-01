// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

/**
 * Which way and roughly how far, for a player who may ask where something is but not be told its coordinates
 * ({@link PlayerFinding}): one of the eight points of the compass, and the distance rounded the way a person would
 * say it -- to fifty blocks under a thousand, to a hundred under ten thousand, to five hundred beyond.
 *
 * <p>Pure arithmetic, nothing of the game in it, so a unit test can hold it to its word.</p>
 */
public final class RoughBearing {

    private RoughBearing() {}

    /** The eight points, clockwise from north, as they are named in the lang files. */
    public static final String[] POINTS = {"north", "north_east", "east", "south_east", "south", "south_west", "west",
            "north_west"};

    /** The sixteen points, clockwise from north: for a place far off, where an eighth of the round is too wide to steer by. */
    private static final String[] FINE = {"north", "north_north_east", "north_east", "east_north_east", "east", "east_south_east",
            "south_east", "south_south_east", "south", "south_south_west", "south_west", "west_south_west", "west",
            "west_north_west", "north_west", "north_north_west"};

    /** As {@link #pointName}, of the sixteen points: never more than 11.25 degrees off. */
    public static String fineName(int dx, int dz) {
        if (dx == 0 && dz == 0) return FINE[0];
        return FINE[(int) Math.floor(Math.toDegrees(Math.atan2(dx, -dz)) / 22.5 + 16.5) % 16];
    }

    /** Closer than this, in blocks, the answer is only that it is close by: no direction worth the name. */
    public static final int NEAR = 50;

    /**
     * The point of the compass a place lies on, seen from where the player stands: 0 north, 1 north-east, on round to
     * 7 north-west. North is towards negative Z and east towards positive X, as the game's own compass and the F3
     * screen have them. A place straight on a boundary between two points (22.5 degrees off one) goes to the next one
     * clockwise.
     */
    public static int point(int dx, int dz) {
        if (dx == 0 && dz == 0) return 0;
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        if (bearing < 0) bearing += 360.0;
        return (int) Math.floor((bearing + 22.5) / 45.0) % 8;
    }

    /** The name of that point, for the lang key {@code command.fts_geology.compass.<name>}. */
    public static String pointName(int dx, int dz) {
        return POINTS[point(dx, dz)];
    }

    /**
     * A distance as a person would say it: to the nearest 50 blocks under 1000, the nearest 100 under 10000, the
     * nearest 500 beyond; never less than {@link #NEAR}. Negative distances are taken as their size.
     */
    public static int rounded(int distance) {
        int d = Math.abs(distance);
        int step = d < 1000 ? 50 : d < 10000 ? 100 : 500;
        return Math.max(NEAR, (int) Math.round(d / (double) step) * step);
    }

    /** Whether a distance is short enough that the answer is only "close by". */
    public static boolean near(int distance) {
        return Math.abs(distance) < NEAR;
    }
}
