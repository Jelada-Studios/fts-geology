// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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

    /** Whether the world running takes its snow line from the belts' climate, column by column (CLIMATE_SNOW). */
    public static boolean isClimateLine() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CLIMATE_SNOW)
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CLIMATE_BELTS);
    }

    public static void generate(WorldGenLevel level, ChunkPos cp) {
        if (!GeologyWorld.isOwn(level.getLevel())) return;
        clearCliffLayers(level, cp);
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) thawVolcanoes(level, cp);
        double h = TerrainContext.params().horizontal();
        int fixed = line();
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
        NamedMountain mountain = sharp ? NamedMountain.near(cp.getMiddleBlockX(), cp.getMiddleBlockZ()) : null;
        // From CLIMATE_SNOW on, where the mountains are belted, the line is the belts' own, the climate's: the snowfield
        // and a named mountain's own ground begin there, and under one height for the whole world a cold country's
        // snowfield lay under a thin layer for a hundred blocks and more under it.
        boolean climate = isClimateLine();
        if (climate) corners = ColumnClimate.corners(level.getLevel(), cp.getMinBlockX(), cp.getMinBlockZ());
        // From ALL_GLACIERS on, every high range of the relief world wet enough for it carries glaciers, not only the
        // three named mountains, and their tongues' lower reaches lie under the rubble they carry down.
        boolean glaciers = relief && climate && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.ALL_GLACIERS);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int g = top[dx][dz];
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                ColumnClimate.At here = climate ? ColumnClimate.blend(corners, dx, dz) : null;
                int line = climate ? here.snowLine(x, z, level.getSeaLevel()) : fixed;
                if (g < line - TONGUE) continue;
                boolean named = mountain != null && mountain.share(x, z) >= GLACIER_FROM;
                boolean iced = named || glaciers && wetEnough(here);
                if (g < line) {
                    if (iced) tongue(level, at, x, z, g, around(level, top, dx, dz, x, z, true), glaciers ? line : Integer.MIN_VALUE);
                    continue;
                }
                BlockState ground = level.getBlockState(at.set(x, g, z));
                if (!natural(ground)) continue;
                // A channel's climate river is read as the preset's (CLIMATE_RIVERS): its banks keep the look they have without it.
                if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.coldOf(level, level.getBiome(at.set(x, g + 1, z))).value().coldEnoughToSnow(at)) continue;
                // A volcano's country keeps the belts' snow line (relief world, see thawVolcanoes).
                if (relief && level.getBiome(at).is(VOLCANIC)) {
                    if (corners == null) corners = ColumnClimate.corners(level.getLevel(), cp.getMinBlockX(), cp.getMinBlockZ());
                    if (g + 1 < volcanoLine(ColumnClimate.blend(corners, dx, dz), x, z, level.getSeaLevel())) continue;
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
                // Any other range's ice lies in its hollows, the cirques and the valley heads its glaciers fill.
                int bowl = iced && !named ? hollow(level, x, z) : 0;
                if (iced && (named || bowl >= GLACIER_BOWL)) {
                    // The snow on a named mountain's gentle ground is a glacier's: ice under it, thicker in a hollow.
                    int ice = Math.max(2, Math.min(6, 2 + (named ? hollow(level, x, z) : bowl) / 2));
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
    private static void tongue(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int g, int[] n, int line) {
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
        for (int[] o : SPREAD) floor += hollowAt(level, x >> 4, z >> 4, x + o[0], z + o[1], VALLEY);
        floor /= SPREAD.length;
        boolean rubbled = line != Integer.MIN_VALUE;
        if (floor < VALLEY_DEEP) {
            // Just outside the ice, on the valley's floor, the rubble it pushed to its sides: the lateral moraines.
            if (rubbled && floor >= VALLEY_DEEP - MORAINE) {
                clearPlants(level, at, x, g, z);
                level.setBlock(at.set(x, g, z), rubble(level, at, x, g, z), FLAGS);
                MORAINES.increment();
            }
            return;
        }
        int hollow = (int) floor;
        // What grew on the ground is gone with it; a layer of snow stays on the ice.
        clearPlants(level, at, x, g, z);
        int ice = Math.max(2, Math.min(5, hollow / 3));
        // Lower down the tongue carries more of what fell on it from the faces over it, until near its snout it is a
        // field of grey rubble with the ice under it (Khumbu, Baltoro, the Zmutt glacier under the Matterhorn).
        double low = rubbled ? (line - g) / (double) TONGUE : 0.0;
        double cover = Math.min(1.0, Math.max(0.0, (low - DEBRIS_FROM) / (1.0 - DEBRIS_FROM)));
        boolean covered = cover > 0.0 && 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 4111, z - 2213, DEBRIS_GRAIN) < 0.25 + 0.75 * cover;
        BlockState debris = covered ? rubble(level, at, x, g, z) : null;
        for (int k = 0; k < ice; k++) {
            BlockState s = level.getBlockState(at.set(x, g - k, z));
            if (!natural(s)) break;
            BlockState put = k == 0 && debris != null ? debris
                    : k == 0 || hollow < 2 * VALLEY_DEEP ? Blocks.PACKED_ICE.defaultBlockState() : Blocks.BLUE_ICE.defaultBlockState();
            level.setBlock(at, put, FLAGS);
        }
        TONGUES.increment();
        if (debris != null) DEBRIS.increment();
    }

    /** The plant over a column's ground taken off, as the ice or the rubble comes over it. */
    private static void clearPlants(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int g, int z) {
        BlockState above = level.getBlockState(at.set(x, g + 1, z));
        if (!above.isAir() && !above.is(Blocks.SNOW) && above.canBeReplaced() && above.getFluidState().isEmpty()) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }

    /**
     * A glacier's rubble at a column: gravel and broken stone with blocks of the range's own rock in it, in patches a few
     * blocks across, the rock read off the ground a few blocks down.
     */
    private static BlockState rubble(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int g, int z) {
        double n = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x - 733, z + 1291, RUBBLE_GRAIN);
        if (n < 0.45) return Blocks.GRAVEL.defaultBlockState();
        if (n < 0.65) return Blocks.COBBLESTONE.defaultBlockState();
        if (n < 0.75) return Blocks.ANDESITE.defaultBlockState();
        BlockState rock = level.getBlockState(at.set(x, g - 4, z));
        return rock.is(BlockTags.BASE_STONE_OVERWORLD) && !EruptionHandler.isPlayerPlaced(rock) ? rock : Blocks.GRAVEL.defaultBlockState();
    }

    /** How far down a tongue, as a share of its reach under the line, rubble starts to lie on it, and its patches. */
    private static final double DEBRIS_FROM = 0.3, DEBRIS_GRAIN = 6.0, RUBBLE_GRAIN = 3.0;
    /** How far under a tongue's own floor its moraines lie, in blocks of the valley's depth. */
    private static final double MORAINE = 2.0;
    /** The climate's humidity a range has to have for glaciers, and how deep a hollow has to be for its snow to be ice. */
    private static final double GLACIER_WET = -0.25;
    private static final int GLACIER_BOWL = 2;

    /** Whether a column's climate is wet enough for the snow over its snow line to feed glaciers (ALL_GLACIERS). */
    public static boolean wetEnough(ColumnClimate.At climate) {
        return climate.humidity() >= GLACIER_WET;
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
        // From EDGE_FREE on, both off the terrain itself: the next chunk's height map said what it said in the state
        // that chunk was in, and edge rows came out lines of bare rock through the snow (EdgeHeights).
        if (EdgeHeights.free()) return EdgeHeights.top(x + ox, z + oz) - EdgeHeights.top(x, z);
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
        return Math.max(0, (int) Math.round(hollowAt(level, x >> 4, z >> 4, x, z, r)));
    }

    /** How much lower a column's ground stands than the ring {@code r} blocks round it, in blocks, unrounded. */
    private static double hollowAt(WorldGenLevel level, int cx, int cz, int x, int z, int r) {
        int own = EdgeHeights.wg(level, cx, cz, x, z);
        int d = Math.round(r * 0.7071f), sum = 0;
        int[][] ring = {{r, 0}, {-r, 0}, {0, r}, {0, -r}, {d, d}, {-d, d}, {d, -d}, {-d, -d}};
        for (int[] o : ring) sum += EdgeHeights.wg(level, cx, cz, x + o[0], z + o[1]);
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

    /** From what share of its height a named mountain's ground carries its glaciers. */
    private static final double GLACIER_FROM = 0.12;

    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> VOLCANIC =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BIOME,
                    new net.minecraft.resources.ResourceLocation("fts_geology", "volcanic_highland"));
    private static final LongAdder THAWED = new LongAdder(), CLEARED = new LongAdder(), ICED = new LongAdder(), TONGUES = new LongAdder(),
            DEBRIS = new LongAdder(), MORAINES = new LongAdder();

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
     * The height the snow of a volcano's country begins at over a column, for the chunks and the far view alike: the
     * belts' snow line, and since SNOW_BELTS frayed from block to block. The line itself wavers over tens of blocks only.
     * On the ranges the belts' own ground breaks it up; an even cone's snow ended on it in one ruled edge.
     */
    public static int volcanoLine(ColumnClimate.At climate, int x, int z, int sea) {
        int line = climate.snowLine(x, z, sea);
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SNOW_BELTS) ? line + fray(x, z) : line;
    }

    /** How far the snow's edge on a volcano lies over or under its line at a column, blocks: tongues, and single columns off them. */
    static int fray(int x, int z) {
        return (int) Math.round(9.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 1613, z - 907, 9.0)
                + 5.0 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x - 409, z + 2221, 3.0));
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
        // The game's blurred question reaches over the chunk's edge, where the volcano's biomes may not be painted yet:
        // from EDGE_THAW on the chunk's own painted cell counts as well.
        boolean own = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.EDGE_THAW);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                BlockState top = level.getBlockState(at.set(x, y, z));
                if (!top.is(Blocks.SNOW)) continue;
                if (!level.getBiome(at).is(VOLCANIC)
                        && !(own && paintedBare(level, at))) continue;
                if (corners == null) corners = ColumnClimate.corners(level.getLevel(), cp.getMinBlockX(), cp.getMinBlockZ());
                if (y >= volcanoLine(ColumnClimate.blend(corners, dx, dz), x, z, level.getSeaLevel())) continue;
                level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                BlockState under = level.getBlockState(at.set(x, y - 1, z));
                if (under.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY)) {
                    level.setBlock(at, under.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY, false), FLAGS);
                }
                THAWED.increment();
            }
        }
    }

    /**
     * Whether a snowed-over column's own cell carries a biome a volcano painted there (VolcanoGround) that is bare of
     * snow under its line, the snow having come of a cell beside it that is not painted. A border between two of the
     * world's own biomes, neither of them painted, keeps its snow.
     */
    private static boolean paintedBare(WorldGenLevel level, BlockPos at) {
        int qx = at.getX() >> 2, qy = at.getY() >> 2, qz = at.getZ() >> 2;
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> cell = level.getNoiseBiome(qx, qy, qz);
        if (cell.is(VOLCANIC)) return true;
        if (level.getBiome(at) == cell || cell.value().coldEnoughToSnow(at)) return false;
        var chunks = level.getLevel().getChunkSource();
        return chunks.getGenerator().getBiomeSource().getNoiseBiome(qx, qy, qz, chunks.randomState().sampler()) != cell;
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
                        + " glaciers: %d columns iced under snow, %d tongue columns (%d under rubble), %d moraine columns; %d plantings kept off named summits;"
                        + " %d places kept free of hot ground on named mountains",
                COLUMNS.sum(), SNOWED.sum(), STEEP.sum(), SteepSnow.bareCount(), CLEARED.sum(), ICED.sum(), TONGUES.sum(), DEBRIS.sum(), MORAINES.sum(),
                BareSummits.keptOff(), NamedMountain.keptOff());
    }
}
