// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The far land Distant Horizons already holds of the chunks that really exist, kept when it asks for that land again.
 *
 * <p>A square at a block a column is asked of {@link GeologyLodGenerator} whole, and what the generator gives replaces
 * what was read from the chunks there: where only a part of the square had been visited, and, since Distant Horizons
 * 3.5, everywhere after the update, which marks all the land stored by an older version to be made again. Its own
 * generator reads the saved chunks for such a square; the plate model knows nothing of them, and a player's town, a
 * lava field or a crater would go from the far view until someone went there. So the columns of a saved chunk are
 * given back as they are stored, and the model fills the rest.</p>
 */
final class DhStored {

    private DhStored() {}

    /** Set when the stored land could not be read: it is not asked for again, and the model draws all, as before. */
    private static volatile boolean off;

    /** The saved chunks of a square of {@code n} by {@code n}, x first; null where none is saved. */
    static boolean[] saved(ServerLevel level, int cx0, int cz0, int n) {
        if (off) return null;
        Path regions = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
                .resolve("region");
        return SavedChunks.of(regions, cx0, cz0, n);
    }

    /**
     * The columns stored of the saved chunks, by column of the square, x first, as spans over the bottom of the world;
     * null for a column nothing is stored of, and null altogether where that is all of them. Waits for Distant
     * Horizons to read its file: never called on one of its own threads, whose number is shared between the work it
     * would wait for and the work it would hold up.
     */
    @SuppressWarnings("unchecked")
    static List<DhApiTerrainDataPoint>[] read(IDhApiLevelWrapper wrapper, boolean[] saved, int cx0, int cz0, int n, int minY) {
        var repo = DhApi.Delayed.terrainRepo;
        if (off || repo == null) return null;
        List<DhApiTerrainDataPoint>[] out = null;
        try (var cache = repo.createSoftCache()) {
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    if (!saved[i * n + j]) continue;
                    var chunk = repo.getAllTerrainDataAtChunkPos(wrapper, cx0 + i, cz0 + j, cache);
                    if (!chunk.success || chunk.payload == null || coarse(chunk.payload)) continue;
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            List<DhApiTerrainDataPoint> column = column(chunk.payload[x][z], minY);
                            if (column == null) continue;
                            if (out == null) out = new List[n * n * 256];
                            out[(i * 16 + x) * n * 16 + j * 16 + z] = column;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            off = true;
            GeysersMod.LOGGER.warn("Distant Horizons: the far land already stored could not be read ({}); land made again is drawn from the plate model", t.toString());
            return null;
        }
        return out;
    }

    /**
     * Whether what is stored of a chunk is the model's own, drawn before for columns of two blocks or more a side: each
     * two by two of its columns show the same, and every column is the model's stone from the bottom of the world up to
     * its soil, where a real chunk's stands on bedrock. A chunk is saved long before it is finished, a ring of them round
     * all the land that was ever loaded, and Distant Horizons reads the finished ones alone: of the others it holds what
     * the model gave it for the distance they were first seen from. Given back as the chunk's own, that stood there for
     * good, and the trees just past the loaded land were boxes.
     */
    private static boolean coarse(DhApiTerrainDataPoint[][][] chunk) {
        for (DhApiTerrainDataPoint[][] row : chunk) {
            if (row == null) return false;
            for (DhApiTerrainDataPoint[] column : row) if (!modelled(column)) return false;
        }
        return SavedChunks.byTwos(chunk, DhStored::same);
    }

    /** Whether the lowest block of a stored column is the plain stone the model lays under everything ({@link com.jeladastudios.ftsgeology.worldgen.map.LodColumn}). */
    private static boolean modelled(DhApiTerrainDataPoint[] column) {
        DhApiTerrainDataPoint low = null;
        if (column != null) for (DhApiTerrainDataPoint p : column) if (p != null && (low == null || p.bottomYBlockPos < low.bottomYBlockPos)) low = p;
        return low == null || low.blockStateWrapper == null || String.valueOf(low.blockStateWrapper.getSerialString()).startsWith("minecraft:stone_");
    }

    /**
     * Whether two stored columns show the same: the air in them, and the block under each stretch of it. What lies under
     * a surface may be stored otherwise from column to column, as Distant Horizons joins blocks no one can see.
     */
    private static boolean same(DhApiTerrainDataPoint[] a, DhApiTerrainDataPoint[] b) {
        if (a == null || b == null) return a == b;
        int i = shown(a, 0), k = shown(b, 0);
        while (i < a.length && k < b.length) {
            DhApiTerrainDataPoint p = a[i], q = b[k];
            boolean air = p.blockStateWrapper.isAir();
            if (p.topYBlockPos != q.topYBlockPos || air && p.bottomYBlockPos != q.bottomYBlockPos
                    || !java.util.Objects.equals(p.blockStateWrapper, q.blockStateWrapper)
                    || !java.util.Objects.equals(p.biomeWrapper, q.biomeWrapper)) return false;
            i = shown(a, i + 1);
            k = shown(b, k + 1);
        }
        return i >= a.length && k >= b.length;
    }

    /** The next of a column's spans from {@code i} on that is air or lies right under air; its length where none is. */
    private static int shown(DhApiTerrainDataPoint[] a, int i) {
        for (; i < a.length; i++) {
            if (a[i] == null || a[i].blockStateWrapper == null) continue;
            if (a[i].blockStateWrapper.isAir() || under(a, i, i - 1) || under(a, i, i + 1)) break;
        }
        return i;
    }

    private static boolean under(DhApiTerrainDataPoint[] a, int i, int over) {
        return over >= 0 && over < a.length && a[over] != null && a[over].blockStateWrapper != null && a[over].blockStateWrapper.isAir()
                && a[over].bottomYBlockPos == a[i].topYBlockPos;
    }

    /** A stored column, its heights counted from the bottom of the world as a data source takes them; null if empty. */
    static List<DhApiTerrainDataPoint> column(DhApiTerrainDataPoint[] stored, int minY) {
        if (stored == null) return null;
        List<DhApiTerrainDataPoint> out = null;
        boolean ground = false;
        for (DhApiTerrainDataPoint p : stored) {
            if (p == null || p.blockStateWrapper == null || p.biomeWrapper == null) continue;
            if (out == null) out = new ArrayList<>(stored.length);
            ground |= !p.blockStateWrapper.isAir();
            out.add(DhApiTerrainDataPoint.create(p.detailLevel, p.blockLightLevel, p.skyLightLevel,
                    p.bottomYBlockPos - minY, p.topYBlockPos - minY, p.blockStateWrapper, p.biomeWrapper));
        }
        return ground ? out : null;
    }
}
