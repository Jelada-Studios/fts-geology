package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.network.EruptionPacket;
import com.jeladastudios.ftsgeology.registry.ModParticles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * What a waking volcano shows before it erupts, past the swarm under it and the rumble (VolcanoUnrest): the signs a
 * volcanologist on its flank would see, growing as its waking goes on (EruptionPacket.unrest).
 * <ul>
 *   <li>its fumaroles smoking harder, its crater's plume thickening (ClientEruptions);</li>
 *   <li>from a quarter of the way on, grey ash puffing from the crater now and then, a column some tens of blocks high
 *   drifting off on the wind (the ash emissions that came for weeks before Mount St Helens and Pinatubo);</li>
 *   <li>from halfway on, steam blasts: water over the rising magma flashing to steam and blowing out of the crater,
 *   white and grey, throwing rock out round it, heard far off and felt near (phreatic explosions). The server counts
 *   them and tells each as it comes.</li>
 * </ul>
 * All drawn here with the mod's own particles and the game's; no block is touched.
 */
final class VolcanoSigns {
    private VolcanoSigns() {}

    /** Now and then a grey puff of ash from the crater: more often the further it has woken. A tick at a time. */
    static void ashPuffs(ClientLevel level, EruptionPacket p, double sx, double sy, double sz, double lod, double setting,
                         RandomSource rng) {
        double u = p.unrest();
        if (u < 0.25) return;
        // About one every forty seconds at a quarter, every eight seconds near the end; twice as often before a
        // Plinian eruption.
        double chance = (0.0012 + 0.006 * (u - 0.25)) * (p.plinian() ? 2 : 1);
        if (rng.nextDouble() >= chance) return;
        double up = 0.35 + 0.35 * u;
        // Far off still a puff worth the name, but never past the player's own particle setting.
        int puffs = (int) Math.round((30 + 40 * u) * Math.max(0.4 * setting, lod));
        for (int i = 0; i < puffs; i++) {
            double h = rng.nextDouble();
            level.addParticle(ModParticles.ASH_CLOUD.get(), true, sx + rng.nextGaussian() * 1.2, sy + 1 + h * 6,
                    sz + rng.nextGaussian() * 1.2, p.windX() * 0.03 + rng.nextGaussian() * 0.02, up * (0.6 + 0.6 * h),
                    p.windZ() * 0.03 + rng.nextGaussian() * 0.02);
        }
    }

    /**
     * A steam blast from the crater: a jet of white steam and grey ash shot up fast, rock thrown out round the crater
     * on arcs, a bang heard far off, and the ground shaken for those near. Bigger the bigger the mountain and the
     * further it has woken. Heard and felt as far as it reaches; drawn within the far plane ({@code drawn}) and as the
     * player's particle setting allows ({@code setting}).
     */
    static void blast(ClientLevel level, EruptionPacket p, double setting, double drawn) {
        Vec3 eye = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double sx = p.summit().getX() + 0.5, sy = p.summit().getY() + 1.0, sz = p.summit().getZ() + 0.5;
        double dist = Math.hypot(eye.x - sx, eye.z - sz);
        if (dist > 1100) return;
        RandomSource rng = level.random;
        double size = Math.min(1.6, 0.5 + p.magnitude() / 30.0) * (0.7 + 0.5 * p.unrest()) * (p.plinian() ? 1.3 : 1);
        // Heard far off (the game holds the sound back by distance), felt near.
        level.playLocalSound(sx, sy, sz, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS,
                (float) (24 * size), 0.55f + rng.nextFloat() * 0.1f, true);
        if (dist < 200) ClientShake.add((float) (0.6 * size * (1 - dist / 200)), 18, 2.0f);
        if (dist > drawn) return;
        double lod = setting * (dist < 128 ? 1 : dist < 400 ? 0.7 : 0.45);
        // The jet: white steam and grey ash (cold: no glow of lava in it), fast, leaning with the wind as it slows.
        int jet = (int) (140 * size * lod);
        for (int i = 0; i < jet; i++) {
            double speed = (0.8 + 1.2 * rng.nextDouble()) * size;
            boolean steam = rng.nextInt(2) == 0;
            level.addParticle(steam ? ModParticles.GEYSER_MIST.get() : ModParticles.ASH_CLOUD.get(), true,
                    sx + rng.nextGaussian() * 1.5, sy + rng.nextDouble() * 3, sz + rng.nextGaussian() * 1.5,
                    rng.nextGaussian() * 0.06 + p.windX() * 0.02, steam ? speed : speed * 0.5,
                    rng.nextGaussian() * 0.06 + p.windZ() * 0.02);
        }
        // Ash billowing at its top and spreading.
        int top = (int) (60 * size * lod);
        for (int i = 0; i < top; i++) {
            level.addParticle(ModParticles.ASH_CLOUD.get(), true, sx + rng.nextGaussian() * 4, sy + 12 * size + rng.nextGaussian() * 4,
                    sz + rng.nextGaussian() * 4, rng.nextGaussian() * 0.12 + p.windX() * 0.05, 0.15 + rng.nextDouble() * 0.2,
                    rng.nextGaussian() * 0.12 + p.windZ() * 0.05);
        }
        // Rock torn from the crater's floor, thrown out on arcs (seen near). Made without a speed and given its own after:
        // a particle made with one has it scaled down to a puff's.
        if (dist < 400) {
            BlockParticleOption rock = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.TUFF.defaultBlockState());
            net.minecraft.client.particle.ParticleEngine engine = net.minecraft.client.Minecraft.getInstance().particleEngine;
            int rocks = (int) (70 * size * setting);
            for (int i = 0; i < rocks; i++) {
                double a = rng.nextDouble() * Math.PI * 2, out = 0.2 + 0.6 * rng.nextDouble();
                net.minecraft.client.particle.Particle r = engine.createParticle(rock, sx, sy + 1, sz, 0, 0, 0);
                if (r == null) continue;
                r.setParticleSpeed(Math.cos(a) * out * size, (0.5 + 0.7 * rng.nextDouble()) * size, Math.sin(a) * out * size);
                r.setLifetime(50 + rng.nextInt(40));
            }
        }
    }
}
