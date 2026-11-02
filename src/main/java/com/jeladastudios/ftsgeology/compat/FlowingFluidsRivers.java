package com.jeladastudios.ftsgeology.compat;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraftforge.fml.ModList;

import java.util.Set;

/**
 * Flowing Fluids moves a fluid out of the way of a block put into it. A river's water pushed out of its channel that
 * way went up on top of the block whole, a source nothing drains, and that mod ran its own water off it without end;
 * a hole under a river closed again pushed it up over the river's surface, where it lay. The rivers' water is put on
 * that mod's list of fluids it leaves alone, as its own API lets a mod do, so a block put into a river takes the
 * water's place as it does without that mod. Only in memory: that mod's settings file is not written, and it sends
 * the list to players with the rest of its settings.
 */
public final class FlowingFluidsRivers {

    private FlowingFluidsRivers() {}

    private static final String[] RIVER = {GeysersMod.MODID + ":river_water", GeysersMod.MODID + ":flowing_river_water"};

    /** Puts the rivers' water on Flowing Fluids' list, if that mod is here; again whenever its settings were replaced. */
    public static void keepOut() {
        if (!ModList.get().isLoaded("flowing_fluids")) return;
        try {
            Class<?> api = Class.forName("traben.flowing_fluids.api.FlowingFluidsAPI");
            Object instance = api.getMethod("getInstance", String.class).invoke(null, GeysersMod.MODID);
            Object config = api.getMethod("getConfig").invoke(instance);
            if (config == null) return;
            @SuppressWarnings("unchecked")
            Set<String> list = (Set<String>) config.getClass().getField("fluidBlacklist").get(config);
            boolean added = false;
            for (String id : RIVER) added |= list.add(id);
            if (added) GeysersMod.LOGGER.info("Flowing Fluids: the rivers' water is left alone, so blocks put into it take its place");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Flowing Fluids: could not put the rivers' water on its list of fluids it leaves alone: {}", e.toString());
        }
        crustTakesWaterOnce();
    }

    /**
     * Whether a hot spring's crust set where water stands takes the water's place (SpringForm): without Flowing Fluids it
     * always does; with it only once the crust is on that mod's list of blocks that push no water aside. Otherwise its
     * water goes elsewhere: a spring rebuilding its pool at a new stage pushed the old pool's water up out of the new one,
     * a film over the pool and the ground round it.
     */
    private static volatile boolean crustTakesWater = !ModList.get().isLoaded("flowing_fluids");

    public static boolean crustTakesWater() {
        return crustTakesWater;
    }

    /** The blocks a spring lays where its old water stood: its two deposits, the yellow film on its shelf, its warm bed. */
    private static void crustTakesWaterRegister() {
        try {
            Class<?> api = Class.forName("traben.flowing_fluids.api.FlowingFluidsAPI");
            Object instance = api.getMethod("getInstance", String.class).invoke(null, GeysersMod.MODID);
            java.lang.reflect.Method register = api.getMethod("registerBlockThatWontDisplaceFluid",
                    net.minecraft.world.level.material.Fluid.class, net.minecraft.world.level.block.Block.class);
            net.minecraft.world.level.block.Block[] crust = {
                    com.jeladastudios.ftsgeology.registry.ModBlocks.SINTER.get(),
                    com.jeladastudios.ftsgeology.registry.ModBlocks.TRAVERTINE.get(),
                    com.jeladastudios.ftsgeology.registry.ModBlocks.MICROBIAL_MAT_YELLOW.get(),
                    com.jeladastudios.ftsgeology.registry.ModBlocks.HOT_SPRING.get()};
            for (net.minecraft.world.level.block.Block b : crust) {
                register.invoke(instance, net.minecraft.world.level.material.Fluids.WATER, b);
                register.invoke(instance, net.minecraft.world.level.material.Fluids.FLOWING_WATER, b);
            }
            crustTakesWater = true;
            GeysersMod.LOGGER.info("Flowing Fluids: a hot spring's crust takes the place of the water it is set in");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Flowing Fluids: could not list a hot spring's crust as pushing no water aside: {}", e.toString());
        }
    }

    private static void crustTakesWaterOnce() {
        if (crustTakesWater) return;
        crustTakesWaterRegister();
    }
}
