// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.SimpleParticleType;
import com.jeladastudios.ftsgeology.config.ClientConfig;

/**
 * A puff of steam where lava runs into water (round 394, round 3, T6): the shore of an ocean entry or a pond the flow
 * boils away.
 *
 * <p>Since round 407 it is vanilla's campfire smoke, drawn white: the same sprites (named in {@code lava_steam.json},
 * not copied), one picked at random and kept, the same size, the same four to six and a half seconds of life, the same
 * steady rise, faint wander and fading at the end ({@link SteamBillow} has the numbers, read from the game's {@code
 * CampfireSmokeParticle}). It is sent with the wind's speed as its sideways speed and takes it up as it rises, slow by
 * the ground and faster over it as the air itself goes ({@link SteamBillow#wind}): the steam stands up off the shore and
 * then leans away downwind. The sprites are grey and a particle's colour can only darken them, so they are drawn in a pass of their own
 * that lightens them to white ({@link #WHITE_SMOKE}).</p>
 *
 * <p>Smoke reads as smoke because one puff follows another out of the same place: single puffs scattered along a shore
 * read as hail. So a puff the server sends that is drawn starts a wisp: for some seconds more puffs follow it out of its
 * place, one every few ticks as a campfire's do, and the wind draws them out in a thread. Only a few wisps rise at a
 * time: the client setting {@code lavaSteam} ({@link ClientConfig.LavaSteam}) gives the share of the server's puffs
 * that start one, the most wisps at once and the most puffs alive ({@link SteamCount}), or turns the steam off on this
 * client: then the provider makes no particle at all.</p>
 */
public class LavaSteamParticle extends LatePuff {

    /**
     * The game's translucent particle pass with its colour multiplier raised, so that the campfire's grey smoke comes
     * out white, its own light and shade kept. The multiplier is the {@code ColorModulator} every particle shader has,
     * the game's own and those a shader pack is given alike, and unlike a particle's colour it may be over one.
     */
    static final ParticleRenderType WHITE_SMOKE = new ParticleRenderType() {
        private final float[] found = new float[4];
        private boolean early;

        @Override
        public void begin(com.mojang.blaze3d.vertex.BufferBuilder builder, net.minecraft.client.renderer.texture.TextureManager textures) {
            early = BeforeWater.early();
            ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.begin(builder, textures);
            System.arraycopy(com.mojang.blaze3d.systems.RenderSystem.getShaderColor(), 0, found, 0, 4);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(found[0] * SteamBillow.WHITEN_RED,
                    found[1] * SteamBillow.WHITEN_GREEN, found[2] * SteamBillow.WHITEN_BLUE, found[3]);
        }

        @Override
        public void end(com.mojang.blaze3d.vertex.Tesselator tesselator) {
            BeforeWater.end(tesselator, early);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(found[0], found[1], found[2], found[3]);
        }

        @Override
        public String toString() {
            return "FTS_GEOLOGY_WHITE_SMOKE";
        }
    };

    /** The puffs alive on this client, for the cap (render thread only). */
    static final SteamCount ALIVE = new SteamCount();
    /** The wisps rising on this client, for their cap. */
    static final SteamCount WISPS = new SteamCount();
    /** The setting when the client settings are not loaded yet. */
    static final ClientConfig.LavaSteam DEFAULT_SETTING = ClientConfig.LavaSteam.NORMAL;

    /** The steam's figures on the debug screen (F3): puffs alive and the cap (round 395). */
    public static String status(ClientLevel level) {
        return ALIVE.live(level.getGameTime()) + " puffs alive, cap " + Provider.setting().cap + ", " + WISPS.live(level.getGameTime()) + " wisps, cap "
                + Provider.setting().wisps;
    }

    /** For the first puff of a wisp: ticks more puffs follow it for, and where they start and go; 0 for one that follows. */
    private final int leads;
    private final double fromX, fromY, fromZ, driftX, driftZ;
    private final SpriteSet sprites;

    LavaSteamParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, int leads, SpriteSet sprites) {
        super(level, x, y, z);
        this.leads = leads;
        this.sprites = sprites;
        this.fromX = x;
        this.fromY = y;
        this.fromZ = z;
        this.driftX = vx;
        this.driftZ = vz;
        this.scale(SteamBillow.SCALE);
        this.setSize(0.25f, 0.25f);
        this.gravity = 3.0E-6f;
        this.lifetime = SteamBillow.LIFE_LEAST + this.random.nextInt(SteamBillow.LIFE_MORE);
        this.xd = vx * SteamBillow.wind(0);
        this.yd = vy + this.random.nextFloat() / 500.0f;
        this.zd = vz * SteamBillow.wind(0);
        this.alpha = SteamBillow.ALPHA;
        this.pickSprite(sprites);
        ALIVE.add(level.getGameTime(), this.lifetime);
    }

    /** As the campfire's smoke does: no friction, a faint wander, a steady rise, fading out over its last three seconds. */
    @Override
    public void tick() {
        if (this.age < this.leads && this.age % SteamBillow.EVERY == SteamBillow.EVERY - 1) follow();
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime) {
            this.remove();
            return;
        }
        // The share of the wind it gains this tick, on top of its own wander.
        double gain = SteamBillow.wind(this.age) - SteamBillow.wind(this.age - 1);
        this.xd += this.driftX * gain + this.random.nextFloat() / 5000.0f * (this.random.nextBoolean() ? 1 : -1);
        this.zd += this.driftZ * gain + this.random.nextFloat() / 5000.0f * (this.random.nextBoolean() ? 1 : -1);
        this.yd -= this.gravity;
        this.move(this.xd, this.yd, this.zd);
        this.alpha = SteamBillow.ALPHA * SteamBillow.fade(this.age, this.lifetime);
    }

    /** The next puff of this one's wisp, out of the place it left, a little to a side as over a campfire's logs. */
    private void follow() {
        if (ALIVE.live(this.level.getGameTime()) >= Provider.setting().cap) return;
        Minecraft.getInstance().particleEngine.add(new LavaSteamParticle(this.level,
                this.fromX + (this.random.nextDouble() - 0.5) * 0.7, this.fromY + this.random.nextDouble() * 0.4,
                this.fromZ + (this.random.nextDouble() - 0.5) * 0.7, this.driftX, SteamBillow.RISE, this.driftZ, 0, this.sprites));
    }

    @Override
    public ParticleRenderType getRenderType() {
        return WHITE_SMOKE;
    }

    /** The campfire's smoke sprites, kept for what else is drawn with them ({@link IslandParticles}); null until loaded. */
    static SpriteSet sheet;

    /** The provider, for the sprite set of {@code lava_steam} (the campfire smoke's). */
    public record Provider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        public Provider {
            sheet = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            ClientConfig.LavaSteam steam = setting();
            if (!steam.drawn) return null;
            ParticleStatus status = Minecraft.getInstance().options.particles().get();
            float factor = SteamBillow.particleFactor(status == ParticleStatus.ALL ? 0 : status == ParticleStatus.DECREASED ? 1 : 2);
            if (!SteamBillow.drawn(steam.share, factor, level.random.nextFloat(), WISPS.live(level.getGameTime()), steam.wisps)
                    || ALIVE.live(level.getGameTime()) >= steam.cap) {
                return null;
            }
            // No longer than a puff's own life: the first puff of the wisp makes the others.
            int leads = SteamBillow.LIFE_LEAST * 3 / 4 + level.random.nextInt(SteamBillow.LIFE_LEAST / 4);
            WISPS.add(level.getGameTime(), leads);
            // A puff sent with no speed of its own (off melting snow, a fissure's shore, a sweep's hiss) goes with the wind
            // too: the air's where this client stands, for it stood straight up beside others that leaned.
            boolean still = SteamBillow.still(vx, vz);
            double wx = still ? com.jeladastudios.ftsgeology.weather.LocalWeather.windX() / 20.0 : vx;
            double wz = still ? com.jeladastudios.ftsgeology.weather.LocalWeather.windZ() / 20.0 : vz;
            return new LavaSteamParticle(level, x, y, z, wx, SteamBillow.RISE, wz, leads, sprites);
        }

        private static ClientConfig.LavaSteam setting() {
            try {
                return ClientConfig.LAVA_STEAM.get();
            } catch (IllegalStateException e) {
                return DEFAULT_SETTING;
            }
        }
    }
}
