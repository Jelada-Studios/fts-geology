// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;

import java.util.Collections;
import java.util.Set;

/**
 * What a volcanic winter takes off a biome's temperature at a block, asked by the game every time it reads one
 * (BiomeTemperatureMixin): kept apart from {@link VolcanicWinter}, with nothing of the configs or the events in it, as
 * the first to ask may be a world generation thread before either is ready. With no winter running it is one read of
 * two fields and 0.
 *
 * <p>It answers on two threads only. On the server's, inside the overworld's own tick and where the winter's snow and
 * ice will be cleared again as the cold goes (by Serene Seasons where it keeps the seasons, by {@link WinterThaw}
 * where there is none);
 * never for the biomes Serene Seasons leaves alone, which it would not melt either, nor while the mod builds a volcano
 * (its crater's snow is by the climate, not by a passing winter). On the client's, for the place the player stands,
 * so the rain is drawn as snow where it is cold enough. Every other thread gets 0: new chunks are made as they always
 * were, and no other dimension, nor anything asked outside the overworld's tick, feels the overworld's winter.</p>
 */
public final class WinterGate {

    private WinterGate() {}

    /** A running winter as the server's thread reads it: its caldera, its cold there and far off, what crops lose. */
    record Snap(double x, double z, double near, double far, double perDegree, boolean settles) {
        double cooling(double px, double pz) {
            return WinterClimate.cooling(Math.hypot(px - x, pz - z), near, far);
        }
    }

    static volatile Snap server;
    static volatile Thread serverThread;
    /** The server's thread is inside the overworld's own tick. */
    static volatile boolean overworldTick;

    /**
     * For a pass of the mod's own over the overworld's snow that runs outside its tick (the belts' snow line, the
     * winter's thaw): the winter's cold is felt in it as in the tick itself. Hands back what was set, to put back after.
     */
    public static boolean within(boolean on) {
        boolean was = overworldTick;
        overworldTick = on;
        return was;
    }
    /** The mod is building a volcano on the server's thread: what it lays is by the climate, not the winter. */
    private static volatile boolean building;

    /** Set round the mod's own building on the server's thread, so the winter's cold is left out of it. */
    public static void building(boolean on) {
        building = on;
    }

    /** Set round a command's own question, so its answer is the cold's whatever keeps the seasons. */
    static volatile boolean probing;
    /** Biomes Serene Seasons neither freezes by its seasons nor melts: left as they are. */
    static volatile Set<Biome> skip = Collections.emptySet();

    /** Degrees colder where the player stands, and the client's own thread. */
    public static volatile float clientCooling;
    public static volatile Thread clientThread;

    public static float offset(Biome biome, BlockPos pos) {
        Snap s = server;
        float c = clientCooling;
        if (s == null && c == 0f) return 0f;
        Thread t = Thread.currentThread();
        if (s != null && t == serverThread) {
            if (!probing && (!s.settles || !overworldTick || building || skip.contains(biome))) return 0f;
            return WinterClimate.biomeOffset(s.cooling(pos.getX() + 0.5, pos.getZ() + 0.5));
        }
        return t == clientThread ? WinterClimate.TEMPERATURE_PER_DEGREE * c : 0f;
    }
}
