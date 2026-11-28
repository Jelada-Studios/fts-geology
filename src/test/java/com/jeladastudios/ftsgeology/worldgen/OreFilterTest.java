package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The matching rule of {@code disabledOres} (OreFilter.Rules), on names alone. */
class OreFilterTest {

    private static final List<String> NO_TAGS = List.of();

    @Test
    void emptyListIsNothing() {
        assertSame(OreFilter.Rules.NONE, OreFilter.Rules.parse(List.of()));
        assertSame(OreFilter.Rules.NONE, OreFilter.Rules.parse(List.of("", "  ", "_", ":", "iron_ore:")));
        assertTrue(OreFilter.Rules.NONE.isEmpty());
        assertFalse(OreFilter.Rules.NONE.byId("minecraft:iron_ore"));
        assertFalse(OreFilter.Rules.NONE.byName("minecraft", "iron_ore", NO_TAGS));
    }

    @Test
    void aNameMatchesAWholePartOfThePath() {
        OreFilter.Rules r = OreFilter.Rules.parse(List.of("iron"));
        assertTrue(r.byName("minecraft", "iron_ore", NO_TAGS));
        assertTrue(r.byName("minecraft", "deepslate_iron_ore", NO_TAGS));
        assertTrue(r.byName("fts_geology", "schist_iron_ore", NO_TAGS));
        assertTrue(r.byName("somemod", "ore_iron", NO_TAGS));
        // A part, not a piece of one.
        assertFalse(r.byName("somemod", "ironwood_ore", NO_TAGS));
        assertFalse(r.byName("somemod", "oreiron", NO_TAGS));
        assertFalse(r.byName("minecraft", "gold_ore", NO_TAGS));
        // A name is never an id.
        assertFalse(r.byId("minecraft:iron_ore"));
    }

    @Test
    void aLongerNameMatchesItsPartsInARow() {
        OreFilter.Rules r = OreFilter.Rules.parse(List.of("deepslate_iron"));
        assertTrue(r.byName("minecraft", "deepslate_iron_ore", NO_TAGS));
        assertFalse(r.byName("minecraft", "iron_ore", NO_TAGS));
        assertFalse(r.byName("somemod", "iron_deepslate_ore", NO_TAGS));
        OreFilter.Rules full = OreFilter.Rules.parse(List.of("deepslate_iron_ore"));
        assertTrue(full.byName("minecraft", "deepslate_iron_ore", NO_TAGS));
    }

    @Test
    void entriesAreTrimmedAndLowerCased() {
        OreFilter.Rules r = OreFilter.Rules.parse(List.of("  Copper ", "MINECRAFT:Diamond_Ore", "_lead_"));
        assertTrue(r.byName("minecraft", "copper_ore", NO_TAGS));
        assertTrue(r.byId("minecraft:diamond_ore"));
        assertTrue(r.byName("fts_geology", "galena", NO_TAGS));
    }

    @Test
    void anIdTurnsOffThatBlockOnly() {
        OreFilter.Rules r = OreFilter.Rules.parse(List.of("minecraft:diamond_ore"));
        assertTrue(r.byId("minecraft:diamond_ore"));
        assertFalse(r.byId("minecraft:deepslate_diamond_ore"));
        assertFalse(r.byId("fts_geology:peridotite_diamond_ore"));
        assertFalse(r.hasNames());
        assertFalse(r.byName("minecraft", "diamond_ore", NO_TAGS));
    }

    @Test
    void theOreTagNamesTheMetal() {
        OreFilter.Rules r = OreFilter.Rules.parse(List.of("tin"));
        assertTrue(r.byName("somemod", "cassiterite_block", List.of("tin")));
        assertFalse(r.byName("somemod", "cassiterite_block", List.of("zinc")));
        assertFalse(r.byName("fts_geology", "azurite_rock", List.of("copper")));
        assertTrue(OreFilter.Rules.parse(List.of("copper")).byName("othermod", "azurite_rock", List.of("copper")));
    }

    @Test
    void theModsMineralsGoWithTheirMetal() {
        OreFilter.Rules copper = OreFilter.Rules.parse(List.of("copper"));
        for (String p : List.of("chalcopyrite", "malachite", "malachite_rock", "azurite", "azurite_rock",
                "copper_porphyry", "copper_float", "gneiss_copper_ore")) {
            assertTrue(copper.byName("fts_geology", p, NO_TAGS), p);
        }
        // Another mod's block of the same name is not the mod's mineral.
        assertFalse(copper.byName("othermod", "malachite", NO_TAGS));
        assertFalse(copper.byName("fts_geology", "pyrite", NO_TAGS));

        assertTrue(OreFilter.Rules.parse(List.of("lead")).byName("fts_geology", "galena", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("mercury")).byName("fts_geology", "cinnabar", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("sulfur")).byName("fts_geology", "native_sulfur", NO_TAGS));
        OreFilter.Rules gold = OreFilter.Rules.parse(List.of("gold"));
        for (String p : List.of("gold_quartz", "gold_gneiss", "gold_schist", "gold_gravel", "gold_float", "rhyolite_gold_ore")) {
            assertTrue(gold.byName("fts_geology", p, NO_TAGS), p);
        }
        assertFalse(gold.byName("fts_geology", "copper_float", NO_TAGS));
    }

    @Test
    void namesAndIdsTogether() {
        OreFilter.Rules r = OreFilter.Rules.parse(List.of("copper", "minecraft:diamond_ore"));
        assertTrue(r.byName("minecraft", "deepslate_copper_ore", NO_TAGS));
        assertTrue(r.byId("minecraft:diamond_ore"));
        assertFalse(r.byName("minecraft", "diamond_ore", NO_TAGS));
        assertFalse(r.byName("minecraft", "iron_ore", NO_TAGS));
    }

    @Test
    void theModsOwnOreBlocks() {
        assertTrue(OreFilter.Rules.isModOre("fts_geology", "native_sulfur"));
        assertTrue(OreFilter.Rules.isModOre("fts_geology", "gold_gravel"));
        assertFalse(OreFilter.Rules.isModOre("fts_geology", "pyrite"));
        assertFalse(OreFilter.Rules.isModOre("othermod", "galena"));
        // Every alias is one of the mod's ore blocks, so the alias can match at all.
        for (Set<String> paths : OreFilter.Rules.ALIASES.values()) {
            for (String p : paths) assertTrue(OreFilter.Rules.MOD_ORES.contains(p), p);
        }
    }

    @Test
    void partsInARow() {
        assertTrue(OreFilter.Rules.inARow(new String[]{"iron"}, new String[]{"deepslate", "iron", "ore"}));
        assertTrue(OreFilter.Rules.inARow(new String[]{"iron", "ore"}, new String[]{"deepslate", "iron", "ore"}));
        assertFalse(OreFilter.Rules.inARow(new String[]{"deepslate", "ore"}, new String[]{"deepslate", "iron", "ore"}));
        assertFalse(OreFilter.Rules.inARow(new String[]{"a", "b", "c", "d"}, new String[]{"a", "b", "c"}));
    }
}
