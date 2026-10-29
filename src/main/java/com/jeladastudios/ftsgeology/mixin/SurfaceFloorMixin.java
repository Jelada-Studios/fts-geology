package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Where the surface rules stop going down a column of the relief world. Vanilla walks every column from its surface
 * to the bottom of the world, block by block, making the rules' context anew at each one; in the tall world that is
 * nine hundred blocks a column, and under the relief world's surface band there is nothing left for a rule to do --
 * the deep rock is laid with the fill. It was a third of the time the surface took. Elsewhere the walk is vanilla's.
 */
@Mixin(SurfaceSystem.class)
public abstract class SurfaceFloorMixin {

    @Redirect(method = "buildSurface", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkAccess;getMinBuildHeight()I"))
    private int fts_geology$floor(ChunkAccess chunk) {
        return Math.max(chunk.getMinBuildHeight(), ReliefChunkGenerator.surfaceFloor());
    }
}
