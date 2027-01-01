// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import me.jellysquid.mods.sodium.client.world.WorldSlice;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The same as {@link RiverFlowRenderMixin} in Embeddium's own fluid renderer, which reads the flow in its
 * {@code render}. Only there when Embeddium is; without it the target does not exist and this is passed over.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.FluidRenderer", remap = false)
public abstract class EmbeddiumRiverFlowMixin {

    @ModifyVariable(method = "render", at = @At("LOAD"), ordinal = 0, require = 0, remap = false)
    private Vec3 fts_geology$riverFlow(Vec3 flow, WorldSlice world, FluidState fluid, BlockPos pos,
                                       BlockPos offset, ChunkBuildBuffers buffers) {
        if (fluid.getType() instanceof com.jeladastudios.ftsgeology.fluid.MoltenLavaFluid) {
            return flow.lengthSqr() == 0.0 ? fluid.getFlow(world, pos) : flow;
        }
        return fluid.getType() instanceof RiverWaterFluid
                ? (com.jeladastudios.ftsgeology.client.ShaderWater.packInUse() ? Vec3.ZERO : fluid.getFlow(world, pos)) : flow;
    }

    /** No face between a river's water and the sea's, as in {@link RiverFlowRenderMixin}: Embeddium asks it here. */
    @Inject(method = "isFluidOccluded", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void fts_geology$riverMeetsWater(net.minecraft.world.level.BlockAndTintGetter world, int x, int y, int z,
                                             net.minecraft.core.Direction dir, net.minecraft.world.level.material.Fluid fluid,
                                             org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        // The river's own faces, and a third mod's water against the river (plain water's are not drawn already).
        if (!(fluid instanceof RiverWaterFluid) && (fluid == net.minecraft.world.level.material.Fluids.WATER
                || fluid == net.minecraft.world.level.material.Fluids.FLOWING_WATER || !fluid.is(net.minecraft.tags.FluidTags.WATER))) return;
        FluidState next = world.getFluidState(new BlockPos(x + dir.getStepX(), y + dir.getStepY(), z + dir.getStepZ()));
        if (RiverWaterFluid.seamless(fluid, next.getType())) cir.setReturnValue(true);
    }

    /**
     * A river block's water as high as a registered hook says it stands, and the sea's on the seam with it as high as
     * the river's, in Embeddium's corner heights.
     */
    @Inject(method = "fluidHeight", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void fts_geology$riverSurface(net.minecraft.world.level.BlockAndTintGetter world, net.minecraft.world.level.material.Fluid fluid,
                                          BlockPos pos, net.minecraft.core.Direction direction,
                                          org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
        FluidState state = world.getFluidState(pos);
        float seam = RiverWaterFluid.seamHeight(world, fluid, pos, state);
        if (!Float.isNaN(seam)) {
            cir.setReturnValue(seam);
            return;
        }
        if (!(state.getType() instanceof RiverWaterFluid) || !fluid.isSame(state.getType())) return;
        float h = com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.surface(world, pos, state);
        if (!Float.isNaN(h)) cir.setReturnValue(h);
    }
}
