// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Where the surface rules stop going down a column of the relief world. Vanilla walks every column from its surface
 * to the bottom of the world, block by block, making the rules' context anew at each one; in the tall world that is
 * nine hundred blocks a column, and under the relief world's surface band there is nothing left for a rule to do --
 * the deep rock is laid with the fill. It was a third of the time the surface took. Elsewhere the walk is vanilla's.
 *
 * <p>The floor the walk is given is raised, not the call replaced (MixinExtras), so a mod changing the same floor
 * still has its say: the higher of the two wins. Optional: where the call is gone this is left out, the surface takes
 * what it took before, and the relief generator says so once in the log (see
 * {@code ReliefChunkGenerator.surfaceFloor}).</p>
 */
@Mixin(SurfaceSystem.class)
public abstract class SurfaceFloorMixin {

    @ModifyExpressionValue(method = "buildSurface", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkAccess;getMinBuildHeight()I"), require = 0)
    private int fts_geology$floor(int floor) {
        return Math.max(floor, ReliefChunkGenerator.surfaceFloor());
    }
}
