// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.LakesOffStructures;
import com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs;
import com.jeladastudios.ftsgeology.worldgen.relief.WaterFloor;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.LakeFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The relief world's surface lava lakes keep away from its villages ({@link LakesOffStructures}) and leave no half step in
 * the air over them ({@link SurfaceSlabs#overLake}); and none lies right under a lake's or a river's floor
 * ({@link WaterFloor}).
 */
@Mixin(LakeFeature.class)
public abstract class LakeFeatureMixin {

    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void fts_geology$notInVillages(FeaturePlaceContext<LakeFeature.Configuration> context, CallbackInfoReturnable<Boolean> cir) {
        if (LakesOffStructures.besideStructure(context.level(), context.chunkGenerator(), context.origin(), context.config())
                || WaterFloor.overLavaLake(context.level(), context.chunkGenerator(), context.origin())) cir.setReturnValue(false);
    }

    @Inject(method = "place", at = @At("RETURN"))
    private void fts_geology$stepsOverIt(FeaturePlaceContext<LakeFeature.Configuration> context, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) SurfaceSlabs.overLake(context.level(), context.origin());
    }
}
