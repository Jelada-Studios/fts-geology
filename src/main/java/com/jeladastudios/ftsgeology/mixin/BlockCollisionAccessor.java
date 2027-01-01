// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Whether a block has a collision box at all, for SlabPlantOffsetMixin: a plant is only said to have an offset when it
 * has none, as the game refuses a block with both a collision box and an offset (unless its shape is dynamic).
 */
@Mixin(BlockBehaviour.class)
public interface BlockCollisionAccessor {

    @Accessor("hasCollision")
    boolean fts_geology$hasCollision();
}
