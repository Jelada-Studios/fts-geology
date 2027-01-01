// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.registry;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.item.DescribedBlockItem;
import com.jeladastudios.ftsgeology.item.DescribedItem;
import com.jeladastudios.ftsgeology.item.FaultCompassItem;
import com.jeladastudios.ftsgeology.item.FieldGuideItem;
import com.jeladastudios.ftsgeology.item.GeologistsHammerItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * BlockItems for the technical blocks. They aren't obtainable in survival (blocks are
 * placed by worldgen and have no loot table), but registering items makes the
 * {@code models/item/*.json} meaningful and lets admins/testers place cores by hand in
 * creative to debug the simulation.
 */
public final class ModItems {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, GeysersMod.MODID);

    public static final RegistryObject<Item> GEYSER_CORE = ITEMS.register("geyser_core",
            () -> new BlockItem(ModBlocks.GEYSER_CORE.get(), new Item.Properties()));

    public static final RegistryObject<Item> GEYSER_CHAMBER = ITEMS.register("geyser_chamber",
            () -> new BlockItem(ModBlocks.GEYSER_CHAMBER.get(), new Item.Properties()));

    public static final RegistryObject<Item> GEYSER_IGNITER = ITEMS.register("geyser_igniter",
            () -> new BlockItem(ModBlocks.GEYSER_IGNITER.get(), new Item.Properties()));

    public static final RegistryObject<Item> HOT_SPRING = ITEMS.register("hot_spring",
            () -> new BlockItem(ModBlocks.HOT_SPRING.get(), new Item.Properties()));

    public static final RegistryObject<Item> VOLCANO_IGNITER = ITEMS.register("volcano_igniter",
            () -> new BlockItem(ModBlocks.VOLCANO_IGNITER.get(), new Item.Properties()));

    public static final RegistryObject<Item> NATIVE_SULFUR = ITEMS.register("native_sulfur",
            () -> new BlockItem(ModBlocks.NATIVE_SULFUR.get(), new Item.Properties()));


    public static final RegistryObject<Item> SINTER = ITEMS.register("sinter",
            () -> new BlockItem(ModBlocks.SINTER.get(), new Item.Properties()));

    public static final RegistryObject<Item> SINTER_CRUST = ITEMS.register("sinter_crust",
            () -> new BlockItem(ModBlocks.SINTER_CRUST.get(), new Item.Properties()));

    public static final RegistryObject<Item> SINTER_SLAB = ITEMS.register("sinter_slab",
            () -> new BlockItem(ModBlocks.SINTER_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> GRASS_SLAB = ITEMS.register("grass_slab",
            () -> new BlockItem(ModBlocks.GRASS_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> COARSE_DIRT_SLAB = ITEMS.register("coarse_dirt_slab",
            () -> new BlockItem(ModBlocks.COARSE_DIRT_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> TUFF_SLAB = ITEMS.register("tuff_slab",
            () -> new BlockItem(ModBlocks.TUFF_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> DIRT_SLAB = ITEMS.register("dirt_slab",
            () -> new BlockItem(ModBlocks.DIRT_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> SAND_SLAB = ITEMS.register("sand_slab",
            () -> new BlockItem(ModBlocks.SAND_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> RED_SAND_SLAB = ITEMS.register("red_sand_slab",
            () -> new BlockItem(ModBlocks.RED_SAND_SLAB.get(), new Item.Properties()));
    /** The terracotta slabs, in the order of {@link ModBlocks#TERRACOTTA_SLABS}. */
    public static final java.util.List<RegistryObject<Item>> TERRACOTTA_SLABS = ModBlocks.TERRACOTTA_SLABS.values().stream()
            .map(b -> ITEMS.<Item>register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties()))).toList();

    public static final RegistryObject<Item> GEYSER_NOZZLE = ITEMS.register("geyser_nozzle",
            () -> new BlockItem(ModBlocks.GEYSER_NOZZLE.get(), new Item.Properties()));
    public static final RegistryObject<Item> TRAVERTINE_RIM = ITEMS.register("travertine_rim",
            () -> new BlockItem(ModBlocks.TRAVERTINE_RIM.get(), new Item.Properties()));

    public static final RegistryObject<Item> MUD_POT = ITEMS.register("mud_pot",
            () -> new BlockItem(ModBlocks.MUD_POT.get(), new Item.Properties()));

    public static final RegistryObject<Item> STEAM_VENT = ITEMS.register("steam_vent",
            () -> new BlockItem(ModBlocks.STEAM_VENT.get(), new Item.Properties()));
    public static final RegistryObject<Item> VOLCANIC_ASH = ITEMS.register("volcanic_ash",
            () -> new BlockItem(ModBlocks.VOLCANIC_ASH.get(), new Item.Properties()));

    public static final RegistryObject<Item> TRAVERTINE = ITEMS.register("travertine",
            () -> new BlockItem(ModBlocks.TRAVERTINE.get(), new Item.Properties()));

    public static final RegistryObject<Item> RHYOLITE = ITEMS.register("rhyolite",
            () -> new BlockItem(ModBlocks.RHYOLITE.get(), new Item.Properties()));
    public static final RegistryObject<Item> ALTERED_RHYOLITE = ITEMS.register("altered_rhyolite",
            () -> new BlockItem(ModBlocks.ALTERED_RHYOLITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> GABBRO = ITEMS.register("gabbro",
            () -> new BlockItem(ModBlocks.GABBRO.get(), new Item.Properties()));

    public static final RegistryObject<Item> PERIDOTITE = ITEMS.register("peridotite",
            () -> new BlockItem(ModBlocks.PERIDOTITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> SERPENTINITE = ITEMS.register("serpentinite",
            () -> new BlockItem(ModBlocks.SERPENTINITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> SCHIST = ITEMS.register("schist",
            () -> new BlockItem(ModBlocks.SCHIST.get(), new Item.Properties()));

    public static final RegistryObject<Item> GNEISS = ITEMS.register("gneiss",
            () -> new BlockItem(ModBlocks.GNEISS.get(), new Item.Properties()));

    public static final RegistryObject<Item> SLATE = ITEMS.register("slate",
            () -> new BlockItem(ModBlocks.SLATE.get(), new Item.Properties()));

    public static final RegistryObject<Item> MARBLE = ITEMS.register("marble",
            () -> new BlockItem(ModBlocks.MARBLE.get(), new Item.Properties()));

    public static final RegistryObject<Item> QUARTZITE = ITEMS.register("quartzite",
            () -> new BlockItem(ModBlocks.QUARTZITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> SHALE = ITEMS.register("shale",
            () -> new BlockItem(ModBlocks.SHALE.get(), new Item.Properties()));

    public static final RegistryObject<Item> OIL_SANDSTONE = ITEMS.register("oil_sandstone",
            () -> new BlockItem(ModBlocks.OIL_SANDSTONE.get(), new Item.Properties()));

    public static final RegistryObject<Item> CHERT = ITEMS.register("chert",
            () -> new BlockItem(ModBlocks.CHERT.get(), new Item.Properties()));

    public static final RegistryObject<Item> BASALT_LAYER = ITEMS.register("basalt_layer",
            () -> new BlockItem(ModBlocks.BASALT_LAYER.get(), new Item.Properties()));
    public static final RegistryObject<Item> COOLING_LAVA_CRUST = ITEMS.register("cooling_lava_crust",
            () -> new BlockItem(ModBlocks.COOLING_LAVA_CRUST.get(), new Item.Properties()));

    public static final RegistryObject<Item> SALT_CRUST = ITEMS.register("salt_crust",
            () -> new BlockItem(ModBlocks.SALT_CRUST.get(), new Item.Properties()));
    /** Salt from a playa's crust, where no other mod's salt is installed (see the crust's loot table). */
    public static final RegistryObject<Item> SALT = ITEMS.register("salt", () -> new Item(new Item.Properties()));

    public static final RegistryObject<Item> VOLCANIC_BLACK_SAND = ITEMS.register("volcanic_black_sand",
            () -> new BlockItem(ModBlocks.VOLCANIC_BLACK_SAND.get(), new Item.Properties()));

    // --- Mineral blocks ------------------------------------------------------

    public static final RegistryObject<Item> PYRITE = ITEMS.register("pyrite",
            () -> new BlockItem(ModBlocks.PYRITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> CHALCOPYRITE = ITEMS.register("chalcopyrite",
            () -> new BlockItem(ModBlocks.CHALCOPYRITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> MALACHITE = ITEMS.register("malachite",
            () -> new BlockItem(ModBlocks.MALACHITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> AZURITE = ITEMS.register("azurite",
            () -> new BlockItem(ModBlocks.AZURITE.get(), new Item.Properties()));

    public static final RegistryObject<Item> QUARTZ_VEIN = ITEMS.register("quartz_vein",
            () -> new BlockItem(ModBlocks.QUARTZ_VEIN.get(), new Item.Properties()));

    public static final RegistryObject<Item> CINNABAR = ITEMS.register("cinnabar",
            () -> new BlockItem(ModBlocks.CINNABAR.get(), new Item.Properties()));

    public static final RegistryObject<Item> GALENA = ITEMS.register("galena",
            () -> new BlockItem(ModBlocks.GALENA.get(), new Item.Properties()));

    // Ore bodies (0.11.3)
    public static final RegistryObject<Item> GOLD_QUARTZ = ITEMS.register("gold_quartz",
            () -> new BlockItem(ModBlocks.GOLD_QUARTZ.get(), new Item.Properties()));
    public static final RegistryObject<Item> GOLD_GNEISS = ITEMS.register("gold_gneiss",
            () -> new BlockItem(ModBlocks.GOLD_GNEISS.get(), new Item.Properties()));
    public static final RegistryObject<Item> GOLD_SCHIST = ITEMS.register("gold_schist",
            () -> new BlockItem(ModBlocks.GOLD_SCHIST.get(), new Item.Properties()));
    public static final RegistryObject<Item> COPPER_PORPHYRY = ITEMS.register("copper_porphyry",
            () -> new BlockItem(ModBlocks.COPPER_PORPHYRY.get(), new Item.Properties()));
    public static final RegistryObject<Item> PYRITE_ROCK = ITEMS.register("pyrite_rock",
            () -> new BlockItem(ModBlocks.PYRITE_ROCK.get(), new Item.Properties()));
    public static final RegistryObject<Item> MALACHITE_ROCK = ITEMS.register("malachite_rock",
            () -> new BlockItem(ModBlocks.MALACHITE_ROCK.get(), new Item.Properties()));
    public static final RegistryObject<Item> AZURITE_ROCK = ITEMS.register("azurite_rock",
            () -> new BlockItem(ModBlocks.AZURITE_ROCK.get(), new Item.Properties()));
    public static final RegistryObject<Item> GOSSAN_BROWN = ITEMS.register("gossan_brown",
            () -> new BlockItem(ModBlocks.GOSSAN_BROWN.get(), new Item.Properties()));
    public static final RegistryObject<Item> GOSSAN_ORANGE = ITEMS.register("gossan_orange",
            () -> new BlockItem(ModBlocks.GOSSAN_ORANGE.get(), new Item.Properties()));
    public static final RegistryObject<Item> GOSSAN_YELLOW = ITEMS.register("gossan_yellow",
            () -> new BlockItem(ModBlocks.GOSSAN_YELLOW.get(), new Item.Properties()));
    public static final RegistryObject<Item> GOLD_GRAVEL = ITEMS.register("gold_gravel",
            () -> new BlockItem(ModBlocks.GOLD_GRAVEL.get(), new Item.Properties()));
    public static final RegistryObject<Item> COPPER_FLOAT = ITEMS.register("copper_float",
            () -> new BlockItem(ModBlocks.COPPER_FLOAT.get(), new Item.Properties()));
    public static final RegistryObject<Item> GOLD_FLOAT = ITEMS.register("gold_float",
            () -> new BlockItem(ModBlocks.GOLD_FLOAT.get(), new Item.Properties()));

    // --- Roman building ------------------------------------------------------

    public static final RegistryObject<Item> QUICKLIME = ITEMS.register("quicklime",
            () -> new DescribedItem(new Item.Properties(), 2));
    public static final RegistryObject<Item> POZZOLANA = ITEMS.register("pozzolana",
            () -> new DescribedItem(new Item.Properties(), 2));
    public static final RegistryObject<Item> PUMICE = ITEMS.register("pumice",
            () -> new DescribedItem(new Item.Properties(), 2));
    public static final RegistryObject<Item> ROMAN_CONCRETE = ITEMS.register("roman_concrete",
            () -> new DescribedBlockItem(ModBlocks.ROMAN_CONCRETE.get(), new Item.Properties(), 2));
    public static final RegistryObject<Item> ROMAN_CONCRETE_MIX = ITEMS.register("roman_concrete_mix",
            () -> new DescribedBlockItem(ModBlocks.ROMAN_CONCRETE_MIX.get(), new Item.Properties(), 2));
    public static final RegistryObject<Item> POLISHED_TUFF = ITEMS.register("polished_tuff",
            () -> new DescribedBlockItem(ModBlocks.POLISHED_TUFF.get(), new Item.Properties(), 1));
    public static final RegistryObject<Item> TUFF_BRICKS = ITEMS.register("tuff_bricks",
            () -> new DescribedBlockItem(ModBlocks.TUFF_BRICKS.get(), new Item.Properties(), 1));
    public static final RegistryObject<Item> PUMICE_BLOCK = ITEMS.register("pumice_block",
            () -> new DescribedBlockItem(ModBlocks.PUMICE_BLOCK.get(), new Item.Properties(), 1));

    // --- Buried ash beds -----------------------------------------------------

    public static final RegistryObject<Item> ASH_BED = ITEMS.register("ash_bed",
            () -> new DescribedBlockItem(ModBlocks.ASH_BED.get(), new Item.Properties(), 2));
    /** With Create a line more: it mills to pozzolana. */
    public static final RegistryObject<Item> WELDED_TUFF = ITEMS.register("welded_tuff",
            () -> new DescribedBlockItem(ModBlocks.WELDED_TUFF.get(), new Item.Properties(), 2, "create"));
    public static final RegistryObject<Item> POLISHED_WELDED_TUFF = ITEMS.register("polished_welded_tuff",
            () -> new BlockItem(ModBlocks.POLISHED_WELDED_TUFF.get(), new Item.Properties()));
    public static final RegistryObject<Item> WELDED_TUFF_BRICKS = ITEMS.register("welded_tuff_bricks",
            () -> new BlockItem(ModBlocks.WELDED_TUFF_BRICKS.get(), new Item.Properties()));
    public static final RegistryObject<Item> WELDED_TUFF_SLAB = ITEMS.register("welded_tuff_slab",
            () -> new BlockItem(ModBlocks.WELDED_TUFF_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> WELDED_TUFF_STAIRS = ITEMS.register("welded_tuff_stairs",
            () -> new BlockItem(ModBlocks.WELDED_TUFF_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> WELDED_TUFF_WALL = ITEMS.register("welded_tuff_wall",
            () -> new BlockItem(ModBlocks.WELDED_TUFF_WALL.get(), new Item.Properties()));
    public static final RegistryObject<Item> WELDED_TUFF_BRICK_SLAB = ITEMS.register("welded_tuff_brick_slab",
            () -> new BlockItem(ModBlocks.WELDED_TUFF_BRICK_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> WELDED_TUFF_BRICK_STAIRS = ITEMS.register("welded_tuff_brick_stairs",
            () -> new BlockItem(ModBlocks.WELDED_TUFF_BRICK_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> WELDED_TUFF_BRICK_WALL = ITEMS.register("welded_tuff_brick_wall",
            () -> new BlockItem(ModBlocks.WELDED_TUFF_BRICK_WALL.get(), new Item.Properties()));

    // --- Worked rock forms (polished, slab, stairs, wall) -------------------

    public static final RegistryObject<Item> POLISHED_TRAVERTINE = ITEMS.register("polished_travertine",
            () -> new BlockItem(ModBlocks.POLISHED_TRAVERTINE.get(), new Item.Properties()));
    public static final RegistryObject<Item> TRAVERTINE_SLAB = ITEMS.register("travertine_slab",
            () -> new BlockItem(ModBlocks.TRAVERTINE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> TRAVERTINE_STAIRS = ITEMS.register("travertine_stairs",
            () -> new BlockItem(ModBlocks.TRAVERTINE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> TRAVERTINE_WALL = ITEMS.register("travertine_wall",
            () -> new BlockItem(ModBlocks.TRAVERTINE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_RHYOLITE = ITEMS.register("polished_rhyolite",
            () -> new BlockItem(ModBlocks.POLISHED_RHYOLITE.get(), new Item.Properties()));
    public static final RegistryObject<Item> RHYOLITE_SLAB = ITEMS.register("rhyolite_slab",
            () -> new BlockItem(ModBlocks.RHYOLITE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> RHYOLITE_STAIRS = ITEMS.register("rhyolite_stairs",
            () -> new BlockItem(ModBlocks.RHYOLITE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> RHYOLITE_WALL = ITEMS.register("rhyolite_wall",
            () -> new BlockItem(ModBlocks.RHYOLITE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_GABBRO = ITEMS.register("polished_gabbro",
            () -> new BlockItem(ModBlocks.POLISHED_GABBRO.get(), new Item.Properties()));
    public static final RegistryObject<Item> GABBRO_SLAB = ITEMS.register("gabbro_slab",
            () -> new BlockItem(ModBlocks.GABBRO_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> GABBRO_STAIRS = ITEMS.register("gabbro_stairs",
            () -> new BlockItem(ModBlocks.GABBRO_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> GABBRO_WALL = ITEMS.register("gabbro_wall",
            () -> new BlockItem(ModBlocks.GABBRO_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_PERIDOTITE = ITEMS.register("polished_peridotite",
            () -> new BlockItem(ModBlocks.POLISHED_PERIDOTITE.get(), new Item.Properties()));
    public static final RegistryObject<Item> PERIDOTITE_SLAB = ITEMS.register("peridotite_slab",
            () -> new BlockItem(ModBlocks.PERIDOTITE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> PERIDOTITE_STAIRS = ITEMS.register("peridotite_stairs",
            () -> new BlockItem(ModBlocks.PERIDOTITE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> PERIDOTITE_WALL = ITEMS.register("peridotite_wall",
            () -> new BlockItem(ModBlocks.PERIDOTITE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_SERPENTINITE = ITEMS.register("polished_serpentinite",
            () -> new BlockItem(ModBlocks.POLISHED_SERPENTINITE.get(), new Item.Properties()));
    public static final RegistryObject<Item> SERPENTINITE_SLAB = ITEMS.register("serpentinite_slab",
            () -> new BlockItem(ModBlocks.SERPENTINITE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> SERPENTINITE_STAIRS = ITEMS.register("serpentinite_stairs",
            () -> new BlockItem(ModBlocks.SERPENTINITE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> SERPENTINITE_WALL = ITEMS.register("serpentinite_wall",
            () -> new BlockItem(ModBlocks.SERPENTINITE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_SCHIST = ITEMS.register("polished_schist",
            () -> new BlockItem(ModBlocks.POLISHED_SCHIST.get(), new Item.Properties()));
    public static final RegistryObject<Item> SCHIST_SLAB = ITEMS.register("schist_slab",
            () -> new BlockItem(ModBlocks.SCHIST_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> SCHIST_STAIRS = ITEMS.register("schist_stairs",
            () -> new BlockItem(ModBlocks.SCHIST_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> SCHIST_WALL = ITEMS.register("schist_wall",
            () -> new BlockItem(ModBlocks.SCHIST_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_GNEISS = ITEMS.register("polished_gneiss",
            () -> new BlockItem(ModBlocks.POLISHED_GNEISS.get(), new Item.Properties()));
    public static final RegistryObject<Item> GNEISS_SLAB = ITEMS.register("gneiss_slab",
            () -> new BlockItem(ModBlocks.GNEISS_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> GNEISS_STAIRS = ITEMS.register("gneiss_stairs",
            () -> new BlockItem(ModBlocks.GNEISS_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> GNEISS_WALL = ITEMS.register("gneiss_wall",
            () -> new BlockItem(ModBlocks.GNEISS_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_SLATE = ITEMS.register("polished_slate",
            () -> new BlockItem(ModBlocks.POLISHED_SLATE.get(), new Item.Properties()));
    public static final RegistryObject<Item> SLATE_SLAB = ITEMS.register("slate_slab",
            () -> new BlockItem(ModBlocks.SLATE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> SLATE_STAIRS = ITEMS.register("slate_stairs",
            () -> new BlockItem(ModBlocks.SLATE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> SLATE_WALL = ITEMS.register("slate_wall",
            () -> new BlockItem(ModBlocks.SLATE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_MARBLE = ITEMS.register("polished_marble",
            () -> new BlockItem(ModBlocks.POLISHED_MARBLE.get(), new Item.Properties()));
    public static final RegistryObject<Item> MARBLE_SLAB = ITEMS.register("marble_slab",
            () -> new BlockItem(ModBlocks.MARBLE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> MARBLE_STAIRS = ITEMS.register("marble_stairs",
            () -> new BlockItem(ModBlocks.MARBLE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> MARBLE_WALL = ITEMS.register("marble_wall",
            () -> new BlockItem(ModBlocks.MARBLE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_QUARTZITE = ITEMS.register("polished_quartzite",
            () -> new BlockItem(ModBlocks.POLISHED_QUARTZITE.get(), new Item.Properties()));
    public static final RegistryObject<Item> QUARTZITE_SLAB = ITEMS.register("quartzite_slab",
            () -> new BlockItem(ModBlocks.QUARTZITE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> QUARTZITE_STAIRS = ITEMS.register("quartzite_stairs",
            () -> new BlockItem(ModBlocks.QUARTZITE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> QUARTZITE_WALL = ITEMS.register("quartzite_wall",
            () -> new BlockItem(ModBlocks.QUARTZITE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_SHALE = ITEMS.register("polished_shale",
            () -> new BlockItem(ModBlocks.POLISHED_SHALE.get(), new Item.Properties()));
    public static final RegistryObject<Item> SHALE_SLAB = ITEMS.register("shale_slab",
            () -> new BlockItem(ModBlocks.SHALE_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> SHALE_STAIRS = ITEMS.register("shale_stairs",
            () -> new BlockItem(ModBlocks.SHALE_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> SHALE_WALL = ITEMS.register("shale_wall",
            () -> new BlockItem(ModBlocks.SHALE_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> POLISHED_CHERT = ITEMS.register("polished_chert",
            () -> new BlockItem(ModBlocks.POLISHED_CHERT.get(), new Item.Properties()));
    public static final RegistryObject<Item> CHERT_SLAB = ITEMS.register("chert_slab",
            () -> new BlockItem(ModBlocks.CHERT_SLAB.get(), new Item.Properties()));
    public static final RegistryObject<Item> CHERT_STAIRS = ITEMS.register("chert_stairs",
            () -> new BlockItem(ModBlocks.CHERT_STAIRS.get(), new Item.Properties()));
    public static final RegistryObject<Item> CHERT_WALL = ITEMS.register("chert_wall",
            () -> new BlockItem(ModBlocks.CHERT_WALL.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_ORANGE_SLAB = ITEMS.register("microbial_mat_orange_slab",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_ORANGE_SLAB.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_YELLOW_SLAB = ITEMS.register("microbial_mat_yellow_slab",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_YELLOW_SLAB.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_BROWN_SLAB = ITEMS.register("microbial_mat_brown_slab",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_BROWN_SLAB.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_GREEN_SLAB = ITEMS.register("microbial_mat_green_slab",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_GREEN_SLAB.get(), new Item.Properties()));

    public static final RegistryObject<Item> SINTER_CRUST_SLAB = ITEMS.register("sinter_crust_slab",
            () -> new BlockItem(ModBlocks.SINTER_CRUST_SLAB.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_ORANGE = ITEMS.register("microbial_mat_orange",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_ORANGE.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_YELLOW = ITEMS.register("microbial_mat_yellow",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_YELLOW.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_BROWN = ITEMS.register("microbial_mat_brown",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_BROWN.get(), new Item.Properties()));

    public static final RegistryObject<Item> MICROBIAL_MAT_GREEN = ITEMS.register("microbial_mat_green",
            () -> new BlockItem(ModBlocks.MICROBIAL_MAT_GREEN.get(), new Item.Properties()));

    // --- Instruments ---------------------------------------------------------
    //
    // These are the first things in the mod a player holds rather than stumbles across. Everything
    // the simulation knows was previously reachable only through /geology, which means it was
    // reachable only by someone who already knew the mod was there. An instrument makes the model
    // discoverable, and in a classroom it is the difference between a demonstration and a lesson.

    public static final RegistryObject<Item> THERMOELECTRIC_GENERATOR = ITEMS.register("thermoelectric_generator",
            () -> new DescribedBlockItem(ModBlocks.THERMOELECTRIC_GENERATOR.get(), new Item.Properties(), 3, "electrodynamics"));

    public static final RegistryObject<Item> GEOTHERMAL_TURBINE = ITEMS.register("geothermal_turbine",
            () -> new DescribedBlockItem(ModBlocks.GEOTHERMAL_TURBINE.get(), new Item.Properties(), 3, "electrodynamics", "create"));

    public static final RegistryObject<Item> HEAT_EXCHANGER = ITEMS.register("heat_exchanger",
            () -> new DescribedBlockItem(ModBlocks.HEAT_EXCHANGER.get(), new Item.Properties(), 3));

    public static final RegistryObject<Item> HEAT_PIPE = ITEMS.register("heat_pipe",
            () -> new DescribedBlockItem(ModBlocks.HEAT_PIPE.get(), new Item.Properties(), 1));

    public static final RegistryObject<Item> RADIATOR = ITEMS.register("radiator",
            () -> new DescribedBlockItem(ModBlocks.RADIATOR.get(), new Item.Properties(), 2, "toughasnails", "sereneseasons"));

    public static final RegistryObject<Item> WELL_PUMP = ITEMS.register("well_pump",
            () -> new DescribedBlockItem(ModBlocks.WELL_PUMP.get(), new Item.Properties(), 3, "electrodynamics", "create"));

    public static final RegistryObject<Item> WELLHEAD = ITEMS.register("wellhead",
            () -> new DescribedBlockItem(ModBlocks.WELLHEAD.get(), new Item.Properties(), 2, "createdieselgenerators"));

    /** A bucket of crude oil from a well head. */
    /**
     * A bucket of crude oil. It burns in a furnace -- smoky, but long: as long as a bucket of lava, less a fifth -- and the
     * empty bucket is left; refining it is Create Diesel Generators' work.
     */
    public static final RegistryObject<Item> CRUDE_OIL_BUCKET = ITEMS.register("crude_oil_bucket",
            () -> new net.minecraft.world.item.BucketItem(ModFluids.CRUDE_OIL, new Item.Properties()
                    .craftRemainder(net.minecraft.world.item.Items.BUCKET).stacksTo(1)) {
                @Override
                public int getBurnTime(net.minecraft.world.item.ItemStack stack,
                                       @org.jetbrains.annotations.Nullable net.minecraft.world.item.crafting.RecipeType<?> type) {
                    return 16000;
                }
            });

    /** A bucket of sea water: it pours out as water that waters no field. */
    public static final RegistryObject<Item> SEA_WATER_BUCKET = ITEMS.register("sea_water_bucket",
            () -> new net.minecraft.world.item.BucketItem(ModFluids.SEA_WATER, new Item.Properties()
                    .craftRemainder(net.minecraft.world.item.Items.BUCKET).stacksTo(1)) {
                @Override
                public void appendHoverText(net.minecraft.world.item.ItemStack stack, @org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level,
                                            java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
                    tooltip.add(net.minecraft.network.chat.Component.translatable("item.fts_geology.sea_water_bucket.tooltip")
                            .withStyle(net.minecraft.ChatFormatting.GRAY));
                }
            });

    public static final RegistryObject<Item> WELL_CASING = ITEMS.register("well_casing",
            () -> new DescribedBlockItem(ModBlocks.WELL_CASING.get(), new Item.Properties(), 2));

    public static final RegistryObject<Item> SEISMIC_ISOLATOR = ITEMS.register("seismic_isolator",
            () -> new DescribedBlockItem(ModBlocks.SEISMIC_ISOLATOR.get(), new Item.Properties(), 3));

    public static final RegistryObject<Item> SEISMOGRAPH = ITEMS.register("seismograph",
            () -> new DescribedBlockItem(ModBlocks.SEISMOGRAPH.get(), new Item.Properties(), 3));

    // A weather station: each instrument says in its tooltip what it reads and where it wants to stand.
    public static final RegistryObject<Item> BAROMETER = describedWall("barometer", ModBlocks.BAROMETER, ModBlocks.WALL_BAROMETER, 2);
    public static final RegistryObject<Item> ANEMOMETER = described("anemometer", ModBlocks.ANEMOMETER, 2);
    public static final RegistryObject<Item> HYGROMETER = describedWall("hygrometer", ModBlocks.HYGROMETER, ModBlocks.WALL_HYGROMETER, 2);
    public static final RegistryObject<Item> RAIN_GAUGE = described("rain_gauge", ModBlocks.RAIN_GAUGE, 3);
    public static final RegistryObject<Item> THERMOMETER = describedWall("thermometer", ModBlocks.THERMOMETER, ModBlocks.WALL_THERMOMETER, 2);
    public static final RegistryObject<Item> SOIL_PROBE = described("soil_probe", ModBlocks.SOIL_PROBE, 2);
    public static final RegistryObject<Item> TILTMETER = described("tiltmeter", ModBlocks.TILTMETER, 3);
    public static final RegistryObject<Item> GPS_STATION = described("gps_station", ModBlocks.GPS_STATION, 3);
    public static final RegistryObject<Item> GAS_METER = described("gas_meter", ModBlocks.GAS_METER, 3);
    public static final RegistryObject<Item> WEATHER_TERMINAL = described("weather_terminal", ModBlocks.WEATHER_TERMINAL, 4);

    private static RegistryObject<Item> described(String name, RegistryObject<net.minecraft.world.level.block.Block> block, int lines) {
        return ITEMS.register(name, () -> new com.jeladastudios.ftsgeology.item.DescribedBlockItem(block.get(), new Item.Properties(), lines));
    }

    /** A described block item that places {@code block} on the ground and {@code wall} against a wall. */
    private static RegistryObject<Item> describedWall(String name, RegistryObject<net.minecraft.world.level.block.Block> block,
                                                      RegistryObject<net.minecraft.world.level.block.Block> wall, int lines) {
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
    public static final RegistryObject<Item> GEOLOGISTS_HAMMER = ITEMS.register("geologists_hammer",
            () -> new GeologistsHammerItem(new Item.Properties().durability(256)));

    /** Strike of the nearest boundary, and what the two plates are doing across it. */
    public static final RegistryObject<Item> FAULT_COMPASS = ITEMS.register("fault_compass",
            () -> new FaultCompassItem(new Item.Properties().stacksTo(1)));

    /** In-game field guide documenting landscape reading, instruments, hydrothermal systems, volcanoes, earthquakes, and commands. */
    public static final RegistryObject<Item> FIELD_GUIDE = ITEMS.register("field_guide",
            () -> new FieldGuideItem(new Item.Properties().stacksTo(1)));

    /** Bores down from a block and brings up the core: the beds under it, deposits named, the water table. */
    public static final RegistryObject<Item> CORE_DRILL = ITEMS.register("core_drill",
            () -> new com.jeladastudios.ftsgeology.item.CoreDrillItem(new Item.Properties().durability(64)));

    /** What the core drill brings up. */
    public static final RegistryObject<Item> CORE_SAMPLE = ITEMS.register("core_sample",
            () -> new com.jeladastudios.ftsgeology.item.CoreSampleItem(new Item.Properties().stacksTo(1)));

    /** Estimated gradient, geothermal suitability, and whether a well here would reach a reservoir. */
    public static final RegistryObject<Item> GEOTHERMAL_PROBE = ITEMS.register("geothermal_probe",
            () -> new com.jeladastudios.ftsgeology.item.GeothermalProbeItem(new Item.Properties().stacksTo(1)));

    /** Swirled in a stream over its gravel: the heavy grains the stream carries down, gold among them below a reef. */
    public static final RegistryObject<Item> GOLD_PAN = ITEMS.register("gold_pan",
            () -> new com.jeladastudios.ftsgeology.item.GoldPanItem(new Item.Properties().durability(256)));

    /** Carried, it takes down the rocks, the finds and the quakes; opened, it shows them. */
    public static final RegistryObject<Item> FIELD_NOTEBOOK = ITEMS.register("field_notebook",
            () -> new com.jeladastudios.ftsgeology.item.FieldNotebookItem(new Item.Properties().stacksTo(1)));

    /** A blank geological map; opened, it fills in with the rock and the faults as its holder walks. */
    public static final RegistryObject<Item> GEOLOGY_MAP = ITEMS.register("geology_map",
            () -> new com.jeladastudios.ftsgeology.item.GeologyMapItem(new Item.Properties()));

    public static final RegistryObject<Item> LARCH_LEAVES = ITEMS.register("larch_leaves",
            () -> new BlockItem(ModBlocks.LARCH_LEAVES.get(), new Item.Properties()));
    public static final RegistryObject<Item> ASPEN_LEAVES = ITEMS.register("aspen_leaves",
            () -> new BlockItem(ModBlocks.ASPEN_LEAVES.get(), new Item.Properties()));
    public static final RegistryObject<Item> MAPLE_LEAVES = ITEMS.register("maple_leaves",
            () -> new BlockItem(ModBlocks.MAPLE_LEAVES.get(), new Item.Properties()));
    public static final RegistryObject<Item> CEDAR_LEAVES = ITEMS.register("cedar_leaves",
            () -> new BlockItem(ModBlocks.CEDAR_LEAVES.get(), new Item.Properties()));
    public static final RegistryObject<Item> SEQUOIA_LEAVES = ITEMS.register("sequoia_leaves",
            () -> new BlockItem(ModBlocks.SEQUOIA_LEAVES.get(), new Item.Properties()));
    public static final RegistryObject<Item> STONE_PINE_LEAVES = ITEMS.register("stone_pine_leaves",
            () -> new BlockItem(ModBlocks.STONE_PINE_LEAVES.get(), new Item.Properties()));

    static {
        RockOreBlocks.registerItems();
    }

    private ModItems() {}
}
