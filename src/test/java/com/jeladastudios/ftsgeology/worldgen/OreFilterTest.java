// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
        // The rock's own diamond ore is not named, so a vanilla diamond vein reaching into peridotite still sets it
        // there (OreFeatureMixin asks about the rock's ore, not the vanilla one, inside the mod's rocks).
        assertFalse(r.byId("fts_geology:peridotite_diamond_ore"));
        assertTrue(OreFilter.Rules.parse(List.of("diamond")).byName("fts_geology", "peridotite_diamond_ore", NO_TAGS));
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
    void theModsMineralsAreNotNamedByAPartOfTheirName() {
        // What a mineral sits in or looks like is not what it holds.
        assertFalse(OreFilter.Rules.parse(List.of("quartz")).byName("fts_geology", "gold_quartz", NO_TAGS));
        for (String n : List.of("gravel", "float", "schist", "gneiss", "rock", "porphyry", "native")) {
            OreFilter.Rules r = OreFilter.Rules.parse(List.of(n));
            for (String p : OreFilter.Rules.MOD_ORES) assertFalse(r.byName("fts_geology", p, NO_TAGS), n + " " + p);
        }
        // Their metal, their whole name, their ore tag and their id still do.
        assertTrue(OreFilter.Rules.parse(List.of("gold")).byName("fts_geology", "gold_gravel", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("copper")).byName("fts_geology", "copper_float", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("galena")).byName("fts_geology", "galena", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("gold_gravel")).byName("fts_geology", "gold_gravel", NO_TAGS));
        assertFalse(OreFilter.Rules.parse(List.of("malachite")).byName("fts_geology", "malachite_rock", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("tin")).byName("fts_geology", "gold_quartz", List.of("tin")));
        assertTrue(OreFilter.Rules.parse(List.of("fts_geology:gold_quartz")).byId("fts_geology:gold_quartz"));
        // The rock ores and other mods' ores keep the part rule.
        assertTrue(OreFilter.Rules.parse(List.of("schist")).byName("fts_geology", "schist_iron_ore", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("quartz")).byName("minecraft", "nether_quartz_ore", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("gravel")).byName("othermod", "gold_gravel", NO_TAGS));
    }

    @Test
    void theLargeVeinsRawBlocksGoWithTheirMetal() {
        for (String p : List.of("raw_iron_block", "raw_copper_block", "raw_gold_block")) {
            assertTrue(OreFilter.Rules.isVeinRawBlock("minecraft", p), p);
        }
        assertFalse(OreFilter.Rules.isVeinRawBlock("minecraft", "iron_block"));
        assertFalse(OreFilter.Rules.isVeinRawBlock("othermod", "raw_iron_block"));
        OreFilter.Rules iron = OreFilter.Rules.parse(List.of("iron"));
        assertTrue(iron.byName("minecraft", "raw_iron_block", NO_TAGS));
        assertFalse(iron.byName("minecraft", "raw_copper_block", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("copper")).byName("minecraft", "raw_copper_block", NO_TAGS));
        assertTrue(OreFilter.Rules.parse(List.of("gold")).byName("minecraft", "raw_gold_block", NO_TAGS));
    }

    @Test
    void partsInARow() {
        assertTrue(OreFilter.Rules.inARow(new String[]{"iron"}, new String[]{"deepslate", "iron", "ore"}));
        assertTrue(OreFilter.Rules.inARow(new String[]{"iron", "ore"}, new String[]{"deepslate", "iron", "ore"}));
        assertFalse(OreFilter.Rules.inARow(new String[]{"deepslate", "ore"}, new String[]{"deepslate", "iron", "ore"}));
        assertFalse(OreFilter.Rules.inARow(new String[]{"a", "b", "c", "d"}, new String[]{"a", "b", "c"}));
    }
}
