// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.volcano.AshCast;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

/**
 * Draws an {@link AshCast}: a body of the kind it was, made on the client from its look and posed as it fell (a
 * creature's dying pose, all the way down), drawn by that kind's own renderer with every texture it asks for swapped for
 * the volcanic ash's grain in a pale grey and no hurt flush. Its outer layers (a villager's clothes, a player's jacket)
 * come out as a thicker coat of ash. No new texture: the ash block's own.
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = net.minecraftforge.api.distmarker.Dist.CLIENT)
public class AshCastRenderer extends EntityRenderer<AshCast> {

    private static final ResourceLocation ASH = new ResourceLocation(GeysersMod.MODID, "textures/block/volcanic_ash.png");

    public AshCastRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.4f;
    }

    @Override
    public ResourceLocation getTextureLocation(AshCast cast) {
        return ASH;
    }

    /** The body a cast draws, made once from its kind and look; null if that kind cannot be made here. */
    private static Entity body(AshCast cast) {
        if (cast.clientBody instanceof Entity e) return e;
        if (cast.clientBody != null || !(cast.level() instanceof ClientLevel level)) return null;
        Entity made = null;
        try {
            if ("minecraft:player".equals(cast.kind())) {
                String name = cast.lookTag().getString("Name");
                made = new RemotePlayer(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)), name.isEmpty() ? "ash" : name));
            } else {
                EntityType<?> type = EntityType.byString(cast.kind()).orElse(null);
                if (type != null) {
                    made = type.create(level);
                    if (made != null) made.load(cast.lookTag());
                }
            }
        } catch (RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.debug("ash cast of {} not drawn: {}", cast.kind(), e.toString());
            made = null;
        }
        if (made instanceof LivingEntity le) {
            // Fallen all the way over, as a creature that has died lies; the renderer turns it on its side for that.
            le.deathTime = 20;
            le.hurtTime = 0;
        }
        // A body that could not be made is not tried again every frame.
        cast.clientBody = made != null ? made : Boolean.FALSE;
        return made;
    }

    @Override
    public void render(AshCast cast, float yaw, float partialTicks, PoseStack pose, MultiBufferSource buffers, int light) {
        Entity body = body(cast);
        if (body == null) return;
        float turn = cast.getYRot();
        body.setPos(cast.getX(), cast.getY(), cast.getZ());
        body.setYRot(turn);
        body.yRotO = turn;
        body.setXRot(0);
        body.xRotO = 0;
        if (body instanceof LivingEntity le) {
            le.yBodyRot = le.yBodyRotO = turn;
            le.yHeadRot = le.yHeadRotO = turn;
            le.deathTime = 20;
        }
        @SuppressWarnings("unchecked")
        EntityRenderer<Entity> drawer = (EntityRenderer<Entity>) entityRenderDispatcher.getRenderer(body);
        if (drawer == null) return;
        VertexConsumer ash = buffers.getBuffer(RenderType.entityCutoutNoCull(ASH));
        // Ash has no shine: an enchantment's glint, drawn over the same faces again, is left out. Each kind of layer is
        // asked about once, not by its name on every call.
        Ashen into = new Ashen(ash);
        MultiBufferSource ashen = type -> GLINT.computeIfAbsent(type, t -> t.toString().contains("glint")) ? NONE : into;
        // Drawn on a stack of its own, a copy of where the cast stands: a body that fails part way leaves the game's own
        // stack as it was, and is not drawn again.
        PoseStack own = new PoseStack();
        own.last().pose().set(pose.last().pose());
        own.last().normal().set(pose.last().normal());
        drawing = body;
        try {
            drawer.render(body, turn, 1.0f, own, ashen, light);
        } catch (RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("ash cast of {} not drawn: {}", cast.kind(), e.toString());
            cast.clientBody = Boolean.FALSE;
        } finally {
            drawing = null;
        }
    }

    /** Which kinds of layer are an enchantment's glint, by the layer itself. */
    private static final java.util.Map<RenderType, Boolean> GLINT = new java.util.IdentityHashMap<>();

    /** The body being drawn now, whose name tag (a player's) is not drawn over the cast. */
    private static Entity drawing;

    /** A cast's body has no name over it: a dead player's would come out as a slab of ash. */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void noName(net.minecraftforge.client.event.RenderNameTagEvent event) {
        if (drawing != null && event.getEntity() == drawing) event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
    }

    /** Takes what is drawn into it and draws nothing. */
    private static final VertexConsumer NONE = new VertexConsumer() {
        public VertexConsumer vertex(double x, double y, double z) { return this; }
        public VertexConsumer color(int r, int g, int b, int a) { return this; }
        public VertexConsumer uv(float u, float v) { return this; }
        public VertexConsumer overlayCoords(int u, int v) { return this; }
        public VertexConsumer uv2(int u, int v) { return this; }
        public VertexConsumer normal(float x, float y, float z) { return this; }
        public void endVertex() {}
        public void defaultColor(int r, int g, int b, int a) {}
        public void unsetDefaultColor() {}
    };

    @Override
    protected boolean shouldShowName(AshCast cast) {
        return false;
    }

    /**
     * Every vertex in the ash's pale grey, with no hurt flush, whole: a layer that writes only some of a vertex's
     * parts (an armour glint, a texture-only quad) gets the rest filled in, for the ash's buffer wants all of them.
     */
    private static final class Ashen implements VertexConsumer {
        // A shade paler than the ash it lies on, as the casts of Pompeii stand out pale on the grey ground.
        private static final float R = 232 / 255f, G = 232 / 255f, B = 230 / 255f;
        private static final int BRIGHT = 0xF000F0;
        private final VertexConsumer to;
        private float x, y, z, u, v, nx, ny = 1, nz;
        private int light = BRIGHT;

        Ashen(VertexConsumer to) {
            this.to = to;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            this.x = (float) x;
            this.y = (float) y;
            this.z = (float) z;
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            this.u = u;
            this.v = v;
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            this.light = u | v << 16;
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            this.nx = x;
            this.ny = y;
            this.nz = z;
            return this;
        }

        @Override
        public void endVertex() {
            to.vertex(x, y, z, R, G, B, 1f, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
            light = BRIGHT;
            nx = 0;
            ny = 1;
            nz = 0;
        }

        @Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v,
                           int overlay, int light, float nx, float ny, float nz) {
            to.vertex(x, y, z, R, G, B, 1f, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }
}
