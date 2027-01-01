// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.testworld;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.gas.GasConfig;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.registry.ModFluids;
import com.jeladastudios.ftsgeology.registry.ModParticles;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventListenerHelper;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.RegistryObject;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What a test of the mod's world code needs of the game, without a game: vanilla's registries, the mod's own blocks and
 * block entities in them, the server settings at their defaults and the few vanilla tags the lava asks for. Used as a
 * test class's extension ({@code @ExtendWith(TestBoot.class)}). The settings and the tags are taken away again after
 * the class, as other tests in the same run count on neither; the mod's blocks stay.
 */
public final class TestBoot implements BeforeAllCallback, AfterAllCallback {

    private static boolean registered;

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        // No mod is loaded: what looks for another mod's classes finds none.
        ModList none = ModList.of(List.of(), List.of());
        FakeLevel.put(none, ModList.class, "indexedMods", Map.of());
        if (!registered) {
            registered = true;
            register(BuiltInRegistries.BLOCK, ForgeRegistries.BLOCKS, ModBlocks.BLOCKS);
            register(BuiltInRegistries.FLUID, ForgeRegistries.FLUIDS, ModFluids.FLUIDS);
            register(BuiltInRegistries.PARTICLE_TYPE, ForgeRegistries.PARTICLE_TYPES, ModParticles.PARTICLES);
            register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ForgeRegistries.BLOCK_ENTITY_TYPES, ModBlockEntities.BLOCK_ENTITIES);
            register(BuiltInRegistries.SOUND_EVENT, ForgeRegistries.SOUND_EVENTS, ModSounds.SOUNDS);
            events(NetworkEvent.class);
            // Whether a block is solid and which fluid is in it are worked out here; before it, stone is not solid.
            for (Block b : BuiltInRegistries.BLOCK) b.getStateDefinition().getPossibleStates().forEach(BlockState::initCache);
        }
        defaults(GeyserConfig.SPEC);
        defaults(GasConfig.SPEC);
        tags();
    }

    @Override
    public void afterAll(ExtensionContext context) {
        GeyserConfig.SPEC.setConfig(null);
        GasConfig.SPEC.setConfig(null);
        BuiltInRegistries.BLOCK.bindTags(Map.of());
        BuiltInRegistries.FLUID.bindTags(Map.of());
        FakeLevel.put(null, ModList.class, "INSTANCE", null);
    }

    /**
     * Makes an event and the ones within it known to the event bus. In the game Forge writes that into the classes
     * as it loads them; here nothing does, and the mod's channel could not be made.
     */
    private static void events(Class<?> of) throws Exception {
        event(of);
        for (Class<?> in : of.getDeclaredClasses()) event(in);
    }

    private static void event(Class<?> c) throws Exception {
        if (!Event.class.isAssignableFrom(c) || c == Event.class) return;
        event(c.getSuperclass());
        Method known = EventListenerHelper.class.getDeclaredMethod("getListenerListInternal", Class.class, boolean.class);
        known.setAccessible(true);
        known.invoke(null, c, true);
    }

    /** Every setting at its default. */
    private static void defaults(ForgeConfigSpec spec) {
        CommentedConfig c = CommentedConfig.inMemory();
        spec.correct(c);
        spec.setConfig(c);
    }

    /** Puts a mod register's entries into the game's registry, as Forge's registry event does. */
    @SuppressWarnings("unchecked")
    private static <T> void register(Registry<T> registry, IForgeRegistry<T> forge, DeferredRegister<T> of) throws Exception {
        ((MappedRegistry<T>) registry).unfreeze();
        ((ForgeRegistry<T>) forge).unfreeze();
        Field entries = DeferredRegister.class.getDeclaredField("entries");
        entries.setAccessible(true);
        Method update = RegistryObject.class.getDeclaredMethod("updateReference", Registry.class);
        update.setAccessible(true);
        for (Map.Entry<RegistryObject<T>, Supplier<? extends T>> e
                : ((Map<RegistryObject<T>, Supplier<? extends T>>) entries.get(of)).entrySet()) {
            forge.register(e.getKey().getId(), e.getValue().get());
            update.invoke(e.getKey(), registry);
        }
        ((ForgeRegistry<T>) forge).freeze();
        registry.freeze();
    }

    private static void tags() {
        BuiltInRegistries.FLUID.bindTags(Map.of(
                FluidTags.WATER, fluids(Fluids.WATER, Fluids.FLOWING_WATER),
                FluidTags.LAVA, fluids(Fluids.LAVA, Fluids.FLOWING_LAVA)));
        Map<TagKey<Block>, List<Holder<Block>>> blocks = Map.of(
                BlockTags.BASE_STONE_OVERWORLD, blocks(Blocks.STONE, Blocks.ANDESITE, Blocks.DEEPSLATE, Blocks.TUFF),
                BlockTags.DIRT, blocks(Blocks.DIRT, Blocks.GRASS_BLOCK),
                BlockTags.SAND, blocks(Blocks.SAND),
                BlockTags.LOGS, blocks(Blocks.OAK_LOG),
                BlockTags.LEAVES, blocks(Blocks.OAK_LEAVES),
                BlockTags.FIRE, blocks(Blocks.FIRE));
        BuiltInRegistries.BLOCK.bindTags(blocks);
        // A block state keeps the fluid's own holder, so the fluids' tags are seen through it at once.
    }

    private static List<Holder<Fluid>> fluids(Fluid... of) {
        List<Holder<Fluid>> out = new ArrayList<>();
        for (Fluid f : of) out.add(BuiltInRegistries.FLUID.wrapAsHolder(f));
        return out;
    }

    private static List<Holder<Block>> blocks(Block... of) {
        List<Holder<Block>> out = new ArrayList<>();
        for (Block b : of) out.add(BuiltInRegistries.BLOCK.wrapAsHolder(b));
        return out;
    }
}
