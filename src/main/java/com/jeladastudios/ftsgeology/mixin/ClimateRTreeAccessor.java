// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The climate's biome tree's hint for the next search on a thread: the leaf the last one ended at. A search starts from
 * it and keeps it on a tie, so two biomes equally near a point came out by what that thread had asked before (see
 * {@code GeologyBiomeSource.forgetHint}). The tree's class is not public, so it is named.
 */
@Mixin(targets = "net.minecraft.world.level.biome.Climate$RTree")
public interface ClimateRTreeAccessor {

    @Accessor("lastResult")
    ThreadLocal<?> fts_geology$lastResult();
}
