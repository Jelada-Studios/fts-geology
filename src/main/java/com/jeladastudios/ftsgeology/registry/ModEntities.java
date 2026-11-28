package com.jeladastudios.ftsgeology.registry;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.volcano.AshCast;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The mod's entities. */
public final class ModEntities {

    private ModEntities() {}

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(BuiltInRegistries.ENTITY_TYPE, GeysersMod.MODID);

    /**
     * What a pyroclastic current leaves of whoever it caught: their shape in ash where they fell (see {@link AshCast}).
     * Seen from far, as a body would be; never moved by the server once it lies still.
     */
    public static final DeferredHolder<EntityType<?>, EntityType<AshCast>> ASH_CAST = ENTITY_TYPES.register("ash_cast",
            () -> EntityType.Builder.<AshCast>of(AshCast::new, MobCategory.MISC)
                    .sized(0.9f, 0.6f)
                    .fireImmune()
                    .clientTrackingRange(10)
                    .updateInterval(40)
                    .build("ash_cast"));
}
