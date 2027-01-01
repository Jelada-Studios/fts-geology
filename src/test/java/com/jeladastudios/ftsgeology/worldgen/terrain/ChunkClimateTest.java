// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNull;

/** The samplers the biome source changes for a question of its own hold no finished chunk's noise. */
class ChunkClimateTest {

    private static final int X = 6000, Z = -2400;

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @BeforeEach
    void open() {
        WorldgenRevision.setForTests(WorldgenRevision.LOOSE_BORDERS);
        Relief.open(12345L, Relief.widen(GeologyParams.defaults().scaled(2.5)));
    }

    @AfterEach
    void close() {
        Relief.close();
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** A chunk's own climate, as vanilla makes one for each. */
    private record Chunk(DensityFunction noise) implements DensityFunction.SimpleFunction {
        @Override
        public double compute(FunctionContext at) {
            return noise.compute(at);
        }

        @Override
        public double minValue() {
            return noise.minValue();
        }

        @Override
        public double maxValue() {
            return noise.maxValue();
        }

        @Override
        public net.minecraft.util.KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException();
        }
    }

    private static WeakReference<Object> ask(GeologyBiomeSource source) {
        DensityFunction none = DensityFunctions.zero();
        Chunk erosion = new Chunk(DensityFunctions.constant(0.6));
        source.parentAt(X >> 2, 20, Z >> 2, new Climate.Sampler(none, none, none, erosion, none, none, List.of()));
        return new WeakReference<>(erosion);
    }

    @Test
    void aFinishedChunksClimateIsLetGo() throws InterruptedException {
        for (ResourceKey<Biome> key : List.of(Biomes.SWAMP, Biomes.MANGROVE_SWAMP, Biomes.PLAINS, Biomes.WINDSWEPT_HILLS)) {
            Holder<Biome> biome = Holder.Reference.createStandAlone(new HolderOwner<>() {}, ResourceKey.create(Registries.BIOME, key.location()));
            GeologyBiomeSource source = new GeologyBiomeSource(new FixedBiomeSource(biome), Map.of());
            WeakReference<Object> erosion = ask(source);
            for (int i = 0; i < 40 && erosion.get() != null; i++) {
                System.gc();
                Thread.sleep(20);
            }
            assertNull(erosion.get(), key.location().toString());
            java.lang.ref.Reference.reachabilityFence(source);
        }
    }
}
