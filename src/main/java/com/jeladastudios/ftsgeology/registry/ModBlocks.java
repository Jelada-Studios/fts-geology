// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.registry;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.GeyserChamberBlock;
import com.jeladastudios.ftsgeology.block.GeyserCoreBlock;
import com.jeladastudios.ftsgeology.block.GeyserIgniterBlock;
import com.jeladastudios.ftsgeology.block.HotSpringBlock;
import com.jeladastudios.ftsgeology.block.SeismographBlock;
import com.jeladastudios.ftsgeology.block.SpringSourceBlock;
import com.jeladastudios.ftsgeology.block.VolcanoCoreBlock;
import com.jeladastudios.ftsgeology.block.VolcanoIgniterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.SandBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** All blocks introduced by the mod. */
public final class ModBlocks {

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, GeysersMod.MODID);

    /** The thermodynamic brain: holds temperature/pressure state and ticks. */
    public static final RegistryObject<Block> GEYSER_CORE = BLOCKS.register("geyser_core",
            () -> new GeyserCoreBlock(BlockBehaviour.Properties.copy(Blocks.DEEPSLATE)
                    .mapColor(MapColor.COLOR_BLACK)
                    .lightLevel(s -> 6)          // faint glow so you can find it when digging down
                    .strength(-1.0F, 3600000.0F) // unbreakable by hand; technical block
                    .noLootTable()));

    /** Marks the water/steam accumulation chamber volume around the core. */
    public static final RegistryObject<Block> GEYSER_CHAMBER = BLOCKS.register("geyser_chamber",
            () -> new GeyserChamberBlock(BlockBehaviour.Properties.copy(Blocks.DEEPSLATE)
                    .strength(-1.0F, 3600000.0F)
                    .noLootTable()));

    /** Player-placeable "seed" that forms a geyser below it after a short delay. */
    public static final RegistryObject<Block> GEYSER_IGNITER = BLOCKS.register("geyser_igniter",
            () -> new GeyserIgniterBlock(BlockBehaviour.Properties.copy(Blocks.MAGMA_BLOCK)
                    .lightLevel(s -> 7)
                    .strength(1.5F)));

    /** Warm bed of a hot spring - put water on top for a cosy, snow-melting, freeze-proof pool. */
    public static final RegistryObject<Block> HOT_SPRING = BLOCKS.register("hot_spring",
            () -> new HotSpringBlock(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .lightLevel(s -> 4)
                    .strength(1.2F)));

    /** The deep, unreachable end of a hot spring. Unbreakable and blast-proof, so a quake cannot take it. */
    /**
     * The water standing in a traced river. Water in every way a player can feel, but it never moves, so a river's
     * surface may come down a valley a block at a time; see {@link com.jeladastudios.ftsgeology.registry.ModFluids}.
     */
    public static final RegistryObject<Block> RIVER_WATER = BLOCKS.register("river_water",
            () -> new com.jeladastudios.ftsgeology.block.RiverWaterBlock(
                    () -> (net.minecraft.world.level.material.FlowingFluid) ModFluids.RIVER_WATER.get(),
                    BlockBehaviour.Properties.copy(Blocks.WATER).noLootTable()));

    /** Sea water poured out of a bucket: water, but it waters no field; see {@link ModFluids#SEA_WATER}. */
    public static final RegistryObject<Block> SEA_WATER = BLOCKS.register("sea_water",
            () -> new net.minecraft.world.level.block.LiquidBlock(
                    () -> (net.minecraft.world.level.material.FlowingFluid) ModFluids.SEA_WATER.get(),
                    BlockBehaviour.Properties.copy(Blocks.WATER).noLootTable()));

    /** A film of rain water in a hollow, laid and taken back by the ground's water; see {@code Puddles}. */
    public static final RegistryObject<Block> PUDDLE = BLOCKS.register("puddle",
            () -> new com.jeladastudios.ftsgeology.block.PuddleBlock(BlockBehaviour.Properties.of()
                    .mapColor(net.minecraft.world.level.material.MapColor.WATER).replaceable().noCollission().instabreak()
                    .noLootTable().noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)
                    .sound(net.minecraft.world.level.block.SoundType.WET_GRASS)));

    /**
     * Air. For a short while a spring's runoff lay over its microbial mats as a thin sheet of water; none is laid any more,
     * and where a world still has some, there is nothing to see, to touch or to build round. The name stays, so that such
     * a world opens without a missing block.
     */
    public static final RegistryObject<Block> SPRING_FILM = BLOCKS.register("spring_film",
            () -> new net.minecraft.world.level.block.AirBlock(BlockBehaviour.Properties.of()
                    .replaceable().noCollission().noLootTable().air()));

    public static final RegistryObject<Block> SPRING_SOURCE = BLOCKS.register("spring_source",
            () -> new SpringSourceBlock(BlockBehaviour.Properties.copy(Blocks.DEEPSLATE)
                    .strength(-1.0F, 3600000.0F)
                    .noLootTable()));

    /** Technical block driving a volcano's eruption cycle. */
    public static final RegistryObject<Block> VOLCANO_CORE = BLOCKS.register("volcano_core",
            () -> new VolcanoCoreBlock(BlockBehaviour.Properties.copy(Blocks.BASALT)
                    .strength(-1.0F, 3600000.0F)
                    .noLootTable()));

    /** Player-placeable seed that carves a whole volcano below it after a short delay. */
    public static final RegistryObject<Block> VOLCANO_IGNITER = BLOCKS.register("volcano_igniter",
            () -> new VolcanoIgniterBlock(BlockBehaviour.Properties.copy(Blocks.MAGMA_BLOCK)
                    .lightLevel(s -> 9)
                    .strength(2.0F)));

    /** A seismograph station: one gives distance but not direction; see {@code SeismographBlockEntity}. */
    public static final RegistryObject<Block> SEISMOGRAPH = BLOCKS.register("seismograph",
            () -> new SeismographBlock(BlockBehaviour.Properties.copy(Blocks.LODESTONE)
                    .mapColor(MapColor.COLOR_LIGHT_GRAY)
                    .strength(2.5F)
                    .noOcclusion()));

    /** A thermoelectric generator: Forge Energy from a hot plate against a cold side, nothing moving. */
    public static final RegistryObject<Block> THERMOELECTRIC_GENERATOR = BLOCKS.register("thermoelectric_generator",
            () -> new com.jeladastudios.ftsgeology.block.ThermoelectricBlock(BlockBehaviour.Properties.copy(Blocks.IRON_BLOCK)
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    /** A geothermal turbine: Forge Energy from the heat a well under it reaches. */
    public static final RegistryObject<Block> GEOTHERMAL_TURBINE = BLOCKS.register("geothermal_turbine",
            () -> new com.jeladastudios.ftsgeology.block.GeothermalTurbineBlock(BlockBehaviour.Properties.copy(Blocks.COPPER_BLOCK)
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    /** A heat exchanger: heat off a hot spring, a geyser's vent, a steam vent or a well, for radiators (round 277). */
    public static final RegistryObject<Block> HEAT_EXCHANGER = BLOCKS.register("heat_exchanger",
            () -> new com.jeladastudios.ftsgeology.heating.HeatExchangerBlock(BlockBehaviour.Properties.copy(Blocks.COPPER_BLOCK)
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()));

    /** Copper heat pipe: carries an exchanger's heat to radiators. */
    public static final RegistryObject<Block> HEAT_PIPE = BLOCKS.register("heat_pipe",
            () -> new com.jeladastudios.ftsgeology.heating.HeatPipeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(1.5F, 4.0F)
                    .sound(SoundType.COPPER)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    /** A radiator: gives off the heat an exchanger sends it, and melts snow and ice round it. */
    public static final RegistryObject<Block> RADIATOR = BLOCKS.register("radiator",
            () -> new com.jeladastudios.ftsgeology.heating.RadiatorBlock(BlockBehaviour.Properties.copy(Blocks.IRON_BLOCK)
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 6.0F)
                    .requiresCorrectToolForDrops()));

    /** A well pump: groundwater up a well casing, on Forge Energy. */
    public static final RegistryObject<Block> WELL_PUMP = BLOCKS.register("well_pump",
            () -> new com.jeladastudios.ftsgeology.block.WellPumpBlock(BlockBehaviour.Properties.copy(Blocks.IRON_BLOCK)
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    /** A well head on a well cased down into an oil field's oil: crude oil up the casing; see {@code WellheadBlockEntity}. */
    public static final RegistryObject<Block> WELLHEAD = BLOCKS.register("wellhead",
            () -> new com.jeladastudios.ftsgeology.block.WellheadBlock(BlockBehaviour.Properties.copy(Blocks.IRON_BLOCK)
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    /** Crude oil poured out of a bucket. */
    public static final RegistryObject<Block> CRUDE_OIL = BLOCKS.register("crude_oil",
            () -> new net.minecraft.world.level.block.LiquidBlock(
                    () -> (net.minecraft.world.level.material.FlowingFluid) ModFluids.CRUDE_OIL.get(),
                    BlockBehaviour.Properties.copy(Blocks.WATER).mapColor(MapColor.COLOR_BLACK).noLootTable()));

    /** A seismic isolator: a rubber bearing a building is set on, which takes most of a quake's shaking off it. */
    public static final RegistryObject<Block> SEISMIC_ISOLATOR = BLOCKS.register("seismic_isolator",
            () -> new com.jeladastudios.ftsgeology.block.SeismicIsolatorBlock(BlockBehaviour.Properties.copy(Blocks.IRON_BLOCK)
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(4.0F, 9.0F)
                    .requiresCorrectToolForDrops()));

    /** Well casing: the steel pipe a turbine's well is lined with, down to the heat. */
    public static final RegistryObject<Block> WELL_CASING = BLOCKS.register("well_casing",
            () -> new com.jeladastudios.ftsgeology.block.WellCasingBlock(BlockBehaviour.Properties.copy(Blocks.IRON_BARS)
                    .mapColor(MapColor.METAL)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    /** Native sulfur: the yellow crust around fumaroles, the acidic counterpart to calcite and travertine. */
    public static final RegistryObject<Block> NATIVE_SULFUR = BLOCKS.register("native_sulfur",
            () -> new com.jeladastudios.ftsgeology.block.NativeSulfurBlock(
                    BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.COLOR_YELLOW)
                    .strength(0.8F)
                    .requiresCorrectToolForDrops()));

    /** Sinter: the pale silica shelf a hot spring builds at its own lip as its water cools. */
    public static final RegistryObject<Block> SINTER = BLOCKS.register("sinter",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(0.9F)));

    /**
     * Sinter slab: the half step a geyser's sinter is laid in where its cone or its hill slopes away, and the steps of a
     * small geyser's flat. Ground, not a builder's slab: no recipe makes it.
     */
    public static final RegistryObject<Block> SINTER_SLAB = BLOCKS.register("sinter_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(0.9F)));

    /**
     * Grass slab: the half step the relief world lays on a grassy slope where the ground climbs by one block
     * ({@code WorldgenRevision.SURFACE_SLABS}), so the slope can be walked without a jump. It wears the grass block's own
     * faces and the biome's green. Ground, not a builder's slab: dug, it gives dirt, and itself only with silk touch.
     * Animals are born on it as on grass (the spawnable-on tags carry it): a bottom slab's top is not a full face, and
     * left at the game's rule, the steps took the grassy slopes' spawn spots away. Bone meal on it grows grass and
     * flowers as on the grass block (GrassSlabBlock).
     */
    public static final RegistryObject<Block> GRASS_SLAB = BLOCKS.register("grass_slab",
            () -> new com.jeladastudios.ftsgeology.block.GrassSlabBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.GRASS)
                    .strength(0.6F)
                    .sound(SoundType.GRASS)
                    .isValidSpawn((state, getter, pos, type) -> true)));

    /**
     * Coarse dirt slab: a grass slab or dirt slab that a lava flow's edge scorched (round 402), as a grass block by it
     * turns to coarse dirt. It weathers back to a dirt slab as coarse dirt does to dirt (LavaWeathering), and grass
     * takes that again. The coarse dirt's own faces; dug, it gives itself.
     */
    public static final RegistryObject<Block> COARSE_DIRT_SLAB = BLOCKS.register("coarse_dirt_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.COARSE_DIRT)));

    /**
     * Tuff slab: the half step on the tuff of a large volcano's flank ({@code WorldgenRevision.OWNER_420}); the game had
     * none in this version. The tuff's own faces.
     */
    public static final RegistryObject<Block> TUFF_SLAB = BLOCKS.register("tuff_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.TUFF)));

    /** Dirt slab: a half step of bare dirt, which grass near it takes back to a grass slab (DirtSlabBlock). */
    public static final RegistryObject<Block> DIRT_SLAB = BLOCKS.register("dirt_slab",
            () -> new com.jeladastudios.ftsgeology.block.DirtSlabBlock(BlockBehaviour.Properties.copy(Blocks.DIRT)));

    /**
     * Sand slab: the half step the relief world lays on sand, on a dune, a beach and a desert's slope
     * ({@code WorldgenRevision.SURFACE_SLABS}), where it laid sandstone's before and the sand came out striped with
     * stone. The sand's own faces and its shovel, but it does not fall: a dune's steps would slide off at the first
     * block touched. Crafted as other slabs are, so it is a builder's slab as well: monsters are not born on the lower
     * half, as on any slab, but a desert's own animals are.
     */
    public static final RegistryObject<Block> SAND_SLAB = BLOCKS.register("sand_slab", () -> sandSlab(Blocks.SAND));

    /** Red sand slab: the same half step over red sand. */
    public static final RegistryObject<Block> RED_SAND_SLAB = BLOCKS.register("red_sand_slab", () -> sandSlab(Blocks.RED_SAND));

    /**
     * Terracotta slabs: the half steps over the badlands' banded clay and on the skirts of the volcanoes standing in it
     * ({@code WorldgenRevision.VOLCANO_SKIRTS}); the game has none. The seven colours the bands have, each with the game's
     * own faces, by the clay each lies on.
     */
    public static final java.util.Map<Block, RegistryObject<Block>> TERRACOTTA_SLABS = terracottaSlabs();

    private static java.util.Map<Block, RegistryObject<Block>> terracottaSlabs() {
        java.util.Map<Block, RegistryObject<Block>> m = new java.util.LinkedHashMap<>();
        Block[] clays = {Blocks.TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA, Blocks.BROWN_TERRACOTTA,
                Blocks.RED_TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA};
        String[] names = {"terracotta_slab", "orange_terracotta_slab", "yellow_terracotta_slab", "brown_terracotta_slab",
                "red_terracotta_slab", "white_terracotta_slab", "light_gray_terracotta_slab"};
        for (int i = 0; i < clays.length; i++) {
            Block clay = clays[i];
            m.put(clay, BLOCKS.register(names[i], () -> new SlabBlock(BlockBehaviour.Properties.copy(clay))));
        }
        return java.util.Collections.unmodifiableMap(m);
    }

    private static Block sandSlab(Block sand) {
        return new SlabBlock(BlockBehaviour.Properties.copy(sand).isValidSpawn((state, getter, pos, type) ->
                type.getCategory() == net.minecraft.world.entity.MobCategory.CREATURE
                        || state.isFaceSturdy(getter, pos, net.minecraft.core.Direction.UP) && state.getLightEmission(getter, pos) < 14));
    }

    /**
     * Geyser nozzle: a small geyser's sinter cone, its mound, throat and lip, playing on a clock every client keeps for
     * itself (see GeyserNozzleBlock). Not a vent: no turbine, well or API reads it as one.
     */
    public static final RegistryObject<Block> GEYSER_NOZZLE = BLOCKS.register("geyser_nozzle",
            () -> new com.jeladastudios.ftsgeology.block.GeyserNozzleBlock(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(1.0F, 3.0F)
                    .noOcclusion()));

    /**
     * Travertine rim: the white dam of a live terrace pool, its overflow running down its open face (TravertineRimBlock).
     * Ground the water laid, not a builder's block: no recipe makes it.
     */
    public static final RegistryObject<Block> TRAVERTINE_RIM = BLOCKS.register("travertine_rim",
            () -> new com.jeladastudios.ftsgeology.block.TravertineRimBlock(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.SNOW)
                    .strength(1.0F, 3.0F)));

    // --- Geothermal basin blocks ---------------------------------------------
    //
    // Terrain blocks forming the floor of active geothermal fields and thermal basins.

    /** Sinter crust: pale, cracked, thin mineral crust over dead geothermal ground. */
    public static final RegistryObject<Block> SINTER_CRUST = BLOCKS.register("sinter_crust",
            () -> new com.jeladastudios.ftsgeology.block.SinterCrustBlock(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(1.0F, 2.0F)
                    .requiresCorrectToolForDrops()));

    /** Mud pot: viscous grey-brown bubbling geothermal mud slurry. */
    public static final RegistryObject<Block> MUD_POT = BLOCKS.register("mud_pot",
            () -> new com.jeladastudios.ftsgeology.block.MudPotBlock(
                    BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.DIRT)
                    .strength(0.8F)));

    /** Volcanic ash, laid in layers like snow: soft, dug by hand, and holds no torch. */
    public static final RegistryObject<Block> VOLCANIC_ASH = BLOCKS.register("volcanic_ash",
            () -> new com.jeladastudios.ftsgeology.block.VolcanicAshBlock(
                    BlockBehaviour.Properties.copy(Blocks.SNOW)
                            .mapColor(MapColor.COLOR_GRAY)
                            .strength(0.4F)
                            .sound(net.minecraft.world.level.block.SoundType.SAND)
                            .noOcclusion()));

    /** Steam vent: dark hydrothermal rock with a degassing orifice, mineral staining, and faint glow. */
    public static final RegistryObject<Block> STEAM_VENT = BLOCKS.register("steam_vent",
            () -> new com.jeladastudios.ftsgeology.block.SteamVentBlock(
                    BlockBehaviour.Properties.copy(Blocks.BASALT)
                            .mapColor(MapColor.COLOR_BLACK)
                            .lightLevel(s -> 3)
                            .strength(2.0F, 6.0F)
                            // A chimney is not a solid cube, so it must not be asked to act like
                            // one: without this the narrower parts darken everything under them.
                            .noOcclusion()
                            .requiresCorrectToolForDrops()));

    // --- Geological rock blocks ---------------------------------------------

    /** Travertine: banded carbonate deposited around hot spring terraces. */
    public static final RegistryObject<Block> TRAVERTINE = BLOCKS.register("travertine",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.TERRACOTTA_LIGHT_GRAY)
                    .strength(1.0F, 3.0F)));

    /** Rhyolite: pale pinkish-grey fine-grained silicic volcanic rock. */
    public static final RegistryObject<Block> RHYOLITE = BLOCKS.register("rhyolite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_PINK)
                    .strength(1.5F, 6.0F)));

    /**
     * Altered rhyolite: rhyolite the hot water has rotted soft and stained yellow, orange and white, as the walls of
     * Yellowstone's canyon are.
     */
    public static final RegistryObject<Block> ALTERED_RHYOLITE = BLOCKS.register("altered_rhyolite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_YELLOW)
                    .strength(1.0F, 4.0F)));

    /** Gabbro: coarse dark intrusive ocean-crust rock, speckled black-green. */
    public static final RegistryObject<Block> GABBRO = BLOCKS.register("gabbro",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(2.2F, 6.0F)));

    /** Peridotite: dense dark olive-green granular mantle rock. */
    public static final RegistryObject<Block> PERIDOTITE = BLOCKS.register("peridotite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_GREEN)
                    .strength(2.2F, 6.0F)));

    /** Serpentinite: altered peridotite; waxy mottled green. */
    public static final RegistryObject<Block> SERPENTINITE = BLOCKS.register("serpentinite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_GREEN)
                    .strength(1.8F, 6.0F)));

    /** Schist: foliated metamorphic rock with glittering layers. */
    public static final RegistryObject<Block> SCHIST = BLOCKS.register("schist",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(2.0F, 6.0F)));

    /** Gneiss: high-grade banded metamorphic rock with light and dark bands. */
    public static final RegistryObject<Block> GNEISS = BLOCKS.register("gneiss",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.STONE)
                    .strength(2.4F, 6.0F)));

    /** Slate: fine dark cleaved metamorphic rock. */
    public static final RegistryObject<Block> SLATE = BLOCKS.register("slate",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.DEEPSLATE)
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(2.0F, 6.0F)));

    /** Marble: metamorphosed limestone, white with subtle grey veins. */
    public static final RegistryObject<Block> MARBLE = BLOCKS.register("marble",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.QUARTZ)
                    .strength(1.8F, 6.0F)));

    /** Quartzite: hard pale recrystallised quartz sandstone. */
    public static final RegistryObject<Block> QUARTZITE = BLOCKS.register("quartzite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(2.5F, 6.0F)));

    /** Shale: soft fine dark sedimentary rock with thin fissile laminations. */
    public static final RegistryObject<Block> SHALE = BLOCKS.register("shale",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.TUFF)
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(0.8F, 3.0F)));

    /** Reservoir sandstone soaked with oil, in a field's dome (see PetroleumFields). */
    public static final RegistryObject<Block> OIL_SANDSTONE = BLOCKS.register("oil_sandstone",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.SANDSTONE)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(0.8F, 0.8F)));

    /** Chert: brittle, fine-grained nodular cryptocrystalline silica. */
    public static final RegistryObject<Block> CHERT = BLOCKS.register("chert",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_BROWN)
                    .strength(1.0F, 3.0F)));

    /** Cooling lava crust: basalt-dark crust with glowing orange-red fissures, like a skinned-over lava flow still hot underneath. */
    public static final RegistryObject<Block> COOLING_LAVA_CRUST = BLOCKS.register("cooling_lava_crust",
            () -> new com.jeladastudios.ftsgeology.block.CoolingCrustBlock(BlockBehaviour.Properties.copy(Blocks.BASALT)
                    .mapColor(MapColor.COLOR_BLACK)
                    .lightLevel(s -> 7)
                    .strength(2.0F, 6.0F)
                    .requiresCorrectToolForDrops()));

    /** A thin sheet of basalt, one to eight layers: lava that ran out thin and set where it lay. */
    public static final RegistryObject<Block> BASALT_LAYER = BLOCKS.register("basalt_layer",
            () -> new com.jeladastudios.ftsgeology.block.BasaltLayerBlock(BlockBehaviour.Properties.copy(Blocks.BASALT)
                    .mapColor(MapColor.COLOR_BLACK)
                    .forceSolidOn()
                    .isViewBlocking((s, l, p) -> s.getValue(com.jeladastudios.ftsgeology.block.BasaltLayerBlock.LAYERS) >= 8)));

    /**
     * Molten lava as the lava flow model writes it (round 306): one to eight layers, open, crusted or hot crust, on
     * vanilla's lava and magma textures and the cooling crust's. Not a fluid. Drops nothing; no item.
     */
    public static final RegistryObject<Block> MOLTEN_LAVA = BLOCKS.register("molten_lava",
            () -> new com.jeladastudios.ftsgeology.block.MoltenLavaBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.FIRE)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.BASALT)
                    .lightLevel(com.jeladastudios.ftsgeology.block.MoltenLavaBlock::light)
                    .emissiveRendering((s, l, p) -> s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.STAGE) < 2)
                    .hasPostProcess((s, l, p) -> s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.STAGE) < 2)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                    .forceSolidOn()
                    .isValidSpawn((s, l, p, e) -> false)
                    .isViewBlocking((s, l, p) -> s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.LAYERS) >= 8)));

    /**
     * Salt crust: the white skin a closed basin's lake leaves on its floor as it dries, cracked into polygons with
     * low ridges along their rims (Tuz Golu, Salar de Uyuni). Laid on the relief world's playas.
     */
    public static final RegistryObject<Block> SALT_CRUST = BLOCKS.register("salt_crust",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.SNOW)
                    .strength(0.6F, 0.6F)
                    .sound(SoundType.CALCITE)));

    /** Volcanic black sand: basalt shattered by the sea and ground down by waves, as on Hawaiian beaches. */
    public static final RegistryObject<Block> VOLCANIC_BLACK_SAND = BLOCKS.register("volcanic_black_sand",
            () -> new SandBlock(0x141414, BlockBehaviour.Properties.copy(Blocks.SAND)
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(0.5F)
                    .sound(SoundType.SAND)));

    // --- Mineral blocks ------------------------------------------------------
    //
    // Real geological minerals and hydrothermal vein deposits.

    /** Pyrite: brassy metallic iron sulfide cubes in dark rock. */
    public static final RegistryObject<Block> PYRITE = BLOCKS.register("pyrite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.IRON_ORE)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Chalcopyrite: copper-iron sulfide displaying vibrant iridescent blue-gold tarnish. */
    public static final RegistryObject<Block> CHALCOPYRITE = BLOCKS.register("chalcopyrite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.COPPER_ORE)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Malachite: hydrated copper carbonate with rich concentric green banding. */
    public static final RegistryObject<Block> MALACHITE = BLOCKS.register("malachite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_GREEN)
                    .strength(2.5F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Azurite: deep royal-blue basic copper carbonate, commonly associated with malachite. */
    public static final RegistryObject<Block> AZURITE = BLOCKS.register("azurite",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_BLUE)
                    .strength(2.5F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Quartz vein: white crystalline hydrothermal quartz seam cutting through grey host stone. */
    public static final RegistryObject<Block> QUARTZ_VEIN = BLOCKS.register("quartz_vein",
            () -> new DropExperienceBlock(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.QUARTZ)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops(), UniformInt.of(2, 5)));

    /** Cinnabar: hydrothermal vermilion-red mercury sulfide ore. */
    public static final RegistryObject<Block> CINNABAR = BLOCKS.register("cinnabar",
            () -> new DropExperienceBlock(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.5F, 3.0F)
                    .requiresCorrectToolForDrops(), UniformInt.of(1, 5)));

    /** Galena: primary lead sulfide ore with metallic lustre and stepped cubic cleavage. */
    public static final RegistryObject<Block> GALENA = BLOCKS.register("galena",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    // --- Ore bodies (0.11.3) -------------------------------------------------
    //
    // The large bodies that crop out on bare rock (OreOutcrops): the ore lies in the body's own rock as grains, the way
    // a prospector meets it, not as a block of pure ore.

    /** Gold-bearing quartz: the rich shoots of a reef, milky quartz with grains of native gold. */
    public static final RegistryObject<Block> GOLD_QUARTZ = BLOCKS.register("gold_quartz",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.QUARTZ)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Gneiss beside a reef, specked with the gold the reef's fluids left in it. */
    public static final RegistryObject<Block> GOLD_GNEISS = BLOCKS.register("gold_gneiss",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_LIGHT_GRAY)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Schist beside a reef, specked with gold. */
    public static final RegistryObject<Block> GOLD_SCHIST = BLOCKS.register("gold_schist",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_GREEN)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** The core of a porphyry copper body: pink porphyry with brassy grains of chalcopyrite. */
    public static final RegistryObject<Block> COPPER_PORPHYRY = BLOCKS.register("copper_porphyry",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_PINK)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** The pyrite shell round a porphyry: rock the fluids bleached, peppered with pyrite. */
    public static final RegistryObject<Block> PYRITE_ROCK = BLOCKS.register("pyrite_rock",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.STONE)
                    .strength(3.0F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Rock crusted with green malachite where a copper body weathers at the surface. */
    public static final RegistryObject<Block> MALACHITE_ROCK = BLOCKS.register("malachite_rock",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_GREEN)
                    .strength(2.5F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Rock crusted with blue azurite, beside the malachite. */
    public static final RegistryObject<Block> AZURITE_ROCK = BLOCKS.register("azurite_rock",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.COLOR_BLUE)
                    .strength(2.5F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Gossan: the rusted, rotten top of a sulfide body, iron oxides in browns, oranges and yellows. */
    public static final RegistryObject<Block> GOSSAN_BROWN = BLOCKS.register("gossan_brown",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_BROWN)
                    .strength(1.5F, 3.0F)
                    .requiresCorrectToolForDrops()));
    public static final RegistryObject<Block> GOSSAN_ORANGE = BLOCKS.register("gossan_orange",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_ORANGE)
                    .strength(1.5F, 3.0F)
                    .requiresCorrectToolForDrops()));
    public static final RegistryObject<Block> GOSSAN_YELLOW = BLOCKS.register("gossan_yellow",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_YELLOW)
                    .strength(1.5F, 3.0F)
                    .requiresCorrectToolForDrops()));

    /** Gold-bearing gravel: a stream's bed below a reef, with gold among the pebbles. A placer, to be panned or dug. */
    public static final RegistryObject<Block> GOLD_GRAVEL = BLOCKS.register("gold_gravel",
            () -> new net.minecraft.world.level.block.GravelBlock(BlockBehaviour.Properties.copy(Blocks.GRAVEL)
                    .mapColor(MapColor.STONE)));

    /** Float: pieces of a copper body lying on a stream's bank downstream of it. */
    public static final RegistryObject<Block> COPPER_FLOAT = BLOCKS.register("copper_float",
            () -> new com.jeladastudios.ftsgeology.block.OreFloatBlock(BlockBehaviour.Properties.of()
                    .sound(SoundType.STONE)
                    .mapColor(MapColor.COLOR_GREEN)
                    .strength(0.3F)
                    .noCollission()
                    .noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));

    /** Float: pieces of a gold-bearing reef, quartz with gold in it, on a stream's bank downstream. */
    public static final RegistryObject<Block> GOLD_FLOAT = BLOCKS.register("gold_float",
            () -> new com.jeladastudios.ftsgeology.block.OreFloatBlock(BlockBehaviour.Properties.of()
                    .sound(SoundType.STONE)
                    .mapColor(MapColor.QUARTZ)
                    .strength(0.3F)
                    .noCollission()
                    .noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));

    // --- Worked rock forms (polished, slab, stairs, wall) -------------------

    public static final RegistryObject<Block> POLISHED_TRAVERTINE = BLOCKS.register("polished_travertine",
            () -> new Block(BlockBehaviour.Properties.copy(TRAVERTINE.get())));
    public static final RegistryObject<Block> TRAVERTINE_SLAB = BLOCKS.register("travertine_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(TRAVERTINE.get())));
    public static final RegistryObject<Block> TRAVERTINE_STAIRS = BLOCKS.register("travertine_stairs",
            () -> new StairBlock(() -> TRAVERTINE.get().defaultBlockState(), BlockBehaviour.Properties.copy(TRAVERTINE.get())));
    public static final RegistryObject<Block> TRAVERTINE_WALL = BLOCKS.register("travertine_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(TRAVERTINE.get())));

    public static final RegistryObject<Block> POLISHED_RHYOLITE = BLOCKS.register("polished_rhyolite",
            () -> new Block(BlockBehaviour.Properties.copy(RHYOLITE.get())));
    public static final RegistryObject<Block> RHYOLITE_SLAB = BLOCKS.register("rhyolite_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(RHYOLITE.get())));
    public static final RegistryObject<Block> RHYOLITE_STAIRS = BLOCKS.register("rhyolite_stairs",
            () -> new StairBlock(() -> RHYOLITE.get().defaultBlockState(), BlockBehaviour.Properties.copy(RHYOLITE.get())));
    public static final RegistryObject<Block> RHYOLITE_WALL = BLOCKS.register("rhyolite_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(RHYOLITE.get())));

    public static final RegistryObject<Block> POLISHED_GABBRO = BLOCKS.register("polished_gabbro",
            () -> new Block(BlockBehaviour.Properties.copy(GABBRO.get())));
    public static final RegistryObject<Block> GABBRO_SLAB = BLOCKS.register("gabbro_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(GABBRO.get())));
    public static final RegistryObject<Block> GABBRO_STAIRS = BLOCKS.register("gabbro_stairs",
            () -> new StairBlock(() -> GABBRO.get().defaultBlockState(), BlockBehaviour.Properties.copy(GABBRO.get())));
    public static final RegistryObject<Block> GABBRO_WALL = BLOCKS.register("gabbro_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(GABBRO.get())));

    public static final RegistryObject<Block> POLISHED_PERIDOTITE = BLOCKS.register("polished_peridotite",
            () -> new Block(BlockBehaviour.Properties.copy(PERIDOTITE.get())));
    public static final RegistryObject<Block> PERIDOTITE_SLAB = BLOCKS.register("peridotite_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(PERIDOTITE.get())));
    public static final RegistryObject<Block> PERIDOTITE_STAIRS = BLOCKS.register("peridotite_stairs",
            () -> new StairBlock(() -> PERIDOTITE.get().defaultBlockState(), BlockBehaviour.Properties.copy(PERIDOTITE.get())));
    public static final RegistryObject<Block> PERIDOTITE_WALL = BLOCKS.register("peridotite_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(PERIDOTITE.get())));

    public static final RegistryObject<Block> POLISHED_SERPENTINITE = BLOCKS.register("polished_serpentinite",
            () -> new Block(BlockBehaviour.Properties.copy(SERPENTINITE.get())));
    public static final RegistryObject<Block> SERPENTINITE_SLAB = BLOCKS.register("serpentinite_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(SERPENTINITE.get())));
    public static final RegistryObject<Block> SERPENTINITE_STAIRS = BLOCKS.register("serpentinite_stairs",
            () -> new StairBlock(() -> SERPENTINITE.get().defaultBlockState(), BlockBehaviour.Properties.copy(SERPENTINITE.get())));
    public static final RegistryObject<Block> SERPENTINITE_WALL = BLOCKS.register("serpentinite_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(SERPENTINITE.get())));

    public static final RegistryObject<Block> POLISHED_SCHIST = BLOCKS.register("polished_schist",
            () -> new Block(BlockBehaviour.Properties.copy(SCHIST.get())));
    public static final RegistryObject<Block> SCHIST_SLAB = BLOCKS.register("schist_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(SCHIST.get())));
    public static final RegistryObject<Block> SCHIST_STAIRS = BLOCKS.register("schist_stairs",
            () -> new StairBlock(() -> SCHIST.get().defaultBlockState(), BlockBehaviour.Properties.copy(SCHIST.get())));
    public static final RegistryObject<Block> SCHIST_WALL = BLOCKS.register("schist_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(SCHIST.get())));

    public static final RegistryObject<Block> POLISHED_GNEISS = BLOCKS.register("polished_gneiss",
            () -> new Block(BlockBehaviour.Properties.copy(GNEISS.get())));
    public static final RegistryObject<Block> GNEISS_SLAB = BLOCKS.register("gneiss_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(GNEISS.get())));
    public static final RegistryObject<Block> GNEISS_STAIRS = BLOCKS.register("gneiss_stairs",
            () -> new StairBlock(() -> GNEISS.get().defaultBlockState(), BlockBehaviour.Properties.copy(GNEISS.get())));
    public static final RegistryObject<Block> GNEISS_WALL = BLOCKS.register("gneiss_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(GNEISS.get())));

    public static final RegistryObject<Block> POLISHED_SLATE = BLOCKS.register("polished_slate",
            () -> new Block(BlockBehaviour.Properties.copy(SLATE.get())));
    public static final RegistryObject<Block> SLATE_SLAB = BLOCKS.register("slate_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(SLATE.get())));
    public static final RegistryObject<Block> SLATE_STAIRS = BLOCKS.register("slate_stairs",
            () -> new StairBlock(() -> SLATE.get().defaultBlockState(), BlockBehaviour.Properties.copy(SLATE.get())));
    public static final RegistryObject<Block> SLATE_WALL = BLOCKS.register("slate_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(SLATE.get())));

    public static final RegistryObject<Block> POLISHED_MARBLE = BLOCKS.register("polished_marble",
            () -> new Block(BlockBehaviour.Properties.copy(MARBLE.get())));
    public static final RegistryObject<Block> MARBLE_SLAB = BLOCKS.register("marble_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(MARBLE.get())));
    public static final RegistryObject<Block> MARBLE_STAIRS = BLOCKS.register("marble_stairs",
            () -> new StairBlock(() -> MARBLE.get().defaultBlockState(), BlockBehaviour.Properties.copy(MARBLE.get())));
    public static final RegistryObject<Block> MARBLE_WALL = BLOCKS.register("marble_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(MARBLE.get())));

    public static final RegistryObject<Block> POLISHED_QUARTZITE = BLOCKS.register("polished_quartzite",
            () -> new Block(BlockBehaviour.Properties.copy(QUARTZITE.get())));
    public static final RegistryObject<Block> QUARTZITE_SLAB = BLOCKS.register("quartzite_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(QUARTZITE.get())));
    public static final RegistryObject<Block> QUARTZITE_STAIRS = BLOCKS.register("quartzite_stairs",
            () -> new StairBlock(() -> QUARTZITE.get().defaultBlockState(), BlockBehaviour.Properties.copy(QUARTZITE.get())));
    public static final RegistryObject<Block> QUARTZITE_WALL = BLOCKS.register("quartzite_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(QUARTZITE.get())));

    public static final RegistryObject<Block> POLISHED_SHALE = BLOCKS.register("polished_shale",
            () -> new Block(BlockBehaviour.Properties.copy(SHALE.get())));
    public static final RegistryObject<Block> SHALE_SLAB = BLOCKS.register("shale_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(SHALE.get())));
    public static final RegistryObject<Block> SHALE_STAIRS = BLOCKS.register("shale_stairs",
            () -> new StairBlock(() -> SHALE.get().defaultBlockState(), BlockBehaviour.Properties.copy(SHALE.get())));
    public static final RegistryObject<Block> SHALE_WALL = BLOCKS.register("shale_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(SHALE.get())));

    public static final RegistryObject<Block> POLISHED_CHERT = BLOCKS.register("polished_chert",
            () -> new Block(BlockBehaviour.Properties.copy(CHERT.get())));
    public static final RegistryObject<Block> CHERT_SLAB = BLOCKS.register("chert_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(CHERT.get())));
    public static final RegistryObject<Block> CHERT_STAIRS = BLOCKS.register("chert_stairs",
            () -> new StairBlock(() -> CHERT.get().defaultBlockState(), BlockBehaviour.Properties.copy(CHERT.get())));
    public static final RegistryObject<Block> CHERT_WALL = BLOCKS.register("chert_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(CHERT.get())));

    // --- Roman building: lime, volcanic ash, tuff and pumice -----------------
    //
    // Roman concrete is registered before its mix: the mix's constructor takes the set block itself.

    /**
     * Roman concrete: lime and volcanic ash set hard round its stones; it stood two thousand years of quakes. Harder to
     * blast than stone (resistance 15: a creeper does not break it, TNT only the odd face block), and it stands the
     * shaking a class past ordinary concrete (the tag {@code fts_geology:quake_resistant}). Its hardness stays under 5,
     * so it is never read as metal by the quake rules.
     */
    public static final RegistryObject<Block> ROMAN_CONCRETE = BLOCKS.register("roman_concrete",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.LIGHT_GRAY_CONCRETE)
                    .mapColor(MapColor.COLOR_LIGHT_GRAY)
                    .strength(2.0F, 15.0F)));
    /** The dry mix: falls like concrete powder and sets in water at once, out of water in about a day. */
    public static final RegistryObject<Block> ROMAN_CONCRETE_MIX = BLOCKS.register("roman_concrete_mix",
            () -> new com.jeladastudios.ftsgeology.block.RomanConcreteMixBlock(ROMAN_CONCRETE.get(),
                    BlockBehaviour.Properties.copy(Blocks.LIGHT_GRAY_CONCRETE_POWDER)
                            .mapColor(MapColor.TERRACOTTA_LIGHT_GRAY)));
    /** Tuff dressed smooth: soft, light and warm, the stone Naples and Pompeii were built of. */
    public static final RegistryObject<Block> POLISHED_TUFF = BLOCKS.register("polished_tuff",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.TUFF)));
    /** Tuff cut into bricks: as light as polished tuff, laid in courses. */
    public static final RegistryObject<Block> TUFF_BRICKS = BLOCKS.register("tuff_bricks",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.TUFF)));
    /** Pumice: lava frothed into glass, the lightest stone; the Pantheon's dome is concrete of it at the crown. */
    public static final RegistryObject<Block> PUMICE_BLOCK = BLOCKS.register("pumice_block",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(0.8F, 2.0F)
                    .sound(SoundType.TUFF)));

    // --- Buried ash beds: the far ash and the near ash flows of great eruptions ----

    /**
     * Ash bed: the fine ash an eruption rained over the country far round, buried and packed into a pale, thinly
     * laminated bed, each lamina a puff of the eruption or a shower on a different wind. Soft as clay; a shovel breaks it
     * back into the ash it was, four handfuls a block, as clay breaks into its balls.
     */
    public static final RegistryObject<Block> ASH_BED = BLOCKS.register("ash_bed",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.CLAY)
                    .mapColor(MapColor.QUARTZ)
                    .strength(0.6F)
                    .sound(SoundType.SAND)));
    /**
     * Welded tuff (ignimbrite): an ash flow that came to rest so hot its glass shards and pumice sagged and welded
     * together under their own weight. The pumice lumps were squashed flat into the dark lenses lying level in it, the
     * fiamme; the light flecks are crystals the magma carried. It lies in thick sheets round a caldera.
     */
    public static final RegistryObject<Block> WELDED_TUFF = BLOCKS.register("welded_tuff",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.STONE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(1.5F, 6.0F)));
    /** Welded tuff dressed smooth: the flattened pumice shows as dark streaks across its face. */
    public static final RegistryObject<Block> POLISHED_WELDED_TUFF = BLOCKS.register("polished_welded_tuff",
            () -> new Block(BlockBehaviour.Properties.copy(WELDED_TUFF.get())));
    /** Welded tuff cut into bricks. */
    public static final RegistryObject<Block> WELDED_TUFF_BRICKS = BLOCKS.register("welded_tuff_bricks",
            () -> new Block(BlockBehaviour.Properties.copy(WELDED_TUFF.get())));
    public static final RegistryObject<Block> WELDED_TUFF_SLAB = BLOCKS.register("welded_tuff_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(WELDED_TUFF.get())));
    public static final RegistryObject<Block> WELDED_TUFF_STAIRS = BLOCKS.register("welded_tuff_stairs",
            () -> new StairBlock(() -> WELDED_TUFF.get().defaultBlockState(), BlockBehaviour.Properties.copy(WELDED_TUFF.get())));
    public static final RegistryObject<Block> WELDED_TUFF_WALL = BLOCKS.register("welded_tuff_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(WELDED_TUFF.get())));
    public static final RegistryObject<Block> WELDED_TUFF_BRICK_SLAB = BLOCKS.register("welded_tuff_brick_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(WELDED_TUFF_BRICKS.get())));
    public static final RegistryObject<Block> WELDED_TUFF_BRICK_STAIRS = BLOCKS.register("welded_tuff_brick_stairs",
            () -> new StairBlock(() -> WELDED_TUFF_BRICKS.get().defaultBlockState(), BlockBehaviour.Properties.copy(WELDED_TUFF_BRICKS.get())));
    public static final RegistryObject<Block> WELDED_TUFF_BRICK_WALL = BLOCKS.register("welded_tuff_brick_wall",
            () -> new WallBlock(BlockBehaviour.Properties.copy(WELDED_TUFF_BRICKS.get())));

    // --- Microbial mats ------------------------------------------------------
    //
    // Each colour band is a microbial community living in its own temperature range, so the rings
    // around a pool read as a thermometer.

    /** Orange microbial mat. */
    public static final RegistryObject<Block> MICROBIAL_MAT_ORANGE = BLOCKS.register("microbial_mat_orange",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(0.6F)));

    /** Yellow microbial mat. */
    public static final RegistryObject<Block> MICROBIAL_MAT_YELLOW = BLOCKS.register("microbial_mat_yellow",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.COLOR_YELLOW)
                    .strength(0.6F)));

    /** Brown microbial mat, at the dry outer edge. */
    public static final RegistryObject<Block> MICROBIAL_MAT_BROWN = BLOCKS.register("microbial_mat_brown",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.TERRACOTTA_BROWN)
                    .strength(0.6F)));

    /** Green microbial mat, the narrow fringe at the water's edge. */
    public static final RegistryObject<Block> MICROBIAL_MAT_GREEN = BLOCKS.register("microbial_mat_green",
            () -> new Block(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.COLOR_GREEN)
                    .strength(0.6F)));

    // The half steps of the mats and of the crust where a spring's ground slopes away (LiftedSteps). Ground, as the
    // sinter slab is: no recipe makes them.

    public static final RegistryObject<Block> MICROBIAL_MAT_ORANGE_SLAB = BLOCKS.register("microbial_mat_orange_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(0.6F)));

    public static final RegistryObject<Block> MICROBIAL_MAT_YELLOW_SLAB = BLOCKS.register("microbial_mat_yellow_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.COLOR_YELLOW)
                    .strength(0.6F)));

    public static final RegistryObject<Block> MICROBIAL_MAT_BROWN_SLAB = BLOCKS.register("microbial_mat_brown_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.TERRACOTTA_BROWN)
                    .strength(0.6F)));

    public static final RegistryObject<Block> MICROBIAL_MAT_GREEN_SLAB = BLOCKS.register("microbial_mat_green_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.MUD)
                    .mapColor(MapColor.COLOR_GREEN)
                    .strength(0.6F)));

    public static final RegistryObject<Block> SINTER_CRUST_SLAB = BLOCKS.register("sinter_crust_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.copy(Blocks.CALCITE)
                    .mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(1.0F, 2.0F)
                    .requiresCorrectToolForDrops()));

    // === A weather station: its instruments, each its own block, and the terminal they are read at ===

    public static final RegistryObject<Block> BAROMETER = instrument("barometer", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.BAROMETER, Blocks.DARK_OAK_PLANKS, MapColor.COLOR_BROWN);
    public static final RegistryObject<Block> ANEMOMETER = instrument("anemometer", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.ANEMOMETER, Blocks.IRON_BARS, MapColor.METAL);
    public static final RegistryObject<Block> HYGROMETER = instrument("hygrometer", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.HYGROMETER, Blocks.SPRUCE_PLANKS, MapColor.PODZOL);
    public static final RegistryObject<Block> RAIN_GAUGE = instrument("rain_gauge", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.RAIN_GAUGE, Blocks.COPPER_BLOCK, MapColor.COLOR_ORANGE);
    public static final RegistryObject<Block> THERMOMETER = instrument("thermometer", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.THERMOMETER, Blocks.BIRCH_PLANKS, MapColor.SAND);
    public static final RegistryObject<Block> SOIL_PROBE = instrument("soil_probe", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.SOIL_PROBE, Blocks.IRON_BARS, MapColor.METAL);
    public static final RegistryObject<Block> TILTMETER = instrument("tiltmeter", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.TILTMETER, Blocks.POLISHED_ANDESITE, MapColor.STONE);
    public static final RegistryObject<Block> GPS_STATION = instrument("gps_station", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.GPS, Blocks.IRON_BARS, MapColor.METAL);
    public static final RegistryObject<Block> GAS_METER = instrument("gas_meter", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.GAS_METER, Blocks.COPPER_BLOCK, MapColor.COLOR_CYAN);

    /** A weather station's terminal: the instruments round it read, kept, and turned into a forecast. */
    public static final RegistryObject<Block> WEATHER_TERMINAL = BLOCKS.register("weather_terminal",
            () -> new com.jeladastudios.ftsgeology.block.WeatherTerminalBlock(BlockBehaviour.Properties.copy(Blocks.IRON_BLOCK)
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(3.0F, 6.0F)
                    .noOcclusion()));

    // The same three hung on a wall; one item places either (see ModItems).
    public static final RegistryObject<Block> WALL_BAROMETER = wallInstrument("wall_barometer", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.BAROMETER, Block.box(4, 1, 13, 12, 15, 16), Blocks.DARK_OAK_PLANKS, MapColor.COLOR_BROWN);
    public static final RegistryObject<Block> WALL_HYGROMETER = wallInstrument("wall_hygrometer", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.HYGROMETER, Block.box(3.5, 0, 11.5, 12.5, 12, 16), Blocks.SPRUCE_PLANKS, MapColor.PODZOL);
    public static final RegistryObject<Block> WALL_THERMOMETER = wallInstrument("wall_thermometer", com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument.THERMOMETER, Block.box(6, 0, 13, 10, 16, 16), Blocks.BIRCH_PLANKS, MapColor.SAND);

    private static RegistryObject<Block> instrument(String name, com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument kind, Block like, MapColor color) {
        return BLOCKS.register(name, () -> new com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock(kind,
                BlockBehaviour.Properties.copy(like).mapColor(color).strength(1.5F, 3.0F).noOcclusion()));
    }

    private static RegistryObject<Block> wallInstrument(String name, com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock.Instrument kind,
                                                        net.minecraft.world.phys.shapes.VoxelShape north, Block like, MapColor color) {
        return BLOCKS.register(name, () -> new com.jeladastudios.ftsgeology.block.WallInstrumentBlock(kind, north,
                BlockBehaviour.Properties.copy(like).mapColor(color).strength(1.5F, 3.0F).noOcclusion()));
    }

    // The big trees' leaves (BIG_TREES): the game's leaf textures in colours of their own.
    public static final RegistryObject<Block> LARCH_LEAVES = leaves("larch_leaves", com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves.LARCH, Blocks.SPRUCE_LEAVES, MapColor.COLOR_ORANGE);
    public static final RegistryObject<Block> ASPEN_LEAVES = leaves("aspen_leaves", com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves.ASPEN, Blocks.BIRCH_LEAVES, MapColor.COLOR_YELLOW);
    public static final RegistryObject<Block> MAPLE_LEAVES = leaves("maple_leaves", com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves.MAPLE, Blocks.OAK_LEAVES, MapColor.TERRACOTTA_ORANGE);
    public static final RegistryObject<Block> CEDAR_LEAVES = leaves("cedar_leaves", com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves.CEDAR, Blocks.SPRUCE_LEAVES, MapColor.PLANT);
    public static final RegistryObject<Block> SEQUOIA_LEAVES = leaves("sequoia_leaves", com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves.SEQUOIA, Blocks.SPRUCE_LEAVES, MapColor.PLANT);
    public static final RegistryObject<Block> STONE_PINE_LEAVES = leaves("stone_pine_leaves", com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves.STONE_PINE, Blocks.SPRUCE_LEAVES, MapColor.PLANT);

    private static RegistryObject<Block> leaves(String name, com.jeladastudios.ftsgeology.worldgen.tree.LeafHues.Leaves kind, Block like, MapColor color) {
        return BLOCKS.register(name, () -> new com.jeladastudios.ftsgeology.block.TreeLeavesBlock(kind,
                BlockBehaviour.Properties.copy(like).mapColor(color)));
    }

    // Vanilla's ores in the mod's rocks, after the rocks they copy.
    static {
        RockOreBlocks.registerBlocks();
    }

    private ModBlocks() {}
}
