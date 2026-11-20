package com.jeladastudios.ftsgeology.registry;
import net.neoforged.neoforge.registries.DeferredHolder;


import net.minecraft.core.registries.BuiltInRegistries;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.blockentity.GeyserChamberBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.GeyserIgniterBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.SpringSourceBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.HotSpringBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.SeismographBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.VolcanoIgniterBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ModBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(BuiltInRegistries.BLOCK_ENTITY_TYPE, GeysersMod.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GeyserCoreBlockEntity>> GEYSER_CORE =
            BLOCK_ENTITIES.register("geyser_core", () -> BlockEntityType.Builder
                    .of(GeyserCoreBlockEntity::new, ModBlocks.GEYSER_CORE.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GeyserChamberBlockEntity>> GEYSER_CHAMBER =
            BLOCK_ENTITIES.register("geyser_chamber", () -> BlockEntityType.Builder
                    .of(GeyserChamberBlockEntity::new, ModBlocks.GEYSER_CHAMBER.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GeyserIgniterBlockEntity>> GEYSER_IGNITER =
            BLOCK_ENTITIES.register("geyser_igniter", () -> BlockEntityType.Builder
                    .of(GeyserIgniterBlockEntity::new, ModBlocks.GEYSER_IGNITER.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HotSpringBlockEntity>> HOT_SPRING =
            BLOCK_ENTITIES.register("hot_spring", () -> BlockEntityType.Builder
                    .of(HotSpringBlockEntity::new, ModBlocks.HOT_SPRING.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SpringSourceBlockEntity>> SPRING_SOURCE =
            BLOCK_ENTITIES.register("spring_source", () -> BlockEntityType.Builder
                    .of(SpringSourceBlockEntity::new, ModBlocks.SPRING_SOURCE.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VolcanoCoreBlockEntity>> VOLCANO_CORE =
            BLOCK_ENTITIES.register("volcano_core", () -> BlockEntityType.Builder
                    .of(VolcanoCoreBlockEntity::new, ModBlocks.VOLCANO_CORE.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VolcanoIgniterBlockEntity>> VOLCANO_IGNITER =
            BLOCK_ENTITIES.register("volcano_igniter", () -> BlockEntityType.Builder
                    .of(VolcanoIgniterBlockEntity::new, ModBlocks.VOLCANO_IGNITER.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SeismographBlockEntity>> SEISMOGRAPH =
            BLOCK_ENTITIES.register("seismograph", () -> BlockEntityType.Builder
                    .of(SeismographBlockEntity::new, ModBlocks.SEISMOGRAPH.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.jeladastudios.ftsgeology.blockentity.ThermoelectricBlockEntity>> THERMOELECTRIC =
            BLOCK_ENTITIES.register("thermoelectric_generator", () -> BlockEntityType.Builder
                    .of(com.jeladastudios.ftsgeology.blockentity.ThermoelectricBlockEntity::new, ModBlocks.THERMOELECTRIC_GENERATOR.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.jeladastudios.ftsgeology.blockentity.GeothermalTurbineBlockEntity>> GEOTHERMAL_TURBINE =
            BLOCK_ENTITIES.register("geothermal_turbine", () -> BlockEntityType.Builder
                    .of(com.jeladastudios.ftsgeology.blockentity.GeothermalTurbineBlockEntity::new, ModBlocks.GEOTHERMAL_TURBINE.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.jeladastudios.ftsgeology.heating.HeatExchangerBlockEntity>> HEAT_EXCHANGER =
            BLOCK_ENTITIES.register("heat_exchanger", () -> BlockEntityType.Builder
                    .of(com.jeladastudios.ftsgeology.heating.HeatExchangerBlockEntity::new, ModBlocks.HEAT_EXCHANGER.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.jeladastudios.ftsgeology.blockentity.WellPumpBlockEntity>> WELL_PUMP =
            BLOCK_ENTITIES.register("well_pump", () -> BlockEntityType.Builder
                    .of(com.jeladastudios.ftsgeology.blockentity.WellPumpBlockEntity::new, ModBlocks.WELL_PUMP.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.jeladastudios.ftsgeology.blockentity.WellheadBlockEntity>> WELLHEAD =
            BLOCK_ENTITIES.register("wellhead", () -> BlockEntityType.Builder
                    .of(com.jeladastudios.ftsgeology.blockentity.WellheadBlockEntity::new, ModBlocks.WELLHEAD.get())
                    .build(null));

    /** A weather instrument: a rain gauge adding up the day, an anemometer's cups, every one's comparator signal. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.jeladastudios.ftsgeology.blockentity.InstrumentBlockEntity>> INSTRUMENT =
            BLOCK_ENTITIES.register("weather_instrument", () -> BlockEntityType.Builder
                    .of(com.jeladastudios.ftsgeology.blockentity.InstrumentBlockEntity::new, ModBlocks.BAROMETER.get(), ModBlocks.ANEMOMETER.get(),
                            ModBlocks.HYGROMETER.get(), ModBlocks.RAIN_GAUGE.get(), ModBlocks.THERMOMETER.get(), ModBlocks.SOIL_PROBE.get(),
                            ModBlocks.TILTMETER.get(), ModBlocks.GPS_STATION.get(), ModBlocks.GAS_METER.get(),
                            ModBlocks.WALL_BAROMETER.get(), ModBlocks.WALL_HYGROMETER.get(), ModBlocks.WALL_THERMOMETER.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.jeladastudios.ftsgeology.blockentity.WeatherTerminalBlockEntity>> WEATHER_TERMINAL =
            BLOCK_ENTITIES.register("weather_terminal", () -> BlockEntityType.Builder
                    .of(com.jeladastudios.ftsgeology.blockentity.WeatherTerminalBlockEntity::new, ModBlocks.WEATHER_TERMINAL.get())
                    .build(null));

    private ModBlockEntities() {}
}
