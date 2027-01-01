// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.registry.RockOreBlocks;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * GregTech Modern's veins in the mod's rocks. A vein's ore goes where a block passes its layer's rule (the rocks are in
 * the stone ore replaceables) and has an ore prefix, looked up by exact state among GregTech's own stones; the rocks have
 * none, so a vein left them bare. The lookup is asked about stone instead, so the ore is GregTech's stone ore. Only its
 * vein generators call this method. No compile dependency; nothing happens without GregTech, or if the method is gone.
 */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.api.data.chemical.ChemicalHelper", remap = false)
public abstract class GregTechRockHostMixin {

    @ModifyVariable(method = "getOrePrefix", at = @At("HEAD"), argsOnly = true, require = 0)
    private static BlockState fts_geology$rockAsStone(BlockState state) {
        return RockOreBlocks.holdsOres(state) ? Blocks.STONE.defaultBlockState() : state;
    }
}
