package com.jeladastudios.ftsgeology.weather;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.api.FtsGeologyApi;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Roofs that are no blocks of the world, told by other mods for the server (FtsGeologyApi.registerRainRoof): under one
 * it does not rain on a block ({@code Level.isRainingAt}, which the mod answers whole for its regional weather, so
 * another mod's own hook on that question may never be asked). With none registered, one read of a flag.
 */
public final class RainRoofs {

    private RainRoofs() {}

    private static final CopyOnWriteArrayList<FtsGeologyApi.RainRoof> ALL = new CopyOnWriteArrayList<>();
    private static volatile boolean any;

    public static void add(FtsGeologyApi.RainRoof roof) {
        if (roof == null) return;
        ALL.addIfAbsent(roof);
        any = true;
    }

    /** Whether any roof is registered at all: one read of a flag, for a caller with dearer questions to ask first. */
    public static boolean any() {
        return any;
    }

    /** Whether a roof of another mod's is over this block. A roof that throws is dropped, with a line in the log. */
    public static boolean over(ServerLevel level, BlockPos pos) {
        if (!any) return false;
        for (FtsGeologyApi.RainRoof r : ALL) {
            try {
                if (r.covers(level, pos)) return true;
            } catch (RuntimeException e) {
                ALL.remove(r);
                any = !ALL.isEmpty();
                GeysersMod.LOGGER.warn("A rain roof of another mod failed and is dropped: {}", e.toString());
            }
        }
        return false;
    }
}
