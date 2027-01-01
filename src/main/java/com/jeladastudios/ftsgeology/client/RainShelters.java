// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.api.FtsGeologyApi;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Roofs the world's height map knows nothing of, told by other mods (FtsGeologyApi.Client.registerShelter): a ship
 * that is drawn as an entity has decks, and the mod's slanted rain fell through them into the cabins. The rain's
 * drawing (SkyEffects) asks here for a column's ground and for what stops a streak on its way down.
 *
 * <p>With no shelter registered nothing here costs more than one read of a flag. A shelter that throws is dropped,
 * with one line in the log, so another mod's fault does not stop the frame.</p>
 */
public final class RainShelters {

    private RainShelters() {}

    private static final CopyOnWriteArrayList<FtsGeologyApi.Client.PrecipitationShelter> ALL = new CopyOnWriteArrayList<>();
    private static volatile boolean any;
    /** The streaks as laid are out of date: a shelter moved, or one was added. */
    private static volatile boolean stale;

    static {
        // For a test with no other mod: -Dfts_geology.testShelter=x1,z1,x2,z2,y is a flat roof over that box; or the
        // same five numbers in config/fts_geology-testshelter.txt (a launcher's own arguments are not always passed on).
        String box = System.getProperty("fts_geology.testShelter");
        if (box == null) {
            try {
                java.nio.file.Path file = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("fts_geology-testshelter.txt");
                if (java.nio.file.Files.isRegularFile(file)) box = java.nio.file.Files.readString(file).trim();
            } catch (Exception e) {
                box = null;
            }
        }
        if (box != null) {
            try {
                String[] w = box.split(",");
                int x1 = Integer.parseInt(w[0].trim()), z1 = Integer.parseInt(w[1].trim());
                int x2 = Integer.parseInt(w[2].trim()), z2 = Integer.parseInt(w[3].trim()), y = Integer.parseInt(w[4].trim());
                add((level, x, z) -> x >= Math.min(x1, x2) && x <= Math.max(x1, x2) && z >= Math.min(z1, z2)
                        && z <= Math.max(z1, z2) ? y : Integer.MIN_VALUE);
                GeysersMod.LOGGER.info("Test rain shelter over {}", box);
            } catch (RuntimeException e) {
                GeysersMod.LOGGER.warn("Test rain shelter not read from '{}': {}", box, e.toString());
            }
        }
    }

    public static void add(FtsGeologyApi.Client.PrecipitationShelter shelter) {
        if (shelter == null) return;
        ALL.addIfAbsent(shelter);
        any = true;
        stale = true;
    }

    /** The shelters moved: the rain's streaks are laid again on the next frame. */
    public static void moved() {
        stale = true;
    }

    /** Whether the streaks must be laid again; asked once a frame, and answered once. */
    static boolean takeStale() {
        if (!stale) return false;
        stale = false;
        return true;
    }

    static boolean any() {
        return any;
    }

    /** The highest shelter over a column: what falls stops there; Integer.MIN_VALUE for none. */
    static int top(ClientLevel level, int x, int z) {
        if (!any) return Integer.MIN_VALUE;
        int top = Integer.MIN_VALUE;
        for (FtsGeologyApi.Client.PrecipitationShelter s : ALL) {
            try {
                top = Math.max(top, s.shelterTop(level, x, z));
            } catch (RuntimeException e) {
                ALL.remove(s);
                any = !ALL.isEmpty();
                GeysersMod.LOGGER.warn("A rain shelter of another mod failed and is dropped: {}", e.toString());
            }
        }
        return top;
    }

    /** A column's ground for what falls from the sky: the world's own, or a shelter over it. */
    static int ground(ClientLevel level, int x, int z) {
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        return any ? Math.max(ground, top(level, x, z)) : ground;
    }
}
