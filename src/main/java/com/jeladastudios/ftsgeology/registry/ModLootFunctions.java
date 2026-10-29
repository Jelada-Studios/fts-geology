package com.jeladastudios.ftsgeology.registry;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/** The mod's own loot functions. */
public final class ModLootFunctions {

    private ModLootFunctions() {}

    public static final DeferredRegister<LootItemFunctionType<?>> LOOT_FUNCTIONS =
            DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, GeysersMod.MODID);

    public static final DeferredHolder<LootItemFunctionType<?>, LootItemFunctionType<PreferItem>> PREFER_ITEM =
            LOOT_FUNCTIONS.register("prefer_item", () -> new LootItemFunctionType<>(PreferItem.CODEC));

    /**
     * Swaps the dropped item for the first of a list of items that is there, the count kept: so a salt crust drops the
     * salt another mod already has (Spelunkery's, Croptopia's), which then stacks with it and goes in its recipes, and
     * the mod's own only where none of them is installed. {@code {"function": "fts_geology:prefer_item", "items": [...]}}
     */
    public static final class PreferItem extends LootItemConditionalFunction {
        public static final MapCodec<PreferItem> CODEC = RecordCodecBuilder.mapCodec(i -> commonFields(i)
                .and(ResourceLocation.CODEC.listOf().fieldOf("items").forGetter(f -> f.items))
                .apply(i, PreferItem::new));

        private final List<ResourceLocation> items;

        PreferItem(List<LootItemCondition> conditions, List<ResourceLocation> items) {
            super(conditions);
            this.items = items;
        }

        @Override
        public LootItemFunctionType<PreferItem> getType() {
            return PREFER_ITEM.get();
        }

        @Override
        protected ItemStack run(ItemStack stack, LootContext context) {
            for (ResourceLocation id : items) {
                if (!BuiltInRegistries.ITEM.containsKey(id)) continue;
                Item item = BuiltInRegistries.ITEM.get(id);
                if (item == null || item == Items.AIR) continue;
                return new ItemStack(item, stack.getCount());
            }
            return stack;
        }
    }
}
