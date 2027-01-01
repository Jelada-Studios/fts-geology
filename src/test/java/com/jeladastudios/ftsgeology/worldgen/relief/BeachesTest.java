// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The quiet coasts' wide beaches (Beaches, round 405): the height curve, the quiet, the width, and a world's shore. */
class BeachesTest {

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

    private static void open(int revision) {
        WorldgenRevision.setForTests(revision);
        Relief.open(SEED, Relief.widen(GeologyParams.defaults().scaled(2.5)));
    }

    @Test
    void theCurveAlwaysRisesAndMeetsTheGroundAtItsEnds() {
        for (double k = 1.0; k <= Beaches.STRETCH; k += 0.1) {
            double last = Beaches.curve(-Beaches.REACH_DOWN - 1, k);
            for (double t = -Beaches.REACH_DOWN - 0.99; t <= Beaches.REACH_UP + 1; t += 0.01) {
                double v = Beaches.curve(t, k);
                assertTrue(v > last, "falls at " + t + ", " + k);
                assertTrue(v - last < 0.03, "steps at " + t + ", " + k);
                last = v;
            }
            assertEquals(0.0, Beaches.curve(0.0, k), 1e-9);
            assertEquals(Beaches.REACH_UP, Beaches.curve(Beaches.REACH_UP, k), 1e-9);
            assertEquals(-Beaches.REACH_DOWN, Beaches.curve(-Beaches.REACH_DOWN, k), 1e-9);
        }
    }

    @Test
    void theWaterStaysWhereItWas() {
        for (double g = 40; g < 90; g += 0.07) {
            for (double share : new double[]{0.0, 0.3, 1.0}) {
                for (double steep : new double[]{0.0, 0.07, 0.2, 0.6}) {
                    assertEquals(g < Beaches.WATER, Beaches.shaped(g, share, steep) < Beaches.WATER, "ground " + g);
                }
            }
        }
    }

    @Test
    void aBoundarysGripLeavesNoQuiet() {
        double[] f = new double[LargeForm.FIELDS];
        assertEquals(1.0, Beaches.quiet(f), 1e-9);
        f[LargeForm.ARC] = 0.5;
        assertEquals(0.0, Beaches.quiet(f), 1e-9);
        assertEquals(0.0, Beaches.width(SEED, 100, 200, 0.0), 1e-9);
    }

    @Test
    void aQuietBeachIsTwentyToSixtyBlocksWide() {
        double least = 1e9, most = 0;
        for (int x = 0; x < 20000; x += 37) {
            double w = Beaches.width(SEED, x, 3 * x, 1.0);
            least = Math.min(least, w);
            most = Math.max(most, w);
        }
        assertTrue(least > 14 && least < 27, "least " + least);
        assertTrue(most < 66 && most > 50, "most " + most);
    }

    @Test
    void aTileAndAColumnAgreeAndATilesEdgeIsSmooth() {
        open(WorldgenRevision.CURRENT);
        // A quiet, steep shore: the line between two tiles runs through it at x = -6144.
        for (int z = -23040; z < -22784; z += 16) {
            double left = ReliefGround.tileAt(-6145, z).heightAt(-6145, z), right = ReliefGround.tileAt(-6144, z).heightAt(-6144, z);
            assertTrue(Math.abs(left - right) < 1.0, "a step at the tiles' edge, z " + z);
            assertEquals(ReliefGround.exactAt(-6144, z), right, 0.75, "z " + z);
        }
    }

    @Test
    void aSteepQuietShoreHasItsBeachAndADuneStandsNoHigherThanItsMost() {
        // Two shores of quiet coasts, one low and one steep: sand from the water back, and none far inland.
        open(WorldgenRevision.CURRENT);
        int sand = 0;
        for (int x = -20608; x < -20352; x += 4) {
            for (int z = 13952; z < 14208; z += 4) {
                double g = ReliefGround.groundAt(x, z);
                double d = Beaches.dune(x, z, g, 1.0);
                assertTrue(d >= 0.0 && d <= Beaches.DUNE, "dune " + d);
                if (!Beaches.beach(x, z)) continue;
                sand++;
                assertTrue(g < Beaches.WATER + Beaches.SAND_RISE, "sand at " + g);
                assertTrue(Beaches.offSea(x, z, 100) <= Beaches.WIDTH_MAX + 5.0, "sand far from the sea");
            }
        }
        assertTrue(sand > 200, "sand " + sand);
    }

    @Test
    void aSmallIslandKeepsItsGreenCoreAndItsSandLow() {
        // An island some sixty blocks across, off a quiet and once wooded coast.
        open(WorldgenRevision.CURRENT);
        int land = 0, sand = 0, high = 0, core = 0;
        for (int x = -4664; x < -4528; x += 2) {
            for (int z = -21156; z < -21104; z += 2) {
                double t = ReliefGround.groundAt(x, z) - Beaches.WATER;
                if (t < 0.0) continue;
                land++;
                boolean beach = Beaches.beach(x, z);
                double off = Beaches.offSea(x, z, 100), broad = Beaches.breadth(x, z, 240);
                assertTrue(broad < 160, "breadth " + broad);
                if (off > 0.26 * broad) core++;
                if (!beach) continue;
                sand++;
                if (t > Beaches.SAND_TOP + 2 * Beaches.SAND_WANDER) high++;
                assertTrue(off <= Beaches.OF_BREADTH * broad + 1e-6, "sand " + off + " in on land " + broad + " broad");
            }
        }
        assertTrue(land > 400, "land " + land);
        assertTrue(core > land / 5, "core " + core + " of " + land);
        assertTrue(sand > land / 8 && sand < 3 * land / 4, "sand " + sand + " of " + land);
        assertTrue(high < sand / 8, "high sand " + high + " of " + sand);
    }

    @Test
    void aLongCoastIsAsBroadAsAsked() {
        open(WorldgenRevision.CURRENT);
        assertEquals(240.0, Beaches.breadth(-20250, 14500, 240), 1e-9);
    }

    @Test
    void theGroundIsTheSameWhateverWasAskedBefore() {
        // The nodes are filled by whoever comes first: a tile's own columns, a lone column, a beach asked for from far off.
        open(WorldgenRevision.CURRENT);
        double[] tile = new double[256], lone = new double[16];
        boolean[] sand = new boolean[256];
        for (int i = 0; i < 256; i++) tile[i] = ReliefGround.groundAt(-20480 + i, 14100);
        for (int i = 0; i < 256; i++) sand[i] = Beaches.beach(-20480 + i, 14100);
        for (int i = 0; i < 16; i++) lone[i] = ReliefGround.exactAt(-20480 + 16 * i + 5, 14100);
        ReliefGround.clear();
        for (int i = 15; i >= 0; i--) assertEquals(lone[i], ReliefGround.exactAt(-20480 + 16 * i + 5, 14100), 0.0);
        ReliefGround.clear();
        for (int i = 255; i >= 0; i--) {
            assertEquals(sand[i], Beaches.beach(-20480 + i, 14100), "sand at " + i);
            assertEquals(tile[i], ReliefGround.groundAt(-20480 + i, 14100), 0.0);
        }
    }

    @Test
    void aClosedWorldsNodesAreLetGo() {
        open(WorldgenRevision.CURRENT);
        ReliefGround.groundAt(-20480, 14100);
        var was = Beaches.table();
        int held = 0;
        for (int i = 0; i < was.length(); i++) if (was.get(i) != null) held++;
        assertTrue(held > 0);
        Relief.close();
        for (int i = 0; i < was.length(); i++) assertTrue(was.get(i) == null, "block " + i);
        // And what a tile of that world still brings goes to its own table, not to the next.
        Beaches.known(was, 5, 5, 99.0);
        var now = Beaches.table();
        for (int i = 0; i < now.length(); i++) assertTrue(now.get(i) == null, "block " + i);
    }

    @Test
    void anActiveCoastIsAsItWas() {
        // The arc's coast at 6442,-2800: the same ground to the bit, and no wide beach.
        open(WorldgenRevision.SHORE_BANDS);
        double[] was = new double[400];
        for (int i = 0; i < was.length; i++) was[i] = ReliefGround.exactAt(6242 + i, -2800);
        open(WorldgenRevision.CURRENT);
        for (int i = 0; i < was.length; i++) {
            assertEquals(was[i], ReliefGround.exactAt(6242 + i, -2800), 0.0);
            assertTrue(!Beaches.beach(6242 + i, -2800));
        }
    }
}
