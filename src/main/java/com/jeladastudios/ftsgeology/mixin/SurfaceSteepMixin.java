// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.EdgeHeights;
import net.minecraft.world.level.levelgen.SurfaceRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla's steep test in the relief world, from EDGE_STEEP on: the same test -- the ground four blocks higher a
 * block to the south than a block to the north, or a block to the west than a block to the east -- with a neighbour
 * past the chunk's edge read off the terrain instead of standing in as the edge column itself. The edge rows judged
 * their slope over one block where the rest judged it over two, and the stone of a mountain's steep faces stood back
 * from them in lines sixteen blocks apart. Elsewhere the test is vanilla's.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context$SteepMaterialCondition")
public abstract class SurfaceSteepMixin {

    @Inject(method = "compute", at = @At("HEAD"), cancellable = true)
    private void fts_geology$steep(CallbackInfoReturnable<Boolean> cir) {
        if (!EdgeHeights.steepFree()) return;
        SurfaceRules.Context c = ((SurfaceLazyConditionAccessor) this).fts_geology$context();
        SurfaceContextAccessor at = (SurfaceContextAccessor) (Object) c;
        int x = at.fts_geology$blockX(), z = at.fts_geology$blockZ();
        if (EdgeHeights.surfaceWg(c.chunk, x, z + 1) >= EdgeHeights.surfaceWg(c.chunk, x, z - 1) + 4) {
            cir.setReturnValue(true);
            return;
        }
        cir.setReturnValue(EdgeHeights.surfaceWg(c.chunk, x - 1, z) >= EdgeHeights.surfaceWg(c.chunk, x + 1, z) + 4);
    }
}
