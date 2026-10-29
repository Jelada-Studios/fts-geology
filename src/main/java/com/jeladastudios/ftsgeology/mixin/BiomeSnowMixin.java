package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.SteepSnow;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No snow on a cliff ({@link SteepSnow}): vanilla asks this before every layer of snow it lays, the one it freezes
 * onto a new chunk and the one each snowfall brings, and so do mods that lay snow the vanilla way. Applied after the
 * seasons mods' own answer to the question (priority), so a cliff is bare whatever the season says; on other ground
 * their answer stands.
 */
@Mixin(value = Biome.class, priority = 1500)
public abstract class BiomeSnowMixin {

    @Inject(method = "shouldSnow", at = @At("HEAD"), cancellable = true)
    private void fts_geology$noSnowOnCliffs(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (SteepSnow.bare(level, pos)) cir.setReturnValue(false);
    }
}
