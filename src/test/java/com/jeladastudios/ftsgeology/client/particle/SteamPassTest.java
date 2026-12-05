package com.jeladastudios.ftsgeology.client.particle;

import com.jeladastudios.ftsgeology.config.ClientConfig.SteamShaderMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SteamPassTest {
    @Test
    void automaticKeepsTheFarFogOnlyWithoutAShaderPackOrPmWeather() {
        assertEquals(SteamPass.VANILLA_FAR_FOG, SteamPass.choose(SteamShaderMode.AUTO, false, false));
        assertEquals(SteamPass.VANILLA, SteamPass.choose(SteamShaderMode.AUTO, true, false));
        assertEquals(SteamPass.VANILLA, SteamPass.choose(SteamShaderMode.AUTO, false, true));
        assertEquals(SteamPass.VANILLA, SteamPass.choose(SteamShaderMode.AUTO, true, true));
    }

    @Test
    void theOtherSettingsKeepTheirMeaning() {
        for (boolean shaders : new boolean[]{false, true}) {
            for (boolean pmWeather : new boolean[]{false, true}) {
                assertEquals(SteamPass.VANILLA, SteamPass.choose(SteamShaderMode.VANILLA, shaders, pmWeather));
                assertEquals(SteamPass.SOFT, SteamPass.choose(SteamShaderMode.CUSTOM, shaders, pmWeather));
            }
        }
    }

    @Test
    void anOpenMouthGetsFullSkyAndKeepsItsBlockLight() {
        int dark = 7 << 4;                       // block light 7, sky light 0
        assertEquals(7 << 4 | 15 << 20, SteamPass.columnLight(dark, true));
        assertEquals(dark, SteamPass.columnLight(dark, false));
        int lit = 3 << 4 | 15 << 20;
        assertEquals(lit, SteamPass.columnLight(lit, true));
        assertEquals(lit, SteamPass.columnLight(lit, false));
        int dim = 9 << 20;
        assertEquals(15 << 20, SteamPass.columnLight(dim, true));
    }

    @Test
    void theFarFogIsTakenOnlyAsFarAsTheAirIsOpen() {
        // Clear air: the terrain fog ends at the render distance (never nearer than 32 blocks).
        assertEquals(1.0f, SteamPass.farFogShare(128.0f, 128.0f));
        assertEquals(1.0f, SteamPass.farFogShare(32.0f, 16.0f));
        // Fog switched off or pushed far away, as under Distant Horizons.
        assertEquals(1.0f, SteamPass.farFogShare(1.0e6f, 128.0f));
        assertEquals(1.0f, SteamPass.farFogShare(Float.POSITIVE_INFINITY, 128.0f));
        // Closed in: a ground fog, the mist of a cloud, a full downpour, a volcanic winter.
        assertEquals(0.0f, SteamPass.farFogShare(28.0f, 128.0f));
        assertEquals(0.0f, SteamPass.farFogShare(20.0f, 256.0f));
        assertEquals(0.0f, SteamPass.farFogShare(0.65f * 192.0f, 192.0f));
        assertEquals(0.0f, SteamPass.farFogShare(0.75f * 192.0f, 192.0f));
        // Between the two it rises steadily.
        float low = SteamPass.farFogShare(0.80f * 192.0f, 192.0f), high = SteamPass.farFogShare(0.90f * 192.0f, 192.0f);
        assertTrue(low > 0.0f && low < high && high < 1.0f);
        assertEquals(0.5f, SteamPass.farFogShare(0.85f * 200.0f, 200.0f), 1.0e-4f);
        // Nothing sensible to go by.
        assertEquals(0.0f, SteamPass.farFogShare(Float.NaN, 128.0f));
        assertEquals(1.0f, SteamPass.farFogShare(100.0f, 0.0f));
    }
}
