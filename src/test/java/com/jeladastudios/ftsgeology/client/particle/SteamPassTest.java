// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import com.jeladastudios.ftsgeology.config.ClientConfig.SteamShaderMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SteamPassTest {
    @Test
    void automaticKeepsTheFarFogOnlyWithoutAShaderPack() {
        assertEquals(SteamPass.VANILLA_FAR_FOG, SteamPass.choose(SteamShaderMode.AUTO, false));
        assertEquals(SteamPass.VANILLA, SteamPass.choose(SteamShaderMode.AUTO, true));
    }

    @Test
    void theOtherSettingsKeepTheirMeaning() {
        for (boolean shaders : new boolean[]{false, true}) {
            assertEquals(SteamPass.VANILLA, SteamPass.choose(SteamShaderMode.VANILLA, shaders));
            assertEquals(SteamPass.SOFT, SteamPass.choose(SteamShaderMode.CUSTOM, shaders));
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
        // Closed in: a ground fog, the mist of a cloud, a downpour full or half, a volcanic winter.
        assertEquals(0.0f, SteamPass.farFogShare(28.0f, 128.0f));
        assertEquals(0.0f, SteamPass.farFogShare(20.0f, 256.0f));
        assertEquals(0.0f, SteamPass.farFogShare(0.65f * 192.0f, 192.0f));
        assertEquals(0.0f, SteamPass.farFogShare(0.76f * 128.0f, 128.0f));
        assertEquals(0.0f, SteamPass.farFogShare(0.83f * 128.0f, 128.0f));
        assertEquals(0.0f, SteamPass.farFogShare(0.75f * 192.0f, 192.0f));
        // Between the two it rises steadily.
        float low = SteamPass.farFogShare(0.90f * 192.0f, 192.0f), high = SteamPass.farFogShare(0.96f * 192.0f, 192.0f);
        assertTrue(low > 0.0f && low < high && high < 1.0f);
        assertEquals(0.5f, SteamPass.farFogShare(0.93f * 200.0f, 200.0f), 1.0e-3f);
        // Nothing sensible to go by.
        assertEquals(0.0f, SteamPass.farFogShare(Float.NaN, 128.0f));
        assertEquals(1.0f, SteamPass.farFogShare(100.0f, 0.0f));
    }

    @Test
    void theFogMovesOutByRatio() {
        assertEquals(100.0f, SteamPass.fogBetween(0.0f, 100.0f, 3000.0f));
        assertEquals(3000.0f, SteamPass.fogBetween(1.0f, 100.0f, 3000.0f));
        assertEquals(500.0f, SteamPass.fogBetween(0.5f, 100.0f, 2500.0f), 0.01f);
        // A small share moves it a little: a column past it stays in the fog.
        float little = SteamPass.fogBetween(0.05f, 100.0f, 3000.0f);
        assertTrue(little > 100.0f && little < 125.0f);
        // Steadily outwards.
        assertTrue(SteamPass.fogBetween(0.3f, 100.0f, 3000.0f) < SteamPass.fogBetween(0.6f, 100.0f, 3000.0f));
        // A fog at the eye is moved by blocks; one already beyond the far fog stays, unless the far fog is taken whole.
        assertEquals(750.0f, SteamPass.fogBetween(0.5f, 0.0f, 1500.0f), 0.01f);
        assertEquals(1.0e6f, SteamPass.fogBetween(0.5f, 1.0e6f, 3000.0f));
        assertEquals(3000.0f, SteamPass.fogBetween(1.0f, 1.0e6f, 3000.0f));
        assertEquals(Float.POSITIVE_INFINITY, SteamPass.fogBetween(0.5f, Float.POSITIVE_INFINITY, 3000.0f));
    }

    @Test
    void ashInTheAirClosesTheFarFogByDegrees() {
        assertEquals(1.0f, SteamPass.throughAsh(0));
        assertEquals(0.5f, SteamPass.throughAsh(0.4), 1e-6f);
        assertEquals(0.0f, SteamPass.throughAsh(0.8), 1e-6f);
        assertEquals(0.0f, SteamPass.throughAsh(1));
    }
}
