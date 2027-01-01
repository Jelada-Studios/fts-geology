// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.config.ClientConfig.LavaSteam;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CraterSmokeTest {

    @Test
    void theSettingHoldsTheThreads() {
        assertEquals(0, CraterSmoke.wanted(LavaSteam.OFF, 5000, 1.0));
        assertEquals(2, CraterSmoke.wanted(LavaSteam.NORMAL, 180, 1.0), 1e-9);
        assertEquals(CraterSmoke.most(LavaSteam.NORMAL), CraterSmoke.wanted(LavaSteam.NORMAL, 1000000, 1.0) * CraterSmoke.THREAD_PUFFS, 1e-6);
        assertTrue(CraterSmoke.wanted(LavaSteam.HIGH, 1000000, 0.15) < 0.2 * CraterSmoke.wanted(LavaSteam.HIGH, 1000000, 1.0));
        assertTrue(CraterSmoke.most(LavaSteam.LOW) < CraterSmoke.most(LavaSteam.NORMAL));
    }

    @Test
    void onlyAWideFaceIsALake() {
        int n = Integer.MIN_VALUE;
        int[] lake = {n, 90, n, 90, 90, 91, n, 89, n}, tongue = {n, 90, n, n, 90, n, n, 90, n}, step = {n, 90, n, 94, 90, 86, n, 90, n};
        assertTrue(CraterSmoke.ofLake(lake, 3, 1, 1));
        assertFalse(CraterSmoke.ofLake(tongue, 3, 1, 1));
        assertFalse(CraterSmoke.ofLake(step, 3, 1, 1));
    }
}
