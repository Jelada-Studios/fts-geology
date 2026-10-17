package com.jeladastudios.ftsgeology.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;
import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.List;

/** The mod's own loot functions. */
public final class ModLootFunctions {

    private ModLootFunctions() {}

    public static final DeferredRegister<LootItemFunctionType> LOOT_FUNCTIONS =
            DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, GeysersMod.MODID);

    public static final RegistryObject<LootItemFunctionType> PREFER_ITEM =
            LOOT_FUNCTIONS.register("prefer_item", () -> new LootItemFunctionType(new PreferItem.Serializer()));

    /**
     * Swaps the dropped item for the first of a list of items that is there, the count kept: so a salt crust drops the
     * salt another mod already has (Spelunkery's, Croptopia's), which then stacks with it and goes in its recipes, and
     * the mod's own only where none of them is installed. {@code {"function": "fts_geology:prefer_item", "items": [...]}}
     */
    public static final class PreferItem extends LootItemConditionalFunction {
        private final List<ResourceLocation> items;

        PreferItem(LootItemCondition[] conditions, List<ResourceLocation> items) {
            super(conditions);
            this.items = items;
        }

        @Override
        public LootItemFunctionType getType() {
            return PREFER_ITEM.get();
        }

        @Override
        protected ItemStack run(ItemStack stack, LootContext context) {
            for (ResourceLocation id : items) {
                if (!ForgeRegistries.ITEMS.containsKey(id)) continue;
                Item item = ForgeRegistries.ITEMS.getValue(id);
                if (item == null || item == Items.AIR) continue;
                return new ItemStack(item, stack.getCount());
            }
            return stack;
        }

        public static final class Serializer extends LootItemConditionalFunction.Serializer<PreferItem> {
            @Override
            public void serialize(JsonObject json, PreferItem f, JsonSerializationContext context) {
                super.serialize(json, f, context);
                JsonArray a = new JsonArray();
                for (ResourceLocation id : f.items) a.add(id.toString());
                json.add("items", a);
            }

            @Override
            public PreferItem deserialize(JsonObject json, JsonDeserializationContext context, LootItemCondition[] conditions) {
                List<ResourceLocation> items = new ArrayList<>();
                for (var e : GsonHelper.getAsJsonArray(json, "items")) items.add(new ResourceLocation(GsonHelper.convertToString(e, "item")));
                return new PreferItem(conditions, items);
            }
        }
    }
}
