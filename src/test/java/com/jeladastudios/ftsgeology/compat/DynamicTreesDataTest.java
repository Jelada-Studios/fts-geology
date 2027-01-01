// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The tree pack for Dynamic Trees read as files: every species of the big trees is in it and has its family, leaves,
 * ready shapes, models, tags, loot and its names in both languages; every file one of them names exists; and every biome
 * of the mod with fixed trees grows dynamic ones in their place, while a biome with none is given none.
 */
class DynamicTreesDataTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path TREES = RES.resolve("trees/fts_geology"), PACK = RES.resolve("packs/dynamictrees");
    private static final String OWN = "fts_geology:";

    private static JsonElement json(Path p) throws IOException {
        assertTrue(Files.exists(p), "missing " + p);
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
    }

    private static List<String> species() {
        List<String> out = new ArrayList<>();
        for (TreeShape.Species s : TreeShape.Species.values()) out.add(s.name().toLowerCase(Locale.ROOT));
        return out;
    }

    private static Set<String> files(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            Set<String> out = new TreeSet<>();
            s.forEach(p -> out.add(p.getFileName().toString().replaceAll("\\.[a-z]+$", "")));
            return out;
        }
    }

    /** Whether something of the mod's is where its name says; what is vanilla's or Dynamic Trees' is not looked for. */
    private static void there(String id, String folder, String end, Path... roots) {
        if (!id.startsWith(OWN)) {
            assertTrue(id.startsWith("minecraft:") || id.startsWith("dynamictrees:"), "neither ours, vanilla's nor Dynamic Trees': " + id);
            return;
        }
        for (Path r : roots) if (Files.exists(r.resolve(folder + "/" + id.substring(OWN.length()) + end))) return;
        assertTrue(false, id + " names no file in " + folder);
    }

    @Test
    void everySpeciesIsWhole() throws IOException {
        Set<String> all = new TreeSet<>(species());
        for (String folder : new String[]{"species", "families", "jo_codes"}) assertEquals(all, files(TREES.resolve(folder)), folder);
        for (String s : all) {
            JsonObject kind = json(TREES.resolve("species/" + s + ".json")).getAsJsonObject();
            there(kind.get("family").getAsString(), "families", ".json", TREES);
            there(kind.get("leaves_properties").getAsString(), "leaves_properties", ".json", TREES);
            JsonObject family = json(TREES.resolve("families/" + s + ".json")).getAsJsonObject();
            there(family.get("common_leaves").getAsString(), "leaves_properties", ".json", TREES);
            there(family.get("common_species").getAsString(), "species", ".json", TREES);
            assertTrue(family.get("primitive_log").getAsString().startsWith("minecraft:"), s);
            String leaves = kind.get("leaves_properties").getAsString().substring(OWN.length());
            JsonObject leaf = json(TREES.resolve("leaves_properties/" + leaves + ".json")).getAsJsonObject();
            there(leaf.get("family").getAsString(), "families", ".json", TREES);
            // The leaves it is made of: a block of the mod's or vanilla's, with a blockstate of its own.
            there(leaf.get("primitive_leaves").getAsString(), "assets/fts_geology/blockstates", ".json", RES);
            assertFalse(Files.readString(TREES.resolve("jo_codes/" + s + ".txt")).isBlank(), s);
            for (String loot : new String[]{"blocks/" + leaves + "_leaves", "trees/branches/" + s, "trees/branches/stripped_" + s,
                    "trees/leaves/" + leaves, "trees/voluntary/" + s}) {
                json(PACK.resolve("data/fts_geology/loot_tables/" + loot + ".json"));
            }
            for (String block : new String[]{s + "_branch", "stripped_" + s + "_branch", leaves + "_leaves", s + "_sapling"}) {
                JsonObject variants = json(PACK.resolve("assets/fts_geology/blockstates/" + block + ".json")).getAsJsonObject().getAsJsonObject("variants");
                for (String k : variants.keySet()) {
                    there(variants.getAsJsonObject(k).get("model").getAsString(), "assets/fts_geology/models", ".json", PACK, RES);
                }
                // Two blocks of one name cannot be: the leaves of the ready shapes are blocks of the mod's too.
                assertFalse(Files.exists(RES.resolve("assets/fts_geology/blockstates/" + block + ".json")), block + " is the mod's own block already");
            }
            for (String item : new String[]{s + "_branch", s + "_seed"}) json(PACK.resolve("assets/fts_geology/models/item/" + item + ".json"));
        }
    }

    @Test
    void everyModelUsesOnlyWhatIsThere() throws IOException {
        try (Stream<Path> s = Files.walk(PACK.resolve("assets/fts_geology/models"))) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".json"))::iterator) {
                JsonObject m = json(p).getAsJsonObject();
                assertTrue(m.has("loader") || m.has("parent"), p.toString());
                JsonObject textures = m.getAsJsonObject("textures");
                for (String k : textures.keySet()) there(textures.get(k).getAsString(), "assets/fts_geology/textures", ".png", RES);
            }
        }
    }

    /** A trunk past a block's width is cut with a wider picture of the rings, and Dynamic Trees has one for these woods only. */
    @Test
    void theRingsHaveTheirWidePicture() throws IOException {
        Set<String> wide = Set.of("acacia_log", "birch_log", "dark_oak_log", "jungle_log", "oak_log", "spruce_log", "crimson_stem", "warped_stem");
        for (String s : species()) for (String bare : new String[]{"", "stripped_"}) {
            String rings = json(PACK.resolve("assets/fts_geology/models/block/" + bare + s + "_branch.json")).getAsJsonObject()
                    .getAsJsonObject("textures").get("rings").getAsString();
            String start = "minecraft:block/" + bare;
            assertTrue(rings.startsWith(start) && rings.endsWith("_top")
                    && wide.contains(rings.substring(start.length(), rings.length() - 4)), s + ": " + rings);
        }
    }

    @Test
    void theTagsHoldEveryBlockAndNoOther() throws IOException {
        Path tags = PACK.resolve("data/dynamictrees/tags");
        String[][] of = {{"blocks/branches_that_burn", "%s_branch"}, {"items/branches_that_burn", "%s_branch"},
                {"blocks/stripped_branches_that_burn", "stripped_%s_branch"}, {"blocks/leaves", "%s_tree_leaves"},
                {"blocks/saplings", "%s_sapling"}, {"items/seeds", "%s_seed"}};
        for (String[] t : of) {
            Set<String> want = new TreeSet<>(), has = new TreeSet<>();
            for (String s : species()) want.add(OWN + t[1].formatted(s));
            for (JsonElement e : json(tags.resolve(t[0] + ".json")).getAsJsonObject().getAsJsonArray("values")) has.add(e.getAsString());
            assertEquals(want, has, t[0]);
        }
    }

    @Test
    void everySpeciesHasItsNamesInBothLanguages() throws IOException {
        for (String file : new String[]{"en_us", "tr_tr"}) {
            JsonObject lang = json(RES.resolve("assets/fts_geology/lang/" + file + ".json")).getAsJsonObject();
            for (String s : species()) {
                for (String key : new String[]{"species.fts_geology." + s, "item.fts_geology." + s + "_seed", "block.fts_geology." + s + "_branch",
                        "block.fts_geology.stripped_" + s + "_branch", "block.fts_geology." + s + "_tree_leaves", "block.fts_geology." + s + "_sapling"}) {
                    assertTrue(lang.has(key) && !lang.get(key).getAsString().isBlank(), file + " lacks " + key);
                }
            }
        }
    }

    /** The ids a list's entry chooses, out of the mod's biomes. */
    private static Set<String> chosen(JsonObject entry, Set<String> biomes) {
        JsonObject select = entry.getAsJsonObject("select");
        List<String> names = new ArrayList<>();
        if (select.has("name")) names.add(select.get("name").getAsString());
        if (select.has("names")) for (JsonElement e : select.getAsJsonArray("names")) names.add(e.getAsString());
        Set<String> out = new HashSet<>();
        for (String n : names) {
            boolean any = false;
            for (String b : biomes) {
                if (Pattern.matches(n, OWN + b)) {
                    out.add(b);
                    any = true;
                }
            }
            assertTrue(any, n + " is no biome of the mod's");
        }
        return out;
    }

    @Test
    void everyBiomeWithTreesGrowsThemAndNoOther() throws IOException {
        Path dir = RES.resolve("data/fts_geology/worldgen/biome");
        Set<String> biomes = files(dir), wooded = new TreeSet<>(), grown = new TreeSet<>(), cleared = new TreeSet<>();
        for (String b : biomes) {
            for (JsonElement step : json(dir.resolve(b + ".json")).getAsJsonObject().getAsJsonArray("features")) {
                for (JsonElement f : step.isJsonArray() ? step.getAsJsonArray() : new JsonArray()) {
                    if (f.getAsString().contains(":trees_")) wooded.add(b);
                }
            }
        }
        for (JsonElement e : json(TREES.resolve("world_gen/default.json")).getAsJsonArray()) {
            JsonObject entry = e.getAsJsonObject();
            assertTrue(entry.getAsJsonObject("apply").has("species"), entry.toString());
            if (!entry.has("only_if_loaded")) grown.addAll(chosen(entry, biomes));
        }
        for (JsonElement e : json(TREES.resolve("world_gen/feature_cancellers.json")).getAsJsonArray()) cleared.addAll(chosen(e.getAsJsonObject(), biomes));
        assertTrue(wooded.size() >= 12, wooded.toString());
        assertEquals(wooded, grown);
        assertEquals(wooded, cleared);
    }
}
