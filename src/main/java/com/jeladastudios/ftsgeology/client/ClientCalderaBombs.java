package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.particle.GeothermalParticles;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaScene;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The caldera preview's particles, a game tick at a time.
 *
 * <p>The volcanic bombs: each is a glowing lump on its arc, and every tick it leaves puffs behind it along the way it
 * flew that tick ({@link GeothermalParticles.TrailPuff}): hot and orange for a moment, then dark smoke that swells and
 * thins, so the trail is a ragged smoky streak, fire-tinged at the bomb's end, as in the films. A landing throws up a
 * last few puffs. The puffs are bigger the farther off they are, so a trail kilometres away still reads.</p>
 *
 * <p>And the dust the pressure wave raises where it passes the viewer: the ground smokes up behind its front and the
 * dust is blown on outwards.</p>
 */
final class ClientCalderaBombs {

    /** At most this many trail puffs in a tick, all bombs together. */
    private static final int PUFFS_PER_TICK = 160;
    /** Bombs farther off than this are not drawn, blocks. */
    private static final double SIGHT = 9_000;

    private static long listSeed = Long.MIN_VALUE;
    private static List<CalderaScene.Bomb> list = List.of();

    private ClientCalderaBombs() {}

    static void tick(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 eye) {
        if (!GeothermalParticles.TrailPuff.ready()) return;
        if (scene.seed() != listSeed) {
            list = CalderaScene.bombs(scene.seed(), CalderaTimeline.IGNITION_TICK / 20.0);
            listSeed = scene.seed();
        }
        double ox = scene.origin().getX() + 0.5, oy = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        RandomSource rng = level.getRandom();
        int budget = PUFFS_PER_TICK;
        double step = 0.05;
        for (CalderaScene.Bomb bomb : list) {
            if (budget <= 0) break;
            double t = seconds - bomb.start();
            if (t <= 0 || t > bomb.flight() + step) continue;
            double[] now = bomb.at(Math.min(t, bomb.flight()));
            double x = ox + now[0], y = oy + now[1], z = oz + now[2];
            double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
            if (distance > SIGHT) continue;
            float size = (float) Math.max(5, distance * 0.006);
            if (t > bomb.flight()) {
                // Landed: a last burst of dust and smoke where it struck.
                for (int k = 0; k < 4 && budget > 0; k++, budget--) {
                    puff(level, x, y + size * 0.5, z, rng, size * 1.6f, size * 5f, 120, 0.06f, 0.12);
                }
                continue;
            }
            double[] before = bomb.at(Math.max(0, t - step));
            double bx = ox + before[0], by = oy + before[1], bz = oz + before[2];
            double run = Math.sqrt((x - bx) * (x - bx) + (y - by) * (y - by) + (z - bz) * (z - bz));
            int puffs = Math.min(3, 1 + (int) (run / (size * 0.7)));
            for (int k = 0; k < puffs && budget > 0; k++, budget--) {
                double f = (k + rng.nextDouble()) / puffs;
                float grow = 3.5f + rng.nextFloat() * 3f;
                puff(level, bx + (x - bx) * f, by + (y - by) * f, bz + (z - bz) * f, rng, size, size * grow,
                        60 + rng.nextInt(50), 0.2f, 0.05);
            }
            // The bomb itself, glowing: a short-lived bright puff at its place each tick.
            Minecraft.getInstance().particleEngine.add(new GeothermalParticles.TrailPuff(level, x, y, z, 0, 0, 0,
                    size * 1.6f, size * 1.2f, 2, 1f));
        }
    }

    private static void puff(ClientLevel level, double x, double y, double z, RandomSource rng, float from, float to,
                             int life, float hot, double spread) {
        Minecraft.getInstance().particleEngine.add(new GeothermalParticles.TrailPuff(level, x, y, z,
                (rng.nextDouble() - 0.5) * spread * from, 0.015 * from, (rng.nextDouble() - 0.5) * spread * from,
                from, to, life, hot));
    }

    /**
     * The dust the pressure wave raises round the viewer as its front goes by: for some seconds after it passes, the
     * ground just behind the front smokes up and the dust is carried on outwards.
     */
    static void dust(ClientLevel level, CalderaPreviewPacket scene, double blastSeconds, Vec3 eye) {
        if (blastSeconds <= 0) return;
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        double front = blastSeconds * CalderaTimeline.WAVE_BLOCKS_PER_SECOND;
        double here = Math.hypot(eye.x - ox, eye.z - oz);
        // From when the front is just short of the viewer till it is some way past.
        if (front < here - 60 || front > here + 260) return;
        RandomSource rng = level.getRandom();
        for (int k = 0; k < 5; k++) {
            double a = rng.nextDouble() * Math.PI * 2, r = 12 + rng.nextDouble() * 110;
            double x = eye.x + Math.cos(a) * r, z = eye.z + Math.sin(a) * r;
            double from = Math.hypot(x - ox, z - oz);
            if (from > front || from < front - 140) continue;      // just behind the front, where it has passed
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) + 0.3;
            double ux = (x - ox) / Math.max(1, from), uz = (z - oz) / Math.max(1, from);
            double push = 0.25 + rng.nextDouble() * 0.25;
            if (GeothermalParticles.TrailPuff.ready()) {
                float size = 3f + rng.nextFloat() * 3f;
                Minecraft.getInstance().particleEngine.add(new GeothermalParticles.TrailPuff(level, x, y + size * 0.4, z,
                        ux * push * 2, 0.05 + rng.nextDouble() * 0.08, uz * push * 2, size, size * 3.5f,
                        120 + rng.nextInt(80), 0f));
            }
            if (rng.nextInt(3) == 0) {
                level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, y, z,
                        ux * push * 0.5, 0.02, uz * push * 0.5);
            }
        }
    }
}
