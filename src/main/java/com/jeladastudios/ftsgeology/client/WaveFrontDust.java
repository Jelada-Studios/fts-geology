// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.PuffLayer.Puff;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The eruption's pressure wave as it is seen to come over the land. The wave itself is nothing to look at, a step in the
 * air's pressure; what shows is what it does as it goes by. The wind behind the step lifts the dust of the ground, a low
 * brown band that runs with the front and is left lying behind it: thick over dry and sandy country, thin over wet, none
 * over water, and broken, since the land under it is not even. In damp air the drop in pressure just behind the front
 * cools the air to its dew point for a moment, and a thin pale sheet of cloud stands there and is gone again.
 *
 * <p>Only the part of the front within {@link #SIGHT} blocks of the viewer is drawn, fading as the wave runs out.</p>
 */
final class WaveFrontDust {

    /** The front is drawn this far round the viewer, and half of its dust this close, blocks. */
    private static final double SIGHT = 700, CLOSE = 250;
    /** New puffs a tick, at most; of them for the pale cloud. */
    private static final int MOST = 30, CLOUD_MOST = 8;
    /** The gaps and thick places in the band: this long, blocks. */
    private static final double PATCH = 45;
    /** The dust is carried on behind the front at this share of its speed (the wind behind a shock of some 5 psi). */
    private static final double CARRIED = 0.18;

    private WaveFrontDust() {}

    /**
     * The half of the angle at the vent within which a front {@code front} blocks out is no farther than {@code sight}
     * from a viewer {@code here} blocks out, radians: 0 where none of it is, pi where all of it is.
     */
    static double halfAngle(double front, double here, double sight) {
        if (Math.abs(front - here) >= sight) return 0;
        if (front + here <= sight) return Math.PI;
        return Math.acos(Mth.clamp((front * front + here * here - sight * sight) / (2 * front * here), -1, 1));
    }

    /** How thick the band is at a place along it, 0 to 1, and 0 in its gaps: a smooth wander over {@link #PATCH} blocks. */
    static double thick(double along, long seed) {
        double at = along / PATCH;
        long cell = (long) Math.floor(at);
        double t = at - cell, ease = t * t * (3 - 2 * t);
        double v = Mth.lerp(ease, lot(cell, seed), lot(cell + 1, seed));
        return Mth.clamp((v - 0.3) / 0.5, 0, 1);
    }

    private static double lot(long cell, long seed) {
        long h = (cell * 0x9E3779B97F4A7C15L ^ seed) * 0xD6E8FEB86659FD93L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        return ((h ^ h >>> 32) >>> 11) * 0x1.0p-53;
    }

    /** A tick of the front {@code front} blocks out. */
    static void band(ClientLevel level, CalderaPreviewPacket scene, double front, Vec3 eye) {
        double end = scene.profile().shockReach();
        if (front <= 0 || front >= end) return;
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        double here = Math.hypot(eye.x - ox, eye.z - oz), half = halfAngle(front, here, SIGHT);
        if (half <= 0) return;
        double near = halfAngle(front, here, CLOSE);
        double left = Math.min(1, 1.6 * (1 - front / end)), stride = stride(front);
        double few = ClientCalderaBombs.share() * ClientCalderaBombs.room();
        int dust = (int) ((MOST - CLOUD_MOST) * few), cloud = (int) (CLOUD_MOST * few);
        RandomSource rng = level.getRandom();
        double towards = Math.atan2(eye.z - oz, eye.x - ox);
        for (int k = 0; k < dust + cloud; k++) {
            boolean pale = k >= dust;
            // Half of them where the front is close to the viewer, and most of the rest towards there.
            double arc = near > 0 && (k & 1) == 0 ? near : half, bearing = 0, thick = 0;
            // A gap in the band gets none: another place is tried instead, a few times.
            for (int tries = 0; tries < 4; tries++) {
                bearing = towards + arc * (rng.nextDouble() + rng.nextDouble() - 1);
                thick = thick(bearing * front, scene.seed());
                if (pale || rng.nextDouble() < thick) break;
                thick = 0;
            }
            if (!pale && thick <= 0) continue;
            double out = front - (pale ? 1 + rng.nextDouble() * 2 : rng.nextDouble()) * stride;
            if (out <= 0) continue;
            one(level, eye, rng, ox + Math.cos(bearing) * out, oz + Math.sin(bearing) * out, bearing, stride, left, thick, pale);
        }
    }

    /** How far the front runs in a tick where it is {@code front} blocks out, blocks. */
    private static double stride(double front) {
        double at = CalderaTimeline.waveReaches(front);
        return Math.max(1, CalderaTimeline.waveFront(at + 0.05) - front);
    }

    private static void one(ClientLevel level, Vec3 eye, RandomSource rng, double x, double z, double bearing, double stride,
                            double left, double thick, boolean pale) {
        double ground = ClientCalderaGround.ground(level, x, z);
        if (Double.isNaN(ground) || ground <= level.getSeaLevel()) return;
        int bx = Mth.floor(x), bz = Mth.floor(z);
        // Where the land is not loaded its colour and climate are not known: middling ones.
        double damp = 0.4;
        float[] colour = StrikeDust.colour(level, BlockPos.ZERO, null, false);
        if (ClientCalderaGround.loaded(level, bx >> 4, bz >> 4)) {
            ground = ClientCalderaBombs.landing(level, x, ground, z);
            BlockPos at = new BlockPos(bx, Mth.floor(ground) - 1, bz);
            BlockState top = level.getBlockState(at);
            if (!top.getFluidState().isEmpty()) return;
            damp = Mth.clamp(level.getBiome(at).value().getModifiedClimateSettings().downfall(), 0, 1);
            if (top.is(BlockTags.SAND)) damp *= 0.3;
            colour = StrikeDust.colour(level, at, top, false);
        } else if (!com.jeladastudios.ftsgeology.compat.dh.DhDepth.installed()) {
            // Land past the loaded chunks is drawn by Distant Horizons only: without it the dust hung in the empty sky.
            return;
        }
        if (pale && damp < 0.45) return;
        float from = pale ? 6 + 4 * rng.nextFloat() : 4 + 4 * rng.nextFloat(), to = pale ? from * 1.5f : from * 2.2f;
        double y = ground + (pale ? 5 + 14 * rng.nextDouble() : from * 0.35);
        float seen = ClientCalderaBombs.inSight(level, eye, x, y + from * 0.4, z, from);
        if (seen <= 0.02f) return;
        Puff p = ClientCalderaBombs.add(x, y, z, rng, from, to, pale ? 9 + rng.nextInt(6) : 30 + rng.nextInt(30), 0, 0);
        if (p == null) return;
        double carried = stride * CARRIED * (0.6 + 0.8 * rng.nextDouble());
        p.vx = Math.cos(bearing) * carried;
        p.vz = Math.sin(bearing) * carried;
        p.vy = pale ? 0 : 0.03 + 0.07 * rng.nextDouble();
        p.strength = (float) (left * (pale ? 0.35 * damp : (0.7 + 0.6 * thick) * (1.15 - 0.4 * damp)));
        p.tintR = pale ? 0.88f : colour[0] * 0.90f;
        p.tintG = pale ? 0.90f : colour[1] * 0.84f;
        p.tintB = pale ? 0.93f : colour[2] * 0.76f;
        ClientCalderaBombs.seen(p, seen);
    }
}
