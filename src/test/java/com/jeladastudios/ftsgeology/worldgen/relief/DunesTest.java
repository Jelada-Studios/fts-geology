// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The deserts' sand seas (Dunes, round 406): how high and how steep a dune is, and that it is a plain function of the place. */
class DunesTest {

    private static final long SEED = 12345L;

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @AfterEach
    void close() {
        Relief.close();
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    private interface Shape {
        double at(double u, double v);
    }

    /** The slopes down the wind (negative on a lee face), blocks a block, where the dune is over a block high. */
    private static List<Double> slopes(Shape s, boolean lee) {
        List<Double> out = new ArrayList<>();
        for (int u = 0; u < 900; u += 2) {
            for (int v = 0; v < 900; v += 9) {
                if (s.at(u, v) < 1.0) continue;
                double du = (s.at(u + 1, v) - s.at(u - 1, v)) / 2;
                if (lee ? du < -0.3 : du > 0.03) out.add(Math.abs(du));
            }
        }
        Collections.sort(out);
        return out;
    }

    private static double median(List<Double> v) {
        assertTrue(v.size() > 200, "too few: " + v.size());
        return v.get(v.size() / 2);
    }

    @Test
    void aBackIsGentleAndASlipFaceStandsAtTheAngleOfRest() {
        Shape cross = (u, v) -> Dunes.transverse(SEED, u, v, 0.9), single = (u, v) -> Dunes.barchans(SEED, u, v, 0.4);
        assertEquals(0.12, median(slopes(cross, false)), 0.05);
        assertEquals(0.14, median(slopes(single, false)), 0.06);
        assertEquals(Dunes.SLIP, median(slopes(cross, true)), 0.12);
        assertEquals(Dunes.SLIP, median(slopes(single, true)), 0.12);
    }

    /** The steepest a column lies over its neighbours, over a field, where the dune's height is in the given band. */
    private static double steepest(Shape s, double from, double to, double share) {
        List<Double> out = new ArrayList<>();
        for (int u = 0; u < 900; u += 3) {
            for (int v = 0; v < 900; v += 3) {
                double h = s.at(u, v);
                if (h < from || h > to) continue;
                out.add(Math.hypot((s.at(u + 1, v) - s.at(u - 1, v)) / 2, (s.at(u, v + 1) - s.at(u, v - 1)) / 2));
            }
        }
        Collections.sort(out);
        assertTrue(out.size() > 200, "too few: " + out.size());
        return out.get((int) (share * (out.size() - 1)));
    }

    /** Loose sand holds no edge: a foot runs out onto the flat, and only a slip face is steep, never by a block a block. */
    @Test
    void aFootRunsOutFlatAndNoSideIsAWall() {
        Shape cross = (u, v) -> Dunes.transverse(SEED, u, v, 0.9), single = (u, v) -> Dunes.barchans(SEED, u, v, 0.4),
                ridge = (u, v) -> Dunes.seifs(SEED, u, v, 1.0);
        for (Shape s : new Shape[] {cross, single, ridge}) {
            assertTrue(steepest(s, 0.02, 0.2, 0.9) < 0.12, "a foot at " + steepest(s, 0.02, 0.2, 0.9));
            assertTrue(steepest(s, 0.02, 20, 0.995) < 0.8, "a wall at " + steepest(s, 0.02, 20, 0.995));
        }
        // A ridge along the wind has no slip face: ten to fifteen degrees either side.
        assertTrue(steepest(ridge, 1, 20, 0.95) < 0.28, "a ridge's side at " + steepest(ridge, 1, 20, 0.95));
    }

    /** The lee side comes down from the crest without a jump, half a block a column on its face, and to the ground at its length. */
    @Test
    void aLeeSideBendsOverFallsByHalfStepsAndFlattens() {
        for (double high : new double[] {0.5, 1.5, 3.0, 6.0, 7.5}) {
            double last = high, most = 0;
            for (double b = 0; b <= Dunes.leeLength(high) + 2; b += 0.25) {
                double h = Dunes.lee(high, b), fall = (last - h) / 0.25;
                assertTrue(fall >= -1e-9 && fall <= Dunes.SLIP + 1e-9, "falls by " + fall + " at " + b + " of " + high);
                most = Math.max(most, fall);
                last = h;
            }
            assertEquals(0.0, Dunes.lee(high, Dunes.leeLength(high)), 1e-6);
            if (high >= 3.0) assertEquals(Dunes.SLIP, most, 1e-6);
        }
    }

    @Test
    void aRidgeRunsAlongTheWind() {
        // Followed down the wind from its crest, a ridge is still there hundreds of blocks on, a little to the side.
        int kept = 0, begun = 0;
        for (int v0 = 0; v0 < 3000; v0 += 15) {
            if (Dunes.seifs(SEED, 0, v0, 1.0) < 4.5) continue;
            begun++;
            double v = v0;
            int u = 0;
            for (; u < 400; u += 4) {
                double best = v;
                for (double w = v - 4; w <= v + 4; w++) if (Dunes.seifs(SEED, u, w, 1.0) > Dunes.seifs(SEED, u, best, 1.0)) best = w;
                v = best;
                if (Dunes.seifs(SEED, u, v, 1.0) < 1.5) break;
            }
            if (u >= 400) kept++;
        }
        assertTrue(begun > 20 && kept > 0.75 * begun, kept + " of " + begun);
    }

    @Test
    void aDuneIsNeverHigherThanItsMostNorLowerThanTheGround() {
        double most = 0;
        for (int x = -6000; x < 6000; x += 17) {
            for (int z = -6000; z < 6000; z += 301) {
                double h = Dunes.height(SEED, x, z, 1.0);
                assertTrue(h >= 0.0 && h <= Dunes.HIGHEST, "height " + h);
                most = Math.max(most, h);
                assertEquals(0.0, Dunes.height(SEED, x, z, Dunes.LEAST), 0.0);
            }
        }
        assertTrue(most > 5.5, "most " + most);
    }

    private static void open() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        Relief.open(SEED, Relief.widen(GeologyParams.defaults().scaled(2.5)));
    }

    /** With no climate read, a country is as wet as can be: the sand seas ask the biomes nothing and lie nowhere. */
    @Test
    void thereIsNoneOutsideADesertNorInAnOlderWorld() {
        open();
        Dunes.open((x, z, ground) -> true, List.of());
        for (int x = 0; x < 4000; x += 97) assertEquals(0.0, Dunes.over(x, 3 * x, 80.0), 0.0);
        dry();
        Dunes.open((x, z, ground) -> false, List.of());
        for (int x = 0; x < 4000; x += 97) assertEquals(0.0, Dunes.over(x, 3 * x, 80.0), 0.0);
        WorldgenRevision.setForTests(WorldgenRevision.SAND_ROOFS);
        Dunes.open((x, z, ground) -> true, List.of());
        for (int x = 0; x < 4000; x += 97) assertEquals(0.0, Dunes.over(x, 3 * x, 80.0), 0.0);
    }

    /** A climate hot and dry everywhere. */
    private static void dry() {
        var hot = net.minecraft.world.level.levelgen.DensityFunctions.constant(1.0);
        var none = net.minecraft.world.level.levelgen.DensityFunctions.zero();
        Relief.climate(new net.minecraft.world.level.biome.Climate.Sampler(hot, none, none, none, none, none, List.of()));
    }

    @Test
    void theLimitEndsAtTheDesertsEdgeAndHasNoStep() {
        open();
        dry();
        // A desert's edge running askew across the nodes, in country of the world's own.
        int[] box = field();
        int x0 = box[0], z0 = box[1];
        Dunes.open((x, z, ground) -> x - x0 + 0.37 * (z - z0) > 0, List.of());
        double seen = 0;
        for (int z = z0 - 200; z < z0 + 200; z += 23) {
            double last = -1;
            for (int x = x0 - 300; x < x0 + 300; x++) {
                double l = Dunes.limit(x, z);
                if (x - x0 + 0.37 * (z - z0) < -Dunes.NODE) assertEquals(0.0, l, 0.0, "outside at " + x + ", " + z);
                // No jump at a chunk's edge, a node's or a tile's.
                if (last >= 0) assertTrue(Math.abs(l - last) < 0.08, "steps by " + (l - last) + " at " + x + ", " + z);
                last = l;
                seen = Math.max(seen, l);
            }
        }
        assertTrue(seen > 0.8, "no sand: " + seen);
    }

    /** The same column whoever asks first, and whatever was asked before. */
    @Test
    void aColumnAnswersTheSameInAnyOrder() {
        open();
        dry();
        int[] box = field();
        Dunes.open((x, z, ground) -> true, List.of());
        double[] first = new double[64 * 64];
        for (int k = 0; k < first.length; k++) first[k] = Dunes.over(box[0] + 5 * (k / 64), box[1] + 5 * (k % 64), 90.0);
        Dunes.clear();
        double most = 0;
        for (int k = first.length - 1; k >= 0; k--) {
            assertEquals(first[k], Dunes.over(box[0] + 5 * (k / 64), box[1] + 5 * (k % 64), 90.0), 0.0);
            most = Math.max(most, first[k]);
        }
        assertTrue(most > 1.0, "no dune: " + most);
    }

    /** A village's chunk and the ground its houses take lie flat; the sand comes back past them without a step. */
    @Test
    void whatIsBuiltStandsInAClearing() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        open();
        dry();
        int[] box = field();
        // A grid with one cell's chunk in the field: its own answer picks which.
        var grid = new net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement(16, 15,
                net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType.LINEAR, 7);
        var at = grid.getPotentialStructureChunk(SEED, box[0] >> 4, box[1] >> 4);
        int mx = at.getMiddleBlockX(), mz = at.getMiddleBlockZ();
        Dunes.open((x, z, ground) -> true, List.of(new Dunes.Built(grid, (cx, cz) -> cx == at.x && cz == at.z, 60, 100)));
        double last = -1;
        for (int d = 0; d < 260; d++) {
            double l = Dunes.limit(mx + d, mz);
            if (d < 34) assertTrue(l < Dunes.LEAST, "sand at " + d);
            if (last >= 0) assertTrue(Math.abs(l - last) < 0.08, "steps by " + (l - last) + " at " + d);
            last = l;
        }
        double with = 0, without = 0;
        for (int d = -120; d <= 120; d += 8) for (int e = -120; e <= 120; e += 8) with += Dunes.limit(mx + d, mz + e);
        Dunes.open((x, z, ground) -> true, List.of(new Dunes.Built(grid, (cx, cz) -> false, 60, 100)));
        for (int d = -120; d <= 120; d += 8) for (int e = -120; e <= 120; e += 8) without += Dunes.limit(mx + d, mz + e);
        assertTrue(with <= without, "a clearing added sand");
    }

    /** No sand on a hot spring's chunk, of those the seed rolls for in any country. */
    @Test
    void noDuneStandsOnAHotSpring() {
        open();
        dry();
        Dunes.open((x, z, ground) -> true, List.of());
        int seen = 0;
        for (int cx = -300; cx < 300; cx++) {
            for (int cz = -300; cz < 300; cz++) {
                if (com.jeladastudios.ftsgeology.worldgen.SpringClaims.roll(SEED, cx, cz) >= 0.003) continue;
                int[] s = com.jeladastudios.ftsgeology.worldgen.SpringClaims.site(SEED, cx, cz);
                assertTrue(Dunes.limit(s[0], s[1]) < Dunes.LEAST, "sand at " + s[0] + ", " + s[1]);
                if (++seen >= 200) return;
            }
        }
        assertTrue(seen > 50, "rolled " + seen);
    }

    /** The middle of a stretch of gentle country with sand to spare, the first found out from the origin. */
    private static int[] field() {
        Dunes.open((x, z, ground) -> true, List.of());
        for (int r = 0; r < 40000; r += 800) {
            for (int s = -1; s <= 1; s += 2) {
                int x = s * r, z = 3 * r / 2;
                if (ReliefGround.coarseAt(x, z) < 70 || Dunes.supply(SEED, x, z) < 0.9) continue;
                boolean whole = true;
                for (int a = -100; a <= 100 && whole; a += 50) for (int b = -100; b <= 100 && whole; b += 50) whole = Dunes.limit(x + a, z + b) > 0.9;
                if (whole) return new int[] {x, z};
            }
        }
        throw new AssertionError("no gentle country found");
    }
}
