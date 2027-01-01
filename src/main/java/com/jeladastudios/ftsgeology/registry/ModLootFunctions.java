// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.BuildingMaterials;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.common.loot.LootModifier;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.List;

/** The mod's own loot functions, and its global loot modifiers (what it adds to loot tables it does not own). */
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
    public static final DeferredRegister<Codec<? extends IGlobalLootModifier>> LOOT_MODIFIERS =
            DeferredRegister.create(ForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, GeysersMod.MODID);

    public static final RegistryObject<Codec<AddItem>> ADD_ITEM = LOOT_MODIFIERS.register("add_item", () -> AddItem.CODEC);

    /**
     * Adds an item to what a loot table gives, under the modifier's conditions and at a chance: pumice out of mined
     * tuff, whose own table is vanilla's and is left alone. {@code {"type": "fts_geology:add_item", "conditions": [...],
     * "item": ..., "count": 1, "chance": 1.0, "configured_chance": false, "fortune": false}}. With
     * {@code configured_chance} the chance is the server config's {@code materials.pumiceFromTuffChance} instead of
     * {@code chance}; with {@code fortune} each level of Fortune on the tool raises it by half
     * ({@link BuildingMaterials#withFortune}). The conditions are read first, so for a table with no block in it (a
     * chest, a mob) a block condition fails and nothing is rolled.
     */
    public static final class AddItem extends LootModifier {
        public static final Codec<AddItem> CODEC = RecordCodecBuilder.create(inst -> codecStart(inst)
                .and(ForgeRegistries.ITEMS.getCodec().fieldOf("item").forGetter(m -> m.item))
                .and(Codec.INT.optionalFieldOf("count", 1).forGetter(m -> m.count))
                .and(Codec.DOUBLE.optionalFieldOf("chance", 1.0).forGetter(m -> m.chance))
                .and(Codec.BOOL.optionalFieldOf("configured_chance", false).forGetter(m -> m.configured))
                .and(Codec.BOOL.optionalFieldOf("fortune", false).forGetter(m -> m.fortune))
                .apply(inst, AddItem::new));

        private final Item item;
        private final int count;
        private final double chance;
        private final boolean configured, fortune;

        AddItem(LootItemCondition[] conditions, Item item, int count, double chance, boolean configured, boolean fortune) {
            super(conditions);
            this.item = item;
            this.count = count;
            this.chance = chance;
            this.configured = configured;
            this.fortune = fortune;
        }

        @Override
        protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            double base = chance;
            if (configured) {
                try {
                    base = GeyserConfig.PUMICE_FROM_TUFF_CHANCE.get();
                } catch (IllegalStateException e) {
                    return loot;                      // config not loaded yet
                }
            }
            int level = 0;
            if (fortune) {
                ItemStack tool = context.getParamOrNull(LootContextParams.TOOL);
                if (tool != null) level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_FORTUNE, tool);
            }
            double p = BuildingMaterials.withFortune(base, level);
            if (p <= 0 || p < 1 && context.getRandom().nextDouble() >= p) return loot;
            loot.add(new ItemStack(item, count));
            return loot;
        }

        @Override
        public Codec<? extends IGlobalLootModifier> codec() {
            return ADD_ITEM.get();
        }
    }
}
