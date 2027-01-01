// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.client.ShaderWater;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Keeps a smoke pass of ours from being drawn before the sea is (round 409).
 *
 * <p>The game draws the water first and the particles after it. Oculus draws the opaque particles before the water and
 * the rest after, but counts every pass that is not one of the game's own as both: ours were drawn twice. The first
 * time they wrote their depth where no water was yet, and the water behind them was then left out: each puff of steam
 * over the sea was a window down to a dry sea floor. The first of the two is thrown away here. Under a shader pack the
 * order is the pack's own and nothing is touched.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
final class BeforeWater {

    private BeforeWater() {}

    /** Whether this frame's water is drawn; and whether the game was ever seen to say so: it is trusted only then. */
    private static boolean drawn, told;

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) drawn = told = true;
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) drawn = false;
    }

    /** Whether the pass now begun comes too early and is to be drawn again after the water. */
    static boolean early() {
        return told && !drawn && !ShaderWater.packInUse();
    }

    /** Ends the game's translucent particle pass: drawn, or thrown away where it was {@code early}. */
    static void end(Tesselator tesselator, boolean early) {
        if (!early) {
            ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.end(tesselator);
            return;
        }
        BufferBuilder.RenderedBuffer none = tesselator.getBuilder().endOrDiscardIfEmpty();
        if (none != null) none.release();
    }

    /** The buffer a soft pass is drawn from, twice; made at the first (render thread only). */
    private static VertexBuffer twice;

    /**
     * Ends the pass as {@link #end} does, but its puffs veil one another instead of cutting holes: drawn with their depth
     * written, unsorted as they are, a thin near puff left out all that lay behind it and the bare sky showed through a
     * jet in its outline. So the colours go down first without depth, and the depth alone after them, which the game's
     * clouds need to stay behind.
     */
    static void endSoft(Tesselator tesselator, boolean early) {
        if (early || ShaderWater.packInUse()) {
            end(tesselator, early);
            return;
        }
        BufferBuilder.RenderedBuffer all = tesselator.getBuilder().endOrDiscardIfEmpty();
        if (all == null) return;
        if (twice == null) twice = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        twice.bind();
        twice.upload(all);
        try {
            RenderSystem.depthMask(false);
            twice.drawWithShader(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(false, false, false, false);
            twice.drawWithShader(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(true, true, true, true);
            VertexBuffer.unbind();
        }
    }
}
