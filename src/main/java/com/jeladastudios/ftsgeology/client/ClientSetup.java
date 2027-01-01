// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.client.particle.GeothermalParticles;
import com.jeladastudios.ftsgeology.registry.ModParticles;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Everything the mod does that only exists on a client.
 *
 * <p>Deliberately the only place. A particle's <i>type</i> is registered on both sides - the server
 * names it when it sends one - but the class that draws it exists only here, and a dedicated server
 * that so much as loads it crashes. Keeping the client half behind one {@code Dist.CLIENT}
 * subscriber makes that boundary a thing you can see rather than a thing you have to remember.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientSetup {

    private ClientSetup() {}

    /** The overworld's rain drawn where it falls (see {@link SkyEffects}); vanilla's where the rain is not regional. */
    @SubscribeEvent
    public static void skyEffects(net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent event) {
        event.register(net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD_EFFECTS, new SkyEffects());
    }

    /**
     * The river's water is drawn like water. Without this the fluid falls back on the solid render type and a river
     * comes out as a blue wall: opaque, unlit underneath and with nothing visible through it.
     */
    @SubscribeEvent
    public static void clientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            // The block geysers' lips, found by their random display tick when no chunk load showed them.
            com.jeladastudios.ftsgeology.block.GeyserNozzleBlock.lipSeen = ClientGeysers::lipSeen;
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.jeladastudios.ftsgeology.registry.ModFluids.RIVER_WATER.get(),
                    net.minecraft.client.renderer.RenderType.translucent());
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.jeladastudios.ftsgeology.registry.ModFluids.FLOWING_RIVER_WATER.get(),
                    net.minecraft.client.renderer.RenderType.translucent());
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.jeladastudios.ftsgeology.registry.ModBlocks.RIVER_WATER.get(),
                    net.minecraft.client.renderer.RenderType.translucent());
            // And the sea water carried in a bucket, which is drawn as water as well.
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.jeladastudios.ftsgeology.registry.ModFluids.SEA_WATER.get(), net.minecraft.client.renderer.RenderType.translucent());
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.jeladastudios.ftsgeology.registry.ModFluids.FLOWING_SEA_WATER.get(), net.minecraft.client.renderer.RenderType.translucent());
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.jeladastudios.ftsgeology.registry.ModBlocks.SEA_WATER.get(), net.minecraft.client.renderer.RenderType.translucent());
        });
    }

    /**
     * The river's water takes the biome's water colour, as vanilla's does. The fluid already did in the world, through
     * water's own fluid type; but a renderer that colours a block from its particle texture and the block colours --
     * Distant Horizons for its far terrain -- found nothing registered for this block and drew every river the grey of
     * the untinted water texture.
     */
    @SubscribeEvent
    public static void blockColors(net.minecraftforge.client.event.RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, tint) -> level != null && pos != null
                        ? net.minecraft.client.renderer.BiomeColors.getAverageWaterColor(level, pos) : 0x3F76E4,
                com.jeladastudios.ftsgeology.registry.ModBlocks.RIVER_WATER.get(), com.jeladastudios.ftsgeology.registry.ModBlocks.SEA_WATER.get(),
                com.jeladastudios.ftsgeology.registry.ModBlocks.PUDDLE.get());
        // Open molten lava glows with its heat, as the flow's drawn surface does (round 385).
        event.register((state, level, pos, tint) -> com.jeladastudios.ftsgeology.client.lava.LavaTint.color(pos),
                com.jeladastudios.ftsgeology.registry.ModBlocks.MOLTEN_LAVA.get());
        // Grass paler where the ground under it has dried out; the biome's own green where the server says nothing.
        event.register(ClientSoilTint::grass, ClientSoilTint.GRASSES);
        net.minecraft.world.level.block.Block[] others = ClientSoilTint.otherGrasses();
        if (others.length > 0) event.register(ClientSoilTint::grass, others);
        // The relief world's grass slabs green as the grass block beside them.
        event.register(ClientSoilTint::grass, com.jeladastudios.ftsgeology.registry.ModBlocks.GRASS_SLAB.get());
        // The big trees' leaves, each tree a hue of its own.
        event.register(ClientLeafHues::color, com.jeladastudios.ftsgeology.registry.ModBlocks.LARCH_LEAVES.get(),
                com.jeladastudios.ftsgeology.registry.ModBlocks.ASPEN_LEAVES.get(), com.jeladastudios.ftsgeology.registry.ModBlocks.MAPLE_LEAVES.get(),
                com.jeladastudios.ftsgeology.registry.ModBlocks.CEDAR_LEAVES.get(), com.jeladastudios.ftsgeology.registry.ModBlocks.SEQUOIA_LEAVES.get(),
                com.jeladastudios.ftsgeology.registry.ModBlocks.STONE_PINE_LEAVES.get());
    }

    /** The grass slab in the hand and the inventory: the plain grass green, as the grass block's item has it. */
    @SubscribeEvent
    public static void itemColors(net.minecraftforge.client.event.RegisterColorHandlersEvent.Item event) {
        event.register((stack, tint) -> tint == 0 ? net.minecraft.world.level.GrassColor.get(0.5, 1.0) : -1,
                com.jeladastudios.ftsgeology.registry.ModItems.GRASS_SLAB.get());
        event.register((stack, tint) -> stack.getItem() instanceof net.minecraft.world.item.BlockItem b
                        && b.getBlock() instanceof com.jeladastudios.ftsgeology.block.TreeLeavesBlock leaves
                        ? ClientLeafHues.inHand(leaves.kind) : -1,
                com.jeladastudios.ftsgeology.registry.ModItems.LARCH_LEAVES.get(), com.jeladastudios.ftsgeology.registry.ModItems.ASPEN_LEAVES.get(),
                com.jeladastudios.ftsgeology.registry.ModItems.MAPLE_LEAVES.get(), com.jeladastudios.ftsgeology.registry.ModItems.CEDAR_LEAVES.get(),
                com.jeladastudios.ftsgeology.registry.ModItems.SEQUOIA_LEAVES.get(), com.jeladastudios.ftsgeology.registry.ModItems.STONE_PINE_LEAVES.get());
    }

    /** The geothermal turbine's rotor turns: a renderer for it, and its model baked though no block names it. */
    @SubscribeEvent
    public static void registerRenderers(net.minecraftforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(com.jeladastudios.ftsgeology.registry.ModBlockEntities.GEOTHERMAL_TURBINE.get(),
                TurbineRenderer::new);
        event.registerBlockEntityRenderer(com.jeladastudios.ftsgeology.registry.ModBlockEntities.INSTRUMENT.get(),
                AnemometerRenderer::new);
        // A running fan's blades and a running engine's flywheel turn.
        event.registerBlockEntityRenderer(com.jeladastudios.ftsgeology.gas.registry.GasBlockEntities.VENTILATION_FAN.get(),
                SpinningPartRenderer.fan());
        event.registerBlockEntityRenderer(com.jeladastudios.ftsgeology.gas.registry.GasBlockEntities.GAS_ENGINE.get(),
                SpinningPartRenderer.flywheel());
        // What a pyroclastic current leaves of the dead: their shapes in ash.
        event.registerEntityRenderer(com.jeladastudios.ftsgeology.registry.ModEntities.ASH_CAST.get(), AshCastRenderer::new);
    }

    @SubscribeEvent
    public static void registerModels(net.minecraftforge.client.event.ModelEvent.RegisterAdditional event) {
        event.register(TurbineRenderer.ROTOR);
        event.register(AnemometerRenderer.CUPS);
        event.register(SpinningPartRenderer.FAN_BLADES);
        event.register(SpinningPartRenderer.FLYWHEEL);
    }

    /** Opens the eruptions' page of the settings (ClientConfigScreen); no key until the player gives it one. */
    public static final net.minecraft.client.KeyMapping ERUPTION_SETTINGS = new net.minecraft.client.KeyMapping(
            "key.fts_geology.eruption_settings", com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue(),
            "key.categories.fts_geology");

    /**
     * Opens the live data panel (ClientLivePanel) and goes through its tabs, closing it after the last: F7, which neither
     * vanilla nor its F3 combinations use, unless the player changes it.
     */
    public static final net.minecraft.client.KeyMapping LIVE_PANEL = new net.minecraft.client.KeyMapping(
            "key.fts_geology.live_panel", net.minecraftforge.client.settings.KeyConflictContext.IN_GAME,
            com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_F7,
            "key.categories.fts_geology");

    @SubscribeEvent
    public static void registerKeys(net.minecraftforge.client.event.RegisterKeyMappingsEvent event) {
        event.register(ERUPTION_SETTINGS);
        event.register(LIVE_PANEL);
    }

    /** The live data panel, over everything else on the screen, as the F3 screen is. */
    @SubscribeEvent
    public static void registerOverlays(net.minecraftforge.client.event.RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("live_panel", ClientLivePanel::render);
    }

    @SubscribeEvent
    public static void registerParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ModParticles.GEYSER_MIST.get(), GeothermalParticles.MistProvider::new);
        event.registerSpriteSet(ModParticles.MUD_BLOB.get(), GeothermalParticles.MudProvider::new);
        event.registerSpriteSet(ModParticles.LAVA_STEAM.get(),
                com.jeladastudios.ftsgeology.client.particle.LavaSteamParticle.Provider::new);
        event.registerSpriteSet(ModParticles.SULFUR_HAZE.get(), GeothermalParticles.HazeProvider::new);
        event.registerSpriteSet(ModParticles.VOLCANIC_SMOKE.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.SmokeProvider::new);
        event.registerSpriteSet(ModParticles.ASH_CLOUD.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.CloudProvider::new);
        event.registerSpriteSet(ModParticles.ASH_FLAKE.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.FlakeProvider::new);
        event.registerSpriteSet(ModParticles.VENT_SMOKE.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.VentProvider::new);
        event.registerSpriteSet(ModParticles.VOLCANIC_PLUME.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.PlumeProvider::new);
        event.registerSpriteSet(ModParticles.LAVA_SPATTER.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.SpatterProvider::new);
        event.registerSpriteSet(ModParticles.LAVA_DROPLET.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.DropletProvider::new);
        event.registerSpriteSet(ModParticles.COLUMN_BOLT.get(),
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.BoltProvider::new);
        event.registerSpriteSet(ModParticles.RIVER_FOAM.get(),
                com.jeladastudios.ftsgeology.client.particle.RiverParticles.FoamProvider::new);
        event.registerSpecial(ModParticles.RIVER_LEAF.get(), new com.jeladastudios.ftsgeology.client.particle.RiverParticles.LeafProvider());
        event.registerSpecial(ModParticles.RIVER_TWIG.get(), new com.jeladastudios.ftsgeology.client.particle.RiverParticles.TwigProvider());
    }
}
