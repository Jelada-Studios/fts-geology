// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The plain geometry of the lava sheet over stepped ground, with nothing of the game in it, so that it can be tested on
 * its own (round 306, client-smooth design section 3.3, layers 1 and 3).
 *
 * <p>On a volcano's flank the ground goes down in whole blocks, a step every block or two, and a thin flow lies on it as
 * a staircase. Averaging every corner over the four columns round it, as the first mesh did, tilted each quad across a
 * step: the surface broke into slanted slivers, cut through the corners of the steps, and showed the ground between.
 * The game's own fluids never average across a level: a corner takes the mean only of the fluid on its own level. So
 * here: a corner of a column is the mean of the columns meeting there whose surfaces lie within {@link #STEP} of the
 * column's own, and where two sheets meet at different heights a wall of lava closes the step between them, from the
 * higher sheet's surface down to the lower one's, but no further down than the higher sheet's own ground: the riser of
 * the step under that is the ground's, and shows as the blocks are (round 355; the wall used to coat every riser of a
 * staircase in lava). Since round 385 a riser between two treads of the same flow is coated after all, down to the
 * lower sheet ({@link #coats}), unless it stands over a drop; the margin's risers stay bare. Where a sheet ends against ground or open air, its side is a face of lava down to its own ground,
 * so that its edge shows lava and never the side of a block. A side over a drop of {@link #DROP} blocks or more is the
 * lip of a step and shows the crust instead. Over flat ground nothing of this changes the picture: the corners are the
 * mean of all four, and the faces at the edge are no higher than the toe.</p>
 *
 * <p>Faces are found on a grid of cells (a pixel, four pixels, or the whole block), with a ring of the neighbour blocks'
 * cells round it, and laid in runs: one quad for each straight run of cell sides along a line.</p>
 */
public final class LavaSheet {

    private LavaSheet() {}

    /** The most two sheets' surfaces may differ, in blocks, and still be averaged at a corner they share. */
    public static final double STEP = 0.5;

    /**
     * The height of a corner of a column whose surface stands at {@code own}: the mean of the surfaces of the columns
     * meeting there ({@code a} to {@code d}, NaN where a column is not in the flow; the column itself is one of them)
     * that lie within {@code step} of its own. {@code own} where none does, as when {@code own} is NaN.
     */
    public static double corner(double own, double a, double b, double c, double d, double step) {
        double sum = 0;
        int n = 0;
        if (near(own, a, step)) { sum += a; n++; }
        if (near(own, b, step)) { sum += b; n++; }
        if (near(own, c, step)) { sum += c; n++; }
        if (near(own, d, step)) { sum += d; n++; }
        return n == 0 ? own : sum / n;
    }

    private static boolean near(double own, double x, double step) {
        return !Double.isNaN(x) && Math.abs(x - own) <= step;
    }

    /** A face along a cell side whose neighbour cell holds no lava: the sheet's own side, down to its ground. */
    public static final int OPEN = 0;
    /** A face along the block's border where the neighbour block's cell holds lava too: the wall of a step, if any. */
    public static final int SHARED = 1;
    /** The sides of a cell a face may stand on: west (-x), east (+x), north (-z), south (+z). */
    public static final int WEST = 0, EAST = 1, NORTH = 2, SOUTH = 3;

    /** The index in a grid of {@code n} cells a side, ring included, of cell {@code (c, r)}; -1 to n. */
    public static int at(int n, int c, int r) {
        return (r + 1) * (n + 2) + c + 1;
    }

    /** The most faces {@link #faces} can give for a grid of {@code n} cells a side. */
    public static int most(int n) {
        return 4 * n * n;
    }

    /**
     * The faces round the set cells of a block, from a grid of {@code n} cells a side and the ring of its neighbours'
     * cells round it ({@link #at}; the four corner cells of the ring are not read). A face stands on the side of a set
     * cell of the block: {@link #OPEN} where the cell beyond is not set, {@link #SHARED} where it is and lies in the
     * neighbour block; none between two set cells of the block. Runs of faces of one kind along one line are one face.
     * Five ints a face into {@code out}: the side, the line (the cell boundary, 0 to n, x for west and east, z for north
     * and south), the first cell along the line, the cell after the last, the kind. How many faces.
     */
    public static int faces(boolean[] grid, int n, int[] out) {
        int count = 0;
        for (int side = 0; side < 4; side++) {
            boolean alongZ = side == WEST || side == EAST;
            int dc = side == WEST ? -1 : side == EAST ? 1 : 0, dr = side == NORTH ? -1 : side == SOUTH ? 1 : 0;
            for (int line = 0; line < n; line++) {
                int runKind = -1, runFrom = 0;
                for (int k = 0; k <= n; k++) {
                    int kind = -1;
                    if (k < n) {
                        int c = alongZ ? line : k, r = alongZ ? k : line;
                        if (grid[at(n, c, r)]) {
                            int nc = c + dc, nr = r + dr;
                            boolean border = nc < 0 || nc >= n || nr < 0 || nr >= n;
                            if (!grid[at(n, nc, nr)]) kind = OPEN;
                            else if (border) kind = SHARED;
                        }
                    }
                    if (kind != runKind) {
                        if (runKind >= 0) {
                            int o = 5 * count++;
                            out[o] = side;
                            out[o + 1] = side == EAST || side == SOUTH ? line + 1 : line;
                            out[o + 2] = runFrom;
                            out[o + 3] = k;
                            out[o + 4] = runKind;
                        }
                        runKind = kind;
                        runFrom = k;
                    }
                }
            }
        }
        return count;
    }

    /**
     * Whether a sheet draws the wall of a step to a neighbour sheet along an edge they share, from the heights of its
     * own surface at the edge's two ends ({@code a0}, {@code a1}) and of the neighbour's ({@code b0}, {@code b1}): the
     * higher one draws it, so that each wall is drawn once; where both are as high on the whole, the one given
     * {@code tie}. None where the two meet.
     */
    public static boolean ownsWall(double a0, double a1, double b0, double b1, boolean tie) {
        double d0 = a0 - b0, d1 = a1 - b1;
        if (Math.abs(d0) < 1e-4 && Math.abs(d1) < 1e-4) return false;
        double s = d0 + d1;
        return s > 1e-6 || (s >= -1e-6 && tie);
    }

    /**
     * How deep under a sheet's own ground the ground beyond one of its sides must lie for that side to stand over a
     * drop, in blocks: the sheet's side there is the lip of a step, and is drawn as the crust of the lava at the lip.
     */
    public static final double DROP = 2.0;

    /**
     * The foot of the wall a sheet draws down toward a lower neighbour's sheet (round 355): the neighbour's surface
     * {@code beyond}, but never under the sheet's own {@code ground}. Lava that pours over a step lies on the tread
     * above and gathers at the foot below; the face of the step between the two is the ground's own, and the blocks
     * show it. Drawn down to the lower surface, as before, the wall coated every riser of a staircase in molten lava.
     *
     * <p>A riser left under the sheet's ground no taller than {@link #SLIVER} is coated all the same (round 378): at a
     * crater lake's shore a thin sheet on the shore's ground stood a little over the lake's surface, and the sliver of
     * the shore's dark rock between the two showed as a thin black line along every step of the lake's edge. A real
     * step, a block or more, keeps its bare face. Between the two, a riser of one to two {@link #SLIVER}s, the wall
     * comes down part of the way, less the taller the riser (review of round 378): with a hard cut at half a block a
     * lake rising or falling past it had the strip pop in and out at each rebuild of the mesh.</p>
     */
    public static double wallFoot(double beyond, double ground) {
        double riser = ground - beyond;
        if (riser <= SLIVER) return beyond;
        double coat = Math.min(1.0, (2.0 * SLIVER - riser) / SLIVER);
        return coat <= 0.0 ? ground : ground - coat * riser;
    }

    /**
     * Whether a sheet coats the riser of a step down to the neighbour's sheet below it (round 385): the two share an
     * edge, lava on both treads, and that sheet ({@code beyond0}, {@code beyond1} at the edge's ends) lies less than
     * {@link #DROP} under this sheet's {@code ground} at both ends. Inside a flow a staircase is one body of lava draped
     * over the steps, and the owner found the bare risers between glowing treads a chequerboard; only a step of a
     * real drop keeps its bare face under a lip of crust. The coat is the lava's: once its column crusts, the crust is
     * laid on it too, so a cooled staircase reads as a skin over the steps, not as glowing curtains.
     */
    public static boolean coats(double beyond0, double beyond1, double ground) {
        return beyond0 > ground - DROP && beyond1 > ground - DROP;
    }

    /**
     * How bright a wall of the sheet is drawn beside its top (round 386): the game's own shade of a block's side, 0.6
     * for a side facing west or east (a wall running along z), 0.8 for one facing north or south, the top 1. The sheet
     * is drawn full bright and in one tint, its walls as its top; once the risers of a staircase were coated, a flow
     * in the open seen from downhill, where the risers face the eye and the treads are seen edge on, showed nothing of
     * its steps: one flat bright sheet up the slope, plain to see from 130 blocks. The game's lava on a staircase keeps
     * its steps by this shade alone, and so does the sheet now.
     */
    public static float shade(boolean alongZ) {
        return alongZ ? 0.6f : 0.8f;
    }

    /** A colour {@code rgb} (no alpha) darkened by {@code shade}, each channel rounded, alpha left out. */
    public static int shaded(int rgb, float shade) {
        int r = Math.round((rgb >> 16 & 255) * shade), g = Math.round((rgb >> 8 & 255) * shade);
        int b = Math.round((rgb & 255) * shade);
        return r << 16 | g << 8 | b;
    }

    /** The tallest riser under a sheet's ground that its wall coats down to the lower sheet, in blocks (round 378). */
    public static final double SLIVER = 0.5;

    /**
     * Whether a side of a sheet whose ground lies at {@code ground} stands over a drop: the top of what is beyond it
     * (a neighbour's sheet, or its bare ground) at both ends {@code beyond0}, {@code beyond1} at least {@link #DROP}
     * under that ground. False where what is beyond is not known (NaN).
     */
    public static boolean overDrop(double beyond0, double beyond1, double ground) {
        return beyond0 <= ground - DROP && beyond1 <= ground - DROP;
    }

    /**
     * How far under a sheet's own ground the surface beyond one of its sides must lie, at either end, for lava running
     * that way to pour over the side as a fall (round 375), in blocks.
     */
    public static final double FALL = 0.3;

    /**
     * The least share of a column's run that must point out through a side for the column to pour over it: the cosine
     * of the angle between the way the lava runs and the side's outward normal (0.38 is 67.5 degrees, so a run along a
     * diagonal pours over both sides it faces, and one along a side over none but the one ahead).
     */
    static final double POUR_COS = 0.38;

    /**
     * Whether a column whose field velocity byte is {@code vel} (high four bits the way it runs, in sixteenths of a
     * turn from east towards south; low four its speed class, 0 still) runs out through side {@code side}.
     */
    public static boolean pours(int vel, int side) {
        if ((vel & 15) == 0) return false;
        double a = ((vel >> 4) & 15) * (Math.PI / 8);
        double dx = Math.cos(a), dz = Math.sin(a);
        double d = side == WEST ? -dx : side == EAST ? dx : side == NORTH ? -dz : dz;
        return d > POUR_COS;
    }

    /**
     * Whether a side whose far surface lies at {@code beyond0}, {@code beyond1} (NaN unknown) is a fall for a sheet whose
     * ground lies at {@code ground}: what is beyond lies {@link #FALL} or more under that ground at either end.
     */
    public static boolean fallDrop(double beyond0, double beyond1, double ground) {
        return beyond0 <= ground - FALL || beyond1 <= ground - FALL;
    }
}
