// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;

/**
 * Asks Distant Horizons to draw a chunk's far view again from the chunk as it is now, after the mod has changed it
 * while no player was near (a village the caldera's current razed, seen from kilometres off): Distant Horizons reads a
 * chunk again by itself only when it is saved, and the old view would stay until then. On a server with Distant
 * Horizons, or in single player, the far view is redrawn; on a server without it nothing can be done from here, and a
 * player's own far view heals once they come near. Only touched when Distant Horizons is installed.
 */
public final class DhChunkRefresh {

    private DhChunkRefresh() {}

    /** Set when the API would not answer: it is not asked again. */
    private static volatile boolean off;
    /** Chunks asked for and refused, for the log. */
    private static int refused;

    /** Asks for a chunk's far view to be drawn again; nothing without Distant Horizons or on its refusal. */
    public static void refresh(ServerLevel level, LevelChunk chunk) {
        if (off || !ModList.get().isLoaded("distanthorizons")) return;
        try {
            if (!Hooks.refresh(level, chunk)) {
                refused++;
                refusedAll++;
            }
        } catch (Throwable t) {
            off = true;
            GeysersMod.LOGGER.warn("Distant Horizons would not redraw a changed chunk ({}); far views of razed land heal when a player comes near", t.toString());
        }
    }

    /** Chunks Distant Horizons refused to redraw since the game started (ServerReport; never reset). */
    private static volatile long refusedAll;

    public static long refusedTotal() {
        return refusedAll;
    }

    /** Chunks Distant Horizons refused to redraw since the last look, for the log. */
    public static int refusedSinceLast() {
        int n = refused;
        refused = 0;
        return n;
    }

    /** Separate so that {@link DhChunkRefresh} itself names nothing of Distant Horizons'. */
    private static final class Hooks {
        static boolean refresh(ServerLevel level, LevelChunk chunk) {
            var repo = DhApi.Delayed.terrainRepo;
            var world = DhApi.Delayed.worldProxy;
            if (repo == null || world == null || !world.worldLoaded()) return false;
            for (IDhApiLevelWrapper w : world.getAllLoadedLevelWrappers()) {
                if (w.getWrappedMcObject() != level) continue;
                // It reads the chunk later on its own threads: the chunk is kept loaded a while after this.
                return repo.overwriteChunkDataAsync(w, new Object[]{chunk, level}).success;
            }
            return false;
        }
    }
}
