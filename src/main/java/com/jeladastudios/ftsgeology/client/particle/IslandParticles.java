// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import com.jeladastudios.ftsgeology.volcano.island.IslandJets;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.Tesselator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureManager;

/**
 * What an island being born throws up (round 409): black grit in jets, and the white steam the sea makes of its heat.
 * Both are the campfire's own smoke sprites, small and many: a jet is told from a cloud by how it moves, each grain on
 * its own throw, not by the size of its squares.
 *
 * <p>One pass draws both. The sprites are grey and a particle's colour can only darken them, so the pass lightens
 * everything to white and the grit is painted black in it; that lets a grain turn from black to white as its water
 * boils off, which is what a wet jet does at its tips. The fog is pushed back while it draws, as for the volcanoes' far
 * smoke: a jet stands out of the sea a kilometre off.</p>
 */
public final class IslandParticles {

    private IslandParticles() {}

    private static final int OPEN_SKY = LightTexture.pack(0, 15);

    static final ParticleRenderType PASS = new ParticleRenderType() {
        private final float[] found = new float[4];
        private float start, end;
        private boolean early;

        @Override
        public void begin(BufferBuilder builder, TextureManager textures) {
            early = BeforeWater.early();
            ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.begin(builder, textures);
            System.arraycopy(RenderSystem.getShaderColor(), 0, found, 0, 4);
            start = RenderSystem.getShaderFogStart();
            end = RenderSystem.getShaderFogEnd();
            // The night's light is blue, and what is made white in it came out violet: grey instead.
            ClientLevel level = Minecraft.getInstance().level;
            float dim = level == null ? 1 : 0.65f * level.getSkyDarken(1) + 0.35f, blue = (float) Math.pow(dim, 0.52);
            RenderSystem.setShaderColor(found[0] * SteamBillow.WHITEN_RED, found[1] * SteamBillow.WHITEN_GREEN,
                    found[2] * SteamBillow.WHITEN_BLUE * blue, found[3]);
            VolcanicParticles.pushFog(1.0f);
        }

        @Override
        public void end(Tesselator tesselator) {
            BeforeWater.endSoft(tesselator, early);
            RenderSystem.setShaderColor(found[0], found[1], found[2], found[3]);
            RenderSystem.setShaderFogStart(start);
            RenderSystem.setShaderFogEnd(end);
        }

        @Override
        public String toString() {
            return "FTS_GEOLOGY_ISLAND";
        }
    };

    /** Grains and puffs alive, for the cap (render thread only). */
    private static final SteamCount ALIVE = new SteamCount();
    /** The most alive at once with the game's particles at all. */
    public static final int MOST = 7000;

    static SpriteSet sprites() {
        return LavaSteamParticle.sheet;
    }

    public static int alive(ClientLevel level) {
        return ALIVE.live(level.getGameTime());
    }

    private static boolean room(ClientLevel level) {
        return sprites() != null && alive(level) < MOST;
    }

    /**
     * A grain of black grit thrown at a speed. {@code floor}: where it is gone, the sea or the ground it falls on;
     * {@code whitens}: the ticks after which it goes over to steam, 0 for never; {@code tail}: whether it draws a thread
     * of steam behind it; {@code hot}: it glows as it leaves the vent.
     */
    public static void grit(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size,
                            int life, double floor, int whitens, boolean tail, boolean hot, double windX, double windZ) {
        if (room(level)) {
            Minecraft.getInstance().particleEngine.add(new Grit(level, x, y, z, vx, vy, vz, size, life, floor, whitens, tail, hot, windX, windZ));
        }
    }

    /**
     * The fine ash that goes up between a jet's grains and binds them to one dark finger: soft, slowed at once by the air,
     * left hanging where it was thrown and drawn off grey on the wind.
     */
    public static void dust(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life,
                            boolean hot, double windX, double windZ) {
        if (room(level)) {
            Minecraft.getInstance().particleEngine.add(new Dust(level, x, y, z, vx, vy, vz, size, life, hot, windX, windZ));
        }
    }

    /** A puff of steam: it swells, rises and goes off on the wind. {@code grey}: how much grit it carries, 0 white to 1 black. */
    public static void steam(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life,
                             float grey, double windX, double windZ) {
        if (room(level)) {
            Minecraft.getInstance().particleEngine.add(new Steam(level, x, y, z, vx, vy, vz, size, life, grey, windX, windZ));
        }
    }

    private abstract static class Puff extends LatePuff {
        final float size;
        final double windX, windZ;

        Puff(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life,
             double windX, double windZ) {
            super(level, x, y, z, 0, 0, 0);
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.size = size;
            this.quadSize = size;
            this.lifetime = life;
            this.windX = windX;
            this.windZ = windZ;
            this.hasPhysics = false;
            // What the camera's view is tested against: as big as the puff gets, or it goes out at the screen's edge.
            this.setSize(size * 4, size * 4);
            this.pickSprite(sprites());
            this.roll = this.oRoll = (float) (this.random.nextInt(4) * Math.PI / 2);
            ALIVE.add(level.getGameTime(), life);
        }

        void tone(float v, float warm) {
            this.rCol = Math.min(1, v + warm);
            this.gCol = Math.min(1, v * 0.99f + warm * 0.38f);
            this.bCol = Math.min(1, v * 0.98f + warm * 0.10f);
        }

        /** Moves by hand, and is gone after its time. Returns whether it still is. */
        boolean go() {
            this.xo = this.x;
            this.yo = this.y;
            this.zo = this.z;
            this.oRoll = this.roll;
            if (this.age++ >= this.lifetime) {
                this.remove();
                return false;
            }
            this.move(this.xd, this.yd, this.zd);
            return true;
        }

        @Override
        protected int getLightColor(float partialTick) {
            return OPEN_SKY;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return PASS;
        }
    }

    /** Black grit and water in one lump, on its throw. */
    private static final class Grit extends Puff {
        private final double floor;
        private final int whitens;
        private final boolean tail, hot;
        private final float dark, turn;

        Grit(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life, double floor,
             int whitens, boolean tail, boolean hot, double windX, double windZ) {
            super(level, x, y, z, vx, vy, vz, size, life, windX, windZ);
            this.floor = floor;
            this.whitens = whitens;
            this.tail = tail;
            this.hot = hot;
            this.dark = 0.06f + this.random.nextFloat() * 0.12f;
            this.turn = 18 + this.random.nextInt(22);
            tone(dark, hot ? 0.5f : 0);
        }

        @Override
        public void tick() {
            float w = whitens <= 0 ? 0 : Math.max(0, Math.min(1, (this.age - whitens) / turn));
            // Rock falls; the steam it turns to hangs and drifts.
            this.yd = (this.yd - IslandJets.GRAVITY * (1 - 0.9 * w)) * (w > 0.5f ? 0.93 : IslandJets.DRAG);
            double drag = w > 0.3f ? 0.94 : IslandJets.DRAG, pull = 0.004 + 0.05 * w;
            this.xd = this.xd * drag + windX * pull;
            this.zd = this.zd * drag + windZ * pull;
            if (!go()) return;
            float t = this.age / (float) this.lifetime;
            this.quadSize = size * (1 + 0.8f * Math.min(1, this.age / 60f) + 1.1f * w);
            tone(dark + (0.92f - dark) * w * w, hot ? Math.max(0, 0.5f - this.age * 0.035f) : 0);
            this.alpha = 0.96f * Math.min(1, (this.lifetime - this.age) / (this.lifetime * 0.3f));
            if (this.y < floor && this.yd < 0) {
                this.remove();
                if (this.random.nextInt(5) == 0) {
                    steam((ClientLevel) this.level, this.x, floor + 0.3, this.z, this.xd * 0.2, 0.03, this.zd * 0.2, size * 0.9f, 50, 0.15f, windX, windZ);
                }
                return;
            }
            if (tail && this.age > 10 && this.age % 3 == 0) {
                steam((ClientLevel) this.level, this.x, this.y, this.z, this.xd * 0.15, this.yd * 0.1, this.zd * 0.15, size * 0.75f,
                        45 + this.random.nextInt(30), 0.05f, windX, windZ);
            }
        }

        @Override
        protected int getLightColor(float partialTick) {
            return hot && this.age < 14 ? LightTexture.FULL_BRIGHT : OPEN_SKY;
        }

        @Override
        public float glow() {
            return hot ? Math.max(0, 0.5f - this.age * 0.035f) : 0;
        }

        @Override
        public boolean grit() {
            return true;
        }
    }

    /** Fine ash thrown up with the grit. */
    private static final class Dust extends Puff {
        private final float dark;
        private final boolean hot;
        private final double outX, outY, outZ;

        Dust(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life, boolean hot,
             double windX, double windZ) {
            super(level, x, y, z, vx, vy, vz, size, life, windX, windZ);
            this.dark = 0.05f + this.random.nextFloat() * 0.10f;
            this.hot = hot;
            this.outX = this.random.nextGaussian() * 0.028;
            this.outY = this.random.nextGaussian() * 0.020 - 0.012;
            this.outZ = this.random.nextGaussian() * 0.028;
            this.alpha = 0;
            tone(dark, 0);
        }

        @Override
        public void tick() {
            // The air stops it, then it goes its own way: a finger that has stood a while frays out and leans downwind.
            double loose = 0.035;
            this.xd += (windX + outX - this.xd) * loose;
            this.zd += (windZ + outZ - this.zd) * loose;
            this.yd += (outY - this.yd) * loose;
            if (!go()) return;
            float t = this.age / (float) this.lifetime;
            this.quadSize = size * (1 + 3.0f * (float) Math.pow(t, 0.7));
            tone(dark + 0.26f * t, hot ? Math.max(0, 0.11f - 0.0025f * this.age) : 0);
            this.alpha = 0.62f * Math.min(1, this.age / 3f) * (float) Math.pow(1 - t, 1.15);
            if (this.y < seaFloor && this.yd < 0) this.remove();
        }

        @Override
        public boolean grit() {
            return true;
        }

        private final double seaFloor = this.y - 0.4;
    }

    /** Steam off hot rock in the sea. */
    private static final class Steam extends Puff {
        private final float white;
        private final double rise, outX, outZ, phase;

        Steam(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life, float grey,
              double windX, double windZ) {
            super(level, x, y, z, vx, vy, vz, size, life, windX, windZ);
            this.white = (0.86f + this.random.nextFloat() * 0.14f) * (1 - grey);
            this.rise = vy;
            double a = this.random.nextDouble() * 2 * Math.PI, out = 0.05 * Math.sqrt(this.random.nextDouble());
            this.outX = Math.cos(a) * out;
            this.outZ = Math.sin(a) * out;
            this.phase = this.random.nextDouble() * 6.28;
            this.alpha = 0;
            tone(white, 0);
        }

        @Override
        public void tick() {
            // Slowed to its own rise, and taken up by the wind little by little as it leaves the sea.
            float t = this.age / (float) this.lifetime;
            double pull = 0.02 + 0.03 * t;
            // The wind is stronger higher up, and the cloud takes in air and spreads: a plume, not a pillar.
            double shear = 0.7 + 1.5 * t, roll = 0.018 * Math.sin(this.age * 0.05 + phase);
            this.xd += (windX * shear + outX + roll - this.xd) * pull;
            this.zd += (windZ * shear + outZ - roll - this.zd) * pull;
            this.yd = this.yd * 0.985 + rise * 0.012 + (this.random.nextDouble() - 0.5) * 0.004;
            if (!go()) return;
            this.quadSize = size * (1 + 3.0f * t);
            // Thickest just off the sea and thinner from there on: smoke, and not a heap of balls.
            this.alpha = 0.52f * Math.min(1, this.age / 8f) * (float) Math.pow(1 - t, 1.15);
        }
    }
}
