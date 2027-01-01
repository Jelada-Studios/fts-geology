// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The lake biomes (LAKE_BIOMES): a lake's kind by vanilla's temperature bands at its middle, the salt and the hot ground
 * first, and the least water surface a lake has to have for a biome of its own.
 */
class LakeBiomesTest {

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void bandsAreVanillasOwn() {
        assertEquals(LakeBiomes.Kind.FROZEN, LakeBiomes.byTemperature(-1.0));
        assertEquals(LakeBiomes.Kind.FROZEN, LakeBiomes.byTemperature(-0.46));
        assertEquals(LakeBiomes.Kind.COLD, LakeBiomes.byTemperature(-0.45));
        assertEquals(LakeBiomes.Kind.COLD, LakeBiomes.byTemperature(-0.16));
        assertEquals(LakeBiomes.Kind.TEMPERATE, LakeBiomes.byTemperature(-0.15));
        assertEquals(LakeBiomes.Kind.TEMPERATE, LakeBiomes.byTemperature(0.19));
        assertEquals(LakeBiomes.Kind.WARM, LakeBiomes.byTemperature(0.2));
        assertEquals(LakeBiomes.Kind.WARM, LakeBiomes.byTemperature(1.0));
    }

    @Test
    void colderNeverWarmerKind() {
        // Down the parameter the kind only ever steps colder: frozen, cold, temperate, warm in that order.
        LakeBiomes.Kind last = LakeBiomes.Kind.WARM;
        for (double t = 1.0; t >= -1.0; t -= 0.01) {
            LakeBiomes.Kind k = LakeBiomes.byTemperature(t);
            assertTrue(k.ordinal() <= last.ordinal(), "at " + t);
            last = k;
        }
    }

    @Test
    void saltAndHotGroundGoFirst() {
        for (double t = -1.0; t <= 1.0; t += 0.25) {
            assertEquals(LakeBiomes.Kind.SALT, LakeBiomes.classify(t, true, false));
            assertEquals(LakeBiomes.Kind.SALT, LakeBiomes.classify(t, true, true));
            assertEquals(LakeBiomes.Kind.VOLCANIC, LakeBiomes.classify(t, false, true));
            assertEquals(LakeBiomes.byTemperature(t), LakeBiomes.classify(t, false, false));
        }
    }

    /** The kind of a lake with its water at {@code y}, as the biome source asks for it, ten metres a block. */
    private static LakeBiomes.Kind at(double t, int y) {
        double summer = AltitudeBelts.at(AltitudeBelts.summer(AltitudeBelts.seaLevel(t)), y, 63, 10.0);
        return LakeBiomes.classify(t, GeologyBiomeSource.riverTemperature(t, y, 10.0), summer, false, false);
    }

    @Test
    void raisedLakesFreezeWithTheSnowBeltOnly() {
        for (double t = -1.0; t <= 1.0; t += 0.05) {
            assertEquals(LakeBiomes.byTemperature(t), at(t, 63), "at the sea, " + t);
            int snow = AltitudeBelts.snowLine(AltitudeBelts.summer(AltitudeBelts.seaLevel(t)), 63, 10.0);
            boolean frozenCountry = t < LakeBiomes.FROZEN_UNDER;
            for (int y = 64; y < 900; y += 7) {
                if (Math.abs(y - snow) < 3) continue;
                assertEquals(frozenCountry || y > snow, at(t, y) == LakeBiomes.Kind.FROZEN, t + " at " + y);
            }
        }
    }

    @Test
    void lakesAreKnownByTheirNames() {
        for (LakeBiomes.Kind k : LakeBiomes.Kind.values()) assertEquals(k, LakeBiomes.ofPath(k.key));
        assertEquals(null, LakeBiomes.ofPath("alpine_meadow"));
    }

    @Test
    void smallWaterKeepsTheLand() {
        assertFalse(LakeBiomes.bigEnough(0));
        assertFalse(LakeBiomes.bigEnough(LakeBiomes.LEAST_AREA - 1));
        assertTrue(LakeBiomes.bigEnough(LakeBiomes.LEAST_AREA));
        assertTrue(LakeBiomes.bigEnough(1.0e8));
    }

    @Test
    void keysAreThePresetsAndTheFiles() {
        assertEquals("frozen_lake", LakeBiomes.Kind.FROZEN.key);
        assertEquals("cold_lake", LakeBiomes.Kind.COLD.key);
        assertEquals("lake", LakeBiomes.Kind.TEMPERATE.key);
        assertEquals("warm_lake", LakeBiomes.Kind.WARM.key);
        assertEquals("salt_lake", LakeBiomes.Kind.SALT.key);
        assertEquals("volcanic_lake", LakeBiomes.Kind.VOLCANIC.key);
        assertEquals("glacial_lake", LakeBiomes.Kind.GLACIAL.key);
    }

    @Test
    void glaciersOverAColdOrTemperateLakeMakeItGlacial() {
        for (LakeBiomes.Kind k : LakeBiomes.Kind.values()) {
            boolean open = k == LakeBiomes.Kind.COLD || k == LakeBiomes.Kind.TEMPERATE;
            assertEquals(k, LakeBiomes.withMelt(k, 0), "no ice over it");
            assertEquals(k, LakeBiomes.withMelt(k, LakeBiomes.GLACIAL_FROM - 0.001), "too little ice over it");
            assertEquals(open ? LakeBiomes.Kind.GLACIAL : k, LakeBiomes.withMelt(k, LakeBiomes.GLACIAL_FROM));
            assertEquals(open ? LakeBiomes.Kind.GLACIAL : k, LakeBiomes.withMelt(k, 1));
        }
    }
}
