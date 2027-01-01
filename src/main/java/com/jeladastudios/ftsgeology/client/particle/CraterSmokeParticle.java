// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;

/**
 * A puff of thin dark smoke off open lava (round 416): the game's campfire smoke, its own sprites, darkened and
 * see-through. Two things are made of it.
 *
 * <p>The smoke over a crater's lake ({@link com.jeladastudios.ftsgeology.client.lava.CraterSmoke}): one puff after another
 * out of the same place, small as it leaves the lava, spreading and thinning all the way up, so that they stand in a thread
 * as a campfire's do and are nearly gone where they are widest: against the sky over the crater's rim wide puffs still
 * half solid stood each by itself, as flat round discs. It leans the way the lava's steam goes, but slower: the crater's walls keep most of the wind off it,
 * and at the wind's own speed the smoke lay beside the lake and not over it.</p>
 *
 * <p>The foot of an eruption's column ({@link #foot}): from the lava up to where the dark ash begins. The ash starts
 * blocks over the vent to leave the jets in sight, and seen from the rim with nothing under it the column seemed to
 * stand on the crater's far wall.</p>
 */
public final class CraterSmokeParticle extends TextureSheetParticle {

    /** A puff's life over a lake, ticks: at least this, and up to {@link #LIFE_MORE} more; and the mean of both. */
    private static final int LIFE_LEAST = 120, LIFE_MORE = 50;
    public static final double LIFE = LIFE_LEAST + LIFE_MORE / 2.0;
    /** How solid it is at its most, and how light against a campfire's own smoke, least and most. */
    private static final float SOLID = 0.4f, DARK = 0.12f, LIGHT = 0.28f;
    /** Its size as it leaves the lava and at its end, blocks from its middle to a side. */
    private static final float SMALL = 0.5f, LARGE = 2.0f;
    /** The share of the wind it goes with as it leaves the lava and at its end, and the most it goes, blocks a tick. */
    private static final double CALM = 0.10, OUT_OF_IT = 0.36, FASTEST = 0.2;

    /** The same of the smoke at a column's foot, and how fast that climbs: as fast as the ash over it. */
    private static final float FOOT_SOLID = 0.6f, FOOT_SMALL = 1.5f, FOOT_LARGE = 3.0f;
    private static final double FOOT_RISE = 0.22;

    /** The puffs alive over lakes on this client, for their cap (render thread only). */
    private static final SteamCount ALIVE = new SteamCount();

    private final double driftX, driftZ, calm, open;
    private final float small, large, solid;
    /** Ticks it takes to show, and to go. */
    private final int comes, goes;
    private double strayX, strayZ;

    private CraterSmokeParticle(ClientLevel level, double x, double y, double z, double driftX, double driftZ, double calm, double open,
                                double rise, int life, int comes, int goes, float small, float large, float solid, float shade, SpriteSet sprites) {
        super(level, x, y, z);
        this.driftX = driftX;
        this.driftZ = driftZ;
        this.calm = calm;
        this.open = open;
        this.hasPhysics = false;
        this.lifetime = life;
        this.comes = comes;
        this.goes = goes;
        this.xd = driftX * calm;
        this.yd = rise;
        this.zd = driftZ * calm;
        this.setColor(shade, shade * 0.97f, shade * 0.95f);
        float grown = 0.8f + 0.4f * this.random.nextFloat();
        this.small = small * grown;
        this.large = large * grown;
        this.solid = solid;
        this.quadSize = this.small;
        this.alpha = 0f;
        this.pickSprite(sprites);
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime) {
            this.remove();
            return;
        }
        double gone = this.age / (double) this.lifetime, share = this.calm + (this.open - this.calm) * gone;
        this.strayX += (this.random.nextFloat() - 0.5f) / 1200.0f;
        this.strayZ += (this.random.nextFloat() - 0.5f) / 1200.0f;
        this.xd = this.driftX * share + this.strayX;
        this.zd = this.driftZ * share + this.strayZ;
        this.move(this.xd, this.yd, this.zd);
        this.quadSize = this.small + (this.large - this.small) * (float) gone;
        this.alpha = this.solid * Math.min(1f, Math.min(this.age / (float) this.comes, (this.lifetime - this.age) / (float) this.goes));
    }

    /**
     * By the sky's light alone, and not by the lava's under it: a shader pack draws what the lava lights as bright as the
     * lava, and over a lake it was gone.
     */
    @Override
    protected int getLightColor(float partialTick) {
        return super.getLightColor(partialTick) & ~0xFFFF;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    /** The puffs alive over lakes now. */
    public static int alive(ClientLevel level) {
        return ALIVE.live(level.getGameTime());
    }

    /**
     * One puff off a lake's lava at a place, with the wind over the land, blocks a tick. {@code strength}: how thick and
     * dark its thread is against the others, 0 to 1.
     */
    public static void puff(ClientLevel level, double x, double y, double z, double windX, double windZ, float strength) {
        SpriteSet sprites = LavaSteamParticle.sheet;
        if (sprites == null) return;
        double most = FASTEST / OUT_OF_IT, wind = Math.hypot(windX, windZ), held = wind > most ? most / wind : 1;
        int life = LIFE_LEAST + level.random.nextInt(LIFE_MORE);
        ALIVE.add(level.getGameTime(), life);
        add(new CraterSmokeParticle(level, x, y, z, windX * held, windZ * held, CALM, OUT_OF_IT, 0.07 + level.random.nextDouble() * 0.02,
                life, 10, life - 10, SMALL, LARGE, SOLID * (0.6f + 0.4f * strength), LIGHT - (LIGHT - DARK) * strength, sprites));
    }

    /**
     * One puff at the foot of an eruption's column: off the vent's lava and gone {@code height} blocks over it, in the
     * ash. {@code driftX}, {@code driftZ}: how it goes sideways, blocks a tick; {@code size}: 1 near, more far off.
     */
    public static void foot(ClientLevel level, double x, double y, double z, double driftX, double driftZ, double height, float size) {
        SpriteSet sprites = LavaSteamParticle.sheet;
        if (sprites == null) return;
        int life = Math.max(20, (int) (height / FOOT_RISE) + 14);
        add(new CraterSmokeParticle(level, x, y, z, driftX, driftZ, 1, 1, FOOT_RISE, life, 5, 18, FOOT_SMALL * size, FOOT_LARGE * size,
                FOOT_SOLID, DARK + 0.12f * level.random.nextFloat(), sprites));
    }

    private static void add(CraterSmokeParticle puff) {
        net.minecraft.client.Minecraft.getInstance().particleEngine.add(puff);
    }
}
