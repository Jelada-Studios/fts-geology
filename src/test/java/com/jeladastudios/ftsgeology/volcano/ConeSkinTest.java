// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConeSkinTest {

    private static Map<ConeSkin.Cover, Integer> shares(VolcanoActivity a, ConeSkin.Climate k, boolean hot) {
        Map<ConeSkin.Cover, Integer> m = new EnumMap<>(ConeSkin.Cover.class);
        for (int i = 0; i < 1000; i++) m.merge(ConeSkin.cover(a, k, hot, (i + 0.5) / 1000.0), 1, Integer::sum);
        return m;
    }

    @Test
    void activeConeIsBareScoriaWhateverTheClimate() {
        for (ConeSkin.Climate k : ConeSkin.Climate.values()) {
            assertEquals(Map.of(ConeSkin.Cover.SCORIA, 1000), shares(VolcanoActivity.ACTIVE, k, false));
        }
    }

    @Test
    void hotGroundLaysSinterAtAnyAge() {
        for (VolcanoActivity a : VolcanoActivity.values()) {
            Map<ConeSkin.Cover, Integer> m = shares(a, ConeSkin.Climate.HUMID, true);
            assertTrue(m.getOrDefault(ConeSkin.Cover.SINTER, 0) + m.getOrDefault(ConeSkin.Cover.SINTER_CRUST, 0) >= 200, a.name());
            assertEquals(0, m.getOrDefault(ConeSkin.Cover.GRASS, 0).intValue());
        }
    }

    @Test
    void dryAndColdConesHaveNoGrassUntilExtinctInTheCold() {
        for (VolcanoActivity a : VolcanoActivity.values()) {
            assertEquals(0, shares(a, ConeSkin.Climate.DRY, false).getOrDefault(ConeSkin.Cover.GRASS, 0).intValue());
            assertEquals(0, shares(a, ConeSkin.Climate.BADLANDS, false).getOrDefault(ConeSkin.Cover.GRASS, 0).intValue());
        }
        assertEquals(0, shares(VolcanoActivity.DORMANT, ConeSkin.Climate.COLD, false).getOrDefault(ConeSkin.Cover.GRASS, 0).intValue());
        assertEquals(150, shares(VolcanoActivity.EXTINCT, ConeSkin.Climate.COLD, false).get(ConeSkin.Cover.GRASS).intValue());
    }

    @Test
    void rowSharesAreAsTheTableSays() {
        Map<ConeSkin.Cover, Integer> m = shares(VolcanoActivity.DORMANT, ConeSkin.Climate.HUMID, false);
        assertEquals(550, m.get(ConeSkin.Cover.GRASS).intValue());
        assertEquals(250, m.get(ConeSkin.Cover.COARSE_DIRT).intValue());
        assertEquals(200, m.get(ConeSkin.Cover.SCORIA).intValue());
        Map<ConeSkin.Cover, Integer> e = shares(VolcanoActivity.EXTINCT, ConeSkin.Climate.BADLANDS, false);
        assertEquals(400, e.get(ConeSkin.Cover.RED_SAND).intValue());
        assertEquals(300, e.get(ConeSkin.Cover.TERRACOTTA).intValue());
    }

    @Test
    void edgesAndNullsAreSafe() {
        assertNotNull(ConeSkin.cover(null, null, false, -3));
        assertNotNull(ConeSkin.cover(VolcanoActivity.EXTINCT, ConeSkin.Climate.HUMID, false, 7));
        assertEquals(ConeSkin.Cover.GRASS, ConeSkin.cover(VolcanoActivity.EXTINCT, ConeSkin.Climate.HUMID, false, 0));
        assertNotEquals(ConeSkin.Cover.GRASS, ConeSkin.cover(VolcanoActivity.EXTINCT, ConeSkin.Climate.HUMID, false, 1));
    }

    @Test
    void scoriaMixShares() {
        int[] n = new int[5];
        for (int i = 0; i < 1000; i++) n[ConeSkin.scoriaIndex((i + 0.5) / 1000.0)]++;
        assertEquals(350, n[0]);
        assertEquals(250, n[1]);
        assertEquals(150, n[2]);
        assertEquals(150, n[3]);
        assertEquals(100, n[4]);
    }
}
