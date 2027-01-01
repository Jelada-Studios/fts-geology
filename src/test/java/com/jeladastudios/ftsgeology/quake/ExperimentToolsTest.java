// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The pure parts of the quake experiment: house counts, the straight rupture, the file's rows, the shaking units. */
class ExperimentToolsTest {

    // === HouseCounts ========================================================

    /** A grid of sx by (below + sy) by sz, all air. */
    private static int[] grid(int sx, int sy, int sz, int below) {
        return new int[sx * (sy + below) * sz];
    }

    private static void set(int[] g, int sx, int sz, int x, int y, int z, int kind) {
        g[HouseCounts.index(sx, sz, x, y, z)] = kind;
    }

    /** A 3 by 3 by 3 house of kind 1 standing on two layers of ground (kind 9), the house's layers from y 2 up. */
    private static int[] house(int sx, int sy, int sz, int below) {
        int[] g = grid(sx, sy, sz, below);
        for (int y = 0; y < below; y++) for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) set(g, sx, sz, x, y, z, 9);
        for (int y = below; y < below + 3; y++) for (int z = 0; z < 3; z++) for (int x = 0; x < 3; x++) set(g, sx, sz, x, y, z, 1);
        return g;
    }

    @Test
    void anUntouchedHouseHasNoDamage() {
        int[] before = house(4, 4, 4, 2);
        HouseCounts.Counts c = HouseCounts.compare(4, 4, 4, 2, before, before.clone());
        assertEquals(27, c.blocks());
        assertEquals(0, c.gone());
        assertEquals(0, c.moved());
        assertEquals(0.0, c.sunk());
        assertEquals(9, c.columns());
        assertEquals(0.0, c.damageShare());
    }

    @Test
    void blocksShakenOffAreGone() {
        int[] before = house(4, 4, 4, 2), after = before.clone();
        set(after, 4, 4, 0, 4, 0, 0);
        set(after, 4, 4, 1, 4, 0, 0);
        set(after, 4, 4, 2, 4, 2, 0);
        HouseCounts.Counts c = HouseCounts.compare(4, 4, 4, 2, before, after);
        assertEquals(3, c.gone());
        assertEquals(0, c.moved());
        assertEquals(3.0 / 27.0, c.damageShare(), 1e-12);
    }

    @Test
    void aBlockThatFellInsideTheBoxIsGoneAndFallen() {
        int[] before = house(4, 4, 4, 2), after = before.clone();
        // Off the roof and onto the empty floor beside the house.
        set(after, 4, 4, 1, 4, 1, 0);
        set(after, 4, 4, 3, 2, 3, 1);
        HouseCounts.Counts c = HouseCounts.compare(4, 4, 4, 2, before, after);
        assertEquals(1, c.gone(), "a fallen block is damage");
        assertEquals(1, c.fallen());
        assertEquals(0, c.moved());
        assertEquals(1.0 / 27.0, c.damageShare(), 1e-12);
    }

    @Test
    void aSunkHouseThatAlsoLostItsRoofBlock() {
        int sx = 4, sy = 4, sz = 4, below = 2;
        int[] before = house(sx, sy, sz, below), after = grid(sx, sy, sz, below);
        // The whole house one block down, as in aSunkHouseIsFoundLowerDown...
        for (int y = 0; y < below - 1; y++) for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) set(after, sx, sz, x, y, z, 9);
        for (int z = 0; z < sz; z++) for (int x = 3; x < sx; x++) set(after, sx, sz, x, below - 1, z, 9);
        for (int x = 0; x < 3; x++) set(after, sx, sz, x, below - 1, 3, 9);
        for (int y = below - 1; y < below + 2; y++) for (int z = 0; z < 3; z++) for (int x = 0; x < 3; x++) set(after, sx, sz, x, y, z, 1);
        // ...but its middle roof block came down off it and lies on the ground beside it.
        set(after, sx, sz, 1, below + 1, 1, 0);
        set(after, sx, sz, 3, below, 3, 1);
        HouseCounts.Counts c = HouseCounts.compare(sx, sy, sz, below, before, after);
        assertEquals(26, c.moved(), "carried down with their columns");
        assertEquals(1, c.gone());
        assertEquals(1, c.fallen());
        assertEquals(1.0, c.sunk(), 1e-12);
    }

    @Test
    void aSunkHouseIsFoundLowerDown() {
        int sx = 4, sy = 4, sz = 4, below = 2;
        int[] before = house(sx, sy, sz, below), after = grid(sx, sy, sz, below);
        // The whole house one block down: its lowest layer where the ground's top was.
        for (int y = 0; y < below - 1; y++) for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) set(after, sx, sz, x, y, z, 9);
        for (int z = 0; z < sz; z++) for (int x = 3; x < sx; x++) set(after, sx, sz, x, below - 1, z, 9);
        for (int x = 0; x < 3; x++) set(after, sx, sz, x, below - 1, 3, 9);
        for (int y = below - 1; y < below + 2; y++) for (int z = 0; z < 3; z++) for (int x = 0; x < 3; x++) set(after, sx, sz, x, y, z, 1);
        HouseCounts.Counts c = HouseCounts.compare(sx, sy, sz, below, before, after);
        assertEquals(27, c.blocks());
        assertEquals(0, c.gone(), "a house that went down whole lost nothing");
        assertEquals(27, c.moved(), "every block of it is somewhere else now");
        assertEquals(1.0, c.sunk(), 1e-12);
        assertEquals(9, c.sunkColumns());
    }

    @Test
    void aRoofFallenOnAFloorStillThereIsNotSinking() {
        int sx = 4, sy = 5, sz = 4, below = 3;
        int[] before = grid(sx, sy, sz, below), after = grid(sx, sy, sz, below);
        // One column: a floor block at the bottom of the house and a roof block four over it.
        set(before, sx, sz, 1, below, 1, 1);
        set(before, sx, sz, 1, below + 4, 1, 2);
        // The roof came down onto the floor; nothing went into the ground.
        set(after, sx, sz, 1, below, 1, 1);
        set(after, sx, sz, 1, below + 1, 1, 2);
        HouseCounts.Counts c = HouseCounts.compare(sx, sy, sz, below, before, after);
        assertEquals(0.0, c.sunk());
        assertEquals(0, c.sunkColumns());
        assertEquals(0, c.moved());
        assertEquals(1, c.gone(), "the roof fell: damage");
        assertEquals(1, c.fallen());
    }

    /** One column of kind 1: ground (kind 9) under a footing of kind 1 at layers 5 to 7, the wall at 8 to 12. */
    private static int[] footedWall(int sx, int sy, int sz, int below) {
        int[] g = grid(sx, sy, sz, below);
        for (int y = 0; y < 5; y++) set(g, sx, sz, 0, y, 0, 9);
        for (int y = 5; y < below + 5; y++) set(g, sx, sz, 0, y, 0, 1);
        return g;
    }

    @Test
    void aWallThatLostItsTopOverAFootingOfItsOwnBlockHasNotSunk() {
        int sx = 1, sy = 6, sz = 1, below = 8;
        int[] before = footedWall(sx, sy, sz, below), after = before.clone();
        // The top two blocks of the wall shaken off; the footing and the rest of the wall still where they were.
        set(after, sx, sz, 0, below + 3, 0, 0);
        set(after, sx, sz, 0, below + 4, 0, 0);
        HouseCounts.Counts c = HouseCounts.compare(sx, sy, sz, below, before, after);
        assertEquals(5, c.blocks());
        assertEquals(2, c.gone());
        assertEquals(0, c.moved());
        assertEquals(0.0, c.sunk());
        assertEquals(0, c.sunkColumns());
    }

    @Test
    void aWallOnAFootingOfItsOwnBlockThatWentDownIsSunk() {
        int sx = 1, sy = 6, sz = 1, below = 8;
        int[] before = footedWall(sx, sy, sz, below), after = grid(sx, sy, sz, below);
        // Footing and wall one block down, into the ground's top layer.
        for (int y = 0; y < 4; y++) set(after, sx, sz, 0, y, 0, 9);
        for (int y = 4; y < below + 4; y++) set(after, sx, sz, 0, y, 0, 1);
        HouseCounts.Counts c = HouseCounts.compare(sx, sy, sz, below, before, after);
        assertEquals(0, c.gone());
        assertEquals(5, c.moved());
        assertEquals(1.0, c.sunk(), 1e-12);
        assertEquals(1, c.sunkColumns());
    }

    @Test
    void aBlockOfAnotherKindInItsPlaceIsStillGone() {
        int[] before = house(4, 4, 4, 2), after = before.clone();
        set(after, 4, 4, 1, 4, 1, 5);
        HouseCounts.Counts c = HouseCounts.compare(4, 4, 4, 2, before, after);
        assertEquals(1, c.gone());
        assertEquals(0, c.fallen());
        assertEquals(0, c.moved());
    }

    @Test
    void mismatchedGridsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> HouseCounts.compare(2, 2, 2, 1, new int[24], new int[23]));
    }

    // === RuptureLine ========================================================

    @Test
    void aStraightTraceRunsAlongItsBearing() {
        List<QuakePlanner.TracePoint> east = RuptureLine.straight(100, -50, 90.0, 400);
        QuakePlanner.TracePoint a = east.get(0), b = east.get(east.size() - 1);
        assertEquals(-100, a.x());
        assertEquals(300, b.x());
        assertEquals(-50, a.z());
        assertEquals(-50, b.z());
        assertEquals(400.0, RuptureLine.length(east), 1e-9);
        for (int i = 1; i < east.size(); i++) {
            assertTrue(east.get(i).x() - east.get(i - 1).x() <= RuptureLine.STEP, "points no further apart than the step");
        }
        // The middle slips most, the ends least.
        assertEquals(1.0, east.get(east.size() / 2).slip(), 1e-9);
        assertTrue(a.slip() < 0.01 && b.slip() < 0.01);
        // North is towards negative Z.
        List<QuakePlanner.TracePoint> north = RuptureLine.straight(0, 0, 0.0, 100);
        assertEquals(50, north.get(0).z());
        assertEquals(-50, north.get(north.size() - 1).z());
        assertEquals(0, north.get(0).x());
    }

    @Test
    void theSameCommandLaysTheSameLine() {
        assertEquals(RuptureLine.straight(7, 9, 33.0, 1234), RuptureLine.straight(7, 9, 33.0, 1234));
        assertEquals(1, RuptureLine.straight(7, 9, 33.0, 0).size());
    }

    @Test
    void distanceToAPolyline() {
        List<QuakePlanner.TracePoint> line = List.of(
                new QuakePlanner.TracePoint(0, 0, 1, 0, 1),
                new QuakePlanner.TracePoint(100, 0, 0, 1, 1),
                new QuakePlanner.TracePoint(100, 100, 0, 1, 1));
        assertEquals(30.0, RuptureLine.distance(line, 50, 30), 1e-9, "across the first leg");
        assertEquals(20.0, RuptureLine.distance(line, 120, 60), 1e-9, "across the second leg");
        assertEquals(50.0, RuptureLine.distance(line, -30, 40), 1e-9, "past its end, to the end point");
        assertEquals(0.0, RuptureLine.distance(line, 100, 50), 1e-9);
        // Between two far-apart points the line, not the nearest point, gives the distance.
        assertEquals(10.0, RuptureLine.distance(List.of(new QuakePlanner.TracePoint(0, 0, 1, 0, 1),
                new QuakePlanner.TracePoint(1000, 0, 1, 0, 1)), 500, 10), 1e-9);
    }

    @Test
    void theBrokenGroundAndTheShakingLineShareMiddleAndBearing() {
        ExperimentHouses.QuakeRecord q = new ExperimentHouses.QuakeRecord(1L, "transform", 7.0, 10.0, 0, 0, 90.0,
                FixedQuake.STRIKE_GIVEN, 1000, 200, 0L, "w-q1-20261212-120000.csv");
        // Beside the shaking line, past the scarp's east end.
        assertEquals(30.0, RuptureLine.distance(q.felt(), 400, 30), 1e-9);
        assertEquals(Math.hypot(300, 30), RuptureLine.distance(q.broken(), 400, 30), 1e-9);
        // Beside the scarp both are the same.
        assertEquals(RuptureLine.distance(q.felt(), 50, -20), RuptureLine.distance(q.broken(), 50, -20), 1e-9);
        assertEquals(200.0, RuptureLine.length(q.broken()), 1e-9);
        assertTrue(ExperimentCsv.COLUMNS.contains("broken_length") && ExperimentCsv.COLUMNS.contains("dist_broken"));
    }

    @Test
    void aLineHasOneBearingEitherWay() {
        assertEquals(90.0, RuptureLine.bearing(1, 0), 1e-9, "east");
        assertEquals(90.0, RuptureLine.bearing(-1, 0), 1e-9, "west is the same line");
        assertEquals(0.0, RuptureLine.bearing(0, -1), 1e-9, "north");
        assertEquals(0.0, RuptureLine.bearing(0, 1), 1e-9, "south is the same line");
        assertEquals(45.0, RuptureLine.bearing(1, -1), 1e-9, "north-east");
        assertEquals(45.0, RuptureLine.bearing(-1, 1), 1e-9);
        assertEquals(135.0, RuptureLine.bearing(1, 1), 1e-9, "south-east");
        assertEquals(90.0, RuptureLine.bearing(0, 0), 1e-9, "no direction: east and west");
        // The bearing lays the line back along the same direction.
        double[] d = RuptureLine.direction(RuptureLine.bearing(0.6, 0.8));
        assertEquals(0.0, Math.abs(d[0] * 0.8 - d[1] * 0.6), 1e-9);
    }

    @Test
    void theStrikeComesFromTheCommandTheBoundaryOrTheDefault() {
        FixedQuake.Strike given = FixedQuake.strike(400.0, true, 1, 0);
        assertEquals(40.0, given.degrees(), 1e-9);
        assertEquals(FixedQuake.STRIKE_GIVEN, given.source());
        FixedQuake.Strike boundary = FixedQuake.strike(Double.NaN, true, 0.6, -0.8);
        assertEquals(RuptureLine.bearing(0.6, -0.8), boundary.degrees(), 1e-9);
        assertEquals(FixedQuake.STRIKE_BOUNDARY, boundary.source());
        FixedQuake.Strike outside = FixedQuake.strike(Double.NaN, false, 0.6, -0.8);
        assertEquals(90.0, outside.degrees(), 1e-9);
        assertEquals(FixedQuake.STRIKE_DEFAULT, outside.source());
        assertEquals(FixedQuake.STRIKE_DEFAULT, FixedQuake.strike(Double.NaN, true, 0, 0).source(), "no line direction known");
        assertTrue(ExperimentCsv.COLUMNS.contains("strike_source"));
    }

    @Test
    void aBeltGivesItsStrikeOutsideTheFaultZone() {
        FixedQuake.Strike belt = FixedQuake.strike(Double.NaN, false, true, 0.6, -0.8);
        assertEquals(RuptureLine.bearing(0.6, -0.8), belt.degrees(), 1e-9);
        assertEquals(FixedQuake.STRIKE_BELT, belt.source());
        assertEquals(FixedQuake.STRIKE_BOUNDARY, FixedQuake.strike(Double.NaN, true, true, 0.6, -0.8).source());
        assertEquals(FixedQuake.STRIKE_GIVEN, FixedQuake.strike(10.0, false, true, 0.6, -0.8).source());
        assertEquals(FixedQuake.STRIKE_DEFAULT, FixedQuake.strike(Double.NaN, false, false, 0.6, -0.8).source());
    }

    @Test
    void theSeedFollowsTheCommand() {
        long a = FixedQuake.seed(12345L, FaultType.TRANSFORM, 6.5, 10.0, 0, 0, 90.0, 0);
        assertEquals(a, FixedQuake.seed(12345L, FaultType.TRANSFORM, 6.5, 10.0, 0, 0, 90.0, 0));
        assertNotEquals(a, FixedQuake.seed(12345L, FaultType.TRANSFORM, 6.6, 10.0, 0, 0, 90.0, 0));
        assertNotEquals(a, FixedQuake.seed(12346L, FaultType.TRANSFORM, 6.5, 10.0, 0, 0, 90.0, 0));
        assertNotEquals(a, FixedQuake.seed(12345L, FaultType.DIVERGENT, 6.5, 10.0, 0, 0, 90.0, 0));
    }

    // === ExperimentCsv ======================================================

    /**
     * The time terms come after every column the older files had, in their order, and the "after" columns after them,
     * the dynamic score last.
     */
    @Test
    void theTimeTermsComeAfterTheOldColumns() {
        int t = ExperimentCsv.COLUMNS.indexOf("minutes_since_quake");
        assertEquals(List.of("minutes_since_quake", "aftershock_rate", "clock_fill", "clock_prob", "stress_advance"),
                ExperimentCsv.COLUMNS.subList(t, t + 5));
        assertEquals(t - 1, ExperimentCsv.COLUMNS.indexOf("snapshot_game_time"));
        assertEquals(t + 5, ExperimentCsv.COLUMNS.indexOf("risk_after"));
        assertEquals(0, ExperimentCsv.COLUMNS.indexOf("time"));
        int n = ExperimentCsv.COLUMNS.size();
        assertEquals("risk_dynamic_after", ExperimentCsv.COLUMNS.get(n - 1));
        assertEquals(n, new java.util.HashSet<>(ExperimentCsv.COLUMNS).size(), "no column twice");
    }

    @Test
    void aRowFollowsTheHeader() {
        Map<String, Object> row = new HashMap<>();
        row.put("house", "concrete_a");
        row.put("mw", 6.5);
        row.put("blocks", 412);
        row.put("damage_share", 0.123456);
        row.put("risk_score", Double.NaN);
        String line = ExperimentCsv.line(row);
        String[] cells = line.split(",", -1);
        assertEquals(ExperimentCsv.COLUMNS.size(), cells.length);
        assertEquals(ExperimentCsv.COLUMNS.size(), ExperimentCsv.header().split(",").length);
        assertEquals("concrete_a", cells[ExperimentCsv.COLUMNS.indexOf("house")]);
        assertEquals("6.5", cells[ExperimentCsv.COLUMNS.indexOf("mw")]);
        assertEquals("412", cells[ExperimentCsv.COLUMNS.indexOf("blocks")]);
        assertEquals("0.1235", cells[ExperimentCsv.COLUMNS.indexOf("damage_share")]);
        assertEquals("", cells[ExperimentCsv.COLUMNS.indexOf("risk_score")], "an unknown value is an empty cell");
        assertEquals("", cells[ExperimentCsv.COLUMNS.indexOf("gone")]);
        assertTrue(ExperimentCsv.COLUMNS.contains("risk_score"));
    }

    @Test
    void eachQuakeHasItsOwnFileName() {
        java.time.LocalDateTime when = java.time.LocalDateTime.of(2026, 12, 12, 9, 5, 7);
        assertEquals("edu-q123456-20261212-090507.csv", ExperimentCsv.quakeFileName("edu", 123456L, when));
        assertEquals("edu-compare-20261212.csv", ExperimentCsv.compareFileName("edu", when));
    }

    @Test
    void cellsAreWrittenPlainly() {
        assertEquals("", ExperimentCsv.cell(null));
        assertEquals("", ExperimentCsv.cell(Double.POSITIVE_INFINITY));
        assertEquals("2", ExperimentCsv.cell(2.0));
        assertEquals("-0.00001", ExperimentCsv.cell(-0.00001), "a small number keeps its figures");
        assertEquals("0.00002475", ExperimentCsv.cell(2.4752475e-5));
        assertEquals("0", ExperimentCsv.cell(-1e-12));
        assertEquals("-3.25", ExperimentCsv.cell(-3.25));
        assertEquals("1234567", ExperimentCsv.cell(1234567L));
        assertEquals("\"a,b\"", ExperimentCsv.cell("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", ExperimentCsv.cell("say \"hi\""));
    }

    // === ShakingMeasures ====================================================

    @Test
    void mercalliFromTheModsIntensity() {
        assertEquals(7.1, ShakingMeasures.mercalli(6.0), 1e-9);
        assertEquals(1.0, ShakingMeasures.mercalli(0.0), 1e-9);
        assertEquals(12.0, ShakingMeasures.mercalli(20.0), 1e-9);
    }

    @Test
    void accelerationFromMercalli() {
        // Worden et al. 2012: MMI 8 is about 0.4 g, MMI 6 about 0.11 g, MMI 3 about 0.6 percent of g.
        assertEquals(0.401, ShakingMeasures.pgaG(8.0), 0.002);
        assertEquals(0.115, ShakingMeasures.pgaG(6.0), 0.002);
        assertEquals(0.0062, ShakingMeasures.pgaG(3.0), 0.0003);
        // The two lines meet near MMI 4.2, so the acceleration hardly steps there.
        double below = ShakingMeasures.pgaG(4.2199), above = ShakingMeasures.pgaG(4.2201);
        assertEquals(below, above, below * 0.01);
        assertTrue(ShakingMeasures.pgaG(9.0) > ShakingMeasures.pgaG(8.0));
    }
}
