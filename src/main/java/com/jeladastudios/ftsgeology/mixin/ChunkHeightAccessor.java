// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The world a half-made chunk is read into. Such a chunk has no level of its own, and the event of its loading carries
 * none, but it was given its world as the thing that tells its height.
 */
@Mixin(ChunkAccess.class)
public interface ChunkHeightAccessor {

    @Accessor("levelHeightAccessor")
    LevelHeightAccessor fts_geology$heights();
}
