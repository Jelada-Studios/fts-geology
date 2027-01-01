// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.PuffLayer.Puff;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What a volcanic bomb throws up where it comes down.
 *
 * <p>A lump that strikes the ground drives out a skirt of dust. It leaves the foot of the strike fast and low, and the
 * air stops it: the puffs' own drag (PuffLayer.step, a twelfth of their speed a tick) carries each to an even dozen of
 * times its first speed, most of that in the first second, so the skirt opens at once and then stands and thins. It is
 * no ring: the ground gives more dust one way than another, so the puffs are thicker in some directions and run further
 * there ({@link Lobes}, another shape at each strike). A smaller part goes steeply up over the middle. In that, clods of
 * the ground fly out on their own arcs and fall back, near enough to be seen.</p>
 *
 * <p>The dust has the colour of what was struck, mixed into the pale brown of dry dust; off water it is white spray.</p>
 */
final class StrikeDust {

    /** Farther off than this a strike shows nothing, blocks. */
    private static final double SIGHT = 4_000;
    /** Within this a real bomb throws clods and is heard, blocks. */
    private static final double NEAR = 600;
    /** Within this it is heard sharp, and beyond it dull, blocks. */
    private static final double SHARP = 150;
    /** Within this the game's own smoke stands in for the puffs, blocks. */
    private static final double SMOKES = 120;
    /** Within this the ground shakes under the viewer, blocks. */
    private static final double SHAKES = 260;
    /** A puff's whole way as a share of its first speed a tick: 1 / (1 - 0.92), the drag of PuffLayer. */
    private static final double RUN = 12.5;
    /** Dry dust, and spray, red, green, blue. */
    private static final float[] DUST = {0.76f, 0.69f, 0.58f}, SPRAY = {0.86f, 0.89f, 0.91f};

    private StrikeDust() {}

    /** The uneven shape of one strike's skirt: how much of its dust goes each way, 0.2 to 1. */
    record Lobes(double turnA, double turnB, int a, int b) {
        static Lobes of(RandomSource rng) {
            return new Lobes(rng.nextDouble() * Math.PI * 2, rng.nextDouble() * Math.PI * 2, 2 + rng.nextInt(2), 5 + rng.nextInt(3));
        }

        double at(double bearing) {
            return 0.6 + 0.25 * Math.sin(a * bearing + turnA) + 0.15 * Math.sin(b * bearing + turnB);
        }

        /** A bearing, the thick ones oftener. */
        double bearing(RandomSource rng) {
            for (int k = 0; k < 6; k++) {
                double bearing = rng.nextDouble() * Math.PI * 2;
                if (rng.nextDouble() < at(bearing)) return bearing;
            }
            return rng.nextDouble() * Math.PI * 2;
        }
    }

    /** How far out the skirt runs, blocks, for a bomb of {@code size} (0 to 1). */
    static double reach(double size) {
        return 12 + 36 * Math.min(1, size);
    }

    /** How loud a strike is heard {@code distance} blocks off, 0 to 1: louder and farther the bigger, nothing past {@link #NEAR}. */
    static float loudness(double size, double distance) {
        double falls = 150 + 200 * Math.min(1, size);
        return (float) ((0.75 + 0.25 * Math.min(1, size)) / (1 + Math.pow(distance / falls, 1.6)) * Mth.clamp((NEAR - distance) / 150, 0, 1));
    }

    /** Its pitch: lower the bigger the bomb and the farther off, the high part of it lost on the way. */
    static float pitch(double size, double distance) {
        return (float) (1.12 - 0.28 * Math.min(1, size) - 0.22 * Math.min(1, distance / NEAR));
    }

    /**
     * A bomb down at a place.
     *
     * @param bombSize its size, 0 to 1
     * @param distance how far from the eye it struck
     * @param seen     how much of the strike is in sight, 0 to 1: its dust is drawn by it, its sound is not
     * @param real     a bomb of the eruption's own, not one of the shower's
     */
    static void strike(ClientLevel level, double x, double ground, double z, double bombSize, double distance, Vec3 eye,
                       RandomSource rng, float seen, boolean real) {
        if (distance > SIGHT) return;
        BlockPos at = BlockPos.containing(x, ground - 0.5, z);
        BlockState struck = ClientCalderaGround.loaded(level, at.getX() >> 4, at.getZ() >> 4) ? level.getBlockState(at) : null;
        boolean wet = struck != null && !struck.getFluidState().isEmpty();
        if (distance < SMOKES && !wet) smoke(level, x, ground, z, bombSize, distance, rng, real);
        if (seen > 0.02f) skirt(level, at, struck, wet, x, ground, z, bombSize, distance, rng, seen, real);
        if (!real || distance > NEAR) return;
        if (struck != null && !struck.isAir() && !wet) clods(level, at, struck, x, ground, z, bombSize, rng);
        if (distance < SHAKES) {
            double near = 1 - distance / SHAKES;
            float felt = (float) ((0.35 + 1.5 * bombSize) * near * near);
            if (felt > 0.12f) ClientShake.add(felt, 8 + (int) (12 * bombSize), 2.2f);
        }
        heard(x, ground, z, bombSize, distance, eye, rng, distance < SHARP);
        // One close by has a body under its crack.
        if (distance < SHARP) heard(x, ground, z, bombSize, distance, eye, rng, false);
    }

    private static void skirt(ClientLevel level, BlockPos at, BlockState struck, boolean wet, double x, double ground,
                              double z, double size, double distance, RandomSource rng, float seen, boolean real) {
        double few = ClientCalderaBombs.share() * ClientCalderaBombs.room() * (distance > 1_500 ? 0.6 : 1);
        int puffs = Math.max(real ? 5 : 2, (int) Math.round((real ? 26 + 34 * size : 7 + 9 * size) * few));
        float[] colour = colour(level, at, struck, wet);
        Lobes lobes = Lobes.of(rng);
        double reach = reach(size) * (real ? 1 : 0.7);
        float from = (float) (1.8 + 2.6 * size), to = (float) (4.4 + 7.5 * size);
        for (int k = 0; k < puffs; k++) {
            boolean up = k % 4 == 3;
            double bearing = lobes.bearing(rng), way = lobes.at(bearing);
            // The skirt in a band near its own edge, thinner inwards; the middle's dust a third as far out and climbing.
            double run = up ? reach * 0.35 * rng.nextDouble() : reach * way * (0.55 + 0.45 * Math.sqrt(rng.nextDouble()));
            double speed = run / RUN, foot = 0.5 + size * 1.5;
            float grow = 0.8f + 0.5f * rng.nextFloat();
            Puff p = ClientCalderaBombs.add(x + Math.cos(bearing) * foot, ground + from * 0.4, z + Math.sin(bearing) * foot, rng,
                    from * grow, ClientCalderaBombs.grown(from * grow, to * grow, distance), 60 + rng.nextInt(50), 0, 0);
            if (p == null) return;
            p.vx = Math.cos(bearing) * speed;
            p.vz = Math.sin(bearing) * speed;
            p.vy = up ? (0.35 + 0.65 * rng.nextDouble()) * (4 + 12 * size) / RUN : 0.02 + 0.03 * rng.nextDouble();
            p.strength = (float) (0.75 + 0.4 * way);
            float shade = 0.9f + 0.2f * rng.nextFloat();
            p.tintR = colour[0] * shade;
            p.tintG = colour[1] * shade;
            p.tintB = colour[2] * shade;
            ClientCalderaBombs.seen(p, seen);
        }
    }

    /**
     * The skirt close to the eye, in the game's own smoke: the puffs fade out there (PuffLayer). It asks no line of sight,
     * the blocks before it hide it as they do any particle.
     */
    private static void smoke(ClientLevel level, double x, double ground, double z, double size, double distance,
                              RandomSource rng, boolean real) {
        int smoke = (int) ((real ? 26 + 50 * size : 5 + 9 * size) * (1.1 - distance / SMOKES) * thinned());
        Lobes lobes = Lobes.of(rng);
        double reach = reach(size);
        for (int k = 0; k < smoke; k++) {
            double bearing = lobes.bearing(rng), foot = 1 + size * 2, speed = reach * 0.02 * lobes.at(bearing) * rng.nextDouble();
            level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x + Math.cos(bearing) * foot,
                    ground + 0.3, z + Math.sin(bearing) * foot, Math.cos(bearing) * speed, 0.01, Math.sin(bearing) * speed);
        }
    }

    /** The dust's colour: a quarter what was struck, as a map shows it, the rest dry dust's; spray's off water. */
    static float[] colour(ClientLevel level, BlockPos at, BlockState struck, boolean wet) {
        if (wet) return SPRAY;
        if (struck == null || struck.isAir()) return DUST;
        int c = struck.getMapColor(level, at).col;
        float share = 0.25f;
        return new float[]{Mth.lerp(share, DUST[0], (c >> 16 & 255) / 255f), Mth.lerp(share, DUST[1], (c >> 8 & 255) / 255f),
                Mth.lerp(share, DUST[2], (c & 255) / 255f)};
    }

    /** The game's own particle setting: fewer of its particles at each step down. */
    private static double thinned() {
        ParticleStatus status = Minecraft.getInstance().options.particles().get();
        return status == ParticleStatus.ALL ? 1 : status == ParticleStatus.DECREASED ? 0.5 : 0.2;
    }

    /**
     * Lumps of the ground thrown out at 40 to 75 degrees and falling back under their own weight. Made here and not
     * through the level, which gives a block's crumb a speed of its own whatever it is asked for.
     */
    private static void clods(ClientLevel level, BlockPos at, BlockState struck, double x, double ground, double z, double size,
                              RandomSource rng) {
        int clods = (int) ((14 + 46 * size) * thinned());
        for (int k = 0; k < clods; k++) {
            double bearing = rng.nextDouble() * Math.PI * 2, steep = Math.toRadians(40 + 35 * rng.nextDouble());
            double speed = (0.35 + 0.75 * size) * (0.45 + 0.75 * rng.nextDouble());
            Particle clod = new TerrainParticle(level, x + (rng.nextDouble() - 0.5) * (1 + size * 2), ground + 0.4,
                    z + (rng.nextDouble() - 0.5) * (1 + size * 2), 0, 0, 0, struck, at);
            clod.setParticleSpeed(Math.cos(bearing) * Math.cos(steep) * speed, Math.sin(steep) * speed,
                    Math.sin(bearing) * Math.cos(steep) * speed);
            clod.scale((float) (1.6 + 3.2 * size * rng.nextDouble()));
            clod.setLifetime(24 + rng.nextInt(26));
            Minecraft.getInstance().particleEngine.add(clod);
        }
    }

    /**
     * The bang. The game lets a sound fall to nothing a few dozen blocks off, however loud it is asked for, so it is
     * played a few blocks from the ear on the strike's side, as loud as it comes there, and as late as its way takes.
     */
    private static void heard(double x, double y, double z, double size, double distance, Vec3 eye, RandomSource rng,
                              boolean sharp) {
        float loud = loudness(size, distance);
        if (loud < 0.02f) return;
        SoundEvent sound = sharp ? ModSounds.CALDERA_BOMB_NEAR.get() : ModSounds.CALDERA_BOMB_FAR.get();
        double k = distance < 1 ? 0 : Math.min(1, 4 / distance);
        SimpleSoundInstance bang = new SimpleSoundInstance(sound, SoundSource.WEATHER, loud,
                pitch(size, distance) + (rng.nextFloat() - 0.5f) * 0.1f, RandomSource.create(rng.nextLong()),
                eye.x + (x - eye.x) * k, eye.y + (y - eye.y) * k, eye.z + (z - eye.z) * k);
        int delay = (int) (distance / 343 * 20);
        if (delay < 1) Minecraft.getInstance().getSoundManager().play(bang);
        else Minecraft.getInstance().getSoundManager().playDelayed(bang, delay);
    }
}
