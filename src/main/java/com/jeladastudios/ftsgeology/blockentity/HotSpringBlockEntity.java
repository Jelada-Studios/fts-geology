// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.blockentity;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * The warm heart of a hot spring. It doesn't erupt - it just sits under a pool and:
 * <ul>
 *   <li>wisps steam off the water surface,</li>
 *   <li>keeps anything soaking in the pool from freezing, and (optionally) grants brief
 *       Regeneration - a cosy place to warm up,</li>
 *   <li>melts nearby snow and ice, carving a thawed micro-oasis around itself.</li>
 * </ul>
 *
 * <p><b>Tough As Nails:</b> the generated pool hides a lava/magma heat source a couple blocks
 * below the floor. TAN already treats nearby lava/magma as warm, so soaking in the pool raises
 * your body temperature there with no code dependency on TAN at all.</p>
 */
public class HotSpringBlockEntity extends BlockEntity {

    public HotSpringBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.HOT_SPRING.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, HotSpringBlockEntity be) {
        if (!(level instanceof ServerLevel server)) return;
        long time = server.getGameTime();

        // The bed does not watch its own pool any more.
        //
        // It used to, and used to ask for a repair when it went dry. That whole path is gone: the
        // mineral water line underneath is what knows a spring exists, it checks its own vent every
        // couple of seconds, and it grows a new pool when there is none. A bed reporting upwards was
        // an extra way to say the same thing, and it produced its own bugs - a bed buried under a
        // newer one shouted that it was dry for the life of the world.

        // The steam over the pool is drawn by each player's own game (clientTick): sent from here it was a packet to
        // every player near every bed several times a second, and a server knows nothing of night or rain on a screen.

        // The gas the water brings up, once every five seconds: a little carbon dioxide and a trace of hydrogen
        // sulphide over the pool, the rotten-egg smell of a hot spring, more over a restless volcano.
        if (time % 100L == 0L && com.jeladastudios.ftsgeology.gas.GasConfig.ENABLED.get()) {
            com.jeladastudios.ftsgeology.gas.world.GasManager gas = com.jeladastudios.ftsgeology.gas.world.GasManager.get(server);
            if (gas.simulated(pos.getX(), pos.getZ())) {
                BlockPos surface = waterTop(server, pos);
                if (surface != null) {
                    double unrest = com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.near(server, pos);
                    com.jeladastudios.ftsgeology.gas.GasMix breath = new com.jeladastudios.ftsgeology.gas.GasMix();
                    breath.add(com.jeladastudios.ftsgeology.gas.Gas.CARBON_DIOXIDE, 0.3 * (1.0 + 3.0 * unrest));
                    breath.add(com.jeladastudios.ftsgeology.gas.Gas.HYDROGEN_SULFIDE, 0.0004 * (1.0 + 3.0 * unrest));
                    gas.release(surface, breath);
                }
            }
        }

        // Warmth + thaw, once a second.
        if (time % 20L == 0L) {
            int r = GeyserConfig.HOT_SPRING_RADIUS.get();
            // A bed at the foot of a funnel (SPRING_FORM) warms the whole column of water over it, up to the surface.
            BlockPos top = waterTop(server, pos);
            int over = top == null ? 0 : Math.max(0, top.getY() - pos.getY() - 1);
            AABB area = new AABB(pos).inflate(r, 2, r).expandTowards(0, over, 0);
            for (LivingEntity e : server.getEntitiesOfClass(LivingEntity.class, area,
                    le -> le.isAlive() && le.isInWater())) {
                e.setTicksFrozen(0); // never freeze while soaking
                // Not over a longer one (a cure's): the short one would take its icon and swirls away.
                MobEffectInstance had = e.getEffect(MobEffects.REGENERATION);
                if (GeyserConfig.HOT_SPRING_REGEN.get() && (had == null || had.getDuration() <= 60)) {
                    e.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, true, false));
                }
                // Half a minute's soak takes the waters: a five-minute cure, once a game day.
                if (e instanceof net.minecraft.world.entity.player.Player player) {
                    com.jeladastudios.ftsgeology.eruption.SpringCure.soak(server, player);
                }
            }
            // Raw food dropped in the pool cooks.
            com.jeladastudios.ftsgeology.eruption.SpringCooking.tick(server, area);
            // Not while the ground is moving: this writes air and water over an 8-block box, which fights
            // the deformation and the blocks settling out of it. Every five seconds: snow melts no faster than
            // that, and looking over the box every second was most of what a spring cost the server.
            if (time % 100L == 0L) {
                com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse.bed(server, pos);
                com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse.tend(server, pos);
            }
            if (time % 100L == 0L && !com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(server, pos)) {
                thawAround(server, over > 0 ? top.below() : pos, r);
            }
        }
    }


    /** How far up a bed's water column is followed: the deepest funnel (SPRING_FORM) and a little over. */
    private static final int COLUMN = 12;

    /** Top block of the water column over this spot, or null if there is no pool here. */
    private static BlockPos waterTop(ServerLevel level, BlockPos at) {
        BlockPos top = null;
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, at)) return null;
        for (int dy = 1; dy <= COLUMN; dy++) {
            BlockPos c = at.above(dy);
            if (!level.getBlockState(c).getFluidState().is(FluidTags.WATER)) break;
            top = c;
        }
        return top;
    }
    /** How far round a bed the steam is looked for on the water, blocks: a funnel's bed under the middle of a wide pool. */
    private static final int STEAM_REACH = 8;

    /**
     * The steam over the pool, drawn by the player's own game. What you see is the water's warmth condensing, so the
     * colder and wetter the air the more of it: a spring in a snowfield smokes, the same water in a jungle barely shows;
     * more in rain, and more at night when the air has cooled. Only over the water's surface round the bed, so a small
     * pool steams less than a wide one, and only with a player near, as the server's puffs were only sent so far.
     */
    public static void clientTick(Level level, BlockPos pos, BlockState state, HotSpringBlockEntity be) {
        long time = level.getGameTime();
        if ((time + (pos.asLong() & 7L)) % 6L != 0L) return;
        // A spring's own pool steams over all its water by the client's knowledge of it: this is for a bed laid by hand.
        if (com.jeladastudios.ftsgeology.client.ClientPoolTint.has(pos.getX(), pos.getZ())) return;
        if (!level.hasNearbyAlivePlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 40.0)) return;
        net.minecraft.util.RandomSource rand = level.random;
        float temperature = level.getBiome(pos).value().getBaseTemperature();
        double puffs = temperature < 0.2f ? 6 : temperature < 0.9f ? 4 : 2;
        if (level.isRaining()) puffs *= 1.6;
        long day = Math.floorMod(level.getDayTime(), 24000L);
        if (day > 12500L && day < 23500L) puffs *= 1.4;
        // Tried over a wider patch than the old spread, and a try that lands off the water is lost.
        puffs *= 1.5;
        int n = (int) puffs;
        if (rand.nextDouble() < puffs - n) n++;
        for (int i = 0; i < n; i++) {
            int dx = rand.nextInt(STEAM_REACH * 2 + 1) - STEAM_REACH;
            int dz = rand.nextInt(STEAM_REACH * 2 + 1) - STEAM_REACH;
            BlockPos surface = surfaceOver(level, pos.offset(dx, 0, dz));
            if (surface == null) continue;
            double x = surface.getX() + 0.5 + (rand.nextDouble() - 0.5) * 0.7;
            double z = surface.getZ() + 0.5 + (rand.nextDouble() - 0.5) * 0.7;
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, surface.getY() + 1.0, z,
                    (rand.nextDouble() - 0.5) * 0.004, 0.012 + rand.nextDouble() * 0.01, (rand.nextDouble() - 0.5) * 0.004);
            // The odd bubble breaking at the surface, where the water is being warmed.
            if (rand.nextInt(4) == 0) {
                level.addParticle(ParticleTypes.BUBBLE_POP, x, surface.getY() + 0.9, z, 0.0, 0.0, 0.0);
            }
        }
    }

    /** The top water block of the column here, with air over it, from the bed's level up; null where there is none. */
    private static BlockPos surfaceOver(Level level, BlockPos at) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = COLUMN; dy >= -1; dy--) {
            m.set(at.getX(), at.getY() + dy, at.getZ());
            if (!level.getFluidState(m).is(FluidTags.WATER)) continue;
            return level.getBlockState(m.above()).isAir() ? m.immutable() : null;
        }
        return null;
    }

    /** Melts snow layers/blocks, ice, and powder snow within radius - a warm thawed patch ({@link com.jeladastudios.ftsgeology.util.Thaw#box}). */
    private static void thawAround(ServerLevel level, BlockPos center, int r) {
        var melted = com.jeladastudios.ftsgeology.util.Thaw.box(level, center, r, -1, 2);
        // The snow round the melted patch comes down to it by layers. No snow falls back within the bed's reach
        // (BiomeHeatMixin), so this happens once and not at every look.
        if (melted != null) com.jeladastudios.ftsgeology.worldgen.SnowBelt.melted(level, melted);
        // Out to the reach where its pool no longer freezes (BiomeHeatMixin): ice formed there before, in an older
        // winter or from before this rule, is taken up a few cells at a time, as a radiator does it.
        int reach = com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse.REACH;
        if (reach > r && com.jeladastudios.ftsgeology.util.Loaded.near(level, center.getX(), center.getZ(), reach + 1)) {
            com.jeladastudios.ftsgeology.util.Thaw.sample(level, center, reach, -1, 2, POOL_SAMPLES, level.random);
        }
    }

    /** Cells of the wider pool looked at for ice every five seconds. */
    private static final int POOL_SAMPLES = 16;
}
