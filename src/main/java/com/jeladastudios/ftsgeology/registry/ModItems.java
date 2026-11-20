package com.jeladastudios.ftsgeology.registry;
import net.neoforged.neoforge.registries.DeferredHolder;


import net.minecraft.core.registries.BuiltInRegistries;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.item.DescribedBlockItem;
import com.jeladastudios.ftsgeology.item.DescribedItem;
import com.jeladastudios.ftsgeology.item.FaultCompassItem;
import com.jeladastudios.ftsgeology.item.FieldGuideItem;
import com.jeladastudios.ftsgeology.item.GeologistsHammerItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * BlockItems for the technical blocks. They aren't obtainable in survival (blocks are
 * placed by worldgen and have no loot table), but registering items makes the
 * {@code models/item/*.json} meaningful and lets admins/testers place cores by hand in
 * creative to debug the simulation.
 */
public final class ModItems {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(BuiltInRegistries.ITEM, GeysersMod.MODID);

    public static final DeferredHolder<Item, Item> GEYSER_CORE = ITEMS.register("geyser_core",
            () -> new BlockItem(ModBlocks.GEYSER_CORE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> GEYSER_CHAMBER = ITEMS.register("geyser_chamber",
            () -> new BlockItem(ModBlocks.GEYSER_CHAMBER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> GEYSER_IGNITER = ITEMS.register("geyser_igniter",
            () -> new BlockItem(ModBlocks.GEYSER_IGNITER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> HOT_SPRING = ITEMS.register("hot_spring",
            () -> new BlockItem(ModBlocks.HOT_SPRING.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> VOLCANO_IGNITER = ITEMS.register("volcano_igniter",
            () -> new BlockItem(ModBlocks.VOLCANO_IGNITER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> NATIVE_SULFUR = ITEMS.register("native_sulfur",
            () -> new BlockItem(ModBlocks.NATIVE_SULFUR.get(), new Item.Properties()));


    public static final DeferredHolder<Item, Item> SINTER = ITEMS.register("sinter",
            () -> new BlockItem(ModBlocks.SINTER.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> SINTER_CRUST = ITEMS.register("sinter_crust",
            () -> new BlockItem(ModBlocks.SINTER_CRUST.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> SINTER_SLAB = ITEMS.register("sinter_slab",
            () -> new BlockItem(ModBlocks.SINTER_SLAB.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> GEYSER_NOZZLE = ITEMS.register("geyser_nozzle",
            () -> new BlockItem(ModBlocks.GEYSER_NOZZLE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> TRAVERTINE_RIM = ITEMS.register("travertine_rim",
            () -> new BlockItem(ModBlocks.TRAVERTINE_RIM.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> MUD_POT = ITEMS.register("mud_pot",
            () -> new BlockItem(ModBlocks.MUD_POT.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> STEAM_VENT = ITEMS.register("steam_vent",
            () -> new BlockItem(ModBlocks.STEAM_VENT.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> VOLCANIC_ASH = ITEMS.register("volcanic_ash",
            () -> new BlockItem(ModBlocks.VOLCANIC_ASH.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> TRAVERTINE = ITEMS.register("travertine",
            () -> new BlockItem(ModBlocks.TRAVERTINE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> RHYOLITE = ITEMS.register("rhyolite",
            () -> new BlockItem(ModBlocks.RHYOLITE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> ALTERED_RHYOLITE = ITEMS.register("altered_rhyolite",
            () -> new BlockItem(ModBlocks.ALTERED_RHYOLITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> GABBRO = ITEMS.register("gabbro",
            () -> new BlockItem(ModBlocks.GABBRO.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> PERIDOTITE = ITEMS.register("peridotite",
            () -> new BlockItem(ModBlocks.PERIDOTITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> SERPENTINITE = ITEMS.register("serpentinite",
            () -> new BlockItem(ModBlocks.SERPENTINITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> SCHIST = ITEMS.register("schist",
            () -> new BlockItem(ModBlocks.SCHIST.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> GNEISS = ITEMS.register("gneiss",
            () -> new BlockItem(ModBlocks.GNEISS.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> SLATE = ITEMS.register("slate",
            () -> new BlockItem(ModBlocks.SLATE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> MARBLE = ITEMS.register("marble",
            () -> new BlockItem(ModBlocks.MARBLE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> QUARTZITE = ITEMS.register("quartzite",
            () -> new BlockItem(ModBlocks.QUARTZITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> SHALE = ITEMS.register("shale",
            () -> new BlockItem(ModBlocks.SHALE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> OIL_SANDSTONE = ITEMS.register("oil_sandstone",
            () -> new BlockItem(ModBlocks.OIL_SANDSTONE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> CHERT = ITEMS.register("chert",
            () -> new BlockItem(ModBlocks.CHERT.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> BASALT_LAYER = ITEMS.register("basalt_layer",
            () -> new BlockItem(ModBlocks.BASALT_LAYER.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> COOLING_LAVA_CRUST = ITEMS.register("cooling_lava_crust",
            () -> new BlockItem(ModBlocks.COOLING_LAVA_CRUST.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> SALT_CRUST = ITEMS.register("salt_crust",
            () -> new BlockItem(ModBlocks.SALT_CRUST.get(), new Item.Properties()));
    /** Salt from a playa's crust, where no other mod's salt is installed (see the crust's loot table). */
    public static final DeferredHolder<Item, Item> SALT = ITEMS.register("salt", () -> new Item(new Item.Properties()));

    public static final DeferredHolder<Item, Item> VOLCANIC_BLACK_SAND = ITEMS.register("volcanic_black_sand",
            () -> new BlockItem(ModBlocks.VOLCANIC_BLACK_SAND.get(), new Item.Properties()));

    // --- Mineral blocks ------------------------------------------------------

    public static final DeferredHolder<Item, Item> PYRITE = ITEMS.register("pyrite",
            () -> new BlockItem(ModBlocks.PYRITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> CHALCOPYRITE = ITEMS.register("chalcopyrite",
            () -> new BlockItem(ModBlocks.CHALCOPYRITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> MALACHITE = ITEMS.register("malachite",
            () -> new BlockItem(ModBlocks.MALACHITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> AZURITE = ITEMS.register("azurite",
            () -> new BlockItem(ModBlocks.AZURITE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> QUARTZ_VEIN = ITEMS.register("quartz_vein",
            () -> new BlockItem(ModBlocks.QUARTZ_VEIN.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> CINNABAR = ITEMS.register("cinnabar",
            () -> new BlockItem(ModBlocks.CINNABAR.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> GALENA = ITEMS.register("galena",
            () -> new BlockItem(ModBlocks.GALENA.get(), new Item.Properties()));

    // Ore bodies (0.11.3)
    public static final DeferredHolder<Item, Item> GOLD_QUARTZ = ITEMS.register("gold_quartz",
            () -> new BlockItem(ModBlocks.GOLD_QUARTZ.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GOLD_GNEISS = ITEMS.register("gold_gneiss",
            () -> new BlockItem(ModBlocks.GOLD_GNEISS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GOLD_SCHIST = ITEMS.register("gold_schist",
            () -> new BlockItem(ModBlocks.GOLD_SCHIST.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> COPPER_PORPHYRY = ITEMS.register("copper_porphyry",
            () -> new BlockItem(ModBlocks.COPPER_PORPHYRY.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> PYRITE_ROCK = ITEMS.register("pyrite_rock",
            () -> new BlockItem(ModBlocks.PYRITE_ROCK.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> MALACHITE_ROCK = ITEMS.register("malachite_rock",
            () -> new BlockItem(ModBlocks.MALACHITE_ROCK.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> AZURITE_ROCK = ITEMS.register("azurite_rock",
            () -> new BlockItem(ModBlocks.AZURITE_ROCK.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GOSSAN_BROWN = ITEMS.register("gossan_brown",
            () -> new BlockItem(ModBlocks.GOSSAN_BROWN.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GOSSAN_ORANGE = ITEMS.register("gossan_orange",
            () -> new BlockItem(ModBlocks.GOSSAN_ORANGE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GOSSAN_YELLOW = ITEMS.register("gossan_yellow",
            () -> new BlockItem(ModBlocks.GOSSAN_YELLOW.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GOLD_GRAVEL = ITEMS.register("gold_gravel",
            () -> new BlockItem(ModBlocks.GOLD_GRAVEL.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> COPPER_FLOAT = ITEMS.register("copper_float",
            () -> new BlockItem(ModBlocks.COPPER_FLOAT.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GOLD_FLOAT = ITEMS.register("gold_float",
            () -> new BlockItem(ModBlocks.GOLD_FLOAT.get(), new Item.Properties()));

    // --- Roman building ------------------------------------------------------

    public static final DeferredHolder<Item, Item> QUICKLIME = ITEMS.register("quicklime",
            () -> new DescribedItem(new Item.Properties(), 2));
    public static final DeferredHolder<Item, Item> POZZOLANA = ITEMS.register("pozzolana",
            () -> new DescribedItem(new Item.Properties(), 2));
    public static final DeferredHolder<Item, Item> PUMICE = ITEMS.register("pumice",
            () -> new DescribedItem(new Item.Properties(), 2));
    public static final DeferredHolder<Item, Item> ROMAN_CONCRETE = ITEMS.register("roman_concrete",
            () -> new DescribedBlockItem(ModBlocks.ROMAN_CONCRETE.get(), new Item.Properties(), 2));
    public static final DeferredHolder<Item, Item> ROMAN_CONCRETE_MIX = ITEMS.register("roman_concrete_mix",
            () -> new DescribedBlockItem(ModBlocks.ROMAN_CONCRETE_MIX.get(), new Item.Properties(), 2));
    public static final DeferredHolder<Item, Item> POLISHED_TUFF = ITEMS.register("polished_tuff",
            () -> new DescribedBlockItem(ModBlocks.POLISHED_TUFF.get(), new Item.Properties(), 1));
    public static final DeferredHolder<Item, Item> TUFF_BRICKS = ITEMS.register("tuff_bricks",
            () -> new DescribedBlockItem(ModBlocks.TUFF_BRICKS.get(), new Item.Properties(), 1));
    public static final DeferredHolder<Item, Item> PUMICE_BLOCK = ITEMS.register("pumice_block",
            () -> new DescribedBlockItem(ModBlocks.PUMICE_BLOCK.get(), new Item.Properties(), 1));

    // --- Worked rock forms (polished, slab, stairs, wall) -------------------

    public static final DeferredHolder<Item, Item> POLISHED_TRAVERTINE = ITEMS.register("polished_travertine",
            () -> new BlockItem(ModBlocks.POLISHED_TRAVERTINE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> TRAVERTINE_SLAB = ITEMS.register("travertine_slab",
            () -> new BlockItem(ModBlocks.TRAVERTINE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> TRAVERTINE_STAIRS = ITEMS.register("travertine_stairs",
            () -> new BlockItem(ModBlocks.TRAVERTINE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> TRAVERTINE_WALL = ITEMS.register("travertine_wall",
            () -> new BlockItem(ModBlocks.TRAVERTINE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_RHYOLITE = ITEMS.register("polished_rhyolite",
            () -> new BlockItem(ModBlocks.POLISHED_RHYOLITE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> RHYOLITE_SLAB = ITEMS.register("rhyolite_slab",
            () -> new BlockItem(ModBlocks.RHYOLITE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> RHYOLITE_STAIRS = ITEMS.register("rhyolite_stairs",
            () -> new BlockItem(ModBlocks.RHYOLITE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> RHYOLITE_WALL = ITEMS.register("rhyolite_wall",
            () -> new BlockItem(ModBlocks.RHYOLITE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_GABBRO = ITEMS.register("polished_gabbro",
            () -> new BlockItem(ModBlocks.POLISHED_GABBRO.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GABBRO_SLAB = ITEMS.register("gabbro_slab",
            () -> new BlockItem(ModBlocks.GABBRO_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GABBRO_STAIRS = ITEMS.register("gabbro_stairs",
            () -> new BlockItem(ModBlocks.GABBRO_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GABBRO_WALL = ITEMS.register("gabbro_wall",
            () -> new BlockItem(ModBlocks.GABBRO_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_PERIDOTITE = ITEMS.register("polished_peridotite",
            () -> new BlockItem(ModBlocks.POLISHED_PERIDOTITE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> PERIDOTITE_SLAB = ITEMS.register("peridotite_slab",
            () -> new BlockItem(ModBlocks.PERIDOTITE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> PERIDOTITE_STAIRS = ITEMS.register("peridotite_stairs",
            () -> new BlockItem(ModBlocks.PERIDOTITE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> PERIDOTITE_WALL = ITEMS.register("peridotite_wall",
            () -> new BlockItem(ModBlocks.PERIDOTITE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_SERPENTINITE = ITEMS.register("polished_serpentinite",
            () -> new BlockItem(ModBlocks.POLISHED_SERPENTINITE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SERPENTINITE_SLAB = ITEMS.register("serpentinite_slab",
            () -> new BlockItem(ModBlocks.SERPENTINITE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SERPENTINITE_STAIRS = ITEMS.register("serpentinite_stairs",
            () -> new BlockItem(ModBlocks.SERPENTINITE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SERPENTINITE_WALL = ITEMS.register("serpentinite_wall",
            () -> new BlockItem(ModBlocks.SERPENTINITE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_SCHIST = ITEMS.register("polished_schist",
            () -> new BlockItem(ModBlocks.POLISHED_SCHIST.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SCHIST_SLAB = ITEMS.register("schist_slab",
            () -> new BlockItem(ModBlocks.SCHIST_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SCHIST_STAIRS = ITEMS.register("schist_stairs",
            () -> new BlockItem(ModBlocks.SCHIST_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SCHIST_WALL = ITEMS.register("schist_wall",
            () -> new BlockItem(ModBlocks.SCHIST_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_GNEISS = ITEMS.register("polished_gneiss",
            () -> new BlockItem(ModBlocks.POLISHED_GNEISS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GNEISS_SLAB = ITEMS.register("gneiss_slab",
            () -> new BlockItem(ModBlocks.GNEISS_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GNEISS_STAIRS = ITEMS.register("gneiss_stairs",
            () -> new BlockItem(ModBlocks.GNEISS_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> GNEISS_WALL = ITEMS.register("gneiss_wall",
            () -> new BlockItem(ModBlocks.GNEISS_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_SLATE = ITEMS.register("polished_slate",
            () -> new BlockItem(ModBlocks.POLISHED_SLATE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SLATE_SLAB = ITEMS.register("slate_slab",
            () -> new BlockItem(ModBlocks.SLATE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SLATE_STAIRS = ITEMS.register("slate_stairs",
            () -> new BlockItem(ModBlocks.SLATE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SLATE_WALL = ITEMS.register("slate_wall",
            () -> new BlockItem(ModBlocks.SLATE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_MARBLE = ITEMS.register("polished_marble",
            () -> new BlockItem(ModBlocks.POLISHED_MARBLE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> MARBLE_SLAB = ITEMS.register("marble_slab",
            () -> new BlockItem(ModBlocks.MARBLE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> MARBLE_STAIRS = ITEMS.register("marble_stairs",
            () -> new BlockItem(ModBlocks.MARBLE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> MARBLE_WALL = ITEMS.register("marble_wall",
            () -> new BlockItem(ModBlocks.MARBLE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_QUARTZITE = ITEMS.register("polished_quartzite",
            () -> new BlockItem(ModBlocks.POLISHED_QUARTZITE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> QUARTZITE_SLAB = ITEMS.register("quartzite_slab",
            () -> new BlockItem(ModBlocks.QUARTZITE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> QUARTZITE_STAIRS = ITEMS.register("quartzite_stairs",
            () -> new BlockItem(ModBlocks.QUARTZITE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> QUARTZITE_WALL = ITEMS.register("quartzite_wall",
            () -> new BlockItem(ModBlocks.QUARTZITE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_SHALE = ITEMS.register("polished_shale",
            () -> new BlockItem(ModBlocks.POLISHED_SHALE.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SHALE_SLAB = ITEMS.register("shale_slab",
            () -> new BlockItem(ModBlocks.SHALE_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SHALE_STAIRS = ITEMS.register("shale_stairs",
            () -> new BlockItem(ModBlocks.SHALE_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> SHALE_WALL = ITEMS.register("shale_wall",
            () -> new BlockItem(ModBlocks.SHALE_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> POLISHED_CHERT = ITEMS.register("polished_chert",
            () -> new BlockItem(ModBlocks.POLISHED_CHERT.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> CHERT_SLAB = ITEMS.register("chert_slab",
            () -> new BlockItem(ModBlocks.CHERT_SLAB.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> CHERT_STAIRS = ITEMS.register("chert_stairs",
            () -> new BlockItem(ModBlocks.CHERT_STAIRS.get(), new Item.Properties()));
    public static final DeferredHolder<Item, Item> CHERT_WALL = ITEMS.register("chert_wall",
            () -> new BlockItem(ModBlocks.CHERT_WALL.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> MICROBIAL_MAT_ORANGE = ITEMS.register("microbial_mat_orange",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_ORANGE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> MICROBIAL_MAT_YELLOW = ITEMS.register("microbial_mat_yellow",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_YELLOW.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> MICROBIAL_MAT_BROWN = ITEMS.register("microbial_mat_brown",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_BROWN.get(), new Item.Properties()));

    public static final DeferredHolder<Item, Item> MICROBIAL_MAT_GREEN = ITEMS.register("microbial_mat_green",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_GREEN.get(), new Item.Properties()));

    // --- Instruments ---------------------------------------------------------
    //
    // These are the first things in the mod a player holds rather than stumbles across. Everything
    // the simulation knows was previously reachable only through /geology, which means it was
    // reachable only by someone who already knew the mod was there. An instrument makes the model
    // discoverable, and in a classroom it is the difference between a demonstration and a lesson.

    public static final DeferredHolder<Item, Item> THERMOELECTRIC_GENERATOR = ITEMS.register("thermoelectric_generator",
            () -> new DescribedBlockItem(ModBlocks.THERMOELECTRIC_GENERATOR.get(), new Item.Properties(), 3, "electrodynamics"));

    public static final DeferredHolder<Item, Item> GEOTHERMAL_TURBINE = ITEMS.register("geothermal_turbine",
            () -> new DescribedBlockItem(ModBlocks.GEOTHERMAL_TURBINE.get(), new Item.Properties(), 3, "electrodynamics", "create"));

    public static final DeferredHolder<Item, Item> HEAT_EXCHANGER = ITEMS.register("heat_exchanger",
            () -> new DescribedBlockItem(ModBlocks.HEAT_EXCHANGER.get(), new Item.Properties(), 3));

    public static final DeferredHolder<Item, Item> HEAT_PIPE = ITEMS.register("heat_pipe",
            () -> new DescribedBlockItem(ModBlocks.HEAT_PIPE.get(), new Item.Properties(), 1));

    public static final DeferredHolder<Item, Item> RADIATOR = ITEMS.register("radiator",
            () -> new DescribedBlockItem(ModBlocks.RADIATOR.get(), new Item.Properties(), 2, "toughasnails", "sereneseasons"));

    public static final DeferredHolder<Item, Item> WELL_PUMP = ITEMS.register("well_pump",
            () -> new DescribedBlockItem(ModBlocks.WELL_PUMP.get(), new Item.Properties(), 3, "electrodynamics", "create"));

    public static final DeferredHolder<Item, Item> WELLHEAD = ITEMS.register("wellhead",
            () -> new DescribedBlockItem(ModBlocks.WELLHEAD.get(), new Item.Properties(), 2, "createdieselgenerators"));

    /** A bucket of crude oil from a well head. */
    /**
     * A bucket of crude oil. It burns in a furnace -- smoky, but long: as long as a bucket of lava, less a fifth -- and the
     * empty bucket is left; refining it is Create Diesel Generators' work.
     */
    public static final DeferredHolder<Item, Item> CRUDE_OIL_BUCKET = ITEMS.register("crude_oil_bucket",
            () -> new net.minecraft.world.item.BucketItem(ModFluids.CRUDE_OIL.get(), new Item.Properties()
                    .craftRemainder(net.minecraft.world.item.Items.BUCKET).stacksTo(1)) {
                @Override
                public int getBurnTime(net.minecraft.world.item.ItemStack stack,
                                       @org.jetbrains.annotations.Nullable net.minecraft.world.item.crafting.RecipeType<?> type) {
                    return 16000;
                }
            });

    /** A bucket of sea water: it pours out as water that waters no field. */
    public static final DeferredHolder<Item, Item> SEA_WATER_BUCKET = ITEMS.register("sea_water_bucket",
            () -> new net.minecraft.world.item.BucketItem(ModFluids.SEA_WATER.get(), new Item.Properties()
                    .craftRemainder(net.minecraft.world.item.Items.BUCKET).stacksTo(1)) {
                @Override
                public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                            java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
                    tooltip.add(net.minecraft.network.chat.Component.translatable("item.fts_geology.sea_water_bucket.tooltip")
                            .withStyle(net.minecraft.ChatFormatting.GRAY));
                }
            });

    public static final DeferredHolder<Item, Item> WELL_CASING = ITEMS.register("well_casing",
            () -> new DescribedBlockItem(ModBlocks.WELL_CASING.get(), new Item.Properties(), 2));

    public static final DeferredHolder<Item, Item> SEISMIC_ISOLATOR = ITEMS.register("seismic_isolator",
            () -> new DescribedBlockItem(ModBlocks.SEISMIC_ISOLATOR.get(), new Item.Properties(), 3));

    public static final DeferredHolder<Item, Item> SEISMOGRAPH = ITEMS.register("seismograph",
            () -> new DescribedBlockItem(ModBlocks.SEISMOGRAPH.get(), new Item.Properties(), 3));

    // A weather station: each instrument says in its tooltip what it reads and where it wants to stand.
    public static final DeferredHolder<Item, Item> BAROMETER = describedWall("barometer", ModBlocks.BAROMETER, ModBlocks.WALL_BAROMETER, 2);
    public static final DeferredHolder<Item, Item> ANEMOMETER = described("anemometer", ModBlocks.ANEMOMETER, 2);
    public static final DeferredHolder<Item, Item> HYGROMETER = describedWall("hygrometer", ModBlocks.HYGROMETER, ModBlocks.WALL_HYGROMETER, 2);
    public static final DeferredHolder<Item, Item> RAIN_GAUGE = described("rain_gauge", ModBlocks.RAIN_GAUGE, 2);
    public static final DeferredHolder<Item, Item> THERMOMETER = describedWall("thermometer", ModBlocks.THERMOMETER, ModBlocks.WALL_THERMOMETER, 2);
    public static final DeferredHolder<Item, Item> SOIL_PROBE = described("soil_probe", ModBlocks.SOIL_PROBE, 2);
    public static final DeferredHolder<Item, Item> TILTMETER = described("tiltmeter", ModBlocks.TILTMETER, 2);
    public static final DeferredHolder<Item, Item> GPS_STATION = described("gps_station", ModBlocks.GPS_STATION, 2);
    public static final DeferredHolder<Item, Item> GAS_METER = described("gas_meter", ModBlocks.GAS_METER, 2);
    public static final DeferredHolder<Item, Item> WEATHER_TERMINAL = described("weather_terminal", ModBlocks.WEATHER_TERMINAL, 3);

    private static DeferredHolder<Item, Item> described(String name, DeferredHolder<net.minecraft.world.level.block.Block, net.minecraft.world.level.block.Block> block, int lines) {
        return ITEMS.register(name, () -> new com.jeladastudios.ftsgeology.item.DescribedBlockItem(block.get(), new Item.Properties(), lines));
    }

    /** A described block item that places {@code block} on the ground and {@code wall} against a wall. */
    private static DeferredHolder<Item, Item> describedWall(String name, DeferredHolder<net.minecraft.world.level.block.Block, net.minecraft.world.level.block.Block> block,
                                                      DeferredHolder<net.minecraft.world.level.block.Block, net.minecraft.world.level.block.Block> wall, int lines) {
        return ITEMS.register(name, () -> new com.jeladastudios.ftsgeology.item.DescribedStandingAndWallBlockItem(block.get(), wall.get(), new Item.Properties(), lines));
    }

    /**
     * Reads a rock and the beds under it. Durable, because it is struck against stone.
     *
     * <p>No {@code stacksTo(1)} here: {@code durability()} already sets the stack size to one, and
     * asking for both throws "Unable to have damage AND stack" - at <em>registration</em> time, so
     * it compiles cleanly and then takes the whole mod down on launch. Caught by booting a
     * dedicated server rather than by the compiler, which is the argument for doing that every
     * time an item is added.</p>
     */
    public static final DeferredHolder<Item, Item> GEOLOGISTS_HAMMER = ITEMS.register("geologists_hammer",
            () -> new GeologistsHammerItem(new Item.Properties().durability(256)));

    /** Strike of the nearest boundary, and what the two plates are doing across it. */
    public static final DeferredHolder<Item, Item> FAULT_COMPASS = ITEMS.register("fault_compass",
            () -> new FaultCompassItem(new Item.Properties().stacksTo(1)));

    /** In-game field guide documenting landscape reading, instruments, hydrothermal systems, volcanoes, earthquakes, and commands. */
    public static final DeferredHolder<Item, Item> FIELD_GUIDE = ITEMS.register("field_guide",
            () -> new FieldGuideItem(new Item.Properties().stacksTo(1)));

    /** Bores down from a block and brings up the core: the beds under it, deposits named, the water table. */
    public static final DeferredHolder<Item, Item> CORE_DRILL = ITEMS.register("core_drill",
            () -> new com.jeladastudios.ftsgeology.item.CoreDrillItem(new Item.Properties().durability(64)));

    /** What the core drill brings up. */
    public static final DeferredHolder<Item, Item> CORE_SAMPLE = ITEMS.register("core_sample",
            () -> new com.jeladastudios.ftsgeology.item.CoreSampleItem(new Item.Properties().stacksTo(1)));

    /** Estimated gradient, geothermal suitability, and whether a well here would reach a reservoir. */
    public static final DeferredHolder<Item, Item> GEOTHERMAL_PROBE = ITEMS.register("geothermal_probe",
            () -> new com.jeladastudios.ftsgeology.item.GeothermalProbeItem(new Item.Properties().stacksTo(1)));

    /** Swirled in a stream over its gravel: the heavy grains the stream carries down, gold among them below a reef. */
    public static final DeferredHolder<Item, Item> GOLD_PAN = ITEMS.register("gold_pan",
            () -> new com.jeladastudios.ftsgeology.item.GoldPanItem(new Item.Properties().durability(256)));

    /** Carried, it takes down the rocks, the finds and the quakes; opened, it shows them. */
    public static final DeferredHolder<Item, Item> FIELD_NOTEBOOK = ITEMS.register("field_notebook",
            () -> new com.jeladastudios.ftsgeology.item.FieldNotebookItem(new Item.Properties().stacksTo(1)));

    /** A blank geological map; opened, it fills in with the rock and the faults as its holder walks. */
    public static final DeferredHolder<Item, Item> GEOLOGY_MAP = ITEMS.register("geology_map",
            () -> new com.jeladastudios.ftsgeology.item.GeologyMapItem(new Item.Properties()));

    static {
        RockOreBlocks.registerItems();
    }

    private ModItems() {}
}
