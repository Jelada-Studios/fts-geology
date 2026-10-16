package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/**
 * The relief world type (round 167): the ground worked out as a map -- the plates' large form, the kind of country,
 * real ground's texture -- and every chunk filled from it, instead of the noise generator's three-dimensional density.
 * Tried as its own world type while it is being built; the other two are untouched.
 *
 * <p>It is as tall as the tall world and as fine across (ten metres a block), but the plates and the belts they
 * raise are laid out {@value #WIDEN} times wider: the country between one belt and the next is what made the old
 * world feel crowded.</p>
 */
public final class Relief {

    private Relief() {}

    public static final ResourceKey<NoiseGeneratorSettings> SETTINGS =
            ResourceKey.create(Registries.NOISE_SETTINGS, new ResourceLocation(GeysersMod.MODID, "geology_relief"));

    /** How many times wider than the tall world the plates and plumes are laid. */
    public static final double WIDEN = 3.0;
    /** How many times wider the fault zones are: wide belts carry wider zones of deformed rock, though less so. */
    public static final double WIDEN_FAULTS = 2.0;

    private static volatile boolean active;
    private static volatile long seed;
    private static volatile GeologyParams params;

    /** Whether the world running is the relief world. */
    public static boolean active() {
        return active;
    }

    public static long seed() {
        return seed;
    }

    public static GeologyParams params() {
        GeologyParams p = params;
        return p != null ? p : GeologyParams.current();
    }

    /** As a server opens, before any level is made: the tall world's numbers, widened. */
    public static void open(long seed, GeologyParams widened) {
        Relief.seed = seed;
        Relief.params = widened;
        LargeForm.clear();
        ReliefGround.clear();
        ReliefBasins.clear();
        ReliefLandmarks.clear();
        com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.clear();
        ReliefValleys.clear();
        active = true;
    }

    public static void close() {
        active = false;
        params = null;
        LargeForm.clear();
        ReliefGround.clear();
        ReliefBasins.clear();
        ReliefValleys.clear();
        ReliefLandmarks.clear();
        com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.clear();
    }

    /** The tall world's numbers with the plates, plumes and fault zones widened as this world lays them. */
    public static GeologyParams widen(GeologyParams p) {
        return new GeologyParams(p.plateScale() * WIDEN, p.plateJitter(), p.faultWidth() * WIDEN_FAULTS, p.oceanShare(),
                p.hotspots(), p.hotspotScale() * WIDEN, p.hotspotDensity(), p.hotspotRadius() * WIDEN_FAULTS,
                p.hotspotBasinScale(), p.beltFactor(), p.uplift(), p.demScale(), p.horizontal(), p.layers());
    }
}
