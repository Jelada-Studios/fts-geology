package com.jeladastudios.ftsgeology.client.particle;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.function.BooleanSupplier;

/**
 * The three geothermal particles, and the behaviour that is the whole reason they exist.
 *
 * <p>A particle is mostly its motion. The sprites here are soft blobs and could stand in for each
 * other; what makes one read as pressurised water and another as thick mud is entirely how it moves
 * and how it dies, which is what each class below is.</p>
 */
public final class GeothermalParticles {

    private GeothermalParticles() {}

    /**
     * Water thrown up under pressure.
     *
     * <p>Fires upward fast and is then dragged down hard, so it decelerates as it climbs and turns
     * over at the top - which is what makes it read as something <i>thrown</i> rather than something
     * rising. It also swells as it slows: a jet of water shears into fog as it loses speed, so the
     * particle grows while it fades.</p>
     */
    public static class Mist extends TextureSheetParticle {
        private final float baseSize;

        Mist(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
             SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.92f;
            this.gravity = 0.06f;                 // enough to arch it over, not enough to rain
            this.lifetime = 26 + this.random.nextInt(18);
            this.baseSize = 0.7f + this.random.nextFloat() * 0.6f;
            this.quadSize = this.baseSize;
            this.setSprite(sprites.get(0, 24));
            this.rCol = this.gCol = this.bCol = 1.0f;
        }

        @Override
        public void tick() {
            super.tick();
            float t = this.age / (float) this.lifetime;
            // Spreads as it slows, and thins out at the same time, so the top of the column is a
            // cloud rather than a row of droplets.
            this.quadSize = this.baseSize * (1.0f + t * 2.2f);
            this.alpha = 1.0f - t * t;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /**
     * A gobbet of mud out of a mud pot.
     *
     * <p>Heavy and short-lived: it goes up slowly, comes down quickly, and is finished. Mud pots
     * are not fountains - they are a thick paste being pushed up by gas, so the motion has to look
     * reluctant.</p>
     */
    public static class MudBlob extends TextureSheetParticle {
        MudBlob(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.86f;
            this.gravity = 1.1f;                  // heavier than water, and it shows
            this.lifetime = 12 + this.random.nextInt(10);
            this.quadSize = 0.5f + this.random.nextFloat() * 0.5f;
            this.hasPhysics = true;               // it lands and stops, rather than sinking away
            this.setSpriteFromAge(sprites);
            this.rCol = this.gCol = this.bCol = 1.0f;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
        }
    }

    /**
     * Sulfurous vapour.
     *
     * <p>The one that must NOT rise. Sulfur dioxide is heavier than air, which is why it pools in
     * hollows and why volcanic gas is dangerous in low ground - so this drifts sideways, sags very
     * slightly, and lasts a long time so a field of vents builds up a layer rather than producing
     * separate puffs.</p>
     */
    public static class SulfurHaze extends TextureSheetParticle {
        SulfurHaze(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                   SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.97f;
            this.gravity = -0.002f;               // very slightly downward: it sinks, it does not rise
            this.lifetime = 70 + this.random.nextInt(60);
            this.quadSize = 1.1f + this.random.nextFloat() * 0.9f;
            this.setSpriteFromAge(sprites);
            this.rCol = this.gCol = this.bCol = 1.0f;
            this.alpha = 0.0f;
        }

        @Override
        public void tick() {
            super.tick();
            // Fades in as well as out, so a vent does not pop haze into existence.
            float t = this.age / (float) this.lifetime;
            this.alpha = (t < 0.2f ? t / 0.2f : 1.0f - (t - 0.2f) / 0.8f) * 0.55f;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** The mist's sprites, for the geyser columns the client builds itself (see {@link Column}). */
    private static volatile SpriteSet mistSprites;

    /** Whether the sprites are there to draw a column with: not before the particle providers are registered. */
    public static boolean columnsReady() {
        return mistSprites != null;
    }

    /** Whether the steam turned depth writing off this frame; 1.21's render types have no end to turn it back on in. */
    private static boolean maskOff;

    /** Turns particle depth writing back on once the particles are drawn (called after the particle stage). */
    public static void restoreDepth() {
        if (!maskOff) return;
        maskOff = false;
        RenderSystem.depthMask(true);
    }

    /** Draw soft edges without writing particle depth. Keep the terrain depth test and restore the shared state. */
    private static final ParticleRenderType STEAM = new ParticleRenderType() {
        @Override
        public BufferBuilder begin(Tesselator tesselator, TextureManager textures) {
            BufferBuilder builder = VolcanicParticles.OVER_FOG.begin(tesselator, textures);
            RenderSystem.depthMask(false);
            maskOff = true;
            return builder;
        }

        @Override
        public String toString() {
            return "FTS_GEOLOGY_GEYSER_STEAM";
        }
    };

    /**
     * A puff moves fast at the mouth and slows as it reaches the height the geyser reports. The
     * wind has more hold higher up. Four frames break up the same shape as it ages.
     */
    public record Tail(double vx, double vz, BooleanSupplier claim) {}

    public static final class Column extends TextureSheetParticle {
        private static final Vector3f RIGHT = new Vector3f(), UP = new Vector3f();
        private final double startX, startY, startZ, height, driftX, driftZ, windX, windZ;
        private final float size, wobble;
        private final int variant, light;
        private final boolean vanillaPass, shaderLighting;
        private final Tail tail;
        private long expiresAt;
        private boolean trailing;
        private float tailSize, tailGrowth;

        public Column(ClientLevel level, double x, double y, double z, double height,
                      double driftX, double driftZ, double windX, double windZ, float size, int life, int light,
                      boolean vanillaPass, boolean shaderLighting, Tail tail) {
            super(level, x, y, z);
            this.startX = x;
            this.startY = y;
            this.startZ = z;
            this.height = height;
            this.driftX = driftX;
            this.driftZ = driftZ;
            this.windX = windX;
            this.windZ = windZ;
            this.size = size;
            this.wobble = random.nextFloat() * Mth.TWO_PI;
            this.variant = random.nextInt(6);
            this.light = light;
            this.vanillaPass = vanillaPass;
            this.shaderLighting = shaderLighting;
            this.tail = tail;
            this.lifetime = life;
            this.expiresAt = level.getGameTime() + life + 2;
            this.hasPhysics = false;
            updateAppearance(0);
        }

        /** The engine can clear its queues on resource reload without ticking their particles again. */
        public boolean expired(long now) {
            if (now >= expiresAt) remove();
            return !isAlive();
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age >= lifetime) {
                if (trailing || tail == null || !tail.claim().getAsBoolean()) {
                    remove();
                    return;
                }
                // The last column frame hands off in place. This still occupies one budget slot.
                trailing = true;
                age = 0;
                lifetime = 60 + random.nextInt(61);
                expiresAt = level.getGameTime() + lifetime + 2;
                tailSize = quadSize;
                tailGrowth = 1.3f + random.nextFloat() * 0.5f;
            }
            float t = ++age / (float) lifetime;
            if (trailing) {
                setPos(x + tail.vx(), y + 0.02, z + tail.vz());
                updateAppearance(t);
                return;
            }
            double rise = t * (2.0 - t);
            // Leave the lower third upright. Wind bends only the part exposed above it.
            double lean = Math.max(0, (rise - 1.0 / 3.0) * 1.5);
            lean *= lean;
            double eddy = t * 0.22;
            setPos(startX + driftX * rise + windX * lean + Mth.sin(wobble + t * 7) * eddy,
                    startY + height * rise,
                    startZ + driftZ * rise + windZ * lean + Mth.cos(wobble + t * 7) * eddy);
            updateAppearance(t);
        }

        private void updateAppearance(float t) {
            float endSize = Math.max(0.5f, 0.59f * size);
            quadSize = t < 0.75f ? Mth.lerp(t / 0.75f, 0.18f, 0.83f) * size
                    : Mth.lerp((t - 0.75f) * 4, 0.83f * size, endSize);
            if (trailing) {
                quadSize = t < 0.7f ? Mth.lerp(t / 0.7f, tailSize, tailSize * tailGrowth)
                        : Mth.lerp((t - 0.7f) / 0.3f, tailSize * tailGrowth, tailSize * 0.5f);
            }
            float ageShade = trailing ? 0.7f + t * 0.3f : t;
            rCol = gCol = bCol = 1.0f - (shaderLighting ? 0.08f : 0.21f) * ageShade;
            alpha = Math.max(0.5f, shaderLighting ? 1.0f - 0.16f * ageShade : 0.95f - 0.45f * ageShade);
            int frame = trailing ? Math.min(3, 1 + (int) (t * 3)) : Math.min(3, (int) (t * 4));
            setSprite(mistSprites.get(1 + variant * 4 + frame, 24));
        }

        /** The lower edge of each puff is a little darker than its top. */
        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            if (!isAlive()) return;
            Vec3 eye = camera.getPosition();
            float px = (float) (Mth.lerp(partial, xo, x) - eye.x);
            float py = (float) (Mth.lerp(partial, yo, y) - eye.y);
            float pz = (float) (Mth.lerp(partial, zo, z) - eye.z);
            float radius = getQuadSize(partial);
            camera.rotation().transform(RIGHT.set(radius, 0, 0));
            camera.rotation().transform(UP.set(0, radius, 0));
            vertex(buffer, px, py, pz, -1, -1, getU1(), getV1(), light);
            vertex(buffer, px, py, pz, -1, 1, getU1(), getV0(), light);
            vertex(buffer, px, py, pz, 1, 1, getU0(), getV0(), light);
            vertex(buffer, px, py, pz, 1, -1, getU0(), getV1(), light);
        }

        private void vertex(VertexConsumer buffer, float x, float y, float z, int across, int up,
                            float u, float v, int light) {
            float shade = rCol * (up < 0 ? (shaderLighting ? 0.96f : 0.84f) : 1.0f);
            buffer.addVertex(x + across * RIGHT.x + up * UP.x, y + across * RIGHT.y + up * UP.y,
                            z + across * RIGHT.z + up * UP.z)
                    .setUv(u, v).setColor(shade, shade, shade, alpha).setLight(light);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return vanillaPass ? ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT : STEAM;
        }
    }

    /**
     * A puff of a volcanic bomb's trail (the caldera preview), or the glowing bomb itself. Left in the air where the bomb
     * passed: it starts hot, an orange glow lit by itself, cools within a moment to dark grey-brown smoke, swells and
     * thins away. Drawn over the fog like the geyser columns, so a trail kilometres off still shows.
     */
    public static final class TrailPuff extends TextureSheetParticle {
        private static final int OPEN_SKY = net.minecraft.client.renderer.LightTexture.pack(0, 15);
        private final float from, to, hot;
        private final int variant;

        /**
         * @param from size when left, blocks
         * @param to   size when gone
         * @param hot  share of its life it glows; 1 for the bomb itself
         */
        public TrailPuff(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                         float from, float to, int life, float hot) {
            super(level, x, y, z);
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.friction = 0.92f;
            this.gravity = 0.0f;
            this.hasPhysics = false;
            this.from = from;
            this.to = to;
            this.hot = hot;
            this.lifetime = life;
            this.variant = random.nextInt(6);
            appear(0);
        }

        /** Whether its sprites are there: not before the particle providers are registered. */
        public static boolean ready() {
            return mistSprites != null;
        }

        @Override
        public void tick() {
            super.tick();
            if (isAlive()) appear(age / (float) lifetime);
        }

        private void appear(float t) {
            quadSize = Mth.lerp((float) Math.sqrt(t), from, to);
            // Hot for its first moments: bright orange, cooling through dull red into smoke.
            float glow = hot >= 1 ? 1 : Math.max(0, 1 - t / Math.max(0.001f, hot));
            float smokeR = 0.46f, smokeG = 0.43f, smokeB = 0.40f;
            rCol = Mth.lerp(glow, smokeR, 1.0f);
            gCol = Mth.lerp(glow * glow, smokeG, 0.62f);
            bCol = Mth.lerp(glow * glow, smokeB, 0.22f);
            alpha = hot >= 1 ? 1.0f : 0.62f * (t < 0.45f ? 1 : 1 - (t - 0.45f) / 0.55f);
            setSprite(mistSprites.get(1 + variant * 4 + Math.min(3, (int) (t * 4)), 24));
        }

        @Override
        protected int getLightColor(float partial) {
            return hot >= 1 || age < lifetime * hot ? net.minecraft.client.renderer.LightTexture.FULL_BRIGHT : OPEN_SKY;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return STEAM;
        }
    }

    // === Providers ==========================================================

    public record MistProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        public MistProvider {
            mistSprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new Mist(level, x, y, z, vx, vy, vz, sprites);
        }
    }

    public record MudProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new MudBlob(level, x, y, z, vx, vy, vz, sprites);
        }
    }

    public record HazeProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new SulfurHaze(level, x, y, z, vx, vy, vz, sprites);
        }
    }
}
