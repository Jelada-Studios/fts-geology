// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jeladastudios.ftsgeology.instrument.OreSystems.Mineral;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The prospecting table: scattered ore names no deposit, and every line it can give is in both languages. */
class OreSystemsTest {

    /** Every rock ore RockOreBlocks registers, as rock and mineral. */
    private static final Object[][] PAIRS = {
            {"schist", Mineral.GOLD}, {"schist", Mineral.EMERALD}, {"schist", Mineral.IRON}, {"schist", Mineral.COPPER},
            {"gneiss", Mineral.IRON}, {"gneiss", Mineral.GOLD}, {"gneiss", Mineral.LAPIS}, {"gneiss", Mineral.COPPER},
            {"slate", Mineral.COAL}, {"slate", Mineral.GOLD}, {"slate", Mineral.IRON},
            {"shale", Mineral.COAL}, {"shale", Mineral.IRON}, {"shale", Mineral.COPPER},
            {"quartzite", Mineral.GOLD}, {"quartzite", Mineral.IRON},
            {"marble", Mineral.LAPIS}, {"marble", Mineral.EMERALD},
            {"gabbro", Mineral.IRON}, {"gabbro", Mineral.COPPER},
            {"peridotite", Mineral.DIAMOND}, {"peridotite", Mineral.COPPER},
            {"serpentinite", Mineral.IRON}, {"serpentinite", Mineral.REDSTONE},
            {"rhyolite", Mineral.GOLD}, {"rhyolite", Mineral.COPPER}, {"rhyolite", Mineral.REDSTONE},
            {"chert", Mineral.IRON}};

    @Test
    void plainOreOnPlainGroundNamesNoDeposit() {
        for (Mineral m : Mineral.values()) assertEquals("scattered", OreSystems.line(m, null, null, false, false, false));
    }

    @Test
    void depositsNeedWhatTheGroundShows() {
        assertEquals("kimberlite", OreSystems.line(Mineral.DIAMOND, "peridotite", null, false, true, false));
        assertEquals("scattered", OreSystems.line(Mineral.DIAMOND, "peridotite", null, false, false, false));
        assertEquals("kimberlite", OreSystems.line(Mineral.DIAMOND, "gneiss", null, false, true, false));
        assertEquals("magnetite", OreSystems.line(Mineral.IRON, "peridotite", null, false, false, false));
        assertEquals("coal", OreSystems.line(Mineral.COAL, null, null, true, false, false));
        assertEquals("anthracite", OreSystems.line(Mineral.COAL, "slate", null, false, false, false));
        assertEquals("ironstone", OreSystems.line(Mineral.IRON, "shale", null, true, false, false));
        assertEquals("scattered", OreSystems.line(Mineral.IRON, null, null, true, false, false));
        assertEquals("native_copper", OreSystems.line(Mineral.COPPER, null, null, false, false, true));
        assertEquals("metamorphic", OreSystems.line(Mineral.GOLD, "schist", null, false, false, false));
        assertEquals("orogenic_gold", OreSystems.line(Mineral.GOLD, "schist", "orogenic_gold", false, false, false));
        assertEquals("skarn", OreSystems.line(Mineral.EMERALD, "marble", null, false, false, false));
    }

    @Test
    void arcStandsOverThePlatesButNotATransformsLenses() {
        assertEquals(FaultType.TRANSFORM, OreSystems.laying(FaultType.TRANSFORM, 6, Lithology.Setting.ARC));
        assertEquals(FaultType.CONVERGENT_SUBDUCTION, OreSystems.laying(FaultType.TRANSFORM, 7, Lithology.Setting.ARC));
        assertEquals(FaultType.CONVERGENT_SUBDUCTION, OreSystems.laying(FaultType.INTERIOR, 900, Lithology.Setting.ARC));
        assertEquals(FaultType.TRANSFORM, OreSystems.laying(FaultType.TRANSFORM, 30, Lithology.Setting.SHEAR_ZONE));
        assertEquals(FaultType.DIVERGENT, OreSystems.laying(FaultType.DIVERGENT, 3, null));
    }

    @Test
    void everyLineIsInBothLanguages() throws Exception {
        JsonObject en = lang("en_us"), tr = lang("tr_tr");
        for (String own : List.of("float", "placer", "gossan", "oxide_cap", "porphyry_halo", "porphyry_core", "orogenic_gold",
                "epithermal", "fault_lens", "vein", "porphyry_stockwork", "massive_sulfide", "nether", "foreign")) {
            check(en, tr, own);
        }
        for (Object[] p : PAIRS) {
            Mineral m = (Mineral) p[1];
            for (int i = 0; i < 8; i++) {
                check(en, tr, OreSystems.line(m, (String) p[0], null, (i & 1) != 0, (i & 2) != 0, (i & 4) != 0));
            }
        }
    }

    private static void check(JsonObject en, JsonObject tr, String line) {
        String key = "prospect.fts_geology.system." + line;
        assertTrue(en.has(key), key);
        assertTrue(tr.has(key), key);
    }

    private static JsonObject lang(String name) throws Exception {
        try (var in = OreSystemsTest.class.getResourceAsStream("/assets/fts_geology/lang/" + name + ".json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
