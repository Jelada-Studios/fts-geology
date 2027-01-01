// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodColumnTest {

    @org.junit.jupiter.api.BeforeAll
    static void registries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    static final int MIN = -64, MAX = 320;

    /** A tile of tile coordinates 0, 0 with every sample dry grass over dirt at {@code ground}, plains, no canopy. */
    static MapTile tile(float ground) {
        MapTile t = new MapTile(0, 0);
        t.biomeIndex("minecraft:plains");
        short grass = t.block("minecraft:grass_block"), dirt = t.block("minecraft:dirt"), water = t.block("minecraft:water");
        for (int k = 0; k < MapTile.N * MapTile.N; k++) {
            t.ground[k] = ground;
            t.water[k] = Float.NaN;
            t.surface[k] = grass;
            t.soil[k] = dirt;
            t.liquid[k] = water;
            t.cover[k] = -1;
        }
        return t;
    }

    record S(int from, int to, String block, int sky) {}

    static List<S> spans(LodColumn c) {
        List<S> out = new ArrayList<>();
        c.spans((from, to, block, sky) -> out.add(new S(from, to, block, sky)));
        return out;
    }

    @Test
    void dryGroundIsStoneSoilSurfaceAndAir() {
        LodColumn c = new LodColumn(MIN, MAX).read(tile(70.6f), 9, 9, false);
        assertEquals(70, c.top);
        assertFalse(c.wet);
        assertNull(c.leaves);
        assertEquals(List.of(new S(MIN, 68, "minecraft:stone", 0), new S(68, 70, "minecraft:dirt", 0),
                new S(70, 71, "minecraft:grass_block", 15), new S(71, MAX, "minecraft:air", 15)), spans(c));
        assertEquals(70, c.highest());
    }

    @Test
    void aNeckIsItsOwnRockAllTheWayDown() {
        MapTile t = tile(120.6f);
        int k = t.sampleAt(9, 9);
        t.surface[k] = t.soil[k] = t.block("minecraft:basalt");
        t.raised[k] = MapTile.ROCK;
        LodColumn c = new LodColumn(MIN, MAX).read(t, 9, 9, false);
        assertEquals(new S(MIN, 118, "minecraft:basalt", 0), spans(c).get(0));
    }

    @Test
    void raisedGroundIsToldFromAnyOfTheFourSamplesRoundAColumn() {
        MapTile t = tile(70.6f);
        t.raised[MapTile.index(3, 5)] = MapTile.RAISED;
        assertTrue(t.raisedRound(12, 20));
        assertTrue(t.raisedRound(9, 17));
        assertTrue(t.raisedRound(15, 23));
        assertFalse(t.raisedRound(7, 20));
        assertFalse(t.raisedRound(16, 20));
    }

    @Test
    void noHalfStepsOnAVolcanosFlank() {
        // The upper half of a block on a gentle slope, which shows its slab a block up on the terrain's own ground.
        MapTile t = tile(70.7f);
        for (int j = 0; j < MapTile.N; j++) for (int i = 20; i < MapTile.N; i++) t.ground[MapTile.index(i, j)] = 71.6f;
        LodColumn c = new LodColumn(MIN, MAX).rubble(LodRubbleTest.rubble((x, z) -> t.groundAt((int) x, (int) z), false));
        int plain = 0;
        for (int x = 70; x < 84; x++) if (c.read(t, x, 9, true).top != (int) Math.floor(t.groundAt(x, 9))) plain++;
        assertTrue(plain > 0);
        java.util.Arrays.fill(t.raised, MapTile.RAISED);
        for (int x = 70; x < 84; x++) assertEquals((int) Math.floor(t.groundAt(x, 9)), c.read(t, x, 9, true).top);
    }

    @Test
    void halfStepsOnAFlankWhoseOwnHeightIsKnown() {
        MapTile t = tile(70.7f);
        for (int j = 0; j < MapTile.N; j++) for (int i = 20; i < MapTile.N; i++) t.ground[MapTile.index(i, j)] = 71.6f;
        java.util.Arrays.fill(t.surface, t.block("minecraft:tuff"));
        java.util.Arrays.fill(t.raised, MapTile.FLANK);
        LodRubble.Rules rules = new LodRubble.Rules(5L, java.util.Map.of(), java.util.Set.of(), b -> false, (x, z) -> false,
                java.util.Map.of("minecraft:tuff", "fts_geology:tuff_slab"));
        LodRubble.Ground ground = new LodRubble.Ground() {
            @Override
            public double at(int x, int z) {
                return t.groundAt(x, z);
            }

            @Override
            public String biome(int x, int z) {
                return "minecraft:plains";
            }
        };
        LodColumn c = new LodColumn(MIN, MAX).rubble(new LodRubble(rules, ground, MIN, MAX, 0, 0));
        int steps = 0;
        for (int x = 70; x < 84; x++) {
            c.read(t, x, 9, true);
            if (c.top == (int) Math.floor(t.groundAt(x, 9))) continue;
            assertEquals("fts_geology:tuff_slab", c.surface);
            assertEquals("minecraft:tuff", c.soil);
            steps++;
        }
        assertTrue(steps > 0);
        // One sample round the column whose height is not known, a strip of old lava or a crater: none.
        java.util.Arrays.fill(t.raised, MapTile.RAISED);
        for (int x = 70; x < 84; x++) assertEquals((int) Math.floor(t.groundAt(x, 9)), c.read(t, x, 9, true).top);
    }

    @Test
    void waterOverTheGroundDimsItsLight() {
        MapTile t = tile(55.2f);
        int k = t.sampleAt(9, 9);
        t.water[k] = 63;
        t.surface[k] = t.block("minecraft:sand");
        LodColumn c = new LodColumn(MIN, MAX).read(t, 9, 9, false);
        assertTrue(c.wet);
        assertEquals(63, c.waterTop);
        List<S> s = spans(c);
        assertEquals(new S(55, 56, "minecraft:sand", 15 - 7), s.get(2));
        assertEquals(new S(56, 63, "minecraft:water", 15), s.get(3));
        assertEquals(62, c.highest());
    }

    @Test
    void stillWaterFrozenOverHasALidOfIce() {
        MapTile t = tile(55.2f);
        int k = t.sampleAt(9, 9);
        t.water[k] = 63;
        t.liquid[k] = t.block(LodColumn.ICE);
        LodColumn c = new LodColumn(MIN, MAX).read(t, 9, 9, false);
        assertTrue(c.iced());
        List<S> s = spans(c);
        assertEquals(new S(56, 62, "minecraft:water", 15), s.get(3));
        assertEquals(new S(62, 63, "minecraft:ice", 15), s.get(4));
        assertEquals(new S(63, MAX, "minecraft:air", 15), s.get(5));
        assertEquals(62, c.highest());
        // Dry ground under a tile's ice is no lake.
        t.water[k] = Float.NaN;
        assertFalse(c.read(t, 9, 9, false).iced());
    }

    @Test
    void waterJustOverTheGroundIsDry() {
        // Water must stand over the block above the ground to count: one block of it is the ground's own top.
        MapTile t = tile(62.5f);
        t.water[t.sampleAt(9, 9)] = 63;
        assertFalse(new LodColumn(MIN, MAX).read(t, 9, 9, false).wet);
    }

    @Test
    void aCanopyStandsOverTheGround() {
        MapTile t = tile(80f);
        t.cover[t.sampleAt(9, 9)] = t.block("minecraft:oak_leaves");
        LodColumn c = new LodColumn(MIN, MAX).read(t, 9, 9, false);
        List<S> s = spans(c);
        int lift = LodColumn.crownLift(t, t.sampleAt(9, 9));
        assertEquals(new S(81, 85 + lift, "minecraft:air", 15), s.get(3));
        assertEquals(new S(85 + lift, 89 + lift, "minecraft:oak_leaves", 15), s.get(4));
        assertEquals(new S(89 + lift, MAX, "minecraft:air", 15), s.get(5));
        assertEquals(88 + lift, c.highest());
    }

    @Test
    void theCrownsOfAForestStandUneven() {
        MapTile t = tile(80f);
        int[] times = new int[6];
        for (int k = 0; k < MapTile.N * MapTile.N; k++) times[LodColumn.crownLift(t, k) + 3]++;
        // Each of the six heights over a fair share of the samples.
        for (int n : times) assertTrue(n > MapTile.N * MapTile.N / 8, java.util.Arrays.toString(times));
    }

    @Test
    void aBigTreesCrownKeepsItsOwnHeights() {
        MapTile t = tile(80f);
        int k = t.sampleAt(9, 9);
        t.cover[k] = t.block("fts_geology:larch_leaves");
        t.crownFrom[k] = 86;
        t.crownTo[k] = 104;
        LodColumn c = new LodColumn(MIN, MAX).read(t, 9, 9, false);
        List<S> s = spans(c);
        assertEquals(new S(81, 86, "minecraft:air", 15), s.get(3));
        assertEquals(new S(86, 104, "fts_geology:larch_leaves", 15), s.get(4));
        assertEquals(new S(104, MAX, "minecraft:air", 15), s.get(5));
        assertEquals(103, c.highest());
        // A crown the ground has risen over leaves nothing behind.
        t.ground[k] = 110f;
        assertNull(c.read(t, 9, 9, false).leaves);
    }

    @Test
    void theNearestSampleOrTheBlendBetweenSamples() {
        MapTile t = tile(60f);
        // Samples at x 8 and 12 (z 8): 60 and 68.
        t.ground[MapTile.index(3, 2)] = 68f;
        t.ground[MapTile.index(3, 3)] = 68f;
        LodColumn c = new LodColumn(MIN, MAX);
        assertEquals(60, c.read(t, 9, 8, false).top);
        assertEquals(62, c.read(t, 9, 8, true).top);
        assertEquals(68, c.read(t, 11, 8, false).top);
        assertEquals(66, c.read(t, 11, 8, true).top);
    }

    @Test
    void groundBlendedUnderANeighboursWaterIsWet() {
        MapTile t = tile(64f);
        // The sample at x 12 (z 8) is sea floor under water to 63, with sand; the one at x 8 is dry land at 64.
        int sea = MapTile.index(3, 2);
        t.ground[sea] = 55f;
        t.water[sea] = 63;
        t.surface[sea] = t.block("minecraft:sand");
        t.cover[MapTile.index(2, 2)] = t.block("minecraft:oak_leaves");
        LodColumn c = new LodColumn(MIN, MAX);
        // Nearest the dry sample, ground blended down to 61.75: under the sea beside it.
        c.read(t, 9, 8, true);
        assertEquals(61, c.top);
        assertTrue(c.wet);
        assertEquals(63, c.waterTop);
        assertEquals("minecraft:sand", c.surface);
        assertNull(c.leaves);
        // Read off the nearest sample alone it stays the dry land it is.
        c.read(t, 9, 8, false);
        assertFalse(c.wet);
        assertEquals("minecraft:oak_leaves", c.leaves);
        // On the dry sample itself the ground is the land's: dry.
        assertFalse(c.read(t, 8, 8, true).wet);
    }

    @Test
    void theHighestWaterRoundAColumnIsTaken() {
        MapTile t = tile(64f);
        int low = MapTile.index(3, 2), high = MapTile.index(2, 3);
        t.ground[low] = 50f;
        t.water[low] = 63;
        t.ground[high] = 50f;
        t.water[high] = 66;
        t.liquid[high] = t.block(LodColumn.ICE);
        assertEquals(MapTile.index(2, 2), t.cornerAt(9, 9));
        LodColumn c = new LodColumn(MIN, MAX).read(t, 9, 9, true);
        assertTrue(c.wet);
        assertEquals(66, c.waterTop);
        assertTrue(c.iced());
    }

    /** Every sample of a tile by a river, {@code edge} blocks past its bed's edge, the bed at {@code bed}, its water's top at {@code water}. */
    static void byRiver(MapTile t, float edge, float bed, float water) {
        for (int k = 0; k < MapTile.N * MapTile.N; k++) {
            t.riverEdge[k] = edge;
            t.riverBed[k] = bed;
            t.riverWater[k] = water;
        }
    }

    @Test
    void aRiverHoldsItsWaterWhereItsFloorLiesUnderIt() {
        assertTrue(LodRiver.holds(69.4, 70.2));
        assertTrue(LodRiver.holds(69.5, 70.9));
        assertFalse(LodRiver.holds(69.6, 70.9));
        assertEquals(66.0, LodRiver.floor(66.0, -3.0));
        assertEquals(69.0, LodRiver.floor(66.0, 1.5));
        assertEquals("minecraft:sand", LodRiver.bed(3));
        assertEquals("minecraft:gravel", LodRiver.bed(7));
    }

    @Test
    void aRiversEdgeRunsBetweenSamples() {
        MapTile t = tile(80f);
        byRiver(t, 20f, 66f, 70.5f);
        // The samples at x 8 (z 8 and 12) lie in the river's bed, a block in from its edge, under water to 71; those at
        // x 12 on its dry bank, three blocks past the edge.
        for (int j : new int[]{2, 3}) {
            int k = MapTile.index(2, j);
            t.riverEdge[k] = -1f;
            t.ground[k] = 66f;
            t.water[k] = 71f;
            t.surface[k] = t.block("minecraft:sand");
            t.riverEdge[MapTile.index(3, j)] = 3f;
        }
        LodColumn c = new LodColumn(MIN, MAX);
        // At the bed's edge: wet, the ground blended to 69.5 taken down to the bed.
        c.read(t, 9, 9, true);
        assertTrue(c.wet);
        assertEquals(71, c.waterTop);
        assertEquals(66, c.top);
        assertEquals("minecraft:sand", c.surface);
        // A block past it the floor is 68, under the water's top block: wet, though the nearest sample is the bank.
        assertTrue(c.read(t, 10, 9, true).wet);
        assertEquals(68, c.top);
        // Two blocks past it the floor is 70, the water's top block: dry, the bank's grass.
        c.read(t, 11, 9, true);
        assertFalse(c.wet);
        assertEquals("minecraft:grass_block", c.surface);
    }

    @Test
    void aRiversNearestSampleWetButTheColumnOutOfItIsDry() {
        MapTile t = tile(70f);
        byRiver(t, 20f, 66f, 70.5f);
        int k = MapTile.index(2, 2);
        t.riverEdge[k] = 0f;
        t.ground[k] = 60f;
        t.water[k] = 71f;
        t.surface[k] = t.block("minecraft:sand");
        // Nearest the wet sample, but nearly nine blocks past the bed's edge as read between the samples: dry.
        LodColumn c = new LodColumn(MIN, MAX).read(t, 9, 9, true);
        assertFalse(c.wet);
        assertEquals("minecraft:grass_block", c.surface);
        // Read off the nearest sample alone it is the river's.
        assertTrue(c.read(t, 9, 9, false).wet);
    }

    @Test
    void notAllByARiverTheShoreRuleHolds() {
        MapTile t = tile(64f);
        byRiver(t, 20f, 66f, 70.5f);
        int sea = MapTile.index(3, 2);
        t.riverEdge[sea] = Float.NaN;
        t.riverBed[sea] = Float.NaN;
        t.riverWater[sea] = Float.NaN;
        t.ground[sea] = 55f;
        t.water[sea] = 63;
        assertTrue(new LodColumn(MIN, MAX).read(t, 9, 8, true).wet);
    }

    /** A tile with a stream two blocks and a half wide on a straight line {@code turn} radians off the z axis, its bed a sample's as the map has it. */
    static MapTile stream(double turn) {
        MapTile t = tile(72.5f);
        short sand = t.block("minecraft:sand");
        double half = 0.5, bed = 68.0, water = 70.2;
        for (int i = 0; i < MapTile.N; i++) {
            for (int j = 0; j < MapTile.N; j++) {
                int k = MapTile.index(i, j);
                double off = off(i * MapTile.STEP, j * MapTile.STEP, turn);
                t.riverMiddle[k] = (float) off;
                t.riverEdge[k] = (float) (Math.abs(off) - half);
                t.riverBed[k] = (float) bed;
                t.riverWater[k] = (float) water;
                if (!LodRiver.holds(LodRiver.floor(bed, t.riverEdge[k]), water)) continue;
                t.water[k] = 71f;
                t.ground[k] = 68.5f;
                t.surface[k] = t.soil[k] = sand;
            }
        }
        return t;
    }

    static double off(int x, int z, double turn) {
        return (x - 121.3) * Math.cos(turn) + (z - 126.8) * Math.sin(turn);
    }

    @Test
    void aStreamNarrowerThanTheSamplesLieApartRunsUnbroken() {
        for (double turn : new double[]{0.0, 0.3, 0.7, 0.785, 1.2, 1.5707}) {
            MapTile t = stream(turn);
            LodColumn c = new LodColumn(MIN, MAX);
            for (int x = 40; x < 210; x++) {
                for (int z = 40; z < 210; z++) {
                    double off = Math.abs(off(x, z, turn));
                    c.read(t, x, z, true);
                    if (off < 1.2) assertTrue(c.wet, turn + " at " + x + "," + z);
                    if (off > 1.3) assertFalse(c.wet, turn + " at " + x + "," + z);
                    // No sand of the bed on its banks.
                    if (!c.wet) assertEquals("minecraft:grass_block", c.surface, turn + " at " + x + "," + z);
                }
            }
        }
    }

    @Test
    void onCoarserColumnsAStreamIsWholeOrLeftOut() {
        for (double turn : new double[]{0.0, 0.3, 0.7, 0.785, 1.2, 1.5707}) {
            MapTile t = stream(turn);
            LodColumn c = new LodColumn(MIN, MAX);
            // Two blocks a column: along the way the stream runs, a wet one in every row or beside the last row's.
            boolean down = turn < Math.PI / 4;
            int last = -1;
            for (int a = 20; a < 105; a++) {
                int first = -1;
                for (int b = 0; b < 128; b++) {
                    c.read(t, 2 * (down ? b : a) + 1, 2 * (down ? a : b) + 1, true, 2);
                    if (c.wet && first < 0) first = b;
                    if (!c.wet) assertEquals("minecraft:grass_block", c.surface);
                }
                assertTrue(first >= 0, turn + " row " + a);
                if (last >= 0) assertTrue(Math.abs(first - last) <= 2, turn + " row " + a);
                last = first;
            }
            for (int step = 4; step <= 16; step *= 2) {
                for (int x = 32 + step / 2; x < 224; x += step) {
                    for (int z = 32 + step / 2; z < 224; z += step) {
                        c.read(t, x, z, step <= 4, step);
                        assertFalse(c.wet, step + ": " + turn + " at " + x + "," + z);
                        assertEquals("minecraft:grass_block", c.surface);
                    }
                }
            }
        }
    }

    @Test
    void twoRiversSideBySideAreNotOneBetweenThem() {
        MapTile t = tile(72.5f);
        byRiver(t, 5f, 68f, 70.2f);
        // On the one's left bank and the other's right one, each five blocks and a half from its middle.
        for (int k = 0; k < MapTile.N * MapTile.N; k++) t.riverMiddle[k] = k / MapTile.N < 10 ? 5.5f : -5.5f;
        for (int x = 36; x <= 40; x++) assertFalse(new LodColumn(MIN, MAX).read(t, x, 50, true).wet);
    }

    @Test
    void theBadlandsBandsFollowEachColumnsOwnHeight() {
        String[] pile = new String[ClayBands.COUNT];
        for (int i = 0; i < pile.length; i++) pile[i] = i % 3 == 0 ? "minecraft:white_terracotta" : i % 3 == 1 ? "minecraft:terracotta" : "minecraft:red_terracotta";
        MapTile t = tile(0f);
        for (int k = 0; k < MapTile.N * MapTile.N; k++) {
            t.ground[k] = 80.2f + 0.7f * (k / MapTile.N) * MapTile.STEP;
            t.banded(k, -5, pile);
        }
        LodColumn c = new LodColumn(MIN, MAX);
        for (int x = 0; x < 200; x++) {
            c.read(t, x, 40, true);
            assertEquals(pile[ClayBands.index(c.top, -5)], c.surface, "at " + x);
        }
    }

    @Test
    void aBandsPlaceInThePile() {
        assertEquals(0, ClayBands.index(0, 0));
        assertEquals(191, ClayBands.index(-3, 2));
        assertEquals(4, ClayBands.index(190, 6));
        assertEquals(-2, ClayBands.shift(-0.6));
    }

    @Test
    void aTileKeepsItsBandsWhenWrittenAndRead() throws java.io.IOException {
        String[] pile = new String[ClayBands.COUNT];
        java.util.Arrays.fill(pile, "minecraft:terracotta");
        pile[7] = "minecraft:white_terracotta";
        MapTile t = tile(64f);
        t.banded(9, -7, pile);
        t.riverMiddle[5] = -3.5f;
        var bytes = new java.io.ByteArrayOutputStream();
        try (var o = new java.io.DataOutputStream(bytes)) {
            t.write(o);
        }
        MapTile back = MapTile.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
        assertEquals("minecraft:white_terracotta", back.surface(9, 14));
        assertEquals("minecraft:terracotta", back.surface(9, 15));
        assertEquals("minecraft:grass_block", back.surface(8, 14));
        assertEquals(-3.5f, back.riverMiddle[5]);
        assertTrue(Float.isNaN(back.riverMiddle[6]));
    }

    @Test
    void aLakesShoreOverItsWaterIsTheBanksGround() {
        MapTile t = tile(74.5f);
        int lake = MapTile.index(3, 2);
        t.ground[lake] = 66.5f;
        t.water[lake] = 70f;
        t.surface[lake] = t.block("minecraft:sand");
        // A block off the lake's sample the ground lies at 68, under its water; two blocks off at 70, over it.
        assertTrue(new LodColumn(MIN, MAX).read(t, 11, 8, true).wet);
        LodColumn c = new LodColumn(MIN, MAX).read(t, 10, 8, true);
        assertFalse(c.wet);
        assertEquals("minecraft:grass_block", c.surface);
        c.read(t, 13, 9, true);
        assertFalse(c.wet);
        assertEquals("minecraft:grass_block", c.surface);
    }

    @Test
    void aTileKeepsItsRiversWhenWrittenAndRead() throws java.io.IOException {
        MapTile t = tile(64f);
        t.riverEdge[5] = -1.5f;
        t.riverBed[5] = 61.25f;
        t.riverWater[5] = 63.5f;
        var bytes = new java.io.ByteArrayOutputStream();
        try (var o = new java.io.DataOutputStream(bytes)) {
            t.write(o);
        }
        MapTile back = MapTile.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(-1.5f, back.riverEdge[5]);
        assertEquals(61.25f, back.riverBed[5]);
        assertEquals(63.5f, back.riverWater[5]);
        assertTrue(Float.isNaN(back.riverEdge[6]));
    }

    @Test
    void spansStopAtTheTopOfTheWorld() {
        MapTile t = tile(318f);
        t.cover[t.sampleAt(0, 0)] = t.block("minecraft:spruce_leaves");
        List<S> s = spans(new LodColumn(MIN, MAX).read(t, 0, 0, false));
        S last = s.get(s.size() - 1);
        assertTrue(last.to() <= MAX);
        for (int i = 1; i < s.size(); i++) assertEquals(s.get(i - 1).to(), s.get(i).from());
    }

    @Test
    void whatLiesUnderTheSnow() {
        // Earth only where grass grows under the snow; the high belts' slopes show snow and rock in their steps.
        assertEquals("minecraft:dirt", TerrainMap.underSnow("", "minecraft:snow_block"));
        assertEquals("minecraft:dirt", TerrainMap.underSnow("larch_forest", "minecraft:snow_block"));
        assertEquals("minecraft:snow_block", TerrainMap.underSnow("snowfield", "minecraft:snow_block"));
        assertEquals("minecraft:stone", TerrainMap.underSnow("alpine_scree", "minecraft:snow_block"));
        assertEquals("minecraft:stone", TerrainMap.underSnow("snowfield", "minecraft:stone"));
    }
}
