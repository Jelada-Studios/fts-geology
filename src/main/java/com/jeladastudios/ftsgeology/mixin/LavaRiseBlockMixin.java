// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every block the client hears has changed, told to {@link LavaRise} before its section is built again (round 399), so
 * that a molten lava block written higher is drawn rising to it. Only a molten lava block, or one that was, does more
 * than one look at its block.
 */
@Mixin(LevelRenderer.class)
public abstract class LavaRiseBlockMixin {

    @Inject(method = "blockChanged", at = @At("HEAD"), require = 1)
    private void fts_geology$lavaRise(BlockGetter level, BlockPos pos, BlockState oldState, BlockState newState, int flags,
                                      CallbackInfo ci) {
        if (oldState == newState) return;
        if (!(newState.getBlock() instanceof com.jeladastudios.ftsgeology.block.MoltenLavaBlock)
                && !(oldState.getBlock() instanceof com.jeladastudios.ftsgeology.block.MoltenLavaBlock)) return;
        LavaRise.changed(pos, oldState, newState);
    }
}
