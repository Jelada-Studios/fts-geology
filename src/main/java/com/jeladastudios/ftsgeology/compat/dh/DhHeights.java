package com.jeladastudios.ftsgeology.compat.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataCache;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

/**
 * The top of the ground Distant Horizons draws at a column, on the client: the far mountains a player sees past the
 * loaded chunks are Distant Horizons', and what hides a bomb's smoke behind them is that ground, not the coarse heights
 * the server sends for the eruption (sixty-four blocks apart, a ridge between two of them read as the valley each side).
 * NaN where Distant Horizons is not installed, has no data there yet, or its API answers otherwise than expected.
 */
public final class DhHeights {

    private DhHeights() {}

    private static final boolean PRESENT = ModList.get() != null && ModList.get().isLoaded("distanthorizons");
    private static volatile boolean broken;
    /** Asks and answers so far: Distant Horizons that answers none of the first asks is not asked again this run. */
    private static long asked, answered;
    private static final long GIVE_UP_AFTER = 4000;

    /** The top of the ground at a column of {@code level}: the highest of the solid or liquid it holds; NaN if unknown. */
    public static double top(Level level, int x, int z) {
        if (!PRESENT || broken || level == null) return Double.NaN;
        try {
            double h = Hooks.top(level, x, z);
            asked++;
            if (!Double.isNaN(h)) answered++;
            else if (answered == 0 && asked >= GIVE_UP_AFTER) {
                broken = true;
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(
                        "Distant Horizons gave no far ground in {} asks ({}): the eruption's skyline reads the coarse heights",
                        asked, Hooks.lastMessage);
            }
            return h;
        } catch (Throwable t) {
            broken = true;
            return Double.NaN;
        }
    }

    /** Forgets the level and cache kept, when the level changes. */
    public static void forget() {
        if (!PRESENT || broken) return;
        try {
            Hooks.forget();
        } catch (Throwable t) {
            broken = true;
        }
    }

    /** Separate so that {@link DhHeights} itself names nothing of Distant Horizons'. */
    private static final class Hooks {
        private static Level forLevel;
        private static IDhApiLevelWrapper wrapper;
        private static IDhApiTerrainDataCache cache;
        /** When a level with no Distant Horizons level to it may be looked for again (System.nanoTime). */
        private static long retryAt;
        /** What Distant Horizons said the last time it gave nothing, for the log. */
        static volatile String lastMessage = "no answer yet";

        static void forget() {
            forLevel = null;
            wrapper = null;
            cache = null;
        }

        static double top(Level level, int x, int z) {
            var repo = DhApi.Delayed.terrainRepo;
            var world = DhApi.Delayed.worldProxy;
            if (repo == null || world == null || !world.worldLoaded()) return Double.NaN;
            if (forLevel != level || wrapper == null) {
                // A level Distant Horizons has none for: looked for again a second later, not at every column.
                if (forLevel == level && System.nanoTime() < retryAt) return Double.NaN;
                forget();
                for (IDhApiLevelWrapper w : world.getAllLoadedLevelWrappers()) {
                    if (w.getWrappedMcObject() == level) {
                        wrapper = w;
                        break;
                    }
                }
                forLevel = level;
                if (wrapper == null) {
                    retryAt = System.nanoTime() + 1_000_000_000L;
                    return Double.NaN;
                }
                cache = repo.createSoftCache();
            }
            var result = repo.getColumnDataAtBlockPos(wrapper, x, z, cache);
            if (result == null || !result.success || result.payload == null) {
                lastMessage = result == null ? "no result" : result.success ? "no data" : String.valueOf(result.message);
                return Double.NaN;
            }
            int top = Integer.MIN_VALUE;
            for (DhApiTerrainDataPoint p : result.payload) {
                if (p == null || p.blockStateWrapper == null || p.blockStateWrapper.isAir()) continue;
                top = Math.max(top, p.topYBlockPos);
            }
            if (top == Integer.MIN_VALUE) lastMessage = "a column of air only";
            return top == Integer.MIN_VALUE ? Double.NaN : top;
        }
    }
}
