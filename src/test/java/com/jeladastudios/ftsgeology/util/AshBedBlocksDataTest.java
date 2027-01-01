// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The data the buried ash beds' blocks need, read as files: the ash bed and the welded tuff family each have their
 * blockstate, item model, loot table, mineable tag and name in both languages; the ash bed breaks into ash; welded tuff
 * mills to pozzolana under Create and is an aggregate of the Roman concrete mix.
 */
class AshBedBlocksDataTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final String[] WELDED = {"welded_tuff", "polished_welded_tuff", "welded_tuff_bricks", "welded_tuff_slab",
            "welded_tuff_stairs", "welded_tuff_wall", "welded_tuff_brick_slab", "welded_tuff_brick_stairs",
            "welded_tuff_brick_wall"};

    private static JsonObject read(String rel) throws IOException {
        Path p = RES.resolve(rel);
        assertTrue(Files.exists(p), "missing " + rel);
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static Set<String> tag(String rel) throws IOException {
        Set<String> out = new HashSet<>();
        for (JsonElement e : read(rel).getAsJsonArray("values")) {
            out.add(e.isJsonPrimitive() ? e.getAsString() : e.getAsJsonObject().get("id").getAsString());
        }
        return out;
    }

    @Test
    void everyBlockHasItsFiles() throws IOException {
        Set<String> pickaxe = tag("data/minecraft/tags/blocks/mineable/pickaxe.json");
        Set<String> shovel = tag("data/minecraft/tags/blocks/mineable/shovel.json");
        assertTrue(shovel.contains("fts_geology:ash_bed") && !pickaxe.contains("fts_geology:ash_bed"));
        Set<String> all = new HashSet<>(Set.of(WELDED));
        all.add("ash_bed");
        for (String b : all) {
            read("assets/fts_geology/blockstates/" + b + ".json");
            read("assets/fts_geology/models/item/" + b + ".json");
            assertTrue(read("data/fts_geology/loot_tables/blocks/" + b + ".json").toString().contains("fts_geology:" + b),
                    b + " drops itself");
            if (!b.equals("ash_bed")) assertTrue(pickaxe.contains("fts_geology:" + b), b + " has a mineable tag");
        }
        for (String f : new String[]{"en_us.json", "tr_tr.json"}) {
            JsonObject lang = read("assets/fts_geology/lang/" + f);
            for (String b : all) assertTrue(lang.has("block.fts_geology." + b), f + " " + b);
            assertTrue(lang.has("rock.fts_geology.origin.ash_bed") && lang.has("rock.fts_geology.origin.welded_tuff"), f);
        }
    }

    @Test
    void theAshBedBreaksIntoAshAndIsMadeOfIt() throws IOException {
        String loot = read("data/fts_geology/loot_tables/blocks/ash_bed.json").toString();
        assertTrue(loot.contains("silk_touch") && loot.contains("fts_geology:volcanic_ash") && loot.contains("4.0"), loot);
        String recipe = read("data/fts_geology/recipes/ash_bed.json").toString();
        assertTrue(recipe.contains("fts_geology:volcanic_ash") && recipe.contains("fts_geology:ash_bed"), recipe);
    }

    @Test
    void weldedTuffIsUsedAsTuffIs() throws IOException {
        String mill = read("data/fts_geology/recipes/pozzolana_from_milling_welded_tuff.json").toString();
        assertTrue(mill.contains("create:milling") && mill.contains("mod_loaded") && mill.contains("0.15"), mill);
        int n = 0;
        for (JsonElement e : read("data/fts_geology/recipes/roman_concrete_mix.json").getAsJsonArray("ingredients")) {
            if (e.toString().contains("fts_geology:welded_tuff")) n++;
        }
        assertEquals(4, n, "every aggregate slot takes welded tuff");
        assertTrue(tag("data/minecraft/tags/blocks/walls.json").contains("fts_geology:welded_tuff_brick_wall"));
        assertTrue(tag("data/minecraft/tags/items/slabs.json").contains("fts_geology:welded_tuff_slab"));
    }
}
