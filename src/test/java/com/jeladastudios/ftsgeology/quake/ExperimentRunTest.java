// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The pure parts of the automatic experiment: the plan, the house template, the region bookkeeping, the run file. */
class ExperimentRunTest {

    // === The plan ===========================================================

    private static ExperimentPlan.Plan example() throws ExperimentPlan.PlanException {
        return ExperimentPlan.parse("example", ExperimentPlan.EXAMPLE);
    }

    @Test
    void theExamplePlanReads() throws Exception {
        ExperimentPlan.Plan p = example();
        assertEquals(7.0, p.magnitude());
        assertEquals("collision", p.faultType());
        assertEquals(1640, p.epicentreX());
        assertEquals(590, p.epicentreZ());
        assertTrue(Double.isNaN(p.strike()), "no strike given: the boundary's");
        assertEquals(List.of(300, 1000, 2000), p.distances());
        assertEquals(5, p.repeats());
        assertEquals(4, p.factors().size());
        assertEquals(300, p.combinedDistance());
        assertEquals(16, p.houses());
        assertEquals(16, ExperimentPlan.houses(p).size());
    }

    @Test
    void theHousesChangeOneFactorEach() throws Exception {
        ExperimentPlan.Plan p = example();
        List<ExperimentPlan.HouseSpec> hs = ExperimentPlan.houses(p);
        ExperimentPlan.Variant ref = p.reference();
        Set<String> names = new HashSet<>();
        for (ExperimentPlan.HouseSpec h : hs) {
            assertTrue(names.add(h.name()), "names are unique");
            assertTrue(h.name().matches("[A-Za-z][A-Za-z0-9_-]{0,31}"), h.name());
            int changed = 0;
            for (String f : ExperimentPlan.FACTORS) if (!h.variant().level(f).equals(ref.level(f))) changed++;
            switch (h.factor()) {
                case ExperimentPlan.REFERENCE -> assertEquals(0, changed);
                case ExperimentPlan.COMBINED -> {
                    assertEquals(2, changed);
                    assertEquals("wood+liquefiable", h.level());
                    assertEquals(300, h.distance());
                }
                default -> {
                    assertEquals(1, changed, h.name());
                    assertEquals(h.variant().level(h.factor()), h.level());
                }
            }
        }
        assertEquals("d300_ref", hs.get(0).name());
        assertEquals("8", hs.get(2).level());
        assertEquals("yes", hs.get(3).level());
    }

    @Test
    void defaultsFillAShortPlan() throws Exception {
        ExperimentPlan.Plan p = ExperimentPlan.parse("short", "{\"magnitude\": 6.5, \"fault_type\": \"transform\", \"epicentre\": [0, 0]}");
        assertEquals(10.0, p.depthKm());
        assertEquals(List.of(300, 1000, 2000), p.distances());
        assertEquals(5, p.repeats());
        assertEquals(1, p.side());
        assertEquals(16, p.houses());
        ExperimentPlan.Plan none = ExperimentPlan.parse("none",
                "{\"magnitude\": 6.5, \"fault_type\": \"rift\", \"epicentre\": [0, 0], \"combined\": null, \"factors\": {\"soil\": \"liquefiable\"}}");
        assertTrue(none.combined().isEmpty());
        assertEquals(6, none.houses());
    }

    @Test
    void aFaultLineGivesTheEpicentreStrikeAndLength() throws Exception {
        ExperimentPlan.Plan p = ExperimentPlan.parse("line",
                "{\"magnitude\": 7, \"fault_type\": \"collision\", \"fault_line\": [0, 0, 1000, 0]}");
        assertEquals(500, p.epicentreX());
        assertEquals(0, p.epicentreZ());
        assertEquals(90.0, p.strike(), 1e-9);
        assertEquals(1000, p.length());
    }

    @Test
    void badPlansAreRefusedWithTheField() {
        String[][] cases = {
                {"{}", "magnitude"},
                {"{\"magnitude\": 7, \"fault_type\": \"thrust\", \"epicentre\": [0,0]}", "fault_type"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\"}", "epicentre"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"factors\": {\"material\": \"concrete\"}}", "same"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"factors\": {\"roof\": 1}}", "roof"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"combined\": {\"material\": \"wood\", \"soil\": \"liquefiable\", \"distance\": 500}}", "distance"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"combined\": {\"material\": \"wood\"}}", "two"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"factors\": {\"footing\": 9}}", "footing"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"repeats\": 0}", "repeats"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"distances\": [300, 300]}", "twice"},
                {"{\"magnitude\": 7, \"fault_type\": \"rift\", \"epicentre\": [0,0], \"side\": 2}", "side"},
                {"[1, 2]", "object"},
                {"{\"magnitude\": ", "JSON"},
        };
        for (String[] c : cases) {
            ExperimentPlan.PlanException e = assertThrows(ExperimentPlan.PlanException.class, () -> ExperimentPlan.parse("x", c[0]), c[0]);
            assertTrue(e.getMessage().contains(c[1]), c[0] + " -> " + e.getMessage());
        }
    }

    @Test
    void theLayoutGivesEveryHouseItsOwnChunkAtItsDistance() throws Exception {
        ExperimentPlan.Plan p = example();
        for (double strike : new double[]{0, 53, 90, 137.5}) {
            List<ExperimentPlan.Site> sites = ExperimentPlan.layout(p, strike);
            assertEquals(16, sites.size());
            List<QuakePlanner.TracePoint> line = RuptureLine.straight(p.epicentreX(), p.epicentreZ(), strike, 40_000);
            for (int i = 0; i < sites.size(); i++) {
                ExperimentPlan.Site a = sites.get(i);
                assertEquals(8, Math.floorMod(a.x(), 16), "on a chunk's middle block");
                assertEquals(8, Math.floorMod(a.z(), 16));
                double d = RuptureLine.distance(line, a.x(), a.z());
                assertEquals(a.spec().distance(), d, 13.0, a.spec().name() + " at strike " + strike);
                for (int j = 0; j < i; j++) {
                    ExperimentPlan.Site b = sites.get(j);
                    int cheb = Math.max(Math.abs((a.x() >> 4) - (b.x() >> 4)), Math.abs((a.z() >> 4) - (b.z() >> 4)));
                    assertTrue(cheb >= 2, a.spec().name() + " next to " + b.spec().name());
                }
            }
        }
    }

    @Test
    void theOtherSideIsTheMirror() throws Exception {
        ExperimentPlan.Plan p = example();
        ExperimentPlan.Plan q = ExperimentPlan.parse("left", ExperimentPlan.EXAMPLE.replace("\"side\": 1", "\"side\": -1"));
        ExperimentPlan.Site a = ExperimentPlan.layout(p, 90).get(0), b = ExperimentPlan.layout(q, 90).get(0);
        // Strike 90 runs east; the right-hand side is south (+z), the left north.
        assertTrue(a.z() > p.epicentreZ() + 250);
        assertTrue(b.z() < p.epicentreZ() - 250);
    }

    @Test
    void alongIsWhereTheMiddleReallyStands() throws Exception {
        ExperimentPlan.Plan p = example();
        for (double strike : new double[]{0, 53, 137.5}) {
            double[] along = RuptureLine.direction(strike);
            for (ExperimentPlan.Site s : ExperimentPlan.layout(p, strike)) {
                double real = (s.x() - p.epicentreX()) * along[0] + (s.z() - p.epicentreZ()) * along[1];
                assertEquals(real, s.along(), 1e-9, s.spec().name());
            }
        }
    }

    @Test
    void theSlotSeedIsReadAndDefaults() throws Exception {
        assertEquals(377L, example().slotSeed());
        String noSeed = ExperimentPlan.EXAMPLE.replace("  \"slot_seed\": 377,\n", "");
        assertEquals(ExperimentPlan.DEFAULT_SLOT_SEED, ExperimentPlan.parse("x", noSeed).slotSeed());
        assertEquals(42L, ExperimentPlan.parse("x", ExperimentPlan.EXAMPLE.replace("\"slot_seed\": 377", "\"slot_seed\": 42")).slotSeed());
        assertThrows(ExperimentPlan.PlanException.class,
                () -> ExperimentPlan.parse("x", ExperimentPlan.EXAMPLE.replace("\"slot_seed\": 377", "\"slot_seed\": 1.5")));
        assertEquals(6, example().maxSpread());
        assertEquals(ExperimentPlan.DEFAULT_SPREAD, ExperimentPlan.parse("x", ExperimentPlan.EXAMPLE.replace("  \"max_spread\": 6,\n", "")).maxSpread());
        assertEquals(10, ExperimentPlan.parse("x", ExperimentPlan.EXAMPLE.replace("\"max_spread\": 6", "\"max_spread\": 10")).maxSpread());
        assertThrows(ExperimentPlan.PlanException.class,
                () -> ExperimentPlan.parse("x", ExperimentPlan.EXAMPLE.replace("\"max_spread\": 6", "\"max_spread\": 1")));
    }

    @Test
    void theHousesAreShuffledWithinEachDistance() throws Exception {
        ExperimentPlan.Plan p = example();
        List<ExperimentPlan.Site> slots = ExperimentPlan.layout(p, 53);
        Set<Integer> refSlots = new HashSet<>();
        Set<Long> seeds = new HashSet<>();
        for (int world = 0; world < 3; world++) {
            for (int repeat = 1; repeat <= 10; repeat++) {
                long seed = ExperimentPlan.repeatSeed(p.slotSeed(), 12345L + world, repeat);
                assertTrue(seed >= 0);
                seeds.add(seed);
                List<ExperimentPlan.HouseSpec> a = ExperimentPlan.assign(slots, seed);
                assertEquals(a, ExperimentPlan.assign(slots, seed), "the same seed gives the same order");
                assertEquals(slots.size(), a.size());
                Set<String> names = new HashSet<>();
                for (int i = 0; i < a.size(); i++) {
                    assertEquals(slots.get(i).spec().distance(), a.get(i).distance(), "a house stays at its distance");
                    assertTrue(names.add(a.get(i).name()), "every house once");
                    if (a.get(i).name().equals("d300_ref")) refSlots.add(i);
                }
            }
        }
        assertEquals(30, seeds.size(), "a seed for every repeat of every world");
        assertTrue(refSlots.size() >= 4, "the reference moves over the slots: " + refSlots);
    }

    // === The template =======================================================

    private static List<ExperimentPlan.Variant> variants() {
        List<ExperimentPlan.Variant> out = new ArrayList<>();
        for (ExperimentPlan.Material m : ExperimentPlan.Material.values()) {
            for (int f : new int[]{0, 3, 8}) {
                for (boolean iso : new boolean[]{false, true}) {
                    for (ExperimentPlan.Soil s : ExperimentPlan.Soil.values()) out.add(new ExperimentPlan.Variant(m, f, iso, s));
                }
            }
        }
        return out;
    }

    @Test
    void everyVariantHasTheSameHouse() {
        HouseTemplate.Kind[][][] first = null;
        for (ExperimentPlan.Variant v : variants()) {
            int blocks = 0, footing = 0, isolators = 0;
            HouseTemplate.Kind[][][] shape = new HouseTemplate.Kind[15][23][15];
            for (int dx = -7; dx <= 7; dx++) {
                for (int dy = HouseTemplate.REGION_BOTTOM; dy <= HouseTemplate.REGION_TOP; dy++) {
                    for (int dz = -7; dz <= 7; dz++) {
                        HouseTemplate.Kind k = HouseTemplate.kind(v, dx, dy, dz);
                        if (HouseTemplate.house(k)) {
                            blocks++;
                            assertTrue(dy >= 1 && dy <= HouseTemplate.HEIGHT && Math.abs(dx) <= 3 && Math.abs(dz) <= 3);
                        }
                        if (k == HouseTemplate.Kind.FOOTING) footing++;
                        if (k == HouseTemplate.Kind.ISOLATOR) isolators++;
                        if (dy >= 1) shape[dx + 7][dy + 11][dz + 7] = HouseTemplate.house(k) ? HouseTemplate.Kind.WALL : k;
                        if (Math.abs(dx) == 7 || Math.abs(dz) == 7 || dy < -HouseTemplate.SOIL || dy > HouseTemplate.CLEAR_TOP) {
                            assertEquals(HouseTemplate.Kind.KEEP, k, "the outer ring is left alone");
                        }
                    }
                }
            }
            assertEquals(HouseTemplate.BLOCKS, blocks, v.toString());
            assertEquals(v.isolator() ? 4 : 0, isolators);
            assertEquals(49 * v.footing(), footing, v.toString());
            if (first == null) first = shape;
            else assertTrue(java.util.Arrays.deepEquals(first, shape), "the same shape over the ground: " + v);
        }
    }

    @Test
    void theIsolatorsCarryEveryColumnOfTheHouse() {
        ExperimentPlan.Variant v = new ExperimentPlan.Variant(ExperimentPlan.Material.CONCRETE, 0, true, ExperimentPlan.Soil.FIRM);
        List<int[]> iso = new ArrayList<>();
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) if (HouseTemplate.kind(v, dx, 0, dz) == HouseTemplate.Kind.ISOLATOR) iso.add(new int[]{dx, dz});
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                boolean carried = false;
                for (int[] p : iso) {
                    long at = net.minecraft.core.BlockPos.asLong(p[0], 0, p[1]);
                    carried |= Isolation.carries(at, dx, 1, dz);
                }
                assertTrue(carried, dx + " " + dz);
            }
        }
    }

    @Test
    void liquefiableGroundIsWetUnderEveryColumnAndSandInTheMiddle() {
        ExperimentPlan.Variant v = new ExperimentPlan.Variant(ExperimentPlan.Material.WOOD, 0, false, ExperimentPlan.Soil.LIQUEFIABLE);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                boolean wet = false;
                for (int ox = -3; ox <= 3; ox++) {
                    for (int oz = -3; oz <= 3; oz++) {
                        if (ox * ox + oz * oz > 10) continue;
                        for (int dy = -2; dy <= 1; dy++) wet |= HouseTemplate.kind(v, dx + ox, dy, dz + oz) == HouseTemplate.Kind.WATER;
                    }
                }
                assertTrue(wet, "water near " + dx + " " + dz);
                int loose = 0;
                for (int dy = 0; dy > -6; dy--) {
                    HouseTemplate.Kind k = HouseTemplate.kind(v, dx, dy, dz);
                    if (k == HouseTemplate.Kind.SAND || k == HouseTemplate.Kind.MUD) loose++;
                }
                assertTrue(loose >= 3);
                // Nothing that falls stands over water.
                for (int dy = -9; dy < 0; dy++) {
                    if (HouseTemplate.kind(v, dx, dy, dz) == HouseTemplate.Kind.WATER) {
                        assertNotEquals(HouseTemplate.Kind.SAND, HouseTemplate.kind(v, dx, dy + 1, dz));
                    }
                }
            }
        }
        for (int dy = 0; dy > -HouseTemplate.SOIL; dy--) assertEquals(HouseTemplate.Kind.SAND, HouseTemplate.kind(v, 0, dy, 0));
        assertEquals(HouseTemplate.Kind.STONE, HouseTemplate.kind(v, 0, -HouseTemplate.SOIL, 0));
        ExperimentPlan.Variant firm = new ExperimentPlan.Variant(ExperimentPlan.Material.WOOD, 0, false, ExperimentPlan.Soil.FIRM);
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = 0; dy >= -HouseTemplate.SOIL; dy--) assertEquals(HouseTemplate.Kind.STONE, HouseTemplate.kind(firm, dx, dy, dz));
            }
        }
    }

    // === The region =========================================================

    @Test
    void aRegionIsPutBackExactlyFromTheBottomUp() {
        Map<Long, String> world = new HashMap<>();
        for (int x = 0; x < 5; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 3; z++) {
            world.put(net.minecraft.core.BlockPos.asLong(x, y, z), y < 2 ? "stone" : (x == 2 ? "wall" : "air"));
        }
        RegionCells.Reader<String> read = (x, y, z) -> world.get(net.minecraft.core.BlockPos.asLong(x, y, z));
        RegionCells<String> r = RegionCells.capture(0, 0, 0, 5, 4, 3, read);
        assertEquals(60, r.cells());
        assertEquals(3, r.kinds());
        assertEquals(0, r.diffs(read));
        assertEquals("wall", r.at(2, 3, 1));
        // The quake: the wall gone, a block fallen beside it, a hole in the ground.
        for (int z = 0; z < 3; z++) world.put(net.minecraft.core.BlockPos.asLong(2, 3, z), "air");
        world.put(net.minecraft.core.BlockPos.asLong(3, 2, 0), "wall");
        world.put(net.minecraft.core.BlockPos.asLong(0, 0, 0), "sand");
        assertEquals(5, r.diffs(read));
        List<Integer> ys = new ArrayList<>();
        int put = r.restore(read, (x, y, z, s) -> {
            ys.add(y);
            world.put(net.minecraft.core.BlockPos.asLong(x, y, z), s);
        });
        assertEquals(5, put);
        assertEquals(0, r.diffs(read));
        for (int i = 1; i < ys.size(); i++) assertTrue(ys.get(i) >= ys.get(i - 1), "bottom up");
        assertEquals(0, r.restore(read, (x, y, z, s) -> fail("nothing left to put back")));
        assertFalse(r.contains(5, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> r.at(0, 4, 0));
    }

    // === The run file =======================================================

    @Test
    void theRunFileKeepsTheExperimentColumnsAfterItsOwn() {
        String header = ExperimentRun.header();
        String[] cols = header.split(",");
        assertEquals(ExperimentRun.RUN_COLUMNS.size() + ExperimentCsv.COLUMNS.size(), cols.length);
        assertEquals("run_id", cols[0]);
        assertEquals("restore_diffs", cols[ExperimentRun.RUN_COLUMNS.size() - 1]);
        assertEquals("time", cols[ExperimentRun.RUN_COLUMNS.size()]);
        Map<String, Object> row = new HashMap<>();
        row.put("run_id", "p-1");
        row.put("repeat", 2);
        row.put("level", "wood+liquefiable");
        row.put("gone", 12);
        row.put("blocks", 189);
        String line = ExperimentRun.line(row);
        assertEquals(cols.length, line.split(",", -1).length);
        String[] cells = line.split(",", -1);
        assertEquals("p-1", cells[0]);
        assertEquals("2", cells[2]);
        assertEquals("wood+liquefiable", cells[4]);
        int gone = java.util.Arrays.asList(cols).indexOf("gone");
        assertEquals("12", cells[gone]);
    }
}
