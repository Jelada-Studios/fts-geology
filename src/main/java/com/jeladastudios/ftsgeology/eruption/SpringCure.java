// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Taking the waters: half a minute's soak in a hot spring gives a player five minutes of rest, as the baths of Beppu,
 * Pamukkale or Afyon have been visited for since antiquity. Regeneration for the first two minutes, Health Boost for
 * all five, and poison, nausea and weakness washed off. The water's own kind adds to it, read from the pool's floor
 * under the player when the cure is given:
 * <ul>
 *   <li>a sinter pool, alkaline silica water: Absorption, for the five minutes;</li>
 *   <li>a travertine pool, carbonated water: Haste;</li>
 *   <li>a mud pool: Resistance;</li>
 *   <li>an acid sulphur pool: washes off wither and hunger too.</li>
 * </ul>
 * Once a game day ({@link #AGAIN} ticks after the last); a soak before that is told when it can be had again. The
 * soak counts the seconds a player stays in a spring's water without leaving it for more than {@link #OUT} ticks; the
 * count and the last cure ride with the player (Forge's persistent data, the part kept through death). Called once a second by every spring bed with
 * the player in its pool: two beds under one pool count the second once.
 */
public final class SpringCure {

    private SpringCure() {}

    /** Seconds in the water before the cure. */
    static final int SOAK = 30;
    /** Ticks out of the water that end a soak. */
    static final long OUT = 40;
    /** Ticks before another cure: one game day. */
    static final long AGAIN = 24_000;
    /** The cure's length, ticks: five minutes, Regeneration for the first two. */
    static final int LENGTH = 6_000, REGENERATION = 2_400;

    private static final String SOAKED = "fts_geology_soak", SOAKED_AT = "fts_geology_soak_at",
            CURED_AT = "fts_geology_cured_at";

    /** The kinds of water, by the pool's floor. */
    enum Water { PLAIN, SINTER, TRAVERTINE, MUD, ACID }

    /** A player soaked in a spring's water this second. */
    public static void soak(ServerLevel level, Player player) {
        if (!GeyserConfig.HOT_SPRING_CURE.get() || player.isSpectator()) return;
        long now = level.getGameTime();
        // Under the part of Forge's player data that is kept through death and the way back from the End.
        CompoundTag root = player.getPersistentData();
        CompoundTag d = root.getCompound(Player.PERSISTED_NBT_TAG);
        root.put(Player.PERSISTED_NBT_TAG, d);
        long at = d.contains(SOAKED_AT) ? d.getLong(SOAKED_AT) : Long.MIN_VALUE;
        if (at == now) return; // another bed under the same pool counted this second
        int soaked = soaked(now, at, d.getInt(SOAKED));
        d.putInt(SOAKED, soaked);
        d.putLong(SOAKED_AT, now);
        if (soaked != SOAK) return;
        long cured = d.contains(CURED_AT) ? d.getLong(CURED_AT) : Long.MIN_VALUE;
        long wait = waitFor(now, cured);
        if (wait > 0) {
            int minutes = (int) Math.max(1, Math.round(wait / 1200.0));
            player.displayClientMessage(Component.translatable("message.fts_geology.spring_cure.wait", minutes), true);
            return;
        }
        d.putLong(CURED_AT, now);
        Water water = water(level, player.blockPosition());
        give(player, water);
        player.displayClientMessage(Component.translatable(
                "message.fts_geology.spring_cure." + water.name().toLowerCase(java.util.Locale.ROOT)), true);
    }

    /** The soak's seconds now: one more if the last second was no more than {@link #OUT} ticks ago, else one. */
    static int soaked(long now, long lastAt, int soaked) {
        if (lastAt == Long.MIN_VALUE || now < lastAt || now - lastAt > OUT) return 1;
        return soaked + 1;
    }

    /** Ticks before the next cure can be had, 0 if now: {@link #AGAIN} after the last, any time if there was none. */
    static long waitFor(long now, long curedAt) {
        if (curedAt == Long.MIN_VALUE || now < curedAt) return 0;
        return Math.max(0, AGAIN - (now - curedAt));
    }

    private static void give(Player p, Water water) {
        p.removeEffect(MobEffects.POISON);
        p.removeEffect(MobEffects.CONFUSION);
        p.removeEffect(MobEffects.WEAKNESS);
        effect(p, MobEffects.REGENERATION, REGENERATION);
        effect(p, MobEffects.HEALTH_BOOST, LENGTH);
        switch (water) {
            case SINTER -> effect(p, MobEffects.ABSORPTION, LENGTH);
            case TRAVERTINE -> effect(p, MobEffects.DIG_SPEED, LENGTH);
            case MUD -> effect(p, MobEffects.DAMAGE_RESISTANCE, LENGTH);
            case ACID -> {
                p.removeEffect(MobEffects.WITHER);
                p.removeEffect(MobEffects.HUNGER);
            }
            default -> { }
        }
    }

    private static void effect(Player p, MobEffect effect, int ticks) {
        // Ambient, as a beacon's: faint swirls, and the icon shown.
        p.addEffect(new MobEffectInstance(effect, ticks, 0, true, true, true));
    }

    /**
     * The kind of water a player stands in, by the pool's floor under the water in the nine columns round them: the
     * kind most of them show, a plain floor (stone, sand) counting for none. The spring's own bed is not floor; a player
     * standing right over it reads the floor round it.
     */
    static Water water(ServerLevel level, BlockPos at) {
        int[] votes = new int[Water.values().length];
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) votes[floor(level, at.offset(dx, 0, dz)).ordinal()]++;
        }
        Water best = Water.PLAIN;
        for (Water w : Water.values()) {
            if (w != Water.PLAIN && votes[w.ordinal()] > (best == Water.PLAIN ? 0 : votes[best.ordinal()])) best = w;
        }
        return best;
    }

    /** The first floor under the water in one column. */
    private static Water floor(ServerLevel level, BlockPos top) {
        BlockPos.MutableBlockPos m = top.mutable();
        for (int i = 0; i < 14 && m.getY() > level.getMinBuildHeight(); i++, m.move(0, -1, 0)) {
            BlockState s = level.getBlockState(m);
            if (!s.getFluidState().isEmpty() || s.isAir() || s.is(ModBlocks.HOT_SPRING.get())) continue;
            return kind(s);
        }
        return Water.PLAIN;
    }

    private static Water kind(BlockState s) {
        if (s.is(ModBlocks.SINTER.get()) || s.is(ModBlocks.SINTER_CRUST.get()) 
                || com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.isGround(s)
                || s.is(ModBlocks.GEYSER_NOZZLE.get()) || s.is(ModBlocks.MICROBIAL_MAT_ORANGE.get())
                || s.is(ModBlocks.MICROBIAL_MAT_YELLOW.get()) || s.is(ModBlocks.MICROBIAL_MAT_BROWN.get())
                || s.is(ModBlocks.MICROBIAL_MAT_GREEN.get())) return Water.SINTER;
        if (s.is(ModBlocks.TRAVERTINE.get()) || s.is(ModBlocks.TRAVERTINE_RIM.get())) return Water.TRAVERTINE;
        if (s.is(ModBlocks.MUD_POT.get()) || s.is(Blocks.MUD)) return Water.MUD;
        if (s.is(ModBlocks.NATIVE_SULFUR.get()) || s.is(ModBlocks.ALTERED_RHYOLITE.get())) return Water.ACID;
        return Water.PLAIN;
    }
}
