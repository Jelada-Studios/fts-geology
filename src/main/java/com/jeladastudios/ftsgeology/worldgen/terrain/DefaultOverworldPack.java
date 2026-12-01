package com.jeladastudios.ftsgeology.worldgen.terrain;


import net.neoforged.fml.common.EventBusSubscriber;
import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import java.nio.file.Path;
import java.util.List;

/**
 * Makes "FT's Geology" the default overworld: a built-in data pack that replaces {@code minecraft:normal} with the
 * mod's relief world preset, so a new world and a dedicated server's {@code level-type=minecraft:normal} get the relief
 * world without anyone choosing it (round 310; it was the tall preset before, which left the world list). A world
 * already made keeps the generator written into it. The pack is only registered when no other terrain mod is
 * present: a conditional file in the mod's own data shadowed vanilla's whether its condition held or not, and with
 * the condition false the preset was simply gone. Terralith's biomes are no bar: they come in through vanilla's biome
 * list, which the mod's biome source wraps, so the default is the mod's terrain with Terralith's biomes on it.
 * Tectonic brings a terrain of its own; TerraBlender, Biomes O' Plenty and BYG keep the mod's preset a choice under
 * World Type beside theirs.
 */
@EventBusSubscriber(modid = GeysersMod.MODID)
public final class DefaultOverworldPack {

    private DefaultOverworldPack() {}

    private static final List<String> TERRAIN_MODS = List.of("tectonic", "terrablender", "biomesoplenty", "byg");
    private static final String PACK_ID = GeysersMod.MODID + "/default_overworld";

    @SubscribeEvent
    public static void addPacks(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) return;
        for (String id : TERRAIN_MODS) {
            if (ModList.get().isLoaded(id)) {
                GeysersMod.LOGGER.info("{} is present: FT's Geology stays a world type of its own, not the default", id);
                return;
            }
        }
        Path root = ModList.get().getModFileById(GeysersMod.MODID).getFile().findResource("resourcepacks/default_overworld");
        event.addRepositorySource(consumer -> consumer.accept(Pack.readMetaAndCreate(
                new net.minecraft.server.packs.PackLocationInfo(PACK_ID, Component.literal("FT's Geology default overworld"),
                        PackSource.BUILT_IN, java.util.Optional.empty()),
                new PathPackResources.PathResourcesSupplier(root), PackType.SERVER_DATA,
                new net.minecraft.server.packs.PackSelectionConfig(true, Pack.Position.TOP, false))));
    }
}
