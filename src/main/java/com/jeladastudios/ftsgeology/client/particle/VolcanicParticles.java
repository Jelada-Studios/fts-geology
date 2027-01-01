// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
     * automatic pass is chosen without a shader pack ({@link SteamPass}), through {@link #pushFog}.
     */
    static final ParticleRenderType OVER_FOG = new ParticleRenderType() {
        private float start, end;

        @Override
        public void begin(com.mojang.blaze3d.vertex.BufferBuilder builder, net.minecraft.client.renderer.texture.TextureManager textures) {
            ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.begin(builder, textures);
            start = com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart();
            end = com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd();
            pushFog(1.0f);
        }

        @Override
        public void end(com.mojang.blaze3d.vertex.Tesselator tesselator) {
            ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.end(tesselator);
            com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(start);
            com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(end);
        }

        @Override
        public String toString() {
            return "FTS_GEOLOGY_OVER_FOG";
        }
    };

    /** Where the haze starts on what is drawn over the fog, blocks. */
    private static final float FAR_FOG = 1500.0f;

    /**
     * Pushes the fog back for what is drawn next, by a share of the way to the far fog, the less the thicker the ash is in
     * the viewer's air ({@link SteamPass#throughAsh}), and not at all where something else closes the view in. The caller
     * keeps the fog it found and puts it back.
     */
    static void pushFog(float share) {
        share *= com.jeladastudios.ftsgeology.client.ClientEruptions.openAir();
        if (!(share > 0)) return;
        float start = com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart();
        float end = SteamPass.fogBetween(share, com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd(), FAR_FOG * 2.0f);
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(Math.min(SteamPass.fogBetween(share, start, FAR_FOG), end * 0.9f));
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(end);
    }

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
            // Its first colour now, not at its first tick: until then it was drawn a plain white ball at full light.
            this.rCol = 0.40f; this.gCol = 0.19f; this.bCol = 0.11f;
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

    /** The drops alive on this client, for the cap (render thread only). */
    private static final SteamCount DROPS = new SteamCount();
    /** The drop's sprites, kept for the drops made here ({@link #drop}); null until the game has loaded them. */
    private static SpriteSet dropSprites;

    /** The drops of lava fountains alive now. */
    public static int drops(ClientLevel level) {
        return DROPS.live(level.getGameTime());
    }

    /**
     * Makes one drop of a lava fountain ({@link Droplet}), living {@code life} ticks; {@code lands}: it comes to rest
     * on what it falls on and dulls there, rather than going out as it is back down. Nothing with
     * {@link com.jeladastudios.ftsgeology.client.lava.LavaDroplets#MOST_ALIVE} of them alive.
     */
    public static void drop(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, int life,
                            boolean lands) {
        if (dropSprites == null || DROPS.live(level.getGameTime()) >= com.jeladastudios.ftsgeology.client.lava.LavaDroplets.MOST_ALIVE) return;
        net.minecraft.client.Minecraft.getInstance().particleEngine.add(
                new Droplet(level, x, y, z, vx, vy, vz, life, lands, dropSprites));
    }

    /**
     * A drop of a lava fountain (round 385, {@link com.jeladastudios.ftsgeology.client.lava.LavaDroplets}): small near
     * by, grown gently with the distance to the camera so the spray still reads from afar; yellow-orange as it leaves
     * the vent, red as it turns over, dark as it comes down. A few in a hundred are clots.
     */
    public static class Droplet extends TextureSheetParticle {
        private final float baseSize, cooling;
        private final int flight;
        private final boolean lands;

        Droplet(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, int life, boolean lands,
                SpriteSet sprites) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx; this.yd = vy; this.zd = vz;
            this.friction = (float) com.jeladastudios.ftsgeology.client.lava.LavaDroplets.FRICTION;
            this.gravity = 0.8f;
            this.lands = lands;
            // One that lands is stopped by the ground, from its way down on (out of a crater it would catch on the wall).
            this.hasPhysics = false;
            this.setSize(0.1f, 0.1f);
            this.flight = Math.max(1, life);
            // One that lands may fly on past its reckoned end, to ground lower than the rim it was thrown at.
            this.lifetime = this.flight + (lands ? 40 : this.random.nextInt(6));
            this.baseSize = com.jeladastudios.ftsgeology.client.lava.LavaDroplets.base(this.random.nextFloat(),
                    this.random.nextFloat());
            // Small drops cool faster than large ones, and no two alike.
            this.cooling = 0.8f + 0.45f * this.random.nextFloat();
            colour();
            resize();
            this.pickSprite(sprites);
            DROPS.add(level.getGameTime(), this.lifetime);
        }

        /** The drop's size now: its own, grown with its distance from the camera, shrinking a little as it cools. */
        private void resize() {
            net.minecraft.world.phys.Vec3 cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = this.x - cam.x, dy = this.y - cam.y, dz = this.z - cam.z;
            float t = Math.min(1.0f, this.age / (float) this.flight);
            this.quadSize = com.jeladastudios.ftsgeology.client.lava.LavaDroplets.size(this.baseSize,
                    Math.sqrt(dx * dx + dy * dy + dz * dz)) * com.jeladastudios.ftsgeology.client.lava.LavaDroplets.swell(t);
        }

        /**
         * Drawn out along its way, as the eye and a camera see a glowing drop fly: a streak while it is fast, a
         * round drop where it turns over. As plain dots a fountain read as confetti.
         */
        @Override
        public void render(com.mojang.blaze3d.vertex.VertexConsumer buffer, net.minecraft.client.Camera camera, float partialTick) {
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            double px = net.minecraft.util.Mth.lerp(partialTick, this.xo, this.x) - cam.x,
                    py = net.minecraft.util.Mth.lerp(partialTick, this.yo, this.y) - cam.y,
                    pz = net.minecraft.util.Mth.lerp(partialTick, this.zo, this.z) - cam.z;
            double far = Math.sqrt(px * px + py * py + pz * pz), size = getQuadSize(partialTick);
            if (far < 1e-3) return;
            double lx = px / far, ly = py / far, lz = pz / far;
            // Its way across the view, and across that.
            double along = this.xd * lx + this.yd * ly + this.zd * lz;
            double ax = this.xd - along * lx, ay = this.yd - along * ly, az = this.zd - along * lz;
            double pace = Math.sqrt(ax * ax + ay * ay + az * az);
            if (this.onGround || pace < 1e-3) {
                super.render(buffer, camera, partialTick);
                return;
            }
            // To the left of its way, so that the corners go round as the game's own do: the other way round is culled.
            double half = com.jeladastudios.ftsgeology.client.lava.LavaDroplets.streak(size, pace) / pace, wide = -size / pace;
            double bx = (ly * az - lz * ay) * wide, by = (lz * ax - lx * az) * wide, bz = (lx * ay - ly * ax) * wide;
            ax *= half;
            ay *= half;
            az *= half;
            int light = getLightColor(partialTick);
            corner(buffer, px - bx - ax, py - by - ay, pz - bz - az, getU1(), getV1(), light);
            corner(buffer, px - bx + ax, py - by + ay, pz - bz + az, getU1(), getV0(), light);
            corner(buffer, px + bx + ax, py + by + ay, pz + bz + az, getU0(), getV0(), light);
            corner(buffer, px + bx - ax, py + by - ay, pz + bz - az, getU0(), getV1(), light);
        }

        private void corner(com.mojang.blaze3d.vertex.VertexConsumer buffer, double x, double y, double z, float u, float v, int light) {
            buffer.vertex(x, y, z).uv(u, v).color(this.rCol, this.gCol, this.bCol, this.alpha).uv2(light).endVertex();
        }

        private void colour() {
            float t = this.cooling * this.age / this.flight;
            this.rCol = com.jeladastudios.ftsgeology.client.lava.LavaDroplets.colour(t, 0);
            this.gCol = com.jeladastudios.ftsgeology.client.lava.LavaDroplets.colour(t, 1);
            this.bCol = com.jeladastudios.ftsgeology.client.lava.LavaDroplets.colour(t, 2);
        }

        @Override
        public void tick() {
            if (this.lands && !this.hasPhysics && this.yd < 0) this.hasPhysics = true;
            super.tick();
            if (this.onGround) {
                this.xd = 0;
                this.zd = 0;
            }
            colour();
            resize();
        }

        @Override
        protected int getLightColor(float partialTick) {
            return LightTexture.FULL_BRIGHT;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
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

    /**
     * A gobbet of lava the server asks for (Yellowstone's pools as it wakes): a small spray of the same drops the
     * fountains are made of, and not the one big square it was.
     */
    public record SpatterProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        /** Drops made with the one asked for. */
        private static final int MORE = 3;

        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            for (int i = 0; i < MORE; i++) {
                double up = vy * (0.75 + 0.35 * l.random.nextDouble());
                drop(l, x + (l.random.nextDouble() - 0.5) * 0.6, y, z + (l.random.nextDouble() - 0.5) * 0.6,
                        vx + l.random.nextGaussian() * 0.03, up, vz + l.random.nextGaussian() * 0.03,
                        com.jeladastudios.ftsgeology.client.lava.LavaDroplets.lifetime(up), false);
            }
            return new Droplet(l, x, y, z, vx, vy, vz, com.jeladastudios.ftsgeology.client.lava.LavaDroplets.lifetime(vy), false, sprites);
        }
    }

    public record DropletProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        public DropletProvider {
            dropSprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType t, ClientLevel l, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new Droplet(l, x, y, z, vx, vy, vz, com.jeladastudios.ftsgeology.client.lava.LavaDroplets.lifetime(vy), false, sprites);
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
