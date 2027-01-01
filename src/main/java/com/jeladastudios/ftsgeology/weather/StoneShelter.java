// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.weather;

/**
 * A house of volcanic stone, as Tough As Nails would feel it ({@code compat.ToughAsNailsTemperature}): whether the
 * player stands in a room closed by walls and a roof, and how much of those walls and roof is volcanic stone. Pure
 * arithmetic over a grid of cells, so it can be tested without a world.
 *
 * <p>Why volcanic stone. Tuff and pumice are full of pores and keep heat in or out: measured conductivity is about
 * 0.1 to 0.3 W/(m K) for pumice, 0.5 to 1.2 for tuff and about 0.6 for a light Roman concrete of pumice, against 0.6
 * to 1.0 for fired brick. The tuff cave houses of Cappadocia stay at about 13 to 15 C the whole year round; Naples and
 * Pompeii were built of tufo, and the Pantheon's dome is pumice concrete. Basalt and rhyolite are dense (1.7 to 3 W/(m
 * K)) but heavy, and thick walls of them smooth out the day and the night and the season: the black basalt houses of
 * the Hauran, the Canaries and the Azores. Tough As Nails keeps only five coarse levels, so keeping warmth out through
 * the pores and smoothing it through the mass come to the same one step. Wood insulates better than basalt but has
 * no mass; the tag is about living on volcanic ground, not a ranking of conductivity, and a pack may add planks or
 * andesite to it.</p>
 *
 * <p>The look round. From the feet block F and the head block above it each cell reads as {@link #OPEN}, {@link #WALL}
 * (closes, not volcanic) or {@link #STONE} (closes, and in the tag). First the roof: a centre ray from the head cell
 * up to {@code reach + 1} blocks above the feet, and four side rays one block out from the head on each straight
 * side. A side ray whose own first cell closes is a wall beside the player and is not counted at all. Then the walls:
 * eight directions, four straight and four diagonal, each at the feet and at the head, sixteen rays. A straight ray
 * goes out {@code reach} blocks; a diagonal one {@code reach / sqrt 2} steps, and before each step it looks at the two
 * cells beside the corner, so that it cannot slip out through two blocks that only touch at an edge: if both close it
 * is a hit, stone only if both are stone. The first closing cell of a ray is its hit; a ray that runs out of reach is
 * a gap.</p>
 *
 * <p>The verdict. The room is closed when the centre roof ray hits, at most {@link #ROOF_GAPS} of the counted side
 * roof rays escape (a chimney, a skylight) and at most {@link #WALL_GAPS} of the sixteen wall rays escape (one open
 * door, at the feet and at the head, or one window). Its share of stone is the stone hits over all the hits, roof and
 * walls weighed alike. A room 5 by 5 inside with the player in the middle counts 21 hits: all tuff, 21 of 21, eases;
 * tuff walls and a plank roof, 16 of 21 (0.76), eases; plank walls and a tuff roof, 5 of 21 (0.24), does not. A capped
 * shaft of tuff one block wide counts one roof ray and sixteen walls and eases; Tough As Nails' own caves under
 * y 50 are milder still.</p>
 *
 * <p>Fences are not full blocks and read as open, so a pen of fences with a closed gate is not a room; that is meant.</p>
 *
 * <p>The small sums of the volcanic winter as Tough As Nails feels it are here too ({@link #winterSteps},
 * {@link #colder}, {@link #deep}): it comes before the house, so a house of tuff with a fire carries its people through
 * a winter.</p>
 */
public final class StoneShelter {

    private StoneShelter() {}

    /** A cell that lets the air through. */
    public static final int OPEN = 0;
    /** A cell that closes the room but is not volcanic stone. */
    public static final int WALL = 1;
    /** A cell that closes the room and is volcanic stone. */
    public static final int STONE = 2;

    /** Tough As Nails' temperature levels, by their order in its enum. */
    public static final int ICY = 0, COLD = 1, NEUTRAL = 2, WARM = 3, HOT = 4;

    /** Wall rays that may escape in a closed room: one open door, its feet and head cells. */
    static final int WALL_GAPS = 2;
    /** Side roof rays that may escape in a closed room: a chimney or a skylight. */
    static final int ROOF_GAPS = 1;

    /** The eight directions of the wall rays: four straight, then four diagonal. */
    static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    /** The columns of the roof rays: the centre first, then the four straight sides. */
    static final int[][] ROOF = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** The level names Tough As Nails' enum must have, in this order, for the ordinals above to hold. */
    static final String[] LEVELS = {"ICY", "COLD", "NEUTRAL", "WARM", "HOT"};

    /** What a cell is, relative to the feet block: {@link #OPEN}, {@link #WALL} or {@link #STONE}. */
    @FunctionalInterface
    public interface Cells {
        int at(int dx, int dy, int dz);
    }

    /**
     * What a look round found: the roof rays counted and how many of them hit, whether the centre one did, the wall
     * rays and how many hit, and how many hits were stone. After a look stopped early it holds only what was read,
     * and {@link #enclosed()} is false.
     */
    public record Tally(int roofRays, int roofClosed, boolean centreRoof, int wallRays, int wallClosed, int stone) {

        /** All the hits, roof and walls. */
        public int closed() {
            return roofClosed + wallClosed;
        }

        /** Whether the room is closed: a roof overhead, nearly all the side roof rays and walls hit. */
        public boolean enclosed() {
            // With the centre hit, roofRays - roofClosed is the side gaps alone.
            return centreRoof && roofRays - roofClosed <= ROOF_GAPS && wallRays - wallClosed <= WALL_GAPS;
        }

        /** The share of the hits that are volcanic stone, 0 to 1; 0 with no hits. */
        public double share() {
            return closed() == 0 ? 0 : stone / (double) closed();
        }

        /** Whether the room is closed and at least {@code need} of it is stone. */
        public boolean eases(double need) {
            return enclosed() && share() >= need;
        }
    }

    private static boolean closes(int cell) {
        return cell != OPEN;
    }

    /**
     * The look round (see the class notes). With {@code full} false it stops as soon as the room can no longer be
     * closed: the centre roof ray escapes, a second side roof ray escapes, or a third wall ray does. Under the open sky
     * that is one ray, {@code reach + 1} cells. With {@code full} true every ray is followed, for the command.
     */
    public static Tally look(Cells cells, int reach, boolean full) {
        int roofRays = 0, roofClosed = 0, wallRays = 0, wallClosed = 0, stone = 0;
        boolean centre = false;
        for (int r = 0; r < ROOF.length; r++) {
            int cx = ROOF[r][0], cz = ROOF[r][1];
            int first = cells.at(cx, 1, cz);
            int hit = OPEN;
            if (closes(first)) {
                // A wall beside the head is no roof ray at all; over the head it is a crawl space's roof.
                if (r != 0) continue;
                hit = first;
            } else {
                for (int dy = 2; dy <= reach + 1; dy++) {
                    int c = cells.at(cx, dy, cz);
                    if (closes(c)) {
                        hit = c;
                        break;
                    }
                }
            }
            roofRays++;
            if (closes(hit)) {
                roofClosed++;
                if (hit == STONE) stone++;
                if (r == 0) centre = true;
            } else if (!full && (r == 0 || roofRays - roofClosed > ROOF_GAPS)) {
                // Past the centre (which hit, or the look stopped there) the misses are side gaps alone.
                return new Tally(roofRays, roofClosed, centre, wallRays, wallClosed, stone);
            }
        }
        int diagonal = diagonalReach(reach);
        for (int[] d : AROUND) {
            boolean straight = d[0] == 0 || d[1] == 0;
            for (int dy = 0; dy <= 1; dy++) {
                int hit = OPEN;
                if (straight) {
                    for (int k = 1; k <= reach; k++) {
                        int c = cells.at(d[0] * k, dy, d[1] * k);
                        if (closes(c)) {
                            hit = c;
                            break;
                        }
                    }
                } else {
                    int px = 0, pz = 0;
                    for (int k = 1; k <= diagonal; k++) {
                        int a = cells.at(px + d[0], dy, pz), b = cells.at(px, dy, pz + d[1]);
                        if (closes(a) && closes(b)) {
                            hit = a == STONE && b == STONE ? STONE : WALL;
                            break;
                        }
                        px += d[0];
                        pz += d[1];
                        int c = cells.at(px, dy, pz);
                        if (closes(c)) {
                            hit = c;
                            break;
                        }
                    }
                }
                wallRays++;
                if (closes(hit)) {
                    wallClosed++;
                    if (hit == STONE) stone++;
                } else if (!full && wallRays - wallClosed > WALL_GAPS) {
                    return new Tally(roofRays, roofClosed, centre, wallRays, wallClosed, stone);
                }
            }
        }
        return new Tally(roofRays, roofClosed, centre, wallRays, wallClosed, stone);
    }

    /** How many steps a diagonal wall ray takes for a reach: {@code reach / sqrt 2}, rounded, at least 1. */
    public static int diagonalReach(int reach) {
        return Math.max(1, (int) Math.round(reach / Math.sqrt(2)));
    }

    /** One step toward neutral: icy to cold, cold to neutral, hot to warm, warm to neutral; neutral stays. */
    public static int towardNeutral(int level) {
        if (level < NEUTRAL) return level + 1;
        if (level > NEUTRAL) return level - 1;
        return NEUTRAL;
    }

    /** The most steps colder a volcanic winter makes Tough As Nails' level. */
    public static final int WINTER_STEPS_MOST = 2;

    /** A level some steps colder, icy at the coldest: neutral two steps colder is icy, cold one step colder is icy. */
    public static int colder(int level, int steps) {
        return Math.max(ICY, level - Math.max(0, steps));
    }

    /**
     * How many steps colder a volcanic winter makes Tough As Nails' level: one for every {@code stepDegrees} of its
     * cold, degrees C, at most {@link #WINTER_STEPS_MOST}. Tough As Nails' cold band is 0.30 of the biome temperature
     * wide, about 7.5 C at the world's 25 C to the unit, so a step of about 7 C is one band. With the winter set to 18 C
     * at the caldera that is one step within some 20 km of it and two within some 5 km, and none in the far world (2.5
     * C). Nothing for a cold that is not a number above 0, or a step that is not above 0.
     */
    public static int winterSteps(double cooling, double stepDegrees) {
        if (!(cooling > 0) || !(stepDegrees > 0)) return 0;
        double steps = Math.floor(cooling / stepDegrees);
        return steps >= WINTER_STEPS_MOST ? WINTER_STEPS_MOST : (int) Math.max(0, steps);
    }

    /**
     * Whether a place is deep under the ground, where Tough As Nails' own seasons are not felt and the volcanic winter
     * is not either: at or below its environmental modifier altitude and more than one block under the top of the
     * ground there ({@code surface}, the first block above the motion-blocking heightmap). The same rule as its own.
     */
    public static boolean deep(int y, int altitude, int surface) {
        return y <= altitude && y < surface - 1;
    }

    /**
     * The shelter's state after one more look, so that a player standing in a doorway does not start Tough As Nails'
     * change delay over and over: 0 off, 1 on, 2 on with its one grace look used. A good look turns it on; a bad one
     * uses the grace first and only then turns it off. The player counts as sheltered while it is not 0.
     */
    public static int next(int state, boolean ok) {
        if (ok) return 1;
        return state == 1 ? 2 : 0;
    }

    /** Whether Tough As Nails' level names are exactly icy, cold, neutral, warm and hot, in that order. */
    public static boolean levelsAsExpected(String[] names) {
        if (names == null || names.length != LEVELS.length) return false;
        for (int i = 0; i < LEVELS.length; i++) if (!LEVELS[i].equals(names[i])) return false;
        return true;
    }
}
