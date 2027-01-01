// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Andesite is a lava: the quakes, the panel, the hammer and the map all class it volcanic, and it gives way as the
 * other lavas do. Only vanilla blocks are asked here, which is why {@link RockTypes} checks andesite before any of the
 * mod's own blocks.
 */
class AndesiteClassTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void rawAndPolishedAndesiteAreAndesite() {
        assertTrue(RockTypes.isAndesite(Blocks.ANDESITE.defaultBlockState()));
        assertTrue(RockTypes.isAndesite(Blocks.POLISHED_ANDESITE.defaultBlockState()));
        assertFalse(RockTypes.isAndesite(Blocks.GRANITE.defaultBlockState()));
        assertFalse(RockTypes.isAndesite(Blocks.DIORITE.defaultBlockState()));
        assertFalse(RockTypes.isAndesite(Blocks.STONE.defaultBlockState()));
    }

    @Test
    void andesiteIsVolcanicByBehaviourAndOnDisplay() {
        for (var b : new net.minecraft.world.level.block.Block[]{Blocks.ANDESITE, Blocks.POLISHED_ANDESITE}) {
            var s = b.defaultBlockState();
            assertEquals(RockTypes.Rock.VOLCANIC, RockTypes.classify(s));
            assertEquals(RockTypes.Rock.VOLCANIC, RockTypes.display(s));
            assertEquals(0.3, RockTypes.erodibility(s), 1e-9);
            assertEquals("rock.fts_geology.origin.andesite", RockTypes.originKey(s));
        }
    }

    @Test
    void originLineInBothLanguages() throws Exception {
        Path dir = Path.of("src/main/resources/assets/fts_geology/lang");
        for (String f : new String[]{"en_us.json", "tr_tr.json"}) {
            String text = Files.readString(dir.resolve(f), StandardCharsets.UTF_8);
            assertTrue(text.contains("\"rock.fts_geology.origin.andesite\""), f);
        }
    }
}
