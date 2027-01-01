// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * A chunk read back while its save is still queued gets a copy of the queued data, not the data itself.
 *
 * <p>Minecraft 1.20.1 hands the reader the very tag waiting to be written, and the reader adds a field to it and takes
 * it out again while the disk thread may be writing that tag. The write then breaks off half way and leaves a cut-off
 * chunk on disk, which the next load cannot read and so generates again. Later versions copy the tag here; this does
 * the same. Measured: about once in a few tens of thousands of chunks when generating quickly.</p>
 */
@Mixin(IOWorker.class)
public abstract class IOWorkerLoadCopyMixin {

    @Inject(method = "loadAsync", at = @At("RETURN"), cancellable = true)
    private void fts_geology$copyQueued(ChunkPos pos,
                                        CallbackInfoReturnable<CompletableFuture<Optional<CompoundTag>>> cir) {
        cir.setReturnValue(cir.getReturnValue().thenApply(found -> found.map(CompoundTag::copy)));
    }
}
