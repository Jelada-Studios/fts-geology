// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.block.SlabPlants;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.RiverWater;
import com.jeladastudios.ftsgeology.worldgen.RiftSteps;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.GenerationStep;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Half steps on the relief world's slopes (round 367, {@link WorldgenRevision#SURFACE_SLABS}). The relief ground is
 * worked out to a fraction of a block, but laid in whole blocks: a slope came out a staircase of one-block steps, each
 * a jump to climb. The half step goes where the ground's own fraction says it lies (round 391): a column whose ground
 * is in the upper half of its top block gets a bottom slab of its own surface on top, in the air block over it, so a
 * slope rising evenly comes out evenly, a band of whole blocks and a band of half steps to every block it climbs, and
 * every step is half a block. Only on a slope gentle enough for that to help, under a block a column
 * ({@link #STEEP}): a steeper face climbs a block or more from each column to the next and keeps its whole steps (the
 * steps laid there one column in two, read off the one-block steps alone, came out a block, a half, then two blocks).
 * On ground nearly flat ({@link #GENTLE}) the band would be a sheet of slabs over a field: there only the lower side
 * of a one-block step takes one, as before. Snow lying on such a slope is made as deep as the same fraction, in the
 * game's eighths of a block ({@link #snowLayers}), so a snowfield climbs in eighths and not in a half and a whole
 * block and then six flat.
 *
 * <p>What the slab is: the rock's own slab where it has one (the game's stone, cobblestone, andesite, diorite, granite,
 * sandstone, the deepslate's cobbled slab, the mod's rocks), the sand slab over sand, the grass slab over grass and
 * dirt; where snow lies on the step, the snow is made half a block deep. Basalt, smooth basalt and blackstone are a
 * lava field's own flow fronts and are left stepped, as the rift's steps leave them (RiftSteps), but for the flanks of the
 * large cones and shields (OWNER_420, {@link #flankSteps}), which take half steps by the mountain's own height. Gravel, mud,
 * ice and the rest have no slab here and stay as they are; terracotta has since VOLCANO_SKIRTS ({@link #clayed}).</p>
 *
 * <p>Where and when: in the top layer step (GeologySurfaceFeature), after the trees, the plants, the structures, the
 * river water and the snow are in, so a column with a tree's trunk, a bush, a sapling, a structure's block or a drift
 * on it is seen and left as it is (a flower, grass or a fern on a grass step is lifted onto it, see SlabPlants; grass
 * and ferns with no room over them give way to the step), and none goes by water: nothing is left
 * floating, and the forests keep every tree (laid in the fill, before them, the slabs took a tenth of a forest's trees
 * and two fifths on a steep wooded slope, none of which grows on a slab). Every height, the column's own and its four neighbours', comes from the terrain's function
 * ({@link #ground}), the one every chunk was filled from, never out of another chunk's blocks: under C2ME-Forge the
 * neighbour may be half built. By the buildings and streets of a structure on the surface (a village, a temple, an
 * outpost) there are none ({@link BuiltColumns}); in worlds made before STRUCTURE_STEPS there are none in any chunk one
 * reaches into. The structures that keep under ground (mineshafts, strongholds, ancient cities, buried treasure, trail ruins)
 * do not stop it. Only the overworld of the mod's own world type, and not with TerraFirmaCraft (as RiftSteps). The
 * slabs go into the chunk's own height maps, as any block laid in that step does.</p>
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = com.jeladastudios.ftsgeology.GeysersMod.MODID)
public final class SurfaceSlabs {

    private SurfaceSlabs() {}

    private static final LongAdder CHUNKS = new LongAdder(), LAID = new LongAdder(), SNOW = new LongAdder(),
            SHORED = new LongAdder(), SKIPPED = new LongAdder(), BUILT = new LongAdder(), NANOS = new LongAdder(), CLEARED = new LongAdder(), LIFTED = new LongAdder();

    /**
     * The slope, in blocks a column, at and over which no half step is laid and snow is left as it lies: there every
     * column already climbs a block or more from the next.
     */
    static final double STEEP = 1.0;

    /**
     * The slope under which a column takes a half step only as the lower side of a one-block step: on ground this flat
     * the upper half of a block's height can cover a whole field.
     */
    static final double GENTLE = 1.0 / 24.0;

    private static volatile Map<Block, BlockState> steps, flankSteps, forestSteps, allForestSteps;

    /** Whether the world being generated lays the half steps (relief world, from SURFACE_SLABS on). */
    public static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.SURFACE_SLABS);
    }

    /** Whether the world being generated has half steps out of its still waters too ({@link ShoreSteps}). */
    public static boolean shores() {
        return ShoreSteps.on() && on();
    }

    /**
     * Whether a column whose ground's top block is at {@code t} is the lower side of a one-block step: one of its four
     * neighbours' ground exactly one block higher. A neighbour two or more higher does not count (that is a scarp), nor
     * stop it if another neighbour makes a step.
     */
    public static boolean lowerStep(int t, int north, int east, int south, int west) {
        int up = t + 1;
        return north == up || east == up || south == up || west == up;
    }

    /**
     * How steep the ground is at a column, in blocks a column, from its four neighbours' ground as the terrain's
     * function has it (to a fraction of a block): the central difference along each axis, put together.
     */
    static double slope(double north, double east, double south, double west) {
        double gx = (east - west) * 0.5, gz = (south - north) * 0.5;
        return Math.sqrt(gx * gx + gz * gz);
    }

    /**
     * Whether a column whose ground the terrain's function puts at {@code h} takes a half step: its ground in the upper
     * half of its top block, on a slope under {@link #STEEP}; on ground flatter than {@link #GENTLE}, only as the lower
     * side of a one-block step ({@link #lowerStep}). The neighbours' ground is the function's too.
     */
    public static boolean halfStep(double h, double north, double east, double south, double west) {
        int t = (int) Math.floor(h);
        if (h - t < 0.5) return false;
        double slope = slope(north, east, south, west);
        if (!(slope < STEEP)) return false;
        if (slope >= GENTLE) return true;
        return lowerStep(t, (int) Math.floor(north), (int) Math.floor(east), (int) Math.floor(south), (int) Math.floor(west));
    }

    /**
     * How many of the game's eight layers of snow a column on a slope under {@link #STEEP} is given: one, and one more
     * for every eighth of a block its ground lies over its top block's foot, so the snow's top follows the ground's own
     * height to an eighth and a snowfield rises in eighths. Zero where the slope is steeper (the snow is left as it
     * lies).
     */
    static int snowLayers(double h, double north, double east, double south, double west) {
        if (!(slope(north, east, south, west) < STEEP)) return 0;
        double f = h - Math.floor(h);
        return Math.min(8, 1 + (int) (f * 8.0));
    }

    /** The slab laid on each surface block that has one; snow and grass under snow are handled on their own. */
    public static Map<Block, BlockState> steps() {
        Map<Block, BlockState> m = steps;
        if (m != null) return m;
        m = new HashMap<>();
        for (Map.Entry<Block, Block> e : RiftSteps.rockSlabs().entrySet()) {
            Block rock = e.getKey();
            // A lava field's flow fronts stay stepped (as RiftSteps leaves them in the relief world).
            if (rock == Blocks.BASALT || rock == Blocks.SMOOTH_BASALT || rock == Blocks.BLACKSTONE) continue;
            m.put(rock, bottom(e.getValue()));
        }
        m.put(Blocks.MOSSY_COBBLESTONE, bottom(Blocks.MOSSY_COBBLESTONE_SLAB));
        m.put(Blocks.SAND, bottom(ModBlocks.SAND_SLAB.get()));
        m.put(Blocks.RED_SAND, bottom(ModBlocks.RED_SAND_SLAB.get()));
        m.put(ModBlocks.WELDED_TUFF.get(), bottom(ModBlocks.WELDED_TUFF_SLAB.get()));
        BlockState grass = bottom(ModBlocks.GRASS_SLAB.get());
        m.put(Blocks.GRASS_BLOCK, grass);
        m.put(Blocks.DIRT, grass);
        steps = m;
        return m;
    }

    /**
     * The slabs laid on the flanks of the large cones and shields (OWNER_420): every one the slopes have, and those of the
     * flanks' own rock: tuff, the dark lavas in blackstone, coarse dirt, and grass over podzol, which lies in patches in
     * the flank's forest floor. Off the mountains these stay stepped as they were.
     */
    public static Map<Block, BlockState> flankSteps() {
        Map<Block, BlockState> m = flankSteps;
        if (m != null) return m;
        m = new HashMap<>(steps());
        m.put(Blocks.TUFF, bottom(ModBlocks.TUFF_SLAB.get()));
        BlockState dark = bottom(Blocks.BLACKSTONE_SLAB);
        m.put(Blocks.BASALT, dark);
        m.put(Blocks.SMOOTH_BASALT, dark);
        m.put(Blocks.BLACKSTONE, dark);
        m.put(Blocks.COARSE_DIRT, bottom(ModBlocks.COARSE_DIRT_SLAB.get()));
        m.put(Blocks.PODZOL, bottom(ModBlocks.GRASS_SLAB.get()));
        flankSteps = m;
        return m;
    }

    /**
     * The flanks' slabs in the world being generated: those of the woods' floor too where the woods climb a mountain
     * (SMOOTH_FLANKS), as {@link #forestSteps} has them off it. Moss on a wet flank was a hole in its half steps.
     */
    public static Map<Block, BlockState> flankStepsHere() {
        return WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS) && WorldgenRevision.has(WorldgenRevision.FOREST_FLOOR)
                ? allSteps() : clayed(flankSteps());
    }

    /**
     * The slabs laid off the volcanoes where the woods have a floor (FOREST_FLOOR): the slopes' own, coarse dirt over the
     * litter, and grass over a patch of moss. Without them every patch was a hole in the half steps of its slope.
     */
    public static Map<Block, BlockState> forestSteps() {
        Map<Block, BlockState> m = forestSteps;
        if (m == null) forestSteps = m = withFloor(steps());
        return m;
    }

    private static Map<Block, BlockState> withFloor(Map<Block, BlockState> own) {
        Map<Block, BlockState> m = new HashMap<>(own);
        BlockState earth = bottom(ModBlocks.COARSE_DIRT_SLAB.get());
        for (Block b : new Block[] {Blocks.PODZOL, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT}) m.putIfAbsent(b, earth);
        m.put(Blocks.MOSS_BLOCK, bottom(ModBlocks.GRASS_SLAB.get()));
        return m;
    }

    /**
     * A table of slabs with the clays' own in it, in worlds made since VOLCANO_SKIRTS: the badlands' banded slopes, and the
     * skirts of the volcanoes standing in them, climb in half steps too. The table itself in older worlds.
     */
    private static Map<Block, BlockState> clayed(Map<Block, BlockState> own) {
        if (!WorldgenRevision.has(WorldgenRevision.VOLCANO_SKIRTS)) return own;
        List<Clayed> known = clayed;
        for (Clayed k : known) if (k.own == own) return k.with;
        Map<Block, BlockState> m = new HashMap<>(own);
        ModBlocks.TERRACOTTA_SLABS.forEach((clay, slab) -> m.put(clay, bottom(slab.get())));
        List<Clayed> next = new ArrayList<>(known);
        next.add(new Clayed(own, m));
        clayed = next;
        return m;
    }

    private record Clayed(Map<Block, BlockState> own, Map<Block, BlockState> with) {}

    private static volatile List<Clayed> clayed = List.of();

    /** The slabs laid off the volcanoes in the world being generated, with or without the {@code floor} of its woods. */
    public static Map<Block, BlockState> stepsHere(boolean floor) {
        return clayed(floor ? forestSteps() : steps());
    }

    /**
     * The flanks' slabs with coarse dirt over the needles there too (CLIMATE_RIFTS), as the woods off the mountains have it.
     * A step of grass over every patch of podzol ran round a volcano's foot in green rings one block wide, each contour of
     * the slope drawn on the brown floor.
     */
    private static Map<Block, BlockState> litterSteps(Map<Block, BlockState> own) {
        Map<Block, BlockState> m = litterSteps;
        if (m == null) {
            m = new HashMap<>(own);
            m.put(Blocks.PODZOL, bottom(ModBlocks.COARSE_DIRT_SLAB.get()));
            litterSteps = m;
        }
        return m;
    }

    private static volatile Map<Block, BlockState> litterSteps;

    /** The slabs that may lie in the running world: with the flanks' own where its volcanoes have half steps. */
    static Map<Block, BlockState> allSteps() {
        if (WorldgenRevision.has(WorldgenRevision.FOREST_FLOOR)) {
            Map<Block, BlockState> m = allForestSteps;
            if (m == null) allForestSteps = m = withFloor(flankSteps());
            return clayed(WorldgenRevision.has(WorldgenRevision.CLIMATE_RIFTS) ? litterSteps(m) : m);
        }
        return clayed(WorldgenRevision.has(WorldgenRevision.OWNER_420) ? flankSteps() : steps());
    }

    /**
     * Whether snow lying on a slope over this ground is made deeper ({@link #snowLayers}): snow, grass under snow, every
     * surface that takes a slab of its own, and gravel, the cold skirts' (VOLCANO_SKIRTS). The same test tells a deepened snow for a step afterwards ({@link #isStep}),
     * so what the steps laid is what the water and the quakes know for one.
     */
    static boolean snowGround(BlockState ground) {
        return snowGround(ground, allSteps());
    }

    private static boolean snowGround(BlockState ground, Map<Block, BlockState> steps) {
        return ground.is(Blocks.SNOW_BLOCK) || ground.is(Blocks.GRASS_BLOCK) || steps.containsKey(ground.getBlock())
                || ground.is(Blocks.GRAVEL) && WorldgenRevision.has(WorldgenRevision.VOLCANO_SKIRTS);
    }

    private static BlockState bottom(Block slab) {
        return slab.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    }

    /**
     * Whether a block is one of these steps (or a rift's): a bottom slab of the very surface it lies on, or snow two
     * layers deep or more on ground the steps deepen snow on ({@link #snowGround}), in a world that has the steps. The
     * quakes take it for ground, not for a build.
     */
    public static boolean isStep(BlockState s, BlockState below) {
        if (s.getBlock() instanceof SnowLayerBlock) {
            return s.getValue(SnowLayerBlock.LAYERS) >= 2 && snowGround(below) && on();
        }
        if (!(s.getBlock() instanceof SlabBlock) || s.getValue(SlabBlock.TYPE) != SlabType.BOTTOM) return false;
        BlockState slab = allSteps().get(below.getBlock());
        if (slab != null && slab.getBlock() == s.getBlock()) return true;
        // One laid on a spring's crust or its mats (LiftedSteps).
        if (LiftedSteps.isStep(s, below)) return true;
        // A grass step scorched by lava, or one its grass died off: its earth slab on the earth it was laid on.
        return earthSlab(s) && below.is(net.minecraft.tags.BlockTags.DIRT);
    }

    /**
     * The half step that comes out from under ash that took its place, over the block it lies on: bare earth where it was
     * grass, coarse earth where it was scorched, else the slab of that very ground. Air where there was none, or where the
     * ground under it is no longer what it was.
     */
    public static BlockState uncovered(com.jeladastudios.ftsgeology.block.AshStep step, BlockState below) {
        BlockState none = Blocks.AIR.defaultBlockState();
        if (step == com.jeladastudios.ftsgeology.block.AshStep.NONE) return none;
        BlockState own = allSteps().get(below.getBlock());
        if (step == com.jeladastudios.ftsgeology.block.AshStep.ROCK) {
            if (own == null) own = LiftedSteps.slabs().get(below.getBlock());
            return own != null ? own : none;
        }
        if (!below.is(net.minecraft.tags.BlockTags.DIRT)) return none;
        return bottom(step == com.jeladastudios.ftsgeology.block.AshStep.SCORCHED ? ModBlocks.COARSE_DIRT_SLAB.get()
                : ModBlocks.DIRT_SLAB.get());
    }

    /** The slabs a grass step turns to: coarse dirt where lava scorched it, dirt where its grass died or it loosened. */
    private static boolean earthSlab(BlockState s) {
        return s.is(ModBlocks.DIRT_SLAB.get()) || s.is(ModBlocks.COARSE_DIRT_SLAB.get());
    }

    /**
     * The ground's top block at a column as the relief fill laid it: the terrain's own function, the same the fill
     * built every chunk from, read the same way whichever thread asks.
     */
    public static int ground(int x, int z) {
        return (int) Math.floor(level(x, z));
    }

    /**
     * The ground's height at a column to a fraction of a block, a dune over it with it, as the fill lays it: its top
     * block is the floor of it ({@link #ground}). Left without the dune, the steps were sought under the sand, and a
     * dune climbed in whole blocks.
     */
    static double level(int x, int z) {
        double g = com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity.cut(x, z, ReliefGround.groundAt(x, z));
        return g + Dunes.over(x, z, g);
    }

    /**
     * Lays the half steps in a chunk being decorated, in the top layer step: after its trees, plants, structures and
     * snow. Reads and writes the chunk alone; every height, its own columns' and its neighbours', comes off the
     * terrain's function ({@link #ground}).
     */
    public static void lay(net.minecraft.world.level.WorldGenLevel level, net.minecraft.world.level.ChunkPos cp) {
        if (!Relief.active() || !on()) return;
        // Not in another dimension that borrows the overworld's biomes, nor with TerraFirmaCraft (as RiftSteps).
        if (TfcCompat.active() || !GeologyWorld.isOwn(level.getLevel())) return;
        long t0 = System.nanoTime();
        CHUNKS.increment();
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        // Where a structure stands: its own columns are left out (STRUCTURE_STEPS), before that the whole chunk.
        boolean fitted = WorldgenRevision.has(WorldgenRevision.STRUCTURE_STEPS);
        BuiltColumns built = null;
        boolean stands = structureIn(chunk);
        List<net.minecraft.world.level.ChunkPos> noted = fitted ? noted(level, cp) : List.of();
        if (!noted.isEmpty()) built = builtColumns(level, cp, noted);
        if (built == null && (stands || !noted.isEmpty())) {
            SKIPPED.increment();
            NANOS.add(System.nanoTime() - t0);
            return;
        }
        if (built != null) BUILT.add(built.count());
        Map<Block, BlockState> steps = stepsHere(WorldgenRevision.has(WorldgenRevision.FOREST_FLOOR)), flanked = flankStepsHere();
        int minX = cp.getMinBlockX(), minZ = cp.getMinBlockZ();
        int minY = chunk.getMinBuildHeight(), maxY = chunk.getMaxBuildHeight() - 2;
        // The ground over the chunk and one column round it, index (dx + 1) * 18 + dz + 1: to a fraction of a block,
        // and its top block.
        double[] h = new double[18 * 18];
        int[] g = new int[18 * 18];
        // The large volcanoes' flanks standing on it (OWNER_420), by their own height: laid by the ground buried under
        // them, a cone climbed in whole blocks from its foot to its crater.
        var flanks = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.flanks(level.getLevel(), minX - 1, minZ - 1, minX + 16, minZ + 16);
        boolean[] flank = new boolean[18 * 18];
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) {
                boolean corner = (i == 0 || i == 17) && (j == 0 || j == 17);
                // With the banks and the cuts the structures' ground was made to fit them by, as the fill laid it.
                h[i * 18 + j] = corner ? Double.NaN : fitted ? StructureGround.laidLevel(minX + i - 1, minZ + j - 1)
                        : level(minX + i - 1, minZ + j - 1);
                if (flanks != null && !corner) {
                    double own = flanks.level(minX + i - 1, minZ + j - 1, h[i * 18 + j]);
                    flank[i * 18 + j] = own != h[i * 18 + j];
                    h[i * 18 + j] = own;
                }
                g[i * 18 + j] = corner || Double.isNaN(h[i * 18 + j]) ? Integer.MIN_VALUE : (int) Math.floor(h[i * 18 + j]);
            }
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        // The woods' litter, moss and ferns (FOREST_FLOOR), by the heights just worked out, under the steps.
        com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.Dressing floor = null;
        // Not in a chunk a structure reaches into, as before the steps came there.
        try {
            if (!stands) floor = com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.dress(level, chunk, h, g);
        } catch (RuntimeException e) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Forest floor failed for chunk {}: {}", cp, e.toString());
        }
        int laid = 0, snow = 0, cleared = 0, lifted = 0, shored = 0;
        int sea = level.getSeaLevel();
        byte[] shore = !ShoreSteps.on() ? null : ShoreSteps.plan(minX, minZ, (x, z) -> {
            int i = x - minX + 1, j = z - minZ + 1;
            if (i >= 0 && j >= 0 && i < 18 && j < 18 && !Double.isNaN(h[i * 18 + j])) return g[i * 18 + j];
            return (int) Math.floor(fitted ? StructureGround.laidLevel(x, z) : level(x, z));
        }, (x, z) -> ShoreSteps.water(x, z, sea));
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int c = (dx + 1) * 18 + dz + 1, t = g[c];
                if (t < minY || t > maxY || built != null && built.at(minX + dx, minZ + dz)) continue;
                byte by = shore == null || flank[c] ? ShoreSteps.NONE : shore[dx * 16 + dz];
                // A bank the water's fill built up: its own top.
                for (int k = 0; k < ShoreSteps.BUILT && by == ShoreSteps.ON
                        && chunk.getBlockState(at.set(minX + dx, t + 1, minZ + dz)).isSolidRender(chunk, at); k++) t++;
                if (by == ShoreSteps.CUT) {
                    if ((floor == null || !floor.under(dx, dz)) && shoreCut(chunk, at, steps, dx, dz, minX + dx, t, minZ + dz)) {
                        laid++;
                        shored++;
                    }
                    continue;
                }
                double hn = h[c - 1], he = h[c + 18], hs = h[c + 1], hw = h[c - 18];
                boolean half = by == ShoreSteps.ON || by != ShoreSteps.WHOLE && halfStep(h[c], hn, he, hs, hw);
                int layers = by == ShoreSteps.ON ? HALF_SNOW : by == ShoreSteps.WHOLE ? 1 : snowLayers(h[c], hn, he, hs, hw);
                if (built != null && layers >= 2) layers = Math.min(layers, built.layersAt(minX + dx, minZ + dz));
                if (!half && layers < 2) continue;
                // Never under a fallen log that bridges a dip.
                if (floor != null && floor.under(dx, dz)) continue;
                int x = minX + dx, z = minZ + dz;
                // Not by water: a step at the water's edge breaks the shore, and a rock's step in a stream's way, which
                // the water no longer washes off, held the stream back into a pond.
                if (by != ShoreSteps.ON && wetBeside(chunk, at, g, dx, dz, x, t, z, sea)) continue;
                BlockState ground = chunk.getBlockState(at.set(x, t, z));
                BlockState over = chunk.getBlockState(at.set(x, t + 1, z));
                // Snow lying on the slope (the game's or the drift's): made as deep as the ground's fraction, never
                // shallower than it lies.
                if (over.getBlock() instanceof SnowLayerBlock) {
                    if (over.getValue(SnowLayerBlock.LAYERS) >= layers || !snowGround(ground, flank[c] ? flanked : steps)) continue;
                    chunk.setBlockState(at.set(x, t + 1, z), over.setValue(SnowLayerBlock.LAYERS, layers), false);
                    snow++;
                    continue;
                }
                // A volcano's ash on the slope the same way (SMOOTH_FLANKS): left a layer or two thick whatever the ground
                // under it, every patch of it climbed in whole blocks between steps of half ones.
                if (over.is(ModBlocks.VOLCANIC_ASH.get()) && WorldgenRevision.has(WorldgenRevision.SMOOTH_FLANKS)) {
                    var deep = com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS;
                    if (over.getValue(deep) < layers && snowGround(ground, flank[c] ? flanked : steps)) {
                        chunk.setBlockState(at.set(x, t + 1, z), over.setValue(deep, layers), false);
                        snow++;
                    }
                    continue;
                }
                if (!half) continue;
                BlockState step = (flank[c] ? flanked : steps).get(ground.getBlock());
                if (step == null || by == ShoreSteps.ON && !ShoreSteps.soft(step)) continue;
                // A flower, grass or a fern on a grass step is lifted onto it, both halves of a tall one, and lives
                // there (SlabPlants: drawn half a block down, on the slab's top). Where there is no room over it, grass
                // or a fern gives way to the step; a flower, a bush, a sapling, a tree, a structure's block, a
                // feature's work is left as it is, and the column with it. A dead bush is lifted onto a sand step.
                if (SlabPlants.sandSlab(step) && cactusBeside(chunk, at, dx, dz, x, t, z)) continue;
                if (!over.isAir()) {
                    if (SlabPlants.takes(step, over.getBlock()) && liftPlant(chunk, at, x, t, z, over)) {
                        lifted++;
                        chunk.setBlockState(at.set(x, t + 1, z), step, false);
                        if (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.PODZOL)) {
                            chunk.setBlockState(at.set(x, t, z), Blocks.DIRT.defaultBlockState(), false);
                        }
                        laid++;
                        if (by == ShoreSteps.ON) shored++;
                        continue;
                    }
                    if (!grassy(over)) continue;
                    if (over.getBlock() instanceof DoublePlantBlock) {
                        if (over.getValue(DoublePlantBlock.HALF) != DoubleBlockHalf.LOWER) continue;
                        BlockState upper = chunk.getBlockState(at.set(x, t + 2, z));
                        if (upper.is(over.getBlock())) chunk.setBlockState(at, Blocks.AIR.defaultBlockState(), false);
                    }
                    cleared++;
                }
                // Sand over a hollow a lava lake or a cave left close under it falls in, and its step hung in the air: stone.
                if ((ground.is(Blocks.RED_SAND) || ground.is(Blocks.SAND)) && WorldgenRevision.has(WorldgenRevision.VOLCANO_SKIRTS)) {
                    holdSand(chunk, at, x, t, z);
                }
                chunk.setBlockState(at.set(x, t + 1, z), step, false);
                // Grass under a grass slab is dirt: the slab is its grass (the grass block's green fringe showed under
                // the slab's own, two layers of grass), and grass under a slab dies back to dirt in time anyway.
                if ((ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.PODZOL)) && step.is(ModBlocks.GRASS_SLAB.get())) {
                    chunk.setBlockState(at.set(x, t, z), Blocks.DIRT.defaultBlockState(), false);
                }
                laid++;
                if (by == ShoreSteps.ON) shored++;
            }
        }
        // What lies on the ground and the logs, once the steps are in: carpets of moss, mushrooms, dry twigs.
        if (floor != null) floor.strew(chunk);
        LAID.add(laid);
        SHORED.add(shored);
        SNOW.add(snow);
        CLEARED.add(cleared);
        LIFTED.add(lifted);
        NANOS.add(System.nanoTime() - t0);
    }

    /** The layers of snow that stand half a block high to one walking over them. */
    private static final int HALF_SNOW = 5;

    /**
     * The first land by still water that stands a block over it ({@link ShoreSteps#CUT}): its top block gives way to a slab
     * of its own, or to snow as deep where snow lies on it, and what grew on it stands on the slab. Nothing is done where
     * the block under it is not whole ground, which has to hold the water, or where a trunk, a bush or a build stands.
     */
    private static boolean shoreCut(ChunkAccess chunk, BlockPos.MutableBlockPos at, Map<Block, BlockState> steps, int dx, int dz,
                                    int x, int t, int z) {
        BlockState ground = chunk.getBlockState(at.set(x, t, z));
        BlockState step = steps.get(ground.getBlock());
        if (step == null || !ShoreSteps.soft(step)) return false;
        BlockState under = chunk.getBlockState(at.set(x, t - 1, z));
        if (!under.isSolidRender(chunk, at) || net.minecraft.world.level.block.FallingBlock.isFree(chunk.getBlockState(at.set(x, t - 2, z)))) return false;
        if (SlabPlants.sandSlab(step) && cactusBeside(chunk, at, dx, dz, x, t - 1, z)) return false;
        BlockState over = chunk.getBlockState(at.set(x, t + 1, z));
        if (over.getBlock() instanceof SnowLayerBlock) {
            chunk.setBlockState(at.set(x, t + 1, z), Blocks.AIR.defaultBlockState(), false);
            chunk.setBlockState(at.set(x, t, z), Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, HALF_SNOW), false);
            if (ground.is(Blocks.GRASS_BLOCK) && under.is(Blocks.DIRT)) chunk.setBlockState(at.set(x, t - 1, z), ground, false);
            return true;
        }
        if (!over.isAir() && !SlabPlants.takes(step, over.getBlock())) {
            if (!grassy(over)) return false;
            BlockState upper = chunk.getBlockState(at.set(x, t + 2, z));
            if (over.getBlock() instanceof DoublePlantBlock && upper.is(over.getBlock())) chunk.setBlockState(at, Blocks.AIR.defaultBlockState(), false);
            chunk.setBlockState(at.set(x, t + 1, z), Blocks.AIR.defaultBlockState(), false);
        }
        chunk.setBlockState(at.set(x, t, z), step, false);
        return true;
    }

    /** The ground the game's lakes are carved in, blocks from their corner, and how far up from it their hollow reaches. */
    private static final int LAKE_SIDE = 16, LAKE_TOP = 3;

    /**
     * The half steps over a lake just laid (VOLCANO_SKIRTS). A lake runs out of its own chunk, and where the chunk beside it
     * was finished first its steps were there already: the lake took the ground from under them, or the sand under them
     * fell into it, and they hung in the air. A step on nothing goes, with the plant on it; sand under one is held up.
     */
    public static void overLake(net.minecraft.world.level.WorldGenLevel level, BlockPos corner) {
        if (!Relief.active() || !on() || !WorldgenRevision.has(WorldgenRevision.VOLCANO_SKIRTS) || TfcCompat.active()
                || !GeologyWorld.isOwn(level.getLevel())) return;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int lowest = corner.getY() - LAKE_TOP, highest = corner.getY() + LAKE_TOP + SAND_DEEPEST;
        for (int x = corner.getX(); x < corner.getX() + LAKE_SIDE; x++) {
            for (int z = corner.getZ(); z < corner.getZ() + LAKE_SIDE; z++) {
                // Most lakes lie far under the ground.
                if (level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, x, z) > highest + 40) continue;
                for (int y = lowest; y <= highest; y++) {
                    BlockState s = level.getBlockState(at.set(x, y, z));
                    if (!(s.getBlock() instanceof SlabBlock) || s.getValue(SlabBlock.TYPE) != SlabType.BOTTOM || !laid(s)) continue;
                    ChunkAccess chunk = level.getChunk(at);
                    BlockState under = chunk.getBlockState(at.set(x, y - 1, z));
                    if (under.is(Blocks.RED_SAND) || under.is(Blocks.SAND)) holdSand(chunk, at, x, y - 1, z);
                    else if (net.minecraft.world.level.block.FallingBlock.isFree(under)) {
                        for (int up = 2; up >= 0; up--) {
                            BlockState on = chunk.getBlockState(at.set(x, y + up, z));
                            if (up == 0 || SlabPlants.rides(on.getBlock())) chunk.setBlockState(at, Blocks.AIR.defaultBlockState(), false);
                        }
                    }
                    break;
                }
            }
        }
    }

    /** Whether a slab is of a kind the steps are laid of. */
    private static boolean laid(BlockState slab) {
        for (BlockState s : allSteps().values()) if (s.is(slab.getBlock())) return true;
        return false;
    }

    /** How many blocks of sand under a step are followed down to what they lie on. */
    private static final int SAND_DEEPEST = 12;

    /**
     * Turns the lowest block of the sand at a column's top to sandstone where nothing holds it up: the whole of it falls,
     * however deep it lies, as soon as the lava or the air under it is touched, and leaves the step on it in the air.
     */
    private static void holdSand(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int t, int z) {
        BlockState low = chunk.getBlockState(at.set(x, t, z));
        for (int y = t; y > t - SAND_DEEPEST && y > chunk.getMinBuildHeight(); y--) {
            BlockState under = chunk.getBlockState(at.set(x, y - 1, z));
            if (under.is(Blocks.RED_SAND) || under.is(Blocks.SAND)) {
                low = under;
                continue;
            }
            if (net.minecraft.world.level.block.FallingBlock.isFree(under)) {
                chunk.setBlockState(at.set(x, y, z), (low.is(Blocks.RED_SAND) ? Blocks.RED_SANDSTONE : Blocks.SANDSTONE).defaultBlockState(), false);
            }
            return;
        }
    }

    /**
     * Whether a cactus stands beside a column at the height its step would have, in the chunk itself: a slab counts as
     * solid, and a cactus with anything solid beside it breaks at the next change near it.
     */
    private static boolean cactusBeside(ChunkAccess chunk, BlockPos.MutableBlockPos at, int dx, int dz, int x, int t, int z) {
        for (int k = 0; k < 4; k++) {
            int ox = k == 0 ? 1 : k == 1 ? -1 : 0, oz = k == 2 ? 1 : k == 3 ? -1 : 0;
            if (dx + ox < 0 || dx + ox > 15 || dz + oz < 0 || dz + oz > 15) continue;
            if (chunk.getBlockState(at.set(x + ox, t + 1, z + oz)).is(Blocks.CACTUS)) return true;
        }
        return false;
    }

    /**
     * Lifts the plant at {@code t + 1} a block, onto the step about to be laid under it: a flower, grass or a fern, a
     * dead bush on sand ({@link SlabPlants#takes}), a tall one with both halves. Only into air, and a tall one only when
     * its upper half is there; otherwise nothing is moved and the answer is no.
     */
    private static boolean liftPlant(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int t, int z,
                                     BlockState over) {
        if (!SlabPlants.rides(over.getBlock())) return false;
        int top = chunk.getMaxBuildHeight() - 1;
        if (over.getBlock() instanceof DoublePlantBlock) {
            if (over.getValue(DoublePlantBlock.HALF) != DoubleBlockHalf.LOWER || t + 3 > top) return false;
            BlockState upper = chunk.getBlockState(at.set(x, t + 2, z));
            if (!upper.is(over.getBlock()) || !chunk.getBlockState(at.set(x, t + 3, z)).isAir()) return false;
            chunk.setBlockState(at.set(x, t + 3, z), upper, false);
            chunk.setBlockState(at.set(x, t + 2, z), over, false);
            return true;
        }
        if (t + 2 > top || !chunk.getBlockState(at.set(x, t + 2, z)).isAir()) return false;
        chunk.setBlockState(at.set(x, t + 2, z), over, false);
        return true;
    }

    /** The plants a step is laid over, taking their place: grass and ferns, short and tall. */
    static boolean grassy(BlockState s) {
        return s.is(Blocks.GRASS) || s.is(Blocks.FERN) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.LARGE_FERN);
    }

    /**
     * Whether water or lava stands in one of the column's four neighbours. Inside the chunk the blocks are read, the
     * neighbour's own water (over its ground) and any beside the column at its ground and the block over it, so a
     * spring's source laid by then counts. Over the chunk's edge nothing is read: the neighbour's water is worked out
     * as the fill and the rivers lay it, the sea's over ground under its level, a rift crack's, and a river's or a
     * lake's off the river network ({@link RiverWater#holdsWater}).
     */
    private static boolean wetBeside(ChunkAccess chunk, BlockPos.MutableBlockPos at, int[] g, int dx, int dz, int x,
                                     int t, int z, int sea) {
        int minY = chunk.getMinBuildHeight();
        for (int k = 0; k < 4; k++) {
            int ox = k == 0 ? 1 : k == 1 ? -1 : 0, oz = k == 2 ? 1 : k == 3 ? -1 : 0;
            int nx = dx + ox, nz = dz + oz, n = g[(nx + 1) * 18 + nz + 1];
            if (nx < 0 || nx > 15 || nz < 0 || nz > 15) {
                if (wetOver(x + ox, z + oz, n, sea)) return true;
                continue;
            }
            if (!chunk.getFluidState(at.set(x + ox, t + 1, z + oz)).isEmpty()) return true;
            if (!chunk.getFluidState(at.set(x + ox, t, z + oz)).isEmpty()) return true;
            if (n + 1 >= minY && n + 1 != t && n + 1 != t + 1
                    && !chunk.getFluidState(at.set(x + ox, n + 1, z + oz)).isEmpty()) return true;
        }
        return false;
    }

    /**
     * Whether a column whose ground's top block is {@code g} holds water over it as the generator lays it, read off
     * the terrain's functions alone: the sea over ground under its level, the water in a rift's crack (as
     * {@link ReliefChunkGenerator#surfaceWg}), and a river's or a lake's.
     */
    public static boolean wetOver(int x, int z, int g, int sea) {
        if (g < ReliefGround.SEA - 1) return true;
        if (ReliefGround.tileAt(x, z).rift()) {
            ReliefGround.Fissure f = ReliefGround.fissureAt(x, z);
            int w = f == null ? Integer.MIN_VALUE
                    : WorldgenRevision.has(WorldgenRevision.FISSURE_LEVELS)
                    ? ReliefGround.fissureWaterTop(x, z, g) : f.pool() > 0 ? g + f.pool() : Integer.MIN_VALUE;
            if (w > g) return true;
        }
        return RiverWater.holdsWater(x, z, sea);
    }

    /**
     * Whether a structure on the surface reaches into the chunk. The ones that keep under ground do not count: an
     * ancient city's or a stronghold's box covers many chunks of mountain over it, and counted, they left square
     * patches of slope without a step or a stone of scree. Known in the fill: a chunk's structure references are made
     * before its ground is.
     */
    public static boolean structureIn(ChunkAccess chunk) {
        for (var s : chunk.getAllReferences().entrySet()) {
            if (s.getValue().isEmpty()) continue;
            if (onSurface(s.getKey().step())) return true;
        }
        return false;
    }

    /**
     * The chunks a structure on the surface is noted in, of a chunk being made and the eight round it. The notes are
     * read, never a block: they are all made before any of the nine has its ground.
     */
    private static List<net.minecraft.world.level.ChunkPos> noted(net.minecraft.world.level.WorldGenLevel level, net.minecraft.world.level.ChunkPos cp) {
        List<net.minecraft.world.level.ChunkPos> at = new ArrayList<>(0);
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                ChunkAccess c = level.getChunk(cp.x + ox, cp.z + oz, net.minecraft.world.level.chunk.ChunkStatus.STRUCTURE_REFERENCES, false);
                if (c != null && structureIn(c)) at.add(c.getPos());
            }
        }
        return at;
    }

    /** The columns the structures noted in {@code from} have in a chunk; null where they cannot be asked about. */
    private static BuiltColumns builtColumns(net.minecraft.world.level.WorldGenLevel level, net.minecraft.world.level.ChunkPos cp,
                                             List<net.minecraft.world.level.ChunkPos> from) {
        try {
            ServerLevel server = level.getLevel();
            net.minecraft.world.level.StructureManager structures = server.structureManager();
            if (level instanceof net.minecraft.server.level.WorldGenRegion region) structures = structures.forWorldGenRegion(region);
            return BuiltColumns.of(structures, server.getStructureManager(), cp, from);
        } catch (RuntimeException e) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Structures of chunk {} not known, no half steps there: {}", cp, e.toString());
            return null;
        }
    }

    /** The chunk last asked about by {@link #builtAt}: the asking goes column by column. */
    private record Asked(java.lang.ref.WeakReference<ServerLevel> level, long chunk, BuiltColumns built) {}

    private static volatile Asked asked;

    /**
     * Whether a column of a loaded chunk is a structure's or close to one, so that a slab there is the structure's own and
     * no step of the land's: in worlds made before STRUCTURE_STEPS, any column of a chunk one reaches into.
     */
    public static boolean builtAt(ServerLevel level, LevelChunk chunk, int x, int z) {
        if (!structureIn(chunk)) return false;
        if (!WorldgenRevision.has(WorldgenRevision.STRUCTURE_STEPS)) return true;
        long key = chunk.getPos().toLong();
        Asked a = asked;
        if (a == null || a.chunk != key || a.level.get() != level) {
            asked = a = new Asked(new java.lang.ref.WeakReference<>(level), key, builtColumns(level, chunk.getPos(), List.of(chunk.getPos())));
        }
        return a.built == null || a.built.at(x, z);
    }

    /**
     * Whether a structure laid in this generation step may stand on the surface. Mineshafts, buried treasure and trail
     * ruins (underground structures), ancient cities (underground decoration) and strongholds keep under ground; the
     * rest (villages, temples, outposts, ruined portals, a mod's houses) may not.
     */
    static boolean onSurface(GenerationStep.Decoration step) {
        return step != GenerationStep.Decoration.UNDERGROUND_STRUCTURES
                && step != GenerationStep.Decoration.UNDERGROUND_DECORATION
                && step != GenerationStep.Decoration.STRONGHOLDS;
    }

    /**
     * What water does to a half step it comes to (round 399; before it, the water washed the grass and rock steps off
     * as it does the snow). A bottom slab is a wall to flowing water at its own height and a floor it cannot fall
     * through: the game lets only still water into a slab, never a stream's flowing water, so a spring's stream
     * running down a stepped slope ran over the steps losing a level at each block and spread out thin. Now water
     * that comes to lie over a step fills it: the step is waterlogged under it, and the stream, fed again at each
     * filled step, runs on down the slope over the steps as over the whole-block slope, the steps all kept. A filled
     * step fills the steps beside it at its own height that lie lower on the ground (the terrain's own height, to a
     * fraction of a block, {@link #topLevel}) down the slope's own way ({@link #downhill}), and they the ones below
     * them again: on a gentle slope the half steps lie in a
     * band two or three columns deep at one height, and the stream, fed again only under the slabs' tops, stopped at
     * the second step of the band. Only down the slope, so the water goes down through the band and never along it. A step that water comes to from the side only stays dry: water at its own height beside it is the stream
     * going round it. When
     * the water over a filled step goes (its spring dried up, or the player took the water), the steps joined to it dry
     * again once no water is left over any of them ({@link #dry}), so a stream that stops leaves no water behind it in
     * the steps; nor does a filled step help make still water out of
     * the stream beside it ({@link #onFluidSource}). Snow the steps deepened goes with the water, beside it or under
     * it, as snow does. Only in the overworld of a world that has the steps, only the steps (a grass slab on grass or
     * dirt, snow the steps deepened), and a rock's slab only where the steps would have laid one ({@link #laidHere}):
     * a rock's slab on its own rock is a builder's block as well, and one anywhere else stays as the game has it. Only a
     * step the water filled dries again ({@link Filled}): one a player filled keeps its water. With Flowing Fluids the
     * slabs are left to that mod.
     */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onNeighborNotify(net.minecraftforge.event.level.BlockEvent.NeighborNotifyEvent event) {
        BlockState placed = event.getState();
        Placed kind = placed.getFluidState().is(net.minecraft.tags.FluidTags.WATER)
                ? (placed.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock ? Placed.WATER : Placed.HELD_WATER)
                : placed.isAir() ? Placed.AIR : Placed.OTHER;
        if (kind == Placed.OTHER) return;
        if (!(event.getLevel() instanceof ServerLevel level) || !Relief.active() || !on()) return;
        BlockPos pos = event.getPos();
        // A slab that comes to hold water by any hand but the steps' own (a player's bucket, a slab set into water)
        // is no longer one the water filled: it keeps its water as the game has it ({@link Filled}).
        if (kind == Placed.HELD_WATER && placed.getBlock() instanceof SlabBlock) forget(level, pos);
        boolean finite = com.jeladastudios.ftsgeology.eruption.EruptionHandler.hasFiniteWater();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        Boolean own = null;
        for (net.minecraft.core.Direction d : WASHED) {
            boolean under = d == net.minecraft.core.Direction.DOWN;
            // Air matters only over a filled step: one block read, not five, for every block that goes to air.
            if (kind == Placed.AIR && !under) continue;
            at.setWithOffset(pos, d);
            if (!com.jeladastudios.ftsgeology.util.Loaded.block(level, at)) continue;
            BlockState s = level.getBlockState(at);
            boolean snow = s.getBlock() instanceof SnowLayerBlock, slab = s.getBlock() instanceof SlabBlock;
            if (!snow && !slab) continue;
            // Flowing Fluids keeps count of its water and moves it into and out of slabs itself: a slab filled here
            // would be water made out of nothing, one dried here water lost. The slabs are left to it.
            if (slab && finite) continue;
            Meet m = meet(kind, under, snow, slab && s.getValue(SlabBlock.WATERLOGGED));
            if (m == Meet.NONE) continue;
            if (m == Meet.DRY) {
                // Only the steps the water filled dry, and those are known by position: the ground's height, which says
                // where a rock's step was laid, is read blunt here once its tile has gone, and they stayed wet for good.
                if (filledByWater(level, at)) dry(level, at.immutable());
                continue;
            }
            if (!ownStep(level, s, at, level.getBlockState(at.below()))) continue;
            // The world type, asked once a step is found: water is set far more often than beside a step.
            if (own == null) own = GeologyWorld.isOwn(level);
            if (!own) return;
            BlockPos p = at.immutable();
            switch (m) {
                case WASH -> {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    WASHED_AWAY.increment();
                }
                case FILL -> fill(level, p);
                default -> {}
            }
        }
    }

    /**
     * Fills the step at {@code start}, then the dry steps beside it at its height that lie lower on the ground, and
     * theirs. At most {@link #CHAIN} steps at a time, one column's ground asked a step.
     */
    private static void fill(ServerLevel level, BlockPos start) {
        java.util.ArrayDeque<BlockPos> todo = new java.util.ArrayDeque<>();
        java.util.HashSet<BlockPos> done = new java.util.HashSet<>();
        todo.add(start);
        done.add(start);
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        Filled filled = filled(level, true);
        while (!todo.isEmpty() && done.size() <= CHAIN) {
            BlockPos p = todo.poll();
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof SlabBlock) || s.getValue(SlabBlock.WATERLOGGED)) continue;
            level.setBlock(p, s.setValue(SlabBlock.WATERLOGGED, true), Block.UPDATE_ALL);
            // Marked after the setting: the setting's own notice would otherwise forget it straight away.
            filled.at.add(p.asLong());
            filled.setDirty();
            level.scheduleTick(p, net.minecraft.world.level.material.Fluids.WATER,
                    net.minecraft.world.level.material.Fluids.WATER.getTickDelay(level));
            FILLED.increment();
            var flanks = flanks(level, p.getX(), p.getZ());
            double here = topLevel(flanks, p.getX(), p.getZ()), steepest = steepest(flanks, p.getX(), p.getZ(), here);
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                n.setWithOffset(p, d);
                if (done.contains(n) || !com.jeladastudios.ftsgeology.util.Loaded.block(level, n)) continue;
                BlockState b = level.getBlockState(n);
                if (!(b.getBlock() instanceof SlabBlock) || b.getValue(SlabBlock.WATERLOGGED)) continue;
                if (!downhill(here, topLevel(flanks, n.getX(), n.getZ()), steepest)) continue;
                if (!ownStep(level, b, n, level.getBlockState(n.below()))) continue;
                BlockPos q = n.immutable();
                done.add(q);
                todo.add(q);
            }
        }
    }

    /**
     * Dries the steps the water filled round {@code start}, all that join it at its height, unless water still stands
     * over one of them: the stream that filled them has gone only when it has gone from over the last. They are told by
     * position ({@link Filled}), not by the ground's height, and taken whole: a drying that stopped at so many steps left
     * the rest of a wide stream's band wet, with nothing over them to dry them later.
     */
    private static void dry(ServerLevel level, BlockPos start) {
        Filled filled = filled(level, false);
        if (filled == null) return;
        it.unimi.dsi.fastutil.longs.LongArrayList group = joined(start.asLong(), k -> {
            if (!filled.at.contains(k)) return false;
            BlockPos p = BlockPos.of(k);
            if (!com.jeladastudios.ftsgeology.util.Loaded.block(level, p)) return false;
            BlockState s = level.getBlockState(p);
            return s.getBlock() instanceof SlabBlock && s.getValue(SlabBlock.WATERLOGGED);
        }, DRY_MOST);
        for (int i = 0; i < group.size(); i++) {
            if (level.getFluidState(BlockPos.of(group.getLong(i)).above()).is(net.minecraft.tags.FluidTags.WATER)) return;
        }
        for (int i = 0; i < group.size(); i++) {
            BlockPos p = BlockPos.of(group.getLong(i));
            // Taken off first: the setting's notices reach the steps beside it, which are dried here in their turn.
            filled.at.remove(p.asLong());
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof SlabBlock)) continue;
            level.setBlock(p, s.setValue(SlabBlock.WATERLOGGED, false), Block.UPDATE_ALL);
            DRIED.increment();
        }
        filled.setDirty();
    }

    /** The positions joined to {@code start} side by side at its height that pass {@code in}, itself among them; {@code most} at most. */
    static it.unimi.dsi.fastutil.longs.LongArrayList joined(long start, java.util.function.LongPredicate in, int most) {
        it.unimi.dsi.fastutil.longs.LongArrayList out = new it.unimi.dsi.fastutil.longs.LongArrayList();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        if (!in.test(start)) return out;
        seen.add(start);
        out.add(start);
        for (int i = 0; i < out.size() && out.size() < most; i++) {
            long k = out.getLong(i);
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                long n = BlockPos.offset(k, d);
                if (seen.add(n) && in.test(n) && out.size() < most) out.add(n);
            }
        }
        return out;
    }

    /**
     * A step the water filled, dug up: it goes dry first. A slab that holds water leaves a block of still water where it
     * was, and the hill kept a spring for every step dug out of a stream's way.
     */
    @net.minecraftforge.eventbus.api.SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onBreak(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getState().getBlock() instanceof SlabBlock)
                || !(event.getLevel() instanceof ServerLevel level) || !on()) return;
        BlockPos p = event.getPos();
        if (!filledByWater(level, p)) return;
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof SlabBlock && s.getValue(SlabBlock.WATERLOGGED)) {
            level.setBlock(p, s.setValue(SlabBlock.WATERLOGGED, false), Block.UPDATE_CLIENTS);
        }
        forget(level, p);
    }

    /** The most steps one fill takes along with it, and one drying, which goes over filled steps alone. */
    private static final int CHAIN = 64, DRY_MOST = 4096;

    /**
     * The steps the water filled ({@link #fill}), kept with the level's own data so that it holds over a restart. Only
     * these dry again when the water goes: a step a player filled with a bucket, or a slab a player laid on the ground
     * that is the steps' very block (the grass slab comes off with silk touch, a rock's slab on its own rock can stand
     * where the steps lay one), is no different to look at, and drying it took the player's water. One long a filled
     * step; a step that dries is taken off, one a player fills is taken off ({@link #forget}).
     */
    static final class Filled extends net.minecraft.world.level.saveddata.SavedData {
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet at = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

        static Filled load(net.minecraft.nbt.CompoundTag tag) {
            Filled f = new Filled();
            for (long l : tag.getLongArray("At")) f.at.add(l);
            return f;
        }

        @Override
        public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag) {
            tag.putLongArray("At", at.toLongArray());
            return tag;
        }
    }

    private static final String FILLED_DATA = "fts_geology_slab_water";

    /** The level's filled steps; made when {@code make}, else null where none was ever filled. */
    private static Filled filled(ServerLevel level, boolean make) {
        net.minecraft.world.level.storage.DimensionDataStorage d = level.getDataStorage();
        return make ? d.computeIfAbsent(Filled::load, Filled::new, FILLED_DATA) : d.get(Filled::load, FILLED_DATA);
    }

    /** Whether the water filled the step at {@code p}. */
    private static boolean filledByWater(ServerLevel level, BlockPos p) {
        Filled f = filled(level, false);
        return f != null && f.at.contains(p.asLong());
    }

    /** The slab at {@code p} came to hold water some other way: no longer one the water filled. */
    static void forget(ServerLevel level, BlockPos p) {
        Filled f = filled(level, false);
        if (f != null && f.at.remove(p.asLong())) f.setDirty();
    }

    /**
     * Whether the column beside, of ground {@code to}, lies down the slope from one of ground {@code from} whose
     * steepest fall to a neighbour is {@code steepest}: lower, and by half that fall at least. Lower alone let the
     * water walk along the band across the slope, where the ground falls a hair a column; this keeps it to the slope's
     * own way down, straight or slanting.
     */
    static boolean downhill(double from, double to, double steepest) {
        return to < from && from - to >= 0.5 * steepest;
    }

    /** The column's steepest fall to one of its four neighbours, by the terrain's own height ({@link #topLevel}). */
    private static double steepest(com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.Flanks flanks, int x, int z, double here) {
        return Math.max(Math.max(here - topLevel(flanks, x, z - 1), here - topLevel(flanks, x + 1, z)),
                Math.max(here - topLevel(flanks, x, z + 1), here - topLevel(flanks, x - 1, z)));
    }

    /** The large volcanoes' flanks round a column, or null for none. */
    private static com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.Flanks flanks(ServerLevel level, int x, int z) {
        return com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.flanks(level, x - 1, z - 1, x + 1, z + 1);
    }

    /** {@link #topLevel} with the large volcanoes standing on the ground, NaN where they take no step. */
    private static double topLevel(com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.Flanks flanks, int x, int z) {
        double h = topLevel(x, z);
        return flanks == null ? h : flanks.level(x, z, h);
    }

    /**
     * A filled step does not make still water of the stream beside it. The game turns flowing water into still water
     * where two still waters are beside it over firm ground; a waterlogged slab counts as still water, so two filled
     * steps either side of the stream's water would leave a pool of still water there that stayed after the stream
     * had gone. Asked for each neighbour the game would count: a filled step of the slopes is not counted.
     */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onFluidSource(net.minecraftforge.event.level.BlockEvent.CreateFluidSourceEvent event) {
        BlockState s = event.getState();
        if (!(s.getBlock() instanceof SlabBlock) || !s.getValue(SlabBlock.WATERLOGGED)) return;
        if (!(event.getLevel() instanceof ServerLevel level) || !Relief.active() || !on()) return;
        BlockPos p = event.getPos();
        if (!filledByWater(level, p) || !GeologyWorld.isOwn(level)) return;
        event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
    }

    /** Whether a block is one of the steps the water acts on: a step on its ground, a rock's only where it was laid. */
    private static boolean ownStep(ServerLevel level, BlockState s, BlockPos p, BlockState below) {
        if (!isStep(s, below)) return false;
        return s.getBlock() instanceof SnowLayerBlock || s.is(ModBlocks.GRASS_SLAB.get()) || earthSlab(s)
                || laidHere(level, p.getX(), p.getY(), p.getZ());
    }

    /** What was set beside a step: a water block, a block holding water, air, or anything else. */
    enum Placed { WATER, HELD_WATER, AIR, OTHER }

    /** What water does to a step: nothing, washes it off (snow), fills it, dries it. */
    enum Meet { NONE, WASH, FILL, DRY }

    /**
     * What a block set beside a step, or over it ({@code over}), does to it. Water beside or over deepened snow washes
     * it off. A water block (a stream's water, or still water) over a dry slab fills it; water held in another block
     * does not, so a filled step does not fill the next. Air over a filled slab dries it. Water beside a slab leaves it.
     */
    static Meet meet(Placed placed, boolean over, boolean snow, boolean waterlogged) {
        if (snow) return placed == Placed.WATER || placed == Placed.HELD_WATER ? Meet.WASH : Meet.NONE;
        if (!over) return Meet.NONE;
        if (placed == Placed.WATER && !waterlogged) return Meet.FILL;
        if (placed == Placed.AIR && waterlogged) return Meet.DRY;
        return Meet.NONE;
    }

    /**
     * Whether a block at {@code y} stands where {@link #lay} puts a step: on the column's own ground as the terrain's
     * function has it, where {@link #halfStep} lays one. Read as {@link ReliefChunkGenerator#top} reads, which on the
     * server's thread away from a built tile answers the blunt ground: there the line rarely matches and the slab stays.
     */
    private static boolean laidHere(ServerLevel level, int x, int y, int z) {
        var flanks = flanks(level, x, z);
        double h = topLevel(flanks, x, z);
        if (Double.isNaN(h) || y != (int) Math.floor(h) + 1) return false;
        return halfStep(h, topLevel(flanks, x, z - 1), topLevel(flanks, x + 1, z), topLevel(flanks, x, z + 1), topLevel(flanks, x - 1, z));
    }

    /** {@link ReliefChunkGenerator#top} to a fraction of a block: the ground's height at a column, asked anywhere. */
    static double topLevel(int x, int z) {
        if (ServerThreadGround.atPoint(x, z)) return ServerThreadGround.ground(x, z);
        return level(x, z);
    }

    /** The sides water comes to a step from: beside it, and over it. */
    private static final net.minecraft.core.Direction[] WASHED = {net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH,
            net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.DOWN};
    private static final LongAdder WASHED_AWAY = new LongAdder(), FILLED = new LongAdder(), DRIED = new LongAdder();

    /** What the half steps cost and laid since the last asking (/geology debug cost), the counts started again. */
    public static String summaryAndReset() {
        long n = CHUNKS.sum();
        if (n == 0 || !on()) return "";
        String s = String.format(java.util.Locale.ROOT,
                "; surface slabs: %d chunks, %.2f slabs (%d out of the water) and %.2f deepened snows a chunk, %d chunks with a structure skipped, %d columns by buildings left out, %.3f ms a chunk, %d snows washed away, %d steps filled and %d dried by water, %.2f plants cleared and %.2f lifted a chunk",
                n, LAID.sum() / (double) n, SHORED.sum(), SNOW.sum() / (double) n, SKIPPED.sum(), BUILT.sum(), NANOS.sum() / 1e6 / n, WASHED_AWAY.sum(),
                FILLED.sum(), DRIED.sum(), CLEARED.sum() / (double) n, LIFTED.sum() / (double) n);
        CHUNKS.reset();
        LAID.reset();
        SHORED.reset();
        SNOW.reset();
        CLEARED.reset();
        LIFTED.reset();
        SKIPPED.reset();
        BUILT.reset();
        NANOS.reset();
        WASHED_AWAY.reset();
        FILLED.reset();
        DRIED.reset();
        return s;
    }

    /**
     * A count over the loaded chunks within {@code half} chunks of a point (/geology debug slabs): per chunk, how many
     * columns are the lower side of a one-block step and how many lie two or more under a neighbour (both read off the
     * terrain's function), the half steps standing on the ground, those standing on no ground or by water, and the
     * surface blocks and biomes the columns have.
     */
    public static List<String> census(ServerLevel level, int px, int pz, int half) {
        int pcx = px >> 4, pcz = pz >> 4;
        int chunks = 0;
        long step1 = 0, step2 = 0, slabs = 0, snows = 0, floating = 0, wet = 0, cols = 0, plants = 0, tall = 0;
        Map<String, Integer> surface = new TreeMap<>(), biomes = new TreeMap<>(), kinds = new TreeMap<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int cx = pcx - half; cx <= pcx + half; cx++) {
            for (int cz = pcz - half; cz <= pcz + half; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                chunks++;
                int minX = cx << 4, minZ = cz << 4;
                var flanks = com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.flanks(level, minX - 1, minZ - 1, minX + 16, minZ + 16);
                biomes.merge(level.getBiome(at.set(minX + 8, ReliefChunkGenerator.top(minX + 8, minZ + 8) + 1, minZ + 8))
                        .unwrapKey().map(k -> k.location().getPath()).orElse("?"), 1, Integer::sum);
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int x = minX + dx, z = minZ + dz;
                        int t = censusTop(flanks, x, z);
                        int n = censusTop(flanks, x, z - 1), s = censusTop(flanks, x, z + 1);
                        int w = censusTop(flanks, x - 1, z), e = censusTop(flanks, x + 1, z);
                        cols++;
                        if (lowerStep(t, n, e, s, w)) step1++;
                        if (Math.max(Math.max(n, s), Math.max(w, e)) >= t + 2) step2++;
                        BlockState ground = chunk.getBlockState(at.set(x, t, z));
                        BlockState over = chunk.getBlockState(at.set(x, t + 1, z));
                        surface.merge(BuiltInRegistries.BLOCK.getKey(ground.getBlock()).getPath(), 1, Integer::sum);
                        boolean slab = over.getBlock() instanceof SlabBlock && over.getValue(SlabBlock.TYPE) == SlabType.BOTTOM;
                        boolean half4 = over.getBlock() instanceof SnowLayerBlock && over.getValue(SnowLayerBlock.LAYERS) >= 2;
                        if (!slab && !half4) continue;
                        if (slab) {
                            slabs++;
                            kinds.merge(BuiltInRegistries.BLOCK.getKey(over.getBlock()).getPath(), 1, Integer::sum);
                            BlockState plant = chunk.getBlockState(at.set(x, t + 2, z));
                            if (SlabPlants.lowSlab(over) && SlabPlants.rides(plant.getBlock())) {
                                plants++;
                                if (plant.getBlock() instanceof DoublePlantBlock) tall++;
                            }
                        } else {
                            snows++;
                        }
                        if (ground.isAir() || !ground.getFluidState().isEmpty()) floating++;
                        boolean byWater = !over.getFluidState().isEmpty() || !ground.getFluidState().isEmpty();
                        for (int k = 0; k < 4 && !byWater; k++) {
                            int ox = k == 0 ? 1 : k == 1 ? -1 : 0, oz = k == 2 ? 1 : k == 3 ? -1 : 0;
                            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, at.set(x + ox, t + 1, z + oz))) continue;
                            // Beside the step, beside its ground, and over the neighbour's own ground.
                            byWater = !level.getFluidState(at).isEmpty()
                                    || !level.getFluidState(at.set(x + ox, t, z + oz)).isEmpty()
                                    || !level.getFluidState(at.set(x + ox, censusTop(flanks, x + ox, z + oz) + 1, z + oz)).isEmpty();
                        }
                        if (byWater) wet++;
                    }
                }
            }
        }
        List<String> out = new ArrayList<>();
        double c = Math.max(1, chunks);
        out.add(String.format(java.util.Locale.ROOT,
                "slabs census at %d,%d half %d: %d loaded chunks; per chunk: one-block lower %.1f, two+ lower %.1f, "
                        + "slabs %.1f, deep snows %.1f; floating %d, by water %d (of %d slabs + snows, %d columns); plants on grass slabs %d (tall %d)",
                px, pz, half, chunks, step1 / c, step2 / c, slabs / c, snows / c, floating, wet, slabs + snows, cols, plants, tall));
        out.add("surface: " + top(surface, cols, 10));
        out.add("slab kinds: " + top(kinds, Math.max(1, slabs), 10));
        out.add("biomes (chunk middles): " + top(biomes, chunks, 8));
        return out;
    }

    /** The ground's top block for the census: the terrain's own, or a large volcano's flank over it. */
    private static int censusTop(com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.Flanks flanks, int x, int z) {
        if (flanks == null) return ReliefChunkGenerator.top(x, z);
        double h = topLevel(flanks, x, z);
        return Double.isNaN(h) ? ReliefChunkGenerator.top(x, z) : (int) Math.floor(h);
    }

    private static String top(Map<String, Integer> counts, long of, int most) {
        StringBuilder b = new StringBuilder();
        counts.entrySet().stream().sorted((p, q) -> q.getValue() - p.getValue()).limit(most).forEach(en -> {
            if (b.length() > 0) b.append(", ");
            b.append(en.getKey()).append(' ').append(String.format(java.util.Locale.ROOT, "%.1f%%", 100.0 * en.getValue() / Math.max(1, of)));
        });
        return b.toString();
    }
}
