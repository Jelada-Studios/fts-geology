package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.heating.RadiatorIndex;
import com.jeladastudios.ftsgeology.worldgen.SteepSnow;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No snow on a cliff ({@link SteepSnow}): vanilla asks this before every layer of snow it lays, the one it freezes
 * onto a new chunk and the one each snowfall brings, and so do mods that lay snow the vanilla way. Applied after the
 * seasons mods' own answer to the question (priority), so a cliff is bare whatever the season says; on other ground
 * their answer stands.
 *
 * <p>Nor round a hot radiator (round 277, {@link RadiatorIndex#stopsSnow}): no snow lies and no water freezes within
 * its thaw's reach, in a snowfall, a Serene Seasons winter or a volcanic winter alike. Only in a live server level on
 * its own thread: a chunk being made is handed a generation region, so the world generates as before, and where no
 * radiator is hot the question costs one map lookup.</p>
 */
@Mixin(value = Biome.class, priority = 1500)
public abstract class BiomeSnowMixin {

    @Inject(method = "shouldSnow", at = @At("HEAD"), cancellable = true)
    private void fts_geology$noSnowOnCliffs(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (SteepSnow.bare(level, pos) || fts_geology$heated(level, pos)) cir.setReturnValue(false);
    }

    @Inject(method = "shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At("HEAD"), cancellable = true)
    private void fts_geology$noIceByRadiators(LevelReader level, BlockPos pos, boolean edge, CallbackInfoReturnable<Boolean> cir) {
        if (fts_geology$heated(level, pos)) cir.setReturnValue(false);
    }

    @Unique
    private static boolean fts_geology$heated(LevelReader level, BlockPos pos) {
        return level instanceof ServerLevel sl && sl.getServer().isSameThread() && !RadiatorIndex.isEmpty(sl)
                && RadiatorIndex.stopsSnow(sl, pos);
    }
}
