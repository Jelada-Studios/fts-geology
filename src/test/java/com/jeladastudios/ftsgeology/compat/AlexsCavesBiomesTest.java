// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import net.minecraft.resources.ResourceKey;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The climate's source is told the seed, the dimension and the biomes through the methods Alex's Caves' mixins add to
 * it, found by name (round 352); a source without all three is told nothing.
 */
class AlexsCavesBiomesTest {

    /** What a vanilla climate source looks like with Alex's Caves' mixins on it: the three setters, public. */
    public static final class Mixed {
        long seed = -1;
        Object dimension = "unset";
        Map<?, ?> names;
        int order;
        int namesAt, seedAt;

        public void setLastSampledSeed(long seed) {
            this.seed = seed;
            seedAt = ++order;
        }

        public void setLastSampledDimension(ResourceKey<?> dimension) {
            this.dimension = dimension;
        }

        public void setResourceKeyMap(Map<?, ?> names) {
            this.names = names;
            namesAt = ++order;
        }
    }

    /** One with only the seed's setter: another version of the mod, or not the climate's source. */
    public static final class SeedOnly {
        long seed = -1;

        public void setLastSampledSeed(long seed) {
            this.seed = seed;
        }
    }

    @Test
    void theClimateSourceIsToldAllThreeBiomesFirst() {
        Mixed m = new Mixed();
        Map<String, String> names = Map.of("alexscaves:magnetic_caves", "holder");
        assertTrue(AlexsCavesBiomes.tell(m, 12345L, null, names));
        assertEquals(12345L, m.seed);
        assertSame(names, m.names);
        assertEquals(null, m.dimension);
        assertTrue(m.namesAt < m.seedAt);
    }

    @Test
    void aSourceWithoutTheSettersIsToldNothing() {
        SeedOnly s = new SeedOnly();
        assertFalse(AlexsCavesBiomes.tell(s, 12345L, null, Map.of()));
        assertEquals(-1L, s.seed);
        assertFalse(AlexsCavesBiomes.tell(new Object(), 1L, null, Map.of()));
    }

    @Test
    void onlyAlexsCavesNamespaceIsACave() {
        assertTrue(AlexsCavesBiomes.cave("alexscaves"));
        assertFalse(AlexsCavesBiomes.cave("minecraft"));
        assertFalse(AlexsCavesBiomes.cave("fts_geology"));
        assertFalse(AlexsCavesBiomes.cave("alexsmobs"));
    }
}
