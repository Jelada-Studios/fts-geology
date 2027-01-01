// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

/**
 * The one house every automatic experiment builds ({@link ExperimentRun}), and the ground patch under it, cell by cell,
 * so that the houses of a run differ in nothing but the factor the plan changes ({@link ExperimentPlan.Variant}). Pure:
 * it says what kind of block belongs in a cell; the run turns kinds into blocks.
 *
 * <p>Cells are given from the house's middle column ({@code dx}, {@code dz}, -7 to 7) and from the top of the ground
 * patch ({@code dy} 0, the block the floor stands on). The house is {@link #WIDTH} by {@link #WIDTH} and
 * {@link #HEIGHT} high: a floor at {@code dy} 1, walls from 2 to 5 with a door on the south side and a window in each of
 * the other three, a flat roof at 6. Concrete: grey concrete throughout. Wood: oak planks, with oak log corner posts.
 * Every variant has the same {@link #BLOCKS} blocks in the same places.</p>
 *
 * <p>The ground patch reaches {@link #PATCH} blocks either way from the middle (three past the walls) and {@link #SOIL}
 * layers down from {@code dy} 0, on a stone bed at {@code dy} -10. Firm ground is stone all through. Liquefiable ground
 * is sand, with a pocket of water two blocks down every four blocks (mud over each pocket, as sand would fall into the
 * water), so every column of the house has water within the reach the liquefaction asks for ({@link Liquefaction}: loose
 * ground three of the top six blocks, water within about three blocks across and two down), and the middle column, where
 * the shaking reads a chunk's ground ({@code SiteResponse}), is plain sand ten blocks deep. Under the house a pocket lies
 * under the footing (mud right under its lowest block, the water under the mud), so no column of the footing stands
 * on water. A footing is grey concrete under the whole floor, its depth in blocks from {@code dy} 0 down: all of it
 * under the floor, so the shaking and the house record read it as that many blocks on both grounds ({@link FootingRule};
 * the floor itself is never footing). Isolators are four of the mod's seismic isolators in the top layer of the ground
 * under the floor, two blocks in from the corners, so their patches ({@link Isolation#REACH}) cover every column of the
 * house; under each the footing runs one block deeper, so it still counts the plan's depth (an isolator is never
 * footing). Over the patch the air is cleared to {@code dy}
 * {@link #CLEAR_TOP}. Outside the patch (the region's outer ring) nothing is changed.</p>
 */
public final class HouseTemplate {

    private HouseTemplate() {}

    /** What goes in a cell. {@link #KEEP}: left as the world has it. */
    public enum Kind { KEEP, AIR, STONE, SAND, MUD, WATER, FOOTING, ISOLATOR, FLOOR, WALL, CORNER, ROOF }

    /** The house's width and height, blocks; its half width. */
    public static final int WIDTH = 7, HEIGHT = 6, HALF = 3;
    /** How far the ground patch reaches from the middle, and how many layers of soil it has over its stone bed. */
    public static final int PATCH = 6, SOIL = 10;
    /** How far the restored region reaches from the middle, and its lowest and highest layer. */
    public static final int REGION = 7, REGION_BOTTOM = -SOIL - 1, REGION_TOP = 11;
    /** The highest layer the air is cleared to over the patch. */
    public static final int CLEAR_TOP = 10;
    /** The blocks of the house itself (floor, walls, roof), the same in every variant. */
    public static final int BLOCKS = 189;
    /** Where the water pockets of liquefiable ground lie, across and along: never under the middle column. */
    private static final int[] POCKETS = {-5, -1, 3};
    /** How far in from the house's middle the isolators stand, across and along. */
    public static final int ISOLATOR_AT = 2;

    /** Whether a cell is the house's own: floor, walls or roof, in its box ({@code dy} 1 to {@link #HEIGHT}). */
    public static boolean house(Kind k) {
        return k == Kind.FLOOR || k == Kind.WALL || k == Kind.CORNER || k == Kind.ROOF;
    }

    /** Whether a cell is counted as built by a player: the house, its footing and its isolators. */
    public static boolean built(Kind k) {
        return house(k) || k == Kind.FOOTING || k == Kind.ISOLATOR;
    }

    private static boolean pocket(int d) {
        for (int p : POCKETS) if (p == d) return true;
        return false;
    }

    /** What goes in a cell for a variant. */
    public static Kind kind(ExperimentPlan.Variant v, int dx, int dy, int dz) {
        int ax = Math.abs(dx), az = Math.abs(dz);
        if (ax > PATCH || az > PATCH || dy < -SOIL || dy > CLEAR_TOP) return Kind.KEEP;
        boolean inside = ax <= HALF && az <= HALF;
        if (dy == -SOIL) return Kind.STONE;
        if (dy <= 0) {
            boolean isolator = v.isolator() && ax == ISOLATOR_AT && az == ISOLATOR_AT;
            if (dy == 0 && isolator) return Kind.ISOLATOR;
            // The footing's lowest block: under an isolator, which takes the top layer, it runs one block deeper.
            int bottom = isolator ? -v.footing() : 1 - v.footing();
            if (inside && v.footing() > 0 && dy >= bottom) return Kind.FOOTING;
            if (v.soil() == ExperimentPlan.Soil.FIRM) return Kind.STONE;
            if (pocket(dx) && pocket(dz)) {
                // Under the house a pocket lies under the footing, never in it or right under its blocks with no mud.
                int mud = inside ? -Math.max(1, v.footing()) : -1;
                if (dy == mud - 1) return Kind.WATER;
                if (dy == mud) return Kind.MUD;
            }
            return Kind.SAND;
        }
        if (!inside || dy > HEIGHT) return Kind.AIR;
        if (dy == 1) return Kind.FLOOR;
        if (dy == HEIGHT) return Kind.ROOF;
        boolean edgeX = ax == HALF, edgeZ = az == HALF;
        if (!edgeX && !edgeZ) return Kind.AIR;
        // The door, on the south side, two high; a window in the middle of each other side.
        if (dz == HALF && dx == 0 && (dy == 2 || dy == 3)) return Kind.AIR;
        if (dy == 3 && ((dz == -HALF && dx == 0) || (ax == HALF && dz == 0))) return Kind.AIR;
        return edgeX && edgeZ ? Kind.CORNER : Kind.WALL;
    }
}
