// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ParallelFeatures;
import com.mojang.datafixers.util.Either;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/** The relief world's feature step off vanilla's one queue, when asked for: see {@link ParallelFeatures}. */
@Mixin(ChunkStatus.class)
public abstract class ChunkStatusFeaturesMixin {

    @Inject(method = "generate", at = @At("HEAD"), cancellable = true)
    private void fts_geology$parallelFeatures(Executor executor, ServerLevel level, ChunkGenerator generator,
                                             StructureTemplateManager templates, ThreadedLevelLightEngine light,
                                             Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> full,
                                             List<ChunkAccess> neighbours,
                                             CallbackInfoReturnable<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> cir) {
        if ((Object) this != ChunkStatus.FEATURES || !ParallelFeatures.on(generator)) return;
        CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> done =
                ParallelFeatures.run(level, generator, light, neighbours);
        if (done != null) cir.setReturnValue(done);
    }
}
