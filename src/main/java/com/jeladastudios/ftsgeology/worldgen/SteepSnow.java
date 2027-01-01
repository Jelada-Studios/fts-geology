// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.concurrent.atomic.LongAdder;

/**
 * No snow on a cliff (round 184), in the mod's own world types. Snow does not hold on rock steeper than about sixty
 * degrees: a real Matterhorn shows its dark faces in winter, its snow on the ledges and the glaciers at its foot. The
 * world drew its faces as steps, and vanilla laid a layer of snow on every step, at generation and with every snowfall,
 * so a face read as a white staircase. Here a column of the world's own ground two blocks or more over a neighbour's
 * takes no snow from the sky, nor a face of single steps over about fifty-two degrees; from thirty-five degrees up a
 * face lets its snow go in patches, more of them the steeper it is. Gentler ground and anything built still takes it.
 */
public final class SteepSnow {

    private SteepSnow() {}

    /** How many blocks over a neighbouring column's ground a column must stand to be too steep for snow. */
    private static final int DROP = 2;
    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};

    private static final LongAdder BARE = new LongAdder();
    /** For a test to compare against (property {@code fts.cliffSnowOff}): snow on every step again. */
    private static final boolean OFF = Boolean.getBoolean("fts.cliffSnowOff");

    /**
     * Whether no snow lies at {@code pos} (the block over the ground) because the ground under it is a cliff. While a
     * chunk is made, the heights are the terrain's own from before the features ({@code OCEAN_FLOOR_WG}), the same
     * whatever the order the chunks round it are decorated in; in the running world, those of the loaded chunks.
     */
    public static boolean bare(LevelReader level, BlockPos pos) {
        if (OFF) return false;
        boolean gen = level instanceof WorldGenRegion;
        ServerLevel server = gen ? ((WorldGenRegion) level).getLevel() : level instanceof ServerLevel s ? s : null;
        if (server == null || !GeologyWorld.isOwn(server)) return false;
        BlockState ground = level.getBlockState(pos.below());
        if (!natural(ground)) return false;
        Heightmap.Types type = gen ? Heightmap.Types.OCEAN_FLOOR_WG : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        int own = gen ? level.getHeight(type, pos.getX(), pos.getZ()) : pos.getY();
        int[] hs = new int[4];
        // While a chunk is made, from EDGE_FREE on a neighbour over its edge is read off the terrain itself (EdgeHeights).
        net.minecraft.world.level.ChunkPos centre = gen && EdgeHeights.free() ? ((WorldGenRegion) level).getCenter() : null;
        for (int d = 0; d < 4; d++) {
            int nx = pos.getX() + DX[d], nz = pos.getZ() + DZ[d];
            if (centre != null) hs[d] = EdgeHeights.wg(level, centre.x, centre.z, nx, nz);
            else hs[d] = com.jeladastudios.ftsgeology.util.Loaded.at(level, nx, nz) ? level.getHeight(type, nx, nz) : own;
        }
        if (faceBare(own, hs[0], hs[1], hs[2], hs[3], pos.getX(), pos.getZ())) {
            BARE.increment();
            return true;
        }
        return false;
    }

    /**
     * Whether ground standing at {@code own} with its neighbours east, west, south and north at those heights is too
     * steep to hold snow: a cliff's edge, two blocks or more down to a neighbour; or a face of single steps by its
     * slope, bare over about fifty-two degrees, and from thirty-five bare in patches that grow with the slope, so the
     * snow lies in streaks and gullies down the rock.
     */
    public static boolean faceBare(int own, int east, int west, int south, int north, int x, int z) {
        if (own - east >= DROP || own - west >= DROP || own - south >= DROP || own - north >= DROP) return true;
        double gx = (east - west) / 2.0, gz = (south - north) / 2.0, g = Math.sqrt(gx * gx + gz * gz);
        if (g < PATCH_FROM) return false;
        double share = Math.min(1.0, (g - PATCH_FROM) / (FULL - PATCH_FROM));
        return share >= 1.0 || patch(x, z) < share;
    }

    /** Slopes, as rise over run, from which a face of single steps starts to show rock, and from which it is all rock. */
    private static final double PATCH_FROM = 0.7, FULL = 1.3;

    /**
     * Where on a face the snow lets go first: smooth noise over a few blocks, the same in every world. The far view
     * asks it too (TerrainMap), so its snow and rock lie where the chunks' do.
     */
    public static double patch(int x, int z) {
        return 0.65 * value(x, z, 9.0, 0x5E0AL) + 0.35 * value(x, z, 3.0, 0x5E0BL);
    }

    private static double value(int x, int z, double scale, long salt) {
        double fx = x / scale, fz = z / scale;
        int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
        double tx = fx - x0, tz = fz - z0;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = corner(x0, z0, salt), b = corner(x0 + 1, z0, salt), c = corner(x0, z0 + 1, salt), d = corner(x0 + 1, z0 + 1, salt);
        double top = a + (b - a) * tx, bottom = c + (d - c) * tx;
        return top + (bottom - top) * tz;
    }

    private static double corner(int x, int z, long salt) {
        return com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.hash(salt, x, z, 0x5A0L));
    }

    /** The world's own rock and soil, not ice, wood, leaves or anything built. */
    private static boolean natural(BlockState s) {
        if (EruptionHandler.isPlayerPlaced(s)) return false;
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.SANDSTONE);
    }

    /** How many times snow was kept off a cliff, for a test to read. */
    public static long bareCount() {
        return BARE.sum();
    }

    /**
     * For tools (round 184): over a square round a place, its chunks made in full, the columns over a height by how
     * steep they are and how white: steep ground (as {@link #bare} reads it) with a layer of snow on it, gentle ground
     * under snow, and the highest ground, the summit.
     */
    public static String survey(ServerLevel level, int x0, int z0, int half, int over) {
        for (int cx = (x0 - half) >> 4; cx <= (x0 + half) >> 4; cx++) {
            for (int cz = (z0 - half) >> 4; cz <= (z0 + half) >> 4; cz++) level.getChunk(cx, cz);
        }
        Heightmap.Types type = Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        int steep = 0, steepWhite = 0, gentle = 0, gentleWhite = 0, top = Integer.MIN_VALUE, topX = x0, topZ = z0;
        java.util.Map<String, Integer> rocks = new java.util.HashMap<>();
        // By slope: under 35 degrees, 35-45, 45-52, steeper (or a cliff's edge); columns, and white ones.
        int[] band = new int[4], bandWhite = new int[4];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = x0 - half; x <= x0 + half; x++) {
            for (int z = z0 - half; z <= z0 + half; z++) {
                int h = level.getHeight(type, x, z);
                if (h > top) {
                    top = h;
                    topX = x;
                    topZ = z;
                }
                if (h - 1 < over) continue;
                BlockState g = level.getBlockState(at.set(x, h - 1, z));
                boolean snowBlock = g.is(Blocks.SNOW_BLOCK) || g.is(Blocks.POWDER_SNOW) || g.is(Blocks.SNOW);
                if (!snowBlock && !natural(g)) continue;
                boolean white = snowBlock || level.getBlockState(at.set(x, h, z)).is(Blocks.SNOW);
                boolean cliff = false;
                int[] hs = new int[4];
                for (int d = 0; d < 4; d++) {
                    hs[d] = level.getHeight(type, x + DX[d], z + DZ[d]);
                    cliff |= h - hs[d] >= DROP;
                }
                double gx = (hs[0] - hs[1]) / 2.0, gz = (hs[2] - hs[3]) / 2.0, slope = Math.sqrt(gx * gx + gz * gz);
                int b = cliff || slope >= FULL ? 3 : slope >= 1.0 ? 2 : slope >= PATCH_FROM ? 1 : 0;
                band[b]++;
                if (white) bandWhite[b]++;
                if (cliff || slope >= PATCH_FROM) {
                    steep++;
                    if (white) steepWhite++;
                    rocks.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(g.getBlock()).getPath(), 1, Integer::sum);
                } else {
                    gentle++;
                    if (white) gentleWhite++;
                }
            }
        }
        StringBuilder r = new StringBuilder();
        rocks.entrySet().stream().sorted((p, q) -> q.getValue() - p.getValue()).limit(8)
                .forEach(e -> r.append(' ').append(e.getKey()).append(' ').append(e.getValue()));
        StringBuilder bands = new StringBuilder();
        String[] names = {"<35", "35-45", "45-52", ">52"};
        for (int i = 0; i < 4; i++) {
            bands.append(String.format(java.util.Locale.ROOT, " %s: %d (%.0f%% white)", names[i], band[i], 100.0 * bandWhite[i] / Math.max(1, band[i])));
        }
        return String.format(java.util.Locale.ROOT,
                "cliff snow within %d of %d,%d over y %d: steep %d (%.1f%% white), gentle %d (%.1f%% white); by slope%s; highest ground %d at %d,%d; steep tops:%s",
                half, x0, z0, over, steep, 100.0 * steepWhite / Math.max(1, steep), gentle, 100.0 * gentleWhite / Math.max(1, gentle),
                bands, top - 1, topX, topZ, r);
    }
}
