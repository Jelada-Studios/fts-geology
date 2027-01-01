// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.util.SeedHash;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The shape of one big tree, block by block, from its species, its age and a seed: no world, no Minecraft, so the
 * same shape comes out in the generator, in the far view, in a unit test and in the offline previewer.
 *
 * <h2>How a tree is built</h2>
 * <ol>
 *   <li><b>The skeleton.</b> A tree of cells joined face to face, each with one parent, starting at the foot of the
 *       trunk. The trunk is one column of cells that may lean; boughs leave it at the angles of the species and climb,
 *       level out or droop along their length. A bough that meets a cell already taken goes on from that cell, so the
 *       skeleton never holds a loop of its own.</li>
 *   <li><b>The thickness.</b> The trunk cells carry a girth: one block, a plus of five, three by three, or five by
 *       five without its corners. Where a thin bough goes diagonally the cell at the inside of the corner is left out
 *       of the wood, as the game's own big oaks do; the skeleton keeps it.</li>
 *   <li><b>The leaves.</b> Pads of leaves laid along the boughs, flat or rounded as the species has them, with a
 *       ragged rim. The game's own distance to the nearest log is then counted through the leaves, and any leaf more
 *       than {@link #LEAF_STEPS} steps away is dropped: what is left never rots.</li>
 *   <li><b>The roots.</b> Ribs that run out from the foot. They are kept as a height over the ground of their own
 *       column, and {@link #layRoots} fits them to the ground the tree stands on.</li>
 * </ol>
 *
 * <p>The shapes are part of the world: once a released world has grown them, a change here needs a revision of its own.
 * StrictMath keeps them the same on every machine.</p>
 *
 * <p>Cells are given from the middle of the trunk's foot: x and z either way, y 0 the first block above the ground.</p>
 */
public final class TreeShape {

    /**
     * The species, each with the skeleton rule of its own. The first five are the giants; larch, aspen and maple are
     * forest trees that turn in autumn and stand closer together. New ones go to the end: the dice of a shape and of its
     * places take the ordinal in.
     */
    public enum Species {
        CEDAR, SEQUOIA, PLANE, STONE_PINE, BAOBAB, LARCH, ASPEN, MAPLE;

        /** Whether it is one of the trees that turn: a slender forest tree with leaves of its own colour. */
        public boolean autumn() {
            return ordinal() >= LARCH.ordinal();
        }
    }

    /** How old a tree is: a young one is smaller and has the form of its youth. */
    public enum Age { YOUNG, GROWN, OLD }

    /**
     * Crown habit of a tiered larch: regular whorls narrowing in a clean cone, an open older crown with wider gaps
     * and missing boughs, or a windswept tree leaning towards its fuller side.
     */
    public enum LarchType { REGULAR, OPEN, WINDSWEPT }

    /** Ready-variant assignment so the 16 variants of every age hold 10 regular, 4 open and 2 windswept trees. */
    private static final LarchType[] READY_LARCH = {
            LarchType.REGULAR, LarchType.REGULAR, LarchType.OPEN, LarchType.REGULAR,
            LarchType.REGULAR, LarchType.OPEN, LarchType.REGULAR, LarchType.WINDSWEPT,
            LarchType.REGULAR, LarchType.REGULAR, LarchType.OPEN, LarchType.REGULAR,
            LarchType.REGULAR, LarchType.OPEN, LarchType.REGULAR, LarchType.WINDSWEPT
    };

    /** What a cell holds. Wood carries the axis its limb runs along; {@link #PALE} is the plane's flaking bark. */
    public static final byte AIR = 0, WOOD_Y = 1, WOOD_X = 2, WOOD_Z = 3, PALE = 4, CORE = 5, LEAF = 8;

    /** The tallest a tree may be, the widest its leaves may reach, the most wood and the most leaves. */
    public static final int MOST_HEIGHT = 38, MOST_REACH = 11, MOST_WOOD = 320, MOST_LEAVES = 1200;
    /** How far a leaf may be from a log, in steps through leaves; the game lets a leaf rot past 6. */
    public static final int LEAF_STEPS = 6;

    /** Girths of a trunk. */
    private static final int THIN = 0, PLUS = 1, THREE = 2, FIVE = 3;

    private static final int R = 14, SIDE = 2 * R + 1, TALL = 48;
    private static final double GOLDEN = Math.toRadians(137.5);

    public final Species species;
    public final Age age;
    /** Crown habit when built as a tiered larch; {@code null} for all other shapes. */
    public final LarchType larchType;
    /** The blocks: parallel arrays of place, what stands there, and a leaf's distance to its log (0 for wood). */
    public final int[] x, y, z;
    public final byte[] part, distance;
    public final int wood, leaves, height, reach;
    /** The skeleton: cells joined face to face, the parent of each before it, -1 for the foot. */
    public final int[] nodeX, nodeY, nodeZ, parent;
    /** The columns the foot of the trunk stands on. */
    public final int[] footX, footZ;
    /** The roots: a column, how far the root stands over that column's own ground, the root cell before it or -1. */
    public final int[] rootX, rootZ, rootHigh, rootFrom;

    // ---- while building ----
    private final byte[] grid;
    private final int[] cellNode;
    private int[] nx = new int[256], ny = new int[256], nz = new int[256], np = new int[256], girth = new int[256];
    private boolean[] stout = new boolean[256], bare = new boolean[256];
    private int nodes;
    private long dice;
    private final List<int[]> rootCells = new ArrayList<>();
    /** The cells of the bough drawn last, foot first. */
    private int[] path = new int[96];
    private int pathLength;
    /** How far from the foot a bough may run, in blocks; its leaves go a little farther. */
    private static final int TIP_REACH = 8;

    private TreeShape(Species species, Age age, long seed, boolean tiered) {
        this.species = species;
        this.age = age;
        this.dice = SeedHash.mix(seed ^ (species.ordinal() * 0x9E3779B97F4A7C15L) ^ (age.ordinal() * 0xC2B2AE3D27D4EB4FL));
        this.larchType = tiered ? pickLarchType(seed) : null;
        grid = new byte[SIDE * SIDE * TALL];
        cellNode = new int[SIDE * SIDE * TALL];
        switch (species) {
            case CEDAR -> cedar();
            case SEQUOIA -> sequoia();
            case PLANE -> plane();
            case STONE_PINE -> stonePine();
            case BAOBAB -> baobab();
            case LARCH -> {
                if (tiered) larchTiered();
                else larch();
            }
            case ASPEN -> aspen();
            case MAPLE -> maple();
        }
        layWood();
        mantle();
        byte[] far = countLeaves();

        int n = 0, w = 0, l = 0, top = 0;
        double wide = 0;
        for (byte b : grid) if (b != AIR) n++;
        x = new int[n];
        y = new int[n];
        z = new int[n];
        part = new byte[n];
        distance = new byte[n];
        n = 0;
        for (int cy = 0; cy < TALL; cy++) {
            for (int cz = -R; cz <= R; cz++) {
                for (int cx = -R; cx <= R; cx++) {
                    int i = at(cx, cy, cz);
                    if (grid[i] == AIR) continue;
                    x[n] = cx;
                    y[n] = cy;
                    z[n] = cz;
                    part[n] = grid[i];
                    distance[n] = far[i];
                    n++;
                    if (grid[i] == LEAF) l++;
                    else w++;
                    top = Math.max(top, cy + 1);
                    wide = Math.max(wide, Math.max(Math.abs(cx), Math.abs(cz)));
                }
            }
        }
        wood = w;
        leaves = l;
        height = top;
        reach = (int) wide;
        nodeX = Arrays.copyOf(nx, nodes);
        nodeY = Arrays.copyOf(ny, nodes);
        nodeZ = Arrays.copyOf(nz, nodes);
        parent = Arrays.copyOf(np, nodes);
        int f = 0;
        for (int cz = -R; cz <= R; cz++) for (int cx = -R; cx <= R; cx++) if (isWood(grid[at(cx, 0, cz)])) f++;
        footX = new int[f];
        footZ = new int[f];
        f = 0;
        for (int cz = -R; cz <= R; cz++) {
            for (int cx = -R; cx <= R; cx++) {
                if (!isWood(grid[at(cx, 0, cz)])) continue;
                footX[f] = cx;
                footZ[f++] = cz;
            }
        }
        rootX = new int[rootCells.size()];
        rootZ = new int[rootCells.size()];
        rootHigh = new int[rootCells.size()];
        rootFrom = new int[rootCells.size()];
        for (int i = 0; i < rootX.length; i++) {
            int[] c = rootCells.get(i);
            rootX[i] = c[0];
            rootZ[i] = c[1];
            rootHigh[i] = c[2];
            rootFrom[i] = c[3];
        }
    }

    /** The tree of a species and an age that a seed gives; the same three always give the same tree. */
    public static TreeShape of(Species species, Age age, long seed) {
        return of(species, age, seed, false);
    }

    /**
     * The tree of a species and an age that a seed gives. When {@code tiered} is true and the species is
     * {@link Species#LARCH}, builds the whorled conifer form with tiered skirts and a closed pointed spire;
     * otherwise builds the standard shape. For every other species {@code tiered} has no effect.
     */
    public static TreeShape of(Species species, Age age, long seed, boolean tiered) {
        boolean useTiered = tiered && species == Species.LARCH;
        TreeShape t = new TreeShape(species, age, seed, useTiered);
        // One in a few hundred comes out over the limits: the next throw of the same dice stands in for it.
        for (int i = 1; i < 12 && (t.wood > MOST_WOOD || t.leaves > MOST_LEAVES); i++) {
            t = new TreeShape(species, age, SeedHash.mix(seed + i), useTiered);
        }
        return t;
    }

    /** How many ready shapes each species has at each age; with the four turns that is 64 looks. */
    public static final int VARIANTS = 16;

    private static final AtomicReferenceArray<TreeShape> READY =
            new AtomicReferenceArray<>(Species.values().length * Age.values().length * VARIANTS);

    private static final AtomicReferenceArray<TreeShape> READY_TIERED =
            new AtomicReferenceArray<>(Age.values().length * VARIANTS);

    /**
     * One of the {@link #VARIANTS} ready shapes of a species and an age, grown the first time it is asked for and
     * kept. They are the same in every world, so the generator never grows a tree twice. Safe from any thread: two
     * that meet grow the same tree.
     */
    public static TreeShape ready(Species species, Age age, int variant) {
        int i = (species.ordinal() * Age.values().length + age.ordinal()) * VARIANTS + Math.floorMod(variant, VARIANTS);
        TreeShape t = READY.get(i);
        if (t == null) READY.set(i, t = of(species, age, 1 + Math.floorMod(variant, VARIANTS)));
        return t;
    }

    /**
     * One of the {@link #VARIANTS} ready shapes, using the tiered larch cache when {@code tiered} is true and the
     * species is {@link Species#LARCH}. For every other species or when {@code tiered} is false, returns the same
     * cached shape as {@link #ready(Species, Age, int)}. Safe from any thread in the same way.
     */
    public static TreeShape ready(Species species, Age age, int variant, boolean tiered) {
        if (!tiered || species != Species.LARCH) return ready(species, age, variant);
        int v = Math.floorMod(variant, VARIANTS);
        int i = age.ordinal() * VARIANTS + v;
        TreeShape t = READY_TIERED.get(i);
        if (t == null) READY_TIERED.set(i, t = of(species, age, 1 + v, true));
        return t;
    }

    /** The x of a cell once the tree is turned {@code turn} quarters about its trunk. */
    public static int turnX(int dx, int dz, int turn) {
        return switch (turn & 3) {
            case 0 -> dx;
            case 1 -> -dz;
            case 2 -> -dx;
            default -> dz;
        };
    }

    /** The z of a cell once the tree is turned {@code turn} quarters about its trunk. */
    public static int turnZ(int dx, int dz, int turn) {
        return switch (turn & 3) {
            case 0 -> dz;
            case 1 -> dx;
            case 2 -> -dz;
            default -> -dx;
        };
    }

    /** What a cell holds once the tree is turned: an odd turn swaps the level axes. */
    public static byte turnPart(byte part, int turn) {
        if ((turn & 1) == 0) return part;
        return part == WOOD_X ? WOOD_Z : part == WOOD_Z ? WOOD_X : part;
    }

    /** In {@link #bareTree}: a cell left out. */
    public static final int LEFT_OUT = -2;

    /**
     * The skeleton as Dynamic Trees can hold it: a parent for every cell kept, -1 for the foot, {@link #LEFT_OUT}
     * for the rest. No two kept cells touch face to face unless one is the other's parent (Dynamic Trees takes two
     * boughs that touch for a loop and gives the tree up), and none is more than {@code longest} cells from the foot.
     *
     * <p>The trunk is laid first, then the boughs, the farthest tip first. A bough is followed from its tip inwards
     * and joins what is there already at the first cell that touches it, so boughs that ran side by side out of the
     * trunk become one that parts later. A bough that would touch in two places at once is left out.</p>
     */
    public int[] bareTree(int longest) {
        int n = nodeX.length;
        int[] up = new int[n], far = new int[n], kids = new int[n];
        Arrays.fill(up, LEFT_OUT);
        for (int i = 1; i < n; i++) kids[parent[i]]++;
        List<Integer> tips = new ArrayList<>();
        for (int i = 0; i < n; i++) if (kids[i] == 0 && i > trunkLast) tips.add(i);
        tips.sort((p, q) -> {
            int a = nodeX[p] * nodeX[p] + nodeZ[p] * nodeZ[p] + nodeY[p] * nodeY[p];
            int b = nodeX[q] * nodeX[q] + nodeZ[q] * nodeZ[q] + nodeY[q] * nodeY[q];
            return a != b ? Integer.compare(b, a) : Integer.compare(p, q);
        });
        for (int i = 0; i <= trunkLast && i < longest; i++) {
            up[i] = parent[i];
            far[i] = i + 1;
        }
        int[] way = new int[n];
        for (int tip : tips) {
            int length = 0, join = LEFT_OUT, touches = 0;
            for (int i = tip; i >= 0 && up[i] == LEFT_OUT; i = parent[i]) {
                way[length++] = i;
                for (int j = 0; j < n; j++) {
                    if (up[j] == LEFT_OUT || !touch(i, j)) continue;
                    touches++;
                    join = j;
                }
                if (touches > 0) break;
            }
            if (touches != 1) continue;
            boolean clear = true;
            for (int i = 0; i < length && clear; i++) {
                for (int j = i + 2; j < length && clear; j++) clear = !touch(way[i], way[j]);
            }
            if (!clear) continue;
            for (int i = length - 1, d = far[join] + 1; i >= 0 && d <= longest; i--, d++) {
                up[way[i]] = i == length - 1 ? join : way[i + 1];
                far[way[i]] = d;
            }
        }
        return up;
    }

    private boolean touch(int i, int j) {
        return Math.abs(nodeX[i] - nodeX[j]) + Math.abs(nodeY[i] - nodeY[j]) + Math.abs(nodeZ[i] - nodeZ[j]) == 1;
    }

    public static boolean isWood(byte part) {
        return part != AIR && part != LEAF;
    }

    // ---------------------------------------------------------------- species

    /**
     * Cedar of Lebanon. Old: a stout trunk, often parted low into two or three upright leaders, and level boughs in
     * tiers with clear air between them, each carrying one flat plate of leaves; the top is flat. Young: a cone whose
     * boughs climb.
     */
    private void cedar() {
        if (age == Age.YOUNG) {
            int h = 13 + pick(5);
            trunk(h, 0.4, h - 1, THIN, 0, THIN, 0);
            double az = roll() * Math.PI * 2;
            for (double t = 3; t < h - 1; t += 1.0) {
                double k = (t - 3) / (h - 4.0);
                double len = 1.2 + (1 - k) * 3.6 + spread(0.5);
                az += GOLDEN + spread(0.3);
                int tip = limb(trunkNode((int) t), az, Math.toRadians(16), len, Math.toRadians(4), 0.1);
                plate(trunkNode((int) t), tip, 0.9, 0.55, 0.35, 0.8);
            }
            pad(cellX(h - 1), h, cellZ(h - 1), 0.8, 1.6, 0.8, 0.1);
            return;
        }
        boolean old = age == Age.OLD;
        int h = old ? 22 + pick(6) : 18 + pick(5);
        // An old cedar in the open spreads its top into a table; one that grew among others keeps a blunt cone.
        double table = old ? roll() : roll() * 0.4;
        double wide = (old ? 8.4 : 6.6) - (old && table < 0.4 ? 0.6 : 0);
        int first = old ? 6 + pick(3) : 4 + pick(2);
        trunk(h, 1.4, h - 1, PLUS, old ? 9 + pick(3) : 5, THIN, 0);
        double fork = roll() * Math.PI * 2;
        int leaders = roll() < (old ? 0.55 : 0.25) ? 1 + pick(2) : 0;
        double gap = old ? 3.6 : 3.2;
        // The leaders stand a little way out and bear plates of their own on their outer side.
        for (int i = 0; i < leaders; i++) {
            double la = fork + i * (Math.PI * 0.8) + spread(0.3);
            int knee = limb(trunkNode(first + 1 + i * 2), la, Math.toRadians(48), 3.6, Math.toRadians(80), 0.1);
            markStout(knee);
            int stop = h - 3 - pick(4);
            int tip = limb(knee, la, Math.toRadians(86), stop - ny[knee], Math.toRadians(88), 0.05);
            markStout(tip);
            int[] way = path.clone();
            int wayLength = pathLength;
            for (double t = ny[knee] + 3.5; t < ny[tip] - 2; t += gap) {
                double turn = spread(0.4);
                for (int b = -1; b <= 1; b += 2) {
                    int node = nearest(way, wayLength, (int) Math.round(t + b * 0.6));
                    int end = limb(node, la + b * 0.7 + turn, Math.toRadians(8), 4.0 + spread(1.2), Math.toRadians(-3), 0.12);
                    plate(node, end, 1.2, 0.5, 0.2, 0.7);
                }
            }
            pad(nx[tip], ny[tip] + 0.4, nz[tip], 3.0 + roll(), 0.9, 3.0 + roll(), 0.5);
        }
        double az = roll() * Math.PI * 2;
        int tiers = (int) Math.round((h - 2.5 - first) / gap);
        for (int k = 0; k <= tiers; k++) {
            double share = k / (double) tiers, t = first + share * (h - 2.5 - first);
            double cone = share < 0.35 ? 0.86 + 0.4 * share : 1 - (share - 0.35) * (old ? 0.85 : 1.1);
            double flat = share < 0.6 ? 0.68 + 0.5 * share : 0.98 - (share - 0.6) * 0.7;
            double span = cone + (flat - cone) * table;
            int boughs = share > 0.8 ? 3 : 4;
            az += GOLDEN;
            for (int b = 0; b < boughs; b++) {
                double a = az + b * Math.PI * 2 / boughs + spread(0.4);
                double len = wide * span * (0.66 + 0.4 * roll());
                if (k < 2 && roll() < 0.3) len *= 0.4;
                int node = trunkNode((int) Math.round(t + spread(1.0)));
                int end = limb(node, a, Math.toRadians(old ? 10 : 18), len, Math.toRadians(-5), 0.14);
                plate(node, end, 1.3, 0.48, 0.24, 0.75);
            }
        }
        double cap = old ? 2.6 + 1.6 * table : 2.2;
        pad(cellX(h - 1), h - 0.4, cellZ(h - 1), cap, old ? 1.0 : 1.7, cap, 0.5);
        roots(5 + pick(2), 2, old ? 3 : 2);
    }

    /**
     * Giant sequoia. Grown and old: a great straight column that flares at the foot and is bare for its lower part,
     * a narrow crown of short boughs that dip and turn up again, each ending in a clump of its own, and a blunt,
     * broken top. Young: a tight, pointed cone to the ground.
     */
    private void sequoia() {
        if (age == Age.YOUNG) {
            int h = 23 + pick(6);
            trunk(h, 0.3, h - 1, PLUS, 9, THIN, 0);
            double az = roll() * Math.PI * 2;
            for (double t = 3; t < h - 2; t += 0.95) {
                double k = (t - 3) / (h - 5.0);
                double len = 1.6 + StrictMath.pow(1 - k, 0.8) * 3.7 + spread(0.6);
                az += GOLDEN + spread(0.3);
                int tip = limb(trunkNode((int) t), az, Math.toRadians(-6), len, Math.toRadians(20), 0.1);
                pad(nx[tip] * 0.8 + cellX((int) t) * 0.2, ny[tip] + 0.2, nz[tip] * 0.8 + cellZ((int) t) * 0.2,
                        1.7, 1.25, 1.7, 0.5);
            }
            pad(cellX(h - 1), h - 0.5, cellZ(h - 1), 1.1, 2.6, 1.1, 0.2);
            roots(4, 1, 1);
            return;
        }
        boolean old = age == Age.OLD;
        int h = old ? 34 + pick(3) : 31 + pick(4);
        int three = old ? 11 + pick(3) : 7 + pick(3);
        int plus = old ? 25 + pick(3) : 20 + pick(3);
        trunk(h, 0.5, h - 1, THREE, three, PLUS, plus);
        int first = old ? 14 + pick(4) : 9 + pick(3);
        double az = roll() * Math.PI * 2;
        // A few dead stubs below the crown.
        for (int i = 0; i < (old ? 3 : 2); i++) {
            int t = first - 2 - pick(4);
            limb(trunkNode(t), roll() * Math.PI * 2, Math.toRadians(5), 2.6 + roll(), Math.toRadians(20), 0.1);
        }
        double lop = roll() * Math.PI * 2;
        for (double t = first; t < h - 2; t += old ? 0.95 : 0.85) {
            double k = (t - first) / (h - 2.0 - first);
            double span = Math.min(1, 0.7 + 1.2 * k) * (k > 0.6 ? 1 - (k - 0.6) * 1.2 : 1);
            az += GOLDEN + spread(0.35);
            // The crown is fuller on one side.
            double len = 1.0 + (old ? 4.3 : 3.9) * span * (0.7 + 0.35 * roll()) * (1 + 0.14 * StrictMath.cos(az - lop));
            int tip = limb(trunkNode((int) t), az, Math.toRadians(-14), len, Math.toRadians(34), 0.15);
            int mid = path[pathLength * 3 / 5];
            double big = (old ? 2.25 : 2.0) * (0.8 + 0.4 * roll()) * (0.7 + 0.3 * span);
            pad(nx[tip], ny[tip] + 0.4, nz[tip], big, big * 0.8, big, 0.5);
            pad(nx[mid], ny[mid] + 0.6, nz[mid], big * 0.8, 1.15, big * 0.8, 0.5);
        }
        pad(cellX(h - 1), h - 1.0, cellZ(h - 1), 2.4, 2.3, 2.4, 0.45);
        roots(old ? 11 : 8, old ? 4 : 3, old ? 2 : 1);
    }

    /**
     * Oriental plane. A short, very stout trunk that parts low into a few great arms; they lean out, fork twice and
     * carry billows of leaves with gaps between them, the lowest hanging. Bark flakes to pale patches, the more the
     * higher.
     */
    private void plane() {
        boolean old = age == Age.OLD, young = age == Age.YOUNG;
        int bole = young ? 5 : 5 + pick(2);
        trunk(bole + 1, young ? 0.4 : 0.8, bole, old ? THREE : PLUS, old ? bole : young ? 0 : bole, PLUS, old ? bole + 1 : 0);
        int arms = young ? 3 : 4 + (old ? pick(2) : 0);
        double az = roll() * Math.PI * 2;
        double full = young ? 5.5 : (old ? 9.6 : 8.4) + spread(0.6);
        for (int i = 0; i < arms; i++) {
            double a = az + i * Math.PI * 2 / arms + spread(0.3);
            double lean = Math.toRadians(i % 2 == 0 ? 40 + pick(12) : 56 + pick(14));
            int elbow = limb(trunkNode(bole - (i & 1)), a, lean, full * (0.7 + 0.2 * roll()), lean + Math.toRadians(8), 0.18);
            if (!young) markStout(elbow);
            if (old) thicken(0.45);
            int twigs = 2 + (roll() < 0.5 ? 1 : 0);
            for (int j = 0; j < twigs; j++) {
                double off = (j - (twigs - 1) / 2.0) * 0.95 + spread(0.2);
                double rise = Math.toRadians(j == 1 ? 64 : 26 + pick(24));
                int fork = limb(elbow, a + off, rise, full * (0.4 + 0.16 * roll()), rise - Math.toRadians(14), 0.2);
                billow(fork, young ? 2.3 : 2.6 + 0.7 * roll());
                billow(path[pathLength / 2], young ? 1.6 : 1.9);
            }
            // A low bough that hangs from the outer side of the arm.
            if (!young && roll() < 0.75) {
                int hang = limb(path0(elbow), a + (roll() < 0.5 ? 0.7 : -0.7), Math.toRadians(8), full * 0.45, Math.toRadians(-24), 0.2);
                billow(hang, 2.1);
            }
        }
        // The middle of the crown, no higher than the arms allow.
        int up = limb(trunkNode(bole), az + 0.5, Math.toRadians(74), full * (young ? 1.3 : 1.1 + 0.35 * roll()), Math.toRadians(82), 0.15);
        int[] stem = path.clone();
        int stemLength = pathLength;
        if (!young) markStout(up);
        billow(up, young ? 2.0 : 2.7);
        for (int j = 0; j < (young ? 2 : 3); j++) {
            int side = limb(up, az + j * 2.1 + spread(0.3), Math.toRadians(35), full * 0.38, Math.toRadians(30), 0.2);
            billow(side, young ? 1.8 : 2.4 + 0.5 * roll());
            // Lower on the stem a bough fills the gap between the top and the arms.
            int low = limb(stem[stemLength * (11 + j) / 20], az + j * 2.1 + 1 + spread(0.4), Math.toRadians(28), full * 0.36, Math.toRadians(18), 0.2);
            if (young || j < 2) billow(low, young ? 1.8 : 2.1);
        }
        if (!young) roots(old ? 7 : 5, 3, old ? 3 : 2);
    }

    /**
     * Stone pine. One clean stem with a slight sweep, bare for most of its height, a fan of boughs that climb to one
     * common ceiling, and on that ceiling a broad, shallow umbrella. Young: a round bush on a short stem.
     */
    private void stonePine() {
        boolean old = age == Age.OLD, young = age == Age.YOUNG;
        int h = young ? 7 + pick(3) : old ? 16 + pick(5) : 13 + pick(4);
        double wide = young ? 3.2 : old ? 7.4 : 5.6;
        int first = (int) Math.round(h * (young ? 0.4 : old ? 0.62 : 0.56));
        trunk(first + 2, young ? 0.3 : 0.6 + 2.2 * roll(), first + 1, old ? PLUS : THIN, old ? 2 : 0, THIN, 0);
        int boughs = young ? 5 : old ? 8 : 6;
        double az = roll() * Math.PI * 2;
        double cx = cellX(first + 1), cz = cellZ(first + 1);
        for (int i = 0; i < boughs; i++) {
            double a = az + i * Math.PI * 2 / boughs + spread(0.25);
            double out = wide * (i % 2 == 0 ? 0.74 : 0.5) * (0.92 + 0.16 * roll());
            int from = trunkNode(first + (i % 3 == 0 ? 0 : 1));
            double up = h - 1.5 - ny[from] - (i % 2 == 0 ? 0.8 : 0);
            double el = StrictMath.atan2(up, out);
            int tip = limb(from, a, el + 0.18, Math.sqrt(up * up + out * out), el - 0.2, 0.1);
            pad(nx[tip], h - 1.0 - (i % 2 == 0 ? 0.6 : 0), nz[tip], wide * 0.44, 1.35, wide * 0.44, 0.35);
        }
        int mid = limb(trunkNode(first + 1), az, Math.toRadians(78), h - 2 - first, Math.toRadians(86), 0.1);
        pad(nx[mid], h - 0.6, nz[mid], wide * 0.62, 1.3, wide * 0.62, 0.3);
        // The ceiling joins the clumps into one umbrella; under it the leaves thin out.
        dome(cx, h - 1.4, cz, wide, young ? 2.4 : 2.1, 0.5);
        if (young) dome(cx, h - 2.6, cz, wide * 0.95, 1.8, 0.5);
        if (old) roots(4, 1, 2);
    }

    /**
     * Baobab. A swollen bottle of a trunk that keeps its girth almost to the top and then stops at once, a handful of
     * thick, crooked, short boughs that look like roots in the air, and only small tufts of leaves at their ends.
     */
    private void baobab() {
        boolean old = age == Age.OLD, young = age == Age.YOUNG;
        int bole = young ? 6 + pick(2) : old ? 9 + pick(2) : 8 + pick(3);
        trunk(bole, 0.5, bole - 1, old ? FIVE : young ? PLUS : THREE, bole - 2, old ? THREE : PLUS, bole);
        int boughs = young ? 4 : old ? 7 : 6;
        double az = roll() * Math.PI * 2;
        for (int i = 0; i < boughs; i++) {
            double a = az + i * Math.PI * 2 / boughs + spread(0.3);
            double el = Math.toRadians(i % 3 == 0 ? 58 : 24 + pick(20));
            double len = (young ? 3.2 : old ? 6.2 : 5.2) * (0.8 + 0.35 * roll());
            int from = trunkNode(bole - 1 - (i % 2));
            int elbow = limb(from, a, el, len, el - Math.toRadians(10), 0.35);
            markStout(elbow);
            if (!young) thicken(0.2);
            int forks = young ? 2 : 2 + pick(2);
            for (int j = 0; j < forks; j++) {
                double off = (j - (forks - 1) / 2.0) * 1.1 + spread(0.3);
                int tip = limb(elbow, a + off, Math.toRadians(30 + pick(30)), 2.6 + 1.6 * roll(), Math.toRadians(15 + pick(40)), 0.4);
                pad(nx[tip], ny[tip] + 0.5, nz[tip], 1.75 + 0.5 * roll(), 0.95, 1.75 + 0.5 * roll(), 0.55);
            }
        }
        roots(old ? 8 : young ? 4 : 6, 2, old ? 2 : 1);
    }

    /**
     * Larch. One straight stem to the very top and a slender, open cone of short boughs that dip, then turn up at the
     * end, with the twigs hanging under them; the light comes through between. The lowest boughs of an old one are shed,
     * and the last blocks of every one are the bare width of its leader.
     */
    private void larch() {
        boolean old = age == Age.OLD, young = age == Age.YOUNG;
        int h = young ? 10 + pick(4) : old ? 22 + pick(4) : 17 + pick(4);
        trunk(h, 0.4, h - 1, THIN, 0, THIN, 0);
        int first = young ? 2 : old ? 6 + pick(3) : 4 + pick(2);
        double az = roll() * Math.PI * 2;
        for (double t = first; t < h - 3; t += young ? 1.0 : 1.15) {
            double k = (t - first) / (h - 3.0 - first);
            double len = 0.7 + (old ? 2.7 : young ? 1.4 : 2.1) * StrictMath.pow(1 - k, 0.8)
                    * Math.min(1, 0.6 + 2.2 * k) * (0.7 + 0.5 * roll());
            az += GOLDEN + spread(0.35);
            int tip = limb(trunkNode((int) t), az, Math.toRadians(-10), len, Math.toRadians(20), 0.12);
            int mid = path[pathLength / 2];
            double big = (young ? 1.5 : 1.75) * (0.85 + 0.3 * roll()) * (1 - 0.32 * k);
            pad(nx[tip], ny[tip], nz[tip], big, 1.15, big, 0.5);
            if (len > 1.8) pad(nx[mid], ny[mid] + 0.2, nz[mid], big, 1.0, big, 0.5);
        }
        // Needles close round the stem below its leader, and the leader alone above: one block, to a point.
        pad(cellX(h - 6), h - 6, cellZ(h - 6), 1.25, 1.3, 1.25, 0.35);
        pad(cellX(h - 4), h - 4, cellZ(h - 4), 1.12, 1.1, 1.12, 0.3);
        int side = pick(4);
        leaf(cellX(h - 2) + (side - 1) % 2, h - 2, cellZ(h - 2) + (2 - side) % 2);
        for (int t = h; t < h + 2 + pick(2); t++) leaf(cellX(h - 1), t, cellZ(h - 1));
        for (int d = 0; d < 4; d++) if (roll() < 0.4) leaf(cellX(h - 1) + (d - 1) % 2, h - 1, cellZ(h - 1) + (2 - d) % 2);
        if (old) toes(3, 1);
    }

    /**
     * Picks the crown habit of a tiered larch from its seed. Ready variants (seeds 1 to {@link #VARIANTS}) follow a
     * fixed table so every age carries ten regular, four open and two windswept trees; all other seeds roll the same
     * shares by the dice.
     */
    private LarchType pickLarchType(long seed) {
        if (seed >= 1 && seed <= VARIANTS) return READY_LARCH[(int) (seed - 1)];
        double r = roll();
        return r < 0.60 ? LarchType.REGULAR : r < 0.85 ? LarchType.OPEN : LarchType.WINDSWEPT;
    }

    /**
     * Tiered larch. A conifer of level skirts, one to each whorl of boughs, that lie on one another like roof tiles and
     * narrow in a cone to a closed leafy spire. Three habits share the same height and spread: regular whorls
     * every two blocks, an open older crown with higher bare bole, wider gaps and occasional missing or shortened
     * boughs, and a windswept form whose stem leans up to two blocks towards its longer side.
     */
    private void larchTiered() {
        boolean old = age == Age.OLD, young = age == Age.YOUNG;
        LarchType type = larchType;
        boolean open = type == LarchType.OPEN, windswept = type == LarchType.WINDSWEPT;
        int h = young ? 12 + pick(4) : old ? 24 + pick(4) : 19 + pick(4);
        int woodTop = h - 2;
        double wind = roll() * Math.PI * 2;
        if (windswept) trunk(woodTop + 1, young ? 1.1 : 1.4, wind, woodTop, THIN, 0, THIN, 0);
        else trunk(woodTop + 1, 0.3, woodTop, THIN, 0, THIN, 0);

        int first = young ? 2 : (old ? 4 : 3) + pick(2) + (open ? 2 : 0);
        // The lowest skirt's reach, and how the cone draws in: nearly straight, so the sides run up to the spire in one line.
        double wide = (young ? 2.9 : old ? 4.5 : 4.0) + 0.5 * roll() - (open ? 0.3 : 0);
        double az = roll() * Math.PI * 2;
        int last = h - 4;
        for (int y = first; y <= last; ) {
            double k = (y - first) / (double) (last - first);
            double reach = 1.5 + (wide - 1.5) * StrictMath.pow(1 - k, 0.88);
            reach *= 0.95 + 0.1 * roll();
            int boughs = reach > 3 ? 6 : reach > 2 ? 5 : 4;
            // An old open crown has lost a bough here and there: its share of the skirt is drawn in to a stump.
            int lost = open && reach > 1.7 ? pick(boughs) : -1, stump = open && reach > 2.6 && roll() < 0.5 ? pick(boughs) : -1;
            int node = trunkNode(y);
            if (reach > 2.6) {
                for (int b = 0; b < boughs; b++) {
                    if (b == lost || b == stump) continue;
                    double a = az + b * Math.PI * 2 / boughs;
                    limb(node, a, 0, side(reach, a, windswept, wind) - 1.6, Math.toRadians(8), 0.04);
                }
            }
            boolean wideGap = open && y + 3 <= last && reach > 1.7 && roll() < 0.45;
            skirt(y, reach, boughs, az, lost, stump, windswept, wind, 0.13);
            // Over each skirt its inner part again, so the tiers lie on one another like roof tiles, with a notch between.
            skirt(y + 1, Math.max(1.0, reach * (open ? 0.45 : 0.56)), boughs, az, lost, stump, windswept, wind, 0.05);
            if (wideGap) skirt(y + 2, 1.0, boughs, az, -1, -1, false, 0, 0);
            // The tips of the long lower boughs hang a block under the skirt.
            if (reach > 3.1) {
                for (int b = 0; b < boughs; b++) {
                    if (b == lost || b == stump || roll() < 0.3) continue;
                    double a = az + b * Math.PI * 2 / boughs, far = side(reach, a, windswept, wind) - 0.4;
                    int cx = cellX(y) + (int) Math.round(StrictMath.cos(a) * far), cz = cellZ(y) + (int) Math.round(StrictMath.sin(a) * far);
                    leaf(cx, y, cz);
                    leaf(cx, y - 1, cz);
                }
            }
            az += Math.PI / boughs + spread(0.2);
            y += wideGap ? 3 : 2;
        }
        // The spire: closed round the stem, then a cross, then the leader alone.
        for (int y = last + 1; y <= woodTop - 1; y++) skirt(y, y == last + 1 ? 1.45 : 1.0, 4, az, -1, -1, false, 0, 0);
        skirt(woodTop, 1.0, 4, az, -1, -1, false, 0, 0);
        int px = cellX(woodTop), pz = cellZ(woodTop), spire = 1 + pick(2);
        for (int s = 1; s <= spire; s++) leaf(px, woodTop + s, pz);
        // Where a leaning stem steps aside a row holds two blocks of it, and the skirt goes round the upper one alone: the
        // other gets its needles here, or it stands bare in the middle of the crown.
        for (int i = 0; i < nodes; i++) {
            if (ny[i] < first || !isTrunk(i)) continue;
            leaf(nx[i] + 1, ny[i], nz[i]);
            leaf(nx[i] - 1, ny[i], nz[i]);
            leaf(nx[i], ny[i], nz[i] + 1);
            leaf(nx[i], ny[i], nz[i] - 1);
            leaf(nx[i], ny[i] + 1, nz[i]);
        }
        if (old) toes(3, 1);
    }

    /** How far a windswept tree's boughs reach on this side: long down the wind, short against it. */
    private static double side(double reach, double a, boolean windswept, double wind) {
        return windswept ? Math.max(1.0, reach * (1.02 + 0.36 * StrictMath.cos(a - wind))) : reach;
    }

    /**
     * One flat layer of a tiered larch: a disc of needles round the stem whose rim comes out a little at each bough
     * ({@code notch} the share it draws in between them), with the lost and the broken bough's parts left short.
     */
    private void skirt(int y, double reach, int boughs, double az, int lost, int stump, boolean windswept, double wind, double notch) {
        int cx = cellX(y), cz = cellZ(y), most = (int) Math.ceil(reach * 1.4) + 1;
        double part = Math.PI * 2 / boughs;
        for (int dz = -most; dz <= most; dz++) {
            for (int dx = -most; dx <= most; dx++) {
                if (dx == 0 && dz == 0) continue;
                double a = StrictMath.atan2(dz, dx), r = side(reach, a, windswept, wind);
                double at = (a - az) / part;
                int bough = Math.floorMod((int) Math.floor(at + 0.5), boughs);
                r *= 1 - notch * (1 - StrictMath.cos((at - Math.floor(at)) * Math.PI * 2)) * 0.5;
                if (bough == lost) r = Math.min(r, 1.0);
                else if (bough == stump) r = Math.min(r, Math.max(1.0, reach * 0.55));
                if (Math.sqrt(dx * dx + dz * dz) <= r + 0.12) leaf(cx + dx, y, cz + dz);
            }
        }
    }

    /**
     * Aspen. A pale, slim stem, bare for nearly half its height, and a narrow, airy crown of small uneven clumps on
     * short climbing boughs, fuller on the side of the light, with the sky between them and a bare twig or two.
     */
    private void aspen() {
        boolean old = age == Age.OLD, young = age == Age.YOUNG;
        int h = young ? 9 + pick(3) : old ? 17 + pick(4) : 13 + pick(4);
        trunk(h - 1, 0.9, h - 2, THIN, 0, THIN, 0);
        int first = (int) Math.round(h * (young ? 0.32 : old ? 0.48 : 0.42));
        double az = roll() * Math.PI * 2, light = roll() * Math.PI * 2;
        for (double t = first; t < h - 2; t += 0.95) {
            double k = (t - first) / Math.max(1.0, h - 2.0 - first);
            az += GOLDEN + spread(0.5);
            double toLight = StrictMath.cos(az - light);
            double len = (young ? 1.2 : old ? 2.3 : 1.9) * (0.5 + 1.5 * k * (1.2 - k)) * (0.6 + 0.7 * roll()) * (1 + 0.32 * toLight) + 0.5;
            int tip = limb(trunkNode((int) t), az, Math.toRadians(36), len, Math.toRadians(20), 0.18);
            if (!young && roll() < 0.1 - 0.07 * toLight) {
                markBare(tip);
                continue;
            }
            double big = (young ? 1.75 : old ? 2.3 : 2.05) * (0.74 + 0.46 * roll()) * (1 + 0.1 * toLight);
            pad(nx[tip] + spread(0.4), ny[tip] + 0.3, nz[tip] + spread(0.4), big, big * (0.7 + 0.25 * roll()), big, 0.5);
        }
        double top = young ? 1.5 : 1.85;
        pad(cellX(h - 2) + spread(0.6), h - 2.2, cellZ(h - 2) + spread(0.6), top, 1.2, top, 0.55);
        pad(cellX(h - 2), h - 0.8, cellZ(h - 2), 1.15, 1.5, 1.15, 0.4);
        if (old) toes(2, 1);
    }

    /**
     * Maple. A short stem that parts into climbing limbs, and a broad crown, wider below its middle and never round: it
     * leans to the light, is made of uneven clumps, some thrust out and some missing, and shows a bare bough end.
     */
    private void maple() {
        boolean old = age == Age.OLD, young = age == Age.YOUNG;
        int h = young ? 9 + pick(2) : old ? 16 + pick(3) : 13 + pick(3);
        int bole = young ? 3 : old ? 5 + pick(2) : 4 + pick(2);
        trunk(h - 3, 0.6, h - 4, THIN, 0, THIN, 0);
        double wide = young ? 2.4 : old ? 5.3 : 4.1, az = roll() * Math.PI * 2, light = roll() * Math.PI * 2;
        for (double t = bole; t < h - 4; t += young ? 1.0 : 0.85) {
            double k = (t - bole) / Math.max(1.0, h - 4.0 - bole);
            az += GOLDEN + spread(0.4);
            double toLight = StrictMath.cos(az - light);
            double len = wide * (0.78 + 0.45 * k - 0.85 * k * k) * (0.6 + 0.6 * roll()) * (1 + 0.24 * toLight);
            int tip = limb(trunkNode((int) t), az, Math.toRadians(22 + 26 * k), len, Math.toRadians(26 + 20 * k), 0.2);
            if (!young && roll() < 0.1 - 0.06 * toLight) {
                markBare(tip);
                continue;
            }
            double big = (young ? 2.4 : old ? 2.85 : 2.6) * (0.72 + 0.46 * roll()) * (1 + 0.1 * toLight);
            pad(nx[tip], ny[tip] + 0.4, nz[tip], big, big * (0.62 + 0.25 * roll()), big, 0.48);
            // A smaller clump beside it, higher or lower: the rim of the crown comes in steps, not in one curve.
            if (young || roll() < 0.35) continue;
            double b = az + (roll() < 0.5 ? 1.1 : -1.1), small = big * (0.5 + 0.25 * roll());
            pad(nx[tip] + StrictMath.cos(b) * big * 0.75, ny[tip] + spread(1.4), nz[tip] + StrictMath.sin(b) * big * 0.75, small, small * 0.75, small, 0.55);
        }
        double top = young ? 2.1 : 2.4;
        pad(cellX(h - 4) + spread(0.7), h - 3.4, cellZ(h - 4) + spread(0.7), top, 1.4, top, 0.55);
        pad(cellX(h - 4) + StrictMath.cos(light) * 0.6, h - 2.0, cellZ(h - 4) + StrictMath.sin(light) * 0.6, top * 0.72, 1.5, top * 0.72, 0.5);
        if (old) toes(4, 2);
        else if (!young) toes(2, 1);
    }

    // ---------------------------------------------------------------- the skeleton

    /**
     * The trunk: {@code h} cells up with a sweep of {@code lean} blocks in all, girth {@code low} for the first
     * {@code lowTo} cells, {@code mid} up to {@code midTo}, one block above.
     */
    private void trunk(int h, double lean, int last, int low, int lowTo, int mid, int midTo) {
        trunk(h, lean, roll() * Math.PI * 2, last, low, lowTo, mid, midTo);
    }

    /** The trunk leaning along a chosen azimuth {@code a}, so wind-shaped crowns lean towards their longer side. */
    private void trunk(int h, double lean, double a, int last, int low, int lowTo, int mid, int midTo) {
        double b = a + 1.2 + roll();
        int node = -1, px = 0, pz = 0, shift = 0;
        for (int t = 0; t <= last && t < h; t++) {
            double k = t / (double) Math.max(1, last);
            double s = lean * k * k, w = lean * 0.35 * StrictMath.sin(k * Math.PI);
            int cx = (int) Math.round(StrictMath.cos(a) * s + StrictMath.cos(b) * w);
            int cz = (int) Math.round(StrictMath.sin(a) * s + StrictMath.sin(b) * w);
            int g = t < lowTo ? low : t < midTo ? mid : THIN;
            // One step sideways at a time and never two rows running, so the column stays joined face to face and
            // never touches itself.
            if (t - shift > 1 && (cx != px || cz != pz)) {
                if (cx != px) px += Integer.signum(cx - px);
                else pz += Integer.signum(cz - pz);
                node = grow(node, px, t - 1, pz, g);
                shift = t;
            }
            node = grow(node, px, t, pz, g);
            stout[node] = true;
        }
    }

    /** Adds a cell to the skeleton under {@code from}; a cell already taken is handed back as it is. */
    private int grow(int from, int cx, int cy, int cz, int g) {
        if (Math.abs(cx) > R - 1 || Math.abs(cz) > R - 1 || cy < 0 || cy >= TALL - 2) return from;
        int i = at(cx, cy, cz);
        if (cellNode[i] != 0) return cellNode[i] - 1;
        if (nodes == nx.length) {
            int m = nodes * 2;
            nx = Arrays.copyOf(nx, m);
            ny = Arrays.copyOf(ny, m);
            nz = Arrays.copyOf(nz, m);
            np = Arrays.copyOf(np, m);
            girth = Arrays.copyOf(girth, m);
            stout = Arrays.copyOf(stout, m);
            bare = Arrays.copyOf(bare, m);
        }
        nx[nodes] = cx;
        ny[nodes] = cy;
        nz[nodes] = cz;
        np[nodes] = from;
        girth[nodes] = g;
        cellNode[i] = ++nodes;
        return nodes - 1;
    }

    /** The highest trunk cell at height {@code t}, or the trunk's top where it is shorter. The trunk comes first. */
    private int trunkNode(int t) {
        int best = 0;
        for (int i = 0; i < nodes; i++) {
            if (ny[i] <= t && ny[i] >= ny[best] && isTrunk(i)) best = i;
        }
        return best;
    }

    private int trunkLast = -1;

    /** Whether a cell belongs to the trunk itself: the unbroken run of cells drawn first. */
    private boolean isTrunk(int i) {
        if (trunkLast < 0) trunkLast = nodes - 1;
        return i <= trunkLast;
    }

    private int cellX(int t) {
        return nx[trunkNode(t)];
    }

    private int cellZ(int t) {
        return nz[trunkNode(t)];
    }

    /**
     * Draws a bough from a cell: it leaves at azimuth {@code az} and elevation {@code el}, runs {@code len} blocks
     * and ends at elevation {@code elEnd}, wandering a little. Gives its last cell; its cells are left in
     * {@link #path}.
     */
    private int limb(int from, double az, double el, double len, double elEnd, double wander) {
        double fx = nx[from], fy = ny[from], fz = nz[from];
        int node = from;
        pathLength = 0;
        path[pathLength++] = from;
        double drift = 0;
        for (double s = 0; s < len; s += 0.5) {
            double k = s / Math.max(0.5, len);
            double e = el + (elEnd - el) * k;
            drift += spread(wander);
            fx += 0.5 * StrictMath.cos(e) * StrictMath.cos(az + drift);
            fz += 0.5 * StrictMath.cos(e) * StrictMath.sin(az + drift);
            fy += 0.5 * StrictMath.sin(e);
            if (fx * fx + fz * fz > TIP_REACH * TIP_REACH + 0.5) break;
            int tx = (int) Math.round(fx), ty = (int) Math.round(fy), tz = (int) Math.round(fz);
            for (int guard = 0; guard < 6 && (nx[node] != tx || ny[node] != ty || nz[node] != tz); guard++) {
                int dx = tx - nx[node], dy = ty - ny[node], dz = tz - nz[node];
                int next;
                double ex = Math.abs(fx - nx[node]), ey = Math.abs(fy - ny[node]), ez = Math.abs(fz - nz[node]);
                if (dx != 0 && (ex >= ez || dz == 0) && (ex >= ey || dy == 0)) {
                    next = grow(node, nx[node] + Integer.signum(dx), ny[node], nz[node], THIN);
                } else if (dz != 0 && (ez >= ey || dy == 0)) {
                    next = grow(node, nx[node], ny[node], nz[node] + Integer.signum(dz), THIN);
                } else {
                    next = grow(node, nx[node], ny[node] + Integer.signum(dy), nz[node], THIN);
                }
                if (next == node) break;
                node = next;
                if (pathLength < path.length) path[pathLength++] = node;
            }
        }
        return node;
    }

    /** Makes a bough stout back to the trunk: its corners stay filled, so it reads as a thick arm. */
    private void markStout(int tip) {
        for (int i = tip; i >= 0 && !stout[i]; i = np[i]) stout[i] = true;
    }

    /** Leaves the end of a bough without its leaves ({@link #mantle}): a twig that shows against the sky. */
    private void markBare(int tip) {
        for (int i = tip, n = 0; i > trunkLast && n < 3; i = np[i], n++) bare[i] = true;
    }

    /** Gives the first {@code share} of the limb drawn last a plus-shaped girth, so an arm leaves its trunk thick. */
    private void thicken(double share) {
        for (int i = 1; i < pathLength * share; i++) if (girth[path[i]] == THIN) girth[path[i]] = PLUS;
    }

    /** The cell halfway back from a tip to where its limb left a thicker one. */
    private int path0(int tip) {
        int steps = 0;
        for (int i = tip; i > trunkLast; i = np[i]) steps++;
        int i = tip;
        for (int s = 0; s < steps * 2 / 5 && np[i] >= 0; s++) i = np[i];
        return i;
    }

    private int nearest(int[] way, int length, int t) {
        int best = way[0];
        for (int i = 0; i < length; i++) if (Math.abs(ny[way[i]] - t) < Math.abs(ny[best] - t)) best = way[i];
        return best;
    }

    // ---------------------------------------------------------------- the leaves

    /**
     * A flat plate of leaves along a bough, one block thick: it begins {@code bare} of the way out, is widest past
     * the middle and has a second, smaller layer on top where {@code second} says so. Side twigs hold it up.
     */
    private void plate(int from, int tip, double reachOut, double width, double bare, double second) {
        double ax = nx[from], az = nz[from], bx = nx[tip], bz = nz[tip];
        double len = StrictMath.hypot(bx - ax, bz - az);
        if (len < 1.2) {
            pad(bx, ny[tip], bz, 1.4, 0.7, 1.4, 0.3);
            return;
        }
        double ux = (bx - ax) / len, uz = (bz - az) / len;
        int[] way = path.clone();
        int wayLength = pathLength;
        double end = len + reachOut, begin = len * bare;
        double half = (end - begin) / 2, mid = begin + half;
        double wide = Math.max(1.2, len * width);
        long salt = next();
        for (int cz = -R + 1; cz < R; cz++) {
            for (int cx = -R + 1; cx < R; cx++) {
                double along = (cx - ax) * ux + (cz - az) * uz, across = Math.abs((cx - ax) * -uz + (cz - az) * ux);
                double u = (along - mid) / half, v = across / (wide * (0.75 + 0.25 * Math.min(1, Math.max(0, u + 1))));
                double d = Math.abs(u) > 1.3 ? 9 : u * u + v * v;
                double rim = 1.05 - 0.55 * SeedHash.rand01(SeedHash.hash(salt, cx, cz, 11));
                if (d > rim) continue;
                int cy = ny[tip];
                for (int i = 0; i < wayLength; i++) {
                    double back = (nx[way[i]] - ax) * ux + (nz[way[i]] - az) * uz;
                    if (back <= along + 0.5) cy = ny[way[i]];
                }
                leaf(cx, cy, cz);
                if (d < second * 0.55 * (0.5 + SeedHash.rand01(SeedHash.hash(salt, cx, cz, 12)))) leaf(cx, cy + 1, cz);
            }
        }
        double a = StrictMath.atan2(uz, ux);
        if (len > 4.5) {
            for (int s = -1; s <= 1; s += 2) {
                limb(way[Math.min(wayLength - 1, wayLength * (s < 0 ? 5 : 6) / 10)], a + s * 0.85, 0, wide * 0.6, 0, 0.1);
            }
        }
    }

    /** A rounded pad: flat below, domed above, the rim ragged by {@code rag}. */
    private void pad(double px, double py, double pz, double rx, double ry, double rz, double rag) {
        long salt = next();
        int y0 = (int) Math.floor(py - ry), y1 = (int) Math.ceil(py + ry);
        for (int cy = Math.max(0, y0); cy <= y1; cy++) {
            double v = (cy - py) / (cy < py ? ry * 0.7 : ry);
            for (int cz = (int) Math.floor(pz - rz); cz <= Math.ceil(pz + rz); cz++) {
                for (int cx = (int) Math.floor(px - rx); cx <= Math.ceil(px + rx); cx++) {
                    double a = (cx - px) / rx, b = (cz - pz) / rz;
                    double d = a * a + b * b + v * v;
                    if (d > 1.08 - rag * SeedHash.rand01(SeedHash.hash(salt + cy, cx, cz, 13))) continue;
                    leaf(cx, cy, cz);
                }
            }
        }
    }

    /** A billow of a broad-leaved crown: three pads of uneven size around a tip, so that no ball shows. */
    private void billow(int tip, double size) {
        pad(nx[tip], ny[tip] + 0.4, nz[tip], size, size * 0.68, size, 0.45);
        double a = roll() * Math.PI * 2;
        for (int i = 0; i < 2; i++) {
            double b = a + i * 2.4 + spread(0.5), far = size * 0.7;
            double s = size * (0.55 + 0.2 * roll());
            pad(nx[tip] + StrictMath.cos(b) * far, ny[tip] + spread(1.3), nz[tip] + StrictMath.sin(b) * far, s, s * 0.7, s, 0.45);
        }
    }

    /** A wide shallow dome open below: one leaf thick at the rim, {@code deep} at the middle. */
    private void dome(double px, double py, double pz, double wide, double deep, double rag) {
        long salt = next();
        for (int cz = (int) Math.floor(pz - wide); cz <= pz + wide + 1; cz++) {
            for (int cx = (int) Math.floor(px - wide); cx <= px + wide + 1; cx++) {
                double a = StrictMath.atan2(cz - pz, cx - px);
                double lobes = 1 + 0.09 * StrictMath.sin(3 * a + (salt & 7)) + 0.07 * StrictMath.sin(5 * a + (salt >> 4 & 7));
                double d = StrictMath.hypot(cx - px, cz - pz) / (wide * lobes);
                double rim = 1 - rag * 0.35 * SeedHash.rand01(SeedHash.hash(salt, cx, cz, 14));
                if (d > rim) continue;
                double up = deep * Math.sqrt(Math.max(0, 1 - d * d));
                int y0 = (int) Math.round(py - 0.6), y1 = (int) Math.round(py - 0.6 + up);
                for (int cy = y0; cy <= y1; cy++) leaf(cx, cy, cz);
            }
        }
    }

    private void leaf(int cx, int cy, int cz) {
        if (Math.abs(cx) > MOST_REACH || Math.abs(cz) > MOST_REACH || cy < 1 || cy >= MOST_HEIGHT) return;
        if (cx * cx + cz * cz > (MOST_REACH + 0.5) * (MOST_REACH + 0.5)) return;
        int i = at(cx, cy, cz);
        if (grid[i] == AIR) grid[i] = LEAF;
    }

    // ---------------------------------------------------------------- the wood

    /** Writes the skeleton and its girth over the leaves. */
    private void layWood() {
        int[] kids = new int[nodes];
        for (int i = 0; i < nodes; i++) if (np[i] >= 0) kids[np[i]]++;
        boolean[] cut = new boolean[nodes];
        for (int i = 0; i < nodes; i++) {
            int p = np[i];
            if (p < 0 || np[p] < 0 || stout[i] || stout[p] || kids[p] != 1 || cut[np[p]]) continue;
            int q = np[p];
            int turn = Math.abs(nx[i] - nx[q]) + Math.abs(ny[i] - ny[q]) + Math.abs(nz[i] - nz[q]);
            boolean straight = nx[i] - nx[q] == 2 * (nx[p] - nx[q]) && ny[i] - ny[q] == 2 * (ny[p] - ny[q])
                    && nz[i] - nz[q] == 2 * (nz[p] - nz[q]);
            if (turn == 2 && !straight) cut[p] = true;
        }
        for (int i = 0; i < nodes; i++) {
            if (cut[i]) continue;
            int g = girth[i];
            int r = g == THIN ? 0 : g == FIVE ? 2 : 1;
            byte axis = WOOD_Y;
            int p = np[i];
            if (r == 0 && p >= 0 && i > trunkLast) {
                if (cut[p]) p = np[p];
                int dx = Math.abs(nx[i] - nx[p]), dy = Math.abs(ny[i] - ny[p]), dz = Math.abs(nz[i] - nz[p]);
                axis = dx >= dz && dx > 0 && dx >= dy ? WOOD_X : dz > 0 && dz >= dy ? WOOD_Z : WOOD_Y;
            }
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (g == PLUS && dx != 0 && dz != 0) continue;
                    if (g == FIVE && Math.abs(dx) + Math.abs(dz) == 4) continue;
                    int k = at(nx[i] + dx, ny[i], nz[i] + dz);
                    if (!isWood(grid[k])) grid[k] = axis;
                }
            }
        }
        if (species == Species.STONE_PINE || species == Species.BAOBAB) softenLean();
        // Wood with wood on every side is the core of a thick trunk.
        for (int cy = 0; cy < TALL - 1; cy++) {
            for (int cz = -R + 1; cz < R; cz++) {
                for (int cx = -R + 1; cx < R; cx++) {
                    int i = at(cx, cy, cz);
                    if (!isWood(grid[i]) || !isWood(grid[i - 1]) || !isWood(grid[i + 1]) || !isWood(grid[i - SIDE])
                            || !isWood(grid[i + SIDE]) || !isWood(grid[at(cx, cy + 1, cz)])) continue;
                    grid[i] = CORE;
                }
            }
        }
        if (species != Species.PLANE) return;
        long salt = next();
        for (int i = 0; i < grid.length; i++) {
            if (grid[i] != WOOD_Y && grid[i] != WOOD_X && grid[i] != WOOD_Z) continue;
            int cy = i / (SIDE * SIDE), cz = i / SIDE % SIDE, cx = i % SIDE;
            double share = Math.min(0.55, 0.12 + cy * 0.05);
            if (SeedHash.rand01(SeedHash.hash(salt + cy / 2, cx, cz, 15)) < share) grid[i] = PALE;
        }
    }

    /**
     * Where a leaning trunk steps aside, the column it leaves goes on a block higher and the one it takes up begins a block
     * lower, so the lean reads as a bend and not as a stair. Wood only: the skeleton is as it was.
     */
    private void softenLean() {
        for (int i = 1; i <= trunkLast; i++) {
            int p = np[i];
            if (ny[i] != ny[p]) continue;
            column(nx[p], ny[p] + 1, nz[p], girth[p]);
            if (ny[i] > 0) column(nx[i], ny[i] - 1, nz[i], girth[i]);
        }
    }

    /** One row of a trunk of a girth, where no wood is yet. */
    private void column(int cx, int cy, int cz, int g) {
        int r = g == THIN ? 0 : g == FIVE ? 2 : 1;
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (g == PLUS && dx != 0 && dz != 0 || g == FIVE && Math.abs(dx) + Math.abs(dz) == 4) continue;
                int k = at(cx + dx, cy, cz + dz);
                if (!isWood(grid[k])) grid[k] = WOOD_Y;
            }
        }
    }

    /**
     * Covers the boughs: a leaf over a thin bough that already has leaves by it, and leaves all round the tip of one,
     * so that no log end shows at the rim of a crown. A bare bough (a dead stub) stays bare.
     */
    private void mantle() {
        int[] kids = new int[nodes];
        for (int i = 0; i < nodes; i++) if (np[i] >= 0) kids[np[i]]++;
        for (int i = trunkLast + 1; i < nodes; i++) {
            boolean end = kids[i] == 0;
            if (stout[i] && !end || bare[i] || species == Species.BAOBAB && !end) continue;
            int k = at(nx[i], ny[i], nz[i]);
            if (!isWood(grid[k])) continue;
            if (grid[k + 1] != LEAF && grid[k - 1] != LEAF && grid[k + SIDE] != LEAF && grid[k - SIDE] != LEAF) continue;
            if (roll() < 0.9) leaf(nx[i], ny[i] + 1, nz[i]);
            if (!end) continue;
            for (int d = 0; d < 4; d++) if (roll() < 0.85) leaf(nx[i] + (d - 1) % 2, ny[i], nz[i] + (2 - d) % 2);
        }
    }

    /** Counts every leaf's distance as the game does and drops the leaves too far from any log. */
    private byte[] countLeaves() {
        byte[] far = new byte[grid.length];
        int[] queue = new int[grid.length];
        int head = 0, tail = 0;
        for (int i = 0; i < grid.length; i++) if (isWood(grid[i])) queue[tail++] = i;
        int[] step = {1, -1, SIDE, -SIDE, SIDE * SIDE, -SIDE * SIDE};
        while (head < tail) {
            int i = queue[head++];
            if (far[i] == LEAF_STEPS) continue;
            for (int s : step) {
                int j = i + s;
                if (j < 0 || j >= grid.length || grid[j] != LEAF || far[j] != 0) continue;
                far[j] = (byte) (far[i] + 1);
                queue[tail++] = j;
            }
        }
        for (int i = 0; i < grid.length; i++) if (grid[i] == LEAF && far[i] == 0) grid[i] = AIR;
        return far;
    }

    // ---------------------------------------------------------------- the roots

    /** {@code count} ribs around the foot, {@code high} over the ground where they leave the trunk, {@code far} long. */
    private void roots(int count, int high, int far) {
        double a0 = roll() * Math.PI * 2;
        boolean[] taken = new boolean[SIDE * SIDE];
        int edge = girth[0] == FIVE ? 2 : girth[0] == THIN ? 0 : 1;
        for (int i = 0; i < count; i++) {
            double a = a0 + i * Math.PI * 2 / count + spread(0.25);
            int from = -1, px = 0, pz = 0, run = 0, most = far - (roll() < 0.35 ? 1 : 0);
            for (double s = 0.5; s < edge + far + 2.5 && run < Math.max(1, most); s += 0.5) {
                int cx = (int) Math.round(StrictMath.cos(a) * s), cz = (int) Math.round(StrictMath.sin(a) * s);
                if (cx == px && cz == pz || inFoot(cx, cz)) continue;
                int k = (cz + R) * SIDE + cx + R;
                if (taken[k]) break;
                taken[k] = true;
                int up = Math.max(1, (int) Math.round(high * (0.62 + 0.55 * roll()) * StrictMath.pow(1 - run / (double) Math.max(1, far), 1.4)));
                rootCells.add(new int[]{cx, cz, up, from});
                from = rootCells.size() - 1;
                px = cx;
                pz = cz;
                run++;
                a += spread(0.3);
            }
        }
    }

    /**
     * The foot of a slender tree: its root collar shows on {@code count} of the stem's four sides, one block out and never
     * farther, up to {@code high} blocks tall.
     */
    private void toes(int count, int high) {
        int from = pick(4);
        for (int i = 0; i < count; i++) {
            int d = from + i & 3;
            rootCells.add(new int[]{(d - 1) % 2, (2 - d) % 2, 1 + pick(high), -1});
        }
    }

    private boolean inFoot(int cx, int cz) {
        int g = girth[0], ax = Math.abs(cx), az = Math.abs(cz);
        if (g == THIN) return ax + az == 0;
        if (g == PLUS) return ax + az <= 1;
        if (g == THREE) return ax <= 1 && az <= 1;
        return ax <= 2 && az <= 2 && ax + az < 4;
    }

    /** The ground a tree stands on: the first free cell over a column, in the shape's own height (0 on level ground). */
    public interface Ground {
        int top(int dx, int dz);
    }

    /** Takes one block of a root or of the trunk's foot below its first layer. */
    public interface Sink {
        void put(int dx, int dy, int dz);
    }

    /**
     * Fits the foot and the roots to the ground, in the shape's own coordinates. The trunk's columns are carried down
     * to their own ground. A root lies on the ground of each column it crosses, never higher than the cell before it;
     * it ends where the ground climbs over it, and where the ground falls away more than {@code 3} blocks. Asks the
     * ground only within the roots' own columns, so any chunk works out the same answer alone.
     */
    public void layRoots(Ground ground, Sink sink) {
        for (int i = 0; i < footX.length; i++) {
            for (int cy = -1; cy >= ground.top(footX[i], footZ[i]) && cy >= -4; cy--) sink.put(footX[i], cy, footZ[i]);
        }
        int[] top = new int[rootX.length];
        for (int i = 0; i < rootX.length; i++) {
            top[i] = Integer.MIN_VALUE;
            int before = rootFrom[i] < 0 ? 4 : top[rootFrom[i]];
            if (before == Integer.MIN_VALUE) continue;
            int g = ground.top(rootX[i], rootZ[i]);
            int own = Math.min(g + rootHigh[i], before);
            if (own <= g || before - own > 3 && rootFrom[i] >= 0 || g < -5) continue;
            top[i] = own;
            for (int cy = g; cy < own; cy++) sink.put(rootX[i], cy, rootZ[i]);
        }
    }

    // ---------------------------------------------------------------- small things

    private static int at(int cx, int cy, int cz) {
        return (cy * SIDE + cz + R) * SIDE + cx + R;
    }

    private long next() {
        dice += 0x9E3779B97F4A7C15L;
        return SeedHash.mix(dice);
    }

    private double roll() {
        return SeedHash.rand01(next());
    }

    /** Even between minus and plus {@code by}. */
    private double spread(double by) {
        return (roll() * 2 - 1) * by;
    }

    private int pick(int n) {
        return (int) (roll() * n);
    }
}
