// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Another mod's biome source that answers a quart with no biome (round 298: a crash in the river check on 0.11.3).
 * The quart gets a stand-in, plain land picked by name; every quart the parent answers is its own.
 */
class NullParentBiomeTest {
    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static final HolderOwner<Biome> OWNER = new HolderOwner<>() {};

    private static Holder<Biome> biome(String ns, String path) {
        return Holder.Reference.createStandAlone(OWNER,
                ResourceKey.create(Registries.BIOME, new ResourceLocation(ns, path)));
    }

    /** Answers null where x is odd, or everywhere with no answer. */
    private static final class Holey extends BiomeSource {
        final List<Holder<Biome>> all;
        final Holder<Biome> answer;

        Holey(List<Holder<Biome>> all, Holder<Biome> answer) {
            this.all = all;
            this.answer = answer;
        }

        @Override
        protected Codec<? extends BiomeSource> codec() {
            return null;
        }

        @Override
        protected Stream<Holder<Biome>> collectPossibleBiomes() {
            return all.stream();
        }

        @Override
        public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
            return answer == null || (x & 1) != 0 ? null : answer;
        }
    }

    @Test
    void tagChecksTakeNoBiome() {
        assertFalse(TfcCompat.river(null));
        assertFalse(TfcCompat.ocean(null));
        assertFalse(TfcCompat.beach(null));
    }

    @Test
    void holeTakesNearestAnsweredQuart() {
        Holder<Biome> forest = biome("minecraft", "forest");
        Holder<Biome> ocean = biome("minecraft", "deep_ocean");
        GeologyBiomeSource s = new GeologyBiomeSource(new Holey(List.of(forest, ocean), ocean), Map.of());
        assertSame(ocean, s.fromParent(0, 16, 0, null));
        // A hole at sea stays sea: the quart beside it is answered.
        assertSame(ocean, s.fromParent(1, 16, 0, null));
    }

    @Test
    void noAnswerRoundPrefersPlains() {
        Holder<Biome> badlands = biome("minecraft", "badlands");
        Holder<Biome> plains = biome("minecraft", "plains");
        GeologyBiomeSource s = new GeologyBiomeSource(new Holey(List.of(badlands, plains), null), Map.of());
        assertSame(plains, s.fromParent(1, 16, 0, null));
    }

    @Test
    void noAnswerNoPlainsTakesPlainLandByName() {
        Holder<Biome> cave = biome("minecraft", "dripstone_caves");
        Holder<Biome> snowy = biome("minecraft", "snowy_plains");
        Holder<Biome> forest = biome("minecraft", "forest");
        Holder<Biome> taiga = biome("minecraft", "taiga");
        Holder<Biome> otherMod = biome("aaa_mod", "frozen_peaks_ice");
        GeologyBiomeSource s = new GeologyBiomeSource(new Holey(List.of(snowy, cave, taiga, forest, otherMod), null), Map.of());
        Holder<Biome> hole = s.fromParent(1, 16, 0, null);
        assertNotNull(hole);
        assertSame(forest, hole);
        assertSame(forest, s.fromParent(3, 16, 7, null));
    }

    @Test
    void onlySnowAndCavesStillGivesABiome() {
        Holder<Biome> cave = biome("minecraft", "lush_caves");
        Holder<Biome> snowy = biome("minecraft", "snowy_taiga");
        GeologyBiomeSource s = new GeologyBiomeSource(new Holey(List.of(snowy, cave), null), Map.of());
        assertSame(cave, s.fromParent(1, 0, 0, null));
    }
}
