// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

/**
 * A {@link TreeShape}'s skeleton written as one of Dynamic Trees' tree codes: a walk from the ground along the boughs, one
 * step a cell. The steps are the six directions in the game's order (down, up, north, south, west, east), 6 opens a
 * bough that leaves the walk and 7 closes it; two steps make one letter of the usual sixty-four.
 *
 * <p>Pure: nothing of the game or of Dynamic Trees is needed, only its way of writing (MIT) is followed.</p>
 */
public final class TreeCode {

    private TreeCode() {}

    private static final int FORK = 6, BACK = 7;
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    /** The code of a shape turned {@code turn} quarters, no bough longer than {@code longest} cells from the foot. */
    public static String of(TreeShape t, int turn, int longest) {
        int[] up = t.bareTree(longest);
        int n = up.length;
        // The cells in the order of their parents: first the eldest child, then its next sister.
        int[] child = new int[n], sister = new int[n], last = new int[n];
        java.util.Arrays.fill(child, -1);
        java.util.Arrays.fill(sister, -1);
        java.util.Arrays.fill(last, -1);
        int foot = -1;
        for (int i = 0; i < n; i++) {
            if (up[i] == TreeShape.LEFT_OUT) continue;
            if (up[i] < 0) {
                foot = i;
                continue;
            }
            int p = up[i];
            if (last[p] < 0) child[p] = i;
            else sister[last[p]] = i;
            last[p] = i;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        if (foot >= 0) {
            out.write(1);
            walk(t, turn, foot, child, sister, out);
        }
        byte[] steps = out.toByteArray();
        StringBuilder s = new StringBuilder(steps.length / 2 + 1);
        for (int i = 0; i < steps.length; i += 2) {
            s.append(LETTERS.charAt(steps[i] << 3 | (i + 1 < steps.length ? steps[i + 1] : BACK)));
        }
        return s.toString();
    }

    /** Writes the boughs from one cell on; all but the last of its children as boughs that come back. */
    private static void walk(TreeShape t, int turn, int at, int[] child, int[] sister, java.io.ByteArrayOutputStream out) {
        while (child[at] >= 0) {
            int c = child[at];
            for (; sister[c] >= 0; c = sister[c]) {
                out.write(FORK);
                out.write(step(t, turn, at, c));
                walk(t, turn, c, child, sister, out);
                out.write(BACK);
            }
            out.write(step(t, turn, at, c));
            at = c;
        }
    }

    /** The direction from a cell to the one that touches it. */
    private static int step(TreeShape t, int turn, int from, int to) {
        int dy = t.nodeY[to] - t.nodeY[from];
        if (dy != 0) return dy > 0 ? 1 : 0;
        int dx = t.nodeX[to] - t.nodeX[from], dz = t.nodeZ[to] - t.nodeZ[from];
        int x = TreeShape.turnX(dx, dz, turn), z = TreeShape.turnZ(dx, dz, turn);
        return z < 0 ? 2 : z > 0 ? 3 : x < 0 ? 4 : 5;
    }
}
