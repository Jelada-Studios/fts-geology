// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.function.Function;

/**
 * A surface rules' context made and moved by the mod's own walk down a column, as vanilla's surface pass makes and
 * moves its own: the walk that lays another mod's cave biomes' ground in the relief world's caves
 * ({@code worldgen.relief.CaveBiomeGround}), where vanilla's pass, which only takes the default stone, never reaches.
 */
@Mixin(SurfaceRules.Context.class)
public interface SurfaceContextInvoker {

    @Invoker("<init>")
    static SurfaceRules.Context fts_geology$create(SurfaceSystem system, RandomState random, ChunkAccess chunk, NoiseChunk noise,
                                                   Function<BlockPos, Holder<Biome>> biomes, Registry<Biome> registry,
                                                   WorldGenerationContext context) {
        throw new AssertionError();
    }

    @Invoker("updateXZ")
    void fts_geology$updateXZ(int x, int z);

    @Invoker("updateY")
    void fts_geology$updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z);
}
