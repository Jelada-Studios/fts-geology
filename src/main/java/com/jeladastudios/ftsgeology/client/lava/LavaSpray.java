// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;

/**
 * What a running lava flow throws into the air (round 375, the owner's sixth and eleventh points), drawn by the client
 * alone, near the player and capped, from what the flow's field tells it.
 *
 * <ul>
 * <li><b>The fountain.</b> While the vent pours, lava spatter thrown up over it as high as the server's fountain
 *     ({@code LavaField.fountain}, {@code volcano.lava.Fountain}) and leant a little downwind, as the eruptions' own
 *     fountains are drawn, within {@link #FAR_FOUNTAIN} blocks; with a roar now and then
 *     ({@link VentFountain}). None where an eruption draws its own over the same crater.</li>
 * <li><b>Soot.</b> From the flow's fresh lava (its edge, and columns reached within the last fifteen seconds), where it
 *     scorches what it runs over: small dark smoke carried off with the wind over the vent ({@code LavaField.windX}),
 *     which is the weather's own ({@code weather.Atmosphere}).</li>
 * <li><b>Steam.</b> Where such lava lies beside water or snow: a white puff now and then ({@link
 *     com.jeladastudios.ftsgeology.client.particle.LavaSteamParticle}) that rises and drifts, and the hiss of it,
 *     as lava entering the sea or a stream does (its laze), or melting a snowfield.</li>
 * </ul>
 * Soot and steam look at {@link #SAMPLES} columns a tick at most, in tiles within {@link #FAR_SOOT} blocks.
 */
public final class LavaSpray {

    private LavaSpray() {}

    /** How far off a fountain and soot are drawn, blocks; columns looked at for soot and steam a tick, at most. */
    static final int FAR_FOUNTAIN = 160, FAR_SOOT = 96, SAMPLES = 8;
    /** Ticks after its arrival a column counts as fresh lava, scorching what it covers. */
    static final int FRESH_TICKS = 300;

    static void tick(ClientLevel level, FlowView v, double px, double py, double pz, double now) {
        RandomSource rng = level.random;
        double wx = v.windX / 200.0, wz = v.windZ / 200.0;
        if (v.fountain > 0) fountain(level, v, px, pz, wx, wz, rng);
        int left = SAMPLES;
        double age = now - v.epoch;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (FlowView.Tile t : v.tiles.values()) {
            if (left <= 0) break;
            double cx = (t.tx << 4) + 8 - px, cz = (t.tz << 4) + 8 - pz;
            if (cx * cx + cz * cz > (FAR_SOOT + 12) * (FAR_SOOT + 12)) continue;
            int i = rng.nextInt(256);
            short top = t.next.top[i];
            if (top == FlowView.ABSENT || t.state[i] == LavaContour.OUTSIDE) continue;
            int a = t.next.arrive[i];
            boolean fresh = t.state[i] == LavaContour.CROSSING || (a != FlowView.NOT_EXPECTED && age - a >= 0 && age - a < FRESH_TICKS);
            if (!fresh) continue;
            left--;
            double x = (t.tx << 4) + (i & 15), z = (t.tz << 4) + (i >> 4), y = v.baseY + top / 16.0;
            if (rng.nextInt(2) == 0) {
                // Round 389: one puff in three the large dark smoke, which is seen and drifts off with the wind; the
                // small smoke alone was seen in no frame. Out to 96 blocks (48 before).
                boolean big = rng.nextInt(3) == 0;
                level.addParticle(big ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, true, x + rng.nextDouble(), y + 0.1,
                        z + rng.nextDouble(), wx * (big ? 1.2 : 0.8), 0.02 + rng.nextDouble() * 0.03, wz * (big ? 1.2 : 0.8));
            }
            if (water(level, m, (int) x, (int) Math.floor(y), (int) z)) {
                // The lava's own steam (round 406): it goes by the client's lavaSteam setting and its cap, as the
                // server's does; vanilla's cloud here was drawn with the setting off.
                level.addParticle(com.jeladastudios.ftsgeology.registry.ModParticles.LAVA_STEAM.get(), x + rng.nextDouble(),
                        y + 0.2, z + rng.nextDouble(), wx, 0.07, wz);
                if (rng.nextInt(20) == 0) {
                    level.playLocalSound(x, y, z, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.6f,
                            0.8f + rng.nextFloat() * 0.4f, false);
                }
            }
        }
    }

    /**
     * Whether water lies beside column {@code (x, z)} at height {@code y} or the block under it or over it, or snow
     * the lava melts (round 385: steam off a snowy slope shows the melting).
     */
    private static boolean water(ClientLevel level, BlockPos.MutableBlockPos m, int x, int y, int z) {
        for (int d = 0; d < 4; d++) {
            int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
            for (int dy = -1; dy <= 1; dy++) {
                net.minecraft.world.level.block.state.BlockState s = level.getBlockState(m.set(nx, y + dy, nz));
                if (s.getFluidState().is(FluidTags.WATER) || s.is(net.minecraft.world.level.block.Blocks.SNOW)
                        || s.is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK)
                        || s.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void fountain(ClientLevel level, FlowView v, double px, double pz, double wx, double wz, RandomSource rng) {
        double dx = v.ventX + 0.5 - px, dz = v.ventZ + 0.5 - pz, d = Math.sqrt(dx * dx + dz * dz);
        if (d > FAR_FOUNTAIN) return;
        // An eruption's own fountain plays over this crater: this flow's would stand inside it (round 407).
        if (com.jeladastudios.ftsgeology.client.ClientEruptions.fountainAt(v.ventX, v.ventZ)) return;
        double h = FountainJets.drawn(v.fountain);
        double sx = v.ventX + 0.5, sy = v.ventY + 0.2, sz = v.ventZ + 0.5;
        VentFountain.play(level, new BlockPos(v.ventX, v.ventY, v.ventZ), sx, sy, sz, h, VentFountain.Play.STANDING,
                com.jeladastudios.ftsgeology.client.ClientEruptions.particleSetting(net.minecraft.client.Minecraft.getInstance()), d,
                wx, wz, rng);
        // The vent's fume (round 389): dark smoke rising off the fountain and leant away by the wind, two puffs in three
        // ticks within soot range, so the plume is seen from downhill as well as the fresh lava's own puffs.
        if (d <= FAR_SOOT && rng.nextInt(3) != 0) {
            double top = sy + h * (0.6 + 0.4 * rng.nextDouble());
            level.addParticle(ParticleTypes.LARGE_SMOKE, true, sx + rng.nextGaussian() * 0.6, top, sz + rng.nextGaussian() * 0.6,
                    wx * 1.5, 0.05 + rng.nextDouble() * 0.05, wz * 1.5);
        }
        if (level.getGameTime() % 40L == 0L) {
            level.playLocalSound(sx, sy, sz, SoundEvents.LAVA_AMBIENT, SoundSource.BLOCKS, (float) Math.min(6.0, 1.0 + h / 6.0),
                    0.5f + rng.nextFloat() * 0.2f, true);
        }
    }
}
