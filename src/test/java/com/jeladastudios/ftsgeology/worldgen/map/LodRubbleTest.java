// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import com.jeladastudios.ftsgeology.worldgen.relief.Scree;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.function.DoubleBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The far view's half steps, scree and boulders (round 375). */
class LodRubbleTest {

    @org.junit.jupiter.api.BeforeAll
    static void registries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    static final long SEED = 12345L;
    static final String GRASS = "minecraft:grass_block", DIRT = "minecraft:dirt", SNOW = "minecraft:snow_block";

    static LodRubble.Rules rules(boolean mountains) {
        return rules(mountains, (x, z) -> false);
    }

    static LodRubble.Rules rules(boolean mountains, LodRubble.Faces faces) {
        return new LodRubble.Rules(SEED, Map.of(GRASS, "fts_geology:grass_slab", "minecraft:stone", "minecraft:stone_slab",
                "minecraft:cobblestone", "minecraft:cobblestone_slab"), Set.of(GRASS, DIRT, "minecraft:stone"), b -> mountains, faces);
    }

    static LodRubble rubble(DoubleBinaryOperator g, boolean mountains) {
        return rubble(g, rules(mountains));
    }

    static LodRubble rubble(DoubleBinaryOperator g, LodRubble.Rules rules) {
        return new LodRubble(rules, new LodRubble.Ground() {
            @Override
            public double at(int x, int z) {
                return g.applyAsDouble(x, z);
            }

            @Override
            public String biome(int x, int z) {
                return "minecraft:jagged_peaks";
            }
        }, -64, 320, 0, 0);
    }

    @Test
    void piecesAreGravelOrTheRockBroken() {
        assertEquals("minecraft:gravel", LodRubble.piece(GRASS, 0.1));
        assertEquals("minecraft:cobblestone", LodRubble.piece(GRASS, 0.5));
        assertEquals("minecraft:andesite", LodRubble.piece("minecraft:stone", 0.9));
        assertEquals("fts_geology:schist", LodRubble.piece("fts_geology:schist", 0.5));
        assertEquals("minecraft:cobblestone", LodRubble.piece("fts_geology:schist", 0.8));
    }

    @Test
    void theUpperHalfOfABlockOnASlopeShowsItsSlabABlockUp() {
        LodRubble r = rubble((x, z) -> x < 100 ? 70.7 : 71.2, false);
        LodRubble.Shown s = new LodRubble.Shown();
        assertTrue(r.lay(99, 5, 70, GRASS, DIRT, Double.NaN, s));
        assertEquals(71, s.top);
        assertEquals("fts_geology:grass_slab", s.surface);
        assertEquals(GRASS, s.soil);
        // One column further off (flat round it, no step beside it), and on the upper side (the lower half), nothing.
        assertFalse(r.lay(98, 5, 70, GRASS, DIRT, Double.NaN, s));
        assertFalse(r.lay(100, 5, 71, GRASS, DIRT, Double.NaN, s));
        // Snow on the step is made deeper: from far off still the snow on the ground.
        assertFalse(r.lay(99, 5, 70, SNOW, DIRT, Double.NaN, s));
        // A surface with no slab, and a map's height that is not the rubble's, keep the column as it is.
        assertFalse(r.lay(99, 5, 70, "minecraft:mud", DIRT, Double.NaN, s));
        assertFalse(r.lay(99, 5, 69, GRASS, DIRT, Double.NaN, s));
    }

    @Test
    void noStepBesideWater() {
        LodRubble r = rubble((x, z) -> x < 100 ? 70.7 : 71.2, false);
        LodRubble.Shown s = new LodRubble.Shown();
        // Water over the lower neighbour's ground (70): its top over 71.
        assertFalse(r.lay(99, 5, 70, GRASS, DIRT, 72.0, s));
        assertTrue(r.lay(99, 5, 70, GRASS, DIRT, 71.0, s));
        assertFalse(LodRubble.wetBeside(70, 71, 70, 70, Double.NaN));
        assertTrue(LodRubble.wetBeside(70, 71, 70, 70, 71.5));
    }

    @Test
    void theScreeAtACliffsFootIsTheGeneratorsOwnDice() {
        LodRubble r = rubble((x, z) -> x < 100 ? 70.2 : 75.2, false);
        LodRubble.Shown s = new LodRubble.Shown();
        int turned = 0, kept = 0;
        for (int z = 0; z < 64; z++) {
            boolean laid = r.lay(99, z, 70, "minecraft:stone", "minecraft:stone", Double.NaN, s);
            if (Scree.hash(SEED, 99, z, 1) < Scree.share(0)) {
                assertTrue(laid);
                String piece = LodRubble.piece("minecraft:stone", Scree.hash(SEED, 99, z, 2));
                // The cliff beside it is no one-block step: no slab over the piece.
                assertEquals(70, s.top);
                assertEquals(piece, s.surface);
                turned++;
            } else {
                assertFalse(laid);
                kept++;
            }
        }
        assertTrue(turned > 30 && kept > 8, turned + " turned, " + kept + " kept");
        // Three columns out from the foot, none.
        for (int z = 0; z < 64; z++) assertFalse(r.lay(96, z, 70, "minecraft:stone", "minecraft:stone", Double.NaN, s));
    }

    @Test
    void theFootDistanceIsTheGeneratorsOwn() {
        java.util.Random random = new java.util.Random(7);
        for (int round = 0; round < 40; round++) {
            double[] bumps = new double[64 * 64];
            for (int i = 0; i < bumps.length; i++) bumps[i] = 70 + random.nextInt(round % 5 + 1) + random.nextDouble();
            LodRubble r = rubble((x, z) -> bumps[Math.floorMod((int) x, 64) * 64 + Math.floorMod((int) z, 64)], false);
            int cx = random.nextInt(4), cz = random.nextInt(4);
            LodRubble.Square q = r.square(cx * 16, cz * 16);
            // The chunk's window as the generator reads it: the chunk and three columns round it.
            int side = 16 + 2 * LodRubble.RING;
            int[] g = new int[side * side];
            for (int i = 0; i < side; i++) {
                for (int j = 0; j < side; j++) g[i * side + j] = q.g[(cx * 16 + i) * LodRubble.SIDE + cz * 16 + j];
            }
            int[] want = Scree.footDistance(g);
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int d = want[dx * 16 + dz];
                    assertEquals(d, LodRubble.footDistance(q, cx * 16 + dx, cz * 16 + dz));
                    for (int reach = 0; reach <= Scree.REACH; reach++) {
                        assertEquals(d >= 0 && d <= reach, LodRubble.footWithin(q, cx * 16 + dx, cz * 16 + dz, reach));
                    }
                }
            }
        }
    }

    @Test
    void aRowOfGroundIsWhatEachColumnReads() {
        MapTile t = LodColumnTest.tile(70.0f);
        java.util.Random random = new java.util.Random(3);
        for (int k = 0; k < MapTile.N * MapTile.N; k++) t.ground[k] = 60 + random.nextFloat() * 40;
        double[] row = new double[256];
        for (int x : new int[] {0, 1, 7, 130, 255}) {
            t.groundRow(x, 0, 256, row, 0);
            for (int z = 0; z < 256; z++) assertEquals(t.groundAt(x, z), row[z]);
        }
        // And the rubble hands the columns that ground as their own.
        LodRubble r = rubble((x, z) -> t.groundAt((int) x, (int) z), false);
        for (int z = 0; z < 200; z += 7) assertEquals(t.groundAt(77, z), r.ground(77, z));
    }

    @Test
    void aNamedMountainsFaceKeepsItsRockOverTheGravel() {
        LodRubble.Shown s = new LodRubble.Shown();
        // The cliff's foot rises a block a block beside it: a face; its rock takes everything but cobblestone.
        LodRubble r = rubble((x, z) -> x < 100 ? 70.2 : 75.2, rules(false, (x, z) -> true));
        for (int z = 0; z < 64; z++) {
            boolean laid = r.lay(99, z, 70, "minecraft:stone", "minecraft:stone", Double.NaN, s);
            boolean turned = Scree.hash(SEED, 99, z, 1) < Scree.share(0);
            String piece = LodRubble.piece("minecraft:stone", Scree.hash(SEED, 99, z, 2));
            // The foot lies under a cliff of five: the rise over run beside it is two and a half, a face.
            assertEquals(turned && piece.equals("minecraft:cobblestone"), laid);
        }
    }

    @Test
    void boulderStandOnLevelMountainGroundOnly() {
        LodRubble.Shown s = new LodRubble.Shown();
        // High ground bears them; low ground with no cliff in it, and ground that is no mountain's, none.
        LodRubble on = rubble((x, z) -> 250.5, true), off = rubble((x, z) -> 250.5, false), low = rubble((x, z) -> 90.5, true);
        int found = 0;
        for (int cx = 0; cx < 60; cx++) {
            for (int cz = 0; cz < 8; cz++) {
                Scree.Boulder[] all = Scree.boulders(SEED, cx, cz);
                if (all.length == 0) {
                    for (int i = 0; i < 256; i++) assertFalse(on.lay(cx * 16 + (i >> 4), cz * 16 + (i & 15), 250, "minecraft:stone", "minecraft:stone", Double.NaN, s));
                    continue;
                }
                int x = cx * 16 + all[0].x(), z = cz * 16 + all[0].z();
                assertTrue(on.lay(x, z, 250, "minecraft:stone", "minecraft:stone", Double.NaN, s));
                assertTrue(s.top >= 251 && s.top <= 255, "boulder top " + s.top);
                assertTrue(Set.of("minecraft:mossy_cobblestone", "minecraft:stone", "minecraft:andesite", "minecraft:cobblestone").contains(s.surface));
                // Under the snow it is the snow's.
                assertTrue(on.lay(x, z, 250, SNOW, DIRT, Double.NaN, s));
                assertEquals(SNOW, s.surface);
                assertFalse(off.lay(x, z, 250, "minecraft:stone", "minecraft:stone", Double.NaN, s));
                assertFalse(low.lay(x, z, 90, "minecraft:stone", "minecraft:stone", Double.NaN, s));
                found++;
            }
        }
        assertTrue(found > 5, "boulders in 480 chunks: " + found);
    }

    @Test
    void theLowerHalfOfABlockShowsNoSlabBesideAStep() {
        LodRubble r = rubble((x, z) -> x < 100 ? 70.2 : 71.2, false);
        assertFalse(r.lay(99, 5, 70, GRASS, DIRT, Double.NaN, new LodRubble.Shown()));
    }

    @Test
    void theColumnDrawsTheSlabFromTheTilesOwnGround() {
        MapTile t = LodColumnTest.tile(70.2f);
        for (int i = 25; i < MapTile.N; i++) {
            for (int j = 0; j < MapTile.N; j++) t.ground[MapTile.index(i, j)] = 71.2f;
        }
        LodRubble r = new LodRubble(rules(false), new LodRubble.Ground() {
            @Override
            public double at(int x, int z) {
                return t.groundAt(x, z);
            }

            @Override
            public String biome(int x, int z) {
                return "minecraft:plains";
            }
        }, LodColumnTest.MIN, LodColumnTest.MAX, 0, 0);
        LodColumn c = new LodColumn(LodColumnTest.MIN, LodColumnTest.MAX).rubble(r).read(t, 99, 9, true);
        assertEquals(71, c.top);
        assertEquals("fts_geology:grass_slab", c.surface);
        assertEquals(71, c.highest());
        // Without the rubble, and read off the nearest sample, the column as before.
        assertEquals(70, new LodColumn(LodColumnTest.MIN, LodColumnTest.MAX).read(t, 99, 9, true).top);
        assertEquals(GRASS, new LodColumn(LodColumnTest.MIN, LodColumnTest.MAX).rubble(r).read(t, 98, 9, false).surface);
    }
}
