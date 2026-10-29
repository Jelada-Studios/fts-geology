package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ParallelFeatures;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * The relief world's feature step off vanilla's one queue, when asked for: see {@link ParallelFeatures}. On 1.21 the
 * feature step is no longer a method of {@code ChunkStatus} but the static task {@code ChunkStatusTasks.generateFeatures}
 * a generation step runs; the queue waits on the future it returns as it did on 1.20's.
 */
@Mixin(ChunkStatusTasks.class)
public abstract class ChunkStatusFeaturesMixin {

    @Inject(method = "generateFeatures", at = @At("HEAD"), cancellable = true)
    private static void fts_geology$parallelFeatures(WorldGenContext context, ChunkStep step,
                                                    StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                    CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!ParallelFeatures.on(context.generator())) return;
        CompletableFuture<ChunkAccess> done = ParallelFeatures.run(context, step, cache, chunk);
        if (done != null) cir.setReturnValue(done);
    }
}
