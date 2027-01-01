// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.heating.HeatedCrops;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A room heated by radiators is a greenhouse to Serene Seasons itself (round 278). That mod asks one question before it
 * holds an out-of-season crop back, breaks it at its strictest setting, or refuses it bone meal: whether the crop is in
 * season where it stands ({@code ModFertility.isCropFertile}). Its own greenhouse glass is asked after, and only when
 * the answer is no. Here a crop a hot radiator keeps ({@link HeatedCrops#heatedRoom}) answers yes, in its random tick
 * and in its bone meal alike, so the crop grows as in summer, takes bone meal, and is never broken. Everywhere else the
 * question goes on to the mod as it was.
 *
 * <p>No compile dependency: Serene Seasons is all rights reserved, so its classes are named here only as targets and
 * nothing of it is copied. Without that mod, or where its methods are gone, nothing applies, and the radiators fall back
 * to giving crops back the ticks the season took ({@link HeatedCrops#tend}): they stop only once the hook has been
 * asked ({@link HeatedCrops#hooked}).</p>
 */
@Pseudo
@Mixin(targets = "sereneseasons.season.SeasonalCropGrowthHandler", remap = false)
public abstract class SereneHeatedCropsMixin {

    @WrapOperation(method = {"onCropGrowth", "applyBonemeal"}, require = 0, at = @At(value = "INVOKE",
            target = "Lsereneseasons/init/ModFertility;isCropFertile(Ljava/lang/String;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"))
    private static boolean fts_geology$heatedRoomCrop(String name, Level level, BlockPos pos, Operation<Boolean> original) {
        // The season's own answer first: a crop in season costs nothing more.
        return original.call(name, level, pos) || HeatedCrops.heatedRoom(level, pos);
    }
}
