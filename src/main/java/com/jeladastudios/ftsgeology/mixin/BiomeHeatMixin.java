// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity;
import com.jeladastudios.ftsgeology.heating.RadiatorIndex;
import com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse;
import com.jeladastudios.ftsgeology.worldgen.WarmGround;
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
 * No snow and no ice round a hot radiator (round 277, {@link RadiatorIndex#stopsSnow}): no snow lies and no water
 * freezes within its thaw's reach, in a snowfall, a Serene Seasons winter or a volcanic winter alike. Nor round a
 * hot spring's pool or a geyser's vent (round 278).
 *
 * <p>Its priority is under the default on purpose. Serene Seasons answers {@code shouldSnow} at the method's head every
 * time, and at the head the injections of a lower priority run first and the first answer given ends the question: so
 * this one has to run before the season's, or a radiator would never be asked in a Serene Seasons winter. Where no
 * radiator is hot it gives no answer and the season's (or vanilla's) stands.</p>
 *
 * <p>Only in a live server level on its own thread: a chunk being made is handed a generation region, so the world
 * generates as before, and where no radiator is hot the question costs one map lookup.</p>
 */
@Mixin(value = Biome.class, priority = 900)
public abstract class BiomeHeatMixin {

    @Inject(method = "shouldSnow", at = @At("HEAD"), cancellable = true)
    private void fts_geology$noSnowByRadiators(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (fts_geology$heated(level, pos) || fts_geology$hotPool(level, pos) || fts_geology$geyser(level, pos)
                || fts_geology$warmGround(level, pos)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * No snow lies round a geyser's vent (round 278): within its thaw's reach across
     * ({@link GeyserCoreBlockEntity#THAW_REACH}) of a loaded core, as a geyser basin lies bare in the winter; the core's
     * own thaw takes the snow that lay before. One look over the loaded cores.
     */
    @Unique
    private static boolean fts_geology$geyser(LevelReader level, BlockPos pos) {
        return level instanceof ServerLevel sl && sl.getServer().isSameThread()
                && GeyserCoreBlockEntity.anyWithin(sl, pos.getX(), pos.getZ(), GeyserCoreBlockEntity.THAW_REACH);
    }

    @Inject(method = "shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At("HEAD"), cancellable = true)
    private void fts_geology$noIceByRadiators(LevelReader level, BlockPos pos, boolean edge, CallbackInfoReturnable<Boolean> cir) {
        if (fts_geology$heated(level, pos) || fts_geology$hotPool(level, pos) || fts_geology$acidPool(level, pos)) cir.setReturnValue(false);
    }

    /** No snow lies on warm ground, and round it only as deep as its belt was laid ({@link WarmGround}). */
    @Unique
    private static boolean fts_geology$warmGround(LevelReader level, BlockPos pos) {
        return level instanceof ServerLevel sl && sl.getServer().isSameThread() && WarmGround.keepsSnowOff(sl, pos);
    }

    /** Nor does the shallow water of acid ground freeze over the steam that comes up through it; dry land is not asked. */
    @Unique
    private static boolean fts_geology$acidPool(LevelReader level, BlockPos pos) {
        return level instanceof ServerLevel sl && sl.getServer().isSameThread() && !sl.getFluidState(pos).isEmpty()
                && WarmGround.keepsIceOff(sl, pos);
    }

    /**
     * A hot spring's pool does not freeze (round 278): water within a warm bed's reach ({@link WinterGreenhouse#bedNear},
     * eight blocks across, up to sixteen over the bed for a funnel's column) stays open in any winter, as the pools of
     * Yellowstone steam through the snow. One map lookup; the bed's own thaw takes the ice that formed before.
     */
    @Unique
    private static boolean fts_geology$hotPool(LevelReader level, BlockPos pos) {
        return level instanceof ServerLevel sl && sl.getServer().isSameThread() && WinterGreenhouse.bedNear(sl, pos);
    }

    @Unique
    private static boolean fts_geology$heated(LevelReader level, BlockPos pos) {
        return level instanceof ServerLevel sl && sl.getServer().isSameThread() && !RadiatorIndex.isEmpty(sl)
                && RadiatorIndex.stopsSnow(sl, pos);
    }
}
