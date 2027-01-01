// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.phys.AABB;

/**
 * Food cooked in a hot spring (hotSpringCooking): raw food dropped into the pool cooks in {@link #SECONDS} seconds, the
 * whole stack together, as onsen tamago are boiled in Japan's hot springs and maize in Iceland's. Whatever a furnace
 * (or, failing that, a campfire) would cook into something to eat comes out cooked; anything else lies there as it was.
 * Asked once a second by the spring's bed for the items in its pool (HotSpringBlockEntity).
 */
public final class SpringCooking {

    private SpringCooking() {}

    /** How long food takes to cook in the pool, seconds. */
    public static final int SECONDS = 30;
    /** The game time the item went into the pool, and the last time a bed saw it there. */
    private static final String SIMMER = "fts_geology_simmer", SEEN = "fts_geology_simmer_seen";
    /** Out of the water this long, ticks, and the cooking starts again. */
    static final long OUT = 60;

    /**
     * The items in a pool, a second on. A wide pool has several beds, each asking for the items over it: the time is
     * the game's, so an item cooks in the same half minute however many beds see it.
     */
    public static void tick(ServerLevel level, AABB pool) {
        if (!GeyserConfig.HOT_SPRING_COOKING.get()) return;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, pool, i -> i.isAlive() && i.isInWater())) {
            ItemStack raw = item.getItem();
            if (raw.isEmpty()) continue;
            CompoundTag data = item.getPersistentData();
            long now = level.getGameTime();
            // Another bed of the same pool has seen to it this tick.
            if (data.getLong(SEEN) == now) continue;
            if (!data.contains(SIMMER) || now - data.getLong(SEEN) > OUT || now < data.getLong(SIMMER)) data.putLong(SIMMER, now);
            data.putLong(SEEN, now);
            ItemStack done = cooked(level, raw);
            if (done.isEmpty()) continue;
            if (!cookedBy(data.getLong(SIMMER), now)) {
                if ((now - data.getLong(SIMMER)) % 80 < 20) {
                    level.sendParticles(ParticleTypes.BUBBLE_POP, item.getX(), item.getY() + 0.2, item.getZ(), 4, 0.2, 0.05, 0.2, 0.01);
                }
                continue;
            }
            data.remove(SIMMER);
            data.remove(SEEN);
            int total = done.getCount() * raw.getCount();
            item.setItem(servings(done, raw.getCount()));
            // Past a full stack, the rest comes out beside it.
            for (int left = total - item.getItem().getCount(); left > 0; ) {
                int n = Math.min(left, done.getMaxStackSize());
                net.minecraft.world.entity.item.ItemEntity more = new net.minecraft.world.entity.item.ItemEntity(level,
                        item.getX(), item.getY(), item.getZ(), done.copyWithCount(n));
                level.addFreshEntity(more);
                left -= n;
            }
            level.sendParticles(ParticleTypes.CLOUD, item.getX(), item.getY() + 0.4, item.getZ(), 6, 0.2, 0.1, 0.2, 0.02);
            level.playSound(null, item.getX(), item.getY(), item.getZ(), SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.BLOCKS, 0.8f, 0.9f);
        }
    }

    /** Whether food in the pool since {@code since} is done at {@code now} (game ticks). */
    static boolean cookedBy(long since, long now) {
        return now - since >= SECONDS * 20L;
    }

    /** What a stack of raw food cooks into, one of it; empty if it does not cook into food. */
    static ItemStack cooked(ServerLevel level, ItemStack raw) {
        SimpleContainer in = new SimpleContainer(raw.copyWithCount(1));
        var recipes = level.getRecipeManager();
        ItemStack out = recipes.getRecipeFor(RecipeType.SMELTING, in, level)
                .map(r -> r.getResultItem(level.registryAccess()))
                .orElse(ItemStack.EMPTY);
        if (out.isEmpty()) {
            out = recipes.getRecipeFor(RecipeType.CAMPFIRE_COOKING, in, level)
                    .map(r -> r.getResultItem(level.registryAccess()))
                    .orElse(ItemStack.EMPTY);
        }
        return out.isEdible() ? out : ItemStack.EMPTY;
    }

    /** A cooked stack for this many raw ones, never past what a stack holds. */
    static ItemStack servings(ItemStack one, int raw) {
        return one.copyWithCount(Math.max(1, Math.min(one.getMaxStackSize(), one.getCount() * raw)));
    }
}
