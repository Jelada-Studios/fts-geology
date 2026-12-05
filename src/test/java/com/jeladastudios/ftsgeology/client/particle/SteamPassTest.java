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
}
