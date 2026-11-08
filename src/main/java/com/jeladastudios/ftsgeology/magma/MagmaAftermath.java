package com.jeladastudios.ftsgeology.magma;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaAftermath;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Reads the existing aftermath record without changing its owner, its persistence format or its
 * impacts. Its store has no public accessor, so this small bridge reflects only that mod-owned
 * record. It never serialises the large per-chunk impact maps and never creates a second store.
 *
 * <p>The command resolves terrain on Minecraft's existing background executor. Only this short
 * record read is sent back to the server thread, where SavedData belongs. No locks or terrain
 * computations are held while waiting, and no additional worker thread is started.</p>
 */
final class MagmaAftermath {
    private MagmaAftermath() {}
    private record Access(Method store, Field kept, Field origin, Field start) {}
    private static Access access;
    private static boolean unavailable;

    static boolean finishedAt(ServerLevel level, int x, int z) {
        if (!level.getServer().isSameThread()) {
            return level.getServer().submit(() -> finishedAt(level, x, z)).join();
        }
        if (unavailable) return false;
        try {
            if (access == null) {
                Method store = CalderaAftermath.class.getDeclaredMethod("store", ServerLevel.class);
                Class<?> record = Class.forName(CalderaAftermath.class.getName() + "$Kept");
                Field kept = store.getReturnType().getDeclaredField("kept");
                Field origin = record.getDeclaredField("origin"), start = record.getDeclaredField("start");
                store.setAccessible(true);
                kept.setAccessible(true);
                origin.setAccessible(true);
                start.setAccessible(true);
                access = new Access(store, kept, origin, start);
            }
            Object store = access.store().invoke(null, level);
            for (Object record : (Iterable<?>) access.kept().get(store)) {
                BlockPos origin = (BlockPos) access.origin().get(record);
                if (matches(x, z, origin.getX(), origin.getZ(), access.start().getLong(record), level.getGameTime())) return true;
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            unavailable = true;
            GeysersMod.LOGGER.warn("Magma field cannot read caldera aftermath", failure);
        }
        return false;
    }

    /** Only an eruption at this caldera, with its full scene elapsed, depletes its upper reservoir. */
    static boolean matches(int x, int z, int originX, int originZ, long start, long now) {
        return x == originX && z == originZ && now >= start && now - start >= CalderaTimeline.DURATION;
    }
}
