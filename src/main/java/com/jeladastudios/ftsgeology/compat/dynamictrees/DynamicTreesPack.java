// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dynamictrees;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.resource.PathPackResources;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The mod's forests and its big trees as trees of Dynamic Trees, where that mod is installed. This class and its folder
 * are not touched without it, and nothing of Dynamic Trees (MIT) is compiled against: it is asked for by name.
 *
 * <h2>What is where</h2>
 * <ul>
 *   <li>{@code trees/fts_geology}: what Dynamic Trees itself reads out of every mod's jar. The species (larch, aspen,
 *   maple, cedar, giant sequoia, plane, stone pine, baobab), which trees grow in which of the mod's biomes
 *   ({@code world_gen/default.json}) and which fixed trees give way there ({@code feature_cancellers.json}). Without
 *   Dynamic Trees nobody opens it.</li>
 *   <li>{@code packs/dynamictrees}: the models, tags and loot of the blocks those species have. They name model loaders,
 *   loot entries and blocks only Dynamic Trees brings, and the game would complain of each of them in its log without
 *   it; so they lie apart, and are handed to the game as a pack of their own only where Dynamic Trees is.</li>
 * </ul>
 *
 * <h2>Switched off</h2>
 * The setting {@link GeyserConfig#DYNAMIC_TREES} belongs to a world and is read as the world opens: after Dynamic Trees
 * has read its lists, and before the game works out which features each biome has. Off, the mod's biomes are taken out of
 * both lists there and then, whoever put them in (Feel the Nature carries the same lists), so they keep their fixed
 * trees; and the big trees are laid as blocks. The species stay registered either way: a tree already grown stays a tree.
 */
public final class DynamicTreesPack {

    private DynamicTreesPack() {}

    private static final String DT = "com.ferreusveritas.dynamictrees.";
    /** The pack with the models, tags and loot, as it is listed among a world's packs. */
    private static final String PACK_ID = GeysersMod.MODID + ":dynamic_trees";

    /** What the open world asks for; read once as it opens, so that no half of it changes while it runs. */
    private static volatile boolean wanted = true;
    private static volatile boolean registered;

    /** Whether the open world grows the mod's trees as Dynamic Trees. */
    public static boolean on() {
        return registered && wanted;
    }

    /** Hands the tree pack over. Called from the mod's constructor: Dynamic Trees registers its blocks soon after. */
    public static void init(IEventBus modBus) {
        try {
            // Blocks and seeds under this mod's own id; without this Dynamic Trees would name them as its own.
            Class.forName(DT + "api.registry.RegistryHandler").getMethod("setup", String.class).invoke(null, GeysersMod.MODID);
            registered = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            GeysersMod.LOGGER.warn("Dynamic Trees could not take the trees of FT's Geology; they stay as blocks: {}", e.toString());
            return;
        }
        modBus.addListener(DynamicTreesPack::packs);
        modBus.addListener(DynamicTreesPack::settingsRead);
        MinecraftForge.EVENT_BUS.addListener((ServerAboutToStartEvent e) -> {
            if (!wanted) bareLists(e.getServer());
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> wanted = true);
        // Last, so that it runs after Dynamic Trees has read its lists again on a /reload.
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, (AddReloadListenerEvent e) ->
                e.addListener((ResourceManagerReloadListener) manager -> {
                    MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                    if (!wanted && server != null) bareLists(server);
                }));
        GeysersMod.LOGGER.info("FT's Geology's forests and big trees are grown as Dynamic Trees");
    }

    /** The models, tags and loot of the trees' blocks, always on and not shown in the pack screens. */
    private static void packs(AddPackFindersEvent event) {
        Path root = ModList.get().getModFileById(GeysersMod.MODID).getFile().findResource("packs", "dynamictrees");
        // At the bottom: a player's own pack over it may still change a texture or what a tree drops.
        Pack pack = Pack.readMetaAndCreate(PACK_ID, Component.literal("FT's Geology: Dynamic Trees"), true,
                id -> new PathPackResources(id, true, root) {
                    @Override
                    public boolean isHidden() {
                        return true;
                    }
                }, event.getPackType(), Pack.Position.BOTTOM, PackSource.BUILT_IN);
        if (pack == null) {
            GeysersMod.LOGGER.warn("The trees' models and loot for Dynamic Trees could not be read from {}", root);
            return;
        }
        event.addRepositorySource(out -> out.accept(pack));
    }

    /** The world's settings are read: with the support off, no fixed tree of the mod's biomes gives way. */
    private static void settingsRead(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() != GeyserConfig.SPEC) return;
        wanted = GeyserConfig.DYNAMIC_TREES.get();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (wanted || server == null) return;
        try {
            Class<?> registry = Class.forName(DT + "worldgen.FeatureCancellationRegistry");
            Method biomes = Class.forName(DT + "worldgen.FeatureCancellationRegistry$Entry").getMethod("biomes"),
                    contains = Class.forName(DT + "util.holderset.DTBiomeHolderSet").getMethod("containsKey", ResourceKey.class);
            List<ResourceKey<Biome>> ours = ours(server);
            List<?> entries = (List<?>) registry.getMethod("getCancellations").invoke(null);
            List<Object> gone = new ArrayList<>();
            for (Object entry : entries) {
                Object set = biomes.invoke(entry);
                boolean own = false;
                for (ResourceKey<Biome> k : ours) own |= (boolean) contains.invoke(set, k);
                // One that takes in the game's own forest as well is about more than this mod, and stays.
                if (own && !(boolean) contains.invoke(set, net.minecraft.world.level.biome.Biomes.FOREST)) gone.add(entry);
            }
            entries.removeAll(gone);
            GeysersMod.LOGGER.info("Dynamic Trees is switched off for FT's Geology: {} biomes keep their fixed trees", ours.size());
        } catch (ReflectiveOperationException | LinkageError | UnsupportedOperationException e) {
            GeysersMod.LOGGER.warn("Dynamic Trees could not be switched off for FT's Geology's biomes: {}", e.toString());
        }
    }

    /** Leaves the mod's biomes without a tree of Dynamic Trees in its lists, for every dimension. */
    private static void bareLists(MinecraftServer server) {
        try {
            Class<?> all = Class.forName(DT + "worldgen.BiomeDatabases"), one = Class.forName(DT + "worldgen.BiomeDatabase");
            Method entry = one.getMethod("getEntry", ResourceKey.class),
                    reset = Class.forName(DT + "worldgen.BiomeDatabase$Entry").getMethod("reset");
            List<Object> databases = new ArrayList<>();
            databases.add(all.getMethod("getDefault").invoke(null));
            databases.addAll(((Map<?, ?>) all.getMethod("getDimensionalDatabases").invoke(null)).values());
            for (Object database : databases) {
                for (ResourceKey<Biome> k : ours(server)) reset.invoke(entry.invoke(database, k));
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            GeysersMod.LOGGER.warn("Dynamic Trees may still grow trees in FT's Geology's biomes: {}", e.toString());
        }
    }

    private static List<ResourceKey<Biome>> ours(MinecraftServer server) {
        List<ResourceKey<Biome>> out = new ArrayList<>();
        for (ResourceLocation id : server.registryAccess().registryOrThrow(Registries.BIOME).keySet()) {
            if (id.getNamespace().equals(GeysersMod.MODID)) out.add(ResourceKey.create(Registries.BIOME, id));
        }
        return out;
    }
}
