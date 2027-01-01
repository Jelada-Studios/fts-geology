// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Age;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the big trees stand: groves here and there in the land that suits a species, the closed woods of the trees that
 * turn in autumn, and a single old tree now and then outside them. Pure: the answer comes from the seed, the place and what {@link Land} says of the climate, never
 * from a block, so every chunk works out the same trees by itself.
 *
 * <h2>The rule</h2>
 * <ul>
 *   <li><b>Groves.</b> The world is laid out in cells of {@link Habit#groveCell} blocks for each species. A cell may
 *       hold one grove, its middle well inside the cell. The grove is there with the chance of the habit times how
 *       well the land at its middle suits. Inside, trees stand on a shaken lattice of {@link Habit#gap} blocks; the
 *       rim is uneven and thins out.</li>
 *   <li><b>Woods.</b> Larch, aspen and maple have no groves: they fill the larch and the autumn forests, whose places
 *       {@link WoodStands} says, on a shaken lattice as a grove's but closer, and thin out over the wood's rim.</li>
 *   <li><b>Single trees.</b> A coarser lattice of {@link Habit#loneCell} blocks, each cell with one place and a
 *       chance. They are old trees nearly always.</li>
 *   <li><b>Room.</b> Of two places nearer than {@link #room} blocks the one with the lower lot is dropped, whether or
 *       not the other one is in the end planted.</li>
 * </ul>
 * The ground (soil, slope, water, buildings) is asked by the caller, tree by tree, after this.
 */
public final class TreeStands {

    private TreeStands() {}

    /** The nearest two giants may stand to each other; the slender trees that turn stand closer. */
    public static final int ROOM = 7;

    /** The nearest two trees of these species may stand to each other: the greater of what either asks for. */
    public static int room(Species a, Species b) {
        return Math.max(room(a), room(b));
    }

    private static int room(Species s) {
        return switch (s) {
            case LARCH, ASPEN -> 4;
            case MAPLE -> 6;
            default -> ROOM;
        };
    }

    /** How a species lives: groves and single trees. A cell of 0 means it has none of that kind. */
    public record Habit(int groveCell, double groveChance, int groveFrom, int groveTo, int gap, double fill,
                        double old, double young, int loneCell, double loneChance) {}

    /** The habit of each species. */
    public static Habit habit(Species s) {
        return switch (s) {
            case CEDAR -> new Habit(320, 0.55, 28, 64, 15, 0.74, 0.35, 0.25, 128, 0.35);
            case SEQUOIA -> new Habit(640, 0.60, 34, 60, 17, 0.78, 0.45, 0.20, 0, 0);
            // Planes follow the water: the caller's land is 0 away from a bank, so single places make the row.
            case PLANE -> new Habit(0, 0, 0, 0, 0, 0, 0.45, 0.15, 20, 0.60);
            case STONE_PINE -> new Habit(288, 0.60, 30, 70, 15, 0.70, 0.45, 0.15, 112, 0.30);
            case BAOBAB -> new Habit(448, 0.35, 18, 30, 19, 0.75, 0.40, 0.20, 88, 0.55);
            // The trees that turn have woods of their own (WoodStands); outside them a stray one, and mostly none.
            case LARCH -> new Habit(0, 0, 0, 0, 6, 0.92, 0.42, 0.18, 176, 0.10);
            case ASPEN -> new Habit(0, 0, 0, 0, 5, 0.86, 0.35, 0.25, 0, 0);
            case MAPLE -> new Habit(0, 0, 0, 0, 8, 0.90, 0.42, 0.20, 208, 0.12);
        };
    }

    /** What the climate of a place is to a species. */
    public interface Land {
        /** How well a place suits, 0 (never) to 1. Must depend on the seed and the place alone. */
        double suits(Species species, int x, int z);

        /**
         * How closely a species' own wood stands at a place, 0 (none) to 1 (closed): for the trees that turn, which have
         * woods for groves. Must depend on the seed and the place alone.
         */
        default double wood(Species species, int x, int z) {
            return suits(species, x, z);
        }

        /** Whether a species' woods reach into a box at all: a cheap no for most of the world. */
        default boolean woods(Species species, int x0, int z0, int x1, int z1) {
            return true;
        }

        /** What the chance of a grove and of a single tree is multiplied by, 1 as designed; 0 for none of the species. */
        default double share(Species species) {
            return 1;
        }
    }

    /** One tree: where its trunk stands, which ready shape it has and how that is turned. */
    public record Stand(int x, int z, Species species, Age age, int variant, int turn, long lot, boolean grove) {
        public TreeShape shape() {
            return TreeShape.ready(species, age, variant, com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.TIERED_LARCH));
        }
    }

    /** The big trees with their trunk in the box, both ends within it, in an order that is the same for every caller. */
    public static List<Stand> in(long seed, int x0, int z0, int x1, int z1, Land land) {
        List<Stand> all = new ArrayList<>();
        for (Species s : Species.values()) {
            if (land.share(s) <= 0) continue;
            Habit h = habit(s);
            if (s.autumn() && land.woods(s, x0 - ROOM, z0 - ROOM, x1 + ROOM, z1 + ROOM)) {
                wood(seed, s, h, x0 - ROOM, z0 - ROOM, x1 + ROOM, z1 + ROOM, land, all);
            }
            if (h.groveCell() > 0) groves(seed, s, h, x0 - ROOM, z0 - ROOM, x1 + ROOM, z1 + ROOM, land, all);
            if (h.loneCell() > 0) lone(seed, s, h, x0 - ROOM, z0 - ROOM, x1 + ROOM, z1 + ROOM, land, all);
        }
        // By squares of a giant's room, so a wide box asks each tree of its neighbours only.
        java.util.Map<Long, List<Stand>> near = new java.util.HashMap<>();
        for (Stand a : all) near.computeIfAbsent(square(a.x, a.z, 0, 0), k -> new ArrayList<>()).add(a);
        List<Stand> out = new ArrayList<>();
        for (Stand a : all) {
            if (a.x < x0 || a.x > x1 || a.z < z0 || a.z > z1) continue;
            boolean room = true;
            for (int i = 0; i < 9 && room; i++) {
                for (Stand b : near.getOrDefault(square(a.x, a.z, i / 3 - 1, i % 3 - 1), List.of())) {
                    if (a == b || b.lot <= a.lot) continue;
                    int dx = a.x - b.x, dz = a.z - b.z, r = room(a.species, b.species);
                    if (dx * dx + dz * dz < r * r) {
                        room = false;
                        break;
                    }
                }
            }
            if (room) out.add(a);
        }
        out.sort((a, b) -> Long.compare(b.lot, a.lot));
        // Where two groves of a species overlap both ask for the same places: the first grove's tree stands. The groves
        // are gone through in one order, so every caller keeps the same one.
        for (int i = out.size() - 1; i > 0; i--) {
            if (out.get(i).x == out.get(i - 1).x && out.get(i).z == out.get(i - 1).z) out.remove(i);
        }
        return out;
    }

    private static long square(int x, int z, int i, int j) {
        return (long) (Math.floorDiv(x, ROOM) + i) << 32 | Math.floorDiv(z, ROOM) + j & 0xFFFFFFFFL;
    }

    private static final long GROVE = 0x67726F7665L, TREE = 0x74726565L, LONE = 0x6C6F6E65L;

    private static void groves(long seed, Species s, Habit h, int x0, int z0, int x1, int z1, Land land, List<Stand> out) {
        int cell = h.groveCell(), far = (int) Math.ceil(h.groveTo() * 1.25);
        for (int gz = Math.floorDiv(z0 - far, cell); gz <= Math.floorDiv(z1 + far, cell); gz++) {
            for (int gx = Math.floorDiv(x0 - far, cell); gx <= Math.floorDiv(x1 + far, cell); gx++) {
                long g = SeedHash.hash(seed, gx, gz, GROVE + s.ordinal());
                int mx = gx * cell + (int) (cell * (0.2 + 0.6 * SeedHash.rand01(SeedHash.mix(g + 1))));
                int mz = gz * cell + (int) (cell * (0.2 + 0.6 * SeedHash.rand01(SeedHash.mix(g + 2))));
                double radius = h.groveFrom() + (h.groveTo() - h.groveFrom()) * SeedHash.rand01(SeedHash.mix(g + 3));
                double most = radius * 1.25;
                if (mx + most < x0 || mx - most > x1 || mz + most < z0 || mz - most > z1) continue;
                double chance = h.groveChance() * land.share(s), throwOf = SeedHash.rand01(SeedHash.mix(g + 4));
                if (throwOf >= chance || throwOf >= chance * land.suits(s, mx, mz)) continue;
                double lobe = SeedHash.rand01(SeedHash.mix(g + 5)) * Math.PI * 2;
                int gap = h.gap(), fx = (int) Math.max(x0, mx - most), tx = (int) Math.min(x1, mx + most + 1);
                int fz = (int) Math.max(z0, mz - most), tz = (int) Math.min(z1, mz + most + 1);
                for (int cz = Math.floorDiv(fz, gap); cz <= Math.floorDiv(tz, gap); cz++) {
                    for (int cx = Math.floorDiv(fx, gap); cx <= Math.floorDiv(tx, gap); cx++) {
                        long t = SeedHash.hash(seed, cx, cz, TREE + s.ordinal());
                        int x = cx * gap + (int) (gap * (0.1 + 0.8 * SeedHash.rand01(SeedHash.mix(t + 1))));
                        int z = cz * gap + (int) (gap * (0.1 + 0.8 * SeedHash.rand01(SeedHash.mix(t + 2))));
                        if (x < x0 || x > x1 || z < z0 || z > z1) continue;
                        double a = StrictMath.atan2(z - mz, x - mx);
                        double edge = radius * (1 + 0.16 * StrictMath.sin(2 * a + lobe) + 0.09 * StrictMath.sin(5 * a + lobe * 3));
                        double d = StrictMath.hypot(x - mx, z - mz) / edge;
                        if (d > 1) continue;
                        double keep = h.fill() * (d < 0.6 ? 1 : 1 - (d - 0.6) * 1.6);
                        double die = SeedHash.rand01(SeedHash.mix(t + 3));
                        // The die first: the land is the dear question.
                        if (die >= keep || die >= keep * land.suits(s, x, z)) continue;
                        // The old ones stand in the middle, the young ones at the rim.
                        double age = SeedHash.rand01(SeedHash.mix(t + 4));
                        double old = h.old() * (1.3 - 0.8 * d), young = h.young() * (0.5 + d);
                        out.add(stand(x, z, s, age < old ? Age.OLD : age > 1 - young ? Age.YOUNG : Age.GROWN, t, true));
                    }
                }
            }
        }
    }

    /**
     * The trees of a species' own woods in a box: one to each square of a shaken lattice, where the wood is closed. The
     * young ones stand at its rim and in its openings, where there is light, the old ones within.
     */
    private static void wood(long seed, Species s, Habit h, int x0, int z0, int x1, int z1, Land land, List<Stand> out) {
        int gap = h.gap();
        for (int cz = Math.floorDiv(z0, gap); cz <= Math.floorDiv(z1, gap); cz++) {
            for (int cx = Math.floorDiv(x0, gap); cx <= Math.floorDiv(x1, gap); cx++) {
                long t = SeedHash.hash(seed, cx, cz, TREE + s.ordinal());
                int x = cx * gap + (int) (gap * (0.05 + 0.9 * SeedHash.rand01(SeedHash.mix(t + 1))));
                int z = cz * gap + (int) (gap * (0.05 + 0.9 * SeedHash.rand01(SeedHash.mix(t + 2))));
                if (x < x0 || x > x1 || z < z0 || z > z1) continue;
                double die = SeedHash.rand01(SeedHash.mix(t + 3));
                if (die >= h.fill()) continue;
                double close = land.wood(s, x, z);
                if (die >= h.fill() * close) continue;
                double age = SeedHash.rand01(SeedHash.mix(t + 4));
                double old = h.old() * (0.4 + 0.6 * close), young = h.young() * (2 - close);
                out.add(stand(x, z, s, age < old ? Age.OLD : age > 1 - young ? Age.YOUNG : Age.GROWN, t, true));
            }
        }
    }

    private static void lone(long seed, Species s, Habit h, int x0, int z0, int x1, int z1, Land land, List<Stand> out) {
        int cell = h.loneCell();
        for (int cz = Math.floorDiv(z0, cell); cz <= Math.floorDiv(z1, cell); cz++) {
            for (int cx = Math.floorDiv(x0, cell); cx <= Math.floorDiv(x1, cell); cx++) {
                long t = SeedHash.hash(seed, cx, cz, LONE + s.ordinal());
                int x = cx * cell + (int) (cell * SeedHash.rand01(SeedHash.mix(t + 1)));
                int z = cz * cell + (int) (cell * SeedHash.rand01(SeedHash.mix(t + 2)));
                if (x < x0 || x > x1 || z < z0 || z > z1) continue;
                double chance = h.loneChance() * land.share(s), die = SeedHash.rand01(SeedHash.mix(t + 3));
                if (die >= chance || die >= chance * land.suits(s, x, z)) continue;
                double age = SeedHash.rand01(SeedHash.mix(t + 4));
                // The planes of a bank are of every age; elsewhere a tree alone is a survivor.
                Age a = s == Species.PLANE ? age < h.old() ? Age.OLD : age > 1 - h.young() ? Age.YOUNG : Age.GROWN
                        : age < 0.8 ? Age.OLD : Age.GROWN;
                out.add(stand(x, z, s, a, t, false));
            }
        }
    }

    private static Stand stand(int x, int z, Species s, Age age, long t, boolean grove) {
        long k = SeedHash.mix(t + 7);
        return new Stand(x, z, s, age, (int) (k & TreeShape.VARIANTS - 1), (int) (k >>> 8 & 3), SeedHash.mix(t + 9), grove);
    }
}
