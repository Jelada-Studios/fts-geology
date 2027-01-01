// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The crust of a plate read from the world's biomes is kept for each plate by itself, though two plates across the
 * origin from each other may share an id: kept by the id, the answer hung on which of the two was asked about first.
 */
class PlateCrustKeyTest {

    @Test
    void platesOfOneIdKeepTheirOwnCrust() {
        Map<Long, String> byId = new HashMap<>();
        Set<String> keys = new HashSet<>();
        int cells = 0, shared = 0;
        for (int cx = -12; cx <= 12; cx++) {
            for (int cz = -12; cz <= 12; cz++) {
                cells++;
                String key = TectonicMap.kindKey("minecraft:overworld", cx, cz);
                keys.add(key);
                if (byId.put(TectonicMap.plateId(416L, cx, cz), key) != null) shared++;
            }
        }
        assertEquals(cells, keys.size());
        // The reason for the key: were the ids made anew one day, each its own, the key could go by them again.
        assertTrue(shared > 0);
    }

    @Test
    void dimensionsKeepTheirOwnCrust() {
        assertTrue(!TectonicMap.kindKey("minecraft:overworld", 1, 2).equals(TectonicMap.kindKey("minecraft:the_nether", 1, 2)));
    }
}
