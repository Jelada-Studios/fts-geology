// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

/**
 * The arithmetic of a relief world's two climate settings (round 352), kept apart from the game so it can be tested on
 * its own: how big its biome patches are, and how much colder or warmer its climate runs than the noise's own.
 *
 * <p>The size works on where the climate is read, not on what it reads: a world with its biomes twice as big asks the
 * temperature, the humidity and the weirdness noises at half its own distance from the world's middle, so every patch
 * they draw is laid out twice as wide, and a world with them half as big at twice the distance. The continentalness and
 * the erosion are the ground's own and are never moved (ReliefDensity): the coasts keep their beaches and the mountains
 * their mountain biomes, whatever size the rest is drawn at.</p>
 *
 * <p>So the size scales the climate's patches, not the biomes a player sees. In a relief world most biome borders are
 * the ground's: the altitude belts (AltitudeBelts: tree line, snow, peaks), the coasts and beaches, the river channels
 * and the plate roles (GeologyRoles) do not move with it. At seed 12345 the share of biome changes that cross no
 * climate band at all runs from about three quarters among the mountains near spawn to a sixth on the open lowland
 * at -12000,-12000. The biomes as seen therefore change much less than the factor: hardly at all among mountains,
 * most on wide lowland.</p>
 *
 * <p>The offset is added to the temperature noise's value, in the climate's own units: vanilla's five temperature bands
 * lie between -1 and 1 and are about 0.3 to 0.55 wide, so a shift of 0.35 moves a place about one band (the sea some 5
 * to 9 degrees warmer or colder, as AltitudeBelts reads the parameter), and the belts, the snow line and the seasons
 * read the same shifted value as the biomes.</p>
 */
public final class ClimatePatches {

    private ClimatePatches() {}

    /** Today's size and offset: a world with these is drawn exactly as before the settings existed. */
    public static final double SIZE_DEFAULT = 1.0, OFFSET_DEFAULT = 0.0;
    /** The range the size is held to: a quarter of today's patches to four times them. */
    public static final double SIZE_MIN = 0.25, SIZE_MAX = 4.0;
    /** The range the offset is held to, in the climate's units: a little under three bands either way. */
    public static final double OFFSET_MIN = -1.0, OFFSET_MAX = 1.0;

    /** A size held to its range; a value that is not a number is today's. */
    public static double size(double s) {
        if (Double.isNaN(s)) return SIZE_DEFAULT;
        return Math.max(SIZE_MIN, Math.min(SIZE_MAX, s));
    }

    /** An offset held to its range; a value that is not a number is today's. */
    public static double offset(double o) {
        if (Double.isNaN(o)) return OFFSET_DEFAULT;
        return Math.max(OFFSET_MIN, Math.min(OFFSET_MAX, o));
    }

    /** Whether a size draws the patches as they are today: then the climate is read where it always was. */
    public static boolean sameSize(double size) {
        return size == SIZE_DEFAULT;
    }

    /** Whether a size and an offset leave the climate exactly as it is today. */
    public static boolean today(double size, double offset) {
        return sameSize(size) && offset == OFFSET_DEFAULT;
    }

    /**
     * The block the climate is read at for a block at {@code b} along one axis, in a world whose patches are
     * {@code size} times today's: {@code b / size}, rounded down, so a world with them twice as big reads the same
     * climate over two blocks where today's read it over one. The block itself at today's size.
     */
    public static int at(int b, double size) {
        if (sameSize(size)) return b;
        return (int) Math.floor(b / size);
    }
}
