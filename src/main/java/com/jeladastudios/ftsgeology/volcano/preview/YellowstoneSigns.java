package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.worldgen.ExplosionCraters;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a player at Yellowstone sees coming before the eruption, as its unrest grows (YellowstoneUnrest's progress, 0 to
 * 1), besides the swarms of small quakes: from a third of the way, the ground of the caldera sinks here and there a block
 * or three, in round hollows a few blocks across; from three fifths, a hot spring now and then blows its top, a crater
 * of steam and rubble in a geyser basin (a hydrothermal explosion, as the real basins have had); in the last days, at
 * the places along the ring where the vents will open, the ground is hot enough to melt through: small pools of lava,
 * spattering, throwing the odd clot of rock.
 *
 * <p>Only near players on loaded ground: a sign every two and a half minutes at first, then every minute.
 * The ring vents retain their pools; brief local fissure spatter uses particles alone.</p>
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class YellowstoneSigns {

    private YellowstoneSigns() {}

    /** From how far into the unrest each sign comes. */
    static final double SINK_FROM = 0.3, CRATER_FROM = 0.6, SPATTER_FROM = 0.85;
    /** How near a player must be for a vent to spatter, blocks. */
    private static final int SPATTER_NEAR = 64;
    private static final int FLAGS = Block.UPDATE_ALL;

    private static long lastSink = Long.MIN_VALUE, lastCrater = Long.MIN_VALUE;
    /** The vents whose pools are laid, by their place. */
    private static final LongSet LAID = new LongOpenHashSet();

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        reset();
    }

    /** Forgets what was laid, as the eruption comes or the server stops. */
    static void reset() {
        lastSink = lastCrater = Long.MIN_VALUE;
        LAID.clear();
    }

    /** Once a second while the unrest runs. Nothing is done to the ground where the eruption's impacts are off. */
    static void tick(ServerLevel level, ReliefYellowstone.Site site, double progress) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.CALDERA_PREVIEW_IMPACTS.get()) return;
        long now = level.getGameTime();
        // Clocks of another world, or of before a time set back, are not this one's.
        if (lastSink > now) lastSink = Long.MIN_VALUE;
        if (lastCrater > now) lastCrater = Long.MIN_VALUE;
        RandomSource rng = level.getRandom();
        long gap = YellowstoneGeyserRules.signGap(progress);
        // Explicit sentinel checks avoid signed overflow on the first event.
        if (progress >= SINK_FROM && (lastSink == Long.MIN_VALUE || now - lastSink >= gap)) {
            int[] at = spotNear(level, site, rng, 10, 40, false);
            if (at != null) {
                boolean made = progress >= CRATER_FROM && rng.nextBoolean()
                        ? crater(level, at[0], at[1], 4 + rng.nextInt(3))
                        : sink(level, at[0], at[1], 3 + rng.nextInt(3), 1 + rng.nextInt(2));
                if (made) lastSink = lastCrater = now;
            }
        }
        if (progress >= SPATTER_FROM) {
            spatter(level, site, rng);
            // Short-lived local spatter is visual: no lasting lava pool or lava update job.
            if (now % 400 == 0) {
                int[] at = spotNear(level, site, rng, 20, 60, false);
                if (at != null && safe(level, at[0], at[1], 3)) {
                    int g = TerrainProbe.groundY(level, at[0], at[1]);
                    level.sendParticles(ParticleTypes.LAVA, at[0] + 0.5, g + 1.0, at[1] + 0.5, 20, 1.5, 0.3, 0.4, 0);
                    level.sendParticles(ParticleTypes.LARGE_SMOKE, at[0] + 0.5, g + 1.0, at[1] + 0.5, 12, 1.5, 0.5, 0.4, 0.03);
                    level.playSound(null, at[0], g, at[1], SoundEvents.LAVA_POP, SoundSource.BLOCKS, 3, 0.7f);
                }
            }
        }
    }

    /** Bounded loaded block-entity lists, never a vertical block scan or a chunk load. */
    private static boolean safe(ServerLevel level, int x, int z, int reach) {
        if (!areaLoaded(level, x, z, reach + 8)) return false;
        // Not under anyone: a player (or a villager, a horse) standing within its reach.
        if (!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new net.minecraft.world.phys.AABB(
                x - reach - 2, level.getMinBuildHeight(), z - reach - 2, x + reach + 3, level.getMaxBuildHeight(),
                z + reach + 3)).isEmpty()) return false;
        for (int cx = (x - reach - 8) >> 4; cx <= (x + reach + 8) >> 4; cx++) {
            for (int cz = (z - reach - 8) >> 4; cz <= (z + reach + 8) >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return false;
                for (var be : chunk.getBlockEntities().values()) {
                    var at = be.getBlockPos();
                    if (!YellowstoneGeyserRules.safeSpacing(Math.hypot(at.getX() - x, at.getZ() - z), reach)) return false;
                }
                for (long at : PlayerBuilt.inChunk(level, cx, cz)) {
                    if (Math.abs(BlockPos.getX(at) - x) <= reach && Math.abs(BlockPos.getZ(at) - z) <= reach) return false;
                }
            }
        }
        return true;
    }

    /**
     * A place for a sign: within the caldera's ring, {@code near} to {@code far} blocks from a player there, on loaded
     * ground; in a geyser basin if asked. Null when there is none this time.
     */
    private static int[] spotNear(ServerLevel level, ReliefYellowstone.Site site, RandomSource rng, int near, int far,
                                  boolean basin) {
        var players = level.players();
        if (players.isEmpty()) return null;
        ServerPlayer p = players.get(rng.nextInt(players.size()));
        if (p.isSpectator()) return null;
        for (int tries = 0; tries < 6; tries++) {
            double a = rng.nextDouble() * Math.PI * 2, d = near + rng.nextDouble() * (far - near);
            int x = (int) Math.floor(p.getX() + Math.cos(a) * d), z = (int) Math.floor(p.getZ() + Math.sin(a) * d);
            double[] l = ReliefYellowstone.local(x, z);
            if (l == null || l[2] >= 0.95) continue;
            if (basin && ReliefYellowstone.thermal(x, z) < 0.4) continue;
            if (!areaLoaded(level, x, z, 16)) continue;
            return new int[]{x, z};
        }
        return null;
    }

    private static boolean areaLoaded(ServerLevel level, int x, int z, int r) {
        for (int dx = -r; dx <= r; dx += 16) {
            for (int dz = -r; dz <= r; dz += 16) {
                if (!Loaded.at(level, new BlockPos(x + dx, 64, z + dz))) return false;
            }
        }
        return Loaded.at(level, new BlockPos(x + r, 64, z + r));
    }

    /**
     * A round hollow: the ground's top few blocks let down, most in the middle. Nothing a player built, nothing under
     * water, nothing with contents is moved.
     */
    static boolean sink(ServerLevel level, int x, int z, int r, int depth) {
        if (!safe(level, x, z, r)) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState[] column = new BlockState[6];
        int moved = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double f = (dx * dx + dz * dz) / (double) (r * r);
                if (f > 1) continue;
                int drop = (int) Math.round(depth * (1 - f));
                if (drop <= 0) continue;
                int px = x + dx, pz = z + dz;
                int top = TerrainProbe.groundY(level, px, pz);
                if (top == Integer.MIN_VALUE || TerrainProbe.hasFluidAbove(level, px, pz)) continue;
                boolean ok = true;
                // Every block the move writes over is checked, down to where the column's foot lands.
                for (int k = 0; k < column.length + drop; k++) {
                    BlockState s = level.getBlockState(m.set(px, top + 2 - k, pz));
                    if (s.hasBlockEntity() || s.is(Blocks.BEDROCK) || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(s) || !s.getFluidState().isEmpty()
                            || PlayerBuilt.contains(level, m) || (k < 2 && TerrainProbe.isTreePart(s))) {
                        ok = false;
                        break;
                    }
                    if (k < column.length) column[k] = s;
                }
                if (!ok) continue;
                // The column from two over its top down, laid again `drop` blocks lower, air over it.
                for (int k = 0; k < column.length; k++) {
                    level.setBlock(m.set(px, top + 2 - k - drop, pz), column[k], FLAGS);
                }
                for (int y = top + 2 - drop + 1; y <= top + 2; y++) level.setBlock(m.set(px, y, pz), Blocks.AIR.defaultBlockState(), FLAGS);
                moved++;
            }
        }
        if (moved == 0) return false;
        int g = TerrainProbe.groundY(level, x, z);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x + 0.5, g + 1.0, z + 0.5, 12, r * 0.4, 0.3, r * 0.4, 0.01);
        level.sendParticles(ParticleTypes.CLOUD, x + 0.5, g + 1.5, z + 0.5, 35, r * 0.4, 1.0, r * 0.4, 0.04);
        level.playSound(null, x + 0.5, g, z + 0.5, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 4, 0.7f);
        level.playSound(null, x + 0.5, g, z + 0.5, SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 2.0f, 0.5f);
        GeysersMod.LOGGER.info("Yellowstone: the ground sank at {} {} ({} columns)", x, z, moved);
        return true;
    }

    /** A hydrothermal explosion: a crater blown in a geyser basin, with the steam and the bang. */
    static boolean crater(ServerLevel level, int x, int z, int r) {
        // Never where a player has built: the blast would take it with the ground.
        int reach = r * 2 + 2;
        if (!safe(level, x, z, reach)) return false;
        for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
            for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                for (long p : PlayerBuilt.inChunk(level, cx, cz)) {
                    if (Math.abs(BlockPos.getX(p) - x) <= reach && Math.abs(BlockPos.getZ(p) - z) <= reach) return false;
                }
            }
        }
        level.playSound(null, x + 0.5, TerrainProbe.groundY(level, x, z), z + 0.5, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 4, 0.7f);
        if (!ExplosionCraters.placeAt(level, x, z, r)) return false;
        int g = TerrainProbe.groundY(level, x, z);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x + 0.5, g + 2.0, z + 0.5, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CLOUD, x + 0.5, g + 3.0, z + 0.5, 60, r * 0.5, 4.0, r * 0.5, 0.08);
        level.playSound(null, x + 0.5, g, z + 0.5, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 6.0f, 0.6f);
        GeysersMod.LOGGER.info("Yellowstone: a hydrothermal explosion at {} {} (radius {})", x, z, r);
        return true;
    }

    /**
     * The vents to come, near a player: a small pool of lava laid once where each will open, then spattering while
     * someone is near, and now and then a clot thrown out.
     */
    private static void spatter(ServerLevel level, ReliefYellowstone.Site site, RandomSource rng) {
        float[] ring = CalderaPreview.yellowstoneRing(site);
        long seed = SeedHash.hash(level.getSeed(), site.x(), site.z(), 0xCA1DE7AL);
        for (int i = 0; i < 4; i++) {
            double[] v = CalderaScene.vent(seed, i, ring[0], ring[1]);
            int x = site.x() + (int) Math.round(v[0]), z = site.z() + (int) Math.round(v[1]);
            BlockPos at = new BlockPos(x, 64, z);
            if (!Loaded.at(level, at) || !anyNear(level, x, z)) continue;
            int g = TerrainProbe.groundY(level, x, z);
            if (g == Integer.MIN_VALUE) continue;
            // Laid once; after a restart, not again where its lava or magma already lies.
            BlockState here = level.getBlockState(new BlockPos(x, g, z));
            boolean already = here.is(Blocks.MAGMA_BLOCK) || here.is(Blocks.LAVA)
                    || !level.getBlockState(new BlockPos(x, g + 1, z)).getFluidState().isEmpty();
            if (!safe(level, x, z, 3)) continue;
            if (LAID.add(at.asLong()) && !already) {
                BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int pg = TerrainProbe.groundY(level, x + dx, z + dz);
                        if (pg == Integer.MIN_VALUE || PlayerBuilt.contains(level, m.set(x + dx, pg, z + dz))) continue;
                        TerrainProbe.clearVegetation(level, x + dx, pg, z + dz, 2);
                        level.setBlock(m.set(x + dx, pg, z + dz), Blocks.LAVA.defaultBlockState(), FLAGS);
                        level.setBlock(m.set(x + dx, pg - 1, z + dz), Blocks.MAGMA_BLOCK.defaultBlockState(), FLAGS);
                    }
                }
                GeysersMod.LOGGER.info("Yellowstone: lava broke through at {} {}", x, z);
            }
            level.sendParticles(ParticleTypes.LAVA, x + 0.5, g + 1.0, z + 0.5, 4 + rng.nextInt(4), 0.6, 0.2, 0.6, 0.0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, x + 0.5, g + 1.5, z + 0.5, 3, 0.5, 0.5, 0.5, 0.02);
            if (rng.nextInt(4) == 0) level.playSound(null, x + 0.5, g, z + 0.5, SoundEvents.LAVA_POP, SoundSource.BLOCKS, 2.0f, 0.8f);
            if (rng.nextInt(20) == 0) VolcanoEruption.throwBomb(level, new BlockPos(x, g, z), 1, 1);
        }
    }

    private static boolean anyNear(ServerLevel level, int x, int z) {
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) continue;
            if (Math.hypot(p.getX() - x, p.getZ() - z) <= SPATTER_NEAR) return true;
        }
        return false;
    }
}
