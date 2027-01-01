// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The files the half steps of a spring's crust and mats need (LiftedSteps): state, models, loot, tool, both names. */
class SpringSlabsDataTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final String[] MATS = {"microbial_mat_orange", "microbial_mat_yellow", "microbial_mat_brown", "microbial_mat_green"};

    private static JsonObject read(String rel) throws IOException {
        Path p = RES.resolve(rel);
        assertTrue(Files.exists(p), "missing " + rel);
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static void files(String of, String tool) throws IOException {
        String b = of + "_slab", id = "fts_geology:" + b;
        assertEquals(3, read("assets/fts_geology/blockstates/" + b + ".json").getAsJsonObject("variants").size(), b);
        for (String m : new String[]{"block/" + b, "block/" + b + "_top"}) {
            JsonObject t = read("assets/fts_geology/models/" + m + ".json").getAsJsonObject("textures");
            for (String side : new String[]{"top", "bottom", "side"}) {
                String tex = t.get(side).getAsString().substring("fts_geology:".length());
                assertTrue(Files.exists(RES.resolve("assets/fts_geology/textures/" + tex + ".png")), tex);
            }
        }
        read("assets/fts_geology/models/item/" + b + ".json");
        assertTrue(read("data/fts_geology/loot_tables/blocks/" + b + ".json").toString().contains(id), b + " drops itself");
        assertTrue(read("data/minecraft/tags/blocks/mineable/" + tool + ".json").toString().contains(id), b + " has its tool");
        for (String f : new String[]{"en_us.json", "tr_tr.json"}) {
            assertTrue(read("assets/fts_geology/lang/" + f).has("block.fts_geology." + b), f + " " + b);
        }
    }

    @Test
    void everySlabHasItsFiles() throws IOException {
        for (String m : MATS) files(m, "shovel");
        files("sinter_crust", "pickaxe");
    }
}
