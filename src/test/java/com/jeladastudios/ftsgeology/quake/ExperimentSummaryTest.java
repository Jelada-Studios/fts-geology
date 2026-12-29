package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The chat summary of {@code /geology experiment auto}: groups, means, the distance check, the plan's name. */
class ExperimentSummaryTest {

    private static final String HEAD = "run_id,plan,repeat,factor,level,target_distance,house,dist_plate_boundary,"
            + "dist_rupture,damage_share,risk_score";

    @Test
    void groupsAreMeanedPerDistanceAndHouse() {
        List<String> lines = List.of(HEAD,
                "r1,p,1,reference,reference,1000,d1000_ref,1010,1000,0.1,2.0",
                "r1,p,1,reference,reference,300,d300_ref,320,300,0.4,3.0",
                "r1,p,1,material,wood,300,d300_material,310,300,0.6,5.0",
                "r1,p,2,reference,reference,300,d300_ref,300,300,0.2,3.5",
                "r1,p,2,material,wood,300,d300_material,300,300,,4.0",
                "r0,p,1,reference,reference,300,d300_ref,9999,0,1.0,9.0",
                "");
        ExperimentSummary.Summary s = ExperimentSummary.of(lines, "r1");
        assertEquals(5, s.rows(), "the other run's row is left out");
        assertEquals(3, s.groups().size());
        ExperimentSummary.Group ref300 = s.groups().get(0), wood300 = s.groups().get(1), ref1000 = s.groups().get(2);
        assertEquals(300, ref300.distance());
        assertEquals("reference", ref300.factor());
        assertEquals(2, ref300.n());
        assertEquals(0.3, ref300.meanDamage(), 1e-9);
        assertEquals(3.25, ref300.meanRisk(), 1e-9);
        assertEquals("wood", wood300.level());
        assertEquals(2, wood300.n(), "a row with an empty cell still counts in n");
        assertEquals(0.6, wood300.meanDamage(), 1e-9, "the empty cell is left out of the mean");
        assertEquals(4.5, wood300.meanRisk(), 1e-9);
        assertEquals(1000, ref1000.distance());
        assertEquals(1, ref1000.n());
        // Gaps 10, 20, 10, 0, 0 over five rows.
        assertEquals(5, s.gapRows());
        assertEquals(8.0, s.meanGap(), 1e-9);
        assertEquals(20.0, s.largestGap(), 1e-9);
        assertFalse(s.gapLarge());
    }

    @Test
    void aLargeGapWarns() {
        List<String> lines = List.of(HEAD,
                "r,p,1,reference,reference,300,a,900,300,0.1,1",
                "r,p,1,soil,liquefiable,300,b,50,300,0.1,1");
        ExperimentSummary.Summary s = ExperimentSummary.of(lines, null);
        assertEquals(425.0, s.meanGap(), 1e-9);
        assertTrue(s.gapLarge());
    }

    @Test
    void quotedCellsAndEmptyFiles() {
        assertEquals(List.of("a", "b,c", "d\"e", ""), ExperimentSummary.split("a,\"b,c\",\"d\"\"e\","));
        ExperimentSummary.Summary s = ExperimentSummary.of(List.of(), "x");
        assertEquals(0, s.rows());
        assertTrue(s.groups().isEmpty());
        assertFalse(s.gapLarge());
        assertEquals("-", ExperimentSummary.dec(Double.NaN, 2));
        assertEquals("0.125", ExperimentSummary.dec(0.125, 3));
    }

    @Test
    void thePlanIsNamedAfterTheWorld() {
        assertEquals("New_World_2", ExperimentSummary.planName("New World 2"));
        assertEquals("New_World_test_1", ExperimentSummary.planName("New World test 1"));
        assertEquals("D_nya_1", ExperimentSummary.planName("D" + (char) 0xFC + "nya 1"));
        assertEquals("w_2024_world", ExperimentSummary.planName("2024 world"));
        assertEquals("w_", ExperimentSummary.planName(""));
        String longName = ExperimentSummary.planName("A very long world name that goes on and on");
        assertEquals(26, longName.length());
        assertTrue(ExperimentPlan.goodName(longName));
        assertTrue(ExperimentPlan.goodName(ExperimentPlan.siteName(longName, 1)));
        assertEquals("New_World_2_site1", ExperimentPlan.siteName("New_World_2", 1));
    }
}
