// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraftforge.common.Tags;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which biomes' playas crust over with salt (round 409, DRY_SALT). */
class SaltPansTest {

    @BeforeAll
    static void start() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    /** A biome known by its key and its tags alone. */
    @SuppressWarnings("unchecked")
    @SafeVarargs
    private static Holder<Biome> biome(ResourceKey<Biome> key, TagKey<Biome>... tags) {
        Set<TagKey<Biome>> in = Set.of(tags);
        return (Holder<Biome>) Proxy.newProxyInstance(SaltPansTest.class.getClassLoader(), new Class<?>[]{Holder.class}, (p, m, a) -> {
            if (!m.getName().equals("is")) throw new UnsupportedOperationException(m.getName());
            return a[0] instanceof TagKey<?> t ? in.contains(t) : a[0] == key;
        });
    }

    @Test
    void theDryCountriesHaveSalt() {
        assertTrue(SaltPans.dry(biome(Biomes.DESERT)));
        assertTrue(SaltPans.dry(biome(Biomes.BADLANDS, BiomeTags.IS_BADLANDS)));
        assertTrue(SaltPans.dry(biome(Biomes.SAVANNA, BiomeTags.IS_SAVANNA)));
        assertTrue(SaltPans.dry(biome(Biomes.THE_VOID, Tags.Biomes.IS_DRY_OVERWORLD)), "another mod's dry country");
    }

    @Test
    void aSwampAForestOrSnowHasNone() {
        assertFalse(SaltPans.dry(biome(Biomes.MANGROVE_SWAMP, Tags.Biomes.IS_SWAMP)));
        assertFalse(SaltPans.dry(biome(Biomes.JUNGLE, BiomeTags.IS_JUNGLE)));
        assertFalse(SaltPans.dry(biome(Biomes.FOREST, BiomeTags.IS_FOREST)));
        assertFalse(SaltPans.dry(biome(Biomes.PLAINS)));
        assertFalse(SaltPans.dry(biome(Biomes.SNOWY_PLAINS, Tags.Biomes.IS_SNOWY)));
        // Tagged dry and wooded at once, as a mod's dry forest is.
        assertFalse(SaltPans.dry(biome(Biomes.THE_VOID, Tags.Biomes.IS_DRY_OVERWORLD, BiomeTags.IS_FOREST)));
    }
}
