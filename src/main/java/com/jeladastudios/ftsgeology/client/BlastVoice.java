// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * An eruption's blast and its bombs as they are heard, put together from the game's own recordings (sounds.json names
 * them: no recording is shipped).
 *
 * <p>The game holds no sound as long and as low as a great eruption's, so it is built: three explosions over each other
 * for the blow itself, and then thunder, played at nearly half its speed, one peal rolling into the next, each softer and
 * lower than the one before ({@link #ROLL}). Nor has it a falling body's whistle: a rush of wind is taken and its pitch
 * let down while it plays ({@link Falling}), as the pitch of something that comes past and down does.</p>
 */
final class BlastVoice {

    /** One peal of the roll: when it begins, ticks after the blow, how loud beside the first and at what pitch. */
    record Peal(int after, float volume, float pitch) {}

    /** The long roll under and after the blow: some half a minute with the last peal's own length. */
    static final Peal[] ROLL = {new Peal(0, 1.0f, 0.80f), new Peal(70, 0.85f, 0.76f), new Peal(160, 0.7f, 0.74f),
            new Peal(270, 0.5f, 0.72f), new Peal(390, 0.3f, 0.72f)};

    private BlastVoice() {}

    /** The pressure wave at the listener, {@code loud} 0 to 1. */
    static void blast(float loud) {
        play(ModSounds.CALDERA_BLAST.get(), loud, 0.85f, 0);
        play(ModSounds.CALDERA_BLAST.get(), loud, 0.76f, 1);
        play(ModSounds.CALDERA_BLAST.get(), loud * 0.8f, 0.72f, 3);
        for (Peal p : ROLL) play(ModSounds.CALDERA_BLAST_DEEP.get(), loud * p.volume(), p.pitch(), p.after());
    }

    /** At the ear itself, coming from nowhere more than elsewhere. */
    private static void play(SoundEvent sound, float volume, float pitch, int delay) {
        SimpleSoundInstance s = new SimpleSoundInstance(sound.getLocation(), SoundSource.WEATHER, volume, pitch,
                RandomSource.create(), false, 0, net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        if (delay < 1) Minecraft.getInstance().getSoundManager().play(s);
        else Minecraft.getInstance().getSoundManager().playDelayed(s, delay);
    }

    /** A bomb of {@code size} coming down at a place {@code distance} blocks off within {@code ticks}. */
    static void whistle(double x, double y, double z, double size, double distance, int ticks) {
        Minecraft.getInstance().getSoundManager().play(new Falling(x, y, z, size, distance, ticks));
    }

    /** How loud a falling bomb's whistle is for a landing this far off, blocks. */
    static float whistleLoudness(double distance) {
        return (float) (Mth.clamp((350 - distance) / 80, 0, 1) / (1 + Math.pow(distance / 130, 1.5)));
    }

    /** The whistle's pitch {@code t} of its way down (0 to 1): high at first, falling faster at the end; lower the bigger. */
    static float whistlePitch(double size, double t) {
        double u = Mth.clamp(t, 0, 1);
        return (float) ((1.25 - 0.4 * Math.min(1, size)) * (1 - 0.35 * u * u));
    }

    /** The whistle: a rush of wind that swells and sinks in pitch, from the side the bomb comes down on. */
    private static final class Falling extends AbstractTickableSoundInstance {
        private final double toX, toY, toZ, size;
        private final float loud;
        private final int ticks;
        private int age;

        Falling(double x, double y, double z, double size, double distance, int ticks) {
            super(ModSounds.CALDERA_BOMB_WHISTLE.get(), SoundSource.WEATHER, RandomSource.create());
            this.toX = x;
            this.toY = y;
            this.toZ = z;
            this.size = size;
            this.loud = whistleLoudness(distance);
            this.ticks = Math.max(1, ticks);
            place();
        }

        private void place() {
            Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = toX - eye.x, dy = toY - eye.y, dz = toZ - eye.z, d = Math.max(1, Math.sqrt(dx * dx + dy * dy + dz * dz));
            double k = Math.min(d, 4) / d;
            x = eye.x + dx * k;
            y = eye.y + dy * k;
            z = eye.z + dz * k;
            double t = (double) age / ticks;
            pitch = whistlePitch(size, t);
            volume = loud * (float) Mth.clamp(0.6 + 0.6 * t, 0, 1);
        }

        @Override
        public void tick() {
            if (++age > ticks) stop();
            else place();
        }
    }
}
