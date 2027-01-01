// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jeladastudios.ftsgeology.config.ClientConfig;
import org.junit.jupiter.api.Test;

class SteamBillowTest {

    @Test
    void whitensTheCampfiresGreyWithoutWashingItOut() {
        // The lightest texel of the big_smoke sprites is (142, 136, 129), the darkest (107, 102, 97).
        assertEquals(1.0f, 142 / 255f * SteamBillow.WHITEN_RED, 0.01f);
        assertEquals(1.0f, 136 / 255f * SteamBillow.WHITEN_GREEN, 0.01f);
        assertEquals(1.0f, 129 / 255f * SteamBillow.WHITEN_BLUE, 0.01f);
        float r = 107 / 255f * SteamBillow.WHITEN_RED, b = 97 / 255f * SteamBillow.WHITEN_BLUE;
        assertTrue(r > 0.7f && Math.abs(r - b) < 0.02f, "a light, neutral shade: " + r + " " + b);
    }

    @Test
    void keepsWhiteUntilItsLastThreeSecondsAsACampfiresSmoke() {
        assertEquals(1.0f, SteamBillow.fade(0, 200), 1e-6);
        assertEquals(1.0f, SteamBillow.fade(140, 200), 1e-6);
        assertEquals(0.5f, SteamBillow.fade(170, 200), 1e-6);
        assertEquals(0.0f, SteamBillow.fade(200, 200), 1e-6);
        assertEquals(0.0f, SteamBillow.fade(260, 200), 1e-6);
        assertTrue(SteamBillow.LIFE_LEAST == 80 && SteamBillow.LIFE_LEAST + SteamBillow.LIFE_MORE < SteamCount.RING);
    }

    @Test
    void takesUpTheWindAsItRises() {
        assertTrue(SteamBillow.wind(0) > 0 && SteamBillow.wind(0) < 0.2);
        assertTrue(SteamBillow.wind(30) > SteamBillow.wind(5));
        assertEquals(SteamBillow.wind(70), SteamBillow.wind(200), 1e-9);
        assertTrue(SteamBillow.wind(200) > 0.5 && SteamBillow.wind(200) <= 1);
    }

    @Test
    void drawsTheSettingsShareUnderTheCap() {
        int drawn = 0;
        for (int i = 0; i < 1000; i++) if (SteamBillow.drawn(0.6f, 1.0f, (i + 0.5f) / 1000f, 0, 1500)) drawn++;
        assertEquals(600, drawn, 1);
        assertFalse(SteamBillow.drawn(1.0f, 1.0f, 0.0f, 1500, 1500));
        assertTrue(SteamBillow.drawn(1.0f, 1.0f, 0.99f, 1499, 1500));
        assertFalse(SteamBillow.drawn(0.6f, SteamBillow.particleFactor(2), 0.2f, 0, 1500));
        assertTrue(SteamBillow.drawn(0.6f, SteamBillow.particleFactor(0), 0.2f, 0, 1500));
    }

    @Test
    void aPuffSentWithoutWindIsStill() {
        assertTrue(SteamBillow.still(0.0, 0.0));
        // The scatter a packet of one puff at a hundredth's speed gives it.
        assertTrue(SteamBillow.still(0.012, -0.015));
        assertFalse(SteamBillow.still(0.1, 0.0));
        assertFalse(SteamBillow.still(-0.03, 0.04));
    }

    @Test
    void lavaSteamLevelsMapToShareAndCap() {
        ClientConfig.LavaSteam off = ClientConfig.LavaSteam.OFF;
        assertFalse(off.drawn);
        assertFalse(SteamBillow.drawn(off.share, 1.0f, 0.0f, 0, off.cap));
        ClientConfig.LavaSteam low = ClientConfig.LavaSteam.LOW;
        assertTrue(low.drawn);
        assertEquals(80, low.cap);
        ClientConfig.LavaSteam normal = ClientConfig.LavaSteam.NORMAL;
        assertTrue(normal.drawn && normal.share > low.share);
        assertEquals(180, normal.cap);
        ClientConfig.LavaSteam high = ClientConfig.LavaSteam.HIGH;
        assertTrue(high.drawn && high.share > normal.share);
        assertTrue(low.wisps < normal.wisps && normal.wisps < high.wisps);
        assertEquals(420, high.cap);
    }

    @Test
    void countForgetsBillowsOnceTheirTimeIsUp() {
        SteamCount c = new SteamCount();
        c.add(100, 70);
        c.add(100, 119);
        c.add(105, 20);
        assertEquals(3, c.live(110));
        assertEquals(2, c.live(125));
        assertEquals(1, c.live(170));
        assertEquals(0, c.live(219));
        c.add(300, 50);
        assertEquals(0, c.live(5000));
        c.add(5000, 50);
        assertEquals(0, c.live(10));
    }
}
