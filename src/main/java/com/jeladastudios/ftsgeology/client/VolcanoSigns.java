// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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

    /** The heights over a vent tried for the first one in sight, blocks apart, and how many of them. */
    private static final int CLEAR_STEP = 4, CLEAR_STEPS = 16;
    /** A vent's answer is kept this many ticks. */
    private static final int CLEAR_KEPT = 10;
    /** By vent: the game time it was asked at, and the answer. */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<long[]> CLEAR = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();

    /**
     * How far over a vent its smoke first comes into the viewer's sight, blocks: 0 where the vent itself is seen, -1
     * where nothing up to {@link #CLEAR_STEP} * {@link #CLEAR_STEPS} blocks over it is. The crater's smoke, its ash
     * puffs and its blasts are the game's particles, hidden only by the terrain the game drew: watched from some
     * hundreds of blocks off, with the summit drawn by Distant Horizons (or past the chunks held), what rose inside
     * the crater was drawn on the outer slope of the rim in front of it. So they are made no lower than where the
     * line to the viewer clears the ground (the bombs' own test, ClientVolcanoBombs.inSight, against the loaded
     * chunks and the summit's ground the server sends while it wakes and erupts): the smoke comes up from behind the
     * rim, as it would be seen to. Kept half a second a vent.
     */
    static double clearOver(ClientLevel level, double sx, double sy, double sz) {
        return clearOver(level, sx, sy, sz, CLEAR_STEPS);
    }

    /** The same, tried up to {@code steps} heights: for a blast or a cannon shot, which stand higher than the smoke. */
    static double clearOver(ClientLevel level, double sx, double sy, double sz, int steps) {
        // A vent in the chunks the game draws itself: its own rim hides what rises inside the crater, pixel by pixel,
        // so the smoke and the ash start at the crater mouth. Floored there they rose from a few blocks over it, a
        // column standing off the crater, wherever the line to the floor grazed the near rim.
        if (drawnHere(level, sx, sz)) return 0;
        long key = net.minecraft.core.BlockPos.asLong((int) Math.floor(sx), (int) Math.floor(sy), (int) Math.floor(sz));
        long now = level.getGameTime();
        long[] kept = CLEAR.get(key);
        // A kept "none in sight" answers only one who asks no higher than it was tried.
        if (kept != null && now >= kept[0] && now - kept[0] < CLEAR_KEPT && (kept[1] >= 0 || kept[2] >= steps)) return kept[1];
        int over = -1;
        for (int k = 0; k <= steps; k++) {
            if (ClientVolcanoBombs.inSight(level, sx, sy + 1 + k * CLEAR_STEP, sz, 3) > 0.15f) {
                over = k * CLEAR_STEP;
                break;
            }
        }
        if (CLEAR.size() > 64) CLEAR.clear();
        CLEAR.put(key, new long[]{now, over, steps});
        return over;
    }

    /**
     * Whether the ground at a place is drawn by the game itself: its chunk is held by the client and within the render
     * distance, a chunk short of its edge. Past that the summit is Distant Horizons' or not drawn at all, and hides no
     * particle.
     */
    static boolean drawnHere(ClientLevel level, double x, double z) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        double reach = (mc.options.getEffectiveRenderDistance() - 1) * 16.0;
        if (Math.hypot(eye.x - x, eye.z - z) > reach) return false;
        int cx = (int) Math.floor(x) >> 4, cz = (int) Math.floor(z) >> 4;
        // Not hasChunk: the client answers yes for a chunk it holds no blocks of (the empty chunk).
        return level.getChunkSource().getChunk(cx, cz, net.minecraft.world.level.chunk.ChunkStatus.FULL, false) != null;
    }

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
     * A burst's air wave on its way to the viewer: when it is there, where from, how big the burst was, and whether it
     * rattles the view (not where it comes while the burst's own jolt still runs: the newer shake takes the older's
     * place, and the light rattle cut the jolt short for those nearest the crater).
     */
    private record Wave(long at, double sx, double sy, double sz, boolean cannon, double size, boolean rattles) {}

    private static final java.util.ArrayList<Wave> WAVES = new java.util.ArrayList<>();
    /** The most waves kept on their way at once. */
    private static final int WAVES_MOST = 32;

    /** Nothing carries over into another world. */
    static void clear() {
        CLEAR.clear();
        WAVES.clear();
    }

    /**
     * The waves of bursts that have reached the viewer by now (BurstWave): a deep roll from the mountain's side, under
     * the bang the game has held back as long, and the view rattled lightly. By where the viewer stands now.
     */
    static void tick(ClientLevel level) {
        if (WAVES.isEmpty()) return;
        long now = level.getGameTime();
        Vec3 eye = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        for (java.util.Iterator<Wave> it = WAVES.iterator(); it.hasNext(); ) {
            Wave w = it.next();
            // A clock set back (a world's time changed by hand) lets them go at once.
            if (now < w.at() && w.at() - now < 20 * 60) continue;
            it.remove();
            double dx = w.sx() - eye.x, dy = w.sy() - eye.y, dz = w.sz() - eye.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            float loud = com.jeladastudios.ftsgeology.volcano.BurstWave.loud(dist, w.cannon(), w.size());
            if (loud <= 0.0f) continue;
            // From a few blocks off towards the crater, so it has a side to come from and loses little on the way.
            double k = dist < 1 ? 0 : ROLL_OFF / dist;
            double x = eye.x + dx * k, y = eye.y + dy * k, z = eye.z + dz * k;
            RandomSource rng = level.random;
            if (w.cannon()) {
                level.playLocalSound(x, y, z, com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BLAST.get(),
                        net.minecraft.sounds.SoundSource.BLOCKS, loud, 0.7f + rng.nextFloat() * 0.1f, false);
            }
            level.playLocalSound(x, y, z, net.minecraft.sounds.SoundEvents.LIGHTNING_BOLT_THUNDER, net.minecraft.sounds.SoundSource.BLOCKS,
                    loud * (w.cannon() ? 0.6f : 0.5f), (w.cannon() ? 0.5f : 0.65f) + rng.nextFloat() * 0.08f, false);
            float rattle = com.jeladastudios.ftsgeology.volcano.BurstWave.rattle(dist, w.cannon(), w.size());
            if (w.rattles() && rattle > 0.02f) ClientShake.add(rattle, w.cannon() ? 16 : 8, 3.0f);
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Burst wave from {} blocks off: roll {}, rattle {}", (int) dist, loud, rattle);
        }
    }

    /** How far from the viewer, towards the crater, a wave's roll is played, blocks. */
    private static final double ROLL_OFF = 3.0;

    /**
     * A burst of an erupting volcano (EruptionStyle), told by the core as it throws its bombs. A Strombolian burst: a
     * spray of glowing lava thrown up some tens of blocks with a sharp bang and a small dark puff. A Vulcanian blast: a
     * cannon shot, a dense black column of ash punched up fast and billowing out at its top, heard and felt much further.
     */
    static void burst(ClientLevel level, EruptionPacket p, double setting, double drawn) {
        Vec3 eye = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double sx = p.vent().getX() + 0.5, sy = p.vent().getY() + 1.0, sz = p.vent().getZ() + 0.5;
        double dist = Math.hypot(eye.x - sx, eye.z - sz);
        if (dist > 1100) return;
        RandomSource rng = level.random;
        boolean cannon = p.eruptionStyle() == com.jeladastudios.ftsgeology.volcano.EruptionStyle.VULCANIAN;
        double size = Math.min(1.8, 0.5 + p.magnitude() / 24.0) * (cannon ? 1.4 : 0.8);
        level.playLocalSound(sx, sy, sz, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS,
                (float) ((cannon ? 36 : 14) * size), (cannon ? 0.45f : 0.8f) + rng.nextFloat() * 0.1f, true);
        double felt = cannon ? 320 : 120;
        int jolt = cannon ? 24 : 10;
        if (dist < felt) ClientShake.add((float) ((cannon ? 0.9 : 0.4) * size * (1 - dist / felt)), jolt, 2.0f);
        // Its air wave, there when the bang is (BurstWave).
        if (dist < com.jeladastudios.ftsgeology.volcano.BurstWave.heard(cannon) && WAVES.size() < WAVES_MOST) {
            int delay = com.jeladastudios.ftsgeology.volcano.BurstWave.delay(dist);
            WAVES.add(new Wave(level.getGameTime() + delay, sx, sy, sz, cannon, size, delay >= jolt));
        }
        if (dist > drawn) return;
        double near = ClientEruptions.near(dist);
        double lod = setting * (near < 128 ? 1 : near < 400 ? 0.7 : 0.45);
        // Glowing lava thrown up and out: most of a Strombolian burst, the foot of a Vulcanian one. Not where the vent is
        // out of sight: the game's particles are hidden only by the terrain it drew itself, and past the chunks held, or
        // behind Distant Horizons' hills, the glowing spray stood in front of the hill it was behind. One test of the
        // line to the vent, against the ground the bombs' trails are hidden behind (ClientVolcanoBombs).
        // A vent in the chunks the game draws itself needs none: its own rim hides the foot of the spray pixel by pixel,
        // and one watching from under the rim saw nothing of a burst that stood well over it.
        boolean ventSeen = drawnHere(level, sx, sz) || ClientVolcanoBombs.inSight(level, sx, sy + 2, sz, 3) > 0.15f;
        // Since round 407 a fan of short jets of the fountains' small drops (VentFountain.burst), over half a second.
        if (ventSeen) {
            com.jeladastudios.ftsgeology.client.lava.VentFountain.burst(level, p.summit(), sx, sy, sz, (cannon ? 14 : 24) * Math.min(1.3, size) + 4,
                    (cannon ? 160 : 420) * size * setting * com.jeladastudios.ftsgeology.client.lava.FountainJets.detail(near), rng);
        }
        // The ash: a small dark puff, or the column of a cannon shot with its head billowing; from where the vent's air
        // comes into sight (clearOver), nothing where none of it does.
        // Only floored there: what stands higher anyway (the column's upper part, a cannon shot's head) stays where it is.
        // Where the shaded cloud draws this vent's column (ClientCalderaPreview.drawsSummit) the column is the cloud's:
        // a second one of puffs and black smoke beside it is left out, and only the lava and the bombs fly.
        if (ClientCalderaPreview.drawsSummit(p.summit().above(), level.getGameTime())) return;
        double clear = ventSeen ? 0 : clearOver(level, sx, sy, sz, cannon ? 48 : CLEAR_STEPS);
        if (clear < 0) return;
        double foot = sy + clear;
        int ash = (int) ((cannon ? 220 : 40) * size * lod);
        // The dark ash of either from over the lava the vent throws (round 409, ClientEruptions.ashFoot).
        double low = ClientEruptions.ashFoot(p.eruptionStyle(), p.magnitude());
        // A Strombolian burst's puff comes up downwind of its lava, as its smoke does: over it, it hid the spray.
        double[] beside = cannon ? new double[2] : ClientEruptions.besideJets(level, p, sx, sy, sz);
        for (int i = 0; i < ash; i++) {
            double h = rng.nextDouble();
            level.addParticle(ModParticles.ASH_CLOUD.get(), true, sx + beside[0] + rng.nextGaussian() * (cannon ? 2.5 : 1.5),
                    Math.max(foot, sy + low + h * (cannon ? 14 : 5)), sz + beside[1] + rng.nextGaussian() * (cannon ? 2.5 : 1.5),
                    p.windX() * 0.03 + rng.nextGaussian() * 0.04, (cannon ? 0.5 + 1.0 * h : 0.2 + 0.3 * h) * size,
                    p.windZ() * 0.03 + rng.nextGaussian() * 0.04);
        }
        if (cannon) {
            int head = (int) (120 * size * lod);
            for (int i = 0; i < head; i++) {
                level.addParticle(ModParticles.VOLCANIC_SMOKE.get(), true, sx + rng.nextGaussian() * 5,
                        Math.max(foot, sy + 22 * size + rng.nextGaussian() * 5),
                        sz + rng.nextGaussian() * 5, rng.nextGaussian() * 0.16 + p.windX() * 0.06, 0.2 + rng.nextDouble() * 0.25,
                        rng.nextGaussian() * 0.16 + p.windZ() * 0.06);
            }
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
        double sx = p.vent().getX() + 0.5, sy = p.vent().getY() + 1.0, sz = p.vent().getZ() + 0.5;
        double dist = Math.hypot(eye.x - sx, eye.z - sz);
        if (dist > 1100) return;
        RandomSource rng = level.random;
        double size = Math.min(1.6, 0.5 + p.magnitude() / 30.0) * (0.7 + 0.5 * p.unrest()) * (p.plinian() ? 1.3 : 1);
        // Heard far off (the game holds the sound back by distance), felt near.
        level.playLocalSound(sx, sy, sz, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS,
                (float) (24 * size), 0.55f + rng.nextFloat() * 0.1f, true);
        if (dist < 200) ClientShake.add((float) (0.6 * size * (1 - dist / 200)), 18, 2.0f);
        if (dist > drawn) return;
        double near = ClientEruptions.near(dist);
        double lod = setting * (near < 128 ? 1 : near < 400 ? 0.7 : 0.45);
        // The jet: white steam and grey ash (cold: no glow of lava in it), fast, leaning with the wind as it slows. From
        // where the vent's air comes into sight (clearOver), nothing where none of it does.
        // Only floored there: the ash at its top stays where it is, and no rock is thrown from a floor out of sight.
        double clear = clearOver(level, sx, sy, sz, 22);
        if (clear < 0) return;
        double foot = sy + clear;
        int jet = (int) (140 * size * lod);
        for (int i = 0; i < jet; i++) {
            double speed = (0.8 + 1.2 * rng.nextDouble()) * size;
            boolean steam = rng.nextInt(2) == 0;
            level.addParticle(steam ? ModParticles.GEYSER_MIST.get() : ModParticles.ASH_CLOUD.get(), true,
                    sx + rng.nextGaussian() * 1.5, Math.max(foot, sy + rng.nextDouble() * 3), sz + rng.nextGaussian() * 1.5,
                    rng.nextGaussian() * 0.06 + p.windX() * 0.02, steam ? speed : speed * 0.5,
                    rng.nextGaussian() * 0.06 + p.windZ() * 0.02);
        }
        // Ash billowing at its top and spreading.
        int top = (int) (60 * size * lod);
        for (int i = 0; i < top; i++) {
            level.addParticle(ModParticles.ASH_CLOUD.get(), true, sx + rng.nextGaussian() * 4,
                    Math.max(foot, sy + 12 * size + rng.nextGaussian() * 4),
                    sz + rng.nextGaussian() * 4, rng.nextGaussian() * 0.12 + p.windX() * 0.05, 0.15 + rng.nextDouble() * 0.2,
                    rng.nextGaussian() * 0.12 + p.windZ() * 0.05);
        }
        // Rock torn from the crater's floor, thrown out on arcs (seen near). Made without a speed and given its own after:
        // a particle made with one has it scaled down to a puff's.
        if (near < 400 && clear == 0) {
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
