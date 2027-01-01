// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;

/** Damage shared by cored geysers, block geysers and fumaroles. */
public final class SteamScald {
    private static final ResourceKey<DamageType> TYPE = ResourceKey.create(Registries.DAMAGE_TYPE,
            new ResourceLocation(GeysersMod.MODID, "steam_scald"));

    private SteamScald() {}

    public static boolean enabled() {
        return GeyserConfig.STEAM_DAMAGE.get() && GeyserConfig.STEAM_DAMAGE_SCALE.get() > 0.0;
    }

    public static boolean canHurt(LivingEntity entity) {
        if (!entity.isAlive() || entity.fireImmune()) return false;
        if (entity instanceof Player player) return !player.isCreative() && !player.isSpectator();
        return GeyserConfig.STEAM_HURTS_MOBS.get();
    }

    public static void hurt(ServerLevel level, LivingEntity entity, float damage) {
        if (damage <= 0 || !enabled() || !canHurt(entity)) return;
        double scaled = damage * GeyserConfig.STEAM_DAMAGE_SCALE.get();
        if (entity.hasEffect(MobEffects.FIRE_RESISTANCE)) scaled *= 0.5;
        if (entity instanceof Villager || entity instanceof OwnableEntity pet && pet.getOwnerUUID() != null) {
            scaled *= 0.5;
        }
        entity.hurt(new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(TYPE)), (float) scaled);
    }
}
