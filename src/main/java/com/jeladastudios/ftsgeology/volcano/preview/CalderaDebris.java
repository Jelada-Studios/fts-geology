// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a pyroclastic current throws of a house as it knocks it down. The current is a cloud of ash and gas running at
 * hundreds of kilometres an hour, heavier than the air: it does not burn a town down so much as push it over, and what it
 * breaks off goes with it. So where CalderaFallout razes a block of wall or roof and someone is near enough to see it
 * ({@link #SEEN} blocks), now and then the block is not simply gone but thrown, as a falling block, outwards from the
 * vent and a little up; it comes down some ten to thirty blocks on, broken, and lies there on the ash or is taken in
 * its turn as the current reaches it. A puff of dust and a crack go with it.
 *
 * <p>Bounded: {@link #PER_TICK} blocks thrown in a tick across the world, a share ({@link #CHANCE}) of what is razed,
 * none where nobody would see it. Nothing is ever dropped as an item.</p>
 */
public final class CalderaDebris {

    private CalderaDebris() {}

    /** How near someone must be for a house's fall to be shown, blocks. */
    static final double SEEN = 192;
    /** The most blocks thrown in one tick, and the share of the razed ones thrown. */
    static final int PER_TICK = 24;
    static final float CHANCE = 0.3f;

    private static long tick = Long.MIN_VALUE;
    private static int used;

    /**
     * The speed a thrown block leaves with, blocks a tick, {outwards, up}, from rolls of 0 to 1: outwards 0.45 to 1.05,
     * up 0.2 to 0.55.
     */
    static double[] speed(double a, double b) {
        return new double[]{0.45 + 0.6 * a, 0.2 + 0.35 * b};
    }

    /**
     * Called as the current razes a full block at {@code at} (already set to air): maybe throws it on, away from the
     * vent at {@code ox, oz}.
     */
    static void toss(ServerLevel level, BlockPos at, BlockState s, double ox, double oz, RandomSource rng) {
        long now = level.getGameTime();
        if (now != tick) {
            tick = now;
            used = 0;
        }
        if (used >= PER_TICK || rng.nextFloat() >= CHANCE) return;
        ServerPlayer near = null;
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(at.getX(), at.getY(), at.getZ()) <= SEEN * SEEN) {
                near = p;
                break;
            }
        }
        // Where the block cannot fly (its chunk not ticking entities) it is simply gone, as before.
        if (near == null || !level.isPositionEntityTicking(at)) return;
        used++;
        double dx = at.getX() + 0.5 - ox, dz = at.getZ() + 0.5 - oz, d = Math.max(1, Math.hypot(dx, dz));
        double[] v = speed(rng.nextDouble(), rng.nextDouble());
        FallingBlockEntity f = FallingBlockEntity.fall(level, at, s);
        f.dropItem = false;
        f.setDeltaMovement(dx / d * v[0] + rng.nextGaussian() * 0.12, v[1], dz / d * v[0] + rng.nextGaussian() * 0.12);
        f.hurtMarked = true;
        if (rng.nextInt(3) == 0) {
            for (ServerPlayer p : level.players()) {
                if (p.distanceToSqr(at.getX(), at.getY(), at.getZ()) <= SEEN * SEEN) {
                    level.sendParticles(p, ParticleTypes.LARGE_SMOKE, true, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5,
                            4, 0.6, 0.6, 0.6, 0.05);
                    level.sendParticles(p, ParticleTypes.CAMPFIRE_COSY_SMOKE, true, at.getX() + 0.5, at.getY() + 0.5,
                            at.getZ() + 0.5, 2, 0.8, 0.4, 0.8, 0.02);
                }
            }
        }
        if (rng.nextInt(6) == 0) {
            level.playSound(null, at, s.getSoundType().getBreakSound(), SoundSource.BLOCKS, 2.5f, 0.6f + rng.nextFloat() * 0.3f);
        }
        if (rng.nextInt(40) == 0) level.playSound(null, at, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 3.0f, 0.5f);
    }

    /** The most blocks a bomb's blow throws in one tick, all bombs together. */
    static final int BURST_PER_TICK = 160;
    private static long burstTick = Long.MIN_VALUE;
    private static int burstUsed;

    /**
     * The speed a block a bomb's blow throws leaves with, blocks a tick, {outwards, up}, from rolls of 0 to 1 and its
     * distance r from where the bomb struck: outwards 0.35 to 0.95, up 0.45 to 1.0, less the further out it stood.
     */
    static double[] burstSpeed(double a, double b, double r) {
        double k = 1 / (1 + 0.12 * r);
        return new double[]{(0.35 + 0.6 * a) * k, (0.45 + 0.55 * b) * (0.5 + 0.5 * k)};
    }

    /**
     * A bomb's blow on a house, seen: the block at {@code at} (a whole one, nothing kept in it) thrown up and out from
     * where the bomb struck, as a falling block, rather than let down where it stood. False where it was not (nobody
     * near enough to see it, too many this tick, a block not to be thrown): the caller brings it down its own way.
     */
    static boolean burst(ServerLevel level, BlockPos at, BlockState s, BlockPos landing, RandomSource rng) {
        long now = level.getGameTime();
        if (now != burstTick) {
            burstTick = now;
            burstUsed = 0;
        }
        if (burstUsed >= BURST_PER_TICK || s.hasBlockEntity() || !s.isCollisionShapeFullBlock(level, at)) return false;
        if (!seen(level, at)) return false;
        double dx = at.getX() - landing.getX(), dz = at.getZ() - landing.getZ(), r = Math.hypot(dx, dz);
        double ux = r < 0.5 ? rng.nextGaussian() : dx / r, uz = r < 0.5 ? rng.nextGaussian() : dz / r;
        double[] u = away(at.getX() + 0.5, at.getZ() + 0.5, ux, uz);
        ux = u[0];
        uz = u[1];
        FallingBlockEntity f = com.jeladastudios.ftsgeology.util.Falls.fall(level, at, s, false);
        if (f == null) return true;
        burstUsed++;
        f.dropItem = false;
        double[] v = burstSpeed(rng.nextDouble(), rng.nextDouble(), r);
        f.setDeltaMovement(ux * v[0] + rng.nextGaussian() * 0.1, v[1], uz * v[0] + rng.nextGaussian() * 0.1);
        f.setHurtsEntities(2.0f, 20);
        f.hurtMarked = true;
        return true;
    }

    /**
     * What is seen where a bomb strikes, near enough to someone: a flash and a burst of glowing spatter, a puff of
     * dark smoke rising from the hole, and a spray of the ground it struck thrown out round it (the bigger the bomb,
     * the more). The crater itself is BombScar's.
     */
    static void impact(ServerLevel level, BlockPos landing, double size, RandomSource rng) {
        if (!seen(level, landing)) return;
        double x = landing.getX() + 0.5, y = landing.getY() + 0.5, z = landing.getZ() + 0.5;
        int n = (int) Math.round(10 + 30 * Math.min(1, size));
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(x, y, z) > SEEN * SEEN) continue;
            level.sendParticles(p, ParticleTypes.EXPLOSION_EMITTER, true, x, y + 1, z, 1, 0, 0, 0, 0);
            level.sendParticles(p, ParticleTypes.LAVA, true, x, y + 1, z, n, 1.2, 0.8, 1.2, 0.5);
            level.sendParticles(p, ParticleTypes.FLAME, true, x, y + 1, z, n, 1.5, 1.0, 1.5, 0.25);
            level.sendParticles(p, ParticleTypes.LARGE_SMOKE, true, x, y + 2, z, n, 2.0, 1.5, 2.0, 0.12);
        }
        level.playSound(null, landing, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 6.0f, 0.55f + rng.nextFloat() * 0.2f);
        // The ground's top, thrown out: copies of the block it struck, for the crater takes the block itself. Natural
        // ground only (soil, sand, gravel, snow, rock; no ore, nothing a player placed), so nothing worth having is
        // made more of, and only where it can fly.
        BlockPos below = landing.below();
        BlockState ground = level.getBlockState(below);
        if (!thrownGround(level, ground, below)) return;
        BlockPos from = landing.above();
        if (!level.getBlockState(from).isAir() || !level.isPositionEntityTicking(from)) return;
        long now = level.getGameTime();
        if (now != burstTick) {
            burstTick = now;
            burstUsed = 0;
        }
        int throwN = Math.min((int) Math.round(4 + 14 * Math.min(1, size)), BURST_PER_TICK - burstUsed);
        for (int i = 0; i < throwN; i++) {
            burstUsed++;
            FallingBlockEntity f = FallingBlockEntity.fall(level, from, ground);
            f.dropItem = false;
            double a = rng.nextDouble() * Math.PI * 2, h = 0.25 + 0.55 * rng.nextDouble();
            double[] u = away(x, z, Math.cos(a), Math.sin(a));
            f.setDeltaMovement(u[0] * h, 0.5 + 0.6 * rng.nextDouble(), u[1] * h);
            f.hurtMarked = true;
        }
    }

    /** Whether a bomb may throw copies of the ground it struck: natural ground, no ore, not a player's block. */
    private static boolean thrownGround(ServerLevel level, BlockState g, BlockPos at) {
        if (g.isAir() || g.hasBlockEntity() || !g.isCollisionShapeFullBlock(level, at) || !g.getFluidState().isEmpty()) return false;
        if (g.is(net.minecraftforge.common.Tags.Blocks.ORES) || g.is(net.minecraftforge.common.Tags.Blocks.STORAGE_BLOCKS)) return false;
        boolean natural = g.is(net.minecraft.tags.BlockTags.DIRT) || g.is(net.minecraft.tags.BlockTags.SAND)
                || g.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) || g.is(net.minecraft.world.level.block.Blocks.GRAVEL)
                || g.is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK) || g.is(net.minecraft.tags.BlockTags.TERRACOTTA)
                || com.jeladastudios.ftsgeology.GeysersMod.MODID.equals(
                        net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(g.getBlock()).getNamespace());
        if (!natural) return false;
        return !com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, at.getX() >> 4, at.getZ() >> 4).contains(at.asLong());
    }

    /** A place thrown blocks keep off (a filmed take's camera), {x, z}; null for none, as in play. */
    static volatile double[] keepClear;

    /**
     * A throw's way {@code ux, uz} from x, z turned aside where it heads within forty degrees of {@link #keepClear}
     * less than thirty-five blocks off: by seventy degrees, away from it. Unchanged otherwise.
     */
    static double[] away(double x, double z, double ux, double uz) {
        double[] c = keepClear;
        double n = Math.hypot(ux, uz);
        if (n < 1e-9) return new double[]{ux, uz};
        ux /= n;
        uz /= n;
        if (c == null) return new double[]{ux, uz};
        double cx = c[0] - x, cz = c[1] - z, d = Math.hypot(cx, cz);
        if (d > 35 || d < 1e-6 || (ux * cx + uz * cz) / d < Math.cos(Math.toRadians(40))) return new double[]{ux, uz};
        double turn = Math.toRadians(70) * (ux * cz - uz * cx > 0 ? -1 : 1);
        double cs = Math.cos(turn), sn = Math.sin(turn);
        return new double[]{ux * cs - uz * sn, ux * sn + uz * cs};
    }

    private static boolean seen(ServerLevel level, BlockPos at) {
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(at.getX(), at.getY(), at.getZ()) <= SEEN * SEEN) return true;
        }
        return false;
    }
}
