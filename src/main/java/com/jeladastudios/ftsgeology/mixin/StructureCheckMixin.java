// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.MonumentFloor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructureType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A search for an ocean monument asks the sea's floor ({@link MonumentFloor}) before it opens any file. The game looks for
 * each place's chunk on the disk first and works out whether a monument could start there after that; with a monument every
 * ten kilometres instead of every one, a search looks at a thousand places and more, and the files alone held the server's
 * thread for over a second.
 */
@Mixin(StructureCheck.class)
public abstract class StructureCheckMixin {

    @Shadow @Final private BiomeSource biomeSource;
    @Shadow @Final private RandomState randomState;

    @Inject(method = "checkStart", at = @At("HEAD"), cancellable = true)
    private void fts_geology$floorFirst(ChunkPos pos, Structure structure, boolean skipKnown, CallbackInfoReturnable<StructureCheckResult> cir) {
        if (structure.type() == StructureType.OCEAN_MONUMENT && MonumentFloor.on(biomeSource)
                && !MonumentFloor.fits(pos.x, pos.z, biomeSource, randomState.sampler())) {
            cir.setReturnValue(StructureCheckResult.START_NOT_PRESENT);
        }
    }
}
