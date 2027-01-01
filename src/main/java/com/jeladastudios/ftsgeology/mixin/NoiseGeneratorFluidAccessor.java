// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.function.Supplier;

/**
 * The fluid a generator's carvers fill under its sea level when the aquifers are off: the relief world lays its own
 * sea and keeps its caves dry (see {@code worldgen.relief.ReliefChunkGenerator}).
 */
@Mixin(NoiseBasedChunkGenerator.class)
public interface NoiseGeneratorFluidAccessor {

    @Mutable
    @Accessor("globalFluidPicker")
    void fts_geology$setGlobalFluidPicker(Supplier<Aquifer.FluidPicker> picker);
}
