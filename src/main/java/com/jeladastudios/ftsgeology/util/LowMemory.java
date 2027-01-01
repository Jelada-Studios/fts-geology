// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

/**
 * Whether the game was started with too little memory for the mod's worlds. With about a gigabyte and a half the game's
 * own light engine runs out while it works on a chunk and does not work again until the game is restarted: chunks stop
 * coming and the world cannot be closed. Nothing in the game says why, so the mod says it beforehand (see JoinNotices).
 *
 * <p>Three gigabytes is enough. Java may report a little less than it was given: some collectors leave out one of the
 * two spaces they copy between, a thirtieth to a ninth of the whole, so the line is drawn that much lower.</p>
 */
public final class LowMemory {

    private LowMemory() {}

    /** The least a game is well served with, in MB. */
    static final int ENOUGH_MB = 3072;
    /** What Java may leave out of what it reports, as a share of what it was given. */
    private static final double UNREPORTED = 0.12;

    /** The most memory this game may take, in MB, as Java reports it. */
    public static int givenMb() {
        return (int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() >> 20);
    }

    /** Whether so much, as Java reports it, is less than the game should be given. */
    public static boolean tooLittle(int reportedMb) {
        return reportedMb < ENOUGH_MB * (1 - UNREPORTED);
    }
}
