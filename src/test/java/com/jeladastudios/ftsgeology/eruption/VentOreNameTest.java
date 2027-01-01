// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VentOreNameTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @ParameterizedTest
    @CsvSource({
            "hbm, resource_asbestos, true",
            "foo, deep_ore_sulfur, true",
            "foo, copper_ore, true",
            "hbm_m, resource_asbestos, true",
            "hbm_m, asbestos_ore, true",
            "hbm_m, resource_sulfur, true",
            "hbm_m, sulfur_ore, true",
            "hbm_m, uranium_ore, true",
            "hbm_m, uranium_ore_deepslate, true",
            "hbm_m, schrabidium_ore_gneiss, true",
            "hbm, ore_brick, false",
            "foo, polished_resource_x, false",
            "foo, ore_slab, false",
            "minecraft, oak_planks, false",
            "hbm_m, ore_oil, false",
            "hbm_m, ore_bedrock_oil, false",
            "hbm_m, ore_sellafield_gneiss, false",
            "hbm_m, concrete_asbestos_slab, false",
            "foo, resource_sulfur_bricks, false",
            "foo, copper_ore_slab, false",
            "foo, copper_ore_stairs, false",
            "foo, copper_ore_wall, false"
    })
    void recognisesOnlyRawOreNames(String namespace, String path, boolean expected) {
        assertEquals(expected, EruptionHandler.modOreByName(namespace, path));
    }
}
