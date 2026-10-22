package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.concurrent.atomic.LongAdder;

/**
 * The snow that lies on a mountain above the snow line, in the mod's own world types.
 *
 * <p>Vanilla gives a cold mountain a single thin layer of snow, which lies on a cliff face as readily as on a
 * shoulder. On a real mountain the snowpack is metres deep on the gentle ground above the snow line and does not
 * hold on steep rock at all. So where the ground is cold enough to snow and stands over the snow line, a column
 * whose ground is level with its neighbours' to within a block takes a block of snow on top, two a good way further
 * up; a steep column keeps its bare rock. Run after vanilla's freezing, so its thin layer lies over the top.</p>
 */
public final class SnowCover {

    private SnowCover() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** The snow line in the normal world's layout, and how much higher the second block starts. */
    private static final int SNOW_LINE = 165, DEEPER = 40;
    /** The most a column may differ from a neighbour and still count as gentle ground. */
    private static final int GENTLE = 1;

    private static final LongAdder COLUMNS = new LongAdder(), SNOWED = new LongAdder(), STEEP = new LongAdder();

    /** The snow line of the world being played, in blocks: higher in the tall world, whose mountains are. */
    public static int line() {
        return lineAt(TerrainContext.params().horizontal());
    }

    /** The snow line of a world laid out {@code horizontal} times wider. */
    public static int lineAt(double horizontal) {
        return (int) Math.round(SNOW_LINE * (1.0 + (horizontal - 1.0) / 1.5));
    }

    public static void generate(WorldGenLevel level, ChunkPos cp) {
        if (!GeologyWorld.isOwn(level.getLevel())) return;
        clearCliffLayers(level, cp);
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) thawVolcanoes(level, cp);
        double h = TerrainContext.params().horizontal();
        int line = line();
        int deeper = (int) Math.round(DEEPER * h);
        int[][] top = new int[16][16];
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                top[dx][dz] = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        cp.getMinBlockX() + dx, cp.getMinBlockZ() + dz) - 1;
            }
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        boolean sharp = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SHARP_LANDMARKS);
        ColumnClimate.At[] corners = null;
        Glacier glacier = sharp ? Glacier.of(cp) : null;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int g = top[dx][dz];
                if (g < line - TONGUE) continue;
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                boolean iced = glacier != null && glacier.on(x, z);
                if (g < line) {
                    if (iced) tongue(level, at, x, z, g, around(level, top, dx, dz, x, z, true));
                    continue;
                }
                BlockState ground = level.getBlockState(at.set(x, g, z));
                if (!natural(ground)) continue;
                if (!level.getBiome(at.set(x, g + 1, z)).value().coldEnoughToSnow(at)) continue;
                // A volcano's country keeps the belts' snow line (relief world, see thawVolcanoes).
                if (relief && level.getBiome(at).is(VOLCANIC)) {
                    if (corners == null) corners = ColumnClimate.corners(level.getLevel(), cp.getMinBlockX(), cp.getMinBlockZ());
                    if (g + 1 < ColumnClimate.blend(corners, dx, dz).snowLine(x, z, level.getSeaLevel())) continue;
                }
                COLUMNS.increment();
                int[] n = around(level, top, dx, dz, x, z, sharp);
                int rise = 0;
                for (int k = 0; k < 4; k++) rise = Math.max(rise, Math.abs(g - n[k]));
                if (rise > GENTLE) {
                    STEEP.increment();
                    continue;
                }
                // From SHARP_LANDMARKS on, a face of single steps lets its thick snow go as it does its layer
                // (SteepSnow): the snow lies in streaks down a steep face, not over every step of it.
                if (sharp && SteepSnow.faceBare(g, n[0], n[1], n[2], n[3], x, z)) {
                    STEEP.increment();
                    continue;
                }
                int depth = g >= line + deeper ? 2 : 1;
                for (int k = 0; k < depth; k++) {
                    BlockState s = level.getBlockState(at.set(x, g - k, z));
                    if (!natural(s)) break;
                    level.setBlock(at, Blocks.SNOW_BLOCK.defaultBlockState(), FLAGS);
                }
                SNOWED.increment();
                if (iced) {
                    // The snow on a named mountain's gentle ground is a glacier's: ice under it, thicker in a hollow.
                    int ice = Math.max(2, Math.min(6, 2 + hollow(level, x, z) / 2));
                    for (int k = 0; k < ice; k++) {
                        BlockState s = level.getBlockState(at.set(x, g - depth - k, z));
                        if (!natural(s)) break;
                        level.setBlock(at, (k == ice - 1 && ice >= 4 ? Blocks.BLUE_ICE : Blocks.PACKED_ICE).defaultBlockState(), FLAGS);
                    }
                    ICED.increment();
                }
            }
        }
    }

    /** How far under its snow line a named mountain's glaciers reach down its valleys, in blocks. */
    private static final int TONGUE = 40;

    /**
     * A glacier's tongue, where a named mountain's valley floor runs on under its snow line: the ice comes out bare, grey
     * and blue, in the floor of the hollow. Only on gentle ground that lies lower than the ground round it, in the meadow
     * and scree belts and the mountain's own snow, so the ice keeps to the valleys under the faces and not to every slope.
     */
    private static void tongue(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int g, int[] n) {
        int rise = 0;
        for (int k = 0; k < 4; k++) rise = Math.max(rise, Math.abs(g - n[k]));
        if (rise > GENTLE) return;
        if (!natural(level.getBlockState(at.set(x, g, z)))) return;
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome = level.getBiome(at.set(x, g + 1, z));
        if (!biome.is(SCREE) && !biome.is(MEADOW) && !BareSummits.named(biome)) return;
        // A valley's floor, not a dip in a slope: read twenty blocks round, a hollow eight round came out as round frozen
        // ponds all over the mountain's foot. Taken over the column and four round it, so the tongue's edge is a line and
        // not single columns of ice scattered over the grass where the floor is only just low enough.
        double floor = 0;
        for (int[] o : SPREAD) floor += hollowAt(level, x + o[0], z + o[1], VALLEY);
        floor /= SPREAD.length;
        if (floor < VALLEY_DEEP) return;
        int hollow = (int) floor;
        // What grew on the ground is gone with it; a layer of snow stays on the ice.
        BlockState above = level.getBlockState(at.set(x, g + 1, z));
        if (!above.isAir() && !above.is(Blocks.SNOW) && above.canBeReplaced() && above.getFluidState().isEmpty()) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        int ice = Math.max(2, Math.min(5, hollow / 3));
        for (int k = 0; k < ice; k++) {
            BlockState s = level.getBlockState(at.set(x, g - k, z));
            if (!natural(s)) break;
            BlockState put = k == 0 || hollow < 2 * VALLEY_DEEP ? Blocks.PACKED_ICE.defaultBlockState() : Blocks.BLUE_ICE.defaultBlockState();
            level.setBlock(at, put, FLAGS);
        }
        TONGUES.increment();
    }

    /**
     * A column's ground and its four neighbours' (east, west, south, north), for its steepness. Inside the chunk the
     * tops as they stand; at its edge the neighbour over the edge was the one inside counted twice, and every chunk's
     * edge on a steep face was gentle ground with a stripe of snow up it, a grid of white lines over the Matterhorn.
     * From SHARP_LANDMARKS on the one over the edge is the terrain's own rise to it, from before anything was decorated:
     * the same whatever order the chunks are decorated in.
     */
    private static int[] around(WorldGenLevel level, int[][] top, int dx, int dz, int x, int z, boolean sharp) {
        int g = top[dx][dz];
        return new int[] {
                dx < 15 ? top[dx + 1][dz] : sharp ? g + rise(level, x, z, 1, 0) : top[dx - 1][dz],
                dx > 0 ? top[dx - 1][dz] : sharp ? g + rise(level, x, z, -1, 0) : top[dx + 1][dz],
                dz < 15 ? top[dx][dz + 1] : sharp ? g + rise(level, x, z, 0, 1) : top[dx][dz - 1],
                dz > 0 ? top[dx][dz - 1] : sharp ? g + rise(level, x, z, 0, -1) : top[dx][dz + 1]};
    }

    private static int rise(WorldGenLevel level, int x, int z, int ox, int oz) {
        return level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x + ox, z + oz) - level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
    }

    /**
     * How much lower a column's ground stands than the ground eight blocks round it, in blocks (0 on a rise): the terrain's
     * own heights from before anything was decorated, the same whatever order the chunks are decorated in.
     */
    private static int hollow(WorldGenLevel level, int x, int z) {
        return hollow(level, x, z, 8);
    }

    private static int hollow(WorldGenLevel level, int x, int z, int r) {
        return Math.max(0, (int) Math.round(hollowAt(level, x, z, r)));
    }

    /** How much lower a column's ground stands than the ring {@code r} blocks round it, in blocks, unrounded. */
    private static double hollowAt(WorldGenLevel level, int x, int z, int r) {
        int own = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
        int d = Math.round(r * 0.7071f), sum = 0;
        int[][] ring = {{r, 0}, {-r, 0}, {0, r}, {0, -r}, {d, d}, {-d, d}, {d, -d}, {-d, -d}};
        for (int[] o : ring) sum += level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x + o[0], z + o[1]);
        return sum / (double) ring.length - own;
    }

    private static final int[][] SPREAD = {{0, 0}, {3, 0}, {-3, 0}, {0, 3}, {0, -3}};

    /** How far round a tongue's valley is read, in blocks, and how much lower than that ground its floor lies. */
    private static final int VALLEY = 20, VALLEY_DEEP = 5;

    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> SCREE =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BIOME,
                    new net.minecraft.resources.ResourceLocation("fts_geology", "alpine_scree")),
            MEADOW = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BIOME,
                    new net.minecraft.resources.ResourceLocation("fts_geology", "alpine_meadow"));

    /** A named mountain over a chunk, and which of its columns are its own ground (worlds since SHARP_LANDMARKS). */
    private record Glacier(int which, double siteX, double siteZ, double c, double s, double mpb, double peak) {

        /** From what share of its height a named mountain's ground carries its glaciers. */
        private static final double FROM = 0.12;

        static Glacier of(ChunkPos cp) {
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.landmarksReady()) return null;
            long seed = TerrainContext.seed();
            com.jeladastudios.ftsgeology.tectonics.GeologyParams p = TerrainContext.params();
            boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
            if (!relief && p.horizontal() < 1.5) return null;
            com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.Site site =
                    com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.near(seed, p, cp.getMiddleBlockX(), cp.getMiddleBlockZ());
            if (site == null) return null;
            double peak = com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.landmarkPeak(site.which());
            if (!(peak > 0)) return null;
            double mpb = relief ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.METRES_PER_BLOCK
                    : com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.METRES_PER_BLOCK / p.horizontal();
            return new Glacier(site.which(), site.x(), site.z(), Math.cos(site.bearing()), Math.sin(site.bearing()), mpb, peak);
        }

        boolean on(int x, int z) {
            double ex = (x - siteX) * mpb, ez = (z - siteZ) * mpb;
            double along = ex * c + ez * s, across = -ex * s + ez * c;
            return com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.landmark(which, along, across) / peak >= FROM;
        }
    }

    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> VOLCANIC =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BIOME,
                    new net.minecraft.resources.ResourceLocation("fts_geology", "volcanic_highland"));
    private static final LongAdder THAWED = new LongAdder(), CLEARED = new LongAdder(), ICED = new LongAdder(), TONGUES = new LongAdder();

    /**
     * A layer of snow that reached a cliff all the same (round 184) is taken off again: a seasons mod's winter or
     * another mod's freezing may lay its layers without asking {@link SteepSnow}, or answer vanilla's question before
     * the mod does. The rule holds whoever laid the snow; the grass under it loses its snowy look with it.
     */
    private static void clearCliffLayers(WorldGenLevel level, ChunkPos cp) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                if (!level.getBlockState(at.set(x, y, z)).is(Blocks.SNOW)) continue;
                if (!SteepSnow.bare(level, at)) continue;
                level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                BlockState under = level.getBlockState(at.set(x, y - 1, z));
                if (under.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY)) {
                    level.setBlock(at, under.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY, false), FLAGS);
                }
                CLEARED.increment();
            }
        }
    }

    /**
     * The relief world's volcanic country free of snow under the snow line (relief world). Its biome is a cold one, which
     * vanilla's cooling with height snowed over from a few hundred blocks up, the belts' snow line far over it: a
     * volcano's whole flank lay white, and none of its lava, ash or cinder showed. Under the line that the belts round
     * it keep, its snow is taken off again, as the mountains' is never laid; over it the snow stays.
     */
    private static void thawVolcanoes(WorldGenLevel level, ChunkPos cp) {
        ColumnClimate.At[] corners = null;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                BlockState top = level.getBlockState(at.set(x, y, z));
                if (!top.is(Blocks.SNOW)) continue;
                if (!level.getBiome(at).is(VOLCANIC)) continue;
                if (corners == null) corners = ColumnClimate.corners(level.getLevel(), cp.getMinBlockX(), cp.getMinBlockZ());
                if (y >= ColumnClimate.blend(corners, dx, dz).snowLine(x, z, level.getSeaLevel())) continue;
                level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                BlockState under = level.getBlockState(at.set(x, y - 1, z));
                if (under.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY)) {
                    level.setBlock(at, under.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY, false), FLAGS);
                }
                THAWED.increment();
            }
        }
    }

    /** Ground snow may lie on: rock, soil and gravel the world made, not water, ice, wood or anything built. */
    private static boolean natural(BlockState s) {
        if (EruptionHandler.isPlayerPlaced(s)) return false;
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE);
    }

    /** Columns over the snow line seen, how many took snow and how many were too steep, for a test to read. */
    public static String summary() {
        return String.format(java.util.Locale.ROOT, "snow: %d columns over the snow line, %d snowed, %d steep; %d layers kept off cliffs, %d taken off;"
                        + " glaciers: %d columns iced under snow, %d tongue columns; %d plantings kept off named summits",
                COLUMNS.sum(), SNOWED.sum(), STEEP.sum(), SteepSnow.bareCount(), CLEARED.sum(), ICED.sum(), TONGUES.sum(), BareSummits.keptOff());
    }
}
