// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which world a dedicated server makes from the level-type its server.properties has (round 259). */
class ReliefDefaultTest {

    @Test
    void vanillaDefaultInEveryWayAFileWritesIt() {
        assertTrue(ReliefDefault.isVanillaDefault("minecraft:normal"));
        assertTrue(ReliefDefault.isVanillaDefault("minecraft\\:normal"));
        assertTrue(ReliefDefault.isVanillaDefault("NORMAL"));
        assertTrue(ReliefDefault.isVanillaDefault("default"));
        assertTrue(ReliefDefault.isVanillaDefault(" "));
        assertFalse(ReliefDefault.isVanillaDefault("fts_geology:geology_tall"));
        assertFalse(ReliefDefault.isVanillaDefault("minecraft:flat"));
        assertFalse(ReliefDefault.isVanillaDefault("minecraft:large_biomes"));
    }

    @Test
    void reliefOnlyForAWorldStillToBeMade(@TempDir Path dir) throws Exception {
        String world = dir.resolve("world").toString();
        assertEquals(ReliefDefault.LEVEL_TYPE, ReliefDefault.levelTypeFor("minecraft:normal", world));
        // A type named outright is kept.
        assertEquals("fts_geology:geology_tall", ReliefDefault.levelTypeFor("fts_geology:geology_tall", world));
        assertEquals("minecraft:flat", ReliefDefault.levelTypeFor("minecraft:flat", world));
        // A folder without a level.dat (a panel made it) is no world yet.
        Files.createDirectories(dir.resolve("world"));
        assertEquals(ReliefDefault.LEVEL_TYPE, ReliefDefault.levelTypeFor("minecraft:normal", world));
        // A world already made keeps what the file says.
        Files.writeString(dir.resolve("world").resolve("level.dat"), "x");
        assertEquals("minecraft:normal", ReliefDefault.levelTypeFor("minecraft:normal", world));
    }

    @Test
    void switchedOffKeepsVanilla(@TempDir Path dir) {
        String world = dir.resolve("world").toString();
        System.setProperty(ReliefDefault.SWITCH, "false");
        try {
            assertEquals("minecraft:normal", ReliefDefault.levelTypeFor("minecraft:normal", world));
            assertEquals("minecraft:normal", ReliefDefault.levelType("minecraft:normal"));
        } finally {
            System.clearProperty(ReliefDefault.SWITCH);
        }
        assertEquals(ReliefDefault.LEVEL_TYPE, ReliefDefault.levelTypeFor("minecraft:normal", world));
    }
}
