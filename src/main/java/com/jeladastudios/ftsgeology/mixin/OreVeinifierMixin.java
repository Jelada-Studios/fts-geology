// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.OreFilter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.OreVeinifier;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla's large ore veins of the noise (since 1.18: the long ribbons of iron in granite and of copper in tuff, with
 * their raw ore blocks) are not an ore feature: the noise chunk asks OreVeinifier's filler for every block it fills,
 * after the aquifer, and so they never meet {@code OreFeature.canPlaceOre} (OreFeatureMixin). They are on in the
 * overworld's noise settings and in the mod's own (geology and geology_tall).
 *
 * <p>An ore the pack has turned off ({@link OreFilter}, {@code disabledOres}) is taken out of them here: where the
 * filler would answer with a block that is turned off (the ore, or a raw ore block, which the filter counts as an ore of
 * its metal), it answers nothing, and the block is the next rule's, the chunk's own stone or deepslate. The vein's
 * granite or tuff stays, so the ribbon is still there, only barren.</p>
 *
 * <p>A filler is made once for each noise chunk, so the question whether anything is turned off is asked once a chunk,
 * not once a block; with nothing turned off (the default) the filler vanilla made is handed back as it is, and the
 * world is made exactly as before at no cost at all.</p>
 */
@Mixin(OreVeinifier.class)
public abstract class OreVeinifierMixin {

    @Inject(method = "create", at = @At("RETURN"), cancellable = true)
    private static void fts_geology$disabledOres(DensityFunction toggle, DensityFunction ridgeA, DensityFunction ridgeB,
                                                 PositionalRandomFactory random,
                                                 CallbackInfoReturnable<NoiseChunk.BlockStateFiller> cir) {
        if (!OreFilter.any()) return;
        NoiseChunk.BlockStateFiller vein = cir.getReturnValue();
        if (vein == null) return;
        cir.setReturnValue(context -> {
            BlockState s = vein.calculate(context);
            return s != null && OreFilter.disabled(s) ? null : s;
        });
    }
}
