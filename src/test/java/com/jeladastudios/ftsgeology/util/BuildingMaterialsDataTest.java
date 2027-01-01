// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The data the Roman building materials need, read as files the way {@link LangFormatTest} reads the lang files: each
 * block has its blockstate, models, loot table and mineable tag; every one of the eight has its name in both
 * languages; the recipes name only items that exist; the tags hold what the rules read.
 */
class BuildingMaterialsDataTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final String[] BLOCKS = {"roman_concrete", "roman_concrete_mix", "polished_tuff", "tuff_bricks", "pumice_block"};
    private static final String[] ITEMS = {"quicklime", "pozzolana", "pumice"};
    private static final String[] RECIPES = {"quicklime_from_smelting", "quicklime_from_blasting", "pozzolana",
            "pozzolana_from_milling_tuff", "roman_concrete_mix", "polished_tuff", "polished_tuff_from_tuff_stonecutting",
            "tuff_bricks", "tuff_bricks_from_tuff_stonecutting", "tuff_bricks_from_polished_tuff_stonecutting",
            "pumice_block", "pumice_from_pumice_block"};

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
        Set<String> mineable = new HashSet<>(tag("data/minecraft/tags/blocks/mineable/pickaxe.json"));
        mineable.addAll(tag("data/minecraft/tags/blocks/mineable/shovel.json"));
        for (String b : BLOCKS) {
            read("assets/fts_geology/blockstates/" + b + ".json");
            read("assets/fts_geology/models/block/" + b + ".json");
            read("assets/fts_geology/models/item/" + b + ".json");
            JsonObject loot = read("data/fts_geology/loot_tables/blocks/" + b + ".json");
            assertTrue(loot.toString().contains("fts_geology:" + b), b + " drops itself");
            assertTrue(mineable.contains("fts_geology:" + b), b + " has a mineable tag");
        }
        for (String i : ITEMS) read("assets/fts_geology/models/item/" + i + ".json");
    }

    @Test
    void everyNameInBothLanguages() throws IOException {
        for (String file : new String[]{"en_us.json", "tr_tr.json"}) {
            JsonObject lang = read("assets/fts_geology/lang/" + file);
            for (String b : BLOCKS) assertTrue(lang.has("block.fts_geology." + b), file + " " + b);
            for (String i : ITEMS) assertTrue(lang.has("item.fts_geology." + i), file + " " + i);
            for (Map.Entry<String, JsonElement> e : lang.entrySet()) {
                if (e.getKey().contains("tuff") || e.getKey().contains("pumice") || e.getKey().contains("roman_concrete")) {
                    assertTrue(!e.getValue().getAsString().startsWith("("), "placeholder text in " + file + " " + e.getKey());
                }
            }
        }
    }

    @Test
    void recipesNameOnlyItemsThatExist() throws IOException {
        Set<String> ours = new HashSet<>();
        for (String b : BLOCKS) ours.add("fts_geology:" + b);
        for (String i : ITEMS) ours.add("fts_geology:" + i);
        ours.add("fts_geology:volcanic_ash");
        ours.add("fts_geology:lime_stones");
        ours.add("fts_geology:welded_tuff"); // an aggregate of the mix (AshBedBlocksDataTest)
        Pattern id = Pattern.compile("\"(?:item|tag|result|name)\"\\s*:\\s*\"([a-z0-9_]+:[a-z0-9_/]+)\"");
        List<String> bad = new ArrayList<>();
        for (String r : RECIPES) {
            JsonObject recipe = read("data/fts_geology/recipes/" + r + ".json");
            Matcher m = id.matcher(recipe.toString());
            int n = 0;
            while (m.find()) {
                n++;
                String v = m.group(1);
                if (v.startsWith("fts_geology:") && !ours.contains(v)) bad.add(r + " " + v);
            }
            assertTrue(n >= 2, r + " names its ingredient and result");
        }
        assertEquals(List.of(), bad);
        assertTrue(tag("data/fts_geology/tags/items/lime_stones.json").contains("fts_geology:travertine"));
    }

    @Test
    void tuffRecipesGiveWayToTrials() throws IOException {
        for (String r : new String[]{"polished_tuff", "polished_tuff_from_tuff_stonecutting", "tuff_bricks",
                "tuff_bricks_from_tuff_stonecutting", "tuff_bricks_from_polished_tuff_stonecutting"}) {
            JsonArray c = read("data/fts_geology/recipes/" + r + ".json").getAsJsonArray("conditions");
            assertTrue(c != null && c.toString().contains("forge:not") && c.toString().contains("trials"), r);
        }
    }

    @Test
    void tagsHoldWhatTheRulesRead() throws IOException {
        assertTrue(tag("data/fts_geology/tags/blocks/quake_resistant.json").contains("fts_geology:roman_concrete"));
        assertTrue(tag("data/fts_geology/tags/blocks/lightest_stone.json").contains("fts_geology:pumice_block"));
        Set<String> light = tag("data/fts_geology/tags/blocks/light_stone.json");
        assertTrue(light.contains("fts_geology:tuff_bricks") && light.contains("fts_geology:polished_tuff"));
        assertTrue(tag("data/fts_geology/tags/blocks/built.json").contains("fts_geology:pumice_block"));
        JsonArray ins = read("data/fts_geology/tags/blocks/insulating_stone.json").getAsJsonArray("values");
        Set<String> plain = new HashSet<>();
        for (JsonElement e : ins) if (e.isJsonPrimitive()) plain.add(e.getAsString());
        for (String b : new String[]{"pumice_block", "tuff_bricks", "polished_tuff", "roman_concrete"}) {
            assertTrue(plain.contains("fts_geology:" + b), "insulating_stone lists " + b + " as a plain entry");
        }
        assertTrue(!ins.toString().contains("\"fts_geology:pumice\""), "the pumice item is not a block");
        assertTrue(!ins.toString().contains("roman_concrete_mix"));
    }

    @Test
    void pumiceFromTuffIsRegistered() throws IOException {
        JsonArray entries = read("data/forge/loot_modifiers/global_loot_modifiers.json").getAsJsonArray("entries");
        assertTrue(entries.toString().contains("fts_geology:pumice_from_tuff"));
        JsonObject m = read("data/fts_geology/loot_modifiers/pumice_from_tuff.json");
        assertEquals("fts_geology:add_item", m.get("type").getAsString());
        assertEquals("fts_geology:pumice", m.get("item").getAsString());
        assertTrue(m.toString().contains("minecraft:tuff") && m.toString().contains("silk_touch"));
    }
}
