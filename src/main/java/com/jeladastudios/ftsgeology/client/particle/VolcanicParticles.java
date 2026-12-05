package com.jeladastudios.ftsgeology.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * The volcano's own smoke and ash.
 *
 * <p>Vanilla's campfire smoke is a pale grey column that rises steadily and politely, which is what
 * a campfire does. An eruption column is black at the throat, lit from underneath by the lava it is
 * coming out of, swelling as it climbs, and pale only far up where the ash is fine. None of that is
 * a colour or a speed vanilla's particle has, so these carry it.</p>
 */
public final class VolcanicParticles {

    private VolcanicParticles() {}

    /**
     * Light for what hangs in the open air, whatever the chunk under it holds: full sky, which the game still darkens at
     * night. A particle over a chunk the client has not loaded, as far off over Distant Horizons' land, would be black.
     */
    private static final int OPEN_SKY = LightTexture.pack(0, 15);

    /**
     * Drawn as the game's translucent particles are, but with the fog pushed back while they are: fog ends at the render
     * distance, and past it a particle is the colour of the sky behind it, so a column a kilometre off would not be seen at
     * all. Terrain out there still is fog; what stands up out of it shows. A geyser's steam takes the same fog when the
     * automatic pass is chosen without a shader pack or PMWeather ({@link SteamPass}), through {@link #pushFog}.
     */
    static final ParticleRenderType OVER_FOG = new ParticleRenderType() {
        @Override
        public com.mojang.blaze3d.vertex.BufferBuilder begin(com.mojang.blaze3d.vertex.Tesselator tesselator, net.minecraft.client.renderer.texture.TextureManager textures) {
            com.mojang.blaze3d.vertex.BufferBuilder builder = ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.begin(tesselator, textures);
            pushFog(1.0f);
            return builder;
        }

        @Override
        public String toString() {
            return "FTS_GEOLOGY_OVER_FOG";
        }
    };

    private static boolean pushed;
    private static float fogStart, fogEnd;

    /**
     * Pushes the fog back for what is drawn next, by a share of the way to the far fog, and not at all where the air is
     * not clear. The fog found is kept for {@link #restoreFog}.
     */
    static void pushFog(float share) {
        if (!(share > 0) || !com.jeladastudios.ftsgeology.client.ClientEruptions.clearAir()) return;
        if (!pushed) {
            pushed = true;
            fogStart = com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart();
            fogEnd = com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd();
        }
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(share >= 1 ? FAR_FOG
                : net.minecraft.util.Mth.lerp(share, fogStart, FAR_FOG));
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(share >= 1 ? FAR_FOG * 2.0f
                : net.minecraft.util.Mth.lerp(share, fogEnd, FAR_FOG * 2.0f));
    }

    /** Where the terrain fog ends as the game set it, whether or not it is pushed back just now. */
    static float terrainFogEnd() {
        return pushed ? fogEnd : com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd();
    }

    /**
     * Whether {@code ParticleEngineStateMixin} has run at least once, and whether it has been said that it has not.
     * The engine always draws its particles before the {@code AFTER_PARTICLES} stage, so if the hook is in place it has
     * run by the first time that stage calls {@link #restoreFog}.
     */
    private static boolean engineHook, engineHookMissingLogged;

    /**
     * Puts the fog and the depth mask back inside the particle engine, before each render type begins and when the
     * engine is done (called by {@code ParticleEngineStateMixin}). Forge 1.20.1 did this in each type's {@code end()};
     * 1.21's render types have none, so the state the far particles and the steam set would otherwise carry into every
     * type drawn after them.
     */
    public static void restoreInEngine() {
        engineHook = true;
        restoreFog();
        GeothermalParticles.restoreDepth();
    }

    /**
     * Puts the game's fog back after the particles are drawn: 1.21's render types have no end to do it in. Called by the
     * particle engine hook between render types, and after the particle stage as a safety net for when the hook is
     * missing, which it then says once in the log.
     */
    public static void restoreFog() {
        if (!engineHook && !engineHookMissingLogged) {
            engineHookMissingLogged = true;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Particle engine hook did not apply; far fog and steam"
                    + " depth are put back only after the particle stage, so other particles may draw with them");
        }
        if (!pushed) return;
        pushed = false;
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(fogStart);
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(fogEnd);
    }

    /** Where the haze starts on what is drawn over the fog, blocks. */
    private static final float FAR_FOG = 1500.0f;

    /** Black billowing smoke from the throat and the lower column, glowing for its first moments. */
    public static class Smoke extends TextureSheetParticle {
        private final float baseSize;

        Smoke(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.96f;
            this.gravity = 0.0f;
            this.lifetime = 80 + this.random.nextInt(50);
            this.baseSize = 1.6f + this.random.nextFloat();
            this.quadSize = this.baseSize;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float t = this.age / (float) this.lifetime;
            this.quadSize = this.baseSize * (1.0f + t * 1.4f);
            // Lava-red at the start, cooling to near black, then thinning out.
            float warm = Math.max(0.0f, 1.0f - t * 6.0f);
            this.rCol = 0.10f + 0.30f * warm;
            this.gCol = 0.09f + 0.10f * warm;
            this.bCol = 0.09f + 0.02f * warm;
            this.alpha = t < 0.6f ? 0.95f : 0.95f * (1.0f - (t - 0.6f) / 0.4f);
        }

        /** Lit by the lava underneath for its first moments, whatever the light where it is. */
        @Override
        protected int getLightColor(float partialTick) {
            return this.age < this.lifetime * 0.15f ? LightTexture.FULL_BRIGHT : OPEN_SKY;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return OVER_FOG;
        }
    }

    /** The pale cloud high in the column, where ash is fine enough to catch the light. Slow and huge. */
    public static class AshCloud extends TextureSheetParticle {
        private final float baseSize;

        AshCloud(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.98f;
            this.gravity = 0.0f;
            this.lifetime = 160 + this.random.nextInt(80);
            this.baseSize = 3.5f + this.random.nextFloat() * 2.5f;
            this.quadSize = this.baseSize;
            float grey = 0.52f + this.random.nextFloat() * 0.12f;
            this.rCol = grey; this.gCol = grey * 0.97f; this.bCol = grey * 0.93f;
            this.alpha = 0.0f;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float t = this.age / (float) this.lifetime;
            this.quadSize = this.baseSize * (1.0f + t * 0.6f);
            // Thick for most of its life (round 258): it peaked at three quarters for a moment and thinned at once,
            // so the column read as a see-through veil, worst at night.
            this.alpha = (t < 0.1f ? t / 0.1f : t < 0.6f ? 1.0f : 1.0f - (t - 0.6f) / 0.4f) * 0.9f;
        }

        @Override
        protected int getLightColor(float partialTick) {
            return OPEN_SKY;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return OVER_FOG;
        }
    }

    /** A flake of ash coming down, rocking a little as it falls. */
    public static class AshFlake extends TextureSheetParticle {
        private final float phase;

        AshFlake(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.98f;
            this.gravity = 0.015f;
            this.hasPhysics = true;
            this.lifetime = 100 + this.random.nextInt(40);
            this.quadSize = 0.10f + this.random.nextFloat() * 0.06f;
            float grey = 0.28f + this.random.nextFloat() * 0.12f;
            this.rCol = grey; this.gCol = grey; this.bCol = grey;
            this.phase = this.random.nextFloat() * 6.28f;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            this.xd += Math.sin(this.age * 0.25f + this.phase) * 0.004;
            this.zd += Math.cos(this.age * 0.21f + this.phase) * 0.004;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
        }
    }

    /** Black smoke forced out of a flank chimney while the mountain erupts: quick, narrow, dense. */
    public static class VentSmoke extends TextureSheetParticle {
        private final float baseSize;

        VentSmoke(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.93f;
            this.gravity = 0.0f;
            this.lifetime = 50 + this.random.nextInt(30);
            this.baseSize = 0.8f + this.random.nextFloat() * 0.5f;
            this.quadSize = this.baseSize;
            this.rCol = 0.12f; this.gCol = 0.11f; this.bCol = 0.11f;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float t = this.age / (float) this.lifetime;
            this.quadSize = this.baseSize * (1.0f + t * 2.5f);
            this.alpha = 0.9f * (1.0f - t * t);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /**
     * The cloud off the top of an explosive column: huge, thin, long-lived and carried on the wind. It is sized by how far
     * off it is made, so that a few of them read as a cloud from any distance.
     */
    public static class Plume extends TextureSheetParticle {
        private final float baseSize, most;

        Plume(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 1.0f;
            this.gravity = 0.0f;
            this.hasPhysics = false;
            this.lifetime = 300 + this.random.nextInt(200);
            double far = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(
                    new net.minecraft.world.phys.Vec3(x, y, z));
            // Smaller and more of them (round 258): from 8 to 42 blocks across, at a few hundred blocks they stood out
            // as single round discs.
            this.baseSize = (float) net.minecraft.util.Mth.clamp(far * 0.03, 5.0, 20.0) * (0.8f + this.random.nextFloat() * 0.4f);
            this.quadSize = this.baseSize;
            // The box is what the camera's view is tested against: as big as the quad at its biggest, or it pops off at the edge.
            this.setSize(this.baseSize * 3.6f, this.baseSize * 3.6f);
            float grey = 0.40f + this.random.nextFloat() * 0.14f;
            this.rCol = grey; this.gCol = grey * 0.97f; this.bCol = grey * 0.93f;
            this.most = 0.8f + this.random.nextFloat() * 0.12f;
            this.alpha = 0.0f;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float t = this.age / (float) this.lifetime;
            this.quadSize = this.baseSize * (1.0f + t * 0.8f);
            this.alpha = (t < 0.1f ? t / 0.1f : t < 0.6f ? 1.0f : 1.0f - (t - 0.6f) / 0.4f) * this.most;
        }

        @Override
        protected int getLightColor(float partialTick) {
            return OPEN_SKY;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return OVER_FOG;
        }
    }

    /** Lava thrown out of the crater: white-hot going up, dull red coming down, gone before it lands. */
    public static class Spatter extends TextureSheetParticle {
        private final float baseSize;

        Spatter(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.99f;
            this.gravity = 0.8f;
            this.hasPhysics = false;
            this.lifetime = 45 + this.random.nextInt(25);
            this.baseSize = 0.45f + this.random.nextFloat() * 0.6f;
            this.quadSize = this.baseSize;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float t = this.age / (float) this.lifetime;
            this.rCol = 1.0f - 0.45f * t;
            this.gCol = Math.max(0.08f, 0.75f - 1.1f * t);
            this.bCol = Math.max(0.03f, 0.3f - 0.9f * t);
            this.quadSize = this.baseSize * (1.0f - 0.4f * t);
        }

        @Override
        protected int getLightColor(float partialTick) {
            return LightTexture.FULL_BRIGHT;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** One point of a stroke of lightning, there for a moment. The first velocity carries its size. */
    public static class Bolt extends TextureSheetParticle {
        Bolt(ClientLevel level, double x, double y, double z, double size, SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = 0; this.yd = 0; this.zd = 0;
            this.gravity = 0.0f;
            this.hasPhysics = false;
            this.lifetime = 3 + this.random.nextInt(3);
            this.quadSize = (float) size;
            this.rCol = 0.86f; this.gCol = 0.9f; this.bCol = 1.0f;
            this.pickSprite(sprites);
        }

        @Override
        protected int getLightColor(float partialTick) {
            return LightTexture.FULL_BRIGHT;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return OVER_FOG;
        }
    }

    // === Providers ==========================================================

    public record PlumeProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new Plume(l, x, y, z, vx, vy, vz, sprites);
        }
    }

    public record SpatterProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new Spatter(l, x, y, z, vx, vy, vz, sprites);
        }
    }

    public record BoltProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new Bolt(l, x, y, z, vx, sprites);
        }
    }

    public record SmokeProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new Smoke(l, x, y, z, vx, vy, vz, sprites);
        }
    }

    public record CloudProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new AshCloud(l, x, y, z, vx, vy, vz, sprites);
        }
    }

    public record FlakeProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new AshFlake(l, x, y, z, vx, vy, vz, sprites);
        }
    }

    public record VentProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        public VentProvider {
            ventSprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new VentSmoke(l, x, y, z, vx, vy, vz, sprites);
        }
    }

    /** The vent smoke's sprites, kept for the wisps made here ({@link #wisp}); null until the game has loaded them. */
    private static SpriteSet ventSprites;

    /**
     * A wisp of a fumarole's steam, before the mountain erupts: small, pale, and many of them, a thread of gas
     * standing off a crack. The vents had smoked in the black puffs of an erupting chimney, each as wide as the vent's
     * stack and growing to four blocks, and a waking flank looked dotted with coarse dark balls.
     *
     * @param dark 0 for the palest steam, 1 for the grey of a vent about to blow
     */
    public static class Wisp extends TextureSheetParticle {
        private final float baseSize, most;

        Wisp(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float dark,
             SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = 0.975f;
            this.gravity = 0.0f;
            this.hasPhysics = false;
            this.lifetime = 46 + this.random.nextInt(34);
            this.baseSize = 0.22f + this.random.nextFloat() * 0.2f;
            this.quadSize = this.baseSize;
            float grey = 0.86f - 0.3f * dark + this.random.nextFloat() * 0.08f;
            this.rCol = grey; this.gCol = grey * 0.99f; this.bCol = grey * 0.96f;
            this.most = 0.5f + this.random.nextFloat() * 0.2f;
            this.alpha = 0.0f;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            float t = this.age / (float) this.lifetime;
            this.quadSize = this.baseSize * (1.0f + t * 2.4f);
            // In over its first tenth, thinning away as it spreads.
            this.alpha = this.most * Math.min(1.0f, t * 10.0f) * (1.0f - t * t);
            this.xd += Math.sin(this.age * 0.3f + this.baseSize * 40.0f) * 0.0015;
            this.zd += Math.cos(this.age * 0.26f + this.baseSize * 40.0f) * 0.0015;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** Makes one wisp of fumarole steam ({@link Wisp}); nothing before the sprites are there. */
    public static void wisp(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float dark) {
        if (ventSprites == null) return;
        net.minecraft.client.Minecraft.getInstance().particleEngine.add(
                new Wisp(level, x, y, z, vx, vy, vz, dark, ventSprites));
    }
}
