// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/**
 * A structure template's palette keeps the blocks of each kind it holds in a plain map, filled as it is asked. Vanilla
 * places the features of one chunk at a time; the relief world's parallel feature step (ParallelFeatures) places a
 * village's pieces in several chunks at once, and two of them asking one palette at the same moment threw a
 * ConcurrentModificationException out of the feature step and stopped the server (round 180, a golden run). The same
 * map, safe to fill from two threads.
 */
@Mixin(StructureTemplate.Palette.class)
public abstract class StructurePaletteMixin {

    @Shadow @Final @Mutable
    private Map<Block, List<StructureTemplate.StructureBlockInfo>> cache;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void fts_geology$sharedCache(List<StructureTemplate.StructureBlockInfo> blocks, CallbackInfo ci) {
        this.cache = new java.util.concurrent.ConcurrentHashMap<>();
    }
}
