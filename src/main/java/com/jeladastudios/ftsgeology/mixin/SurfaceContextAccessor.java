package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.levelgen.SurfaceRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The column a surface pass is at (vanilla's steep test, {@link SurfaceSteepMixin}). */
@Mixin(SurfaceRules.Context.class)
public interface SurfaceContextAccessor {

    @Accessor("blockX")
    int fts_geology$blockX();

    @Accessor("blockZ")
    int fts_geology$blockZ();
}
