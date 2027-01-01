// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A structure looked for on the server's thread -- a locator another mod runs, an explorer's map, an eye of ender --
 * reads the relief world's true ground, not the light tiles the server's thread reads otherwise (see
 * {@link ServerThreadGround}): each start is tried on the ground's height and biome.
 */
@Mixin(ChunkGenerator.class)
public abstract class StructureSearchExactMixin {

    @Inject(method = "findNearestMapStructure", at = @At("HEAD"))
    private void fts_geology$exactSearch(CallbackInfoReturnable<?> cir) {
        ServerThreadGround.enterExact();
    }

    @Inject(method = "findNearestMapStructure", at = @At("RETURN"))
    private void fts_geology$exactSearchDone(CallbackInfoReturnable<?> cir) {
        ServerThreadGround.exitExact();
    }
}
