// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.BlendMode;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.jeladastudios.ftsgeology.client.ShaderWater;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The spray of a river's fall: the mist that hangs at its foot, and the fine drops that leave its lip.
 *
 * <p>Drawn with the campfire's smoke whitened, as the lava's steam is ({@link LavaSteamParticle}), but each puff is thin
 * and opens as it goes: a mist is many of them seen through one another. A puff is thrown out from the fall by the air it
 * brings down, slows, hangs, and goes off on the wind little by little ({@link FallMistRules}). It never meets the
 * blocks: every few ticks it looks where it is, takes the light there, and in rock it fades out.</p>
 */
public final class FallMistParticle extends TextureSheetParticle {

    /**
     * The game's translucent pass with the smoke made white. The game's particle shader throws away whatever is under a
     * tenth solid, and a mist of puffs that solid was a heap of balls which came and went at a jump. So with no shader
     * pack a puff's thinness is in its colour and not in its alpha: the pass lays it over the picture by its colour
     * (what is behind keeps one less the colour), which for white is the same as thin white laid over it, and in the dark
     * is less mist instead of a dark one. No depth is written then: the river's foam is drawn after the particles and
     * would be cut out behind every puff.
     *
     * <p>Under a shader pack the pass draws nothing: one pack all but lost the thin puffs, another drew each as a solid
     * white or black one. They are gathered instead and laid over the pack's finished picture ({@link #late}).</p>
     */
    private static final ParticleRenderType PASS = new ParticleRenderType() {
        private final float[] found = new float[4];
        private boolean early;

        @Override
        public void begin(BufferBuilder builder, TextureManager textures) {
            early = BeforeWater.early();
            ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.begin(builder, textures);
            pack = ShaderWater.packInUse();
            RenderSystem.depthMask(false);
            // The shader sets the blending it names only where another was set last: it is told so first, and then
            // finds nothing to change.
            PARTICLES.apply();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR);
            // The air's fog mixes its own colour in, which here would be more mist: reckoned puff by puff instead.
            start = RenderSystem.getShaderFogStart();
            end = RenderSystem.getShaderFogEnd();
            RenderSystem.setShaderFogStart(Float.MAX_VALUE / 4);
            RenderSystem.setShaderFogEnd(Float.MAX_VALUE / 2);
            System.arraycopy(RenderSystem.getShaderColor(), 0, found, 0, 4);
            RenderSystem.setShaderColor(found[0] * SteamBillow.WHITEN_RED, found[1] * SteamBillow.WHITEN_GREEN,
                    found[2] * SteamBillow.WHITEN_BLUE, found[3]);
        }

        @Override
        public void end(Tesselator tesselator) {
            BeforeWater.end(tesselator, early);
            RenderSystem.setShaderFogStart(start);
            RenderSystem.setShaderFogEnd(end);
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(true);
            RenderSystem.setShaderColor(found[0], found[1], found[2], found[3]);
        }

        @Override
        public String toString() {
            return "FTS_GEOLOGY_FALL_MIST";
        }
    };

    /** The blending the game's particle shader names for itself. */
    private static final BlendMode PARTICLES = new BlendMode(770, 771, 32774);
    /** Whether a shader pack draws the world the pass is in, and the air's fog as the pass found it. */
    private static boolean pack;
    private static float start, end;

    /** The puffs and drops in this frame's view under a shader pack, and the frame's count: a pack's passes may ask twice. */
    private static final List<FallMistParticle> LATE = new ArrayList<>();
    private static int frame;
    private int gathered = -1;

    /** The puffs and drops in view this frame, where a shader pack is in use: to be drawn after its picture is done. */
    public static List<FallMistParticle> late() {
        return LATE;
    }

    /** This frame's are drawn, or are not going to be. */
    public static void lateDone() {
        LATE.clear();
        frame++;
    }

    /** What {@link #late} is drawn from: where it was a tick ago and is, how big, how solid, and the light it stands in. */
    public double at(int axis, boolean before) {
        return axis == 0 ? before ? xo : x : axis == 1 ? before ? yo : y : before ? zo : z;
    }

    public float halfWidth() {
        return quadSize;
    }

    public float solid(Vec3 eye) {
        return this.alpha * (drop ? 1.0f : FallMistRules.eye(Math.sqrt(eye.distanceToSqr(this.x, this.y, this.z))));
    }

    /** One of {@code of} looks, always the same for a puff. */
    public int look(int of) {
        return Math.floorMod((int) (phase * 1000), of);
    }

    /** The sky's light where it is, 0 to 1. */
    public float sky() {
        return LightTexture.sky(light) / 15.0f;
    }

    /** Puffs and drops alive, for the caps (render thread only). */
    private static final SteamCount PUFFS = new SteamCount(), DROPS = new SteamCount();

    public static int puffs(ClientLevel level) {
        return PUFFS.live(level.getGameTime());
    }

    public static int drops(ClientLevel level) {
        return DROPS.live(level.getGameTime());
    }

    /** Ticks between two looks at where a puff is. */
    private static final int LOOK = 6;
    /** What a drop falls faster by each tick, and what it keeps of its speed: fine drops, which the air soon holds. */
    private static final double DROP_PULL = 0.03, DROP_KEEPS = 0.95;

    private final boolean drop;
    private final float size;
    /** Where the puff goes of its own accord, so that a mist spreads and does not march. */
    private final double outX, outZ, phase;
    private final int lookAt;
    private int light;
    /** What is left of a puff that has gone into rock, 1 while it has not. */
    private float left = 1.0f;
    private boolean inRock;

    private FallMistParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life,
                             boolean drop, SpriteSet sprites) {
        super(level, x, y, z);
        this.drop = drop;
        this.size = size;
        this.quadSize = size;
        this.lifetime = life;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.hasPhysics = false;
        // What the camera's view is tested against: as big as the puff gets, or it goes out at the screen's edge.
        this.setSize(size * 4, size * 4);
        this.setPos(x, y, z);
        this.xo = x;
        this.yo = y;
        this.zo = z;
        this.pickSprite(sprites);
        this.roll = this.oRoll = (float) (this.random.nextInt(4) * Math.PI / 2);
        double a = this.random.nextDouble() * 2 * Math.PI, out = 0.022 * Math.sqrt(this.random.nextDouble());
        this.outX = Math.cos(a) * out;
        this.outZ = Math.sin(a) * out;
        this.phase = this.random.nextDouble() * 2 * Math.PI;
        this.lookAt = this.random.nextInt(LOOK);
        this.alpha = drop ? 0.65f : 0.0f;
        this.light = LevelRenderer.getLightColor(level, BlockPos.containing(x, y, z));
        (drop ? DROPS : PUFFS).add(level.getGameTime(), life);
    }

    /** A puff of mist off a fall {@code height} blocks high, thrown out from it at a speed. */
    public static void puff(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, int height) {
        SpriteSet sprites = LavaSteamParticle.sheet;
        if (sprites == null) return;
        Minecraft.getInstance().particleEngine.add(new FallMistParticle(level, x, y, z, vx, vy, vz,
                FallMistRules.size(height, level.random.nextFloat()),
                FallMistRules.LIFE_LEAST + level.random.nextInt(FallMistRules.LIFE_MORE), false, sprites));
    }

    /** A fine drop off a fall's lip, which has {@code life} ticks to fall. */
    public static void drop(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, int life) {
        SpriteSet sprites = LavaSteamParticle.sheet;
        if (sprites == null) return;
        Minecraft.getInstance().particleEngine.add(new FallMistParticle(level, x, y, z, vx, vy, vz,
                0.035f + 0.035f * level.random.nextFloat(), life, true, sprites));
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        this.oRoll = this.roll;
        if (this.age++ >= this.lifetime) {
            this.remove();
            return;
        }
        double windX = LocalWeather.windX() / 20.0, windZ = LocalWeather.windZ() / 20.0;
        if (drop) {
            this.yd = (this.yd - DROP_PULL) * DROP_KEEPS;
            this.xd += (windX * 0.4 - this.xd) * 0.03;
            this.zd += (windZ * 0.4 - this.zd) * 0.03;
            this.alpha = 0.65f * Math.min(1.0f, (this.lifetime - this.age) / 6.0f);
        } else {
            // Thrown out by the fall, then held by the air, which hands it over to the wind.
            double share = FallMistRules.wind(this.age), sway = 0.006 * Math.sin(this.age * 0.06 + phase);
            this.xd += (windX * share + outX + sway - this.xd) * 0.05;
            this.zd += (windZ * share + outZ - sway - this.zd) * 0.05;
            this.yd += (0.006 + 0.012 * share - this.yd) * 0.05;
            this.quadSize = size * FallMistRules.swell(this.age / (float) this.lifetime);
            if (inRock) left = Math.max(0.0f, left - 0.08f);
            this.alpha = FallMistRules.alpha(this.age, this.lifetime) * left;
            if (left <= 0) {
                this.remove();
                return;
            }
        }
        this.setPos(this.x + this.xd, this.y + this.yd, this.z + this.zd);
        if (this.age % LOOK == lookAt) look();
    }

    /** Takes the light of the block it is in; in rock, or a drop in water, it has none of its own and goes. */
    private void look() {
        BlockPos at = BlockPos.containing(this.x, this.y, this.z);
        BlockState s = this.level.getBlockState(at);
        inRock = s.canOcclude() && s.isCollisionShapeFullBlock(this.level, at);
        if (drop && (inRock || !s.getFluidState().isEmpty())) {
            // In the curtain it only passes on; in the pool under it, it is water again.
            if (inRock || s.getFluidState().isSource()) this.remove();
        } else if (!inRock) {
            light = LevelRenderer.getLightColor(this.level, at);
        }
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partial) {
        if (pack) {
            if (gathered != frame) LATE.add(this);
            gathered = frame;
            return;
        }
        Vec3 eye = camera.getPosition();
        float solid = solid(eye) * FallMistRules.fog(Math.sqrt(eye.distanceToSqr(this.x, this.y, this.z)), start, end);
        if (solid < 0.003f) return;
        float own = this.alpha;
        this.rCol = 0.97f * solid;
        this.gCol = this.bCol = solid;
        this.alpha = 1.0f;
        super.render(buffer, camera, partial);
        this.alpha = own;
    }

    /** The light it last found in the open: read afresh every frame it cost more, and was black in a wall. */
    @Override
    protected int getLightColor(float partialTick) {
        return light;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return PASS;
    }
}
