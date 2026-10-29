package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.levelgen.SurfaceRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The context a surface rule's lazy condition reads (vanilla's steep test, {@link SurfaceSteepMixin}). */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$LazyCondition")
public interface SurfaceLazyConditionAccessor {

    @Accessor("context")
    SurfaceRules.Context fts_geology$context();
}
